package com.bilimusic.data.api.netease

import org.json.JSONArray
import org.json.JSONObject

data class NeteaseSong(
    val id: Long,
    val name: String,
    val artists: List<NeteaseArtist> = emptyList(),
    val album: NeteaseAlbum? = null,
    val duration: Long = 0L,
    val coverUrl: String? = null,
    val genre: String = "",
    val language: String = "",
    val pop: Float = 0f
) {
    val artistName: String get() = artists.joinToString("/") { it.name }
}

data class NeteaseArtist(
    val id: Long,
    val name: String
)

data class NeteaseAlbum(
    val id: Long,
    val name: String,
    val picUrl: String? = null
)

data class NeteasePlaylist(
    val id: Long,
    val name: String,
    val coverUrl: String? = null,
    val songCount: Int = 0,
    val userId: Long = 0,
    val nickname: String = "",
    val playCount: Long = 0
)

data class NeteaseLyricLine(
    val timeMs: Long,
    val text: String,
    val endTimeMs: Long = 0L,
    val words: List<NeteaseWordTiming>? = null
)

data class NeteaseWordTiming(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val charCount: Int = 0
)

object NeteaseSongParser {
    private fun parseDuration(s: org.json.JSONObject): Long {
        val d = s.optLong("duration")
        if (d > 0) return d
        val dt = s.optLong("dt")
        if (dt > 0) return dt
        val dur = s.optInt("durationTime")
        if (dur > 0) return dur.toLong() * 1000
        return 0L
    }

    fun parseSearchResult(json: String): List<NeteaseSong> {
        val root = org.json.JSONObject(json)
        if (root.optInt("code") != 200) return emptyList()
        val result = root.optJSONObject("result") ?: return emptyList()
        val songs = result.optJSONArray("songs") ?: return emptyList()
        val list = mutableListOf<NeteaseSong>()
        for (i in 0 until songs.length()) {
            val s = songs.getJSONObject(i)
            val artists = mutableListOf<NeteaseArtist>()
            val arr = s.optJSONArray("artists") ?: s.optJSONArray("ar")
            if (arr != null) {
                for (j in 0 until arr.length()) {
                    val a = arr.getJSONObject(j)
                    artists.add(NeteaseArtist(a.optLong("id"), a.optString("name")))
                }
            }
            val album = s.optJSONObject("album") ?: s.optJSONObject("al")
            val albumObj = if (album != null) NeteaseAlbum(
                album.optLong("id"),
                album.optString("name"),
                album.optString("picUrl") ?: album.optString("pic")
            ) else null

            list.add(NeteaseSong(
                id = s.optLong("id"),
                name = s.optString("name"),
                artists = artists,
                album = albumObj,
                duration = parseDuration(s),
                coverUrl = albumObj?.picUrl,
                genre = s.optString("genre", ""),
                language = s.optString("language", ""),
                pop = s.optDouble("pop", 0.0).toFloat()
            ))
        }
        return list
    }

    fun parseDailyRecommend(json: String): List<NeteaseSong> {
        val root = org.json.JSONObject(json)
        if (root.optInt("code") != 200) return emptyList()
        val data = root.optJSONObject("data") ?: return emptyList()
        val songs = data.optJSONArray("dailySongs") ?: return emptyList()
        val list = mutableListOf<NeteaseSong>()
        for (i in 0 until songs.length()) {
            val s = songs.getJSONObject(i)
            val artists = mutableListOf<NeteaseArtist>()
            val arr = s.optJSONArray("ar") ?: s.optJSONArray("artists")
            if (arr != null) {
                for (j in 0 until arr.length()) {
                    val a = arr.getJSONObject(j)
                    artists.add(NeteaseArtist(a.optLong("id"), a.optString("name")))
                }
            }
            val album = s.optJSONObject("al") ?: s.optJSONObject("album")
            val albumObj = if (album != null) NeteaseAlbum(
                album.optLong("id"),
                album.optString("name"),
                album.optString("picUrl") ?: album.optString("pic")
            ) else null
            // Try multiple cover URL sources
            val coverUrl = albumObj?.picUrl
                ?: s.optString("coverUrl").takeIf { it.isNotBlank() }
                ?: s.optString("cover").takeIf { it.isNotBlank() }
                ?: album?.optString("picUrl")
                ?: album?.optString("pic")
            list.add(NeteaseSong(
                id = s.optLong("id"),
                name = s.optString("name"),
                artists = artists,
                album = albumObj,
                duration = s.optLong("dt", 0),
                coverUrl = coverUrl
            ))
        }
        return list
    }

    fun parseSongDetail(json: String): List<NeteaseSong> {
        val root = org.json.JSONObject(json)
        if (root.optInt("code") != 200) return emptyList()
        val songs = root.optJSONArray("songs") ?: return emptyList()
        val list = mutableListOf<NeteaseSong>()
        for (i in 0 until songs.length()) {
            val s = songs.getJSONObject(i)
            val artists = mutableListOf<NeteaseArtist>()
            val arr = s.optJSONArray("ar")
            if (arr != null) {
                for (j in 0 until arr.length()) {
                    val a = arr.getJSONObject(j)
                    artists.add(NeteaseArtist(a.optLong("id"), a.optString("name")))
                }
            }
            val album = s.optJSONObject("al")
            val albumObj = if (album != null) NeteaseAlbum(
                album.optLong("id"),
                album.optString("name"),
                album.optString("picUrl")
            ) else null

            list.add(NeteaseSong(
                id = s.optLong("id"),
                name = s.optString("name"),
                artists = artists,
                album = albumObj,
                duration = parseDuration(s),
                coverUrl = albumObj?.picUrl,
                genre = s.optString("genre", ""),
                language = s.optString("language", ""),
                pop = s.optDouble("pop", 0.0).toFloat()
            ))
        }
        return list
    }

    fun parseSongUrlRaw(json: String): String? {
        val root = org.json.JSONObject(json)
        if (root.optInt("code") != 200) return null
        val data = root.optJSONArray("data") ?: return null
        if (data.length() == 0) return null
        val first = data.getJSONObject(0)
        if (first.optInt("code") != 200) return null
        val url = first.optString("url")
        if (url.isBlank()) return null
        // Check if it's a trial clip
        val freeTrialInfo = first.optJSONObject("freeTrialInfo")
        val endType = first.optInt("endType", 0)
        // endType=1 or freeTrialInfo != null means only preview available (no VIP)
        if (freeTrialInfo != null || endType == 1) {
            return "__VIP_ONLY__"
        }
        return url
    }

    fun parsePlaylists(json: String): List<NeteasePlaylist> {
        val root = org.json.JSONObject(json)
        if (root.optInt("code") != 200) return emptyList()
        val playlist = root.optJSONArray("playlist") ?: return emptyList()
        val list = mutableListOf<NeteasePlaylist>()
        for (i in 0 until playlist.length()) {
            val p = playlist.getJSONObject(i)
            val creator = p.optJSONObject("creator")
            list.add(NeteasePlaylist(
                id = p.optLong("id"),
                name = p.optString("name"),
                coverUrl = p.optString("coverImgUrl"),
                songCount = p.optInt("trackCount"),
                userId = creator?.optLong("userId") ?: 0,
                nickname = creator?.optString("nickname") ?: "",
                playCount = p.optLong("playCount")
            ))
        }
        return list
    }

    fun parsePlaylistSongs(json: String): List<NeteaseSong> {
        val root = org.json.JSONObject(json)
        if (root.optInt("code") != 200) return emptyList()
        val pl = root.optJSONObject("playlist") ?: return emptyList()
        val trackIds = pl.optJSONArray("trackIds") ?: return emptyList()
        // Try trackIds first
        val ids = mutableListOf<Long>()
        for (i in 0 until trackIds.length()) {
            ids.add(trackIds.getJSONObject(i).optLong("id"))
        }
        // Also try tracks directly
        val tracks = pl.optJSONArray("tracks") ?: return emptyList()
        return parseTracksArray(tracks)
    }

    fun parseTracksArray(tracks: JSONArray): List<NeteaseSong> {
        val list = mutableListOf<NeteaseSong>()
        for (i in 0 until tracks.length()) {
            val s = tracks.getJSONObject(i)
            val artists = mutableListOf<NeteaseArtist>()
            val arr = s.optJSONArray("ar")
            if (arr != null) {
                for (j in 0 until arr.length()) {
                    val a = arr.getJSONObject(j)
                    artists.add(NeteaseArtist(a.optLong("id"), a.optString("name")))
                }
            }
            val album = s.optJSONObject("al")
            val albumObj = if (album != null) NeteaseAlbum(
                album.optLong("id"), album.optString("name"), album.optString("picUrl")
            ) else null

            list.add(NeteaseSong(
                id = s.optLong("id"),
                name = s.optString("name"),
                artists = artists,
                album = albumObj,
                duration = parseDuration(s),
                coverUrl = albumObj?.picUrl
            ))
        }
        return list
    }

    private fun parseUserId(json: String): Long {
        val root = org.json.JSONObject(json)
        if (root.optInt("code") != 200) return 0L
        val profile = root.optJSONObject("profile")
        return profile?.optLong("userId") ?: 0L
    }
}

private fun SongObj_getDuration(s: org.json.JSONObject): Long {
    val d = s.optLong("duration")
    if (d > 0) return d
    val dt = s.optLong("dt")
    if (dt > 0) return dt
    val dur = s.optInt("durationTime")
    if (dur > 0) return dur.toLong() * 1000
    return 0L
}

fun parseArtistSongs(json: String): List<NeteaseSong> {
    val root = org.json.JSONObject(json)
    if (root.optInt("code") != 200) return emptyList()
    val songs = root.optJSONArray("songs") ?: return emptyList()
    val list = mutableListOf<NeteaseSong>()
    for (i in 0 until songs.length()) {
        val s = songs.getJSONObject(i)
        val artists = mutableListOf<NeteaseArtist>()
        val arr = s.optJSONArray("ar")
        if (arr != null) {
            for (j in 0 until arr.length()) {
                val a = arr.getJSONObject(j)
                artists.add(NeteaseArtist(a.optLong("id"), a.optString("name")))
            }
        }
        val album = s.optJSONObject("al") ?: s.optJSONObject("album")
        val albumObj = if (album != null) NeteaseAlbum(
            album.optLong("id"), album.optString("name"),
            album.optString("picUrl").ifEmpty { album.optString("pic") }
        ) else null
        val coverUrl = albumObj?.picUrl
            ?: s.optString("coverUrl").takeIf { it.isNotBlank() }
            ?: s.optString("picUrl").takeIf { it.isNotBlank() }
            ?: album?.optString("picUrl")
            ?: album?.optString("pic")
        val dur = SongObj_getDuration(s)
        list.add(NeteaseSong(
            id = s.optLong("id"),
            name = s.optString("name"),
            artists = artists,
            album = albumObj,
            duration = dur,
            coverUrl = coverUrl
        ))
    }
    return list
}

fun parseSearchPlaylists(json: String): List<NeteasePlaylist> {
    val root = org.json.JSONObject(json)
    if (root.optInt("code") != 200) return emptyList()
    val result = root.optJSONObject("result") ?: return emptyList()
    val playlists = result.optJSONArray("playlists") ?: return emptyList()
    val list = mutableListOf<NeteasePlaylist>()
    for (i in 0 until playlists.length()) {
        val p = playlists.getJSONObject(i)
        val creator = p.optJSONObject("creator")
        list.add(NeteasePlaylist(
            id = p.optLong("id"),
            name = p.optString("name"),
            coverUrl = p.optString("coverImgUrl"),
            songCount = p.optInt("trackCount"),
            userId = creator?.optLong("userId") ?: 0,
            nickname = creator?.optString("nickname") ?: "",
            playCount = p.optLong("playCount")
        ))
    }
    return list
}

fun parseSearchArtists(json: String): List<NeteaseSong> {
    val root = org.json.JSONObject(json)
    if (root.optInt("code") != 200) return emptyList()
    val result = root.optJSONObject("result") ?: return emptyList()
    val artists = result.optJSONArray("artists") ?: return emptyList()
    val list = mutableListOf<NeteaseSong>()
    for (i in 0 until artists.length()) {
        val a = artists.getJSONObject(i)
        val name = a.optString("name")
        val id = a.optLong("id")
        val picUrl = a.optString("picUrl").ifEmpty { a.optString("img1v1Url").ifEmpty { "" } }
        val alias = a.optJSONArray("alias")
        val aliasStr = if (alias != null && alias.length() > 0) alias.optString(0) else ""
        val nameDisplay = if (aliasStr.isNotBlank()) "$name ($aliasStr)" else name
        list.add(NeteaseSong(id = id, name = nameDisplay, artists = listOf(NeteaseArtist(id, nameDisplay)),
            album = NeteaseAlbum(0, "歌手"), coverUrl = picUrl, duration = 0L))
    }
    return list
}

fun parseComments(json: String, offset: Int = 0): com.bilimusic.data.model.CommentPage {
    val root = org.json.JSONObject(json)
    if (root.optInt("code", 200) != 200) return com.bilimusic.data.model.CommentPage(emptyList(), 0, false)
    // 兼容两种格式：
    //  WEAPI: {code, data:{totalCount, hasMore, comments}}
    //  公开GET: {code, total, more, comments, hotComments, topComments}
    val data = root.optJSONObject("data")
    val comments = (data?.optJSONArray("comments") ?: root.optJSONArray("comments"))
        ?: return com.bilimusic.data.model.CommentPage(emptyList(), 0, false)
    val totalCount = if (data != null) data.optInt("totalCount", 0) else root.optInt("total", 0)
    val hasMore = if (data != null) data.optBoolean("hasMore", false) else root.optBoolean("more", false)

    val list = mutableListOf<com.bilimusic.data.model.CommentItem>()

    fun parseOne(c: org.json.JSONObject): com.bilimusic.data.model.CommentItem {
        val user = c.optJSONObject("user") ?: org.json.JSONObject()
        val timeMs = c.optLong("time", 0)
        val timeStr = if (timeMs > 0) {
            val diff = System.currentTimeMillis() - timeMs
            when {
                diff < 60_000 -> "刚刚"
                diff < 3_600_000 -> "${diff / 60_000}分钟前"
                diff < 86_400_000 -> "${diff / 3_600_000}小时前"
                diff < 604_800_000 -> "${diff / 86_400_000}天前"
                else -> java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(java.util.Date(timeMs))
            }
        } else ""
        return com.bilimusic.data.model.CommentItem(
            id = "netease_${c.optLong("commentId")}",
            userName = user.optString("nickname"),
            avatarUrl = user.optString("avatarUrl").ifEmpty { null },
            content = c.optString("content"),
            likeCount = c.optInt("likedCount", 0),
            timeStr = timeStr,
            isLiked = c.optBoolean("liked", false)
        )
    }

    // 第一页额外带上热门评论与置顶评论，并去重（按 commentId）
    if (offset <= 0) {
        (data?.optJSONArray("topComments") ?: root.optJSONArray("topComments"))?.let { arr ->
            for (i in 0 until arr.length()) list.add(parseOne(arr.getJSONObject(i)))
        }
        (data?.optJSONArray("hotComments") ?: root.optJSONArray("hotComments"))?.let { arr ->
            for (i in 0 until arr.length()) list.add(parseOne(arr.getJSONObject(i)))
        }
    }
    val seen = list.mapTo(HashSet()) { it.id }
    for (i in 0 until comments.length()) {
        val item = parseOne(comments.getJSONObject(i))
        if (seen.add(item.id)) list.add(item)
    }
    return com.bilimusic.data.model.CommentPage(list, totalCount, hasMore)
}
