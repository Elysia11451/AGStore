package com.galgame.store.data.vndb

import com.galgame.store.data.HttpStatusException
import com.galgame.store.data.ResponseTooLargeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 最小的 JSON POST 抽象；与现有 HttpTextFetcher（GET）分开，互不影响。 */
interface HttpJsonPoster {
    suspend fun postJson(url: String, body: String): String
}

/** 端点不是 HTTPS：在建立连接前直接拒绝。 */
class InsecureJsonEndpointException(url: String) :
    IOException("JSON 端点必须使用 HTTPS：" + url)

/**
 * 基于 HttpURLConnection 的 POST 实现，无第三方依赖。
 *
 * 与 UrlConnectionTextFetcher 保持同样的边界：连接/读取超时、响应体上限、非 2xx 直接抛错。
 * 额外设置 Content-Type 与 Accept，避免服务端把请求当成表单。
 */
class UrlConnectionJsonPoster(
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 12_000,
    private val maxBytes: Int = 512 * 1024,
    private val userAgent: String = "AGStore-Android/0.3 (https://github.com/Elysia11451/ag-store-index-test)",
) : HttpJsonPoster {

    override suspend fun postJson(url: String, body: String): String = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw InsecureJsonEndpointException(url)
        }
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            doInput = true
            useCaches = false
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", userAgent)
        }
        try {
            connection.outputStream.use { out ->
                out.write(body.toByteArray(Charsets.UTF_8))
                out.flush()
            }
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
