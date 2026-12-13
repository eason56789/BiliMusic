package com.bilimusic.ui.screens.charts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bilimusic.data.model.ChartSection
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.ui.components.BiliAsyncImage
import com.bilimusic.ui.components.SourceBadge

/**
 * 排行榜页：顶部音源 + 榜单目录选择，下方展示选中榜单曲目。
 *
 * 播放动作通过回调上交宿主：单曲 [onPlaySong]、整榜 [onPlayAll]，
 * 页面本体不直接操作播放器单例。
 */
@Composable
fun ChartsScreen(
    viewModel: ChartsViewModel = hiltViewModel(),
    onPlaySong: (Music) -> Unit = {},
    onPlayAll: (List<Music>) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    var sourceFilter by remember { mutableStateOf<MusicSource?>(null) }

    val availableSources = remember(uiState.catalog) {
        uiState.catalog.map { it.source }.distinct()
    }
    val visibleCatalog = remember(uiState.catalog, sourceFilter) {
        if (sourceFilter == null) uiState.catalog else uiState.catalog.filter { it.source == sourceFilter }
    }

    Column(Modifier.fillMaxSize()) {
        // 头部
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("排行榜", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            IconButton(onClick = { viewModel.retry() }) {
                Icon(Icons.Filled.Refresh, contentDescription = "刷新", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // 音源筛选
        if (availableSources.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = sourceFilter == null,
                        onClick = { sourceFilter = null },
                        label = { Text("全部") }
                    )
                }
                items(availableSources) { source ->
                    FilterChip(
                        selected = sourceFilter == source,
                        onClick = { sourceFilter = source },
                        label = { Text(source.label) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // 榜单目录
        if (uiState.catalog.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visibleCatalog, key = { it.id }) { chart ->
                    FilterChip(
                        selected = chart.id == uiState.selectedChartId,
                        onClick = { viewModel.selectChart(chart.id) },
                        label = { Text(chart.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { SourceBadge(chart.source) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // 曲目区：加载 / 错误 / 空 / 内容 四态
        Box(Modifier.fillMaxSize()) {
            when {
                uiState.isCatalogLoading && uiState.catalog.isEmpty() ->
                    ChartsCenterHint { LoadingIndicator() }

                uiState.catalogError != null ->
                    ChartsErrorState(
                        message = uiState.catalogError ?: "榜单目录获取失败",
                        onRetry = viewModel::retry
                    )

                uiState.catalog.isEmpty() ->
                    ChartsEmptyState(message = "暂无榜单")

                uiState.isSectionLoading ->
                    ChartsCenterHint { LoadingIndicator() }

                uiState.sectionError != null ->
                    ChartsErrorState(
                        message = uiState.sectionError ?: "榜单曲目获取失败",
                        onRetry = viewModel::retry
                    )

                uiState.section == null ->
                    ChartsEmptyState(message = "从上方选择一个榜单")

                uiState.section!!.songs.isEmpty() ->
                    ChartsEmptyState(message = "该榜单暂无曲目")

                else -> ChartContent(
                    section = uiState.section!!,
                    onPlaySong = onPlaySong,
                    onPlayAll = onPlayAll
                )
            }
        }
    }
}

@Composable
private fun ChartContent(
    section: ChartSection,
    onPlaySong: (Music) -> Unit,
    onPlayAll: (List<Music>) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(MaterialTheme.shapes.small)
            ) {
                if (!section.catalog.coverUrl.isNullOrBlank()) {
                    BiliAsyncImage(
                        model = section.catalog.coverUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.MusicNote,
                            contentDescription = null,
                            modifier = Modifier.size(28.dp),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    section.catalog.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SourceBadge(section.catalog.source)
                    section.catalog.updateHint?.let { hint ->
                        Text(
                            hint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "${section.songs.size} 首",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TextButton(onClick = { onPlayAll(section.songs) }) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("播放全部")
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(section.songs, key = { _, song -> song.id }) { index, song ->
                ChartSongRow(index = index, song = song, onClick = { onPlaySong(song) })
            }
        }
    }
}

@Composable
private fun ChartSongRow(index: Int, song: Music, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${index + 1}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(28.dp)
            )
            if (!song.coverUrl.isNullOrBlank()) {
                BiliAsyncImage(
                    model = song.coverUrl,
                    contentDescription = null,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(MaterialTheme.shapes.small),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    song.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(4.dp))
                    SourceBadge(song.musicSource)
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                formatDuration(song.duration),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ChartsCenterHint(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        content()
    }
}

@Composable
private fun ChartsEmptyState(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Filled.MusicNote,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ChartsErrorState(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onRetry) {
                Icon(Icons.Filled.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("重试")
            }
        }
    }
}

/** 秒 → mm:ss（超 1 小时为 h:mm:ss） */
private fun formatDuration(seconds: Long): String {
    if (seconds <= 0L) return "--:--"
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
    else String.format("%02d:%02d", m, s)
}
