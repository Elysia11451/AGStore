package com.galgame.store.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 「最近一次成功更新时间」的展示格式。
 *
 * 纯函数，方便在 JVM 上直接测；不依赖 Android 的 DateUtils。
 */
fun formatIndexTime(millis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    if (millis <= 0L) return "未知"
    val delta = nowMillis - millis
    return when {
        delta < -60_000L -> formatAbsolute(millis)
        delta < 60_000L -> "刚刚"
        delta < 60 * 60_000L -> (delta / 60_000L).toString() + " 分钟前"
        delta < 24 * 60 * 60_000L -> (delta / (60 * 60_000L)).toString() + " 小时前"
        else -> formatAbsolute(millis)
    }
}

private fun formatAbsolute(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
