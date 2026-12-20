package com.galgame.store.ui

import com.galgame.store.data.SourceAvailability
import com.galgame.store.data.SourceSite
import com.galgame.store.data.VerificationBasis
import com.galgame.store.data.testSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 来源展示文案：不得把「来源方声明」冒充成「我们核验过」。 */
class SourceFormatTest {

    @Test
    fun siteNameOverridesVocabulary() {
        val source = testSource("s1", site = SourceSite.OTHER, siteName = "自建镜像")
        assertEquals("自建镜像", sourceSiteText(source))
    }

    @Test
    fun blankSiteNameFallsBackToVocabulary() {
        val source = testSource("s1", site = SourceSite.DLSITE, siteName = "   ")
        assertEquals("DLsite", sourceSiteText(source))
    }

    @Test
    fun sourceDeclaredVerificationNeverClaimsOurVerification() {
        val text = sourceBasisText(VerificationBasis.SOURCE_DECLARED)
        assertTrue(text.contains("来源方声明已核验"))
        assertTrue("必须明确不是 AG Store 的核验", text.contains("非 AG Store 核验"))
        assertFalse("不能冒充人工核验", text.contains("AG Store 已人工核验"))
    }

    @Test
    fun manualVerificationIsExplicit() {
        assertEquals("AG Store 已人工核验", sourceBasisText(VerificationBasis.MANUAL))
    }

    @Test
    fun httpOnlyNeverImpliesResourceAvailable() {
        val text = sourceBasisText(VerificationBasis.HTTP_ONLY)
        assertTrue(text.contains("仅链接可访问"))
        assertTrue("必须说明不代表资源可用", text.contains("不代表资源可用"))
    }

    @Test
    fun metaIncludesLanguagePlatformAndVersion() {
        val source = testSource(
            "s1",
            languages = listOf("简体中文", "日本語"),
            platforms = listOf("Android"),
            versionLabel = "1.02",
        )
        assertEquals("简体中文 / 日本語 · Android · 版本：1.02", sourceMetaText(source))
    }

    @Test
    fun metaOmitsMissingVersionAndEmptyLists() {
        val source = testSource(
            "s1",
            languages = emptyList(),
            platforms = emptyList(),
            versionLabel = null,
        )
        assertEquals("没有的信息不能编造占位", "", sourceMetaText(source))
        assertFalse(sourceMetaText(source).contains("版本"))
    }

    @Test
    fun checkTimeIsOmittedWhenNotRecorded() {
        assertNull(sourceCheckTimeText(null))
    }

    @Test
    fun checkTimeIsFormattedWhenRecorded() {
        val checkedAt = 1_700_000_000_000L
        val text = sourceCheckTimeText(checkedAt, checkedAt + 60 * 60_000L)
        assertEquals("核验时间：1 小时前", text)
    }

    @Test
    fun availabilityTextIsPlain() {
        assertEquals("可用", sourceAvailabilityText(SourceAvailability.AVAILABLE))
        assertEquals("不可用", sourceAvailabilityText(SourceAvailability.UNAVAILABLE))
        assertEquals("未知", sourceAvailabilityText(SourceAvailability.UNKNOWN))
    }
}
