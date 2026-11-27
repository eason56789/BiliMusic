package com.bilimusic.data.download

import android.content.Context
import android.util.Log
import com.bilimusic.data.model.DownloadStatus
import com.bilimusic.data.model.DownloadTask
import com.bilimusic.data.model.DownloadedSong
import com.bilimusic.data.repository.MusicRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** 单个下载任务的实时进度 */
data class DownloadProgress(
    val taskId: String,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val speedBytesPerSec: Double = 0.0,
    val etaSeconds: Long = 0
)

/**
 * 应用级下载引擎（@Singleton，随进程存活）。
 *
 * 此前下载逻辑整体放在 DownloadsViewModel 的 init 里：只有进入"下载管理"界面时
 * ViewModel 才被创建，其它界面（搜索/播放器/歌单）入队的 PENDING 任务会一直躺着，
 * 直到用户打开下载页才开始下载。现在引擎提升为单例并由 BiliMusicApp 在启动时注入，
 * 监听数据库任务流，任何界面入队的 PENDING 任务都会立即开始下载。
 */
@Singleton
class DownloadEngine @Inject constructor(
    private val repository: MusicRepository,
    private val preferences: com.bilimusic.data.preferences.AppPreferences,
    @ApplicationContext private val context: Context
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    val progress: StateFlow<Map<String, DownloadProgress>> = _downloadProgress.asStateFlow()

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .addHeader("Referer", "https://www.bilibili.com/")
                .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .build()
            chain.proceed(request)
        }
        .build()

    private val activeDownloads = ConcurrentHashMap<String, Job>()

    init {
        scope.launch {
            repository.getAllDownloadTasks().collect { tasks ->
                _tasks.value = tasks
            }
        }
        // 启动恢复：应用启动时自动开始上次遗留的未完成任务（与原先"打开下载页才恢复"的行为一致）
        scope.launch {
            try {
                val initial = repository.getAllDownloadTasks().first()
                initial.filter { it.status == DownloadStatus.PENDING || it.status == DownloadStatus.ERROR }
                    .forEach { startDownload(it) }
            } catch (_: Exception) {}
        }
        // 持续监听：任何界面新入队的 PENDING 任务立即开始（核心修复点）
        scope.launch {
            repository.getAllDownloadTasks().collect { tasks ->
                tasks.filter { it.status == DownloadStatus.PENDING }
                    .forEach { startDownload(it) }
            }
        }
    }

    fun startDownload(task: DownloadTask) {
        if (activeDownloads.containsKey(task.id)) return
        // LAZY + putIfAbsent + start：保证并发调用下同一任务只会启动一次
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                _isProcessing.value = true
                repository.updateDownloadTaskStatus(task.id, DownloadStatus.DOWNLOADING)

                var currentTask = task
                if (task.totalBytes == 0L) {
                    val headRequest = Request.Builder().url(task.url).head().build()
                    val headResponse = client.newCall(headRequest).execute()
                    val contentLength = headResponse.body?.contentLength() ?: 0L
                    if (contentLength > 0) {
                        currentTask = task.copy(totalBytes = contentLength)
                        repository.updateDownloadTask(currentTask)
                    }
                    headResponse.close()
                }

                // 强制获取纯音频DASH URL（fnval=80，仅下载音频流）
                var downloadUrl = task.url
                if (task.musicId.startsWith("BV") || task.musicId.length >= 10) {
                    try {
                        val bvid = com.bilimusic.data.api.BilibiliApiClient.bvidFromSongId(task.musicId)
                        val part = Regex("_p(\\d+)$").find(task.musicId)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                        val detail = com.bilimusic.data.api.BilibiliApiClient.getVideoDetail(bvid)
                        val cid = if (part > 1) com.bilimusic.data.api.BilibiliApiClient.getCidForPage(bvid, part)
                                  else detail?.cid ?: 0L
                        if (cid > 0) {
                            val audioOnly = com.bilimusic.data.api.BilibiliApiClient.getDownloadAudioUrl(bvid, cid)
                            if (audioOnly != null) {
                                downloadUrl = audioOnly
                                Log.d("DownloadEngine", "Got DASH audio URL for download (part=$part)")
                            }
                        }
                    } catch (_: Exception) {}
                }

                // 使用 MediaStore 写入（兼容 Android 10+ scoped storage）
                val safeName = task.title.replace(Regex("[/\\\\:*?\"<>|]"), "_").take(100)
                val contentValues = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Audio.Media.DISPLAY_NAME, "${safeName}.m4a")
                    put(android.provider.MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                    put(android.provider.MediaStore.Audio.Media.IS_MUSIC, 1)
                    put(android.provider.MediaStore.Audio.Media.TITLE, task.title)
                    put(android.provider.MediaStore.Audio.Media.ARTIST, task.artist)
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        put(android.provider.MediaStore.Audio.Media.IS_PENDING, 1)
                    }
                }
                val collection = android.provider.MediaStore.Audio.Media.getContentUri(
                    android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY
                )
                val fileUri = context.contentResolver.insert(collection, contentValues)
                    ?: throw Exception("无法创建媒体文件")

                Log.d("DownloadEngine", "Download URL: ${downloadUrl.take(80)}...")
                val request = Request.Builder().url(downloadUrl).build()
                val response = client.newCall(request).execute()
                val body = response.body ?: throw Exception("下载响应为空")

                val totalBytes = body.contentLength().coerceAtLeast(1)
                val inputStream = body.byteStream()
                val outputStream = context.contentResolver.openOutputStream(fileUri)
                    ?: throw Exception("无法打开输出流")

                val buffer = ByteArray(8192)
                var downloaded = 0L
                var lastUpdateTime = System.currentTimeMillis()
                var bytesSinceLastUpdate = 0L

                inputStream.use { input ->
                    outputStream.use { output ->
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            // Check if paused
                            val currentTaskState = repository.getDownloadTaskById(task.id) ?: break
                            if (currentTaskState.status == DownloadStatus.PAUSED) break
                            if (!isActive) break

                            output.write(buffer, 0, bytesRead)
                            downloaded += bytesRead
                            bytesSinceLastUpdate += bytesRead

                            val now = System.currentTimeMillis()
                            val elapsed = now - lastUpdateTime

                            // Update progress every 500ms
                            if (elapsed >= 500) {
                                val speed = if (elapsed > 0) {
                                    bytesSinceLastUpdate.toDouble() / elapsed * 1000
                                } else 0.0

                                val remaining = if (speed > 0) {
                                    ((totalBytes - downloaded) / speed).toLong()
                                } else 0L

                                _downloadProgress.update {
                                    it + (task.id to DownloadProgress(
                                        taskId = task.id,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        speedBytesPerSec = speed,
                                        etaSeconds = remaining
                                    ))
                                }

                                // Update database every 1 second
                                if (now - lastUpdateTime >= 1000) {
                                    repository.updateDownloadTask(
                                        currentTask.copy(
                                            downloadedBytes = downloaded,
                                            totalBytes = totalBytes,
                                            status = DownloadStatus.DOWNLOADING
                                        )
                                    )
                                    lastUpdateTime = now
                                    bytesSinceLastUpdate = 0
                                }
                            }
                        }
                    }
                }

                response.close()

                if (downloaded >= totalBytes * 0.95) {
                    // Download complete — finalize MediaStore entry
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        contentValues.clear()
                        contentValues.put(android.provider.MediaStore.Audio.Media.IS_PENDING, 0)
                        context.contentResolver.update(fileUri, contentValues, null, null)
                    }

                    repository.updateDownloadTask(
                        currentTask.copy(
                            downloadedBytes = downloaded,
                            totalBytes = totalBytes,
                            status = DownloadStatus.COMPLETED,
                            completedAt = System.currentTimeMillis(),
                            localFilePath = fileUri.toString()
                        )
                    )
                    // 写入持久化的"已下载"标记（独立于下载记录，清除下载记录后仍保留）
                    repository.addDownloadedSong(
                        DownloadedSong(
                            songId = currentTask.musicId,
                            title = currentTask.title,
                            artist = currentTask.artist,
                            coverUrl = currentTask.coverUrl,
                            url = fileUri.toString(),
                            bvid = currentTask.musicId.takeIf { !it.startsWith("netease_") },
                            neteaseId = currentTask.musicId.removePrefix("netease_").toLongOrNull() ?: 0L,
                            source = if (currentTask.musicId.startsWith("netease_")) "NETEASE" else "BILIBILI",
                            duration = 0L
                        )
                    )
                    // 下载歌词（保存为 .lrc 文件）
                    downloadLyricsForTask(currentTask, fileUri)
                    _downloadProgress.update { it + (task.id to DownloadProgress(
                        taskId = task.id,
                        downloadedBytes = totalBytes,
                        totalBytes = totalBytes,
                        speedBytesPerSec = 0.0
                    )) }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                repository.updateDownloadTaskStatus(task.id, DownloadStatus.ERROR)
                repository.updateDownloadTask(
                    task.copy(
                        status = DownloadStatus.ERROR,
                        errorMessage = e.message
                    )
                )
            } finally {
                activeDownloads.remove(task.id)
                _isProcessing.value = activeDownloads.isNotEmpty()
            }
        }

        val existing = activeDownloads.putIfAbsent(task.id, job)
        if (existing != null) return
        job.start()
    }

    fun pauseDownload(taskId: String) {
        scope.launch {
            activeDownloads[taskId]?.cancel()
            activeDownloads.remove(taskId)
            repository.updateDownloadTaskStatus(taskId, DownloadStatus.PAUSED)
        }
    }

    fun resumeDownload(taskId: String) {
        scope.launch {
            val task = repository.getDownloadTaskById(taskId) ?: return@launch
            startDownload(task)
        }
    }

    fun deleteDownload(taskId: String) {
        scope.launch {
            activeDownloads[taskId]?.cancel()
            activeDownloads.remove(taskId)
            repository.deleteDownloadTaskById(taskId)
            _downloadProgress.update { it - taskId }
        }
    }

    fun startAll() {
        scope.launch {
            _tasks.value
                .filter { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.PENDING || it.status == DownloadStatus.ERROR }
                .forEach { startDownload(it) }
        }
    }

    fun pauseAll() {
        activeDownloads.keys.toList().forEach { taskId ->
            activeDownloads[taskId]?.cancel()
            activeDownloads.remove(taskId)
        }
        scope.launch {
            _tasks.value
                .filter { it.status == DownloadStatus.DOWNLOADING }
                .forEach { repository.updateDownloadTaskStatus(it.id, DownloadStatus.PAUSED) }
        }
    }

    fun deleteAll() {
        activeDownloads.keys.toList().forEach { taskId ->
            activeDownloads[taskId]?.cancel()
            activeDownloads.remove(taskId)
        }
        scope.launch {
            repository.clearAllDownloadTasks()
            _downloadProgress.update { emptyMap() }
        }
    }

    fun clearCompleted() {
        scope.launch {
            _tasks.value
                .filter { it.status == DownloadStatus.COMPLETED }
                .forEach { repository.deleteDownloadTask(it) }
        }
    }

    fun deleteTaskAndFile(taskId: String) {
        scope.launch {
            try {
                val task = repository.getDownloadTaskById(taskId)
                if (task?.localFilePath != null) {
                    val path = task.localFilePath
                    if (path.startsWith("content://")) {
                        try {
                            context.contentResolver.delete(android.net.Uri.parse(path), null, null)
                        } catch (_: Exception) {}
                    } else {
                        val file = File(path)
                        if (file.exists()) file.delete()
                        val lrcFile = File(file.parentFile, file.nameWithoutExtension + ".lrc")
                        if (lrcFile.exists()) lrcFile.delete()
                    }
                }
                activeDownloads[taskId]?.cancel()
                activeDownloads.remove(taskId)
                repository.deleteDownloadTaskById(taskId)
                _downloadProgress.update { it - taskId }
            } catch (_: Exception) {}
        }
    }

    /** 下载完成后获取歌词并保存为 .lrc 文件（存到应用内部） */
    private suspend fun downloadLyricsForTask(task: DownloadTask, fileUri: android.net.Uri) {
        try {
            val lrcContent: String? = if (task.musicId.startsWith("netease_")) {
                val neteaseId = task.musicId.removePrefix("netease_").toLongOrNull() ?: return
                val resp = com.bilimusic.data.api.netease.NeteaseApiClient.getLyricNew(neteaseId)
                val root = org.json.JSONObject(resp)
                // 只存 lrc 原文（保持本地文件为干净的单语言 LRC，供播放器离线优先加载）
                val lrc = root.optJSONObject("lrc")?.optString("lyric", "") ?: ""
                lrc.ifBlank { null }
            } else {
                // 分P歌曲 id 形如 "BV..._p2"，先剥离后缀得到 bvid
                val bvid = com.bilimusic.data.api.BilibiliApiClient.bvidFromSongId(task.musicId)
                val part = Regex("_p(\\d+)$").find(task.musicId)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                val detail = com.bilimusic.data.api.BilibiliApiClient.getVideoDetail(bvid) ?: return
                val cid = if (part > 1) com.bilimusic.data.api.BilibiliApiClient.getCidForPage(bvid, part) else detail.cid
                val subtitles = com.bilimusic.data.api.BilibiliApiClient.getVideoSubtitles(bvid, cid, detail.aid)
                val sub = subtitles.firstOrNull { it.lan.contains("zh", ignoreCase = true) || it.lan.contains("ai-zh", ignoreCase = true) }
                    ?: subtitles.firstOrNull { it.lan.contains("en", ignoreCase = true) }
                    ?: subtitles.firstOrNull()
                if (sub == null || sub.subtitleUrl.isBlank()) return
                val lines = com.bilimusic.data.api.BilibiliApiClient.fetchSubtitleContent(sub.subtitleUrl)
                if (lines.isEmpty()) return
                lines.joinToString("\n") { line ->
                    val totalSecs = line.timeMs / 1000
                    val mm = (totalSecs / 60).toInt()
                    val ss = (totalSecs % 60).toInt()
                    val cs = (line.timeMs % 1000) / 10
                    "[%02d:%02d.%02d]%s".format(mm, ss, cs, line.text)
                }
            }

            if (lrcContent.isNullOrBlank()) return

            // 歌词保存到应用内部文件目录（文件名带 songId，与缓存歌词规则一致，避免同名覆盖）
            val lrcDir = java.io.File(context.filesDir, "lyrics")
            if (!lrcDir.exists()) lrcDir.mkdirs()
            val safeName = task.title.replace(Regex("[/\\\\:*?\"<>|]"), "_").take(100)
            val lrcFile = java.io.File(lrcDir, "${safeName}_${task.musicId.take(8)}.lrc")
            lrcFile.writeText(lrcContent)
            Log.d("DownloadEngine", "Lyrics saved: ${lrcFile.absolutePath} (${lrcContent.length} chars)")
        } catch (e: Exception) {
            Log.w("DownloadEngine", "Failed to download lyrics: ${e.message}")
        }
    }
}
