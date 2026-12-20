package com.galgame.store.data.resources

import com.galgame.store.data.sources.PlatformHint
import java.util.Locale

private val WINDOWS_VALUES = setOf("win", "windows", "pc", "native-win")
private val ANDROID_VALUES = setOf("and", "android", "mobile", "native-and")

/**
 * 把来源的平台/运行环境代码归一成展示提示。
 *
 * 硬性规则：这个结果只用于展示，绝不作为分享链接的过滤条件。
 * 「Windows」不代表网盘里没有 Android 文件；混合平台必须完整保留。
 */
fun platformHintOf(platforms: List<String>, runtimes: List<String> = emptyList()): PlatformHint {
    val platformSet = platforms.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()
    val runtimeSet = runtimes.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()
    val hasWindows = platformSet.any { it in WINDOWS_VALUES }
    val hasAndroid = platformSet.any { it in ANDROID_VALUES } ||
        runtimeSet.any { it in ANDROID_VALUES || it.contains("android") }
    val otherPlatforms = platformSet - WINDOWS_VALUES - ANDROID_VALUES
    return when {
        hasWindows && hasAndroid -> PlatformHint.WINDOWS_ANDROID
        hasAndroid -> PlatformHint.ANDROID
        hasWindows && otherPlatforms.isNotEmpty() -> PlatformHint.MULTI_PLATFORM
        hasWindows -> PlatformHint.WINDOWS
        platformSet.size >= 2 -> PlatformHint.MULTI_PLATFORM
        else -> PlatformHint.UNKNOWN
    }
}

/** 平台代码 → 展示名；未知代码原样保留，不猜含义。 */
fun platformLabels(platforms: List<String>): List<String> = platforms.map { raw ->
    when (raw.trim().lowercase(Locale.ROOT)) {
        "win", "windows", "pc" -> "Windows"
        "and", "android", "mobile" -> "Android"
        "dvd" -> "DVD"
        "psp" -> "PSP"
        "psv", "psvita" -> "PS Vita"
        "ps3", "ps4", "ps5" -> raw.uppercase(Locale.ROOT)
        "switch", "ns" -> "Switch"
        "krkr", "kirikiri" -> "KRKR"
        "tyranor", "tyranor-next" -> "Tyranor"
        "ons", "onscripter" -> "ONScripter"
        "emulator" -> "模拟器"
        "native-win" -> "Windows 原生"
        "native-and" -> "Android 原生"
        else -> raw.takeIf { it.isNotBlank() } ?: "未知"
    }
}.distinct()
