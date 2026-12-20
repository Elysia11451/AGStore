package com.galgame.store.data.search

import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.rules.SourceRuleType
import com.galgame.store.data.sources.ProviderCapability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * R6.4 Local First + 并行增量搜索的服务层验收。
 *
 * 用可计时的假执行器验证：慢来源不阻塞快来源、同一请求只打一次、同主机并发受限、
 * 取消后不再执行、失败负缓存避免重复请求。网络真实耗时不在单测里伪造。
 */
class LocalFirstSearchTest {

    private fun rule(id: String, host: String = "example.org", timeout: Int = 5_000): SourceRule = SourceRule(
        id = id,
        name = id,
        type = SourceRuleType.PUBLIC_JSON,
        sourceUrl = "https://" + host + "/",
        searchUrlTemplate = "https://" + host + "/search?q={query}",
        capabilities = listOf(ProviderCapability.DOWNLOAD),
        sourceKind = com.galgame.store.data.sources.DownloadSourceKind.RESOURCE_SITE,
        timeoutMillis = timeout,
        cacheTtlSeconds = 600,
    )

    private fun execution(rule: SourceRule, count: Int = 1): RuleExecution = RuleExecution(
        SourceSearchStatus(rule.id, rule.name, SourceSearchState.READY, count),
        List(count) { index ->
            SearchWork(
                id = rule.id + "-" + index,
                title = rule.id + " work " + index,
                pageUrl = "https://example.org/" + rule.id + "/" + index,
                externalId = rule.id + "-" + index,
                sourceName = rule.name,
            )
        },
    )

    @Test
    fun slowSourceDoesNotBlockFastSource() = runBlocking {
        val runner = object : RuleRunner {
            override suspend fun execute(rule: SourceRule, query: String): RuleExecution {
                delay(if (rule.id == "slow") 400 else 20)
                return execution(rule)
            }
        }
        val service = SourceSearchService(runner)
        val startedAt = System.currentTimeMillis()
        val arrival = LinkedHashMap<String, Long>()
        service.searchStream("clannad", listOf(rule("fast"), rule("slow"))).collect { update ->
            if (update is SearchUpdate.Source) {
                arrival[update.execution.status.ruleId] = System.currentTimeMillis() - startedAt
            }
        }
        assertTrue(arrival.getValue("fast") < 200)
        assertTrue(arrival.getValue("slow") >= 350)
    }

    @Test
    fun identicalConcurrentRequestsAreCoalesced() = runBlocking {
        val calls = AtomicInteger()
        val runner = object : RuleRunner {
            override suspend fun execute(rule: SourceRule, query: String): RuleExecution {
                calls.incrementAndGet()
                delay(120)
                return execution(rule)
            }
        }
        val service = SourceSearchService(runner)
        val results = listOf(
            async { service.search("steins gate", listOf(rule("a"))) },
            async { service.search("steins gate", listOf(rule("a"))) },
        ).awaitAll()
        assertEquals(1, calls.get())
        assertEquals(1, results.first().works.size)
    }

    @Test
    fun perHostConcurrencyIsLimited() = runBlocking {
        val active = AtomicInteger()
        val maxActive = AtomicInteger()
        val runner = object : RuleRunner {
            override suspend fun execute(rule: SourceRule, query: String): RuleExecution {
                val now = active.incrementAndGet()
                maxActive.updateAndGet { maxOf(it, now) }
                try {
                    delay(80)
                } finally {
                    active.decrementAndGet()
                }
                return execution(rule)
            }
        }
        val service = SourceSearchService(runner, maxConcurrent = 4, maxPerHost = 2)
        service.search("air", (1..4).map { rule("r" + it) })
        assertTrue("同主机并发应不超过 2，实际 " + maxActive.get(), maxActive.get() <= 2)
    }

    @Test
    fun cancellingSearchStopsUnfinishedSources() = runBlocking {
        val cancelled = AtomicInteger()
        val runner = object : RuleRunner {
            override suspend fun execute(rule: SourceRule, query: String): RuleExecution {
                try {
                    delay(500)
                } catch (e: CancellationException) {
                    cancelled.incrementAndGet()
                    throw e
                }
                return execution(rule)
            }
        }
        val service = SourceSearchService(runner)
        val job = launch { service.searchStream("air", listOf(rule("slow"))).collect { } }
        delay(120)
        job.cancelAndJoin()
        assertTrue(cancelled.get() >= 1)
    }

    @Test
    fun failureIsNegativelyCached() = runBlocking {
        val calls = AtomicInteger()
        val runner = object : RuleRunner {
            override suspend fun execute(rule: SourceRule, query: String): RuleExecution {
                calls.incrementAndGet()
                return RuleExecution(
                    SourceSearchStatus(rule.id, rule.name, SourceSearchState.FAILED, 0, "模拟失败"),
                    emptyList(),
                )
            }
        }
        val service = SourceSearchService(runner)
        service.search("clannad", listOf(rule("a")))
        val second = service.search("clannad", listOf(rule("a")))
        assertEquals(1, calls.get())
        assertTrue(second.statuses.single().state == SourceSearchState.FAILED)
    }
}
