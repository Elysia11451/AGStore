package com.galgame.store.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import com.galgame.store.ui.RepositoryUiState
import com.galgame.store.ui.components.GalLoading
import com.galgame.store.ui.components.GalTopBar
import com.galgame.store.ui.theme.GalSpace

/** 规则仓库：一个检查按钮、一个地址入口、两组列表。 */
@Composable
fun RepositoryScreen(
    state: RepositoryUiState,
    onBack: () -> Unit,
    onCheck: (com.galgame.store.data.repository.RuleChannel) -> Unit,
    onInstall: (com.galgame.store.data.repository.RuleChannel, String) -> Unit,
    onUninstall: (com.galgame.store.data.repository.RuleChannel, String) -> Unit,
    onSetUrl: (com.galgame.store.data.repository.RuleChannel, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    var editingUrl by remember { mutableStateOf(false) }
    var urlDraft by remember(state.indexUrl) { mutableStateOf(state.indexUrl) }
    val channel = state.channel

    Column(modifier = modifier.fillMaxSize()) {
        GalTopBar(title = channel.displayName + "仓库", onBack = onBack)
        if (state.loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                GalLoading()
            }
            return@Column
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = GalSpace.page, end = GalSpace.page, bottom = GalSpace.xxxl),
            verticalArrangement = Arrangement.spacedBy(GalSpace.sm),
        ) {
            item(key = "head") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.repositoryName.isNotBlank()) state.repositoryName else "仓库",
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (state.fromBuiltIn) "内置" else "社区",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    Button(onClick = { onCheck(channel) }) { Text("检查更新") }
                }
            }
            item(key = "url") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (state.indexUrl.isBlank()) "内置仓库" else state.indexUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { editingUrl = true }) { Text("地址") }
                }
            }
            state.message?.let { message ->
                item(key = "message") {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (message.contains("失败") || message.contains("拒绝")) {
                            scheme.error
                        } else {
                            scheme.primary
                        },
                    )
                }
            }
            item(key = "installable-title") { GroupLabel("可安装") }
            if (state.entries.isEmpty()) {
                item(key = "installable-empty") { Hint("暂无规则") }
            } else {
                items(state.entries, key = { "entry-" + it.id }) { entry ->
                    val installed = state.installed.firstOrNull { it.id == entry.id }
                    val action = when {
                        installed == null -> "安装"
                        installed.version < entry.version -> "更新"
                        else -> "已安装"
                    }
                    RepositoryRow(
                        title = entry.name.ifBlank { entry.id },
                        supporting = "v" + entry.version,
                        action = action,
                        enabled = installed == null || installed.version < entry.version,
                        onClick = { onInstall(channel, entry.id) },
                    )
                }
            }
            item(key = "installed-title") { GroupLabel("已安装") }
            if (state.installed.isEmpty()) {
                item(key = "installed-empty") { Hint("暂无") }
            } else {
                items(state.installed, key = { "installed-" + it.id }) { pkg ->
                    RepositoryRow(
                        title = pkg.name.ifBlank { pkg.id },
                        supporting = "v" + pkg.version,
                        action = "卸载",
                        enabled = true,
                        onClick = { onUninstall(channel, pkg.id) },
                    )
                }
            }
        }
    }

    if (editingUrl) {
        AlertDialog(
            onDismissRequest = { editingUrl = false },
            title = { Text("仓库地址") },
            text = {
                Column {
                    Text(
                        text = "留空使用内置仓库",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(GalSpace.sm))
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it },
                        label = { Text("index.json") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    editingUrl = false
                    onSetUrl(channel, urlDraft.trim())
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editingUrl = false }) { Text("取消") }
            },
        )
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

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun RepositoryRow(
    title: String,
    supporting: String,
    action: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        ListItem(
            headlineContent = {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            leadingContent = {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.List,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            trailingContent = {
                TextButton(onClick = onClick, enabled = enabled) { Text(action) }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}
