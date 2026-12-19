package com.bilimusic.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.session.MediaSession
import android.net.Uri
import android.util.Log
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.bilimusic.MainActivity
import com.bilimusic.service.MusicService
import dagger.hilt.android.qualifiers.ApplicationContext
import com.bilimusic.data.model.*
import com.bilimusic.data.player.PlayableSource
import com.bilimusic.data.preferences.AppPreferences
import com.bilimusic.data.repository.MusicRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MusicPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: MusicRepository,
    private val preferences: AppPreferences
) {
    companion object {
        @Volatile
        private var _instance: MusicPlayer? = null
        val instance: MusicPlayer? get() = _instance
        private const val TAG = "MusicPlayer"
    }

    init {
        _instance = this
    }

    private var exoPlayer: ExoPlayer? = null

    private val _currentSong = MutableStateFlow<Music?>(null)
    val currentSong: StateFlow<Music?> = _currentSong.asStateFlow()
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()
    private val _currentPosition = MutableStateFlow(0L)
    val currentPosition: StateFlow<Long> = _currentPosition.asStateFlow()
    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration.asStateFlow()
    private val _playMode = MutableStateFlow(PlayMode.LOOP)
    val playMode: StateFlow<PlayMode> = _playMode.asStateFlow()
    private val _playlist = MutableStateFlow<List<Music>>(emptyList())
    val playlist: StateFlow<List<Music>> = _playlist.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()
    private val _pitch = MutableStateFlow(1f)
    val pitch: StateFlow<Float> = _pitch.asStateFlow()
    // 音调跟随倍速：开启时调倍速会自动同步音调（pitch=speed），保持"变调"效果
    @Volatile
    var pitchFollowsSpeed: Boolean = false
        private set

    // 应用内音量（0.0~1.0，独立于系统音量）
    private val _volume = MutableStateFlow(1f)
    val volume: StateFlow<Float> = _volume.asStateFlow()

    // 当前歌词行（供系统通知使用）
    private val _currentLyricLine = MutableStateFlow("")
    val currentLyricLine: StateFlow<String> = _currentLyricLine.asStateFlow()

    /**
     * 由 PlayerViewModel 调用，更新系统通知中的歌词行
     */
    fun updateCurrentLyricLine(line: String) {
        _currentLyricLine.value = line
    }

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var mediaSession: MediaSessionCompat? = null
    private var notificationManager: NotificationManager? = null
    private val NOTIFICATION_ID = 1
    private var notificationJob: Job? = null
    private var positionSyncJob: Job? = null
    // songId → 本地音频路径（手动下载 content:// URI + 自动缓存文件路径）。
    // 播放时"本地优先"：已下载/已缓存的歌曲无论从哪个歌单播放都用本地文件，
    // 不依赖网络 URL（避免 URL 过期、省流量、播放更稳定）。
    private val localPathCache = mutableMapOf<String, String>()
    private val localPathCacheReady = kotlinx.coroutines.CompletableDeferred<Unit>()
    // 均衡器默认关闭：系统 Equalizer 属于设备级 AudioEffect，不同 ROM 的默认预设/音效链差异很大，
    // 自动开启可能让部分机型出现底噪、电流声甚至高频啸叫，只在用户主动开启时才挂载。
    private var equalizer: Equalizer? = null
    private var equalizerSessionId: Int = -1
    private val equalizerBandLevels = mutableMapOf<Short, Short>()
    @Volatile private var equalizerDesiredEnabled: Boolean = false
    private var loudnessEnhancer: LoudnessEnhancer? = null

    private var retryCount = 0
    private val maxRetries = 3
    private var pendingAutoPlay = false

    // 当前播放音源的直链与防盗链请求头：401/403 去头回退重放一次时使用
    private var currentUrl: String = ""
    private var currentHeaders: Map<String, String> = emptyMap()
    private var headerFallbackDone = false

    // 缓存专用 HTTP 客户端（独立于下载队列）
    private val cacheHttpClient by lazy {
        okhttp3.OkHttpClient.Builder()
            .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(120, java.util.concurrent.TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .addHeader("Referer", "https://www.bilibili.com/")
                    .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                    .build()
                chain.proceed(request)
            }
            .build()
    }

    /** 获取缓存目录 */
    private fun getCacheDir(): java.io.File {
        val dir = java.io.File(context.filesDir, "song_cache")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /** 后台缓存一首歌曲（独立于下载队列，不显示在下载列表） */
    private fun cacheSong(song: Music) {
        scope.launch(Dispatchers.IO) {
            try {
                val cacheCount = preferences.cacheCount.first()
                if (cacheCount <= 0) return@launch

                // 获取最佳音频 URL
                var audioUrl = song.url
                if (song.bvid != null && song.bvid.isNotBlank()) {
                    try {
                        // 分P歌曲按所在分P取 cid（song.page），避免多P视频缓存成 P1 的音频
                        val cid = com.bilimusic.data.api.BilibiliApiClient.getCidForPage(song.bvid!!, song.page)
                        if (cid > 0) {
                            val dashUrl = com.bilimusic.data.api.BilibiliApiClient.getDownloadAudioUrl(song.bvid!!, cid)
                            if (dashUrl != null) audioUrl = dashUrl
                        }
                    } catch (_: Exception) {}
                }
                val downloadUrl = audioUrl ?: song.localPath
                if (downloadUrl.isNullOrBlank()) return@launch

                val safeName = song.title.replace(Regex("[/\\\\:*?\"<>|]"), "_").take(100)
                val cacheFile = java.io.File(getCacheDir(), "${safeName}_${song.id.take(8)}.m4a")

                // 如果已存在则跳过（歌词缺失时补缓存）
                if (cacheFile.exists() && cacheFile.length() > 0) {
                    repository.addDownloadedSong(DownloadedSong(
                        songId = song.id, title = song.title, artist = song.artist,
                        coverUrl = song.coverUrl, url = cacheFile.absolutePath,
                        bvid = song.bvid, neteaseId = song.neteaseId,
                        source = "CACHE", duration = song.duration
                    ))
                    cacheLyricsFor(song)
                    return@launch
                }

                // 后台下载
                val request = okhttp3.Request.Builder().url(downloadUrl).build()
                val response = cacheHttpClient.newCall(request).execute()
                val body = response.body ?: return@launch
                body.byteStream().use { input ->
                    java.io.FileOutputStream(cacheFile).use { output -> input.copyTo(output) }
                }
                response.close()

                if (cacheFile.length() > 0) {
                    repository.addDownloadedSong(DownloadedSong(
                        songId = song.id, title = song.title, artist = song.artist,
                        coverUrl = song.coverUrl, url = cacheFile.absolutePath,
                        bvid = song.bvid, neteaseId = song.neteaseId,
                        source = "CACHE", duration = song.duration
                    ))
                    // 连歌词一同缓存（.lrc，与音频同名）
                    cacheLyricsFor(song)
                    android.util.Log.d("MusicPlayer", "Cache: saved ${song.title} (${cacheFile.length()} bytes)")

                    // 清理超出数量的旧缓存（音频+歌词一并删）
                    val cached = repository.getCachedSongsOnce().sortedByDescending { it.downloadedAt }
                    if (cached.size > cacheCount) {
                        cached.drop(cacheCount).forEach { old ->
                            try {
                                val oldFile = java.io.File(old.url ?: "")
                                if (oldFile.exists()) oldFile.delete()
                                val oldLrc = java.io.File(oldFile.parentFile, oldFile.name.substringBeforeLast('.') + ".lrc")
                                if (oldLrc.exists()) oldLrc.delete()
                                repository.deleteDownloadedSong(old.songId)
                            } catch (_: Exception) {}
                        }
                    }
                }
            } catch (_: Exception) {
                android.util.Log.w("MusicPlayer", "Cache failed for ${song.title}")
            }
        }
    }

    /** 缓存歌曲歌词：保存为与音频同名的 .lrc（song_cache 目录），播放器离线优先加载 */
    private fun cacheLyricsFor(song: Music) {
        scope.launch(Dispatchers.IO) {
            try {
                val safeName = song.title.replace(Regex("[/\\\\:*?\"<>|]"), "_").take(100)
                val lrcFile = java.io.File(getCacheDir(), "${safeName}_${song.id.take(8)}.lrc")
                if (lrcFile.exists() && lrcFile.length() > 0) return@launch
                val lrcContent = fetchLyricsLrc(song) ?: return@launch
                lrcFile.writeText(lrcContent)
                android.util.Log.d("MusicPlayer", "Cache: lyrics saved ${lrcFile.name} (${lrcContent.length} chars)")
            } catch (_: Exception) {}
        }
    }

    /** 获取歌曲的 LRC 格式歌词文本（B站字幕优先中文 / 网易云 lrc 原文） */
    private suspend fun fetchLyricsLrc(song: Music): String? {
        return try {
            if (song.neteaseId > 0) {
                val resp = com.bilimusic.data.api.netease.NeteaseApiClient.getLyricNew(song.neteaseId)
                val root = org.json.JSONObject(resp)
                val lrc = root.optJSONObject("lrc")?.optString("lyric", "") ?: ""
                lrc.ifBlank { null }
            } else if (song.bvid != null && song.bvid.isNotBlank()) {
                val detail = com.bilimusic.data.api.BilibiliApiClient.getVideoDetail(song.bvid!!) ?: return null
                // 分P歌曲按所在分P取 cid，歌词字幕与实际播放的分P一致
                val cid = if (song.page > 1) com.bilimusic.data.api.BilibiliApiClient.getCidForPage(song.bvid!!, song.page) else detail.cid
                val subtitles = com.bilimusic.data.api.BilibiliApiClient.getVideoSubtitles(song.bvid!!, cid, detail.aid)
                val sub = subtitles.firstOrNull { it.lan.contains("zh", ignoreCase = true) || it.lanDoc.contains("zh", ignoreCase = true) }
                    ?: subtitles.firstOrNull()
                if (sub == null || sub.subtitleUrl.isBlank()) return null
                val lines = com.bilimusic.data.api.BilibiliApiClient.fetchSubtitleContent(sub.subtitleUrl)
                if (lines.isEmpty()) return null
                lines.joinToString("\n") { line ->
                    val totalSecs = line.timeMs / 1000
                    val mm = (totalSecs / 60).toInt()
                    val ss = (totalSecs % 60).toInt()
                    val cs = (line.timeMs % 1000) / 10
                    "[%02d:%02d.%02d]%s".format(mm, ss, cs, line.text)
                }
            } else null
        } catch (_: Exception) { null }
    }

    init {
        notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            NotificationChannel("playback", "音乐播放", NotificationManager.IMPORTANCE_LOW).apply {
                description = "播放控制"
                setShowBadge(false)
            }.let { notificationManager?.createNotificationChannel(it) }
        }

        mediaSession = MediaSessionCompat(context, "BiliMusic").apply {
            setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { togglePlayPause() }
                override fun onPause() { if (_isPlaying.value) togglePlayPause() }
                override fun onSkipToNext() { playNext() }
                override fun onSkipToPrevious() { playPrevious() }
                override fun onStop() { stop() }
                override fun onSeekTo(pos: Long) { seekTo(pos) }
            })
            isActive = true
        }

        startNotificationUpdates()
        // 监听已下载/已缓存歌曲的本地路径映射（下载完成/删除时自动刷新）
        scope.launch {
            repository.getAllDownloadedSongsFlow().collect { songs ->
                localPathCache.clear()
                songs.forEach { s ->
                    s.url?.takeIf { it.isNotBlank() }?.let { localPathCache[s.songId] = it }
                }
                if (!localPathCacheReady.isCompleted) localPathCacheReady.complete(Unit)
            }
        }
        // 定期轮询位置更新（ExoPlayer 不会自动通知位置变化）。
        // 250ms 间隔兼顾 UI 流畅与功耗：高频轮询(32ms)会让常驻协程每秒唤醒~30次，
        // 播放时功耗从 ~3W 飙升到 17W。逐字发光由 UI 侧帧插值补平滑，无需高频轮询。
        scope.launch {
            while (isActive) {
                delay(250)
                val player = exoPlayer
                if (player != null && player.isPlaying) {
                    _currentPosition.value = player.currentPosition
                    _duration.value = player.duration.coerceAtLeast(0)
                }
            }
        }
    }

    /** 获取或创建 ExoPlayer（复用同一实例，避免销毁 AudioTrack 产生爆音） */
    private fun getOrCreatePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        exoPlayer = ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true // 自动处理音频焦点：失去焦点暂停，恢复后继续
            )
            .setWakeMode(C.WAKE_MODE_LOCAL) // 播放期间持有 CPU 唤醒锁，防止后台被杀
            .build().apply {
            volume = _volume.value
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    when (state) {
                        Player.STATE_READY -> {
                            _duration.value = duration.coerceAtLeast(0)
                            // 切歌后等播放器就绪再恢复播放（避免爆音）
                            if (pendingAutoPlay) {
                                pendingAutoPlay = false
                                playWhenReady = true
                            }
                            _isPlaying.value = playWhenReady
                            // Record each song in recent plays
                            _currentSong.value?.let { s ->
                                scope.launch(Dispatchers.IO) {
                                    try {
                                        repository.addRecentPlay(RecentPlay(
                                            id = s.id, title = s.title, artist = s.artist,
                                            coverUrl = s.coverUrl, duration = s.duration,
                                            source = s.source, url = s.url, bvid = s.bvid, neteaseId = s.neteaseId
                                        ))
                                        // 自动缓存：独立后台下载，不走下载队列
                                        val cacheCount = preferences.cacheCount.first()
                                        if (cacheCount > 0 && !s.isLocal && s.source != "LOCAL") {
                                            val downloadedIds = repository.getDownloadedSongIds().first()
                                            val cachedIds = repository.getCachedSongIds().first()
                                            if (s.id !in downloadedIds && s.id !in cachedIds) {
                                                cacheSong(s)
                                            }
                                        }
                                    } catch (_: Exception) {}
                                }
                            }
                        }
                        Player.STATE_ENDED -> {
                            _isPlaying.value = false
                            if (_playMode.value == PlayMode.SINGLE) seekTo(0)
                            else playNext()
                        }
                        Player.STATE_BUFFERING -> {}
                        Player.STATE_IDLE -> {}
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    Log.e("MusicPlayer", "ExoPlayer error: ${error.errorCodeName} ${error.message}")
                    // 防盗链自定义头被拒（401/403）：去掉请求头回退重放一次，仅一次，不抛崩播放器。
                    // 直链本身在无 Referer 时通常也可播；若仍失败则继续走下面的重试 / 切歌逻辑。
                    val responseCode = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                    if ((responseCode == 401 || responseCode == 403) && currentHeaders.isNotEmpty() && !headerFallbackDone) {
                        headerFallbackDone = true
                        if (currentUrl.isNotBlank()) {
                            Log.w(TAG, "HTTP $responseCode 自定义请求头被拒，去头回放一次: ${_currentSong.value?.title}")
                            scope.launch {
                                try {
                                    val player = getOrCreatePlayer()
                                    player.setMediaSource(buildMediaSource(currentUrl, emptyMap()))
                                    player.prepare()
                                    if (pendingAutoPlay) player.playWhenReady = true
                                } catch (e: Exception) {
                                    Log.w(TAG, "去头回放失败: ${e.message}")
                                    playNext()
                                }
                            }
                            return
                        }
                    }
                    if (error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS) {
                        val failedSong = _currentSong.value
                        retryCount++
                        if (failedSong != null && retryCount <= maxRetries && failedSong.bvid != null) {
                            scope.launch {
                                try {
                                    val cid = com.bilimusic.data.api.BilibiliApiClient.getCidForPage(failedSong.bvid!!, failedSong.page)
                                    if (cid > 0) {
                                        val newUrl = com.bilimusic.data.api.BilibiliApiClient.getAudioUrl(failedSong.bvid!!, cid)
                                        if (newUrl != null) {
                                            val updated = failedSong.copy(url = newUrl)
                                            playSong(updated, _playlist.value)
                                            return@launch
                                        }
                                    }
                                } catch (_: Exception) {}
                                playNext()
                            }
                        } else {
                            playNext()
                        }
                        return
                    }
                    if (retryCount < maxRetries && (
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)) {
                        retryCount++
                        playNext()
                    } else {
                        _error.value = "播放错误: ${error.localizedMessage ?: error.errorCodeName}"
                        retryCount = 0
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _isPlaying.value = isPlaying
                }

                override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                    _currentPosition.value = newPosition.positionMs
                }
            })
            playWhenReady = true
        }
        // ExoPlayer 重建后恢复用户主动开启的均衡器（默认关闭时不创建任何 AudioEffect）
        if (equalizerDesiredEnabled) {
            try { attachEqualizer() } catch (_: Exception) {}
        }
        return exoPlayer!!
    }

    /**
     * 构建 MediaSource。
     *
     * @param headers 音源防盗链请求头（Referer / UA 等）；来自 PlaybackSourceResolver 的取流结果。
     *                显式头覆盖按音源域名推断的默认 Referer，保证 QQ / 酷狗直链携带正确防盗链头。
     */
    private fun buildMediaSource(url: String, headers: Map<String, String> = emptyMap()): MediaSource {
        // 本地文件：直接传 file:// URI
        val uri = if (url.startsWith("/") || url.startsWith("file://") || url.startsWith("content://")) {
            android.net.Uri.parse(url)
        } else {
            android.net.Uri.parse("file://$url")
        }
        if (url.startsWith("/") || url.startsWith("file://") || url.startsWith("content://")) {
            return ProgressiveMediaSource.Factory(androidx.media3.datasource.DefaultDataSource.Factory(context))
                .createMediaSource(MediaItem.fromUri(uri))
        }
        val baseHeaders = mutableMapOf<String, String>()
        baseHeaders["User-Agent"] = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
        // 根据音源使用不同的 Referer
        when {
            url.contains("music.126.net") || url.contains("music.163.com") ->
                baseHeaders["Referer"] = "https://music.163.com/"
            else ->
                baseHeaders["Referer"] = "https://www.bilibili.com/"
        }
        // 取流结果显式给出的头覆盖默认头（同名字段以显式头为准）
        val mergedHeaders = baseHeaders + headers
        val dataSourceFactory = DefaultHttpDataSource.Factory().setDefaultRequestProperties(mergedHeaders)
        return ProgressiveMediaSource.Factory(dataSourceFactory)
            .createMediaSource(MediaItem.fromUri(Uri.parse(url)))
    }

    /**
     * 已下载/已缓存的本地音频路径；文件已被删除（如用户手动清理）时返回 null。
     * content:// URI 由 MediaStore 管理，直接视为有效（播放失败会走重试兜底）。
     */
    private fun localPathFor(song: Music): String? {
        val p = localPathCache[song.id] ?: return null
        return if (p.startsWith("content://") || java.io.File(p).exists()) p else null
    }

    /**
     * 兼容旧签名：未走解析器的既有调用方（B站 / 网易云 / 本地）行为不变。
     */
    fun playSong(song: Music, songList: List<Music>? = null, autoPlay: Boolean = true, preferLocal: Boolean = true) {
        playSongInternal(song, songList, autoPlay, preferLocal, null)
    }

    /**
     * 播放已解析好的音源（含防盗链请求头）。
     * 供 [com.bilimusic.data.player.PlaybackSourceResolver] 取流链路调用；
     * 对应桌面端 audio.ts:415-575 prepareAudioInner 返回的代理 / 直链结果。
     */
    fun playSong(source: PlayableSource, song: Music, songList: List<Music>? = null, autoPlay: Boolean = true, preferLocal: Boolean = true) {
        playSongInternal(song, songList, autoPlay, preferLocal, source)
    }

    private fun playSongInternal(song: Music, songList: List<Music>? = null, autoPlay: Boolean = true, preferLocal: Boolean = true, source: PlayableSource?) {
        retryCount = 0
        // 切歌时清除旧封面缓存
        coverBitmap = null
        try {
            if (songList != null) _playlist.value = songList
            _currentSong.value = song
            // 更新桌面小组件
            com.bilimusic.widget.MusicWidgetProvider.updateAllWidgets(context)
            // 本地优先：已下载/已缓存的歌曲直接播放本地文件（content:// 或缓存文件），
            // 不依赖网络 URL（避免 URL 过期、省流量、播放更稳定）。
            // preferLocal=false 用于"更换音源"等用户主动选源的场景，尊重用户选择。
            val localPath = if (preferLocal) localPathFor(song) else null
            val url = localPath ?: source?.url ?: song.url ?: song.localPath ?: ""
            currentUrl = url
            currentHeaders = if (localPath != null) emptyMap() else source?.headers.orEmpty()
            headerFallbackDone = false
            if (url.isBlank()) {
                _error.value = "没有可播放的音频"
                return
            }

            // 若 B站 URL 是视频容器 mp4/flv（含视频轨），改为纯音频 DASH，避免解码视频导致高 CPU/高功耗/音频卡顿。
            // 注意 B 站 durl 直链后面都带 ?deadline=... 查询串，不能用 endsWith(".mp4") 判断，
            // 必须先把 query/fragment 去掉再看路径后缀（本地文件不处理）。
            val isLocalUrl = url.startsWith("/") || url.startsWith("file://") || url.startsWith("content://")
            val urlPath = url.substringBefore('#').substringBefore('?').lowercase()
            val isBiliVideoContainer = song.bvid != null && !isLocalUrl &&
                (urlPath.endsWith(".mp4") || urlPath.endsWith(".flv"))

            val player = getOrCreatePlayer()
            // 先静音并暂停，等音频管道清空后再切换，避免爆音
            player.playWhenReady = false
            player.volume = 0f
            // 等待 50ms 让播放管道中的缓冲数据输出完毕
            kotlinx.coroutines.runBlocking { kotlinx.coroutines.delay(50) }
            player.stop()
            // 恢复播放时不自动开始
            if (!autoPlay) {
                _isPlaying.value = false
            }
            player.volume = _volume.value
            applyPlaybackParameters()
            player.setMediaSource(buildMediaSource(url, currentHeaders))
            player.prepare()
            // B 站视频容器降级为纯音频流：网络请求放 IO，播放器操作回到主线程，并确认仍是当前歌曲
            if (isBiliVideoContainer) {
                scope.launch {
                    val cid = withContext(Dispatchers.IO) {
                        try { com.bilimusic.data.api.BilibiliApiClient.getCidForPage(song.bvid!!, song.page) } catch (_: Exception) { null }
                    }
                    val audioUrl = if (cid != null) {
                        withContext(Dispatchers.IO) {
                            try { com.bilimusic.data.api.BilibiliApiClient.getDownloadAudioUrl(song.bvid!!, cid) } catch (_: Exception) { null }
                        }
                    } else null
                    if (audioUrl != null && _currentSong.value?.id == song.id && currentUrl == url) {
                        val updated = song.copy(url = audioUrl)
                        _playlist.value = _playlist.value.map { if (it.id == song.id) updated else it }
                        currentUrl = audioUrl
                        try {
                            val player = getOrCreatePlayer()
                            player.setMediaSource(buildMediaSource(audioUrl, currentHeaders))
                            player.prepare()
                            if (autoPlay) pendingAutoPlay = true
                        } catch (e: Exception) {
                            Log.w(TAG, "B站视频流转纯音频失败: ${e.message}")
                        }
                    }
                }
            }
            // STATE_READY 时恢复播放
            if (autoPlay) {
                pendingAutoPlay = true
                // 拉起前台服务，保证退到后台后播放不中断
                MusicService.startIfNeeded(context, null)
            }
            // 默认不触碰系统均衡器；仅用户主动开启过时才挂载到当前音频会话
            if (equalizerDesiredEnabled) {
                try { attachEqualizer() } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            Log.e(TAG, "playSong error", e)
            _error.value = "播放出错: ${e.localizedMessage}"
        }
    }

    fun playSongList(songs: List<Music>, startIndex: Int = 0, preferLocal: Boolean = true) {
        if (songs.isEmpty()) return
        _playlist.value = songs
        playSong(songs[startIndex.coerceIn(0, songs.lastIndex)], preferLocal = preferLocal)
    }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.isPlaying) { player.pause(); _isPlaying.value = false }
        else { player.play(); _isPlaying.value = true }
        // 更新桌面小组件
        com.bilimusic.widget.MusicWidgetProvider.updateAllWidgets(context)
    }

    fun playNext() {
        val list = _playlist.value; if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.id == _currentSong.value?.id }
        val nextIdx = when (_playMode.value) {
            PlayMode.SHUFFLE -> list.indices.random()
            PlayMode.SINGLE -> idx.coerceAtLeast(0)
            else -> (idx + 1) % list.size
        }
        val nextSong = list.getOrNull(nextIdx) ?: list.first()
        // 本地优先：已下载/已缓存的歌直接播本地文件，跳过网络 URL 解析
        if (localPathFor(nextSong) != null) {
            playSong(nextSong)
            return
        }
        if (nextSong.url == null && nextSong.localPath == null) {
            scope.launch {
                try {
                    var resolvedSong = nextSong
                    // 1) 哔哩哔哩: 通过bvid获取音频URL（多P视频按所在分P取cid）
                    if (nextSong.bvid != null) {
                        val cid = com.bilimusic.data.api.BilibiliApiClient.getCidForPage(nextSong.bvid!!, nextSong.page)
                        if (cid > 0) {
                            val url = com.bilimusic.data.api.BilibiliApiClient.getAudioUrl(nextSong.bvid!!, cid)
                            if (url != null) {
                                resolvedSong = nextSong.copy(url = url)
                            }
                        }
                    }
                    // 2) 网易云: 通过neteaseId获取
                    if (resolvedSong.url == null && nextSong.source == "NETEASE" && nextSong.neteaseId > 0) {
                        val resp = withContext(Dispatchers.IO) {
                            com.bilimusic.data.api.netease.NeteaseApiClient.getSongUrl(nextSong.neteaseId)
                        }
                        val url = com.bilimusic.data.api.netease.NeteaseSongParser.parseSongUrlRaw(resp)
                        if (url != null && url != "__VIP_ONLY__") {
                            resolvedSong = nextSong.copy(url = url)
                        }
                    }
                    // 3) 兜底: 用标题+艺人搜索哔哩哔哩，自动选时长最接近原曲的
                    if (resolvedSong.url == null && nextSong.bvid == null) {
                        try {
                            val keyword = "${nextSong.title} ${nextSong.artist}"
                            val best = com.bilimusic.data.api.BilibiliApiClient.pickClosestVideo(keyword, nextSong.duration / 1000L)
                            if (best != null) {
                                val detail = com.bilimusic.data.api.BilibiliApiClient.getVideoDetail(best.bvid) ?: null
                                if (detail != null) {
                                    val streamUrl = com.bilimusic.data.api.BilibiliApiClient.getAudioUrl(best.bvid, detail.cid)
                                    if (streamUrl != null) {
                                        resolvedSong = nextSong.copy(url = streamUrl, bvid = best.bvid)
                                    }
                                }
                            }
                        } catch (_: Exception) {}
                    }
                    if (resolvedSong.url != null || resolvedSong.localPath != null) {
                        val newList = _playlist.value.toMutableList()
                        val realIdx = newList.indexOfFirst { it.id == nextSong.id }
                        if (realIdx >= 0) newList[realIdx] = resolvedSong
                        _playlist.value = newList
                        playSong(resolvedSong)
                    } else {
                        _error.value = "没有可播放的音频"
                    }
                } catch (_: Exception) {
                    _error.value = "没有可播放的音频"
                }
            }
            return
        }
        playSong(nextSong)
    }

    fun playPrevious() {
        val list = _playlist.value; if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.id == _currentSong.value?.id }
        playSong(list.getOrNull(if (idx > 0) idx - 1 else list.size - 1) ?: list.last())
    }

    fun seekTo(pos: Long) {
        try { exoPlayer?.seekTo(pos) } catch (_: Exception) {}
        _currentPosition.value = pos
    }

    fun setPlayMode(mode: PlayMode) { _playMode.value = mode }
    fun stop() { releaseExoPlayer(); MusicService.stop(context); _isPlaying.value = false; _currentPosition.value = 0L }
    fun release() { scope.cancel(); releaseExoPlayer(); releaseEqualizer(); releaseLoudnessEnhancer(); mediaSession?.release() }
    fun addToPlaylist(songs: List<Music>) { _playlist.value = _playlist.value + songs }

    // ===== 播放状态保存/恢复 =====

    /** 保存当前播放歌曲信息 + 进度 + 完整播放列表到 DataStore（退出应用时调用） */
    fun savePlaybackState() {
        val song = _currentSong.value ?: return
        val json = org.json.JSONObject().apply {
            put("id", song.id)
            put("title", song.title)
            put("artist", song.artist)
            put("coverUrl", song.coverUrl ?: "")
            put("url", song.url ?: "")
            put("bvid", song.bvid ?: "")
            put("neteaseId", song.neteaseId)
            put("source", song.source)
            put("duration", song.duration)
            put("page", song.page)
        }.toString()
        // 保存完整播放列表（不含 url，恢复时按需解析）
        val playlistArr = org.json.JSONArray()
        _playlist.value.forEach { s ->
            playlistArr.put(org.json.JSONObject().apply {
                put("id", s.id)
                put("title", s.title)
                put("artist", s.artist)
                put("coverUrl", s.coverUrl ?: "")
                put("url", s.url ?: "")
                put("bvid", s.bvid ?: "")
                put("neteaseId", s.neteaseId)
                put("source", s.source)
                put("duration", s.duration)
                put("page", s.page)
            })
        }
        val playlistJson = playlistArr.toString()
        scope.launch {
            preferences.setLastPlayedSongJson(json)
            preferences.setLastPlayedPosition(_currentPosition.value)
            preferences.setLastPlaylistJson(playlistJson)
        }
    }

    /** 恢复上次播放的歌曲并跳转到上次进度（应用启动时调用） */
    fun restorePlayback() {
        // 幂等保护：进程内已有歌曲（已在播放或已恢复过）时直接跳过。
        // Activity 因配置变化（旋转/设备倾斜/深色模式切换等）重建时会再次触发恢复，
        // 若重新拉流会中断当前播放，表现为"设备倾斜后播放停止"。
        if (_currentSong.value != null) return
        scope.launch {
            try {
                val json = preferences.lastPlayedSongJson.first()
                if (json.isBlank()) return@launch
                val o = org.json.JSONObject(json)
                var music = Music(
                    id = o.optString("id"),
                    title = o.optString("title"),
                    artist = o.optString("artist"),
                    coverUrl = o.optString("coverUrl").ifBlank { null },
                    url = o.optString("url").ifBlank { null },
                    bvid = o.optString("bvid").ifBlank { null },
                    neteaseId = o.optLong("neteaseId"),
                    source = o.optString("source").ifBlank { "BILIBILI" },
                    duration = o.optLong("duration"),
                    page = o.optInt("page", 1)
                )
                // 恢复完整播放列表
                val playlistJson = preferences.lastPlaylistJson.first()
                val restoredPlaylist = mutableListOf<Music>()
                if (playlistJson.isNotBlank()) {
                    val arr = org.json.JSONArray(playlistJson)
                    for (i in 0 until arr.length()) {
                        val s = arr.getJSONObject(i)
                        restoredPlaylist.add(Music(
                            id = s.optString("id"),
                            title = s.optString("title"),
                            artist = s.optString("artist"),
                            coverUrl = s.optString("coverUrl").ifBlank { null },
                            url = s.optString("url").ifBlank { null },
                            bvid = s.optString("bvid").ifBlank { null },
                            neteaseId = s.optLong("neteaseId"),
                            source = s.optString("source").ifBlank { "BILIBILI" },
                            duration = s.optLong("duration"),
                            page = s.optInt("page", 1)
                        ))
                    }
                }
                if (restoredPlaylist.isEmpty()) {
                    restoredPlaylist.add(music)
                } else {
                    // 更新当前歌曲在列表中的 url（可能已过期）
                    val idx = restoredPlaylist.indexOfFirst { it.id == music.id }
                    if (idx >= 0) restoredPlaylist[idx] = restoredPlaylist[idx].copy(url = music.url)
                }

                val pos = preferences.lastPlayedPosition.first()
                // 网络歌曲的 URL 有时效（B站/网易云几小时后过期），恢复时始终重新获取，
                // 避免用过期 URL 导致无法继续播放。本地/已下载歌曲直接用本地文件。
                localPathCacheReady.await()
                if (music.isLocal || music.localPath != null || localPathFor(music) != null) {
                    // 本地：保持原样（playSong 内部会再做本地优先解析）
                } else {
                    val resolved = resolveAudioUrl(music)
                    if (resolved != null) music = resolved
                    else if (music.url == null || music.url.isBlank()) return@launch
                }
                playSong(music, restoredPlaylist, autoPlay = false)
                scope.launch {
                    // 等播放器就绪后跳转到上次进度（保持暂停，不自动播放）
                    delay(500)
                    if (pos > 0) exoPlayer?.seekTo(pos)
                    _isPlaying.value = false
                }
            } catch (_: Exception) {}
        }
    }

    /** 从 bvid / neteaseId 重新获取音频 URL（恢复播放时 url 过期用） */
    private suspend fun resolveAudioUrl(song: Music): Music? {
        return try {
            var result = song
            if (song.bvid != null && song.bvid.isNotBlank()) {
                // 多P视频按所在分P取cid
                val cid = withContext(Dispatchers.IO) { com.bilimusic.data.api.BilibiliApiClient.getCidForPage(song.bvid, song.page) }
                if (cid > 0) {
                    val url = withContext(Dispatchers.IO) { com.bilimusic.data.api.BilibiliApiClient.getAudioUrl(song.bvid!!, cid) }
                    if (url != null) result = result.copy(url = url)
                }
            } else if (song.neteaseId > 0) {
                val resp = withContext(Dispatchers.IO) { com.bilimusic.data.api.netease.NeteaseApiClient.getSongUrl(song.neteaseId) }
                val url = withContext(Dispatchers.IO) { com.bilimusic.data.api.netease.NeteaseSongParser.parseSongUrlRaw(resp) }
                if (url != null && url != "__VIP_ONLY__") result = result.copy(url = url)
            }
            if (result.url != null && result.url.isNotBlank()) result else null
        } catch (_: Exception) {
            null
        }
    }
    fun removeFromPlaylist(index: Int) {
        val list = _playlist.value.toMutableList()
        if (index in list.indices) { list.removeAt(index); _playlist.value = list }
    }
    fun clearPlaylist() { _playlist.value = emptyList(); stop() }
    fun clearError() { _error.value = null }

    fun setPlaybackSpeed(speed: Float) {
        _playbackSpeed.value = speed.coerceIn(0.1f, 5.0f)
        // 音调跟随倍速：开启时自动同步音调到与倍速一致（pitch=speed），保持变调效果
        if (pitchFollowsSpeed) {
            _pitch.value = _playbackSpeed.value
        }
        applyPlaybackParameters()
    }

    fun setPitch(pitch: Float) {
        _pitch.value = pitch.coerceIn(0.1f, 5.0f)
        applyPlaybackParameters()
    }

    fun setPitchFollowsSpeed(enabled: Boolean) {
        pitchFollowsSpeed = enabled
        if (enabled) {
            // 开启时立即同步当前音调到倍速
            _pitch.value = _playbackSpeed.value
            applyPlaybackParameters()
        }
    }

    /**
     * 仅在倍速或音调确实偏离 1.0 时才启用 SonicAudioProcessor；
     * 默认状态明确下发 PlaybackParameters.DEFAULT，避免无意义的音频重采样/变速处理引入杂音。
     */
    private fun applyPlaybackParameters() {
        val player = exoPlayer ?: return
        val speed = _playbackSpeed.value
        val pitch = _pitch.value
        player.playbackParameters = if (kotlin.math.abs(speed - 1f) < 0.01f && kotlin.math.abs(pitch - 1f) < 0.01f) {
            PlaybackParameters.DEFAULT
        } else {
            PlaybackParameters(speed, pitch)
        }
    }

    /** 应用内音量（0.0~1.0，独立于系统音量） */
    fun setVolume(vol: Float) {
        _volume.value = vol.coerceIn(0f, 1f)
        exoPlayer?.volume = _volume.value
    }

    // ========== Equalizer & Loudness ==========

    /** 均衡器是否处于用户主动开启状态（默认 false） */
    fun isEqualizerEnabled(): Boolean = equalizerDesiredEnabled

    /**
     * 将均衡器挂载到当前 ExoPlayer 音频会话（仅在用户主动开启时创建）。
     * 幂等：已挂载到同一会话时直接复用，不重复 new Equalizer。
     * 创建后先写入已保存的频段增益（默认全 0 dB 平直），再启用，避免系统默认预设/残留增益影响。
     */
    fun attachEqualizer(): Boolean {
        if (!equalizerDesiredEnabled) return false
        val sessionId = exoPlayer?.audioSessionId ?: return false
        if (sessionId <= 0) return false
        return try {
            val existing = equalizer
            if (existing != null && equalizerSessionId == sessionId) {
                existing.enabled = true
                return true
            }
            releaseEqualizer()
            val eq = Equalizer(0, sessionId)
            val range = eq.bandLevelRange
            val min = range[0].toInt()
            val max = range[1].toInt()
            for (i in 0 until eq.numberOfBands) {
                val idx = i.toShort()
                val levelMb = (equalizerBandLevels[idx]?.toInt() ?: 0).coerceIn(min, max)
                try { eq.setBandLevel(idx, levelMb.toShort()) } catch (_: Exception) {}
            }
            eq.enabled = true
            equalizer = eq
            equalizerSessionId = sessionId
            true
        } catch (_: Exception) {
            releaseEqualizer()
            false
        }
    }

    /** 用户显式开关均衡器；关闭时彻底释放 AudioEffect，避免系统音效链继续处理音频 */
    fun setEqualizerEnabled(enabled: Boolean) {
        equalizerDesiredEnabled = enabled
        try {
            if (enabled) {
                attachEqualizer()
            } else {
                releaseEqualizer()
            }
        } catch (_: Exception) {}
    }

    fun setEqualizerBandLevel(band: Int, levelMb: Int) {
        val idx = band.toShort()
        equalizerBandLevels[idx] = levelMb.toShort()
        try { equalizer?.setBandLevel(idx, levelMb.toShort()) } catch (_: Exception) {}
    }

    fun getEqualizerBands(): List<Triple<Int, Int, Int>> {
        val eq = equalizer ?: return emptyList()
        return try {
            (0 until eq.numberOfBands).map { i ->
                Triple(i, eq.getCenterFreq(i.toShort()) / 1000, eq.getBandLevel(i.toShort()).toInt())
            }
        } catch (_: Exception) { emptyList() }
    }

    /** 已保存的频段增益（未挂载 Equalizer 时用于面板回显） */
    fun getStoredEqualizerBandLevels(): Map<Int, Int> =
        equalizerBandLevels.mapKeys { it.key.toInt() }.mapValues { it.value.toInt() }

    fun setLoudnessGain(gainMb: Int) {
        try {
            val sessionId = exoPlayer?.audioSessionId ?: return
            if (sessionId <= 0) return
            if (loudnessEnhancer == null) loudnessEnhancer = LoudnessEnhancer(sessionId)
            loudnessEnhancer?.setTargetGain(gainMb)
            loudnessEnhancer?.enabled = gainMb > 0
        } catch (_: Exception) {}
    }

    private fun releaseEqualizer() {
        try { equalizer?.enabled = false; equalizer?.release() } catch (_: Exception) {}
        equalizer = null
        equalizerSessionId = -1
    }

    private fun releaseLoudnessEnhancer() {
        try { loudnessEnhancer?.enabled = false; loudnessEnhancer?.release() } catch (_: Exception) {}
        loudnessEnhancer = null
    }

    // ========== Notification & MediaSession ==========

    private fun startNotificationUpdates() {
        notificationJob?.cancel()
        notificationJob = scope.launch {
            // 只监听 歌曲/播放状态/歌词行 变化：播放位置每 250ms 轮询变化时
            // 不再重建通知/MediaSession 元数据（此前每秒 4 次 notify + startForeground，
            // 在 MIUI 上是播放时动画卡顿的主因）。
            combine(_currentSong, _isPlaying, _currentLyricLine) { song, playing, line ->
                Triple(song, playing, line)
            }.distinctUntilChanged().collect { (song, playing, _) ->
                updateMediaSession(song, playing, _currentPosition.value)
            }
        }
        // 播放位置：仅 1Hz 同步 MediaSession 播放状态（锁屏/车机进度条用），不重建通知。
        positionSyncJob?.cancel()
        positionSyncJob = scope.launch {
            var lastSynced = -1L
            while (isActive) {
                delay(1000)
                val pos = _currentPosition.value
                // 播放中每秒同步；暂停时仅在位置被 seek 改变后补一次
                if (_isPlaying.value || pos != lastSynced) {
                    syncPlaybackState(pos)
                    lastSynced = pos
                }
            }
        }
    }

    /** 仅更新 MediaSession 播放状态（锁屏进度），不触碰通知/元数据 */
    private fun syncPlaybackState(position: Long) {
        val session = mediaSession ?: return
        session.setPlaybackState(PlaybackStateCompat.Builder()
            .setState(if (_isPlaying.value) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED, position, _playbackSpeed.value)
            .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                PlaybackStateCompat.ACTION_STOP or PlaybackStateCompat.ACTION_SEEK_TO)
            .build())
    }

    private fun updateMediaSession(song: Music?, playing: Boolean, position: Long) {
        val session = mediaSession ?: return
        // 如果当前有歌词行，用歌词作为标题；否则用歌曲名
        val lyricLine = _currentLyricLine.value
        val displayTitle = if (lyricLine.isNotBlank()) lyricLine else (song?.title ?: "BiliMusic")
        val metaBuilder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, displayTitle)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, song?.artist ?: "")
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, _duration.value)
        // 设置封面图
        if (coverBitmap != null) {
            metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, coverBitmap)
        }
        session.setMetadata(metaBuilder.build())
        syncPlaybackState(position)
        updateNotification(song, playing)
    }

    private var coverBitmap: android.graphics.Bitmap? = null

    // 缓存 PendingIntents 避免 FLAG_IMMUTABLE 创建多次
    private val playIntent by lazy { PendingIntent.getActivity(context, 1001,
        Intent(context, MainActivity::class.java).apply { action = "com.bilimusic.PLAY"; flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
    private val pauseIntent by lazy { PendingIntent.getActivity(context, 1002,
        Intent(context, MainActivity::class.java).apply { action = "com.bilimusic.PAUSE"; flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
    private val nextIntent by lazy { PendingIntent.getActivity(context, 1003,
        Intent(context, MainActivity::class.java).apply { action = "com.bilimusic.NEXT"; flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
    private val prevIntent by lazy { PendingIntent.getActivity(context, 1004,
        Intent(context, MainActivity::class.java).apply { action = "com.bilimusic.PREV"; flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }

    private fun updateNotification(song: Music?, playing: Boolean) {
        val session = mediaSession ?: return
        val lyricLine = _currentLyricLine.value
        val displayTitle = if (lyricLine.isNotBlank()) lyricLine else (song?.title ?: "BiliMusic")
        val contentIntent = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        if (song?.coverUrl != null && coverBitmap == null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val conn = java.net.URL(song.coverUrl).openConnection() as java.net.HttpURLConnection
                    conn.setRequestProperty("Referer", "https://www.bilibili.com/")
                    conn.setRequestProperty("User-Agent", "Mozilla/5.0")
                    conn.connectTimeout = 5000; conn.readTimeout = 5000
                    val input = conn.inputStream
                    coverBitmap = android.graphics.BitmapFactory.decodeStream(input)
                    input.close(); conn.disconnect()
                    withContext(Dispatchers.Main) { updateNotification(song, playing) }
                } catch (_: Exception) { coverBitmap = null }
            }
        }

        val notification = NotificationCompat.Builder(context, "playback")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(displayTitle)
            .setContentText(song?.artist ?: "")
            .setContentIntent(contentIntent)
            .setOngoing(true).setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setStyle(MediaStyle()
                .setMediaSession(session.sessionToken)
                .setShowActionsInCompactView(0, 1, 2)
                .setShowCancelButton(true))
            .addAction(android.R.drawable.ic_media_previous, "上一首", prevIntent)
            .addAction(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "暂停" else "播放", if (playing) pauseIntent else playIntent)
            .addAction(android.R.drawable.ic_media_next, "下一首", nextIntent)
            .apply { if (coverBitmap != null) setLargeIcon(coverBitmap) }
            .build()

        notificationManager?.notify(NOTIFICATION_ID, notification)
        // 同步更新前台服务通知（后台播放保活）
        MusicService.update(context, notification)
    }

    private fun releaseExoPlayer() {
        try { exoPlayer?.stop(); exoPlayer?.release() } catch (_: Exception) {}
        exoPlayer = null
    }

    fun getMediaSessionToken(): MediaSessionCompat.Token? = mediaSession?.sessionToken
}
