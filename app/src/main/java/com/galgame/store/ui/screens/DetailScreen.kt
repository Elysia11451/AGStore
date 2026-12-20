@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.galgame.store.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.galgame.store.data.Game
import com.galgame.store.data.download.DownloadStatus
import com.galgame.store.data.download.DownloadTask
import com.galgame.store.data.download.DownloadTaskIds
import com.galgame.store.data.resources.DownloadSource
import com.galgame.store.data.resources.DownloadSourceSummary
import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.search.SynopsisResolver
import com.galgame.store.ui.TranslationUiState
import com.galgame.store.ui.VndbUiState
import com.galgame.store.ui.components.AnimatedHeartButton
import com.galgame.store.ui.components.CoverArt
import com.galgame.store.ui.components.EmptyState
import com.galgame.store.ui.components.ExpandableText
import com.galgame.store.ui.components.GalLoading
import com.galgame.store.ui.components.GalTopBar
import com.galgame.store.ui.downloadProgress
import com.galgame.store.ui.formatByteSize
import com.galgame.store.ui.metadataOrNull
import com.galgame.store.ui.theme.GalOverlay
import com.galgame.store.ui.theme.GalSpace

/**
 * 作品详情：封面沉浸头 + 单一内容板，底部一个主操作「获取」。
 * 获取入口收进底部表单，从详情到开始下载只差两次点击。
 */
@Composable
fun DetailScreen(
    game: Game?,
    isFavorite: Boolean,
    downloadSummary: DownloadSourceSummary,
    downloads: Map<String, DownloadTask>,
    refreshing: Boolean = false,
    vndb: VndbUiState = VndbUiState.Idle,
    translation: TranslationUiState = TranslationUiState.Idle,
    onBack: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenSourcePage: (String) -> Unit,
    onOpenCloud: (String) -> Unit,
    onOpenWithYunX: (String, String?) -> Unit,
    onCopy: (String) -> Unit,
    onStartDownload: (ResourceRecord) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (String) -> Unit,
    onOpenDownloaded: (String) -> Unit,
    onRetry: () -> Unit,
    onRefreshSynopsis: () -> Unit = {},
    onRetryTranslation: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (game == null) {
        Column(modifier = modifier.fillMaxSize()) {
            GalTopBar(title = "详情", onBack = onBack)
            EmptyState(title = "作品不存在", icon = Icons.Filled.Refresh)
        }
        return
    }

    val scheme = MaterialTheme.colorScheme
    val meta = vndb.metadataOrNull
    val aliases = (game.aliases + (meta?.aliases ?: emptyList()))
        .filter { it.isNotBlank() && it != game.title }
        .distinct()
    val originalTitle = game.originalTitle?.takeIf { it.isNotBlank() }
        ?: meta?.originalTitle?.takeIf { it.isNotBlank() }
    val developer = game.developer.ifBlank { meta?.developers?.joinToString(" / ").orEmpty() }
    val releaseYear = game.releaseYear.takeIf { it > 0 } ?: meta?.released?.take(4)?.toIntOrNull()
    val languages = (game.languages + (meta?.languages ?: emptyList())).distinct()
    val platforms = (game.platforms + (meta?.platforms ?: emptyList())).distinct()
    val synopsis = SynopsisResolver.resolve(
        workSummary = game.summary,
        workSource = game.summarySource,
        vndbDescription = meta?.description,
    )
    val canRefreshSynopsis = !game.vndbId.isNullOrBlank() || meta != null

    val entries = remember(downloadSummary) {
        downloadSummary.sources.flatMap { source ->
            source.posts.flatMap { post -> post.entries.map { entry -> source to entry } }
        }
    }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(bottom = 88.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(400.dp),
            ) {
                CoverArt(
                    assetPath = game.coverAsset,
                    url = game.coverUrl,
                    title = game.title,
                    shape = RectangleShape,
                    contentScale = ContentScale.Crop,
                    requestWidth = 440.dp,
                    requestHeight = 440.dp,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationY = scrollState.value * 0.35f
                            scaleX = 1.08f
                            scaleY = 1.08f
                        },
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to GalOverlay.scrimSoft,
                                0.4f to GalOverlay.scrimFade,
                                0.78f to GalOverlay.scrimSoft,
                                1f to GalOverlay.scrimStrong,
                            ),
                        ),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = GalOverlay.scrimSoft,
                            contentColor = GalOverlay.onImage,
                        ),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(GalOverlay.scrimSoft),
                    ) {
                        AnimatedHeartButton(
                            isFavorite = isFavorite,
                            onToggle = { onToggleFavorite(game.id) },
                            overlay = true,
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = GalSpace.xl, vertical = GalSpace.xxl),
                ) {
                    Text(
                        text = game.title,
                        style = MaterialTheme.typography.headlineLarge,
                        color = GalOverlay.onImage,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!originalTitle.isNullOrBlank() && originalTitle != game.title) {
                        Spacer(Modifier.height(GalSpace.xs))
                        Text(
                            text = originalTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = GalOverlay.onImageMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (developer.isNotBlank() || releaseYear != null) {
                        Spacer(Modifier.height(GalSpace.sm))
                        Text(
                            text = listOfNotNull(
                                developer.takeIf { it.isNotBlank() },
                                releaseYear?.let { it.toString() },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelLarge,
                            color = GalOverlay.onImageMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = (-24).dp),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = scheme.surface,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GalSpace.page)
                        .padding(top = GalSpace.xl, bottom = GalSpace.xxl),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "简介",
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (canRefreshSynopsis) {
                            IconButton(onClick = onRefreshSynopsis) {
                                Icon(Icons.Filled.Refresh, contentDescription = "刷新简介")
                            }
                        }
                    }
                    if (translation is TranslationUiState.Available && synopsis.available) {
                        var showTranslation by rememberSaveable { mutableStateOf(true) }
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = !showTranslation,
                                onClick = { showTranslation = false },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            ) { Text("原文") }
                            SegmentedButton(
                                selected = showTranslation,
                                onClick = { showTranslation = true },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            ) { Text("译文") }
                        }
                        Spacer(Modifier.height(GalSpace.sm))
                        ExpandableText(
                            text = if (showTranslation) translation.text else synopsis.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurface,
                            collapsedLines = 6,
                        )
                    } else if (synopsis.available) {
                        ExpandableText(
                            text = synopsis.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurface,
                            collapsedLines = 6,
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "暂无简介",
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            if (canRefreshSynopsis) {
                                TextButton(onClick = onRefreshSynopsis) { Text("获取") }
                            }
                        }
                    }
                    when (translation) {
                        is TranslationUiState.Loading -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GalLoading(Modifier.size(18.dp))
                                Spacer(Modifier.width(GalSpace.sm))
                                Text(
                                    text = "翻译中",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }

                        is TranslationUiState.Failed -> {
                            TextButton(onClick = onRetryTranslation) { Text("重试翻译") }
                        }

                        else -> Unit
                    }

                    val infoRows = listOfNotNull(
                        developer.takeIf { it.isNotBlank() }?.let { "开发商" to it },
                        releaseYear?.takeIf { it > 0 }?.let { "发行" to it.toString() + " 年" },
                        languages.takeIf { it.isNotEmpty() }?.let { "语言" to it.joinToString(" / ") },
                        platforms.takeIf { it.isNotEmpty() }?.let { "平台" to it.joinToString(" / ") },
                        aliases.takeIf { it.isNotEmpty() }?.let { "别名" to it.joinToString(" / ") },
                    )
                    if (infoRows.isNotEmpty() || game.genres.isNotEmpty()) {
                        Spacer(Modifier.height(GalSpace.xl))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.extraLarge,
                            color = scheme.surfaceContainerLow,
                        ) {
                            Column(modifier = Modifier.padding(GalSpace.page)) {
                                infoRows.forEach { (label, value) -> InfoRow(label, value) }
                                if (game.genres.isNotEmpty()) {
                                    if (infoRows.isNotEmpty()) Spacer(Modifier.height(GalSpace.sm))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(GalSpace.sm),
                                        verticalArrangement = Arrangement.spacedBy(GalSpace.sm),
                                    ) {
                                        game.genres.take(8).forEach { genre ->
                                            SuggestionChip(
                                                onClick = {},
                                                label = { Text(genre) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            color = scheme.surfaceContainer,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GalSpace.page, vertical = GalSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (entries.isNotEmpty()) {
                    Button(
                        onClick = { showPicker = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(GalSpace.row),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(GalSpace.xs))
                        Text("获取", style = MaterialTheme.typography.titleMedium)
                    }
                } else {
                    FilledTonalButton(
                        onClick = onRetry,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(GalSpace.row),
                    ) {
                        Text("重新搜索来源", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }

    if (showPicker) {
        EntrySheet(
            title = game.title,
            coverAsset = game.coverAsset,
            coverUrl = game.coverUrl,
            entries = entries,
            downloads = downloads,
            refreshing = refreshing,
            onDismiss = { showPicker = false },
            onStartDownload = onStartDownload,
            onCancelDownload = onCancelDownload,
            onRetryDownload = onRetryDownload,
            onOpenDownloaded = onOpenDownloaded,
            onOpenSourcePage = onOpenSourcePage,
            onOpenCloud = onOpenCloud,
            onOpenWithYunX = onOpenWithYunX,
            onCopy = onCopy,
            onRetry = onRetry,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun EntrySheet(
    title: String,
    coverAsset: String?,
    coverUrl: String?,
    entries: List<Pair<DownloadSource, ResourceRecord>>,
    downloads: Map<String, DownloadTask>,
    refreshing: Boolean,
    onDismiss: () -> Unit,
    onStartDownload: (ResourceRecord) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (String) -> Unit,
    onOpenDownloaded: (String) -> Unit,
    onOpenSourcePage: (String) -> Unit,
    onOpenCloud: (String) -> Unit,
    onOpenWithYunX: (String, String?) -> Unit,
    onCopy: (String) -> Unit,
    onRetry: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverArt(
                    assetPath = coverAsset,
                    url = coverUrl,
                    title = title,
                    shape = MaterialTheme.shapes.small,
                    requestWidth = 44.dp,
                    requestHeight = 56.dp,
                    modifier = Modifier
                        .width(44.dp)
                        .height(56.dp),
                )
                Spacer(Modifier.width(GalSpace.md))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (entries.isNotEmpty()) {
                        val sourceNames = entries.map { it.first.name }.distinct()
                        Text(
                            text = sourceNames.joinToString(" / ") + " · " + entries.size + " 个入口",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (refreshing) {
                LinearWavyProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
            if (entries.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "暂无可用入口",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(GalSpace.md))
                    Button(onClick = onRetry) { Text("重新搜索") }
                }
            } else {
                val groups = entries.groupBy { it.first.id }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    groups.forEach { (sourceId, sourceEntries) ->
                        val source = sourceEntries.first().first
                        item(key = "source-" + sourceId) {
                            SourceGroupHeader(
                                name = source.name,
                                count = sourceEntries.size,
                            )
                        }
                        itemsIndexed(
                            items = sourceEntries,
                            key = { index, item -> sourceId + "-" + item.second.id + "-" + index },
                        ) { _, item ->
                            EntryRow(
                                source = item.first,
                                entry = item.second,
                                downloads = downloads,
                                onStartDownload = onStartDownload,
                                onCancelDownload = onCancelDownload,
                                onRetryDownload = onRetryDownload,
                                onOpenDownloaded = onOpenDownloaded,
                                onOpenSourcePage = onOpenSourcePage,
                                onOpenCloud = onOpenCloud,
                                onOpenWithYunX = onOpenWithYunX,
                                onCopy = onCopy,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceGroupHeader(name: String, count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = count.toString() + " 个入口",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EntryRow(
    source: DownloadSource,
    entry: ResourceRecord,
    downloads: Map<String, DownloadTask>,
    onStartDownload: (ResourceRecord) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (String) -> Unit,
    onOpenDownloaded: (String) -> Unit,
    onOpenSourcePage: (String) -> Unit,
    onOpenCloud: (String) -> Unit,
    onOpenWithYunX: (String, String?) -> Unit,
    onCopy: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val task = entry.directDownloadUrl?.let { url ->
        downloads[DownloadTaskIds.of(entry.workId, entry.id, url)]
    }
    val host = entry.shareHosts.firstOrNull()?.takeIf { it.isNotBlank() }
        ?: entry.fileName?.takeIf { it.isNotBlank() }
        ?: entry.pageTitle.takeIf { it.isNotBlank() }
        ?: source.name
    val supporting = buildList {
        if (source.name.isNotBlank() && source.name != host) add(source.name)
        add(entry.access.displayName)
        entry.fileSizeBytes?.let { size -> formatByteSize(size)?.let { add(it) } }
        entry.shareCode?.takeIf { it.isNotBlank() }?.let { add("提取码 " + it) }
    }.joinToString(" · ")
    val busy = task != null && (task.status == DownloadStatus.RUNNING || task.status == DownloadStatus.QUEUED)
    val completed = task?.status == DownloadStatus.COMPLETED
    val failed = task?.status == DownloadStatus.FAILED || task?.status == DownloadStatus.CANCELLED

    val onClick: () -> Unit = {
        when (entry.access) {
            ResourceAccess.CLOUD -> {
                val url = entry.shareUrl
                if (url != null) onOpenWithYunX(url, entry.shareCode) else onOpenCloud(entry.pageUrl)
            }

            ResourceAccess.DIRECT -> when {
                completed && task != null -> onOpenDownloaded(task.id)
                busy -> Unit
                task == null -> onStartDownload(entry)
                else -> onRetryDownload(task.id)
            }

            else -> onOpenSourcePage(entry.pageUrl)
        }
    }

    ListItem(
        headlineContent = {
            Text(
                text = host,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            Column {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (busy && task != null) {
                    Spacer(Modifier.height(6.dp))
                    LinearWavyProgressIndicator(
                        progress = { downloadProgress(task) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (failed && task?.error != null) {
                    Text(
                        text = task.error,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        leadingContent = { AccessBadge(entry.access) },
        trailingContent = {
            when {
                entry.access == ResourceAccess.CLOUD -> IconButton(
                    onClick = { onCopy(entry.shareUrl ?: entry.pageUrl) },
                ) {
                    Icon(Icons.Filled.Share, contentDescription = "复制链接")
                }

                entry.access == ResourceAccess.DIRECT && busy && task != null -> IconButton(
                    onClick = { onCancelDownload(task.id) },
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "取消下载")
                }

                entry.access == ResourceAccess.DIRECT && completed && task != null -> IconButton(
                    onClick = { onOpenDownloaded(task.id) },
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "打开")
                }

                entry.access == ResourceAccess.DIRECT -> IconButton(
                    onClick = { if (task == null) onStartDownload(entry) else onRetryDownload(task.id) },
                ) {
                    Icon(
                        imageVector = if (failed) Icons.Filled.Refresh else Icons.Filled.KeyboardArrowDown,
                        contentDescription = if (failed) "重试下载" else "下载",
                    )
                }

                else -> IconButton(onClick = { onCopy(entry.pageUrl) }) {
                    Icon(Icons.Filled.Share, contentDescription = "复制链接")
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun AccessBadge(access: ResourceAccess) {
    val scheme = MaterialTheme.colorScheme
    val (label, container, content) = when (access) {
        ResourceAccess.CLOUD -> Triple("网", scheme.tertiaryContainer, scheme.onTertiaryContainer)
        ResourceAccess.DIRECT -> Triple("直", scheme.primaryContainer, scheme.onPrimaryContainer)
        ResourceAccess.OFFICIAL_STORE -> Triple("官", scheme.secondaryContainer, scheme.onSecondaryContainer)
        else -> Triple("页", scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(container),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = content,
        )
    }
}
