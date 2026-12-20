package com.galgame.store.data.search

import com.galgame.store.data.content.AgeSuitability
import com.galgame.store.data.kun.HttpKunApi
import com.galgame.store.data.kun.KunApi
import com.galgame.store.data.kun.KunSourceProvider
import com.galgame.store.data.nextmoe.NextMoeSourceProvider
import com.galgame.store.data.resources.GitHubReleaseParser
import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.resources.ResourceAvailability
import com.galgame.store.data.resources.ResourceContentRating
import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.resources.ResourceStatusSource
import com.galgame.store.data.resources.ResourceUrl
import com.galgame.store.data.rules.HtmlRuleSelectors
import com.galgame.store.data.rules.RuleAccess
import com.galgame.store.data.rules.RuleFieldMap
import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.rules.SourceRuleType
import com.galgame.store.data.searchgal.SearchGalSourceProvider
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class RuleExecution(
    val status: SourceSearchStatus,
    val works: List<SearchWork>,
)

/**
 * 声明式规则执行器。所有网络请求都有 HTTPS、超时、响应大小限制；
 * 单个规则失败只产生自己的状态，不影响其他规则。
 *
 * 通用 public_json / public_html 覆盖 VNDB、itch.io、Gal 领域；
 * GitHub 搜索与 LetMoe 的链式资源接口使用专用 enrichment，但入口、URL 模板、
 * 字段映射、超时和缓存期限仍由 SourceRule 配置。
 */
class SourceRuleExecutor(
    private val http: RuleHttpClient,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val kun: KunSourceProvider = KunSourceProvider(HttpKunApi(http), now),
    private val nextMoe: NextMoeSourceProvider = NextMoeSourceProvider(http, now),
    private val searchGal: SearchGalSourceProvider = SearchGalSourceProvider(http, now),
) : RuleRunner {
    private val json = Json { ignoreUnknownKeys = true; isLenient = false }

    override suspend fun execute(rule: SourceRule, query: String): RuleExecution {
        if (!rule.enabled) {
            return empty(rule, SourceSearchState.EMPTY, "规则已禁用")
        }
        val started = now()
        return try {
            val works = when (rule.type) {
                SourceRuleType.GITHUB_RELEASES -> githubReleases(rule)
                SourceRuleType.GITHUB_SEARCH -> githubSearch(rule, query)
                SourceRuleType.PUBLIC_JSON -> publicJson(rule, query)
                SourceRuleType.PUBLIC_HTML, SourceRuleType.OFFICIAL_STORE -> publicHtml(rule, query)
                SourceRuleType.KUN_API -> kun.search(rule, query)
                SourceRuleType.NEXTMOE_API -> nextMoe.search(rule, query)
                SourceRuleType.SEARCHGAL_API -> searchGal.search(rule, query)
            }
            val elapsed = now() - started
            if (works.isEmpty()) {
                RuleExecution(
                    SourceSearchStatus(rule.id, rule.name, SourceSearchState.EMPTY, 0, "没有匹配结果", elapsed),
                    emptyList(),
                )
            } else {
                RuleExecution(
                    SourceSearchStatus(rule.id, rule.name, SourceSearchState.READY, works.size, null, elapsed),
                    works,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RuleExecution(
                SourceSearchStatus(
                    rule.id, rule.name, SourceSearchState.FAILED, 0,
                    friendlyError(e), now() - started,
                ),
                emptyList(),
            )
        }
    }

    private suspend fun publicJson(rule: SourceRule, query: String): List<SearchWork> {
        val url = fill(rule.searchUrlTemplate, query)
        val body = rule.searchBodyTemplate?.let { fillJson(it, query) }
        val text = http.request(url, rule.searchMethod, body, rule.timeoutMillis)
        val root = json.parseToJsonElement(text)
        if (root !is JsonObject && root !is JsonArray) {
            throw IllegalArgumentException("公开 JSON 根节点不是对象或数组")
        }
        val items = JsonPath.array(root, rule.resultPath) ?: return emptyList()
        if (rule.enrichment == "letmoe") return letMoe(rule, items)
        return items.mapNotNull { item -> genericJsonWork(rule, item) }
            .filter { work ->
                rule.enrichment != "vndb" || work.platforms.any { it.equals("Android", true) || it == "and" }
            }
            .take(rule.maxResults)
    }

    private fun genericJsonWork(rule: SourceRule, item: JsonElement): SearchWork? {
        val fields = rule.fields
        val title = JsonPath.string(item, fields.title)?.trim().orEmpty()
        if (title.isBlank()) return null
        val externalId = JsonPath.string(item, fields.externalId)
            ?: JsonPath.string(item, "id")
            ?: title
        val explicitUrl = JsonPath.string(item, fields.url)
        val pageUrl = when {
            explicitUrl != null && explicitUrl.startsWith("https://") -> explicitUrl
            rule.detailUrlTemplate != null -> fillId(rule.detailUrlTemplate, externalId)
            else -> rule.sourceUrl
        }
        val cover = coverUrl(rule, item)
        val platforms = fieldList(item, fields.platform).ifEmpty { listOf("Android") }
        val languages = fieldList(item, fields.language)
        val version = JsonPath.string(item, fields.version)
        val siteDescription = JsonPath.string(item, fields.description).orEmpty()
        // R6.3：只有声明了 METADATA 能力的资料型规则，其 description 才是「作品简介」。
        // 资源站 / 仓库的说明属于资源信息，不能占据简介位置（宁可空着）。
        val canProvideSynopsis =
            com.galgame.store.data.sources.ProviderCapability.METADATA in rule.capabilities
        val summary = if (canProvideSynopsis) siteDescription else ""
        val author = JsonPath.string(item, fields.author).orEmpty()
        val size = JsonPath.long(item, fields.sizeBytes)
        val isVndb = rule.enrichment == "vndb"
        val aliases = if (isVndb) vndbAliases(item) else emptyList()
        val releaseYear = if (isVndb) {
            JsonPath.string(item, "released")?.trim()?.take(4)?.toIntOrNull()
        } else {
            null
        }
        val ageSuitability = if (rule.contentRating.equals("nsfw", true)) {
            AgeSuitability.ADULT
        } else {
            AgeSuitability.UNKNOWN
        }
        val workId = SearchMerge.stableId(rule.id, externalId, pageUrl)
        // 只有声明了下载能力的规则才会生成获取入口记录；资料源即使有官方商店页也不计入下载来源。
        val canProvideEntries = com.galgame.store.data.sources.ProviderCapability.DOWNLOAD in rule.capabilities
        val record = if (rule.access != RuleAccess.SOURCE_PAGE && canProvideEntries) {
            ResourceRecord(
                id = rule.id + "-" + safeId(externalId),
                workId = workId,
                provider = rule.name,
                providerId = rule.id,
                pageTitle = title,
                pageUrl = pageUrl,
                languages = languages,
                platforms = platforms,
                versionLabel = version,
                access = rule.access.toResourceAccess(),
                fileSizeBytes = size,
                availability = ResourceAvailability.UNKNOWN,
                statusSource = ResourceStatusSource.UNKNOWN,
                contentRating = if (rule.contentRating == "nsfw") ResourceContentRating.NSFW else ResourceContentRating.SFW,
                note = rule.note.ifBlank { null },
                sourceSiteId = rule.id,
                sourceSiteName = rule.name,
                sourceKind = rule.sourceKind
                    ?: com.galgame.store.data.sources.DownloadSourceKind.RESOURCE_SITE,
                postId = pageUrl,
                postUrl = pageUrl,
                postTitle = title,
                platformHint = com.galgame.store.data.resources.platformHintOf(platforms),
            )
        } else null
        return SearchWork(
            id = workId,
            title = title,
            originalTitle = JsonPath.string(item, fields.originalTitle),
            aliases = aliases,
            developer = author,
            summary = summary,
            summarySource = rule.name.takeIf { summary.isNotBlank() },
            releaseYear = releaseYear,
            coverUrl = cover,
            pageUrl = pageUrl,
            externalId = externalId,
            sourceName = rule.name,
            vndbId = if (isVndb) externalId else null,
            platforms = platforms,
            languages = languages,
            versionLabel = version,
            contentRating = rule.contentRating,
            ageSuitability = ageSuitability,
            ageSuitabilitySource = if (ageSuitability == AgeSuitability.ADULT) {
                rule.name + " 标注 NSFW"
            } else {
                null
            },
            resources = listOfNotNull(record),
        )
    }

    /** VNDB 的多语言标题与 aliases 都进入候选标题集；保留原始写法，不做翻译。 */
    private fun vndbAliases(item: JsonElement): List<String> {
        val aliases = JsonPath.stringList(item, "aliases")
        val titles = (JsonPath.read(item, "titles") as? JsonArray).orEmpty().flatMap { raw ->
            val obj = raw as? JsonObject ?: return@flatMap emptyList()
            listOfNotNull(
                JsonPath.string(obj, "title"),
                JsonPath.string(obj, "latin"),
            )
        }
        return (aliases + titles).map { it.trim() }.filter { it.isNotBlank() }.distinct()
    }

    private suspend fun publicHtml(rule: SourceRule, query: String): List<SearchWork> {
        val url = fill(rule.searchUrlTemplate, query)
        val text = http.request(url, "GET", null, rule.timeoutMillis)
        val root = MiniHtml.parse(text)
        val selectors = rule.selectors ?: return emptyList()
        val nodes = MiniHtml.select(root, selectors.result)
        return nodes.mapNotNull { node ->
            val title = textOf(node, selectors.title)?.trim().orEmpty()
            if (title.isBlank()) return@mapNotNull null
            val pageUrl = attrOf(node, selectors.url)?.let { absolute(rule.sourceUrl, it) }
                ?: rule.sourceUrl
            val cover = selectors.cover?.let { attrOf(node, it) }
                ?.let { absolute(rule.sourceUrl, it) }
            val platforms = if (selectors.platformMarker != null &&
                MiniHtml.selectFirst(node, selectors.platformMarker) != null
            ) listOf("Android") else emptyList()
            if (rule.id == "itch" && platforms.isEmpty()) return@mapNotNull null
            val siteDescription = selectors.description?.let { textOf(node, it) }.orEmpty()
            // 同上：网页抓取到的正文说明也只在资料型来源下才算作品简介。
            val canProvideSynopsis =
                com.galgame.store.data.sources.ProviderCapability.METADATA in rule.capabilities
            val summary = if (canProvideSynopsis) siteDescription else ""
            val author = selectors.author?.let { textOf(node, it) }.orEmpty()
            val version = selectors.version?.let { textOf(node, it) }
            val ageSuitability = if (rule.contentRating.equals("nsfw", true)) {
                AgeSuitability.ADULT
            } else {
                AgeSuitability.UNKNOWN
            }
            val workId = SearchMerge.stableId(rule.id, pageUrl, pageUrl)
            if (com.galgame.store.data.sources.ProviderCapability.DOWNLOAD !in rule.capabilities) {
                return@mapNotNull SearchWork(
                    id = workId,
                    title = title,
                    developer = author,
                    summary = summary,
                    summarySource = rule.name.takeIf { summary.isNotBlank() },
                    coverUrl = cover,
                    pageUrl = pageUrl,
                    externalId = pageUrl,
                    sourceName = rule.name,
                    platforms = platforms,
                    versionLabel = version,
                    contentRating = rule.contentRating,
                    ageSuitability = ageSuitability,
                    ageSuitabilitySource = if (ageSuitability == AgeSuitability.ADULT) {
                        rule.name + " 标注 NSFW"
                    } else {
                        null
                    },
                )
            }
            val record = ResourceRecord(
                id = rule.id + "-" + safeId(pageUrl),
                workId = workId,
                provider = rule.name,
                providerId = rule.id,
                pageTitle = title,
                pageUrl = pageUrl,
                languages = emptyList(),
                platforms = platforms.ifEmpty { listOf("Android") },
                versionLabel = version,
                access = rule.access.toResourceAccess(),
                availability = ResourceAvailability.UNKNOWN,
                statusSource = ResourceStatusSource.UNKNOWN,
                contentRating = if (rule.contentRating == "nsfw") ResourceContentRating.NSFW else ResourceContentRating.SFW,
                note = rule.note.ifBlank { null },
            )
            SearchWork(
                id = workId,
                title = title,
                developer = author,
                summary = summary,
                summarySource = rule.name.takeIf { summary.isNotBlank() },
                coverUrl = cover,
                pageUrl = pageUrl,
                externalId = pageUrl,
                sourceName = rule.name,
                platforms = platforms.ifEmpty { listOf("Android") },
                versionLabel = version,
                contentRating = rule.contentRating,
                ageSuitability = ageSuitability,
                ageSuitabilitySource = if (ageSuitability == AgeSuitability.ADULT) {
                    rule.name + " 标注 NSFW"
                } else {
                    null
                },
                resources = listOf(record),
            )
        }.take(rule.maxResults)
    }

    private suspend fun githubReleases(rule: SourceRule): List<SearchWork> {
        val repo = rule.repo ?: return emptyList()
        val release = fetchRelease(repo, rule)
            ?: return emptyList()
        if (release.assets.isEmpty()) return emptyList()
        val externalId = repo
        val pageUrl = "https://github.com/" + repo
        val workId = SearchMerge.stableId("github-releases", externalId, pageUrl)
        val records = release.assets.map { asset ->
            ResourceRecord(
                id = "github-" + safeId(repo) + "-" + asset.id,
                workId = workId,
                provider = "GitHub Releases · " + repo,
                providerId = "github-releases-" + safeId(repo),
                pageTitle = release.title + " · " + asset.name,
                pageUrl = release.pageUrl,
                languages = emptyList(),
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
                contentRating = if (rule.contentRating == "nsfw") {
                    ResourceContentRating.NSFW
                } else {
                    ResourceContentRating.SFW
                },
                note = "来源：GitHub Releases；许可证：" + (rule.licenseLabel ?: "未标注") +
                    "；应用内只下载 APK，不自动安装",
            ).withOfficialRepoSource(rule, repo, release.pageUrl, release.title, release.publishedAtMillis)
        }
        return listOf(
            SearchWork(
                id = workId,
                title = rule.knownTitle ?: rule.name,
                developer = repo.substringBefore('/'),
                // 官方仓库的 note 是资源/发行说明，不是作品简介。
                summary = "",
                pageUrl = pageUrl,
                externalId = externalId,
                sourceName = "GitHub Releases · " + repo,
                platforms = listOf("Android"),
                versionLabel = release.tag,
                contentRating = rule.contentRating,
                ageSuitability = if (rule.contentRating.equals("nsfw", true)) {
                    AgeSuitability.ADULT
                } else {
                    AgeSuitability.ALL_AGES
                },
                ageSuitabilitySource = "GitHub Releases 规则 " + rule.id + " 标注 " + rule.contentRating,
                resources = records,
            ),
        )
    }

    private suspend fun githubSearch(rule: SourceRule, query: String): List<SearchWork> {
        val url = fill(rule.searchUrlTemplate, query)
        val text = http.request(url, "GET", null, rule.timeoutMillis)
        val root = json.parseToJsonElement(text)
        val items = JsonPath.array(root, "items") ?: return emptyList()
        val candidates = items.mapNotNull { it as? JsonObject }.take(rule.maxResults)
        val works = mutableListOf<SearchWork>()
        val queryTerms = query.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 }
        for (repo in candidates) {
            val fullName = JsonPath.string(repo, "full_name") ?: continue
            val description = JsonPath.string(repo, "description").orEmpty()
            val relevanceText = (fullName + " " + description).lowercase()
            val matchedTerms = queryTerms.count { relevanceText.contains(it) }
            if (queryTerms.isNotEmpty() && matchedTerms < queryTerms.size) continue
            val visualNovel = listOf("visual novel", "visual-novel", "galgame", "eroge", "ビジュアルノベル")
                .any { relevanceText.contains(it) }
            if (!visualNovel) continue
            val release = try {
                fetchRelease(fullName, rule)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: continue
            if (release.assets.isEmpty()) continue
            val pageUrl = "https://github.com/" + fullName
            val workId = SearchMerge.stableId("github-search", fullName, pageUrl)
            val title = manualTitle(fullName)
                ?: JsonPath.string(repo, "description")?.substringBefore('。')?.take(80)
                ?: fullName.substringAfter('/').replace('-', ' ')
            val records = release.assets.map { asset ->
                ResourceRecord(
                    id = "github-" + safeId(fullName) + "-" + asset.id,
                    workId = workId,
                    provider = "GitHub Releases · " + fullName,
                    providerId = "github-search",
                    pageTitle = release.title + " · " + asset.name,
                    pageUrl = release.pageUrl,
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
                    contentRating = if (rule.contentRating == "nsfw") {
                        ResourceContentRating.NSFW
                    } else {
                        ResourceContentRating.SFW
                    },
                    note = "GitHub 动态搜索命中；只接入 release 中的 APK 资产；不自动安装",
                ).withRuleSource(
                    rule,
                    siteName = rule.name.ifBlank { "GitHub 仓库搜索" },
                    postId = release.pageUrl,
                    postUrl = release.pageUrl,
                    postTitle = release.title,
                    publishedAtMillis = release.publishedAtMillis,
                )
            }
            works += SearchWork(
                id = workId,
                title = title,
                developer = fullName.substringBefore('/'),
                // 仓库 description 只用于相关性匹配（见 relevanceText），不是作品简介。
                summary = "",
                pageUrl = pageUrl,
                externalId = fullName,
                sourceName = "GitHub · " + fullName,
                platforms = listOf("Android"),
                versionLabel = release.tag,
                contentRating = rule.contentRating,
                ageSuitability = if (rule.contentRating.equals("nsfw", true)) {
                    AgeSuitability.ADULT
                } else {
                    AgeSuitability.UNKNOWN
                },
                ageSuitabilitySource = if (rule.contentRating.equals("nsfw", true)) {
                    "GitHub 搜索规则标注 NSFW"
                } else {
                    null
                },
                resources = records,
            )
        }
        return works
    }

    /** 把规则与来源身份信息盖到记录上；官方仓库按 rule.sourceKind 归类。 */
    private fun ResourceRecord.withRuleSource(
        rule: SourceRule,
        siteName: String,
        postId: String,
        postUrl: String,
        postTitle: String,
        publishedAtMillis: Long?,
    ): ResourceRecord = copy(
        sourceSiteId = rule.id,
        sourceSiteName = siteName,
        sourceKind = rule.sourceKind ?: com.galgame.store.data.sources.DownloadSourceKind.RESOURCE_SITE,
        postId = postId,
        postUrl = postUrl,
        postTitle = postTitle,
        postPublishedAtMillis = publishedAtMillis,
        postSummary = rule.note.takeIf { it.isNotBlank() },
    )

    private fun ResourceRecord.withOfficialRepoSource(
        rule: SourceRule,
        repo: String,
        releasePageUrl: String,
        releaseTitle: String,
        publishedAtMillis: Long?,
    ): ResourceRecord = withRuleSource(
        rule,
        siteName = "GitHub Releases · " + repo,
        postId = releasePageUrl,
        postUrl = releasePageUrl,
        postTitle = releaseTitle,
        publishedAtMillis = publishedAtMillis,
    )

    private suspend fun fetchRelease(repo: String, rule: SourceRule) = run {
        val text = http.request(
            "https://api.github.com/repos/" + repo + "/releases?per_page=5",
            "GET", null, rule.timeoutMillis,
        )
        GitHubReleaseParser.parse(text)
    }

    private suspend fun letMoe(rule: SourceRule, items: JsonArray): List<SearchWork> {
        val works = mutableListOf<SearchWork>()
        for (game in items.take(rule.maxResults)) {
            val workId = JsonPath.string(game, "work_id") ?: continue
            val name = JsonPath.string(game, "name")?.trim().orEmpty()
            if (name.isBlank()) continue
            val resourceCount = JsonPath.long(game, "active_resource_count") ?: 0L
            if (resourceCount <= 0L) continue
            val resources = try {
                letMoeResources(rule, workId, name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }
            if (resources.isEmpty()) continue
            val hash = JsonPath.string(game, "cover_hash")
            val pageUrl = "https://www.letmoe.com/game/" + workId
            val id = SearchMerge.stableId(rule.id, workId, pageUrl)
            val records = resources.map { resource ->
                resource.record.copy(
                    workId = id,
                    sourceSiteId = rule.id,
                    sourceSiteName = "LetMoe 公开接口",
                    sourceKind = rule.sourceKind
                        ?: com.galgame.store.data.sources.DownloadSourceKind.RESOURCE_SITE,
                    postId = resource.record.pageUrl,
                    postUrl = resource.record.pageUrl,
                    postTitle = resource.record.pageTitle,
                    postPublishedAtMillis = resource.record.resourceUpdatedAtMillis,
                )
            }
            val r18 = JsonPath.string(game, "r18")?.trim()?.lowercase()
            val ageSuitability = when (r18) {
                "true" -> AgeSuitability.ADULT
                "false" -> AgeSuitability.ALL_AGES
                else -> if (resources.any { it.nsfw }) AgeSuitability.ADULT else AgeSuitability.UNKNOWN
            }
            works += SearchWork(
                id = id,
                title = name,
                developer = JsonPath.string(game, "company").orEmpty(),
                // 这句是按接口拼出来的资源摘要，不是作品简介；简介留给资料型来源或空状态。
                summary = "",
                coverUrl = hash?.takeIf { it.length >= 4 }?.let {
                    "https://image.letmoe.iloveren.link/" + it.substring(0, 2) + "/" +
                        it.substring(2, 4) + "/" + it + ".webp"
                },
                pageUrl = pageUrl,
                externalId = workId,
                sourceName = rule.name,
                platforms = listOf("Android"),
                languages = records.flatMap { it.languages }.distinct(),
                versionLabel = records.firstNotNullOfOrNull { it.versionLabel },
                contentRating = if (ageSuitability == AgeSuitability.ADULT) "nsfw" else "sfw",
                ageSuitability = ageSuitability,
                ageSuitabilitySource = when (ageSuitability) {
                    AgeSuitability.ADULT -> "LetMoe 标注 r18=" + (r18 ?: "true")
                    AgeSuitability.ALL_AGES -> "LetMoe 标注 r18=false"
                    AgeSuitability.UNKNOWN -> null
                },
                resources = records,
            )
        }
        return works
    }

    private data class LetMoeResource(val record: ResourceRecord, val nsfw: Boolean)

    private suspend fun letMoeResources(rule: SourceRule, workId: String, title: String): List<LetMoeResource> {
        val text = http.request(
            "https://www.letmoe.com/api/v1/games/" + workId + "/resources",
            "GET", null, rule.timeoutMillis,
        )
        val root = json.parseToJsonElement(text)
        val items = JsonPath.array(root, "data.items") ?: return emptyList()
        val records = mutableListOf<LetMoeResource>()
        items.filter { resource ->
            JsonPath.stringList(resource, "platform").any { it == "and" }
        }.take(3).forEach { resource ->
            val id = JsonPath.string(resource, "id") ?: return@forEach
            val revealText = http.request(
                "https://www.letmoe.com/api/v1/resources/" + id + "/reveal",
                "GET", null, rule.timeoutMillis,
            )
            val mirrors = JsonPath.array(json.parseToJsonElement(revealText), "data.mirrors") ?: return@forEach
            val version = JsonPath.string(resource, "version_label")
            val size = JsonPath.long(resource, "file_size_bytes")
            val languages = JsonPath.stringList(resource, "language").map { languageLabel(it) }
            val downloadCount = JsonPath.long(resource, "download_count")
            val updated = parseTime(JsonPath.string(resource, "resource_update_time"))
            val cloudMirrors = mirrors.filter { mirror ->
                val provider = JsonPath.string(mirror, "provider").orEmpty()
                provider in setOf("baidu", "quark", "uc", "aliyun", "xunlei", "123pan", "lanzou")
            }
            val directMirrors = mirrors.filter { mirror ->
                val kind = JsonPath.string(mirror, "kind").orEmpty()
                val url = JsonPath.string(mirror, "url_or_s3_key").orEmpty()
                kind == "s3" && url.startsWith("https://") && ResourceUrl.isDirectFile(url)
            }
            val pageUrl = "https://www.letmoe.com/resource/" + id
            val nsfw = false
            directMirrors.forEach { mirror ->
                val url = JsonPath.string(mirror, "url_or_s3_key") ?: return@forEach
                if (!url.endsWith(".apk", ignoreCase = true)) return@forEach
                records += LetMoeResource(
                    ResourceRecord(
                        id = "letmoe-" + id + "-direct-" + safeId(url),
                        workId = workId,
                        provider = "LetMoe 公开接口",
                        providerId = rule.id,
                        pageTitle = title + " · Android APK",
                        pageUrl = pageUrl,
                        languages = languages,
                        platforms = listOf("Android"),
                        versionLabel = version,
                        access = ResourceAccess.DIRECT,
                        downloadUrl = url,
                        fileName = url.substringAfterLast('/'),
                        fileSizeBytes = size,
                        checksumSha256 = JsonPath.string(resource, "checksum_sha256"),
                        resourceUpdatedAtMillis = updated,
                        downloadCount = downloadCount,
                        availability = ResourceAvailability.UNKNOWN,
                        statusSource = ResourceStatusSource.UNKNOWN,
                        note = "LetMoe 公开接口的直链；应用内只下载 APK，不自动安装",
                    ),
                    nsfw,
                )
            }
            cloudMirrors.forEach { mirror ->
                val url = JsonPath.string(mirror, "url_or_s3_key") ?: return@forEach
                if (!ResourceUrl.isCloudShare(url)) return@forEach
                val provider = JsonPath.string(mirror, "provider").orEmpty()
                records += LetMoeResource(
                    ResourceRecord(
                        id = "letmoe-" + id + "-cloud-" + safeId(provider + url),
                        workId = workId,
                        provider = "LetMoe 公开接口",
                        providerId = rule.id,
                        pageTitle = title + " · " + providerLabel(provider),
                        pageUrl = pageUrl,
                        languages = languages,
                        platforms = listOf("Android"),
                        versionLabel = version,
                        access = ResourceAccess.CLOUD,
                        shareUrl = url,
                        shareCode = JsonPath.string(mirror, "extract_code"),
                        shareHosts = listOf(providerLabel(provider)),
                        fileSizeBytes = size,
                        resourceUpdatedAtMillis = updated,
                        downloadCount = downloadCount,
                        availability = ResourceAvailability.UNKNOWN,
                        statusSource = ResourceStatusSource.UNKNOWN,
                        note = "LetMoe 公开接口的网盘入口；合集压缩包，含 Android 版本，不是单 APK；交给 YunX 或系统网盘应用",
                    ),
                    nsfw,
                )
            }
            if (cloudMirrors.isEmpty() && directMirrors.isEmpty()) {
                records += LetMoeResource(
                    ResourceRecord(
                        id = "letmoe-" + id + "-page",
                        workId = workId,
                        provider = "LetMoe 公开接口",
                        providerId = rule.id,
                        pageTitle = title + " · 来源页",
                        pageUrl = pageUrl,
                        languages = languages,
                        platforms = listOf("Android"),
                        versionLabel = version,
                        access = ResourceAccess.SOURCE_PAGE,
                        fileSizeBytes = size,
                        resourceUpdatedAtMillis = updated,
                        downloadCount = downloadCount,
                        availability = ResourceAvailability.UNKNOWN,
                        statusSource = ResourceStatusSource.UNKNOWN,
                        note = "来源未公开直链或网盘分享，只提供详情页",
                    ),
                    nsfw,
                )
            }
        }
        return records
    }

    private fun coverUrl(rule: SourceRule, item: JsonElement): String? {
        val raw = JsonPath.string(item, rule.fields.cover) ?: return null
        val template = rule.coverUrlTemplate
        if (template.isNullOrBlank()) return raw.takeIf { it.startsWith("https://") }
        return template
            .replace("{value}", raw)
            .replace("{hash:0:2}", raw.take(2))
            .replace("{hash:2:2}", raw.drop(2).take(2))
    }

    private fun fieldList(item: JsonElement, path: String?): List<String> {
        if (path.isNullOrBlank()) return emptyList()
        val value = JsonPath.read(item, path) ?: return emptyList()
        return when (value) {
            is JsonArray -> JsonPath.stringList(item, path)
            else -> JsonPath.string(item, path)?.let { listOf(it) }.orEmpty()
        }
    }

    private fun textOf(node: MiniHtml.Node, selector: String?): String? {
        if (selector.isNullOrBlank()) return null
        if (selector.startsWith("@")) return node.attr(selector.removePrefix("@"))
        val at = selector.lastIndexOf('@')
        if (at > 0) {
            return MiniHtml.selectFirst(node, selector.substring(0, at))
                ?.attr(selector.substring(at + 1))
        }
        return MiniHtml.selectFirst(node, selector)?.text()
    }

    private fun attrOf(node: MiniHtml.Node, selector: String?): String? {
        if (selector.isNullOrBlank()) return null
        if (selector.startsWith("@")) return node.attr(selector.removePrefix("@"))
        val at = selector.lastIndexOf('@')
        if (at > 0) {
            return MiniHtml.selectFirst(node, selector.substring(0, at))
                ?.attr(selector.substring(at + 1))
        }
        return MiniHtml.selectFirst(node, selector)?.attr("href")
    }

    private fun fill(template: String, query: String): String =
        template.replace("{query}", URLEncoder.encode(query, "UTF-8"))

    private fun fillJson(template: String, query: String): String =
        template.replace("{query}", jsonEscape(query))

    private fun fillId(template: String, value: String): String =
        template.replace("{id}", URLEncoder.encode(value, "UTF-8"))
            .replace("{externalId}", URLEncoder.encode(value, "UTF-8"))

    private fun jsonEscape(value: String): String = buildString {
        value.forEach { c ->
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
    }

    private fun absolute(base: String, value: String): String {
        if (value.startsWith("https://")) return value
        return try {
            java.net.URI(base).resolve(value).toString()
        } catch (e: Exception) {
            base
        }
    }

    private fun safeId(value: String): String = value
        .replace(Regex("[^A-Za-z0-9._-]"), "-")
        .take(90)

    private fun parseTime(value: String?): Long? {
        val text = value?.takeIf { it.isNotBlank() } ?: return null
        val patterns = listOf("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX")
        return patterns.firstNotNullOfOrNull { pattern ->
            runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = false
                }.parse(text)?.time
            }.getOrNull()
        }
    }

    private fun languageLabel(code: String): String = when (code.lowercase()) {
        "zh-cn", "zh-hans" -> "简体中文"
        "zh-tw", "zh-hant" -> "繁体中文"
        "ja", "ja-jp" -> "日语"
        "en", "en-us" -> "英语"
        else -> code
    }

    private fun providerLabel(provider: String): String = when (provider) {
        "baidu" -> "百度网盘"
        "quark" -> "夸克网盘"
        "uc" -> "UC 网盘"
        "aliyun" -> "阿里云盘"
        "xunlei" -> "迅雷云盘"
        "123pan" -> "123 云盘"
        "lanzou" -> "蓝奏云"
        else -> "网盘"
    }

    private fun friendlyError(error: Throwable): String = when (error) {
        is com.galgame.store.data.ResponseTooLargeException -> "响应体过大，已中止"
        is java.net.SocketTimeoutException -> "请求超时"
        is java.net.UnknownHostException -> "无法连接来源"
        is java.io.IOException -> error.message?.take(120) ?: "网络错误"
        else -> error.message?.take(120) ?: error.javaClass.simpleName
    }

    private fun empty(rule: SourceRule, state: SourceSearchState, message: String): RuleExecution =
        RuleExecution(SourceSearchStatus(rule.id, rule.name, state, 0, message), emptyList())

    private fun manualTitle(repo: String): String? = when (repo.lowercase(Locale.ROOT)) {
        "dexp/onemangaday" -> "One Manga Day"
        "zzu20137670613/ds-galgame-mobile" -> "深海回响 · 手机版"
        "870255475-del/sen-to-man-ken" -> "千to万ken"
        else -> null
    }
}
