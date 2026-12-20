package com.galgame.store.data.resources

import com.galgame.store.data.content.ContentMode
import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.PlatformHint
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 获取方式：应用内直链下载，或交给外部应用处理的网盘分享。 */
@Serializable
enum class ResourceAccess(val displayName: String) {
    @SerialName("direct")
    DIRECT("直链下载"),

    @SerialName("cloud_share")
    CLOUD("网盘分享"),

    /** 官方商店 / 官方页面入口，不进入应用内直链下载。 */
    @SerialName("official_store")
    OFFICIAL_STORE("官方商店"),

    /** 普通来源页，仅作为外部页面打开。 */
    @SerialName("source_page")
    SOURCE_PAGE("来源页面");
}

/** 资源可用状态。来源没有声明时保持 unknown，不因为页面能打开就改成 available。 */
@Serializable
enum class ResourceAvailability(val displayName: String) {
    @SerialName("available")
    AVAILABLE("可用"),

    @SerialName("unavailable")
    UNAVAILABLE("不可用"),

    @SerialName("unknown")
    UNKNOWN("未知");
}

/** 状态是谁给的：来源声明、只做 HTTP 检查、或没有记录。 */
@Serializable
enum class ResourceStatusSource(val displayName: String) {
    @SerialName("source_declared")
    SOURCE_DECLARED("来源方声明"),

    @SerialName("http_only")
    HTTP_ONLY("仅链接可访问"),

    @SerialName("unknown")
    UNKNOWN("无核验记录");
}

/** 资源内容分级；只用于 SFW/NSFW 模式，不建立新的年龄分类体系。 */
@Serializable
enum class ResourceContentRating(val displayName: String) {
    @SerialName("sfw")
    SFW("SFW"),

    @SerialName("nsfw")
    NSFW("NSFW");
}

/**
 * 一条资源记录。
 *
 * 所有时间字段保留各自含义：
 * - [createdAtMillis]：来源记录的创建时间；
 * - [updatedAtMillis]：来源记录的更新时间；
 * - [resourceUpdatedAtMillis]：来源标注的资源链接更新时间。
 *
 * 排序只使用 [resourceUpdatedAtMillis]（没有就不参与时间排序），不会把三个字段
 * 混成一个「最新更新时间」。
 */
@Serializable
data class ResourceRecord(
    val id: String,
    val workId: String,
    /** 展示用提供者名称，例如「鲲 Galgame / LetMoe 公开页面」。 */
    val provider: String,
    val providerId: String = "",
    /** 来源页面标题，原样记录。 */
    val pageTitle: String,
    /** 来源页面 URL，必须 HTTPS。 */
    val pageUrl: String,
    val languages: List<String> = emptyList(),
    val platforms: List<String> = emptyList(),
    /** 来源标注的版本；没有就是 null。 */
    val versionLabel: String? = null,
    val access: ResourceAccess,
    /** 只允许已确认是文件直链的 URL。 */
    val downloadUrl: String? = null,
    /** 网盘分享 URL；null 表示来源只给了页面，没有公开提取链接。 */
    val shareUrl: String? = null,
    /** 来源公开的提取码；没有就是 null。 */
    val shareCode: String? = null,
    /** 来源页面显示的网盘名，如「百度网盘 / 夸克网盘」。 */
    val shareHosts: List<String> = emptyList(),
    val fileName: String? = null,
    val fileSizeBytes: Long? = null,
    val checksumSha256: String? = null,
    val createdAtMillis: Long? = null,
    val updatedAtMillis: Long? = null,
    val resourceUpdatedAtMillis: Long? = null,
    val downloadCount: Long? = null,
    /** 来源方自己的「已核验」标记；不是 AG Store 人工核验。 */
    val sourceVerified: Boolean = false,
    val availability: ResourceAvailability = ResourceAvailability.UNKNOWN,
    val statusSource: ResourceStatusSource = ResourceStatusSource.UNKNOWN,
    val lastCheckedAtMillis: Long? = null,
    val contentRating: ResourceContentRating = ResourceContentRating.SFW,
    val note: String? = null,
    /** 下载来源网站 id，例如 "kun"、"letmoe"、"github-releases-..."。 */
    val sourceSiteId: String = "",
    /** 下载来源网站展示名；空时回落到 provider。 */
    val sourceSiteName: String = "",
    /** 资源网站 / 官方网站；官方商店与资料页不会算作下载来源。 */
    val sourceKind: DownloadSourceKind = DownloadSourceKind.RESOURCE_SITE,
    /** 资源帖 id；同一帖子的多个网盘入口共享这个 id。 */
    val postId: String = "",
    /** 资源帖原始页面 URL。 */
    val postUrl: String = "",
    /** 资源帖标题；空时回落到 pageTitle。 */
    val postTitle: String = "",
    /** 资源帖发布时间（来源提供时）。 */
    val postPublishedAtMillis: Long? = null,
    /** 资源帖说明/正文摘要。 */
    val postSummary: String? = null,
    /** 平台提示只用于展示，绝不作为分享链接的过滤条件。 */
    val platformHint: PlatformHint = PlatformHint.UNKNOWN,
) {
    val isNsfw: Boolean get() = contentRating == ResourceContentRating.NSFW

    val directDownloadUrl: String? get() = if (access == ResourceAccess.DIRECT) downloadUrl else null

    /** 来源网站身份；老记录没有新字段时按 providerId → provider 回落。 */
    val effectiveSiteId: String
        get() = sourceSiteId.ifBlank { providerId.ifBlank { provider } }

    val effectiveSiteName: String
        get() = sourceSiteName.ifBlank { provider }

    /** 资源帖身份；老记录按 pageUrl 回落。 */
    val effectivePostId: String
        get() = postId.ifBlank { pageUrl }

    val effectivePostUrl: String
        get() = postUrl.ifBlank { pageUrl }

    val effectivePostTitle: String
        get() = postTitle.ifBlank { pageTitle }

    /** 只有网盘、直链和官方商店入口算「可用获取入口」；普通来源页不算。 */
    val isUsableDownloadEntry: Boolean
        get() = access == ResourceAccess.CLOUD ||
            access == ResourceAccess.DIRECT ||
            access == ResourceAccess.OFFICIAL_STORE

    /** 同一来源帖内按真实目标 URL 去重，不按标题或平台去重。 */
    val entryKey: String
        get() = access.name + "|" + (downloadUrl ?: shareUrl ?: pageUrl) + "|" + (shareCode ?: "")


    fun visibleIn(mode: ContentMode): Boolean = mode.includes(isNsfw)
}

/** 资源列表排序：来源方核验优先，其后只按真实资源更新时间、真实下载次数、稳定 id。 */
object ResourceSort {
    val comparator: Comparator<ResourceRecord> =
        compareByDescending<ResourceRecord> { if (it.sourceVerified) 1 else 0 }
            .thenByDescending { it.resourceUpdatedAtMillis ?: Long.MIN_VALUE }
            .thenByDescending { it.downloadCount ?: -1L }
            .thenBy { it.id }

    fun sorted(records: List<ResourceRecord>): List<ResourceRecord> = records.sortedWith(comparator)
}

/** 资源目录文件的根节点；与 App 内置 fixture 共用。 */
@Serializable
data class ResourceCatalogFile(
    val schemaVersion: Int = 1,
    val provider: String,
    val providerId: String = "",
    val capturedAtMillis: Long? = null,
    val note: String = "",
    val resources: List<ResourceRecord> = emptyList(),
)

/** Provider 返回结果。真正的空列表和「数据源不可用」分开。 */
sealed interface ResourceCatalogResult {
    data class Success(
        val records: List<ResourceRecord>,
        val provider: String,
        val providerId: String,
        val capturedAtMillis: Long?,
        val note: String,
    ) : ResourceCatalogResult

    data class Unavailable(val message: String) : ResourceCatalogResult

    data class Failure(val message: String) : ResourceCatalogResult
}

/** 资源数据来源与界面、下载实现分离的接口。 */
interface ResourceCatalogProvider {
    val id: String
    val displayName: String

    /** 该 Provider 是否登记了这个作品；不登记的 Provider 不会被调用。 */
    fun supports(workId: String): Boolean = true

    suspend fun load(workId: String): ResourceCatalogResult
}

/** 单个 Provider 在一次聚合加载中的真实状态，供界面区分「空」和「失败」。 */
enum class ResourceProviderState {
    READY,
    EMPTY,
    UNAVAILABLE,
    FAILED,
}

data class ResourceProviderStatus(
    val providerId: String,
    val displayName: String,
    val state: ResourceProviderState,
    val recordCount: Int = 0,
    val message: String? = null,
)

val ResourceCatalogJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = false
    prettyPrint = false
    encodeDefaults = true
}
