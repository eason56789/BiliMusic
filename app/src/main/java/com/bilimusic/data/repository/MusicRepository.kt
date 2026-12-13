package com.bilimusic.data.repository

import com.bilimusic.data.api.BilibiliApiClient
import com.bilimusic.data.api.VideoDetailData
import com.bilimusic.data.api.VideoPage
import com.bilimusic.data.database.MusicDao
import com.bilimusic.data.model.*
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MusicRepository @Inject constructor(
    private val musicDao: MusicDao
) {
    // ===== Search =====
    suspend fun searchBilibili(keyword: String, page: Int = 1): List<BilibiliVideo> {
        return BilibiliApiClient.searchVideos(keyword, page)
    }

    suspend fun getVideoDetail(bvid: String): VideoDetailData? {
        return BilibiliApiClient.getVideoDetail(bvid)
    }

    suspend fun getAudioUrl(bvid: String, cid: Long): String? {
        return BilibiliApiClient.getAudioUrl(bvid, cid)
    }

    suspend fun getVideoPages(bvid: String): List<VideoPage> {
        return BilibiliApiClient.getVideoPages(bvid)
    }

    // ===== Music =====
    fun getAllMusic(): Flow<List<Music>> = musicDao.getAllMusic()

    suspend fun getMusicById(id: String): Music? = musicDao.getMusicById(id)

    suspend fun saveMusic(music: Music) = musicDao.insertMusic(music)

    suspend fun deleteMusic(music: Music) = musicDao.deleteMusic(music)

    // ===== Favorite（v8：收藏是独立标记，不再依赖「曲目是否在本地库」） =====
    fun getFavoriteSongs(): Flow<List<Music>> = musicDao.getFavoriteSongs()

    /** 收藏/取消收藏：只改标记，不动曲目本身 */
    suspend fun setFavorite(music: Music, favorite: Boolean) {
        // 曲目还没入库时先补插一条，否则 UPDATE 无行可改
        if (musicDao.getMusicById(music.id) == null) {
            musicDao.insertMusic(music.copy(isFavorite = favorite))
        } else {
            musicDao.setFavorite(music.id, favorite)
        }
    }

    suspend fun toggleFavorite(music: Music): Boolean {
        val current = musicDao.isFavorite(music.id) ?: false
        setFavorite(music, !current)
        return !current
    }

    fun searchMusic(query: String): Flow<List<Music>> = musicDao.searchMusic(query)

    // ===== Playlist =====
    fun getAllPlaylists(): Flow<List<Playlist>> = musicDao.getAllPlaylists()

    suspend fun getAllPlaylistsOnce(): List<Playlist> = musicDao.getAllPlaylistsOnce()

    suspend fun getPlaylistById(id: String): Playlist? = musicDao.getPlaylistById(id)

    suspend fun getPlaylistsForSong(songId: String): List<Playlist> = musicDao.getPlaylistsForSong(songId)

    suspend fun createPlaylist(name: String, description: String = "", coverUrl: String? = null): String {
        val playlist = Playlist(name = name, description = description, coverUrl = coverUrl)
        musicDao.insertPlaylist(playlist)
        return playlist.id
    }

    suspend fun insertPlaylist(playlist: Playlist) = musicDao.insertPlaylist(playlist)

    suspend fun updatePlaylist(playlist: Playlist) = musicDao.updatePlaylist(playlist)
    suspend fun updatePlaylistSongCount(playlistId: String) = musicDao.updatePlaylistSongCount(playlistId)
    suspend fun fixAllPlaylistCounts() = musicDao.fixAllPlaylistCounts()

    suspend fun deletePlaylist(playlist: Playlist) {
        musicDao.deletePlaylist(playlist)
    }

    fun getSongsInPlaylist(playlistId: String): Flow<List<Music>> =
        musicDao.getSongsInPlaylist(playlistId)

    suspend fun getSongsInPlaylistOnce(playlistId: String): List<Music> =
        musicDao.getSongsInPlaylistOnce(playlistId)

    suspend fun addSongToPlaylist(playlistId: String, song: Music) {
        musicDao.insertMusic(song)
        val existing = musicDao.getSongsInPlaylistOnce(playlistId)
        // 删除旧的关联，新歌放到最前面
        musicDao.deleteAllPlaylistSongs(playlistId)
        musicDao.addSongToPlaylist(PlaylistSong(playlistId = playlistId, songId = song.id, order = 0))
        existing.forEachIndexed { idx, m ->
            musicDao.addSongToPlaylist(PlaylistSong(playlistId = playlistId, songId = m.id, order = idx + 1))
        }
        // 单曲调用：计数顺带更新（只有一首歌，影响不大）
        musicDao.updatePlaylistSongCount(playlistId)
        val playlist = musicDao.getPlaylistById(playlistId)
        if (playlist != null && playlist.coverUrl == null && song.coverUrl != null) {
            musicDao.updatePlaylist(playlist.copy(coverUrl = song.coverUrl))
        }
    }

    /** 清空歌单所有歌曲关联（用于重新导入收藏夹时更新顺序） */
    suspend fun clearPlaylistSongs(playlistId: String) {
        musicDao.deleteAllPlaylistSongs(playlistId)
        musicDao.updatePlaylistSongCount(playlistId)
    }

    /** 只添加关联不更新计数，供批量方法内部使用 */
    private suspend fun addSongToPlaylistNoCount(playlistId: String, song: Music) {
        musicDao.insertMusic(song)
        val existing = musicDao.getSongsInPlaylistOnce(playlistId)
        existing.forEachIndexed { idx, m ->
            musicDao.addSongToPlaylist(PlaylistSong(playlistId = playlistId, songId = m.id, order = idx + 1))
        }
        musicDao.addSongToPlaylist(PlaylistSong(playlistId = playlistId, songId = song.id, order = 0))
    }

    /** 批量添加歌曲到歌单 */
    suspend fun batchAddSongsToPlaylist(playlistId: String, songs: List<Music>) {
        if (songs.isEmpty()) return
        songs.forEach { song -> musicDao.insertMusic(song) }
        val existingCount = musicDao.getSongsInPlaylistOnce(playlistId).size
        val playlistSongs = songs.mapIndexed { i, song ->
            PlaylistSong(playlistId = playlistId, songId = song.id, order = existingCount + i)
        }
        musicDao.addSongsToPlaylist(playlistSongs)
        musicDao.updatePlaylistSongCount(playlistId)
        val playlist = musicDao.getPlaylistById(playlistId)
        if (playlist != null && playlist.coverUrl == null) {
            val firstCover = songs.firstOrNull()?.coverUrl
            if (firstCover != null) {
                musicDao.updatePlaylist(playlist.copy(coverUrl = firstCover))
            }
        }
    }

    suspend fun removeSongFromPlaylist(playlistId: String, songId: String) {
        musicDao.removeSongFromPlaylistById(playlistId, songId)
        musicDao.updatePlaylistSongCount(playlistId)
    }

    suspend fun isSongInPlaylist(playlistId: String, songId: String): Boolean {
        return musicDao.isSongInPlaylist(playlistId, songId) > 0
    }

    suspend fun copySongToPlaylist(fromPlaylistId: String, toPlaylistId: String, songId: String): Boolean {
        val song = musicDao.getMusicById(songId) ?: run {
            android.util.Log.w("MusicRepo", "copySongToPlaylist: song not found in music table: $songId")
            return false
        }
        if (musicDao.isSongInPlaylist(toPlaylistId, songId) > 0) return false
        val countInTarget = musicDao.getSongsInPlaylistOnce(toPlaylistId).size
        musicDao.addSongToPlaylist(PlaylistSong(playlistId = toPlaylistId, songId = songId, order = countInTarget))
        musicDao.updatePlaylistSongCount(toPlaylistId)
        return true
    }

    suspend fun batchCopySongsToPlaylist(fromPlaylistId: String, toPlaylistId: String, songIds: List<String>): Int {
        if (songIds.isEmpty()) return 0
        val existingIds = musicDao.getSongsInPlaylistOnce(toPlaylistId).map { it.id }.toSet()
        val newIds = songIds.filter { it !in existingIds }
        if (newIds.isEmpty()) return 0
        val countInTarget = musicDao.getSongsInPlaylistOnce(toPlaylistId).size
        val songs = newIds.mapIndexed { i, id ->
            PlaylistSong(playlistId = toPlaylistId, songId = id, order = countInTarget + i)
        }
        musicDao.addSongsToPlaylist(songs)
        musicDao.updatePlaylistSongCount(toPlaylistId)
        return newIds.size
    }

    suspend fun batchMoveSongsToPlaylist(fromPlaylistId: String, toPlaylistId: String, songIds: List<String>): Int {
        val copied = batchCopySongsToPlaylist(fromPlaylistId, toPlaylistId, songIds)
        if (copied > 0) {
            musicDao.removeSongsFromPlaylistByIds(fromPlaylistId, songIds)
            musicDao.updatePlaylistSongCount(fromPlaylistId)
        }
        return copied
    }

    suspend fun batchRemoveSongs(playlistId: String, songIds: List<String>) {
        if (songIds.isEmpty()) return
        musicDao.removeSongsFromPlaylistByIds(playlistId, songIds)
        musicDao.updatePlaylistSongCount(playlistId)
    }

    suspend fun moveSongToPlaylist(fromPlaylistId: String, toPlaylistId: String, songId: String): Boolean {
        val copied = copySongToPlaylist(fromPlaylistId, toPlaylistId, songId)
        if (copied) {
            musicDao.removeSongFromPlaylistById(fromPlaylistId, songId)
            musicDao.updatePlaylistSongCount(fromPlaylistId)
        }
        return copied
    }

    suspend fun reorderSong(playlistId: String, songId: String, newOrder: Int) {
        musicDao.removeSongFromPlaylistById(playlistId, songId)
        musicDao.addSongToPlaylist(PlaylistSong(playlistId = playlistId, songId = songId, order = newOrder))
    }

    // ===== Search History =====
    fun getSearchHistory(): Flow<List<SearchHistory>> = musicDao.getSearchHistory()

    suspend fun addSearchHistory(query: String) {
        musicDao.addSearchHistory(SearchHistory(query = query))
    }

    suspend fun clearSearchHistory() = musicDao.clearSearchHistory()

    suspend fun deleteSearchHistoryItem(id: Long) = musicDao.deleteSearchHistoryById(id)

    // ===== Download Task =====
    fun getAllDownloadTasks(): Flow<List<DownloadTask>> = musicDao.getAllDownloadTasks()

    suspend fun getDownloadTaskById(id: String): DownloadTask? = musicDao.getDownloadTaskById(id)

    suspend fun addDownloadTask(task: DownloadTask) = musicDao.insertDownloadTask(task)

    suspend fun updateDownloadTask(task: DownloadTask) = musicDao.updateDownloadTask(task)

    suspend fun deleteDownloadTask(task: DownloadTask) = musicDao.deleteDownloadTask(task)

    suspend fun deleteDownloadTaskById(id: String) = musicDao.deleteDownloadTaskById(id)

    suspend fun clearAllDownloadTasks() = musicDao.clearAllDownloadTasks()

    suspend fun updateDownloadTaskStatus(id: String, status: DownloadStatus) {
        musicDao.updateDownloadTaskStatus(id, status)
    }

    fun getActiveDownloadCount(): Flow<Int> = musicDao.getActiveDownloadCount()

    // 已下载查询（供「已下载」歌单 + 下载勾标记）
    fun getCompletedDownloadMusicIds(): Flow<List<String>> = musicDao.getCompletedDownloadMusicIds()
    fun getCompletedDownloadTasks(): Flow<List<DownloadTask>> = musicDao.getCompletedDownloadTasks()
    suspend fun deleteDownloadTaskByMusicId(musicId: String) = musicDao.deleteDownloadTaskByMusicId(musicId)

    // ===== DownloadedSong（持久化已下载标记，独立于下载记录）=====
    suspend fun addDownloadedSong(song: DownloadedSong) = musicDao.insertDownloadedSong(song)
    fun getDownloadedSongs(): Flow<List<DownloadedSong>> = musicDao.getDownloadedSongs()
    fun getCachedSongs(): Flow<List<DownloadedSong>> = musicDao.getCachedSongs()
    fun getDownloadedSongIds(): Flow<List<String>> = musicDao.getDownloadedSongIds()
    fun getCachedSongIds(): Flow<List<String>> = musicDao.getCachedSongIds()
    suspend fun getDownloadedSongsOnce(): List<DownloadedSong> = musicDao.getDownloadedSongsOnce()
    suspend fun getCachedSongsOnce(): List<DownloadedSong> = musicDao.getCachedSongsOnce()
    suspend fun deleteDownloadedSong(songId: String) = musicDao.deleteDownloadedSong(songId)
    suspend fun clearDownloadedSongs() = musicDao.clearDownloadedSongs()
    suspend fun clearCachedSongs() = musicDao.clearCachedSongs()

    // 全量本地音频映射（手动下载 + 自动缓存）：播放时"本地优先"用
    fun getAllDownloadedSongsFlow(): Flow<List<DownloadedSong>> = musicDao.getAllDownloadedSongsFlow()

    // ===== Recent Play =====
    fun getRecentPlays(limit: Int = 100): Flow<List<RecentPlay>> = musicDao.getRecentPlays(limit)

    suspend fun addRecentPlay(play: RecentPlay) {
        musicDao.addRecentPlay(play)
        musicDao.trimRecentPlays()
    }

    suspend fun clearRecentPlays() = musicDao.clearRecentPlays()
    suspend fun removeRecentPlayById(songId: String) = musicDao.removeRecentPlayById(songId)

    // ===== Favorite Folders (Bilibili) =====
    suspend fun getFavoriteFolders(cookie: String, upMid: Long = 0): List<BilibiliFavoriteFolder> {
        return BilibiliApiClient.getFavoriteFolders(cookie, upMid)
    }

    suspend fun getFavoriteResources(cookie: String, mediaId: Long): List<BilibiliVideo> {
        return BilibiliApiClient.getFavoriteResources(cookie, mediaId)
    }

    // ===== Local Music =====
    fun getLocalMusic(): Flow<List<Music>> = musicDao.getLocalMusic()

    suspend fun saveLocalMusic(music: Music) = musicDao.insertMusic(music)
}
