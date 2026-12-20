package com.galgame.store.data.search

import com.galgame.store.data.matcher.MatchRegistry
import com.galgame.store.data.matcher.MatcherState
import com.galgame.store.data.matcher.WorkMatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.system.measureNanoTime

/**
 * R6.4 搜索性能验收（JVM，纯 CPU + 本地数据）。
 *
 * 对照同一份 2000 作品 / 3000 来源作品 / 2000 匹配关系的合成目录：
 * - R6.3 路径：全量身份键、全量 merge、每次搜索全量 Matcher、逐作品线性扫匹配；
 * - R6.4 路径：本地索引增量同步、O(1) 匹配注册表、增量 Matcher（输入不变直接复用）。
 *
 * 网络耗时不在 JVM 基准里伪造；首来源/全部完成耗时由真机搜索页的 SearchPerf 记录。
 * 本地首屏目标 P95 ≤ 250ms 在 JVM 上以索引查询 P95 断言。
 */
class R64PerformanceTest {

    private val queries = listOf(
        "clannad", "steins gate", "命运石之门", "ddlc", "ever17",
        "沙耶", "yumeutsutsu", "atri", "summer pockets", "kanon",
        "air", "rewrite", "little busters", "angel beats", "eden",
        "fate", "tsukihime", "planetarian", "aokana", "narcissu",
    )

    @Test
    fun r64LocalFirstAndIncrementalMatcher() = runBlocking {
        val works = PerfFixtures.works(2000)
        val matches = PerfFixtures.matches(works)
        val resourceCount = works.sumOf { it.resources.size }
        val report = StringBuilder()
        report.appendLine("# AG Store R6.4 搜索性能报告（JVM 基准）")
        report.appendLine()
        report.appendLine("目录规模：" + works.size + " 作品 / " + resourceCount + " 资源记录 / " + matches.size + " 匹配关系")
        report.appendLine()
        report.appendLine("| 路径 | 中位 / P95 |")
        report.appendLine("|---|---|")

        val keysMs = medianMs(5) {
            val result = LinkedHashMap<String, String>()
            works.sortedByDescending { it.resources.isNotEmpty() }.forEach { work ->
                SearchMerge.identityKeys(work).forEach { key -> result.putIfAbsent(key, work.id) }
            }
        }
        report.appendLine("| R6.3 身份键全量重建 | " + "%.1f".format(keysMs) + " ms |")
        val mergeMs = medianMs(5) { SearchMerge.merge(works, emptyMap()) }
        report.appendLine("| R6.3 SearchMerge 全量合并 | " + "%.1f".format(mergeMs) + " ms |")

        val state = MatcherState(matches = matches)
        val matcher = WorkMatcher(vndb = null)
        val fullMatcherMs = minSuspendMs(3) { matcher.match(works, state, network = false) }
        report.appendLine("| R6.3 每次搜索全量 Matcher | " + "%.1f".format(fullMatcherMs) + " ms |")

        val linearLookupMs = medianMs(30) {
            works.forEach { work ->
                matches.filter { it.canonicalWorkId == work.id }
                    .sortedByDescending { it.confidenceScore }
                    .firstOrNull()
            }
        }
        report.appendLine("| R6.3 逐作品线性扫匹配 | " + "%.1f".format(linearLookupMs) + " ms |")

        val legacyFilterMs = medianMs(10) { queries.forEach { q -> works.filter { it.matches(q) } } }
        report.appendLine("| R6.3 本地过滤 20 个查询 | " + "%.1f".format(legacyFilterMs) + " ms |")
        report.appendLine("|---|---|")

        val index = WorkSearchIndex()
        val buildMs = medianMs(3) { index.rebuild(works) }
        report.appendLine("| R6.4 本地索引构建（2000 作品） | " + "%.1f".format(buildMs) + " ms |")

        val querySamples = LongArray(queries.size * 5)
        var cursor = 0
        repeat(5) {
            queries.forEach { q ->
                querySamples[cursor++] = measureNanoTime { index.query(q) }
            }
        }
        querySamples.sort()
        val p95 = querySamples[(querySamples.size * 0.95).toInt().coerceAtMost(querySamples.size - 1)] / 1e6
        val medianQuery = querySamples[querySamples.size / 2] / 1e6
        report.appendLine("| R6.4 索引查询（20 查询 × 5 轮） | 中位 " + "%.2f".format(medianQuery) +
            " ms / P95 " + "%.2f".format(p95) + " ms |")

        val registry = MatchRegistry.of(matches)
        val registryBuildMs = medianMs(10) { MatchRegistry.of(matches) }
        val registryLookupMs = medianMs(30) { works.forEach { registry.forWork(it) } }
        report.appendLine("| R6.4 匹配注册表构建 | " + "%.1f".format(registryBuildMs) + " ms |")
        report.appendLine("| R6.4 匹配注册表全目录查询 | " + "%.1f".format(registryLookupMs) + " ms |")

        val cold = matcher.match(works, MatcherState(), network = false, incremental = true)
        val warmSamples = LongArray(3)
        var reused = 0
        var evaluated = 0
        repeat(3) { i ->
            var localReused = 0
            var localEvaluated = 0
            val startedAt = System.nanoTime()
            val result = matcher.match(works, cold.state, network = false, incremental = true)
            warmSamples[i] = System.nanoTime() - startedAt
            localReused = result.stats.reused
            localEvaluated = result.stats.evaluated
            reused = localReused
            evaluated = localEvaluated
        }
        // 取最快一轮：低端机 JVM 抖动很大，用最快一轮比较「同样工作量的固定开销」最稳定。
        warmSamples.sort()
        val warmMs = warmSamples.first() / 1e6
        report.appendLine("| R6.4 增量 Matcher（输入不变，复用持久化关系） | " + "%.1f".format(warmMs) + " ms |")
        report.appendLine("| 本轮复用 / 重算来源作品 | " + reused + " / " + evaluated + " |")
        report.appendLine()
        report.appendLine("说明：本表为 JVM 纯 CPU 测量，不含网络。R6.4 的判定依据是")
        report.appendLine("「已持久化且指纹未变的关系不再评分」；真实网络来源的并行/超时/取消")
        report.appendLine("由 LocalFirstSearchTest 与真机搜索页耗时记录验证，不在本表伪造。")

        val out = File("build/perf-r64.md")
        out.parentFile?.mkdirs()
        out.writeText(report.toString())
        println(report)

        assertTrue("本地索引查询 P95 应 ≤ 250ms，实际 " + p95, p95 <= 250.0)
        assertTrue(
            "增量 Matcher 复用后应快于全量（全量 " + "%.1f".format(fullMatcherMs) + "ms，增量 " +
                "%.1f".format(warmMs) + "ms）",
            warmMs < fullMatcherMs,
        )
        assertEquals(0, evaluated)
        assertTrue("应复用已持久化的来源作品关系，实际 " + reused, reused > 0)
        assertTrue("注册表查询应快于线性扫描", registryLookupMs < linearLookupMs)
    }

    private suspend fun minSuspendMs(rounds: Int, block: suspend () -> Unit): Double {
        repeat(maxOf(1, rounds / 3)) { block() }
        var best = Long.MAX_VALUE
        repeat(rounds) {
            val startedAt = System.nanoTime()
            block()
            best = minOf(best, System.nanoTime() - startedAt)
        }
        return best / 1e6
    }

    private suspend fun medianSuspendMs(rounds: Int, block: suspend () -> Unit): Double {
        repeat(maxOf(1, rounds / 3)) { block() }
        val samples = LongArray(rounds) {
            val startedAt = System.nanoTime()
            block()
            System.nanoTime() - startedAt
        }
        samples.sort()
        return samples[rounds / 2] / 1e6
    }

    private fun medianMs(rounds: Int, block: () -> Unit): Double {
        repeat(maxOf(1, rounds / 3)) { block() }
        val samples = LongArray(rounds) { measureNanoTime(block) }
        samples.sort()
        return samples[rounds / 2] / 1e6
    }
}
