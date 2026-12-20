package com.galgame.store.data.search

import kotlinx.coroutines.runBlocking
import com.galgame.store.data.matcher.MatchRegistry
import com.galgame.store.data.matcher.MatchStatus
import com.galgame.store.data.matcher.MatcherState
import com.galgame.store.data.matcher.WorkMatcher
import com.galgame.store.data.matcher.matchIdOf
import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.matcher.WorkSourceMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** R6.4 本地搜索索引：精确/别名/前缀/缩写/中文，增量增删，不误召回。 */
class WorkSearchIndexTest {

    private fun work(id: String, title: String, original: String? = null, aliases: List<String> = emptyList()) =
        SearchWork(
            id = id,
            title = title,
            originalTitle = original,
            aliases = aliases,
            pageUrl = "https://example.org/" + id,
            externalId = id,
            sourceName = "test",
        )

    @Test
    fun exactAliasPrefixAndAcronym() = runBlocking {
        val index = WorkSearchIndex()
        index.rebuild(
            listOf(
                work("w1", "Steins;Gate", "シュタインズ・ゲート", listOf("命运石之门", "Steins Gate")),
                work("w2", "CLANNAD", aliases = listOf("克兰纳德")),
                work("w3", "Doki Doki Literature Club"),
            ),
        )
        assertEquals(listOf("w1"), index.query("steinsgate").map { it.work.id })
        assertEquals(listOf("w1"), index.query("命运石之门").map { it.work.id })
        assertEquals(listOf("w2"), index.query("克兰").map { it.work.id })
        assertEquals(listOf("w3"), index.query("ddlc").map { it.work.id })
        assertTrue(index.query("zzzz-not-found").isEmpty())
    }

    @Test
    fun incrementalUpsertAndRemove() = runBlocking {
        val index = WorkSearchIndex()
        index.rebuild(listOf(work("w1", "CLANNAD"), work("w2", "AIR")))
        assertFalse(index.sync(listOf(work("w1", "CLANNAD"), work("w2", "AIR").copy(resources = listOf(resource("w2"))))))
        assertTrue(index.query("air").isNotEmpty())
        index.upsert(work("w2", "AIR Remake"))
        assertTrue(index.query("air").isNotEmpty())
        index.remove("w2")
        assertTrue(index.query("air").isEmpty())
        assertEquals(1, index.size)
    }

    @Test
    fun duplicateSourcesDoNotDuplicateHits() = runBlocking {
        val index = WorkSearchIndex()
        index.rebuild(listOf(work("w1", "CLANNAD", aliases = listOf("CLANNAD", "clannad"))))
        assertEquals(1, index.query("clannad").size)
    }

    private fun resource(id: String) = ResourceRecord(
        id = "r-" + id,
        workId = id,
        provider = "test",
        providerId = "test",
        pageTitle = "post",
        pageUrl = "https://example.org/p/" + id,
        access = ResourceAccess.CLOUD,
        shareUrl = "https://pan.baidu.com/s/1",
    )
}

/** R6.4 匹配关系注册表：O(1) 查询、人工优先、未确认不算已匹配。 */
class MatchRegistryTest {

    @Test
    fun bestMatchPrefersManualThenScore() = runBlocking {
        val work = SearchWork(
            id = "w1", title = "CLANNAD", pageUrl = "https://example.org/w1",
            externalId = "w1", sourceName = "test", vndbId = "v17",
        )
        val auto = match("a", work.id, "v17", MatchStatus.AUTO_CONFIRMED, 96)
        val manual = match("m", work.id, "v17", MatchStatus.MANUAL_CONFIRMED, 80)
        val registry = MatchRegistry.of(listOf(auto, manual))
        assertEquals(MatchStatus.MANUAL_CONFIRMED, registry.forWork(work)?.matchStatus)
        assertEquals(2, registry.allFor(work.id).size)
    }

    @Test
    fun reviewIsNotConfirmed() = runBlocking {
        val work = SearchWork(
            id = "w2", title = "AIR", pageUrl = "https://example.org/w2",
            externalId = "w2", sourceName = "test",
        )
        val registry = MatchRegistry.of(listOf(match("r", work.id, "v1", MatchStatus.REVIEW_REQUIRED, 88)))
        assertNotNull(registry.forWork(work))
        assertNull(registry.confirmedFor(work))
    }

    private fun match(id: String, workId: String, vndb: String, status: MatchStatus, score: Int) =
        WorkSourceMatch(
            id = matchIdOf("test", id),
            canonicalWorkId = workId,
            vndbId = vndb,
            providerId = "test",
            providerWorkId = id,
            confidenceScore = score,
            matchStatus = status,
        )
}

/** R6.4 增量匹配：输入不变不再评分；标题/规则/算法变化才重算；人工结论永久优先。 */
class IncrementalMatcherTest {

    private fun work(id: String, title: String): SearchWork = SearchWork(
        id = id,
        title = title,
        pageUrl = "https://example.org/" + id,
        externalId = id,
        sourceName = "鲲 Galgame",
        vndbId = "v17",
        sourceExternalIds = mapOf("鲲 Galgame" to "k-" + id),
        resources = listOf(
            ResourceRecord(
                id = "r-" + id,
                workId = id,
                provider = "鲲 Galgame",
                providerId = "kun",
                pageTitle = "资源帖",
                pageUrl = "https://example.org/p/" + id,
                access = ResourceAccess.CLOUD,
                shareUrl = "https://pan.baidu.com/s/1",
                sourceSiteId = "kun",
                postId = "p-" + id,
            ),
        ),
    )

    @Test
    fun unchangedInputIsReused() = runBlocking {
        val matcher = WorkMatcher(vndb = null)
        val first = matcher.match(listOf(work("w1", "CLANNAD")), MatcherState(), network = false)
        assertEquals(1, first.stats.evaluated)
        assertTrue(first.state.matches.single().inputFingerprint.isNotBlank())
        val second = matcher.match(listOf(work("w1", "CLANNAD")), first.state, network = false, incremental = true)
        assertEquals(1, second.stats.reused)
        assertEquals(0, second.stats.evaluated)
    }

    @Test
    fun titleChangeTriggersRewrite() = runBlocking {
        val matcher = WorkMatcher(vndb = null)
        val first = matcher.match(listOf(work("w1", "CLANNAD")), MatcherState(), network = false)
        val second = matcher.match(
            listOf(work("w1", "CLANNAD Remake")),
            first.state,
            network = false,
            incremental = true,
        )
        assertEquals(1, second.stats.evaluated)
    }

    @Test
    fun algorithmVersionChangeTriggersRewrite() = runBlocking {
        val matcher = WorkMatcher(vndb = null)
        val first = matcher.match(listOf(work("w1", "CLANNAD")), MatcherState(), network = false)
        val old = first.state.copy(matches = first.state.matches.map { it.copy(algorithmVersion = "r6.3-matcher-1") })
        val second = matcher.match(listOf(work("w1", "CLANNAD")), old, network = false, incremental = true)
        assertEquals(1, second.stats.evaluated)
    }

    @Test
    fun ruleVersionChangeTriggersOnlyThatProvider() = runBlocking {
        val matcher = WorkMatcher(vndb = null)
        val first = matcher.match(listOf(work("w1", "CLANNAD")), MatcherState(), network = false)
        val second = matcher.match(
            listOf(work("w1", "CLANNAD")),
            first.state,
            network = false,
            incremental = true,
            providerVersions = mapOf("kun" to 99),
        )
        assertEquals(1, second.stats.evaluated)
    }

    @Test
    fun manualDecisionSurvivesTitleChange() = runBlocking {
        val matcher = WorkMatcher(vndb = null)
        val first = matcher.match(listOf(work("w1", "CLANNAD")), MatcherState(), network = false)
        val manual = first.state.copy(
            matches = first.state.matches.map { it.copy(matchStatus = MatchStatus.MANUAL_CONFIRMED) },
        )
        val second = matcher.match(
            listOf(work("w1", "Completely Changed Title")),
            manual,
            network = false,
            incremental = true,
        )
        assertEquals(MatchStatus.MANUAL_CONFIRMED, second.state.matches.single().matchStatus)
        assertEquals(0, second.stats.evaluated)
    }

    @Test
    fun forceReevaluatesAutomaticRelations() = runBlocking {
        val matcher = WorkMatcher(vndb = null)
        val first = matcher.match(listOf(work("w1", "CLANNAD")), MatcherState(), network = false)
        val second = matcher.match(
            listOf(work("w1", "CLANNAD")),
            first.state,
            network = false,
            incremental = true,
            force = true,
        )
        assertEquals(1, second.stats.evaluated)
    }
}
