package com.galgame.store.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 来源匹配规则：
 * - 明确身份（人工 workId / VNDB ID）才能 confirmed；
 * - 标题精确 / 模糊匹配只产生候选，绝不自动确认；
 * - 匹配失败不删除来源；
 * - 匹配可信度与资源可用状态互不影响。
 */
class SourceMatcherTest {

    private val games = listOf(
        testGame(
            id = "g1",
            title = "星屑信箱",
            aliases = listOf("星屑メールボックス", "Hoshikuzu Letter"),
            vndbId = "v17",
        ),
        testGame(id = "g2", title = "潮汐玻璃", vndbId = "v18"),
    )

    private fun resolve(vararg sources: SourceRecord): List<SourceRecord> =
        SourceMatcher.resolve(games, sources.toList())

    @Test
    fun manualWorkIdIsConfirmed() {
        val source = resolve(testSource("s1", workId = "g1")).single()
        assertEquals("g1", source.workId)
        assertEquals(MatchMethod.MANUAL, source.matchMethod)
        assertEquals(MatchConfidence.CONFIRMED, source.matchConfidence)
        assertTrue(source.candidateWorkIds.isEmpty())
    }

    @Test
    fun manualMappingWinsOverConflictingVndbId() {
        val source = resolve(
            testSource("s1", workId = "g1", vndbId = "v18", matchMethod = MatchMethod.MANUAL),
        ).single()
        assertEquals("人工映射优先", "g1", source.workId)
        assertEquals(MatchMethod.MANUAL, source.matchMethod)
        assertEquals(MatchConfidence.CONFIRMED, source.matchConfidence)
    }

    @Test
    fun declaredVndbIdConfirmsWork() {
        val source = resolve(testSource("s1", vndbId = " V17 ")).single()
        assertEquals("g1", source.workId)
        assertEquals(MatchMethod.VNDB_ID, source.matchMethod)
        assertEquals(MatchConfidence.CONFIRMED, source.matchConfidence)
    }

    @Test
    fun ambiguousVndbIdOnlyProducesCandidates() {
        val duplicated = games + listOf(
            testGame(id = "g3", title = "重复身份 A", vndbId = "v99"),
            testGame(id = "g4", title = "重复身份 B", vndbId = "v99"),
        )
        val source = SourceMatcher.resolve(
            duplicated,
            listOf(testSource("s1", vndbId = "v99")),
        ).single()

        assertNull("身份不唯一时不能自动关联", source.workId)
        assertEquals(MatchMethod.VNDB_ID, source.matchMethod)
        assertEquals(MatchConfidence.CANDIDATE, source.matchConfidence)
        assertEquals(listOf("g3", "g4"), source.candidateWorkIds)
    }

    @Test
    fun exactTitleOnlyProducesCandidate() {
        val source = resolve(testSource("s1", pageTitle = "星屑信箱")).single()
        assertNull("标题精确匹配也不能自动确认", source.workId)
        assertEquals(MatchMethod.TITLE_EXACT, source.matchMethod)
        assertEquals(MatchConfidence.CANDIDATE, source.matchConfidence)
        assertEquals(listOf("g1"), source.candidateWorkIds)
    }

    @Test
    fun exactAliasOnlyProducesCandidate() {
        val source = resolve(testSource("s1", pageTitle = "星屑メールボックス")).single()
        assertNull(source.workId)
        assertEquals(MatchMethod.TITLE_EXACT, source.matchMethod)
        assertEquals(MatchConfidence.CANDIDATE, source.matchConfidence)
        assertEquals(listOf("g1"), source.candidateWorkIds)
    }

    @Test
    fun fuzzyTitleOnlyProducesCandidate() {
        val source = resolve(testSource("s1", pageTitle = "星屑信箱 全年齢版")).single()
        assertNull("模糊匹配绝不能自动确认", source.workId)
        assertEquals(MatchMethod.TITLE_FUZZY, source.matchMethod)
        assertEquals(MatchConfidence.CANDIDATE, source.matchConfidence)
        assertEquals(listOf("g1"), source.candidateWorkIds)
    }

    @Test
    fun unrelatedTitleKeepsSourceUnmatched() {
        val source = resolve(testSource("s1", pageTitle = "完全无关的页面标题")).single()
        assertNull(source.workId)
        assertEquals(MatchMethod.NONE, source.matchMethod)
        assertEquals(MatchConfidence.NONE, source.matchConfidence)
        assertTrue(source.candidateWorkIds.isEmpty())
    }

    @Test
    fun unmatchedSourceIsRetained() {
        val sources = resolve(
            testSource("s1", pageTitle = "完全无关的页面标题"),
            testSource("s2", pageTitle = "另一个无关页面"),
        )
        assertEquals(2, sources.size)
        assertEquals(listOf("s1", "s2"), sources.map { it.id })
    }

    @Test
    fun vndbIdMissFallsBackToTitleCandidate() {
        val source = resolve(testSource("s1", vndbId = "v999", pageTitle = "潮汐玻璃")).single()
        assertNull(source.workId)
        assertEquals(MatchMethod.TITLE_EXACT, source.matchMethod)
        assertEquals(MatchConfidence.CANDIDATE, source.matchConfidence)
        assertEquals(listOf("g2"), source.candidateWorkIds)
    }

    @Test
    fun availabilityIsIndependentFromMatchConfidence() {
        val confirmed = resolve(
            testSource(
                "s1",
                vndbId = "v17",
                availability = SourceAvailability.AVAILABLE,
                verificationBasis = VerificationBasis.MANUAL,
            ),
        ).single()
        assertEquals("匹配可信度不能改写可用状态", SourceAvailability.AVAILABLE, confirmed.availability)
        assertEquals(MatchConfidence.CONFIRMED, confirmed.matchConfidence)

        val unmatched = resolve(
            testSource(
                "s2",
                pageTitle = "完全无关的页面标题",
                availability = SourceAvailability.UNAVAILABLE,
            ),
        ).single()
        assertEquals(SourceAvailability.UNAVAILABLE, unmatched.availability)
        assertEquals(MatchConfidence.NONE, unmatched.matchConfidence)
    }

    @Test
    fun resolutionIsIdempotent() {
        val first = resolve(testSource("s1", vndbId = "v17")).single()
        val second = SourceMatcher.resolve(games, listOf(first)).single()
        assertEquals(first, second)
    }

    @Test
    fun confirmedAlwaysHasWorkIdAndCandidateNeverDoes() {
        val resolved = resolve(
            testSource("s1", workId = "g1"),
            testSource("s2", vndbId = "v18"),
            testSource("s3", pageTitle = "星屑信箱"),
            testSource("s4", pageTitle = "完全无关的页面标题"),
        )
        resolved.forEach { source ->
            when (source.matchConfidence) {
                MatchConfidence.CONFIRMED -> assertNotNull(source.id + " confirmed 必须有 workId", source.workId)
                MatchConfidence.CANDIDATE -> assertNull(source.id + " candidate 不能带 workId", source.workId)
                MatchConfidence.NONE -> assertNull(source.workId)
            }
        }
    }
}
