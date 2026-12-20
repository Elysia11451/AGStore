package com.galgame.store.data.search

import com.galgame.store.data.rules.HtmlRuleSelectors
import com.galgame.store.data.rules.RuleAccess
import com.galgame.store.data.rules.RuleFieldMap
import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.rules.SourceRuleType
import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.ProviderCapability
import com.galgame.store.data.sources.SourceVerification
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** R6.3：只有资料型来源的 description 才是作品简介；资源站说明不得进入简介。 */
class SourceSynopsisGateTest {

    private fun rule(
        id: String,
        type: SourceRuleType,
        capability: ProviderCapability,
        access: RuleAccess = RuleAccess.CLOUD,
    ) = SourceRule(
        id = id,
        name = "Test " + id,
        type = type,
        sourceUrl = "https://example.com",
        searchUrlTemplate = "https://example.com/search?q={query}",
        resultPath = "items",
        fields = RuleFieldMap(
            title = "title",
            url = "url",
            externalId = "id",
            description = "description",
        ),
        selectors = HtmlRuleSelectors(
            result = "div.item",
            title = "a.title",
            url = "a.title@href",
            description = ".desc",
        ),
        access = access,
        capabilities = listOf(capability),
        sourceKind = DownloadSourceKind.RESOURCE_SITE,
        verification = SourceVerification.VERIFIED,
    )

    private fun fakeHttp(response: String) = object : RuleHttpClient {
        override suspend fun request(
            url: String,
            method: String,
            body: String?,
            timeoutMillis: Int,
            contentType: String,
        ) = response
    }

    @Test
    fun metadataJsonRuleProvidesSynopsis() = runBlocking {
        val response = """{"items":[{"id":"v4","title":"CLANNAD","url":"https://vndb.org/v4","platforms":["and","win"],"description":"Key 的家族题材视觉小说。"}]}"""
        val result = SourceRuleExecutor(fakeHttp(response)).execute(
            rule("vndb-like", SourceRuleType.PUBLIC_JSON, ProviderCapability.METADATA, RuleAccess.SOURCE_PAGE)
                .copy(enrichment = "vndb", fields = RuleFieldMap(title = "title", url = "url", externalId = "id", description = "description", platform = "platforms")),
            "CLANNAD",
        )
        val work = result.works.single()
        assertEquals("Key 的家族题材视觉小说。", work.summary)
        assertEquals("Test vndb-like", work.summarySource)
    }

    @Test
    fun downloadJsonRuleDescriptionIsNotSynopsis() = runBlocking {
        val response = """{"items":[{"id":"1","title":"CLANNAD 安卓版","url":"https://example.com/1","description":"解压密码 1234；安装前请关闭杀毒。"}]}"""
        val work = SourceRuleExecutor(fakeHttp(response)).execute(
            rule("res-site", SourceRuleType.PUBLIC_JSON, ProviderCapability.DOWNLOAD),
            "CLANNAD",
        ).works.single()
        assertEquals("", work.summary)
        assertNull(work.summarySource)
    }

    @Test
    fun metadataHtmlRuleProvidesSynopsis() = runBlocking {
        val html = """
            <div class="item">
              <a class="title" href="https://example.com/g">CLANNAD</a>
              <div class="desc">一个关于家庭与成长的故事。</div>
            </div>
        """.trimIndent()
        val work = SourceRuleExecutor(fakeHttp(html)).execute(
            rule("store", SourceRuleType.PUBLIC_HTML, ProviderCapability.METADATA, RuleAccess.SOURCE_PAGE),
            "CLANNAD",
        ).works.single()
        assertEquals("一个关于家庭与成长的故事。", work.summary)
    }

    @Test
    fun downloadHtmlRuleDescriptionIsNotSynopsis() = runBlocking {
        val html = """
            <div class="item">
              <a class="title" href="https://example.com/g">CLANNAD 手机版</a>
              <div class="desc">下载后改后缀，安装教程见压缩包内 txt。</div>
            </div>
        """.trimIndent()
        val work = SourceRuleExecutor(fakeHttp(html)).execute(
            rule("res-html", SourceRuleType.PUBLIC_HTML, ProviderCapability.DOWNLOAD),
            "CLANNAD",
        ).works.single()
        assertEquals("", work.summary)
    }
}
