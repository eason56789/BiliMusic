package com.bilimusic.ui.screens.playlist

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.Playlist
import com.bilimusic.ui.components.BiliAsyncImage
import com.bilimusic.ui.components.LocalIsBackgroundActive
import com.bilimusic.ui.components.bottomScrollPadding
import com.bilimusic.ui.components.neri.NeriGlassIconButton
import com.bilimusic.ui.components.neri.NeriLargeTopBar
import com.bilimusic.ui.components.neri.NeriGroupCard
import com.bilimusic.ui.components.neri.NeriCard
import com.bilimusic.ui.components.neri.CleanSegmentedTabs
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import com.bilimusic.ui.theme.neri.cleanTintedAccent

@Composable
internal fun PlaylistListScreen(
    playlists: List<Playlist>,
    selectedTab: Int,
    isGridView: Boolean,
    recentSongs: List<Music>,
    downloadedCount: Int,
    gridCardBackgroundAlpha: Float = 0f,
    onTabSelected: (Int) -> Unit,
    onToggleGridView: () -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenRecent: () -> Unit,
    onOpenDownloaded: () -> Unit,
    onPlaylistClick: (Playlist) -> Unit,
    onDeletePlaylist: (Playlist) -> Unit,
    coverSharedModifier: @Composable (Playlist) -> Modifier
) {
    val tokens = LocalNeriDesign.current
    val tabs = listOf("全部", "网易云", "哔哩哔哩")
    val filteredPlaylists = remember(playlists, selectedTab) {
        when (selectedTab) {
            1 -> playlists.filter { it.neteasePlaylistId != null }
            2 -> playlists.filter { it.favoriteFolderId != null }
            else -> playlists
        }
    }
    val hasData = filteredPlaylists.isNotEmpty() ||
            (selectedTab == 0 && (recentSongs.isNotEmpty() || downloadedCount > 0))

    Column(Modifier.fillMaxSize()) {
        // 顶部大标题栏
        NeriLargeTopBar(
            title = "歌单",
            actions = {
                NeriGlassIconButton(
                    icon = if (isGridView) Icons.Filled.ViewList else Icons.Filled.GridView,
                    contentDescription = if (isGridView) "列表视图" else "网格视图",
                    onClick = { onToggleGridView() },
                    glass = false,
                    containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(4.dp))
                NeriGlassIconButton(
                    icon = Icons.Filled.Add,
                    contentDescription = "创建歌单",
                    onClick = onCreatePlaylist,
                    glass = false,
                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        )

        // 分段筛选
        CleanSegmentedTabs(
            options = tabs,
            selectedIndex = selectedTab,
            onSelect = onTabSelected,
            modifier = Modifier
                .padding(horizontal = tokens.pageHorizontalPadding)
                .padding(top = 4.dp, bottom = 8.dp)
        )

        if (!hasData) {
            PlaylistListEmptyState(
                headline = if (selectedTab == 0) "还没有歌单" else "暂无此类型歌单",
                subtitle = if (selectedTab == 0) "点击右上角按钮创建" else "请先登录对应平台导入"
            )
        } else if (isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(
                    start = tokens.pageHorizontalPadding,
                    end = tokens.pageHorizontalPadding,
                    top = 4.dp,
                    bottom = bottomScrollPadding(28.dp)
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (selectedTab == 0 && recentSongs.isNotEmpty()) {
                    item { RecentPlayCard(onClick = onOpenRecent, count = recentSongs.size) }
                }
                if (selectedTab == 0 && downloadedCount > 0) {
                    item { DownloadedPlayCard(onClick = onOpenDownloaded, count = downloadedCount) }
                }
                items(count = filteredPlaylists.size, key = { filteredPlaylists[it].id }) { index ->
                    val playlist = filteredPlaylists[index]
                    PlaylistCard(
                        playlist = playlist,
                        onClick = { onPlaylistClick(playlist) },
                        onDelete = { onDeletePlaylist(playlist) },
                        coverSharedModifier = coverSharedModifier(playlist),
                        backgroundAlpha = gridCardBackgroundAlpha
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = tokens.pageHorizontalPadding,
                    end = tokens.pageHorizontalPadding,
                    top = 4.dp,
                    bottom = bottomScrollPadding(28.dp)
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (selectedTab == 0 && recentSongs.isNotEmpty()) {
                    item { RecentPlayListItem(onClick = onOpenRecent, count = recentSongs.size) }
                }
                if (selectedTab == 0 && downloadedCount > 0) {
                    item { DownloadedPlayListItem(onClick = onOpenDownloaded, count = downloadedCount) }
                }
                items(count = filteredPlaylists.size, key = { filteredPlaylists[it].id }) { index ->
                    val playlist = filteredPlaylists[index]
                    PlaylistListItem(
                        playlist = playlist,
                        onClick = { onPlaylistClick(playlist) },
                        onDelete = { onDeletePlaylist(playlist) },
                        coverSharedModifier = coverSharedModifier(playlist)
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistListEmptyState(headline: String, subtitle: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Filled.QueueMusic, null, Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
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

/** 歌单封面占位：primary 12% 淡染底 + primary 音符图标 */
@Composable
private fun PlaceholderCover(modifier: Modifier, iconSize: androidx.compose.ui.unit.Dp) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier.background(colors.primary.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Filled.QueueMusic, null, Modifier.size(iconSize), tint = colors.primary)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistCard(
    playlist: Playlist,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    coverSharedModifier: Modifier,
    backgroundAlpha: Float = 0f
) {
    var showMenu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val tokens = LocalNeriDesign.current
    val isBgActive = LocalIsBackgroundActive.current
    val containerColor = if (isBgActive) Color.Transparent else colors.surfaceContainerLow.copy(alpha = 1f - backgroundAlpha)

    NeriCard(
        modifier = Modifier.fillMaxWidth(),
        shape = tokens.cardShape,
        color = containerColor,
        onClick = onClick
    ) {
        Column(Modifier.combinedClickable(onClick = onClick, onLongClick = { showMenu = true })) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(tokens.coverLargeShape)
            ) {
                if (!playlist.coverUrl.isNullOrBlank()) {
                    BiliAsyncImage(
                        model = playlist.coverUrl, null,
                        Modifier.fillMaxSize().clip(tokens.coverLargeShape).then(coverSharedModifier),
                        ContentScale.Crop
                    )
                } else {
                    PlaceholderCover(Modifier.fillMaxSize(), 36.dp)
                }
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall, color = colors.onSurface
                )
                Text(
                    "${playlist.songCount} 首",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant
                )
            }
        }
        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            shape = tokens.menuShape
        ) {
            DropdownMenuItem(
                text = { Text("删除歌单") },
                onClick = { showMenu = false; onDelete() }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistListItem(
    playlist: Playlist,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    coverSharedModifier: Modifier
) {
    var showMenu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val tokens = LocalNeriDesign.current

    NeriGroupCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = false
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = { showMenu = true })
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(56.dp).clip(tokens.coverLargeShape)) {
                if (!playlist.coverUrl.isNullOrBlank()) {
                    BiliAsyncImage(
                        model = playlist.coverUrl, null,
                        Modifier.fillMaxSize().clip(tokens.coverLargeShape).then(coverSharedModifier),
                        ContentScale.Crop
                    )
                } else {
                    PlaceholderCover(Modifier.fillMaxSize(), 24.dp)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall, color = colors.onSurface
                )
                Text(
                    "${playlist.songCount} 首",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant
                )
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Filled.MoreVert, "更多", tint = colors.onSurfaceVariant)
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                    shape = tokens.menuShape
                ) {
                    DropdownMenuItem(
                        text = { Text("删除歌单") },
                        onClick = { showMenu = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentPlayCard(onClick: () -> Unit, count: Int) {
    val colors = MaterialTheme.colorScheme
    NeriCard(
        modifier = Modifier.fillMaxWidth(),
        color = colors.cleanTintedAccent(0.14f),
        onClick = onClick
    ) {
        Column(
            Modifier.fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Filled.History, null, Modifier.size(30.dp), tint = colors.primary)
            Spacer(Modifier.height(8.dp))
            Text("最近播放", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            Text("${count} 首", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun RecentPlayListItem(onClick: () -> Unit, count: Int) {
    val colors = MaterialTheme.colorScheme
    NeriGroupCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.clickable(onClick = onClick).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(40.dp).clip(LocalNeriDesign.current.coverLargeShape)
                    .background(colors.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.History, null, Modifier.size(22.dp), tint = colors.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("最近播放", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                Text("${count} 首", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DownloadedPlayCard(onClick: () -> Unit, count: Int) {
    val colors = MaterialTheme.colorScheme
    NeriCard(
        modifier = Modifier.fillMaxWidth(),
        color = colors.onSurface.copy(alpha = 0.06f),
        onClick = onClick
    ) {
        Column(
            Modifier.fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Filled.DownloadDone, null, Modifier.size(30.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text("已下载", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            Text("${count} 首", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun DownloadedPlayListItem(onClick: () -> Unit, count: Int) {
    val colors = MaterialTheme.colorScheme
    NeriGroupCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.clickable(onClick = onClick).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(40.dp).clip(LocalNeriDesign.current.coverLargeShape)
                    .background(colors.onSurface.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.DownloadDone, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("已下载", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                Text("${count} 首", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}
