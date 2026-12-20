package com.galgame.store.data.vndb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VndbResponseParserTest {

    @Test
    fun parsesFullResponse() {
        val metadata = VndbResponseParser.parse(SAMPLE_VNDB_RESPONSE, "v10")
        assertEquals("v10", metadata?.vndbId)
        assertEquals("narcissu", metadata?.title)
        assertEquals(listOf("ナルキッソス", "ナルキ"), metadata?.aliases)
        assertEquals("ja", metadata?.originalLanguage)
        assertEquals("2005-08-02", metadata?.released)
        assertEquals(listOf("ja", "en"), metadata?.languages)
        assertEquals(listOf("win", "and"), metadata?.platforms)
        assertEquals(listOf("Stage-nana", "Regista Co.,Ltd."), metadata?.developers)
    }

    @Test
    fun missingOptionalFieldsBecomeNullAndEmpty() {
        val metadata = VndbResponseParser.parse(
            """{"results":[{"id":"v10","title":"narcissu"}]}""",
            "v10",
        )
        assertEquals("v10", metadata?.vndbId)
        assertNull(metadata?.originalTitle)
        assertNull(metadata?.released)
        assertTrue(metadata?.aliases?.isEmpty() == true)
        assertTrue(metadata?.languages?.isEmpty() == true)
        assertTrue(metadata?.platforms?.isEmpty() == true)
        assertTrue(metadata?.developers?.isEmpty() == true)
    }

    @Test
    fun emptyResultsMeanIdDoesNotExist() {
        assertNull(VndbResponseParser.parse("""{"results":[]}""", "v999999"))
    }

    @Test
    fun malformedJsonThrowsResponseException() {
        assertThrows(VndbResponseException::class.java) {
            VndbResponseParser.parse("{ not json", "v10")
        }
    }

    @Test
    fun mismatchedIdThrowsResponseException() {
        assertThrows(VndbResponseException::class.java) {
            VndbResponseParser.parse(SAMPLE_VNDB_RESPONSE, "v34")
        }
    }

    @Test
    fun blankTitleThrowsResponseException() {
        assertThrows(VndbResponseException::class.java) {
            VndbResponseParser.parse("""{"results":[{"id":"v10","title":"  "}]}""", "v10")
        }
    }

    @Test
    fun blankListEntriesAndDuplicatesAreCleaned() {
        val metadata = VndbResponseParser.parse(
            """
            {"results":[{"id":"v10","title":"narcissu",
              "aliases":["a","a"," "],
              "languages":["ja","ja",""],
              "platforms":["win","win"],
              "developers":[{"name":"Key"},{"name":"Key"},{"name":" "}]}]}
            """.trimIndent(),
            "v10",
        )
        assertEquals(listOf("a"), metadata?.aliases)
        assertEquals(listOf("ja"), metadata?.languages)
        assertEquals(listOf("win"), metadata?.platforms)
        assertEquals(listOf("Key"), metadata?.developers)
    }

    @Test
    fun partialReleaseDateIsPreserved() {
        val metadata = VndbResponseParser.parse(
            """{"results":[{"id":"v10","title":"narcissu","released":"2005"}]}""",
            "v10",
        )
        assertEquals("2005", metadata?.released)
    }
}
