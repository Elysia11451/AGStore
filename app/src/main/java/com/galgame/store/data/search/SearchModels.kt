package com.galgame.store.data.search

import com.galgame.store.data.Game
import com.galgame.store.data.content.AgeSuitability
import com.galgame.store.data.content.effectiveAgeSuitability
import com.galgame.store.data.matcher.TitleNormalizer
import com.galgame.store.data.resources.ResourceRecord
import kotlinx.serialization.Serializable

enum class SourceSearchState { READY, EMPTY, FAILED }

data class SourceSearchStatus(
    val ruleId: String,
    val ruleName: String,
    val state: SourceSearchState,
    val count: Int = 0,
    val message: String? = null,
    val elapsedMillis: Long = 0,
)

/**
 * 一个来源返回的作品。id 是跨来源的 canonical ID；sourceNames 保留所有贡献来源。
 * 同一来源的 externalId 只用于去重/追溯，不再直接当作作品身份。
 */
@Serializable
data class SearchWork(
    val id: String,
    val title: String,
    val originalTitle: String? = null,
    /** 标题、原名、其他语言译名、俗称；用于别名搜索与跨来源合并。 */
    val aliases: List<String> = emptyList(),
    val developer: String = "",
    /** 作品简介（只来自作品级资料来源，绝不来自资源帖正文）。 */
    val summary: String = "",
    /** 简介出处，例如 "VNDB" / "鲲 Galgame"；null 表示该来源没有简介。 */
    val summarySource: String? = null,
    /** 来源提供的发行年份；没有就是 null，不猜。 */
    val releaseYear: Int? = null,
    val coverUrl: String? = null,
    val coverAsset: String? = null,
    val pageUrl: String,
    val externalId: String,
    val sourceName: String,
    val sourceNames: List<String> = emptyList(),
    /** 各来源自己的作品 id；只用于回源刷新，不能当跨来源身份。 */
    val sourceExternalIds: Map<String, String> = emptyMap(),
    val vndbId: String? = null,
    val platforms: List<String> = listOf("Android"),
    val languages: List<String> = emptyList(),
    val versionLabel: String? = null,
    val contentRating: String = "sfw",
    /**
     * 年龄适宜性。默认 UNKNOWN 而不是 SFW：未知不等于安全，默认不进入首页推荐。
     * 由来源明确声明（例如鲲的 is_nsfw、LetMoe 的 r18）后才会写入 ALL_AGES/ADULT。
     */
    val ageSuitability: AgeSuitability = AgeSuitability.UNKNOWN,
    val ageSuitabilitySource: String? = null,
    val resources: List<ResourceRecord> = emptyList(),
) {
    val isNsfw: Boolean get() = contentRating.equals("nsfw", ignoreCase = true)

    val allSourceNames: List<String>
        get() = (sourceNames + sourceName).filter { it.isNotBlank() }.distinct()

    /** 标题/原名/别名匹配；支持中英文、缩写（DDLC）和大小写不敏感。 */
    fun matches(query: String): Boolean {
        val q = SearchMerge.normalizeForMatch(query)
        if (q.isEmpty()) return true
        val rawCandidates = (aliases + listOfNotNull(title, originalTitle)).filter { it.isNotBlank() }
        val candidates = rawCandidates.map { SearchMerge.normalizeForMatch(it) }.filter { it.isNotEmpty() }
        if (candidates.any { it.contains(q) || (q.length >= 3 && q.contains(it)) }) return true
        // 英文缩写：Doki Doki Literature Club -> ddlc。
        return rawCandidates.any { SearchMerge.acronymOfTitle(it) == q }
    }

    fun toGame(): Game = Game(
        id = id,
        title = title,
        originalTitle = originalTitle,
        developer = developer.ifBlank { allSourceNames.firstOrNull().orEmpty() },
        releaseYear = releaseYear ?: 0,
        ageRating = when (effectiveAgeSuitability()) {
            AgeSuitability.ADULT -> "18+（来源标注）"
            AgeSuitability.ALL_AGES -> "全年龄（来源标注）"
            AgeSuitability.UNKNOWN -> "年龄未确认"
        },
        ageSuitability = effectiveAgeSuitability(),
        tagline = when {
            resources.any { it.downloadUrl != null } -> "网络发现 · 有可下载入口"
            resources.any { it.access == com.galgame.store.data.resources.ResourceAccess.CLOUD } ->
                "网络发现 · 网盘入口"
            resources.isNotEmpty() -> "网络发现 · 官方入口"
            else -> "网络发现 · 仅资料"
        },
        summary = summary,
        summarySource = summarySource,
        genres = listOf("网络发现"),
        platforms = platforms,
        languages = languages,
        accentColor = "#2F5D8A",
        isDemo = false,
        coverUrl = coverUrl,
        aliases = aliases,
        sourceName = allSourceNames.joinToString(" / "),
        externalId = externalId,
        discovered = true,
        vndbId = vndbId,
    )
}

data class SearchOutcome(
    val query: String,
    val works: List<SearchWork>,
    val statuses: List<SourceSearchStatus>,
    val fromCache: Boolean = false,
) {
    val allFailed: Boolean
        get() = statuses.isNotEmpty() && statuses.all { it.state == SourceSearchState.FAILED }
    val anySuccess: Boolean
        get() = statuses.any { it.state == SourceSearchState.READY || it.state == SourceSearchState.EMPTY }
    val partial: Boolean
        get() = statuses.any { it.state == SourceSearchState.FAILED } && anySuccess
}

object SearchMerge {
    /**
     * 同一 canonical 作品合并多个来源记录，保留所有 Resources 的 provider/原始入口。
     *
     * 1.1.0 身份规则：
     * 1. 两边都有明确 VNDB ID 时，只有 ID 相同才合并；不同 VNDB ID 永不因标题相似而合并；
     * 2. 另一边没有 VNDB ID 时（无论哪一边），共享规范化标题/原名/别名键即可合并，
     *    让「资料源 + 资源站」的同一作品只显示一条结果；
     * 3. 两边都有 VNDB ID 且不同，说明是不同作品，绝不能因标题相同合并；
     * 4. 已有 canonical ID 优先保留，避免收藏因新来源补全资料而失联。
     */
    fun merge(
        works: List<SearchWork>,
        knownIds: Map<String, String> = emptyMap(),
    ): List<SearchWork> {
        if (works.isEmpty()) return emptyList()
        val parent = IntArray(works.size) { it }
        val vndbIds = works.map { work ->
            work.vndbId?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        }
        val rootVndb = arrayOfNulls<String>(works.size)
        vndbIds.forEachIndexed { index, id -> rootVndb[index] = id }

        fun find(index: Int): Int {
            var current = index
            while (parent[current] != current) {
                parent[current] = parent[parent[current]]
                current = parent[current]
            }
            return current
        }

        fun union(a: Int, b: Int): Boolean {
            val ra = find(a)
            val rb = find(b)
            if (ra == rb) return true
            val left = rootVndb[ra]
            val right = rootVndb[rb]
            if (left != null && right != null && left != right) return false
            parent[rb] = ra
            if (rootVndb[ra] == null) rootVndb[ra] = right
            return true
        }

        val owners = HashMap<String, MutableList<Int>>()
        works.forEachIndexed { index, work ->
            identityKeys(work).forEach { key ->
                val existing = owners.getOrPut(key) { mutableListOf() }
                existing.forEach { other ->
                    val otherVndb = vndbIds[other]
                    val currentVndb = vndbIds[index]
                    val canMerge = key.startsWith("vndb:") ||
                        !(otherVndb != null && currentVndb != null && otherVndb != currentVndb)
                    if (canMerge) union(other, index)
                }
                existing += index
            }
        }

        val groups = works.indices.groupBy { find(it) }.values
        return groups.map { indices ->
            val group = indices.map { works[it] }
            val keys = group.flatMap { identityKeys(it) }.distinct().toSet()
            val canonical = canonicalId(keys, group, knownIds)
            val primary = group.firstOrNull { !it.vndbId.isNullOrBlank() } ?: group.first()
            val resources = group.flatMap { it.resources }
                .associateBy { it.id }
                .values
                .map { it.copy(workId = canonical) }
            // 简介只认作品级来源：VNDB 优先，其次其他作品级简介（如鲲的作品介绍）。
            // 资源帖正文不会出现在 summary 里，这里也就不可能被选中。
            val synopsis = group
                .filter { it.summary.isNotBlank() }
                .minByOrNull { work ->
                    when {
                        work.summarySource?.equals(SynopsisResolver.VNDB, true) == true -> 0
                        !work.vndbId.isNullOrBlank() -> 1
                        else -> 2
                    }
                }
            val aliases = (group.flatMap { work ->
                work.aliases + listOfNotNull(work.title, work.originalTitle)
            }).filter { it.isNotBlank() }.distinct()
            val ages = group.map { it.effectiveAgeSuitability() }
            val age = when {
                ages.any { it == AgeSuitability.ADULT } -> AgeSuitability.ADULT
                ages.any { it == AgeSuitability.ALL_AGES } -> AgeSuitability.ALL_AGES
                else -> AgeSuitability.UNKNOWN
            }
            val ageSource = group
                .firstOrNull { it.effectiveAgeSuitability() == age }
                ?.ageSuitabilitySource
            primary.copy(
                id = canonical,
                sourceNames = group.flatMap { it.allSourceNames }.distinct(),
                sourceExternalIds = buildMap {
                    group.forEach { work -> putAll(work.sourceExternalIds) }
                },
                aliases = aliases,
                vndbId = group.firstNotNullOfOrNull { it.vndbId?.takeIf(String::isNotBlank) },
                coverUrl = group.firstNotNullOfOrNull { it.coverUrl },
                coverAsset = group.firstNotNullOfOrNull { it.coverAsset },
                summary = synopsis?.summary.orEmpty(),
                summarySource = synopsis?.summarySource,
                developer = group.firstNotNullOfOrNull { it.developer.takeIf(String::isNotBlank) }.orEmpty(),
                releaseYear = group.firstNotNullOfOrNull { it.releaseYear },
                platforms = group.flatMap { it.platforms }.distinct(),
                languages = group.flatMap { it.languages }.distinct(),
                contentRating = if (age == AgeSuitability.ADULT) "nsfw" else "sfw",
                ageSuitability = age,
                ageSuitabilitySource = ageSource,
                resources = resources,
            )
        }.sortedWith(
            compareByDescending<SearchWork> { it.resources.any { r -> r.isUsableDownloadEntry } }
                .thenByDescending { it.resources.isNotEmpty() }
                .thenBy { it.title.lowercase() },
        )
    }

    fun stableId(source: String, externalId: String, pageUrl: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val hash = digest.digest((source + "|" + externalId + "|" + pageUrl).toByteArray())
        return "remote-" + hash.take(8).joinToString("") { "%02x".format(it) }
    }

    /**
     * R6.3 起复用 TitleNormalizer：NFKC、大小写、全半角、标点归一，
     * 但保留数字、罗马数字、续作/重制/版本标记。旧实现会删除「重制版」「手机版」，
     * 这正是 R6.3 禁止的破坏性归一。
     */
    fun normalizeTitle(title: String): String = TitleNormalizer.matchKey(title)

    /** 只保留文字和数字，用于别名包含/缩写匹配，不截断副标题。 */
    fun normalizeForMatch(text: String): String =
        text.lowercase().filter { it.isLetterOrDigit() }

    /** 对原始标题生成英文缩写（取拉丁单词首字母）；没有空格时返回空串。 */
    fun acronymOfTitle(title: String): String {
        val words = title.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotBlank() }
        if (words.size < 2) return ""
        return words.joinToString("") { it.first().lowercase() }
    }

    /**
     * 中文资源站常用「CLANNAD | 克兰纳德」这种竖线分隔写法。
     * 完整写法与分隔后的每一段都作为身份键；不截断副标题，不删除版本标记。
     */
    private fun titleVariants(raw: String): List<String> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()
        val variants = mutableListOf(text)
        if (text.contains('|') || text.contains('｜')) {
            text.split('|', '｜').map { it.trim() }.filter { it.isNotBlank() }.forEach(variants::add)
        }
        return variants.distinct()
    }

    fun identityKeys(work: SearchWork): Set<String> {
        val keys = linkedSetOf<String>()
        work.vndbId?.takeIf { it.isNotBlank() }?.let { keys += "vndb:" + it.lowercase() }
        (work.aliases + listOfNotNull(work.title, work.originalTitle)).forEach { name ->
            titleVariants(name).forEach { variant ->
                val normalized = normalizeTitle(variant)
                if (normalized.isNotBlank()) keys += "title:" + normalized
            }
        }
        if (keys.isEmpty()) keys += "source:" + work.sourceName + ":" + work.externalId
        return keys
    }

    fun identityKey(work: SearchWork): String = identityKeys(work).first()

    private fun canonicalId(keys: Set<String>, group: List<SearchWork>, knownIds: Map<String, String>): String {
        val groupIds = group.map { it.id }.toSet()
        val knownValues = keys.mapNotNull { knownIds[it] }.distinct()
        val knownInGroup = knownValues.filter { it in groupIds }
        // 优先保留已经有资源的用户可见来源 ID，避免和 VNDB 资料合并后收藏失联。
        val withResources = group.filter { it.resources.isNotEmpty() }.map { it.id }.toSet()
        knownInGroup.firstOrNull { it in withResources }?.let { return it }
        knownInGroup.firstOrNull()?.let { return it }
        // 只接受属于当前合并组的旧 ID；共享标题的另一个作品不能把自己的 ID 带进来。
        val vndb = group.firstNotNullOfOrNull { it.vndbId?.takeIf(String::isNotBlank) }
        if (vndb != null) return "vndb:" + vndb.lowercase()
        val stableKey = keys.minOrNull() ?: group.first().externalId
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val suffix = digest.digest(stableKey.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        return "work:" + suffix
    }
}
