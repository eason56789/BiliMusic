package com.bilimusic.ui.screens.search

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.bilimusic.data.api.BilibiliApiClient
import com.bilimusic.data.api.netease.NeteaseApiClient
import com.bilimusic.data.api.netease.NeteaseSong
import com.bilimusic.data.api.netease.NeteaseSongParser
import com.bilimusic.data.database.AppDatabase
import com.bilimusic.data.model.DownloadTask
import com.bilimusic.data.model.DownloadStatus
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.Playlist
import com.bilimusic.player.MusicPlayer
import com.bilimusic.ui.components.BiliAsyncImage
import com.bilimusic.ui.screens.playlist.TargetPlaylistDialog
import com.bilimusic.ui.components.neri.*
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun formatDuration(seconds: Long): String {
    if (seconds <= 0) return ""
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    if (h > 0) return String.format("%d:%02d:%02d", h, m, s)
    return String.format("%02d:%02d", m, s)
}

@Composable
fun NeteaseArtistDetailScreen(
    artistName: String,
    artistId: Long,
    artistCover: String?,
    musicPlayer: MusicPlayer?,
    onBack: () -> Unit
) {
    var songs by remember { mutableStateOf<List<NeteaseSong>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(artistId) {
        val allSongs = mutableListOf<NeteaseSong>()
        val seenIds = mutableSetOf<Long>()
        val limit = 50
        val maxSongs = 500
        try {
            // 先用 artist/top/song 加载最热门的歌曲（不支持分页，一次拉取）
            val topResp = withContext(Dispatchers.IO) { NeteaseApiClient.getArtistSongs(artistId, 200) }
            val topSongs = withContext(Dispatchers.IO) { com.bilimusic.data.api.netease.parseArtistSongs(topResp) }
            topSongs.forEach { seenIds.add(it.id) }
            allSongs.addAll(topSongs)
            android.util.Log.d("ArtistDetail", "topSongs: ${topSongs.size} for artistId=$artistId")

            // 用搜索 API 分页加载更多（搜索艺人名，type=1 歌曲）
            var offset = 0
            var emptyPages = 0
            while (allSongs.size < maxSongs) {
                val batch = try {
                    val resp = withContext(Dispatchers.IO) { NeteaseApiClient.searchArtistSongs(artistName, limit, offset) }
                    withContext(Dispatchers.IO) { com.bilimusic.data.api.netease.NeteaseSongParser.parseSearchResult(resp) }
                } catch (e: Exception) {
                    android.util.Log.e("ArtistDetail", "search page failed offset=$offset", e)
                    break
                }
                if (batch.isEmpty()) break
                // 只保留该艺人的歌曲（过滤翻唱等不相关结果）
                val artistSongs = batch.filter { song ->
                    song.artists.any { it.id == artistId || it.name == artistName }
                }
                android.util.Log.d("ArtistDetail", "search offset=$offset batchSize=${batch.size} artistFiltered=${artistSongs.size} totalSoFar=${allSongs.size}")
                val newSongs = artistSongs.filter { seenIds.add(it.id) }
                allSongs.addAll(newSongs)
                if (newSongs.isEmpty()) {
                    emptyPages++
                    if (emptyPages >= 3) break
                } else {
                    emptyPages = 0
                }
                if (batch.size < limit) break
                offset += limit
            }
        } catch (e: Exception) {
            android.util.Log.e("ArtistDetail", "load artist songs failed: artistId=$artistId", e)
        }
        songs = allSongs
        isLoading = false
    }

    var isSelecting by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showCopyDialog by remember { mutableStateOf(false) }
    var allPlaylists by remember { mutableStateOf<List<Playlist>>(emptyList()) }

    fun exitSelection() { isSelecting = false; selectedIds = emptySet() }

    fun neteaseToMusic(song: NeteaseSong) = Music(
        id = "netease_${song.id}", title = song.name, artist = song.artistName,
        coverUrl = song.coverUrl, duration = song.duration / 1000L, url = "",
        source = "NETEASE", neteaseId = song.id
    )

    fun songShareText(song: NeteaseSong) =
        "【${song.name}】- ${song.artistName}\nhttps://music.163.com/song?id=${song.id}"

    // 根据搜索过滤
    val filteredSongs = remember(songs, searchQuery) {
        if (searchQuery.isBlank()) songs
        else songs.filter { song ->
            song.name.contains(searchQuery, ignoreCase = true) ||
            song.artistName.contains(searchQuery, ignoreCase = true)
        }
    }

    fun playSong(song: NeteaseSong, allSongs: List<NeteaseSong> = filteredSongs) {
        scope.launch {
            try {
                val idx = allSongs.indexOf(song).coerceAtLeast(0)
                val musicList = allSongs.map { s ->
                    Music(id = "netease_${s.id}", title = s.name, artist = s.artistName,
                        coverUrl = s.coverUrl, duration = s.duration / 1000L, url = "",
                        source = "NETEASE", neteaseId = s.id)
                }
                // 获取当前歌曲的 URL
                val resp = withContext(Dispatchers.IO) { NeteaseApiClient.getSongUrl(song.id) }
                val url = NeteaseSongParser.parseSongUrlRaw(resp)
                if (url != null && url != "__VIP_ONLY__") {
                    val updatedList = musicList.toMutableList()
                    updatedList[idx] = updatedList[idx].copy(url = url)
                    musicPlayer?.playSongList(updatedList, idx)
                    return@launch
                }
                // fallback to Bilibili
                val keyword = "${song.name} ${song.artistName}"
                val best = withContext(Dispatchers.IO) { BilibiliApiClient.pickClosestVideo(keyword, song.duration / 1000L) } ?: return@launch
                val detail = withContext(Dispatchers.IO) { BilibiliApiClient.getVideoDetail(best.bvid) } ?: return@launch
                val streamUrl = withContext(Dispatchers.IO) { BilibiliApiClient.getAudioUrl(best.bvid, detail.cid) } ?: return@launch
                val updatedList = musicList.toMutableList()
                updatedList[idx] = updatedList[idx].copy(url = streamUrl, bvid = best.bvid)
                musicPlayer?.playSongList(updatedList, idx)
            } catch (_: Exception) {}
        }
    }

    fun playSelectedOrAll() {
        val target = if (isSelecting && selectedIds.isNotEmpty()) {
            filteredSongs.filter { selectedIds.contains(it.id) }
        } else filteredSongs
        if (target.isEmpty()) return
        playSong(target.first(), target)
    }

    fun downloadSong(song: NeteaseSong) {
        scope.launch {
            try {
                val resp = withContext(Dispatchers.IO) { NeteaseApiClient.getSongUrl(song.id) }
                val url = NeteaseSongParser.parseSongUrlRaw(resp)
                if (url != null && url != "__VIP_ONLY__") {
                    try {
                        val task = DownloadTask(
                            id = "netease_${song.id}_${System.currentTimeMillis()}",
                            musicId = "netease_${song.id}",
                            title = song.name,
                            artist = song.artistName,
                            coverUrl = song.coverUrl,
                            url = url,
                            status = DownloadStatus.PENDING
                        )
                        AppDatabase.getInstance(context).musicDao().insertDownloadTask(task)
                    } catch (_: Exception) {}
                    Toast.makeText(context, "已添加到下载列表 (๑•̀ㅂ•́)و✧", Toast.LENGTH_SHORT).show()
                } else Toast.makeText(context, "该歌曲无可用下载源 (｡ŏ﹏ŏ)", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {}
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // 搜索栏或多选栏
            if (showSearch) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = LocalNeriDesign.current.pageHorizontalPadding, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NeriGlassIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        onClick = onBack,
                        glass = false
                    )
                    Spacer(Modifier.width(10.dp))
                    CleanSearchField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = "搜索歌曲…",
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    NeriGlassIconButton(
                        icon = Icons.Filled.Close,
                        contentDescription = "关闭搜索",
                        onClick = { showSearch = false; searchQuery = "" },
                        glass = false
                    )
                }
            } else if (isSelecting) {
                Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp).statusBarsPadding(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {
                                if (selectedIds.size == filteredSongs.size) selectedIds = emptySet()
                                else selectedIds = filteredSongs.map { it.id }.toSet()
                            }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Text(if (selectedIds.size == filteredSongs.size) "取消全选" else "全选")
                            }
                            IconButton(onClick = {
                                selectedIds.forEach { id -> filteredSongs.find { it.id == id }?.let { downloadSong(it) } }
                                exitSelection()
                            }, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Filled.Download, "下载", Modifier.size(20.dp))
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    allPlaylists = withContext(Dispatchers.IO) {
                                        AppDatabase.getInstance(context).musicDao().getAllPlaylistsOnce()
                                    }
                                    showCopyDialog = true
                                }
                            }, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Filled.PlaylistAdd, "复制到歌单", Modifier.size(20.dp))
                            }
                            IconButton(onClick = {
                                val text = filteredSongs.filter { it.id in selectedIds }
                                    .joinToString("\n") { songShareText(it) }
                                try {
                                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(android.content.Intent.EXTRA_TEXT, text)
                                    }.let { android.content.Intent.createChooser(it, "分享") })
                                } catch (_: Exception) {}
                            }, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Filled.Share, "分享", Modifier.size(20.dp))
                            }
                            IconButton(onClick = { exitSelection() }, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Filled.Close, "退出多选", Modifier.size(20.dp))
                            }
                        }
                        Text("已选 ${selectedIds.size} 项", style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(end = 8.dp))
                    }
                }
            }

            // 主顶栏（非搜索/非多选时）
            if (!showSearch && !isSelecting) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NeriGlassIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        onClick = onBack,
                        glass = false,
                        modifier = Modifier.padding(start = LocalNeriDesign.current.pageHorizontalPadding)
                    )
                    NeriLargeTopBar(
                        title = artistName,
                        subtitle = if (searchQuery.isNotBlank()) "找到 ${filteredSongs.size} 首" else "${songs.size} 首歌曲",
                        modifier = Modifier.weight(1f),
                        actions = {
                            IconButton(onClick = { showSearch = true }) { Icon(Icons.Filled.Search, "搜索") }
                            IconButton(onClick = { isSelecting = true; selectedIds = emptySet() }) {
                                Icon(Icons.Filled.Checklist, "多选")
                            }
                        }
                    )
                }
            }

            if (isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            } else if (songs.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("该歌手暂无歌曲", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)
                ) {
                    item {
                        NeriGroupCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = LocalNeriDesign.current.pageHorizontalPadding, vertical = 8.dp)
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BiliAsyncImage(
                                    model = artistCover,
                                    contentDescription = "头像",
                                    modifier = Modifier
                                        .size(80.dp)
                                        .clip(androidx.compose.foundation.shape.CircleShape),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(Modifier.width(16.dp))
                                Column {
                                    Text(artistName, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        if (searchQuery.isNotBlank()) "找到 ${filteredSongs.size} 首" else "${songs.size} 首歌曲",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (!isSelecting) {
                            NeriCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = LocalNeriDesign.current.pageHorizontalPadding, vertical = 4.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                onClick = { playSelectedOrAll() }
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(6.dp))
                                    Text("播放全部", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }

                    itemsIndexed(filteredSongs, key = { _, s -> s.id }) { index, song ->
                        var showMenu by remember { mutableStateOf(false) }
                        NeriSongRow(
                            title = song.name,
                            subtitle = song.artistName,
                            onClick = { playSong(song) },
                            index = index,
                            coverUrl = song.coverUrl,
                            onLongClick = { isSelecting = true; selectedIds = setOf(song.id) },
                            highlightColor = if (song.id in selectedIds) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else null,
                            trailing = {
                                if (isSelecting) {
                                    Checkbox(
                                        checked = song.id in selectedIds,
                                        onCheckedChange = {
                                            selectedIds = if (song.id in selectedIds) selectedIds - song.id
                                            else selectedIds + song.id
                                        }
                                    )
                                } else {
                                    IconButton(onClick = { downloadSong(song) }, modifier = Modifier.size(40.dp)) {
                                        Icon(Icons.Filled.Download, "下载", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                    }
                                }
                            },
                            onMoreClick = { showMenu = true },
                            footer = {
                                Text(formatDuration(song.duration / 1000), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        )

                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(text = { Text("分享") }, onClick = {
                                showMenu = false
                                try {
                                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(android.content.Intent.EXTRA_TEXT, songShareText(song))
                                    }.let { android.content.Intent.createChooser(it, "分享") })
                                } catch (_: Exception) {}
                            }, leadingIcon = { Icon(Icons.Filled.Share, null) })
                        }
                    }
                }
            }
        }

        // 复制到歌单对话框
        if (showCopyDialog) {
            TargetPlaylistDialog(
                isCopyMode = true,
                playlists = allPlaylists,
                excludedPlaylistId = null,
                onTargetSelected = { targetId ->
                    showCopyDialog = false
                    scope.launch {
                        try {
                            val dao = AppDatabase.getInstance(context).musicDao()
                            val selected = filteredSongs.filter { it.id in selectedIds }
                            selected.forEach { song ->
                                dao.insertMusic(neteaseToMusic(song))
                                // 添加到歌单（放最前面）
                                val existing = dao.getSongsInPlaylistOnce(targetId)
                                dao.deleteAllPlaylistSongs(targetId)
                                dao.addSongToPlaylist(com.bilimusic.data.model.PlaylistSong(
                                    playlistId = targetId, songId = "netease_${song.id}", order = 0
                                ))
                                existing.forEachIndexed { idx, m ->
                                    dao.addSongToPlaylist(com.bilimusic.data.model.PlaylistSong(
                                        playlistId = targetId, songId = m.id, order = idx + 1
                                    ))
                                }
                                // 更新封面
                                val playlist = dao.getPlaylistById(targetId)
                                if (playlist != null && playlist.coverUrl == null && song.coverUrl != null) {
                                    dao.updatePlaylist(playlist.copy(coverUrl = song.coverUrl))
                                }
                            }
                            dao.updatePlaylistSongCount(targetId)
                            Toast.makeText(context, "已添加 ${selected.size} 首到歌单 (๑•̀ㅂ•́)و✧", Toast.LENGTH_SHORT).show()
                            exitSelection()
                        } catch (_: Exception) {}
                    }
                },
                onDismiss = { showCopyDialog = false }
            )
        }
    }
}
