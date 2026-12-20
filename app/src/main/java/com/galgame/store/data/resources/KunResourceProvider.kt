package com.galgame.store.data.resources

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.decodeFromString
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 鲲 Galgame / LetMoe 公开数据样本 Provider。
 *
 * 真实资源 API 的现状：NextMoe/LetMoe 的资源元数据接口要求服务端应用密钥，
 * 且官方文档明确「只能服务端调用」；密钥不能写进 APK。公开的 LetMoe 页面虽然
 * 能看到资源元数据，但下载链接在登录/服务端接口之后，不能当作公开 API 使用。
 *
 * 因此这个 Provider 读取随 APK 打包的、从公开页面观察到的 fixture；
 * 它不冒充实时接口，也不包含编造的下载链接。
 */
class KunFixtureResourceCatalogProvider(
    private val readText: suspend () -> String,
) : ResourceCatalogProvider {

    override val id: String = "kun-letmoe-fixture"
    override val displayName: String = "鲲 Galgame / LetMoe 公开数据样本"

    override suspend fun load(workId: String): ResourceCatalogResult {
        return try {
            val catalog = ResourceCatalogJson.decodeFromString<ResourceCatalogFile>(readText())
            when (val validation = ResourceValidator.validate(catalog)) {
                is ResourceValidation.Invalid -> ResourceCatalogResult.Failure(validation.message)
                is ResourceValidation.Valid -> {
                    val records = validation.catalog.resources.filter { it.workId == workId }
                    ResourceCatalogResult.Success(
                        records = records,
                        provider = validation.catalog.provider,
                        providerId = validation.catalog.providerId,
                        capturedAtMillis = validation.catalog.capturedAtMillis,
                        note = validation.catalog.note,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ResourceCatalogResult.Failure(
                "资源样本读取失败：" + (e.message ?: e.javaClass.simpleName),
            )
        }
    }

}

/** 资源加载结果；空列表和 Provider 不可用分开。 */
sealed interface ResourceLoad {
    data class Ready(
        val records: List<ResourceRecord>,
        val provider: String,
        val providerId: String,
        val capturedAtMillis: Long?,
        val note: String,
        val providerStatuses: List<ResourceProviderStatus> = emptyList(),
    ) : ResourceLoad

    data class Empty(val message: String) : ResourceLoad

    data class Unavailable(val message: String) : ResourceLoad

    data class Failed(val message: String) : ResourceLoad
}

/**
 * 多 Provider 聚合：只调用登记了该作品的 Provider，单个来源失败不影响其他来源。
 *
 * 聚合层不做「可信度合并」：下载次数、核验标记、时间都保留各记录自己的来源语义；
 * 只按 [ResourceSort] 的固定规则排序，并在界面逐项展示 Provider 状态。
 */
class ResourceRepository(
    private val providers: List<ResourceCatalogProvider>,
) {
    constructor(provider: ResourceCatalogProvider) : this(listOf(provider))

    private val mutex = Mutex()
    private val cache = mutableMapOf<String, ResourceLoad>()

    suspend fun load(workId: String): ResourceLoad = mutex.withLock {
        cache[workId] ?: loadComposite(workId).also { loaded ->
            if (loaded is ResourceLoad.Ready) cache[workId] = loaded
        }
    }

    fun invalidate(workId: String? = null) {
        if (workId == null) cache.clear() else cache.remove(workId)
    }

    private suspend fun loadComposite(workId: String): ResourceLoad {
        val supported = providers.filter { it.supports(workId) }
        if (supported.isEmpty()) {
            return ResourceLoad.Empty("当前没有为这部作品登记 Android 直装 APK 来源。")
        }

        val statuses = mutableListOf<ResourceProviderStatus>()
        val records = mutableListOf<ResourceRecord>()
        var singleMetadata: ResourceCatalogResult.Success? = null
        val failures = mutableListOf<String>()

        for (provider in supported) {
            try {
                when (val result = provider.load(workId)) {
                    is ResourceCatalogResult.Success -> {
                        if (supported.size == 1) singleMetadata = result
                        val count = result.records.size
                        if (count == 0) {
                            statuses += ResourceProviderStatus(
                                providerId = provider.id,
                                displayName = provider.displayName,
                                state = ResourceProviderState.EMPTY,
                                message = result.note.takeIf { it.isNotBlank() },
                            )
                        } else {
                            records += result.records
                            statuses += ResourceProviderStatus(
                                providerId = provider.id,
                                displayName = provider.displayName,
                                state = ResourceProviderState.READY,
                                recordCount = count,
                            )
                        }
                    }

                    is ResourceCatalogResult.Unavailable -> {
                        statuses += ResourceProviderStatus(
                            providerId = provider.id,
                            displayName = provider.displayName,
                            state = ResourceProviderState.UNAVAILABLE,
                            message = result.message,
                        )
                        failures += provider.displayName + "：" + result.message
                    }

                    is ResourceCatalogResult.Failure -> {
                        statuses += ResourceProviderStatus(
                            providerId = provider.id,
                            displayName = provider.displayName,
                            state = ResourceProviderState.FAILED,
                            message = result.message,
                        )
                        failures += provider.displayName + "：" + result.message
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message ?: e.javaClass.simpleName
                statuses += ResourceProviderStatus(
                    providerId = provider.id,
                    displayName = provider.displayName,
                    state = ResourceProviderState.FAILED,
                    message = message,
                )
                failures += provider.displayName + "：" + message
            }
        }

        val merged = ResourceSort.sorted(records.distinctBy { it.id })
        if (merged.isNotEmpty()) {
            val readyCount = statuses.count { it.state == ResourceProviderState.READY }
            val failedCount = statuses.count {
                it.state == ResourceProviderState.FAILED ||
                    it.state == ResourceProviderState.UNAVAILABLE
            }
            val providerLabel = when {
                supported.size == 1 && singleMetadata != null -> singleMetadata.provider
                failedCount > 0 -> "多个来源（" + readyCount + "/" + supported.size + "）"
                else -> "多个来源（" + readyCount + "）"
            }
            return ResourceLoad.Ready(
                records = merged,
                provider = providerLabel,
                providerId = if (supported.size == 1) {
                    singleMetadata?.providerId ?: supported.first().id
                } else {
                    "composite"
                },
                capturedAtMillis = if (supported.size == 1) singleMetadata?.capturedAtMillis else null,
                note = if (supported.size == 1) {
                    singleMetadata?.note.orEmpty()
                } else {
                    "聚合 " + supported.size + " 个来源；失败或空来源见上方状态。"
                },
                providerStatuses = statuses,
            )
        }

        val errorText = failures.distinct().take(3).joinToString("；")
        val noEmpty = statuses.none { it.state == ResourceProviderState.EMPTY }
        if (noEmpty && statuses.all { it.state == ResourceProviderState.UNAVAILABLE }) {
            return ResourceLoad.Unavailable("Android APK 来源暂时不可用：" + errorText)
        }
        if (noEmpty && statuses.any { it.state == ResourceProviderState.FAILED }) {
            return ResourceLoad.Failed("所有 Android APK 来源都读取失败：" + errorText)
        }
        return ResourceLoad.Empty(
            if (errorText.isNotBlank()) {
                "当前没有可展示的 Android APK 记录；部分来源失败：" + errorText
            } else {
                "当前作品没有已登记的 Android 直装 APK。"
            },
        )
    }
}
