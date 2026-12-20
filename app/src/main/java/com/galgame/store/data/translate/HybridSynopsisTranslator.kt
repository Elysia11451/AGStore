package com.galgame.store.data.translate

import kotlinx.coroutines.CancellationException

/**
 * 简介翻译引擎组合：优先端上 ML Kit，模型不可用或翻译失败时退到在线后端。
 *
 * 无论走哪条路径，失败都抛 [TranslationException]，由界面显示原文并允许重试；
 * 绝不把「翻译失败」写成一段编造的译文。
 */
class HybridSynopsisTranslator(
    private val offline: SynopsisTranslationEngine?,
    private val online: SynopsisTranslationEngine,
    private val preferOffline: () -> Boolean = { true },
) : SynopsisTranslationEngine {
    override val engineId: String = "hybrid"
    override val requiresModelDownload: Boolean = false

    override suspend fun isReady(): Boolean = true

    override suspend fun translate(text: String, sourceLanguage: String?): TranslationResult {
        val engine = offline
        val offlineReady = engine != null && runCatching { engine.isReady() }.getOrDefault(false)
        if (preferOffline() && engine != null && offlineReady) {
            try {
                return engine.translate(text, sourceLanguage)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TranslationException) {
                // 端上模型失败（模型损坏/语言不支持）：继续尝试在线后端。
            }
        }
        return online.translate(text, sourceLanguage)
    }
}
