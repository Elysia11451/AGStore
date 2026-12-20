package com.galgame.store.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** 当前索引来自哪里。 */
enum class IndexOrigin(val displayName: String) {
    BUNDLED("内置目录"),
    CACHE("本地缓存"),
    REMOTE("远程索引"),
}

/** 启动时的加载结果：优先缓存，其次内置。 */
sealed interface IndexLoad {
    data class Loaded(
        val index: GameIndex,
        val origin: IndexOrigin,
        val savedAtMillis: Long?,
    ) : IndexLoad

    data class Unavailable(val message: String) : IndexLoad
}

/** 一次刷新（手动或后台）的结果。 */
sealed interface IndexRefresh {
    /** 没有配置远程地址，或配置无效：不发起请求。 */
    data class NotConfigured(val message: String) : IndexRefresh

    data class Success(
        val index: GameIndex,
        val savedAtMillis: Long,
        val cached: Boolean,
    ) : IndexRefresh

    /**
     * 远程索引本身合法，但它是演示数据，而当前内置目录是真实数据。
     *
     * 这不是网络错误，也不是 JSON/schema 错误；必须单独表示，界面才能说明
     * 「保护性拒绝」而不是误报成刷新失败。
     */
    data class DemoRejected(val message: String) : IndexRefresh

    /** 失败时旧缓存保持不变，界面继续展示上一份有效数据。 */
    data class Failure(
        val message: String,
        val cause: Throwable? = null,
    ) : IndexRefresh
}

/**
 * 索引仓库：统一编排「内置 / 缓存 / 远程」三种来源。
 *
 * 职责刻意收拢在这里：
 * - [load] 只读取本地（缓存 → 内置），不发起网络请求，保证启动/离线可用；
 * - [refresh] 才访问网络，校验通过后原子写缓存；任何失败都不影响已有缓存。
 *
 * 依赖全部通过构造函数注入，因此可以在纯 JVM 单元测试中模拟
 * 「有效响应 / 超时 / 断网 / HTTP 错误 / 非法 JSON / 重复 id」等场景。
 */
class GameIndexRepository(
    private val bundledSource: GameIndexSource,
    remoteUrl: String?,
    private val fetcher: HttpTextFetcher,
    private val cache: IndexCache,
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    private val config: RemoteIndexConfig = RemoteIndexConfig.parse(remoteUrl)

    val remoteConfigured: Boolean get() = config.isConfigured

    /** 配置了但不可用时的原因（未配置时为 null）。 */
    val remoteConfigProblem: String? get() = config.problem

    val remoteUrlOrNull: String? get() = config.url

    suspend fun load(): IndexLoad {
        val cached = readCache()
        if (cached != null) {
            // 旧版本的缓存可能是一份演示索引。升级后内置目录已经是真实作品时，
            // 不允许旧缓存把界面退回演示数据；缓存本身仍保留，等远程刷新成功再覆盖。
            if (!cached.index.isDemoData) {
                return IndexLoad.Loaded(cached.index, IndexOrigin.CACHE, cached.savedAtMillis)
            }
            val bundled = bundledLoad()
            if (bundled is IndexLoad.Loaded && !bundled.index.isDemoData) {
                return bundled
            }
            return IndexLoad.Loaded(cached.index, IndexOrigin.CACHE, cached.savedAtMillis)
        }
        return bundledLoad()
    }

    /** 读取并校验内置索引；失败时返回可直接展示的错误。 */
    private suspend fun bundledLoad(): IndexLoad {
        val bundled = runCatching { bundledSource.load() }.getOrElse { throwable ->
            return IndexLoad.Unavailable("内置索引读取失败：" + (throwable.message ?: throwable.javaClass.simpleName))
        }
        return when (val validation = GameIndexValidator.validate(bundled)) {
            is IndexValidation.Invalid -> IndexLoad.Unavailable(validation.message)
            is IndexValidation.Valid ->
                IndexLoad.Loaded(
                    SourceMatcher.resolve(validation.index),
                    IndexOrigin.BUNDLED,
                    null,
                )
        }
    }

    suspend fun refresh(): IndexRefresh {
        val url = config.url
            ?: return IndexRefresh.NotConfigured(config.problem ?: "尚未配置远程索引地址，当前使用本地数据。")

        return try {
            val text = fetcher.fetch(url)
            val decoded = GameIndexJson.decode(text)
            when (val validation = GameIndexValidator.validate(decoded)) {
                is IndexValidation.Invalid -> IndexRefresh.Failure(validation.message)
                is IndexValidation.Valid -> {
                    // M3/M4：不再在数据层剔除成人向条目。SFW/NSFW 由界面模式过滤，
                    // 避免 NSFW 模式永远拿不到数据；缓存保留来源原始内容。
                    val sanitized = validation.index
                    if (isDemoDowngrade(sanitized)) {
                        // 测试索引仓库在 M2 之前仍可能返回演示数据。真实目录不能被它覆盖，
                        // 否则联网刷新会把用户看到的真实作品换成虚构条目。
                        // 这是保护性拒绝，不是网络失败，必须用独立结果类型表达。
                        IndexRefresh.DemoRejected("远程索引仍标注为演示数据，已忽略，继续使用内置真实目录。")
                    } else {
                        val savedAt = now()
                        // 缓存保存索引原文；成人向条目由界面 SFW/NSFW 过滤，匹配结果在内存中计算，不回写。
                        val cached = cache.write(GameIndexJson.encode(sanitized), savedAt)
                        IndexRefresh.Success(SourceMatcher.resolve(sanitized), savedAt, cached)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SerializationException) {
            IndexRefresh.Failure("远程索引不是合法的 JSON，或字段结构与 schema 不符。", e)
        } catch (e: HttpStatusException) {
            IndexRefresh.Failure("服务器返回 HTTP " + e.statusCode + "。", e)
        } catch (e: SocketTimeoutException) {
            IndexRefresh.Failure("请求超时，请检查网络后重试。", e)
        } catch (e: UnknownHostException) {
            IndexRefresh.Failure("无法连接服务器（可能已断网或 DNS 不可用）。", e)
        } catch (e: IOException) {
            IndexRefresh.Failure("网络错误：" + (e.message ?: e.javaClass.simpleName), e)
        } catch (e: Exception) {
            IndexRefresh.Failure("刷新失败：" + (e.message ?: e.javaClass.simpleName), e)
        }
    }

    /** 内置目录是真实数据、远程却是演示数据时拒绝替换。 */
    private suspend fun isDemoDowngrade(remote: GameIndex): Boolean {
        if (!remote.isDemoData) return false
        val bundled = runCatching { bundledSource.load() }.getOrNull() ?: return false
        return !bundled.isDemoData
    }

    /** 已通过校验的缓存内容。 */
    private data class ValidCache(val index: GameIndex, val savedAtMillis: Long)

    /** 读取并校验缓存；缓存损坏时静默忽略（绝不因为缓存坏了就报错）。 */
    private suspend fun readCache(): ValidCache? {
        val cached = cache.read() ?: return null
        val decoded = runCatching { GameIndexJson.decode(cached.rawJson) }.getOrNull() ?: return null
        val validation = GameIndexValidator.validate(decoded)
        if (validation !is IndexValidation.Valid) return null
        return ValidCache(
            index = SourceMatcher.resolve(validation.index),
            savedAtMillis = cached.savedAtMillis,
        )
    }
}
