package com.galgame.store.data.rules

import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.ProviderCapability
import com.galgame.store.data.sources.SourceVerification
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class SourceRuleType {
    @SerialName("public_json")
    PUBLIC_JSON,

    @SerialName("public_html")
    PUBLIC_HTML,

    @SerialName("github_releases")
    GITHUB_RELEASES,

    @SerialName("github_search")
    GITHUB_SEARCH,

    @SerialName("official_store")
    OFFICIAL_STORE,

    /** 鲲 Galgame 公开 API：搜索作品、资源帖、匿名换取网盘链接。 */
    @SerialName("kun_api")
    KUN_API,

    /** NextMoe 未萌开放 API v2：六源对齐的作品资料、封面与简介。 */
    @SerialName("nextmoe_api")
    NEXTMOE_API,

    /** SearchGal 聚合搜索：一次请求汇总多个资源站的入口。 */
    @SerialName("searchgal_api")
    SEARCHGAL_API,
}

@Serializable
enum class RuleAccess {
    @SerialName("direct")
    DIRECT,

    @SerialName("cloud_share")
    CLOUD,

    @SerialName("official_store")
    OFFICIAL_STORE,

    @SerialName("source_page")
    SOURCE_PAGE;

    val displayName: String
        get() = when (this) {
            DIRECT -> "直链下载"
            CLOUD -> "网盘分享"
            OFFICIAL_STORE -> "官方商店"
            SOURCE_PAGE -> "来源页面"
        }

    fun toResourceAccess(): ResourceAccess = when (this) {
        DIRECT -> ResourceAccess.DIRECT
        CLOUD -> ResourceAccess.CLOUD
        OFFICIAL_STORE -> ResourceAccess.OFFICIAL_STORE
        SOURCE_PAGE -> ResourceAccess.SOURCE_PAGE
    }
}

@Serializable
data class RuleFieldMap(
    val title: String = "title",
    val originalTitle: String? = null,
    val url: String? = null,
    val externalId: String? = null,
    val description: String? = null,
    val author: String? = null,
    val cover: String? = null,
    val platform: String? = null,
    val language: String? = null,
    val version: String? = null,
    val sizeBytes: String? = null,
)

/**
 * 只支持实际页面需要的简单选择器：tag、.class、tag.class、tag[attr]、@attr。
 * 不执行 JavaScript，也不支持任意 CSS 函数。
 */
@Serializable
data class HtmlRuleSelectors(
    val result: String = "",
    val title: String = "a",
    val url: String = "a@href",
    val cover: String? = null,
    val description: String? = null,
    val author: String? = null,
    val platformMarker: String? = null,
    val version: String? = null,
)

@Serializable
data class SourceRule(
    val id: String,
    val name: String,
    val version: Int = 1,
    val enabled: Boolean = true,
    val type: SourceRuleType,
    val sourceUrl: String,
    val searchUrlTemplate: String = "",
    /** SearchGal 的备用聚合实例；主实例超时或不可用时按顺序回退。 */
    val fallbackSearchUrls: List<String> = emptyList(),
    val searchMethod: String = "GET",
    val searchBodyTemplate: String? = null,
    val resultPath: String? = null,
    val fields: RuleFieldMap = RuleFieldMap(),
    val selectors: HtmlRuleSelectors? = null,
    val detailUrlTemplate: String? = null,
    val coverUrlTemplate: String? = null,
    val access: RuleAccess = RuleAccess.SOURCE_PAGE,
    val timeoutMillis: Int = 12_000,
    val cacheTtlSeconds: Int = 600,
    val maxResults: Int = 8,
    val repo: String? = null,
    val workId: String? = null,
    val knownTitle: String? = null,
    val licenseLabel: String? = null,
    val contentRating: String = "sfw",
    val enrichment: String? = null,
    val note: String = "",
    /** 该规则能提供哪些能力；资料能力与下载能力分别声明。 */
    val capabilities: List<ProviderCapability> = emptyList(),
    /** 下载来源类型；只有 DOWNLOAD 能力才允许非空。 */
    val sourceKind: DownloadSourceKind? = null,
    /** 是否覆盖多款作品；单款作品官网必须为 false，不能被算作通用资源站。 */
    val multiWork: Boolean = true,
    /** 来源审查状态；未验证/暂停的来源不能被统计成可用下载来源。 */
    val verification: SourceVerification = SourceVerification.UNVERIFIED,
    val verificationNote: String = "",
)

@Serializable
data class SourceRuleFile(
    val schemaVersion: Int = 1,
    val updatedAt: String = "",
    val note: String = "",
    val rules: List<SourceRule> = emptyList(),
)

sealed interface RuleValidation {
    data class Valid(val file: SourceRuleFile) : RuleValidation
    data class Invalid(val reasons: List<String>) : RuleValidation {
        val message: String get() = reasons.joinToString("；")
    }
}

object SourceRuleJson {
    val json = Json {
        ignoreUnknownKeys = false
        isLenient = false
        prettyPrint = true
        encodeDefaults = true
    }

    fun decode(text: String): SourceRuleFile = json.decodeFromString(SourceRuleFile.serializer(), text)
    fun encode(file: SourceRuleFile): String = json.encodeToString(SourceRuleFile.serializer(), file)
}

object SourceRuleValidator {
    const val SUPPORTED_SCHEMA_VERSION = 1
    const val MAX_RULES = 100
    private val ID = Regex("^[a-z0-9][a-z0-9._-]{1,63}$")
    private val REPO = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

    fun validate(file: SourceRuleFile): RuleValidation {
        val reasons = mutableListOf<String>()
        if (file.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            reasons += "不支持的 schemaVersion=" + file.schemaVersion
        }
        if (file.rules.isEmpty()) reasons += "rules 为空"
        if (file.rules.size > MAX_RULES) reasons += "规则数量超过上限 " + MAX_RULES
        val seen = HashSet<String>()
        file.rules.forEachIndexed { index, rule ->
            val where = "第 " + (index + 1) + " 条" + (if (rule.id.isBlank()) "" else "（" + rule.id + "）")
            if (!ID.matches(rule.id)) reasons += where + "的 id 无效"
            if (!seen.add(rule.id)) reasons += where + "的 id 重复"
            if (rule.name.isBlank()) reasons += where + "缺少 name"
            if (rule.version <= 0) reasons += where + "的 version 必须大于 0"
            if (!rule.sourceUrl.startsWith("https://")) reasons += where + "的 sourceUrl 必须为 HTTPS"
            if (rule.timeoutMillis !in 3_000..30_000) reasons += where + "的 timeoutMillis 必须在 3000..30000"
            if (rule.cacheTtlSeconds !in 60..86_400) reasons += where + "的 cacheTtlSeconds 必须在 60..86400"
            if (rule.maxResults !in 1..20) reasons += where + "的 maxResults 必须在 1..20"
            rule.fallbackSearchUrls.forEach { url ->
                if (!url.startsWith("https://")) reasons += where + "的 fallbackSearchUrls 必须为 HTTPS"
            }
            if (ProviderCapability.DOWNLOAD in rule.capabilities && rule.sourceKind == null) {
                reasons += where + "声明了下载能力但缺少 sourceKind"
            }
            if (rule.sourceKind != null && ProviderCapability.DOWNLOAD !in rule.capabilities) {
                reasons += where + "声明了 sourceKind 但没有下载能力"
            }
            if (rule.verification == SourceVerification.SUSPENDED && rule.enabled) {
                reasons += where + "已暂停但 enabled=true"
            }
            if (rule.sourceKind == DownloadSourceKind.RESOURCE_SITE && !rule.multiWork) {
                reasons += where + "资源网站来源必须覆盖多款作品"
            }
            if (ProviderCapability.METADATA in rule.capabilities &&
                ProviderCapability.DOWNLOAD !in rule.capabilities &&
                rule.access == RuleAccess.DIRECT
            ) {
                reasons += where + "资料源不能声明直链下载"
            }
            when (rule.type) {
                SourceRuleType.PUBLIC_JSON, SourceRuleType.PUBLIC_HTML,
                SourceRuleType.GITHUB_SEARCH, SourceRuleType.OFFICIAL_STORE,
                SourceRuleType.KUN_API, SourceRuleType.NEXTMOE_API,
                SourceRuleType.SEARCHGAL_API -> {
                    if (!rule.searchUrlTemplate.startsWith("https://")) {
                        reasons += where + "的 searchUrlTemplate 必须为 HTTPS"
                    }
                    if (!rule.searchUrlTemplate.contains("{query}") &&
                        rule.searchBodyTemplate?.contains("{query}") != true
                    ) {
                        reasons += where + "的 searchUrlTemplate/searchBodyTemplate 缺少 {query}"
                    }
                }
                SourceRuleType.GITHUB_RELEASES -> {
                    if (rule.repo.isNullOrBlank() || !REPO.matches(rule.repo)) {
                        reasons += where + "的 repo 必须是 owner/name"
                    }
                    if (rule.workId.isNullOrBlank()) reasons += where + "缺少 workId"
                }
            }
            if (rule.searchMethod !in setOf("GET", "POST")) reasons += where + "的 searchMethod 只能是 GET/POST"
            if (rule.type == SourceRuleType.PUBLIC_HTML && rule.selectors == null) {
                reasons += where + "的 public_html 缺少 selectors"
            }
            if (rule.type == SourceRuleType.PUBLIC_HTML &&
                (rule.selectors?.result.isNullOrBlank() || rule.selectors?.title.isNullOrBlank())
            ) {
                reasons += where + "的 HTML 选择器缺少 result/title"
            }
            if (rule.type == SourceRuleType.SEARCHGAL_API) {
                if (rule.searchMethod != "POST") {
                    reasons += where + "的 SearchGal 规则必须使用 POST"
                }
                if (rule.searchBodyTemplate.isNullOrBlank() ||
                    !rule.searchBodyTemplate.contains("{query}")
                ) {
                    reasons += where + "的 SearchGal 规则 searchBodyTemplate 必须包含 {query}"
                }
            }
            if (rule.access == RuleAccess.DIRECT && rule.type != SourceRuleType.GITHUB_RELEASES &&
                rule.type != SourceRuleType.GITHUB_SEARCH
            ) {
                reasons += where + "的通用规则不能直接声明 direct；直链必须由文件类型校验后产生"
            }
        }
        return if (reasons.isEmpty()) RuleValidation.Valid(file)
        else RuleValidation.Invalid(reasons.take(10))
    }
}
