package com.galgame.store.data.cloud

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import com.galgame.store.data.resources.ResourceUrl

/** 云析没接上时的两种原因，界面提示不同。 */
enum class YunXMissingReason {
    /** 设备上没有 com.yunx.app。 */
    NOT_INSTALLED,

    /** 装了，但这个版本没有注册任何对外接收入口（1.3.0 的实际情况）。 */
    NO_EXTERNAL_ENTRY,
}

sealed interface CloudActionResult {
    /** 已经把 Intent 直接发给了云析的某个组件（不包含「云析是否解析成功」）。 */
    data class Launched(val message: String) : CloudActionResult

    /** 已打开系统「选择应用」界面，用户还没选（也不能确认他选了什么）。 */
    data class ChooserOpened(val message: String) : CloudActionResult

    data class MissingYunX(
        val installUrl: String,
        val installed: Boolean,
        val reason: YunXMissingReason,
    ) : CloudActionResult

    data class Failed(val message: String) : CloudActionResult
}

/**
 * 网盘外部衔接：三级递进，全部基于 Android 的标准 Intent 机制，不内嵌任何云析代码。
 *
 * 1. 直接拉起（优先）：`ACTION_VIEW + yunx://resolve?url=&pwd=`，`setPackage("com.yunx.app")`
 *    定向到云析；若云析只注册了网盘域名过滤，则改用「原始分享链接（带 ?pwd=）」+ setPackage
 *    直接进去，同样不需要用户再选一次。
 * 2. 系统选择界面：上面两种都不成立或抛异常时，才把原始分享链接交给
 *    `Intent.createChooser`，由用户在系统列表里选云析。仅当云析确实注册了该链接的
 *    处理能力时才会这么做——否则列表里只会出现浏览器，那是误导。
 * 3. 都不行：如实返回 [YunXMissingReason]，界面给出安装/更新入口与「复制链接」人工兜底。
 *
 * 状态区分是刻意做细的：装没装、有没有入口、Intent 是否发出、云析是否真的接住，是四件事，
 * 本类只对前三件负责，绝不以「startActivity 没抛异常」冒充「云析解析成功」。
 *
 * 版本事实（2026-10-30 对 YunX 客户端的核验）：
 * 云析 release v1.3.0（tag df4060f）的 AndroidManifest 在 #183 合并里丢掉了全部 29 个
 * activity-alias（15 个 VIEW 过滤），master 于 10-22 的 3e51a4d1 才恢复。所以本机装的
 * 1.3.0 在 PackageManager 里没有任何 yunx:// 或网盘域名入口——这不是 AG Store 的 Manifest 问题。
 */
class AndroidCloudShareLauncher(context: Context) {

    private val appContext = context.applicationContext

    /** 探测云析当前版本实际注册了哪些接收入口。 */
    fun capability(): YunXCapability {
        val packageManager = appContext.packageManager
        val installed = runCatching {
            packageManager.getPackageInfo(YunXLinks.PACKAGE_NAME, 0)
            true
        }.getOrDefault(false)
        if (!installed) return YunXCapability.NOT_INSTALLED

        val entries = buildSet {
            if (queryEntries(packageManager, deepLinkIntent(), PackageManager.MATCH_DEFAULT_ONLY)) {
                add(YunXEntry.DEEP_LINK)
            }
            if (queryEntries(packageManager, httpsViewIntent(PROBE_SHARE_URL), PackageManager.MATCH_DEFAULT_ONLY)) {
                add(YunXEntry.HTTPS_VIEW)
            }
            // ACTION_SEND 的过滤器一般不写 CATEGORY_DEFAULT，因此不能用 MATCH_DEFAULT_ONLY 探测，
            // 否则会漏掉真实存在的文本分享入口。
            if (queryEntries(packageManager, textShareIntent("probe"), 0)) {
                add(YunXEntry.TEXT_SHARE)
            }
        }
        return YunXCapability(installed = true, entries = entries)
    }

    /** 兼容旧调用：只有真正能直接深链拉起时才为 true。 */
    fun canOpenYunX(): Boolean = capability().hasDeepLink

    fun isYunXInstalled(): Boolean = capability().installed

    /** 普通网页入口：只打开页面，不冒充云析。 */
    fun open(url: String): CloudActionResult {
        if (!ResourceUrl.isHttps(url)) {
            return CloudActionResult.Failed("网盘地址不是 HTTPS，无法打开。")
        }
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            appContext.startActivity(view)
            CloudActionResult.Launched("已打开网盘页面；网盘内文件由外部应用处理。")
        } catch (e: ActivityNotFoundException) {
            CloudActionResult.Failed("没有可以打开该网盘页面的应用。")
        } catch (e: Exception) {
            CloudActionResult.Failed("打开网盘页面失败：" + (e.message ?: "系统拒绝"))
        }
    }

    /**
     * 把网盘分享链接（可带提取码）交给云析。只有真正的网盘分享链接才允许走这里；
     * 资源站帖子页、普通网页和 APK 直链都不会被送进云析。
     */
    fun openWithYunX(url: String, password: String? = null): CloudActionResult {
        if (!ResourceUrl.isCloudShare(url)) {
            return CloudActionResult.Failed("这不是已识别的网盘分享地址；不会把普通网页或 APK 直链交给云析。")
        }

        val capability = capability()
        if (!capability.installed) {
            return CloudActionResult.MissingYunX(
                installUrl = YunXLinks.INSTALL_URL,
                installed = false,
                reason = YunXMissingReason.NOT_INSTALLED,
            )
        }

        val plan = YunXHandoffPolicy.plan(capability)
        if (plan.isEmpty()) {
            return CloudActionResult.MissingYunX(
                installUrl = YunXLinks.INSTALL_URL,
                installed = true,
                reason = YunXMissingReason.NO_EXTERNAL_ENTRY,
            )
        }

        var lastFailure: String? = null
        for (step in plan) {
            val intent = intentFor(step, url, password)
            // 直接拉起的每一步都先确认系统真的能解析到云析的组件，避免把
            // ActivityNotFoundException 当成「已启动」。
            if (YunXHandoffPolicy.isDirect(step) && resolve(intent) == null) continue
            try {
                appContext.startActivity(intent)
                return launchedResult(step, password)
            } catch (e: ActivityNotFoundException) {
                lastFailure = "系统没有找到能接收该链接的云析组件"
                Log.w(TAG, "云析交接失败(step=$step)：${e.message}")
            } catch (e: SecurityException) {
                lastFailure = "系统拒绝把链接交给云析（${e.message ?: "SecurityException"}）"
                Log.w(TAG, "云析交接被拒(step=$step)", e)
            } catch (e: Exception) {
                lastFailure = e.message ?: e.javaClass.simpleName
                Log.w(TAG, "云析交接异常(step=$step)", e)
            }
        }

        return CloudActionResult.Failed(
            "无法把链接交给云析" + (lastFailure?.let { "：$it" } ?: "。"),
        )
    }

    fun copy(text: String): CloudActionResult {
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return CloudActionResult.Failed("系统剪贴板不可用。")
        return try {
            clipboard.setPrimaryClip(ClipData.newPlainText("资源链接", text))
            CloudActionResult.Launched("链接已复制到剪贴板。")
        } catch (e: Exception) {
            CloudActionResult.Failed("复制失败：" + (e.message ?: "系统拒绝"))
        }
    }

    private fun launchedResult(step: YunXStep, password: String?): CloudActionResult {
        val withCode = !password.isNullOrBlank()
        return when (step) {
            YunXStep.DEEP_LINK_DIRECT -> CloudActionResult.Launched(
                if (withCode) "已直接打开云析，并同时交接分享链接与提取码；解析结果以云析页面为准。"
                else "已直接打开云析，并交接分享链接；解析结果以云析页面为准。",
            )

            YunXStep.HTTPS_DIRECT -> CloudActionResult.Launched(
                if (withCode) "已通过网盘域名直接打开云析，并带上提取码；解析结果以云析页面为准。"
                else "已通过网盘域名直接打开云析；解析结果以云析页面为准。",
            )

            YunXStep.HTTPS_CHOOSER -> CloudActionResult.ChooserOpened(
                "已打开系统「选择应用」界面，请选择云析。若在列表里取消，不会发生任何交接。",
            )

            YunXStep.TEXT_CHOOSER -> CloudActionResult.ChooserOpened(
                "已打开系统分享面板，请选择云析。取消选择不会发生任何交接。",
            )
        }
    }

    private fun intentFor(step: YunXStep, url: String, password: String?): Intent {
        val direct = YunXHandoffPolicy.isDirect(step)
        return when (step) {
            YunXStep.DEEP_LINK_DIRECT -> Intent(
                Intent.ACTION_VIEW,
                Uri.parse(YunXLinks.resolveUri(url, password)),
            )

            YunXStep.HTTPS_DIRECT, YunXStep.HTTPS_CHOOSER -> Intent(
                Intent.ACTION_VIEW,
                Uri.parse(YunXLinks.sharePageUri(url, password)),
            )

            YunXStep.TEXT_CHOOSER -> textShareIntent(YunXLinks.shareText(url, password))
        }.let { intent ->
            if (direct) intent.setPackage(YunXLinks.PACKAGE_NAME) else intent
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (step == YunXStep.HTTPS_CHOOSER) {
                Intent.createChooser(intent, "选择应用打开分享链接").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else if (step == YunXStep.TEXT_CHOOSER) {
                Intent.createChooser(intent, "选择应用解析分享链接").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                intent
            }
        }
    }

    private fun deepLinkIntent(): Intent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse(YunXLinks.resolveUri(PROBE_SHARE_URL)),
    )

    private fun httpsViewIntent(url: String): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))

    private fun textShareIntent(text: String): Intent =
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)

    private fun queryEntries(
        packageManager: PackageManager,
        intent: Intent,
        flags: Int,
    ): Boolean = runCatching {
        packageManager
            .queryIntentActivities(intent.setPackage(YunXLinks.PACKAGE_NAME), flags)
            .isNotEmpty()
    }.getOrDefault(false)

    private fun resolve(intent: Intent): android.content.pm.ResolveInfo? = runCatching {
        appContext.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
    }.getOrNull()

    private companion object {
        const val TAG = "AGStore-YunX"

        /** 探测用链接：只用来问系统「有没有组件能接」，不会被打开。 */
        const val PROBE_SHARE_URL = "https://pan.quark.cn/s/000000"
    }
}
