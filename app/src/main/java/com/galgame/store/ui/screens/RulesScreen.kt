@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.galgame.store.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.galgame.store.data.repository.RuleChannel
import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.ProviderCapability
import com.galgame.store.ui.components.GalLoading
import com.galgame.store.ui.components.GalTopBar
import com.galgame.store.ui.theme.GalSpace

private enum class RuleCategory(val label: String) {
    DOWNLOAD("下载"),
    METADATA("资料"),
}

/** 来源规则：一个开关列表；导入、导出、检查收进顶栏。 */
@Composable
fun RulesScreen(
    rules: List<SourceRule>,
    loading: Boolean,
    statuses: Map<String, String>,
    onBack: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onImport: (String) -> String,
    onExport: () -> String,
    onValidate: (String) -> String,
    onOpenRepository: (RuleChannel) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf(RuleCategory.DOWNLOAD) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            message = runCatching {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: return@runCatching "读取失败"
                onImport(text)
            }.getOrElse { "读取失败" }
        }
    }
    val exporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            message = runCatching {
                val text = onExport()
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(text) }
                "已导出"
            }.getOrElse { "导出失败" }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        GalTopBar(
            title = "来源规则",
            onBack = onBack,
            actions = {
                IconButton(onClick = { importer.launch(arrayOf("application/json", "text/plain")) }) {
                    Icon(Icons.Filled.Add, contentDescription = "导入规则")
                }
                IconButton(onClick = { exporter.launch("agstore-rules.json") }) {
                    Icon(Icons.Filled.Share, contentDescription = "导出规则")
                }
                IconButton(onClick = { message = onValidate(onExport()) }) {
                    Icon(Icons.Filled.Check, contentDescription = "检查规则")
                }
            },
        )
        if (loading) {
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
            item(key = "repo") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(GalSpace.sm)) {
                    AssistChip(
                        onClick = {
                            onOpenRepository(
                                if (category == RuleCategory.DOWNLOAD) {
                                    RuleChannel.DOWNLOAD
                                } else {
                                    RuleChannel.METADATA
                                },
                            )
                        },
                        label = { Text("规则仓库") },
                    )
                }
            }
            item(key = "category") {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    RuleCategory.entries.forEachIndexed { index, item ->
                        SegmentedButton(
                            selected = category == item,
                            onClick = { category = item },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = RuleCategory.entries.size,
                            ),
                        ) { Text(item.label) }
                    }
                }
            }
            message?.let { text ->
                item(key = "message") {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (text.contains("失败") || text.contains("无效")) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }
            }
            if (category == RuleCategory.DOWNLOAD) {
                val downloads = rules.filter { ProviderCapability.DOWNLOAD in it.capabilities }
                val resourceSites = downloads.filter { it.sourceKind == DownloadSourceKind.RESOURCE_SITE }
                val officialSites = downloads.filter { it.sourceKind == DownloadSourceKind.OFFICIAL_SITE }
                item(key = "res-title") { GroupLabel("资源网站") }
                if (resourceSites.isEmpty()) {
                    item(key = "res-empty") { Hint("暂无") }
                } else {
                    items(resourceSites, key = { "res-" + it.id }) { rule ->
                        RuleRow(rule, statuses[rule.id], onToggle)
                    }
                }
                item(key = "off-title") { GroupLabel("官方网站") }
                if (officialSites.isEmpty()) {
                    item(key = "off-empty") { Hint("暂无") }
                } else {
                    items(officialSites, key = { "off-" + it.id }) { rule ->
                        RuleRow(rule, statuses[rule.id], onToggle)
                    }
                }
            } else {
                val metadata = rules.filter { ProviderCapability.METADATA in it.capabilities }
                item(key = "meta-title") { GroupLabel("作品资料") }
                if (metadata.isEmpty()) {
                    item(key = "meta-empty") { Hint("暂无") }
                } else {
                    items(metadata, key = { "meta-" + it.id }) { rule ->
                        RuleRow(rule, statuses[rule.id], onToggle)
                    }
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

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun RuleRow(
    rule: SourceRule,
    status: String?,
    onToggle: (String, Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val failed = status?.contains("失败") == true
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainerLow,
    ) {
        ListItem(
            headlineContent = {
                Text(
                    text = rule.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                Text(
                    text = "v" + rule.version + " · " + rule.verification.displayName +
                        if (failed) " · 请求失败" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) scheme.error else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
                        imageVector = Icons.AutoMirrored.Filled.List,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            trailingContent = {
                Switch(checked = rule.enabled, onCheckedChange = { onToggle(rule.id, it) })
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}
