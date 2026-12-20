package com.galgame.store.data.search

/**
 * 受限 HTML 树解析器：只做标签/属性/文本读取，不执行 JavaScript，不加载外部资源。
 * 适合服务器渲染的结果列表；遇到复杂脚本页面应由规则显式拒绝，而不是猜测。
 */
object MiniHtml {
    class Node(
        val tag: String,
        val attrs: Map<String, String>,
        val parent: Node?,
    ) {
        val children = mutableListOf<Node>()
        val textParts = mutableListOf<String>()

        fun attr(name: String): String? = attrs[name.lowercase()]

        fun text(): String = buildString {
            append(textParts.joinToString(" "))
            children.forEach { child ->
                val value = child.text()
                if (value.isNotBlank()) {
                    if (isNotEmpty()) append(' ')
                    append(value)
                }
            }
        }.let { HtmlText.decode(it).replace(Regex("\\s+"), " ").trim() }

        fun descendants(): Sequence<Node> = sequence {
            children.forEach { child ->
                yield(child)
                yieldAll(child.descendants())
            }
        }
    }

    private val token = Regex(
        "<!--.*?-->|<![^>]*>|<([a-zA-Z][a-zA-Z0-9:_-]*)([^>]*)>|</([a-zA-Z][a-zA-Z0-9:_-]*)>",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )
    private val attrPattern = Regex(
        "([a-zA-Z_:][a-zA-Z0-9_:.\\-]*)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+)))?",
    )
    private val voidTags = setOf(
        "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta",
        "param", "source", "track", "wbr",
    )

    fun parse(html: String): Node {
        val root = Node("root", emptyMap(), null)
        val stack = ArrayDeque<Node>()
        stack.addLast(root)
        var cursor = 0
        for (match in token.findAll(html)) {
            if (match.range.first > cursor) {
                stack.last().textParts += html.substring(cursor, match.range.first)
            }
            cursor = match.range.last + 1
            val startTag = match.groupValues[1]
            val endTag = match.groupValues[3]
            if (startTag.isNotEmpty()) {
                val rawAttrs = match.groupValues[2]
                val attrs = parseAttrs(rawAttrs)
                val node = Node(startTag.lowercase(), attrs, stack.last())
                stack.last().children += node
                val selfClosing = rawAttrs.trimEnd().endsWith("/") || startTag.lowercase() in voidTags
                if (!selfClosing) stack.addLast(node)
            } else if (endTag.isNotEmpty()) {
                val name = endTag.lowercase()
                while (stack.size > 1 && stack.last().tag != name) stack.removeLast()
                if (stack.size > 1 && stack.last().tag == name) stack.removeLast()
            }
        }
        if (cursor < html.length) stack.last().textParts += html.substring(cursor)
        return root
    }

    private fun parseAttrs(raw: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for (match in attrPattern.findAll(raw.removeSuffix("/"))) {
            val name = match.groupValues[1].lowercase()
            val value = match.groupValues[2].ifEmpty {
                match.groupValues[3].ifEmpty { match.groupValues[4] }
            }
            result[name] = HtmlText.decode(value)
        }
        return result
    }

    fun select(root: Node, selector: String): List<Node> {
        val value = selector.trim()
        if (value.isEmpty()) return emptyList()
        val attrSep = value.lastIndexOf('@')
        val base = if (attrSep >= 0) value.substring(0, attrSep) else value
        val attrName = if (attrSep >= 0) value.substring(attrSep + 1) else null
        val parts = base.removePrefix(".").split('.').filter { it.isNotEmpty() }
        val tag = if (base.startsWith(".")) "*" else (parts.firstOrNull() ?: "*")
        val classes = if (base.startsWith(".")) parts else parts.drop(1)
        val candidates = if (base.isBlank()) listOf(root) else root.descendants().toList()
        return candidates.filter { node ->
            val matchesTag = tag == "*" || node.tag == tag.lowercase()
            val classValue = node.attr("class").orEmpty()
            val matchesClass = classes.all { className ->
                classValue.split(Regex("\\s+")).any { it == className }
            }
            val matchesAttr = attrName == null || node.attr(attrName) != null
            matchesTag && matchesClass && matchesAttr
        }
    }

    fun selectFirst(root: Node, selector: String): Node? = select(root, selector).firstOrNull()
}

object HtmlText {
    fun decode(raw: String): String {
        if ('&' !in raw) return raw
        var text = raw
        val named = mapOf(
            "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
            "nbsp" to " ", "hellip" to "…", "mdash" to "—", "ndash" to "–",
            "lsquo" to "'", "rsquo" to "'", "ldquo" to "\"", "rdquo" to "\"",
        )
        named.forEach { (key, value) -> text = text.replace("&$key;", value) }
        text = Regex("&#(\\d{1,7});").replace(text) { match ->
            match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: match.value
        }
        text = Regex("&#x([0-9a-fA-F]{1,6});").replace(text) { match ->
            match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value
        }
        return text
    }
}
