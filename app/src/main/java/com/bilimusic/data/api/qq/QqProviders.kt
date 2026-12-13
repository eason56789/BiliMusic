package com.bilimusic.data.api.qq

import android.util.Log
import com.bilimusic.data.api.ResolvedStream
import com.bilimusic.data.api.SourceLyricProvider
import com.bilimusic.data.api.SourcePlaylistProvider
import com.bilimusic.data.api.SourceSearchProvider
import com.bilimusic.data.api.SourceSongProvider
import com.bilimusic.data.api.StreamResolver
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.RemotePlaylistDetail
import com.bilimusic.data.model.RemotePlaylistSummary
import javax.inject.Inject
import javax.inject.Singleton

/**
 * QQ 音乐音源能力实现，按 [SourceSearchProvider] / [SourcePlaylistProvider] /
 * [StreamResolver] / [SourceLyricProvider] 四个契约注册到 [com.bilimusic.data.api.SourceRegistry]。
 *
 * 对应桌面端：
 * - 歌曲搜索：qqmusic.ts:124-144
 * - 歌单详情：qqkugou.ts:43-109
 * - vkey 取流：qqmusic.ts:321-348
 * - 歌词：qqLyrics.ts:426-449（QRC 优先，LRC 兜底）
 */

/** 歌曲搜索：匿名搜索 QQ 音乐歌曲 */
class QqSearchProvider : SourceSearchProvider {

    override val source: MusicSource = MusicSource.QQMUSIC

    override suspend fun search(keyword: String, page: Int, pageSize: Int): List<Music> {
        if (keyword.isBlank()) return emptyList()
        return QqApi.searchSongs(keyword, page, pageSize)
    }
}

/** 单曲详情：remoteId 为 QQ mid（兼容带 `qq_` 前缀），归一化为 `qq_<mid>` 的 Music */
class QqSongProvider : SourceSongProvider {

    override val source: MusicSource = MusicSource.QQMUSIC

    override suspend fun song(remoteId: String): Music? {
        val mid = remoteId.removePrefix("qq_").trim()
        if (mid.isEmpty()) return null
        return QqApi.songByMid(mid)
    }
}

/**
 * 歌单 / 榜单能力。
 *
 * 分流规则（两类底层接口不同）：
 * - `qq:<topId>`：QQ 排行榜，走 [QqChartsApi]（`ToplistInfoServer/GetDetail`，
 *   桌面 qqmusic.ts:484-508）；
 * - 其余裸 id：QQ 歌单，走 qzone `fcg_ucc_getcdinfo_byids_cp.fcg`（桌面 qqkugou.ts:43-109）。
 */
@Singleton
class QqPlaylistProvider @Inject constructor(
    private val charts: QqChartsApi,
    private val login: QqLogin
) : SourcePlaylistProvider {

    override val source: MusicSource = MusicSource.QQMUSIC

    /**
     * 平台热门歌单：由 QQ 榜单目录转换而来（匿名态无独立推荐歌单接口，
     * 桌面 qqmusic.ts:173-211 仅有关键词搜歌单；登录用户自建/收藏歌单见 qqmusic.ts:865-925）。
     */
    override suspend fun hotPlaylists(page: Int): List<RemotePlaylistSummary> {
        return charts.catalog().map { item ->
            RemotePlaylistSummary(
                source = MusicSource.QQMUSIC,
                remoteId = item.id,
                name = item.name,
                coverUrl = item.coverUrl,
                songCount = 0,
                creator = "QQ音乐",
                description = item.updateHint,
                syncable = true
            )
        }
    }

    /**
     * 登录用户的自建 / 收藏歌单（QQ 实现类扩展，非全局契约；桌面 qqmusic.ts:865-925）。
     * 未登录或拉取失败返回空列表；「未登录」与「拉取失败」的区分在 [QqLogin.PlaylistResult]。
     */
    suspend fun userPlaylists(): List<RemotePlaylistSummary> = when (val result = login.userPlaylists()) {
        is QqLogin.PlaylistResult.Success -> result.playlists
        else -> emptyList()
    }

    override suspend fun playlistDetail(remoteId: String): RemotePlaylistDetail? {
        // 榜单 id 分流到 ToplistInfoServer；其余按 qzone 歌单处理
        if (remoteId.startsWith(QqChartsApi.PREFIX)) {
            val result = charts.sectionResult(remoteId) ?: return null
            val summary = RemotePlaylistSummary(
                source = MusicSource.QQMUSIC,
                remoteId = remoteId,
                name = result.catalog.name,
                coverUrl = result.catalog.coverUrl,
                songCount = result.songs.size,
                creator = "QQ音乐",
                description = result.catalog.updateHint,
                syncable = true
            )
            return RemotePlaylistDetail(summary, result.songs)
        }
        return QqApi.playlistDetail(remoteId)
    }
}

/** 取流：vkey 直链；VIP / 无版权 purl 为空返回 null，不回退其他音源 */
class QqStreamResolver : StreamResolver {

    override fun supports(source: MusicSource): Boolean = source == MusicSource.QQMUSIC

    override suspend fun resolve(song: Music): ResolvedStream? {
        val mid = song.qqMid ?: song.id.removePrefix("qq_").takeIf { it.isNotBlank() } ?: return null
        return QqApi.getQqSongUrl(mid)
    }
}

/** 歌词：优先 QRC 逐字；QRC 拿不到回退普通 LRC；都拿不到返回 null */
class QqLyricProvider : SourceLyricProvider {

    companion object {
        private const val TAG = "QqLyricProvider"
    }

    override fun supports(source: MusicSource): Boolean = source == MusicSource.QQMUSIC

    override suspend fun fetch(song: Music): String? {
        val mid = song.qqMid ?: song.id.removePrefix("qq_").takeIf { it.isNotBlank() } ?: return null
        return try {
            // 1) QRC 逐字歌词（解密后的正文 XML 内 LyricContent）
            val qrc = QqApi.fetchRichLyricBody(mid, song.qqId)
            if (!qrc.isNullOrBlank()) return qrc
            // 2) 普通 LRC 兜底
            QqApi.fetchPlainLrc(mid, song.qqId)
        } catch (e: Exception) {
            Log.w(TAG, "fetch lyric failed: ${e.message}")
            null
        }
    }
}
