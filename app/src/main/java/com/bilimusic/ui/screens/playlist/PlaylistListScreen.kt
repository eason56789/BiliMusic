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
import androidx.compose.material3.*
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
        // 头部
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("我的歌单", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            Row {
                IconButton(onClick = { onToggleGridView() }) {
                    Icon(
                        if (isGridView) Icons.Filled.ViewList else Icons.Filled.GridView,
                        contentDescription = if (isGridView) "列表视图" else "网格视图",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalIconButton(onClick = onCreatePlaylist) { Icon(Icons.Filled.Add, contentDescription = "创建歌单") }
            }
        }

        // Tabs
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(selected = selectedTab == index, onClick = { onTabSelected(index) }, text = { Text(title) })
            }
        }

        if (!hasData) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Filled.QueueMusic, null, Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (selectedTab == 0) "还没有歌单" else "暂无此类型歌单",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                    Text(
                        if (selectedTab == 0) "点击右上角按钮创建" else "请先登录对应平台导入",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    )
                }
            }
        } else if (isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(12.dp),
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
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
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
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = backgroundAlpha))
    ) {
        Column(Modifier.combinedClickable(onClick = onClick, onLongClick = { showMenu = true })) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.large)) {
                if (playlist.coverUrl != null) {
                    // clip 在 sharedElement 之前，转场动画期间圆角也保持
                    BiliAsyncImage(model = playlist.coverUrl, null, Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).then(coverSharedModifier), ContentScale.Crop)
                } else {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.QueueMusic, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
            Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text("${playlist.songCount} 首", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
            DropdownMenuItem(text = { Text("删除歌单") }, onClick = { showMenu = false; onDelete() })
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
    // 已设置背景图时容器透明，让背景图透出
    val isBgActive = LocalIsBackgroundActive.current
    Surface(
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large,
        color = if (isBgActive) Color.Transparent else MaterialTheme.colorScheme.surface
    ) {
        ListItem(
            headlineContent = { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface) },
            supportingContent = { Text("${playlist.songCount} 首", color = MaterialTheme.colorScheme.onSurfaceVariant) },
            leadingContent = {
                Box(Modifier.size(56.dp).clip(MaterialTheme.shapes.small)) {
                    if (playlist.coverUrl != null) {
                        // clip 在 sharedElement 之前，转场动画期间圆角也保持
                        BiliAsyncImage(model = playlist.coverUrl, null, Modifier.fillMaxSize().clip(MaterialTheme.shapes.small).then(coverSharedModifier), ContentScale.Crop)
                    } else {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.QueueMusic, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }
            },
            trailingContent = {
                Box {
                    IconButton(onClick = { showMenu = true }) { Icon(Icons.Filled.MoreVert, "更多") }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(text = { Text("删除歌单") }, onClick = { showMenu = false; onDelete() })
                    }
                }
            },
            modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = { showMenu = true }),
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentPlayCard(onClick: () -> Unit, count: Int) {
    // 已设置背景图时容器透明，让背景图透出
    val isBgActive = LocalIsBackgroundActive.current
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = if (isBgActive) Color.Transparent else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
    ) {
        Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Filled.History, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.height(8.dp))
            Text("最近播放", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text("$count 首", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun RecentPlayListItem(onClick: () -> Unit, count: Int) {
    // 已设置背景图时容器透明，让背景图透出
    val isBgActive = LocalIsBackgroundActive.current
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        color = if (isBgActive) Color.Transparent else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.History, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("最近播放", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text("$count 首", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadedPlayCard(onClick: () -> Unit, count: Int) {
    // 已设置背景图时容器透明，让背景图透出
    val isBgActive = LocalIsBackgroundActive.current
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = if (isBgActive) Color.Transparent else MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f))
    ) {
        Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Filled.DownloadDone, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Spacer(Modifier.height(8.dp))
            Text("已下载", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
            Text("$count 首", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun DownloadedPlayListItem(onClick: () -> Unit, count: Int) {
    // 已设置背景图时容器透明，让背景图透出
    val isBgActive = LocalIsBackgroundActive.current
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        color = if (isBgActive) Color.Transparent else MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.DownloadDone, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("已下载", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                Text("$count 首", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f))
            }
        }
    }
}
