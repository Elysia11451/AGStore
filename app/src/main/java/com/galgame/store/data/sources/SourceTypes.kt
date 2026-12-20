package com.galgame.store.data.sources

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Provider 能力声明。
 *
 * 资料能力和下载能力必须分开声明：一个网站可以两者都有，但不能因为
 * 它能提供 VNDB 资料，就自动被算成下载来源。
 */
@Serializable
enum class ProviderCapability(val displayName: String) {
    @SerialName("metadata")
    METADATA("作品资料"),

    @SerialName("download")
    DOWNLOAD("资源获取"),
}

/** 下载来源的两类：多作品资源站，或单款作品官方网站/官方发布渠道。 */
@Serializable
enum class DownloadSourceKind(val displayName: String) {
    @SerialName("resource_site")
    RESOURCE_SITE("资源网站来源"),

    @SerialName("official_site")
    OFFICIAL_SITE("官方网站来源"),
}

/**
 * 平台提示。只用于展示，绝不作为分享链接的过滤条件。
 * Windows 标签不代表网盘里没有 Android 文件。
 */
@Serializable
enum class PlatformHint(val displayName: String) {
    @SerialName("windows")
    WINDOWS("Windows"),

    @SerialName("android")
    ANDROID("Android"),

    @SerialName("windows_android")
    WINDOWS_ANDROID("Windows + Android"),

    @SerialName("multi_platform")
    MULTI_PLATFORM("多平台"),

    @SerialName("unknown")
    UNKNOWN("平台未知"),
}

/** 来源自我审查状态；不把「链接能打开」等同于「可下载」。 */
@Serializable
enum class SourceVerification(val displayName: String) {
    @SerialName("verified")
    VERIFIED("已核验"),

    @SerialName("unverified")
    UNVERIFIED("未验证"),

    @SerialName("suspended")
    SUSPENDED("已暂停"),
}
