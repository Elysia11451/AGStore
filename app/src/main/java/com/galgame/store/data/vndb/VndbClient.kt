package com.galgame.store.data.vndb

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.util.Locale

/** VNDB 查询接口。抽成接口是为了在纯 JVM 测试中注入假响应。 */
interface VndbApi {
    /** 返回 null 表示 VNDB 明确没有这个 ID。 */
    suspend fun fetchWork(vndbId: String): VisualNovelMetadata?
}

/** 官方 HTTPS 查询端点。只做只读查询，不需要 token。 */
class HttpVndbApi(
    private val poster: HttpJsonPoster,
    private val endpoint: String = DEFAULT_ENDPOINT,
) : VndbApi {

    override suspend fun fetchWork(vndbId: String): VisualNovelMetadata? {
        val normalized = VndbId.normalize(vndbId)
            ?: throw VndbInvalidIdException(vndbId)
        val response = poster.postJson(endpoint, requestBody(normalized))
        return VndbResponseParser.parse(response, expectedId = normalized)
    }

    companion object {
        const val DEFAULT_ENDPOINT = "https://api.vndb.org/kana/vn"

        /**
         * 只请求详情页需要的字段。R6.3 起包含 description（作品简介的唯一可信来源之一）；
         * 仍然不请求 image / rating / screenshots，避免把未核实的内容带进本地。
         */
        const val FIELDS =
            "id,title,alttitle,aliases,olang,released,languages,platforms,developers{id,name},description"

        fun requestBody(vndbId: String): String =
            "{\"filters\":[\"id\",\"=\",\"" + vndbId + "\"],\"fields\":\"" + FIELDS + "\"}"
    }
}

/**
 * VNDB 响应解析。纯函数，可单独测试。
 *
 * 只接受与请求 id 一致的唯一结果；空结果视为「ID 不存在」返回 null；
 * 结构损坏 / id 不一致 / 标题为空都抛 [VndbResponseException]，由仓库层降级。
 */
object VndbResponseParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }

    fun parse(text: String, expectedId: String): VisualNovelMetadata? {
        val expected = VndbId.normalize(expectedId)
            ?: throw VndbInvalidIdException(expectedId)
        val response = try {
            json.decodeFromString(VndbResponse.serializer(), text)
        } catch (e: SerializationException) {
            throw VndbResponseException("VNDB 返回的 JSON 无法解析。", e)
        } catch (e: IllegalArgumentException) {
            throw VndbResponseException("VNDB 返回的 JSON 无法解析。", e)
        }

        if (response.results.isEmpty()) return null
        val vn = response.results.firstOrNull {
            it.id?.trim()?.lowercase(Locale.ROOT) == expected
        } ?: throw VndbResponseException("VNDB 返回了与请求不一致的作品 ID。")

        val title = vn.title?.trim().orEmpty()
        if (title.isEmpty()) {
            throw VndbResponseException("VNDB 响应缺少作品标题。")
        }

        return VisualNovelMetadata(
            vndbId = expected,
            title = title,
            originalTitle = vn.alttitle?.trim()?.takeIf { it.isNotEmpty() },
            aliases = vn.aliases.cleanDistinct(),
            originalLanguage = vn.olang?.trim()?.takeIf { it.isNotEmpty() },
            released = vn.released?.trim()?.takeIf { it.isNotEmpty() },
            languages = vn.languages.cleanDistinct(),
            platforms = vn.platforms.cleanDistinct(),
            developers = vn.developers.mapNotNull { it.name?.trim()?.takeIf { name -> name.isNotEmpty() } }.distinct(),
            description = VndbText.clean(vn.description),
        )
    }

    private fun List<String>.cleanDistinct(): List<String> =
        mapNotNull { it.trim().takeIf { value -> value.isNotEmpty() } }.distinct()
}

@Serializable
private data class VndbResponse(
    val results: List<VndbVn> = emptyList(),
)

@Serializable
private data class VndbVn(
    val id: String? = null,
    val title: String? = null,
    val alttitle: String? = null,
    val aliases: List<String> = emptyList(),
    val olang: String? = null,
    val released: String? = null,
    val languages: List<String> = emptyList(),
    val platforms: List<String> = emptyList(),
    val developers: List<VndbProducer> = emptyList(),
    val description: String? = null,
)

@Serializable
private data class VndbProducer(
    @SerialName("id") val id: String? = null,
    @SerialName("name") val name: String? = null,
)
