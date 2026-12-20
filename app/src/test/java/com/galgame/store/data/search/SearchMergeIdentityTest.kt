package com.galgame.store.data.search

import com.galgame.store.data.content.AgeSuitability
import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.resources.ResourceRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMergeIdentityTest {

    private fun record(id: String) = ResourceRecord(
        id = id,
        workId = "",
        provider = "鲲 Galgame",
        providerId = "kun",
        pageTitle = "CLANNAD 资源",
        pageUrl = "https://example.com/" + id,
        access = ResourceAccess.CLOUD,
        shareUrl = "https://pan.quark.cn/s/" + id,
        sourceSiteId = "kun",
        sourceSiteName = "鲲 Galgame",
        postId = id,
        postUrl = "https://example.com/" + id,
    )

    private fun work(
        id: String,
        title: String,
        vndbId: String? = null,
        resources: List<ResourceRecord> = emptyList(),
        age: AgeSuitability = AgeSuitability.UNKNOWN,
        summary: String = "",
        sourceName: String = "测试来源",
    ) = SearchWork(
        id = id,
        title = title,
        summary = summary,
        summarySource = if (summary.isNotBlank()) sourceName else null,
        pageUrl = "https://example.com/" + id,
        externalId = id,
        sourceName = sourceName,
        vndbId = vndbId,
        ageSuitability = age,
        contentRating = if (age == AgeSuitability.ADULT) "nsfw" else "sfw",
        resources = resources,
    )

    @Test
    fun differentVndbIdsNeverMergeEvenWhenTitlesAreIdentical() {
        val first = work("vndb:v4", "CLANNAD", vndbId = "v4")
        val second = work("vndb:v999", "CLANNAD", vndbId = "v999")
        val merged = SearchMerge.merge(listOf(first, second))
        assertEquals(2, merged.size)
    }

    @Test
    fun titleMergesWhenOnlyOneSideHasVndbId() {
        val provider = work("work:provider", "CLANNAD", resources = listOf(record("1")))
        val vndb = work("vndb:v4", "CLANNAD", vndbId = "v4")
        val merged = SearchMerge.merge(listOf(provider, vndb)).single()
        assertEquals("v4", merged.vndbId)
        assertEquals(1, merged.resources.size)
    }

    @Test
    fun sameVndbIdMergesProviderAndMetadataWithoutDeletingResources() {
        val provider = work(
            "work:provider",
            "CLANNAD",
            vndbId = "v4",
            resources = listOf(record("1")),
            age = AgeSuitability.ALL_AGES,
        )
        val vndb = work("vndb:v4", "CLANNAD", vndbId = "v4", summary = "VNDB 简介", sourceName = "VNDB")
        val merged = SearchMerge.merge(listOf(provider, vndb)).single()
        assertEquals("v4", merged.vndbId)
        assertEquals(1, merged.resources.size)
        assertEquals("VNDB 简介", merged.summary)
        assertEquals(AgeSuitability.ALL_AGES, merged.ageSuitability)
    }

    @Test
    fun knownProviderCanonicalIdSurvivesVndbMetadataMerge() {
        val provider = work(
            "work:provider",
            "CLANNAD",
            vndbId = "v4",
            resources = listOf(record("1")),
        )
        val vndb = work("vndb:v4", "CLANNAD", vndbId = "v4")
        val knownIds = mapOf(
            "title:clannad" to "work:provider",
            "vndb:v4" to "work:provider",
        )
        val merged = SearchMerge.merge(listOf(provider, vndb), knownIds).single()
        assertEquals("work:provider", merged.id)
        assertEquals("work:provider", merged.resources.single().workId)
    }

    @Test
    fun knownProviderIdSurvivesWhenOneSideHasVndbId() {
        val provider = work("work:abc", "CLANNAD", resources = listOf(record("1")))
        val vndb = work("remote-v4", "CLANNAD", vndbId = "v4")
        val merged = SearchMerge.merge(
            listOf(provider, vndb),
            mapOf("title:clannad" to "work:abc"),
        ).single()
        assertEquals("work:abc", merged.id)
        assertEquals("v4", merged.vndbId)
        assertTrue(merged.resources.isNotEmpty())
    }

    @Test
    fun adultSignalWinsOverAnotherSourceSfw() {
        val provider = work(
            "work:provider",
            "CLANNAD",
            vndbId = "v4",
            resources = listOf(record("1")),
            age = AgeSuitability.ADULT,
        )
        val vndb = work("vndb:v4", "CLANNAD", vndbId = "v4", age = AgeSuitability.UNKNOWN)
        val merged = SearchMerge.merge(listOf(provider, vndb)).single()
        assertEquals(AgeSuitability.ADULT, merged.ageSuitability)
        assertEquals("nsfw", merged.contentRating)
    }

    @Test
    fun unknownAgeDoesNotBecomeAllAgesWithoutExplicitSignal() {
        val provider = work("work:provider", "CLANNAD", vndbId = "v4", resources = listOf(record("1")))
        val vndb = work("vndb:v4", "CLANNAD", vndbId = "v4")
        val merged = SearchMerge.merge(listOf(provider, vndb)).single()
        assertEquals(AgeSuitability.UNKNOWN, merged.ageSuitability)
    }

    @Test
    fun resourceMergeKeepsSourceIdentityAndPostIdentity() {
        val provider = work("work:provider", "CLANNAD", vndbId = "v4", resources = listOf(record("1")))
        val vndb = work("vndb:v4", "CLANNAD", vndbId = "v4")
        val merged = SearchMerge.merge(listOf(provider, vndb)).single()
        val resource = merged.resources.single()
        assertEquals("kun", resource.effectiveSiteId)
        assertEquals("1", resource.effectivePostId)
        assertTrue(resource.isUsableDownloadEntry)
    }

    @Test
    fun metadataAliasMergesSearchGalSiteIntoOneWorkAndKeepsSiteLabel() {
        val metadata = work("nextmoe", "千恋＊万花", sourceName = "NextMoe")
            .copy(aliases = listOf("Senren*Banka"))
        val searchGal = work(
            "searchgal",
            "Senren*Banka",
            resources = listOf(
                record("1").copy(
                    provider = "SearchGal",
                    providerId = "searchgal",
                    sourceSiteId = "searchgal-koyso",
                    sourceSiteName = "Koyso",
                ),
            ),
            sourceName = "SearchGal 聚合资源",
        )

        val merged = SearchMerge.merge(listOf(metadata, searchGal)).single()

        assertEquals(1, merged.resources.size)
        assertEquals("Koyso", merged.resources.single().sourceSiteName)
        assertTrue(merged.allSourceNames.contains("SearchGal 聚合资源"))
    }
}
