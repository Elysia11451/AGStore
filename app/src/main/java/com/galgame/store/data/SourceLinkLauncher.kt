package com.galgame.store.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URI

/** 来源页打开结果；调用方据此给出 Snackbar，不静默失败。 */
sealed interface SourceLinkResult {
    data object Opened : SourceLinkResult

    data class Rejected(val message: String) : SourceLinkResult

    data class Failed(val message: String) : SourceLinkResult
}

/** 只接受带主机名的 HTTPS 链接；http / file / javascript 等一律拒绝。 */
object HttpsSourceLink {
    fun isOpenable(url: String): Boolean {
        if (!url.startsWith("https://", ignoreCase = true)) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    }
}

/**
 * 用系统浏览器打开来源页。不内置 WebView、不下载、不解析页面。
 *
 * 这里只做「把 HTTPS URL 交给系统」这一件事；来源内容是否正确由来源记录本身负责。
 */
class AndroidSourceLinkLauncher(
    private val context: Context,
) {
    fun open(url: String): SourceLinkResult {
        if (!HttpsSourceLink.isOpenable(url)) {
            return SourceLinkResult.Rejected("来源地址不是有效的 HTTPS 链接，已拒绝打开。")
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return try {
            context.startActivity(intent)
            SourceLinkResult.Opened
        } catch (e: ActivityNotFoundException) {
            SourceLinkResult.Failed("没有可用的浏览器应用，无法打开来源页。")
        } catch (e: SecurityException) {
            SourceLinkResult.Failed("系统拒绝了打开浏览器的请求。")
        } catch (e: Exception) {
            SourceLinkResult.Failed("无法打开来源页：" + (e.message ?: e.javaClass.simpleName))
        }
    }
}
