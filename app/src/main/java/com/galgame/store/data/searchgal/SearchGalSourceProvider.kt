package com.galgame.store.data.searchgal

import com.galgame.store.data.content.AgeSuitability
import com.galgame.store.data.matcher.TitleNormalizer
import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.resources.ResourceAvailability
import com.galgame.store.data.resources.ResourceContentRating
import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.resources.ResourceStatusSource
import com.galgame.store.data.resources.ResourceUrl
import com.galgame.store.data.resources.UrlKind
import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.search.RuleHttpClient
import com.galgame.store.data.search.SearchMerge
import com.galgame.store.data.search.SearchWork
import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.PlatformHint
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale

/**
 * SearchGal 聚合搜索适配器。
 *
 * SearchGal 的 /gal 接口一次请求会按站点逐步返回结果（SSE 行协议）：
 * `{"total":28}`、`{"progress":...}`、`{"result":{"name":"站点","items":[...]}}`、
 * `{"done":true}`。这里只解析带 result 的行，并把每个站点的入口变成 ResourceRecord。
 *
 * 合并策略：每个条目先按标题清洗，再由 SearchMerge 在 SearchGal 内部按同一作品合并。
 * 这样搜索列表里一个作品只占一行，所有站点的入口都留在该作品的 resources 里，
 * 点击后由「获取」弹层按 sourceSiteName 分组展示。
 */
class SearchGalSourceProvider(
    private val http: RuleHttpClient,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val maxPerSite = 6

    suspend fun search(rule: SourceRule, query: String): List<SearchWork> {
        val endpoints = (listOf(rule.searchUrlTemplate) + rule.fallbackSearchUrls)
            .filter { it.startsWith("https://") }
            .distinct()
        if (endpoints.isEmpty()) return emptyList()

        val template = rule.searchBodyTemplate?.takeIf { it.isNotBlank() } ?: "game={query}"
        val body = template.replace("{query}", URLEncoder.encode(query, "UTF-8"))
        var lastError: Exception? = null

        for (url in endpoints) {
            try {
                val text = http.request(
                    url = url,
                    method = "POST",
                    body = body,
                    timeoutMillis = rule.timeoutMillis,
                    contentType = "application/x-www-form-urlencoded; charset=utf-8",
                )
                val works = parse(rule, query, text)
                if (works.isNotEmpty()) {
                    // 让匹配查询的词条先参与合并，避免合并后的主标题落到另一语言的文件名上。
                    val ordered = works.sortedByDescending { it.matches(query) }
                    return SearchMerge.merge(ordered).take(rule.maxResults)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        lastError?.let { throw it }
        return emptyList()
    }

    private fun parse(rule: SourceRule, query: String, text: String): List<SearchWork> {
        val works = mutableListOf<SearchWork>()
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("event:") || line.startsWith("id:")) {
                return@forEach
            }
            val payload = line.removePrefix("data:").trim()
            if (payload.isEmpty() || payload == "[DONE]" || payload.startsWith(":")) {
                return@forEach
            }
            val obj = runCatching { json.parseToJsonElement(payload) }.getOrNull() as? JsonObject
                ?: return@forEach
            val result = obj["result"] as? JsonObject ?: return@forEach
            val siteName = result.str("name")?.trim()?.takeIf { it.isNotBlank() } ?: return@forEach
            val items = result["items"] as? JsonArray ?: return@forEach
            val tags = (result["tags"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .orEmpty()

            val siteWorks = items.mapNotNull { raw ->
                val item = raw as? JsonObject ?: return@mapNotNull null
                toWork(rule, query, siteName, tags, item)
            }
            if (siteWorks.isEmpty()) return@forEach

            val matching = siteWorks.filter { it.matches(query) }
            val selected = if (matching.isNotEmpty()) {
                matching.take(maxPerSite)
            } else {
                // 有些站点用英文/日文标题；保留该站点第一条，后续可由资料源的别名合并。
                siteWorks.take(1)
            }
            works += selected
        }
        return works
    }

    private fun toWork(
        rule: SourceRule,
        query: String,
        siteName: String,
        tags: List<String>,
        item: JsonObject,
    ): SearchWork? {
        val rawName = item.str("name")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (isNonWork(rawName)) return null
        val url = item.str("url")?.trim()?.takeIf { ResourceUrl.isHttps(it) } ?: return null

        val candidates = titleCandidates(rawName)
        val queryKey = TitleNormalizer.matchKey(query)
        val title = candidates.firstOrNull { TitleNormalizer.matchKey(it) == queryKey }
            ?: candidates.firstOrNull { isCleanTitle(it) }
            ?: candidates.firstOrNull()
            ?: rawName
        val titleKey = TitleNormalizer.matchKey(title)
        val aliases = candidates
            .filter { candidate ->
                val key = TitleNormalizer.matchKey(candidate)
                key.isNotBlank() &&
                    key != titleKey &&
                    isCleanTitle(candidate) &&
                    collapseRepeated(candidate) == candidate &&
                    !candidate.contains('/') &&
                    !candidate.contains('／') &&
                    !candidate.contains('|') &&
                    !candidate.contains('｜')
            }
            .distinctBy { TitleNormalizer.matchKey(it) }

        val access = when (ResourceUrl.classify(url)) {
            UrlKind.CLOUD_SHARE -> ResourceAccess.CLOUD
            UrlKind.DIRECT_FILE -> ResourceAccess.DIRECT
            else -> ResourceAccess.SOURCE_PAGE
        }
        val contentRating = if (rule.contentRating.equals("nsfw", ignoreCase = true)) {
            ResourceContentRating.NSFW
        } else {
            ResourceContentRating.SFW
        }
        val siteId = "searchgal-" + shortHash(siteName)
        val externalId = "searchgal-" + shortHash(siteName + "|" + url)
        val record = ResourceRecord(
            id = "searchgal-" + shortHash(rule.id + "|" + siteName + "|" + url),
            workId = "",
            provider = "SearchGal",
            providerId = "searchgal",
            pageTitle = rawName,
            pageUrl = url,
            access = access,
            downloadUrl = url.takeIf { access == ResourceAccess.DIRECT },
            shareUrl = url.takeIf { access == ResourceAccess.CLOUD },
            shareHosts = if (access == ResourceAccess.CLOUD) {
                listOfNotNull(cloudHostLabel(url))
            } else {
                emptyList()
            },
            fileName = if (access == ResourceAccess.DIRECT) ResourceUrl.safeFileName(url) else null,
            availability = ResourceAvailability.UNKNOWN,
            statusSource = ResourceStatusSource.UNKNOWN,
            lastCheckedAtMillis = now(),
            contentRating = contentRating,
            note = noteFor(siteName, tags),
            sourceSiteId = siteId,
            sourceSiteName = siteName,
            sourceKind = DownloadSourceKind.RESOURCE_SITE,
            postId = "searchgal-" + shortHash(siteName + "|" + url),
            postUrl = url,
            postTitle = rawName,
            platformHint = PlatformHint.UNKNOWN,
        )
        return SearchWork(
            id = SearchMerge.stableId(rule.id, externalId, url),
            title = title,
            aliases = aliases,
            pageUrl = url,
            externalId = externalId,
            sourceName = rule.name,
            sourceExternalIds = mapOf(rule.name + " · " + siteName to externalId),
            vndbId = null,
            platforms = emptyList(),
            languages = emptyList(),
            contentRating = if (contentRating == ResourceContentRating.NSFW) "nsfw" else "sfw",
            ageSuitability = AgeSuitability.UNKNOWN,
            resources = listOf(record),
        )
    }

    private fun noteFor(siteName: String, tags: List<String>): String = buildString {
        append("SearchGal 聚合来源：")
        append(siteName)
        if (tags.isNotEmpty()) {
            append("；标签：")
            append(tags.joinToString(" / "))
        }
        append("；资源可用性与年龄分级未核验。")
    }

    private fun cloudHostLabel(url: String): String? {
        val host = ResourceUrl.hostOf(url) ?: return null
        return when {
            host.contains("baidu") -> "百度网盘"
            host.contains("quark") -> "夸克网盘"
            host.contains("aliyun") || host.contains("alipan") -> "阿里云盘"
            host.contains("123pan") -> "123 云盘"
            host.contains("xunlei") -> "迅雷云盘"
            host.contains("lanzou") -> "蓝奏云"
            host.contains("189.cn") -> "天翼云盘"
            host.contains("139.com") -> "移动云盘"
            else -> host
        }
    }

    /**
     * 资源帖标题常常是文件名或带发布组标签的标题。这里生成从原始到干净的若干候选，
     * 只用于同一作品识别；原始名称始终保留在 ResourceRecord.pageTitle 里。
     */
    private fun titleCandidates(raw: String): List<String> {
        val full = linkedSetOf<String>()
        val segments = linkedSetOf<String>()

        fun add(target: MutableSet<String>, value: String) {
            val cleaned = value
                .replace(WHITESPACE, " ")
                .trim()
                .trim('-', '_', ' ', '/', '|', '·', '—', '–', '～', '~')
            if (cleaned.isNotBlank()) target += cleaned
        }

        val base = raw.trim()
        add(full, base)
        val noExt = FILE_EXTENSION.replace(base, "")
        add(full, noExt)
        var text = LEADING_GROUPS.replace(noExt, "").trim()
        text = LEADING_INDEX.replace(text, "").trim()
        add(full, text)

        val noBrackets = BRACKET_GROUP.replace(text, " ").replace(WHITESPACE, " ").trim()
        add(full, noBrackets)
        val stripped = stripReleaseTokens(noBrackets)
        add(full, stripped)
        add(full, collapseRepeated(stripped))

        listOf(noBrackets, stripped, collapseRepeated(stripped)).forEach { source ->
            val parts = source.split(SPLIT_SEPARATOR).map { it.trim() }.filter { it.isNotBlank() }
            if (parts.size > 1) {
                parts.forEach { part ->
                    val cleaned = stripReleaseTokens(part)
                    if (cleaned.isNotBlank() && isStrongKey(TitleNormalizer.matchKey(cleaned))) {
                        add(segments, cleaned)
                    }
                }
            }
        }
        return (full + segments).distinct()
    }

    private fun stripReleaseTokens(text: String): String {
        var current = text.trim()
        repeat(6) {
            val before = current
            current = TRAILING_CJK_RELEASE.replace(current, "").trim()
            current = TRAILING_ASCII_RELEASE.replace(current, "").trim()
            current = current.trimEnd('-', '_', ' ', '/', '|', '·', '—', '–', '～', '~')
            if (current == before) return current
        }
        return current
    }

    private fun collapseRepeated(text: String): String {
        val parts = text.split(WHITESPACE).map { it.trim() }.filter { it.isNotBlank() }
        if (parts.size < 2) return text
        val keys = parts.map { TitleNormalizer.matchKey(it) }
        val first = keys.first()
        val cjk = first.count { ch ->
            ch.code in 0x3040..0x30ff || ch.code in 0x3400..0x9fff
        }
        // 有些站点把同一标题写两遍（如「千恋＊万花  千恋＊万花 汉化硬盘版」）。
        // 只对含中文/日文的重复标题折叠，避免把「Doki Doki」之类的英文名折叠坏。
        return if (cjk >= 2 && keys.all { it == first }) parts.first() else text
    }

    private fun isCleanTitle(value: String): Boolean =
        value.isNotBlank() &&
            value.none { it in BRACKET_CHARS } &&
            !FILE_EXTENSION.containsMatchIn(value) &&
            !value.contains(Regex("\\s{2,}")) &&
            stripReleaseTokens(value) == value

    private fun isStrongKey(key: String): Boolean {
        val cjk = key.count { ch ->
            ch.code in 0x3040..0x30ff || ch.code in 0x3400..0x9fff
        }
        return cjk >= 4 || key.length >= 6
    }

    private fun isNonWork(raw: String): Boolean {
        val lower = raw.lowercase(Locale.ROOT)
        if (NON_WORK_CJK.any { lower.contains(it) }) return true
        return NON_WORK_ASCII.containsMatchIn(lower)
    }

    private fun shortHash(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private companion object {
        const val BRACKET_CHARS = "[]【】（）()"
        val WHITESPACE = Regex("\\s+")
        val FILE_EXTENSION = Regex(
            "\\.(?:7z|zip|rar|tar|gz|xz|bz2|apk|exe|msi|iso|bin|mdf|nrg|tgz|001)$",
            RegexOption.IGNORE_CASE,
        )
        val LEADING_GROUPS = Regex(
            "^\\s*(?:\\[[^\\]]{1,80}\\]|【[^】]{1,80}】|（[^）]{1,80}）|\\([^)]{1,80}\\))" +
                "(?:\\s*(?:\\[[^\\]]{1,80}\\]|【[^】]{1,80}】|（[^）]{1,80}）|\\([^)]{1,80}\\)))*\\s*",
        )
        val LEADING_INDEX = Regex("^\\d{1,6}[-_. ]+")
        val BRACKET_GROUP = Regex(
            "\\[[^\\]]{1,80}\\]|【[^】]{1,80}】|（[^）]{1,80}）|\\([^)]{1,80}\\)",
        )
        val SPLIT_SEPARATOR = Regex("\\s+/\\s+|／|｜|\\|")

        val TRAILING_CJK_RELEASE = Regex(
            "(" + listOf(
                "汉化硬盘版", "官方中文", "简体中文", "繁体中文", "中文版", "汉化版", "安卓版",
                "手机版", "电脑版", "pc版", "windows版", "win版", "steam版", "移植版",
                "完整版", "无修版", "硬盘版", "免安装版", "绿色版", "精翻版", "机翻版",
                "dl版", "体验版", "官中",
            ).joinToString("|") + ")\\s*$",
            RegexOption.IGNORE_CASE,
        )
        val TRAILING_ASCII_RELEASE = Regex(
            "(?i)(?:[\\s\\-_/|·]+)(?:steam(?:\\s+edition)?|" +
                "version(?:\\s+\\d+(?:\\.\\d+)*)?|ver(?:\\s+\\d+(?:\\.\\d+)*)?|" +
                "v?\\d+(?:\\.\\d+)+|chs|cht|jpn|eng|zh-cn|zh_cn|zh-tw|zh_tw|" +
                "android|apk|repack|pc|windows|win|dl)\\s*$",
        )

        val NON_WORK_CJK = listOf(
            "原声", "角色歌", "キャラクターソング", "キャラソン", "サウンドトラック",
            "广播剧", "汉化补丁", "翻译补丁", "补丁", "攻略", "全cg", "cg集",
            "画集", "设定集", "壁纸", "漫画", "小说", "动画", "主题曲", "特典",
        )
        val NON_WORK_ASCII = Regex(
            "(?i)\\b(?:ost|soundtrack|drama\\s*cd|patch|walkthrough|artbook|manga|novel|" +
                "anime|music|dlc)\\b",
        )
    }
}
