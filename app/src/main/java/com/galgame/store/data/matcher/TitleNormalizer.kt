package com.galgame.store.data.matcher

import java.text.Normalizer
import java.util.Locale

/**
 * 作品标题标准化。只做「同一个名字的不同写法」归一，不做「不同名字的强行相似化」。
 *
 * 明确保留：数字、罗马数字、续作/重制/合集标记、副标题、版本词。
 * 例如 II、2、III、After Story、Remake、Complete Edition 都会成为匹配键的一部分，
 * 不会为了抬高匹配率把它们删掉。
 *
 * 规范化结果与原始标题同时存在：调用方永远保留原始字符串用于展示和证据记录。
 */
object TitleNormalizer {

    private val combiningMarks = Regex("\\p{M}+")
    private val whitespace = Regex("\\s+")
    private val cjkOrKana = Regex("[\\u3040-\\u30ff\\u3400-\\u9fff\\uf900-\\ufaff]")
    private val dashAndPunctuation = Regex("[\\u2010-\\u2015\\u2212\\uff0d]")
    private val bracketOrQuote = Regex("[\\u300c\\u300d\\u300e\\u300f\\u3010\\u3011\\u3014\\u3015\\uff08\\uff09()\\[\\]\\uff3b\\uff3d\\u007b\\u007d\\u3008\\u3009\\u300a\\u300b<>\\u2018\\u2019\\u201c\\u201d\"'`]")
    private val separator = Regex("[,，、。.．:：;；!！?？/／\\\\|｜~～_]+")
    private val middleDot = Regex("[\\u00b7\\u2022\\u30fb]")

    private val romanEdition = Regex("\\b(ii|iii|iv|vi|vii|viii|ix|x)\\b")
    private val numericEdition = Regex("\\b(2|3|4|5|6|7|8|9|1[0-9]|[2-9][0-9])\\b")
    private val chineseEdition = Regex("第[0-9一二三四五六七八九十百]+[部章话話季集]")
    private val specialEdition = Regex(
        "\\b(after story|afterstory|remake|remaster|remastered|collection|complete|plus|" +
            "fandisc|fan disc|sequel|prequel|side story|spin off|spinoff|extra|edition|hd|dx|ex|" +
            "zero|2nd|3rd|4th|season|episode|vol|volume|part|chapter|final)\\b",
    )
    private val cjkEdition = Regex("新章|续作|續作|续篇|續篇|重制|重製|合集|合辑|合輯|完整版|后篇|後篇|前篇|番外|外传|外傳|剧场版|劇場版|续|續")

    /**
     * 标准化名称，保留词序和分隔空格。
     *
     * - Unicode NFKC：全角/半角、兼容字符统一；
     * - 大小写统一；
     * - 常见标点归一为空格；
     * - 连续空白压缩；
     * - 日文/中文/英文一视同仁，不转写、不翻译。
     */
    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        var text = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        text = text.lowercase(Locale.ROOT)
        text = foldLatinDiacritics(text)
        text = text.replace('\u00a0', ' ').replace('\u3000', ' ')
        text = dashAndPunctuation.replace(text, "-")
        text = middleDot.replace(text, " ")
        text = bracketOrQuote.replace(text, " ")
        text = separator.replace(text, " ")
        text = text.replace('＆', ' ').replace('&', ' ')
        text = text.replace('＋', ' ').replace('+', ' ')
        text = text.replace('#', ' ')
        text = whitespace.replace(text, " ").trim()
        return text
    }

    /**
     * 精确比较键：去掉空格与标点，只保留字母、数字和文字。
     *
     * 这样 `ＳＴＥＩＮＳ；ＧＡＴＥ` 与 `Steins;Gate` 能得到同一个键；
     * 但 `Steins;Gate 0` 仍然多一个 `0`，不会与 `Steins;Gate` 相等。
     */
    fun matchKey(raw: String): String =
        normalize(raw).filter { it.isLetterOrDigit() }

    fun isBlankKey(raw: String): Boolean = matchKey(raw).isBlank()

    /** 英文标题缩写；只在拉丁词之间生成，不把中文/日文强行缩写。 */
    fun acronym(raw: String): String {
        val words = normalize(raw)
            .split(' ', '-')
            .map { it.filter { ch -> ch.isLetterOrDigit() } }
            .filter { it.isNotEmpty() }
        if (words.size < 2) return ""
        if (words.any { word -> word.any { it.code in 0x3040..0x30ff || it.code in 0x3400..0x9fff } }) {
            return ""
        }
        return words.joinToString("") { it.first().toString() }
    }

    /**
     * 名称相似度，0..1。
     *
     * 使用精确键、包含关系、编辑距离和词元覆盖的组合，不做语言翻译。
     * 结果只用于候选排序，不会单独把两个名称判成同一部作品。
     */
    fun similarity(left: String, right: String): Double {
        val a = matchKey(left)
        val b = matchKey(right)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0

        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        val containment = if (shorter.length >= 4 && longer.contains(shorter)) {
            0.65 + 0.25 * (shorter.length.toDouble() / longer.length)
        } else {
            0.0
        }

        val distance = levenshtein(a, b)
        val editRatio = 1.0 - distance.toDouble() / maxOf(a.length, b.length)

        val acronymScore = when {
            acronym(left).isNotEmpty() && acronym(left) == b -> 0.90
            acronym(right).isNotEmpty() && acronym(right) == a -> 0.90
            else -> 0.0
        }

        val tokenScore = tokenSimilarity(left, right)
        return maxOf(containment, editRatio, acronymScore, tokenScore).coerceIn(0.0, 1.0)
    }

    /**
     * 续作、重制、合集、版本标记集合。
     *
     * 只提取「有辨识意义」的标记；集合不等时匹配器会把它当成身份冲突，
     * 即使标题整体相似度很高也不自动确认。
     */
    fun editionMarkers(raw: String): Set<String> {
        val text = normalize(raw)
        if (text.isBlank()) return emptySet()
        val markers = linkedSetOf<String>()
        romanEdition.findAll(text).forEach { markers += it.groupValues[1] }
        numericEdition.findAll(text).forEach { markers += it.groupValues[1] }
        chineseEdition.findAll(text).forEach { markers += it.value }
        specialEdition.findAll(text).forEach { markers += it.groupValues[1].replace(' ', '_') }
        cjkEdition.findAll(text).forEach { markers += it.value }
        return markers
    }

    fun hasEditionMarker(raw: String): Boolean = editionMarkers(raw).isNotEmpty()

    private fun tokenSimilarity(left: String, right: String): Double {
        val a = normalize(left).split(' ').filter { it.length >= 2 }.toSet()
        val b = normalize(right).split(' ').filter { it.length >= 2 }.toSet()
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = a.intersect(b).size
        if (intersection == 0) return 0.0
        val smaller = minOf(a.size, b.size)
        return 0.72 + 0.18 * (intersection.toDouble() / smaller)
    }

    private fun foldLatinDiacritics(text: String): String {
        if (cjkOrKana.containsMatchIn(text)) return text
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        return combiningMarks.replace(decomposed, "")
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + cost,
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }
}
