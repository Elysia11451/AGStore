@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.galgame.store.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.galgame.store.data.appearance.AppearanceSettings
import com.galgame.store.ui.components.GalTopBar
import com.galgame.store.ui.theme.GalSpace

/**
 * 「灵动页面」：把当前外观设置直接铺开成可看、可点的示例。
 * 颜色、形状、字体和 MotionScheme 都来自 MaterialTheme，因此外观页的切换会立即反映到这里。
 */
@Composable
fun ExpressiveShowcaseScreen(
    appearance: AppearanceSettings,
    darkTheme: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = GalSpace.xxxl),
        verticalArrangement = Arrangement.spacedBy(GalSpace.sm),
    ) {
        item(key = "top") { GalTopBar(title = "灵动页面", onBack = onBack) }
        item(key = "summary") {
            ShowcaseCard {
                Column(modifier = Modifier.padding(GalSpace.page)) {
                    Text(
                        text = "当前外观",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.primary,
                    )
                    Spacer(Modifier.height(GalSpace.xs))
                    Text(
                        text = (if (darkTheme) "深色" else "浅色") + " · " +
                            (if (appearance.dynamicColor) "壁纸动态取色" else appearance.palette.displayName) +
                            " · " + (if (appearance.springMotion) "弹簧" else "标准"),
                        style = MaterialTheme.typography.headlineSmall,
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.height(GalSpace.xs))
                    Text(
                        text = "下面所有颜色、形状和动效都读取当前 MaterialExpressiveTheme。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "color-label") { ShowcaseSectionLabel("颜色角色") }
        item(key = "colors") {
            ShowcaseCard {
                Column(
                    modifier = Modifier.padding(GalSpace.page),
                    verticalArrangement = Arrangement.spacedBy(GalSpace.sm),
                ) {
                    val pairs = listOf(
                        "Primary" to (scheme.primary to scheme.onPrimary),
                        "Secondary" to (scheme.secondary to scheme.onSecondary),
                        "Tertiary" to (scheme.tertiary to scheme.onTertiary),
                        "Surface" to (scheme.surfaceContainerHighest to scheme.onSurface),
                    )
                    pairs.chunked(2).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(GalSpace.sm),
                        ) {
                            row.forEach { (label, colors) ->
                                ColorRoleTile(
                                    label = label,
                                    container = colors.first,
                                    content = colors.second,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "shape-label") { ShowcaseSectionLabel("形状") }
        item(key = "shapes") {
            ShowcaseCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GalSpace.page),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    val shapes = listOf(
                        "Cookie9" to MaterialShapes.Cookie9Sided.toShape(),
                        "Clover4" to MaterialShapes.Clover4Leaf.toShape(),
                        "Sunny" to MaterialShapes.Sunny.toShape(),
                    )
                    shapes.forEach { (label, shape) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(shape)
                                    .background(scheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label.take(1),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = scheme.onPrimaryContainer,
                                )
                            }
                            Spacer(Modifier.height(GalSpace.xs))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item(key = "motion-label") { ShowcaseSectionLabel("弹簧动效") }
        item(key = "spring") {
            var moved by remember { mutableStateOf(false) }
            val progress by animateFloatAsState(
                targetValue = if (moved) 1f else 0f,
                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                label = "expressiveSpring",
            )
            ShowcaseCard {
                Column(modifier = Modifier.padding(GalSpace.page)) {
                    Text(
                        text = if (appearance.springMotion) {
                            "Expressive 弹簧：默认空间动画"
                        } else {
                            "标准 MotionScheme：更克制的回弹"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.height(GalSpace.md))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .clip(MaterialTheme.shapes.large)
                            .background(scheme.surfaceContainerHighest)
                            .padding(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .offset(x = (progress * 220).dp)
                                .size(44.dp)
                                .clip(MaterialShapes.Cookie9Sided.toShape())
                                .background(scheme.tertiaryContainer),
                        )
                    }
                    Spacer(Modifier.height(GalSpace.sm))
                    FilledTonalButton(onClick = { moved = !moved }) {
                        Text(if (moved) "回到起点" else "播放弹簧")
                    }
                }
            }
        }

        item(key = "type-label") { ShowcaseSectionLabel("强调字体") }
        item(key = "typography") {
            ShowcaseCard {
                Column(
                    modifier = Modifier.padding(GalSpace.page),
                    verticalArrangement = Arrangement.spacedBy(GalSpace.xs),
                ) {
                    Text(
                        text = "发现下一部故事",
                        style = MaterialTheme.typography.displaySmall,
                        color = scheme.onSurface,
                    )
                    Text(
                        text = "Material 3 Expressive 的 Emphasized 字重",
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.primary,
                    )
                    Text(
                        text = "正文使用默认字体轴，标题与标签自动拿到强调层级。",
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "components-label") { ShowcaseSectionLabel("官方组件") }
        item(key = "components") {
            var selected by remember { mutableIntStateOf(1) }
            ShowcaseCard {
                Column(
                    modifier = Modifier.padding(GalSpace.page),
                    verticalArrangement = Arrangement.spacedBy(GalSpace.md),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(GalSpace.sm)) {
                        Button(onClick = {}) { Text("主要") }
                        FilledTonalButton(onClick = {}) { Text("柔和") }
                        OutlinedButton(onClick = {}) { Text("描边") }
                    }
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf("全年龄", "含成人向").forEachIndexed { index, label ->
                            SegmentedButton(
                                selected = selected == index,
                                onClick = { selected = index },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = 2),
                            ) {
                                Text(label)
                            }
                        }
                    }
                    LinearWavyProgressIndicator(
                        progress = { 0.65f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "开关组件",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = true, onCheckedChange = null)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShowcaseSectionLabel(text: String) {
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
private fun ShowcaseCard(content: @Composable () -> Unit) {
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
private fun ColorRoleTile(
    label: String,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(container)
            .padding(horizontal = GalSpace.md, vertical = GalSpace.lg),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(GalSpace.xs))
        Text(
            text = "Aa",
            style = MaterialTheme.typography.titleLarge,
            color = content,
        )
    }
}
