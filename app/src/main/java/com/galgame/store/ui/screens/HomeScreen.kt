@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.galgame.store.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Scale
import com.galgame.store.data.recommend.HomeRecommendation
import com.galgame.store.data.search.SearchWork
import com.galgame.store.ui.GameListUiState
import com.galgame.store.ui.components.AnimatedHeartButton
import com.galgame.store.ui.components.CoverArt
import com.galgame.store.ui.components.EmptyState
import com.galgame.store.ui.components.GalCard
import com.galgame.store.ui.components.GalLoading
import com.galgame.store.ui.components.SearchField
import com.galgame.store.ui.components.staggeredReveal
import com.galgame.store.ui.theme.GalOverlay
import com.galgame.store.ui.theme.GalSize
import com.galgame.store.ui.theme.GalSpace
import kotlinx.coroutines.delay

/**
 * 首页：标题 + 搜索 + 一个主视觉轮播 + 横滑封面。
 * 只保留作品名、原名、开发商三类文字；资料与获取入口都在详情页。
 */
@Composable
fun HomeScreen(
    state: GameListUiState,
    onKeywordChange: (String) -> Unit,
    onGameClick: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRetrySearch: () -> Unit = {},
    onOpenMatcher: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val query = state.keyword.trim()
    val showResults = query.length >= 2
    val results = if (showResults) state.discovered.works else emptyList()
    val visibleResults = if (showResults && !state.showMetadataOnly) {
        results.filterNot { it.resources.isEmpty() && it.vndbId != null }
    } else {
        results
    }

    Column(modifier = modifier.fillMaxSize()) {
        HomeHeader(
            state = state,
            onKeywordChange = onKeywordChange,
            onOpenMatcher = onOpenMatcher,
        )
        AnimatedContent(
            targetState = showResults,
            transitionSpec = {
                fadeIn(spring(dampingRatio = 1f, stiffness = 400f)) togetherWith
                    fadeOut(spring(dampingRatio = 1f, stiffness = 400f))
            },
            modifier = Modifier.weight(1f),
            label = "homeContent",
        ) { searchMode ->
            if (searchMode) {
                SearchResultsContent(
                    state = state,
                    visibleResults = visibleResults,
                    onGameClick = onGameClick,
                    onToggleFavorite = onToggleFavorite,
                    onRetrySearch = onRetrySearch,
                )
            } else {
                RecommendationContent(
                    state = state,
                    onGameClick = onGameClick,
                    onToggleFavorite = onToggleFavorite,
                    onKeywordChange = onKeywordChange,
                    onOpenMatcher = onOpenMatcher,
                    onRetrySearch = onRetrySearch,
                )
            }
        }
    }
}

@Composable
private fun HomeHeader(
    state: GameListUiState,
    onKeywordChange: (String) -> Unit,
    onOpenMatcher: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GalSpace.page)
            .padding(top = GalSpace.md, bottom = GalSpace.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "AG Store",
                style = MaterialTheme.typography.headlineLarge,
                color = scheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            if (state.loading) {
                GalLoading()
            } else if (state.homeFeed.pendingMatchCount > 0) {
                IconButton(onClick = onOpenMatcher) {
                    BadgedBox(
                        badge = { Badge { Text(state.homeFeed.pendingMatchCount.toString()) } },
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "待确认匹配",
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(GalSpace.xs))
        SearchField(value = state.keyword, onValueChange = onKeywordChange)
    }
}

@Composable
private fun RecommendationContent(
    state: GameListUiState,
    onGameClick: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onKeywordChange: (String) -> Unit,
    onOpenMatcher: () -> Unit,
    onRetrySearch: () -> Unit,
) {
    val feed = state.homeFeed
    val recommendations = feed.recommendations
    val imageContext = LocalPlatformContext.current
    val density = LocalDensity.current

    // 预取主视觉前几张封面，翻页时直接命中 Coil 内存缓存。
    LaunchedEffect(recommendations) {
        val width = with(density) { 400.dp.roundToPx() }
        val height = with(density) { GalSize.heroHeight.roundToPx() }
        recommendations.take(5).forEach { recommendation ->
            recommendation.coverUrl?.takeIf { it.startsWith("https://") }?.let { url ->
                SingletonImageLoader.get(imageContext).enqueue(
                    ImageRequest.Builder(imageContext)
                        .data(url)
                        .size(width, height)
                        .scale(Scale.FILL)
                        .crossfade(150)
                        .build(),
                )
            }
        }
    }

    if (state.loading && recommendations.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { GalLoading() }
        return
    }
    if (recommendations.isEmpty()) {
        HomeEmpty(
            state = state,
            onKeywordChange = onKeywordChange,
            onOpenMatcher = onOpenMatcher,
            onRetrySearch = onRetrySearch,
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "hero") {
            Spacer(Modifier.height(GalSpace.sm))
            FeaturedCarousel(
                recommendations = recommendations.take(3),
                favorites = state.favorites,
                onGameClick = onGameClick,
                onToggleFavorite = onToggleFavorite,
            )
            Spacer(Modifier.height(GalSpace.xl))
        }
        if (recommendations.size > 3) {
            item(key = "more-title") {
                Text(
                    text = "更多推荐",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = GalSpace.page),
                )
                Spacer(Modifier.height(GalSpace.sm))
            }
            item(key = "more-row") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = GalSpace.page),
                    horizontalArrangement = Arrangement.spacedBy(GalSpace.md),
                ) {
                    items(recommendations.drop(3), key = { "pick-" + it.workId }) { recommendation ->
                        PosterCard(
                            title = recommendation.title,
                            coverAsset = null,
                            coverUrl = recommendation.coverUrl,
                            onClick = { onGameClick(recommendation.workId) },
                        )
                    }
                }
            }
        }
        if (state.showMetadataOnly && feed.metadataOnly.isNotEmpty()) {
            item(key = "meta-title") {
                Spacer(Modifier.height(GalSpace.xl))
                Text(
                    text = "仅有资料",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = GalSpace.page),
                )
                Spacer(Modifier.height(GalSpace.sm))
            }
            item(key = "meta-row") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = GalSpace.page),
                    horizontalArrangement = Arrangement.spacedBy(GalSpace.md),
                ) {
                    items(feed.metadataOnly, key = { "meta-" + it.id }) { work ->
                        PosterCard(
                            title = work.title,
                            coverAsset = work.coverAsset,
                            coverUrl = work.coverUrl,
                            onClick = { onGameClick(work.id) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeEmpty(
    state: GameListUiState,
    onKeywordChange: (String) -> Unit,
    onOpenMatcher: () -> Unit,
    onRetrySearch: () -> Unit,
) {
    val suggestions = listOf("CLANNAD", "心跳文学部", "Doki Doki Literature Club")
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "empty") {
            EmptyState(
                title = if (state.discoveredWorks.isNotEmpty()) "推荐池还是空的" else "搜索想读的故事",
                icon = Icons.Filled.Search,
                action = {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(GalSpace.sm, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(GalSpace.sm),
                    ) {
                        suggestions.forEach { suggestion ->
                            SuggestionChip(
                                onClick = { onKeywordChange(suggestion) },
                                label = { Text(suggestion) },
                            )
                        }
                    }
                },
            )
        }
        if (state.homeFeed.pendingMatchCount > 0) {
            item(key = "pending") {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(onClick = onOpenMatcher) {
                        Text("处理 " + state.homeFeed.pendingMatchCount + " 条待确认匹配")
                    }
                }
            }
        }
        state.error?.let { error ->
            item(key = "error") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GalSpace.page),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = onRetrySearch) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(GalSpace.xs))
                        Text("重试")
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedCarousel(
    recommendations: List<HomeRecommendation>,
    favorites: Set<String>,
    onGameClick: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { recommendations.size })
    val dragged by pagerState.interactionSource.collectIsDraggedAsState()
    val motion = MaterialTheme.motionScheme

    LaunchedEffect(recommendations.size, dragged, motion) {
        if (recommendations.size <= 1 || dragged) return@LaunchedEffect
        while (true) {
            delay(6000)
            if (!pagerState.isScrollInProgress) {
                pagerState.animateScrollToPage(
                    page = (pagerState.currentPage + 1) % recommendations.size,
                    animationSpec = motion.slowSpatialSpec(),
                )
            }
        }
    }

    Column {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = GalSpace.page),
            pageSpacing = GalSpace.md,
            beyondViewportPageCount = 1,
        ) { page ->
            val recommendation = recommendations[page]
            HeroCard(
                recommendation = recommendation,
                page = page,
                pagerState = pagerState,
                isFavorite = favorites.contains(recommendation.workId),
                onClick = { onGameClick(recommendation.workId) },
                onToggleFavorite = { onToggleFavorite(recommendation.workId) },
            )
        }
        Spacer(Modifier.height(GalSpace.md))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            recommendations.indices.forEach { index ->
                val selected = pagerState.currentPage == index
                val width by animateDpAsState(
                    targetValue = if (selected) 24.dp else 8.dp,
                    animationSpec = spring(dampingRatio = 0.7f, stiffness = 300f),
                    label = "dotWidth",
                )
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp)
                        .height(8.dp)
                        .width(width)
                        .clip(CircleShape)
                        .background(
                            if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                        ),
                )
            }
        }
    }
}

@Composable
private fun HeroCard(
    recommendation: HomeRecommendation,
    page: Int,
    pagerState: PagerState,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val shape = MaterialTheme.shapes.extraLarge
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(GalSize.heroHeight)
            .clip(shape)
            .clickable(onClick = onClick),
    ) {
        CoverArt(
            assetPath = null,
            url = recommendation.coverUrl,
            title = recommendation.title,
            shape = shape,
            requestWidth = 400.dp,
            requestHeight = GalSize.heroHeight,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val offset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                    translationX = -offset * 28.dp.toPx()
                    scaleX = 1.08f
                    scaleY = 1.08f
                },
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to GalOverlay.scrimFade,
                        0.5f to GalOverlay.scrimSoft,
                        1f to GalOverlay.scrimStrong,
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(GalSpace.sm)
                .clip(CircleShape)
                .background(GalOverlay.scrimSoft),
        ) {
            AnimatedHeartButton(
                isFavorite = isFavorite,
                onToggle = onToggleFavorite,
                overlay = true,
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(GalSpace.xl),
        ) {
            Text(
                text = recommendation.title,
                style = MaterialTheme.typography.headlineMedium,
                color = GalOverlay.onImage,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!recommendation.originalTitle.isNullOrBlank()) {
                Spacer(Modifier.height(GalSpace.xs))
                Text(
                    text = recommendation.originalTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = GalOverlay.onImageMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (recommendation.developer.isNotBlank()) {
                Spacer(Modifier.height(GalSpace.xs))
                Text(
                    text = recommendation.developer,
                    style = MaterialTheme.typography.labelLarge,
                    color = GalOverlay.onImageMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PosterCard(
    title: String,
    coverAsset: String?,
    coverUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(GalSize.posterWidth)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick),
    ) {
        CoverArt(
            assetPath = coverAsset,
            url = coverUrl,
            title = title,
            shape = MaterialTheme.shapes.medium,
            requestWidth = 128.dp,
            requestHeight = 176.dp,
            modifier = Modifier
                .width(GalSize.posterWidth)
                .height(GalSize.posterHeight),
        )
        Spacer(Modifier.height(GalSpace.sm))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = GalSpace.xs),
        )
    }
}

@Composable
private fun SearchResultsContent(
    state: GameListUiState,
    visibleResults: List<SearchWork>,
    onGameClick: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRetrySearch: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = GalSpace.page, vertical = GalSpace.sm),
        verticalArrangement = Arrangement.spacedBy(GalSpace.sm),
    ) {
        item(key = "search-head") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "搜索结果",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                if (state.discovered.loading) {
                    GalLoading()
                }
            }
        }
        if (visibleResults.isNotEmpty()) {
            itemsIndexed(
                items = visibleResults,
                key = { _, work -> "remote-" + work.id },
            ) { index, work ->
                GameListRow(
                    title = work.title,
                    subtitle = work.developer.ifBlank { work.allSourceNames.joinToString(" / ") },
                    coverAsset = work.coverAsset,
                    coverUrl = work.coverUrl,
                    isFavorite = state.favorites.contains(work.id),
                    onClick = { onGameClick(work.id) },
                    onToggleFavorite = { onToggleFavorite(work.id) },
                    modifier = Modifier.staggeredReveal(index),
                )
            }
        } else if (!state.discovered.loading) {
            item(key = "search-empty") {
                EmptyState(
                    title = "没有找到作品",
                    detail = state.discovered.message ?: "换个名字或缩写试试",
                    icon = Icons.Filled.Search,
                    action = {
                        TextButton(onClick = onRetrySearch) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(GalSpace.xs))
                            Text("重试")
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun GameListRow(
    title: String,
    subtitle: String,
    coverAsset: String?,
    coverUrl: String?,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GalCard(modifier = modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = if (subtitle.isNotBlank()) {
                {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                null
            },
            leadingContent = {
                CoverArt(
                    assetPath = coverAsset,
                    url = coverUrl,
                    title = title,
                    shape = MaterialTheme.shapes.small,
                    requestWidth = 48.dp,
                    requestHeight = 64.dp,
                    modifier = Modifier
                        .width(48.dp)
                        .height(64.dp),
                )
            },
            trailingContent = {
                AnimatedHeartButton(isFavorite = isFavorite, onToggle = onToggleFavorite)
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier
                .clip(MaterialTheme.shapes.large)
                .clickable(onClick = onClick),
        )
    }
}
