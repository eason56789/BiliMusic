package com.bilimusic.data.api.kugou

import com.bilimusic.data.api.ChorusProvider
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
import com.bilimusic.data.model.SongChorus
import javax.inject.Inject

/**
 * 酷狗音乐音源能力实现，按 [SourceSearchProvider] / [SourcePlaylistProvider] /
 * [StreamResolver] / [SourceLyricProvider] / [ChorusProvider] / [SourceSongProvider]
 * 六个契约注册到 [com.bilimusic.data.api.SourceRegistry]。
 *
 * 对应桌面端（只读参考，未做修改）：
 * - 单曲搜索：`kugou.ts:58-99`
 * - 歌单搜索 / 详情：`kugou.ts:139-171`；`qqkugou.ts:115-155,496-587`
 * - 取流：`kugou.ts:319-325`
 * - 歌词：KRC 搜索 → 下载 → 解密（见 [KugouApi]）
 * - 高潮点：`kugou.ts:327-331` 原生 climax_info；缺失时按 `chorus.ts:37-91` 启发式推断
 * - 登录 / 云歌单：`kugouLogin.ts:1-135`、`qqkugou.ts:185-494`（见 [KugouLogin]）
 */

/** 单曲搜索：匿名搜索酷狗歌曲 */
class KugouSearchProvider : SourceSearchProvider {

    override val source: MusicSource = MusicSource.KUGOU

    override suspend fun search(keyword: String, page: Int, pageSize: Int): List<Music> =
        KugouApi.searchSongs(keyword, page, pageSize)
}

/** 在线歌单：热门推荐（榜单目录）+ 歌单详情 + 登录态云歌单 */
class KugouPlaylistProvider @Inject constructor(
    private val login: KugouLogin
) : SourcePlaylistProvider {

    private val charts = KugouChartsApi()

    override val source: MusicSource = MusicSource.KUGOU

    /**
     * 登录态自建 / 收藏歌单（qqkugou.ts:388-493）。
     * 结果类型区分「未登录」与「请求失败」；契约 [SourcePlaylistProvider] 不暴露此能力，
     * 由歌单页 / 登录面板直接调用本实现类。
     */
    suspend fun userPlaylists(): KugouUserPlaylists = login.fetchUserPlaylists()

    /**
     * 平台热门歌单：由榜单目录（`api/v3/rank/list`）转换。
     * remoteId 为 `kugou:<rankId>`，与 [KugouChartsApi] 目录项 id 一致；
     * 榜单目录不返回曲目数与封面，songCount 记 0、coverUrl 为 null。
     */
    override suspend fun hotPlaylists(page: Int): List<RemotePlaylistSummary> =
        charts.catalog().map { item ->
            RemotePlaylistSummary(
                source = MusicSource.KUGOU,
                remoteId = item.id,
                name = item.name,
                coverUrl = item.coverUrl,
                songCount = 0,
                creator = "酷狗音乐",
                description = item.updateHint,
                syncable = true
            )
        }

    /**
     * 歌单详情分流：
     * - `kugou:<rankId>` 榜单 id → [KugouChartsApi.section] 拉榜单曲目；
     * - 其余 id → 老版 special（mobilecdnbj `/special/song`）→ 概念版 collection（pubsongs）链路。
     */
    override suspend fun playlistDetail(remoteId: String): RemotePlaylistDetail? {
        if (remoteId.startsWith(KugouChartsApi.ID_PREFIX)) {
            val catalogItem = charts.catalog().firstOrNull { it.id == remoteId }
            val songs = charts.section(remoteId)
            if (songs.isEmpty()) return null
            return RemotePlaylistDetail(
                summary = RemotePlaylistSummary(
                    source = MusicSource.KUGOU,
                    remoteId = remoteId,
                    name = catalogItem?.name ?: "酷狗榜单",
                    coverUrl = catalogItem?.coverUrl,
                    songCount = songs.size,
                    creator = "酷狗音乐",
                    description = catalogItem?.updateHint,
                    syncable = true
                ),
                songs = songs
            )
        }
        return KugouApi.playlistDetail(remoteId)
    }
}

/** 取流：免费曲目返回直链，VIP / 无版权返回 null（不回退其他音源） */
class KugouStreamResolver : StreamResolver {

    override fun supports(source: MusicSource): Boolean = source == MusicSource.KUGOU

    override suspend fun resolve(song: Music): ResolvedStream? =
        KugouApi.resolveStream(song.kugouHash)
}

/** 歌词：KRC 逐字优先，解密失败兜底 LRC 文本；都拿不到返回 null */
class KugouLyricProvider : SourceLyricProvider {

    override fun supports(source: MusicSource): Boolean = source == MusicSource.KUGOU

    override suspend fun fetch(song: Music): String? = KugouApi.fetchLyric(song)
}

/**
 * 进度条高潮点。
 *
 * 数据来源：接口 `climax_info` 给出区间时 `fromApi = true`；
 * 接口缺失时按歌词重复副歌启发式推断，`fromApi = false`，置信度不足返回 null。
 */
class KugouChorusProvider : ChorusProvider {

    override fun supports(source: MusicSource): Boolean = source == MusicSource.KUGOU

    override suspend fun chorus(song: Music): SongChorus? = KugouApi.chorus(song)
}

/**
 * 单曲详情：链接导入遇到「单曲分享」时，按远端 hash 拉一首 [Music]。
 * 复用 kugou.ts:276-316 的 getSongInfo 链路；取不到标题返回 null。
 */
class KugouSongProvider : SourceSongProvider {

    override val source: MusicSource = MusicSource.KUGOU

    override suspend fun song(remoteId: String): Music? = KugouApi.songByHash(remoteId)
}
