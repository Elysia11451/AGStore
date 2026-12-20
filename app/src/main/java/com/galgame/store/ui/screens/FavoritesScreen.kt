package com.galgame.store.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.galgame.store.ui.GameListUiState
import com.galgame.store.ui.components.AnimatedHeartButton
import com.galgame.store.ui.components.CoverArt
import com.galgame.store.ui.components.EmptyState
import com.galgame.store.ui.components.staggeredReveal
import com.galgame.store.ui.theme.GalOverlay
import com.galgame.store.ui.theme.GalSpace

/** 收藏页：两列封面墙，只有封面、标题和收藏按钮。 */
@Composable
fun FavoritesScreen(
    state: GameListUiState,
    onGameClick: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val favorites = state.favoriteGames
    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = "收藏",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier
                .padding(horizontal = GalSpace.page)
                .padding(top = GalSpace.md, bottom = GalSpace.sm),
        )
        if (favorites.isEmpty()) {
            EmptyState(
                title = "暂无收藏",
                icon = Icons.Filled.Favorite,
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = GalSpace.page,
                    end = GalSpace.page,
                    top = GalSpace.sm,
                    bottom = GalSpace.xxl,
                ),
                horizontalArrangement = Arrangement.spacedBy(GalSpace.md),
                verticalArrangement = Arrangement.spacedBy(GalSpace.lg),
            ) {
                itemsIndexed(
                    items = favorites,
                    key = { _, game -> game.id },
                ) { index, game ->
                    Column(
                        modifier = Modifier
                            .staggeredReveal(index)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { onGameClick(game.id) },
                    ) {
                        Box {
                            CoverArt(
                                assetPath = game.coverAsset,
                                url = game.coverUrl,
                                title = game.title,
                                shape = MaterialTheme.shapes.medium,
                                requestWidth = 160.dp,
                                requestHeight = 212.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(3f / 4f),
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(GalSpace.xs)
                                    .clip(CircleShape)
                                    .background(GalOverlay.scrimSoft),
                            ) {
                                AnimatedHeartButton(
                                    isFavorite = true,
                                    onToggle = { onToggleFavorite(game.id) },
                                    overlay = true,
                                )
                            }
                        }
                        Spacer(Modifier.height(GalSpace.sm))
                        Text(
                            text = game.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(bottom = GalSpace.xs),
                        )
                    }
                }
            }
        }
    }
}
