package com.galgame.store.data.cloud

/**
 * 云析（YunX）的公开 Android 契约，2026-10-30 依据其源码复核（tag v1.3.0 = df4060f，master 对照）：
 *
 * - 包名 `com.yunx.app`；
 * - 深链：`yunx://resolve?url=<编码后的分享链接>&pwd=<可选提取码>`（master 的
 *   `com.yunx.app.link.YunxLink` 接收；1.3.0 的安装包里没有这个组件，见 YunXHandoff）；
 * - 网盘域名：master 为 pan.quark.cn/s/ 等注册了 ACTION_VIEW + BROWSABLE 过滤，
 *   链接里的 `?pwd=` 会被云析解析链路识别；
 * - 文本分享：master 的 ShareLink 收 ACTION_SEND text/plain。
 *
 * 本文件只做「把字符串按规则拼对」的纯逻辑，不碰 Context，因此可以在 JVM 单测里穷举特殊字符。
 * 编码采用 RFC 3986 的查询值规则（空格 = %20，不用表单编码的 +），与 Android
 * `Uri.Builder.appendQueryParameter` 的结果一致，但不需要 Robolectric 也能测。
 */
object YunXLinks {

    const val PACKAGE_NAME = "com.yunx.app"
    const val INSTALL_URL = "https://github.com/CYQawa/YunX/releases"

    const val SCHEME = "yunx"
    const val AUTHORITY = "resolve"
    const val PARAM_URL = "url"
    const val PARAM_PWD = "pwd"

    /** `yunx://resolve?url=...&pwd=...`；没有提取码时只带 url。 */
    fun resolveUri(shareUrl: String, password: String? = null): String {
        val sb = StringBuilder()
            .append(SCHEME).append("://").append(AUTHORITY).append('?')
            .append(PARAM_URL).append('=').append(encode(shareUrl))
        if (!password.isNullOrBlank()) {
            sb.append('&').append(PARAM_PWD).append('=').append(encode(password))
        }
        return sb.toString()
    }

    /**
     * 原始分享链接 + 提取码（不套 yunx://）。
     * 用于「按网盘域名直接交给云析」与「系统选择界面」两条路径：云析的解析链路会从
     * `?pwd=` 里取提取码；链接本身已经带了 pwd 时不重复追加。
     */
    fun sharePageUri(shareUrl: String, password: String? = null): String {
        if (password.isNullOrBlank() || shareUrl.contains(PARAM_PWD + "=", ignoreCase = true)) {
            return shareUrl
        }
        val separator = if (shareUrl.contains('?')) '&' else '?'
        return shareUrl + separator + PARAM_PWD + "=" + encode(password)
    }

    /** 人工兜底用的纯文本（复制/分享），不是默认交接方式。 */
    fun shareText(shareUrl: String, password: String? = null): String =
        if (password.isNullOrBlank()) shareUrl
        else shareUrl + " 提取码: " + password

    private const val UNRESERVED =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.~"

    /** RFC 3986 查询值百分号编码（UTF-8 字节，空格 %20，大写十六进制）。 */
    fun encode(value: String): String {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c < 0x80 && UNRESERVED.indexOf(c.toChar()) >= 0) {
                sb.append(c.toChar())
            } else {
                sb.append('%')
                sb.append(HEX[(c shr 4) and 0x0F])
                sb.append(HEX[c and 0x0F])
            }
        }
        return sb.toString()
    }

    private const val HEX = "0123456789ABCDEF"
}
