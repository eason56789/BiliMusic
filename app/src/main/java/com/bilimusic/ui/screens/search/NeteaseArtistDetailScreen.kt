package com.bilimusic.ui.screens.search

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bilimusic.data.api.BilibiliApiClient
import com.bilimusic.data.api.netease.NeteaseApiClient
import com.bilimusic.data.api.netease.NeteaseSong
import com.bilimusic.data.api.netease.NeteaseSongParser
import com.bilimusic.ui.theme.bounceGentle
import com.bilimusic.data.database.AppDatabase
import com.bilimusic.data.model.DownloadTask
import com.bilimusic.data.model.DownloadStatus
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.Playlist
import com.bilimusic.player.MusicPlayer
import com.bilimusic.ui.components.BiliAsyncImage
import com.bilimusic.ui.screens.playlist.TargetPlaylistDialog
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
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
                TopAppBar(
                    title = {
                        TextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("搜索歌曲…") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
                    actions = {
                        IconButton(onClick = { showSearch = false; searchQuery = "" }) {
                            Icon(Icons.Filled.Close, "关闭搜索")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                )
            } else if (isSelecting) {
                Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)) {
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
                TopAppBar(
                    title = { Text(artistName) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
                    actions = {
                        IconButton(onClick = { showSearch = true }) { Icon(Icons.Filled.Search, "搜索") }
                        IconButton(onClick = { isSelecting = true; selectedIds = emptySet() }) {
                            Icon(Icons.Filled.Checklist, "多选")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                )
            }

            if (isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            } else if (songs.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("该歌手暂无歌曲", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (artistCover != null) {
                                BiliAsyncImage(model = artistCover, contentDescription = "头像",
                                    modifier = Modifier.size(80.dp).clip(androidx.compose.foundation.shape.CircleShape),
                                    contentScale = ContentScale.Crop)
                            }
                            Spacer(Modifier.width(16.dp))
                            Column {
                                Text(artistName, style = MaterialTheme.typography.headlineSmall)
                                Text(if (searchQuery.isNotBlank()) "找到 ${filteredSongs.size} 首" else "${songs.size} 首歌曲",
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        HorizontalDivider()
                        if (!isSelecting) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                                Button(onClick = { playSelectedOrAll() }, modifier = Modifier.weight(1f).padding(end = 4.dp)) {
                                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("播放全部")
                                }
                            }
                        }
                    }

                    itemsIndexed(filteredSongs, key = { _, s -> s.id }) { index, song ->
                        val alpha by animateFloatAsState(
                            targetValue = 1f,
                            animationSpec = bounceGentle(),
                            label = "fade"
                        )
                        var showMenu by remember { mutableStateOf(false) }
                        Box(modifier = Modifier.graphicsLayer(alpha = alpha)) {
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).then(
                                    if (isSelecting) Modifier.clickable {
                                        selectedIds = if (song.id in selectedIds) selectedIds - song.id
                                        else selectedIds + song.id
                                    }
                                    else Modifier.combinedClickable(
                                        onClick = { playSong(song) },
                                        onLongClick = { isSelecting = true; selectedIds = setOf(song.id) }
                                    )
                                ),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (song.id in selectedIds) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                                    else Color.Transparent
                                ),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                            ) {
                                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (isSelecting) {
                                        Checkbox(
                                            checked = song.id in selectedIds,
                                            onCheckedChange = {
                                                selectedIds = if (song.id in selectedIds) selectedIds - song.id
                                                else selectedIds + song.id
                                            }
                                        )
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    if (song.coverUrl != null) {
                                        BiliAsyncImage(model = song.coverUrl, contentDescription = "封面",
                                            modifier = Modifier.size(56.dp).clip(MaterialTheme.shapes.small), contentScale = ContentScale.Crop)
                                    } else Box(Modifier.size(56.dp).clip(MaterialTheme.shapes.small).background(Color.Transparent), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Filled.MusicNote, null, Modifier.size(28.dp))
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(song.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Spacer(Modifier.height(4.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(song.artistName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                            Spacer(Modifier.width(4.dp))
                                            Text(formatDuration(song.duration / 1000), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    if (!isSelecting) {
                                        IconButton(onClick = { playSong(song) }) { Icon(Icons.Filled.PlayArrow, "播放", tint = MaterialTheme.colorScheme.primary) }
                                        IconButton(onClick = { downloadSong(song) }) { Icon(Icons.Filled.Download, "下载", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                                        Box {
                                            IconButton(onClick = { showMenu = true }) { Icon(Icons.Filled.MoreVert, "更多", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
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
