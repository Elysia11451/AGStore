package com.galgame.store.data.kun

import com.galgame.store.data.rules.RuleAccess
import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.rules.SourceRuleType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** R6.3：资源帖正文绝不能顶替作品简介。 */
class KunSynopsisTest {

    private fun rule() = SourceRule(
        id = "kun",
        name = "鲲 Galgame",
        type = SourceRuleType.KUN_API,
        sourceUrl = "https://www.kungal.com",
        searchUrlTemplate = "https://www.kungal.com/api/v1/search/works?q={query}",
        access = RuleAccess.CLOUD,
        maxResults = 3,
    )

    private fun post() = KunResourcePost(
        id = "43463",
        title = "CLANNAD 安卓整合版",
        platforms = listOf("win", "and"),
        languages = listOf("zh-cn"),
        providerNames = listOf("夸克网盘"),
        contentText = "解压密码 EXAMPLE_PASSWORD。先装主包再覆盖补丁；夸克下载后把 .apk1 改回 .apk。" +
            "如果黑屏请开启存储权限。安装教程见楼下。",
        createdAtMillis = 1_700_000_000_000L,
    )

    private class FakeApi(
        private val work: KunWork,
        private val posts: List<KunResourcePost>,
    ) : KunApi {
        override suspend fun searchWorks(query: String, limit: Int): List<KunWork> = listOf(work)
        override suspend fun workDetail(workId: String): KunWork = work
        override suspend fun resources(workId: String, page: Int, limit: Int): KunResourcePage =
            KunResourcePage(posts, posts.size)
        override suspend fun reveal(resourceId: String): KunDownloadReveal =
            KunDownloadReveal(listOf("https://pan.quark.cn/s/aaa"), extractionCode = "AB12")
    }

    private fun work(summary: String) = KunWork(
        id = "86",
        displayName = "クラナド",
        localized = mapOf("en" to "CLANNAD"),
        aliases = listOf("CLANNAD"),
        vndbId = "v4",
        platforms = listOf("win", "and"),
        pageUrl = "https://www.kungal.com/galgame/86",
        summary = summary,
        developer = "Key",
        releaseDate = "2004-04-28",
    )

    @Test
    fun resourcePostTextIsNeverUsedAsSynopsis() = runBlocking {
        val works = KunSourceProvider(FakeApi(work(summary = ""), listOf(post())), now = { 1L })
            .search(rule(), "CLANNAD")
        val result = works.single()
        assertEquals("", result.summary)
        assertNull(result.summarySource)
        // 资源帖说明仍然完整保留在资源记录里
        assertEquals(1, result.resources.size)
        assertEquals("AB12", result.resources.single().shareCode)
        assertEquals(true, result.resources.single().postSummary!!.contains("解压密码"))
    }

    @Test
    fun workLevelIntroIsKeptAndTagged() = runBlocking {
        val works = KunSourceProvider(
            FakeApi(work(summary = "Key 的恋爱冒险作品，讲述小镇与家庭的故事。"), listOf(post())),
            now = { 1L },
        ).search(rule(), "CLANNAD")
        val result = works.single()
        assertEquals("Key 的恋爱冒险作品，讲述小镇与家庭的故事。", result.summary)
        assertEquals("鲲 Galgame", result.summarySource)
        assertEquals(true, result.resources.single().postSummary!!.contains("安装教程"))
    }
}
