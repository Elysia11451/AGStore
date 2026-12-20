package com.galgame.store.data.content

import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.search.SearchWork
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 年龄适宜性：首页推荐与资源展示的硬门槛，不等于 [com.galgame.store.data.resources.ResourceContentRating]。
 *
 * - [ALL_AGES]：某个来源明确声明为全年龄 / SFW，且没有来源声明成人向；
 * - [ADULT]：任一来源明确声明成人向；
 * - [UNKNOWN]：没有足够证据。**未知不等于安全**，默认不进入首页推荐与资源推荐。
 *
 * 与 matchStatus 正交：确认了作品身份，不代表知道它的年龄适宜性；反过来也一样。
 */
@Serializable
enum class AgeSuitability(val displayName: String) {
    @SerialName("all_ages")
    ALL_AGES("全年龄"),

    @SerialName("adult")
    ADULT("成人向"),

    @SerialName("unknown")
    UNKNOWN("年龄未确认"),
}

/**
 * 从已有字段推导年龄适宜性。
 *
 * 只使用来源明确声明的信息：
 * - 记录上显式的 [SearchWork.ageSuitability]；
 * - 资源分级 NSFW；
 * - 作品分级 contentRating == "nsfw"。
 *
 * 不会根据标题、简介、封面或 VNDB 用户评分猜测。
 */
fun SearchWork.effectiveAgeSuitability(): AgeSuitability {
    if (ageSuitability == AgeSuitability.ADULT) return AgeSuitability.ADULT
    if (contentRating.equals("nsfw", ignoreCase = true)) return AgeSuitability.ADULT
    if (resources.any { it.isNsfw }) return AgeSuitability.ADULT
    if (ageSuitability == AgeSuitability.ALL_AGES) return AgeSuitability.ALL_AGES
    return AgeSuitability.UNKNOWN
}

/**
 * 旧目录迁移：R6.2 及以前没有 ageSuitability 字段。
 *
 * 只迁移能确认来源的鲲 Galgame 作品：全部资源来自 kun、没有 NSFW 资源、
 * 且作品分级不是 nsfw。鲲搜索请求本身固定 include_nsfw=false，这是来源声明，
 * 不是根据标题猜测。其他旧来源一律保持 UNKNOWN，重新搜索后才可能获得年龄证据。
 */
fun SearchWork.migrateLegacyAgeSuitability(): SearchWork {
    if (ageSuitability != AgeSuitability.UNKNOWN) return this
    if (contentRating.equals("nsfw", ignoreCase = true)) return this
    if (resources.isEmpty()) return this
    val allKun = resources.all { record ->
        record.effectiveSiteId.equals("kun", ignoreCase = true) && !record.isNsfw
    }
    if (!allKun) return this
    return copy(
        ageSuitability = AgeSuitability.ALL_AGES,
        ageSuitabilitySource = "鲲 Galgame 搜索固定 include_nsfw=false（旧目录迁移）",
    )
}

/**
 * 资源可用性，与匹配状态分开维护。
 *
 * 首页只把 [AVAILABLE] 当作「当前可获取」；[NO_USABLE_ENTRY] 仍然保留身份关系，
 * 但不能伪装成可获取作品。
 */
enum class ResourceAvailabilityState(val displayName: String) {
    AVAILABLE("有可用入口"),
    NO_USABLE_ENTRY("仅有来源页"),
    NO_RESOURCE_POST("暂无资源帖"),
}

fun resourceAvailabilityOf(records: List<ResourceRecord>): ResourceAvailabilityState {
    if (records.isEmpty()) return ResourceAvailabilityState.NO_RESOURCE_POST
    val usable = records.any { it.isUsableDownloadEntry }
    return if (usable) ResourceAvailabilityState.AVAILABLE else ResourceAvailabilityState.NO_USABLE_ENTRY
}
