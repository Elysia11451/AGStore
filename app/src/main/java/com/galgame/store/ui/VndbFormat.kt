package com.galgame.store.ui

import java.util.Locale

/**
 * VNDB 资料展示文案。纯函数，方便 JVM 测试。
 *
 * 语言 / 平台使用 VNDB 的封闭代码表；未知代码原样显示，不猜含义。
 * 任何时间都来自真实写入时间，[vndbFetchedAtText] 对 null 不返回占位文案。
 */
fun vndbStatusText(state: VndbUiState): String = when (state) {
    VndbUiState.Idle -> "尚未加载"
    VndbUiState.NotLinked -> "未关联 VNDB"
    is VndbUiState.Loading -> "正在从 VNDB 获取…"
    is VndbUiState.Cached -> "VNDB 缓存资料"
    is VndbUiState.Fresh -> "VNDB 最新资料"
    is VndbUiState.Failed -> "VNDB 获取失败"
    is VndbUiState.Invalid -> "VNDB 未找到该 ID"
}

fun vndbLanguageText(code: String?): String {
    val key = code?.trim()?.lowercase(Locale.ROOT) ?: return ""
    return LANGUAGE_NAMES[key] ?: code.trim()
}

fun vndbLanguagesText(codes: List<String>): String =
    codes.mapNotNull { code -> code.trim().takeIf { it.isNotEmpty() } }
        .map { vndbLanguageText(it) }
        .distinct()
        .joinToString(" / ")

fun vndbPlatformText(code: String?): String {
    val key = code?.trim()?.lowercase(Locale.ROOT) ?: return ""
    return PLATFORM_NAMES[key] ?: code.trim()
}

fun vndbPlatformsText(codes: List<String>): String =
    codes.mapNotNull { code -> code.trim().takeIf { it.isNotEmpty() } }
        .map { vndbPlatformText(it) }
        .distinct()
        .joinToString(" / ")

fun vndbDevelopersText(developers: List<String>): String =
    developers.mapNotNull { it.trim().takeIf { name -> name.isNotEmpty() } }
        .distinct()
        .joinToString(" / ")

/** 有真实时间才显示；null / 非正数返回 null，由界面省略整行。 */
fun vndbFetchedAtText(
    millis: Long?,
    nowMillis: Long = System.currentTimeMillis(),
): String? = millis
    ?.takeIf { it > 0L }
    ?.let { "资料获取时间：" + formatIndexTime(it, nowMillis) }

/** 发行日期原样展示（VNDB 可能只给年份或年月）；空值不补默认值。 */
fun vndbReleaseText(released: String?): String? =
    released?.trim()?.takeIf { it.isNotEmpty() }

private val LANGUAGE_NAMES = mapOf(
    "ja" to "日语",
    "en" to "英语",
    "zh-hans" to "简体中文",
    "zh-hant" to "繁体中文",
    "ko" to "韩语",
    "de" to "德语",
    "fr" to "法语",
    "es" to "西班牙语",
    "it" to "意大利语",
    "pt-br" to "葡萄牙语（巴西）",
    "ru" to "俄语",
    "vi" to "越南语",
    "id" to "印尼语",
    "pl" to "波兰语",
    "hu" to "匈牙利语",
    "tr" to "土耳其语",
    "uk" to "乌克兰语",
)

private val PLATFORM_NAMES = mapOf(
    "win" to "Windows",
    "and" to "Android",
    "lin" to "Linux",
    "mac" to "macOS",
    "ios" to "iOS",
    "web" to "网页",
    "swi" to "Nintendo Switch",
    "ps4" to "PlayStation 4",
    "ps5" to "PlayStation 5",
    "psv" to "PS Vita",
    "psp" to "PSP",
    "ps2" to "PlayStation 2",
    "ps3" to "PlayStation 3",
    "nds" to "Nintendo DS",
    "gba" to "Game Boy Advance",
    "vnd" to "视觉小说引擎",
    "drc" to "Dreamcast",
    "mob" to "功能手机",
    "xb3" to "Xbox 360",
    "xxs" to "Xbox Series",
    "oth" to "其他",
)
