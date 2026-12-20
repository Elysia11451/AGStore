package com.galgame.store.data.matcher

import com.galgame.store.data.content.AgeSuitability
import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.resources.ResourceContentRating
import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.search.SearchWork
import com.galgame.store.data.vndb.VndbCandidate
import com.galgame.store.data.vndb.VndbSearchApi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class WorkMatcherTest {

    private class FakeVndb(
        private val searchResults: Map<String, List<VndbCandidate>> = emptyMap(),
        private val byId: Map<String, VndbCandidate> = emptyMap(),
        private val fail: Boolean = false,
    ) : VndbSearchApi {
        override suspend fun search(query: String, limit: Int): List<VndbCandidate> {
            if (fail) throw IOException("offline")
            return searchResults[query].orEmpty()
        }

        override suspend fun fetch(vndbId: String): VndbCandidate? {
            if (fail) throw IOException("offline")
            return byId[vndbId]
        }
    }

    private fun record(
        provider: String = "kun",
        siteName: String = "鲲 Galgame",
        postId: String = "43463",
        access: ResourceAccess = ResourceAccess.CLOUD,
    ) = ResourceRecord(
        id = provider + "-" + postId,
        workId = "",
        provider = siteName,
        providerId = provider,
        pageTitle = "CLANNAD 资源帖",
        pageUrl = "https://example.com/" + postId,
        access = access,
        shareUrl = if (access == ResourceAccess.CLOUD) "https://pan.quark.cn/s/abc" else null,
        contentRating = ResourceContentRating.SFW,
        sourceSiteId = provider,
        sourceSiteName = siteName,
        postId = postId,
        postUrl = "https://example.com/" + postId,
        postTitle = "CLANNAD 资源帖",
    )

    private fun work(
        id: String = "work:clannad",
        title: String = "CLANNAD",
        vndbId: String? = null,
        aliases: List<String> = emptyList(),
        developer: String = "Key",
        releaseYear: Int? = 2004,
        resources: List<ResourceRecord> = listOf(record()),
        sourceExternalIds: Map<String, String> = mapOf("鲲 Galgame" to "86"),
    ) = SearchWork(
        id = id,
        title = title,
        aliases = aliases,
        developer = developer,
        releaseYear = releaseYear,
        ageSuitability = AgeSuitability.ALL_AGES,
        pageUrl = "https://www.kungal.com/galgame/86",
        externalId = sourceExternalIds.values.firstOrNull().orEmpty(),
        sourceName = "鲲 Galgame",
        sourceExternalIds = sourceExternalIds,
        vndbId = vndbId,
        resources = resources,
    )

    private fun candidate(
        id: String = "v4",
        title: String = "CLANNAD",
        developer: String = "Key",
        released: String? = "2004-04-28",
        aliases: List<String> = emptyList(),
    ) = VndbCandidate(
        vndbId = id,
        title = title,
        aliases = aliases,
        developers = if (developer.isBlank()) emptyList() else listOf(developer),
        released = released,
    )

    private fun matcher(api: VndbSearchApi) = WorkMatcher(
        vndb = api,
        delayMillis = {},
    )

    @Test
    fun explicitVndbIdIsConfirmedAndVerifiedAgainstMetadata() = runBlocking {
        val result = matcher(
            FakeVndb(byId = mapOf("v4" to candidate())),
        ).match(listOf(work(vndbId = "v4")), MatcherState(), network = true)

        val match = result.state.matches.single()
        assertEquals(MatchStatus.AUTO_CONFIRMED, match.matchStatus)
        assertEquals(100, match.confidenceScore)
        assertEquals("v4", match.vndbId)
        assertTrue(match.matchedEvidence.any { it.contains("核对通过") })
        assertEquals("v4", result.works.single().vndbId)
    }

    @Test
    fun explicitVndbIdWorksOfflineWithoutLosingIdentity() = runBlocking {
        val result = matcher(FakeVndb()).match(listOf(work(vndbId = "v4")), MatcherState(), network = false)
        val match = result.state.matches.single()
        assertEquals(MatchStatus.AUTO_CONFIRMED, match.matchStatus)
        assertEquals("v4", match.vndbId)
        assertTrue(match.matchedEvidence.any { it.contains("格式校验") })
    }

    @Test
    fun uniqueExactTitleIsAutomaticallyConfirmed() = runBlocking {
        val result = matcher(
            FakeVndb(searchResults = mapOf("CLANNAD" to listOf(candidate()))),
        ).match(listOf(work()), MatcherState(), network = true)

        val match = result.state.matches.single()
        assertEquals(MatchStatus.AUTO_CONFIRMED, match.matchStatus)
        assertEquals(100, match.confidenceScore)
        assertEquals("v4", match.vndbId)
        assertEquals("v4", result.works.single().vndbId)
    }

    @Test
    fun twoExactCandidatesWithTinyMarginGoToReview() = runBlocking {
        val result = matcher(
            FakeVndb(
                searchResults = mapOf(
                    "CLANNAD" to listOf(candidate("v4"), candidate("v999")),
                ),
            ),
        ).match(listOf(work()), MatcherState(), network = true)

        val match = result.state.matches.single()
        assertEquals(MatchStatus.REVIEW_REQUIRED, match.matchStatus)
        assertEquals(0, match.margin)
        assertEquals(2, match.candidateVndbIds.size)
    }

    @Test
    fun weakCandidateStaysUnmatched() = runBlocking {
        val result = matcher(
            FakeVndb(searchResults = mapOf("CLANNAD" to listOf(candidate(title = "Kanon")))),
        ).match(listOf(work()), MatcherState(), network = true)

        val match = result.state.matches.single()
        assertEquals(MatchStatus.UNMATCHED, match.matchStatus)
        assertEquals("", match.vndbId)
        assertTrue(match.matchedEvidence.any { it.contains("低于") })
    }

    @Test
    fun manualRejectionIsNeverOverwrittenByAutomaticMatch() = runBlocking {
        val rejected = WorkSourceMatch(
            id = matchIdOf("kun", "86"),
            canonicalWorkId = "work:clannad",
            vndbId = "v4",
            providerId = "kun",
            providerWorkId = "86",
            confidenceScore = 98,
            matchStatus = MatchStatus.REJECTED,
            matchedEvidence = listOf("人工拒绝"),
            createdAt = 1L,
            updatedAt = 1L,
        )
        val result = matcher(
            FakeVndb(byId = mapOf("v4" to candidate())),
        ).match(
            listOf(work(vndbId = "v4")),
            MatcherState(matches = listOf(rejected)),
            network = true,
        )

        val match = result.state.matches.single()
        assertEquals(MatchStatus.REJECTED, match.matchStatus)
        assertEquals(1L, match.updatedAt)
    }

    @Test
    fun manualConfirmationSurvivesAlgorithmRerun() = runBlocking {
        val confirmed = WorkSourceMatch(
            id = matchIdOf("kun", "86"),
            canonicalWorkId = "work:clannad",
            vndbId = "v4",
            providerId = "kun",
            providerWorkId = "86",
            confidenceScore = 100,
            matchStatus = MatchStatus.MANUAL_CONFIRMED,
            matchedEvidence = listOf("人工确认"),
            createdAt = 1L,
            updatedAt = 1L,
            confirmedAt = 2L,
        )
        val result = matcher(
            FakeVndb(searchResults = mapOf("CLANNAD" to listOf(candidate(title = "Kanon")))),
        ).match(
            listOf(work()),
            MatcherState(matches = listOf(confirmed)),
            network = true,
        )

        val match = result.state.matches.single()
        assertEquals(MatchStatus.MANUAL_CONFIRMED, match.matchStatus)
        assertEquals("v4", match.vndbId)
    }

    @Test
    fun providerWorkIdFallsBackToNormalizedPageUrlWhenNoStableIdExists() = runBlocking {
        val github = work(
            id = "work:github",
            title = "One Manga Day",
            resources = listOf(
                record(
                    provider = "github-search",
                    siteName = "GitHub 仓库搜索",
                    postId = "release-1",
                    access = ResourceAccess.DIRECT,
                ),
            ),
            sourceExternalIds = emptyMap(),
        ).copy(pageUrl = "https://GitHub.com/Example/Repo/?tab=readme")
        val result = matcher(FakeVndb()).match(listOf(github), MatcherState(), network = false)
        val provider = result.state.providerWorks.single()
        assertEquals("normalized_url", provider.stableIdSource)
        assertEquals("https://github.com/Example/Repo", provider.providerWorkId)
    }

    @Test
    fun multipleProvidersCanMatchTheSameCanonicalWork() = runBlocking {
        val multi = work(
            resources = listOf(
                record(provider = "kun", siteName = "鲲 Galgame", postId = "1"),
                record(provider = "letmoe", siteName = "LetMoe 公开接口", postId = "2"),
            ),
            sourceExternalIds = mapOf("鲲 Galgame" to "86", "LetMoe 公开接口" to "lm-86"),
        )
        val result = matcher(
            FakeVndb(searchResults = mapOf("CLANNAD" to listOf(candidate()))),
        ).match(listOf(multi), MatcherState(), network = true)

        assertEquals(2, result.state.providerWorks.size)
        assertEquals(2, result.state.matches.size)
        assertTrue(result.state.matches.all { it.matchStatus == MatchStatus.AUTO_CONFIRMED })
        assertTrue(result.state.matches.all { it.vndbId == "v4" })
    }

    @Test
    fun transientNetworkFailureKeepsPreviouslyConfirmedMatch() = runBlocking {
        val old = WorkSourceMatch(
            id = matchIdOf("kun", "86"),
            canonicalWorkId = "work:clannad",
            vndbId = "v4",
            providerId = "kun",
            providerWorkId = "86",
            confidenceScore = 98,
            matchStatus = MatchStatus.AUTO_CONFIRMED,
            matchedEvidence = listOf("旧结果"),
            createdAt = 1L,
            updatedAt = 1L,
        )
        val result = matcher(FakeVndb(fail = true)).match(
            listOf(work()),
            MatcherState(matches = listOf(old)),
            network = true,
        )
        val match = result.state.matches.single()
        assertEquals(MatchStatus.AUTO_CONFIRMED, match.matchStatus)
        assertEquals("v4", match.vndbId)
        assertTrue(result.stats.degraded)
    }

    @Test
    fun explicitIdThatVndbDoesNotKnowGoesToReview() = runBlocking {
        val result = matcher(FakeVndb(byId = emptyMap())).match(
            listOf(work(vndbId = "v999")),
            MatcherState(),
            network = true,
        )
        val match = result.state.matches.single()
        assertEquals(MatchStatus.REVIEW_REQUIRED, match.matchStatus)
        assertTrue(match.matchedEvidence.any { it.contains("未找到") })
    }

    @Test
    fun explicitIdWithCompletelyDifferentVndbTitleGoesToReview() = runBlocking {
        val result = matcher(
            FakeVndb(byId = mapOf("v4" to candidate(title = "Steins;Gate"))),
        ).match(listOf(work(vndbId = "v4")), MatcherState(), network = true)
        val match = result.state.matches.single()
        assertEquals(MatchStatus.REVIEW_REQUIRED, match.matchStatus)
        assertTrue(match.matchedEvidence.any { it.contains("差异过大") })
    }

    @Test
    fun unmatchedMatchStillRecordsCandidateForManualInspection() = runBlocking {
        val result = matcher(
            FakeVndb(searchResults = mapOf("CLANNAD" to listOf(candidate(title = "Kanon")))),
        ).match(listOf(work()), MatcherState(), network = true)
        val match = result.state.matches.single()
        assertEquals(MatchStatus.UNMATCHED, match.matchStatus)
        assertFalse(match.candidateVndbIds.isEmpty())
        assertNotNull(match.providerWorkTitle)
    }
}
