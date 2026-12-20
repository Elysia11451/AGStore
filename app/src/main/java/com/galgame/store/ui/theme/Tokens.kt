package com.galgame.store.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 间距与尺寸 token，全部落在 4dp / 8dp 档位上。
 * 颜色一律从 MaterialTheme.colorScheme 角色取，这里只保留叠在封面图上的
 * 图片遮罩配对（图片没有 Material 角色可用，属于项目设计决定）。
 */
object GalSpace {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
    val page = 16.dp
    val row = 56.dp
}

object GalSize {
    val minTouch = 48.dp
    val posterWidth = 128.dp
    val posterHeight = 176.dp
    val heroHeight = 340.dp
    val detailHeroHeight = 420.dp
}

/** 叠在封面图上的文字与遮罩：固定配对，浅色/深色模式都成立。 */
object GalOverlay {
    val onImage = Color(0xFFFFFFFF)
    val onImageMuted = Color(0xD9FFFFFF)
    val scrimFade = Color(0x00000000)
    val scrimSoft = Color(0x66000000)
    val scrimStrong = Color(0xCC000000)
}
