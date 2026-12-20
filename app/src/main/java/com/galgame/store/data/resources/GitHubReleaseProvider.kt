package com.galgame.store.data.resources

import com.galgame.store.data.HttpStatusException
import com.galgame.store.data.HttpTextFetcher
import com.galgame.store.data.ResponseTooLargeException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * 一个 GitHub Releases 来源的配置。
 *
 * 只允许 Android 直装 APK；PC 压缩包、源码包、校验文件不会进入资源目录。
 * 仓库和许可证必须由人工核对后写在这里，不从 README 或搜索结果自动推断。
 */
data class GitHubReleaseSource(
    val repo: String,
    val workId: String,
    val licenseLabel: String,
    val languages: List<String> = emptyList(),
    val contentRating: ResourceContentRating = ResourceContentRating.SFW,
    val note: String = "",
) {
    init {
        require(repo.matches(Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$"))) {
            "GitHub repo 必须是 owner/name"
        }
        require(workId.isNotBlank()) { "workId 不能为空" }
    }
}

/** GitHub Releases 原始响应里只保留 Provider 真正需要的字段。 */
@Serializable
internal data class GitHubReleaseDto(
    val tag_name: String? = null,
    val name: String? = null,
    val html_url: String? = null,
    val published_at: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
internal data class GitHubAssetDto(
    val id: Long? = null,
    val name: String? = null,
    val size: Long? = null,
    val download_count: Long? = null,
    val content_type: String? = null,
    val digest: String? = null,
    val created_at: String? = null,
    val updated_at: String? = null,
    val browser_download_url: String? = null,
)

internal data class GitHubRelease(
    val tag: String,
    val title: String,
    val pageUrl: String,
    val publishedAtMillis: Long?,
    val prerelease: Boolean,
    val assets: List<GitHubAsset>,
)

internal data class GitHubAsset(
    val id: Long,
    val name: String,
    val sizeBytes: Long?,
    val downloadCount: Long?,
    val checksumSha256: String?,
    val createdAtMillis: Long?,
    val updatedAtMillis: Long?,
    val downloadUrl: String,
)

/**
 * GitHub Releases API 解析。纯函数，不联网。
 *
 * - 只取第一个未 draft 的 release（GitHub 列表按创建时间倒序）；
 * - 只保留 .apk 资产，且 URL 必须是 HTTPS 的 releases/download/ 地址；
 * - 缺字段不补默认值；解析失败返回 null，由 Provider 给出可读错误。
 */
internal object GitHubReleaseParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }
    private val SHA256 = Regex("^[a-fA-F0-9]{64}$")

    fun parse(text: String): GitHubRelease? {
        val releases = try {
            json.decodeFromString<List<GitHubReleaseDto>>(text)
        } catch (e: SerializationException) {
            return null
        } catch (e: IllegalArgumentException) {
            return null
        }
        val release = releases.firstOrNull { !it.draft } ?: return null
        val tag = release.tag_name?.trim().orEmpty()
        val pageUrl = release.html_url?.trim().orEmpty()
        if (tag.isEmpty() || !ResourceUrl.isHttps(pageUrl)) return null

        val assets = release.assets.mapNotNull { asset ->
            val name = asset.name?.trim().orEmpty()
            val id = asset.id ?: return@mapNotNull null
            val url = asset.browser_download_url?.trim().orEmpty()
            if (id <= 0L) return@mapNotNull null
            if (!name.endsWith(".apk", ignoreCase = true)) return@mapNotNull null
            if (!ResourceUrl.isHttps(url)) return@mapNotNull null
            if (!url.contains("/releases/download/")) return@mapNotNull null
            GitHubAsset(
                id = id,
                name = name,
                sizeBytes = asset.size?.takeIf { it >= 0L },
                downloadCount = asset.download_count?.takeIf { it >= 0L },
                checksumSha256 = asset.digest
                    ?.trim()
                    ?.removePrefix("sha256:")
                    ?.takeIf { SHA256.matches(it) },
                createdAtMillis = parseGitHubTime(asset.created_at),
                updatedAtMillis = parseGitHubTime(asset.updated_at),
                downloadUrl = url,
            )
        }
        return GitHubRelease(
            tag = tag,
            title = release.name?.trim()?.takeIf { it.isNotEmpty() } ?: tag,
            pageUrl = pageUrl,
            publishedAtMillis = parseGitHubTime(release.published_at),
            prerelease = release.prerelease,
            assets = assets,
        )
    }

    internal fun parseGitHubTime(raw: String?): Long? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = false
                }.parse(text)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }
}

/**
 * GitHub Releases -> Android APK 资源。
 *
 * 只返回 APK 资产；不读取网页、不绕过 GitHub API 限流、不把 release 页面当成文件。
 * 来源是否可用保持 unknown：release 存在只证明资产被发布，不证明当前能完整下载。
 */
class GitHubReleaseResourceProvider(
    private val source: GitHubReleaseSource,
    private val fetcher: HttpTextFetcher,
    private val now: () -> Long = { System.currentTimeMillis() },
) : ResourceCatalogProvider {

    override val id: String =
        "github-releases-" + source.repo.lowercase(Locale.ROOT).replace('/', '-')

    override val displayName: String = "GitHub Releases · " + source.repo

    override fun supports(workId: String): Boolean = workId == source.workId

    override suspend fun load(workId: String): ResourceCatalogResult {
        if (!supports(workId)) {
            return ResourceCatalogResult.Success(
                records = emptyList(),
                provider = displayName,
                providerId = id,
                capturedAtMillis = null,
                note = "该 Provider 未登记此作品。",
            )
        }
        return try {
            val text = fetcher.fetch(
                "https://api.github.com/repos/" + source.repo + "/releases?per_page=5",
            )
            val release = GitHubReleaseParser.parse(text)
                ?: return ResourceCatalogResult.Failure(
                    "GitHub Releases 响应缺少可用的 release 或字段结构不符合预期。",
                )
            if (release.assets.isEmpty()) {
                return ResourceCatalogResult.Success(
                    records = emptyList(),
                    provider = displayName,
                    providerId = id,
                    capturedAtMillis = now(),
                    note = "最新 release " + release.tag + " 没有 Android APK 资产。",
                )
            }
            val capturedAt = now()
            val records = release.assets.map { asset ->
                ResourceRecord(
                    id = "github-" + source.repo.lowercase(Locale.ROOT)
                        .replace('/', '-')
                        .replace('.', '-') + "-" + asset.id,
                    workId = source.workId,
                    provider = displayName,
                    providerId = id,
                    pageTitle = release.title + " · " + asset.name,
                    pageUrl = release.pageUrl,
                    languages = source.languages,
                    platforms = listOf("Android"),
                    versionLabel = release.tag,
                    access = ResourceAccess.DIRECT,
                    downloadUrl = asset.downloadUrl,
                    fileName = asset.name,
                    fileSizeBytes = asset.sizeBytes,
                    checksumSha256 = asset.checksumSha256,
                    createdAtMillis = asset.createdAtMillis,
                    updatedAtMillis = asset.updatedAtMillis,
                    resourceUpdatedAtMillis = release.publishedAtMillis ?: asset.updatedAtMillis,
                    downloadCount = asset.downloadCount,
                    sourceVerified = false,
                    availability = ResourceAvailability.UNKNOWN,
                    statusSource = ResourceStatusSource.UNKNOWN,
                    contentRating = source.contentRating,
                    note = buildNote(release, asset),
                )
            }
            ResourceCatalogResult.Success(
                records = records,
                provider = displayName,
                providerId = id,
                capturedAtMillis = capturedAt,
                note = "来源：GitHub Releases；许可证：" + source.licenseLabel +
                    "。只展示 Android APK 资产，未安装或完整下载验证。",
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ResourceCatalogResult.Failure(githubErrorMessage(e))
        }
    }

    private fun buildNote(release: GitHubRelease, asset: GitHubAsset): String {
        val parts = mutableListOf<String>()
        if (source.note.isNotBlank()) parts += source.note
        parts += "许可证：" + source.licenseLabel
        if (release.prerelease) parts += "来源标注为预发布版本"
        if (asset.checksumSha256 != null) parts += "来源提供 SHA-256 校验值"
        parts += "应用内只下载 APK，不自动安装"
        return parts.joinToString("；") + "。"
    }
}

private fun githubErrorMessage(error: Throwable): String = when (error) {
    is HttpStatusException -> when (error.statusCode) {
        403, 429 -> "GitHub API 限流或拒绝访问（HTTP " + error.statusCode + "），请稍后重试。"
        404 -> "GitHub 仓库或 Release 不存在（HTTP 404）。"
        else -> "GitHub 返回 HTTP " + error.statusCode + "。"
    }

    is ResponseTooLargeException -> "GitHub 响应体过大，已中止。"
    is SerializationException -> "GitHub 返回的 JSON 无法解析。"
    is SocketTimeoutException -> "连接 GitHub 超时，请检查网络后重试。"
    is UnknownHostException -> "无法连接 GitHub（可能已断网或 DNS 不可用）。"
    is IOException -> "网络错误：" + (error.message ?: error.javaClass.simpleName)
    else -> "读取 GitHub Releases 失败：" + (error.message ?: error.javaClass.simpleName)
}
