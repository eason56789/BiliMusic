package com.bilimusic.ui.screens.playlist

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bilimusic.data.api.BilibiliApiClient
import com.bilimusic.data.model.*
import com.bilimusic.data.repository.MusicRepository
import com.bilimusic.player.MusicPlayer
import com.bilimusic.data.preferences.AppPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PlaylistUiState(
    val playlists: List<Playlist> = emptyList(),
    val currentPlaylistSongs: List<Music> = emptyList(),
    val selectedPlaylistId: String? = null,
    val isShowingDetail: Boolean = false,
    val isCreatingPlaylist: Boolean = false,
    val newPlaylistName: String = "",
    val newPlaylistDescription: String = "",
    val error: String? = null,
    val errorTitle: String? = null,
    // Batch selection
    val isSelecting: Boolean = false,
    val selectedSongIds: Set<String> = emptySet(),
    // Copy/Move target
    val showTargetPlaylistDialog: Boolean = false,
    var isCopyMode: Boolean = true,
    // Tab
    val selectedTab: Int = 0,
    // 视图模式
    val isGridView: Boolean = false,
    // 最近播放
    val recentSongs: List<Music> = emptyList(),
    val isShowingRecent: Boolean = false,
    // 同步 哔哩哔哩收藏夹
    val isSyncing: Boolean = false,
    val showSyncDialog: Boolean = false,
    // 已下载（虚拟歌单 + 全局下载勾标记，独立于下载记录持久化）
    val completedDownloads: List<DownloadedSong> = emptyList(),
    val downloadedSongIds: Set<String> = emptySet(),
    val isShowingDownloaded: Boolean = false,
    // 编辑歌单对话框
    val isEditingPlaylist: Boolean = false,
    val editName: String = "",
    val editDescription: String = "",
    val editCoverUrl: String? = null,
    // 增强同步对话框
    val syncDirection: Int = 0,                    // 0=拉取 1=推送
    val syncDeleteMode: Boolean = false,
    val syncFolders: List<BilibiliFavoriteFolder> = emptyList(),
    val syncSelectedFolderId: Long? = null,
    val syncLoadingFolders: Boolean = false,
    val syncDiffAdd: Int = 0,
    val syncDiffRemove: Int = 0,
    val showSyncDiffWarning: Boolean = false,
    // 开发者设置：歌单网格卡片背景透明度
    val gridCardBackgroundAlpha: Float = 0f
)

@HiltViewModel
class PlaylistViewModel @Inject constructor(
    private val repository: MusicRepository,
    private val musicPlayer: MusicPlayer,
    private val preferences: AppPreferences,
    @ApplicationContext private val context: Context
) : ViewModel() {

    companion object {
        const val DOWNLOADED_PLAYLIST_MARKER = "__downloaded__"
        const val SYNC_DIFF_THRESHOLD = 50
    }

    private val _uiState = MutableStateFlow(PlaylistUiState())
    val uiState: StateFlow<PlaylistUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                repository.getAllPlaylists().collect { playlists ->
                    _uiState.update { it.copy(playlists = playlists) }
                }
            } catch (_: Exception) {}
        }
        viewModelScope.launch {
            try {
                repository.getRecentPlays().collect { recent ->
                    _uiState.update { it.copy(recentSongs = recent.map { play ->
                        Music(id = play.id, title = play.title, artist = play.artist,
                            coverUrl = play.coverUrl, duration = play.duration, source = play.source,
                            bvid = play.bvid, neteaseId = play.neteaseId)
                    }) }
                }
            } catch (_: Exception) {}
        }
        viewModelScope.launch {
            try {
                repository.getDownloadedSongs().collect { songs ->
                    _uiState.update { it.copy(
                        completedDownloads = songs,
                        downloadedSongIds = songs.map { s -> s.songId }.toSet()
                    ) }
                }
            } catch (_: Exception) {}
        }
        viewModelScope.launch {
            try {
                preferences.gridCardBackgroundAlpha.collect { alpha ->
                    _uiState.update { it.copy(gridCardBackgroundAlpha = alpha) }
                }
            } catch (_: Exception) {}
        }
    }

    fun setPlaylistTab(tab: Int) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun toggleGridView() {
        _uiState.update { it.copy(isGridView = !it.isGridView) }
    }

    fun showRecentPlaylist() {
        val recent = _uiState.value.recentSongs
        if (recent.isEmpty()) return
        _uiState.update {
            it.copy(
                isShowingDetail = true,
                selectedPlaylistId = "__recent__",
                currentPlaylistSongs = recent
            )
        }
    }

    fun hideRecentPlaylist() {
        _uiState.update { it.copy(isShowingDetail = false, selectedPlaylistId = null) }
    }

    fun clearRecentPlaylist() {
        viewModelScope.launch { repository.clearRecentPlays() }
    }

    fun playRecentSong(index: Int) {
        // 用详情页「显示」的列表（currentPlaylistSongs 快照）取歌，与用户看到的顺序一致。
        // 若改用响应式 recentSongs：播放某首后 DB 重排该列表，而显示快照不变，
        // 会导致"显示的是 A、播的却是 B"（索引错位）。
        val songs = _uiState.value.currentPlaylistSongs
        val song = songs.getOrNull(index) ?: return
        if (song.url != null && song.url.isNotBlank()) {
            // 有缓存的URL直接播放
            musicPlayer.playSongList(songs, index)
            return
        }
        // 没有URL需要获取
        viewModelScope.launch {
            try {
                var target = song
                val bvid = target.bvid
                if (bvid != null) {
                    val detail = com.bilimusic.data.api.BilibiliApiClient.getVideoDetail(bvid)
                    if (detail != null) {
                        val url = com.bilimusic.data.api.BilibiliApiClient.getAudioUrl(bvid, detail.cid)
                        if (url != null) target = target.copy(url = url)
                    }
                } else if (target.source == "NETEASE" && target.neteaseId > 0) {
                    val nid = target.neteaseId
                    val resp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        com.bilimusic.data.api.netease.NeteaseApiClient.getSongUrl(nid)
                    }
                    val url = com.bilimusic.data.api.netease.NeteaseSongParser.parseSongUrlRaw(resp)
                    if (url != null && url != "__VIP_ONLY__") target = target.copy(url = url)
                }
                val updatedSongs = songs.toMutableList().also { it[index] = target }
                musicPlayer.playSongList(updatedSongs, index)
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "无法播放: ${e.message}") }
            }
        }
    }

    fun playAllRecent() {
        if (_uiState.value.currentPlaylistSongs.isNotEmpty()) playRecentSong(0)
    }

    // ===== 已下载虚拟歌单 =====
    private fun DownloadedSong.toMusic(): Music = Music(
        id = songId, title = title, artist = artist, coverUrl = coverUrl,
        url = url, localPath = url, isLocal = true, source = "LOCAL",
        bvid = bvid, neteaseId = neteaseId
    )

    fun showDownloadedPlaylist() {
        val tasks = _uiState.value.completedDownloads
        if (tasks.isEmpty()) return
        _uiState.update { it.copy(
            isShowingDetail = true,
            selectedPlaylistId = DOWNLOADED_PLAYLIST_MARKER,
            currentPlaylistSongs = tasks.map { it.toMusic() },
            isShowingDownloaded = true
        ) }
    }

    fun playDownloadedSong(index: Int) {
        val songs = _uiState.value.currentPlaylistSongs
        val song = songs.getOrNull(index) ?: return
        val local = song.localPath
        if (local != null && File(local).exists()) {
            musicPlayer.playSongList(songs, index)
        } else {
            _uiState.update { it.copy(error = "本地文件不存在，可能已被删除") }
        }
    }

    fun removeDownloadedSong(songId: String) {
        viewModelScope.launch { repository.deleteDownloadedSong(songId) }
    }

    fun batchRemoveDownloaded() {
        val ids = _uiState.value.selectedSongIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { repository.deleteDownloadedSong(it) }
            _uiState.update {
                it.copy(
                    currentPlaylistSongs = it.currentPlaylistSongs.filter { s -> s.id !in ids },
                    error = "已移除 ${ids.size} 首下载", isSelecting = false, selectedSongIds = emptySet()
                )
            }
        }
    }

    private var playlistSongsJob: Job? = null

    fun showPlaylistDetail(playlistId: String) {
        _uiState.update {
            it.copy(selectedPlaylistId = playlistId, isShowingDetail = true)
        }
        // 取消上一个歌单的收集器，避免多个歌单的歌曲流交替写入 currentPlaylistSongs
        playlistSongsJob?.cancel()
        playlistSongsJob = viewModelScope.launch {
            try {
                repository.getSongsInPlaylist(playlistId).collect { songs ->
                    _uiState.update { it.copy(currentPlaylistSongs = songs) }
                    // 自动用第一首歌封面更新歌单封面（自定义封面 file:// 不被覆盖）
                    val firstCover = songs.firstOrNull()?.coverUrl
                    if (firstCover != null) {
                        val pl = _uiState.value.playlists.find { it.id == playlistId }
                        val coverIsCustom = pl?.coverUrl?.let {
                            it.startsWith("file://") || it.startsWith("content://") || it.startsWith("/")
                        } ?: false
                        if (pl != null && !coverIsCustom && pl.coverUrl != firstCover) {
                            repository.updatePlaylist(pl.copy(coverUrl = firstCover))
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun hidePlaylistDetail() {
        playlistSongsJob?.cancel()
        playlistSongsJob = null
        _uiState.update { it.copy(isShowingDetail = false, selectedPlaylistId = null, isShowingRecent = false, isShowingDownloaded = false) }
    }

    fun showCreatePlaylist() {
        _uiState.update { it.copy(isCreatingPlaylist = true, newPlaylistName = "", newPlaylistDescription = "") }
    }

    fun hideCreatePlaylist() {
        _uiState.update { it.copy(isCreatingPlaylist = false) }
    }

    fun setNewPlaylistName(name: String) {
        _uiState.update { it.copy(newPlaylistName = name) }
    }

    fun setNewPlaylistDescription(desc: String) {
        _uiState.update { it.copy(newPlaylistDescription = desc) }
    }

    fun createPlaylist() {
        val name = _uiState.value.newPlaylistName.trim()
        if (name.isBlank()) return
        viewModelScope.launch {
            try {
                repository.createPlaylist(name, _uiState.value.newPlaylistDescription.trim())
                _uiState.update { it.copy(isCreatingPlaylist = false) }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "创建失败: ${e.localizedMessage}", errorTitle = "错误") }
            }
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            try {
                val playlist = repository.getPlaylistById(playlistId) ?: return@launch
                repository.deletePlaylist(playlist)
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "删除失败: ${e.localizedMessage}", errorTitle = "错误") }
            }
        }
    }

    // ===== 编辑歌单 =====
    fun showEditPlaylist() {
        val pid = _uiState.value.selectedPlaylistId ?: return
        viewModelScope.launch {
            try {
                val pl = repository.getPlaylistById(pid) ?: return@launch
                _uiState.update { it.copy(
                    isEditingPlaylist = true,
                    editName = pl.name,
                    editDescription = pl.description,
                    editCoverUrl = pl.coverUrl
                ) }
            } catch (_: Exception) {}
        }
    }

    fun setEditName(name: String) = _uiState.update { it.copy(editName = name) }
    fun setEditDescription(desc: String) = _uiState.update { it.copy(editDescription = desc) }
    fun setEditCoverUrl(url: String?) = _uiState.update { it.copy(editCoverUrl = url) }
    fun hideEditPlaylist() = _uiState.update { it.copy(isEditingPlaylist = false) }

    fun saveEditPlaylist() {
        val pid = _uiState.value.selectedPlaylistId ?: return
        val name = _uiState.value.editName.trim()
        if (name.isBlank()) return
        viewModelScope.launch {
            try {
                val pl = repository.getPlaylistById(pid) ?: return@launch
                val firstCover = repository.getSongsInPlaylistOnce(pid).firstOrNull()?.coverUrl
                repository.updatePlaylist(pl.copy(
                    name = name,
                    description = _uiState.value.editDescription.trim(),
                    coverUrl = _uiState.value.editCoverUrl ?: firstCover
                ))
                _uiState.update { it.copy(isEditingPlaylist = false, error = "已保存") }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "保存失败: ${e.message}", errorTitle = "错误") }
            }
        }
    }

    fun pickCoverImage(uri: Uri) {
        viewModelScope.launch {
            try {
                val pid = _uiState.value.selectedPlaylistId ?: return@launch
                val dir = File(context.filesDir, "covers").apply { mkdirs() }
                val target = File(dir, "$pid.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                setEditCoverUrl("file://" + target.absolutePath)
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "选择封面失败: ${e.message}", errorTitle = "错误") }
            }
        }
    }

    fun removeSongFromPlaylist(playlistId: String, songId: String) {
        viewModelScope.launch {
            try {
                repository.removeSongFromPlaylist(playlistId, songId)
            } catch (_: Exception) {}
        }
    }

    fun playPlaylist(playlistId: String, startIndex: Int = 0) {
        viewModelScope.launch {
            try {
                var songs = repository.getSongsInPlaylistOnce(playlistId)
                if (songs.isEmpty()) return@launch
                val idx = startIndex.coerceIn(0, songs.lastIndex)
                val target = songs[idx]
                Log.i("PlaylistVM", "playPlaylist: idx=$idx, title=${target.title}, bvid=${target.bvid}, hasUrl=${target.url != null}, hasLocal=${target.localPath != null}")
                // 确保当前歌曲有音频URL
                var resolvedSongs = songs
                val resolvedTarget = resolvedSongs[idx]

                // 1) 哔哩哔哩: 通过bvid获取音频URL
                if (resolvedTarget.url == null && resolvedTarget.localPath == null && resolvedTarget.bvid != null) {
                    try {
                        Log.i("PlaylistVM", "No URL, fetching from 哔哩哔哩 API: bvid=${resolvedTarget.bvid}")
                        val detail = BilibiliApiClient.getVideoDetail(resolvedTarget.bvid)
                        Log.i("PlaylistVM", "getVideoDetail result: ${detail != null}")
                        if (detail != null) {
                            val url = BilibiliApiClient.getAudioUrl(resolvedTarget.bvid, detail.cid)
                            Log.i("PlaylistVM", "getAudioUrl result: ${url != null}  url=${url?.take(60)}")
                            if (url != null) {
                                val updated = resolvedTarget.copy(url = url)
                                repository.saveMusic(updated)
                                resolvedSongs = resolvedSongs.toMutableList().also { it[idx] = updated }
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("PlaylistVM", "Failed to get audio URL for ${resolvedTarget.bvid}", e)
                    }
                }

                // 2) 网易云歌曲：获取音源
                val afterBili = resolvedSongs[idx]
                if (afterBili.url == null && afterBili.localPath == null && afterBili.source == "NETEASE" && afterBili.neteaseId > 0) {
                    try {
                        val resp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            com.bilimusic.data.api.netease.NeteaseApiClient.getSongUrl(afterBili.neteaseId)
                        }
                        val url = com.bilimusic.data.api.netease.NeteaseSongParser.parseSongUrlRaw(resp)
                        if (url != null && url != "__VIP_ONLY__") {
                            val updated = afterBili.copy(url = url)
                            repository.saveMusic(updated)
                            resolvedSongs = resolvedSongs.toMutableList().also { it[idx] = updated }
                        } else {
                            // VIP only or no URL - fallback to 哔哩哔哩
                            val mutableSongs = resolvedSongs.toMutableList()
                            fallbackNeteaseSong(afterBili, mutableSongs, idx)
                            resolvedSongs = repository.getSongsInPlaylistOnce(playlistId)
                        }
                    } catch (_: Exception) {
                        val mutableSongs = resolvedSongs.toMutableList()
                        fallbackNeteaseSong(afterBili, mutableSongs, idx)
                        resolvedSongs = repository.getSongsInPlaylistOnce(playlistId)
                    }
                }

                // 3) 仍然没有URL → 跳过
                if (resolvedSongs[idx].url == null && resolvedSongs[idx].localPath == null) {
                    _uiState.update { it.copy(error = "此歌曲暂时无法播放，正在跳过...") }
                    if (startIndex + 1 < resolvedSongs.size) {
                        playPlaylist(playlistId, startIndex + 1)
                    }
                    return@launch
                }
                musicPlayer.playSongList(resolvedSongs, idx)
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "播放失败: ${e.message}", errorTitle = "错误") }
            }
        }
    }

    private suspend fun fallbackNeteaseSong(song: com.bilimusic.data.model.Music, songs: MutableList<com.bilimusic.data.model.Music>, idx: Int) {
        try {
            val keyword = "${song.title} ${song.artist}"
            val best = com.bilimusic.data.api.BilibiliApiClient.pickClosestVideo(keyword, song.duration / 1000L) ?: return
            val detail = com.bilimusic.data.api.BilibiliApiClient.getVideoDetail(best.bvid) ?: return
            val streamUrl = com.bilimusic.data.api.BilibiliApiClient.getAudioUrl(best.bvid, detail.cid) ?: return
            val updated = song.copy(url = streamUrl, bvid = best.bvid)
            repository.saveMusic(updated)
            songs[idx] = updated
        } catch (_: Exception) {}
    }

    fun pausePlayback() {
        if (musicPlayer.isPlaying.value) {
            musicPlayer.togglePlayPause()
        }
    }

    fun downloadSong(songId: String) {
        val songs = _uiState.value.currentPlaylistSongs
        val recent = _uiState.value.recentSongs
        val song = songs.find { it.id == songId } ?: recent.find { it.id == songId } ?: return
        downloadMusic(song)
    }

    private fun downloadMusic(song: Music) {
        viewModelScope.launch {
            try {
                var audioUrl = song.url
                if (song.bvid != null && song.bvid.isNotBlank()) {
                    // 多P视频按所在分P取cid，下载的是该分P的音频
                    val cid = if (song.page > 1) com.bilimusic.data.api.BilibiliApiClient.getCidForPage(song.bvid, song.page)
                              else com.bilimusic.data.api.BilibiliApiClient.getVideoDetail(song.bvid)?.cid ?: 0L
                    if (cid > 0) {
                        val dashUrl = com.bilimusic.data.api.BilibiliApiClient.getDownloadAudioUrl(song.bvid, cid)
                        if (dashUrl != null) audioUrl = dashUrl
                    }
                } else if (song.neteaseId > 0) {
                    val resp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        com.bilimusic.data.api.netease.NeteaseApiClient.getSongUrl(song.neteaseId)
                    }
                    val url = com.bilimusic.data.api.netease.NeteaseSongParser.parseSongUrlRaw(resp)
                    if (url != null && url != "__VIP_ONLY__") audioUrl = url
                }
                val finalUrl = audioUrl?.takeIf { it.isNotBlank() }
                    ?: song.localPath?.takeIf { it.isNotBlank() }
                if (finalUrl == null) {
                    _uiState.update { it.copy(error = "该歌曲无可用下载源 (｡ŏ﹏ŏ)") }
                    return@launch
                }
                val task = DownloadTask(
                    id = song.id, musicId = song.id,
                    title = song.title, artist = song.artist,
                    coverUrl = song.coverUrl,
                    url = finalUrl
                )
                repository.addDownloadTask(task)
                repository.updateDownloadTaskStatus(task.id, DownloadStatus.PENDING)
                _uiState.update { it.copy(error = "已添加到下载列表 (๑•̀ㅂ•́)و✧") }
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "下载失败 (｡ŏ﹏ŏ)") }
            }
        }
    }

    // ===== Batch Selection =====
    fun toggleSongSelection(songId: String) {
        _uiState.update {
            val newSet = it.selectedSongIds.toMutableSet()
            if (newSet.contains(songId)) newSet.remove(songId) else newSet.add(songId)
            it.copy(selectedSongIds = newSet, isSelecting = newSet.isNotEmpty())
        }
    }

    fun enterSelectionMode(firstId: String) {
        _uiState.update { it.copy(isSelecting = true, selectedSongIds = setOf(firstId)) }
    }

    fun exitSelectionMode() {
        _uiState.update { it.copy(isSelecting = false, selectedSongIds = emptySet()) }
    }

    fun selectAllSongs() {
        _uiState.update { it.copy(selectedSongIds = it.currentPlaylistSongs.map { m -> m.id }.toSet()) }
    }

    fun showCopyDialog(isCopy: Boolean) {
        _uiState.update { it.copy(showTargetPlaylistDialog = true, isCopyMode = isCopy) }
    }

    fun hideTargetDialog() {
        _uiState.update { it.copy(showTargetPlaylistDialog = false) }
    }

    fun batchCopyOrMoveToPlaylist(targetPlaylistId: String) {
        val state = _uiState.value
        val fromPlaylistId = state.selectedPlaylistId ?: return
        viewModelScope.launch {
            state.selectedSongIds.forEach { songId ->
                if (state.isCopyMode) repository.copySongToPlaylist(fromPlaylistId, targetPlaylistId, songId)
                else repository.moveSongToPlaylist(fromPlaylistId, targetPlaylistId, songId)
            }
            _uiState.update {
                it.copy(error = if (state.isCopyMode) "已复制到歌单" else "已移动到歌单",
                    isSelecting = false, selectedSongIds = emptySet(), showTargetPlaylistDialog = false)
            }
        }
    }

    // ===== Reorder =====
    fun moveSong(fromIndex: Int, toIndex: Int) {
        val songs = _uiState.value.currentPlaylistSongs.toMutableList()
        if (fromIndex !in songs.indices || toIndex !in songs.indices) return
        val song = songs.removeAt(fromIndex)
        songs.add(toIndex, song)
        _uiState.update { it.copy(currentPlaylistSongs = songs) }
        // Persist new order
        val playlistId = _uiState.value.selectedPlaylistId ?: return
        viewModelScope.launch {
            songs.forEachIndexed { index, music ->
                repository.reorderSong(playlistId, music.id, index)
            }
            repository.apply {
                val playlist = getPlaylistById(playlistId) ?: return@launch
                updatePlaylist(playlist.copy(updatedAt = System.currentTimeMillis()))
            }
        }
    }

    fun importBilibiliFavorites(cookie: String, folderId: Long) {
        viewModelScope.launch {
            try {
                _uiState.update { it.copy(error = null) }
                Log.i("PlaylistVM", "开始导入收藏夹: folderId=$folderId cookieLen=${cookie.length}")
                val videos = BilibiliApiClient.getFavoriteResources(cookie, folderId)
                Log.i("PlaylistVM", "API返回 ${videos.size} 个视频")
                if (videos.isEmpty()) {
                    _uiState.update { it.copy(error = "收藏夹为空或获取失败", errorTitle = "导入失败") }
                    return@launch
                }
                // 保持 getFavoriteResources 返回顺序（最新收藏在前，与B站App收藏夹一致）
                val folderName = "哔哩哔哩收藏"
                val existing = repository.getAllPlaylistsOnce().find { it.favoriteFolderId == folderId }
                val playlist = if (existing != null) existing else {
                    Playlist(name = folderName, favoriteFolderId = folderId, favoriteFolderName = folderName)
                }
                if (existing == null) {
                    repository.insertPlaylist(playlist)
                } else {
                    // 歌单已存在：先清空旧歌曲，用最新顺序重新插入（否则 @Insert(IGNORE) 不会更新顺序）
                    repository.clearPlaylistSongs(existing.id)
                }
                Log.i("PlaylistVM", "歌单: ${playlist.id} (${playlist.name}) folderId=$folderId")
                val musics = videos.map { video ->
                    Music(
                        id = video.bvid,
                        title = video.title,
                        artist = video.author,
                        coverUrl = video.coverUrl,
                        duration = video.duration * 1000,
                        bvid = video.bvid
                    )
                }
                repository.batchAddSongsToPlaylist(playlist.id, musics)
                Log.i("PlaylistVM", "入库完成: ${musics.size} 首")
                val msg = "成功导入 ${musics.size} 首歌曲到歌单"
                _uiState.update { it.copy(error = msg) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(error = "导入失败: ${e.localizedMessage ?: "未知错误"}", errorTitle = "导入失败")
                }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null, errorTitle = null) }
    }

    // ===== Batch Operations =====
    fun batchDownloadSongs() {
        val state = _uiState.value
        val ids = state.selectedSongIds.toList()
        if (ids.isEmpty()) return
        ids.forEach { id -> downloadSong(id) }
        _uiState.update {
            it.copy(error = "已添加 ${ids.size} 首到下载", isSelecting = false, selectedSongIds = emptySet())
        }
    }

    fun batchRemoveSongs() {
        val state = _uiState.value
        val playlistId = state.selectedPlaylistId ?: return
        val ids = state.selectedSongIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            if (playlistId == "__recent__") {
                ids.forEach { repository.removeRecentPlayById(it) }
                val updated = state.recentSongs.filter { it.id !in ids }
                _uiState.update {
                    it.copy(currentPlaylistSongs = updated, error = "已移除 ${ids.size} 首", isSelecting = false, selectedSongIds = emptySet())
                }
            } else {
                ids.forEach { repository.removeSongFromPlaylist(playlistId, it) }
                val updated = state.currentPlaylistSongs.filter { it.id !in ids }
                _uiState.update {
                    it.copy(currentPlaylistSongs = updated, error = "已移除 ${ids.size} 首", isSelecting = false, selectedSongIds = emptySet())
                }
            }
        }
    }

    fun commitSongOrder(playlistId: String, orderedSongIds: List<String>) {
        viewModelScope.launch {
            orderedSongIds.forEachIndexed { index, songId ->
                repository.reorderSong(playlistId, songId, index)
            }
        }
    }

    fun showSyncDialog() {
        _uiState.update {
            it.copy(showSyncDialog = true, syncDirection = 0, syncDeleteMode = false,
                syncDiffAdd = 0, syncDiffRemove = 0, showSyncDiffWarning = false)
        }
        loadSyncFolders()
    }

    fun hideSyncDialog() {
        _uiState.update { it.copy(showSyncDialog = false) }
    }

    fun hideSyncDiffWarning() = _uiState.update { it.copy(showSyncDiffWarning = false) }

    fun setSyncDirection(direction: Int) = _uiState.update { it.copy(syncDirection = direction) }
    fun setSyncDeleteMode(enabled: Boolean) = _uiState.update { it.copy(syncDeleteMode = enabled) }
    fun setSyncSelectedFolder(id: Long) = _uiState.update { it.copy(syncSelectedFolderId = id) }

    fun loadSyncFolders() {
        viewModelScope.launch {
            try {
                val cookie = preferences.bilibiliCookie.first()
                if (cookie.isBlank()) {
                    _uiState.update { it.copy(syncLoadingFolders = false, error = "请先在设置中登录哔哩哔哩账号", errorTitle = "未登录") }
                    return@launch
                }
                _uiState.update { it.copy(syncLoadingFolders = true) }
                val folders = BilibiliApiClient.getFavoriteFolders(cookie)
                val current = _uiState.value.playlists
                    .find { it.id == _uiState.value.selectedPlaylistId }?.favoriteFolderId
                _uiState.update {
                    it.copy(syncLoadingFolders = false, syncFolders = folders,
                        syncSelectedFolderId = current ?: folders.firstOrNull()?.id)
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(syncLoadingFolders = false, error = "获取收藏夹失败: ${e.message}", errorTitle = "同步") }
            }
        }
    }

    fun startSync() {
        val pid = _uiState.value.selectedPlaylistId ?: return
        val folderId = _uiState.value.syncSelectedFolderId ?: return
        viewModelScope.launch {
            try {
                val cookie = preferences.bilibiliCookie.first()
                if (cookie.isBlank()) {
                    _uiState.update { it.copy(error = "请先登录哔哩哔哩账号", errorTitle = "未登录") }
                    return@launch
                }
                // 持久化收藏夹关联
                val pl = repository.getPlaylistById(pid)
                val folder = _uiState.value.syncFolders.find { it.id == folderId }
                if (pl != null && (pl.favoriteFolderId != folderId || pl.favoriteFolderName != folder?.title)) {
                    repository.updatePlaylist(pl.copy(favoriteFolderId = folderId, favoriteFolderName = folder?.title))
                }
                // 计算差异
                val (add, remove) = when (_uiState.value.syncDirection) {
                    0 -> { // 拉取
                        val videos = BilibiliApiClient.getFavoriteResources(cookie, folderId)
                        val localIds = repository.getSongsInPlaylistOnce(pid).map { it.id }.toSet()
                        val bvids = videos.map { it.bvid }.toSet()
                        val adds = videos.filter { it.bvid !in localIds }
                        val rems = if (_uiState.value.syncDeleteMode) localIds.filter { it !in bvids } else emptyList()
                        adds.size to rems.size
                    }
                    else -> { // 推送
                        val favVideos = BilibiliApiClient.getFavoriteResources(cookie, folderId)
                        val favBvids = favVideos.map { it.bvid }.toSet()
                        val toPush = repository.getSongsInPlaylistOnce(pid)
                            .count { it.bvid != null && it.bvid.isNotBlank() && it.bvid !in favBvids }
                        toPush to 0
                    }
                }
                if (add + remove > SYNC_DIFF_THRESHOLD) {
                    _uiState.update { it.copy(syncDiffAdd = add, syncDiffRemove = remove, showSyncDiffWarning = true) }
                } else {
                    runSyncNow(pid, folderId)
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSyncing = false, error = "同步失败: ${e.message}", errorTitle = "同步") }
            }
        }
    }

    fun confirmSync() {
        val pid = _uiState.value.selectedPlaylistId ?: return
        val folderId = _uiState.value.syncSelectedFolderId ?: return
        _uiState.update { it.copy(showSyncDiffWarning = false) }
        runSyncNow(pid, folderId)
    }

    private fun runSyncNow(playlistId: String, folderId: Long) {
        viewModelScope.launch {
            try {
                val cookie = preferences.bilibiliCookie.first() ?: return@launch
                _uiState.update { it.copy(isSyncing = true) }
                when (_uiState.value.syncDirection) {
                    0 -> {
                        // 拉取
                        val videos = BilibiliApiClient.getFavoriteResources(cookie, folderId)
                        val existingIds = repository.getSongsInPlaylistOnce(playlistId).map { it.id }.toSet()
                        var added = 0; var skipped = 0
                        videos.forEach { video ->
                            if (video.bvid in existingIds) skipped++
                            else {
                                repository.addSongToPlaylist(playlistId, Music(
                                    id = video.bvid, title = video.title, artist = video.author,
                                    coverUrl = video.coverUrl, duration = video.duration * 1000, bvid = video.bvid))
                                added++
                            }
                        }
                        var removed = 0
                        if (_uiState.value.syncDeleteMode) {
                            val currentIds = repository.getSongsInPlaylistOnce(playlistId).map { it.id }.toSet()
                            val bvids = videos.map { it.bvid }.toSet()
                            val toRemove = currentIds.filter { it !in bvids }
                            if (toRemove.isNotEmpty()) {
                                repository.batchRemoveSongs(playlistId, toRemove)
                                removed = toRemove.size
                            }
                        }
                        repository.updatePlaylistSongCount(playlistId)
                        _uiState.update {
                            it.copy(isSyncing = false,
                                error = "同步完成：新增$added 跳过$skipped${if (removed > 0) " 删除$removed" else ""}")
                        }
                    }
                    else -> {
                        // 推送
                        val playlistSongs = repository.getSongsInPlaylistOnce(playlistId)
                        val songsWithBvid = playlistSongs.filter { it.bvid != null && it.bvid.isNotBlank() }
                        val favVideos = BilibiliApiClient.getFavoriteResources(cookie, folderId)
                        val favBvids = favVideos.map { it.bvid }.toSet()
                        var pushed = 0; var skipped = 0; var failed = 0
                        songsWithBvid.forEach { song ->
                            if (song.bvid in favBvids) skipped++
                            else {
                                if (BilibiliApiClient.addVideoToFavorite(cookie, folderId, song.bvid!!)) pushed++ else failed++
                            }
                        }
                        var removed = 0
                        if (_uiState.value.syncDeleteMode) {
                            val localBvids = songsWithBvid.map { it.bvid!! }.toSet()
                            val toRemove = favVideos.filter { it.bvid !in localBvids }
                            toRemove.forEach { video ->
                                if (BilibiliApiClient.removeVideoFromFavorite(cookie, folderId, video.bvid)) removed++
                            }
                        }
                        _uiState.update {
                            it.copy(isSyncing = false,
                                error = "推送完成：新增$pushed 跳过$skipped${if (failed > 0) " 失败$failed" else ""}${if (removed > 0) " 删除$removed" else ""}")
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSyncing = false, error = "同步失败: ${e.message}", errorTitle = "同步") }
            }
        }
    }
}
