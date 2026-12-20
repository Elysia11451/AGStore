package com.galgame.store.ui

import com.galgame.store.data.IndexRefresh
import com.galgame.store.data.testGame
import com.galgame.store.data.testIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 刷新结果到界面文案的映射：保护性拒绝、网络失败、成功必须分开。
 *
 * 页面保留完整原因；Snackbar 只给短结论，避免同一整段文字重复出现。
 */
class RefreshPresentationTest {

    private val demoRejected = IndexRefresh.DemoRejected(
        "远程索引仍标注为演示数据，已忽略，继续使用内置真实目录。",
    )

    @Test
    fun demoRejectionIsProtectionNotNetworkFailure() {
        val ui = RefreshPresentation.of(demoRejected, manual = true)

        assertEquals(RefreshIssue.DEMO_REJECTED, ui.issue)
        assertTrue(ui.pageMessage!!.contains("已保留内置真实目录"))
        assertTrue(ui.pageMessage!!.contains("演示数据"))
        assertFalse("保护性拒绝不能写成刷新失败", ui.pageMessage!!.contains("刷新失败"))
        assertFalse("保护性拒绝不能冒充网络错误", ui.pageMessage!!.contains("超时"))
    }

    @Test
    fun networkFailureStillShowsItsOwnReason() {
        val failure = IndexRefresh.Failure("请求超时，请检查网络后重试。")
        val ui = RefreshPresentation.of(failure, manual = true)

        assertEquals(RefreshIssue.ERROR, ui.issue)
        assertTrue(ui.pageMessage!!.contains("超时"))
        assertFalse("真正的网络失败不能被改写成演示数据提示", ui.pageMessage!!.contains("演示数据"))
    }

    @Test
    fun automaticRefreshNeverCreatesSnackbar() {
        assertNull(RefreshPresentation.of(demoRejected, manual = false).noticeMessage)
        assertNull(
            RefreshPresentation.of(
                IndexRefresh.Failure("服务器返回 HTTP 500。"),
                manual = false,
            ).noticeMessage,
        )
    }

    @Test
    fun manualSnackbarIsShortAndDoesNotRepeatWholePageMessage() {
        val ui = RefreshPresentation.of(demoRejected, manual = true)

        assertTrue(ui.noticeMessage!!.isNotBlank())
        assertTrue(
            "Snackbar 不应等于完整页面文案",
            ui.noticeMessage!! != ui.pageMessage,
        )
        assertTrue(
            "Snackbar 应比页面文案短",
            ui.noticeMessage!!.length < ui.pageMessage!!.length,
        )
    }

    @Test
    fun successfulRefreshClearsPageIssueAndUsesShortNotice() {
        val success = IndexRefresh.Success(
            index = testIndex(testGame("g1")),
            savedAtMillis = 123L,
            cached = true,
        )
        val ui = RefreshPresentation.of(success, manual = true)

        assertEquals(RefreshIssue.NONE, ui.issue)
        assertNull("成功时页面回到正常来源/时间状态", ui.pageMessage)
        assertEquals("索引已更新", ui.noticeMessage)
    }

    @Test
    fun cacheWriteFailureIsStillSuccessButVisible() {
        val success = IndexRefresh.Success(
            index = testIndex(testGame("g1")),
            savedAtMillis = 123L,
            cached = false,
        )
        val ui = RefreshPresentation.of(success, manual = true)

        assertEquals(RefreshIssue.NONE, ui.issue)
        assertTrue(ui.pageMessage!!.contains("缓存写入失败"))
        assertEquals("索引已更新，但缓存写入失败", ui.noticeMessage)
    }

    @Test
    fun notConfiguredStaysSeparateFromNetworkFailure() {
        val ui = RefreshPresentation.of(
            IndexRefresh.NotConfigured("尚未配置远程索引地址，当前使用本地数据。"),
            manual = true,
        )

        assertEquals(RefreshIssue.NOT_CONFIGURED, ui.issue)
        assertTrue(ui.pageMessage!!.contains("尚未配置"))
        assertFalse(ui.pageMessage!!.contains("网络"))
    }
}
