package com.galgame.store.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「最近一次成功更新时间」的展示测试。 */
class IndexTimeFormatTest {

    private val now = 1_700_000_000_000L

    @Test
    fun veryRecentIsJustNow() {
        assertEquals("刚刚", formatIndexTime(now - 30_000L, now))
        assertEquals("刚刚", formatIndexTime(now, now))
    }

    @Test
    fun minutesAndHours() {
        assertEquals("5 分钟前", formatIndexTime(now - 5 * 60_000L, now))
        assertEquals("3 小时前", formatIndexTime(now - 3 * 60 * 60_000L, now))
    }

    @Test
    fun olderThanADayFallsBackToAbsoluteTime() {
        val text = formatIndexTime(now - 3 * 24 * 60 * 60_000L, now)
        assertTrue("应展示绝对时间，实际=" + text, Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}""").matches(text))
    }

    @Test
    fun unknownTimestampIsNotFaked() {
        assertEquals("未知", formatIndexTime(0L, now))
        assertEquals("未知", formatIndexTime(-5L, now))
    }
}
