package com.galgame.store.data.cloud

/** 云析能接收外部链接的方式（按优先级从高到低）。 */
enum class YunXEntry {
    /** 自有协议深链 yunx://resolve —— 能同时带分享链接与提取码，最精确。 */
    DEEP_LINK,

    /** 网盘域名（ACTION_VIEW + BROWSABLE）—— 链接里的 ?pwd= 会被云析识别。 */
    HTTPS_VIEW,

    /** ACTION_SEND text/plain —— 只能传一段文本，能力最弱。 */
    TEXT_SHARE,
}

/**
 * 从 PackageManager 探测到的云析能力。纯数据，构造出来之后与 Android 无关，方便单测。
 *
 * `installed=false` 与 `installed=true 但 entries 为空` 是两件事：
 * 前者是没装，后者是装了但这个版本没有注册任何对外接收入口（1.3.0 就是这样），
 * 两者给用户的提示必须不同。
 */
data class YunXCapability(
    val installed: Boolean,
    val entries: Set<YunXEntry> = emptySet(),
) {
    val hasDeepLink: Boolean get() = YunXEntry.DEEP_LINK in entries
    val hasHttpsView: Boolean get() = YunXEntry.HTTPS_VIEW in entries
    val hasTextShare: Boolean get() = YunXEntry.TEXT_SHARE in entries
    val hasAnyEntry: Boolean get() = entries.isNotEmpty()

    companion object {
        val NOT_INSTALLED = YunXCapability(installed = false)

        fun installed(vararg entries: YunXEntry) = YunXCapability(true, entries.toSet())
    }
}

/** 实际要执行的交接步骤。 */
enum class YunXStep {
    /** 阶段二主路径：ACTION_VIEW + yunx://resolve，setPackage(云析)。 */
    DEEP_LINK_DIRECT,

    /** 阶段二补充：ACTION_VIEW + 原始网盘链接，setPackage(云析)，靠它自己的域名过滤直接进来。 */
    HTTPS_DIRECT,

    /** 阶段三：ACTION_VIEW + 原始网盘链接，交给系统「选择应用打开」界面。 */
    HTTPS_CHOOSER,

    /** 阶段三备选：ACTION_SEND text/plain 的系统 Sharesheet。 */
    TEXT_CHOOSER,
}

/**
 * 交接策略（纯函数）：
 * 先直接拉起（深链 → 网盘域名），都失败/不存在才退到系统选择界面；
 * 云析完全没注册接收入口时，不伪造选择列表，返回空计划由调用方如实提示。
 */
object YunXHandoffPolicy {

    fun plan(capability: YunXCapability): List<YunXStep> {
        if (!capability.installed) return emptyList()
        if (!capability.hasAnyEntry) return emptyList()
        val steps = mutableListOf<YunXStep>()
        if (capability.hasDeepLink) steps += YunXStep.DEEP_LINK_DIRECT
        if (capability.hasHttpsView) {
            steps += YunXStep.HTTPS_DIRECT
            steps += YunXStep.HTTPS_CHOOSER
        }
        if (capability.hasTextShare) steps += YunXStep.TEXT_CHOOSER
        return steps
    }

    /** 这一步是否属于「直接拉起云析」（不需要用户在系统界面里再选一次）。 */
    fun isDirect(step: YunXStep): Boolean =
        step == YunXStep.DEEP_LINK_DIRECT || step == YunXStep.HTTPS_DIRECT

    /** 无法交接时给用户的原因（配合 [YunXCapability] 使用）。 */
    fun describe(capability: YunXCapability): String = when {
        !capability.installed -> "未检测到云析。"
        !capability.hasAnyEntry ->
            "已检测到云析，但这个版本没有注册任何对外接收入口（深链 / 网盘域名 / 文本分享都没有）。"
        else -> "云析注册了接收入口，但系统没有把链接交过去。"
    }
}
