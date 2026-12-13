package com.bilimusic.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 音乐来源
 */
enum class MusicSource(val label: String) {
    BILIBILI("哔哩哔哩"),
    NETEASE("网易云"),
    LOCAL("本地"),
    QQMUSIC("QQ音乐"),
    KUGOU("酷狗"),
    QISHUI("汽水");

    /** 网络音源（可在线搜索/取流），LOCAL 除外 */
    val isRemote: Boolean get() = this != LOCAL

    companion object {
        fun fromKey(key: String?): MusicSource = when (key?.uppercase()) {
            "NETEASE" -> NETEASE
            "LOCAL" -> LOCAL
            "QQMUSIC", "QQ" -> QQMUSIC
            "KUGOU", "KG" -> KUGOU
            "QISHUI", "QS" -> QISHUI
            else -> BILIBILI
        }

        /** 迁移自桌面端的 6 源顺序，用于 UI 列表排序 */
        val ordered: List<MusicSource> = listOf(BILIBILI, NETEASE, QQMUSIC, KUGOU, QISHUI, LOCAL)
    }
}

/**
 * 音乐实体 - 表示一首歌曲/音频
 */
@Entity(tableName = "music")
data class Music(
    @PrimaryKey
    val id: String,
    val title: String,
    val artist: String = "",
    val coverUrl: String? = null,
    val duration: Long = 0L,
    val url: String? = null,
    val bvid: String? = null,
    val page: Int = 1,
    val isLocal: Boolean = false,
    val localPath: String? = null,
    val source: String = "BILIBILI",  // BILIBILI, NETEASE, LOCAL
    val neteaseId: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    // ===== v7 新增：对齐桌面端 Song 模型（多音源字段） =====
    val album: String? = null,
    val vipOnly: Boolean = false,
    /** 换源后是否保留原曲的封面/标题/歌词（桌面 keepMeta） */
    val keepMeta: Boolean = false,
    val qqMid: String? = null,
    val qqId: Long? = null,
    val kugouHash: String? = null,
    val kugouMixId: String? = null,
    val kugouAlbumId: String? = null,
    val qishuiId: String? = null,
    val favCount: Int? = null,
    /** 该曲目的逐字/逐行歌词是否已做过时间轴 sanity 校验（桌面 lyricSanity） */
    val lyricChecked: Boolean = false,
    /** 收藏标记（v8 新增）：收藏与「曲目在库」解耦，取消收藏不会删除曲目 */
    @ColumnInfo(name = "favorite")
    val isFavorite: Boolean = false
) {
    val musicSource: MusicSource get() = MusicSource.fromKey(source)
}

/**
 * 歌单实体
 */
@Entity(tableName = "playlist")
data class Playlist(
    @PrimaryKey
    val id: String = java.util.UUID.randomUUID().toString(),
    val name: String,
    val description: String = "",
    val coverUrl: String? = null,
    val coverColor: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val songCount: Int = 0,
    val favoriteFolderId: Long? = null,
    val favoriteFolderName: String? = null,
    val neteasePlaylistId: Long? = null,
    // ===== v7 新增：多平台远端歌单与增量同步快照 =====
    val qqPlaylistId: String? = null,
    val kugouPlaylistId: String? = null,
    val qishuiPlaylistId: String? = null,
    /** 上次同步时远端曲目 id 快照（逗号分隔），增量同步基准（桌面 syncedIds） */
    val syncedIds: String = "",
    /** 网络导入来源平台标识，如 NETEASE / QQMUSIC / KUGOU */
    val sourcePlatform: String? = null,
    /** 远端歌单 id（跨平台统一存放，便于二次同步） */
    val sourceId: String? = null,
    /** 列表隐藏但不删除（桌面 hidden） */
    val hidden: Boolean = false,
    /** 是否为 B 站播放记录歌单 */
    val biliHistory: Boolean = false
)

/**
 * 歌单-歌曲关联
 */
@Entity(
    tableName = "playlist_song",
    primaryKeys = ["playlistId", "songId"]
)
data class PlaylistSong(
    val playlistId: String,
    val songId: String,
    val order: Int = 0,
    val addedAt: Long = System.currentTimeMillis()
)

/**
 * 搜索历史
 */
@Entity(tableName = "search_history")
data class SearchHistory(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val query: String,
    val searchedAt: Long = System.currentTimeMillis()
)

/**
 * 下载任务状态
 */
enum class DownloadStatus {
    PENDING,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    ERROR
}

/**
 * 下载任务
 */
@Entity(tableName = "download_task")
data class DownloadTask(
    @PrimaryKey
    val id: String,
    val musicId: String,
    val title: String,
    val artist: String,
    val coverUrl: String?,
    val url: String,
    val totalBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val status: DownloadStatus = DownloadStatus.PENDING,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val localFilePath: String? = null
)

/**
 * 已下载歌曲（持久标记，独立于下载记录 download_task）
 * 清除下载记录不影响此表，保证全局"已下载"勾和"已下载"歌单在清除后仍保留。
 */
@Entity(tableName = "downloaded_song")
data class DownloadedSong(
    @PrimaryKey
    val songId: String,
    val title: String,
    val artist: String,
    val coverUrl: String?,
    val url: String?,
    val bvid: String?,
    val neteaseId: Long = 0L,
    val source: String = "BILIBILI",
    val duration: Long = 0L,
    val downloadedAt: Long = System.currentTimeMillis()
)

/**
 * 哔哩哔哩视频信息（API响应模型）
 */
data class BilibiliVideo(
    val bvid: String,
    val title: String,
    val author: String,
    val coverUrl: String,
    val duration: Long,
    val playUrl: String? = null
)

/**
 * 哔哩哔哩收藏夹
 */
data class BilibiliFavoriteFolder(
    val id: Long,
    val title: String,
    val coverUrl: String?,
    val songCount: Int
)

/**
 * 播放模式
 */
enum class PlayMode {
    LOOP,
    SHUFFLE,
    SINGLE
}

/**
 * 最近播放记录
 */
@Entity(tableName = "recent_play")
data class RecentPlay(
    @PrimaryKey
    val id: String,
    val title: String,
    val artist: String = "",
    val coverUrl: String? = null,
    val duration: Long = 0L,
    val source: String = "BILIBILI",
    val url: String? = null,
    val bvid: String? = null,
    val neteaseId: Long = 0L,
    val playedAt: Long = System.currentTimeMillis()
)

/**
 * 主题色模式
 */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

/**
 * 进度条样式
 */
enum class ProgressBarStyle(val displayName: String) {
    LINEAR("线性")
}

/**
 * 定时关闭选项
 */
data class SleepTimer(
    val remainingMillis: Long,
    val startTime: Long = System.currentTimeMillis()
)
