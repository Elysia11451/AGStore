package com.galgame.store.data.matcher

import com.galgame.store.data.content.AgeSuitability
import com.galgame.store.data.content.effectiveAgeSuitability
import com.galgame.store.data.search.SearchWork
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 匹配阈值与算法参数的唯一来源。
 *
 * 阈值集中在这里，不允许散落在 Matcher、ViewModel 或 UI 里。
 * 这些是 R6.3 的初始工程参数，不是准确率承诺；真实样本回归后可以调整，
 * 但调整时必须同时提升 [ALGORITHM_VERSION]，让旧的自动匹配可以重新评估，
 * 同时保留人工确认/拒绝。
 */
object MatcherConfig {
    const val ALGORITHM_VERSION = "r6.4-matcher-1"

    /** 95 分及以上且分差足够，才允许自动确认。 */
    const val AUTO_CONFIRM_SCORE = 95

    /** 80..94 分进入待确认；低于 80 视为没有找到匹配。 */
    const val REVIEW_SCORE = 80

    /** 第一、第二候选至少相差 8 分；接近时不自动选。 */
    const val MIN_MARGIN = 8

    /** 来源明确提供且通过核验的 VNDB ID。 */
    const val EXPLICIT_ID_SCORE = 100

    const val PRIMARY_EXACT_SCORE = 98
    const val OFFICIAL_EXACT_SCORE = 97
    const val ALIAS_EXACT_SCORE = 96

    /** 模糊名称最多 94 分：名称相似本身不足以自动确认。 */
    const val FUZZY_CAP = 94

    const val DEVELOPER_BONUS = 2
    const val YEAR_BONUS = 1
    const val DEVELOPER_CONFLICT_PENALTY = 10
    const val YEAR_CONFLICT_PENALTY = 8

    /** 续作/重制/合集标记冲突时，总分封顶到待确认区间。 */
    const val EDITION_CONFLICT_CAP = 79

    /** 来源声明的 VNDB ID 与 VNDB 标题差异过大时，不自动确认。 */
    const val EXPLICIT_TITLE_CONFLICT_THRESHOLD = 0.45

    const val MAX_QUERIES_PER_WORK = 3
    const val CANDIDATE_RESULTS = 10
    const val MAX_CANDIDATE_WORKS_PER_RUN = 8
    const val MAX_EXPLICIT_VERIFICATIONS_PER_RUN = 3
    const val CANDIDATE_CACHE_TTL_MILLIS = 12L * 60 * 60 * 1000
    const val VNDB_REQUEST_INTERVAL_MILLIS = 350L
    const val PROVIDER_WORK_LIMIT = 500
}

/** 匹配状态。人工结论优先于任何后续自动匹配。 */
@Serializable
enum class MatchStatus(val displayName: String) {
    @SerialName("auto_confirmed")
    AUTO_CONFIRMED("自动确认"),

    @SerialName("manual_confirmed")
    MANUAL_CONFIRMED("人工确认"),

    @SerialName("review_required")
    REVIEW_REQUIRED("待确认"),

    @SerialName("rejected")
    REJECTED("已拒绝"),

    @SerialName("unmatched")
    UNMATCHED("未匹配");

    val isConfirmed: Boolean
        get() = this == AUTO_CONFIRMED || this == MANUAL_CONFIRMED

    val isManual: Boolean
        get() = this == MANUAL_CONFIRMED || this == REJECTED
}

/**
 * 资源站中的作品记录。
 *
 * providerWorkId 优先使用来源自己的稳定作品 ID（鲲的 work.id、LetMoe 的 work_id）；
 * 没有稳定 ID 时使用规范化后的作品页面地址。**绝不使用资源帖标题作为永久身份。**
 */
@Serializable
data class ProviderWork(
    val providerId: String,
    val providerWorkId: String,
    val providerWorkTitle: String,
    val providerAliases: List<String> = emptyList(),
    val providerOriginalTitle: String? = null,
    val developer: String = "",
    val releasedYear: Int? = null,
    val pageUrl: String = "",
    val updatedAtMillis: Long? = null,
    /** "external_id" 或 "normalized_url"，用于说明身份来源。 */
    val stableIdSource: String = "external_id",
    val canonicalWorkId: String = "",
) {
    val key: String get() = providerId + "|" + providerWorkId
}

/**
 * VNDB 作品与某个资源站作品之间的对应关系。
 *
 * 这是 R6.3 最重要的新关系；它不替代任何一侧的作品记录，也不删除不同 VNDB ID 的作品。
 * 同一 canonical 作品可以有多条来源匹配；同一来源也可以有多条不同作品记录。
 */
@Serializable
data class WorkSourceMatch(
    val id: String,
    val canonicalWorkId: String,
    val vndbId: String,
    val providerId: String,
    val providerWorkId: String,
    val confidenceScore: Int,
    val matchStatus: MatchStatus,
    val matchedEvidence: List<String> = emptyList(),
    val algorithmVersion: String = MatcherConfig.ALGORITHM_VERSION,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val confirmedAt: Long? = null,
    /** 第一、第二候选分差；用于解释「为什么不自动确认」。 */
    val margin: Int = 0,
    /** 待确认时展示的候选列表（最多 3 个），不用于合并。 */
    val candidateVndbIds: List<String> = emptyList(),
    val candidateVndbTitle: String? = null,
    val providerWorkTitle: String? = null,
    /** VNDB 用户评分与投票数；**不是**网盘下载次数。 */
    val vndbRating: Double? = null,
    val vndbVotecount: Int? = null,
    /**
     * R6.4 增量匹配指纹：来源作品身份 + canonical 身份 + 规则版本 + 算法版本的哈希。
     * 指纹不变、算法版本不变时，搜索/启动不再重复做同一轮模糊评分。
     */
    val inputFingerprint: String = "",
    /** 产出这条关系的来源规则版本；规则包升级会让指纹变化，从而只重算受影响的来源作品。 */
    val providerRuleVersion: Int = 0,
) {
    val key: String get() = providerId + "|" + providerWorkId
}

@Serializable
data class MatcherState(
    val schemaVersion: Int = 1,
    val algorithmVersion: String = MatcherConfig.ALGORITHM_VERSION,
    val updatedAtMillis: Long = 0L,
    val matches: List<WorkSourceMatch> = emptyList(),
    val providerWorks: List<ProviderWork> = emptyList(),
)

data class MatcherStats(
    val providerWorks: Int = 0,
    val autoConfirmed: Int = 0,
    val manualConfirmed: Int = 0,
    val reviewRequired: Int = 0,
    val rejected: Int = 0,
    val unmatched: Int = 0,
    val candidateQueries: Int = 0,
    val degraded: Boolean = false,
    /** R6.4：本轮直接复用持久化关系、没有重新评分的来源作品数量。 */
    val reused: Int = 0,
    /** R6.4：本轮真正执行评分/核验的来源作品数量。 */
    val evaluated: Int = 0,
) {
    val confirmed: Int get() = autoConfirmed + manualConfirmed
}

data class MatcherRunResult(
    val works: List<SearchWork>,
    val state: MatcherState,
    val stats: MatcherStats,
)

/**
 * CanonicalWork 的只读视图：复用 [SearchWork] 的现有字段，不另建一套完整作品数据库。
 * 持久化仍然只有 canonical SearchWork + MatcherState。
 */
data class CanonicalWork(
    val canonicalId: String,
    val vndbId: String?,
    val title: String,
    val originalTitle: String?,
    val localizedTitles: List<String>,
    val aliases: List<String>,
    val developer: String,
    val releasedYear: Int?,
    val summary: String,
    val coverUrl: String?,
    val sourceNames: List<String>,
    val ageSuitability: AgeSuitability,
)

fun SearchWork.toCanonicalWork(): CanonicalWork = CanonicalWork(
    canonicalId = id,
    vndbId = vndbId?.takeIf { it.isNotBlank() },
    title = title,
    originalTitle = originalTitle,
    localizedTitles = (aliases + listOfNotNull(originalTitle, title)).distinct(),
    aliases = aliases,
    developer = developer,
    releasedYear = releaseYear,
    summary = summary,
    coverUrl = coverUrl,
    sourceNames = allSourceNames,
    ageSuitability = effectiveAgeSuitability(),
)

/** 稳定匹配 ID：来源 + 来源作品 ID；标题变化不会产生新关系。 */
fun matchIdOf(providerId: String, providerWorkId: String): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest((providerId + "|" + providerWorkId).toByteArray())
    return "match-" + digest.take(10).joinToString("") { "%02x".format(it) }
}
