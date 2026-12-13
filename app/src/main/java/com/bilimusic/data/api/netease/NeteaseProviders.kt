package com.bilimusic.data.api.netease

import android.util.Log
import com.bilimusic.data.api.ResolvedStream
import com.bilimusic.data.api.SourceLyricProvider
import com.bilimusic.data.api.SourcePlaylistProvider
import com.bilimusic.data.api.SourceSearchProvider
import com.bilimusic.data.api.StreamResolver
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.RemotePlaylistDetail
import com.bilimusic.data.model.RemotePlaylistSummary
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 网易云能力适配层：把既有的 [NeteaseApiClient] + [NeteaseSongParser]（手机端原有实现，
 * 已有登录态/加密/评论等链路）包装成统一的 SourceContracts 能力。
 *
 * 这样 QQ / 酷狗 / 网易云在搜索页、歌单页、链接导入、取流、歌词上走同一套分发，
 * 而不用给网易云另写一条并行链路。
 */
private const val TAG = "NeteaseProviders"

private const val NETEASE_HEADERS_REFERER = "https://music.163.com"

/** 网易云曲目 → 统一 [Music]；id 前缀与仓库既有约定一致：`netease_<songId>` */
internal fun NeteaseSong.toMusic(): Music = Music(
    id = "netease_$id",
    title = name,
    artist = artistName,
    coverUrl = coverUrl,
    duration = duration,
    source = MusicSource.NETEASE.name,
    neteaseId = id,
    album = album?.name
)

private fun NeteasePlaylist.toSummary(): RemotePlaylistSummary = RemotePlaylistSummary(
    source = MusicSource.NETEASE,
    remoteId = id.toString(),
    name = name,
    coverUrl = coverUrl,
    songCount = songCount,
    creator = nickname.ifBlank { null },
    syncable = true
)

@Singleton
class NeteaseSearchProvider @Inject constructor() : SourceSearchProvider {
    override val source: MusicSource = MusicSource.NETEASE

    override suspend fun search(keyword: String, page: Int, pageSize: Int): List<Music> =
        withContext(Dispatchers.IO) {
            runCatching {
                val offset = ((page - 1).coerceAtLeast(0)) * pageSize
                NeteaseSongParser.parseSearchResult(
                    NeteaseApiClient.searchSongs(keyword, pageSize, offset)
                ).map { it.toMusic() }
            }.getOrElse {
                Log.w(TAG, "search failed: ${it.message}")
                emptyList()
            }
        }
}

@Singleton
class NeteasePlaylistProvider @Inject constructor() : SourcePlaylistProvider {
    override val source: MusicSource = MusicSource.NETEASE

    override suspend fun hotPlaylists(page: Int): List<RemotePlaylistSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val json = NeteaseApiClient.getPersonalizedPlaylists(limit = 30)
                val lists = NeteaseSongParser.parsePlaylists(json)
                if (lists.isNotEmpty()) lists else fallbackFromToplist()
            }.getOrElse {
                Log.w(TAG, "hotPlaylists failed: ${it.message}")
                runCatching { fallbackFromToplist() }.getOrElse { emptyList() }
            }.map { it.toSummary() }
        }

    /** 匿名态拿不到「推荐歌单」时退回榜单目录（榜单本质也是歌单），保证页面不空 */
    private fun fallbackFromToplist(): List<NeteasePlaylist> =
        NeteaseSongParser.parsePlaylists(NeteaseApiClient.getToplist())

    override suspend fun playlistDetail(remoteId: String): RemotePlaylistDetail? =
        withContext(Dispatchers.IO) {
            val id = remoteId.trim().toLongOrNull()
            if (id == null || id <= 0L) {
                Log.w(TAG, "playlistDetail: bad remoteId=$remoteId")
                return@withContext null
            }
            runCatching {
                val json = NeteaseApiClient.getPlaylistDetail(id)
                val songs = NeteaseSongParser.parsePlaylistSongs(json).map { it.toMusic() }
                if (songs.isEmpty()) {
                    Log.w(TAG, "playlistDetail: empty songs, id=$id")
                    return@withContext null
                }
                val root = runCatching { JSONObject(json).optJSONObject("playlist") }.getOrNull()
                val name = root?.optString("name").orEmpty().ifBlank { "网易云歌单 $id" }
                val cover = root?.optString("coverImgUrl")?.ifBlank { null }
                val creator = root?.optJSONObject("creator")?.optString("nickname")?.ifBlank { null }
                val trackCount = root?.optInt("trackCount", songs.size) ?: songs.size
                val desc = root?.optString("description")?.ifBlank { null }
                RemotePlaylistDetail(
                    summary = RemotePlaylistSummary(
                        source = MusicSource.NETEASE,
                        remoteId = id.toString(),
                        name = name,
                        coverUrl = cover,
                        songCount = trackCount,
                        creator = creator,
                        description = desc,
                        syncable = true
                    ),
                    songs = songs
                )
            }.getOrElse {
                Log.w(TAG, "playlistDetail failed: ${it.message}")
                null
            }
        }
}

@Singleton
class NeteaseStreamResolver @Inject constructor() : StreamResolver {
    override fun supports(source: MusicSource): Boolean = source == MusicSource.NETEASE

    override suspend fun resolve(song: Music): ResolvedStream? = withContext(Dispatchers.IO) {
        val id = when {
            song.neteaseId > 0L -> song.neteaseId
            else -> song.id.removePrefix("netease_").toLongOrNull() ?: 0L
        }
        if (id <= 0L) {
            Log.w(TAG, "resolve: no neteaseId for ${song.id}")
            return@withContext null
        }
        runCatching {
            // 先要无损，匿名态被降级时接口会直接返回较低码率 URL，不需要额外重试
            val url = NeteaseSongParser.parseSongUrlRaw(NeteaseApiClient.getSongUrl(id, "lossless"))
                ?: NeteaseSongParser.parseSongUrlRaw(NeteaseApiClient.getSongUrl(id, "exhigh"))
            if (url.isNullOrBlank()) {
                Log.w(TAG, "resolve: null url (VIP/无版权?), id=$id")
                null
            } else {
                ResolvedStream(
                    url = url,
                    quality = null,
                    headers = mapOf("Referer" to NETEASE_HEADERS_REFERER),
                    expiresAt = 0L
                )
            }
        }.getOrElse {
            Log.w(TAG, "resolve failed: ${it.message}")
            null
        }
    }
}

@Singleton
class NeteaseLyricProvider @Inject constructor() : SourceLyricProvider {
    override fun supports(source: MusicSource): Boolean = source == MusicSource.NETEASE

    override suspend fun fetch(song: Music): String? = withContext(Dispatchers.IO) {
        val id = when {
            song.neteaseId > 0L -> song.neteaseId
            else -> song.id.removePrefix("netease_").toLongOrNull() ?: 0L
        }
        if (id <= 0L) return@withContext null
        runCatching {
            val root = JSONObject(NeteaseApiClient.getLyricNew(id))
            // 逐字（yrc/klyric）优先，回退普通 lrc；由上层解析层做格式识别
            val yrc = root.optJSONObject("yrc")?.optString("lyric").orEmpty()
            val klyric = root.optJSONObject("klyric")?.optString("lyric").orEmpty()
            val lrc = root.optJSONObject("lrc")?.optString("lyric").orEmpty()
            val picked = when {
                yrc.isNotBlank() -> yrc
                klyric.isNotBlank() -> klyric
                lrc.isNotBlank() -> lrc
                else -> ""
            }
            picked.ifBlank { null }
        }.getOrElse {
            Log.w(TAG, "lyric failed: ${it.message}")
            null
        }
    }
}

/**
 * 网易云高潮点：没有平台原生 climax 接口，走桌面 `src/renderer/src/lib/chorus.ts` 的
 * 「同段歌词重复出现」启发式——按 1~4 句为块，找重复次数最多、块最长的片段，
 * 每个重复块起点算一段副歌。桌面输出的是点，这里按块的下一句边界换成区间，
 * 以便进度条画高亮段。
 */
@Singleton
class NeteaseChorusProvider @Inject constructor(
    private val lyricProvider: NeteaseLyricProvider
) : com.bilimusic.data.api.ChorusProvider {
    override fun supports(source: MusicSource): Boolean = source == MusicSource.NETEASE

    override suspend fun chorus(song: Music): com.bilimusic.data.model.SongChorus? {
        val raw = lyricProvider.fetch(song) ?: return null
        val lines = parseLrcTimes(raw)
        if (lines.size < 10) return null
        return detectChorusSegments(lines, song.duration)
    }

    private data class LyricPoint(val timeMs: Long, val text: String)

    private fun norm(s: String): String =
        s.lowercase().replace(Regex("[\\s\\-_·,，.。!！?？'\"“”‘’:;:、|/\\\\()（）\\[\\]【】{}<>《》]"), "")

    private fun parseLrcTimes(raw: String): List<LyricPoint> {
        val tag = Regex("\\[(\\d{1,2}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
        val out = mutableListOf<LyricPoint>()
        raw.lineSequence().forEach { line ->
            val matches = tag.findAll(line).toList()
            if (matches.isEmpty()) return@forEach
            val text = line.substring(matches.last().range.last + 1).trim()
            matches.forEach { m ->
                val min = m.groupValues[1].toLongOrNull() ?: return@forEach
                val sec = m.groupValues[2].toLongOrNull() ?: return@forEach
                val fracRaw = m.groupValues[3]
                val frac = when (fracRaw.length) {
                    0 -> 0L
                    1 -> fracRaw.toLong() * 100
                    2 -> fracRaw.toLong() * 10
                    else -> fracRaw.take(3).toLong()
                }
                out.add(LyricPoint(min * 60_000 + sec * 1_000 + frac, text))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun detectChorusSegments(
        lines: List<LyricPoint>,
        durationMs: Long
    ): com.bilimusic.data.model.SongChorus? {
        val valid = lines.indices.filter { norm(lines[it].text).length >= 2 }
        if (valid.size < 8) return null
        val totalEnd = if (durationMs > 0) durationMs else lines.last().timeMs + 10_000

        fun lineEnd(validIndex: Int): Long =
            if (validIndex + 1 < valid.size) lines[valid[validIndex + 1]].timeMs
            else maxOf(lines[valid[validIndex]].timeMs + 1_000, totalEnd)

        var bestLen = 0
        var bestStarts = emptyList<Int>()   // valid 列表下标
        var bestScore = 0

        for (len in 1..4) {
            if (valid.size < len) break
            val map = LinkedHashMap<String, MutableList<Int>>()
            for (k in 0..(valid.size - len)) {
                val key = (0 until len).joinToString("\u0001") { norm(lines[valid[k + it]].text) }
                map.getOrPut(key) { mutableListOf() }.add(k)
            }
            map.values.forEach { starts ->
                if (starts.size < 2) return@forEach
                if (len == 1 && starts.size < 4) return@forEach  // 单句要重复更多次，避免「oh oh」误判
                val score = starts.size * (len * 2 - 1)
                if (score > bestScore || (score == bestScore && len > bestLen)) {
                    bestScore = score
                    bestLen = len
                    bestStarts = starts.toList()
                }
            }
        }
        if (bestStarts.isEmpty()) return null

        // 相邻块起点过近（<30s）合并，最多 6 段
        val starts = bestStarts.sorted().fold(mutableListOf<Int>()) { acc, cur ->
            val lastMs = acc.lastOrNull()?.let { lines[valid[it]].timeMs }
            if (lastMs != null && lines[valid[cur]].timeMs - lastMs < 30_000) acc else acc.also { it.add(cur) }
        }.take(6)

        val segments = starts.map { start ->
            val startMs = lines[valid[start]].timeMs
            val endMs = lineEnd((start + bestLen - 1).coerceAtMost(valid.size - 1))
            startMs..maxOf(startMs + 1_000, endMs)
        }
        val first = segments.first()
        return com.bilimusic.data.model.SongChorus(
            startMs = first.first,
            endMs = first.last,
            segments = segments,
            fromApi = false
        ).normalized(if (durationMs > 0) durationMs else totalEnd)
    }
}

/**
 * 单曲详情：链接导入遇到「网易云单曲分享」时按 id 拉一首。
 * 走既有 `getSongDetail` + [NeteaseSongParser.parseSongDetail]，与搜索/歌单同一条解析路径。
 */
@Singleton
class NeteaseSongProvider @Inject constructor() : com.bilimusic.data.api.SourceSongProvider {
    override val source: MusicSource = MusicSource.NETEASE

    override suspend fun song(remoteId: String): Music? = withContext(Dispatchers.IO) {
        val id = remoteId.trim().removePrefix("netease_").toLongOrNull()
        if (id == null || id <= 0L) {
            Log.w(TAG, "song: bad remoteId=$remoteId")
            return@withContext null
        }
        runCatching {
            NeteaseSongParser.parseSongDetail(NeteaseApiClient.getSongDetail(listOf(id)))
                .firstOrNull()
                ?.toMusic()
        }.getOrElse {
            Log.w(TAG, "song failed: ${it.message}")
            null
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object NeteaseModule {
    @Provides
    @IntoSet
    fun searchProvider(impl: NeteaseSearchProvider): SourceSearchProvider = impl

    @Provides
    @IntoSet
    fun playlistProvider(impl: NeteasePlaylistProvider): SourcePlaylistProvider = impl

    @Provides
    @IntoSet
    fun streamResolver(impl: NeteaseStreamResolver): StreamResolver = impl

    @Provides
    @IntoSet
    fun lyricProvider(impl: NeteaseLyricProvider): SourceLyricProvider = impl

    @Provides
    @IntoSet
    fun chorusProvider(impl: NeteaseChorusProvider): com.bilimusic.data.api.ChorusProvider = impl

    @Provides
    @IntoSet
    fun songProvider(impl: NeteaseSongProvider): com.bilimusic.data.api.SourceSongProvider = impl
}
