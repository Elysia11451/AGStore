package com.galgame.store.ui

import com.galgame.store.data.vndb.testMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VndbFormatTest {

    private val metadata = testMetadata()

    @Test
    fun mapsKnownLanguageCodes() {
        assertEquals("日语", vndbLanguageText("ja"))
        assertEquals("简体中文", vndbLanguageText("zh-Hans"))
        assertEquals("繁体中文", vndbLanguageText("zh-Hant"))
    }

    @Test
    fun unknownLanguageFallsBackToCode() {
        assertEquals("xx", vndbLanguageText("xx"))
        assertEquals("", vndbLanguageText(null))
    }

    @Test
    fun mapsKnownPlatformCodes() {
        assertEquals("Windows", vndbPlatformText("win"))
        assertEquals("Android", vndbPlatformText("and"))
        assertEquals("Nintendo Switch", vndbPlatformText("swi"))
    }

    @Test
    fun joinsLanguagesAndPlatformsWithoutDuplicates() {
        assertEquals("日语 / 英语", vndbLanguagesText(listOf("ja", "en", "ja")))
        assertEquals("Windows / Android", vndbPlatformsText(listOf("win", "and")))
    }

    @Test
    fun joinsDevelopers() {
        assertEquals("Key / VisualArts", vndbDevelopersText(listOf("Key", "VisualArts", "Key")))
    }

    @Test
    fun statusTextDistinguishesCachedFreshAndFailure() {
        assertEquals("VNDB 缓存资料", vndbStatusText(VndbUiState.Cached(metadata, 1)))
        assertEquals("VNDB 最新资料", vndbStatusText(VndbUiState.Fresh(metadata, 1)))
        assertEquals("VNDB 获取失败", vndbStatusText(VndbUiState.Failed("x")))
        assertEquals("VNDB 未找到该 ID", vndbStatusText(VndbUiState.Invalid("x")))
        assertEquals("未关联 VNDB", vndbStatusText(VndbUiState.NotLinked))
        assertEquals("正在从 VNDB 获取…", vndbStatusText(VndbUiState.Loading()))
        assertEquals("尚未加载", vndbStatusText(VndbUiState.Idle))
    }

    @Test
    fun missingFetchTimeIsNotFaked() {
        assertNull(vndbFetchedAtText(null))
        assertNull(vndbFetchedAtText(0L))
    }

    @Test
    fun realFetchTimeIsShown() {
        val text = vndbFetchedAtText(1_700_000_000_000L, nowMillis = 1_700_000_000_000L)
        assertTrue(text != null && text.startsWith("资料获取时间："))
        assertTrue(text!!.contains("刚刚"))
        assertNull("没有发行日期就不显示", vndbReleaseText(null))
        assertEquals("2005-08-02", vndbReleaseText("2005-08-02"))
    }
}
