package com.galgame.store.data.kun

/** 鲲 Galgame 公开 API 的领域模型；只保留 R6.2 真正使用的字段。 */
data class KunLink(val site: String, val url: String)

data class KunWork(
    val id: String,
    val displayName: String,
    val localized: Map<String, String> = emptyMap(),
    val aliases: List<String> = emptyList(),
    val coverUrl: String? = null,
    val vndbId: String? = null,
    val platforms: List<String> = emptyList(),
    val pageUrl: String,
    val isNsfw: Boolean = false,
    val summary: String = "",
    val developer: String = "",
    val releaseDate: String? = null,
    val links: List<KunLink> = emptyList(),
)

data class KunResourcePost(
    val id: String,
    val title: String,
    val platforms: List<String> = emptyList(),
    val runtimes: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val sizeLabel: String? = null,
    val providerNames: List<String> = emptyList(),
    val contentText: String = "",
    val versionLabel: String? = null,
    val createdAtMillis: Long? = null,
    val updatedAtMillis: Long? = null,
    val downloadCount: Long? = null,
    val state: String? = null,
)

data class KunResourcePage(val posts: List<KunResourcePost>, val total: Int)

data class KunDownloadReveal(
    val urls: List<String>,
    val extractionCode: String? = null,
    val archivePassword: String? = null,
)
