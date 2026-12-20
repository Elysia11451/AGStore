package com.galgame.store.data

import java.util.Locale

/**
 * 把来源记录匹配到作品。纯函数：不联网、不读写缓存、不改动可用状态。
 *
 * 规则与 M2-A 的约定一一对应：
 * 1. 来源已有 workId = 人工确认的映射，优先级最高，直接 confirmed；
 * 2. 来源声明了 vndbId 且恰好命中一部作品 = confirmed（明确身份，不是猜的）；
 * 3. vndbId 命中多部作品 = 只给候选，不自动关联；
 * 4. 标题 / 别名 / 原名精确相等 = 只给候选，不自动关联；
 * 5. 标题模糊相似 = 只给候选，**绝不**自动确认；
 * 6. 全都不命中 = 保留来源（workId = null），method / confidence 为 none。
 *
 * [SourceRecord.availability] 不参与匹配，也不会被本函数改写：
 * 「资源可用」和「属于哪部作品」是两件事。
 */
object SourceMatcher {

    const val MAX_CANDIDATES = 5
    const val FUZZY_THRESHOLD = 0.65

    private const val MIN_FUZZY_LENGTH = 3
    private const val CONTAINMENT_SCORE = 0.85

    /** 解析整份索引；没有来源时原样返回同一实例。 */
    fun resolve(index: GameIndex): GameIndex {
        if (index.sources.isEmpty()) return index
        val resolved = resolve(index.games, index.sources)
        if (resolved == index.sources) return index
        return index.copy(sources = resolved)
    }

    fun resolve(games: List<Game>, sources: List<SourceRecord>): List<SourceRecord> {
        if (sources.isEmpty()) return sources
        val byId = games.associateBy { it.id }
        val byVndbId = games
            .filter { !it.vndbId.isNullOrBlank() }
            .groupBy { normalizeVndbId(it.vndbId) }
        return sources.map { source -> resolveOne(source, games, byId, byVndbId) }
    }

    private fun resolveOne(
        source: SourceRecord,
        games: List<Game>,
        byId: Map<String, Game>,
        byVndbId: Map<String, List<Game>>,
    ): SourceRecord {
        val declaredWorkId = source.workId?.trim()?.takeIf { it.isNotEmpty() }

        // 1. 人工映射优先。
        if (declaredWorkId != null) {
            val game = byId[declaredWorkId]
            if (game != null) {
                return source.copy(
                    workId = game.id,
                    matchMethod = confirmedMethod(source, game),
                    matchConfidence = MatchConfidence.CONFIRMED,
                    candidateWorkIds = emptyList(),
                )
            }
            // 悬空的 workId 已由校验器拦截；这里防御性地当作未匹配继续。
        }

        // 2. 明确的 VNDB ID。
        val declaredVndbId = source.vndbId?.trim()?.takeIf { it.isNotEmpty() }
        if (declaredVndbId != null) {
            val hits = byVndbId[normalizeVndbId(declaredVndbId)].orEmpty()
            if (hits.size == 1) {
                return source.copy(
                    workId = hits.single().id,
                    matchMethod = MatchMethod.VNDB_ID,
                    matchConfidence = MatchConfidence.CONFIRMED,
                    candidateWorkIds = emptyList(),
                )
            }
            if (hits.size > 1) {
                return source.copy(
                    workId = null,
                    matchMethod = MatchMethod.VNDB_ID,
                    matchConfidence = MatchConfidence.CANDIDATE,
                    candidateWorkIds = hits.map { it.id }.distinct().sorted().take(MAX_CANDIDATES),
                )
            }
            // 声明的 vndbId 没有对应作品：退回到标题匹配。
        }

        // 3. 标题精确相等：仍然只给候选。
        val exact = exactMatches(source, games)
        if (exact.isNotEmpty()) {
            return source.copy(
                workId = null,
                matchMethod = MatchMethod.TITLE_EXACT,
                matchConfidence = MatchConfidence.CANDIDATE,
                candidateWorkIds = exact.take(MAX_CANDIDATES),
            )
        }

        // 4. 模糊相似：只给候选。
        val fuzzy = fuzzyMatches(source, games)
        if (fuzzy.isNotEmpty()) {
            return source.copy(
                workId = null,
                matchMethod = MatchMethod.TITLE_FUZZY,
                matchConfidence = MatchConfidence.CANDIDATE,
                candidateWorkIds = fuzzy,
            )
        }

        // 5. 匹配不上也保留来源。
        return source.copy(
            workId = null,
            matchMethod = MatchMethod.NONE,
            matchConfidence = MatchConfidence.NONE,
            candidateWorkIds = emptyList(),
        )
    }

    /** 人工映射保持幂等：已经确认过的 VNDB 匹配不会在第二次解析时退化成 manual。 */
    private fun confirmedMethod(source: SourceRecord, game: Game): MatchMethod {
        if (source.matchMethod == MatchMethod.MANUAL) return MatchMethod.MANUAL
        val declared = source.vndbId?.trim()
        val actual = game.vndbId?.trim()
        val vndbConsistent = source.matchMethod == MatchMethod.VNDB_ID &&
            !declared.isNullOrEmpty() &&
            !actual.isNullOrEmpty() &&
            declared.equals(actual, ignoreCase = true)
        return if (vndbConsistent) MatchMethod.VNDB_ID else MatchMethod.MANUAL
    }

    private fun exactMatches(source: SourceRecord, games: List<Game>): List<String> {
        val title = normalizeTitle(source.pageTitle)
        if (title.isEmpty()) return emptyList()
        return games
            .filter { game -> titlesOf(game).any { normalizeTitle(it) == title } }
            .map { it.id }
            .distinct()
    }

    private fun fuzzyMatches(source: SourceRecord, games: List<Game>): List<String> {
        val title = normalizeTitle(source.pageTitle)
        if (title.length < MIN_FUZZY_LENGTH) return emptyList()
        return games
            .asSequence()
            .mapNotNull { game ->
                val best = titlesOf(game)
                    .map { candidate -> similarity(title, normalizeTitle(candidate)) }
                    .maxOrNull() ?: 0.0
                if (best >= FUZZY_THRESHOLD) game.id to best else null
            }
            .sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })
            .map { it.first }
            .take(MAX_CANDIDATES)
            .toList()
    }

    private fun titlesOf(game: Game): List<String> =
        buildList {
            add(game.title)
            game.originalTitle?.let { add(it) }
            addAll(game.aliases)
        }.filter { it.isNotBlank() }

    /**
     * 标题相似度，0..1。归一化后完全相同为 1；
     * 一方包含另一方（且较短一方至少 3 个字符）给固定高分；
     * 其余用编辑距离比例。只用于产生候选，不用于自动确认。
     */
    fun similarity(first: String, second: String): Double {
        if (first.isEmpty() || second.isEmpty()) return 0.0
        if (first == second) return 1.0
        val shorter = minOf(first.length, second.length)
        if (shorter >= MIN_FUZZY_LENGTH && (first.contains(second) || second.contains(first))) {
            return CONTAINMENT_SCORE
        }
        val maxLength = maxOf(first.length, second.length)
        return 1.0 - levenshtein(first, second).toDouble() / maxLength
    }

    /** 去掉大小写与空白 / 标点差异，只保留字母和数字。 */
    fun normalizeTitle(raw: String): String =
        raw.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private fun normalizeVndbId(raw: String?): String =
        raw?.trim()?.lowercase(Locale.ROOT).orEmpty()

    private fun levenshtein(first: String, second: String): Int {
        if (first.isEmpty()) return second.length
        if (second.isEmpty()) return first.length
        var previous = IntArray(second.length + 1) { it }
        var current = IntArray(second.length + 1)
        for (i in 1..first.length) {
            current[0] = i
            for (j in 1..second.length) {
                val cost = if (first[i - 1] == second[j - 1]) 0 else 1
                current[j] = minOf(
                    previous[j] + 1,
                    current[j - 1] + 1,
                    previous[j - 1] + cost,
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[second.length]
    }
}
