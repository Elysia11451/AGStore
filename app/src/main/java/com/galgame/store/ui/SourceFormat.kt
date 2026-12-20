package com.galgame.store.ui

import com.galgame.store.data.SourceAvailability
import com.galgame.store.data.SourceRecord
import com.galgame.store.data.VerificationBasis

/**
 * 来源记录的展示文案。纯函数，方便 JVM 测试。
 *
 * 这里的措辞是数据诚实性的一部分：
 * 「来源方声明已核验」不能显示成「AG Store 已核验」，
 * 「仅链接可访问」不能显示成「资源可用」。
 */

/** 站点展示名：优先用索引登记的 siteName，否则用词表显示名。 */
fun sourceSiteText(source: SourceRecord): String =
    source.siteName?.takeIf { it.isNotBlank() } ?: source.site.displayName

fun sourceAvailabilityText(availability: SourceAvailability): String = when (availability) {
    SourceAvailability.AVAILABLE -> "可用"
    SourceAvailability.UNAVAILABLE -> "不可用"
    SourceAvailability.UNKNOWN -> "未知"
}

fun sourceBasisText(basis: VerificationBasis): String = when (basis) {
    VerificationBasis.SOURCE_DECLARED -> "来源方声明已核验（非 AG Store 核验）"
    VerificationBasis.MANUAL -> "AG Store 已人工核验"
    VerificationBasis.HTTP_ONLY -> "仅链接可访问（不代表资源可用）"
    VerificationBasis.UNVERIFIED -> "未核验"
}

/**
 * 语言 / 平台 / 版本一行。没有的项直接省略：
 * 不显示「未知版本」占位，也不根据文件名或日期猜版本。
 */
fun sourceMetaText(source: SourceRecord): String = buildList {
    val languages = source.languages.filter { it.isNotBlank() }
    if (languages.isNotEmpty()) add(languages.joinToString(" / "))
    val platforms = source.platforms.filter { it.isNotBlank() }
    if (platforms.isNotEmpty()) add(platforms.joinToString(" / "))
    source.versionLabel?.takeIf { it.isNotBlank() }?.let { add("版本：" + it) }
}.joinToString(" · ")

/** 有核验时间才显示；null 不伪装成「刚刚」。 */
fun sourceCheckTimeText(
    millis: Long?,
    nowMillis: Long = System.currentTimeMillis(),
): String? = millis
    ?.takeIf { it > 0L }
    ?.let { "核验时间：" + formatIndexTime(it, nowMillis) }
