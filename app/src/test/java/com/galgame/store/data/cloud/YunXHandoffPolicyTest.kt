package com.galgame.store.data.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YunXHandoffPolicyTest {

    @Test
    fun notInstalledProducesNoAttempt() {
        assertTrue(YunXHandoffPolicy.plan(YunXCapability.NOT_INSTALLED).isEmpty())
        assertTrue(YunXHandoffPolicy.describe(YunXCapability.NOT_INSTALLED).contains("未检测到"))
    }

    @Test
    fun installedWithoutEntryProducesNoAttempt() {
        val capability = YunXCapability.installed()
        assertFalse(capability.hasAnyEntry)
        assertTrue(YunXHandoffPolicy.plan(capability).isEmpty())
        val reason = YunXHandoffPolicy.describe(capability)
        assertTrue(reason.contains("没有注册任何对外接收入口"))
        // 没入口 ≠ 没安装：两者的提示必须能区分
        assertFalse(reason.contains("未检测到云析"))
    }

    @Test
    fun deepLinkOnlyGoesStraightToYunX() {
        val plan = YunXHandoffPolicy.plan(YunXCapability.installed(YunXEntry.DEEP_LINK))
        assertEquals(listOf(YunXStep.DEEP_LINK_DIRECT), plan)
        assertTrue(YunXHandoffPolicy.isDirect(YunXStep.DEEP_LINK_DIRECT))
    }

    @Test
    fun domainFilterAddsDirectThenChooser() {
        val plan = YunXHandoffPolicy.plan(YunXCapability.installed(YunXEntry.HTTPS_VIEW))
        assertEquals(listOf(YunXStep.HTTPS_DIRECT, YunXStep.HTTPS_CHOOSER), plan)
        assertTrue(YunXHandoffPolicy.isDirect(YunXStep.HTTPS_DIRECT))
        assertFalse(YunXHandoffPolicy.isDirect(YunXStep.HTTPS_CHOOSER))
    }

    @Test
    fun textShareFallsBackToSharesheetOnly() {
        val plan = YunXHandoffPolicy.plan(YunXCapability.installed(YunXEntry.TEXT_SHARE))
        assertEquals(listOf(YunXStep.TEXT_CHOOSER), plan)
        assertFalse(YunXHandoffPolicy.isDirect(YunXStep.TEXT_CHOOSER))
    }

    @Test
    fun fullCapabilityTriesDirectFirstThenChooser() {
        val plan = YunXHandoffPolicy.plan(
            YunXCapability.installed(YunXEntry.TEXT_SHARE, YunXEntry.HTTPS_VIEW, YunXEntry.DEEP_LINK),
        )
        assertEquals(
            listOf(
                YunXStep.DEEP_LINK_DIRECT,
                YunXStep.HTTPS_DIRECT,
                YunXStep.HTTPS_CHOOSER,
                YunXStep.TEXT_CHOOSER,
            ),
            plan,
        )
    }

    @Test
    fun chooserStepsAreNeverReportedAsDirect() {
        val plan = YunXHandoffPolicy.plan(
            YunXCapability.installed(YunXEntry.HTTPS_VIEW, YunXEntry.TEXT_SHARE),
        )
        assertTrue(plan.filter { !YunXHandoffPolicy.isDirect(it) }.contains(YunXStep.HTTPS_CHOOSER))
    }
}
