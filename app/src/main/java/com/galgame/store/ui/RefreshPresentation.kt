package com.galgame.store.ui

import com.galgame.store.data.IndexRefresh

/** 最近一次索引刷新在界面上的语义，刻意把「保护性拒绝」和「真正错误」分开。 */
enum class RefreshIssue {
    NONE,
    DEMO_REJECTED,
    ERROR,
    NOT_CONFIGURED,
}

/**
 * 一次刷新结果对应的页面文案与一次性 Snackbar 文案。
 *
 * 页面保留完整原因；Snackbar 只给简短结论，避免同一整段文字弹两次。
 */
data class RefreshPresentation(
    val issue: RefreshIssue,
    val pageMessage: String?,
    val noticeMessage: String?,
) {
    companion object {
        fun of(result: IndexRefresh, manual: Boolean): RefreshPresentation = when (result) {
            is IndexRefresh.NotConfigured -> RefreshPresentation(
                issue = RefreshIssue.NOT_CONFIGURED,
                pageMessage = result.message,
                noticeMessage = if (manual) "未配置远程索引，继续使用本地目录" else null,
            )

            is IndexRefresh.Success -> RefreshPresentation(
                issue = RefreshIssue.NONE,
                pageMessage = if (result.cached) null else "远程索引已更新，但本地缓存写入失败",
                noticeMessage = when {
                    !manual -> null
                    result.cached -> "索引已更新"
                    else -> "索引已更新，但缓存写入失败"
                },
            )

            is IndexRefresh.DemoRejected -> RefreshPresentation(
                issue = RefreshIssue.DEMO_REJECTED,
                pageMessage = "已保留内置真实目录：远程索引仍为旧版演示数据，尚未更新。",
                noticeMessage = if (manual) "远程索引仍是旧版演示数据，未替换内置目录" else null,
            )

            is IndexRefresh.Failure -> RefreshPresentation(
                issue = RefreshIssue.ERROR,
                pageMessage = "刷新失败：" + result.message,
                noticeMessage = if (manual) "刷新失败，已保留当前目录" else null,
            )
        }
    }
}
