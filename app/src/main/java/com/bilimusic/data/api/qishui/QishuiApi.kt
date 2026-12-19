package com.bilimusic.data.api.qishui

import android.util.Log
import com.bilimusic.data.api.HttpClients
import com.bilimusic.data.api.textAndClose
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.RemotePlaylistDetail
import com.bilimusic.data.model.RemotePlaylistSummary
import com.bilimusic.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 汽水音乐（字节）匿名接口封装。
 *
 * 协议移植自 npm 包 `qishui-music-api@0.2.2`（protocol/client/catalog 段）：
 * - 先匿名换取 `client_token`（`open.qishui.com/api/luna/v1/platform/client/token/get/`）；
 * - 业务请求走 `open.douyin.com` 同前缀路径，POST JSON，header 带 `access-token`；
 * - 匿名态取不到音频流，因此本层不提供任何 StreamResolver，播放兜底由上层 B 站链路处理。
 *
 * 说明：
 * - 所有网络调用均在 [Dispatchers.IO]，异常统一 catch 后 `Log.w` 并返回 null / emptyList，绝不抛异常；
 * - 28001008 等 token 过期错误码，仅对可重放读路径（搜索 / 歌单详情 / 单曲详情）清缓存重试一次；
 * - 解析逻辑拆成文件级 internal 纯函数（[qishuiTrackToMusic] / [parseQishuiTracks] /
 *   [parseQishuiPlaylists] / [qishuiPlaylistToSummary] / [parseQishuiPlaylistDetail] /
 *   [parseQishuiLyric] / [qishuiLyricToLrc] / [qishuiImageUrl]），便于单测与验证脚本复核。
 */
@Singleton
class QishuiApi @Inject constructor(
    private val preferences: AppPreferences
) {

    private companion object {
        const val TAG = "QishuiApi"
        const val QISHUI_UA = "LunaOpenSDK/1.0.10"
        const val PREFIX = "/api/luna/v1/platform"
        const val TOKEN_HOST = "https://open.qishui.com"
        const val BUSINESS_HOST = "https://open.douyin.com"

        /** 视为 token 过期 / 需要重新授权的错误码（重点 28001008） */
        val AUTH_CODES = setOf(28001008, 28001003, 28001007, 10007)

        /** 允许过期重试的可重放读路径（账号写操作不在此列） */
        val RETRYABLE_READS = setOf("/search/", "/playlist/detail/", "/media/mget/")

        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }

    private val client: OkHttpClient = HttpClients.client.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    /** 内存缓存的匿名 client_token；并发刷新由 [tokenMutex] 单飞保护 */
    @Volatile
    private var cachedToken: String? = null

    /** token 的「代」值：每次失效 / 刷新自增，便于并发失效判定与排查 */
    @Volatile
    private var tokenGeneration: Long = 0L

    private val tokenMutex = Mutex()

    // ============================== 对外契约 ==============================

    /** 关键词搜索歌曲；page 从 1 开始。失败 / 无结果返回 emptyList。 */
    suspend fun searchTracks(keyword: String, page: Int = 1, pageSize: Int = 30): List<Music> =
        withContext(Dispatchers.IO) {
            try {
                val safePage = page.coerceAtLeast(1)
                val safeSize = pageSize.coerceAtLeast(1)
                val offset = (safePage - 1) * safeSize
                val searchId = UUID.randomUUID().toString()
                val body = JSONObject().apply {
                    put("q", keyword)
                    put("cursor", offset.toString())
                    put("search_id", searchId)
                    put("from_search_id", searchId)
                    put("search_method", "input")
                    put("search_type", "track")
                    put("search_scene", "normal")
                    put("scene_name", "search")
                    put("ab_param", "")
                    put("last_viewed_media", JSONObject())
                }
                val data = platformPost("/search/", body) ?: return@withContext emptyList()
                parseQishuiTracks(data)
            } catch (e: Exception) {
                Log.w(TAG, "searchTracks failed: ${e.message}")
                emptyList()
            }
        }

    /** 关键词搜索歌单；page 从 1 开始。失败 / 无结果返回 emptyList。 */
    suspend fun searchPlaylists(keyword: String, page: Int = 1, pageSize: Int = 20): List<RemotePlaylistSummary> =
        withContext(Dispatchers.IO) {
            try {
                val safePage = page.coerceAtLeast(1)
                val safeSize = pageSize.coerceAtLeast(1)
                val offset = (safePage - 1) * safeSize
                val searchId = UUID.randomUUID().toString()
                val body = JSONObject().apply {
                    put("q", keyword)
                    put("cursor", offset.toString())
                    put("search_id", searchId)
                    put("from_search_id", searchId)
                    put("search_method", "input")
                    put("search_type", "playlist")
                    put("search_scene", "normal")
                    put("scene_name", "search")
                    put("ab_param", "")
                    put("last_viewed_media", JSONObject())
                }
                val data = platformPost("/search/", body) ?: return@withContext emptyList()
                parseQishuiPlaylists(data)
            } catch (e: Exception) {
                Log.w(TAG, "searchPlaylists failed: ${e.message}")
                emptyList()
            }
        }

    /** 歌单详情：只拉第一页（100 首）；曲目为空 / 失败返回 null。 */
    suspend fun playlistDetail(remoteId: String): RemotePlaylistDetail? =
        withContext(Dispatchers.IO) {
            try {
                val body = JSONObject().apply {
                    put("playlist_id", remoteId)
                    put("owner_id", "")
                    put("count", 100)
                    put("cursor", "0")
                    put("type", JSONObject.NULL)
                }
                val data = platformPost("/playlist/detail/", body) ?: return@withContext null
                parseQishuiPlaylistDetail(data, remoteId)
            } catch (e: Exception) {
                Log.w(TAG, "playlistDetail failed: ${e.message}")
                null
            }
        }

    /**
     * 取原始逐字歌词（`[行起点,行时长]<字相对起点,字时长,0>字...`）。
     * 不再压成普通 LRC，交给统一解析层保留逐字时间；失败 / 无歌词返回 null。
     */
    suspend fun fetchLyric(trackId: String): String? =
        withContext(Dispatchers.IO) {
            try {
                val media = JSONObject().apply {
                    put("id", trackId)
                    put("type", "track")
                }
                val body = JSONObject().apply {
                    put("media_list", JSONArray().apply { put(media) })
                    put("card_context", JSONObject())
                }
                val data = platformPost("/media/mget/", body) ?: return@withContext null
                parseQishuiLyric(data, trackId)
            } catch (e: Exception) {
                Log.w(TAG, "fetchLyric failed: ${e.message}")
                null
            }
        }

    // ============================== 协议链路 ==============================

    /** 取 / 复用匿名 client_token；并发进入时单飞，拿到锁后再复查一次是否已被别的协程刷新。 */
    private suspend fun ensureToken(): String? = tokenMutex.withLock {
        cachedToken?.let { return@withLock it }
        val fresh = fetchClientToken() ?: return@withLock null
        cachedToken = fresh
        tokenGeneration++
        fresh
    }

    private fun invalidateToken() {
        cachedToken = null
        tokenGeneration++
    }

    /** 匿名换取 client_token；缺失 / 失败返回 null。 */
    private suspend fun fetchClientToken(): String? {
        val deviceId = preferences.getOrCreateQishuiDeviceId()
        val url = buildUrl(
            path = "/client/token/get/",
            host = TOKEN_HOST,
            extras = mapOf("trigger_type" to "cold_start"),
            deviceId = deviceId
        )
        val request = Request.Builder().url(url).get()
            .header("User-Agent", QISHUI_UA)
            .build()
        return try {
            client.newCall(request).execute().use { resp ->
                val text = resp.textAndClose()
                if (!resp.isSuccessful) {
                    Log.w(TAG, "fetchClientToken HTTP ${resp.code}")
                    return@use null
                }
                val root = JSONObject(text)
                val token = root.optString("client_token", "")
                if (token.isBlank()) {
                    Log.w(TAG, "fetchClientToken: client_token missing")
                    return@use null
                }
                token
            }
        } catch (e: Exception) {
            Log.w(TAG, "fetchClientToken failed: ${e.message}")
            null
        }
    }

    /** 单次业务 POST 的结果载体：data 为响应 `data` 节点；authExpired 命中 token 过期码；failed 为整体失败。 */
    private class PostResult(
        val data: JSONObject?,
        val authExpired: Boolean,
        val failed: Boolean
    )

    private suspend fun postOnce(path: String, body: JSONObject, token: String): PostResult {
        val deviceId = preferences.getOrCreateQishuiDeviceId()
        val url = buildUrl(path, BUSINESS_HOST, emptyMap(), deviceId)
        val payload = body.apply { put("common_params", JSONObject()) }
        val request = Request.Builder().url(url)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", QISHUI_UA)
            .header("Content-Type", "application/json")
            .header("access-token", token)
            .build()
        return try {
            client.newCall(request).execute().use { resp ->
                val text = resp.textAndClose()
                if (!resp.isSuccessful) {
                    Log.w(TAG, "$path HTTP ${resp.code}")
                    return@use PostResult(null, resp.code == 401 || resp.code == 403, true)
                }
                val root = JSONObject(text)
                val errNo = root.optInt("err_no", 0)
                val dataObj = root.optJSONObject("data")
                val innerCode = dataObj?.optInt("error_code", 0) ?: 0
                val code = if (errNo != 0) errNo else innerCode
                if (code != 0) {
                    val auth = AUTH_CODES.contains(code)
                    Log.w(TAG, "$path error_code=$code auth=$auth")
                    return@use PostResult(null, auth, true)
                }
                PostResult(dataObj, false, false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "$path failed: ${e.message}")
            PostResult(null, false, true)
        }
    }

    /** 业务 POST 主链路：token 过期且路径可重放时，清缓存重取 token 后只重试一次。 */
    private suspend fun platformPost(path: String, body: JSONObject): JSONObject? {
        var token = ensureToken() ?: return null
        var result = postOnce(path, body, token)
        if (result.authExpired && RETRYABLE_READS.contains(path)) {
            invalidateToken()
            token = ensureToken() ?: return null
            result = postOnce(path, body, token)
        }
        if (result.failed) return null
        return result.data
    }

    /** 拼装公共 query（顺序与协议包保持一致，便于排查）。 */
    private fun buildUrl(
        path: String,
        host: String,
        extras: Map<String, String>,
        deviceId: String
    ): HttpUrl {
        val url = (host + PREFIX + path).toHttpUrl().newBuilder()
        url.addQueryParameter("aid", "765213")
        url.addQueryParameter("app_id", "765213")
        url.addQueryParameter("app_name", "byte_autoservice_lite")
        url.addQueryParameter("version_code", "100010")
        url.addQueryParameter("version_name", "1.0.10")
        url.addQueryParameter("channel", "bydSong")
        url.addQueryParameter("sdk_aid", "753999")
        url.addQueryParameter("caller_name", "luna_open_sdk")
        url.addQueryParameter("sdk_version_code", "100000100")
        url.addQueryParameter("sdk_version_name", "0.0.1")
        url.addQueryParameter("sdk_channel", "Test")
        url.addQueryParameter("vehicle_type", "BYD")
        url.addQueryParameter("device_brand", "BYD")
        url.addQueryParameter("device_type", "BYD")
        url.addQueryParameter("device_platform", "android")
        url.addQueryParameter("resolution", "1920x1080")
        url.addQueryParameter("os_version", "13")
        url.addQueryParameter("ac", "wifi")
        url.addQueryParameter("device_id", deviceId)
        url.addQueryParameter("did", deviceId)
        url.addQueryParameter("iid", deviceId)
        url.addQueryParameter("vehicle_id", "qishui-$deviceId")
        url.addQueryParameter("_timestamp", (System.currentTimeMillis() / 1000).toString())
        url.addQueryParameter("_nonce", randomNonce())
        extras.forEach { (k, v) -> url.addQueryParameter(k, v) }
        return url.build()
    }

    private fun randomNonce(): String = SecureRandom().nextInt(65536).toString()
}

// ============================== 解析纯函数（internal，便于单测复核） ==============================

/**
 * 搜索结果分组定位：优先 `id == groupId` 的组；找不到则回退 `result_groups[0]`。
 */
internal fun findSearchGroup(groups: JSONArray, groupId: String): JSONObject? {
    var first: JSONObject? = null
    for (i in 0 until groups.length()) {
        val g = groups.optJSONObject(i) ?: continue
        if (first == null) first = g
        if (g.optString("id") == groupId) return g
    }
    return first
}

/**
 * display_info.cover_url / url_cover → https 图片地址。
 *
 * - 字符串：仅 `https://` 开头返回，否则 null；
 * - 对象：取 `urls` 数组中第一个 https:// 字符串；`uri` 存在且 url 以 "/" 结尾时拼接
 *   `uri` 与可选 `template_prefix` 后缀；否则 url 原样返回。
 */
internal fun qishuiImageUrl(raw: Any?): String? {
    when (raw) {
        is String -> return if (raw.startsWith("https://")) raw else null
        is JSONObject -> {
            val urls = raw.optJSONArray("urls")
            var url: String? = null
            if (urls != null) {
                for (i in 0 until urls.length()) {
                    val u = urls.optString(i)
                    if (u.startsWith("https://")) {
                        url = u
                        break
                    }
                }
            }
            if (url.isNullOrEmpty()) return null
            val uri = raw.optString("uri")
            val templatePrefix = raw.optString("template_prefix")
            if (uri.isNotBlank() && url.endsWith("/")) {
                val suffix = if (templatePrefix.isNotBlank()) "~$templatePrefix-image.image" else ""
                return url + uri + suffix
            }
            return url
        }
        else -> return null
    }
}

/**
 * 汽水 track 实体 → 统一 [Music]。
 *
 * 兼容多种包裹形态：`item.entity.track` / `item.track` /
 * `item.entity.media.track_entity` / `item.track_entity` / 本体即 track。
 * id 必须为纯数字，否则丢弃该条。
 */
internal fun qishuiTrackToMusic(raw: Any?): Music? {
    val item = raw as? JSONObject ?: return null
    val entity = item.optJSONObject("entity")
    val track: JSONObject? = entity?.optJSONObject("track")
        ?: entity?.optJSONObject("media")?.optJSONObject("track_entity")
        ?: item.optJSONObject("track")
        ?: item.optJSONObject("track_entity")
        ?: entity
    val trackObj = track ?: return null

    val base = trackObj.optJSONObject("base_info") ?: return null
    val id = base.optString("id").takeIf { it.isNotBlank() }
        ?: trackObj.optString("id").takeIf { it.isNotBlank() }
        ?: return null
    if (!Regex("^\\d+$").matches(id)) return null

    val related = trackObj.optJSONObject("related_info")
    val artistLinks = related?.optJSONArray("artist_links")
    val composers = base.optJSONObject("song_maker_team")?.optJSONArray("composers")
    val artistArr = when {
        artistLinks != null && artistLinks.length() > 0 -> artistLinks
        else -> composers
    }
    val artistNames = artistArr?.let { arr ->
        (0 until arr.length()).mapNotNull {
            arr.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() }
        }
    } ?: emptyList()
    val artist = artistNames.joinToString(" / ").ifBlank { "未知" }

    val album = related?.optJSONObject("album_link")
        ?.optString("name")?.ifBlank { null }
    val cover = qishuiImageUrl(trackObj.optJSONObject("display_info")?.opt("cover_url"))
    val duration = base.optLong("duration_ms", 0L)

    return Music(
        id = "qishui-$id",
        title = base.optString("name").ifBlank { "未知" },
        artist = artist,
        coverUrl = cover,
        duration = duration,
        album = album,
        source = MusicSource.QISHUI.name,
        qishuiId = id
    )
}

/** 搜索歌曲响应 `data` → [Music] 列表。 */
internal fun parseQishuiTracks(json: JSONObject): List<Music> {
    val groups = json.optJSONArray("result_groups") ?: return emptyList()
    val group = findSearchGroup(groups, "tracks") ?: return emptyList()
    val items = group.optJSONArray("data") ?: return emptyList()
    return (0 until items.length()).mapNotNull { qishuiTrackToMusic(items.opt(it)) }
}

/** 搜索歌单响应 `data` → [RemotePlaylistSummary] 列表。 */
internal fun parseQishuiPlaylists(json: JSONObject): List<RemotePlaylistSummary> {
    val groups = json.optJSONArray("result_groups") ?: return emptyList()
    val group = findSearchGroup(groups, "playlists") ?: return emptyList()
    val items = group.optJSONArray("data") ?: return emptyList()
    return (0 until items.length()).mapNotNull { i ->
        val item = items.optJSONObject(i) ?: return@mapNotNull null
        val playlist = item.optJSONObject("entity")?.optJSONObject("playlist") ?: item
        qishuiPlaylistToSummary(playlist)
    }
}

/**
 * 汽水歌单实体 → [RemotePlaylistSummary]。
 * `source` 固定为 [MusicSource.QISHUI]；`syncable = true`。
 */
internal fun qishuiPlaylistToSummary(raw: Any?): RemotePlaylistSummary? {
    val item = raw as? JSONObject ?: return null
    val base = item.optJSONObject("base_info") ?: return null
    val remoteId = base.optString("id").takeIf { it.isNotBlank() } ?: return null
    val name = base.optString("title").ifBlank { base.optString("name") }.ifBlank { "未命名歌单" }
    val cover = qishuiImageUrl(item.optJSONObject("display_info")?.opt("url_cover"))
    val songCount = item.optJSONObject("resource_cnt")?.optInt("track_cnt", 0) ?: 0
    val creator = item.optJSONObject("relation_info")?.optJSONObject("owner")
        ?.optString("nickname")?.ifBlank { null }
    val description = base.optString("desc").ifBlank { null }
    return RemotePlaylistSummary(
        source = MusicSource.QISHUI,
        remoteId = remoteId,
        name = name,
        coverUrl = cover,
        songCount = songCount,
        creator = creator,
        description = description,
        syncable = true
    )
}

/**
 * 歌单详情响应 `data` → [RemotePlaylistDetail]。
 *
 * `media_entities[]` 逐项取 `track_entity` 转 [Music]；曲目为空返回 null。
 * summary 覆写 `remoteId` 为传入 id；`track_cnt` 缺失（0）时曲目数用 `songs.size`。
 */
internal fun parseQishuiPlaylistDetail(json: JSONObject, remoteId: String): RemotePlaylistDetail? {
    val mediaEntities = json.optJSONArray("media_entities") ?: return null
    val songs = (0 until mediaEntities.length()).mapNotNull { i ->
        val ent = mediaEntities.optJSONObject(i) ?: return@mapNotNull null
        ent.optJSONObject("track_entity")?.let { qishuiTrackToMusic(it) }
    }
    if (songs.isEmpty()) return null

    val baseSummary = json.optJSONObject("playlist")?.let { qishuiPlaylistToSummary(it) }
    val fallbackSummary = RemotePlaylistSummary(
        source = MusicSource.QISHUI,
        remoteId = remoteId,
        name = "未命名歌单",
        syncable = true
    )
    val summary = (baseSummary ?: fallbackSummary).copy(
        remoteId = remoteId,
        songCount = when {
            baseSummary == null -> songs.size
            baseSummary.songCount == 0 -> songs.size
            else -> baseSummary.songCount
        }
    )
    return RemotePlaylistDetail(summary, songs)
}

/**
 * 单曲详情 / 歌词响应 `data` → LRC 文本。
 * 在 `media_list[]` 中按 `media_id` 或 `track_entity.base_info.id` 匹配目标曲目，
 * 取 `display_info.lyric_info.lyric_entity.content`（空则回退 `lyric_info.content`）。
 */
internal fun parseQishuiLyric(json: JSONObject, trackId: String): String? {
    val mediaList = json.optJSONArray("media_list") ?: return null
    for (i in 0 until mediaList.length()) {
        val item = mediaList.optJSONObject(i) ?: continue
        val trackEntity = item.optJSONObject("track_entity") ?: continue
        val baseId = trackEntity.optJSONObject("base_info")?.optString("id") ?: ""
        if (item.optString("media_id") != trackId && baseId != trackId) continue
        val lyricInfo = trackEntity.optJSONObject("display_info")?.optJSONObject("lyric_info") ?: continue
        val content = lyricInfo.optJSONObject("lyric_entity")?.optString("content")
            ?: lyricInfo.optString("content")
        val raw = content?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return raw
    }
    return null
}

/**
 * 逐字歌词 → 普通 LRC 文本。
 *
 * 逐字格式：每行 `[行起点ms,行时长]<字起点,字时长,0>字...`。
 * 只拼接文字（丢弃时间标签），输出 `[mm:ss.xx]文本`；全部为空返回 null。
 */
internal fun qishuiLyricToLrc(content: String?): String? {
    if (content.isNullOrBlank()) return null
    val lines = mutableListOf<String>()
    val lineRegex = Regex("^\\[(\\d+),(\\d+)\\](.*)$")
    val wordRegex = Regex("<(\\d+),(\\d+),\\d+>([^<]*)")
    content.lineSequence().forEach { rawLine ->
        val line = rawLine.trim()
        val lm = lineRegex.matchEntire(line) ?: return@forEach
        val lineStart = lm.groupValues[1].toLongOrNull() ?: return@forEach
        val body = lm.groupValues[3]
        val text = buildString {
            wordRegex.findAll(body).forEach { append(it.groupValues[3]) }
        }
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@forEach
        val totalSecs = lineStart / 1000
        val mm = (totalSecs / 60).toInt()
        val ss = (totalSecs % 60).toInt()
        val cs = (lineStart % 1000) / 10
        lines.add("[%02d:%02d.%02d]%s".format(mm, ss, cs, trimmed))
    }
    return if (lines.isEmpty()) null else lines.joinToString("\n")
}
