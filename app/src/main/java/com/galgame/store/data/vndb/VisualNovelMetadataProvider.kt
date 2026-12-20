package com.galgame.store.data.vndb

import kotlinx.serialization.Serializable
import java.io.IOException
import java.util.Locale

/**
 * 一部视觉小说的最小外部资料集。
 *
 * 覆盖详情页需要的字段：标题、原名、别名、原语言、发行日期、语言、平台、开发者、**作品简介**。
 * R6.3 起重新纳入 VNDB 的 description：它是作品本身的介绍，是详情页简介的首选来源；
 * 仍然不取封面、评分、截图。简介只做展示，不写入资源记录。
 */
@Serializable
data class VisualNovelMetadata(
    val vndbId: String,
    val title: String,
    val originalTitle: String? = null,
    val aliases: List<String> = emptyList(),
    val originalLanguage: String? = null,
    val released: String? = null,
    val languages: List<String> = emptyList(),
    val platforms: List<String> = emptyList(),
    val developers: List<String> = emptyList(),
    /** 作品简介（VNDB description，已去除标记并折叠空白）；没有则为 null。 */
    val description: String? = null,
)

/**
 * 作品外部资料提供者。
 *
 * 这是本轮唯一需要扩展的点：以后接 Bangumi、Steam 等来源时实现同一接口即可，
 * 但 M2 只实现 [VndbProvider]，不引入插件注册表或数据库。
 */
interface VisualNovelMetadataProvider {
    /** 稳定标识，例如 "vndb"。 */
    val id: String

    /** 界面上展示的来源名称。 */
    val displayName: String

    /**
     * 按外部 ID 读取资料。找不到该 ID 时抛 [VndbInvalidIdException]；
     * 网络、HTTP、解析错误抛其他异常，由仓库层区分处理。
     */
    suspend fun fetch(vndbId: String): VisualNovelMetadata
}

/** VNDB 形如 "v17" 的稳定 ID。只允许 ASCII 数字，避免拼进请求体或文件名时出问题。 */
object VndbId {
    private val PATTERN = Regex("^v[1-9][0-9]{0,8}$", RegexOption.IGNORE_CASE)

    fun isValid(raw: String?): Boolean = normalize(raw) != null

    fun normalize(raw: String?): String? {
        val trimmed = raw?.trim()?.lowercase(Locale.ROOT) ?: return null
        return trimmed.takeIf { PATTERN.matches(it) }
    }
}

/** VNDB 明确不存在该 ID（或返回空结果）。 */
class VndbInvalidIdException(val vndbId: String) :
    IOException("VNDB 未找到作品 ID：" + vndbId)

/** VNDB 返回了无法解析 / 结构不符合预期的数据。 */
class VndbResponseException(message: String, cause: Throwable? = null) :
    IOException(message, cause)
