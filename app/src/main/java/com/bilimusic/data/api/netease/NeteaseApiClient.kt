package com.bilimusic.data.api.netease

import android.util.Log
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.TimeUnit

object NeteaseApiClient {
    private const val TAG = "NeteaseApi"
    private val cookieStore = mutableMapOf<String, MutableList<Cookie>>()
    private val cookieLock = Any()

    @Volatile
    var persistedCookies: Map<String, String> = emptyMap()
        private set

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    val host = url.host
                    synchronized(cookieLock) {
                        val list = cookieStore.getOrPut(host) { mutableListOf() }
                        list.removeAll { c -> cookies.any { it.name == c.name } }
                        list.addAll(cookies)
                    }
                }
                override fun loadForRequest(url: HttpUrl): List<Cookie> {
                    return synchronized(cookieLock) {
                        cookieStore[url.host]?.toList() ?: emptyList()
                    }
                }
            })
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .addHeader("User-Agent", "Mozilla/5.0 (Linux; Android 10; BiliMusic) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
                    .addHeader("Referer", "https://music.163.com")
                    .addHeader("Accept", "*/*")
                    .addHeader("Accept-Language", "zh-CN,zh-Hans;q=0.9")
                    .build()
                chain.proceed(request)
            }
            .build()
    }

    fun hasLogin(): Boolean = !persistedCookies["MUSIC_U"].isNullOrBlank()

    fun setPersistedCookies(cookies: Map<String, String>) {
        val m = cookies.toMutableMap()
        m.putIfAbsent("os", "pc")
        m.putIfAbsent("appver", "8.10.35")
        persistedCookies = m.toMap()
        seedCookieJarFromPersisted("music.163.com")
        seedCookieJarFromPersisted("interface.music.163.com")
    }

    fun getPersistedCookieHeader(): String? {
        // 匿名态也带上桌面端的默认 cookie 指纹（os=pc / appver=8.10.35），与桌面端
        // setNeteaseCookies（netease.ts:27-28）保持一致，降低接口风控概率。
        val merged = LinkedHashMap<String, String>()
        persistedCookies.forEach { (k, v) -> merged[k] = v }
        if (merged["os"].isNullOrBlank()) merged["os"] = "pc"
        if (merged["appver"].isNullOrBlank()) merged["appver"] = "8.10.35"
        return merged.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    private fun seedCookieJarFromPersisted(host: String) {
        val snapshot = persistedCookies
        synchronized(cookieLock) {
            val list = cookieStore.getOrPut(host) { mutableListOf() }
            snapshot.forEach { (name, value) ->
                val c = Cookie.Builder()
                    .name(name).value(value).domain(host).path("/").build()
                list.removeAll { it.name == name }
                list.add(c)
            }
        }
    }

    fun getCookies(): Map<String, String> {
        return synchronized(cookieLock) {
            val result = LinkedHashMap<String, String>()
            cookieStore.values.forEach { list -> list.forEach { result[it.name] = it.value } }
            result
        }
    }

    fun logout() {
        synchronized(cookieLock) { cookieStore.clear() }
        persistedCookies = emptyMap()
    }

    private fun getCsrfCookie(): String? = synchronized(cookieLock) {
        cookieStore.values.asSequence().flatMap { it.asSequence() }
            .firstOrNull { it.name == "__csrf" }?.value
    }

    fun ensureWeapiSession() {
        try {
            request("https://music.163.com/", emptyMap(), CryptoMode.API, "GET")
        } catch (_: Exception) {}
    }

    fun request(
        url: String,
        params: Map<String, Any>,
        mode: CryptoMode = CryptoMode.WEAPI,
        method: String = "POST",
        usePersistedCookies: Boolean = true
    ): String {
        val requestUrl = url.toHttpUrl()
        Log.d(TAG, "call $url $method $mode")

        val bodyParams: Map<String, String> = when (mode) {
            CryptoMode.WEAPI -> NeteaseCrypto.weApiEncrypt(params)
            CryptoMode.EAPI -> NeteaseCrypto.eApiEncrypt(requestUrl.encodedPath, params)
            CryptoMode.LINUX -> NeteaseCrypto.linuxApiEncrypt(params)
            CryptoMode.API -> params.mapValues { it.value.toString() }
        }

        var reqUrl = requestUrl
        val builder = Request.Builder()

        if (usePersistedCookies) {
            getPersistedCookieHeader()?.let { builder.header("Cookie", it) }
        }

        if (mode == CryptoMode.WEAPI) {
            val csrf = if (usePersistedCookies) {
                persistedCookies["__csrf"] ?: getCsrfCookie() ?: ""
            } else getCsrfCookie() ?: ""
            reqUrl = requestUrl.newBuilder()
                .setQueryParameter("csrf_token", csrf).build()
        }

        when (method.uppercase(Locale.getDefault())) {
            "POST" -> {
                val formBody = FormBody.Builder(StandardCharsets.UTF_8).apply {
                    bodyParams.forEach { (k, v) -> add(k, v) }
                }.build()
                builder.post(formBody).url(reqUrl)
            }
            else -> {
                val urlB = reqUrl.newBuilder()
                bodyParams.forEach { (k, v) -> urlB.addQueryParameter(k, v) }
                builder.url(urlB.build())
            }
        }

        val resp = okHttpClient.newCall(builder.build()).execute()
        val responseBody = resp.body ?: throw IOException("Empty response body")
        val bytes = responseBody.bytes()
        if (!resp.isSuccessful) {
            throw IOException("HTTP ${resp.code}: ${String(bytes, StandardCharsets.UTF_8)}")
        }
        return String(bytes, StandardCharsets.UTF_8)
    }

    fun callWeApi(path: String, params: Map<String, Any> = emptyMap()): String {
        val p = if (path.startsWith("/")) path else "/$path"
        return request("https://music.163.com/weapi$p", params, CryptoMode.WEAPI)
    }

    fun callEApi(path: String, params: Map<String, Any> = emptyMap()): String {
        val p = if (path.startsWith("/")) path else "/$path"
        return request("https://interface.music.163.com/eapi$p", params, CryptoMode.EAPI)
    }

    fun callApi(path: String, params: Map<String, Any> = emptyMap()): String {
        val p = if (path.startsWith("/")) path else "/$path"
        return request("https://music.163.com/api$p", params, CryptoMode.API)
    }

    // == Daily Recommendation ==
    fun getDailyRecommendSongs(): String {
        return callWeApi("/v1/discovery/recommend/songs")
    }

    fun getPersonalizedPlaylists(limit: Int = 30): String {
        return callWeApi("/personalized/playlist", mapOf("limit" to limit.toString()))
    }

    fun getPersonalFM(): String {
        return callWeApi("/personal_fm")
    }

    fun getToplist(): String {
        return callWeApi("/toplist")
    }

    fun getPlaylistHighQuality(cat: String = "全部", limit: Int = 10): String {
        return callWeApi("/playlist/highquality", mapOf("cat" to cat, "limit" to limit.toString()))
    }

    // == Auth ==
    fun loginByPhone(phone: String, password: String, countryCode: Int = 86): String {
        return callEApi("/w/login/cellphone", mapOf(
            "phone" to phone, "countrycode" to countryCode, "remember" to "true",
            "password" to NeteaseCrypto.md5Hex(password), "type" to "1"
        ))
    }

    fun sendCaptcha(phone: String, ctcode: Int = 86): String {
        return request("https://interface.music.163.com/weapi/sms/captcha/sent",
            mapOf("cellphone" to phone, "ctcode" to ctcode.toString()), CryptoMode.WEAPI, usePersistedCookies = false)
    }

    fun verifyCaptcha(phone: String, captcha: String, ctcode: Int = 86): String {
        return request("https://interface.music.163.com/weapi/sms/captcha/verify",
            mapOf("cellphone" to phone, "captcha" to captcha, "ctcode" to ctcode.toString()), CryptoMode.WEAPI, usePersistedCookies = false)
    }

    fun loginByCaptcha(phone: String, captcha: String, ctcode: Int = 86): String {
        return callEApi("/w/login/cellphone", mapOf(
            "phone" to phone, "countrycode" to ctcode.toString(), "remember" to "true",
            "type" to "1", "captcha" to captcha
        ))
    }

    // == Search ==
    //
    // 注意：桌面端实测 `cloudsearch/get/web` 会返回 50000005 反爬拦截（桌面 netease.ts:517），
    // 因此与桌面端一致改走经典 WEAPI `/search/get`（type=1 歌曲 / 1000 歌单 / 100 歌手）。
    // 旧接口不返回歌曲封面，`searchSongs` 会再调 `/v3/song/detail` 按 id 批量补齐 `album.picUrl`。

    fun searchSongs(keyword: String, limit: Int = 30, offset: Int = 0): String {
        val raw = callWeApi("/search/get", mapOf(
            "s" to keyword, "type" to "1", "limit" to limit.toString(), "offset" to offset.toString()
        ))
        return backfillSearchCovers(raw)
    }

    fun searchPlaylists(keyword: String, limit: Int = 30, offset: Int = 0): String {
        return callWeApi("/search/get", mapOf(
            "s" to keyword, "type" to "1000", "limit" to limit.toString(), "offset" to offset.toString()
        ))
    }

    fun searchArtists(keyword: String, limit: Int = 30, offset: Int = 0): String {
        return callWeApi("/search/get", mapOf(
            "s" to keyword, "type" to "100", "limit" to limit.toString(), "offset" to offset.toString()
        ))
    }

    /**
     * 旧版 `/search/get` 的歌曲段不返回封面（album 里只有 picId，没有 picUrl），
     * 这里按 id 调 `/v3/song/detail` 一次性批量补齐并回写 `album.picUrl`（桌面 netease.ts:526-538 同款）。
     * 补齐失败不影响搜索结果，原样返回。
     */
    private fun backfillSearchCovers(raw: String): String {
        return try {
            val root = JSONObject(raw)
            val songs = root.optJSONObject("result")?.optJSONArray("songs") ?: return raw
            val missing = mutableListOf<Long>()
            for (i in 0 until songs.length()) {
                val s = songs.optJSONObject(i) ?: continue
                val album = s.optJSONObject("album") ?: s.optJSONObject("al")
                val pic = album?.optString("picUrl").orEmpty().ifBlank { album?.optString("pic").orEmpty() }
                if (pic.isBlank()) {
                    val id = s.optLong("id")
                    if (id > 0L) missing.add(id)
                }
            }
            if (missing.isEmpty()) return raw

            val detailRaw = getSongDetail(missing)
            val detailSongs = JSONObject(detailRaw).optJSONArray("songs") ?: return raw
            val coverMap = HashMap<Long, String>()
            for (i in 0 until detailSongs.length()) {
                val d = detailSongs.optJSONObject(i) ?: continue
                val id = d.optLong("id")
                val al = d.optJSONObject("al") ?: d.optJSONObject("album")
                val url = al?.optString("picUrl").orEmpty()
                if (id > 0L && url.isNotBlank()) coverMap[id] = url
            }
            if (coverMap.isEmpty()) return raw

            for (i in 0 until songs.length()) {
                val s = songs.optJSONObject(i) ?: continue
                val url = coverMap[s.optLong("id")] ?: continue
                val album = s.optJSONObject("album") ?: JSONObject().also { s.put("album", it) }
                if (album.optString("picUrl").isBlank()) album.put("picUrl", url)
            }
            root.toString()
        } catch (e: Exception) {
            Log.w(TAG, "backfillSearchCovers failed: ${e.message}")
            raw
        }
    }

    // == Song URL ==
    fun getSongUrl(songId: Long, level: String = "lossless"): String {
        return try {
            val resp = callEApi("/song/enhance/player/url/v1", mapOf(
                "ids" to "[$songId]", "level" to level, "encodeType" to "flac"
            ))
            val code = JSONObject(resp).optInt("code", -1)
            if (code == 301 && hasLogin()) {
                ensureWeapiSession()
                callEApi("/song/enhance/player/url/v1", mapOf(
                    "ids" to "[$songId]", "level" to level, "encodeType" to "flac"
                ))
            } else resp
        } catch (e: Exception) { throw e }
    }

    // == Song Detail ==
    fun getSongDetail(ids: List<Long>): String {
        val idsParam = ids.joinToString(",")
        val detailParam = ids.joinToString(",", "[", "]") { """{"id":$it}""" }
        return callWeApi("/v3/song/detail", mapOf("c" to detailParam, "ids" to "[$idsParam]"))
    }

    // == Lyrics ==
    fun getLyricNew(songId: Long): String {
        fun call(): String = callEApi("/song/lyric/v1", mapOf(
            "id" to songId.toString(), "cp" to "false", "lv" to "0", "tv" to "1",
            "rv" to "0", "yv" to "1", "ytv" to "1", "yrv" to "0"
        ))
        var resp = call()
        try {
            val code = JSONObject(resp).optInt("code", 200)
            if (code == 301 && hasLogin()) { ensureWeapiSession(); resp = call() }
        } catch (_: Exception) {}
        return resp
    }

    // == Playlist ==
    fun getUserPlaylists(userId: Long, offset: Int = 0, limit: Int = 30): String {
        return callWeApi("/user/playlist", mapOf(
            "uid" to userId.toString(), "offset" to offset.toString(),
            "limit" to limit.toString(), "includeVideo" to "true"
        ))
    }

    fun getPlaylistDetail(playlistId: Long): String {
        return callApi("/v6/playlist/detail", mapOf(
            "id" to playlistId.toString(), "n" to "100000", "s" to "8"
        ))
    }

    fun getCurrentUserAccount(): String {
        return callWeApi("/w/nuser/account/get")
    }

    fun getCurrentUserId(): Long {
        val raw = getCurrentUserAccount()
        val root = JSONObject(raw)
        if (root.optInt("code", -1) != 200) throw IllegalStateException("Failed to get user info: $raw")
        val profile = root.optJSONObject("profile")
        return profile?.optLong("userId")
            ?: throw IllegalStateException("userId not found: $raw")
    }

    // == Album ==
    fun getAlbumDetail(albumId: Long): String {
        return callWeApi("/v1/album/$albumId", mapOf("n" to "100000", "s" to "8"))
    }

    // == Artist ==
    fun getArtistSongs(artistId: Long, limit: Int = 200, offset: Int = 0): String {
        // /artist/top/song 不支持 offset 分页，仅用于首页加载（不带 offset）
        return callWeApi("/artist/top/song", mapOf(
            "id" to artistId.toString(), "order" to "hot",
            "limit" to limit.toString()
        ))
    }

    fun searchArtistSongs(artistName: String, limit: Int = 50, offset: Int = 0): String {
        // 同 searchSongs：cloudsearch/get/web 会触发 50000005 反爬，改走经典 search/get + 封面补齐
        val raw = callWeApi("/search/get", mapOf(
            "s" to artistName, "type" to "1", "limit" to limit.toString(), "offset" to offset.toString()
        ))
        return backfillSearchCovers(raw)
    }

    // == Comments ==
    fun getMusicComments(songId: Long, offset: Int = 0, limit: Int = 10): String {
        // 使用公开 GET 接口（无需 WEAPI 加密，兼容性更稳定）
        // 返回格式：{ "code":200, "total":..., "more":true, "comments":[...], "hotComments":[...] }
        return request(
            "https://music.163.com/api/v1/resource/comments/R_SO_4_$songId?limit=$limit&offset=$offset",
            emptyMap(), CryptoMode.API, "GET"
        )
    }

    fun likeComment(songId: Long, commentId: Long, like: Boolean): String {
        return callWeApi("/v2/comment/like", mapOf(
            "threadId" to "R_SO_4_$songId",
            "commentId" to commentId.toString(),
            "like" to like
        ))
    }

    fun postComment(songId: Long, content: String): String {
        return callWeApi("/comment", mapOf(
            "t" to "1",
            "type" to "0",
            "id" to songId.toString(),
            "content" to content,
            "threadId" to "R_SO_4_$songId"
        ))
    }

    /**
     * 查看某条评论的楼中楼回复（公开 GET 接口）
     * 返回 { code, data: { totalCount, data: [ {user, content, time, likedCount, ...} ] } }
     */
    fun getCommentReplies(songId: Long, commentId: Long, pageNo: Int = 1, pageSize: Int = 20): String {
        return request(
            "https://music.163.com/api/v2/comment/reply",
            mapOf(
                "rid" to "R_SO_4_$songId",
                "commentId" to commentId.toString(),
                "pageNo" to pageNo.toString(),
                "pageSize" to pageSize.toString(),
                "sortType" to "3"
            ),
            CryptoMode.API, "GET"
        )
    }

    /**
     * 回复某条评论（t=2），commentId 为被回复的评论 id
     */
    fun replyToComment(songId: Long, commentId: Long, content: String): String {
        return callWeApi("/comment", mapOf(
            "t" to "2",
            "type" to "0",
            "id" to songId.toString(),
            "content" to content,
            "commentId" to commentId.toString(),
            "threadId" to "R_SO_4_$songId"
        ))
    }
}
