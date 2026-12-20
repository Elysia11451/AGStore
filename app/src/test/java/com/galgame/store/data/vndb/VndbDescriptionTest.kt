package com.galgame.store.data.vndb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VndbDescriptionTest {

    @Test
    fun requestFieldsIncludeDescription() {
        assertTrue(VndbClientExtra.FIELDS.contains("description"))
        assertTrue(VndbClientExtra.requestBody("v4").contains("description"))
    }

    @Test
    fun cleanerRemovesUrlTagsButKeepsText() {
        val raw = "CLANNAD 是 [url=https://vndb.org/p11]Key[/url] 制作的视觉小说。"
        assertEquals("CLANNAD 是 Key 制作的视觉小说。", VndbText.clean(raw))
    }

    @Test
    fun cleanerStripsOtherTagsAndEntities() {
        val raw = "[b]简介[/b]：A &amp; B &lt;test&gt;[spoiler]剧透内容[/spoiler]"
        val cleaned = VndbText.clean(raw)!!
        assertTrue(cleaned.contains("简介"))
        assertTrue(cleaned.contains("A & B <test>"))
        assertTrue(cleaned.contains("剧透内容"))
        assertTrue(!cleaned.contains("["))
    }

    @Test
    fun cleanerCollapsesWhitespaceAndTrims() {
        assertEquals("a b c", VndbText.clean("  a\n\n b\t c  "))
    }

    @Test
    fun blankDescriptionBecomesNull() {
        assertNull(VndbText.clean(null))
        assertNull(VndbText.clean("   "))
        assertNull(VndbText.clean("[b][/b]"))
    }

    @Test
    fun longDescriptionIsTruncated() {
        val cleaned = VndbText.clean("字".repeat(2000), limit = 100)!!
        assertEquals(101, cleaned.length)
        assertTrue(cleaned.endsWith("…"))
    }

    @Test
    fun parserMapsDescriptionField() {
        val response = """
            {"results":[{"id":"v4","title":"CLANNAD","description":"[b]Key[/b] 的作品 &amp; 家族故事"}]}
        """.trimIndent()
        val meta = VndbResponseParser.parse(response, "v4")!!
        assertEquals("Key 的作品 & 家族故事", meta.description)
    }

    @Test
    fun parserWithoutDescriptionKeepsNull() {
        val response = """{"results":[{"id":"v4","title":"CLANNAD"}]}"""
        assertNull(VndbResponseParser.parse(response, "v4")!!.description)
    }
}

/** 只读地暴露 FIELDS/requestBody，避免测试为了一个字符串引入网络依赖。 */
private object VndbClientExtra {
    val FIELDS: String get() = HttpVndbApi.FIELDS
    fun requestBody(id: String): String = HttpVndbApi.requestBody(id)
}
