package com.bilimusic.data.api.qq

import android.util.Base64
import android.util.Log
import com.bilimusic.data.api.HttpClients
import com.bilimusic.data.api.textAndClose
import com.bilimusic.data.api.ResolvedStream
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.RemotePlaylistDetail
import com.bilimusic.data.model.RemotePlaylistSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * QQ 音乐匿名接口封装（搜索 / 歌单 / 歌手 / vkey 取流 / 歌词）。
 *
 * 移植自桌面端：
 * - `bilimusic-desktop/src/main/api/qqmusic.ts`（musicu.fcg 请求体结构、字段映射、vkey）
 * - `bilimusic-desktop/src/main/api/qqkugou.ts:43-109`（qzone 歌单详情）
 * - `bilimusic-desktop/src/main/api/qqLyrics.ts:254-331`（mid→trackInfo、QRC 密文请求）
 *
 * 说明：
 * - 匿名态只能拿到免费 / 试听曲目直链；VIP 专享曲目 purl 为空，[getQqSongUrl] 返回 null，
 *   不回退到别的音源（兜底由上层做）。
 * - 所有网络调用均在 [Dispatchers.IO]，异常统一 catch 后返回 null / emptyList 并 `Log.w`。
 */
object QqApi {

    private const val TAG = "QqApi"

    /** 匿名取流 guid（桌面 qqmusic.ts:83，CgiGetVkey 要求纯数字） */
    private const val QQ_GUID = "10000"

    /** 歌手搜索结果（本地展示用，本批契约暂无歌手接口，先保留数据结构） */
    data class QqArtistBrief(
        val mid: String,
        val name: String,
        val avatar: String?,
        val musicCount: Int?
    )

    // ============================== 搜索 ==============================

    /**
     * 最近一次 musicu.fcg 响应里 `req.code`（0=成功/未知；2001 表示被要求登录，常见于
     * 出口 IP 被风控的匿名请求）。仅用于给搜索页错误态提供可读提示，不参与业务判断。
     */
    @Volatile
    var lastResponseCode: Int = 0
        private set

    /**
     * 搜索分段重试（桌面 qqmusic.ts:150-170 searchSectionWithRetry 同款）：
     * QQ 搜索接口偶发返回空列表（突发请求 / 进程内首个请求），空结果时短延迟重试，
     * 最多 3 次，延迟 350ms × attempt；仍为空则如实返回空（关键词确实无结果）。
     */
    private suspend fun <T> searchSectionWithRetry(fetch: suspend () -> List<T>): List<T> {
        for (attempt in 0 until 3) {
            try {
                val mapped = fetch()
                if (mapped.isNotEmpty()) return mapped
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "search attempt ${attempt + 1} failed: ${e.message}")
            }
            if (attempt < 2) kotlinx.coroutines.delay(350L * (attempt + 1))
        }
        return emptyList()
    }

    /** 匿名搜索歌曲（桌面 qqmusic.ts:124-144，search_type=7；7 才稳定出数据，不要改回 0） */
    suspend fun searchSongs(keyword: String, page: Int = 1, pageSize: Int = 30): List<Music> =
        withContext(Dispatchers.IO) {
            searchSectionWithRetry {
                val numPerPage = minOf(60, maxOf(1, pageSize))
                val param = JSONObject().apply {
                    put("num_per_page", numPerPage.toString())
                    put("page_num", maxOf(1, page).toString())
                    put("query", keyword)
                    put("search_type", 7)
                }
                val req = JSONObject().apply {
                    put("method", "DoSearchForQQMusicDesktop")
                    put("module", "music.search.SearchCgiService")
                    put("param", param)
                }
                val data = postMusicu(req, QqSign.comm()) ?: return@searchSectionWithRetry emptyList()
                val list = data.optJSONObject("body")?.optJSONObject("song")?.optJSONArray("list")
                    ?: return@searchSectionWithRetry emptyList()
                mapSongList(list)
            }
        }

    /** 歌单搜索（桌面 qqmusic.ts:173-211，search_type=3） */
    suspend fun searchPlaylists(keyword: String, page: Int = 1, pageSize: Int = 20): List<RemotePlaylistSummary> =
        withContext(Dispatchers.IO) {
            searchSectionWithRetry {
                val numPerPage = minOf(50, maxOf(1, pageSize))
                val param = JSONObject().apply {
                    put("num_per_page", numPerPage.toString())
                    put("page_num", maxOf(1, page).toString())
                    put("query", keyword)
                    put("search_type", 3)
                }
                val req = JSONObject().apply {
                    put("method", "DoSearchForQQMusicDesktop")
                    put("module", "music.search.SearchCgiService")
                    put("param", param)
                }
                val data = postMusicu(req, QqSign.comm()) ?: return@searchSectionWithRetry emptyList()
                val list = data.optJSONObject("body")?.optJSONObject("songlist")?.optJSONArray("list")
                    ?: return@searchSectionWithRetry emptyList()
                (0 until list.length()).mapNotNull { i -> playlistSummaryFromItem(list.getJSONObject(i)) }
            }
        }

    /** 歌手搜索（桌面 qqmusic.ts:214-246，search_type=1；mid 用于后续拉热门歌曲） */
    suspend fun searchArtists(keyword: String, page: Int = 1, pageSize: Int = 20): List<QqArtistBrief> =
        withContext(Dispatchers.IO) {
            searchSectionWithRetry {
                val numPerPage = minOf(50, maxOf(1, pageSize))
                val param = JSONObject().apply {
                    put("num_per_page", numPerPage.toString())
                    put("page_num", maxOf(1, page).toString())
                    put("query", keyword)
                    put("search_type", 1)
                }
                val req = JSONObject().apply {
                    put("method", "DoSearchForQQMusicDesktop")
                    put("module", "music.search.SearchCgiService")
                    put("param", param)
                }
                val data = postMusicu(req, QqSign.comm()) ?: return@searchSectionWithRetry emptyList()
                val list = data.optJSONObject("body")?.optJSONObject("singer")?.optJSONArray("list")
                    ?: return@searchSectionWithRetry emptyList()
                (0 until list.length()).mapNotNull { i -> artistFromItem(list.getJSONObject(i)) }
            }
        }

    /** 歌手热门歌曲（桌面 qqmusic.ts:249-266，music.web_singer_info_svr / get_singer_detail_info） */
    suspend fun getArtistSongs(singerMid: String, page: Int = 1, pageSize: Int = 50): List<Music> =
        withContext(Dispatchers.IO) {
            try {
                val num = minOf(100, maxOf(1, pageSize))
                val begin = maxOf(0, (maxOf(1, page) - 1) * num)
                val param = JSONObject().apply {
                    put("sort", 5)
                    put("singermid", singerMid)
                    put("num", num.toString())
                    put("begin", begin.toString())
                }
                val req = JSONObject().apply {
                    put("module", "music.web_singer_info_svr")
                    put("method", "get_singer_detail_info")
                    put("param", param)
                }
                val data = postMusicu(req, QqSign.comm()) ?: return@withContext emptyList()
                val list = data.optJSONArray("songlist") ?: return@withContext emptyList()
                mapSongList(list)
            } catch (e: Exception) {
                Log.w(TAG, "getArtistSongs failed: ${e.message}")
                emptyList()
            }
        }

    // ============================== 歌单详情 ==============================

    /**
     * 歌单详情（桌面 qqkugou.ts:43-109）。
     * 公开歌单匿名可拉；隐私歌单（subcode=4000）或失效歌单返回 null。
     */
    suspend fun playlistDetail(remoteId: String): RemotePlaylistDetail? = withContext(Dispatchers.IO) {
        try {
            val url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg" +
                "?type=1&json=1&utf8=1&onlysong=0&format=json" +
                "&disstid=${java.net.URLEncoder.encode(remoteId, "UTF-8")}&loginUin=0"
            HttpClients.get(url, referer = QqSign.REFERER, ua = QqSign.UA).use { resp ->
                val text = resp.textAndClose()
                if (!resp.isSuccessful) {
                    Log.w(TAG, "playlistDetail HTTP ${resp.code}")
                    return@withContext null
                }
                val root = JSONObject(text)
                val cd = root.optJSONArray("cdlist")?.optJSONObject(0) ?: return@withContext null
                val songlist = cd.optJSONArray("songlist") ?: return@withContext null
                val songs = (0 until songlist.length()).mapNotNull { i ->
                    playlistSongFromItem(songlist.getJSONObject(i))
                }
                val cover = cd.optString("logo").ifBlank {
                    cd.optString("dir_pic_url2").ifBlank { cd.optString("headurl") }
                }.ifBlank { null }
                val name = QqSign.decodeEntities(
                    cd.optString("dissname").ifBlank { "QQ音乐歌单 $remoteId" }
                )
                val creator = cd.optString("nickname").ifBlank { cd.optString("nick") }.ifBlank { null }
                val summary = RemotePlaylistSummary(
                    source = MusicSource.QQMUSIC,
                    remoteId = remoteId,
                    name = name,
                    coverUrl = cover,
                    songCount = songs.size,
                    creator = creator,
                    description = QqSign.decodeEntities(cd.optString("desc")).ifBlank { null },
                    syncable = true
                )
                RemotePlaylistDetail(summary, songs)
            }
        } catch (e: Exception) {
            Log.w(TAG, "playlistDetail failed: ${e.message}")
            null
        }
    }

    // ============================== 单曲详情 ==============================

    /**
     * 单曲详情：按 mid 拉取归一化 [Music]（桌面 songDetail 链路；trackInfo 接口见
     * `qqLyrics.ts:254-274`，字段 id/name/interval/singer/album）。
     *
     * 该接口不回传 mid，用入参补齐；拉不到曲目或标题为空返回 null。
     */
    suspend fun songByMid(mid: String): Music? = withContext(Dispatchers.IO) {
        if (mid.isBlank()) return@withContext null
        try {
            val track = trackInfoByMid(mid) ?: return@withContext null
            val name = QqSign.decodeEntities(track.optString("name").trim())
            if (name.isEmpty()) return@withContext null

            val artist = singerNames(track.optJSONArray("singer"))
                .joinToString(" / ").ifEmpty { "未知" }
            val albumObj = track.optJSONObject("album")
            val albumMid = albumObj?.optString("mid", "") ?: ""
            val albumName = QqSign.decodeEntities(albumObj?.optString("name") ?: "")
            val cover = if (albumMid.isNotEmpty()) {
                "https://y.qq.com/music/photo_new/T002R500x500M000$albumMid.jpg"
            } else null

            // 该接口 interval 为秒（桌面 qqLyrics.ts:270）
            val durationMs = maxOf(0L, Math.round(track.optDouble("interval", 0.0)).toLong() * 1000L)
            val numericId = toLong(track.opt("id"))?.takeIf { v -> v != 0L }

            Music(
                id = "qq_$mid",
                title = name,
                artist = artist,
                coverUrl = cover,
                duration = durationMs,
                source = "QQMUSIC",
                album = albumName.ifBlank { null },
                qqMid = mid,
                qqId = numericId,
                vipOnly = false
            )
        } catch (e: Exception) {
            Log.w(TAG, "songByMid failed: ${e.message}")
            null
        }
    }

    // ============================== vkey 取流 ==============================

    /**
     * vkey 取流（桌面 qqmusic.ts:321-348）。
     * VIP / 无版权曲目 purl 为空 → 返回 null；成功返回直链 + 防盗链请求头。
     */
    suspend fun getQqSongUrl(songMid: String): ResolvedStream? = withContext(Dispatchers.IO) {
        try {
            val param = JSONObject().apply {
                put("guid", QQ_GUID)
                put("songmid", JSONArray().apply { put(songMid) })
                put("songtype", JSONArray().apply { put(0) })
                put("uin", "0")
                put("loginflag", 3)
                put("platform", "20")
            }
            val req = JSONObject().apply {
                put("module", "vkey.GetVkeyServer")
                put("method", "CgiGetVkey")
                put("param", param)
            }
            // vkey comm：ct=24 / cv=0（桌面 qqmusic.ts:336）
            val data = postMusicu(req, QqSign.comm(ct = "24", cv = "0")) ?: return@withContext null
            val info = data.optJSONArray("midurlinfo")?.optJSONObject(0) ?: return@withContext null
            val purl = info.optString("purl")
            if (purl.isBlank()) return@withContext null
            val sip = data.optJSONArray("sip")?.optString(0) ?: "http://aqqmusic.tc.qq.com/"
            val url = if (purl.startsWith("http")) purl else sip + purl
            val filename = info.optString("filename")
            val quality = when {
                filename.endsWith(".flac") -> "FLAC"
                filename.endsWith(".m4a") -> "M4A"
                else -> "MP3"
            }
            val headers = mapOf(
                "Referer" to QqSign.REFERER,
                "User-Agent" to QqSign.UA
            )
            ResolvedStream(
                url = url,
                quality = "QQ音乐 $quality",
                headers = headers,
                expiresAt = 0L
            )
        } catch (e: Exception) {
            Log.w(TAG, "getQqSongUrl failed: ${e.message}")
            null
        }
    }

    // ============================== 歌词（QRC 优先，LRC 兜底） ==============================

    /**
     * 取 QRC 逐字歌词明文正文（XML 内 LyricContent 属性内容）。
     * 无 QRC / 解密失败返回 null。解密与解析见 [QqQrc]。
     *
     * @param songMid QQ 歌曲 mid
     * @param songId  已知数字 id 可省一次 mid→id 查询（可空）
     */
    suspend fun fetchRichLyricBody(songMid: String, songId: Long?): String? = withContext(Dispatchers.IO) {
        try {
            var track: JSONObject? = if (songId != null && songId > 0L) {
                JSONObject().apply {
                    put("id", songId)
                    put("name", "")
                    put("interval", 0)
                }
            } else null
            val info = trackInfoByMid(songMid)
            if (info != null) track = info
            if (track == null) return@withContext null

            val hex = fetchQrcHex(track!!)
            if (hex.isBlank()) return@withContext null
            val plain = QqQrc.decryptQrcPayload(hex)
            QqQrc.extractLyricContent(plain)
        } catch (e: Exception) {
            Log.w(TAG, "fetchRichLyricBody failed: ${e.message}")
            null
        }
    }

    /**
     * 普通 LRC 歌词兜底（QRC 拿不到时调用）。
     * 同一 PlayLyricInfo 接口，crypt=0 / qrc=0 / lrc=1，返回 data.lrc 明文。
     */
    suspend fun fetchPlainLrc(songMid: String, songId: Long?): String? = withContext(Dispatchers.IO) {
        try {
            var track: JSONObject? = if (songId != null && songId > 0L) {
                JSONObject().apply {
                    put("id", songId)
                    put("name", "")
                    put("interval", 0)
                }
            } else null
            val info = trackInfoByMid(songMid)
            if (info != null) track = info
            if (track == null) return@withContext null

            val param = buildLyricParam(track!!, crypt = 0, qrc = 0, lrc = 1)
            val req = JSONObject().apply {
                put("module", "music.musichallSong.PlayLyricInfo")
                put("method", "GetPlayLyricInfo")
                put("param", param)
            }
            val data = postMusicu(req, lyricComm()) ?: return@withContext null
            val lrc = data.optString("lrc")
            lrc.ifBlank { null }
        } catch (e: Exception) {
            Log.w(TAG, "fetchPlainLrc failed: ${e.message}")
            null
        }
    }

    // ============================== 内部实现 ==============================

    /** musicu.fcg 统一 POST：body = {comm, req}，返回 req.data 节点（失败 null） */
    internal suspend fun musicu(req: JSONObject, comm: JSONObject): JSONObject? = postMusicu(req, comm)

    /** musicu.fcg 统一 POST：body = {comm, req}，返回 req.data 节点（失败 null） */
    private suspend fun postMusicu(req: JSONObject, comm: JSONObject): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("comm", comm)
                put("req", req)
            }.toString()
            HttpClients.postJson(
                QqSign.MUSICU_URL,
                body,
                headers = mapOf("Content-Type" to "application/json"),
                referer = QqSign.REFERER,
                ua = QqSign.UA
            ).use { resp ->
                val text = resp.textAndClose()
                if (!resp.isSuccessful) {
                    Log.w(TAG, "musicu HTTP ${resp.code}")
                    return@withContext null
                }
                val root = JSONObject(text)
                val reqNode = root.optJSONObject("req")
                lastResponseCode = reqNode?.optInt("code", 0) ?: 0
                reqNode?.optJSONObject("data")
            }
        } catch (e: Exception) {
            Log.w(TAG, "postMusicu failed: ${e.message}")
            null
        }
    }

    /** 歌曲数组 → Music 列表（搜索结果与歌手歌曲列表结构一致，桌面 qqmusic.ts:93-121） */
    private fun mapSongList(list: JSONArray): List<Music> =
        (0 until list.length()).mapNotNull { i -> songFromItem(list.getJSONObject(i)) }

    /** 歌曲 item → Music（榜单曲目与搜索结果同构，供 [QqChartsApi] 复用） */
    internal fun songFromItem(it: JSONObject): Music? {
        val mid = it.optString("mid", "")
        val rawName = it.opt("name")?.toString() ?: it.opt("title")?.toString() ?: ""
        val name = QqSign.decodeEntities(rawName.trim())
        if (mid.isEmpty() || name.isEmpty()) return null

        val artist = singerNames(it.optJSONArray("singer")).joinToString(" / ")
        val artistName = artist.ifEmpty { "未知" }

        val albumObj = it.optJSONObject("album")
        val albumMid = albumObj?.optString("mid", "") ?: ""
        val albumName = QqSign.decodeEntities(albumObj?.optString("name") ?: "")
        val cover = if (albumMid.isNotEmpty()) {
            "https://y.qq.com/music/photo_new/T002R500x500M000$albumMid.jpg"
        } else null

        // interval 为秒；部分返回 int64 包装 {value}（桌面 qqmusic.ts:106）
        val intervalObj = it.optJSONObject("interval")
        val iv = when {
            intervalObj != null -> intervalObj.optDouble("value", 0.0)
            else -> it.optDouble("interval", 0.0)
        }
        val durationMs = maxOf(0L, Math.round(iv).toLong() * 1000L)

        // pay.play：0 免费 1 VIP；time_free>0 表示前 N 秒可试听（桌面 qqmusic.ts:86-90）
        val pay = it.optJSONObject("pay")
        val vipOnly = pay != null &&
            pay.optInt("pay_play", 0) == 1 &&
            pay.optDouble("time_free", 0.0) <= 0.0

        val numericId = toLong(it.opt("id"))?.takeIf { v -> v != 0L }

        return Music(
            id = "qq_$mid",
            title = name,
            artist = artistName,
            coverUrl = cover,
            duration = durationMs,
            source = "QQMUSIC",
            album = albumName.ifBlank { null },
            qqMid = mid,
            qqId = numericId,
            vipOnly = vipOnly
        )
    }

    /** qzone 歌单曲目映射（桌面 qqkugou.ts:63-90） */
    private fun playlistSongFromItem(it: JSONObject): Music? {
        val songid = toLong(it.opt("songid") ?: it.opt("songId"))
        val songmid = it.optString("songmid").ifBlank { it.optString("mid") }
        if (songid == null && songmid.isBlank()) return null
        val rawName = it.opt("songname")?.toString() ?: it.opt("title")?.toString() ?: ""
        val name = QqSign.decodeEntities(rawName.trim())
        if (name.isEmpty()) return null

        val singerArr = it.optJSONArray("singer") ?: it.optJSONArray("singers")
        val artist = singerNames(singerArr).joinToString(" / ")
        val artistName = artist.ifEmpty { "未知" }

        val albumName = QqSign.decodeEntities(
            it.optString("albumname").ifBlank { it.optJSONObject("album")?.optString("name") ?: "" }
        )
        val albummid = it.optString("albummid")
        val cover = if (albummid.isNotEmpty()) {
            "https://y.qq.com/music/photo_new/T002R500x500M000$albummid.jpg"
        } else null

        val iv = it.optDouble("interval", 0.0).let { d -> if (d == 0.0) it.optDouble("duration", 0.0) else d }
        val durationMs = maxOf(0L, Math.round(iv).toLong() * 1000L)

        return Music(
            id = "qq_${songmid.ifBlank { songid?.toString() ?: "" }}",
            title = name,
            artist = artistName,
            coverUrl = cover,
            duration = durationMs,
            source = "QQMUSIC",
            album = albumName.ifBlank { null },
            qqMid = songmid.ifBlank { null },
            qqId = songid,
            vipOnly = false
        )
    }

    private fun playlistSummaryFromItem(it: JSONObject): RemotePlaylistSummary? {
        val id = it.optString("dissid", "")
        if (id.isEmpty()) return null
        val name = QqSign.decodeEntities(
            it.optString("dissname").trim().ifBlank { "QQ音乐歌单 $id" }
        )
        val cover = it.optString("imgurl").ifBlank { null }
        val count = it.optInt("song_count", it.optInt("songnum", 0))
        val creator = it.optJSONObject("creator")?.optString("name")
            ?: it.optString("nick").ifBlank { null }
        return RemotePlaylistSummary(
            source = MusicSource.QQMUSIC,
            remoteId = id,
            name = name,
            coverUrl = cover,
            songCount = count,
            creator = creator,
            description = null,
            syncable = true
        )
    }

    private fun artistFromItem(it: JSONObject): QqArtistBrief? {
        val mid = it.optString("singerMID", "")
        if (mid.isEmpty()) return null
        val name = QqSign.decodeEntities(
            it.optString("singerName").trim().ifBlank { "歌手 $mid" }
        )
        val avatar = it.optString("singerPic").ifBlank { null }
        val musicCount = it.optInt("songNum", 0).takeIf { v -> v > 0 }
        return QqArtistBrief(mid, name, avatar, musicCount)
    }

    private fun singerNames(arr: JSONArray?): List<String> {
        arr ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            QqSign.decodeEntities(o.optString("name")).ifBlank { null }
        }
    }

    // ============================== 歌词内部 ==============================

    /** mid → 数字 id + 元信息（桌面 qqLyrics.ts:254-274） */
    private suspend fun trackInfoByMid(songMid: String): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val url = "https://c.y.qq.com/v8/fcg-bin/fcg_play_single_song.fcg" +
                "?songmid=${java.net.URLEncoder.encode(songMid, "UTF-8")}&platform=yqq&format=json"
            HttpClients.get(url, referer = QqSign.REFERER, ua = QqSign.UA).use { resp ->
                val text = resp.textAndClose()
                if (!resp.isSuccessful) {
                    Log.w(TAG, "trackInfoByMid HTTP ${resp.code}")
                    return@withContext null
                }
                val root = JSONObject(text)
                val data = root.optJSONArray("data") ?: root.optJSONObject("data")
                when (data) {
                    is JSONArray -> data.optJSONObject(0)
                    is JSONObject -> data
                    else -> null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "trackInfoByMid failed: ${e.message}")
            null
        }
    }

    /**
     * 取 QRC 密文（hex）。comm 为「听屿」实测可用的移动端指纹（桌面 qqLyrics.ts:281-292）。
     */
    private suspend fun fetchQrcHex(track: JSONObject): String {
        val param = buildLyricParam(track, crypt = 1, qrc = 1, lrc = 0)
        val req = JSONObject().apply {
            put("module", "music.musichallSong.PlayLyricInfo")
            put("method", "GetPlayLyricInfo")
            put("param", param)
        }
        val body = JSONObject().apply {
            put("comm", lyricComm())
            put("req", req)
        }.toString()
        return withContext(Dispatchers.IO) {
            try {
                HttpClients.postJson(
                    QqSign.MUSICU_URL,
                    body,
                    headers = mapOf("Content-Type" to "application/json", "Cookie" to "tmeLoginType=-1;"),
                    ua = "okhttp/3.14.9"
                ).use { resp ->
                    val text = resp.textAndClose()
                    if (!resp.isSuccessful) {
                        Log.w(TAG, "fetchQrcHex HTTP ${resp.code}")
                        return@withContext ""
                    }
                    val root = JSONObject(text)
                    val reqNode = root.optJSONObject("req")
                    if (reqNode?.optInt("code", 0) != 0 && root.optInt("code", 0) != 0) {
                        Log.w(TAG, "fetchQrcHex code=${root.optInt("code")}/${reqNode?.optInt("code")}")
                        return@withContext ""
                    }
                    reqNode?.optJSONObject("data")?.optString("lyric") ?: ""
                }
            } catch (e: Exception) {
                Log.w(TAG, "fetchQrcHex failed: ${e.message}")
                ""
            }
        }
    }

    /** PlayLyricInfo 公共 comm（桌面 qqLyrics.ts:281-292，移动端极速版指纹） */
    private fun lyricComm(): JSONObject = JSONObject().apply {
        put("ct", 11)
        put("cv", "1003006")
        put("v", "1003006")
        put("os_ver", "15")
        put("phonetype", "24122RKC7C")
        put("rom", "Redmi/miro/miro:15/AE3A.240806.005/OS2.0.102.0.VOMCNXM:user/release-keys")
        put("tmeAppID", "qqmusiclight")
        put("nettype", "NETWORK_WIFI")
        put("udid", "0")
        put("uid", "0")
    }

    /** 构造 PlayLyricInfo param（桌面 qqLyrics.ts:293-314） */
    private fun buildLyricParam(
        track: JSONObject,
        crypt: Int,
        qrc: Int,
        lrc: Int
    ): JSONObject {
        val singerArr = track.optJSONArray("singer")
        val singerName = singerNames(singerArr).joinToString(", ")
        val albumName = track.optJSONObject("album")?.optString("name") ?: ""
        val trackName = track.optString("name")?.toString() ?: ""
        val interval = track.optInt("interval", 0)
        return JSONObject().apply {
            put("albumName", b64(albumName))
            put("crypt", crypt)
            put("ct", 19)
            put("cv", 2111)
            put("interval", interval)
            put("lrc_t", if (lrc == 1) 1 else 0)
            put("qrc", qrc)
            put("qrc_t", 0)
            put("roma", 1)
            put("roma_t", 0)
            put("singerName", b64(singerName))
            put("songID", track.optLong("id", 0))
            put("songName", b64(trackName))
            put("trans", 1)
            put("trans_t", 0)
            put("type", 0)
        }
    }

    private fun b64(s: String): String =
        Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    private fun toLong(v: Any?): Long? = when (v) {
        null -> null
        is Number -> v.toLong()
        is String -> v.toLongOrNull()
        else -> null
    }
}
