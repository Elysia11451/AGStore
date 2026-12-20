package com.galgame.store.data.kun

import com.galgame.store.data.resources.DownloadSourceBuilder
import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.rules.RuleAccess
import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.rules.SourceRuleType
import com.galgame.store.data.sources.PlatformHint
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KunSourceProviderTest {

    private fun rule() = SourceRule(
        id = "kun",
        name = "鲲 Galgame",
        type = SourceRuleType.KUN_API,
        sourceUrl = "https://www.kungal.com",
        searchUrlTemplate = "https://www.kungal.com/api/v1/search/works?q={query}",
        access = RuleAccess.CLOUD,
        maxResults = 3,
    )

    private fun post(
        id: String,
        platforms: List<String>,
        runtimes: List<String> = emptyList(),
        title: String = "资源帖 " + id,
    ) = KunResourcePost(
        id = id,
        title = title,
        platforms = platforms,
        runtimes = runtimes,
        languages = listOf("zh-cn"),
        sizeLabel = "4.03 GB",
        providerNames = listOf("夸克网盘"),
        contentText = "CLANNAD 合集，PC 与安卓版本",
        createdAtMillis = 1_700_000_000_000L,
    )

    private fun work() = KunWork(
        id = "86",
        displayName = "クラナド",
        localized = mapOf("en" to "CLANNAD", "zh-Hans" to "克兰纳德"),
        aliases = listOf("CLANNAD", "团子大家族"),
        coverUrl = "https://image.kungal.iloveren.link/a.webp",
        vndbId = "v4",
        platforms = listOf("win", "and"),
        pageUrl = "https://www.kungal.com/galgame/86",
        summary = "Key 的视觉小说",
        developer = "Key",
        releaseDate = "2004-04-28",
    )

    private class FakeApi(
        private val work: KunWork,
        private val posts: List<KunResourcePost>,
        private val reveals: Map<String, KunDownloadReveal>,
    ) : KunApi {
        override suspend fun searchWorks(query: String, limit: Int): List<KunWork> = listOf(work)
        override suspend fun workDetail(workId: String): KunWork = work
        override suspend fun resources(workId: String, page: Int, limit: Int): KunResourcePage =
            KunResourcePage(posts, posts.size)
        override suspend fun reveal(resourceId: String): KunDownloadReveal =
            reveals[resourceId] ?: throw IllegalStateException("reveal failed")
    }

    @Test
    fun mixedPlatformPostKeepsAllShareLinksAndNeverFiltersWindows() = runBlocking {
        val api = FakeApi(
            work(),
            listOf(
                post("43463", listOf("win", "and"), listOf("native-win")),
                post("43464", listOf("win"), listOf("native-win")),
            ),
            mapOf(
                "43463" to KunDownloadReveal(
                    listOf("https://pan.quark.cn/s/aaa", "https://pan.baidu.com/s/bbb"),
                    extractionCode = "AB12",
                ),
                "43464" to KunDownloadReveal(listOf("https://pan.quark.cn/s/ccc"), extractionCode = "CD34"),
            ),
        )
        val works = KunSourceProvider(api, now = { 100L }).search(rule(), "CLANNAD")
        assertEquals(1, works.size)
        val result = works.single()
        assertEquals(3, result.resources.size)
        assertEquals(setOf(PlatformHint.WINDOWS_ANDROID, PlatformHint.WINDOWS), result.resources.map { it.platformHint }.toSet())
        assertEquals("AB12", result.resources.first { it.postId == "43463" }.shareCode)
        assertEquals(2, result.resources.count { it.postId == "43463" })
        assertEquals(1, result.resources.count { it.postId == "43464" })
        assertTrue(result.aliases.contains("克兰纳德"))
        assertEquals("v4", result.vndbId)
        assertEquals(2004, result.releaseYear)
    }

    @Test
    fun revealFailureKeepsSourcePageInsteadOfDroppingSource() = runBlocking {
        val api = FakeApi(work(), listOf(post("1", listOf("win"))), emptyMap())
        val works = KunSourceProvider(api, now = { 100L }).search(rule(), "CLANNAD")
        val records = works.single().resources
        assertEquals(1, records.size)
        assertEquals(ResourceAccess.SOURCE_PAGE, records.single().access)
        assertTrue(records.single().note!!.contains("保留来源页"))
        val summary = DownloadSourceBuilder.build(records)
        assertEquals(1, summary.siteCount)
        assertEquals(1, summary.postCount)
        assertEquals(0, summary.usableEntryCount)
    }

    @Test
    fun onlyApkExtensionBecomesDirectDownload() = runBlocking {
        val api = FakeApi(
            work(),
            listOf(post("1", listOf("and"))),
            mapOf(
                "1" to KunDownloadReveal(
                    listOf(
                        "https://example.com/game.apk",
                        "https://pan.quark.cn/s/abc",
                        "https://example.com/game.zip",
                    ),
                ),
            ),
        )
        val records = KunSourceProvider(api, now = { 1L }).search(rule(), "CLANNAD").single().resources
        assertEquals(ResourceAccess.DIRECT, records.first { it.shareUrl == null && it.downloadUrl?.endsWith(".apk") == true }.access)
        assertTrue(records.any { it.access == ResourceAccess.CLOUD })
        assertFalse(records.any { it.access == ResourceAccess.DIRECT && it.downloadUrl?.endsWith(".zip") == true })
    }

    @Test
    fun localizedNamesAndAliasesFeedCanonicalMatching() = runBlocking {
        val api = FakeApi(
            work(),
            listOf(post("1", listOf("and"))),
            mapOf("1" to KunDownloadReveal(listOf("https://pan.quark.cn/s/abc"))),
        )
        val result = KunSourceProvider(api, now = { 1L }).search(rule(), "CLANNAD").single()
        assertTrue(result.aliases.contains("クラナド"))
        assertTrue(result.aliases.contains("CLANNAD"))
        assertTrue(result.aliases.contains("克兰纳德"))
        assertTrue(result.matches("克兰纳德"))
        assertEquals("v4", result.vndbId)
    }
}
