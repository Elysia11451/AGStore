package com.galgame.store.data.matcher

import com.galgame.store.data.vndb.VndbCandidate
import com.galgame.store.data.vndb.VndbTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchingScorerTest {

    private val scorer = MatchingScorer()

    private fun provider(
        title: String,
        aliases: List<String> = emptyList(),
        developer: String = "",
        year: Int? = null,
    ) = ProviderWork(
        providerId = "kun",
        providerWorkId = "86",
        providerWorkTitle = title,
        providerAliases = aliases,
        developer = developer,
        releasedYear = year,
        pageUrl = "https://www.kungal.com/galgame/86",
    )

    private fun candidate(
        id: String = "v4",
        title: String,
        originalTitle: String? = null,
        aliases: List<String> = emptyList(),
        titles: List<VndbTitle> = emptyList(),
        developers: List<String> = emptyList(),
        released: String? = null,
    ) = VndbCandidate(
        vndbId = id,
        title = title,
        originalTitle = originalTitle,
        aliases = aliases,
        titles = titles,
        developers = developers,
        released = released,
    )

    @Test
    fun pipeSeparatedChineseTranslationDoesNotBlockExactTitleMatch() {
        val score = scorer.score(
            provider("CLANNAD | 克兰纳德"),
            candidate(title = "CLANNAD"),
        )
        assertEquals(98, score.totalScore)
        assertTrue(score.autoEligible)
    }

    @Test
    fun uniquePrimaryTitleExactMatchScores98AndIsAutoEligible() {
        val score = scorer.score(provider("CLANNAD"), candidate(title = "CLANNAD"))
        assertEquals(98, score.totalScore)
        assertTrue(score.autoEligible)
        assertTrue(score.conflicts.isEmpty())
    }

    @Test
    fun officialTitleAndAliasExactMatchesHaveLowerBaseScores() {
        val official = scorer.score(
            provider("クラナド"),
            candidate(title = "CLANNAD", originalTitle = "クラナド"),
        )
        assertEquals(97, official.totalScore)

        val alias = scorer.score(
            provider("团子大家族"),
            candidate(title = "CLANNAD", aliases = listOf("团子大家族")),
        )
        assertEquals(96, alias.totalScore)
        assertTrue(alias.autoEligible)
    }

    @Test
    fun developerAndYearOnlyAdjustWhenTitleEvidenceExists() {
        val matched = scorer.score(
            provider("CLANNAD", developer = "Key", year = 2004),
            candidate(title = "CLANNAD", developers = listOf("Key"), released = "2004-04-28"),
        )
        assertEquals(100, matched.totalScore)
        assertTrue(matched.evidence.any { it.contains("开发会社一致") })
        assertTrue(matched.evidence.any { it.contains("发行年份一致") })
    }

    @Test
    fun developerConflictBlocksAutoConfirmationEvenIfTitleIsExact() {
        val score = scorer.score(
            provider("CLANNAD", developer = "Key"),
            candidate(title = "CLANNAD", developers = listOf("TYPE-MOON")),
        )
        assertEquals(88, score.totalScore)
        assertFalse(score.autoEligible)
        assertTrue(score.conflicts.any { it.contains("开发会社") })
    }

    @Test
    fun yearConflictIsPenalized() {
        val score = scorer.score(
            provider("CLANNAD", year = 2004),
            candidate(title = "CLANNAD", released = "2014-01-01"),
        )
        assertEquals(90, score.totalScore)
        assertFalse(score.autoEligible)
        assertTrue(score.conflicts.any { it.contains("发行年份") })
    }

    @Test
    fun sequelOrRemakeMarkerConflictCapsScoreAtReviewRange() {
        val score = scorer.score(
            provider("CLANNAD"),
            candidate(title = "CLANNAD After Story"),
        )
        assertTrue(score.totalScore <= MatcherConfig.EDITION_CONFLICT_CAP)
        assertFalse(score.autoEligible)
        assertTrue(score.conflicts.any { it.contains("续作") || it.contains("重制") })
    }

    @Test
    fun fuzzySimilarityNeverAutoConfirms() {
        val score = scorer.score(
            provider("Clannad"),
            candidate(title = "Clannad Another Story"),
        )
        assertFalse(score.autoEligible)
        assertTrue(score.baseTitleScore < MatcherConfig.AUTO_CONFIRM_SCORE)
        assertTrue(score.totalScore < MatcherConfig.AUTO_CONFIRM_SCORE)
    }

    @Test
    fun conflictingVndbTitlesWithSameAliasStayAmbiguousAtMatcherLevel() {
        // 评分器只负责单个候选；同分别名由 Matcher 的 margin 规则处理。
        val first = scorer.score(
            provider("团子大家族"),
            candidate(id = "v4", title = "CLANNAD", aliases = listOf("团子大家族")),
        )
        val second = scorer.score(
            provider("团子大家族"),
            candidate(id = "v999", title = "别的作品", aliases = listOf("团子大家族")),
        )
        assertEquals(first.totalScore, second.totalScore)
    }
}
