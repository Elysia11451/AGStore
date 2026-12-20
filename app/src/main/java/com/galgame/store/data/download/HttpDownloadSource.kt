package com.galgame.store.data.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * 轻量 HttpURLConnection 下载实现。
 *
 * 不声明支持断点续传：没有发送 Range，也不保留可续传状态。失败后由用户重新开始。
 * 生产默认只允许 HTTPS；测试可注入 http 以便使用本机 ServerSocket，不改变生产默认。
 */
class HttpDownloadSource(
    private val connectTimeoutMillis: Int = 15_000,
    private val readTimeoutMillis: Int = 30_000,
    private val maxRedirects: Int = 5,
    private val allowedSchemes: Set<String> = setOf("https"),
    private val userAgent: String = "AGStore-Android/0.5",
) : DownloadSource {

    override suspend fun download(
        url: String,
        destination: File,
        onProgress: (received: Long, total: Long?) -> Unit,
    ): DownloadSourceResult {
        val parent = destination.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            return DownloadSourceResult.Failure("无法创建下载目录。")
        }
        val part = File(destination.path + ".part")

        var current = url
        var redirects = 0
        while (true) {
            val currentUrl = runCatching { URL(current) }.getOrNull()
                ?: return DownloadSourceResult.Failure("下载地址无效。")
            if (currentUrl.protocol.lowercase() !in allowedSchemes) {
                return DownloadSourceResult.Failure("下载地址必须使用 HTTPS。")
            }

            val connection = try {
                currentUrl.openConnection() as? HttpURLConnection
                    ?: return DownloadSourceResult.Failure("无法创建网络连接。")
            } catch (e: IOException) {
                return DownloadSourceResult.Failure("无法连接服务器：" + (e.message ?: "网络错误"))
            }

            connection.instanceFollowRedirects = false
            connection.connectTimeout = connectTimeoutMillis
            connection.readTimeout = readTimeoutMillis
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept", "*/*")
            connection.setRequestProperty("Cache-Control", "no-cache")

            try {
                val code = try {
                    connection.responseCode
                } catch (e: IOException) {
                    return DownloadSourceResult.Failure("网络读取失败：" + (e.message ?: "连接中断"))
                }

                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                    if (location.isNullOrBlank()) {
                        return DownloadSourceResult.Failure("服务器重定向缺少目标地址。")
                    }
                    if (redirects >= maxRedirects) {
                        return DownloadSourceResult.Failure("重定向次数过多。")
                    }
                    val next = runCatching { URL(currentUrl, location) }.getOrNull()
                        ?: return DownloadSourceResult.Failure("重定向地址无效。")
                    if (next.protocol.lowercase() !in allowedSchemes) {
                        return DownloadSourceResult.Failure("重定向到了不支持的协议。")
                    }
                    current = next.toString()
                    redirects += 1
                    continue
                }

                if (code != HttpURLConnection.HTTP_OK) {
                    return DownloadSourceResult.Failure("服务器返回 HTTP " + code + "。")
                }

                val contentType = connection.contentType?.lowercase()
                if (contentType != null &&
                    (contentType.startsWith("text/html") || contentType.startsWith("application/xhtml"))
                ) {
                    return DownloadSourceResult.Failure("目标返回网页而不是文件，已拒绝保存。")
                }

                val total = connection.contentLengthLong.takeIf { it > 0L }
                if (connection.contentLengthLong == 0L) {
                    return DownloadSourceResult.Failure("服务器返回空文件。")
                }

                currentCoroutineContext().ensureActive()

                val output = try {
                    FileOutputStream(part)
                } catch (e: IOException) {
                    return DownloadSourceResult.Failure("无法创建下载文件：" + (e.message ?: "磁盘写入失败"))
                }

                var received = 0L
                var success = false
                try {
                    val input: InputStream = try {
                        connection.inputStream
                    } catch (e: IOException) {
                        return DownloadSourceResult.Failure("网络读取失败：" + (e.message ?: "连接中断"))
                    }
                    input.use { source ->
                        output.use { sink ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = try {
                                    source.read(buffer)
                                } catch (e: IOException) {
                                    return DownloadSourceResult.Failure(
                                        "网络读取失败：" + (e.message ?: "连接中断"),
                                    )
                                }
                                if (read < 0) break
                                if (read == 0) continue
                                try {
                                    sink.write(buffer, 0, read)
                                } catch (e: IOException) {
                                    return DownloadSourceResult.Failure(
                                        "文件写入失败：" + (e.message ?: "磁盘写入失败"),
                                    )
                                }
                                received += read
                                onProgress(received, total)
                            }
                            try {
                                sink.fd.sync()
                            } catch (e: IOException) {
                                return DownloadSourceResult.Failure(
                                    "文件写入失败：" + (e.message ?: "同步到磁盘失败"),
                                )
                            }
                        }
                    }

                    if (received == 0L) {
                        return DownloadSourceResult.Failure("服务器返回空响应。")
                    }
                    if (total != null && received != total) {
                        return DownloadSourceResult.Failure(
                            "下载不完整：收到 " + received + " / " + total + " 字节。",
                        )
                    }
                    if (destination.exists() && !destination.delete()) {
                        return DownloadSourceResult.Failure("无法覆盖已有文件。")
                    }
                    if (!part.renameTo(destination)) {
                        return DownloadSourceResult.Failure("文件保存失败。")
                    }
                    success = true
                    return DownloadSourceResult.Success(received, total, contentType)
                } finally {
                    if (!success) part.delete()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                return DownloadSourceResult.Failure("网络错误：" + (e.message ?: e.javaClass.simpleName))
            } finally {
                connection.disconnect()
            }
        }
    }
}
