@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.galgame.store.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Scale
import com.galgame.store.ui.theme.GalOverlay
import com.galgame.store.ui.theme.GalSpace
import kotlinx.coroutines.delay

/**
 * 通用封面：优先内置封面，其次远程封面，都没有时用主题色的首字占位。
 * 加载自造仅因为 Compose 没有内置图片加载；视觉全部来自主题角色。
 */
@Composable
fun CoverArt(
    assetPath: String?,
    url: String?,
    title: String,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    contentScale: ContentScale = ContentScale.Crop,
    requestWidth: Dp = 360.dp,
    requestHeight: Dp = 540.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val widthPx = with(density) { requestWidth.roundToPx() }.coerceAtLeast(1)
    val heightPx = with(density) { requestHeight.roundToPx() }.coerceAtLeast(1)
    val local = rememberCoverAsset(assetPath, widthPx, heightPx)
    val showRemote = local is CoverAssetState.None || local is CoverAssetState.Failed
    val platformContext = LocalPlatformContext.current
    val request = remember(url, showRemote, widthPx, heightPx) {
        if (!showRemote) {
            null
        } else {
            url?.takeIf { it.startsWith("https://") }?.let { remoteUrl ->
                ImageRequest.Builder(platformContext)
                    .data(remoteUrl)
                    .size(widthPx, heightPx)
                    .scale(Scale.FILL)
                    .crossfade(150)
                    .build()
            }
        }
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(scheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title.take(1),
            style = MaterialTheme.typography.headlineMedium,
            color = scheme.onPrimaryContainer,
        )
        when {
            local is CoverAssetState.Loaded -> {
                Image(
                    bitmap = local.bitmap.asImageBitmap(),
                    contentDescription = title + " 封面",
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            request != null -> {
                AsyncImage(
                    model = request,
                    contentDescription = title + " 封面",
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/** 收藏按钮：切换时心形放大回弹，颜色走 primary / onSurfaceVariant 角色。 */
@Composable
fun AnimatedHeartButton(
    isFavorite: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    inactiveTint: Color? = null,
    overlay: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val burst = remember { Animatable(1f) }
    LaunchedEffect(isFavorite) {
        if (isFavorite) {
            burst.animateTo(1.3f, spring(dampingRatio = 0.45f, stiffness = 700f))
            burst.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 500f))
        }
    }
    val tint by animateColorAsState(
        targetValue = when {
            overlay -> GalOverlay.onImage
            isFavorite -> scheme.primary
            else -> inactiveTint ?: scheme.onSurfaceVariant
        },
        animationSpec = spring(dampingRatio = 1f, stiffness = 400f),
        label = "heartTint",
    )
    IconButton(onClick = onToggle, modifier = modifier) {
        Icon(
            imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            contentDescription = if (isFavorite) "取消收藏" else "收藏",
            tint = tint,
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    scaleX = burst.value
                    scaleY = burst.value
                },
        )
    }
}

/** 可展开长文本，展开/收起高度用弹簧过渡。 */
@Composable
fun ExpandableText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = MaterialTheme.colorScheme.onSurface,
    collapsedLines: Int = 4,
    threshold: Int = 110,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier = modifier.animateContentSize(spring(dampingRatio = 0.85f, stiffness = 320f))) {
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
            overflow = TextOverflow.Ellipsis,
        )
        if (text.length > threshold) {
            TextButton(
                onClick = { expanded = !expanded },
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
            ) {
                Text(if (expanded) "收起" else "展开", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** 空状态：官方 Icon + 标题 + 可选操作，不再自绘光晕。 */
@Composable
fun EmptyState(
    title: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(scheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp),
                )
            }
            Spacer(Modifier.height(GalSpace.lg))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = scheme.onSurface,
            textAlign = TextAlign.Center,
        )
        if (!detail.isNullOrBlank()) {
            Spacer(Modifier.height(GalSpace.xs))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (action != null) {
            Spacer(Modifier.height(GalSpace.lg))
            action()
        }
    }
}

/** 二级页面顶栏：官方 TopAppBar 的薄封装，背景透明让页面底色透出。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                )
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
        ),
        modifier = modifier,
    )
}

/** 列表条目入场：轻微上移 + 淡入，按 index 错峰。 */
@Composable
fun Modifier.staggeredReveal(index: Int = 0, maxDelayMillis: Int = 360): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        val delayMillis = if (maxDelayMillis <= 0) 0L else (index.coerceIn(0, 8) * (maxDelayMillis / 8)).toLong()
        if (delayMillis > 0) delay(delayMillis)
        progress.animateTo(1f, animationSpec = spring(dampingRatio = 0.8f, stiffness = 320f))
    }
    return graphicsLayer {
        val p = progress.value
        alpha = p.coerceIn(0f, 1f)
        translationY = (1f - p) * 24.dp.toPx()
    }
}

/** 加载中的统一指示器：直接使用 M3E 官方变形 LoadingIndicator。 */
@Composable
fun GalLoading(modifier: Modifier = Modifier) {
    androidx.compose.material3.LoadingIndicator(
        modifier = modifier.size(28.dp),
        color = MaterialTheme.colorScheme.primary,
    )
}

/** 列表卡片的统一表面：整行圆角，颜色用 surfaceContainerLow 角色。 */
@Composable
fun GalCard(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    content: @Composable () -> Unit,
) {
    androidx.compose.material3.Surface(
        modifier = modifier,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        content = content,
    )
}
