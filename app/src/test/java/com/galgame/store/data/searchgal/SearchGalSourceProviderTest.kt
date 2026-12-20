package com.galgame.store.data.searchgal

import com.galgame.store.data.matcher.TitleNormalizer
import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.rules.RuleAccess
import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.rules.SourceRuleType
import com.galgame.store.data.search.RuleHttpClient
import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.ProviderCapability
import com.galgame.store.data.sources.SourceVerification
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SearchGal 聚合：一个作品只返回一个 SearchWork，站点全部保留在 resources，
 * 获取弹层才能按 sourceSiteName 分组。
 */
class SearchGalSourceProviderTest {

    private data class Call(
        val url: String,
        val method: String,
        val body: String?,
        val contentType: String,
    )

    private class FakeHttp(
        private val responder: suspend (Call) -> String,
    ) : RuleHttpClient {
        val calls = mutableListOf<Call>()
        override suspend fun request(
            url: String,
            method: String,
            body: String?,
            timeoutMillis: Int,
            contentType: String,
        ): String {
            val call = Call(url, method, body, contentType)
            calls += call
            return responder(call)
        }
    }

    private fun rule(fallbacks: List<String> = emptyList()) = SourceRule(
        id = "searchgal",
        name = "SearchGal 聚合资源",
        type = SourceRuleType.SEARCHGAL_API,
        sourceUrl = "https://searchgal.top/",
        searchUrlTemplate = "https://primary.test/gal",
        fallbackSearchUrls = fallbacks,
        searchMethod = "POST",
        searchBodyTemplate = "game={query}",
        access = RuleAccess.SOURCE_PAGE,
        timeoutMillis = 25_000,
        cacheTtlSeconds = 900,
        maxResults = 20,
        capabilities = listOf(ProviderCapability.DOWNLOAD),
        sourceKind = DownloadSourceKind.RESOURCE_SITE,
        multiWork = true,
        contentRating = "sfw",
        verification = SourceVerification.VERIFIED,
    )

    @Test
    fun sameWorkAcrossSitesBecomesOneWorkWithAllSiteLabels() = runBlocking {
        val response = listOf(
            """{"total":3}""",
            """{"result":{"name":"鲲Galgame","tags":["NoReq"],"items":[{"name":"千恋＊万花","url":"https://kungal.example/galgame/15"}]}}""",
            """{"result":{"name":"真红小站","tags":["NoReq"],"items":[{"name":"千恋万花(城彩修正).7z","url":"https://shinnku.example/files/foo.7z"}]}}""",
            """{"result":{"name":"未知云盘","tags":["NoReq","SuDrive"],"items":[{"name":"千恋万花 角色歌.zip","url":"https://cloud.example/song.zip"}]}}""",
            """{"done":true}""",
        ).joinToString("\n")
        val http = FakeHttp { response }
        val provider = SearchGalSourceProvider(http, now = { 1_000L })

        val result = provider.search(rule(), "千恋万花")

        assertEquals(1, result.size)
        val work = result.single()
        assertEquals("千恋万花", TitleNormalizer.matchKey(work.title))
        assertEquals(2, work.resources.size)
        assertEquals(setOf("鲲Galgame", "真红小站"), work.resources.map { it.sourceSiteName }.toSet())
        assertEquals(
            setOf(ResourceAccess.SOURCE_PAGE, ResourceAccess.DIRECT),
            work.resources.map { it.access }.toSet(),
        )
        assertTrue(work.resources.all { it.provider == "SearchGal" })
        assertTrue(work.resources.all { it.availability.name == "UNKNOWN" })

        val call = http.calls.single()
        assertEquals("POST", call.method)
        assertEquals("game=%E5%8D%83%E6%81%8B%E4%B8%87%E8%8A%B1", call.body)
        assertEquals("application/x-www-form-urlencoded; charset=utf-8", call.contentType)
    }

    @Test
    fun messyFileNamesStillMergeIntoTheWork() = runBlocking {
        val response = listOf(
            """{"result":{"name":"站点A","tags":["NoReq"],"items":[{"name":"【官中】【汉化】千恋＊万花／千恋万花／Senren＊Banka","url":"https://a.example/game/1"}]}}""",
            """{"result":{"name":"站点B","tags":["NoReq"],"items":[{"name":"[YUZUSOFT] 千恋*万花【Steam官方中文】.rar","url":"https://b.example/files/a.rar"}]}}""",
            """{"result":{"name":"站点C","tags":["NoReq"],"items":[{"name":"千恋万花 steam edition (files).zip","url":"https://c.example/files/b.zip"},{"name":"千恋万花 汉化补丁.zip","url":"https://c.example/files/patch.zip"}]}}""",
            """{"result":{"name":"站点D","tags":["NoReq"],"items":[{"name":"千恋万花(城彩修正).7z","url":"https://d.example/files/c.7z"}]}}""",
            """{"result":{"name":"站点E","tags":["NoReq"],"items":[{"name":"[Yuzu-Soft] 千恋＊万花  千恋＊万花 汉化硬盘版 [落樱X城彩学园汉化组].rar","url":"https://e.example/files/d.rar"}]}}""",
        ).joinToString("\n")
        val provider = SearchGalSourceProvider(FakeHttp { response }, now = { 1_000L })

        val result = provider.search(rule(), "千恋万花")

        assertEquals(1, result.size)
        assertEquals(5, result.single().resources.size)
        assertEquals(
            setOf("站点A", "站点B", "站点C", "站点D", "站点E"),
            result.single().resources.map { it.sourceSiteName }.toSet(),
        )
    }

    @Test
    fun primaryFailureFallsBackToSecondInstance() = runBlocking {
        val http = FakeHttp { call ->
            if (call.url.contains("primary.test")) {
                throw java.io.IOException("HTTP 503")
            }
            """{"result":{"name":"备用站点","items":[{"name":"CLANNAD","url":"https://backup.example/game/1"}]}}"""
        }
        val provider = SearchGalSourceProvider(http, now = { 1_000L })

        val result = provider.search(
            rule(fallbacks = listOf("https://fallback.test/gal")),
            "CLANNAD",
        )

        assertEquals(1, result.size)
        assertEquals("备用站点", result.single().resources.single().sourceSiteName)
        assertEquals(
            listOf("https://primary.test/gal", "https://fallback.test/gal"),
            http.calls.map { it.url },
        )
        assertTrue(http.calls.all { it.method == "POST" })
        assertTrue(http.calls.all { it.contentType.startsWith("application/x-www-form-urlencoded") })
    }
}
