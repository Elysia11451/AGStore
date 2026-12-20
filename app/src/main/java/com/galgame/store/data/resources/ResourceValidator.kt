package com.galgame.store.data.resources

/** 资源目录校验结果。 */
sealed interface ResourceValidation {
    data class Valid(val catalog: ResourceCatalogFile) : ResourceValidation

    data class Invalid(val reasons: List<String>) : ResourceValidation {
        val message: String get() = "资源目录校验失败：" + reasons.joinToString("；")
    }
}

/**
 * 资源 fixture / 未来 Provider 响应的结构与字段校验。
 *
 * 与索引校验一样：校验失败不能进入界面；不能把网页、网盘页面塞进直链下载。
 */
object ResourceValidator {

    const val SUPPORTED_SCHEMA_VERSION = 1
    const val MAX_RESOURCES = 5_000

    private val ID_PATTERN = Regex("^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$")
    private val SHA256_PATTERN = Regex("^[a-fA-F0-9]{64}$")

    fun validate(catalog: ResourceCatalogFile): ResourceValidation {
        val reasons = mutableListOf<String>()

        if (catalog.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            reasons += "不支持的 schemaVersion=" + catalog.schemaVersion
        }
        if (catalog.provider.isBlank()) reasons += "缺少 provider"
        if (catalog.resources.isEmpty()) reasons += "resources 为空"
        if (catalog.resources.size > MAX_RESOURCES) {
            reasons += "资源数量 " + catalog.resources.size + " 超过上限 " + MAX_RESOURCES
        }

        val seen = HashSet<String>()
        catalog.resources.forEachIndexed { index, record ->
            val where = "第 " + (index + 1) + " 条" + (if (record.id.isBlank()) "" else "（" + record.id + "）")
            if (record.id.isBlank()) {
                reasons += where + "缺少 id"
            } else {
                if (!seen.add(record.id)) reasons += where + "的 id 重复：" + record.id
                if (!ID_PATTERN.matches(record.id)) reasons += where + "的 id 含非法字符：" + record.id
            }
            if (record.workId.isBlank()) reasons += where + "缺少 workId"
            if (record.provider.isBlank()) reasons += where + "缺少 provider"
            if (record.pageTitle.isBlank()) reasons += where + "缺少 pageTitle"
            if (!ResourceUrl.isHttps(record.pageUrl)) reasons += where + "的 pageUrl 必须为 HTTPS"

            val downloadUrl = record.downloadUrl
            if (downloadUrl != null) {
                if (!ResourceUrl.isHttps(downloadUrl)) {
                    reasons += where + "的 downloadUrl 必须为 HTTPS"
                } else if (!ResourceUrl.isDirectFile(downloadUrl)) {
                    reasons += where + "的 downloadUrl 不是可确认的文件直链"
                }
            }
            if (record.access == ResourceAccess.DIRECT && downloadUrl == null) {
                reasons += where + "是直链资源但没有 downloadUrl"
            }

            val shareUrl = record.shareUrl
            if (shareUrl != null) {
                if (!ResourceUrl.isCloudShare(shareUrl)) {
                    reasons += where + "的 shareUrl 不是已识别的网盘分享地址"
                }
            }
            if (record.access == ResourceAccess.CLOUD && shareUrl == null &&
                record.pageUrl.isBlank()
            ) {
                reasons += where + "是网盘资源但没有分享地址或来源页"
            }

            record.fileSizeBytes?.let { if (it < 0) reasons += where + "的 fileSizeBytes 不能为负数" }
            record.downloadCount?.let { if (it < 0) reasons += where + "的 downloadCount 不能为负数" }
            record.checksumSha256?.takeIf { it.isNotBlank() }?.let {
                if (!SHA256_PATTERN.matches(it)) reasons += where + "的 checksumSha256 格式无效"
            }
        }

        if (reasons.isNotEmpty()) return ResourceValidation.Invalid(reasons.take(8))
        return ResourceValidation.Valid(catalog)
    }
}
