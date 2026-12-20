package com.galgame.store.data.download

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

sealed interface FileOpenResult {
    data object Opened : FileOpenResult
    data class Failed(val message: String) : FileOpenResult
}

/** 常见类型的兜底 MIME；Android 上优先使用系统 MimeTypeMap。 */
object FileMimeType {
    private val common = mapOf(
        "json" to "application/json",
        "txt" to "text/plain",
        "md" to "text/markdown",
        "zip" to "application/zip",
        "7z" to "application/x-7z-compressed",
        "rar" to "application/vnd.rar",
        "apk" to "application/vnd.android.package-archive",
        "exe" to "application/octet-stream",
        "pdf" to "application/pdf",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "webp" to "image/webp",
        "mp4" to "video/mp4",
        "mp3" to "audio/mpeg",
    )

    fun fallback(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return common[ext] ?: "application/octet-stream"
    }
}

/** 用系统 FileProvider 打开已完成的本地文件；不自动安装 APK，也不执行任何文件。 */
class DownloadedFileOpener(private val context: Context) {

    fun open(task: DownloadTask, file: File): FileOpenResult {
        if (!file.isFile || file.length() <= 0L) {
            return FileOpenResult.Failed("下载文件不存在或不完整，请重新下载。")
        }
        val mime = MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(file.extension.lowercase())
            ?: FileMimeType.fallback(file.name)
        val uri = try {
            FileProvider.getUriForFile(
                context,
                context.packageName + ".fileprovider",
                file,
            )
        } catch (e: Exception) {
            return FileOpenResult.Failed("无法生成文件访问地址：" + (e.message ?: "FileProvider 未配置"))
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "打开下载文件").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return try {
            context.startActivity(chooser)
            FileOpenResult.Opened
        } catch (e: ActivityNotFoundException) {
            FileOpenResult.Failed("没有可以打开此文件的应用。")
        } catch (e: Exception) {
            FileOpenResult.Failed("打开文件失败：" + (e.message ?: "系统拒绝"))
        }
    }
}
