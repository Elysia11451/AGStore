package com.galgame.store.data.search

import com.galgame.store.data.rules.RuleAccess
import com.galgame.store.data.rules.RuleValidation
import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.rules.SourceRuleFile
import com.galgame.store.data.rules.SourceRuleJson
import com.galgame.store.data.rules.SourceRuleType
import com.galgame.store.data.rules.SourceRuleValidator
import com.galgame.store.data.rules.HtmlRuleSelectors
import com.galgame.store.data.rules.RuleFieldMap
import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.ProviderCapability
import com.galgame.store.data.sources.SourceVerification
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SourceRuleEngineTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = false }

    private fun rule(
        id: String = "test-json",
        type: SourceRuleType = SourceRuleType.PUBLIC_JSON,
        access: RuleAccess = RuleAccess.SOURCE_PAGE,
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
            cover = "image",
            author = "author",
            platform = "platforms",
        ),
        selectors = HtmlRuleSelectors(
            result = "div.item",
            title = "a.title",
            url = "a.title@href",
            cover = "img@src",
            platformMarker = "span.android",
        ),
        access = access,
        capabilities = listOf(ProviderCapability.DOWNLOAD),
        sourceKind = DownloadSourceKind.RESOURCE_SITE,
        verification = SourceVerification.VERIFIED,
    )

    @Test
    fun validRulePassesValidation() {
        val result = SourceRuleValidator.validate(SourceRuleFile(rules = listOf(rule())))
        assertTrue(result is RuleValidation.Valid)
    }

    @Test
    fun invalidRuleIsRejected() {
        val bad = rule().copy(id = "Bad ID", sourceUrl = "http://example.com", searchUrlTemplate = "https://x")
        val result = SourceRuleValidator.validate(SourceRuleFile(rules = listOf(bad)))
        assertTrue(result is RuleValidation.Invalid)
        val message = (result as RuleValidation.Invalid).message
        assertTrue(message.contains("id"))
        assertTrue(message.contains("HTTPS"))
        assertTrue(message.contains("{query}"))
    }

    @Test
    fun duplicateIdsAreRejected() {
        val file = SourceRuleFile(rules = listOf(rule("dup"), rule("dup")))
        assertTrue(SourceRuleValidator.validate(file) is RuleValidation.Invalid)
    }

    @Test
    fun builtInRulesParseAndValidate() {
        val candidates = listOf(
            File("src/main/assets/source-rules.json"),
            File("app/src/main/assets/source-rules.json"),
        )
        val file = candidates.first { it.isFile }
        val decoded = SourceRuleJson.decode(file.readText())
        assertTrue(SourceRuleValidator.validate(decoded) is RuleValidation.Valid)
        assertTrue(decoded.rules.none { it.id == "github-search" })
        assertTrue(decoded.rules.any { it.id == "nextmoe" })
        assertTrue(decoded.rules.any { it.id == "searchgal" })
        assertTrue(decoded.rules.any { it.id == "letmoe" })
        assertTrue(decoded.rules.any { it.id == "vndb" })
        assertTrue(decoded.rules.any { it.id == "itch" })
    }

    @Test
    fun testFixtureIsNotInProductionAssets() {
        val production = listOf(
            File("src/main/assets/resource-catalog.json"),
            File("app/src/main/assets/resource-catalog.json"),
        )
        assertTrue(production.none { it.exists() })
        val testAsset = listOf(
            File("src/test/resources/resource-catalog.json"),
            File("app/src/test/resources/resource-catalog.json"),
        )
        assertTrue(testAsset.any { it.isFile })
    }

    @Test
    fun jsonPathReadsNestedValuesAndLists() {
        val root = json.parseToJsonElement(
            """{"items":[{"id":"v1","title":"CLANNAD","image":{"url":"https://x/cover.jpg"},"platforms":["win","and"]}]}""",
        )
        val item = JsonPath.array(root, "items")!!.first()
        assertEquals("CLANNAD", JsonPath.string(item, "title"))
        assertEquals("https://x/cover.jpg", JsonPath.string(item, "image.url"))
        assertEquals(listOf("win", "and"), JsonPath.stringList(item, "platforms"))
    }

    @Test
    fun miniHtmlExtractsGameCellsWithoutScripts() {
        val html = """
            <div class="game_cell">
              <a class="title" href="https://itch.io/game">Game <b>One</b></a>
              <img src="https://img/cover.jpg" />
              <span class="icon-android"></span>
              <div class="game_text">A visual novel</div>
            </div>
        """
        val rootNode = MiniHtml.parse(html)
        val cell = MiniHtml.selectFirst(rootNode, "div.game_cell")!!
        assertEquals("Game One", MiniHtml.selectFirst(cell, "a.title")!!.text())
        assertEquals("https://itch.io/game", MiniHtml.selectFirst(cell, "a.title")!!.attr("href"))
        assertEquals("https://img/cover.jpg", MiniHtml.selectFirst(cell, "img")!!.attr("src"))
        assertEquals("A visual novel", MiniHtml.selectFirst(cell, ".game_text")!!.text())
        assertTrue(MiniHtml.selectFirst(cell, "span.icon-android") != null)
    }

    @Test
    fun publicJsonExecutorMapsFieldsAndCreatesStoreEntry() = runBlocking {
        val response = """{"items":[{"id":"v1","title":"CLANNAD","url":"https://vndb.org/v1","image":"https://img/cover.jpg","author":"Key","platforms":["win","and"]}]}"""
        val executor = SourceRuleExecutor(fakeHttp(mapOf("https://example.com/search?q=CLANNAD" to response)))
        val result = executor.execute(rule(access = RuleAccess.OFFICIAL_STORE), "CLANNAD")
        assertEquals(SourceSearchState.READY, result.status.state)
        assertEquals("CLANNAD", result.works.single().title)
        assertEquals("https://img/cover.jpg", result.works.single().coverUrl)
        assertEquals(1, result.works.single().resources.size)
    }

    @Test
    fun publicHtmlExecutorExtractsAndroidOnly() = runBlocking {
        val response = """
            <div class="item">
              <a class="title" href="https://itch.io/game">Android Game</a>
              <img src="https://img/cover.jpg" />
              <span class="android"></span>
              <div class="desc">desc</div>
            </div>
        """
        val executor = SourceRuleExecutor(fakeHttp(mapOf("https://example.com/search?q=vn" to response)))
        val result = executor.execute(rule("test-html", SourceRuleType.PUBLIC_HTML, RuleAccess.OFFICIAL_STORE), "vn")
        assertEquals(1, result.works.size)
        assertEquals("https://itch.io/game", result.works.single().pageUrl)
        assertEquals(com.galgame.store.data.resources.ResourceAccess.OFFICIAL_STORE, result.works.single().resources.single().access)
    }

    @Test
    fun metadataOnlyRuleDoesNotCreateDownloadEntry() = runBlocking {
        val response = """{"items":[{"id":"v1","title":"CLANNAD","url":"https://vndb.org/v1","image":"https://img/cover.jpg","platforms":["win","and"]}]}"""
        val executor = SourceRuleExecutor(fakeHttp(mapOf("https://example.com/search?q=CLANNAD" to response)))
        val metadataRule = rule(
            "vndb-like", SourceRuleType.PUBLIC_JSON, RuleAccess.OFFICIAL_STORE,
        ).copy(
            capabilities = listOf(ProviderCapability.METADATA),
            sourceKind = null,
        )
        val result = executor.execute(metadataRule, "CLANNAD")
        assertEquals(1, result.works.size)
        assertTrue(result.works.single().resources.isEmpty())
    }

    @Test
    fun singleSourceFailureDoesNotHideOtherResults() = runBlocking {
        val okRule = rule("ok", SourceRuleType.PUBLIC_JSON, RuleAccess.SOURCE_PAGE)
        val badRule = okRule.copy(id = "bad", name = "Bad", searchUrlTemplate = "https://bad.example/search?q={query}")
        val executor = SourceRuleExecutor(fakeHttp(mapOf(
            "https://example.com/search?q=CLANNAD" to """{"items":[{"id":"1","title":"OK","url":"https://example.com/1"}]}""",
            "https://bad.example/search?q=CLANNAD" to "not-json",
        )))
        val service = SourceSearchService(executor)
        val outcome = service.search("CLANNAD", listOf(okRule, badRule))
        assertEquals(1, outcome.works.size)
        assertTrue(outcome.statuses.joinToString(), outcome.partial)
        assertEquals(1, outcome.statuses.count { it.state == SourceSearchState.FAILED })
    }

    @Test
    fun mergeKeepsSourceRecordsButUsesOneCanonicalWork() {
        val one = SearchWork(
            id = "a", title = "Same", pageUrl = "https://a", externalId = "1",
            sourceName = "A", resources = emptyList(),
        )
        val two = one.copy(id = "b", sourceName = "B", pageUrl = "https://b")
        val merged = SearchMerge.merge(listOf(one, two))
        assertEquals(1, merged.size)
        assertEquals(listOf("A", "B"), merged.single().sourceNames)
        assertTrue(merged.single().id.startsWith("work:"))
    }

    @Test
    fun vndbIdWinsCanonicalIdentityAcrossSources() {
        val vndb = SearchWork(
            id = "remote-vndb", title = "CLANNAD", pageUrl = "https://vndb.org/v4",
            externalId = "v4", sourceName = "VNDB", vndbId = "v4",
        )
        val letmoe = SearchWork(
            id = "remote-lm", title = "CLANNAD | 克兰纳德",
            pageUrl = "https://www.letmoe.com/game/86", externalId = "86",
            sourceName = "LetMoe",
            // R6.3：跨来源身份由 Matcher 确认后写回；这里模拟 Matcher 已确认 v4。
            vndbId = "v4",
        )
        val merged = SearchMerge.merge(listOf(vndb, letmoe))
        assertEquals(1, merged.size)
        assertEquals("vndb:v4", merged.single().id)
        assertEquals(listOf("VNDB", "LetMoe"), merged.single().sourceNames)
    }

    @Test
    fun canonicalIdStaysStableWhenVNDBIdAppearsLater() {
        val first = SearchWork(
            id = "old", title = "CLANNAD", pageUrl = "https://www.letmoe.com/game/86",
            externalId = "86", sourceName = "LetMoe",
        )
        val mergedFirst = SearchMerge.merge(listOf(first))
        val canonical = mergedFirst.single().id
        // 模拟 Matcher 之后把 v4 写回同一个 canonical 作品；原 ID 必须保留。
        val firstWithVndb = mergedFirst.single().copy(vndbId = "v4")
        val second = first.copy(vndbId = "v4", sourceName = "VNDB", pageUrl = "https://vndb.org/v4")
        val mergedSecond = SearchMerge.merge(
            listOf(firstWithVndb, second),
            mapOf(SearchMerge.identityKey(mergedFirst.single()) to canonical),
        )
        assertEquals(canonical, mergedSecond.single().id)
        assertEquals(1, mergedSecond.size)
    }

    @Test
    fun disabledRuleReturnsEmptyStatus() = runBlocking {
        val executor = SourceRuleExecutor(fakeHttp(emptyMap()))
        val result = executor.execute(rule().copy(enabled = false), "x")
        assertEquals(SourceSearchState.EMPTY, result.status.state)
        assertTrue(result.works.isEmpty())
    }

    private fun fakeHttp(routes: Map<String, String>): RuleHttpClient = object : RuleHttpClient {
        override suspend fun request(
            url: String,
            method: String,
            body: String?,
            timeoutMillis: Int,
            contentType: String,
        ): String {
            return routes[url] ?: throw java.io.IOException("no route: " + url)
        }
    }
}
