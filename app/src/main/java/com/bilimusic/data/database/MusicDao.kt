package com.bilimusic.data.database

import androidx.room.*
import com.bilimusic.data.model.*
import kotlinx.coroutines.flow.Flow

@Dao
interface MusicDao {

    // ===== Music =====
    @Query("SELECT * FROM music ORDER BY addedAt DESC")
    fun getAllMusic(): Flow<List<Music>>

    @Query("SELECT * FROM music WHERE id = :id")
    suspend fun getMusicById(id: String): Music?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMusic(music: Music)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMusicList(musicList: List<Music>)

    @Delete
    suspend fun deleteMusic(music: Music)

    @Query("DELETE FROM music WHERE id = :id")
    suspend fun deleteMusicById(id: String)

    @Query("SELECT * FROM music WHERE title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%'")
    fun searchMusic(query: String): Flow<List<Music>>

    // ===== Favorite（v8：独立收藏标记） =====
    @Query("SELECT * FROM music WHERE favorite = 1 ORDER BY addedAt DESC")
    fun getFavoriteSongs(): Flow<List<Music>>

    @Query("UPDATE music SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("SELECT favorite FROM music WHERE id = :id")
    suspend fun isFavorite(id: String): Boolean?

    // ===== Playlist =====
    @Query("SELECT * FROM playlist ORDER BY updatedAt DESC")
    fun getAllPlaylists(): Flow<List<Playlist>>

    @Query("SELECT * FROM playlist ORDER BY updatedAt DESC")
    suspend fun getAllPlaylistsOnce(): List<Playlist>

    // 按歌曲 id 查所在歌单（歌曲详情用）
    @Query("SELECT p.* FROM playlist p INNER JOIN playlist_song ps ON p.id = ps.playlistId WHERE ps.songId = :songId ORDER BY p.updatedAt DESC")
    suspend fun getPlaylistsForSong(songId: String): List<Playlist>

    @Query("SELECT * FROM playlist WHERE id = :id")
    suspend fun getPlaylistById(id: String): Playlist?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: Playlist)

    @Update
    suspend fun updatePlaylist(playlist: Playlist)

    @Delete
    suspend fun deletePlaylist(playlist: Playlist)

    @Query("DELETE FROM playlist WHERE id = :id")
    suspend fun deletePlaylistById(id: String)

    @Query("UPDATE playlist SET songCount = (SELECT COUNT(*) FROM playlist_song WHERE playlistId = :playlistId), updatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun updatePlaylistSongCount(playlistId: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE playlist SET songCount = (SELECT COUNT(*) FROM playlist_song WHERE playlistId = playlist.id)")
    suspend fun fixAllPlaylistCounts()

    // ===== Playlist-Song =====
    @Query("SELECT m.* FROM music m INNER JOIN playlist_song ps ON m.id = ps.songId WHERE ps.playlistId = :playlistId ORDER BY ps.`order` ASC")
    fun getSongsInPlaylist(playlistId: String): Flow<List<Music>>

    @Query("SELECT m.* FROM music m INNER JOIN playlist_song ps ON m.id = ps.songId WHERE ps.playlistId = :playlistId ORDER BY ps.`order` ASC")
    suspend fun getSongsInPlaylistOnce(playlistId: String): List<Music>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSongToPlaylist(playlistSong: PlaylistSong)

    @Delete
    suspend fun removeSongFromPlaylist(playlistSong: PlaylistSong)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSongsToPlaylist(songs: List<PlaylistSong>)

    @Query("DELETE FROM playlist_song WHERE playlistId = :playlistId AND songId IN (:songIds)")
    suspend fun removeSongsFromPlaylistByIds(playlistId: String, songIds: List<String>)

    @Query("DELETE FROM playlist_song WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun removeSongFromPlaylistById(playlistId: String, songId: String)

    @Query("SELECT COUNT(*) FROM playlist_song WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun isSongInPlaylist(playlistId: String, songId: String): Int

    @Query("DELETE FROM playlist_song WHERE playlistId = :playlistId")
    suspend fun deleteAllPlaylistSongs(playlistId: String)

    // ===== Search History =====
    @Query("SELECT * FROM search_history ORDER BY searchedAt DESC LIMIT 20")
    fun getSearchHistory(): Flow<List<SearchHistory>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addSearchHistory(history: SearchHistory)

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()

    @Delete
    suspend fun deleteSearchHistoryItem(history: SearchHistory)

    @Query("DELETE FROM search_history WHERE id = :id")
    suspend fun deleteSearchHistoryById(id: Long)

    // ===== Download Task =====
    @Query("SELECT * FROM download_task ORDER BY createdAt DESC")
    fun getAllDownloadTasks(): Flow<List<DownloadTask>>

    @Query("SELECT * FROM download_task WHERE status = :status ORDER BY createdAt ASC")
    fun getDownloadTasksByStatus(status: DownloadStatus): Flow<List<DownloadTask>>

    @Query("SELECT * FROM download_task WHERE id = :id")
    suspend fun getDownloadTaskById(id: String): DownloadTask?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownloadTask(task: DownloadTask)

    @Update
    suspend fun updateDownloadTask(task: DownloadTask)

    @Delete
    suspend fun deleteDownloadTask(task: DownloadTask)

    @Query("DELETE FROM download_task WHERE id = :id")
    suspend fun deleteDownloadTaskById(id: String)

    @Query("DELETE FROM download_task")
    suspend fun clearAllDownloadTasks()

    @Query("UPDATE download_task SET status = :status WHERE id = :id")
    suspend fun updateDownloadTaskStatus(id: String, status: DownloadStatus)

    @Query("SELECT COUNT(*) FROM download_task WHERE status = :status")
    fun getDownloadTaskCount(status: DownloadStatus): Flow<Int>

    @Query("SELECT COUNT(*) FROM download_task WHERE status = 'DOWNLOADING' OR status = 'PENDING'")
    fun getActiveDownloadCount(): Flow<Int>

    // 已下载查询（供「已下载」歌单 + 下载勾标记）
    @Query("SELECT musicId FROM download_task WHERE status = 'COMPLETED'")
    fun getCompletedDownloadMusicIds(): Flow<List<String>>

    @Query("SELECT * FROM download_task WHERE status = 'COMPLETED' ORDER BY completedAt DESC")
    fun getCompletedDownloadTasks(): Flow<List<DownloadTask>>

    @Query("DELETE FROM download_task WHERE musicId = :musicId")
    suspend fun deleteDownloadTaskByMusicId(musicId: String)

    // ===== DownloadedSong（已下载标记，独立于 download_task）=====
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownloadedSong(song: DownloadedSong)

    @Query("SELECT * FROM downloaded_song WHERE source != 'CACHE' ORDER BY downloadedAt DESC")
    fun getDownloadedSongs(): Flow<List<DownloadedSong>>

    @Query("SELECT * FROM downloaded_song WHERE source = 'CACHE' ORDER BY downloadedAt DESC")
    fun getCachedSongs(): Flow<List<DownloadedSong>>

    @Query("SELECT songId FROM downloaded_song WHERE source != 'CACHE'")
    fun getDownloadedSongIds(): Flow<List<String>>

    @Query("SELECT songId FROM downloaded_song WHERE source = 'CACHE'")
    fun getCachedSongIds(): Flow<List<String>>

    @Query("SELECT * FROM downloaded_song WHERE source != 'CACHE'")
    suspend fun getDownloadedSongsOnce(): List<DownloadedSong>

    @Query("SELECT * FROM downloaded_song WHERE source = 'CACHE'")
    suspend fun getCachedSongsOnce(): List<DownloadedSong>

    // 全量本地音频映射（手动下载 + 自动缓存）：播放时"本地优先"用
    @Query("SELECT * FROM downloaded_song")
    fun getAllDownloadedSongsFlow(): Flow<List<DownloadedSong>>

    @Query("DELETE FROM downloaded_song WHERE songId = :songId")
    suspend fun deleteDownloadedSong(songId: String)

    @Query("DELETE FROM downloaded_song")
    suspend fun clearDownloadedSongs()

    @Query("DELETE FROM downloaded_song WHERE source = 'CACHE'")
    suspend fun clearCachedSongs()

    // ===== Recent Play =====
    @Query("SELECT * FROM recent_play ORDER BY playedAt DESC LIMIT :limit")
    fun getRecentPlays(limit: Int = 100): Flow<List<RecentPlay>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addRecentPlay(play: RecentPlay)

    @Query("DELETE FROM recent_play WHERE playedAt NOT IN (SELECT playedAt FROM recent_play ORDER BY playedAt DESC LIMIT :limit)")
    suspend fun trimRecentPlays(limit: Int = 100)

    @Query("DELETE FROM recent_play")
    suspend fun clearRecentPlays()

    @Query("DELETE FROM recent_play WHERE id = :songId")
    suspend fun removeRecentPlayById(songId: String)

    // ===== Local Music =====
    @Query("SELECT * FROM music WHERE isLocal = 1 ORDER BY addedAt DESC")
    fun getLocalMusic(): Flow<List<Music>>

    // ===== v7：多音源 / 歌词偏移 / 同步快照 =====

    @Query("SELECT * FROM music WHERE source = :source ORDER BY addedAt DESC")
    fun getMusicBySource(source: String): Flow<List<Music>>

    @Query("UPDATE music SET url = :url WHERE id = :id")
    suspend fun updateMusicUrl(id: String, url: String?)

    @Query("UPDATE music SET keepMeta = :keepMeta, vipOnly = :vipOnly WHERE id = :id")
    suspend fun updateMusicMetaFlags(id: String, keepMeta: Boolean, vipOnly: Boolean)

    @Query("UPDATE music SET lyricChecked = :checked WHERE id = :id")
    suspend fun updateLyricChecked(id: String, checked: Boolean)

    @Query("SELECT * FROM playlist WHERE qqPlaylistId = :remoteId OR kugouPlaylistId = :remoteId OR qishuiPlaylistId = :remoteId OR neteasePlaylistId = :neteaseId LIMIT 1")
    suspend fun findPlaylistByRemoteId(remoteId: String, neteaseId: Long = -1L): Playlist?

    @Query("SELECT * FROM playlist WHERE hidden = 0 ORDER BY updatedAt DESC")
    fun getVisiblePlaylists(): Flow<List<Playlist>>

    @Query("UPDATE playlist SET syncedIds = :syncedIds, updatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun updatePlaylistSyncedIds(playlistId: String, syncedIds: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE playlist SET hidden = :hidden, updatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun setPlaylistHidden(playlistId: String, hidden: Boolean, updatedAt: Long = System.currentTimeMillis())

    // ===== 每歌歌词偏移 =====
    @Query("SELECT offsetMs FROM lyric_offset WHERE songId = :songId")
    suspend fun getLyricOffset(songId: String): Long?

    @Query("SELECT * FROM lyric_offset")
    fun getAllLyricOffsets(): Flow<List<LyricOffset>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLyricOffset(offset: LyricOffset)

    @Query("DELETE FROM lyric_offset WHERE songId = :songId")
    suspend fun deleteLyricOffset(songId: String)

    // ===== 已下载（按音源筛） =====
    @Query("SELECT * FROM downloaded_song WHERE source = :source ORDER BY downloadedAt DESC")
    fun getDownloadedSongsBySource(source: String): Flow<List<DownloadedSong>>
}
