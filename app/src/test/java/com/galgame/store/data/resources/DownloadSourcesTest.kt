package com.galgame.store.data.resources

import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.PlatformHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadSourcesTest {

    private fun record(
        id: String,
        site: String,
        post: String,
        access: ResourceAccess,
        url: String? = null,
        code: String? = null,
        platform: PlatformHint = PlatformHint.UNKNOWN,
    ) = ResourceRecord(
        id = id,
        workId = "work",
        provider = site,
        providerId = site,
        pageTitle = "post " + post,
        pageUrl = "https://example.com/post/" + post,
        access = access,
        downloadUrl = url.takeIf { access == ResourceAccess.DIRECT },
        shareUrl = url.takeIf { access == ResourceAccess.CLOUD },
        shareCode = code,
        sourceSiteId = site,
        sourceSiteName = site,
        sourceKind = if (site == "official") DownloadSourceKind.OFFICIAL_SITE else DownloadSourceKind.RESOURCE_SITE,
        postId = post,
        postUrl = "https://example.com/post/" + post,
        postTitle = "post " + post,
        platformHint = platform,
    )

    @Test
    fun groupsSitesPostsAndEntriesWithSeparateCounts() {
        val records = listOf(
            record("1", "kun", "p1", ResourceAccess.CLOUD, "https://pan.quark.cn/s/a", "A1", PlatformHint.WINDOWS),
            record("2", "kun", "p1", ResourceAccess.CLOUD, "https://pan.baidu.com/s/b", "B1", PlatformHint.WINDOWS_ANDROID),
            record("3", "kun", "p2", ResourceAccess.CLOUD, "https://pan.quark.cn/s/c", "C1", PlatformHint.ANDROID),
            record("4", "official", "p3", ResourceAccess.DIRECT, "https://example.com/game.apk"),
        )
        val summary = DownloadSourceBuilder.build(records)
        assertEquals(2, summary.siteCount)
        assertEquals(3, summary.postCount)
        assertEquals(4, summary.entryCount)
        assertEquals(4, summary.usableEntryCount)
        val kun = summary.sources.first { it.id == "kun" }
        assertEquals(2, kun.postCount)
        assertEquals(3, kun.entryCount)
        assertEquals(PlatformHint.WINDOWS, kun.posts.first { it.id == "p1" }.platform)
        assertTrue(kun.hasUsableEntry)
    }

    @Test
    fun windowsOnlyPostIsNotFiltered() {
        val summary = DownloadSourceBuilder.build(
            listOf(record("1", "kun", "p1", ResourceAccess.CLOUD, "https://pan.quark.cn/s/a", null, PlatformHint.WINDOWS)),
        )
        assertEquals(1, summary.siteCount)
        assertEquals(1, summary.postCount)
        assertEquals(PlatformHint.WINDOWS, summary.sources.single().posts.single().platform)
    }

    @Test
    fun duplicateUrlInSamePostIsDeduplicated() {
        val records = listOf(
            record("1", "kun", "p1", ResourceAccess.CLOUD, "https://pan.quark.cn/s/a", "A1"),
            record("2", "kun", "p1", ResourceAccess.CLOUD, "https://pan.quark.cn/s/a", "A1"),
        )
        val summary = DownloadSourceBuilder.build(records)
        assertEquals(1, summary.postCount)
        assertEquals(1, summary.entryCount)
    }

    @Test
    fun sourcePageOnlyDoesNotCountAsUsableEntry() {
        val summary = DownloadSourceBuilder.build(
            listOf(record("1", "kun", "p1", ResourceAccess.SOURCE_PAGE, "https://www.kungal.com/galgame/resource/1")),
        )
        assertEquals(1, summary.postCount)
        assertFalse(summary.sources.single().hasUsableEntry)
        assertEquals(0, summary.usableEntryCount)
    }

    @Test
    fun searchGalEntriesKeepTheirSiteLabelsInsideTheGetSheet() {
        val records = listOf(
            record("1", "searchgal-kungal", "post-1", ResourceAccess.SOURCE_PAGE)
                .copy(provider = "SearchGal", providerId = "searchgal", sourceSiteName = "鲲Galgame"),
            record("2", "searchgal-koyso", "post-2", ResourceAccess.DIRECT, "https://koyso.example/game.apk")
                .copy(provider = "SearchGal", providerId = "searchgal", sourceSiteName = "Koyso"),
        )

        val summary = DownloadSourceBuilder.build(records)

        assertEquals(2, summary.siteCount)
        assertEquals(setOf("鲲Galgame", "Koyso"), summary.sources.map { it.name }.toSet())
        assertEquals(1, summary.entryCount)
        assertEquals(2, summary.sources.sumOf { it.totalEntryCount })
    }
}
