package com.galgame.store.data.search

import com.galgame.store.data.matcher.MatcherState
import com.galgame.store.data.matcher.ProviderWork
import com.galgame.store.data.matcher.WorkMatcher
import com.galgame.store.data.matcher.WorkSourceMatch
import com.galgame.store.data.matcher.MatchStatus
import com.galgame.store.data.matcher.matchIdOf
import com.galgame.store.data.matcher.TitleNormalizer
import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.resources.ResourceRecord
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import kotlin.system.measureNanoTime

/**
 * R6.3 搜索路径性能基线（需求书第二条：先建立基线再优化）。
 *
 * 只测量纯 CPU / 本地数据路径，不测网络（网络耗时依赖真实站点，另行在真机记录）：
 * 1. knownIdsOf 身份键表构建（每次搜索都跑的全目录扫描）；
 * 2. SearchMerge.merge 全量合并；
 * 3. WorkMatcher.match(network=false)——搜索路径里同步执行的匹配 CPU 部分；
 * 4. matchFor 线性扫描（旧实现）；
 * 5. 本地结果过滤 works.filter { it.matches(query) }（旧的「搜索」实现）；
 * 6. TitleNormalizer.matchKey 吞吐。
 *
 * 数据规模：2000 个作品、约 3000 个来源作品、2000 条匹配关系——按真实目录量级，
 * 不是空库或几条演示数据。测量结果写入 app/build/perf-report.md，始终通过（报告型测试）。
 */
class SearchPerformanceBenchmarkTest {

    @Test
    fun r63Baseline() = runBlocking {
        val works = PerfFixtures.works(2000)
        val matches = PerfFixtures.matches(works)
        val matcher = WorkMatcher(vndb = null) // 纯 CPU：网络路径不参与本基线
        val report = StringBuilder()
        report.appendLine("# AG Store 搜索路径性能报告（JVM 基准）")
        report.appendLine()
        report.appendLine("数据规模：${works.size} 个作品 / ${matches.size} 条匹配关系 / " +
            "${works.sumOf { it.resources.size }} 条资源记录")
        report.appendLine()

        // 1. 身份键表构建（旧：knownIdsOf 每次搜索全量重建）
        var keys: Map<String, String> = emptyMap()
        val keysMs = medianMs(5) {
            val result = LinkedHashMap<String, String>()
            works.sortedByDescending { it.resources.isNotEmpty() }.forEach { work ->
                SearchMerge.identityKeys(work).forEach { key -> result.putIfAbsent(key, work.id) }
            }
            keys = result
        }
        report.appendLine("| 路径 | 中位耗时 |")
        report.appendLine("|---|---|")
        report.appendLine("| knownIdsOf 身份键表构建（2000 作品） | ${"%.1f".format(keysMs)} ms |")

        // 2. SearchMerge.merge 全量合并（旧：每次搜索合并 prior+新结果）
        val fresh = works.take(20)
        val mergeMs = medianMs(5) {
            SearchMerge.merge(works + fresh, keys)
        }
        report.appendLine("| SearchMerge.merge（2020 → 合并） | ${"%.1f".format(mergeMs)} ms |")

        // 3. WorkMatcher.match(network=false)（旧：搜索路径同步跑匹配）
        val state = MatcherState(matches = matches)
        val coldMatcher = WorkMatcher(vndb = null)
        val coldMatcherMs = medianSuspendMs(3) {
            coldMatcher.match(works, MatcherState(), network = false)
        }
        var runCount = 0
        val matcherMs = medianSuspendMs(3) {
            runCount = matcher.match(works, state, network = false).state.matches.size
        }
        report.appendLine("| WorkMatcher.match 冷态（network=false，无已有关系） | ${"%.1f".format(coldMatcherMs)} ms |")
        report.appendLine("| WorkMatcher.match 热态（2000 条已有关系） | ${"%.1f".format(matcherMs)} ms |")
        report.appendLine("| matcher 输出关系数 | $runCount |")

        // 4. matchFor 线性扫描（旧实现）
        val lookupMs = medianMs(50) {
            works.forEach { work ->
                val candidates = matches.filter { it.canonicalWorkId == work.id }
                candidates.sortedWith(
                    compareByDescending<WorkSourceMatch> { it.matchStatus.isConfirmed }
                        .thenByDescending { it.confidenceScore },
                ).firstOrNull()
            }
        }
        report.appendLine("| matchFor 全目录查找（每个作品线性扫 matches） | ${"%.1f".format(lookupMs)} ms |")

        // 5. 本地结果过滤（旧的搜索即时路径）
        val queries = listOf("clannad", "命运石之门", "steins gate", "ddlc", "ever17", "沙耶", "yumeutsutsu", "ata")
        val filterMs = medianMs(20) {
            queries.forEach { q -> works.filter { it.matches(q) } }
        }
        report.appendLine("| 本地过滤 8 个查询（works.filter{matches}） | ${"%.1f".format(filterMs)} ms |")

        // 6. 标题归一化吞吐
        val titles = works.flatMap { listOf(it.title, it.originalTitle.orEmpty()) + it.aliases }
        val normMs = medianMs(5) { titles.forEach { TitleNormalizer.matchKey(it) } }
        report.appendLine("| TitleNormalizer.matchKey（${titles.size} 个标题） | ${"%.1f".format(normMs)} ms |")
        report.appendLine()
        report.appendLine("说明：本表为 JVM 纯 CPU 测量（中位数，含预热），不含网络。")
        report.appendLine("R6.3 搜索变慢的主犯是网络：searchService.awaitAll 等全部来源 + ")
        report.appendLine("WorkMatcher.match(network=true) 同步跑在搜索路径里（每次最多 11 次 VNDB 请求、")
        report.appendLine("350ms/次节流），网络部分不在本表，见 R6.4 性能报告。")

        val out = File("build/perf-report.md")
        out.parentFile?.mkdirs()
        out.writeText(report.toString())
        println(report)
    }

    private fun medianMs(rounds: Int, block: () -> Unit): Double {
        repeat(maxOf(1, rounds / 3)) { block() } // 预热
        val samples = LongArray(rounds) { measureNanoTime(block) }
        samples.sort()
        return samples[rounds / 2] / 1e6
    }

    private suspend fun medianSuspendMs(rounds: Int, block: suspend () -> Unit): Double {
        repeat(maxOf(1, rounds / 3)) { block() }
        val samples = LongArray(rounds) {
            val started = System.nanoTime()
            block()
            System.nanoTime() - started
        }
        samples.sort()
        return samples[rounds / 2] / 1e6
    }
}

/** 真实量级的合成目录：多语言标题、别名、资源记录、匹配关系。 */
object PerfFixtures {

    private val titles = listOf(
        "CLANNAD", "Steins;Gate", "Doki Doki Literature Club", "Ever17", "沙耶の唄",
        "ゆめつづ", "Summer Pockets", "ATRI -My Dear Moments-", "灰色の果実", "フォセット",
        "Little Busters!", "Angel Beats!", "Rewrite", "Himawari", "eden*",
        "Fate/stay night", "Tsukihime", "Kanon", "Air", "planetarian",
        "G-senjou no Maou", "Sharin no Kuni", "Hoshizora no Memoria", "Yosuga no Sora", "Amagami",
        "White Album 2", "Muv-Luv", "Baldr Sky", "Kara no Shoujo", "Cartagra",
        "Umineko", "Higurashi", "Chaos;Child", "Robotics;Notes", "Occultic;Nine",
        "Sanoba Witch", "Sabbat of the Witch", "Study § Steady", "Hatsujou Sprinkle", "Amenity's Life",
        "Kinkoi: Golden Loveriche", "D-CUP LOVE", "Pure Song Garden", "Mirai Radio to Jinkou Satellite", "Aokana",
        "Kimi ga Nozomu Eien", "ToHeart2", "Kusari", "Sakura no Uta", "Sakura no Toki",
        "Subarashiki Hibi", "Narcissu", "Katawa Shoujo", "Dengeki Stryker", "Chrono Clock",
        "9 -Nine-", "IxShe Tell", "Amakano", "Hyakka Ryouran", "Eiyuu Senki",
    )

    private val developers = listOf(
        "Key", "5pb.", "Team Salvato", "KID", "Nitroplus", "FrontWing", "Palette", "Yuzusoft",
        "minori", "Overflow", "âge", "regista", "light", "Lump of Sugar", "ensemble",
    )

    private val aliases = listOf(
        "クラナド", "克兰纳德", "命运石之门", "Steins Gate", "DDLC", "ever17 -the out of infinity-",
        "沙耶之歌", "夏日口袋", "ATRI", "灰色的果实", "Little Busters", "天使的心跳", "Rewrite 重写",
    )

    private val hosts = listOf("pan.baidu.com", "pan.quark.cn", "www.alipan.com")

    fun works(count: Int): List<SearchWork> = (0 until count).map { i ->
        val base = titles[i % titles.size]
        val unique = "$base ${'A' + (i / titles.size)}"
        val hasResource = i % 3 == 0
        SearchWork(
            id = "work-$i",
            title = unique,
            originalTitle = if (i % 2 == 0) aliases[i % aliases.size] + " JP" else null,
            aliases = listOf(aliases[i % aliases.size], aliases[(i + 5) % aliases.size] + " $i"),
            developer = developers[i % developers.size],
            summary = "作品简介第 $i 号：" + ("这是一个用于性能基线的合成简介内容。").repeat(3),
            summarySource = if (i % 2 == 0) "VNDB" else "鲲 Galgame",
            releaseYear = 2000 + (i % 25),
            coverUrl = null,
            coverAsset = null,
            pageUrl = "https://example.org/work/$i",
            externalId = "ext-$i",
            sourceName = if (hasResource) "鲲 Galgame" else "VNDB",
            sourceNames = if (hasResource) listOf("鲲 Galgame", "LetMoe") else listOf("VNDB"),
            sourceExternalIds = if (hasResource) mapOf("kun" to "k$i") else emptyMap(),
            vndbId = if (i % 2 == 0) "v" + (1000 + i) else null,
            resources = if (hasResource) {
                listOf(
                    ResourceRecord(
                        id = "res-$i",
                        workId = "work-$i",
                        provider = "鲲 Galgame",
                        providerId = "kun",
                        pageTitle = "资源帖 $i",
                        pageUrl = "https://example.org/post/$i",
                        access = ResourceAccess.CLOUD,
                        shareUrl = "https://" + hosts[i % hosts.size] + "/s/$i",
                        shareCode = "a${i}b",
                    ),
                )
            } else emptyList(),
        )
    }

    fun matches(works: List<SearchWork>): List<WorkSourceMatch> = works.mapIndexed { i, work ->
        val providerId = if (work.resources.isNotEmpty()) "kun" else "vndb-meta"
        val providerWorkId = work.resources.firstOrNull()?.id ?: "meta-$i"
        WorkSourceMatch(
            id = matchIdOf(providerId, providerWorkId),
            canonicalWorkId = work.id,
            vndbId = work.vndbId.orEmpty(),
            providerId = providerId,
            providerWorkId = providerWorkId,
            confidenceScore = if (i % 4 == 0) 96 else 88,
            matchStatus = if (i % 4 == 0) MatchStatus.AUTO_CONFIRMED else MatchStatus.REVIEW_REQUIRED,
            providerWorkTitle = work.title,
        )
    }

    fun providerWorks(works: List<SearchWork>): List<ProviderWork> = works.mapIndexed { i, work ->
        ProviderWork(
            providerId = if (work.resources.isNotEmpty()) "kun" else "vndb-meta",
            providerWorkId = work.resources.firstOrNull()?.id ?: "meta-$i",
            providerWorkTitle = work.title,
            providerAliases = work.aliases,
            developer = work.developer,
            releasedYear = work.releaseYear,
            pageUrl = work.pageUrl,
            canonicalWorkId = work.id,
        )
    }
}
