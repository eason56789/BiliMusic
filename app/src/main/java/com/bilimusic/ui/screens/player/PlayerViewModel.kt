package com.bilimusic.ui.screens.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.util.Log
import com.bilimusic.data.api.BilibiliApiClient
import com.bilimusic.data.api.LyricTextParser
import com.bilimusic.data.player.RichLyricsRepository
import com.bilimusic.data.player.RichLyricsResult
import com.bilimusic.data.model.*
import com.bilimusic.data.player.PlayableSource
import com.bilimusic.data.player.PlaybackSourceResolver
import com.bilimusic.data.preferences.AppPreferences
import com.bilimusic.data.repository.MusicRepository
import com.bilimusic.player.MusicPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class PlayerUiState(
    val currentSong: Music? = null,
    // 当前播放音源是否为「B 站垫底」兜底：QQ/酷狗/VIP 等原音源不可用时自动换源为 B 站同曲，
    // 供 UI 提示「已切到 B 站音源」。仅新增字段，不改动既有状态。
    val isFallbackSource: Boolean = false,
    val isPlaying: Boolean = false,
    // 注意：播放位置（currentPosition）不放在 uiState 中 —— 它随播放器 250ms 轮询变化，
    // 若写入 uiState 会导致整棵播放器 UI（模糊背景/封面/控件）以 4Hz 频率重组，造成动画卡顿。
    // 进度条/时间/歌词改为直接窄范围收集 musicPlayer.currentPosition。
    val duration: Long = 0L,
    val playMode: PlayMode = PlayMode.LOOP,
    val playlist: List<Music> = emptyList(),
    val blurDegree: Float = 100f,
    val progressBarStyle: ProgressBarStyle = ProgressBarStyle.LINEAR,
    val playerBgPureColor: Boolean = false,
    val isMinimized: Boolean = false,
    val playerError: String? = null,
    val lyrics: List<com.bilimusic.data.api.LyricLine> = emptyList(),
    val showLyrics: Boolean = false,
    val currentLyricIndex: Int = -1,
    val lyricBlurEnabled: Boolean = true,
    val lyricBlurAmount: Float = 8f,
    val lyricBlurCurrent: Float = 0f,
    val lyricBlurNear: Float = 4f,
    val lyricBlurMid: Float = 8f,
    val lyricBlurFar: Float = 12f,
    val lyricTextAlign: String = "center",
    val lyricFontSize: Float = 24f,
    val lyricOffsetX: Float = 0f,
    val lyricOffsetY: Float = -120f,
    val lyricOffsetMs: Int = 0,
    // jizura(印刷分镜)舞台的情绪 / 风格,与桌面 pvJizuraMood / pvJizuraStyle 对应
    val jizuraMood: String = "auto",
    val jizuraStyle: String = "auto",
    val lyricAlphaCurrent: Float = 1f,
    val lyricAlphaInactive: Float = 0.30f,
    val lyricKaraokeEnabled: Boolean = true,
    val lyricsLanguages: List<Pair<String, String>> = emptyList(),
    val selectedLyricsLanguage: String = "",
    // 是否存在真正可切换的多语言（中+英 / 原文+译文）：控制"中/EN"按钮显示
    val lyricsCanCycle: Boolean = false,
    val translatedLyrics: List<com.bilimusic.data.api.LyricLine> = emptyList(),
    val showCombinedLyrics: Boolean = true,
    val lyricsMode: Int = 0, // 0=中文, 1=EN, 2=中EN组合
    val sleepTimerRemaining: Long = 0L,
    val isTimerActive: Boolean = false,
    val playbackSpeed: Float = 1f,
    val pitch: Float = 1f,
    val audioQuality: String = "lossless",
    val showMenuSubtitle: Boolean = true,
    val lyricScaleCurrent: Float = 1.15f,
    val lyricScaleInactive: Float = 1.05f,
    val lyricScaleNear: Float = 1.0f,
    val lyricMaxWidth: Float = 0.9f,
    val lyricLineSpacing: Float = 24f,
    val pitchFollowsSpeed: Boolean = false,
    val appVolume: Float = 1f,
    // Comments
    val comments: List<CommentItem> = emptyList(),
    val commentTotalCount: Int = 0,
    val commentsLoading: Boolean = false,
    val commentsLoadingMore: Boolean = false,
    val commentsError: String? = null,
    val commentBiliCursor: String = "",
    val commentBiliEnd: Boolean = false,
    val commentNeteaseOffset: Int = 0,
    val showCommentPost: Boolean = false,
    val commentPostText: String = "",
    val commentPosting: Boolean = false,
    val commentPostError: String? = null,
    val resolvedBiliAid: Long = 0L,
    // 多P视频的分P列表（仅B站歌曲且视频分P数>1时UI展示选择入口）
    val videoPages: List<com.bilimusic.data.api.VideoPage> = emptyList(),
    val videoPagesLoading: Boolean = false
)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    @ApplicationContext private val context: android.content.Context,
    private val musicPlayer: MusicPlayer,
    private val preferences: AppPreferences,
    private val repository: com.bilimusic.data.repository.MusicRepository,
    private val playbackResolver: PlaybackSourceResolver,
    private val richLyricsRepository: RichLyricsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    /** 均衡器等 UI 需要访问播放器实例 */
    fun musicPlayerInstance(): MusicPlayer = musicPlayer

    /** 歌曲详情：查某首歌所在的歌单 */
    suspend fun getPlaylistsForSong(songId: String): List<com.bilimusic.data.model.Playlist> =
        repository.getPlaylistsForSong(songId)

    private var lyricsLoadJob: kotlinx.coroutines.Job? = null
    private var sleepTimerJob: kotlinx.coroutines.Job? = null
    private var videoPagesJob: kotlinx.coroutines.Job? = null

    // 存储所有语言的歌词 Map<lanCode, List<LyricLine>>
    private val allLyricsMap = mutableMapOf<String, List<com.bilimusic.data.api.LyricLine>>()

    init {
        // 歌曲切换时加载歌词（取消上一次加载避免竞态）
        viewModelScope.launch {
            musicPlayer.currentSong.collect { song ->
                lyricsLoadJob?.cancel()
                allLyricsMap.clear()
                _uiState.update { it.copy(
                    currentSong = song,
                    lyrics = emptyList(),
                    currentLyricIndex = -1,
                    lyricsLanguages = emptyList(),
                    selectedLyricsLanguage = "",
                    lyricsCanCycle = false
                ) }
                // 多P视频：拉取分P列表供"选择分P"使用（单P视频拉到1项，UI不显示入口）
                videoPagesJob?.cancel()
                if (song != null && song.bvid != null && !song.isLocal && song.source != "LOCAL") {
                    val bvid = song.bvid!!
                    _uiState.update { it.copy(videoPages = emptyList(), videoPagesLoading = true) }
                    videoPagesJob = viewModelScope.launch {
                        val pages = withContext(Dispatchers.IO) { BilibiliApiClient.getVideoPages(bvid) }
                        if (_uiState.value.currentSong?.bvid == bvid) {
                            _uiState.update { it.copy(videoPages = pages, videoPagesLoading = false) }
                        }
                    }
                } else {
                    _uiState.update { it.copy(videoPages = emptyList(), videoPagesLoading = false) }
                }
                if (song != null && song.neteaseId > 0) {
                    android.util.Log.d("PlayerVM", "Loading NetEase lyrics for id=${song.neteaseId}, title=${song.title}")
                    lyricsLoadJob = loadNeteaseLyrics(song.neteaseId)
                } else if (song != null && song.bvid != null) {
                    android.util.Log.d("PlayerVM", "Loading Bilibili subtitles for bvid=${song.bvid}, title=${song.title}, neteaseId=${song.neteaseId}")
                    if (song.neteaseId > 0) {
                        android.util.Log.d("PlayerVM", "Song has neteaseId=${song.neteaseId}, trying NetEase lyrics first")
                        lyricsLoadJob = loadNeteaseLyrics(song.neteaseId)
                    } else {
                        // 分P歌曲用 song.id 查本地歌词（各分P歌词独立），并按所在分P取cid
                        lyricsLoadJob = loadLyrics(song.bvid, 0L, song.title, song.id, song.page)
                    }
                } else if (song != null && !song.isLocal && song.source != "LOCAL") {
                    // QQ / 酷狗 / 汽水等音源：走 SourceRegistry 原生歌词 + 跨源逐字补齐
                    lyricsLoadJob = loadRemoteLyrics(song)
                }
            }
        }
        // 播放进度：仅用于跟踪当前歌词行。歌词行真正切换时才更新 uiState
        // （行切换频率低，每秒最多一两次），避免 4Hz 全量重组播放器 UI。
        // 无歌词时不更新任何状态（用户反馈"无歌词也卡"的根因之一）。
        viewModelScope.launch {
            musicPlayer.currentPosition.collect { pos ->
                val lyrics = _uiState.value.lyrics
                if (lyrics.isNotEmpty()) {
                    // 歌词时间偏移：判定当前句时叠加偏移（正=歌词提前，负=歌词延迟）
                    val offset = _uiState.value.lyricOffsetMs
                    val effectivePos = (pos + offset).coerceAtLeast(0L)
                    val idx = lyrics.indexOfLast { it.timeMs <= effectivePos }
                    if (idx != _uiState.value.currentLyricIndex) {
                        _uiState.update { it.copy(currentLyricIndex = idx) }
                        if (com.bilimusic.service.FloatLyricService.isRunning) {
                            val from = (idx - 5).coerceAtLeast(0)
                            val to = (idx + 6).coerceAtMost(lyrics.size)
                            val window = lyrics.subList(from, to)
                            com.bilimusic.service.FloatLyricService.update(
                                _uiState.value.currentSong?.title ?: "",
                                window.map { it.text },
                                idx - from
                            )
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            musicPlayer.isPlaying.collect { playing ->
                _uiState.update { it.copy(isPlaying = playing) }
            }
        }
        viewModelScope.launch {
            musicPlayer.duration.collect { dur ->
                _uiState.update { it.copy(duration = dur) }
            }
        }
        viewModelScope.launch {
            musicPlayer.playMode.collect { mode ->
                _uiState.update { it.copy(playMode = mode) }
            }
        }
        viewModelScope.launch {
            musicPlayer.playlist.collect { list ->
                _uiState.update { it.copy(playlist = list) }
            }
        }
        viewModelScope.launch {
            preferences.blurDegree.collect { degree ->
                _uiState.update { it.copy(blurDegree = degree) }
            }
        }
        viewModelScope.launch {
            preferences.progressBarStyle.collect { style ->
                _uiState.update { it.copy(progressBarStyle = style) }
            }
        }
        viewModelScope.launch {
            musicPlayer.error.collect { err ->
                _uiState.update { it.copy(playerError = err) }
                if (err != null) {
                    kotlinx.coroutines.delay(5000)
                    musicPlayer.clearError()
                }
            }
        }
        viewModelScope.launch {
            preferences.playerBgPureColor.collect { pure ->
                _uiState.update { it.copy(playerBgPureColor = pure) }
            }
        }
        viewModelScope.launch {
            preferences.lyricBlurAmount.collect { amount ->
                _uiState.update { it.copy(lyricBlurAmount = amount) }
            }
        }
        viewModelScope.launch {
            preferences.lyricBlurCurrent.collect { v ->
                _uiState.update { it.copy(lyricBlurCurrent = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricBlurNear.collect { v ->
                _uiState.update { it.copy(lyricBlurNear = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricBlurMid.collect { v ->
                _uiState.update { it.copy(lyricBlurMid = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricBlurFar.collect { v ->
                _uiState.update { it.copy(lyricBlurFar = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricTextAlign.collect { align ->
                _uiState.update { it.copy(lyricTextAlign = align) }
            }
        }
        viewModelScope.launch {
            preferences.lyricFontSize.collect { size ->
                _uiState.update { it.copy(lyricFontSize = size) }
            }
        }
        viewModelScope.launch {
            preferences.lyricOffsetX.collect { v ->
                _uiState.update { it.copy(lyricOffsetX = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricOffsetY.collect { v ->
                _uiState.update { it.copy(lyricOffsetY = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricOffsetMs.collect { v ->
                _uiState.update { it.copy(lyricOffsetMs = v) }
            }
        }
        viewModelScope.launch {
            preferences.jizuraMood.collect { v ->
                _uiState.update { it.copy(jizuraMood = v) }
            }
        }
        viewModelScope.launch {
            preferences.jizuraStyle.collect { v ->
                _uiState.update { it.copy(jizuraStyle = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricAlphaCurrent.collect { v ->
                _uiState.update { it.copy(lyricAlphaCurrent = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricAlphaInactive.collect { v ->
                _uiState.update { it.copy(lyricAlphaInactive = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricKaraokeEnabled.collect { v ->
                _uiState.update { it.copy(lyricKaraokeEnabled = v) }
            }
        }
        // Speed & pitch
        viewModelScope.launch {
            musicPlayer.playbackSpeed.collect { speed ->
                _uiState.update { it.copy(playbackSpeed = speed) }
            }
        }
        viewModelScope.launch {
            musicPlayer.pitch.collect { p ->
                _uiState.update { it.copy(pitch = p) }
            }
        }
        // Audio quality
        viewModelScope.launch {
            preferences.audioQuality.collect { quality ->
                _uiState.update { it.copy(audioQuality = quality) }
            }
        }
        // Sleep timer monitoring (移植自SettingsViewModel)
        viewModelScope.launch {
            combine(
                preferences.sleepTimerMillis,
                preferences.sleepTimerStart
            ) { millis, start -> Pair(millis, start) }.collect { (millis, start) ->
                sleepTimerJob?.cancel()
                if (millis > 0 && start > 0) {
                    sleepTimerJob = viewModelScope.launch {
                        while (isActive) {
                            val elapsed = System.currentTimeMillis() - start
                            val remaining = (millis - elapsed).coerceAtLeast(0)
                            _uiState.update { it.copy(sleepTimerRemaining = remaining, isTimerActive = remaining > 0) }
                            if (remaining <= 0) {
                                musicPlayer.stop()
                                preferences.clearSleepTimer()
                                _uiState.update { it.copy(isTimerActive = false, sleepTimerRemaining = 0) }
                                break
                            }
                            delay(1000)
                        }
                    }
                } else {
                    _uiState.update { it.copy(isTimerActive = false, sleepTimerRemaining = 0) }
                }
            }
        }
        viewModelScope.launch {
            preferences.showMenuSubtitle.collect { v ->
                _uiState.update { it.copy(showMenuSubtitle = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricScaleCurrent.collect { v ->
                _uiState.update { it.copy(lyricScaleCurrent = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricScaleInactive.collect { v ->
                _uiState.update { it.copy(lyricScaleInactive = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricScaleNear.collect { v ->
                _uiState.update { it.copy(lyricScaleNear = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricMaxWidth.collect { v ->
                _uiState.update { it.copy(lyricMaxWidth = v) }
            }
        }
        viewModelScope.launch {
            preferences.lyricLineSpacing.collect { v ->
                _uiState.update { it.copy(lyricLineSpacing = v) }
            }
        }
        // Pitch follows speed
        viewModelScope.launch {
            preferences.pitchFollowsSpeed.collect { v ->
                _uiState.update { it.copy(pitchFollowsSpeed = v) }
                musicPlayer.setPitchFollowsSpeed(v)
            }
        }
        // App volume
        viewModelScope.launch {
            musicPlayer.volume.collect { v ->
                _uiState.update { it.copy(appVolume = v) }
            }
        }
        // Restore saved volume
        viewModelScope.launch {
            val saved = preferences.appVolume.first()
            if (saved != 1f) musicPlayer.setVolume(saved)
        }
    }

    fun togglePlayPause() = musicPlayer.togglePlayPause()
    fun playNext() = musicPlayer.playNext()
    fun playPrevious() = musicPlayer.playPrevious()

    fun seekTo(position: Long) = musicPlayer.seekTo(position)

    fun cyclePlayMode() {
        val next = when (musicPlayer.playMode.value) {
            PlayMode.LOOP -> PlayMode.SHUFFLE
            PlayMode.SHUFFLE -> PlayMode.SINGLE
            PlayMode.SINGLE -> PlayMode.LOOP
        }
        musicPlayer.setPlayMode(next)
    }

    fun minimize() {
        _uiState.update { it.copy(isMinimized = true) }
    }

    fun restore() {
        _uiState.update { it.copy(isMinimized = false) }
    }

    fun toggleMinimize() {
        _uiState.update { it.copy(isMinimized = !it.isMinimized) }
    }

    fun playSongAt(index: Int) {
        val list = _uiState.value.playlist
        if (index in list.indices) {
            viewModelScope.launch { resolveAndPlay(list[index], list) }
        }
    }

    /**
     * 切歌前经 [PlaybackSourceResolver] 取流：拿到含防盗链请求头的 [PlayableSource] 后再交给播放器。
     *
     * - 注册表取流成功：直链 + 显式头播放，`isFallbackSource=false`；
     * - 原音源不可用（VIP/无版权/未实现）且兜底命中：B 站同曲播放，`isFallbackSource=true`，
     *   并 `Log.i` 记录原音源与兜底音源；
     * - B 站 / 网易云 / 本地：解析器短路返回 null，回退既有播放链路，行为不变；
     * - 解析过程异常：记日志后回退旧链路，不影响播放器。
     */
    private suspend fun resolveAndPlay(song: Music, list: List<Music>?, autoPlay: Boolean = true) {
        try {
            val resolved = playbackResolver.resolve(song)
            if (resolved != null) {
                _uiState.update { it.copy(isFallbackSource = resolved.fromFallback) }
                if (resolved.fromFallback) {
                    Log.i(
                        "PlayerVM",
                        "兜底命中: 原音源=${song.source} title=${song.title} artist=${song.artist} -> Bilibili 兜底音源"
                    )
                } else {
                    Log.i(
                        "PlayerVM",
                        "直链取流: 音源=${song.source} title=${song.title} quality=${resolved.quality}"
                    )
                }
                musicPlayer.playSong(resolved, song, list, autoPlay)
            } else {
                _uiState.update { it.copy(isFallbackSource = false) }
                val target = list ?: listOf(song)
                musicPlayer.playSongList(target, target.indexOf(song).coerceAtLeast(0))
            }
        } catch (e: Exception) {
            Log.w("PlayerVM", "resolver 取流失败，回退旧链路: ${e.message}")
            _uiState.update { it.copy(isFallbackSource = false) }
            musicPlayer.playSong(song, list)
        }
    }

    fun playFromHost(songs: List<Music>, startIndex: Int = 0) {
        if (songs.isEmpty()) return
        val idx = startIndex.coerceIn(0, songs.lastIndex)
        viewModelScope.launch {
            val target = songs[idx]
            val prepared = try {
                preparePlayback(target)
            } catch (e: Exception) {
                Log.w("PlayerVM", "preparePlayback failed: ${e.message}")
                null
            }
            if (prepared == null) {
                _uiState.update { it.copy(isFallbackSource = false) }
                musicPlayer.playSongList(songs, idx)
                return@launch
            }
            _uiState.update { it.copy(isFallbackSource = prepared.fromFallback) }
            val queue = songs.toMutableList().also { it[idx] = prepared.song }
            val source = prepared.source
            if (source != null) {
                musicPlayer.playSong(source, prepared.song, queue, autoPlay = true)
            } else {
                musicPlayer.playSong(prepared.song, queue)
            }
        }
    }

    private data class PreparedPlayback(
        val song: Music,
        val source: PlayableSource? = null,
        val fromFallback: Boolean = false
    )

    /**
     * 将未预解析直链的歌曲（榜单/收藏等）补全为可播放形态：
     * - B 站：bvid → cid → 纯音频直链；
     * - 网易云：neteaseId → 歌曲 URL，VIP/取流失败时用 B 站同曲兜底；
     * - QQ/酷狗/汽水/本地：交给 [PlaybackSourceResolver]（含注册表取流与 B 站兜底）。
     */
    private suspend fun preparePlayback(song: Music): PreparedPlayback? {
        if (song.isLocal || song.musicSource == MusicSource.LOCAL) {
            val resolved = playbackResolver.resolve(song) ?: return null
            return PreparedPlayback(song, resolved, resolved.fromFallback)
        }
        when (song.musicSource) {
            MusicSource.BILIBILI -> {
                if (!song.url.isNullOrBlank()) return PreparedPlayback(song)
                val bvid = song.bvid ?: return null
                val cid = BilibiliApiClient.getCidForPage(bvid, song.page)
                if (cid <= 0L) return null
                val url = BilibiliApiClient.getAudioUrl(bvid, cid) ?: return null
                return PreparedPlayback(song.copy(url = url))
            }
            MusicSource.NETEASE -> {
                if (!song.url.isNullOrBlank()) return PreparedPlayback(song)
                if (song.neteaseId > 0L) {
                    val resp = withContext(Dispatchers.IO) {
                        com.bilimusic.data.api.netease.NeteaseApiClient.getSongUrl(song.neteaseId)
                    }
                    val url = com.bilimusic.data.api.netease.NeteaseSongParser.parseSongUrlRaw(resp)
                    if (!url.isNullOrBlank() && url != "__VIP_ONLY__") {
                        return PreparedPlayback(song.copy(url = url))
                    }
                }
                return fallbackToBilibiliForHost(song)
            }
            else -> {
                val resolved = playbackResolver.resolve(song)
                if (resolved != null) return PreparedPlayback(song, resolved, resolved.fromFallback)
                if (!song.url.isNullOrBlank()) return PreparedPlayback(song)
                return null
            }
        }
    }

    private suspend fun fallbackToBilibiliForHost(song: Music): PreparedPlayback? {
        return try {
            val keyword = "${song.title} ${song.artist}".trim()
            if (keyword.isBlank()) return null
            val best = BilibiliApiClient.pickClosestVideo(keyword, song.duration / 1000L) ?: return null
            val detail = BilibiliApiClient.getVideoDetail(best.bvid) ?: return null
            val cid = if (detail.cid > 0L) detail.cid else BilibiliApiClient.getCidForPage(best.bvid, 1)
            if (cid <= 0L) return null
            val streamUrl = BilibiliApiClient.getAudioUrl(best.bvid, cid) ?: return null
            Log.i("PlayerVM", "B站兜底命中: ${song.title} -> ${best.bvid}")
            PreparedPlayback(song.copy(url = streamUrl, bvid = best.bvid), fromFallback = true)
        } catch (e: Exception) {
            Log.w("PlayerVM", "B站兜底失败: ${e.message}")
            null
        }
    }

    fun removeFromPlaylist(index: Int) {
        musicPlayer.removeFromPlaylist(index)
    }

    fun addCurrentSongToPlaylist(song: Music, playlistId: String) {
        viewModelScope.launch {
            try {
                val musicToAdd = song.copy(url = song.url ?: song.localPath)
                repository.addSongToPlaylist(playlistId, musicToAdd)
                musicPlayer.clearError()
            } catch (e: Exception) {
                android.util.Log.e("PlayerVM", "add to playlist failed", e)
            }
        }
    }

    fun downloadCurrentSong() {
        val song = musicPlayer.currentSong.value ?: return
        viewModelScope.launch {
            try {
                var audioUrl = song.url
                if (song.bvid != null && song.bvid.isNotBlank()) {
                    // 多P视频按所在分P取cid，下载的是当前正在听的分P
                    val cid = if (song.page > 1) BilibiliApiClient.getCidForPage(song.bvid, song.page)
                              else BilibiliApiClient.getVideoDetail(song.bvid)?.cid ?: 0L
                    if (cid > 0) {
                        val dashUrl = BilibiliApiClient.getDownloadAudioUrl(song.bvid, cid)
                        if (dashUrl != null) audioUrl = dashUrl
                    }
                }
                val task = DownloadTask(
                    id = song.id, musicId = song.id,
                    title = song.title, artist = song.artist,
                    coverUrl = song.coverUrl,
                    url = audioUrl ?: song.localPath ?: ""
                )
                repository.addDownloadTask(task)
                repository.updateDownloadTaskStatus(task.id, DownloadStatus.PENDING)
            } catch (_: Exception) {}
        }
    }

    /**
     * 播放多P视频的指定分P：以该分P为独立曲目（id 为 "BV..._pN"）替换当前列表项并播放，
     * 音频/歌词/缓存/下载链路均按 song.page 解析对应分P。
     */
    fun playVideoPage(page: com.bilimusic.data.api.VideoPage) {
        val song = musicPlayer.currentSong.value ?: return
        val bvid = song.bvid ?: return
        if (page.page <= 0 || page.cid <= 0) return
        val newId = if (page.page == 1) bvid else "${bvid}_p${page.page}"
        if (newId == song.id) return
        viewModelScope.launch {
            try {
                val url = withContext(Dispatchers.IO) { BilibiliApiClient.getAudioUrl(bvid, page.cid) }
                val updated = song.copy(
                    id = newId,
                    title = page.part.ifBlank { "P${page.page}" },
                    page = page.page,
                    duration = page.duration * 1000L,
                    url = url
                )
                val list = _uiState.value.playlist.toMutableList()
                val idx = list.indexOfFirst { it.id == song.id }
                if (idx >= 0) {
                    list[idx] = updated
                    musicPlayer.playSongList(list, idx)
                } else {
                    musicPlayer.playSong(updated, listOf(updated))
                }
            } catch (e: Exception) {
                android.util.Log.e("PlayerVM", "playVideoPage failed", e)
            }
        }
    }

    fun getCurrentSongShareText(): String {
        val song = musicPlayer.currentSong.value ?: return ""
        return if (song.source == "NETEASE")
            "【${song.title}】- ${song.artist}\nhttps://music.163.com/song?id=${song.neteaseId ?: ""}"
        else
            "【${song.title}】- ${song.artist}\nhttps://www.bilibili.com/video/${song.bvid ?: ""}${if (song.page > 1) "?p=${song.page}" else ""}"
    }

    fun clearError() {
        musicPlayer.clearError()
    }

    // ===== Sleep timer =====
    fun setSleepTimer(millis: Long) {
        viewModelScope.launch { preferences.setSleepTimer(millis) }
    }
    fun setLyricOffsetMs(offsetMs: Int) {
        viewModelScope.launch { preferences.setLyricOffsetMs(offsetMs.coerceIn(-10000, 10000)) }
    }
    /** jizura 情绪:切换即落库,WebView 侧 setJizura 即时重排 */
    fun setJizuraMood(mood: String) {
        viewModelScope.launch { preferences.setJizuraMood(mood) }
    }
    /** jizura 风格:切换即落库,WebView 侧 setJizura 即时重排 */
    fun setJizuraStyle(style: String) {
        viewModelScope.launch { preferences.setJizuraStyle(style) }
    }
    fun setLyricKaraokeEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setLyricKaraokeEnabled(enabled) }
    }
    fun clearSleepTimer() {
        viewModelScope.launch { preferences.clearSleepTimer() }
    }

    // ===== Speed & pitch =====
    fun setPlaybackSpeed(speed: Float) = musicPlayer.setPlaybackSpeed(speed)
    fun setPitch(pitch: Float) = musicPlayer.setPitch(pitch)
    fun setPitchFollowsSpeed(enabled: Boolean) {
        viewModelScope.launch { preferences.setPitchFollowsSpeed(enabled) }
    }

    // ===== App volume =====
    fun setAppVolume(vol: Float) {
        musicPlayer.setVolume(vol)
        viewModelScope.launch { preferences.setAppVolume(vol) }
    }

    // ===== Audio quality =====
    fun setAudioQuality(quality: String) {
        viewModelScope.launch { preferences.setAudioQuality(quality) }
    }

    // ===== Lyric editing (in-memory only) =====
    fun updateLyrics(newLyrics: List<com.bilimusic.data.api.LyricLine>) {
        _uiState.update { it.copy(lyrics = newLyrics) }
    }

    /** 更换歌词：从网易云加载指定歌曲的歌词，替换当前显示的歌词 */
    fun replaceLyricsWithNetease(neteaseId: Long) {
        lyricsLoadJob?.cancel()
        lyricsLoadJob = loadNeteaseLyrics(neteaseId)
    }

    fun importLyricsFromFile(content: String) {
        val lines = parseNeteaseLyricLines(content)
        if (lines.isNotEmpty()) {
            _uiState.update { it.copy(lyrics = lines, currentLyricIndex = -1) }
        }
    }

    fun switchAudioSource(
        url: String? = null,
        bvid: String? = null,
        neteaseId: Long = 0L,
        source: String = "BILIBILI",
        isLocal: Boolean = false,
        localPath: String? = null
    ) {
        val current = musicPlayer.currentSong.value ?: return
        val updated = current.copy(
            url = url ?: current.url,
            bvid = bvid ?: current.bvid,
            neteaseId = if (neteaseId > 0) neteaseId else current.neteaseId,
            source = source,
            isLocal = isLocal,
            localPath = localPath ?: current.localPath
        )
        val list = _uiState.value.playlist.toMutableList()
        val idx = list.indexOfFirst { it.id == current.id }
        if (idx >= 0) {
            list[idx] = updated
            // preferLocal=false：用户主动更换音源，尊重用户选择，不强制本地
            musicPlayer.playSongList(list, idx, preferLocal = false)
        } else {
            musicPlayer.playSong(updated, listOf(updated), preferLocal = false)
        }
    }

    fun toggleLyrics() {
        _uiState.update { it.copy(showLyrics = !it.showLyrics) }
    }

    /**
     * 循环歌词模式: 中文 → English → 中EN组合 → 中文 ...
     *
     * 修复：只切换到与当前显示【真正不同】的模式。
     * 此前单语言歌曲（如只有中文）切到"EN"会回退到同一份中文歌词，
     * 造成按钮显示"EN"但内容不变（用户反馈"按了没反应"）。
     */
    fun cycleLyricsMode() {
        val state = _uiState.value
        val languages = state.lyricsLanguages
        if (languages.isEmpty()) return

        val zhLang = languages.firstOrNull { it.first.contains("zh", ignoreCase = true) }
        val enLang = languages.firstOrNull { it.first.contains("en", ignoreCase = true) && it.first != zhLang?.first }
        val neteaseOrig = allLyricsMap["netease"].orEmpty()
        val neteaseTrans = allLyricsMap["netease_en"].orEmpty()
        var zhLyrics = zhLang?.let { allLyricsMap[it.first] } ?: emptyList()
        var enLyrics = enLang?.let { allLyricsMap[it.first] } ?: emptyList()
        // 网易云场景："netease_en" 槽位是【译文】而非【英文】——
        // 中文歌的译文是英文，外文歌的译文是中文。用 CJK 字符判断 原文/译文 哪个是中文，
        // 保证"中"=中文、"EN"=外语原文，不再出现"EN 显示中文、中 显示外语"的错位。
        if (neteaseOrig.isNotEmpty() && neteaseTrans.isNotEmpty() && zhLyrics.isEmpty() && enLyrics.isNotEmpty()) {
            val origCjk = neteaseOrig.sumOf { it.text.count(::isCjkChar) }
            val transCjk = neteaseTrans.sumOf { it.text.count(::isCjkChar) }
            if (transCjk > origCjk) {
                zhLyrics = neteaseTrans
                enLyrics = neteaseOrig
            } else {
                zhLyrics = neteaseOrig
                enLyrics = neteaseTrans
            }
        }

        // 各模式的真实显示内容（主歌词, 翻译歌词, 是否组合）
        fun targetOf(mode: Int): Triple<List<com.bilimusic.data.api.LyricLine>, List<com.bilimusic.data.api.LyricLine>, Boolean> = when (mode) {
            0 -> {
                val primary = zhLyrics.ifEmpty { neteaseOrig }.ifEmpty { enLyrics.ifEmpty { neteaseTrans } }
                Triple(primary, emptyList(), false)
            }
            1 -> {
                val primary = enLyrics.ifEmpty { neteaseTrans }.ifEmpty { zhLyrics.ifEmpty { neteaseOrig } }
                Triple(primary, emptyList(), false)
            }
            else -> {
                val primary = zhLyrics.ifEmpty { neteaseOrig }.ifEmpty { enLyrics.ifEmpty { neteaseTrans } }
                val secondary = when {
                    zhLyrics.isNotEmpty() && enLyrics.isNotEmpty() -> enLyrics
                    neteaseTrans.isNotEmpty() -> neteaseTrans
                    else -> emptyList()
                }
                Triple(primary, secondary, secondary.isNotEmpty())
            }
        }

        // 跳过与当前显示相同的模式（例如只有中文时，"EN"实际仍显示中文）
        var next = state.lyricsMode
        repeat(3) {
            next = (next + 1) % 3
            val (lyrics, translated, combined) = targetOf(next)
            if (lyrics == state.lyrics && translated == state.translatedLyrics && combined == state.showCombinedLyrics) {
                return@repeat
            }
            val targetLang = when (next) {
                1 -> enLang?.first ?: (if (neteaseTrans.isNotEmpty()) "netease_en" else languages.first().first)
                else -> zhLang?.first ?: languages.first().first
            }
            _uiState.update { it.copy(
                lyricsMode = next,
                selectedLyricsLanguage = targetLang,
                lyrics = lyrics,
                translatedLyrics = translated,
                showCombinedLyrics = combined,
                currentLyricIndex = if (lyrics.isNotEmpty()) {
                    lyrics.indexOfLast { l -> l.timeMs <= musicPlayer.currentPosition.value }
                } else -1
            ) }
            return
        }
    }

    /**
     * 本地歌词优先：查找已缓存/已下载的 .lrc 文件（song_cache / lyrics 目录），
     * 命中则解析并更新歌词状态（离线可用），返回 true。
     * 查找顺序：song_cache/<title>_<id8>.lrc → lyrics/<title>_<id8>.lrc → lyrics/<title>.lrc（旧版兼容）
     */
    private suspend fun tryLoadLocalLyrics(songId: String, title: String): Boolean {
        return try {
            val safeName = title.replace(Regex("[/\\\\:*?\"<>|]"), "_").take(100)
            val cacheDir = java.io.File(context.filesDir, "song_cache")
            val lyricsDir = java.io.File(context.filesDir, "lyrics")
            val candidates = listOf(
                java.io.File(cacheDir, "${safeName}_${songId.take(8)}.lrc"),
                java.io.File(lyricsDir, "${safeName}_${songId.take(8)}.lrc"),
                java.io.File(lyricsDir, "$safeName.lrc")
            )
            val file = withContext(Dispatchers.IO) {
                candidates.firstOrNull { it.exists() && it.length() > 0 }
            } ?: return false
            val lines = withContext(Dispatchers.IO) { LyricTextParser.parseAuto(file.readText()) }
            if (lines.isEmpty()) return false
            allLyricsMap.clear()
            allLyricsMap["netease"] = lines
            _uiState.update { it.copy(
                lyrics = lines,
                lyricsLanguages = listOf("netease" to "歌词（本地）"),
                selectedLyricsLanguage = "netease",
                translatedLyrics = emptyList(),
                lyricsMode = 0,
                showCombinedLyrics = false,
                lyricsCanCycle = false
            ) }
            android.util.Log.d("PlayerVM", "Loaded local lyrics: ${file.name} (${lines.size} lines)")
            // 缓存/下载的 .lrc 通常只有行级时间：先立刻显示本地歌词，再在后台尝试跨源补齐逐字版本
            if (!LyricTextParser.hasWordTiming(lines)) {
                val current = _uiState.value.currentSong
                if (current != null && !current.isLocal) {
                    val matched = current.id == songId || current.bvid == songId ||
                        (current.neteaseId > 0L && current.neteaseId.toString() == songId) ||
                        current.title == title
                    if (matched) {
                        val enriched = richLyricsRepository.enrich(current, lines)
                        if (enriched != null && enriched.hasWordTiming && _uiState.value.currentSong?.id == current.id) {
                            applyRemoteLyrics(enriched)
                            android.util.Log.d("PlayerVM", "Local lyrics enriched by ${enriched.provider}: ${enriched.lines.size} lines, wordTimed=true")
                        }
                    }
                }
            }
            true
        } catch (_: Exception) { false }
    }

    private fun loadLyrics(bvid: String, page: Long, title: String, songId: String = bvid, part: Int = 1): kotlinx.coroutines.Job {
        return viewModelScope.launch {
            try {
                // 本地歌词优先：已缓存/已下载的 .lrc 直接离线加载，不联网
                // （用 songId 而非 bvid 查找，保证多P视频各分P歌词互相独立）
                if (tryLoadLocalLyrics(songId, title)) return@launch
                // 确保API客户端有cookie（从DataStore同步）
                if (com.bilimusic.data.api.BilibiliApiClient.userCookie.isBlank()) {
                    val savedCookie = preferences.bilibiliCookie.first()
                    if (savedCookie.isNotBlank()) {
                        com.bilimusic.data.api.BilibiliApiClient.userCookie = savedCookie
                    }
                }
                // 获取视频详情 - 使用与音频播放相同的cid
                val detail = com.bilimusic.data.api.BilibiliApiClient.getVideoDetail(bvid)
                if (detail == null) return@launch
                // 多P视频按所在分P取cid，字幕与实际播放的分P一致
                val cid = if (part > 1) com.bilimusic.data.api.BilibiliApiClient.getCidForPage(bvid, part) else detail.cid

                android.util.Log.d("PlayerVM", "Fetching subtitles: bvid=$bvid cid=$cid title=$title")

                // 获取所有可用字幕
                val subtitles = com.bilimusic.data.api.BilibiliApiClient.getVideoSubtitles(bvid, cid, detail.aid)
                if (subtitles.isEmpty()) return@launch

                // 按优先级排序：中文字幕优先，英文其次，其它排最后
                val sorted = subtitles.sortedByDescending {
                    when {
                        it.lan.contains("zh", ignoreCase = true) || it.lan.contains("ai-zh", ignoreCase = true) -> 2
                        it.lan.contains("en", ignoreCase = true) || it.lanDoc.contains("en", ignoreCase = true) -> 1
                        else -> 0
                    }
                }

                // 加载所有语言的字幕
                val loadedMap = mutableMapOf<String, List<com.bilimusic.data.api.LyricLine>>()
                val languages = mutableListOf<Pair<String, String>>()

                for (sub in sorted) {
                    if (sub.subtitleUrl.isBlank()) continue
                    val lines = try {
                        com.bilimusic.data.api.BilibiliApiClient.fetchSubtitleContent(sub.subtitleUrl)
                    } catch (e: Exception) {
                        android.util.Log.e("PlayerVM", "Failed to load ${sub.lanDoc}", e)
                        emptyList()
                    }
                    if (lines.isNotEmpty()) {
                        loadedMap[sub.lan] = lines
                        languages.add(sub.lan to sub.lanDoc.ifBlank { sub.lan })
                        android.util.Log.d("PlayerVM", "Loaded ${lines.size} lines for ${sub.lanDoc}(${sub.lan})")
                    }
                }

                if (loadedMap.isEmpty()) return@launch

                allLyricsMap.clear()
                allLyricsMap.putAll(loadedMap)

                // 默认语言：优先中文；中文字幕未成功加载时退回第一个成功加载的语言
                // （此前直接用 sorted.first().lan，若该字幕加载失败会误显示"暂无歌词"）
                val defaultLang = sorted.firstOrNull {
                    it.lan in loadedMap && (it.lan.contains("zh", ignoreCase = true) || it.lanDoc.contains("zh", ignoreCase = true))
                }?.lan ?: sorted.firstOrNull { it.lan in loadedMap }?.lan ?: return@launch
                val defaultLines = loadedMap[defaultLang] ?: emptyList()

                // 确认这不是上一次未取消请求的结果
                // 自动设置翻译歌词（优先英文）
                val translationLang = languages.firstOrNull { it.first.contains("en", ignoreCase = true) && it.first != defaultLang }
                    ?: languages.firstOrNull { it.first != defaultLang }
                val translationLines = translationLang?.let { loadedMap[it.first] } ?: emptyList()
                android.util.Log.d("PlayerVM", "Translation: ${translationLang?.second ?: "none"} (${translationLines.size} lines)")

                if (_uiState.value.currentSong?.bvid == bvid) {
                    // 是否真正存在可切换的多语言（中+英），控制"中/EN"按钮显示
                    val canCycle = languages.any { it.first.contains("zh", ignoreCase = true) || it.second.contains("zh", ignoreCase = true) || it.second.contains("中文", ignoreCase = true) } &&
                        languages.any { it.first.contains("en", ignoreCase = true) || it.second.contains("en", ignoreCase = true) || it.second.contains("英文", ignoreCase = true) }
                    _uiState.update { it.copy(
                        lyrics = defaultLines,
                        lyricsLanguages = languages,
                        selectedLyricsLanguage = defaultLang,
                        translatedLyrics = translationLines.takeIf { it.isNotEmpty() } ?: emptyList(),
                        lyricsCanCycle = canCycle
                    ) }
                    android.util.Log.d("PlayerVM", "Loaded Bilibili subtitles: lines=${defaultLines.size}, wordTimed=${LyricTextParser.hasWordTiming(defaultLines)}")
                    // B 站字幕只有行级时间：异步找一份带逐字时间的版本（QQ QRC → 网易云 YRC → AMLL），拿到就替换
                    if (!LyricTextParser.hasWordTiming(defaultLines)) {
                        val song = _uiState.value.currentSong
                        if (song != null) {
                            val enriched = richLyricsRepository.enrich(song, defaultLines)
                            if (enriched != null && enriched.hasWordTiming && _uiState.value.currentSong?.bvid == bvid) {
                                loadedMap[defaultLang] = enriched.lines
                                allLyricsMap[defaultLang] = enriched.lines
                                android.util.Log.d("PlayerVM", "Bilibili lyrics enriched by ${enriched.provider}: lines=${enriched.lines.size}, wordTimed=true")
                                if (_uiState.value.selectedLyricsLanguage == defaultLang) {
                                    _uiState.update { it.copy(lyrics = enriched.lines) }
                                }
                            }
                        }
                    }
                } else {
                    android.util.Log.d("PlayerVM", "Lyrics arrived for wrong song, discarding")
                }
            } catch (e: Exception) {
                android.util.Log.e("PlayerVM", "loadLyrics failed", e)
            }
        }
    }

    private fun loadNeteaseLyrics(neteaseId: Long): kotlinx.coroutines.Job {
        return viewModelScope.launch {
            try {
                // 本地歌词优先：已缓存/已下载的 .lrc 直接离线加载，不联网
                if (tryLoadLocalLyrics("netease_$neteaseId", _uiState.value.currentSong?.title ?: "")) return@launch
                val resp = withContext(Dispatchers.IO) {
                    com.bilimusic.data.api.netease.NeteaseApiClient.getLyricNew(neteaseId)
                }
                val root = org.json.JSONObject(resp)
                val lyricStr = root.optJSONObject("lrc")?.optString("lyric", "") ?: ""
                val tlyricStr = root.optJSONObject("tlyric")?.optString("lyric", "") ?: ""
                val klyricStr = root.optJSONObject("klyric")?.optString("lyric", "") ?: ""
                val yrcStr = root.optJSONObject("yrc")?.optString("lyric", "") ?: ""
                val ytlrcStr = root.optJSONObject("ytlrc")?.optString("lyric", "") ?: ""

                android.util.Log.d("PlayerVM", "loadNeteaseLyrics: id=$neteaseId lrc.len=${lyricStr.length} tlyric.len=${tlyricStr.length} yrc.len=${yrcStr.length} klyric.len=${klyricStr.length} ytlrc.len=${ytlrcStr.length}")

                val lrcLines = LyricTextParser.parseAuto(lyricStr)
                val yrcLines = LyricTextParser.parseAuto(yrcStr)
                val klyricLines = LyricTextParser.parseAuto(klyricStr)
                // yrc / klyric 有逐字且行数不明显残缺时优先，否则回退普通 LRC
                val karaokeLines = when {
                    LyricTextParser.hasWordTiming(yrcLines) &&
                        (lrcLines.isEmpty() || yrcLines.size >= lrcLines.size * 0.6) -> yrcLines
                    LyricTextParser.hasWordTiming(klyricLines) &&
                        (lrcLines.isEmpty() || klyricLines.size >= lrcLines.size * 0.6) -> klyricLines
                    else -> emptyList()
                }
                var lines = if (karaokeLines.isNotEmpty()) karaokeLines
                    else if (lrcLines.isNotEmpty()) lrcLines
                    else if (yrcLines.isNotEmpty()) yrcLines
                    else klyricLines
                if (lines.isEmpty()) {
                    android.util.Log.w("PlayerVM", "loadNeteaseLyrics: parsed 0 lines, returning")
                    return@launch
                }
                val translation = tlyricStr.ifBlank { ytlrcStr }
                var transLines = if (translation.isNotBlank()) LyricTextParser.parseAuto(translation) else emptyList()
                applyNeteaseLyrics(lines, transLines)
                android.util.Log.d("PlayerVM", "loadNeteaseLyrics: ${lines.size} lines, wordTimed=${LyricTextParser.hasWordTiming(lines)}, trans=${transLines.size}")

                // 精确 ID 的网易云歌词若仍无逐字（无 YRC / 只有普通 LRC），跨源补齐
                val song = _uiState.value.currentSong
                if (song != null && song.neteaseId == neteaseId && !LyricTextParser.hasWordTiming(lines)) {
                    val enriched = richLyricsRepository.enrich(song, lines)
                    if (enriched != null && enriched.hasWordTiming && _uiState.value.currentSong?.neteaseId == neteaseId) {
                        lines = enriched.lines
                        if (transLines.isEmpty() && enriched.translated.isNotEmpty()) transLines = enriched.translated
                        applyNeteaseLyrics(lines, transLines)
                        android.util.Log.d("PlayerVM", "Netease lyrics enriched by ${enriched.provider}: ${lines.size} lines, wordTimed=true")
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("PlayerVM", "loadNeteaseLyrics failed", e)
            }
        }
    }

    private fun applyNeteaseLyrics(
        lines: List<com.bilimusic.data.api.LyricLine>,
        transLines: List<com.bilimusic.data.api.LyricLine>
    ) {
        allLyricsMap.clear()
        allLyricsMap["netease"] = lines
        if (transLines.isNotEmpty()) allLyricsMap["netease_en"] = transLines
        val hasTrans = transLines.isNotEmpty()
        val origCjk = lines.sumOf { it.text.count(::isCjkChar) }
        val transCjk = transLines.sumOf { it.text.count(::isCjkChar) }
        val showTransByDefault = hasTrans && transCjk > origCjk
        _uiState.update { it.copy(
            lyrics = if (showTransByDefault) transLines else lines,
            lyricsLanguages = if (hasTrans) {
                listOf("netease" to "原文", "netease_en" to "译文")
            } else {
                listOf("netease" to "歌词")
            },
            selectedLyricsLanguage = if (showTransByDefault) "netease_en" else "netease",
            translatedLyrics = if (hasTrans) transLines else emptyList(),
            lyricsMode = 0,
            showCombinedLyrics = false,
            lyricsCanCycle = hasTrans
        ) }
    }

    /** QQ / 酷狗 / 汽水等远端音源：原生歌词 + 跨源逐字补齐。 */
    private fun loadRemoteLyrics(song: Music): kotlinx.coroutines.Job {
        return viewModelScope.launch {
            try {
                if (tryLoadLocalLyrics(song.id, song.title)) return@launch
                val result = richLyricsRepository.loadFromSource(song)
                if (result == null || result.lines.isEmpty()) {
                    android.util.Log.d("PlayerVM", "loadRemoteLyrics: no lyrics for source=${song.source} title=${song.title}")
                    return@launch
                }
                if (_uiState.value.currentSong?.id != song.id) return@launch
                applyRemoteLyrics(result)
                android.util.Log.d("PlayerVM", "loadRemoteLyrics: provider=${result.provider} lines=${result.lines.size} wordTimed=${result.hasWordTiming}")
            } catch (e: Exception) {
                android.util.Log.e("PlayerVM", "loadRemoteLyrics failed", e)
            }
        }
    }

    private fun applyRemoteLyrics(result: RichLyricsResult) {
        val lines = result.lines
        val transLines = result.translated
        allLyricsMap.clear()
        allLyricsMap["netease"] = lines
        if (transLines.isNotEmpty()) allLyricsMap["netease_en"] = transLines
        val hasTrans = transLines.isNotEmpty()
        val origCjk = lines.sumOf { it.text.count(::isCjkChar) }
        val transCjk = transLines.sumOf { it.text.count(::isCjkChar) }
        val showTransByDefault = hasTrans && transCjk > origCjk
        _uiState.update { it.copy(
            lyrics = if (showTransByDefault) transLines else lines,
            lyricsLanguages = if (hasTrans) {
                listOf("netease" to "原文", "netease_en" to "译文")
            } else {
                listOf("netease" to "歌词")
            },
            selectedLyricsLanguage = if (showTransByDefault) "netease_en" else "netease",
            translatedLyrics = if (hasTrans) transLines else emptyList(),
            lyricsMode = 0,
            showCombinedLyrics = false,
            lyricsCanCycle = hasTrans
        ) }
    }

    /**
     * 解析歌词：统一交给 [LyricTextParser]（YRC / QRC / KRC / 汽水 / TTML / LRC 自动识别）。
     */
    private fun parseNeteaseLyricLines(content: String): List<com.bilimusic.data.api.LyricLine> {
        return LyricTextParser.parseAuto(content)
    }

    // ===== Comments =====

    fun loadComments() {
        val song = musicPlayer.currentSong.value ?: return
        _uiState.update { it.copy(commentsLoading = true, commentsError = null, comments = emptyList(),
            commentBiliCursor = "", commentBiliEnd = false, commentNeteaseOffset = 0) }
        viewModelScope.launch {
            try {
                when (song.musicSource) {
                    MusicSource.BILIBILI -> loadBiliComments(song, isRefresh = true)
                    MusicSource.NETEASE -> loadNeteaseComments(song, isRefresh = true)
                    else -> _uiState.update { it.copy(commentsLoading = false, commentsError = "本地歌曲不支持评论") }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(commentsLoading = false, commentsError = e.message ?: "加载失败") }
            }
        }
    }

    fun loadMoreComments() {
        val song = musicPlayer.currentSong.value ?: return
        val state = _uiState.value
        if (state.commentsLoadingMore) return
        _uiState.update { it.copy(commentsLoadingMore = true) }
        viewModelScope.launch {
            try {
                when (song.musicSource) {
                    MusicSource.BILIBILI -> loadBiliComments(song, isRefresh = false)
                    MusicSource.NETEASE -> loadNeteaseComments(song, isRefresh = false)
                    else -> {}
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(commentsLoadingMore = false) }
            }
        }
    }

    fun toggleCommentLike(comment: CommentItem) {
        val song = musicPlayer.currentSong.value ?: return
        val newLiked = !comment.isLiked
        // Optimistic update
        _uiState.update { state ->
            state.copy(comments = state.comments.map {
                if (it.id == comment.id) it.copy(
                    isLiked = newLiked,
                    likeCount = if (newLiked) it.likeCount + 1 else (it.likeCount - 1).coerceAtLeast(0)
                ) else it
            })
        }
        viewModelScope.launch {
            try {
                val success = when (song.musicSource) {
                    MusicSource.BILIBILI -> {
                        val rpid = comment.id.removePrefix("bilibili_").toLongOrNull() ?: return@launch
                        val aid = _uiState.value.resolvedBiliAid
                        if (aid <= 0) return@launch
                        BilibiliApiClient.likeComment(aid, rpid, if (newLiked) 1 else 0)
                    }
                    MusicSource.NETEASE -> {
                        val cid = comment.id.removePrefix("netease_").toLongOrNull() ?: return@launch
                        val resp = com.bilimusic.data.api.netease.NeteaseApiClient.likeComment(
                            song.neteaseId, cid, newLiked
                        )
                        org.json.JSONObject(resp).optInt("code") == 200
                    }
                    else -> false
                }
                if (!success) revertCommentLike(comment)
            } catch (e: Exception) { revertCommentLike(comment) }
        }
    }

    private fun revertCommentLike(original: CommentItem) {
        _uiState.update { state ->
            state.copy(comments = state.comments.map { if (it.id == original.id) original else it })
        }
    }

    fun showCommentPostDialog() {
        _uiState.update { it.copy(showCommentPost = true, commentPostText = "", commentPostError = null) }
    }

    fun hideCommentPostDialog() {
        _uiState.update { it.copy(showCommentPost = false, commentPostText = "", commentPostError = null) }
    }

    fun updateCommentPostText(text: String) {
        _uiState.update { it.copy(commentPostText = text, commentPostError = null) }
    }

    fun submitCommentPost() {
        val text = _uiState.value.commentPostText.trim()
        if (text.isEmpty()) return
        val song = musicPlayer.currentSong.value ?: return
        _uiState.update { it.copy(commentPosting = true, commentPostError = null) }
        viewModelScope.launch {
            try {
                val success = when (song.musicSource) {
                    MusicSource.BILIBILI -> {
                        val aid = _uiState.value.resolvedBiliAid
                        if (aid <= 0) { _uiState.update { it.copy(commentPosting = false, commentPostError = "无法获取视频ID") }; return@launch }
                        BilibiliApiClient.postComment(aid, text)
                    }
                    MusicSource.NETEASE -> {
                        val resp = com.bilimusic.data.api.netease.NeteaseApiClient.postComment(song.neteaseId, text)
                        org.json.JSONObject(resp).optInt("code") == 200
                    }
                    else -> false
                }
                if (success) {
                    _uiState.update { it.copy(showCommentPost = false, commentPostText = "", commentPosting = false) }
                    loadComments()
                } else {
                    _uiState.update { it.copy(commentPosting = false, commentPostError = "评论发表失败") }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(commentPosting = false, commentPostError = e.message ?: "评论发表失败") }
            }
        }
    }

    private suspend fun loadBiliComments(song: Music, isRefresh: Boolean) {
        var aid = _uiState.value.resolvedBiliAid
        if (aid <= 0L && song.bvid != null) {
            val detail = withContext(Dispatchers.IO) { BilibiliApiClient.getVideoDetail(song.bvid) }
            aid = detail?.aid ?: 0L
            _uiState.update { it.copy(resolvedBiliAid = aid) }
        }
        if (aid <= 0L) {
            _uiState.update { it.copy(commentsLoading = false, commentsLoadingMore = false, commentsError = "无法获取视频ID") }
            return
        }
        val cursor = if (isRefresh) "" else _uiState.value.commentBiliCursor
        val data = withContext(Dispatchers.IO) { BilibiliApiClient.getVideoComments(aid, cursor) }
        if (data == null) {
            _uiState.update { it.copy(commentsLoading = false, commentsLoadingMore = false, commentsError = "评论加载失败") }
            return
        }
        val replies = data.replies.orEmpty()
        val newItems = replies.map { r ->
            CommentItem(
                id = "bilibili_${r.rpid}",
                userName = r.member?.uname ?: "未知",
                avatarUrl = r.member?.avatar ?: "",
                content = r.content?.message ?: "",
                likeCount = r.like,
                replyCount = r.rcount,
                timeStr = formatCommentTime(r.ctime * 1000),
                isLiked = false
            )
        }
        val nextCursor = data.cursor?.paginationReply?.nextOffset ?: ""
        val isEnd = data.cursor?.isEnd ?: false
        _uiState.update { state ->
            state.copy(
                comments = if (isRefresh) newItems else state.comments + newItems,
                commentsLoading = false, commentsLoadingMore = false,
                commentBiliCursor = nextCursor, commentBiliEnd = isEnd,
                commentTotalCount = if (isRefresh) newItems.size else state.commentTotalCount
            )
        }
    }

    private suspend fun loadNeteaseComments(song: Music, isRefresh: Boolean) {
        val offset = if (isRefresh) 0 else _uiState.value.commentNeteaseOffset
        val resp = withContext(Dispatchers.IO) {
            com.bilimusic.data.api.netease.NeteaseApiClient.getMusicComments(song.neteaseId, offset)
        }
        val page = com.bilimusic.data.api.netease.parseComments(resp)
        _uiState.update { state ->
            state.copy(
                comments = if (isRefresh) page.items else state.comments + page.items,
                commentTotalCount = page.totalCount,
                commentsLoading = false, commentsLoadingMore = false,
                commentNeteaseOffset = offset + 10
            )
        }
    }

    companion object {
        fun formatCommentTime(timeMs: Long): String {
            val diff = System.currentTimeMillis() - timeMs
            return when {
                diff < 60_000 -> "刚刚"
                diff < 3_600_000 -> "${diff / 60_000}分钟前"
                diff < 86_400_000 -> "${diff / 3_600_000}小时前"
                diff < 604_800_000 -> "${diff / 86_400_000}天前"
                else -> {
                    val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                    sdf.format(java.util.Date(timeMs))
                }
            }
        }
    }
}

/**
 * CJK（中日韩）表意文字判定：用于判断网易云歌词 原文/译文 哪个是中文。
 * 网易云的 "netease_en" 槽位是【译文】而非【英文】——中文歌译文是英文，
 * 外文歌译文是中文，需按内容判断，避免"中/EN"错位。
 */
private fun isCjkChar(c: Char): Boolean =
    c in '\u4E00'..'\u9FFF' ||      // CJK 统一表意文字
    c in '\u3400'..'\u4DBF' ||      // CJK 扩展 A
    c in '\uF900'..'\uFAFF' ||      // CJK 兼容表意文字
    c in '\u3000'..'\u303F'         // CJK 标点
