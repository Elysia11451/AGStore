package com.galgame.store.data.matcher

import com.galgame.store.data.vndb.VndbCandidate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MatcherStoreTest {

    @Test
    fun stateRoundTripsWithEvidenceAndManualDecision() {
        val dir = Files.createTempDirectory("matcher-store").toFile()
        try {
            val file = File(dir, "matcher.json")
            val store = MatcherStore(file)
            val match = WorkSourceMatch(
                id = "match-1",
                canonicalWorkId = "work:abc",
                vndbId = "v4",
                providerId = "kun",
                providerWorkId = "86",
                confidenceScore = 100,
                matchStatus = MatchStatus.MANUAL_CONFIRMED,
                matchedEvidence = listOf("来源提供 VNDB ID", "人工确认"),
                createdAt = 10L,
                updatedAt = 20L,
                confirmedAt = 20L,
                margin = 100,
                candidateVndbIds = listOf("v4"),
                candidateVndbTitle = "CLANNAD",
                providerWorkTitle = "CLANNAD 汉化版",
                vndbRating = 84.5,
                vndbVotecount = 8814,
            )
            val state = MatcherState(
                updatedAtMillis = 20L,
                matches = listOf(match),
                providerWorks = listOf(
                    ProviderWork(
                        providerId = "kun",
                        providerWorkId = "86",
                        providerWorkTitle = "CLANNAD 汉化版",
                        pageUrl = "https://www.kungal.com/galgame/86",
                        canonicalWorkId = "work:abc",
                    ),
                ),
            )
            assertTrue(store.save(state))
            val loaded = store.load()
            assertEquals(1, loaded.matches.size)
            assertEquals(MatchStatus.MANUAL_CONFIRMED, loaded.matches.single().matchStatus)
            assertEquals(listOf("来源提供 VNDB ID", "人工确认"), loaded.matches.single().matchedEvidence)
            assertEquals(84.5, loaded.matches.single().vndbRating ?: 0.0, 0.001)
            assertEquals("86", loaded.providerWorks.single().providerWorkId)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun confirmAndRejectProduceManualStatusesThatRerunCannotOverwrite() = runBlocking {
        val matcher = WorkMatcher(vndb = null, delayMillis = {})
        val review = WorkSourceMatch(
            id = "match-1",
            canonicalWorkId = "work:abc",
            vndbId = "v4",
            providerId = "kun",
            providerWorkId = "86",
            confidenceScore = 90,
            matchStatus = MatchStatus.REVIEW_REQUIRED,
            candidateVndbIds = listOf("v4"),
        )
        val state = MatcherState(matches = listOf(review))
        val confirmed = matcher.confirmMatch("match-1", state, atMillis = 42L)
        assertEquals(MatchStatus.MANUAL_CONFIRMED, confirmed.matches.single().matchStatus)
        assertEquals(42L, confirmed.matches.single().confirmedAt)
        assertEquals(MatcherConfig.AUTO_CONFIRM_SCORE, confirmed.matches.single().confidenceScore)

        val rejected = matcher.rejectMatch("match-1", state, atMillis = 43L)
        assertEquals(MatchStatus.REJECTED, rejected.matches.single().matchStatus)
        assertEquals(null, rejected.matches.single().confirmedAt)
    }
}
