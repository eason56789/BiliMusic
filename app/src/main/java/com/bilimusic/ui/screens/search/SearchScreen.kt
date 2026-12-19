package com.bilimusic.ui.screens.search

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.RemotePlaylistSummary
import com.bilimusic.ui.components.LocalIsBackgroundActive
import com.bilimusic.ui.components.LocalDownloadedSongIds
import com.bilimusic.ui.components.bottomScrollPadding
import com.bilimusic.ui.components.BiliAsyncImage
import com.bilimusic.ui.theme.bounceSpring
import com.bilimusic.ui.theme.bounceGentle
import com.bilimusic.data.model.BilibiliVideo
import com.bilimusic.player.MusicPlayer
import com.bilimusic.ui.components.neri.*
import com.bilimusic.ui.theme.neri.LocalNeriDesign

@Composable
fun SearchScreen(
    viewModel: SearchViewModel = hiltViewModel(),
    onPlaySong: (BilibiliVideo) -> Unit = {},
    musicPlayer: MusicPlayer? = null
) {
    val uiState by viewModel.uiState.collectAsState()
    val suggestions by viewModel.suggestions.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val playlistViewModel: com.bilimusic.ui.screens.playlist.PlaylistViewModel = hiltViewModel()

    val playlistUiState by playlistViewModel.uiState.collectAsState()
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var pendingVideo by remember { mutableStateOf<BilibiliVideo?>(null) }
    var pendingRemoteSong by remember { mutableStateOf<Music?>(null) }
    var pendingNeteaseSong by remember { mutableStateOf<com.bilimusic.data.api.netease.NeteaseSong?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    var showArtistDetail by remember { mutableStateOf<com.bilimusic.data.api.netease.NeteaseSong?>(null) }

    fun clearPendingAdd() {
        pendingVideo = null
        pendingRemoteSong = null
        pendingNeteaseSong = null
    }

    fun doSearch(q: String) {
        viewModel.onSearch(q)
    }

    // Toast for non-dialog messages (not covered by bottom bars)
    LaunchedEffect(uiState.error) {
        uiState.error?.let { msg ->
            if (uiState.errorTitle == null) {
                android.widget.Toast.makeText(context, "$msg (・∀・)", android.widget.Toast.LENGTH_SHORT).show()
                viewModel.clearError()
            }
        }
    }

    // Playlist selection dialog (single or batch)
    if (showPlaylistDialog) {
        val isBatch = uiState.isSelecting
        NeriAlertDialog(
            onDismissRequest = { showPlaylistDialog = false; clearPendingAdd() },
            title = "添加到歌单",
            confirmButton = {
                TextButton(onClick = { showPlaylistDialog = false; clearPendingAdd() }) { Text("取消") }
            }
        ) {
            if (playlistUiState.playlists.isEmpty()) {
                Text("还没有歌单，请先去歌单页面创建")
            } else {
                LazyColumn {
                    items(playlistUiState.playlists) { playlist ->
                        ListItem(
                            headlineContent = { Text(playlist.name) },
                            supportingContent = { Text("${playlist.songCount ?: ""}首") },
                            modifier = Modifier.clickable {
                                when {
                                    isBatch -> viewModel.batchAddToPlaylist(playlist.id)
                                    pendingNeteaseSong != null -> viewModel.addNeteaseSongToPlaylist(pendingNeteaseSong!!, playlist.id)
                                    pendingRemoteSong != null -> viewModel.addRemoteSongToPlaylist(pendingRemoteSong!!, playlist.id)
                                    pendingVideo != null -> viewModel.addToPlaylist(pendingVideo!!, playlist.id)
                                }
                                showPlaylistDialog = false
                                clearPendingAdd()
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                        )
                    }
                }
            }
        }
    }

    // Error dialog
    if (uiState.errorTitle != null && uiState.error != null) {
        NeriAlertDialog(
            onDismissRequest = { viewModel.clearError() },
            title = uiState.errorTitle ?: "错误",
            confirmButton = {
                TextButton(onClick = { viewModel.clearError() }) {
                    Text("确定")
                }
            }
        ) {
            Text(uiState.error ?: "错误")
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val showOverlay = showArtistDetail != null || uiState.previewPlaylistId != null || uiState.artistDetail != null
        Column(modifier = Modifier.fillMaxSize().alpha(if (showOverlay) 0f else 1f)) {
            // Batch action bar
            if (uiState.isSelecting) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                ) {
                    Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("已选", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        TextButton(onClick = { viewModel.selectAll() }) { Text("全选") }
                        IconButton(onClick = { showPlaylistDialog = true }) { Icon(Icons.Filled.PlaylistAdd, "添加到歌单") }
                        IconButton(onClick = { viewModel.batchDownload() }) { Icon(Icons.Filled.Download, "下载") }
                        IconButton(onClick = { viewModel.exitSelectionMode() }) { Icon(Icons.Outlined.Close, "取消") }
                    }
                }
            }

            // Header + controls (hide in selection mode)
            if (!uiState.isSelecting) {
                NeriLargeTopBar(
                    title = "发现音乐",
                    actions = {
                        IconButton(
                            onClick = {
                                viewModel.hideResults()
                                viewModel.loadRecommendedContent()
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "加载每日推荐",
                                tint = if (uiState.isLoadingRecommend) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                )

                CleanSearchField(
                    value = uiState.query,
                    onValueChange = { viewModel.onQueryChange(it) },
                    placeholder = "搜索音乐、UP主、视频…",
                    onSearch = { doSearch(uiState.query) },
                    onClear = { viewModel.onQueryChange("") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = LocalNeriDesign.current.pageHorizontalPadding)
                )

                Spacer(Modifier.height(12.dp))

                // 来源 tab：5 个音源用 NeriChoiceChip 横向滚动（分段控件放 5 项会过挤）
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = LocalNeriDesign.current.pageHorizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(SearchViewModel.SOURCE_LABELS) { idx, label ->
                        NeriChoiceChip(
                            text = label,
                            selected = uiState.searchSource == idx,
                            onClick = { viewModel.setSearchSource(idx) }
                        )
                    }
                }

                // 检索类型 tabs：网易云/QQ/酷狗 = 歌曲/歌单/歌手；汽水 = 歌曲/歌单
                if (uiState.searchSource != SearchViewModel.SOURCE_BILIBILI) {
                    Spacer(Modifier.height(10.dp))
                    val typeLabels = if (uiState.searchSource == SearchViewModel.SOURCE_QISHUI) {
                        listOf("歌曲", "歌单")
                    } else {
                        listOf("歌曲", "歌单", "歌手")
                    }
                    CleanSegmentedTabs(
                        options = typeLabels,
                        selectedIndex = uiState.searchType.coerceIn(0, typeLabels.lastIndex),
                        onSelect = { viewModel.setSearchType(it) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = LocalNeriDesign.current.pageHorizontalPadding)
                    )
                }

                // 搜索建议
                if (suggestions.isNotEmpty() && !uiState.isShowingResults) {
                    Spacer(Modifier.height(10.dp))
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = LocalNeriDesign.current.pageHorizontalPadding),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(suggestions.size) { i ->
                            NeriChoiceChip(
                                text = suggestions[i],
                                selected = false,
                                onClick = {
                                    viewModel.onQueryChange(suggestions[i])
                                    doSearch(suggestions[i])
                                }
                            )
                        }
                    }
                }

                // 搜索历史
                if (uiState.searchHistory.isNotEmpty() && !uiState.isShowingResults) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = LocalNeriDesign.current.pageHorizontalPadding),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("搜索历史", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        TextButton(onClick = { viewModel.clearHistory() }) {
                            Text("清空", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = LocalNeriDesign.current.pageHorizontalPadding),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(uiState.searchHistory, key = { it.id }) { item ->
                            HistoryChip(
                                query = item.query,
                                onClick = {
                                    viewModel.onQueryChange(item.query)
                                    doSearch(item.query)
                                },
                                onDelete = { viewModel.deleteHistoryItem(item.id) }
                            )
                        }
                    }
                }
            }

            // 获取搜索建议
            LaunchedEffect(uiState.query) {
                if (!uiState.isShowingResults) viewModel.fetchSuggestions(uiState.query)
            }

            Box(modifier = Modifier.fillMaxSize()) {
                if (uiState.isShowingResults) {
                    AnimatedContent(
                        targetState = uiState.searchSource,
                        transitionSpec = {
                            fadeIn(animationSpec = bounceSpring()) togetherWith fadeOut(animationSpec = bounceSpring())
                        },
                        label = "search_source_transition"
                    ) { source ->
                        if (source == SearchViewModel.SOURCE_BILIBILI) {
                            SearchResults(
                                results = uiState.searchResults,
                                isSearching = uiState.isSearching,
                                error = uiState.error,
                                isSelecting = uiState.isSelecting,
                                selectedIds = uiState.selectedIds,
                                onPlay = { video ->
                                    if (uiState.isSelecting) viewModel.toggleSelection(video.bvid)
                                    else { viewModel.playSong(video); onPlaySong(video) }
                                },
                                onDownload = { viewModel.downloadSong(it) },
                                onShare = { video ->
                                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(android.content.Intent.EXTRA_TEXT, "https://www.bilibili.com/video/${video.bvid}")
                                        putExtra(android.content.Intent.EXTRA_SUBJECT, video.title)
                                    }
                                    context.startActivity(android.content.Intent.createChooser(intent, "分享到"))
                                },
                                onAddToPlaylist = { video ->
                                    clearPendingAdd()
                                    pendingVideo = video
                                    showPlaylistDialog = true
                                },
                                onLongPress = { viewModel.enterSelectionMode(it.bvid) },
                                onLoadMore = { viewModel.loadMore() },
                                onClearError = { viewModel.clearError() }
                            )
                        } else if (source == SearchViewModel.SOURCE_NETEASE) {
                            AnimatedContent(
                                targetState = uiState.searchType,
                                transitionSpec = {
                                    fadeIn(animationSpec = tween(200)) togetherWith
                                            fadeOut(animationSpec = tween(150))
                                },
                                label = "netease_tab_transition"
                            ) { tab ->
                                when (tab) {
                                    SearchViewModel.TYPE_PLAYLIST -> NeteasePlaylistResults(
                                        playlists = uiState.neteasePlaylists,
                                        isSearching = uiState.isSearching,
                                        emptyHint = uiState.emptyHint,
                                        onPlaylistClick = { pl ->
                                            val found = uiState.neteasePlaylists.find { it.id == pl }
                                            viewModel.openRemotePlaylist(
                                                MusicSource.NETEASE,
                                                pl.toString(),
                                                found?.name ?: "网易云歌单"
                                            )
                                        }
                                    )
                                    SearchViewModel.TYPE_ARTIST -> ArtistResultList(
                                        results = uiState.neteaseArtists,
                                        isSearching = uiState.isSearching,
                                        emptyHint = uiState.emptyHint,
                                        onArtistClick = { artist ->
                                            showArtistDetail = artist
                                        }
                                    )
                                    else -> NeteaseSearchResults(
                                        results = uiState.neteaseResults,
                                        isSearching = uiState.isSearching,
                                        emptyHint = uiState.emptyHint,
                                        onPlay = { song -> viewModel.playSongFromSearch(song) },
                                        onDownload = { song -> viewModel.downloadNeteaseSong(song) },
                                        onAddToPlaylist = { song ->
                                            clearPendingAdd()
                                            pendingNeteaseSong = song
                                            showPlaylistDialog = true
                                        }
                                    )
                                }
                            }
                        } else {
                            // QQ音乐 / 酷狗 / 汽水：歌曲 / 歌单 / 歌手（汽水无歌手）
                            AnimatedContent(
                                targetState = uiState.searchType,
                                transitionSpec = {
                                    fadeIn(animationSpec = tween(200)) togetherWith
                                            fadeOut(animationSpec = tween(150))
                                },
                                label = "remote_tab_transition"
                            ) { tab ->
                                when (tab) {
                                    SearchViewModel.TYPE_PLAYLIST -> RemotePlaylistResults(
                                        playlists = uiState.remotePlaylists,
                                        isSearching = uiState.isSearching,
                                        emptyHint = uiState.emptyHint,
                                        onPlaylistClick = { pl ->
                                            viewModel.openRemotePlaylist(pl.source, pl.remoteId, pl.name)
                                        }
                                    )
                                    SearchViewModel.TYPE_ARTIST -> RemoteArtistResults(
                                        artists = uiState.remoteArtists,
                                        isSearching = uiState.isSearching,
                                        emptyHint = uiState.emptyHint,
                                        onArtistClick = { artist -> viewModel.openRemoteArtist(artist) }
                                    )
                                    else -> RemoteSongResults(
                                        songs = uiState.remoteSongs,
                                        isSearching = uiState.isSearching,
                                        emptyHint = uiState.emptyHint,
                                        onPlay = { song -> viewModel.playRemoteSong(song) },
                                        onAddToPlaylist = { song ->
                                            clearPendingAdd()
                                            pendingRemoteSong = song
                                            showPlaylistDialog = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Recommended content (热力飙升 / 私人雷达 / 每日推荐)
                    RecommendedContent(
                        hotSongs = uiState.hotSongs,
                        radarSongs = uiState.radarSongs,
                        dailySongs = uiState.dailySongs,
                        playlists = uiState.recommendedPlaylists,
                        isLoading = uiState.isLoadingRecommend,
                        error = uiState.recommendError,
                        onPlaySong = { song -> viewModel.playSongFromSearch(song) },
                        onPlaylistClick = { pl -> viewModel.previewNeteasePlaylist(pl.id, pl.name) },
                        onRefresh = { viewModel.loadRecommendedContent() }
                    )
                }
            }
        }

        SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }

    // Artist detail overlay (full screen, outside main Box)
    val isBgActive = LocalIsBackgroundActive.current
    showArtistDetail?.let { artist ->
        BackHandler { showArtistDetail = null }
        Box(modifier = Modifier.fillMaxSize()) {
            NeteaseArtistDetailScreen(
                artistName = artist.name,
                artistId = artist.id,
                artistCover = artist.coverUrl,
                musicPlayer = musicPlayer,
                onBack = { showArtistDetail = null }
            )
        }
    }

    // 远端歌单预览（全部音源通用：网易云 / QQ音乐 / 酷狗 / 汽水）
    val previewId = uiState.previewPlaylistId
    if (previewId != null) {
        BackHandler { viewModel.hidePreview() }
        Box(modifier = Modifier.fillMaxSize()) {
            RemotePlaylistPreviewScreen(
                playlistName = uiState.previewPlaylistName.ifBlank { "歌单" },
                sourceLabel = uiState.previewSource?.label ?: "",
                songs = uiState.previewSongs,
                isLoading = uiState.isLoadingPreview,
                error = uiState.previewError,
                onBack = { viewModel.hidePreview() },
                onPlaySong = { index -> viewModel.playPreviewSong(index) },
                onAddToPlaylist = { viewModel.addPreviewToPlaylist() }
            )
        }
    }

    // QQ音乐 / 酷狗 歌手详情 overlay
    val remoteArtist = uiState.artistDetail
    if (remoteArtist != null) {
        BackHandler { viewModel.closeArtistDetail() }
        Box(modifier = Modifier.fillMaxSize()) {
            RemoteArtistDetailScreen(
                detail = remoteArtist,
                onBack = { viewModel.closeArtistDetail() },
                onPlaySong = { song -> viewModel.playArtistSong(song) }
            )
        }
    }
}

// ===== 推荐内容（热力飙升、私人雷达、每日推荐） =====
@Composable
private fun RecommendedContent(
    hotSongs: List<com.bilimusic.data.api.netease.NeteaseSong>,
    radarSongs: List<com.bilimusic.data.api.netease.NeteaseSong>,
    dailySongs: List<com.bilimusic.data.api.netease.NeteaseSong>,
    playlists: List<com.bilimusic.data.api.netease.NeteasePlaylist>,
    isLoading: Boolean,
    error: String?,
    onPlaySong: (com.bilimusic.data.api.netease.NeteaseSong) -> Unit,
    onPlaylistClick: (com.bilimusic.data.api.netease.NeteasePlaylist) -> Unit,
    onRefresh: () -> Unit
) {
    if (isLoading && hotSongs.isEmpty() && radarSongs.isEmpty() && playlists.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LoadingIndicator()
        }
        return
    }

    if (error != null && hotSongs.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (error.isNullOrBlank()) "加载推荐失败(｡ŏ﹏ŏ)"
                    else "加载推荐失败(｡ŏ﹏ŏ)，错误详情：$error",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onRefresh) { Text("重试") }
            }
        }
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = bottomScrollPadding(24.dp))
    ) {
        // 热力飙升
        if (hotSongs.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "热力飙升",
                    trailingText = "${hotSongs.size} 首",
                    modifier = Modifier.padding(horizontal = LocalNeriDesign.current.pageHorizontalPadding)
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = LocalNeriDesign.current.pageHorizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(hotSongs.take(15), key = { "${it.id}_hot" }) { song ->
                        NeteaseSongRailCard(song = song, onClick = { onPlaySong(song) })
                    }
                }
            }
        }

        // 私人雷达
        if (radarSongs.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "私人雷达",
                    trailingText = "${radarSongs.size} 首",
                    modifier = Modifier.padding(horizontal = LocalNeriDesign.current.pageHorizontalPadding)
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = LocalNeriDesign.current.pageHorizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(radarSongs.take(15), key = { "${it.id}_radar" }) { song ->
                        NeteaseSongRailCard(song = song, onClick = { onPlaySong(song) })
                    }
                }
            }
        }

        // 每日推荐
        if (dailySongs.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "每日推荐",
                    trailingText = "${dailySongs.size} 首",
                    modifier = Modifier.padding(horizontal = LocalNeriDesign.current.pageHorizontalPadding)
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = LocalNeriDesign.current.pageHorizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(dailySongs.take(15), key = { "${it.id}_daily" }) { song ->
                        NeteaseSongRailCard(song = song, onClick = { onPlaySong(song) })
                    }
                }
            }
        }

        // 为你推荐
        if (playlists.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "为你推荐",
                    trailingText = "${playlists.size} 个歌单",
                    modifier = Modifier.padding(horizontal = LocalNeriDesign.current.pageHorizontalPadding)
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = LocalNeriDesign.current.pageHorizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(playlists, key = { it.id }) { pl ->
                        RecommendPlaylistCard(playlist = pl, onClick = { onPlaylistClick(pl) })
                    }
                }
            }
        }
    }
}

/** 推荐区歌曲横滑卡：1:1 封面 + 下方标题/作者 */
@Composable
private fun NeteaseSongRailCard(
    song: com.bilimusic.data.api.netease.NeteaseSong,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(132.dp)
            .clickable(onClick = onClick)
    ) {
        BiliAsyncImage(
            model = song.coverUrl,
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(LocalNeriDesign.current.coverLargeShape),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.height(6.dp))
        Text(song.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
        Text(song.artistName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 推荐歌单横滑卡：1:1 封面 + 底部渐变标签带（模拟 Neri 底部模糊标签带） */
@Composable
private fun RecommendPlaylistCard(
    playlist: com.bilimusic.data.api.netease.NeteasePlaylist,
    onClick: () -> Unit
) {
    NeriCard(
        modifier = Modifier
            .width(132.dp)
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        onClick = null
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            BiliAsyncImage(
                model = playlist.coverUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))
                    )
            )
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
            )
        }
    }
}

/** Clean 圆角小 chip（历史建议词，带删除入口） */
@Composable
private fun HistoryChip(
    query: String,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.onSurface.copy(alpha = 0.06f), CircleShape)
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = query,
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(Modifier.width(6.dp))
        IconButton(onClick = onDelete, modifier = Modifier.size(24.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "删除", modifier = Modifier.size(14.dp), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun SearchResults(
    results: List<BilibiliVideo>,
    isSearching: Boolean,
    error: String? = null,
    isSelecting: Boolean = false,
    selectedIds: Set<String> = emptySet(),
    onPlay: (BilibiliVideo) -> Unit,
    onDownload: (BilibiliVideo) -> Unit,
    onShare: (BilibiliVideo) -> Unit = {},
    onAddToPlaylist: (BilibiliVideo) -> Unit = {},
    onLongPress: (BilibiliVideo) -> Unit = {},
    onLoadMore: () -> Unit,
    onClearError: () -> Unit = {}
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (results.isEmpty() && isSearching) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LoadingIndicator()
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("搜索中...", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else if (results.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Outlined.Search,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("未找到结果", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = bottomScrollPadding(4.dp))
            ) {
                itemsIndexed(results, key = { idx, item -> "${item.bvid}_$idx" }) { index, video ->
                    SearchResultItem(
                        video = video,
                        index = index,
                        isSelecting = isSelecting,
                        isChecked = selectedIds.contains(video.bvid),
                        onPlay = { onPlay(video) },
                        onDownload = { onDownload(video) },
                        onShare = { onShare(video) },
                        onAddToPlaylist = { onAddToPlaylist(video) },
                        onLongPress = { onLongPress(video) }
                    )
                }

                if (isSearching) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            LoadingIndicator(Modifier.size(24.dp))
                        }
                    }
                }

                // Load more trigger
                item {
                    LaunchedEffect(Unit) {
                        onLoadMore()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchResultItem(
    video: BilibiliVideo,
    index: Int,
    isSelecting: Boolean = false,
    isChecked: Boolean = false,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit = {},
    onAddToPlaylist: () -> Unit = {},
    onLongPress: () -> Unit = {}
) {
    var showMenu by remember { mutableStateOf(false) }

    NeriSongRow(
        title = video.title,
        subtitle = video.author,
        onClick = onPlay,
        index = index,
        coverUrl = video.coverUrl,
        onLongClick = if (!isSelecting) onLongPress else null,
        highlightColor = if (isChecked) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else null,
        trailing = {
            if (isSelecting) {
                Checkbox(checked = isChecked, onCheckedChange = { onPlay() }, modifier = Modifier.size(24.dp))
            } else {
                IconButton(onClick = onDownload, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.Download, "下载", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
        },
        onMoreClick = { showMenu = true },
        footer = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (video.bvid in LocalDownloadedSongIds.current) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "已下载", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(4.dp))
                }
                Text(formatDuration(video.duration), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )

    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        DropdownMenuItem(text = { Text("在哔哩哔哩App中打开") }, onClick = {
            showMenu = false
            try {
                ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                    data = android.net.Uri.parse("bilibili://video/${video.bvid}")
                    setPackage("tv.danmaku.bili")
                })
            } catch (_: Exception) {}
        }, leadingIcon = { Icon(Icons.Filled.OpenInBrowser, null) })
        DropdownMenuItem(text = { Text("分享") }, onClick = { showMenu = false; onShare() }, leadingIcon = { Icon(Icons.Filled.Share, null) })
        DropdownMenuItem(text = { Text("添加到歌单") }, onClick = { showMenu = false; onAddToPlaylist() }, leadingIcon = { Icon(Icons.Filled.PlaylistAdd, null) })
    }
}

private fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
    else String.format("%02d:%02d", m, s)
}

@Composable
private fun NeteaseSearchResults(
    results: List<com.bilimusic.data.api.netease.NeteaseSong>,
    isSearching: Boolean,
    emptyHint: String? = null,
    onPlay: (com.bilimusic.data.api.netease.NeteaseSong) -> Unit,
    onDownload: (com.bilimusic.data.api.netease.NeteaseSong) -> Unit = {},
    onAddToPlaylist: (com.bilimusic.data.api.netease.NeteaseSong) -> Unit = {}
) {
    if (results.isEmpty() && isSearching) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LoadingIndicator()
                Spacer(Modifier.height(8.dp))
                Text("搜索中...", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } else if (results.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.Search, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                Spacer(Modifier.height(8.dp))
                Text(
                    emptyHint ?: "未找到结果",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
        }
    } else {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = bottomScrollPadding(4.dp))
        ) {
            itemsIndexed(results, key = { _, s -> s.id }) { index, song ->
                NeteaseSongItem(
                    song = song,
                    index = index,
                    onPlay = { onPlay(song) },
                    onDownload = { onDownload(song) },
                    onAddToPlaylist = { onAddToPlaylist(song) }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NeteaseSongItem(
    song: com.bilimusic.data.api.netease.NeteaseSong,
    index: Int,
    onPlay: () -> Unit,
    onDownload: () -> Unit = {},
    onAddToPlaylist: () -> Unit = {}
) {
    var showMenu by remember { mutableStateOf(false) }

    NeriSongRow(
        title = song.name,
        subtitle = song.artistName,
        onClick = onPlay,
        index = index,
        coverUrl = song.coverUrl,
        trailing = {
            IconButton(onClick = onDownload, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Filled.Download, "下载", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        },
        onMoreClick = { showMenu = true },
        footer = {
            Text(formatDuration(song.duration / 1000), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    )

    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        DropdownMenuItem(text = { Text("分享") }, onClick = {
            showMenu = false
            try {
                ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, "【${song.name}】- ${song.artistName}\nhttps://music.163.com/song?id=${song.id}")
                    putExtra(android.content.Intent.EXTRA_SUBJECT, song.name)
                }.let { android.content.Intent.createChooser(it, "分享") })
            } catch (_: Exception) {}
        }, leadingIcon = { Icon(Icons.Filled.Share, null) })
        DropdownMenuItem(text = { Text("在哔哩哔哩搜索") }, onClick = {
            showMenu = false
            try {
                ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                    data = android.net.Uri.parse("https://search.bilibili.com/all?keyword=${java.net.URLEncoder.encode(song.name + " " + song.artistName, "UTF-8")}")
                })
            } catch (_: Exception) {}
        }, leadingIcon = { Icon(Icons.Filled.OpenInBrowser, null) })
        DropdownMenuItem(text = { Text("添加到歌单") }, onClick = {
            showMenu = false; onAddToPlaylist()
        }, leadingIcon = { Icon(Icons.Filled.PlaylistAdd, null) })
    }
}

/** 歌单摘要卡（Neri Clean）：封面 + 标题 + 副标题 + 来源徽标 */
@Composable
private fun PlaylistSummaryCard(
    name: String,
    coverUrl: String?,
    subtitle: String,
    badge: String,
    onClick: () -> Unit
) {
    NeriCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        onClick = onClick
    ) {
        Row(
            Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BiliAsyncImage(
                model = coverUrl,
                contentDescription = "封面",
                modifier = Modifier.size(56.dp).clip(LocalNeriDesign.current.coverSmallShape),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (badge.isNotBlank()) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), CircleShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 空态占位（搜索中 / 无结果 + 可读提示） */
@Composable
private fun SearchStatePlaceholder(isSearching: Boolean, emptyHint: String?, emptyIcon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Outlined.Search) {
    if (isSearching) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LoadingIndicator()
                Spacer(Modifier.height(8.dp))
                Text("搜索中...", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(emptyIcon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                Spacer(Modifier.height(8.dp))
                Text(
                    emptyHint ?: "未找到结果",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NeteasePlaylistResults(
    playlists: List<com.bilimusic.data.api.netease.NeteasePlaylist>,
    isSearching: Boolean,
    emptyHint: String? = null,
    onPlaylistClick: (Long) -> Unit
) {
    if (playlists.isEmpty()) {
        SearchStatePlaceholder(isSearching = isSearching, emptyHint = emptyHint ?: "未找到歌单")
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = bottomScrollPadding(4.dp))
    ) {
        items(playlists, key = { it.id }) { pl ->
            PlaylistSummaryCard(
                name = pl.name,
                coverUrl = pl.coverUrl,
                subtitle = "${pl.songCount} 首" + if (pl.nickname.isNotBlank()) " · ${pl.nickname}" else "",
                badge = "网易云",
                onClick = { onPlaylistClick(pl.id) }
            )
        }
    }
}

/** QQ音乐 / 酷狗 / 汽水 歌单结果 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemotePlaylistResults(
    playlists: List<RemotePlaylistSummary>,
    isSearching: Boolean,
    emptyHint: String? = null,
    onPlaylistClick: (RemotePlaylistSummary) -> Unit
) {
    if (playlists.isEmpty()) {
        SearchStatePlaceholder(isSearching = isSearching, emptyHint = emptyHint ?: "未找到歌单")
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = bottomScrollPadding(4.dp))
    ) {
        itemsIndexed(playlists, key = { idx, pl -> "${pl.source.name}_${pl.remoteId}_$idx" }) { _, pl ->
            PlaylistSummaryCard(
                name = pl.name,
                coverUrl = pl.coverUrl,
                subtitle = buildString {
                    append("${pl.songCount} 首")
                    val creator = pl.creator
                    if (!creator.isNullOrBlank()) append(" · $creator")
                },
                badge = pl.source.label,
                onClick = { onPlaylistClick(pl) }
            )
        }
    }
}

/** QQ音乐 / 酷狗 / 汽水 歌曲结果（NeriSongRow + 来源徽标 + 时长） */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteSongResults(
    songs: List<Music>,
    isSearching: Boolean,
    emptyHint: String? = null,
    onPlay: (Music) -> Unit,
    onAddToPlaylist: (Music) -> Unit = {}
) {
    if (songs.isEmpty()) {
        SearchStatePlaceholder(isSearching = isSearching, emptyHint = emptyHint ?: "未找到歌曲")
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = bottomScrollPadding(4.dp))
    ) {
        itemsIndexed(songs, key = { idx, s -> "${s.id}_$idx" }) { index, song ->
            RemoteSongItem(
                song = song,
                index = index,
                onPlay = { onPlay(song) },
                onAddToPlaylist = { onAddToPlaylist(song) }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteSongItem(
    song: Music,
    index: Int,
    onPlay: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val sourceLabel = song.musicSource.label

    NeriSongRow(
        title = song.title,
        subtitle = song.artist.ifBlank { "未知" },
        onClick = onPlay,
        index = index,
        coverUrl = song.coverUrl,
        onMoreClick = { showMenu = true },
        footer = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.12f), CircleShape)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                if (song.vipOnly) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "VIP",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.error,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.error.copy(alpha = 0.12f), CircleShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(formatDuration(song.duration / 1000L), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
    )

    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        DropdownMenuItem(text = { Text("在哔哩哔哩搜索") }, onClick = {
            showMenu = false
            try {
                ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                    data = android.net.Uri.parse("https://search.bilibili.com/all?keyword=${java.net.URLEncoder.encode(song.title + " " + song.artist, "UTF-8")}")
                })
            } catch (_: Exception) {}
        }, leadingIcon = { Icon(Icons.Filled.OpenInBrowser, null) })
        DropdownMenuItem(text = { Text("添加到歌单") }, onClick = {
            showMenu = false
            onAddToPlaylist()
        }, leadingIcon = { Icon(Icons.Filled.PlaylistAdd, null) })
    }
}

/** QQ音乐 / 酷狗 歌手结果 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteArtistResults(
    artists: List<RemoteArtistItem>,
    isSearching: Boolean,
    emptyHint: String? = null,
    onArtistClick: (RemoteArtistItem) -> Unit
) {
    if (artists.isEmpty()) {
        SearchStatePlaceholder(isSearching = isSearching, emptyHint = emptyHint ?: "未找到歌手")
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = bottomScrollPadding(4.dp))
    ) {
        itemsIndexed(artists, key = { idx, a -> "${a.source.name}_${a.id}_$idx" }) { _, artist ->
            NeriCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                onClick = { onArtistClick(artist) }
            ) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    BiliAsyncImage(
                        model = artist.avatar,
                        contentDescription = "头像",
                        modifier = Modifier.size(56.dp).clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(artist.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = artist.source.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), CircleShape)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = buildString {
                                    append("歌手")
                                    artist.musicCount?.let { if (it > 0) append(" · $it 首") }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArtistResultList(
    results: List<com.bilimusic.data.api.netease.NeteaseSong>,
    isSearching: Boolean,
    emptyHint: String? = null,
    onArtistClick: (com.bilimusic.data.api.netease.NeteaseSong) -> Unit
) {
    if (results.isEmpty()) {
        SearchStatePlaceholder(isSearching = isSearching, emptyHint = emptyHint ?: "未找到艺人")
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = bottomScrollPadding(4.dp))
    ) {
        itemsIndexed(results, key = { _, s -> s.id }) { _, artist ->
            val alpha by androidx.compose.animation.core.animateFloatAsState(
                targetValue = 1f,
                animationSpec = bounceGentle(),
                label = "fade"
            )
            Box(modifier = Modifier.graphicsLayer(alpha = alpha)) {
                NeriCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    onClick = { onArtistClick(artist) }
                ) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        BiliAsyncImage(
                            model = artist.coverUrl,
                            contentDescription = "头像",
                            modifier = Modifier.size(56.dp).clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(artist.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
                            Text("歌手", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// ===== 远端歌单预览（全部音源通用） =====
@Composable
private fun RemotePlaylistPreviewScreen(
    playlistName: String,
    sourceLabel: String,
    songs: List<Music>,
    isLoading: Boolean,
    error: String? = null,
    onBack: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onAddToPlaylist: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text(playlistName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (sourceLabel.isNotBlank()) {
                        Text(sourceLabel, style = MaterialTheme.typography.labelSmall, color = colors.primary)
                    }
                }
            },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            actions = {
                if (songs.isNotEmpty()) {
                    TextButton(onClick = onAddToPlaylist) {
                        Icon(Icons.Filled.PlaylistAdd, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("创建歌单")
                    }
                }
            }
        )

        when {
            isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            songs.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    error ?: "歌单为空",
                    color = colors.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = bottomScrollPadding(4.dp))
            ) {
                itemsIndexed(songs, key = { idx, s -> "${s.id}_$idx" }) { index, song ->
                    NeriSongRow(
                        title = song.title,
                        subtitle = song.artist.ifBlank { "未知" },
                        onClick = { onPlaySong(index) },
                        index = index,
                        coverUrl = song.coverUrl,
                        footer = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (sourceLabel.isNotBlank()) {
                                    Text(sourceLabel, style = MaterialTheme.typography.labelSmall, color = colors.primary)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    formatDuration(song.duration / 1000L),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    )
                }
            }
        }
    }
}

// ===== QQ音乐 / 酷狗 歌手详情 =====
@Composable
private fun RemoteArtistDetailScreen(
    detail: ArtistDetailUi,
    onBack: () -> Unit,
    onPlaySong: (Music) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val tokens = LocalNeriDesign.current
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(detail.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = tokens.pageHorizontalPadding, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BiliAsyncImage(
                model = detail.coverUrl,
                contentDescription = "头像",
                modifier = Modifier.size(64.dp).clip(CircleShape),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    detail.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${detail.source.label} · 热门歌曲",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }

        when {
            detail.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            detail.songs.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    detail.hint ?: "暂无歌曲",
                    color = colors.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = bottomScrollPadding(4.dp))
            ) {
                itemsIndexed(detail.songs, key = { idx, s -> "${s.id}_$idx" }) { index, song ->
                    NeriSongRow(
                        title = song.title,
                        subtitle = song.artist.ifBlank { "未知" },
                        onClick = { onPlaySong(song) },
                        index = index,
                        coverUrl = song.coverUrl,
                        footer = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = detail.source.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.primary,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(colors.primary.copy(alpha = 0.12f), CircleShape)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    formatDuration(song.duration / 1000L),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    )
                }
            }
        }
    }
}

/** Clean 配色圆角弹窗（保留全部回调，仅替换外观） */
@Composable
private fun NeriAlertDialog(
    onDismissRequest: () -> Unit,
    title: String,
    confirmButton: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        shape = LocalNeriDesign.current.dialogShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { content() },
        confirmButton = confirmButton
    )
}
