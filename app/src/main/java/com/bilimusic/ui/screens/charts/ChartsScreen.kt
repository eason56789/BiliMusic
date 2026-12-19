package com.bilimusic.ui.screens.charts

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bilimusic.data.model.ChartSection
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.ui.components.BiliAsyncImage
import com.bilimusic.ui.components.SourceBadge
import com.bilimusic.ui.components.bottomScrollPadding
import com.bilimusic.ui.components.neri.NeriGlassIconButton
import com.bilimusic.ui.components.neri.NeriGroupCard
import com.bilimusic.ui.components.neri.NeriLargeTopBar
import com.bilimusic.ui.components.neri.NeriSongRow
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import com.bilimusic.ui.theme.neri.NeriMotion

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
        NeriLargeTopBar(
            title = "榜单",
            actions = {
                NeriGlassIconButton(
                    icon = Icons.Filled.Refresh,
                    contentDescription = "刷新",
                    onClick = { viewModel.retry() },
                    glass = false,
                    containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        )

        // 音源筛选
        if (availableSources.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    CleanChoiceChip(
                        label = "全部",
                        selected = sourceFilter == null,
                        onClick = { sourceFilter = null }
                    )
                }
                items(availableSources) { source ->
                    CleanChoiceChip(
                        label = source.label,
                        selected = sourceFilter == source,
                        onClick = { sourceFilter = source }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // 榜单目录
        if (uiState.catalog.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visibleCatalog, key = { it.id }) { chart ->
                    CleanChoiceChip(
                        label = chart.name,
                        selected = chart.id == uiState.selectedChartId,
                        onClick = { viewModel.selectChart(chart.id) },
                        leading = { SourceBadge(chart.source) }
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
    val tokens = LocalNeriDesign.current
    Column(Modifier.fillMaxSize()) {
        NeriGroupCard(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(tokens.coverLargeShape)
                ) {
                    BiliAsyncImage(
                        model = section.catalog.coverUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
                Spacer(Modifier.width(12.dp))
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
                Spacer(Modifier.width(8.dp))
                SolidPrimaryPill(
                    text = "播放全部",
                    icon = Icons.Filled.PlayArrow,
                    onClick = { onPlayAll(section.songs) }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = bottomScrollPadding(20.dp)),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(section.songs, key = { _, song -> song.id }) { index, song ->
                NeriSongRow(
                    title = song.title,
                    subtitle = song.artist,
                    onClick = { onPlaySong(song) },
                    coverUrl = song.coverUrl,
                    index = index + 1,
                    trailing = {
                        SourceBadge(song.musicSource)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            formatDuration(song.duration),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )
            }
        }
    }
}

/** Clean 实心 primary 胶囊按钮。 */
@Composable
private fun SolidPrimaryPill(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.primary, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = colors.onPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Clean 筛选胶囊：选中 primary 14% 淡底，未选中 onSurface 6% 底。 */
@Composable
private fun CleanChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    leading: @Composable (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (selected) colors.primary.copy(alpha = 0.14f) else colors.onSurface.copy(alpha = 0.06f),
        animationSpec = NeriMotion.smooth(),
        label = "chip_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.onSurfaceVariant,
        animationSpec = NeriMotion.smooth(),
        label = "chip_fg"
    )
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ChartsCenterHint(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        content()
    }
}

@Composable
private fun LoadingIndicator() {
    CircularProgressIndicator(
        color = MaterialTheme.colorScheme.primary,
        strokeWidth = 3.dp
    )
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
            SolidPrimaryPill(
                text = "重试",
                icon = Icons.Filled.Replay,
                onClick = onRetry
            )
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
