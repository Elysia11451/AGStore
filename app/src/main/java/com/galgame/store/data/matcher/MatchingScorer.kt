package com.galgame.store.data.matcher

import com.galgame.store.data.vndb.VndbCandidate
import kotlin.math.abs
import kotlin.math.roundToInt

/** 一个候选的完整评分结果；证据和冲突都保留给人工确认界面。 */
data class CandidateScore(
    val candidate: VndbCandidate,
    val baseTitleScore: Int,
    val totalScore: Int,
    val evidence: List<String>,
    val conflicts: List<String>,
    val autoEligible: Boolean,
    val matchedProviderTitle: String? = null,
    val matchedVndbTitle: String? = null,
    val titleSimilarity: Double = 0.0,
) {
    val hasConflict: Boolean get() = conflicts.isNotEmpty()
}

/**
 * 候选评分器：0..100。
 *
 * 标题是核心证据；开发会社和发行年份只做辅助加分/冲突降权。
 * 模糊名称最高 94 分，确保「名字像」本身永远不会自动确认。
 */
class MatchingScorer(
    private val config: MatcherConfig = MatcherConfig,
) {

    fun score(provider: ProviderWork, candidate: VndbCandidate): CandidateScore {
        val providerNames = providerNames(provider)
        val candidateNames = candidateNames(candidate)
        var bestExact = false
        var bestBase = 0
        var bestProviderName: String? = null
        var bestCandidateName: String? = null
        var bestSimilarity = 0.0
        var bestEvidence: String? = null
        var bestCategory = ""

        for ((candidateName, category, categoryLabel) in candidateNames) {
            for (providerName in providerNames) {
                if (TitleNormalizer.matchKey(providerName) == TitleNormalizer.matchKey(candidateName)) {
                    if (category > bestBase) {
                        bestBase = category
                        bestExact = true
                        bestProviderName = providerName
                        bestCandidateName = candidateName
                        bestSimilarity = 1.0
                        bestCategory = categoryLabel
                        bestEvidence = "来源标题「" + providerName + "」与 VNDB " + categoryLabel +
                            "「" + candidateName + "」精确匹配"
                    }
                } else {
                    val similarity = TitleNormalizer.similarity(providerName, candidateName)
                    if (similarity <= 0.0) continue
                    val fuzzy = (60.0 + 39.0 * similarity).roundToInt().coerceAtMost(config.let { MatcherConfig.FUZZY_CAP })
                    if (fuzzy > bestBase || (fuzzy == bestBase && similarity > bestSimilarity)) {
                        bestBase = fuzzy
                        bestExact = false
                        bestProviderName = providerName
                        bestCandidateName = candidateName
                        bestSimilarity = similarity
                        bestCategory = "名称相似"
                        bestEvidence = "来源标题「" + providerName + "」与 VNDB 标题「" + candidateName +
                            "」相似度 " + String.format(java.util.Locale.ROOT, "%.2f", similarity)
                    }
                }
            }
        }

        val evidence = mutableListOf<String>()
        val conflicts = mutableListOf<String>()
        if (bestEvidence != null) evidence += bestEvidence
        else evidence += "没有可用的名称证据"

        var total = bestBase

        val developer = provider.developer.trim()
        if (developer.isNotBlank() && candidate.developers.isNotEmpty()) {
            val developerHit = candidate.developers.any { candidateDeveloper ->
                sameDeveloper(developer, candidateDeveloper)
            }
            if (developerHit) {
                total += config.let { MatcherConfig.DEVELOPER_BONUS }
                evidence += "开发会社一致：" + developer
            } else {
                val nearest = candidate.developers.maxOfOrNull { candidateDeveloper ->
                    TitleNormalizer.similarity(developer, candidateDeveloper)
                } ?: 0.0
                if (nearest < 0.45) {
                    total -= config.let { MatcherConfig.DEVELOPER_CONFLICT_PENALTY }
                    conflicts += "开发会社明显不一致：来源「" + developer + "」，VNDB「" +
                        candidate.developers.joinToString(" / ") + "」"
                }
            }
        }

        val providerYear = provider.releasedYear
        val candidateYear = candidate.releaseYear
        if (providerYear != null && candidateYear != null) {
            val diff = abs(providerYear - candidateYear)
            if (diff == 0) {
                total += config.let { MatcherConfig.YEAR_BONUS }
                evidence += "发行年份一致：" + providerYear
            } else if (diff > 1) {
                total -= config.let { MatcherConfig.YEAR_CONFLICT_PENALTY }
                conflicts += "发行年份冲突：来源 " + providerYear + "，VNDB " + candidateYear
            }
        }

        val providerMarkers = editionMarkersOf(provider)
        val candidateMarkers = editionMarkersOf(candidate)
        if (providerMarkers != candidateMarkers) {
            total = minOf(total, config.let { MatcherConfig.EDITION_CONFLICT_CAP })
            conflicts += "续作/重制/版本标记不一致：来源 " + markerText(providerMarkers) +
                "，VNDB " + markerText(candidateMarkers)
        }

        total = total.coerceIn(0, 100)
        val autoEligible = bestExact && bestBase >= config.let { MatcherConfig.AUTO_CONFIRM_SCORE } &&
            conflicts.isEmpty()
        return CandidateScore(
            candidate = candidate,
            baseTitleScore = bestBase,
            totalScore = total,
            evidence = evidence,
            conflicts = conflicts,
            autoEligible = autoEligible,
            matchedProviderTitle = bestProviderName,
            matchedVndbTitle = bestCandidateName,
            titleSimilarity = bestSimilarity,
        )
    }

    /**
     * 显式 VNDB ID 的标题兼容性检查。
     *
     * 只用于发现「来源说 v4，但 VNDB 的 v4 与来源标题完全不像」这种硬冲突；
     * 不会因为标题不同就否定来源给出的 ID（标题可能是改编、译名或版本名）。
     */
    fun titleCompatibility(provider: ProviderWork, candidate: VndbCandidate): Double {
        var best = 0.0
        for (providerName in providerNames(provider)) {
            for (candidateName in candidate.allTitles) {
                best = maxOf(best, TitleNormalizer.similarity(providerName, candidateName))
                if (TitleNormalizer.matchKey(providerName) == TitleNormalizer.matchKey(candidateName)) {
                    return 1.0
                }
            }
        }
        return best
    }

    private fun providerNames(provider: ProviderWork): List<String> =
        (listOf(provider.providerWorkTitle) + listOfNotNull(provider.providerOriginalTitle) + provider.providerAliases)
            .flatMap { raw ->
                val variants = mutableListOf(raw)
                if (raw.contains('|') || raw.contains('｜')) {
                    raw.split('|', '｜').map { it.trim() }.filter { it.isNotBlank() }.forEach(variants::add)
                }
                variants
            }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

    private fun candidateNames(candidate: VndbCandidate): List<Triple<String, Int, String>> {
        val result = mutableListOf<Triple<String, Int, String>>()
        fun add(raw: String?, score: Int, label: String) {
            val text = raw?.trim().orEmpty()
            if (text.isBlank()) return
            if (result.any { it.first == text }) return
            result += Triple(text, score, label)
        }
        add(candidate.title, MatcherConfig.PRIMARY_EXACT_SCORE, "主标题")
        add(candidate.originalTitle, MatcherConfig.OFFICIAL_EXACT_SCORE, "原名")
        candidate.titles.forEach { title ->
            val score = if (title.official) MatcherConfig.OFFICIAL_EXACT_SCORE else MatcherConfig.ALIAS_EXACT_SCORE
            val label = if (title.official) "官方标题" else "多语言标题"
            add(title.title, score, label)
            add(title.latin, score, label)
        }
        candidate.aliases.forEach { add(it, MatcherConfig.ALIAS_EXACT_SCORE, "别名") }
        return result
    }

    private fun editionMarkersOf(provider: ProviderWork): Set<String> =
        (listOfNotNull(provider.providerWorkTitle, provider.providerOriginalTitle) + provider.providerAliases)
            .flatMap { TitleNormalizer.editionMarkers(it) }
            .toSet()

    private fun editionMarkersOf(candidate: VndbCandidate): Set<String> =
        (listOfNotNull(candidate.title, candidate.originalTitle) + candidate.titles.map { it.title })
            .flatMap { TitleNormalizer.editionMarkers(it) }
            .toSet()

    private fun markerText(markers: Set<String>): String =
        if (markers.isEmpty()) "无" else markers.sorted().joinToString(" / ")

    private fun sameDeveloper(left: String, right: String): Boolean {
        val a = companyKey(left)
        val b = companyKey(right)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        return a.length >= 3 && b.length >= 3 && (a.contains(b) || b.contains(a))
    }

    private fun companyKey(raw: String): String {
        var normalized = TitleNormalizer.matchKey(raw)
        listOf("株式会社", "有限会社", "合同会社", "co", "ltd", "inc", "corporation", "company")
            .forEach { normalized = normalized.replace(it, "") }
        return normalized
    }
}
