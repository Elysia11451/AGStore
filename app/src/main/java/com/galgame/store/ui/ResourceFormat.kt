package com.galgame.store.ui

import com.galgame.store.data.download.DownloadStatus
import com.galgame.store.data.download.DownloadTask
import com.galgame.store.data.resources.ResourceAvailability
import com.galgame.store.data.resources.ResourceProviderState
import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.resources.ResourceStatusSource
import java.util.Locale

fun formatByteSize(bytes: Long?): String? {
    if (bytes == null || bytes < 0L) return null
    if (bytes < 1024L) return bytes.toString() + " B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit += 1
    }
    return String.format(Locale.US, "%.2f %s", value, units[unit])
}

fun resourcePlatformText(record: ResourceRecord): String =
    record.platforms.joinToString(" / ")

fun resourceLanguageText(record: ResourceRecord): String =
    record.languages.joinToString(" / ")

fun resourceMetaText(record: ResourceRecord): String {
    val parts = mutableListOf<String>()
    if (record.platforms.isNotEmpty()) parts += resourcePlatformText(record)
    if (record.languages.isNotEmpty()) parts += resourceLanguageText(record)
    record.versionLabel?.takeIf { it.isNotBlank() }?.let { parts += "版本 " + it }
    record.fileSizeBytes?.let { formatByteSize(it) }?.let { parts += it }
    return parts.joinToString(" · ")
}

fun resourceAvailabilityText(value: ResourceAvailability): String = when (value) {
    ResourceAvailability.AVAILABLE -> "来源标注可用"
    ResourceAvailability.UNAVAILABLE -> "来源标注不可用"
    ResourceAvailability.UNKNOWN -> "可用状态未知"
}

fun resourceStatusSourceText(value: ResourceStatusSource): String = when (value) {
    ResourceStatusSource.SOURCE_DECLARED -> "来源方声明"
    ResourceStatusSource.HTTP_ONLY -> "仅链接可访问"
    ResourceStatusSource.UNKNOWN -> "无核验记录"
}

fun providerStateText(value: ResourceProviderState): String = when (value) {
    ResourceProviderState.READY -> "已返回资源"
    ResourceProviderState.EMPTY -> "没有匹配资源"
    ResourceProviderState.UNAVAILABLE -> "来源不可用"
    ResourceProviderState.FAILED -> "读取失败"
}

fun downloadStatusText(task: DownloadTask): String = when (task.status) {
    DownloadStatus.QUEUED -> "等待中"
    DownloadStatus.RUNNING -> {
        val total = task.totalBytes?.let { formatByteSize(it) }
        val received = formatByteSize(task.bytesReceived) ?: "0 B"
        if (total == null) "下载中 · " + received else "下载中 · " + received + " / " + total
    }
    DownloadStatus.COMPLETED -> "已完成 · " + (formatByteSize(task.bytesReceived) ?: "0 B")
    DownloadStatus.FAILED -> "失败"
    DownloadStatus.CANCELLED -> "已取消"
}

fun downloadProgress(task: DownloadTask): Float = task.progress ?: 0f

