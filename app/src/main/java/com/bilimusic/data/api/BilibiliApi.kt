package com.bilimusic.data.api

import android.util.Log
import com.bilimusic.data.model.BilibiliFavoriteFolder
import com.bilimusic.data.model.BilibiliVideo
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

private const val TAG = "BilibiliApi"

/**
 * 哔哩哔哩API接口
 */
interface BilibiliApiService {

    // 视频详情（不需要WBI签名）
    @GET("x/web-interface/view")
    suspend fun getVideoDetail(@Query("bvid") bvid: String): BilibiliDetailResponse

    // 视频分P列表
    @GET("x/player/pagelist")
    suspend fun getVideoPages(@Query("bvid") bvid: String): BilibiliPageListResponse

    // 收藏夹列表
    @GET("x/v3/fav/folder/created/list")
    suspend fun getFavoriteFolders(
        @Header("Cookie") cookie: String,
        @Query("pn") pageNum: Int = 1,
        @Query("ps") pageSize: Int = 30
    ): BilibiliFavFolderResponse

    // 收藏夹内容
    @GET("x/v3/fav/resource/list")
    suspend fun getFavoriteResources(
        @Header("Cookie") cookie: String,
        @Query("media_id") mediaId: Long,
        @Query("pn") pageNum: Int = 1,
        @Query("ps") pageSize: Int = 20,
        @Query("platform") platform: String = "web"
    ): BilibiliFavResourceResponse

    // 添加视频到收藏夹
    @FormUrlEncoded
    @POST("x/v3/fav/resource/batch-deal")
    suspend fun addToFavorite(
        @Header("Cookie") cookie: String,
        @Header("Referer") referer: String = "https://www.bilibili.com",
        @Field("resources") resources: String,
        @Field("add_media_ids") mediaId: Long,
        @Field("del_media_ids") delMediaIds: String = "",
        @Field("csrf") csrf: String,
        @Field("platform") platform: String = "web"
    ): BilibiliFavResourceResponse
}

// ===== Search (使用OkHttp直接调用，因为需要WBI签名) =====
data class BilibiliSearchResponse(
    val code: Int = -1,
    val message: String = "",
    val data: SearchData? = null
)

data class SearchData(
    val result: List<SearchResultItem>? = null,
    val page: Int = 1,
    val pagesize: Int = 20,
    @SerializedName("numResults") val numResults: Int = 0,
    @SerializedName("numPages") val numPages: Int = 1
)

data class SearchResultItem(
    val bvid: String = "",
    val title: String = "",
    val author: String = "",
    val pic: String = "",
    val duration: String = "0:00",
    @SerializedName("playback_count") val play: Long = 0
) {
    fun durationToSeconds(): Long {
        if (duration.isBlank()) return 0
        return try {
            val parts = duration.split(":")
            when (parts.size) {
                3 -> (parts[0].toLongOrNull() ?: 0) * 3600 +
                     (parts[1].toLongOrNull() ?: 0) * 60 +
                     (parts[2].toLongOrNull() ?: 0)
                2 -> (parts[0].toLongOrNull() ?: 0) * 60 +
                     (parts[1].toLongOrNull() ?: 0)
                else -> duration.toLongOrNull() ?: 0
            }
        } catch (e: Exception) {
            Log.e(TAG, "parse duration error: $duration", e)
            0
        }
    }
}

// ===== Video Detail Response =====
data class BilibiliDetailResponse(
    val code: Int = -1,
    val message: String = "",
    val data: VideoDetailData? = null
)

data class VideoDetailData(
    val aid: Long = 0,
    val bvid: String = "",
    val title: String = "",
    val owner: VideoOwner? = null,
    val pic: String = "",
    val duration: Long = 0,
    val cid: Long = 0,
    val pages: List<VideoPage>? = null,
    val stat: VideoStat? = null,
    val subtitle: VideoSubtitleData? = null
)

data class VideoSubtitleData(
    @SerializedName("allow_submit") val allowSubmit: Boolean = false,
    val list: List<SubtitleItem>? = null
)

data class SubtitleItem(
    val id: Long = 0,
    val lan: String = "",
    @SerializedName("lan_doc") val lanDoc: String = "",
    @SerializedName("subtitle_url") val subtitleUrl: String = "",
    @SerializedName("type") val type: Int = 0
) {
    val isAi: Boolean get() = type == 1
    val displayName: String get() = if (isAi) "$lanDoc（AI）" else lanDoc
}

data class VideoOwner(
    val mid: Long = 0,
    val name: String = "",
    val face: String = ""
)

data class VideoStat(
    val view: Long = 0,
    val like: Long = 0,
    val coin: Long = 0,
    val favorite: Long = 0,
    val share: Long = 0
)

data class VideoPage(
    val cid: Long = 0,
    val page: Int = 1,
    val part: String = "",
    val duration: Long = 0
)

// ===== Play URL Response (使用OkHttp直接调用，WBI签名) =====
data class BilibiliPlayUrlResponse(
    val code: Int = -1,
    val message: String = "",
    val data: PlayUrlData? = null
)

data class PlayUrlData(
    val durl: List<DurlItem>? = null,
    val dash: DashData? = null,
    val quality: Int = 0,
    val format: String = "",
    val timelength: Long = 0
)

data class DurlItem(
    val order: Int = 0,
    val length: Long = 0,
    val size: Long = 0,
    val url: String = "",
    val backup_url: List<String>? = null
)

data class DashData(
    val audio: List<DashAudioItem>? = null
)

data class DashAudioItem(
    val id: Int = 0,
    val baseUrl: String = "",
    val bandwidth: Int = 0,
    val codecid: Int = 0,
    val size: Long = 0
)

// ===== Favorite Responses =====
data class BilibiliFavFolderResponse(
    val code: Int = -1,
    val message: String = "",
    val data: FavFolderData? = null
)

data class FavFolderData(
    val list: List<FavFolderItem>? = null,
    val count: Int = 0
)

data class FavFolderItem(
    val id: Long = 0,
    val title: String = "",
    @SerializedName("media_count") val mediaCount: Int = 0,
    val cover: String? = null
)

data class BilibiliFavResourceResponse(
    val code: Int = -1,
    val message: String = "",
    val data: FavResourceData? = null
)

data class FavResourceData(
    val medias: List<FavMediaItem>? = null,
    val page: FavPageInfo? = null
)

data class FavMediaItem(
    val bvid: String? = null,
    val title: String = "",
    val cover: String? = null,
    val upper: FavUpper? = null,
    val duration: Long = 0,
    val id: Long = 0,
    val type: Int = 0,
    @SerializedName("attr") val attr: Int = 0
)

data class FavUpper(
    val mid: Long = 0,
    val name: String = "",
    val face: String = ""
)

data class FavPageInfo(
    val pn: Int = 1,
    val ps: Int = 20,
    val total: Int = 0
)

data class BilibiliPageListResponse(
    val code: Int = -1,
    val message: String = "",
    val data: List<VideoPage>? = null
)

// ===== 字幕数据 (player API response) =====
data class BilibiliSubtitleResponse(
    val code: Int = -1,
    val message: String = "",
    val data: SubtitleData? = null
)

data class SubtitleData(
    val subtitle: PlayerSubtitleInfo? = null
)

data class PlayerSubtitleInfo(
    val subtitles: List<PlayerSubtitleItem>? = null
)

data class PlayerSubtitleItem(
    val id: Long = 0,
    val lan: String = "",
    @SerializedName("lan_doc") val lanDoc: String = "",
    @SerializedName("subtitle_url") val subtitleUrl: String = "",
    @SerializedName("type") val type: Int = 0
) {
    val isAi: Boolean get() = type == 1
}

/** 字幕行 - 解析后的时间轴文本 */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    // 逐字绝对起始时间戳(ms)，与 text 的可见字符一一对应；空表示无逐字数据
    val wordTimes: List<Long> = emptyList(),
    // 逐字/逐词分段（带起止时间）：词级歌词（QQ QRC / 网易 YRC）直接给真实分段，
    // 只有字符级时间戳的来源（B站 AI 字幕）由 FoliaWebView 合成逐字分段。
    val words: List<LyricWord> = emptyList()
)

/**
 * 一个歌词分段的起止时间（绝对时间轴，ms）。
 *
 * 与 wordTimes 的区别：wordTimes 只给「起点」，是逐字时间戳数组（靠下一个字符的起点
 * 反推终止）；words 是分段对象，能表达「整词」以及每个词的真实持续时间。
 */
data class LyricWord(
    val text: String,
    val timeMs: Long,
    val endMs: Long = 0L
)

// ===== Bilibili Comment Response Models =====
data class BiliCommentResponse(
    val code: Int = -1,
    val data: BiliCommentData? = null
)
data class BiliCommentData(
    val replies: List<BiliReplyItem>? = null,
    val cursor: BiliCursor? = null
)
data class BiliCursor(
    @SerializedName("pagination_reply") val paginationReply: BiliPagination? = null,
    // is_end 位于 cursor 顶层（pagination_reply 里没有该字段）
    @SerializedName("is_end") val isEnd: Boolean = false,
    // 评论总数（所有一级评论数量）
    @SerializedName("all_count") val allCount: Long = 0
)
data class BiliPagination(
    @SerializedName("next_offset") val nextOffset: String = ""
)
data class BiliReplyItem(
    val rpid: Long = 0,
    val member: BiliMember? = null,
    val content: BiliReplyContent? = null,
    val like: Int = 0,
    val rcount: Int = 0,
    val ctime: Long = 0
)
data class BiliMember(
    val uname: String = "",
    val avatar: String = ""
)
data class BiliReplyContent(
    val message: String = ""
)
data class BiliActionResp(
    val code: Int = -1
)

// ===== API Client =====

object BilibiliApiClient {
    private const val BASE_URL = "https://api.bilibili.com/"

    private val gson: Gson = GsonBuilder().setLenient().create()

    private val okHttpClient: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BODY
        }
        OkHttpClient.Builder()
            .addInterceptor(logging)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
                    .addInterceptor { chain ->
                var request = chain.request()
                if (request.header("Cookie") == null && userCookie.isNotBlank()) {
                    request = request.newBuilder()
                        .addHeader("Cookie", userCookie)
                        .build()
                }
                val builder = request.newBuilder()
                    .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                    .addHeader("Referer", "https://www.bilibili.com/")
                    .addHeader("Origin", "https://www.bilibili.com")
                chain.proceed(builder.build())
            }
            .build()
    }

    private val retrofit: Retrofit by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
    }

    val service: BilibiliApiService by lazy {
        retrofit.create(BilibiliApiService::class.java)
    }

    fun sharedClient(): OkHttpClient = okHttpClient

    /**
     * 搜索视频 - 使用WBI签名
     */
    suspend fun searchVideos(keyword: String, page: Int = 1, order: String = "totalrank"): List<BilibiliVideo> {
        return withContext(Dispatchers.IO) {
            try {
                runCatching { WbiSign.refreshKey() }
                val params = mutableMapOf(
                    "search_type" to "video", "keyword" to keyword,
                    "page" to page.toString(), "page_size" to "20",
                    "platform" to "pc", "web_location" to "1430654",
                    "order" to order
                )
                val signedParams = WbiSign.sign(params)

                // 构建URL
                val urlBuilder = StringBuilder("https://api.bilibili.com/x/web-interface/wbi/search/type?")
                signedParams.forEach { (key, value) ->
                    urlBuilder.append(java.net.URLEncoder.encode(key, "UTF-8"))
                    urlBuilder.append("=")
                    urlBuilder.append(java.net.URLEncoder.encode(value, "UTF-8"))
                    urlBuilder.append("&")
                }

                val request = Request.Builder()
                    .url(urlBuilder.toString().trimEnd('&'))
                    .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                    .addHeader("Referer", "https://search.bilibili.com/video?keyword=${java.net.URLEncoder.encode(keyword, "UTF-8")}")
                    .addHeader("Origin", "https://search.bilibili.com")
                    .build()

                val response = okHttpClient.newCall(request).execute()
                val body = response.body?.string() ?: ""
                Log.d(TAG, "Search response code: ${response.code}")

                if (!response.isSuccessful) {
                    Log.e(TAG, "Search failed: ${response.code} $body")
                    return@withContext emptyList()
                }

                val json = GsonBuilder().setLenient().create()
                val searchResponse = try {
                    json.fromJson(body, BilibiliSearchResponse::class.java)
                } catch (e: Exception) {
                    Log.e(TAG, "Parse search response error", e)
                    Log.d(TAG, "Raw response: ${body.take(500)}")
                    return@withContext emptyList()
                }

                if (searchResponse.code == 0 && searchResponse.data?.result != null) {
                    searchResponse.data.result.mapNotNull { item ->
                        try {
                            val bvid = item.bvid
                            if (bvid.isBlank()) return@mapNotNull null
                            // Normalize cover URL
                            var coverUrl = item.pic.ifBlank { "" }
                            if (coverUrl.startsWith("//")) coverUrl = "https:$coverUrl"

                            BilibiliVideo(
                                bvid = bvid,
                                title = item.title.replace(Regex("<[^>]*>"), ""),
                                author = item.author.ifBlank { "未知" },
                                coverUrl = coverUrl,
                                duration = item.durationToSeconds()
                            )
                        } catch (e: Exception) {
                            Log.e(TAG, "Error processing search result", e)
                            null
                        }
                    }
                } else {
                    Log.w(TAG, "Search API error: code=${searchResponse.code}, msg=${searchResponse.message}")
                    emptyList()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Search exception", e)
                emptyList()
            }
        }
    }

    /**
     * 搜索 B 站视频并自动选择「时长最接近 targetDurationSec」的结果。
     * 用于网易云音频不完整时从 B 站兜底，避免选中时长明显不符的翻唱/现场版。
     * 单位：targetDurationSec 为秒；BilibiliVideo.duration 为秒。
     * 若所有结果时长都偏差过大（>50s），回退到第一条，保证总能拿到可播资源。
     */
    suspend fun pickClosestVideo(keyword: String, targetDurationSec: Long): BilibiliVideo? {
        val results = searchVideos(keyword, 1, "totalrank")
        if (results.isEmpty()) return null
        val best = results.minByOrNull { kotlin.math.abs(it.duration - targetDurationSec) }
        return best?.let { b ->
            if (targetDurationSec <= 0 || kotlin.math.abs(b.duration - targetDurationSec) <= 50) b else results.firstOrNull()
        } ?: results.firstOrNull()
    }

    /**
     * 获取视频详情
     */
    /** 搜索建议 */
    suspend fun fetchSearchSuggestions(keyword: String): List<String> {
        return withContext(Dispatchers.IO) {
            try {
                val resp = okHttpClient.newCall(Request.Builder()
                    .url("https://s.search.bilibili.com/main/suggest?term=${java.net.URLEncoder.encode(keyword, "UTF-8")}")
                    .addHeader("User-Agent", "Mozilla/5.0")
                    .addHeader("Referer", "https://www.bilibili.com/")
                    .build()).execute()
                val body = resp.body?.string() ?: ""
                val json = JSONObject(body)
                val result = json.optJSONArray("result")
                val tags = mutableListOf<String>()
                if (result != null) {
                    for (i in 0 until result.length()) {
                        val item = result.getJSONObject(i)
                        val value = item.optString("value", "").replace(Regex("<[^>]*>"), "")
                        if (value.isNotBlank()) tags.add(value)
                    }
                }
                tags
            } catch (e: Exception) {
                Log.e(TAG, "fetchSearchSuggestions error: keyword=$keyword", e)
                emptyList()
            }
        }
    }

    /** 获取视频cid（使用pagelist，避开412） */
    suspend fun getVideoCid(bvid: String): Long {
        return withContext(Dispatchers.IO) {
            try {
                val resp = service.getVideoPages(bvid)
                if (resp.code == 0 && resp.data != null) resp.data.firstOrNull()?.cid ?: 0L
                else 0L
            } catch (e: Exception) {
                Log.e(TAG, "getVideoCid error: bvid=$bvid", e)
                0L
            }
        }
    }

    /**
     * 解析指定分P（page 从 1 开始）的 cid。
     * 此前所有播放/下载/歌词/缓存链路都固定取 pagelist 第一项（即 P1），
     * 多P视频只能播第一P；本函数让各链路能拿到对应分P的 cid，page 越界回退 P1。
     */
    suspend fun getCidForPage(bvid: String, page: Int): Long {
        return withContext(Dispatchers.IO) {
            try {
                val pages = getVideoPages(bvid)
                val target = pages.getOrNull((page - 1).coerceAtLeast(0)) ?: pages.firstOrNull()
                target?.cid ?: 0L
            } catch (e: Exception) {
                Log.e(TAG, "getCidForPage error: bvid=$bvid page=$page", e)
                0L
            }
        }
    }

    /**
     * 从歌曲 id 剥离分P后缀得到纯 bvid。
     * 分P曲目 id 形如 "BV1xx411c7mD_p3"（BVID 本身不含下划线，_pN 后缀无歧义）。
     */
    fun bvidFromSongId(songId: String): String =
        Regex("_p\\d+$").replace(songId, "")

    /**
     * 获取视频统计数据（播放量/点赞量等，来自 x/web-interface/view 接口）。
     * 注意：getVideoDetail 用的是 x/player/wbi/v2 播放器接口，不返回 stat。
     */
    suspend fun getVideoStats(bvid: String): VideoStat? {
        return withContext(Dispatchers.IO) {
            try {
                val resp = service.getVideoDetail(bvid)
                if (resp.code == 0) resp.data?.stat else null
            } catch (e: Exception) {
                Log.e(TAG, "getVideoStats error: bvid=$bvid", e)
                null
            }
        }
    }

    suspend fun getVideoDetail(bvid: String): VideoDetailData? {
        return withContext(Dispatchers.IO) {
            try {
                val cid = getVideoCid(bvid)
                if (cid <= 0) return@withContext null
                // 使用player/wbi/v2（不被412限制）
                runCatching { WbiSign.refreshKey() }
                val signed = WbiSign.sign(mutableMapOf("bvid" to bvid, "cid" to cid.toString()))
                val url = buildString {
                    append("https://api.bilibili.com/x/player/wbi/v2?")
                    signed.forEach { (k, v) -> append("${java.net.URLEncoder.encode(k,"UTF-8")}=${java.net.URLEncoder.encode(v,"UTF-8")}&") }
                }.trimEnd('&')
                val resp = okHttpClient.newCall(okhttp3.Request.Builder().url(url).build()).execute()
                val body = resp.body?.string() ?: ""
                val json = JSONObject(body)
                if (json.optInt("code") == 0) {
                    val d = json.optJSONObject("data") ?: return@withContext null
                    VideoDetailData(aid = d.optLong("aid"), bvid = bvid, cid = cid, duration = d.optLong("duration"))
                } else null
            } catch (e: Exception) {
                Log.e(TAG, "getVideoDetail error", e)
                null
            }
        }
    }

    /**
     * 获取流式播放URL（用于下载列表）
     */
    suspend fun getAudioUrl(bvid: String, cid: Long): String? {
        return withContext(Dispatchers.IO) {
            try {
                tryGetAudioUrlWbi(bvid, cid) ?: tryGetAudioUrlFallback(bvid, cid)
            } catch (e: Exception) {
                Log.e(TAG, "getAudioUrl exception", e)
                null
            }
        }
    }

    /**
     * 获取可播放的音频文件路径 - 和下载使用完全相同的URL
     */
    suspend fun getPlayableAudioFile(bvid: String, cid: Long, cacheDir: java.io.File): String? {
        return withContext(Dispatchers.IO) {
            try {
                cacheDir.mkdirs()
                val cacheFile = java.io.File(cacheDir, "${bvid}.audio")
                if (cacheFile.exists() && cacheFile.length() > 10240) {
                    Log.d(TAG, "Using cached audio: ${cacheFile.absolutePath}")
                    return@withContext cacheFile.absolutePath
                }

                // 使用和下载按钮完全相同的URL
                val streamUrl = getAudioUrl(bvid, cid)
                if (streamUrl == null) {
                    val msg = "getAudioUrl returned null for bvid=$bvid cid=$cid"
                    Log.e(TAG, msg)
                    com.bilimusic.BiliMusicApp.appendLog(TAG, msg)
                    return@withContext null
                }
                Log.d(TAG, "Downloading playback cache: ${streamUrl.take(80)}")

                // 用和下载完全相同的OkHttp客户端下载
                val dlReq = okhttp3.Request.Builder().url(streamUrl)
                    .addHeader("Referer", "https://www.bilibili.com/")
                    .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                    .build()
                val dlResp = okHttpClient.newCall(dlReq).execute()
                if (!dlResp.isSuccessful) {
                    Log.e(TAG, "Download HTTP ${dlResp.code} for $streamUrl")
                    return@withContext streamUrl // 返回原始URL，让ExoPlayer尝试
                }
                val body = dlResp.body ?: return@withContext streamUrl
                val total = body.contentLength()

                if (total < 10240) {
                    Log.w(TAG, "Download too small: $total bytes")
                    return@withContext streamUrl
                }

                java.io.FileOutputStream(cacheFile).use { fos ->
                    body.byteStream().use { input -> input.copyTo(fos) }
                }
                Log.d(TAG, "Cached to ${cacheFile.absolutePath} ($total bytes)")
                cacheFile.absolutePath
            } catch (e: Exception) {
                Log.e(TAG, "getPlayableAudioFile error", e)
                null
            }
        }
    }

    /**
     * 策略3: 直接下载音频到缓存目录
     */
    private suspend fun downloadAudioToCache(bvid: String, cid: Long, cacheDir: java.io.File): String? {
        return runCatching {
            cacheDir.mkdirs()
            val params = mutableMapOf(
                "bvid" to bvid, "cid" to cid.toString(),
                "qn" to "80", "fnval" to "0", "fourk" to "0"
            )
            runCatching { WbiSign.refreshKey() }
            val signedParams = runCatching { WbiSign.sign(params) }.getOrElse { params }

            val urlBuilder = StringBuilder("https://api.bilibili.com/x/player/wbi/playurl?")
            signedParams.forEach { (k, v) ->
                urlBuilder.append("${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}&")
            }

            val req1 = Request.Builder().url(urlBuilder.toString().trimEnd('&'))
                .addHeader("Referer", "https://www.bilibili.com/video/$bvid")
                .addHeader("User-Agent", "Mozilla/5.0")
                .build()
            val resp1 = okHttpClient.newCall(req1).execute()
            val body1 = resp1.body?.string() ?: ""
            if (!resp1.isSuccessful) return@runCatching null

            val playResp = GsonBuilder().setLenient().create().fromJson(body1, BilibiliPlayUrlResponse::class.java)
            if (playResp.code != 0) return@runCatching null
            val playData = playResp.data ?: return@runCatching null

            val dlUrl = pickBestDashAudio(playData.dash?.audio)
                ?: playData.durl?.firstOrNull { it.url.isNotBlank() }?.url
                ?: return@runCatching null

            val cacheFile = java.io.File(cacheDir, "${bvid}.mp4")
            if (cacheFile.exists() && cacheFile.length() > 10240) return@runCatching cacheFile.absolutePath

            val dlReq2 = Request.Builder().url(dlUrl)
                .addHeader("Referer", "https://www.bilibili.com/")
                .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .build()
            val dlResp2 = okHttpClient.newCall(dlReq2).execute()
            if (!dlResp2.isSuccessful) return@runCatching null

            val body2 = dlResp2.body ?: return@runCatching null
            java.io.FileOutputStream(cacheFile).use { fos ->
                body2.byteStream().use { input -> input.copyTo(fos) }
            }
            Log.d(TAG, "Cached audio: ${cacheFile.absolutePath} (${cacheFile.length()} bytes)")
            cacheFile.absolutePath
        }.getOrElse {
            Log.e(TAG, "Cache download error", it)
            null
        }
    }

    /**
     * 策略1: 多格式尝试，优先完整文件
     */
    private suspend fun tryGetAudioUrlWbi(bvid: String, cid: Long): String? {
        return runCatching {
            runCatching { WbiSign.refreshKey() }

            // 优先纯音频 DASH (fnval=80)，避免播放视频流导致高 CPU 解码。
            // 播放 720P 视频流(视频+音频)时 ExoPlayer 需解码视频帧，CPU 飙升、功耗大增，
            // 而纯音频 DASH 只解码音频，CPU 占用可忽略。
            val audioDash = fetchPlayUrl(bvid, cid, "80")
            if (audioDash != null) return@runCatching audioDash

            // 备用: 基础 DASH (fnval=16)
            val dash = fetchPlayUrl(bvid, cid, "16")
            if (dash != null) return@runCatching dash

            // 最后: 完整FLV/MP4 (fnval=0) —— 尽量不用，除非前面都失败
            val flv = fetchPlayUrl(bvid, cid, "0")
            if (flv != null) return@runCatching flv

            null
        }.getOrElse { null }
    }

    /**
     * 用指定fnval获取播放URL
     */
    private suspend fun fetchPlayUrl(bvid: String, cid: Long, fnval: String): String? {
        return runCatching {
            val params = mutableMapOf(
                "bvid" to bvid, "cid" to cid.toString(),
                "qn" to "80", "fnval" to fnval, "fourk" to "1", "fnver" to "0"
            )
            val signed = WbiSign.sign(params)
            val url = buildString {
                append("https://api.bilibili.com/x/player/wbi/playurl?")
                signed.forEach { (k, v) -> append("${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}&") }
            }.trimEnd('&')

            val req = okhttp3.Request.Builder().url(url)
                .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .addHeader("Referer", "https://www.bilibili.com/video/$bvid")
                .build()
            val resp = okHttpClient.newCall(req).execute()
            val body = resp.body?.string() ?: ""
            if (!resp.isSuccessful) return@runCatching null

            val json = GsonBuilder().setLenient().create().fromJson(body, BilibiliPlayUrlResponse::class.java)
            if (json.code != 0) return@runCatching null
            val data = json.data ?: return@runCatching null

            // 纯音频 DASH 优先；durl（完整音视频文件）仅在没有 DASH 音频时兜底
            pickBestDashAudio(data.dash?.audio)
                ?: data.durl?.firstOrNull { it.url.isNotBlank() }?.url
        }.getOrElse { null }
    }

    /**
     * 从 dash.audio 里挑最稳妥的纯音频流：优先标准 AAC 档位 192K > 132K > 64K，同档位取带宽更高者。
     * 不再盲取 firstOrNull——接口返回顺序变化或混入异常音轨时，选错流可能导致爆音/电流声/无法解码。
     * 对齐桌面端 pickBestDashAudio。
     */
    private fun pickBestDashAudio(audios: List<DashAudioItem>?): String? {
        val usable = audios.orEmpty().filter { it.baseUrl.isNotBlank() }
        if (usable.isEmpty()) return null
        val priority = listOf(30280, 30232, 30216)
        return usable.sortedWith(
            compareBy<DashAudioItem> { item ->
                priority.indexOf(item.id).let { if (it >= 0) it else priority.size }
            }.thenByDescending { it.bandwidth }
        ).firstOrNull()?.baseUrl
    }

    /**
     * 获取下载专用音频URL（仅音频流，DASH格式，文件小）
     */
    suspend fun getDownloadAudioUrl(bvid: String, cid: Long): String? {
        return withContext(Dispatchers.IO) {
            try {
                runCatching { WbiSign.refreshKey() }
                // 只请求DASH格式，优先音频
                val url = fetchPlayUrl(bvid, cid, "80")
                if (url != null) return@withContext url
                // 备用: fnval=16 (基础DASH)
                fetchPlayUrl(bvid, cid, "16")
            } catch (e: Exception) {
                Log.e(TAG, "getDownloadAudioUrl error", e)
                null
            }
        }
    }

    /**
     * 策略2: 备用方案 - 不带WBI签名
     */
    private suspend fun tryGetAudioUrlFallback(bvid: String, cid: Long): String? {
        return runCatching {
            val params = mutableMapOf(
                "bvid" to bvid, "cid" to cid.toString(),
                "qn" to "16", "fnval" to "16", "fourk" to "0", "fnver" to "0"
            )

            val urlBuilder = StringBuilder("https://api.bilibili.com/x/player/playurl?")
            params.forEach { (k, v) ->
                urlBuilder.append("${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}&")
            }

            val request = Request.Builder()
                .url(urlBuilder.toString().trimEnd('&'))
                .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .addHeader("Referer", "https://www.bilibili.com/video/$bvid")
                .build()

            val response = okHttpClient.newCall(request).execute()
            val body = response.body?.string() ?: ""
            if (!response.isSuccessful) return@runCatching null

            val json = GsonBuilder().setLenient().create().fromJson(body, BilibiliPlayUrlResponse::class.java)
            if (json.code != 0) return@runCatching null

            pickBestDashAudio(json.data?.dash?.audio)
                ?: json.data?.durl?.firstOrNull { it.url.isNotBlank() }?.url
        }.getOrElse { null }
    }

    /**
     * 获取收藏夹列表
     */
    suspend fun getFavoriteFolders(cookie: String, upMid: Long = 0): List<BilibiliFavoriteFolder> {
        return withContext(Dispatchers.IO) {
            try {
                // Build URL with optional up_mid parameter (required by some API versions)
                val urlStr = if (upMid > 0)
                    "https://api.bilibili.com/x/v3/fav/folder/created/list?pn=1&ps=30&up_mid=$upMid"
                else
                    "https://api.bilibili.com/x/v3/fav/folder/created/list?pn=1&ps=30"

                val request = okhttp3.Request.Builder()
                    .url(urlStr)
                    .addHeader("Cookie", cookie)
                    .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                    .addHeader("Referer", "https://www.bilibili.com/")
                    .build()
                Log.d(TAG, "Fetching fav folders...")
                val response = okHttpClient.newCall(request).execute()
                val body = response.body?.string() ?: ""

                if (!response.isSuccessful) {
                    Log.e(TAG, "Fav folders HTTP ${response.code}: ${body.take(200)}")
                    return@withContext emptyList()
                }

                val json = GsonBuilder().setLenient().create()
                val favResp = json.fromJson(body, BilibiliFavFolderResponse::class.java)
                if (favResp.code == 0 && favResp.data?.list != null) {
                    Log.d(TAG, "Found ${favResp.data.list.size} folders")
                    favResp.data.list.mapNotNull { item ->
                        if (item.id == 0L) return@mapNotNull null
                        BilibiliFavoriteFolder(
                            id = item.id,
                            title = item.title.ifBlank { "未命名" },
                            coverUrl = item.cover,
                            songCount = item.mediaCount
                        )
                    }
                } else {
                    Log.w(TAG, "Fav folder error: code=${favResp.code}, msg=${favResp.message}")
                    Log.d(TAG, "Response body: ${body.take(200)}")
                    emptyList()
                }
            } catch (e: Exception) {
                Log.e(TAG, "getFavoriteFolders exception", e)
                emptyList()
            }
        }
    }

    /**
     * 获取收藏夹内容
     */
    suspend fun getFavoriteResources(cookie: String, mediaId: Long): List<BilibiliVideo> {
        return withContext(Dispatchers.IO) {
            try {
                val allVideos = mutableListOf<BilibiliVideo>()
                var page = 1
                var hasMore = true

                while (hasMore) {
                    val response = service.getFavoriteResources(cookie, mediaId, page, 20)
                    val medias = response.data?.medias
                    val pageInfo = response.data?.page
                    Log.d(TAG, "Fav page=$page mediaId=$mediaId code=${response.code} msg=${response.message}")
            Log.d(TAG, "  pageInfo=$pageInfo medias.size=${medias?.size}")
                    if (response.code == 0 && medias != null) {
                        val videos = medias.mapNotNull { media ->
                            val bvid = media.bvid ?: return@mapNotNull null
                            BilibiliVideo(
                                bvid = bvid,
                                title = media.title.ifBlank { "未知" },
                                author = media.upper?.name ?: "未知",
                                coverUrl = media.cover ?: "",
                                duration = media.duration
                            )
                        }
                        allVideos.addAll(videos)
                        Log.d(TAG, "  page=$page got ${videos.size} raw=${medias.size} accumulated=${allVideos.size} totalFromAPI=${pageInfo?.total}")
                        val total = pageInfo?.total ?: 0
                        hasMore = if (total > 0) {
                            allVideos.size < total
                        } else {
                            videos.size >= 20
                        } && page < 50
                        page++
                    } else {
                        Log.w(TAG, "Fav resource stopped: code=${response.code} msg=${response.message} at page=$page")
                        hasMore = false
                    }
                }
                Log.d(TAG, "Loaded ${allVideos.size} favorite videos")
                allVideos
            } catch (e: Exception) {
                Log.e(TAG, "getFavoriteResources exception", e)
                emptyList()
            }
        }
    }

    /**
     * 获取视频分P列表
     */
    suspend fun getVideoPages(bvid: String): List<VideoPage> {
        return withContext(Dispatchers.IO) {
            try {
                val response = service.getVideoPages(bvid)
                if (response.code == 0 && response.data != null) response.data
                else emptyList()
            } catch (e: Exception) {
                Log.e(TAG, "getVideoPages exception", e)
                emptyList()
            }
        }
    }

    /**
     * 获取视频字幕列表（从x/player/v2接口，使用WBI签名）
     */
    /** 存储用户cookie，用于需要登录的API */
    @Volatile var userCookie: String = ""

    suspend fun getVideoSubtitles(bvid: String, cid: Long, aid: Long? = null): List<PlayerSubtitleItem> {
        return withContext(Dispatchers.IO) {
            try {
                // 使用WBI签名的player/wbi/v2接口（确保数据准确）
                runCatching { WbiSign.refreshKey() }
                val params = mutableMapOf("bvid" to bvid, "cid" to cid.toString())
                if (aid != null && aid > 0) params["aid"] = aid.toString()
                val signed = WbiSign.sign(params)
                val url = buildString {
                    append("https://api.bilibili.com/x/player/wbi/v2?")
                    signed.forEach { (k, v) ->
                        append("${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}&")
                    }
                }.trimEnd('&')
                val reqBuilder = Request.Builder().url(url).get()
                if (userCookie.isNotBlank()) reqBuilder.addHeader("Cookie", userCookie)
                val response = okHttpClient.newCall(reqBuilder.build()).execute()
                val body = response.body?.string() ?: return@withContext emptyList()
                val subtitleResp = gson.fromJson(body, BilibiliSubtitleResponse::class.java)
                if (subtitleResp.code == 0) {
                    val subs = subtitleResp.data?.subtitle?.subtitles
                    if (subs != null && subs.isNotEmpty()) {
                        Log.d(TAG, "Found ${subs.size} subtitle(s): ${subs.joinToString { "${it.lanDoc}(AI=${it.isAi})" }}")
                        subs
                    } else {
                        Log.d(TAG, "getVideoSubtitles: no subtitles in response, hasData=${subtitleResp.data != null}")
                        emptyList()
                    }
                } else {
                    Log.d(TAG, "getVideoSubtitles: code=${subtitleResp.code}, msg=${subtitleResp.message}")
                    emptyList()
                }
            } catch (e: Exception) {
                Log.e(TAG, "getVideoSubtitles error", e)
                emptyList()
            }
        }
    }

    /**
     * 下载并解析字幕JSON为LyricLine列表
     * 哔哩哔哩字幕JSON格式: [{from: float, to: float, content: string}, ...]
     */
    suspend fun fetchSubtitleContent(subtitleUrl: String): List<LyricLine> {
        return withContext(Dispatchers.IO) {
            try {
                val fullUrl = if (subtitleUrl.startsWith("//")) "https:$subtitleUrl" else subtitleUrl
                Log.d(TAG, "fetchSubtitleContent: url=$fullUrl")
                val reqBuilder = Request.Builder().url(fullUrl).get()
                if (userCookie.isNotBlank()) reqBuilder.addHeader("Cookie", userCookie)
                val response = okHttpClient.newCall(reqBuilder.build()).execute()
                val body = response.body?.string() ?: return@withContext emptyList()
                Log.d(TAG, "fetchSubtitleContent: body length=${body.length}, starts=${body.take(200)}")
                // AI字幕返回 {"body": [...]}，普通字幕返回 [...]
                val jsonArray = try {
                    org.json.JSONArray(body)
                } catch (_: Exception) {
                    val jsonObj = org.json.JSONObject(body)
                    jsonObj.optJSONArray("body") ?: return@withContext emptyList()
                }
                val lines = mutableListOf<LyricLine>()
                for (i in 0 until jsonArray.length()) {
                    val item = jsonArray.getJSONObject(i)
                    val from = (item.getDouble("from") * 1000).toLong()
                    val content = item.optString("content", "")
                    if (content.isNotBlank()) {
                        lines.add(LyricLine(timeMs = from, text = content.trim()))
                    }
                }
                Log.d(TAG, "fetchSubtitleContent: parsed ${lines.size} lines")
                lines
            } catch (e: Exception) {
                Log.e(TAG, "fetchSubtitleContent exception", e)
                emptyList()
            }
        }
    }

    /**
     * 获取B站播放历史 - 使用 navigation/list API
     */
    suspend fun getPlayHistory(cookie: String, count: Int = 20): List<BilibiliVideo> {
        return withContext(Dispatchers.IO) {
            try {
                if (userCookie.isNotBlank() && !userCookie.contains("buvid3")) {
                    val buvid3 = java.util.UUID.randomUUID().toString().uppercase() +
                        (0 until 5).map { (Math.random() * 10).toInt() }.joinToString("") + "infoc"
                    userCookie = "$userCookie; buvid3=$buvid3"
                }

                val allResults = mutableListOf<BilibiliVideo>()
                var maxOid = 0L
                var viewAt = 0
                val pageSize = 20

                while (allResults.size < count) {
                    val url = "https://api.bilibili.com/x/web-interface/history/cursor?type=all&ps=$pageSize&max=$maxOid&view_at=$viewAt"
                    val reqBuilder = Request.Builder().url(url).get()
                    val response = okHttpClient.newCall(reqBuilder.build()).execute()
                    val body = response.body?.string() ?: break
                    val json = org.json.JSONObject(body)
                    val code = json.optInt("code")
                    if (code != 0) {
                        Log.e(TAG, "getPlayHistory API error: code=$code, message=${json.optString("message", "")}")
                        break
                    }
                    val data = json.optJSONObject("data") ?: break
                    val items = data.optJSONArray("list") ?: break
                    if (items.length() == 0) break

                    for (i in 0 until items.length()) {
                        val item = items.getJSONObject(i)
                        val history = item.optJSONObject("history") ?: continue
                        val bvid = history.optString("bvid")
                        if (bvid.isBlank()) continue
                        val title = item.optString("title", "").replace(Regex("<[^>]*>"), "")
                        val author = item.optString("author_name", "")
                        val cover = item.optString("cover", "")
                        val duration = item.optLong("duration", 0L)
                        allResults.add(BilibiliVideo(
                            bvid = bvid, title = title, author = author,
                            coverUrl = if (cover.startsWith("//")) "https:$cover" else cover,
                            duration = duration
                        ))
                    }

                    val lastItem = items.getJSONObject(items.length() - 1)
                    val lastHistory = lastItem.optJSONObject("history")
                    maxOid = lastHistory?.optLong("oid", 0) ?: 0
                    viewAt = lastItem.optInt("view_at", 0)
                    if (maxOid == 0L) break
                    Log.d(TAG, "getPlayHistory: got ${items.length()} items, total ${allResults.size}, next max=$maxOid view_at=$viewAt")
                }
                Log.d(TAG, "getPlayHistory: total ${allResults.size} items")
                allResults.reversed()
            } catch (e: Exception) {
                Log.e(TAG, "getPlayHistory error", e)
                emptyList()
            }
        }
    }

    private fun genAuroraEid(uid: String): String {
        if (uid.isEmpty() || uid == "0") return ""
        val key = "ad1va46a7lza"
        val midBytes = uid.toByteArray(Charsets.US_ASCII)
        for (i in midBytes.indices) {
            midBytes[i] = (midBytes[i].toInt() xor key[i % key.length].code).toByte()
        }
        return android.util.Base64.encodeToString(midBytes, android.util.Base64.NO_WRAP).replace("=", "")
    }

    /**
     * 添加视频到哔哩哔哩收藏夹（先通过bvid获取avid，再用avid调API）
     */
    suspend fun addVideoToFavorite(cookie: String, mediaId: Long, bvid: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                // 先从视频详情获取 avid（数字ID）
                val detail = getVideoDetail(bvid)
                val avid = detail?.aid ?: 0L
                if (avid <= 0) {
                    Log.w(TAG, "addVideoToFavorite: cannot get avid for $bvid")
                    return@withContext false
                }

                // 从 cookie 中提取 bili_jct（CSRF token）
                val csrf = cookie.split(";")
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("bili_jct=") }
                    ?.substringAfter("bili_jct=") ?: ""
                if (csrf.isEmpty()) {
                    Log.w(TAG, "addVideoToFavorite: bili_jct not found in cookie")
                    return@withContext false
                }
                Log.d(TAG, "addVideoToFavorite: bvid=$bvid avid=$avid mediaId=$mediaId")
                val response = service.addToFavorite(
                    cookie = cookie,
                    resources = "$avid:2",
                    mediaId = mediaId,
                    csrf = csrf
                )
                Log.d(TAG, "addVideoToFavorite: avid=$avid code=${response.code} msg=${response.message}")
                response.code == 0
            } catch (e: Exception) {
                Log.e(TAG, "addVideoToFavorite exception", e)
                false
            }
        }
    }

    /**
     * 从哔哩哔哩收藏夹移除视频（删除式同步·推送方向）
     */
    suspend fun removeVideoFromFavorite(cookie: String, mediaId: Long, bvid: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val detail = getVideoDetail(bvid)
                val avid = detail?.aid ?: 0L
                if (avid <= 0) {
                    Log.w(TAG, "removeVideoFromFavorite: cannot get avid for $bvid")
                    return@withContext false
                }
                val csrf = cookie.split(";")
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("bili_jct=") }
                    ?.substringAfter("bili_jct=") ?: ""
                if (csrf.isEmpty()) {
                    Log.w(TAG, "removeVideoFromFavorite: bili_jct not found in cookie")
                    return@withContext false
                }
                Log.d(TAG, "removeVideoFromFavorite: bvid=$bvid avid=$avid mediaId=$mediaId")
                val response = service.addToFavorite(
                    cookie = cookie,
                    resources = "$avid:2",
                    mediaId = 0L,                 // 不新增
                    delMediaIds = "$mediaId",     // 从该收藏夹移除
                    csrf = csrf
                )
                Log.d(TAG, "removeVideoFromFavorite: avid=$avid code=${response.code} msg=${response.message}")
                response.code == 0
            } catch (e: Exception) {
                Log.e(TAG, "removeVideoFromFavorite exception", e)
                false
            }
        }
    }

    // ===== Comments =====

    private fun extractCsrf(): String {
        return userCookie.split(";")
            .map { it.trim() }
            .firstOrNull { it.startsWith("bili_jct=") }
            ?.substringAfter("bili_jct=") ?: ""
    }

    suspend fun getVideoComments(oid: Long, cursor: String = "", ps: Int = 10): BiliCommentData? {
        return withContext(Dispatchers.IO) {
            try {
                runCatching { WbiSign.refreshKey() }
                val params = mutableMapOf(
                    "type" to "1", "oid" to oid.toString(),
                    "mode" to "2", "ps" to ps.toString(), "plat" to "1"
                )
                if (cursor.isNotBlank()) params["pagination_str"] = "{\"offset\":\"$cursor\"}"
                val signed = WbiSign.sign(params)
                val url = buildString {
                    append("https://api.bilibili.com/x/v2/reply/wbi/main?")
                    signed.forEach { (k, v) ->
                        append("${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}&")
                    }
                }.trimEnd('&')
                val reqBuilder = Request.Builder().url(url).get()
                    .addHeader("Referer", "https://www.bilibili.com/")
                if (userCookie.isNotBlank()) reqBuilder.addHeader("Cookie", userCookie)
                val resp = okHttpClient.newCall(reqBuilder.build()).execute()
                val body = resp.body?.string() ?: ""
                gson.fromJson(body, BiliCommentResponse::class.java)?.data
            } catch (e: Exception) {
                Log.e(TAG, "getVideoComments error", e)
                null
            }
        }
    }

    suspend fun likeComment(oid: Long, rpid: Long, action: Int): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val csrf = extractCsrf()
                if (csrf.isEmpty() || userCookie.isBlank()) return@withContext false
                runCatching { WbiSign.refreshKey() }
                val params = mutableMapOf(
                    "type" to "1", "oid" to oid.toString(),
                    "rpid" to rpid.toString(), "action" to action.toString(), "csrf" to csrf
                )
                val signed = WbiSign.sign(params)
                val formBody = okhttp3.FormBody.Builder()
                signed.forEach { (k, v) -> formBody.add(k, v) }
                val req = Request.Builder()
                    .url("https://api.bilibili.com/x/v2/reply/action")
                    .post(formBody.build())
                    .addHeader("Referer", "https://www.bilibili.com/")
                    .addHeader("Cookie", userCookie)
                    .build()
                val resp = okHttpClient.newCall(req).execute()
                val body = resp.body?.string() ?: ""
                gson.fromJson(body, BiliActionResp::class.java).code == 0
            } catch (e: Exception) {
                Log.e(TAG, "likeComment error", e)
                false
            }
        }
    }

    suspend fun postComment(oid: Long, message: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val csrf = extractCsrf()
                if (csrf.isEmpty() || userCookie.isBlank()) return@withContext false
                runCatching { WbiSign.refreshKey() }
                val params = mutableMapOf(
                    "type" to "1", "oid" to oid.toString(),
                    "message" to message, "plat" to "1", "csrf" to csrf
                )
                val signed = WbiSign.sign(params)
                val formBody = okhttp3.FormBody.Builder()
                signed.forEach { (k, v) -> formBody.add(k, v) }
                val req = Request.Builder()
                    .url("https://api.bilibili.com/x/v2/reply/add")
                    .post(formBody.build())
                    .addHeader("Referer", "https://www.bilibili.com/")
                    .addHeader("Cookie", userCookie)
                    .build()
                val resp = okHttpClient.newCall(req).execute()
                val body = resp.body?.string() ?: ""
                gson.fromJson(body, BiliActionResp::class.java).code == 0
            } catch (e: Exception) {
                Log.e(TAG, "postComment error", e)
                false
            }
        }
    }

    /**
     * 查看某条一级评论的楼中楼回复
     */
    suspend fun getCommentReplies(oid: Long, rootId: Long, page: Int = 1, ps: Int = 10): List<BiliReplyItem> {
        return withContext(Dispatchers.IO) {
            try {
                runCatching { WbiSign.refreshKey() }
                val url = "https://api.bilibili.com/x/v2/reply/reply?type=1&oid=$oid&root=$rootId&ps=$ps&pn=$page"
                val reqBuilder = Request.Builder().url(url)
                    .addHeader("Referer", "https://www.bilibili.com/")
                if (userCookie.isNotBlank()) reqBuilder.addHeader("Cookie", userCookie)
                val resp = okHttpClient.newCall(reqBuilder.build()).execute()
                val body = resp.body?.string() ?: return@withContext emptyList()
                gson.fromJson(body, BiliCommentResponse::class.java)?.data?.replies.orEmpty()
            } catch (e: Exception) {
                Log.e(TAG, "getCommentReplies error: root=$rootId page=$page", e)
                emptyList()
            }
        }
    }

    /**
     * 回复某条评论。root 为一级评论 rpid，parent 为被回复的评论 rpid。
     * 直接回复一级评论时 root == parent == 该一级评论 rpid。
     */
    suspend fun replyToComment(oid: Long, rootId: Long, parentId: Long, message: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val csrf = extractCsrf()
                if (csrf.isEmpty() || userCookie.isBlank()) return@withContext false
                runCatching { WbiSign.refreshKey() }
                val params = mutableMapOf(
                    "type" to "1", "oid" to oid.toString(),
                    "root" to rootId.toString(), "parent" to parentId.toString(),
                    "message" to message, "csrf" to csrf
                )
                val signed = WbiSign.sign(params)
                val formBody = okhttp3.FormBody.Builder()
                signed.forEach { (k, v) -> formBody.add(k, v) }
                val req = Request.Builder()
                    .url("https://api.bilibili.com/x/v2/reply/add")
                    .post(formBody.build())
                    .addHeader("Referer", "https://www.bilibili.com/")
                    .addHeader("Cookie", userCookie)
                    .build()
                val resp = okHttpClient.newCall(req).execute()
                val body = resp.body?.string() ?: ""
                gson.fromJson(body, BiliActionResp::class.java).code == 0
            } catch (e: Exception) {
                Log.e(TAG, "replyToComment error", e)
                false
            }
        }
    }
}
