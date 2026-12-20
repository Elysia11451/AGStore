package com.galgame.store.data

import com.galgame.store.data.content.AgeSuitability
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 下载入口类型。
 *
 * M0 只定义三种入口的语义与展示方式，不接入任何真实资源：
 * - [DIRECT_LINK] 直链下载（文件直链 / CDN）
 * - [CLOUD_SHARE] 网盘分享（需要后续解析提取码，M0 不实现）
 * - [SOURCE_PAGE] 原始资源页面（发布者页面 / 来源站）
 */
@Serializable
enum class DownloadKind {
    @SerialName("direct_link")
    DIRECT_LINK,

    @SerialName("cloud_share")
    CLOUD_SHARE,

    @SerialName("source_page")
    SOURCE_PAGE;

    val displayName: String
        get() = when (this) {
            DIRECT_LINK -> "直链下载"
            CLOUD_SHARE -> "网盘分享"
            SOURCE_PAGE -> "原始资源页"
        }
}

/** 单条下载入口。M0 阶段 [url] 恒为 null，[available] 恒为 false。 */
@Serializable
data class DownloadEntry(
    val kind: DownloadKind,
    val label: String,
    val url: String? = null,
    val available: Boolean = false,
    val note: String? = null,
)


/**
 * 来源站点。
 *
 * 封闭词表：新增站点应增加枚举项，而不是写自由字符串，避免「dlsite / DLsite / dlsite.com」
 * 之类同义写法让展示和匹配失控。展示可用 [SourceRecord.siteName] 覆盖。
 */
@Serializable
enum class SourceSite(val displayName: String) {
    @SerialName("dlsite")
    DLSITE("DLsite"),

    @SerialName("booth")
    BOOTH("BOOTH"),

    @SerialName("steam")
    STEAM("Steam"),

    @SerialName("github")
    GITHUB("GitHub"),

    @SerialName("official")
    OFFICIAL("官方站点"),

    @SerialName("test")
    TEST("测试来源"),

    @SerialName("other")
    OTHER("其他来源"),
}

/** 资源可用状态。与「匹配可信度」正交：确认了是哪部作品，不代表资源可用。 */
@Serializable
enum class SourceAvailability(val displayName: String) {
    @SerialName("available")
    AVAILABLE("可用"),

    @SerialName("unavailable")
    UNAVAILABLE("不可用"),

    @SerialName("unknown")
    UNKNOWN("未知"),
}

/**
 * 核验依据：这条来源的可用状态是谁、以什么方式得出的。
 *
 * 刻意把「来源方声明」和「AG Store 人工核验」分成两个值，
 * 任何界面都不能把前者显示成后者。
 */
@Serializable
enum class VerificationBasis(val displayName: String) {
    @SerialName("source_declared")
    SOURCE_DECLARED("来源方声明已核验"),

    @SerialName("manual")
    MANUAL("AG Store 人工核验"),

    /** 只确认过链接能打开；资源本身是否可用仍未确认。 */
    @SerialName("http_only")
    HTTP_ONLY("仅链接可访问"),

    @SerialName("unverified")
    UNVERIFIED("未核验"),
}

/** 匹配依据。 */
@Serializable
enum class MatchMethod(val displayName: String) {
    @SerialName("vndb_id")
    VNDB_ID("VNDB ID 匹配"),

    @SerialName("manual")
    MANUAL("人工映射"),

    @SerialName("title_exact")
    TITLE_EXACT("标题精确匹配"),

    @SerialName("title_fuzzy")
    TITLE_FUZZY("标题模糊匹配"),

    @SerialName("none")
    NONE("未匹配"),
}

/** 匹配可信度。与 [SourceAvailability] 相互独立。 */
@Serializable
enum class MatchConfidence(val displayName: String) {
    @SerialName("confirmed")
    CONFIRMED("已确认"),

    /** 只是候选，绝不自动关联到作品。 */
    @SerialName("candidate")
    CANDIDATE("待确认候选"),

    @SerialName("none")
    NONE("无"),
}

/** 一条游戏条目。字段刻意保持索引友好，方便后续从远端 JSON 直接映射。 */
@Serializable
data class Game(
    val id: String,
    val title: String,
    val originalTitle: String? = null,
    val developer: String,
    val releaseYear: Int,
    val ageRating: String,
    /** 年龄适宜性；首页推荐只接受 ALL_AGES，ADULT/UNKNOWN 默认隐藏。 */
    val ageSuitability: AgeSuitability = AgeSuitability.UNKNOWN,
    val tagline: String,
    /** 作品简介；不来自资源帖，缺失时为空字符串（界面显示空状态）。 */
    val summary: String,
    /** 简介出处（"VNDB" 等）；用于详情页标注来源。 */
    val summarySource: String? = null,
    val genres: List<String> = emptyList(),
    val platforms: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val rating: Double? = null,
    val playtimeHours: Int? = null,
    val accentColor: String = "#007AFF",
    val isDemo: Boolean = true,
    val downloads: List<DownloadEntry> = emptyList(),
    /** 别名 / 俗称 / 其他语言译名，供搜索与来源匹配使用。 */
    val aliases: List<String> = emptyList(),
    /** 指向 VNDB 作品的稳定 ID（如 "v17"）。只作外部指针，不参与路由。 */
    val vndbId: String? = null,
    /**
     * 随 APK 打包的真实封面资源路径，例如 "covers/narcissu.jpg"。
     *
     * 封面来自作品官方商店 / 官方发布页，只做目录展示；没有封面时保持 null，
     * 界面回退到纯色首字占位，不伪造图片。
     */
    val coverAsset: String? = null,
    /** 运行时从公开来源取得的封面 URL；仅用于动态搜索结果，不写回索引。 */
    val coverUrl: String? = null,
    /** 动态搜索结果对应的来源名称；本地目录作品为 null。 */
    val sourceName: String? = null,
    /** 动态搜索结果在来源内的稳定标识；仅作展示/去重，不作为跨来源作品身份。 */
    val externalId: String? = null,
    /** 是否为运行时发现的作品，而非内置/远程索引作品。 */
    val discovered: Boolean = false,
) {
    /** 封面占位块上显示的首字。 */
    val initial: String
        get() = title.take(1)
}

/** 索引文件根节点。bundled asset 与后续 GitHub raw JSON 共用同一 schema。 */
@Serializable
data class GameIndex(
    val schemaVersion: Int = 1,
    val updatedAt: String = "",
    val isDemoData: Boolean = true,
    val disclaimer: String = "",
    val source: IndexSourceInfo? = null,
    val games: List<Game> = emptyList(),
    /** 来源记录，与 games 平级；允许存在暂未匹配到作品的来源。 */
    val sources: List<SourceRecord> = emptyList(),
)

/** 索引来源描述，便于详情页展示数据来源。 */
@Serializable
data class IndexSourceInfo(
    val kind: String,
    val path: String? = null,
    val note: String? = null,
)

/**
 * 一条来源记录：某个站点上的某个页面，以及它和作品的匹配情况。
 *
 * [workId] 允许为 null：未匹配的来源是合法数据，不得为了「显示完整」强行关联。
 * [availability]（资源是否可用）与 [matchConfidence]（我们有多确定它属于哪部作品）
 * 是两个独立维度，不能用一个字段表达。
 */
@Serializable
data class SourceRecord(
    val id: String,
    val site: SourceSite,
    /** 来源页面地址，校验器要求必须是 https://。 */
    val pageUrl: String,
    /** 来源页面自己显示的标题，原样记录；匹配时使用这个标题。 */
    val pageTitle: String,
    /** 指向 Game.id；null / 空白表示未匹配。 */
    val workId: String? = null,
    /** 展示名，可空；为空时回落到 [site] 的词表显示名。 */
    val siteName: String? = null,
    /** 来源页面声明的 VNDB 作品 ID，用于明确身份匹配（如 "v17"）。 */
    val vndbId: String? = null,
    val languages: List<String> = emptyList(),
    val platforms: List<String> = emptyList(),
    /** 来源标注的版本；没有就是 null，不猜、不补默认值。 */
    val versionLabel: String? = null,
    val availability: SourceAvailability = SourceAvailability.UNKNOWN,
    val verificationBasis: VerificationBasis = VerificationBasis.UNVERIFIED,
    /** 最近一次核验时间；null 表示没有记录（不伪造时间）。 */
    val checkedAtMillis: Long? = null,
    val note: String? = null,
    /** 以下三项是加载时由 [SourceMatcher] 计算的派生结果。 */
    val matchMethod: MatchMethod = MatchMethod.NONE,
    val matchConfidence: MatchConfidence = MatchConfidence.NONE,
    /** 相似候选（只做提示，不自动关联）。 */
    val candidateWorkIds: List<String> = emptyList(),
)
