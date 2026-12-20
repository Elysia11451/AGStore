package com.galgame.store.data.kun

import com.galgame.store.data.search.JsonPath
import com.galgame.store.data.search.RuleHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * 鲲 Galgame 只能通过其公开 API 访问；这里不解析动态 HTML，也不绕过登录/验证码。
 *
 * 已验证端点（2026-10-30）：
 * - /api/v1/search/works?q=
 * - /api/v1/works/{id}
 * - /api/v1/works/{id}/resources?limit=&page=
 * - POST /api/v1/galgame-resources/{id}/downloads（匿名返回网盘链接/提取码/解压码）
 */
interface KunApi {
    suspend fun searchWorks(query: String, limit: Int): List<KunWork>
    suspend fun workDetail(workId: String): KunWork?
    suspend fun resources(workId: String, page: Int = 1, limit: Int = 100): KunResourcePage
    suspend fun reveal(resourceId: String): KunDownloadReveal
}

class HttpKunApi(
    private val http: RuleHttpClient,
    private val baseUrl: String = "https://www.kungal.com",
) : KunApi {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun searchWorks(query: String, limit: Int): List<KunWork> {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val url = baseUrl + "/api/v1/search/works?q=" + encoded + "&limit=" +
            limit.coerceIn(1, 20) + "&include_nsfw=false"
        val root = requestJson(url, timeout = 20_000)
        val items = JsonPath.array(root, "items") ?: return emptyList()
        // /search/works 的 items[] 直接就是 work 对象（不是 work_summary 包装）。
        return items.mapNotNull { item ->
            (item as? JsonObject)?.let { parseWork(it) }
        }
    }

    override suspend fun workDetail(workId: String): KunWork? {
        val root = requestJson(baseUrl + "/api/v1/works/" + workId, timeout = 20_000)
        return parseWork(root as? JsonObject ?: return null)
    }

    override suspend fun resources(workId: String, page: Int, limit: Int): KunResourcePage {
        val url = baseUrl + "/api/v1/works/" + workId + "/resources?limit=" +
            limit.coerceIn(1, 100) + "&page=" + page.coerceAtLeast(1)
        val root = requestJson(url, timeout = 20_000)
        val items = JsonPath.array(root, "items") ?: return KunResourcePage(emptyList(), 0)
        val total = JsonPath.long(root, "total")?.toInt() ?: items.size
        return KunResourcePage(items.mapNotNull { parsePost(it) }, total)
    }

    override suspend fun reveal(resourceId: String): KunDownloadReveal {
        val url = baseUrl + "/api/v1/galgame-resources/" + resourceId + "/downloads"
        val text = request(url, "POST", "{}", 25_000)
        val root = json.parseToJsonElement(text)
        val urls = JsonPath.stringList(root, "download_urls")
            .filter { it.startsWith("https://") }
            .distinct()
        return KunDownloadReveal(
            urls = urls,
            extractionCode = JsonPath.string(root, "extraction_code"),
            archivePassword = JsonPath.string(root, "archive_password"),
        )
    }

    private suspend fun requestJson(url: String, timeout: Int): JsonElement {
        val text = request(url, "GET", null, timeout)
        return json.parseToJsonElement(text)
    }

    /** 最多 3 次尝试，只对网络类失败重试；不做无限重试，不绕过访问控制。 */
    private suspend fun request(url: String, method: String, body: String?, timeout: Int): String {
        var last: Exception? = null
        repeat(3) { attempt ->
            try {
                return http.request(url, method, body, timeout)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (attempt < 2) delay(700L + attempt * 900L)
            }
        }
        throw last ?: IllegalStateException("鲲 Galgame 请求失败")
    }

    private fun parseWork(node: JsonObject): KunWork? {
        val id = JsonPath.string(node, "id")?.takeIf { it.isNotBlank() } ?: return null
        val display = JsonPath.string(node, "display_name").orEmpty().ifBlank { "未命名作品" }
        val localized = mutableMapOf<String, String>()
        (node["localized"] as? JsonObject)?.forEach { (key, value) ->
            JsonPath.string(value, "value")?.takeIf { it.isNotBlank() }?.let { localized[key] = it }
        }
        val aliases = JsonPath.stringList(node, "aliases")
            .filter { it.isNotBlank() && it != display }
        val links = (node["links"] as? JsonArray).orEmpty().mapNotNull { raw ->
            val obj = raw as? JsonObject ?: return@mapNotNull null
            val site = JsonPath.string(obj, "site") ?: return@mapNotNull null
            val url = JsonPath.string(obj, "url") ?: return@mapNotNull null
            KunLink(site, url)
        }
        val vndb = links.firstOrNull { it.site.equals("vndb", true) }
            ?.let { link -> link.url.substringAfterLast('/').substringBefore('?').takeIf { it.matches(Regex("v\\d+")) } }
        val platforms = JsonPath.stringList(node, "resource_platforms")
        val summary = summarizeIntros(node)
        val maker = (node["maker"] as? JsonObject)?.let { JsonPath.string(it, "name") }
            ?: ((node["companies"] as? JsonArray)?.firstOrNull() as? JsonObject)?.let {
                JsonPath.string(it, "name") ?: JsonPath.string(it, "display_name")
            }
        return KunWork(
            id = id,
            displayName = display,
            localized = localized,
            aliases = aliases,
            coverUrl = (node["cover"] as? JsonObject)?.let { JsonPath.string(it, "url") },
            vndbId = vndb,
            platforms = platforms,
            pageUrl = baseUrl + "/galgame/" + id,
            isNsfw = JsonPath.string(node, "is_nsfw") == "true",
            summary = summary,
            developer = maker.orEmpty(),
            releaseDate = JsonPath.string(node, "release_date"),
            links = links,
        )
    }

    private fun summarizeIntros(node: JsonObject): String {
        val intros = node["intros"] as? JsonArray ?: return ""
        val texts = intros.mapNotNull { intro ->
            val obj = intro as? JsonObject ?: return@mapNotNull null
            val content = obj["content"] ?: return@mapNotNull null
            flattenContent(content)
        }
        return texts.firstOrNull { it.isNotBlank() }?.take(600).orEmpty()
    }

    private fun parsePost(element: JsonElement): KunResourcePost? {
        val node = element as? JsonObject ?: return null
        val id = JsonPath.string(node, "id")?.takeIf { it.isNotBlank() } ?: return null
        val title = JsonPath.string(node, "title").orEmpty()
        val content = node["content"] ?: JsonNull
        return KunResourcePost(
            id = id,
            title = title,
            platforms = JsonPath.stringList(node, "resource_platforms"),
            runtimes = JsonPath.stringList(node, "resource_runtimes"),
            languages = JsonPath.stringList(node, "resource_languages"),
            sizeLabel = JsonPath.string(node, "size"),
            providerNames = JsonPath.stringList(node, "provider_names"),
            contentText = flattenContent(content).take(2_000),
            versionLabel = JsonPath.string(node, "version_label"),
            createdAtMillis = parseTime(JsonPath.string(node, "created_at")),
            updatedAtMillis = parseTime(JsonPath.string(node, "updated_at")),
            downloadCount = JsonPath.long(node, "download_count"),
            state = JsonPath.string(node, "state"),
        )
    }

    /** 富文本里同时有正文和链接；只抽取可读文字，链接由 downloads 接口提供。 */
    private fun flattenContent(element: JsonElement): String {
        val parts = mutableListOf<String>()
        fun walk(value: JsonElement) {
            when (value) {
                is JsonObject -> {
                    val objectType = value["object"]?.jsonPrimitive?.contentOrNull
                    if (objectType == "text" || objectType == "inline_code") {
                        value["value"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let(parts::add)
                    }
                    if (objectType == "link") {
                        value["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let(parts::add)
                    }
                    value.values.forEach { child -> if (child !is JsonPrimitive) walk(child) }
                }
                is JsonArray -> value.forEach(::walk)
                is JsonPrimitive -> value.contentOrNull?.takeIf { it.isNotBlank() }?.let(parts::add)
            }
        }
        walk(element)
        return parts.distinct().joinToString(" ").replace(Regex("\\s+"), " ").trim()
    }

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
}

