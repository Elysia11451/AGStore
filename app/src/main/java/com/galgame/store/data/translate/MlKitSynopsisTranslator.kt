package com.galgame.store.data.translate

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * ML Kit 离线翻译引擎（需求书第十四节首选实现）。
 *
 * 特性：
 * - 端上翻译，不上传简介文本；
 * - 语言模型按需下载：只有用户启用翻译后才下载，默认可限制 Wi-Fi；
 * - 模型没下载完成/下载失败时抛 [TranslationException]，界面降级显示原文；
 * - 翻译失败绝不编造译文。
 */
class MlKitSynopsisTranslator(
    private val models: MlKitModelManager = MlKitModelManager(),
) : SynopsisTranslationEngine {
    override val engineId: String = "mlkit-zh"
    override val requiresModelDownload: Boolean = true

    /** 目标语言模型已下载即可视为可用；源语言模型缺失时 translate 内按需补下载。 */
    override suspend fun isReady(): Boolean = runCatching {
        // 必须用 TranslateLanguage.CHINESE（"zh"），不能传 TranslationPolicy.TARGET（"zh-Hans"）：
        // ML Kit 模型接口只接受自己的语言码，非法值会在主线程回调里抛异常导致闪退。
        models.isDownloaded(TranslateLanguage.CHINESE)
    }.getOrDefault(false)

    override suspend fun translate(text: String, sourceLanguage: String?): TranslationResult {
        val sourceCode = TranslationPolicy.detectSourceLanguage(text, sourceLanguage)
        if (sourceCode == "zh") {
            // 已经是中文：不需要翻译。调用方本应先用 TranslationPolicy 过滤，这里防御性返回。
            throw TranslationException("简介已是中文，无需翻译。")
        }
        val sourceLang = translateLanguageOf(sourceCode)
        val targetLang = TranslateLanguage.CHINESE
        models.ensureDownloaded(sourceLang, TranslateLanguage.CHINESE)
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceLang)
            .setTargetLanguage(targetLang)
            .build()
        val translator = Translation.getClient(options)
        return try {
            val translated = translator.translate(text).await("ML Kit 翻译失败")
            if (translated.isNullOrBlank()) throw TranslationException("ML Kit 翻译结果为空。")
            TranslationResult(translated, engineId)
        } finally {
            translator.close()
        }
    }

    private fun translateLanguageOf(code: String): String = when (code) {
        "ja" -> TranslateLanguage.JAPANESE
        "en" -> TranslateLanguage.ENGLISH
        "ko" -> TranslateLanguage.KOREAN
        "ru" -> TranslateLanguage.RUSSIAN
        "fr" -> TranslateLanguage.FRENCH
        "de" -> TranslateLanguage.GERMAN
        "es" -> TranslateLanguage.SPANISH
        "it" -> TranslateLanguage.ITALIAN
        "pt" -> TranslateLanguage.PORTUGUESE
        else -> TranslateLanguage.ENGLISH
    }
}

/** 模型下载状态；界面据此提示「下载模型 / 下载中 / 已下载」。 */
enum class ModelDownloadState { NOT_DOWNLOADED, DOWNLOADING, DOWNLOADED }

/**
 * ML Kit 语言模型管理：查看已下载模型、按需下载、删除。
 *
 * 下载偏好 Wi-Fi 由 [requireWifiProvider] 决定（设置页开关，默认开）。
 * 公开 API 不提供字节级进度，界面用状态（下载中/已下载）如实展示，不伪造进度数字。
 */
class MlKitModelManager(
    private val requireWifiProvider: () -> Boolean = { true },
) {
    private val manager: RemoteModelManager = RemoteModelManager.getInstance()

    private fun modelOf(language: String): TranslateRemoteModel =
        TranslateRemoteModel.Builder(requireLanguage(language)).build()

    /**
     * 语言码统一归一 + 校验。
     *
     * 非法语言码一旦进入 ML Kit，会在其内部主线程回调抛 IllegalArgumentException 直接闪退，
     * 所以在本层拦下（抛 [TranslationException]，调用方降级显示原文），绝不透传。
     */
    private fun requireLanguage(language: String): String =
        TranslationPolicy.mlKitLanguageOf(language)
            ?: throw TranslationException("不支持的离线翻译语言：" + language)

    suspend fun isDownloaded(language: String): Boolean =
        manager.isModelDownloaded(modelOf(language)).await("查询语言模型状态失败") == true

    suspend fun downloadedModels(): List<String> = runCatching {
        manager.getDownloadedModels(TranslateRemoteModel::class.java)
            .await("查询已下载语言模型失败")
            ?.mapNotNull { it.language }
            ?.distinct()
            .orEmpty()
    }.getOrDefault(emptyList())

    suspend fun ensureDownloaded(vararg languages: String) {
        for (language in languages) {
            if (!isDownloaded(language)) downloadModel(language)
        }
    }

    /** 下载指定语言模型；失败抛 [TranslationException]（不静默吞掉）。 */
    suspend fun downloadModel(language: String) {
        val source = requireLanguage(language)
        val translator = Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(source)
                .setTargetLanguage(TranslateLanguage.CHINESE)
                .build(),
        )
        try {
            val conditions = DownloadConditions.Builder().apply {
                if (requireWifiProvider()) requireWifi()
            }.build()
            translator.downloadModelIfNeeded(conditions).await("ML Kit 语言模型下载失败")
        } finally {
            translator.close()
        }
    }

    suspend fun deleteModel(language: String): Boolean {
        val result = manager.deleteDownloadedModel(modelOf(language)).await("删除语言模型失败")
        return result != null
    }
}

/** Task 协程化：成功恢复结果，失败抛 [TranslationException]。 */
private suspend fun <T> Task<T>.await(action: String): T? =
    suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { e ->
            cont.resumeWithException(TranslationException("$action：" + (e?.message ?: "未知错误"), e))
        }
    }
