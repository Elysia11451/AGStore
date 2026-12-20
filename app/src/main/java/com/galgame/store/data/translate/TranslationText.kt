package com.galgame.store.data.translate

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.MessageDigest

/**
 * 简介机器翻译的纯逻辑层：语言判定、切分、翻译响应解析。
 *
 * 边界（R6.3 简介约束的延续）：
 * - 翻译只作用于**已经确认是作品简介的文本**（VNDB 简介 / 作品级简介），绝不翻译资源帖说明；
 * - 中文原文不翻译；机器翻译只做展示，永远标注「机器翻译（仅供参考）」，原文随时可看；
 * - 翻译失败就显示原文，绝不编造译文。
 *
 * 全部是纯函数，可在 JVM 单测里直接验证。
 */
object TranslationPolicy {

    /** 目标语言：简体中文。 */
    const val TARGET = "zh-Hans"

    /** 离线翻译引擎（ML Kit）支持的语言码白名单。 */
    val ML_KIT_LANGUAGES = setOf("zh", "ja", "en", "ko", "ru", "fr", "de", "es", "it", "pt")

    /**
     * 把 BCP-47 语言标记（zh-Hans / ja_JP 等）归一成离线翻译引擎的语言码（zh / ja）。
     *
     * ⚠ 所有进入 ML Kit 的语言码都必须先过这里：ML Kit 对模型语言码有严格格式校验，
     * 非法值（如 "zh-Hans"）会在它的内部主线程回调里抛
     * IllegalArgumentException: Model name expected to be matching [a-z]{2,3}_[a-z]{2,3}
     * ——这是 R6.4 首个 APK 真机闪退的根因。
     *
     * 返回 null 表示不支持，调用方应降级（显示原文/在线翻译），绝不硬传给 ML Kit。
     */
    fun mlKitLanguageOf(code: String?): String? {
        val primary = code?.trim()?.lowercase()?.replace('_', '-')?.substringBefore('-').orEmpty()
        return primary.takeIf { it in ML_KIT_LANGUAGES }
    }

    /**
     * 这段简介是否需要机器翻译。
     *
     * 判定规则（保守，宁可漏翻也不误翻中文）：
     * - 空文本 / 纯符号数字 → 不翻译；
     * - 汉字占字母类字符 ≥ 30% → 视为中文原文，不翻译；
     * - 其余情况（英文、日文等）→ 翻译。日文以假名识别：假名占比 ≥ 5% 判定日文；
     *   少量日文词混在中文里（假名占比 < 5%）仍按中文处理，不误翻。
     */
    fun needsTranslation(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        val letters = t.count { it.isLetter() }
        if (letters == 0) return false
        val han = t.count { isHan(it) }
        val kana = t.count { isKana(it) }
        val hanRatio = han.toDouble() / letters
        if (kana.toDouble() / letters >= 0.05) return true
        return hanRatio < 0.3
    }

    /** 稳定的译文缓存键：源文本 SHA-256。文本一变，键就变，不会命中旧译文。 */
    fun keyOf(source: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(source.trim().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * 简介文本的源语言判定（辅助 ML Kit 选择源语言模型）。
     *
     * 优先级：调用方传入的可信语言线索（Metadata Provider 的 synopsisLanguage / 作品 olang）
     * > 文本特征判定。返回 "zh" / "ja" / "en" / "other"：
     * - 有假名且占比高 → 日文；
     * - 汉字占比高 → 中文；
     * - 拉丁字母为主 → 英文（VNDB 简介主流语言）；
     * - 其他（西里尔/谚文等）→ other，由引擎降级处理。
     */
    fun detectSourceLanguage(text: String, hint: String? = null): String {
        val normalizedHint = hint?.trim()?.lowercase()?.replace('_', '-')?.substringBefore('-')
        when (normalizedHint) {
            "zh", "ja", "en" -> return normalizedHint
        }
        val t = text.trim()
        if (t.isEmpty()) return normalizedHint ?: "en"
        val letters = t.count { it.isLetter() }
        if (letters == 0) return "en"
        val kana = t.count { isKana(it) }
        val han = t.count { isHan(it) }
        val cyrillic = t.count { it in '\u0400'..'\u04ff' }
        val hangul = t.count { it in '\uac00'..'\ud7af' || it in '\u1100'..'\u11ff' }
        return when {
            kana.toDouble() / letters >= 0.05 -> "ja"
            hangul > 0 -> "other"
            cyrillic > letters / 4 -> "other"
            han.toDouble() / letters >= 0.3 -> "zh"
            else -> "en"
        }
    }

    /**
     * 把长文本切成若干小段分别翻译，再拼回去。
     *
     * 优先在段落/句子边界切分；单句超长时硬切。保证：
     * - 各段长度都不超过 [maxChars]；
     * - 各段拼接 == 原文（不丢字符）。
     */
    fun splitForTranslation(text: String, maxChars: Int = 800): List<String> {
        require(maxChars > 0) { "maxChars 必须为正数" }
        if (text.length <= maxChars) return listOf(text)
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        // 先按段落切；段落内再按句子边界切；仍然超长就硬切。
        for (paragraph in text.split(Regex("(?<=\n)"))) {
            if (paragraph.isEmpty()) continue
            if (current.length + paragraph.length <= maxChars) {
                current.append(paragraph)
                continue
            }
            if (current.isNotEmpty()) {
                chunks += current.toString()
                current.clear()
            }
            var rest = paragraph
            while (rest.length > maxChars) {
                val window = rest.substring(0, maxChars)
                val cut = window.lastIndexOfAny(charArrayOf('\n', '。', '！', '？', '.', '!', '?'))
                val take = if (cut >= maxChars / 2) cut + 1 else maxChars
                chunks += rest.substring(0, take)
                rest = rest.substring(take)
            }
            current.append(rest)
        }
        if (current.isNotEmpty()) chunks += current.toString()
        return if (chunks.isEmpty()) listOf(text) else chunks
    }

    private fun isHan(c: Char): Boolean =
        c in '\u4e00'..'\u9fff' || c in '\u3400'..'\u4dbf' || c in '\uf900'..'\ufaff'

    private fun isKana(c: Char): Boolean =
        c in '\u3040'..'\u309f' || c in '\u30a0'..'\u30ff'
}

/**
 * Google gtx 翻译端点响应解析。
 *
 * 形如 `[[["译文1","原文1",null,null,10],["译文2","原文2",...]],null,"en",...]`；
 * 把所有片段译文按顺序拼接。结构不符时抛 [TranslationException]，绝不瞎取字段。
 */
object GoogleGtxParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(response: String): String {
        val segments = try {
            val root = json.parseToJsonElement(response).jsonArray
            val first = root.firstOrNull() ?: throw TranslationException("翻译结果为空")
            first.jsonArray
        } catch (e: TranslationException) {
            throw e
        } catch (e: Exception) {
            throw TranslationException("翻译结果无法解析", e)
        }
        if (segments.isEmpty()) throw TranslationException("翻译结果为空")
        return segments.joinToString("") { segment ->
            val cols = segment.jsonArray
            cols.firstOrNull()?.jsonPrimitive?.contentOrNullSafe()
                ?: throw TranslationException("翻译结果片段为空")
        }
    }
}

private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
    runCatching { content }.getOrNull()

/**
 * Microsoft Edge 翻译端点（api-edge）响应解析。
 *
 * 形如 `[{"translations":[{"text":"译文","to":"zh-Hans"}]}]`；
 * 多个输入项的译文以空行拼接。结构不符时抛 [TranslationException]。
 */
object BingTranslateParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(response: String): String {
        val items = try {
            json.parseToJsonElement(response).jsonArray
        } catch (e: Exception) {
            throw TranslationException("翻译结果无法解析", e)
        }
        if (items.isEmpty()) throw TranslationException("翻译结果为空")
        return items.joinToString("\n\n") { item ->
            val translations = item.jsonObject["translations"]?.jsonArray
                ?: throw TranslationException("翻译结果缺少 translations 字段")
            translations.joinToString("\n") { t ->
                t.jsonObject["text"]?.jsonPrimitive?.contentOrNullSafe()
                    ?: throw TranslationException("翻译结果缺少译文文本")
            }
        }
    }
}
