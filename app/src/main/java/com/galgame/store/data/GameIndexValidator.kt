package com.galgame.store.data

import com.galgame.store.data.content.AgeSuitability
import com.galgame.store.data.vndb.VndbId

/** 索引校验结果。 */
sealed interface IndexValidation {
    data class Valid(val index: GameIndex) : IndexValidation

    data class Invalid(val reasons: List<String>) : IndexValidation {
        val message: String get() = "索引校验失败：" + reasons.joinToString("；")
    }
}

/**
 * 索引的结构 / 字段 / 内容策略校验。
 *
 * 只有通过校验的索引才允许进入界面或写入缓存：无效响应绝不能覆盖最后一份有效缓存。
 * 这里的规则对「内置 assets」和「远程 JSON」完全一致。
 */
object GameIndexValidator {

    const val SUPPORTED_SCHEMA_VERSION = 1
    const val MAX_GAMES = 2_000
    const val MAX_SOURCES = 5_000

    /** id 会作为导航参数使用，因此限制字符集，避免出现 / ? # 等破坏路由的字符。 */
    private val ID_PATTERN = Regex("^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$")

    /** 封面只允许 APK 内 covers/ 目录下的单层文件名；禁止路径穿越和远程地址。 */
    private val COVER_ASSET_PATTERN = Regex("^covers/[A-Za-z0-9][A-Za-z0-9._-]{0,80}\\.(jpg|jpeg|png|webp)$", RegexOption.IGNORE_CASE)

    /** 成人向标记；只用于 SFW/NSFW 界面过滤和兼容工具函数，主索引流程不再强制剔除。 */
    private val ADULT_MARKERS = listOf("r18", "18+", "18禁", "成人", "工口", "里番", "adult")

    fun validate(index: GameIndex): IndexValidation {
        val reasons = mutableListOf<String>()

        if (index.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            reasons += "不支持的 schemaVersion=" + index.schemaVersion + "（当前支持 " + SUPPORTED_SCHEMA_VERSION + "）"
        }
        if (index.games.isEmpty()) {
            reasons += "games 为空"
        }
        if (index.games.size > MAX_GAMES) {
            reasons += "条目数量 " + index.games.size + " 超过上限 " + MAX_GAMES
        }

        val seenIds = HashSet<String>()
        index.games.forEachIndexed { position, game ->
            val where = "第 " + (position + 1) + " 条" + (if (game.id.isBlank()) "" else "（" + game.id + "）")
            if (game.id.isBlank()) {
                reasons += where + "缺少 id"
            } else {
                if (!seenIds.add(game.id)) reasons += where + "的 id 重复：" + game.id
                if (!ID_PATTERN.matches(game.id)) reasons += where + "的 id 含非法字符：" + game.id
            }
            if (game.title.isBlank()) reasons += where + "缺少 title"
            if (game.developer.isBlank()) reasons += where + "缺少 developer"
            if (game.ageRating.isBlank()) reasons += where + "缺少 ageRating（内容分级）"
            game.vndbId?.let { id ->
                if (!VndbId.isValid(id)) {
                    reasons += where + "的 vndbId 格式无效：" + id
                }
            }
            game.coverAsset?.let { path ->
                if (!COVER_ASSET_PATTERN.matches(path)) {
                    reasons += where + "的 coverAsset 必须是 covers/ 下的图片文件：" + path
                }
            }
            game.downloads.forEach { entry ->
                val url = entry.url
                if (url != null && !url.startsWith("http://", true) && !url.startsWith("https://", true)) {
                    reasons += where + "的下载入口 " + entry.kind + " 地址协议无效：" + url
                }
            }
        }

        if (index.sources.size > MAX_SOURCES) {
            reasons += "来源数量 " + index.sources.size + " 超过上限 " + MAX_SOURCES
        }
        val seenSourceIds = HashSet<String>()
        index.sources.forEachIndexed { position, source ->
            val where = "来源第 " + (position + 1) + " 条" + (if (source.id.isBlank()) "" else "（" + source.id + "）")
            if (source.id.isBlank()) {
                reasons += where + "缺少 id"
            } else {
                if (!seenSourceIds.add(source.id)) reasons += where + "的 id 重复：" + source.id
                if (!ID_PATTERN.matches(source.id)) reasons += where + "的 id 含非法字符：" + source.id
            }
            if (!source.pageUrl.startsWith("https://", ignoreCase = true)) {
                reasons += where + "的来源页面地址必须为 HTTPS：" + source.pageUrl
            }
            if (source.pageTitle.isBlank()) reasons += where + "缺少 pageTitle"
            source.vndbId?.let { id ->
                if (!VndbId.isValid(id)) {
                    reasons += where + "的 vndbId 格式无效：" + id
                }
            }
            val workId = source.workId
            if (!workId.isNullOrBlank() && !seenIds.contains(workId)) {
                reasons += where + "的 workId 指向不存在的作品：" + workId
            }
        }

        if (reasons.isNotEmpty()) {
            return IndexValidation.Invalid(reasons.take(8))
        }
        return IndexValidation.Valid(index)
    }

    fun isAdult(game: Game): Boolean {
        if (game.ageSuitability == AgeSuitability.ADULT) return true
        val rating = game.ageRating.lowercase()
        return ADULT_MARKERS.any { rating.contains(it.lowercase()) }
    }

    /**
     * 过滤掉明确标注为成人向的条目及其来源，其余原样保留。
     *
     * 来源不能脱离作品单独留下：挂在被过滤作品上的来源会被一起移除；
     * 只是「候选」指向被过滤作品的 id 也会被剔除。
     * 没有任何条目被过滤时返回同一实例，保持既有测试语义。
     */
    fun withoutAdultContent(index: GameIndex): GameIndex {
        val allowed = index.games.filterNot { isAdult(it) }
        if (allowed.size == index.games.size) return index

        val allowedIds = allowed.mapTo(HashSet()) { it.id }
        val sources = index.sources.mapNotNull { source ->
            val workId = source.workId
            if (!workId.isNullOrBlank() && !allowedIds.contains(workId)) return@mapNotNull null

            val candidates = source.candidateWorkIds.filter { allowedIds.contains(it) }
            if (candidates == source.candidateWorkIds) {
                source
            } else {
                val stillCandidate = source.matchConfidence == MatchConfidence.CANDIDATE && candidates.isNotEmpty()
                source.copy(
                    candidateWorkIds = candidates,
                    matchMethod = if (stillCandidate) source.matchMethod else MatchMethod.NONE,
                    matchConfidence = if (stillCandidate) source.matchConfidence else MatchConfidence.NONE,
                )
            }
        }
        return index.copy(games = allowed, sources = sources)
    }
}
