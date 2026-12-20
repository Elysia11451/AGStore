package com.galgame.store.data.resources

import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.PlatformHint

/**
 * 一条资源帖。一个帖子可以包含多个网盘入口；入口归属于帖子，不拆成多个来源。
 */
data class ResourcePost(
    val id: String,
    val title: String,
    val url: String,
    val publishedAtMillis: Long?,
    val platform: PlatformHint,
    val summary: String?,
    val entries: List<ResourceRecord>,
) {
    val usableEntries: List<ResourceRecord>
        get() = entries.filter { it.isUsableDownloadEntry }
}

/**
 * 一个下载来源网站。第一层获取页只展示这个对象，不直接铺开 entries。
 */
data class DownloadSource(
    val id: String,
    val name: String,
    val kind: DownloadSourceKind,
    val posts: List<ResourcePost>,
    val lastCheckedAtMillis: Long?,
    val note: String?,
) {
    val postCount: Int get() = posts.size

    /** 「获取入口」只统计网盘/直链/官方商店；普通来源页不算可解析入口。 */
    val entryCount: Int get() = usableEntryCount
    val usableEntryCount: Int get() = posts.sumOf { it.usableEntries.size }

    /** 第二层实际展示的入口总数（含来源页）。 */
    val totalEntryCount: Int get() = posts.sumOf { it.entries.size }
    val hasUsableEntry: Boolean get() = usableEntryCount > 0
}

/** 作品获取页的三层统计：来源网站数、资源帖数、获取入口数。 */
data class DownloadSourceSummary(
    val sources: List<DownloadSource>,
) {
    val siteCount: Int get() = sources.size
    val postCount: Int get() = sources.sumOf { it.postCount }
    val entryCount: Int get() = sources.sumOf { it.entryCount }
    val usableEntryCount: Int get() = sources.sumOf { it.usableEntryCount }

    companion object {
        val EMPTY = DownloadSourceSummary(emptyList())
    }
}

/**
 * 把扁平 ResourceRecord 聚合成「作品 → 来源网站 → 资源帖 → 获取入口」。
 *
 * - 不按平台过滤：Windows-only 帖也保留，只做展示提示；
 * - 同一帖子同一 URL 去重；
 * - 普通来源页作为「来源页」入口保留，但不计入可用网盘/直链数量。
 */
object DownloadSourceBuilder {
    fun build(records: List<ResourceRecord>): DownloadSourceSummary {
        if (records.isEmpty()) return DownloadSourceSummary.EMPTY
        val grouped = records.groupBy { it.effectiveSiteId }
        val sources = grouped.mapNotNull { (siteId, siteRecords) ->
            val posts = siteRecords.groupBy { it.effectivePostId }.map { (postId, postRecords) ->
                val entries = postRecords
                    .distinctBy { it.entryKey }
                    .sortedWith(
                        compareByDescending<ResourceRecord> { it.access == ResourceAccess.DIRECT }
                            .thenByDescending { it.access == ResourceAccess.CLOUD }
                            .thenByDescending { it.access == ResourceAccess.OFFICIAL_STORE }
                            .thenBy { it.shareHosts.firstOrNull() ?: it.provider },
                    )
                val first = entries.first()
                ResourcePost(
                    id = postId,
                    title = first.effectivePostTitle,
                    url = first.effectivePostUrl,
                    publishedAtMillis = first.postPublishedAtMillis,
                    platform = first.platformHint,
                    summary = first.postSummary,
                    entries = entries,
                )
            }.sortedWith(
                compareByDescending<ResourcePost> { it.entries.any { e -> e.isUsableDownloadEntry } }
                    .thenByDescending { it.publishedAtMillis ?: Long.MIN_VALUE }
                    .thenBy { it.title },
            )
            if (posts.isEmpty()) return@mapNotNull null
            val first = siteRecords.first()
            DownloadSource(
                id = siteId,
                name = first.effectiveSiteName,
                kind = first.sourceKind,
                posts = posts,
                lastCheckedAtMillis = siteRecords.mapNotNull { it.lastCheckedAtMillis }.maxOrNull(),
                note = siteRecords.firstNotNullOfOrNull { it.note?.takeIf(String::isNotBlank) },
            )
        }.sortedWith(
            compareByDescending<DownloadSource> { it.hasUsableEntry }
                .thenByDescending { it.usableEntryCount }
                .thenByDescending { it.postCount }
                .thenBy { it.name },
        )
        return DownloadSourceSummary(sources)
    }
}
