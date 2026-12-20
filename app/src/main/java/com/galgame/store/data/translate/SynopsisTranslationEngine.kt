package com.galgame.store.data.translate

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 翻译失败；界面据此显示原文并提示，绝不编造译文。 */
class TranslationException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** 一次翻译的结果：译文 + 实际使用的引擎标识（写入缓存，供「机器翻译」标注追溯）。 */
data class TranslationResult(
    val text: String,
    val engine: String,
)

/**
 * 简介翻译引擎抽象（需求书第十四节）。
 *
 * 约束：
 * - 原文永不被覆盖：翻译结果单独保存，界面可随时切回原文；
 * - 翻译不阻塞详情页：调用方必须异步执行，失败只降级为「显示原文」；
 * - 引擎可以是离线模型（ML Kit 首选）或在线翻译（兜底），但都必须声明标识；
 * - 只翻译纯文本：格式标记、URL 由上层先剥离，不进入引擎。
 */
interface SynopsisTranslationEngine {
    /** 引擎标识，例如 "mlkit-zh" / "online-bing"。写入翻译缓存。 */
    val engineId: String

    /** 该引擎是否需要先下载语言模型（ML Kit 需要；在线引擎不需要）。 */
    val requiresModelDownload: Boolean

    /** 引擎当前是否可用（模型已下载 / 网络引擎恒 true，运行时失败再报错）。 */
    suspend fun isReady(): Boolean

    /** 成功返回译文；失败抛 [TranslationException]，由调用方降级显示原文。 */
    suspend fun translate(text: String, sourceLanguage: String? = null): TranslationResult
}

/** 翻译用的最小 HTTP 抽象：GET 拿响应体文本，POST 带自定义头。 */
interface TranslateHttp {
    suspend fun get(url: String): String
    suspend fun post(url: String, body: String, headers: Map<String, String>): String
}

/** 基于 HttpURLConnection 的实现，与项目现有 HTTP 层同样的边界（超时/大小上限/非 2xx 抛错）。 */
class UrlConnectionTranslateHttp(
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 15_000,
    private val maxBytes: Int = 512 * 1024,
    private val userAgent: String = "AGStore-Android/0.8 (synopsis translation)",
) : TranslateHttp {

    override suspend fun get(url: String): String = request(url, "GET", null, emptyMap())

    override suspend fun post(url: String, body: String, headers: Map<String, String>): String =
        request(url, "POST", body, headers)

    private suspend fun request(
        url: String,
        method: String,
        body: String?,
        headers: Map<String, String>,
    ): String = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw TranslationException("翻译端点必须使用 HTTPS。")
        }
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "*/*")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { out ->
                    out.write(body.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }
            val code = connection.responseCode
            if (code !in 200..299) throw TranslationException("翻译服务返回 HTTP $code。")
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) throw TranslationException("翻译响应超过上限。")
                    output.write(buffer, 0, read)
                }
                output.toString("UTF-8")
            }
        } finally {
            connection.disconnect()
        }
    }
}

/** 单个在线翻译后端：翻译一段纯文本（已切分的小段）。 */
interface OnlineTranslateBackend {
    val backendId: String
    suspend fun translateChunk(text: String, sourceLanguage: String?): String
}

/**
 * Microsoft Edge 翻译后端：先取匿名令牌，再 POST 翻译。
 *
 * 端点为 Edge 浏览器内置翻译服务使用的公开接口；无需注册密钥。
 * 失败一律抛 [TranslationException]，由链条继续尝试下一个后端。
 */
class BingEdgeBackend(private val http: TranslateHttp) : OnlineTranslateBackend {
    override val backendId: String = "online-bing"

    override suspend fun translateChunk(text: String, sourceLanguage: String?): String {
        val token = try {
            http.get(AUTH_URL).trim()
        } catch (e: TranslationException) {
            throw TranslationException("翻译服务（Bing）令牌获取失败。", e)
        }
        if (token.isEmpty()) throw TranslationException("翻译服务（Bing）令牌为空。")
        val body = JsonArray(
            listOf(JsonObject(mapOf("Text" to JsonPrimitive(text)))),
        ).toString()
        val response = try {
            http.post(TRANSLATE_URL, body, mapOf(
                "Authorization" to "Bearer $token",
                "Content-Type" to "application/json; charset=utf-8",
            ))
        } catch (e: TranslationException) {
            throw TranslationException("翻译服务（Bing）请求失败。", e)
        }
        return BingTranslateParser.parse(response)
    }

    private companion object {
        const val AUTH_URL = "https://edge.microsoft.com/translate/auth"
        const val TRANSLATE_URL =
            "https://api-edge.cognitive.microsofttranslator.com/translate?api-version=3.0&to=zh-Hans"
    }
}

/**
 * Google 免密翻译后端（gtx）：GET 请求，长文本按段落切分多次请求。
 *
 * 部分网络环境下可能不可达；失败由链条降级到其他后端，最终降级为显示原文。
 */
class GoogleGtxBackend(private val http: TranslateHttp) : OnlineTranslateBackend {
    override val backendId: String = "online-google"

    override suspend fun translateChunk(text: String, sourceLanguage: String?): String {
        val sl = sourceLanguage?.takeIf { it.isNotBlank() } ?: "auto"
        val url = BASE + "&sl=" + URLEncoder.encode(sl, "UTF-8") +
            "&q=" + URLEncoder.encode(text, "UTF-8")
        val response = try {
            http.get(url)
        } catch (e: TranslationException) {
            throw TranslationException("翻译服务（Google）请求失败。", e)
        }
        return GoogleGtxParser.parse(response)
    }

    private companion object {
        const val BASE = "https://translate.googleapis.com/translate_a/single?client=gtx&tl=zh-CN&dt=t"
    }
}

/**
 * 在线翻译引擎：多个后端按顺序兜底，长文本切分后逐段翻译。
 *
 * engineId 记录实际成功的后端；全部失败抛 [TranslationException]。
 */
class OnlineSynopsisTranslator(
    private val backends: List<OnlineTranslateBackend>,
) : SynopsisTranslationEngine {
    override val engineId: String = "online"
    override val requiresModelDownload: Boolean = false
    override suspend fun isReady(): Boolean = backends.isNotEmpty()

    override suspend fun translate(text: String, sourceLanguage: String?): TranslationResult {
        val chunks = TranslationPolicy.splitForTranslation(text)
        val parts = chunks.map { chunk -> translateChunk(chunk, sourceLanguage) }
        val engine = parts.firstOrNull()?.second ?: "online"
        return TranslationResult(parts.joinToString("") { it.first }, engine)
    }

    private suspend fun translateChunk(text: String, sourceLanguage: String?): Pair<String, String> {
        var last: TranslationException? = null
        for (backend in backends) {
            try {
                return backend.translateChunk(text, sourceLanguage) to backend.backendId
            } catch (e: TranslationException) {
                last = e
            }
        }
        throw last ?: TranslationException("没有可用的在线翻译后端。")
    }
}
