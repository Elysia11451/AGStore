@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.galgame.store.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.galgame.store.data.matcher.MatchStatus
import com.galgame.store.data.matcher.MatcherStats
import com.galgame.store.data.matcher.WorkSourceMatch
import com.galgame.store.ui.components.GalLoading
import com.galgame.store.ui.components.GalTopBar
import com.galgame.store.ui.theme.GalSpace

/** 作品匹配：待确认卡片带两个按钮，已确认只留一行。 */
@Composable
fun MatcherScreen(
    matches: List<WorkSourceMatch>,
    stats: MatcherStats,
    running: Boolean,
    onBack: () -> Unit,
    onConfirm: (String) -> Unit,
    onReject: (String) -> Unit,
    onRematch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pending = remember(matches) {
        matches.filter { it.matchStatus == MatchStatus.REVIEW_REQUIRED }
            .sortedByDescending { it.confidenceScore }
    }
    val confirmed = remember(matches) {
        matches.filter { it.matchStatus.isConfirmed }
            .sortedWith(
                compareByDescending<WorkSourceMatch> { it.matchStatus == MatchStatus.MANUAL_CONFIRMED }
                    .thenByDescending { it.confidenceScore },
            )
    }

    Column(modifier = modifier.fillMaxSize()) {
        GalTopBar(
            title = "作品匹配",
            onBack = onBack,
            actions = {
                IconButton(onClick = onRematch, enabled = !running) {
                    if (running) {
                        GalLoading(Modifier.size(20.dp))
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = "重新匹配")
                    }
                }
            },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = GalSpace.page, end = GalSpace.page, bottom = GalSpace.xxxl),
            verticalArrangement = Arrangement.spacedBy(GalSpace.sm),
        ) {
            item(key = "stats") {
                Text(
                    text = "已确认 " + stats.confirmed + " · 待确认 " + stats.reviewRequired,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = GalSpace.xs),
                )
            }
            item(key = "pending-title") { GroupLabel("待确认") }
            if (pending.isEmpty()) {
                item(key = "pending-empty") {
                    Text(
                        text = "没有待确认的匹配",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(pending, key = { "pending-" + it.id }) { match ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(modifier = Modifier.padding(GalSpace.page)) {
                            Text(
                                text = match.providerWorkTitle ?: match.providerWorkId,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(GalSpace.xs))
                            Text(
                                text = "→ " + (match.candidateVndbTitle ?: match.vndbId) +
                                    " · " + match.confidenceScore + " 分",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(GalSpace.md))
                            Row(horizontalArrangement = Arrangement.spacedBy(GalSpace.sm)) {
                                Button(onClick = { onConfirm(match.id) }) { Text("确认") }
                                OutlinedButton(onClick = { onReject(match.id) }) { Text("拒绝") }
                            }
                        }
                    }
                }
            }
            item(key = "confirmed-title") { GroupLabel("已确认") }
            if (confirmed.isEmpty()) {
                item(key = "confirmed-empty") {
                    Text(
                        text = "暂无",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(confirmed.take(30), key = { "confirmed-" + it.id }) { match ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = match.providerWorkTitle ?: match.providerWorkId,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = match.vndbId + " · " + match.confidenceScore + " 分",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        )
                    }
                }
            }
            if (stats.unmatched > 0) {
                item(key = "unmatched") {
                    Text(
                        text = "未匹配 " + stats.unmatched,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = GalSpace.sm),
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = GalSpace.md),
    )
}
