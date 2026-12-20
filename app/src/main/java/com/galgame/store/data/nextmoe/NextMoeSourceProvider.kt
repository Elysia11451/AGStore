package com.galgame.store.data.nextmoe

import com.galgame.store.data.content.AgeSuitability
import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.search.RuleHttpClient
import com.galgame.store.data.search.SearchMerge
import com.galgame.store.data.search.SearchWork
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLEncoder

/**
 * NextMoe 未萌开放 API v2（只读目录面）的资料适配器。
 *
 * 匿名额度约 30 次/分、1000 次/日，因此一次搜索只发一个 /catalog/works 请求，
 * 并通过 include 一次拿齐简介、封面、会社与 refs；不在这里二次拉详情。
 * 目录只读面允许匿名访问，不需要把密钥写进 APK。
 */
class NextMoeSourceProvider(
    private val http: RuleHttpClient,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun search(rule: SourceRule, query: String): List<SearchWork> {
        val url = rule.searchUrlTemplate.replace(
            "{query}",
            URLEncoder.encode(query, "UTF-8"),
        )
        val text = http.request(url, "GET", null, rule.timeoutMillis)
        val root = json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        val items = root["items"] as? JsonArray ?: return emptyList()
        return items.take(rule.maxResults).mapNotNull { item ->
            toWork(rule, item as? JsonObject ?: return@mapNotNull null)
        }
    }

    private fun toWork(rule: SourceRule, item: JsonObject): SearchWork? {
        val id = item.str("id") ?: return null
        val displayName = item.str("display_name")?.takeIf { it.isNotBlank() } ?: return null
        val latin = item.str("latin")
        val localized = localizedTitle(item)
        val title = localized ?: displayName
        val aliases = buildList {
            add(displayName)
            latin?.takeIf { it.isNotBlank() }?.let(::add)
            (item["localized"] as? JsonObject)?.values?.forEach { value ->
                localizedText(value)?.let(::add)
            }
        }.filter { it.isNotBlank() }.distinct()

        val claim = item["claim"] as? JsonObject
        val siteWorkId = claim?.str("site_work_id")
        val site = claim?.str("site")
        val pageUrl = if (site.equals("kungal", ignoreCase = true) && !siteWorkId.isNullOrBlank()) {
            "https://www.kungal.com/galgame/" + siteWorkId
        } else {
            "https://www.nextmoe.com"
        }
        val workId = SearchMerge.stableId(rule.id, id, pageUrl)
        val vndbId = (item["refs"] as? JsonArray)?.firstNotNullOfOrNull { raw ->
            val ref = raw as? JsonObject ?: return@firstNotNullOfOrNull null
            val source = ref.str("source")
            val external = ref.str("external_id")
            external?.takeIf {
                source.equals("vndb", ignoreCase = true) && it.matches(Regex("v\\d+"))
            }
        }
        val summary = intro(item)
        val company = (item["companies"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            ?.let { list ->
                list.firstOrNull { it.str("attribution_role").equals("developer", ignoreCase = true) }
                    ?: list.firstOrNull()
            }
        val contentRating = item.str("content_rating").orEmpty()
        val ageSuitability = if (contentRating.equals("all_ages", ignoreCase = true)) {
            AgeSuitability.ALL_AGES
        } else {
            AgeSuitability.UNKNOWN
        }
        return SearchWork(
            id = workId,
            title = title,
            originalTitle = displayName.takeIf { it != title },
            aliases = aliases,
            developer = company?.str("display_name").orEmpty(),
            summary = summary?.first.orEmpty(),
            summarySource = summary?.second?.let { "NextMoe · " + it },
            releaseYear = item.str("release_date")?.take(4)?.toIntOrNull(),
            coverUrl = coverUrl(item),
            pageUrl = pageUrl,
            externalId = id,
            sourceName = rule.name,
            sourceExternalIds = mapOf(rule.name to id),
            vndbId = vndbId,
            platforms = emptyList(),
            languages = emptyList(),
            contentRating = if (item.str("content_limit").equals("nsfw", ignoreCase = true)) {
                "nsfw"
            } else {
                "sfw"
            },
            ageSuitability = ageSuitability,
            ageSuitabilitySource = if (ageSuitability == AgeSuitability.ALL_AGES) {
                "NextMoe content_rating=all_ages"
            } else {
                null
            },
            resources = emptyList(),
        )
    }

    private fun coverUrl(item: JsonObject): String? {
        val cover = item["cover"] as? JsonObject
        val safe = item["cover_sfw"] as? JsonObject
        return cover?.str("url")?.takeIf { it.startsWith("https://") }
            ?: safe?.str("url")?.takeIf { it.startsWith("https://") }
    }

    /** 优先简体中文简介，其次其他中文、日文、英文，最后取第一条。 */
    private fun intro(item: JsonObject): Pair<String, String?>? {
        val intros = item["intros"] as? JsonArray ?: return null
        val candidates = intros.mapNotNull { raw ->
            val obj = raw as? JsonObject ?: return@mapNotNull null
            val value = obj.str("value")?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val lang = obj.str("lang").orEmpty()
            val source = obj.str("source")?.takeIf { it.isNotBlank() }
            Triple(lang, value, source)
        }
        if (candidates.isEmpty()) return null
        val chosen = candidates.minByOrNull { candidate ->
            val lang = candidate.first.lowercase()
            when {
                lang == "zh-hans" || lang == "zh-cn" -> 0
                lang.startsWith("zh") -> 1
                lang.startsWith("ja") -> 2
                lang.startsWith("en") -> 3
                else -> 4
            }
        } ?: return null
        return chosen.second.take(800) to chosen.third
    }

    private fun localizedTitle(item: JsonObject): String? {
        val localized = item["localized"] as? JsonObject ?: return null
        val order = listOf("zh-Hans", "zh-CN", "zh-Hant", "zh-TW", "zh")
        for (key in order) {
            localizedText(localized[key])?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return (localized.values.firstOrNull { localizedText(it) != null })
            ?.let { localizedText(it) }
    }

    private fun localizedText(value: JsonElement?): String? = when (value) {
        is JsonObject -> (value["value"] as? JsonPrimitive)?.contentOrNull?.trim()
        is JsonPrimitive -> value.contentOrNull?.trim()
        else -> null
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
}
