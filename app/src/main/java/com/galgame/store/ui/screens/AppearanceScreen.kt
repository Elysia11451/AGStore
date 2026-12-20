@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.galgame.store.ui.screens

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.galgame.store.data.appearance.AppearanceSettings
import com.galgame.store.data.appearance.ColorPalette
import com.galgame.store.data.appearance.ThemePreference
import com.galgame.store.ui.components.GalTopBar
import com.galgame.store.ui.theme.GalSpace

/**
 * 外观设置：参考 ColorBlendr / ImageToolbox / PixelPlayer 的实时调色预览结构，
 * 但配色来源全部改为 Compose Material3 官方方案。
 */
@Composable
fun AppearanceScreen(
    appearance: AppearanceSettings,
    darkTheme: Boolean,
    onBack: () -> Unit,
    onThemePreferenceChange: (ThemePreference) -> Unit,
    onPaletteChange: (ColorPalette) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onSpringMotionChange: (Boolean) -> Unit,
    onOpenExpressive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = GalSpace.xxxl),
        verticalArrangement = Arrangement.spacedBy(GalSpace.sm),
    ) {
        item(key = "top") { GalTopBar(title = "外观", onBack = onBack) }
        item(key = "theme-label") { AppearanceSectionLabel("明暗模式") }
        item(key = "theme-mode") {
            AppearanceCard {
                Column(modifier = Modifier.padding(GalSpace.page)) {
                    Text(
                        text = "主题模式",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(GalSpace.sm))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ThemePreference.entries.forEachIndexed { index, preference ->
                            SegmentedButton(
                                selected = appearance.themePreference == preference,
                                onClick = { onThemePreferenceChange(preference) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = ThemePreference.entries.size,
                                ),
                            ) {
                                Text(preference.displayName)
                            }
                        }
                    }
                }
            }
        }
        item(key = "palette-label") { AppearanceSectionLabel("调色") }
        item(key = "palette-hint") {
            if (appearance.dynamicColor) {
                Text(
                    text = "当前使用壁纸动态取色；选择任一官方调色会关闭动态取色。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = GalSpace.page),
                )
            }
        }
        item(key = "palette-2021") {
            PaletteOptionCard(
                palette = ColorPalette.M3_2021,
                selected = !appearance.dynamicColor && appearance.palette == ColorPalette.M3_2021,
                darkTheme = darkTheme,
                onClick = { onPaletteChange(ColorPalette.M3_2021) },
            )
        }
        item(key = "palette-2025") {
            PaletteOptionCard(
                palette = ColorPalette.M3_2025,
                selected = !appearance.dynamicColor && appearance.palette == ColorPalette.M3_2025,
                darkTheme = darkTheme,
                onClick = { onPaletteChange(ColorPalette.M3_2025) },
            )
        }
        item(key = "dynamic-color") {
            AppearanceCard {
                AppearanceSwitchRow(
                    title = "壁纸动态取色",
                    supporting = if (dynamicSupported) {
                        "Android 12+ 从壁纸提取 Material You 配色，默认关闭"
                    } else {
                        "需要 Android 12 及以上；当前系统不支持"
                    },
                    checked = appearance.dynamicColor,
                    enabled = dynamicSupported,
                    onCheckedChange = onDynamicColorChange,
                )
            }
        }
        item(key = "motion-label") { AppearanceSectionLabel("动效") }
        item(key = "spring-motion") {
            AppearanceCard {
                AppearanceSwitchRow(
                    title = "高级弹簧动画",
                    supporting = "开：M3 Expressive 弹簧；关：标准 MotionScheme",
                    checked = appearance.springMotion,
                    onCheckedChange = onSpringMotionChange,
                )
            }
        }
        item(key = "expressive-page") {
            AppearanceCard {
                ListItem(
                    headlineContent = {
                        Text("灵动页面", style = MaterialTheme.typography.titleMedium)
                    },
                    supportingContent = {
                        Text(
                            text = "查看当前配色、形状、弹簧与强调字体",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable(onClick = onOpenExpressive),
                )
            }
        }
    }
}

@Composable
private fun AppearanceSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(horizontal = GalSpace.page)
            .padding(top = GalSpace.md),
    )
}

@Composable
private fun AppearanceCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GalSpace.page),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        content = content,
    )
}

@Composable
private fun AppearanceSwitchRow(
    title: String,
    supporting: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    ListItem(
        headlineContent = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                },
            )
        },
        supportingContent = {
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = onCheckedChange,
        ),
    )
}

@Composable
private fun PaletteOptionCard(
    palette: ColorPalette,
    selected: Boolean,
    darkTheme: Boolean,
    onClick: () -> Unit,
) {
    val scheme = remember(palette, darkTheme) {
        when (palette) {
            ColorPalette.M3_2021 -> {
                if (darkTheme) androidx.compose.material3.darkColorScheme()
                else androidx.compose.material3.lightColorScheme()
            }

            ColorPalette.M3_2025 -> {
                if (darkTheme) androidx.compose.material3.darkColorScheme()
                else androidx.compose.material3.expressiveLightColorScheme()
            }
        }
    }
    val shape = MaterialTheme.shapes.large
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GalSpace.page)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (selected) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        },
    ) {
        Column(modifier = Modifier.padding(GalSpace.page)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = palette.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = palette.supporting,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "已选择",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Spacer(Modifier.height(GalSpace.md))
            PalettePreview(scheme)
        }
    }
}

/** 三个主色角色叠放，下面再铺一排表面/容器角色，直观看出两套官方的差别。 */
@Composable
private fun PalettePreview(scheme: androidx.compose.material3.ColorScheme) {
    val circles = listOf(scheme.primary, scheme.secondary, scheme.tertiary)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        circles.forEachIndexed { index, color ->
            Box(
                modifier = Modifier
                    .offset(x = (index * 42).dp)
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
    Spacer(Modifier.height(GalSpace.sm))
    val roles = listOf(
        scheme.primary,
        scheme.secondary,
        scheme.tertiary,
        scheme.primaryContainer,
        scheme.surfaceContainerHighest,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        roles.forEach { color ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(color),
            )
        }
    }
}
