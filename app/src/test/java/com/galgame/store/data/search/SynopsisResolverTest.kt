package com.galgame.store.data.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SynopsisResolverTest {

    @Test
    fun vndbDescriptionWinsOverWorkSummary() {
        val result = SynopsisResolver.resolve(
            workSummary = "鲲站上的作品介绍",
            workSource = "鲲 Galgame",
            vndbDescription = "VNDB 的作品简介正文。",
        )
        assertEquals("VNDB 的作品简介正文。", result.text)
        assertEquals(SynopsisResolver.VNDB, result.source)
        assertTrue(result.fromVndb)
    }

    @Test
    fun fallsBackToWorkLevelSummaryWithItsSource() {
        val result = SynopsisResolver.resolve(
            workSummary = "Key 的视觉小说",
            workSource = "鲲 Galgame",
            vndbDescription = null,
        )
        assertEquals("Key 的视觉小说", result.text)
        assertEquals("鲲 Galgame", result.source)
        assertFalse(result.fromVndb)
    }

    @Test
    fun bothEmptyIsUnavailableAndNeverFabricated() {
        val result = SynopsisResolver.resolve(null, null, "   ")
        assertFalse(result.available)
        assertEquals("", result.text)
        assertEquals(null, result.source)
    }

    @Test
    fun emptyStateTextIsExplicitAndNotAboutDownloads() {
        assertTrue(SynopsisResolver.EMPTY_TEXT.isNotBlank())
        assertEquals("暂时没有可用的作品简介", SynopsisResolver.EMPTY_TEXT)
        listOf("网盘", "解压", "安装", "提取码").forEach { word ->
            assertFalse(SynopsisResolver.EMPTY_TEXT.contains(word))
        }
    }

    @Test
    fun trimsSurroundingWhitespace() {
        val result = SynopsisResolver.resolve(
            workSummary = "  作品介绍  ",
            workSource = " 鲲 Galgame ",
            vndbDescription = null,
        )
        assertEquals("作品介绍", result.text)
        assertEquals("鲲 Galgame", result.source)
    }

    @Test
    fun blankWorkSummaryFallsThroughToEmptyState() {
        val result = SynopsisResolver.resolve("   ", "鲲 Galgame", null)
        assertFalse(result.available)
    }
}
