package com.bilimusic.ui.screens.downloads

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bilimusic.data.download.DownloadEngine
import com.bilimusic.data.download.DownloadProgress
import com.bilimusic.data.model.*
import com.bilimusic.data.repository.MusicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DownloadsUiState(
    val downloadTasks: List<DownloadTask> = emptyList(),
    val activeCount: Int = 0,
    val isProcessing: Boolean = false,
    val error: String? = null
)

/**
 * 下载管理 ViewModel（薄委托层）。
 *
 * 下载调度与执行全部在 app 级 [DownloadEngine] 单例中进行（BiliMusicApp 启动即监听
 * PENDING 任务），本类只负责把引擎状态映射成 UI 状态，以及播放/分享等界面动作。
 */
@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val repository: MusicRepository,
    private val musicPlayer: com.bilimusic.player.MusicPlayer,
    private val preferences: com.bilimusic.data.preferences.AppPreferences,
    @ApplicationContext private val context: Context,
    private val downloadEngine: DownloadEngine
) : ViewModel() {

    private val _error = MutableStateFlow<String?>(null)

    val uiState: StateFlow<DownloadsUiState> = combine(
        repository.getAllDownloadTasks(),
        repository.getActiveDownloadCount(),
        downloadEngine.isProcessing,
        _error
    ) { tasks, count, processing, error ->
        DownloadsUiState(
            downloadTasks = tasks,
            activeCount = count,
            isProcessing = processing,
            error = error
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DownloadsUiState())

    val downloadProgress: StateFlow<Map<String, DownloadProgress>> = downloadEngine.progress

    fun playDownloadedTask(task: DownloadTask) {
        if (task.status != DownloadStatus.COMPLETED) return
        viewModelScope.launch {
            try {
                val filePath = task.localFilePath
                if (filePath != null) {
                    // localFilePath 是 content:// URI，Media3 可以直接播放
                    val music = Music(
                        id = task.musicId,
                        title = task.title,
                        artist = task.artist,
                        coverUrl = task.coverUrl,
                        url = filePath,
                        isLocal = true,
                        localPath = filePath,
                        source = "LOCAL"
                    )
                    musicPlayer.playSong(music, listOf(music))
                }
            } catch (e: Exception) {
                _error.value = "播放失败: ${e.localizedMessage}"
            }
        }
    }

    fun startDownload(task: DownloadTask) = downloadEngine.startDownload(task)
    fun pauseDownload(taskId: String) = downloadEngine.pauseDownload(taskId)
    fun resumeDownload(taskId: String) = downloadEngine.resumeDownload(taskId)
    fun deleteDownload(taskId: String) = downloadEngine.deleteDownload(taskId)
    fun startAll() = downloadEngine.startAll()
    fun pauseAll() = downloadEngine.pauseAll()
    fun deleteAll() = downloadEngine.deleteAll()
    fun clearCompleted() = downloadEngine.clearCompleted()
    fun deleteTaskAndFile(taskId: String) = downloadEngine.deleteTaskAndFile(taskId)

    fun getShareText(task: DownloadTask): String {
        return if (task.musicId.startsWith("netease_")) {
            "【${task.title}】- ${task.artist}\nhttps://music.163.com/song?id=${task.musicId.removePrefix("netease_")}"
        } else {
            "【${task.title}】- ${task.artist}\nhttps://www.bilibili.com/video/${task.musicId}"
        }
    }

    fun shareFile(task: DownloadTask) {
        try {
            val path = task.localFilePath ?: return
            // 先把源文件拷贝到缓存目录，再用 FileProvider 分享。
            // 直接分享 MediaStore content:// URI 常被外部 App 拒绝（IS_PENDING 残留/隐藏条目），
            // 缓存文件 + FileProvider 是稳定方案。
            val srcUri = android.net.Uri.parse(path)
            val safeName = task.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "audio" }
            // 从 MediaStore 读真实扩展名
            var ext = ".m4a"
            try {
                context.contentResolver.query(srcUri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val name = c.getString(0) ?: ""
                        val dot = name.lastIndexOf('.')
                        if (dot >= 0) ext = name.substring(dot)
                    }
                }
            } catch (_: Exception) {}
            val cacheFile = java.io.File(context.cacheDir, "share_${System.currentTimeMillis()}_$safeName$ext")
            context.contentResolver.openInputStream(srcUri)?.use { input ->
                cacheFile.outputStream().use { output -> input.copyTo(output) }
            } ?: return
            val uri = androidx.core.content.FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", cacheFile
            )
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "audio/*"
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            // createChooser 返回新 Intent，可能丢失原始 flags，必须给 chooser 也加 NEW_TASK
            val chooser = android.content.Intent.createChooser(intent, "分享音频")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (e: Exception) {
            android.util.Log.e("DownloadsVM", "shareFile failed", e)
            _error.value = "分享失败: ${e.message}"
        }
    }

    fun clearError() {
        _error.value = null
    }
}
