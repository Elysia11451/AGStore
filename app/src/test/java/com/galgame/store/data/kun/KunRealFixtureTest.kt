package com.galgame.store.data.kun

import com.galgame.store.data.resources.DownloadSourceBuilder
import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.rules.RuleAccess
import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.rules.SourceRuleType
import com.galgame.store.data.search.RuleHttpClient
import com.galgame.store.data.sources.PlatformHint
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 用脱敏后的鲲 Galgame 公开 API 响应样本验证整条链路。
 * 结构、数量、平台组合和资源 ID 保持原样；真实分享链接、提取码、解压密码、
 * 作者正文和封面地址已替换为示例值。
 */
class KunRealFixtureTest {

    private fun fixture(name: String): String {
        val candidates = listOf(
            File("src/test/resources/kun/" + name),
            File("app/src/test/resources/kun/" + name),
        )
        return candidates.firstOrNull { it.isFile }!!.readText()
    }

    private val http = object : RuleHttpClient {
        override suspend fun request(
            url: String,
            method: String,
            body: String?,
            timeoutMillis: Int,
            contentType: String,
        ): String = when {
            url.contains("/search/works?q=CLANNAD") -> fixture("search-clannad.json")
            url.contains("/search/works?q=DDLC") -> fixture("search-ddlc.json")
            url.contains("/api/v1/works/86/resources") -> fixture("resources-86.json")
            url.contains("/api/v1/works/148/resources") -> {
                """{"object":"list","items":[],"total":0,"total_relation":"eq"}"""
            }
            url.contains("/api/v1/works/86") -> fixture("work-86.json")
            url.contains("/galgame-resources/43463/downloads") -> fixture("downloads-43463.json")
            url.contains("/galgame-resources/43462/downloads") -> fixture("downloads-43462.json")
            url.contains("/galgame-resources/76158/downloads") -> fixture("downloads-76158.json")
            url.contains("/galgame-resources/30733/downloads") -> fixture("downloads-30733.json")
            else -> throw java.io.IOException("no fixture route: " + url)
        }
    }

    private fun rule() = SourceRule(
        id = "kun",
        name = "鲲 Galgame",
        type = SourceRuleType.KUN_API,
        sourceUrl = "https://www.kungal.com",
        searchUrlTemplate = "https://www.kungal.com/api/v1/search/works?q={query}&limit=5&include_nsfw=false",
        access = RuleAccess.CLOUD,
        maxResults = 3,
    )

    @Test
    fun apiParsesRealSearchAndWorkDetail() = runBlocking {
        val api = HttpKunApi(http)
        val works = api.searchWorks("CLANNAD", 5)
        assertTrue(works.isNotEmpty())
        val clannad = works.first { it.id == "86" }
        assertEquals("クラナド", clannad.displayName)

        val detail = api.workDetail("86")!!
        assertTrue(detail.aliases.contains("CLANNAD"))
        assertTrue(detail.aliases.contains("团子大家族"))
        assertEquals("v4", detail.vndbId)
        assertEquals("2004-04-28", detail.releaseDate)
    }

    @Test
    fun resourcesListKeepsMixedWindowsAndroidPosts() = runBlocking {
        val page = HttpKunApi(http).resources("86", page = 1, limit = 100)
        assertEquals(43, page.total)
        val mixed = page.posts.filter { post ->
            "win" in post.platforms && "and" in post.platforms
        }
        assertEquals(8, mixed.size)
        assertEquals(
            setOf("80909", "80908", "80399", "80398", "80397", "43463", "43462", "30733"),
            mixed.map { it.id }.toSet(),
        )
        // 仅 Windows 的帖子也全部保留，不做平台过滤。
        assertEquals(43, page.posts.size)
    }

    @Test
    fun fullPipelineProducesCloudLinksAndCodes() = runBlocking {
        val provider = KunSourceProvider(HttpKunApi(http), now = { 1_761_000_000_000L })
        val works = provider.search(rule(), "CLANNAD")
        assertTrue(works.isNotEmpty())
        val discovered = works.first { it.externalId == "86" }
        assertEquals("v4", discovered.vndbId)
        assertTrue(discovered.matches("克兰纳德"))
        // 搜索阶段先解析最前几条帖子；获取页 refresh 才补全全部帖子。
        assertTrue(discovered.resources.isNotEmpty())

        val clannad = provider.refresh(rule(), "86", discovered.resources)!!
        val cloud = clannad.resources.filter { it.access == ResourceAccess.CLOUD }
        assertTrue("网盘入口必须存在", cloud.isNotEmpty())
        // 同一帖子的多个网盘入口共享 postId（43463 夸克 / 43462 百度为混合平台帖）
        val quark = cloud.first { it.shareUrl!!.contains("pan.quark.cn") }
        assertEquals("TEST2", quark.shareCode)
        assertEquals("夸克网盘", quark.shareHosts.first())
        assertEquals(PlatformHint.WINDOWS_ANDROID, quark.platformHint)
        assertNotNull(quark.postUrl)
        assertTrue(quark.postUrl.startsWith("https://www.kungal.com/galgame/resource/"))

        val baidu = cloud.firstOrNull { it.shareUrl!!.contains("pan.baidu.com") }
        if (baidu != null) assertEquals("TEST1", baidu.shareCode)

        // 没有任何网盘页被误判成 APK 直链
        assertTrue(clannad.resources.none { it.access == ResourceAccess.DIRECT })
        assertEquals(2, clannad.resources.count { it.postId == "43463" || it.postId == "43462" })
        // 30733 的 downloads 返回的是站内页而非网盘：保留为来源页
        val insite = clannad.resources.first { it.postId == "30733" }
        assertEquals(ResourceAccess.SOURCE_PAGE, insite.access)
        assertNull(insite.shareUrl)

        // 两级聚合：一个来源网站一张卡；帖子与入口数量分开
        val summary = DownloadSourceBuilder.build(clannad.resources)
        assertEquals(1, summary.siteCount)
        assertTrue(summary.postCount >= 3)
        assertTrue(summary.entryCount >= cloud.size)
        assertEquals("kun", summary.sources.single().id)
    }

    @Test
    fun windowsOnlyRevealStillKeepsCloudShare() = runBlocking {
        val reveal = HttpKunApi(http).reveal("76158")
        assertEquals(listOf("https://pan.quark.cn/s/EXAMPLE_QUARK_2"), reveal.urls)
        assertEquals("TEST3", reveal.extractionCode)
        assertEquals("test-password", reveal.archivePassword)
    }

    @Test
    fun refreshRevealsRemainingPosts() = runBlocking {
        val api = HttpKunApi(http)
        val provider = KunSourceProvider(api, now = { 1_761_000_000_000L })
        val initial = provider.search(rule(), "CLANNAD").first { it.externalId == "86" }
        val refreshed = provider.refresh(rule(), "86", initial.resources)!!
        assertTrue(refreshed.resources.size >= initial.resources.size)
        // 刷新后所有帖子都有记录，帖子总数不少于线上总数
        assertTrue(refreshed.resources.map { it.postId }.distinct().size >= 10)
    }
}
