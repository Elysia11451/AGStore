package com.galgame.store.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 获取远程文本的最小抽象。
 *
 * 刻意不引入 OkHttp / Retrofit：M1 只需要一个带超时的 GET，
 * 而注入点越小，单元测试越容易覆盖「超时 / HTTP 错误 / 断网」等分支。
 */
interface HttpTextFetcher {
    suspend fun fetch(url: String): String
}

/** 服务器返回了非 2xx 状态码。 */
class HttpStatusException(
    val statusCode: Int,
    val requestUrl: String,
) : IOException("HTTP " + statusCode + "：" + requestUrl)

/** 响应体超过上限，避免异常的大响应拖垮内存。 */
class ResponseTooLargeException(val limitBytes: Int) : IOException("响应体超过上限 " + limitBytes + " 字节")

/**
 * 基于 [HttpURLConnection] 的实现（无第三方依赖，Android 与 JVM 均可用）。
 *
 * [maxBytes] 默认 4 MiB：游戏索引只是文本，超出这个体积基本可以判定不是索引。
 */
class UrlConnectionTextFetcher(
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 10_000,
    private val maxBytes: Int = 4 * 1024 * 1024,
    private val userAgent: String = "GalgameStore-Android",
) : HttpTextFetcher {

    override suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", userAgent)
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw HttpStatusException(code, url)
            }
            val declaredLength = connection.contentLengthLong
            if (declaredLength > maxBytes) {
                throw ResponseTooLargeException(maxBytes)
            }
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) throw ResponseTooLargeException(maxBytes)
                    output.write(buffer, 0, read)
                }
                output.toString("UTF-8")
            }
        } finally {
            connection.disconnect()
        }
    }
}
