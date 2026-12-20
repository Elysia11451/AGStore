package com.galgame.store.data.recommend

import com.galgame.store.data.content.AgeSuitability
import com.galgame.store.data.content.ResourceAvailabilityState
import com.galgame.store.data.content.effectiveAgeSuitability
import com.galgame.store.data.content.resourceAvailabilityOf
import com.galgame.store.data.matcher.MatchStatus
import com.galgame.store.data.matcher.WorkSourceMatch
import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.search.SearchWork
import java.util.Locale

/** 首页推荐卡片的数据，不直接持有 UI 或网络状态。 */
data class HomeRecommendation(
    val workId: String,
    val vndbId: String,
    val title: String,
    val originalTitle: String? = null,
    val developer: String = "",
    val summary: String = "",
    val coverUrl: String? = null,
    val ageSuitability: AgeSuitability = AgeSuitability.ALL_AGES,
    val matchStatus: MatchStatus,
    val matchScore: Int,
    val margin: Int = 0,
    val sources: List<RecommendationSource> = emptyList(),
    val postCount: Int = 0,
    val entryCount: Int = 0,
    val latestAtMillis: Long? = null,
    val resourceAvailability: ResourceAvailabilityState,
    val reasons: List<String> = emptyList(),
)

data class RecommendationSource(
    val siteId: String,
    val siteName: String,
    val postCount: Int,
    val entryCount: Int,
)

/**
 * 首页数据。匹配身份与资源可用性是两个独立维度：
 * - 身份已确认但资源暂时不可用的作品，不进入推荐，但也不会被改成「未匹配」；
 * - 只有 VNDB 资料的作品默认隐藏，用户显式开启后单独列出。
 */
data class HomeFeed(
    val recommendations: List<HomeRecommendation> = emptyList(),
    val metadataOnly: List<SearchWork> = emptyList(),
    val pendingMatchCount: Int = 0,
    val matchedWithoutUsableResourceCount: Int = 0,
    val hiddenMetadataOnlyCount: Int = 0,
    val hiddenAdultCount: Int = 0,
    val hiddenUnconfirmedAgeCount: Int = 0,
) {
    val hasAny: Boolean
        get() = recommendations.isNotEmpty() || metadataOnly.isNotEmpty()
}

/**
 * 首页推荐构建器：纯函数，便于单元测试，也避免把匹配/过滤逻辑写进 Compose。
 *
 * 进入推荐池的条件（全部满足）：
 * 1. 已有 AUTO_CONFIRMED / MANUAL_CONFIRMED 的 VNDB 身份匹配；
 * 2. 有资源帖，并至少有一个可展示的网盘/直链/官方商店入口；
 * 3. 年龄适宜性为 ALL_AGES（成人向和年龄未确认都不进推荐）。
 */
object HomeFeedBuilder {

    fun build(
        works: List<SearchWork>,
        matches: List<WorkSourceMatch>,
        showMetadataOnly: Boolean,
    ): HomeFeed {
        val confirmed = matches.filter { it.matchStatus.isConfirmed && it.vndbId.isNotBlank() }
        val confirmedVndb = confirmed.map { it.vndbId.lowercase(Locale.ROOT) }.toSet()
        val confirmedWorkIds = confirmed.map { it.canonicalWorkId }.toSet()

        var matchedWithoutUsable = 0
        var hiddenMetadataOnly = 0
        var hiddenAdult = 0
        var hiddenUnconfirmedAge = 0
        val metadataOnly = mutableListOf<SearchWork>()
        val candidates = mutableListOf<RankedCandidate>()

        for (work in works) {
            val confirmedForWork = work.vndbId?.lowercase(Locale.ROOT)?.let { it in confirmedVndb } == true ||
                work.id in confirmedWorkIds
            val age = work.effectiveAgeSuitability()
            if (work.resources.isEmpty()) {
                if (confirmedForWork) {
                    matchedWithoutUsable += 1
                } else {
                    val metadataCandidate = work.vndbId?.isNotBlank() == true &&
                        !work.contentRating.equals("nsfw", true) &&
                        age != AgeSuitability.ADULT
                    if (metadataCandidate) {
                        if (showMetadataOnly) metadataOnly += work else hiddenMetadataOnly += 1
                    }
                }
                continue
            }
            if (!confirmedForWork) continue

            val usable = work.resources
                .filter { it.isUsableDownloadEntry && !it.isNsfw }
                .distinctBy { it.entryKey }
            if (usable.isEmpty()) {
                matchedWithoutUsable += 1
                continue
            }
            when (age) {
                AgeSuitability.ADULT -> {
                    hiddenAdult += 1
                    continue
                }

                AgeSuitability.UNKNOWN -> {
                    hiddenUnconfirmedAge += 1
                    continue
                }

                AgeSuitability.ALL_AGES -> Unit
            }
            val match = confirmed
                .filter { candidate ->
                    candidate.canonicalWorkId == work.id ||
                        (work.vndbId != null && candidate.vndbId.equals(work.vndbId, true))
                }
                .sortedWith(
                    compareByDescending<WorkSourceMatch> { it.matchStatus == MatchStatus.MANUAL_CONFIRMED }
                        .thenByDescending { it.confidenceScore },
                )
                .firstOrNull()
            val key = work.vndbId?.lowercase(Locale.ROOT) ?: work.id
            candidates += RankedCandidate(
                key = key,
                work = work,
                usable = usable,
                match = match,
                age = age,
            )
        }

        val recommendations = candidates
            .groupBy { it.key }
            .map { (_, group) -> mergeGroup(group) }
            .sortedWith(
                compareByDescending<HomeRecommendation> { it.matchStatus == MatchStatus.MANUAL_CONFIRMED }
                    .thenByDescending { it.sources.size }
                    .thenByDescending { it.entryCount }
                    .thenByDescending { it.latestAtMillis ?: 0L }
                    .thenBy { it.title.lowercase(Locale.ROOT) },
            )

        return HomeFeed(
            recommendations = recommendations,
            metadataOnly = metadataOnly.sortedBy { it.title.lowercase(Locale.ROOT) },
            pendingMatchCount = matches.count { it.matchStatus == MatchStatus.REVIEW_REQUIRED },
            matchedWithoutUsableResourceCount = matchedWithoutUsable,
            hiddenMetadataOnlyCount = hiddenMetadataOnly,
            hiddenAdultCount = hiddenAdult,
            hiddenUnconfirmedAgeCount = hiddenUnconfirmedAge,
        )
    }

    private data class RankedCandidate(
        val key: String,
        val work: SearchWork,
        val usable: List<ResourceRecord>,
        val match: WorkSourceMatch?,
        val age: AgeSuitability,
    )

    private fun mergeGroup(group: List<RankedCandidate>): HomeRecommendation {
        // 同一 VNDB ID 的多条来源记录在推荐层合并展示；不删除任何作品记录。
        val primary = group.maxWithOrNull(
            compareBy<RankedCandidate> { it.usable.size }
                .thenBy { if (it.work.summarySource?.equals("VNDB", true) == true) 1 else 0 },
        ) ?: group.first()
        val allUsable = group.flatMap { it.usable }
            .distinctBy { it.entryKey }
        val sources = allUsable
            .groupBy { it.effectiveSiteId }
            .map { (siteId, records) ->
                RecommendationSource(
                    siteId = siteId,
                    siteName = records.firstOrNull()?.effectiveSiteName.orEmpty(),
                    postCount = records.map { it.effectivePostId }.distinct().size,
                    entryCount = records.size,
                )
            }
            .sortedWith(compareByDescending<RecommendationSource> { it.entryCount }.thenBy { it.siteName })
        val latest = allUsable.mapNotNull { record ->
            record.resourceUpdatedAtMillis ?: record.postPublishedAtMillis ?: record.updatedAtMillis
        }.maxOrNull()
        val match = group.mapNotNull { it.match }
            .sortedWith(
                compareByDescending<WorkSourceMatch> { it.matchStatus == MatchStatus.MANUAL_CONFIRMED }
                    .thenByDescending { it.confidenceScore },
            )
            .firstOrNull()
        val reasons = buildList {
            match?.let { add("VNDB 身份已确认（" + it.matchStatus.displayName + "，" + it.confidenceScore + " 分）") }
            add("来源 " + sources.size + " 个 · 资源帖 " + allUsable.map { it.effectivePostId }.distinct().size +
                " 个 · 可用入口 " + allUsable.size + " 个")
            add("年龄：" + primary.age.displayName + "（来源标注）")
            if (match?.vndbVotecount != null && match.vndbRating != null) {
                add("VNDB 评分 " + match.vndbRating + " / " + match.vndbVotecount + " 票（不是下载量）")
            }
        }
        val availability = resourceAvailabilityOf(allUsable)
        return HomeRecommendation(
            workId = primary.work.id,
            vndbId = match?.vndbId ?: primary.work.vndbId.orEmpty(),
            title = primary.work.title,
            originalTitle = primary.work.originalTitle,
            developer = primary.work.developer,
            summary = group.firstOrNull { it.work.summary.isNotBlank() }?.work?.summary.orEmpty(),
            coverUrl = group.firstNotNullOfOrNull { it.work.coverUrl },
            ageSuitability = primary.age,
            matchStatus = match?.matchStatus ?: MatchStatus.AUTO_CONFIRMED,
            matchScore = match?.confidenceScore ?: 0,
            margin = match?.margin ?: 0,
            sources = sources,
            postCount = allUsable.map { it.effectivePostId }.distinct().size,
            entryCount = allUsable.size,
            latestAtMillis = latest,
            resourceAvailability = availability,
            reasons = reasons,
        )
    }
}
