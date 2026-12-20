package com.galgame.store.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.galgame.store.data.appearance.ColorPalette

/** 莫奈 8 档形状：4 / 8 / 12 / 16 / 20 / 28 / 32 / 48。 */
private val GalShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    largeIncreased = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
    extraLargeIncreased = RoundedCornerShape(32.dp),
    extraExtraLarge = RoundedCornerShape(48.dp),
)

/**
 * 标题与标签使用 M3E 的 Emphasized 字重，正文保持默认轴。
 * 这样屏幕只要用 MaterialTheme.typography，就自动拿到强调层级。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val GalTypography: Typography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLargeEmphasized,
        displayMedium = base.displayMediumEmphasized,
        displaySmall = base.displaySmallEmphasized,
        headlineLarge = base.headlineLargeEmphasized,
        headlineMedium = base.headlineMediumEmphasized,
        headlineSmall = base.headlineSmallEmphasized,
        titleLarge = base.titleLargeEmphasized,
        titleMedium = base.titleMediumEmphasized,
        titleSmall = base.titleSmallEmphasized,
        labelLarge = base.labelLargeEmphasized,
    )
}

/**
 * 主题：默认使用 2025 Material 3 Expressive 官方浅色方案，深色使用官方
 * darkColorScheme()；可切换 2021 官方基线（lightColorScheme()）。
 *
 * 壁纸动态取色（Android 12+）默认关闭，由外观页手动开启。
 * 动效通过 MaterialExpressiveTheme 的 MotionScheme 提供：开启时使用
 * expressive() 弹簧，关闭时退回 standard()。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GalgameStoreTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    palette: ColorPalette = ColorPalette.M3_2025,
    springMotion: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> darkColorScheme()

        palette == ColorPalette.M3_2021 -> lightColorScheme()

        else -> expressiveLightColorScheme()
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(activity.window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = if (springMotion) MotionScheme.expressive() else MotionScheme.standard(),
        shapes = GalShapes,
        typography = GalTypography,
        content = content,
    )
}
