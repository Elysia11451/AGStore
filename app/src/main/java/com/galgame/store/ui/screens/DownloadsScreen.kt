@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.galgame.store.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.galgame.store.data.download.DownloadStatus
import com.galgame.store.data.download.DownloadTask
import com.galgame.store.ui.components.EmptyState
import com.galgame.store.ui.components.GalCard
import com.galgame.store.ui.downloadProgress
import com.galgame.store.ui.downloadStatusText
import com.galgame.store.ui.formatByteSize
import com.galgame.store.ui.theme.GalSpace

/** 下载任务页：官方 ListItem + 官方波浪进度，只保留状态与一个动作按钮。 */
@Composable
fun DownloadsScreen(
    downloads: Map<String, DownloadTask>,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tasks = remember(downloads) {
        downloads.values.sortedWith(
            compareByDescending<DownloadTask> { it.status == DownloadStatus.RUNNING }
                .thenByDescending { it.status == DownloadStatus.QUEUED }
                .thenByDescending { it.updatedAtMillis },
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = "下载",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier
                .padding(horizontal = GalSpace.page)
                .padding(top = GalSpace.md, bottom = GalSpace.sm),
        )
        if (tasks.isEmpty()) {
            EmptyState(
                title = "暂无下载",
                icon = Icons.Filled.KeyboardArrowDown,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = GalSpace.page, vertical = GalSpace.sm),
                verticalArrangement = Arrangement.spacedBy(GalSpace.sm),
            ) {
                items(tasks, key = { it.id }) { task ->
                    TaskRow(
                        task = task,
                        onCancel = onCancel,
                        onRetry = onRetry,
                        onOpen = onOpen,
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskRow(
    task: DownloadTask,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val running = task.status == DownloadStatus.RUNNING || task.status == DownloadStatus.QUEUED
    GalCard(modifier = Modifier.fillMaxWidth()) {
        val (icon, tint) = when (task.status) {
            DownloadStatus.COMPLETED -> Icons.Filled.CheckCircle to scheme.primary
            DownloadStatus.FAILED, DownloadStatus.CANCELLED -> Icons.Filled.Warning to scheme.error
            else -> Icons.Filled.KeyboardArrowDown to scheme.primary
        }
        ListItem(
            headlineContent = {
                Text(
                    text = task.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                Column {
                    Text(
                        text = downloadStatusText(task) +
                            (formatByteSize(task.bytesReceived)?.let { " · " + it } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (task.status == DownloadStatus.FAILED) {
                            scheme.error
                        } else {
                            scheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (running) {
                        Spacer(Modifier.height(6.dp))
                        LinearWavyProgressIndicator(
                            progress = { downloadProgress(task) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            leadingContent = {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(scheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            trailingContent = {
                when (task.status) {
                    DownloadStatus.COMPLETED -> IconButton(onClick = { onOpen(task.id) }) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "打开")
                    }

                    DownloadStatus.FAILED, DownloadStatus.CANCELLED -> IconButton(onClick = { onRetry(task.id) }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "重试")
                    }

                    else -> IconButton(onClick = { onCancel(task.id) }) {
                        Icon(Icons.Filled.Close, contentDescription = "取消")
                    }
                }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}
