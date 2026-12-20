package com.galgame.store.data.recommend

import com.galgame.store.data.content.AgeSuitability
import com.galgame.store.data.matcher.MatchStatus
import com.galgame.store.data.matcher.WorkSourceMatch
import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.resources.ResourceContentRating
import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.search.SearchWork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeedBuilderTest {

    private fun record(
        site: String = "kun",
        post: String = "1",
        access: ResourceAccess = ResourceAccess.CLOUD,
    ) = ResourceRecord(
        id = site + "-" + post,
        workId = "",
        provider = site,
        providerId = site,
        pageTitle = "资源 " + post,
        pageUrl = "https://example.com/" + site + "/" + post,
        access = access,
        shareUrl = if (access == ResourceAccess.CLOUD) "https://pan.quark.cn/s/" + post else null,
        contentRating = ResourceContentRating.SFW,
        sourceSiteId = site,
        sourceSiteName = site,
        postId = post,
        postUrl = "https://example.com/" + site + "/" + post,
        postTitle = "资源 " + post,
    )

    private fun work(
        id: String,
        vndbId: String?,
        age: AgeSuitability,
        resources: List<ResourceRecord>,
        title: String = id,
    ) = SearchWork(
        id = id,
        title = title,
        vndbId = vndbId,
        pageUrl = "https://example.com/" + id,
        externalId = id,
        sourceName = "测试来源",
        ageSuitability = age,
        ageSuitabilitySource = "测试标注",
        contentRating = if (age == AgeSuitability.ADULT) "nsfw" else "sfw",
        resources = resources,
    )

    private fun match(
        work: SearchWork,
        status: MatchStatus = MatchStatus.AUTO_CONFIRMED,
    ) = WorkSourceMatch(
        id = "match-" + work.id,
        canonicalWorkId = work.id,
        vndbId = work.vndbId.orEmpty(),
        providerId = "kun",
        providerWorkId = work.id,
        confidenceScore = if (status == MatchStatus.MANUAL_CONFIRMED) 100 else 98,
        matchStatus = status,
        margin = 100,
    )

    @Test
    fun onlyConfirmedUsableAllAgesWorksEnterRecommendations() {
        val recommended = work("rec", "v4", AgeSuitability.ALL_AGES, listOf(record()))
        val adult = work("adult", "v5", AgeSuitability.ADULT, listOf(record()))
        val unknownAge = work("unknown", "v6", AgeSuitability.UNKNOWN, listOf(record()))
        val unmatched = work("unmatched", "v7", AgeSuitability.ALL_AGES, listOf(record()))
        val noResources = work("meta", "v8", AgeSuitability.ALL_AGES, emptyList())
        val metadataOnly = work("vndb-only", "v9", AgeSuitability.UNKNOWN, emptyList())

        val feed = HomeFeedBuilder.build(
            works = listOf(recommended, adult, unknownAge, unmatched, noResources, metadataOnly),
            matches = listOf(
                match(recommended),
                match(adult),
                match(unknownAge),
                match(noResources),
            ),
            showMetadataOnly = false,
        )

        assertEquals(listOf("rec"), feed.recommendations.map { it.workId })
        assertEquals(1, feed.hiddenAdultCount)
        assertEquals(1, feed.hiddenUnconfirmedAgeCount)
        assertEquals(1, feed.matchedWithoutUsableResourceCount)
        assertEquals(1, feed.hiddenMetadataOnlyCount)
        assertTrue(feed.metadataOnly.isEmpty())
    }

    @Test
    fun metadataOnlyWorksAreShownOnlyWhenSettingIsOn() {
        val metadataOnly = work("vndb-only", "v9", AgeSuitability.UNKNOWN, emptyList())
        val hidden = HomeFeedBuilder.build(listOf(metadataOnly), emptyList(), showMetadataOnly = false)
        assertEquals(1, hidden.hiddenMetadataOnlyCount)
        assertTrue(hidden.metadataOnly.isEmpty())

        val shown = HomeFeedBuilder.build(listOf(metadataOnly), emptyList(), showMetadataOnly = true)
        assertEquals(0, shown.hiddenMetadataOnlyCount)
        assertEquals(listOf("vndb-only"), shown.metadataOnly.map { it.id })
    }

    @Test
    fun sourcePageOnlyDoesNotMasqueradeAsUsableResource() {
        val work = work(
            "page-only",
            "v4",
            AgeSuitability.ALL_AGES,
            listOf(record(access = ResourceAccess.SOURCE_PAGE)),
        )
        val feed = HomeFeedBuilder.build(listOf(work), listOf(match(work)), showMetadataOnly = false)
        assertTrue(feed.recommendations.isEmpty())
        assertEquals(1, feed.matchedWithoutUsableResourceCount)
    }

    @Test
    fun manualConfirmationSortsBeforeAutomatic() {
        val auto = work(
            "auto",
            "v4",
            AgeSuitability.ALL_AGES,
            listOf(record("kun", "1"), record("letmoe", "2")),
        )
        val manual = work(
            "manual",
            "v5",
            AgeSuitability.ALL_AGES,
            listOf(record("kun", "3")),
        )
        val feed = HomeFeedBuilder.build(
            works = listOf(auto, manual),
            matches = listOf(match(auto), match(manual, MatchStatus.MANUAL_CONFIRMED)),
            showMetadataOnly = false,
        )
        assertEquals(listOf("manual", "auto"), feed.recommendations.map { it.workId })
    }

    @Test
    fun multipleSourcesAndPostsAreAggregated() {
        val work = work(
            "multi",
            "v4",
            AgeSuitability.ALL_AGES,
            listOf(
                record("kun", "1"),
                record("kun", "2"),
                record("letmoe", "3"),
            ),
        )
        val feed = HomeFeedBuilder.build(listOf(work), listOf(match(work)), showMetadataOnly = false)
        val recommendation = feed.recommendations.single()
        assertEquals(2, recommendation.sources.size)
        assertEquals(3, recommendation.postCount)
        assertEquals(3, recommendation.entryCount)
        assertEquals(2, recommendation.sources.first { it.siteId == "kun" }.postCount)
    }

    @Test
    fun confirmedButNoResourceDoesNotEnterRecommendationButStaysCounted() {
        val work = work("no-res", "v4", AgeSuitability.ALL_AGES, emptyList())
        val feed = HomeFeedBuilder.build(listOf(work), listOf(match(work)), showMetadataOnly = false)
        assertTrue(feed.recommendations.isEmpty())
        assertEquals(1, feed.matchedWithoutUsableResourceCount)
    }

    @Test
    fun pendingMatchCountIsIndependentOfRecommendationAvailability() {
        val work = work("pending", "v4", AgeSuitability.ALL_AGES, listOf(record()))
        val feed = HomeFeedBuilder.build(
            listOf(work),
            listOf(match(work, MatchStatus.REVIEW_REQUIRED)),
            showMetadataOnly = false,
        )
        assertTrue(feed.recommendations.isEmpty())
        assertEquals(1, feed.pendingMatchCount)
    }
}
