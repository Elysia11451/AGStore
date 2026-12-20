package com.galgame.store.data.repository

import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.ProviderCapability
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 规则仓库的两个独立分类。应用内目录、索引、管理界面都必须分开。 */
@Serializable
enum class RuleChannel(val directoryName: String, val displayName: String) {
    @SerialName("download")
    DOWNLOAD("download-sources", "下载来源"),

    @SerialName("metadata")
    METADATA("metadata-sources", "资料来源");

    companion object {
        fun of(capabilities: List<ProviderCapability>): RuleChannel? = when {
            ProviderCapability.DOWNLOAD in capabilities -> DOWNLOAD
            ProviderCapability.METADATA in capabilities -> METADATA
            else -> null
        }
    }
}

/** 仓库入口清单（可选）：一个社区仓库可以同时托管两类规则，但应用内分开管理。 */
@Serializable
data class RepositoryManifest(
    val schemaVersion: Int = 1,
    val repository: String = "",
    val updatedAt: String = "",
    val note: String = "",
    val channels: List<RepositoryChannelRef> = emptyList(),
)

@Serializable
data class RepositoryChannelRef(
    val category: RuleChannel,
    val index: String = "",
)

/** 单个分类的规则索引。 */
@Serializable
data class RepositoryIndex(
    val schemaVersion: Int = 1,
    val repository: String = "",
    val category: RuleChannel,
    val updatedAt: String = "",
    val rules: List<RepositoryEntry> = emptyList(),
)

/**
 * 索引里的一条规则包。只允许声明式 JSON；[file] 是相对路径，[sha256] 是包内容哈希。
 * 安装前必须同时校验：路径安全、哈希、JSON 结构、来源能力分类。
 */
@Serializable
data class RepositoryEntry(
    val id: String = "",
    val name: String = "",
    val version: Int = 0,
    val file: String = "",
    val sha256: String = "",
    val capabilities: List<ProviderCapability> = emptyList(),
    val sourceKind: DownloadSourceKind? = null,
    val minAppVersionCode: Int = 0,
    val note: String = "",
)

/** 已安装的规则包；与内置规则、用户导入规则分开记录来源。 */
@Serializable
data class InstalledPackage(
    val id: String = "",
    val channel: RuleChannel,
    val version: Int = 0,
    val sha256: String = "",
    val installedAtMillis: Long = 0L,
    val sourceIndexUrl: String = "",
    val fileName: String = "",
    val name: String = "",
)

@Serializable
data class RepositoryState(
    val schemaVersion: Int = 1,
    /** 每个分类可单独配置社区索引 URL；键是 RuleChannel.name，空表示使用随 APK 内置仓库。 */
    val repositoryUrls: Map<String, String> = emptyMap(),
    val installed: List<InstalledPackage> = emptyList(),
    val lastCheckedAtMillis: Long = 0L,
    val lastRepositoryName: String = "",
)

sealed interface RepositoryCheck {
    data class Ready(
        val index: RepositoryIndex,
        val entries: List<RepositoryEntry>,
        val fromBuiltIn: Boolean,
    ) : RepositoryCheck

    data class Failed(val message: String) : RepositoryCheck
}

sealed interface PackageInstall {
    data class Installed(val entry: RepositoryEntry, val installed: InstalledPackage) : PackageInstall
    data class Rejected(val message: String) : PackageInstall
}
