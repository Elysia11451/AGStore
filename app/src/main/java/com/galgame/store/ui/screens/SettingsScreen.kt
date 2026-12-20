@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.galgame.store.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.galgame.store.BuildConfig
import com.galgame.store.data.content.ContentMode
import com.galgame.store.ui.GameListUiState
import com.galgame.store.ui.theme.GalSpace

/** 设置：每个条目都是整行圆角的官方 ListItem，只留一行说明。 */
@Composable
fun SettingsScreen(
    state: GameListUiState,
    onOpenAppearance: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenMatcher: () -> Unit,
    onContentModeChange: (ContentMode) -> Unit,
    onToggleShowMetadataOnly: (Boolean) -> Unit,
    onToggleTranslation: (Boolean) -> Unit = {},
    onDownloadTranslationModel: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val stats = state.sourceStats
    val matcher = state.matcherStats

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = GalSpace.xxxl),
        verticalArrangement = Arrangement.spacedBy(GalSpace.sm),
    ) {
        item(key = "header") {
            Text(
                text = "设置",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier
                    .padding(horizontal = GalSpace.page)
                    .padding(top = GalSpace.md, bottom = GalSpace.sm),
            )
        }
        item(key = "appearance-label") { SectionLabel("外观") }
        item(key = "appearance") {
            val appearance = state.appearance
            val motion = if (appearance.springMotion) "弹簧" else "标准"
            val color = if (appearance.dynamicColor) {
                "壁纸动态取色"
            } else {
                appearance.palette.displayName
            }
            SettingsCard {
                SettingsRow(
                    title = "外观",
                    supporting = appearance.themePreference.displayName + " · " + color + " · " + motion,
                    icon = Icons.Filled.Settings,
                    trailing = { Chevron() },
                    onClick = onOpenAppearance,
                )
            }
        }
        item(key = "content-label") { SectionLabel("内容") }
        item(key = "content-mode") {
            SettingsCard {
                Column(modifier = Modifier.padding(GalSpace.page)) {
                    Text(
                        text = "内容模式",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(GalSpace.sm))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ContentMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = state.contentMode == mode,
                                onClick = { onContentModeChange(mode) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = ContentMode.entries.size,
                                ),
                            ) {
                                Text(if (mode == ContentMode.SFW) "全年龄" else "含成人向")
                            }
                        }
                    }
                }
            }
        }
        item(key = "content-meta") {
            SettingsCard {
                SettingsSwitchRow(
                    title = "显示仅有资料的作品",
                    checked = state.showMetadataOnly,
                    onCheckedChange = onToggleShowMetadataOnly,
                )
            }
        }
        item(key = "translation-label") { SectionLabel("翻译") }
        item(key = "translation-switch") {
            SettingsCard {
                SettingsSwitchRow(
                    title = "翻译简介",
                    checked = state.translationEnabled,
                    onCheckedChange = onToggleTranslation,
                )
            }
        }
        item(key = "translation-model") {
            SettingsCard {
                SettingsRow(
                    title = "离线翻译模型",
                    supporting = if (state.translationModelReady) "已就绪" else "未下载",
                    trailing = {
                        TextButton(
                            onClick = onDownloadTranslationModel,
                            enabled = !state.translationModelBusy,
                        ) {
                            Text(
                                when {
                                    state.translationModelBusy -> "处理中"
                                    state.translationModelReady -> "检查"
                                    else -> "下载"
                                },
                            )
                        }
                    },
                )
            }
        }
        item(key = "sources-label") { SectionLabel("来源") }
        item(key = "rules") {
            SettingsCard {
                SettingsRow(
                    title = "来源规则",
                    supporting = "下载 " + stats.downloadSources + " · 资料 " + stats.metadataSources,
                    icon = Icons.AutoMirrored.Filled.List,
                    trailing = { Chevron() },
                    onClick = onOpenRules,
                )
            }
        }
        item(key = "matcher") {
            SettingsCard {
                SettingsRow(
                    title = "作品匹配",
                    supporting = "待确认 " + matcher.reviewRequired,
                    icon = Icons.Filled.CheckCircle,
                    trailing = { Chevron() },
                    onClick = onOpenMatcher,
                )
            }
        }
        item(key = "about-label") { SectionLabel("关于") }
        item(key = "about") {
            SettingsCard {
                SettingsRow(
                    title = "关于 AG Store",
                    supporting = "版本 " + BuildConfig.VERSION_NAME,
                    icon = Icons.Filled.Info,
                    trailing = { Chevron() },
                    onClick = onOpenAbout,
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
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
private fun SettingsCard(content: @Composable () -> Unit) {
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
private fun Chevron() {
    Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SettingsRow(
    title: String,
    supporting: String? = null,
    icon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    ListItem(
        headlineContent = {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
        },
        supportingContent = if (supporting != null) {
            {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            null
        },
        leadingContent = if (icon != null) {
            {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            null
        },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ListItem(
        headlineContent = {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
        },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = null)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(
            value = checked,
            role = Role.Switch,
            onValueChange = onCheckedChange,
        ),
    )
}
