package com.galgame.store.data.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchAliasMergeTest {

    @Test
    fun ddlcChineseEnglishAndAcronymMergeIntoOneWork() {
        val chinese = SearchWork(
            id = "remote-cn", title = "心跳文学部", aliases = listOf("Doki Doki Literature Club", "DDLC"),
            pageUrl = "https://www.kungal.com/galgame/148", externalId = "148", sourceName = "鲲 Galgame",
        )
        val english = SearchWork(
            id = "remote-en", title = "Doki Doki Literature Club",
            pageUrl = "https://vndb.org/v14777", externalId = "v14777", sourceName = "VNDB",
        )
        val merged = SearchMerge.merge(listOf(chinese, english))
        assertEquals(1, merged.size)
        assertEquals(listOf("鲲 Galgame", "VNDB"), merged.single().sourceNames)
    }

    @Test
    fun acronymMatchesFullEnglishTitle() {
        val work = SearchWork(
            id = "remote-en", title = "Doki Doki Literature Club",
            pageUrl = "https://vndb.org/v14777", externalId = "v14777", sourceName = "VNDB",
        )
        assertTrue(work.matches("DDLC"))
        assertTrue(work.matches("doki doki"))
    }

    @Test
    fun aliasSearchMatchesChineseAndOriginalTitle() {
        val work = SearchWork(
            id = "remote-cn", title = "心跳文学部", originalTitle = "Doki Doki Literature Club!",
            aliases = listOf("DDLC"), pageUrl = "https://example.com", externalId = "1", sourceName = "A",
        )
        assertTrue(work.matches("心跳文学部"))
        assertTrue(work.matches("Doki Doki"))
    }

    @Test
    fun knownCanonicalIdSurvivesNewAliasSource() {
        val first = SearchWork(
            id = "remote-1", title = "Same Work", pageUrl = "https://a", externalId = "1", sourceName = "A",
        )
        val merged = SearchMerge.merge(listOf(first))
        val canonical = merged.single().id
        val second = first.copy(
            id = "remote-2", sourceName = "B", pageUrl = "https://b",
            aliases = listOf("Another Name"),
        )
        val known = mapOf("title:samework" to canonical)
        val again = SearchMerge.merge(merged + second, known)
        assertEquals(canonical, again.single().id)
    }
}
