package com.galgame.store.data.vndb

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VndbCandidateParserTest {

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource("vndb/" + name)!!.readText()

    @Test
    fun parsesRealSearchResponseWithTitlesAliasesRatingAndVotes() {
        val candidates = VndbCandidateParser.parse(fixture("search-clannad.json"))
        assertTrue(candidates.size >= 5)
        val clannad = candidates.first { it.vndbId == "v4" }
        assertEquals("CLANNAD", clannad.title)
        assertEquals("ja", clannad.originalLanguage)
        assertEquals(2004, clannad.releaseYear)
        assertTrue(clannad.aliases.contains("团子大家族"))
        assertTrue(clannad.titles.any { it.lang == "ja" && it.main })
        assertTrue((clannad.rating ?: 0.0) > 0.0)
        assertTrue((clannad.votecount ?: 0) > 0)
    }

    @Test
    fun parsesSingleVnWithRomanizedAndOfficialTitles() {
        val candidate = VndbCandidateParser.parse(fixture("vn-v17.json")).single()
        assertEquals("v17", candidate.vndbId)
        assertEquals(84.5, candidate.rating ?: 0.0, 0.001)
        assertEquals(8888, candidate.votecount)
        assertTrue(candidate.aliases.contains("Ever 17"))
        assertTrue(candidate.officialTitles.any { it.contains("Ever17") })
        assertTrue(candidate.allTitles.any { it.contains("时空轮回") })
        assertNotNull(candidate.released)
    }

    @Test
    fun searchRequestAsksForMatchFieldsAndNeverUsesPopularityField() = runBlocking {
        var body = ""
        val poster = object : HttpJsonPoster {
            override suspend fun postJson(url: String, requestBody: String): String {
                body = requestBody
                return fixture("search-clannad.json")
            }
        }
        val api = HttpVndbSearchApi(poster)
        api.search("CLANNAD", limit = 5)
        assertTrue(body.contains("\"search\""))
        assertTrue(body.contains("titles.lang"))
        assertTrue(body.contains("aliases"))
        assertTrue(body.contains("rating"))
        assertTrue(body.contains("votecount"))
        assertTrue(body.contains("\"sort\":\"searchrank\""))
        assertFalse(body.contains("popularity"))
        assertFalse(body.contains("image"))
    }

    @Test
    fun malformedResponseFailsLoudlyInsteadOfReturningEmptyList() {
        val error = runCatching { VndbCandidateParser.parse("{\"nope\":[]}") }.exceptionOrNull()
        assertTrue(error is VndbResponseException)
    }
}
