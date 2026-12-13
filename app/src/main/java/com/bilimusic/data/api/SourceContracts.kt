package com.bilimusic.data.api

import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.RemotePlaylistDetail
import com.bilimusic.data.model.RemotePlaylistSummary
import com.bilimusic.data.model.SongChorus

/**
 * 音源能力契约。
 *
 * 桌面端这些能力散落在 `src/main/api` 下的 20 个文件里，手机端此前只有 B 站/网易云两条硬编码链路。
 * 这里统一成按 [MusicSource] 注册的能力接口，新增音源只需实现接口并 @IntoSet 绑定，
 * 搜索页/播放器/歌单页不再关心具体平台。
 */
interface SourceSearchProvider {
    val source: MusicSource

    /** 关键词搜索。page 从 1 开始；实现方允许忽略 pageSize。 */
    suspend fun search(keyword: String, page: Int = 1, pageSize: Int = 30): List<Music>
}

interface SourcePlaylistProvider {
    val source: MusicSource

    /** 平台推荐/热门歌单（链接导入页、歌单页「在线歌单」用） */
    suspend fun hotPlaylists(page: Int = 1): List<RemotePlaylistSummary>

    /** 歌单详情，返回已归一化为 [Music] 的曲目 */
    suspend fun playlistDetail(remoteId: String): RemotePlaylistDetail?
}

/** 取流结果：URL + 必要的请求头（多数平台有防盗链 Referer/UA 要求） */
data class ResolvedStream(
    val url: String,
    val quality: String? = null,
    val headers: Map<String, String> = emptyMap(),
    /** 直链签名过期时间戳（ms），0 表示未知/不过期 */
    val expiresAt: Long = 0L
)

interface StreamResolver {
    fun supports(source: MusicSource): Boolean

    /** 取不到（VIP/无版权）返回 null，由上层决定「B 站垫底」等兜底策略 */
    suspend fun resolve(song: Music): ResolvedStream?
}

interface SourceLyricProvider {
    fun supports(source: MusicSource): Boolean

    /** 返回原始歌词文本（LRC/QRC 均可，交给解析层归一化）；无歌词返回 null */
    suspend fun fetch(song: Music): String?
}

/** 进度条高潮点提供者（酷狗接口直接给出；其余平台由启发式推断） */
interface ChorusProvider {
    fun supports(source: MusicSource): Boolean

    suspend fun chorus(song: Music): SongChorus?
}

/**
 * 单曲详情提供者：链接导入遇到「单曲分享」时，按远端 id 拉一首 [Music]。
 *
 * 与 [SourcePlaylistProvider] 分开，因为单曲链路只需要一个 id（QQ 是 mid，酷狗是 hash，
 * 网易云是数字 id），返回的曲目直接落库为「单曲目歌单」。
 */
interface SourceSongProvider {
    val source: MusicSource

    /** 远端风格 id（QQ mid / 酷狗 hash / 网易云数字 id）；取不到返回 null */
    suspend fun song(remoteId: String): Music?
}

/**
 * 能力注册表：由 Hilt multibinding 注入全部实现，按 [MusicSource] 分发。
 *
 * 未注册的能力一律返回 null / emptyList，调用方无需 try-catch。
 */
class SourceRegistry @javax.inject.Inject constructor(
    searchProviders: Set<@JvmSuppressWildcards SourceSearchProvider>,
    playlistProviders: Set<@JvmSuppressWildcards SourcePlaylistProvider>,
    streamResolvers: Set<@JvmSuppressWildcards StreamResolver>,
    lyricProviders: Set<@JvmSuppressWildcards SourceLyricProvider>,
    chorusProviders: Set<@JvmSuppressWildcards ChorusProvider>,
    songProviders: Set<@JvmSuppressWildcards SourceSongProvider>,
    private val availability: SourceAvailability
) {
    private val searches = searchProviders.associateBy { it.source }
    private val playlists = playlistProviders.associateBy { it.source }
    private val songs = songProviders.associateBy { it.source }
    private val streams = streamResolvers.toList()
    private val lyrics = lyricProviders.toList()
    private val choruses = chorusProviders.toList()

    /** 该音源是否被用户在设置里关闭（关闭后所有能力统一拒绝分发） */
    fun isEnabled(source: MusicSource): Boolean = availability.isEnabled(source)

    fun search(source: MusicSource): SourceSearchProvider? =
        if (isEnabled(source)) searches[source] else null

    fun playlist(source: MusicSource): SourcePlaylistProvider? =
        if (isEnabled(source)) playlists[source] else null

    fun song(source: MusicSource): SourceSongProvider? =
        if (isEnabled(source)) songs[source] else null

    fun searchableSources(): List<MusicSource> =
        MusicSource.ordered.filter { searches.containsKey(it) && isEnabled(it) }

    suspend fun resolveStream(song: Music): ResolvedStream? {
        if (!isEnabled(song.musicSource)) return null
        return streams.firstOrNull { it.supports(song.musicSource) }?.resolve(song)
    }

    suspend fun fetchLyric(song: Music): String? {
        if (!isEnabled(song.musicSource)) return null
        return lyrics.firstOrNull { it.supports(song.musicSource) }?.fetch(song)
    }

    suspend fun chorus(song: Music): SongChorus? {
        if (!isEnabled(song.musicSource)) return null
        return choruses.firstOrNull { it.supports(song.musicSource) }?.chorus(song)
    }
}
