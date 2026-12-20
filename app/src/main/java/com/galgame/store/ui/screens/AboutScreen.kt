package com.galgame.store.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.galgame.store.BuildConfig
import com.galgame.store.ui.GameListUiState
import com.galgame.store.ui.components.GalTopBar
import com.galgame.store.ui.theme.GalSpace

/** 关于页：版本号 + 四句事实，不再铺段落。 */
@Composable
fun AboutScreen(
    state: GameListUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxSize()) {
        GalTopBar(title = "关于", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = GalSpace.page, end = GalSpace.page, bottom = GalSpace.xxxl),
            verticalArrangement = Arrangement.spacedBy(GalSpace.md),
        ) {
            item(key = "title") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = GalSpace.sm, bottom = GalSpace.sm),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = scheme.primaryContainer,
                ) {
                    Column(modifier = Modifier.padding(GalSpace.xxl)) {
                        Text(
                            text = "AG Store",
                            style = MaterialTheme.typography.headlineMedium,
                            color = scheme.onPrimaryContainer,
                        )
                        Spacer(Modifier.height(GalSpace.xs))
                        Text(
                            text = "版本 " + BuildConfig.VERSION_NAME,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onPrimaryContainer,
                        )
                    }
                }
            }
            item(key = "metadata") {
                Text(
                    text = "作品资料来自 VNDB 与公开来源页面。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            item(key = "download") {
                Text(
                    text = "网盘链接交由云析解析，直链 APK 在应用内下载。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            item(key = "privacy") {
                Text(
                    text = "目录、收藏、下载和翻译缓存只保存在本机。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            item(key = "sources") {
                Text(
                    text = "来源：下载 " + state.sourceStats.downloadSources +
                        " · 资料 " + state.sourceStats.metadataSources,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            item(key = "license") {
                Text(
                    text = "封面与作品版权归原权利方。",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}
