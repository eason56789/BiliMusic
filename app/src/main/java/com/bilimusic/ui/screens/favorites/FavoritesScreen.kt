package com.bilimusic.ui.screens.favorites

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
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.Playlist
import com.bilimusic.ui.components.SourceBadge
import com.bilimusic.ui.components.neri.CleanSearchField
import com.bilimusic.ui.components.neri.NeriLargeTopBar
import com.bilimusic.ui.components.neri.NeriSongRow
import com.bilimusic.ui.components.neri.SectionHeader
import com.bilimusic.ui.theme.neri.NeriMotion

/**
 * 我的收藏页：本地收藏歌曲 + 收藏歌单，支持音源筛选与本地搜索。
 *
 * 播放 / 取消收藏 / 打开歌单均通过回调上交宿主，页面本体不直接操作播放器单例。
 */
@Composable
fun FavoritesScreen(
    viewModel: FavoritesViewModel = hiltViewModel(),
    onPlaySong: (Music) -> Unit = {},
    onPlayAll: (List<Music>) -> Unit = {},
    onRemoveFavorite: (Music) -> Unit = {},
    onOpenPlaylist: (Playlist) -> Unit = {}
) {
    val query by viewModel.query.collectAsState()
    val sourceFilter by viewModel.sourceFilter.collectAsState()
    val library by viewModel.library.collectAsState()
    val playlists by viewModel.playlists.collectAsState()

    val availableSources = remember(library) {
        library.map { it.musicSource }.distinct()
    }
    val filtered = remember(library, query, sourceFilter) {
        val keyword = query.trim()
        library.filter { sourceFilter == null || it.musicSource == sourceFilter }
            .filter {
                keyword.isBlank() ||
                    it.title.contains(keyword, ignoreCase = true) ||
                    it.artist.contains(keyword, ignoreCase = true)
            }
    }

    Column(Modifier.fillMaxSize()) {
        NeriLargeTopBar(
            title = "我的收藏",
            subtitle = if (library.isNotEmpty()) "共 ${library.size} 首" else null,
            actions = {
                if (filtered.isNotEmpty()) {
                    SolidPrimaryPill(
                        text = "播放全部",
                        icon = Icons.Filled.PlayArrow,
                        onClick = { onPlayAll(filtered) }
                    )
                }
            }
        )

        // 本地搜索框
        CleanSearchField(
            value = query,
            onValueChange = viewModel::setQuery,
            placeholder = "搜索收藏的歌曲",
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            onClear = { viewModel.setQuery("") }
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
                        onClick = { viewModel.setSourceFilter(null) }
                    )
                }
                items(availableSources, key = { it.name }) { source ->
                    CleanChoiceChip(
                        label = source.label,
                        selected = sourceFilter == source,
                        onClick = { viewModel.setSourceFilter(source) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Box(Modifier.fillMaxSize()) {
            when {
                library.isEmpty() -> FavoritesEmptyState(
                    headline = "还没有收藏的歌曲",
                    subtitle = "在歌曲列表里点 ♡ 即可收藏"
                )

                filtered.isEmpty() -> FavoritesEmptyState(
                    headline = "未找到匹配的歌曲",
                    subtitle = "换个关键词或音源试试"
                )

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (playlists.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = "收藏歌单",
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                            )
                        }
                        items(playlists, key = { it.id }) { playlist ->
                            NeriSongRow(
                                title = playlist.name,
                                subtitle = "${playlist.songCount} 首",
                                onClick = { onOpenPlaylist(playlist) },
                                coverUrl = playlist.coverUrl,
                                trailing = {
                                    Icon(
                                        Icons.Filled.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            )
                        }
                        item { Spacer(Modifier.height(12.dp)) }
                    }
                    itemsIndexed(filtered, key = { _, song -> song.id }) { _, song ->
                        NeriSongRow(
                            title = song.title,
                            subtitle = song.artist,
                            onClick = { onPlaySong(song) },
                            coverUrl = song.coverUrl,
                            trailing = {
                                SourceBadge(song.musicSource)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    formatDuration(song.duration),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                IconButton(onClick = {
                                    // 既通知宿主，也真正执行取消收藏（默认回调为空时也能生效）
                                    onRemoveFavorite(song)
                                    viewModel.removeFavorite(song)
                                }) {
                                    Icon(
                                        Icons.Filled.Favorite,
                                        contentDescription = "取消收藏",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        )
                    }
                }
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
    onClick: () -> Unit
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
private fun FavoritesEmptyState(headline: String, subtitle: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Outlined.FavoriteBorder,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                headline,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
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
