package com.galgame.store.data.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 语言码归一化的回归测试。
 *
 * 背景：R6.4 首个 APK 真机闪退——TranslationPolicy.TARGET（"zh-Hans"）被直传
 * ML Kit 的 TranslateRemoteModel.Builder，触发其内部主线程回调抛
 * IllegalArgumentException: Model name expected to be matching [a-z]{2,3}_[a-z]{2,3}，
 * 应用启动即崩。所有进入 ML Kit 的语言码都必须经过 [TranslationPolicy.mlKitLanguageOf]。
 */
class MlKitLanguageNormalizationTest {

    @Test
    fun bcp47TagsAreNormalizedToEngineCodes() {
        assertEquals("zh", TranslationPolicy.mlKitLanguageOf("zh-Hans"))
        assertEquals("zh", TranslationPolicy.mlKitLanguageOf("zh_CN"))
        assertEquals("zh", TranslationPolicy.mlKitLanguageOf(" zh "))
        assertEquals("ja", TranslationPolicy.mlKitLanguageOf("ja-JP"))
        assertEquals("en", TranslationPolicy.mlKitLanguageOf("EN"))
        assertEquals("ko", TranslationPolicy.mlKitLanguageOf("ko_KR"))
    }

    @Test
    fun crashRegressionTargetLanguageMustNormalizeToValidMlKitCode() {
        // 闪退根因回归：TARGET 是 BCP-47 标记，绝不能原样进 ML Kit。
        // 归一后必须是 ML Kit 白名单内的语言码。
        val normalized = TranslationPolicy.mlKitLanguageOf(TranslationPolicy.TARGET)
        assertEquals("zh", normalized)
    }

    @Test
    fun unsupportedCodesAreRejectedInsteadOfReachingMlKit() {
        assertNull(TranslationPolicy.mlKitLanguageOf("xx"))
        assertNull(TranslationPolicy.mlKitLanguageOf("not-a-language"))
        assertNull(TranslationPolicy.mlKitLanguageOf(""))
        assertNull(TranslationPolicy.mlKitLanguageOf(null))
        assertNull(TranslationPolicy.mlKitLanguageOf("  "))
    }
}
