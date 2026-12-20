package com.galgame.store.data.search

import com.galgame.store.data.rules.SourceRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** 可替换的规则执行器接口：生产实现是 [SourceRuleExecutor]，测试用假执行器。 */
interface RuleRunner {
    suspend fun execute(rule: SourceRule, query: String): RuleExecution
}

/** 搜索流的一次增量更新。 */
sealed interface SearchUpdate {
    /** 某个来源完成（成功/空/失败）；调用方可以立即合并展示，不必等全部来源。 */
    data class Source(val execution: RuleExecution, val fromCache: Boolean) : SearchUpdate

    /** 全部来源结束；statuses 是最终状态，顺序按规则 id 稳定排序。 */
    data class Completed(
        val statuses: List<SourceSearchStatus>,
        val fromCache: Boolean,
    ) : SearchUpdate
}

/**
 * 多来源并发搜索（R6.4 搜索核心）。
 *
 * 相比 R6.3 的变化：
 * 1. **流式返回**：每个来源完成就发出一次 [SearchUpdate.Source]，慢来源不再阻塞已返回结果；
 * 2. **全局并发 4 / 单主机并发 2**：避免同时打爆同一个站点；
 * 3. **单飞合并**：同一 (规则, 版本, 关键词) 的并发请求只真正访问一次网站；
 * 4. **分层缓存**：成功的来源结果按规则 cacheTtlSeconds（默认 10 分钟）缓存，
 *    失败结果做 60 秒负缓存；同一查询的 2～5 分钟整体缓存由调用方/本服务共同保证；
 * 5. **取消**：调用方取消协程会取消所有子任务，不会继续写结果。
 */
class SourceSearchService(
    private val runner: RuleRunner,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val maxConcurrent: Int = 4,
    private val maxPerHost: Int = 2,
    private val failureCacheMillis: Long = 60_000L,
) {
    private data class CachedRule(
        val atMillis: Long,
        val execution: RuleExecution,
        val ttlMillis: Long,
    ) {
        fun fresh(current: Long): Boolean = current - atMillis <= ttlMillis
    }

    private val ruleCache = ConcurrentHashMap<String, CachedRule>()
    private val inFlight = HashMap<String, CompletableDeferred<RuleExecution>>()
    private val flightMutex = Mutex()
    private val hostSemaphores = ConcurrentHashMap<String, Semaphore>()

    /**
     * 流式搜索。调用方必须先展示本地索引结果，再消费这里增量补全的结果。
     */
    fun searchStream(query: String, rules: List<SourceRule>): Flow<SearchUpdate> = channelFlow {
        val normalized = query.trim()
        if (normalized.isBlank()) {
            send(SearchUpdate.Completed(emptyList(), fromCache = false))
            return@channelFlow
        }
        val enabled = rules.filter { it.enabled }
        if (enabled.isEmpty()) {
            send(
                SearchUpdate.Completed(
                    listOf(
                        SourceSearchStatus(
                            "none", "来源规则", SourceSearchState.FAILED, 0,
                            "没有启用的来源规则",
                        ),
                    ),
                    fromCache = false,
                ),
            )
            return@channelFlow
        }
        val global = Semaphore(maxConcurrent.coerceAtLeast(1))
        val statuses = ConcurrentHashMap<String, SourceSearchStatus>()
        val cachedFlags = ConcurrentHashMap<String, Boolean>()
        coroutineScope {
            enabled.map { rule ->
                launch(Dispatchers.IO) {
                    val result = executeRule(rule, normalized, global)
                    statuses[rule.id] = result.execution.status
                    cachedFlags[rule.id] = result.fromCache
                    send(SearchUpdate.Source(result.execution, result.fromCache))
                }
            }.joinAll()
        }
        val ordered = enabled.mapNotNull { statuses[it.id] }.sortedBy { it.ruleId }
        send(
            SearchUpdate.Completed(
                ordered,
                fromCache = enabled.isNotEmpty() && enabled.all { cachedFlags[it.id] == true },
            ),
        )
    }

    /** 兼容入口：收集完整流，供不需要增量展示的调用方使用。 */
    suspend fun search(query: String, rules: List<SourceRule>): SearchOutcome {
        val works = mutableListOf<SearchWork>()
        var statuses: List<SourceSearchStatus> = emptyList()
        var fromCache = false
        searchStream(query, rules).collect { update ->
            when (update) {
                is SearchUpdate.Source -> works += update.execution.works
                is SearchUpdate.Completed -> {
                    statuses = update.statuses
                    fromCache = update.fromCache
                }
            }
        }
        return SearchOutcome(query.trim(), SearchMerge.merge(works), statuses, fromCache)
    }

    fun invalidate() {
        ruleCache.clear()
        hostSemaphores.clear()
    }

    private suspend fun executeRule(
        rule: SourceRule,
        query: String,
        globalSemaphore: Semaphore,
    ): CachedExecution {
        val key = rule.id + "|" + rule.version + "|" + query.lowercase(Locale.ROOT)
        val current = now()
        ruleCache[key]?.let { cached ->
            if (cached.fresh(current)) return CachedExecution(cached.execution, fromCache = true)
            ruleCache.remove(key)
        }
        val host = hostOf(rule)
        val hostSemaphore = hostSemaphores.getOrPut(host) { Semaphore(maxPerHost.coerceAtLeast(1)) }
        val execution = singleFlight(key) {
            globalSemaphore.withPermit {
                hostSemaphore.withPermit {
                    withTimeoutOrNull(rule.timeoutMillis + 2_000L) {
                        runner.execute(rule, query)
                    } ?: RuleExecution(
                        SourceSearchStatus(
                            rule.id, rule.name, SourceSearchState.FAILED, 0,
                            "请求超过 " + rule.timeoutMillis + " 毫秒",
                        ),
                        emptyList(),
                    )
                }
            }
        }
        val ttl = if (execution.status.state == SourceSearchState.FAILED) {
            failureCacheMillis
        } else {
            maxOf(60_000L, rule.cacheTtlSeconds * 1_000L)
        }
        ruleCache[key] = CachedRule(now(), execution, ttl)
        trimCache()
        return CachedExecution(execution, fromCache = false)
    }

    /**
     * 单飞：同一个 key 同时只有一个真正执行者，其余等待它的结果。
     * 执行者取消时，等待者收到异常，绝不悬挂。
     */
    private suspend fun singleFlight(
        key: String,
        block: suspend () -> RuleExecution,
    ): RuleExecution {
        var leader = false
        val deferred = flightMutex.withLock {
            val existing = inFlight[key]
            if (existing != null) {
                existing
            } else {
                leader = true
                CompletableDeferred<RuleExecution>().also { inFlight[key] = it }
            }
        }
        if (!leader) return deferred.await()
        return try {
            val result = block()
            deferred.complete(result)
            result
        } catch (e: Throwable) {
            deferred.completeExceptionally(e)
            throw e
        } finally {
            flightMutex.withLock {
                if (inFlight[key] === deferred) inFlight.remove(key)
            }
        }
    }

    private fun trimCache() {
        if (ruleCache.size <= 200) return
        val oldest = ruleCache.entries
            .sortedBy { it.value.atMillis }
            .take(ruleCache.size - 150)
        oldest.forEach { ruleCache.remove(it.key) }
    }

    /**
     * 取 URL 的主机名。
     *
     * 不能用 `URI(...)` 严格解析：搜索模板里含有 `{query}` 这类占位符，
     * 严格解析会抛 URISyntaxException，导致每个规则被当成独立主机、
     * 单主机并发限制形同虚设（R6.4 测试 perHostConcurrencyIsLimited 抓到过）。
     */
    private fun hostOf(rule: SourceRule): String {
        val raw = rule.searchUrlTemplate.ifBlank { rule.sourceUrl }.trim()
        val withoutScheme = raw
            .removePrefix("https://")
            .removePrefix("http://")
        val host = withoutScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfter('@')
            .lowercase(Locale.ROOT)
        return host.takeIf { it.isNotBlank() && !it.contains('{') } ?: rule.id
    }

    private data class CachedExecution(val execution: RuleExecution, val fromCache: Boolean)
}
