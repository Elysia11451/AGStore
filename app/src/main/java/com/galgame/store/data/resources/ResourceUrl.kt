package com.galgame.store.data.resources

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

enum class UrlKind {
    INVALID,
    NON_HTTPS,
    CLOUD_SHARE,
    DIRECT_FILE,
    WEB_PAGE,
    UNKNOWN,
}

/**
 * URL 类型识别。
 *
 * 这里只做保守判断：
 * - 网盘域名/路径优先判为 cloud_share；
 * - 明确的文件扩展名、GitHub release 文件、raw 文件才判为 direct_file；
 * - 普通网页/未知地址不启动应用内下载。
 *
 * 真正的下载还会检查响应 Content-Type，避免扩展名是 .zip、服务端却返回 HTML 的伪装。
 */
object ResourceUrl {

    private val DIRECT_EXTENSIONS = setOf(
        "zip", "7z", "rar", "tar", "gz", "xz", "bz2", "lz4", "apk", "exe", "msi",
        "iso", "bin", "dmg", "pkg", "pdf", "txt", "md", "json", "csv", "xml",
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "svg", "mp3", "flac", "ogg",
        "opus", "wav", "m4a", "mp4", "mkv", "webm", "avi", "mov",
    )

    private val WEB_EXTENSIONS = setOf("html", "htm", "php", "asp", "aspx", "jsp", "shtml")

    private val CLOUD_HOSTS = setOf(
        "pan.baidu.com", "pan.quark.cn", "drive.uc.cn", "pan.xunlei.com",
        "115.com", "115cdn.com", "115rc.com", "www.123pan.com", "123pan.com",
        "www.123865.com", "www.123pan.cn", "share.123pan.cn",
        "aliyundrive.com", "www.aliyundrive.com", "alipan.com", "www.alipan.com",
        "cloud.189.cn", "caiyun.139.com", "yun.139.com", "www.guangyapan.com",
    )

    fun hostOf(url: String): String? = runCatching {
        URI(url).host?.lowercase()
    }.getOrNull()

    fun isHttps(url: String): Boolean = runCatching {
        URI(url).scheme.equals("https", ignoreCase = true)
    }.getOrDefault(false)

    fun isCloudShare(url: String): Boolean {
        if (!isHttps(url)) return false
        val host = hostOf(url) ?: return false
        if (host in CLOUD_HOSTS) return true
        if (host.startsWith("share.") && host.endsWith(".123pan.cn")) return true
        if (host.contains("lanzou")) return true
        return false
    }

    fun classify(url: String): UrlKind {
        val uri = runCatching { URI(url) }.getOrNull() ?: return UrlKind.INVALID
        if (!uri.scheme.equals("https", ignoreCase = true)) return UrlKind.NON_HTTPS
        if (isCloudShare(url)) return UrlKind.CLOUD_SHARE

        val host = uri.host?.lowercase()
        val path = uri.path.orEmpty()
        val lowerPath = path.lowercase()
        val extension = lowerPath.substringAfterLast('.', "").substringBefore('/')

        if (host == "raw.githubusercontent.com" && path.length > 1) return UrlKind.DIRECT_FILE
        if (lowerPath.contains("/releases/download/")) return UrlKind.DIRECT_FILE
        if (extension in DIRECT_EXTENSIONS) return UrlKind.DIRECT_FILE
        if (extension in WEB_EXTENSIONS) return UrlKind.WEB_PAGE
        if (path.isBlank() || path == "/") return UrlKind.WEB_PAGE
        return UrlKind.UNKNOWN
    }

    fun isDirectFile(url: String): Boolean = classify(url) == UrlKind.DIRECT_FILE

    /**
     * 从 URL / 可选来源文件名生成安全的单层文件名。
     *
     * 不允许路径分隔符、控制字符、点目录、前导点；不会把 URL 查询串当文件名。
     */
    fun safeFileName(url: String, preferredName: String? = null): String {
        val fromPreferred = preferredName?.takeIf { it.isNotBlank() }?.let(::cleanSegment)
        val fromUrl = runCatching {
            URI(url).path.orEmpty().substringAfterLast('/').let(::cleanSegment)
        }.getOrNull()

        var name = fromPreferred?.takeIf { it.isNotBlank() }
            ?: fromUrl?.takeIf { it.isNotBlank() }
            ?: "download.bin"

        if (name == "." || name == "..") name = "download.bin"
        name = name.trim().trimStart('.').trim()
        if (name.isBlank()) name = "download.bin"

        if (name.length > 120) {
            val dot = name.lastIndexOf('.')
            name = if (dot in 1..(name.length - 2)) {
                name.take(100) + name.substring(dot).take(20)
            } else {
                name.take(120)
            }
        }
        return name.ifBlank { "download.bin" }
    }

    private fun cleanSegment(raw: String): String {
        val decoded = runCatching {
            URLDecoder.decode(raw, StandardCharsets.UTF_8.name())
        }.getOrDefault(raw)
        val cleaned = buildString {
            decoded.forEach { c ->
                when {
                    c.isLetterOrDigit() -> append(c)
                    c == '.' || c == '-' || c == '_' || c == ' ' -> append(c)
                    else -> append('_')
                }
            }
        }
        return cleaned
            .replace(Regex("\\s+"), " ")
            .replace(Regex("_+"), "_")
            .trim()
            .trim('.')
    }
}
