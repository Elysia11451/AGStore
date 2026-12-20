package com.galgame.store.ui

/** 详情页简介翻译的界面状态；原文永远独立保存，翻译失败只降级，不覆盖原文。 */
sealed interface TranslationUiState {
    /** 尚未请求。 */
    data object Idle : TranslationUiState

    /** 正在翻译；不阻塞详情页其余内容。 */
    data object Loading : TranslationUiState

    /** 原文已经是中文，或没有可翻译的简介。 */
    data object NotNeeded : TranslationUiState

    data class Available(
        val text: String,
        val engine: String,
        val sourceLanguage: String = "",
        val targetLanguage: String = "zh-Hans",
        val fromCache: Boolean = false,
    ) : TranslationUiState

    data class Failed(val message: String) : TranslationUiState
}
