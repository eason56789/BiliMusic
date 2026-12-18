package com.bilimusic.data.api.kugou

import android.util.Log
import com.bilimusic.data.api.HttpClients
import com.bilimusic.data.api.textAndClose
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.RemotePlaylistDetail
import com.bilimusic.data.model.RemotePlaylistSummary
import com.bilimusic.data.model.SongChorus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Inflater
import android.util.Base64

/**
 * 酷狗音乐音源 API（匿名搜索 / 取流 / 歌词 / 高潮点；登录态见 [KugouLogin]）。
 *
 * 对应桌面端（只读参考，未做修改）：
 * - 单曲搜索：`kugou.ts:58-99` `songsearch.kugou.com/song_search_v2`
 * - 歌单搜索：`kugou.ts:139-171` `mobilecdnbj.kugou.com/api/v3/search/special`
 * - 歌手搜索：`kugou.ts:174-202` `mobilecdnbj.kugou.com/api/v3/search/singer`
 * - 歌单详情（老版 special）：`qqkugou.ts:115-155` `/special/info` + `/special/song`
 * - 歌单详情（概念版 collection）：`qqkugou.ts:496-587` `pubsongs.kugou.com/v2/get_other_list_file_nofilt`
 * - 取流：`kugou.ts:276-316` `m.kugou.com/app/i/getSongInfo.php`
 * - 歌词：`krcs.kugou.com/search` → `lyrics.kugou.com/download`（KRC 解密）；兜底 `play/getdata` LRC
 * - 高潮点：`kugou.ts:292-299` 接口 `climax_info`；缺失时按 `src/renderer/src/lib/chorus.ts:37-91` 启发式推断
 *
 * 网络调用一律 [Dispatchers.IO]；任何异常 catch 后 `Log.w` 并返回 null / emptyList。
 *
 * 扫码登录 / 登录态云歌单见同包 [KugouLogin]（桌面 `kugouLogin.ts:1-135`、`qqkugou.ts:185-494`）。
 */
object KugouApi {

    private const val TAG = "KugouApi"

    /** 封面目标尺寸档（对齐桌面 normalizeKugouCover 默认 480） */
    private const val COVER_SIZE = 480

    /** getSongInfo 直链签名过期缓存（桌面 8 分钟，kugou.ts:273） */
    private const val INFO_TTL_MS = 8L * 60 * 1000
    private const val INFO_CAP = 300

    private const val SONG_SEARCH = "https://songsearch.kugou.com/song_search_v2"
    private const val SPECIAL_SEARCH = "http://mobilecdnbj.kugou.com/api/v3/search/special"
    private const val SINGER_SEARCH = "http://mobilecdnbj.kugou.com/api/v3/search/singer"
    private const val SINGER_SONG = "http://mobilecdnbj.kugou.com/api/v3/singer/song"
    private const val SPECIAL_INFO = "http://mobilecdnbj.kugou.com/api/v3/special/info"
    private const val SPECIAL_SONG = "http://mobilecdnbj.kugou.com/api/v3/special/song"
    private const val SONG_INFO = "https://m.kugou.com/app/i/getSongInfo.php"
    private const val KRC_SEARCH = "http://krcs.kugou.com/search"
    private const val KRC_DOWNLOAD = "http://lyrics.kugou.com/download"
    private const val LRC_GETDATA = "https://www.kugou.com/yy/index.php?r=play/getdata"
    private const val PUBSONGS = "http://pubsongs.kugou.com/v2/get_other_list_file_nofilt"

    /** 概念版分享接口协议 UA（qqkugou.ts:168） */
    private const val KG_SHARE_UA = "Android9-1070-10597-18-0-Share-wifi"

    /** 歌手简要信息（Android 端暂无歌手能力契约，仅 API 层保留） */
    data class KugouArtistBrief(
        val id: String,
        val name: String,
        val avatar: String?,
        val musicCount: Int?
    )

    /** getSongInfo 响应缓存条目 */
    private data class KgSongInfo(
        val url: String,
        val quality: String?,
        val cover: String?,
        val startMs: Long,
        val endMs: Long,
        val at: Long
    )

    private val infoCache = ConcurrentHashMap<String, KgSongInfo>()

    // ============================== 工具函数 ==============================

    internal fun urlEncode(s: String): String =
        URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~")

    /** HTML 实体解码（对齐 kugou.ts:21-29 / qqkugou.ts:17-26） */
    internal fun decodeEntities(s: String): String = s
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace("&#x2F;", "/")

    /**
     * 归一化酷狗封面 URL（对齐 kugou.ts:37-46）：
     * `{size}` 占位符替换为尺寸档；已是具体 `/数字/` 尺寸段的换成目标档位；其余原样返回。
     */
    internal fun normalizeCover(raw: String?, size: Int = COVER_SIZE): String? {
        val s = raw?.trim().orEmpty()
        if (s.isBlank()) return null
        if (s.contains("{size}")) return s.replace("{size}", size.toString())
        if ("kugou.com" in s && Regex("/(\\d{3})/").containsMatchIn(s)) {
            return s.replace(Regex("/(\\d{3})/"), "/$size/")
        }
        return s
    }

    /** 搜索命中项封面：Image → AlbumImage → trans_param.union_cover（kugou.ts:49-55） */
    private fun coverOfSearch(it: JSONObject): String? {
        val transParam = it.optJSONObject("trans_param")
        return normalizeCover(it.optString("Image").ifBlank { it.optString("AlbumImage") })
            ?: normalizeCover(transParam?.optString("union_cover"))
    }

    /** 取数字字段（兼容缺失 / 空串） */
    private fun optLong(obj: JSONObject, key: String, def: Long = 0L): Long =
        obj.optString(key, "").takeIf { it.isNotBlank() }?.toLongOrNull() ?: def

    // ============================== 曲目信息（取流 / 高潮点共用） ==============================

    /**
     * 拉取（或命中缓存的）曲目信息；失败返回 null。
     * 对应 kugou.ts:276-316 `fetchKugouSongInfo`。
     */
    private suspend fun fetchSongInfo(hash: String): KgSongInfo? = withContext(Dispatchers.IO) {
        infoCache[hash]?.let { cached ->
            if (System.currentTimeMillis() - cached.at < INFO_TTL_MS) return@withContext cached
        }
        try {
            val url = "$SONG_INFO?cmd=playInfo&hash=${urlEncode(hash)}"
            val resp = HttpClients.get(
                url = url,
                referer = "https://m.kugou.com/",
                ua = HttpClients.UA_DESKTOP
            )
            val json = JSONObject(resp.textAndClose())
            val direct = json.optString("url")
            if (direct.isBlank()) return@withContext null

            val bitRate = json.optInt("bitRate", 0)
            val ext = json.optString("extName", "mp3").lowercase()
            val quality = when {
                ext == "flac" -> "酷狗 FLAC"
                bitRate >= 320 -> "酷狗 320k"
                bitRate >= 192 -> "酷狗 192k"
                else -> "酷狗 128k"
            }

            // climax_info: { start_time, end_time, timelength } 毫秒，酷狗原生高潮片段（kugou.ts:292-299）
            val climax = json.optJSONObject("climax_info")
            val startMs = climax?.let { optLong(it, "start_time") } ?: 0L
            val endMs = climax?.let { optLong(it, "end_time") } ?: 0L

            val cover = normalizeCover(
                json.optString("img").ifBlank { json.optString("imgUrl") }
            )
            val info = KgSongInfo(
                url = direct,
                quality = quality,
                cover = cover,
                startMs = startMs,
                endMs = endMs,
                at = System.currentTimeMillis()
            )
            infoCache[hash] = info
            if (infoCache.size > INFO_CAP) {
                infoCache.keys.firstOrNull()?.let { infoCache.remove(it) }
            }
            info
        } catch (e: Exception) {
            Log.w(TAG, "fetchSongInfo failed: $hash", e)
            null
        }
    }

    // ============================== 搜索 ==============================

    /**
     * 单曲搜索（每页 30 条，kugou.ts:58-99）。
     * 时长：搜索接口 `Duration` 单位为**秒**，这里统一换算成毫秒（Android 模型 duration 为毫秒）。
     */
    suspend fun searchSongs(keyword: String, page: Int = 1, pageSize: Int = 30): List<Music> =
        withContext(Dispatchers.IO) {
            try {
                val ps = pageSize.coerceIn(1, 50)
                val p = page.coerceAtLeast(1)
                val url = "$SONG_SEARCH?keyword=${urlEncode(keyword)}&page=$p&pagesize=$ps&platform=WebFilter&format=json"
                val resp = HttpClients.get(url, referer = "https://www.kugou.com/", ua = HttpClients.UA_DESKTOP)
                val lists = JSONObject(resp.textAndClose())
                    .optJSONObject("data")?.optJSONArray("lists") ?: JSONArray()

                val out = mutableListOf<Music>()
                for (i in 0 until lists.length()) {
                    val it = lists.optJSONObject(i) ?: continue
                    val hash = it.optString("SQFileHash")
                        .ifBlank { it.optString("HQFileHash") }
                        .ifBlank { it.optString("FileHash") }
                        .uppercase()
                    val name = decodeEntities(it.optString("SongName").trim())
                    if (hash.isBlank() || name.isBlank()) continue

                    val artist = decodeEntities(it.optString("SingerName").ifBlank { "未知" }.trim())
                    val album = decodeEntities(it.optString("AlbumName")).ifBlank { null }
                    val fav = it.optInt("OwnerCount", 0)
                    // 付费标记：PayType 非 0 且 Privilege 非 0 → 大概率 VIP 专享（kugou.ts:94-95）
                    val vip = it.optInt("PayType", 0) > 0 && it.optInt("Privilege", 0) > 0
                    val durationSec = it.optDouble("Duration", 0.0)

                    out += Music(
                        id = "kg_$hash",
                        title = name,
                        artist = artist,
                        album = album,
                        coverUrl = coverOfSearch(it),
                        duration = (durationSec * 1000).toLong().coerceAtLeast(0L),
                        source = MusicSource.KUGOU.name,
                        kugouHash = hash,
                        kugouMixId = it.optString("MixSongID").ifBlank { it.optString("EMixSongID") }.ifBlank { null },
                        kugouAlbumId = it.optString("AlbumID").ifBlank { null },
                        favCount = if (fav > 0) fav else null,
                        vipOnly = vip
                    )
                }
                out
            } catch (e: Exception) {
                Log.w(TAG, "searchSongs failed: $keyword", e)
                emptyList()
            }
        }

    /**
     * 歌单搜索（酷狗歌单广场为 special 命名空间，kugou.ts:139-171）。
     */
    suspend fun searchPlaylists(keyword: String, page: Int = 1, pageSize: Int = 20): List<RemotePlaylistSummary> =
        withContext(Dispatchers.IO) {
            try {
                val ps = pageSize.coerceIn(1, 50)
                val p = page.coerceAtLeast(1)
                val url = "$SPECIAL_SEARCH?keyword=${urlEncode(keyword)}&page=$p&pagesize=$ps&showtype=1&version=9108"
                val resp = HttpClients.get(url, referer = "https://www.kugou.com/", ua = HttpClients.UA_DESKTOP)
                val info = JSONObject(resp.textAndClose())
                    .optJSONObject("data")?.optJSONArray("info") ?: JSONArray()

                val out = mutableListOf<RemotePlaylistSummary>()
                for (i in 0 until info.length()) {
                    val it = info.optJSONObject(i) ?: continue
                    val id = it.optString("specialid")
                    if (id.isBlank()) continue
                    val name = decodeEntities(it.optString("specialname").trim()).ifBlank { "酷狗歌单 $id" }
                    out += RemotePlaylistSummary(
                        source = MusicSource.KUGOU,
                        remoteId = id,
                        name = name,
                        coverUrl = normalizeCover(it.optString("imgurl")),
                        songCount = it.optInt("songcount", 0),
                        creator = decodeEntities(it.optString("nickname")).ifBlank { null },
                        description = null,
                        syncable = true
                    )
                }
                out
            } catch (e: Exception) {
                Log.w(TAG, "searchPlaylists failed: $keyword", e)
                emptyList()
            }
        }

    /**
     * 歌手搜索（kugou.ts:174-202；接口返回裸数组或 data.info，两种形态都兼容）。
     * Android 端暂无歌手能力契约，结果不注册进 SourceRegistry。
     */
    suspend fun searchArtists(keyword: String, page: Int = 1, pageSize: Int = 20): List<KugouArtistBrief> =
        withContext(Dispatchers.IO) {
            try {
                val ps = pageSize.coerceIn(1, 50)
                val p = page.coerceAtLeast(1)
                val url = "$SINGER_SEARCH?keyword=${urlEncode(keyword)}&page=$p&pagesize=$ps&showtype=1&version=9108"
                val resp = HttpClients.get(url, referer = "https://www.kugou.com/", ua = HttpClients.UA_DESKTOP)
                val root = JSONObject(resp.textAndClose())
                // 实测匿名接口返回裸数组 `data:[...]`；兼容 data.info 包裹形态
                val raw: JSONArray = root.optJSONObject("data")?.optJSONArray("info")
                    ?: root.optJSONArray("data")
                    ?: JSONArray()

                val out = mutableListOf<KugouArtistBrief>()
                for (i in 0 until raw.length()) {
                    val it = raw.optJSONObject(i) ?: continue
                    val id = it.optString("singerid")
                    if (id.isBlank()) continue
                    val name = decodeEntities(it.optString("singername").trim()).ifBlank { "歌手 $id" }
                    val musicCount = it.optInt("songcount", it.optInt("musiccount", 0))
                    out += KugouArtistBrief(
                        id = id,
                        name = name,
                        avatar = normalizeCover(it.optString("imgurl").ifBlank { it.optString("singerimg") }),
                        musicCount = if (musicCount > 0) musicCount else null
                    )
                }
                out
            } catch (e: Exception) {
                Log.w(TAG, "searchArtists failed: $keyword", e)
                emptyList()
            }
        }

    /**
     * 歌手热门歌曲（桌面 kugou.ts:240-259 getKugouArtistSongs，sort=1 按热度）。
     * 响应 data.info[] 为文件级条目：`filename` 形如「歌手 - 歌名」，`duration` 单位为秒，转毫秒。
     */
    suspend fun getArtistSongs(singerId: String, page: Int = 1, pageSize: Int = 50): List<Music> =
        withContext(Dispatchers.IO) {
            try {
                val ps = pageSize.coerceIn(1, 100)
                val p = page.coerceAtLeast(1)
                val url = "$SINGER_SONG?singerid=${urlEncode(singerId)}&page=$p&pagesize=$ps&sort=1&version=9108"
                val resp = HttpClients.get(url, referer = "https://www.kugou.com/", ua = HttpClients.UA_DESKTOP)
                val list = JSONObject(resp.textAndClose())
                    .optJSONObject("data")?.optJSONArray("info") ?: JSONArray()
                val out = mutableListOf<Music>()
                for (i in 0 until list.length()) {
                    val it = list.optJSONObject(i) ?: continue
                    songFromArtistItem(it)?.let { out.add(it) }
                }
                out
            } catch (e: Exception) {
                Log.w(TAG, "getArtistSongs failed: $singerId", e)
                emptyList()
            }
        }

    /** 歌手歌曲条目 → Music（桌面 kugou.ts:106-136 songFromKugouFileItem 同款字段映射） */
    private fun songFromArtistItem(it: JSONObject): Music? {
        val hash = it.optString("hash")
            .ifBlank { it.optString("320hash") }
            .ifBlank { it.optString("sqhash") }
            .uppercase()
        val filename = decodeEntities(it.optString("filename").trim())
        if (hash.isBlank() || filename.isBlank()) return null
        val parts = filename.split(" - ")
        val artist = if (parts.size > 1) {
            parts.dropLast(1).joinToString(" - ").trim().ifBlank { "未知" }
        } else "未知"
        val title = if (parts.size > 1) parts.last().trim() else filename
        if (title.isBlank()) return null
        val cover = normalizeCover(it.optJSONObject("trans_param")?.optString("union_cover"))
            ?: normalizeCover(it.optString("album_image"))
            ?: normalizeCover(it.optString("img"))
        val priv = it.optInt("privilege", 0)
        val pay = it.optInt("pay_type", 0)
        val durationSec = it.optDouble("duration", 0.0)
        return Music(
            id = "kg_$hash",
            title = title,
            artist = artist,
            album = decodeEntities(it.optString("album_name")).ifBlank { null },
            coverUrl = cover,
            duration = Math.round(durationSec * 1000L).coerceAtLeast(0L),
            source = MusicSource.KUGOU.name,
            kugouHash = hash,
            kugouMixId = it.optString("album_audio_id").ifBlank { null },
            kugouAlbumId = it.optString("album_id").ifBlank { null },
            vipOnly = pay > 0 && priv > 0
        )
    }

    // ============================== 歌单详情 ==============================

    /**
     * 歌单详情：先走老版 special 链路（`/special/info` + `/special/song` 分页，qqkugou.ts:115-155），
     * 失败再退化到概念版 collection 链路（`pubsongs.kugou.com` 签名请求，qqkugou.ts:496-587）。
     * 两条链路都失败返回 null。
     */
    suspend fun playlistDetail(remoteId: String): RemotePlaylistDetail? = withContext(Dispatchers.IO) {
        playlistDetailSpecial(remoteId) ?: playlistDetailCollection(remoteId)
    }

    /** 老版 special 歌单详情（specialid） */
    private suspend fun playlistDetailSpecial(id: String): RemotePlaylistDetail? {
        var info = JSONObject()
        var total = 0
        try {
            val url = "$SPECIAL_INFO?plateform=web&appid=1005&specialid=${urlEncode(id)}"
            val resp = HttpClients.get(url, referer = "https://www.kugou.com/", ua = HttpClients.UA_DESKTOP)
            info = JSONObject(resp.textAndClose()).optJSONObject("data") ?: JSONObject()
            total = info.optInt("songcount", 0)
        } catch (e: Exception) {
            Log.w(TAG, "special info failed: $id", e)
        }

        val songs = mutableListOf<Music>()
        val pageSize = 50
        var page = 1
        val maxPages = 40 // 安全上限（最多 2000 首，对齐 qqkugou.ts:128）
        while (page <= maxPages) {
            val list = try {
                val url = "$SPECIAL_SONG?plateform=web&appid=1005&specialid=${urlEncode(id)}&page=$page&pagesize=$pageSize"
                val resp = HttpClients.get(url, referer = "https://www.kugou.com/", ua = HttpClients.UA_DESKTOP)
                JSONObject(resp.textAndClose()).optJSONObject("data")?.optJSONArray("info") ?: JSONArray()
            } catch (e: Exception) {
                Log.w(TAG, "special song page failed: $id page=$page", e)
                break
            }
            if (list.length() == 0) break
            for (i in 0 until list.length()) {
                songFromFileItem(list.optJSONObject(i) ?: continue)?.let(songs::add)
            }
            if (total > 0 && songs.size >= total) break
            if (list.length() < pageSize) break
            page++
        }
        if (songs.isEmpty()) return null

        val name = decodeEntities(info.optString("specialname")).ifBlank { "酷狗歌单 $id" }
        val creator = decodeEntities(info.optString("nickname")).ifBlank { null }
        val desc = decodeEntities(info.optString("intro")).ifBlank { null }
        return RemotePlaylistDetail(
            summary = RemotePlaylistSummary(
                source = MusicSource.KUGOU,
                remoteId = id,
                name = name,
                coverUrl = normalizeCover(info.optString("imgurl")),
                songCount = songs.size,
                creator = creator,
                description = desc,
                syncable = true
            ),
            songs = songs
        )
    }

    /** 概念版 collection 歌单详情（global_collection_id，Rs/主盐 Android 签名） */
    private suspend fun playlistDetailCollection(globalId: String): RemotePlaylistDetail? {
        val songs = mutableListOf<Music>()
        var total = 0
        var meta = JSONObject()
        val pageSize = 100
        var page = 1
        val maxPages = 50 // 对齐 qqkugou.ts:501
        while (page <= maxPages) {
            val clienttime = System.currentTimeMillis() / 1000
            val params = linkedMapOf(
                "appid" to "1005",
                "clientver" to "20489",
                "clienttime" to clienttime.toString(),
                "mid" to "-",
                "dfid" to "-",
                "uuid" to "-",
                "token" to "0",
                "userid" to "0",
                "global_collection_id" to globalId,
                "page" to page.toString(),
                "pagesize" to pageSize.toString()
            )
            // 匿名分享接口两版盐值均可（实测），固定用主盐（qqkugou.ts:521）
            params["signature"] = KugouSign.rsSign(params)
            val qs = params.map { "${it.key}=${urlEncode(it.value)}" }.joinToString("&")
            val json = try {
                val resp = HttpClients.get("$PUBSONGS?$qs", ua = KG_SHARE_UA)
                JSONObject(resp.textAndClose())
            } catch (e: Exception) {
                Log.w(TAG, "pubsongs failed: $globalId page=$page", e)
                break
            }
            if (json.optInt("error_code", 0) != 0) {
                Log.w(TAG, "pubsongs error_code=${json.optInt("error_code")}: ${json.optString("errmsg")}")
                break
            }
            val data = json.optJSONObject("data") ?: JSONObject()
            val list = data.optJSONArray("songs") ?: JSONArray()
            if (page == 1) {
                total = data.optInt("count", 0)
                meta = data.optJSONObject("list_info") ?: JSONObject()
            }
            for (i in 0 until list.length()) {
                val it = list.optJSONObject(i) ?: continue
                val filename = decodeEntities(it.optString("name").ifBlank { it.optString("filename") }.trim())
                val dash = filename.indexOf(" - ")
                val artist = if (dash > 0) filename.substring(0, dash).trim() else "未知"
                val title = if (dash > 0) filename.substring(dash + 3).trim() else filename
                val hash = it.optString("hash").uppercase()
                if (hash.isBlank() || title.isBlank()) continue
                // timelen 为毫秒；duration 为秒（qqkugou.ts:555-556）
                val timelen = optLong(it, "timelen")
                val duration = if (timelen > 0) timelen else optLong(it, "duration") * 1000L
                val cover = normalizeCover(it.optString("cover").ifBlank { it.optString("album_image") })
                songs += Music(
                    id = "kg_$hash",
                    title = title,
                    artist = artist,
                    album = null,
                    coverUrl = cover,
                    duration = duration,
                    source = MusicSource.KUGOU.name,
                    kugouHash = hash,
                    kugouMixId = it.optString("audio_id").ifBlank { null },
                    kugouAlbumId = it.optString("album_id").ifBlank { null }
                )
            }
            if (list.length() == 0) break
            if (total > 0 && songs.size >= total) break
            if (list.length() < pageSize) break
            page++
        }
        if (songs.isEmpty()) return null

        val name = decodeEntities(meta.optString("name")).ifBlank { "酷狗歌单 $globalId" }
        val cover = normalizeCover(meta.optString("pic").ifBlank { meta.optString("imgurl") })
        val creator = decodeEntities(meta.optString("list_create_username")).ifBlank { null }
        val desc = decodeEntities(meta.optString("intro")).ifBlank { null }
        return RemotePlaylistDetail(
            summary = RemotePlaylistSummary(
                source = MusicSource.KUGOU,
                remoteId = globalId,
                name = name,
                coverUrl = cover,
                songCount = songs.size,
                creator = creator,
                description = desc,
                syncable = true
            ),
            songs = songs
        )
    }

    /**
     * 歌单 / 歌手曲目通用映射（kugou.ts:106-136 `songFromKugouFileItem`）：
     * 接口只给 `filename`（"歌手 - 歌名"）与 album_id/album_audio_id，按 ` - ` 拆分。
     * `duration` 单位为**秒**，这里换算成毫秒。
     */
    internal fun songFromFileItem(it: JSONObject): Music? {
        val hash = it.optString("hash")
            .ifBlank { it.optString("320hash") }
            .ifBlank { it.optString("sqhash") }
            .uppercase()
        val filename = decodeEntities(it.optString("filename").trim())
        if (hash.isBlank() || filename.isBlank()) return null

        val parts = filename.split(" - ")
        val artist = if (parts.size > 1) {
            parts.slice(0 until parts.size - 1).joinToString(" - ").trim().ifBlank { "未知" }
        } else {
            "未知"
        }
        val title = if (parts.size > 1) parts.last().trim() else filename
        if (title.isBlank()) return null

        val cover = normalizeCover(
            it.optJSONObject("trans_param")?.optString("union_cover").orEmpty()
                .ifBlank { it.optString("album_image") }
                .ifBlank { it.optString("img") }
        )
        val priv = it.optInt("privilege", 0)
        val pay = it.optInt("pay_type", 0)
        val durationSec = it.optDouble("duration", 0.0)

        return Music(
            id = "kg_$hash",
            title = title,
            artist = artist,
            album = decodeEntities(it.optString("album_name")).ifBlank { null },
            coverUrl = cover,
            duration = (durationSec * 1000).toLong().coerceAtLeast(0L),
            source = MusicSource.KUGOU.name,
            kugouHash = hash,
            kugouMixId = it.optString("album_audio_id").ifBlank { null },
            kugouAlbumId = it.optString("album_id").ifBlank { null },
            vipOnly = pay > 0 && priv > 0
        )
    }

    /**
     * 单曲详情（链接导入遇到「单曲分享」时，按 hash 拉一首 [Music]）。
     *
     * 复用 kugou.ts:276-316 `getSongInfo.php` 链路：响应给 `songName/singerName/fileName/
     * albumid/album_audio_id/album_img/timeLength`；该接口不返回专辑名，album 记 null。
     * 远端 id 即酷狗 hash，归一化后歌曲 id 统一 `kg_<hash>`；取不到标题返回 null。
     */
    suspend fun songByHash(hash: String): Music? = withContext(Dispatchers.IO) {
        val clean = hash.removePrefix("kg_").removePrefix("kg-").trim()
        if (clean.isBlank()) return@withContext null
        try {
            val resp = HttpClients.get(
                "$SONG_INFO?cmd=playInfo&hash=${urlEncode(clean)}",
                referer = "https://m.kugou.com/",
                ua = HttpClients.UA_DESKTOP
            )
            val json = JSONObject(resp.textAndClose())
            val reqHash = json.optString("req_hash")
                .ifBlank { json.optString("hash") }
                .uppercase()
                .ifBlank { clean.uppercase() }

            val fileName = decodeEntities(json.optString("fileName").trim())
            val dash = fileName.indexOf(" - ")
            val title = decodeEntities(json.optString("songName")).ifBlank {
                if (dash > 0) fileName.substring(dash + 3).trim() else fileName
            }
            if (title.isBlank()) return@withContext null
            val artist = decodeEntities(json.optString("singerName").ifBlank { json.optString("author_name") }).ifBlank {
                if (dash > 0) fileName.substring(0, dash).trim() else "未知"
            }

            val durationSec = json.optDouble("timeLength", 0.0)
            val cover = normalizeCover(json.optString("album_img").ifBlank { json.optString("imgUrl") })
            val pay = json.optInt("pay_type", 0)
            val priv = json.optInt("privilege", 0)

            Music(
                id = "kg_$reqHash",
                title = title,
                artist = artist,
                album = null,
                coverUrl = cover,
                duration = (durationSec * 1000).toLong().coerceAtLeast(0L),
                source = MusicSource.KUGOU.name,
                kugouHash = reqHash,
                kugouMixId = json.optString("album_audio_id").ifBlank { json.optString("audio_id") }.ifBlank { null },
                kugouAlbumId = json.optString("albumid").ifBlank { json.optString("req_albumid") }.ifBlank { null },
                vipOnly = pay > 0 && priv > 0
            )
        } catch (e: Exception) {
            Log.w(TAG, "songByHash failed: $hash", e)
            null
        }
    }

    // ============================== 取流 ==============================

    /**
     * 取流：免费曲目返回直链；VIP 专享 / 无版权 `url` 为空时返回 null（kugou.ts:319-325）。
     * 直链防盗链要求 UA + Referer，必须随 [ResolvedStream.headers] 一起带到播放器。
     */
    suspend fun resolveStream(hash: String?): com.bilimusic.data.api.ResolvedStream? =
        withContext(Dispatchers.IO) {
            if (hash.isNullOrBlank()) return@withContext null
            val info = fetchSongInfo(hash) ?: return@withContext null
            if (info.url.isBlank()) return@withContext null
            com.bilimusic.data.api.ResolvedStream(
                url = info.url,
                quality = info.quality,
                headers = mapOf(
                    "User-Agent" to HttpClients.UA_DESKTOP,
                    "Referer" to "https://m.kugou.com/"
                )
            )
        }

    // ============================== 歌词 ==============================

    /**
     * 歌词：优先 KRC 逐字歌词（搜索 → 下载 → 解密）；解密失败或无候选时兜底 LRC 文本。
     * 全部失败返回 null（UI 退化为无歌词）。
     *
     * 注意：桌面端 `kugou.ts` 未实现酷狗原生歌词，KRC 链路为 Android 端按公开接口补齐；
     * KRC 解密 = Base64 → 跳 4 字节 → 16 字节异或 → zlib 解压。
     */
    suspend fun fetchLyric(song: Music): String? = withContext(Dispatchers.IO) {
        val hash = song.kugouHash ?: return@withContext null
        tryKrc(hash, song.title, song.kugouMixId ?: "", song.duration) ?: tryLrc(hash)
    }

    /** KRC 搜索 + 下载 + 解密；失败返回 null */
    private suspend fun tryKrc(
        hash: String,
        keyword: String,
        albumAudioId: String,
        durationMs: Long
    ): String? = withContext(Dispatchers.IO) {
        try {
            val dur = if (durationMs > 0) durationMs.toString() else ""
            val url = "$KRC_SEARCH?ver=1&man=yes&client=mobi&keyword=${urlEncode(keyword)}" +
                "&duration=$dur&hash=${urlEncode(hash)}&album_audio_id=${urlEncode(albumAudioId)}"
            val resp = HttpClients.get(url, referer = "https://www.kugou.com/", ua = HttpClients.UA_DESKTOP)
            val json = JSONObject(resp.textAndClose())
            val candidates = json.optJSONArray("candidates")
                ?: json.optJSONObject("data")?.optJSONArray("list")
                ?: JSONArray()
            if (candidates.length() == 0) return@withContext null

            // 接口已按匹配分排序，取第一条（kugou.ts 未做歌词，此处按公开候选顺序取首条）
            val first = candidates.optJSONObject(0) ?: return@withContext null
            val id = first.optString("id")
            val accesskey = first.optString("accesskey")
            if (id.isBlank() || accesskey.isBlank()) return@withContext null

            val dlUrl = "$KRC_DOWNLOAD?ver=1&client=pc&id=${urlEncode(id)}" +
                "&accesskey=${urlEncode(accesskey)}&fmt=krc&charset=utf8"
            val dlResp = HttpClients.get(dlUrl, referer = "https://www.kugou.com/", ua = HttpClients.UA_DESKTOP)
            val dlJson = JSONObject(dlResp.textAndClose())
            val content = dlJson.optString("content")
            if (content.isBlank()) return@withContext null
            decodeKrc(content)
        } catch (e: Exception) {
            Log.w(TAG, "tryKrc failed: $hash", e)
            null
        }
    }

    /** KRC 解密：Base64 → 跳前 4 字节 → 16 字节循环异或 → zlib 解压为 UTF-8 明文 */
    private fun decodeKrc(content: String): String? {
        return try {
            val raw = Base64.decode(content, Base64.DEFAULT)
            if (raw.size <= 4) return null
            val body = raw.copyOfRange(4, raw.size)
            val key = intArrayOf(64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, 206, 210, 110, 105)
            for (i in body.indices) {
                body[i] = (body[i].toInt() xor key[i % 16]).toByte()
            }
            val inflater = Inflater()
            inflater.setInput(body)
            val out = ByteArray(4096)
            val baos = ByteArrayOutputStream()
            var n: Int
            while (inflater.inflate(out).also { n = it } > 0) {
                baos.write(out, 0, n)
            }
            inflater.end()
            baos.toString(Charsets.UTF_8).ifBlank { null }
        } catch (e: Exception) {
            Log.w(TAG, "decodeKrc failed", e)
            null
        }
    }

    /** LRC 兜底：play/getdata `lyrics` 纯文本；无歌词返回 null */
    private suspend fun tryLrc(hash: String): String? = withContext(Dispatchers.IO) {
        try {
            val resp = HttpClients.get(
                "$LRC_GETDATA&hash=${urlEncode(hash)}",
                referer = "https://www.kugou.com/",
                ua = HttpClients.UA_DESKTOP
            )
            val json = JSONObject(resp.textAndClose())
            val lyrics = json.optString("lyrics")
                .ifBlank { json.optJSONObject("data")?.optString("lyrics").orEmpty() }
            lyrics.ifBlank { null }
        } catch (e: Exception) {
            Log.w(TAG, "tryLrc failed: $hash", e)
            null
        }
    }

    /** 进度条高潮点。
     *
     * 数据来源结论（对应 kugou.ts:292-299 与 chorus.ts:37-91）：
     * 1. **接口优先**：`getSongInfo.php` 响应的 `climax_info.start_time / end_time`（毫秒），
     *    酷狗原生高潮片段；有效区间 `end > start + 3000 && start > 0` 时返回，`fromApi = true`。
     * 2. **启发式兜底**：接口未给区间时，拉歌词按 `chorus.ts` 的重复副歌推断——
     *    能定位到 **2 段以上重复**（单句需重复 ≥4 次）才返回，`fromApi = false`；
     *    置信度不足返回 null，进度条退化为无标记，不编造时间。
     */
    suspend fun chorus(song: Music): SongChorus? = withContext(Dispatchers.IO) {
        val hash = song.kugouHash ?: return@withContext null
        val info = fetchSongInfo(hash) ?: return@withContext null

        // 接口原生高潮片段
        if (info.startMs > 0L && info.endMs > info.startMs + 3000L) {
            return@withContext SongChorus(
                startMs = info.startMs,
                endMs = info.endMs,
                segments = listOf(info.startMs..info.endMs),
                fromApi = true
            )
        }

        // 启发式：歌词重复副歌推断
        val lyric = fetchLyric(song) ?: return@withContext null
        detectChorusFromLyric(lyric, song.duration)
    }

    /** 歌词归一化：去标点 / 空白 / 大小写（对齐 chorus.ts:14-18） */
    private fun norm(s: String): String = s.lowercase().replace(
        Regex("[\\s\\-_·,，.。!！?？'\"“”‘’:;:、|/\\\\()（）\\[\\]【】{}<>《》]"),
        ""
    )

    private data class TimedLine(val timeMs: Long, val text: String)

    /** 解析 LRC / KRC 明文的首条时间轴与文本（KRC 行首 `[start,dur]` / 词标 `(start,dur,0)`） */
    private fun parseTimedLines(lyric: String): List<TimedLine> {
        val out = mutableListOf<TimedLine>()
        lyric.lines().forEach { raw ->
            val m = Regex("""\[(\d+):(\d+)(?:[.:](\d+))?]""").find(raw)
                ?: Regex("""\((\d+),(\d+)(?:[.,](\d+))?\)""").find(raw)
                ?: return@forEach
            val min = m.groupValues[1].toLongOrNull() ?: 0L
            val sec = m.groupValues[2].toLongOrNull() ?: 0L
            val frac = m.groupValues[3].let { if (it.isEmpty()) 0.0 else it.toDoubleOrNull() ?: 0.0 }
            val ms = ((min * 60 + sec) * 1000 + frac * 1000).toLong()
            val text = raw.replace(Regex("""\[[^\]]*]|\([^)]*\)"""), "").trim()
            if (text.isNotEmpty()) out += TimedLine(ms, text)
        }
        return out.sortedBy { it.timeMs }
    }

    /** 重复副歌候选（对齐 chorus.ts:56-81） */
    private class ChorusCandidate(val len: Int, val starts: List<Int>, val score: Int)

    /**
     * 启发式推断副歌（对齐 chorus.ts:37-91 `detectChorus`）：
     * 块长 1..4 句，找重复次数最多、块最长的片段；单句重复需 ≥4 次避免口头禅误判。
     * 仅当定位到 2 段以上重复副歌时返回，否则 null。
     */
    private fun detectChorusFromLyric(lyric: String, durationMs: Long): SongChorus? {
        val lines = parseTimedLines(lyric)
        val n = lines.size
        if (n < 10) return null
        val valid = lines.indices.filter { norm(lines[it].text).length >= 2 }
        if (valid.size < 8) return null

        var best: ChorusCandidate? = null
        for (len in 1..4) {
            val map = HashMap<String, MutableList<Int>>()
            for (k in 0..valid.size - len) {
                val idxs = valid.subList(k, k + len)
                val key = idxs.joinToString("\u0001") { norm(lines[it].text) }
                map.getOrPut(key) { mutableListOf() }.add(idxs[0])
            }
            for (starts in map.values) {
                if (starts.size < 2) continue
                if (len == 1 && starts.size < 4) continue
                val score = starts.size * (len * 2 - 1)
                if (best == null || score > best.score || (score == best.score && len > best.len)) {
                    best = ChorusCandidate(len, starts, score)
                }
            }
        }
        val b = best ?: return null
        // 置信度门槛：2 段以上重复副歌
        if (b.starts.size < 2) return null

        // 每段重复出现 → 一个区间：块首行时间到下一有效行时间
        val segments = b.starts.map { startIdx ->
            val at = valid.indexOf(startIdx)
            val end = if (at + 1 < valid.size) {
                lines[valid[at + 1]].timeMs
            } else {
                Math.max(lines[startIdx].timeMs + 1000L, durationMs)
            }
            val endMs = end.coerceAtLeast(lines[startIdx].timeMs + 1L)
            lines[startIdx].timeMs..endMs
        }.sortedBy { it.first }.distinct()

        if (segments.size < 2) return null
        val first = segments.first()
        return SongChorus(
            startMs = first.first,
            endMs = first.last,
            segments = segments,
            fromApi = false
        )
    }
}
