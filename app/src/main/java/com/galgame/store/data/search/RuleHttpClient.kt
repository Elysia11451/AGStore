package com.galgame.store.data.search

import com.galgame.store.data.ResponseTooLargeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

interface RuleHttpClient {
    suspend fun request(
        url: String,
        method: String = "GET",
        body: String? = null,
        timeoutMillis: Int = 12_000,
        contentType: String = "application/json; charset=utf-8",
    ): String
}

class UrlConnectionRuleHttpClient(
    private val userAgent: String = "AGStore-R6/0.6 (Android; +https://github.com/)",
) : RuleHttpClient {
    override suspend fun request(
        url: String,
        method: String,
        body: String?,
        timeoutMillis: Int,
        contentType: String,
    ): String = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://")) throw IOException("只允许 HTTPS 请求")
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMillis
            readTimeout = timeoutMillis
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json, text/html;q=0.9")
            setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            setRequestProperty("User-Agent", userAgent)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", contentType)
            }
        }
        try {
            if (body != null) {
                connection.outputStream.use { output ->
                    output.write(body.toByteArray(Charsets.UTF_8))
                }
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP " + code + "：" + url)
            }
            val maxBytes = 2 * 1024 * 1024
            val declared = connection.contentLengthLong
            if (declared > maxBytes) throw ResponseTooLargeException(maxBytes)
            connection.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) throw ResponseTooLargeException(maxBytes)
                    out.write(buffer, 0, read)
                }
                out.toString("UTF-8")
            }
        } finally {
            connection.disconnect()
        }
    }
}
