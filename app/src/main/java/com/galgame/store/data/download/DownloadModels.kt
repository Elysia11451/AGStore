package com.galgame.store.data.download

import kotlinx.serialization.Serializable
import java.security.MessageDigest

@Serializable
enum class DownloadStatus(val displayName: String) {
    QUEUED("等待中"),
    RUNNING("下载中"),
    COMPLETED("已完成"),
    FAILED("失败"),
    CANCELLED("已取消"),
}

/** 下载任务。任务 id 由 workId + resourceId + URL 稳定生成，应用重建后仍能对应同一文件。 */
@Serializable
data class DownloadTask(
    val id: String,
    val resourceId: String,
    val workId: String,
    val url: String,
    val fileName: String,
    /** 来源提供的 SHA-256；只有非空时才在下载完成后校验。 */
    val expectedSha256: String? = null,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val bytesReceived: Long = 0L,
    val totalBytes: Long? = null,
    val error: String? = null,
    val startedAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
    val completedAtMillis: Long? = null,
) {
    val progress: Float?
        get() = totalBytes?.takeIf { it > 0L }?.let {
            (bytesReceived.toDouble() / it.toDouble()).toFloat().coerceIn(0f, 1f)
        }
}

sealed interface DownloadStart {
    data class Started(val task: DownloadTask) : DownloadStart
    data class AlreadyRunning(val task: DownloadTask) : DownloadStart
    data class AlreadyCompleted(val task: DownloadTask) : DownloadStart
    data class Rejected(val message: String) : DownloadStart
}

sealed interface DownloadSourceResult {
    data class Success(
        val bytes: Long,
        val totalBytes: Long?,
        val contentType: String?,
    ) : DownloadSourceResult

    data class Failure(val message: String) : DownloadSourceResult
}

interface DownloadSource {
    suspend fun download(
        url: String,
        destination: java.io.File,
        onProgress: (received: Long, total: Long?) -> Unit,
    ): DownloadSourceResult
}

/** 稳定任务 id；不依赖进程内随机值。 */
object DownloadTaskIds {
    fun of(workId: String, resourceId: String, url: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((workId + "\n" + resourceId + "\n" + url).toByteArray(Charsets.UTF_8))
        return "dl-" + digest.joinToString("") { "%02x".format(it) }.take(24)
    }
}
