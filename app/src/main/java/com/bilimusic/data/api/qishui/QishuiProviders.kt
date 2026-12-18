package com.bilimusic.data.api.qishui

import com.bilimusic.data.api.SourceLyricProvider
import com.bilimusic.data.api.SourcePlaylistProvider
import com.bilimusic.data.api.SourceSearchProvider
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.RemotePlaylistDetail
import com.bilimusic.data.model.RemotePlaylistSummary
import javax.inject.Inject

/**
 * 汽水音乐音源能力实现，按 [SourceSearchProvider] / [SourcePlaylistProvider] /
 * [SourceLyricProvider] 三个契约注册到 [com.bilimusic.data.api.SourceRegistry]。
 *
 * 匿名态取不到音频流，因此不提供任何 StreamResolver；播放兜底由上层 B 站链路处理。
 */

/** 歌曲搜索：匿名搜索汽水歌曲 */
class QishuiSearchProvider @Inject constructor(
    private val api: QishuiApi
) : SourceSearchProvider {

    override val source: MusicSource = MusicSource.QISHUI

    override suspend fun search(keyword: String, page: Int, pageSize: Int): List<Music> =
        api.searchTracks(keyword, page, pageSize)
}

/** 歌单能力：匿名态无热门歌单接口；歌单详情走 [QishuiApi.playlistDetail] */
class QishuiPlaylistProvider @Inject constructor(
    private val api: QishuiApi
) : SourcePlaylistProvider {

    override val source: MusicSource = MusicSource.QISHUI

    override suspend fun hotPlaylists(page: Int): List<RemotePlaylistSummary> = emptyList()

    override suspend fun playlistDetail(remoteId: String): RemotePlaylistDetail? =
        api.playlistDetail(remoteId)
}

/** 歌词：取逐字歌词并由 [QishuiApi.fetchLyric] 转为 LRC 文本；无歌词返回 null */
class QishuiLyricProvider @Inject constructor(
    private val api: QishuiApi
) : SourceLyricProvider {

    override fun supports(source: MusicSource): Boolean = source == MusicSource.QISHUI

    override suspend fun fetch(song: Music): String? {
        val trackId = song.qishuiId
            ?: song.id.removePrefix("qishui-").takeIf { it.isNotBlank() }
            ?: return null
        return api.fetchLyric(trackId)
    }
}
