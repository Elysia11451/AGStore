package com.galgame.store.data.vndb

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

/** VNDB 的一条标题记录，对应官方 `titles` 数组。 */
data class VndbTitle(
    val lang: String,
    val title: String,
    val latin: String? = null,
    val official: Boolean = false,
    val main: Boolean = false,
)

/**
 * 匹配器需要的 VNDB 候选资料。
 *
 * 与详情页的 [VisualNovelMetadata] 分开：这里额外包含多语言标题、aliases、评分和投票数，
 * 供候选生成、评分与人工确认界面使用；不包含封面和截图，避免把未经年龄核验的图片带进推荐链路。
 *
 * [rating] 是 VNDB 用户评分（10..100 的贝叶斯评分），[votecount] 是投票数；
 * 两者都不是网盘下载次数。
 */
data class VndbCandidate(
    val vndbId: String,
    val title: String,
    val originalTitle: String? = null,
    val titles: List<VndbTitle> = emptyList(),
    val aliases: List<String> = emptyList(),
    val originalLanguage: String? = null,
    val released: String? = null,
    val developers: List<String> = emptyList(),
    val rating: Double? = null,
    val votecount: Int? = null,
    val description: String? = null,
    val imageUrl: String? = null,
) {
    val releaseYear: Int? get() = released?.trim()?.take(4)?.toIntOrNull()

    /** 主标题 + 原名 + 官方多语言标题 + 罗马音 + aliases；全部保留原始写法。 */
    val allTitles: List<String>
        get() = buildList {
            title.takeIf { it.isNotBlank() }?.let(::add)
            originalTitle?.takeIf { it.isNotBlank() }?.let(::add)
            titles.forEach { item ->
                item.title.takeIf { it.isNotBlank() }?.let(::add)
                item.latin?.takeIf { it.isNotBlank() }?.let(::add)
            }
            aliases.filter { it.isNotBlank() }.forEach(::add)
        }.distinct()

    val primaryTitle: String get() = title
    val officialTitles: List<String>
        get() = buildList {
            originalTitle?.takeIf { it.isNotBlank() }?.let(::add)
            titles.filter { it.official }.forEach { item ->
                item.title.takeIf { it.isNotBlank() }?.let(::add)
                item.latin?.takeIf { it.isNotBlank() }?.let(::add)
            }
        }.distinct()

    val localizedTitles: List<String>
        get() = titles.filter { !it.official }.mapNotNull { it.title.takeIf(String::isNotBlank) }.distinct()
}

/** 匹配器的 VNDB 查询接口；测试中注入假实现，不访问网络。 */
interface VndbSearchApi {
    suspend fun search(query: String, limit: Int = 10): List<VndbCandidate>

    /** 返回 null 表示 VNDB 明确没有该 ID；网络错误抛异常。 */
    suspend fun fetch(vndbId: String): VndbCandidate?
}

/**
 * 官方 Kana API 的只读查询。
 *
 * 只使用公开的 POST /vn；不要 token，不访问用户列表，不写任何远端数据。
 * 请求字段与官方当前 schema 对齐：id/title/alttitle/titles/aliases/olang/released/
 * developers/rating/votecount。`popularity` 已在 2023 年废弃，不能当作下载量。
 */
class HttpVndbSearchApi(
    private val poster: HttpJsonPoster,
    private val endpoint: String = DEFAULT_ENDPOINT,
) : VndbSearchApi {

    private val json = Json { ignoreUnknownKeys = true; isLenient = false }

    override suspend fun search(query: String, limit: Int): List<VndbCandidate> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val body = buildJsonObject {
            put(
                "filters",
                buildJsonArray {
                    add(buildJsonArray {
                        add(JsonPrimitive("search"))
                        add(JsonPrimitive("="))
                        add(JsonPrimitive(trimmed))
                    })
                },
            )
            put("fields", FIELDS)
            put("results", limit.coerceIn(1, 20))
            put("sort", "searchrank")
        }.toString()
        val text = poster.postJson(endpoint, body)
        return VndbCandidateParser.parse(text)
    }

    override suspend fun fetch(vndbId: String): VndbCandidate? {
        val normalized = VndbId.normalize(vndbId)
            ?: throw VndbInvalidIdException(vndbId)
        val body = buildJsonObject {
            put(
                "filters",
                buildJsonArray {
                    add(buildJsonArray {
                        add(JsonPrimitive("id"))
                        add(JsonPrimitive("="))
                        add(JsonPrimitive(normalized))
                    })
                },
            )
            put("fields", FIELDS)
            put("results", 1)
        }.toString()
        val text = poster.postJson(endpoint, body)
        return VndbCandidateParser.parse(text)
            .firstOrNull { it.vndbId.equals(normalized, ignoreCase = true) }
    }

    companion object {
        const val DEFAULT_ENDPOINT = "https://api.vndb.org/kana/vn"

        /**
         * 只取匹配所需字段。刻意不请求 image / screenshots：匹配阶段不展示封面，
         * 也不需要用图片来判断身份。
         */
        const val FIELDS =
            "id,title,alttitle,titles.lang,titles.title,titles.latin,titles.official,titles.main," +
                "aliases,olang,released,developers{id,name},rating,votecount"
    }
}

/** VNDB 候选响应解析；纯函数，可单独测试。 */
object VndbCandidateParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = false }

    fun parse(text: String): List<VndbCandidate> {
        val root = try {
            json.parseToJsonElement(text)
        } catch (e: IllegalArgumentException) {
            throw VndbResponseException("VNDB 候选响应不是合法 JSON。", e)
        }
        val results = (root as? JsonObject)?.get("results") as? JsonArray
            ?: throw VndbResponseException("VNDB 候选响应缺少 results 数组。")
        return results.mapNotNull { element ->
            (element as? JsonObject)?.let(::parseOne)
        }
    }

    private fun parseOne(node: JsonObject): VndbCandidate? {
        val id = string(node["id"])?.trim()?.lowercase(Locale.ROOT) ?: return null
        if (!id.matches(Regex("v[1-9][0-9]{0,8}"))) return null
        val title = string(node["title"])?.trim().orEmpty()
        if (title.isEmpty()) return null
        val titles = (node["titles"] as? JsonArray).orEmpty().mapNotNull { raw ->
            val item = raw as? JsonObject ?: return@mapNotNull null
            val lang = string(item["lang"])?.trim().orEmpty()
            val text = string(item["title"])?.trim().orEmpty()
            if (text.isEmpty()) return@mapNotNull null
            VndbTitle(
                lang = lang,
                title = text,
                latin = string(item["latin"])?.trim()?.takeIf(String::isNotBlank),
                official = bool(item["official"]),
                main = bool(item["main"]),
            )
        }
        val developers = (node["developers"] as? JsonArray).orEmpty().mapNotNull { raw ->
            string((raw as? JsonObject)?.get("name"))?.trim()?.takeIf(String::isNotBlank)
        }.distinct()
        return VndbCandidate(
            vndbId = id,
            title = title,
            originalTitle = string(node["alttitle"])?.trim()?.takeIf(String::isNotBlank),
            titles = titles,
            aliases = stringList(node["aliases"]),
            originalLanguage = string(node["olang"])?.trim()?.takeIf(String::isNotBlank),
            released = string(node["released"])?.trim()?.takeIf(String::isNotBlank),
            developers = developers,
            rating = double(node["rating"]),
            votecount = int(node["votecount"]),
            description = string(node["description"]),
            imageUrl = (node["image"] as? JsonObject)?.let { string(it["url"]) },
        )
    }

    private fun string(value: JsonElement?): String? =
        (value as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun stringList(value: JsonElement?): List<String> =
        (value as? JsonArray).orEmpty().mapNotNull { item ->
            (item as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(String::isNotBlank)
        }.distinct()

    private fun bool(value: JsonElement?): Boolean =
        (value as? JsonPrimitive)?.content?.equals("true", ignoreCase = true) == true

    private fun double(value: JsonElement?): Double? =
        (value as? JsonPrimitive)?.content?.toDoubleOrNull()

    private fun int(value: JsonElement?): Int? =
        (value as? JsonPrimitive)?.content?.toIntOrNull()
}
