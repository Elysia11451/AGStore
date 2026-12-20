package com.galgame.store.data.vndb

/**
 * VNDB 的简介是纯文本 + 少量方括号标记（例如 [url=https://...]站名[/url]、[spoiler]…[/spoiler]）。
 * 详情页只做纯文本展示，所以这里统一清洗：
 *
 * - [url=X]文本[/url] 只保留「文本」；
 * - 其余 [xxx] / [/xxx] 标记去掉，保留标记内的文字；
 * - 常见 HTML 实体还原（&amp; &lt; &gt; &quot; &#39;）；
 * - 折叠连续空白、去首尾空白；
 * - 超长截断到 [limit] 个字符，避免把整页简介塞进详情页。
 *
 * 纯函数，不依赖 Android，可直接单测。
 */
object VndbText {

    private val URL_TAG = Regex("\\[url=[^\\]]*\\](.*?)\\[/url\\]", RegexOption.DOT_MATCHES_ALL)
    private val ANY_TAG = Regex("\\[/?[a-zA-Z][a-zA-Z0-9_]*[^\\]]*\\]")
    private val SPACES = Regex("\\s+")

    fun clean(raw: String?, limit: Int = 1200): String? {
        val input = raw?.trim().orEmpty()
        if (input.isEmpty()) return null
        var text = input
        text = URL_TAG.replace(text) { match -> match.groupValues[1] }
        text = ANY_TAG.replace(text, " ")
        text = text
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
        text = SPACES.replace(text, " ").trim()
        if (text.isEmpty()) return null
        return if (text.length <= limit) text else text.take(limit).trimEnd() + "…"
    }
}
