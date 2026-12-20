package com.galgame.store.data.vndb

import com.galgame.store.data.HttpStatusException
import com.galgame.store.data.ResponseTooLargeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** 一次 VNDB 资料读取的结果。调用方据此展示加载中 / 缓存 / 最新 / 失败 / 无效。 */
sealed interface VndbLoad {
    /** 缓存仍在 TTL 内，没有发起网络请求。 */
    data class Cached(
        val metadata: VisualNovelMetadata,
        val savedAtMillis: Long,
    ) : VndbLoad

    /** 本次刚从 VNDB 获取成功。 */
    data class Fresh(
        val metadata: VisualNovelMetadata,
        val savedAtMillis: Long,
        val cacheWritten: Boolean,
    ) : VndbLoad

    /** VNDB 明确没有这个 ID；[fromCache] 表示来自 24 小时负缓存。 */
    data class Invalid(
        val message: String,
        val checkedAtMillis: Long?,
        val fromCache: Boolean,
    ) : VndbLoad

    /** 网络 / 服务端失败；[stale] 是过期但仍可展示的旧缓存。 */
    data class Failed(
        val message: String,
        val stale: VisualNovelMetadata? = null,
        val staleSavedAtMillis: Long? = null,
    ) : VndbLoad
}

/**
 * VNDB 资料的读取编排：TTL 缓存 → 负缓存 → 串行、限频的网络请求。
 *
 * 设计约束：
 * - 同一时刻只有一个网络请求（[Mutex]），两次请求间隔至少 [minRequestIntervalMillis]；
 * - 不做循环重试，失败就交给界面提供手动重试；
 * - 网络失败时把过期缓存一起返回，界面继续可用；
 * - 无效 ID 写 24 小时负缓存，避免反复打空。
 */
class VndbMetadataRepository(
    private val provider: VisualNovelMetadataProvider,
    private val cache: VndbCache,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val ttlMillis: Long = VndbCachePolicy.TTL_MILLIS,
    private val invalidTtlMillis: Long = VndbCachePolicy.NEGATIVE_TTL_MILLIS,
    private val minRequestIntervalMillis: Long = VndbCachePolicy.MIN_REQUEST_INTERVAL_MILLIS,
    private val delayMillis: suspend (Long) -> Unit = { delay(it) },
) {

    private val requestMutex = Mutex()
    private var lastRequestAtMillis: Long? = null

    suspend fun load(vndbId: String, forceRefresh: Boolean = false): VndbLoad {
        val id = VndbId.normalize(vndbId)
            ?: return VndbLoad.Invalid("VNDB ID 格式无效，未发起请求。", null, false)

        val first = readCache(id)
        if (!forceRefresh && first != null && isFresh(first)) {
            return first.toLoad(fromCache = true)
        }

        return requestMutex.withLock {
            // 等锁期间可能已有另一个请求写入了新缓存，先复查一次。
            val current = readCache(id) ?: first
            if (!forceRefresh && current != null && isFresh(current)) {
                return@withLock current.toLoad(fromCache = true)
            }

            throttle()
            try {
                val metadata = provider.fetch(id)
                if (VndbId.normalize(metadata.vndbId) != id) {
                    return@withLock VndbLoad.Failed(
                        message = "VNDB 返回了与请求不一致的作品 ID。",
                        stale = current.staleMetadata(),
                        staleSavedAtMillis = current.staleSavedAtMillis(),
                    )
                }
                val savedAt = now()
                val entry = VndbCacheEntry(
                    vndbId = id,
                    status = VndbCacheStatus.OK,
                    savedAtMillis = savedAt,
                    metadata = metadata,
                )
                val written = runCatching { cache.write(entry) }.getOrDefault(false)
                VndbLoad.Fresh(metadata, savedAt, written)
            } catch (e: CancellationException) {
                throw e
            } catch (e: VndbInvalidIdException) {
                val checkedAt = now()
                runCatching {
                    cache.write(
                        VndbCacheEntry(
                            vndbId = id,
                            status = VndbCacheStatus.INVALID,
                            savedAtMillis = checkedAt,
                            metadata = null,
                        ),
                    )
                }
                VndbLoad.Invalid(
                    message = "VNDB 未找到作品 ID：" + id + "。",
                    checkedAtMillis = checkedAt,
                    fromCache = false,
                )
            } catch (e: Exception) {
                VndbLoad.Failed(
                    message = vndbErrorMessage(e),
                    stale = current.staleMetadata(),
                    staleSavedAtMillis = current.staleSavedAtMillis(),
                )
            }
        }
    }

    private suspend fun throttle() {
        val last = lastRequestAtMillis
        if (last != null) {
            val elapsed = now() - last
            val wait = minRequestIntervalMillis - elapsed
            if (wait > 0) delayMillis(wait)
        }
        lastRequestAtMillis = now()
    }

    private suspend fun readCache(id: String): VndbCacheEntry? =
        runCatching { cache.read(id) }.getOrNull()?.takeIf { it.isValidFor(id) }

    private fun isFresh(entry: VndbCacheEntry): Boolean {
        if (entry.savedAtMillis <= 0L) return false
        val age = now() - entry.savedAtMillis
        val ttl = when (entry.status) {
            VndbCacheStatus.OK -> ttlMillis
            VndbCacheStatus.INVALID -> invalidTtlMillis
        }
        // 时钟回拨时 age 为负，仍视为新鲜，避免把未来时间当成永久过期。
        return age <= ttl
    }

    private fun VndbCacheEntry.toLoad(fromCache: Boolean): VndbLoad {
        return when (status) {
            VndbCacheStatus.OK -> {
                val metadata = metadata
                    ?: return VndbLoad.Invalid("缓存条目缺少资料。", savedAtMillis, fromCache)
                VndbLoad.Cached(metadata, savedAtMillis)
            }

            VndbCacheStatus.INVALID -> VndbLoad.Invalid(
                message = "VNDB 未找到作品 ID：" + vndbId + "。",
                checkedAtMillis = savedAtMillis,
                fromCache = fromCache,
            )
        }
    }

    private fun VndbCacheEntry?.staleMetadata(): VisualNovelMetadata? =
        this?.takeIf { it.status == VndbCacheStatus.OK }?.metadata

    private fun VndbCacheEntry?.staleSavedAtMillis(): Long? =
        this?.takeIf { it.status == VndbCacheStatus.OK }?.savedAtMillis
}

/** 把底层异常翻译成用户能读懂的说明；不包含 URL 中的任何敏感信息（VNDB 请求也没有令牌）。 */
internal fun vndbErrorMessage(error: Throwable): String = when (error) {
    is HttpStatusException -> when {
        error.statusCode == 429 -> "VNDB 请求过于频繁（HTTP 429），请稍后再试。"
        error.statusCode in 500..599 -> "VNDB 服务暂时不可用（HTTP " + error.statusCode + "）。"
        error.statusCode == 400 -> "VNDB 拒绝了请求（HTTP 400）。"
        else -> "VNDB 返回 HTTP " + error.statusCode + "。"
    }

    is ResponseTooLargeException -> "VNDB 响应体过大，已中止。"
    is InsecureJsonEndpointException -> "VNDB 端点必须使用 HTTPS。"
    is VndbResponseException -> error.message ?: "VNDB 返回的数据无法解析。"
    is SocketTimeoutException -> "连接 VNDB 超时，请检查网络后重试。"
    is UnknownHostException -> "无法连接 VNDB（可能已断网或 DNS 不可用）。"
    is IOException -> "网络错误：" + (error.message ?: error.javaClass.simpleName)
    else -> "获取 VNDB 资料失败：" + (error.message ?: error.javaClass.simpleName)
}
