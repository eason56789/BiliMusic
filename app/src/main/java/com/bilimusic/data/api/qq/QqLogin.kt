package com.bilimusic.data.api.qq

import android.util.Log
import com.bilimusic.data.api.HttpClients
import com.bilimusic.data.api.textAndClose
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.RemotePlaylistSummary
import com.bilimusic.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * QQ 音乐扫码登录 + 登录态云歌单。
 *
 * 移植自桌面端 `bilimusic-desktop/src/main/api/qqmusic.ts`:
 * - 扫码链路：`ptqrshow` 建码 → `ptqrlogin` 轮询（66 待扫 / 67 已扫待确认 / 65 过期 / 0 成功）
 *   → `check_sig` 回调拿 `p_skey` → OAuth `authorize` 拿 `code` → `QQLogin` 换 `musickey/musicid`
 *   （qqmusic.ts:557-856）。
 * - 登录用户歌单：自建 `fcg_user_created_diss` + 收藏 `fcg_get_profile_order_asset`（qqmusic.ts:865-925）。
 * - 用户资料：`fcg_get_profile_homepage`（qqmusic.ts:512-552）。
 *
 * 约定：
 * - 登录会话 cookie jar 在 Android 侧自行维护（OkHttp 不会逐跳累积自定义 cookie）；
 *   逐跳 302 用 [HttpClients.noRedirectClient] 手动跟随，仅限 `*.qq.com` 域。
 * - 每个请求带浏览器 UA + `Referer`；失败 / 超时统一 catch 后返回明确结果，不抛给 UI。
 * - TODO（桌面同样未实现）：短信 / 账号密码登录分支、`refresh_key` 静默续期、过期凭据自动刷新。
 */
@Singleton
class QqLogin @Inject constructor(
    private val preferences: AppPreferences
) {

    private companion object {
        const val TAG = "QqLogin"

        /** QQ 互联参数（QQ音乐）：aid 是 QQ音乐互联 appid，pt_3rd_aid/client_id 是 OAuth 应用 id（qqmusic.ts:560-563） */
        const val QQ_AID = "716027609"
        const val QQ_DAID = "383"
        const val QQ_CLIENT_ID = "100497308"
        const val PT_REFERER = "https://xui.ptlogin2.qq.com/"

        const val PTQR_SHOW = "https://ssl.ptlogin2.qq.com/ptqrshow"
        const val PTQR_LOGIN = "https://ssl.ptlogin2.qq.com/ptqrlogin"
        const val OAUTH_AUTHORIZE = "https://graph.qq.com/oauth2.0/authorize"
    }

    /** 登录成功后的完整凭据（cookie 串用于接口，refreshKey 留作后续静默续期） */
    data class QqAuth(
        val cookie: String,
        val musicid: String,
        val musickey: String,
        val refreshKey: String
    )

    /** 一次扫码会话：qrsig 轮询凭据 + 本次累积的 cookie jar + ptqrshow 返回的二维码 PNG 字节 */
    data class QrSession(
        val qrsig: String,
        internal val jar: MutableMap<String, String>,
        val qrBytes: ByteArray
    )

    /** 轮询结果（桌面 qqmusic.ts:692-696 的 QqQrResult 等价物） */
    sealed interface QqQrResult {
        /** 66：等待扫码 */
        data class Waiting(val message: String) : QqQrResult
        /** 67：已扫描，待手机确认 */
        data class Scanned(val message: String) : QqQrResult
        /** 65：二维码过期 */
        data object Expired : QqQrResult
        /** 0：登录成功，已落库 cookie */
        data class Ok(val auth: QqAuth) : QqQrResult
        /** 其他错误（解析失败 / 网络失败 / 收尾失败） */
        data class Error(val message: String) : QqQrResult
    }

    /** 云歌单结果：区分「未登录」与「拉取失败」，便于上层分别提示 */
    sealed interface PlaylistResult {
        data class Success(val playlists: List<RemotePlaylistSummary>) : PlaylistResult
        data object NotLoggedIn : PlaylistResult
        data class Error(val message: String) : PlaylistResult
    }

    /** 登录用户资料（qqmusic.ts:547-551） */
    data class QqProfile(val uin: String, val nickname: String, val avatar: String)

    /** 当前持久化 cookie 串（热读，空串=未登录） */
    val qqCookie: Flow<String> = preferences.qqCookie

    /** 当前 cookie 串（一次性读取）；空串表示未登录 */
    suspend fun currentCookie(): String = withContext(Dispatchers.IO) {
        preferences.qqCookie.first()
    }

    /**
     * 生成扫码二维码（桌面 qqmusic.ts:589-613）。
     * 响应 Set-Cookie 提取 `qrsig` 存入会话 jar；响应体即二维码 PNG 字节。
     * 建码失败（HTTP 非 2xx / 缺 qrsig）返回 null。
     */
    suspend fun createQr(): QrSession? = withContext(Dispatchers.IO) {
        try {
            val params = buildString {
                append("appid=").enc(QQ_AID)
                append("&e=2&l=M&s=3&d=72&v=4")
                append("&t=").enc(Math.random().toString())
                append("&daid=").enc(QQ_DAID)
                append("&pt_3rd_aid=").enc(QQ_CLIENT_ID)
            }
            HttpClients.get(
                "$PTQR_SHOW?$params",
                referer = PT_REFERER,
                ua = QqSign.UA,
                client = HttpClients.noRedirectClient
            ).use { resp ->
                val bytes = resp.body?.bytes() ?: return@withContext null
                if (!resp.isSuccessful) {
                    Log.w(TAG, "createQr HTTP ${resp.code}")
                    return@withContext null
                }
                val jar = cookiePairs(resp.headers("Set-Cookie"))
                val qrsig = jar["qrsig"].orEmpty()
                if (qrsig.isEmpty()) {
                    Log.w(TAG, "createQr: qrsig missing")
                    return@withContext null
                }
                QrSession(qrsig, jar, bytes)
            }
        } catch (e: Exception) {
            Log.w(TAG, "createQr failed: ${e.message}")
            null
        }
    }

    /**
     * 轮询一次扫码状态（桌面 qqmusic.ts:630-690）。
     * 成功时内部完成 check_sig → OAuth → QQLogin 三步收尾，并把 cookie 持久化到 [AppPreferences]。
     */
    suspend fun pollOnce(session: QrSession): QqQrResult = withContext(Dispatchers.IO) {
        try {
            val params = buildString {
                append("u1=").enc("https://graph.qq.com/oauth2.0/login_jump")
                append("&ptqrtoken=").enc(QqSign.hash33(session.qrsig).toString())
                append("&ptredirect=0&h=1&t=1&g=1&from_ui=1&ptlang=2052")
                append("&action=0-0-").enc(System.currentTimeMillis().toString())
                append("&js_ver=20102616&js_type=1&pt_uistyle=40")
                append("&aid=").enc(QQ_AID)
                append("&daid=").enc(QQ_DAID)
                append("&pt_3rd_aid=").enc(QQ_CLIENT_ID)
                append("&has_onekey=1")
            }
            val cookieHeader = session.jar
                .toMap().plus("qrsig" to session.qrsig)
                .map { "${it.key}=${it.value}" }
                .joinToString("; ")
            HttpClients.get(
                "$PTQR_LOGIN?$params",
                headers = mapOf("Cookie" to cookieHeader),
                referer = PT_REFERER,
                ua = QqSign.UA,
                client = HttpClients.noRedirectClient
            ).use { resp ->
                // 登录成功响应也可能种 cookie（登录态），并入 jar 供 check_sig 链使用（qqmusic.ts:660-663）
                session.jar.putAll(cookiePairs(resp.headers("Set-Cookie")))
                val text = resp.textAndClose()
                val args = parsePtuiArgs(text)
                if (args.isEmpty()) return@withContext QqQrResult.Error("二维码状态解析失败")

                return@withContext when (args[0]) {
                    "66" -> QqQrResult.Waiting("等待扫码…")
                    "67" -> QqQrResult.Scanned("已扫描，请在手机上确认")
                    "65" -> QqQrResult.Expired
                    "0" -> {
                        val checkSigUrl = args.getOrNull(2).orEmpty()
                        if (!checkSigUrl.startsWith("http://") && !checkSigUrl.startsWith("https://")) {
                            return@withContext QqQrResult.Error("登录回调解析失败")
                        }
                        val auth = finishQqQr(checkSigUrl, session.jar)
                            ?: return@withContext QqQrResult.Error("登录收尾失败")
                        preferences.setQqCookie(auth.cookie)
                        QqQrResult.Ok(auth)
                    }
                    else -> QqQrResult.Error(args.getOrNull(4) ?: "登录失败(${args[0]})")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "pollOnce failed: ${e.message}")
            QqQrResult.Error(e.message ?: "轮询失败")
        }
    }

    /**
     * 拉取当前登录用户资料（昵称 / 头像；桌面 qqmusic.ts:515-552）。
     * 未登录或拉取失败返回 null。
     */
    suspend fun profile(): QqProfile? = withContext(Dispatchers.IO) {
        try {
            val cookie = preferences.qqCookie.first()
            if (cookie.isBlank()) return@withContext null
            val uin = uinFromCookie(cookie)
            if (uin == "0") return@withContext null
            val keyst = Regex("(?:^|;\\s*)qm_keyst=([^;]+)").find(cookie)?.groupValues?.get(1) ?: ""
            val g = QqSign.hash33(keyst, 5381)
            val url = "https://c6.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg?" +
                "g_tk=$g&format=json&inCharset=utf8&outCharset=utf-8&notice=0&cid=205360838" +
                "&needNewCode=0&loginUin=${enc(uin)}&hostUin=0&userid=${enc(uin)}&reqfrom=1"
            HttpClients.get(
                url,
                headers = mapOf("Cookie" to cookie),
                referer = QqSign.REFERER,
                ua = QqSign.UA
            ).use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val root = JSONObject(resp.textAndClose())
                if (root.optInt("code", 0) != 0) return@withContext null
                val creator = root.optJSONObject("data")?.optJSONObject("creator") ?: return@withContext null
                val nick = QqSign.decodeEntities(
                    creator.optString("nick").ifBlank { creator.optString("name") }
                ).trim()
                if (nick.isEmpty()) return@withContext null
                val avatar = creator.optString("headpic").ifBlank { creator.optString("avatarUrl") }
                QqProfile(uin, nick, avatar)
            }
        } catch (e: Exception) {
            Log.w(TAG, "profile failed: ${e.message}")
            null
        }
    }

    /**
     * 登录用户的自建 + 收藏歌单（桌面 qqmusic.ts:865-925）。
     * 未登录返回 [PlaylistResult.NotLoggedIn]；收藏接口失败不阻断自建列表。
     */
    suspend fun userPlaylists(): PlaylistResult = withContext(Dispatchers.IO) {
        val cookie = preferences.qqCookie.first()
        if (cookie.isBlank()) return@withContext PlaylistResult.NotLoggedIn
        val uin = uinFromCookie(cookie)
        if (uin == "0") return@withContext PlaylistResult.NotLoggedIn
        val creator = profile()?.nickname ?: "QQ音乐用户"

        val out = mutableListOf<RemotePlaylistSummary>()
        val seen = mutableSetOf<String>()

        // 自建歌单（含「我喜欢」，dirid=201 用 tid 作为 id）
        runCatching {
            val createdUrl = "https://c.y.qq.com/rsc/fcgi-bin/fcg_user_created_diss?" +
                "hostUin=0&hostuin=${enc(uin)}&sin=0&size=200&g_tk=5381&loginUin=0" +
                "&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0"
            HttpClients.get(
                createdUrl,
                headers = mapOf("Cookie" to cookie),
                referer = "https://y.qq.com/portal/profile.html",
                ua = QqSign.UA
            ).use { resp ->
                val root = JSONObject(resp.textAndClose())
                if (root.optInt("code", 0) != 0 && root.optInt("code", 0) != 4000) {
                    Log.w(TAG, "created diss code=${root.optInt("code")}")
                    return@use
                }
                val disslist = root.optJSONObject("data")?.optJSONArray("disslist") ?: JSONArray()
                for (i in 0 until disslist.length()) {
                    val it = disslist.getJSONObject(i)
                    val dirid = it.optLong("dirid", 0L)
                    val id = if (dirid == 201L) it.optLong("tid", 0L) else dirid
                    val name = QqSign.decodeEntities(
                        it.optString("diss_name").ifBlank { it.optString("dissname") }
                    ).trim()
                    val idStr = id.toString()
                    if (id > 0 && name.isNotEmpty() && seen.add(idStr)) {
                        out += RemotePlaylistSummary(
                            source = MusicSource.QQMUSIC,
                            remoteId = idStr,
                            name = name,
                            coverUrl = it.optString("diss_cover").ifBlank { it.optString("imgurl") }.ifBlank { null },
                            songCount = it.optInt("song_cnt", it.optInt("song_count", 0)),
                            creator = creator,
                            description = null,
                            syncable = true
                        )
                    }
                }
            }
        }.onFailure { Log.w(TAG, "userPlaylists created failed: ${it.message}") }

        // 收藏歌单（失败不阻断自建列表，桌面 qqmusic.ts:908-923）
        runCatching {
            val favUrl = "https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg?" +
                "ct=20&cid=205360956&userid=${enc(uin)}&reqtype=3&sin=0&ein=99"
            HttpClients.get(
                favUrl,
                headers = mapOf("Cookie" to cookie),
                referer = QqSign.REFERER,
                ua = QqSign.UA
            ).use { resp ->
                val root = JSONObject(resp.textAndClose())
                val cdlist = root.optJSONObject("data")?.optJSONArray("cdlist") ?: JSONArray()
                for (i in 0 until cdlist.length()) {
                    val it = cdlist.getJSONObject(i)
                    val id = it.optLong("disstid", it.optLong("dissid", it.optLong("tid", 0L)))
                    val name = QqSign.decodeEntities(
                        it.optString("dissname").ifBlank { it.optString("diss_name") }
                    ).trim()
                    val idStr = id.toString()
                    if (id > 0 && name.isNotEmpty() && seen.add(idStr)) {
                        out += RemotePlaylistSummary(
                            source = MusicSource.QQMUSIC,
                            remoteId = idStr,
                            name = name,
                            coverUrl = it.optString("imgurl").ifBlank { it.optString("diss_cover") }.ifBlank { null },
                            songCount = it.optInt("song_count", it.optInt("song_cnt", 0)),
                            creator = creator,
                            description = null,
                            syncable = true
                        )
                    }
                }
            }
        }.onFailure { Log.w(TAG, "userPlaylists fav failed: ${it.message}") }

        PlaylistResult.Success(out)
    }

    /** 清除登录态（登出） */
    suspend fun logout() = withContext(Dispatchers.IO) {
        preferences.clearQqCookie()
    }

    // ============================== 内部实现 ==============================

    /**
     * 三步收尾（桌面 qqmusic.ts:784-856）：check_sig 回调 → 抓/换 OAuth code → QQLogin 换音乐凭据。
     */
    private suspend fun finishQqQr(checkSigUrl: String, seedJar: MutableMap<String, String>): QqAuth? =
        withContext(Dispatchers.IO) {
            try {
                // 1. check_sig：原样 GET 回调地址并手动跟随跳转，携带扫码链累积的 cookie jar
                val check = followRaw(checkSigUrl, "GET", null, seedJar, maxHops = 4)
                var code = check.hops
                    .mapNotNull { hop -> Regex("[?&]code=([^&]+)").find(hop)?.groupValues?.get(1) }
                    .firstOrNull()

                if (code.isNullOrEmpty()) {
                    // 跳转链里没直接带 code：需要 p_skey 算 g_tk 再走 OAuth authorize
                    val pskey = check.jar["p_skey"]
                    if (pskey.isNullOrEmpty()) {
                        Log.w(TAG, "p_skey missing: jar=${check.jar.keys}, hops=${check.hops.joinToString(" → ")}")
                        return@withContext null
                    }
                    val form = mapOf(
                        "response_type" to "code",
                        "client_id" to QQ_CLIENT_ID,
                        "redirect_uri" to "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/",
                        "scope" to "get_user_info,get_app_friends",
                        "state" to "state",
                        "switch" to "",
                        "from_ptlogin" to "1",
                        "src" to "1",
                        "update_auth" to "1",
                        "openapi" to "1010_1030",
                        "g_tk" to QqSign.hash33(pskey, 5381).toString(),
                        "auth_time" to System.currentTimeMillis().toString(),
                        "ui" to "${System.currentTimeMillis().toString(16)}-${Math.random().toString().drop(2).take(8)}"
                    )
                    val authChain = followRaw(OAUTH_AUTHORIZE, "POST", form, check.jar, maxHops = 1)
                    code = Regex("[?&]code=([^&]+)").find(authChain.location)?.groupValues?.get(1)
                    if (code.isNullOrEmpty()) {
                        Log.w(TAG, "OAuth code missing HTTP ${authChain.status}")
                        return@withContext null
                    }
                }

                // 3. QQLogin 换音乐凭据（musickey 即 qm_keyst）
                val req = JSONObject().apply {
                    put("module", "QQConnectLogin.LoginServer")
                    put("method", "QQLogin")
                    put("param", JSONObject().put("code", code))
                }
                val comm = JSONObject().apply {
                    put("tmeLoginType", "2")
                    put("format", "json")
                }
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
                    if (!resp.isSuccessful) return@withContext null
                    val root = JSONObject(text)
                    val data = root.optJSONObject("req")?.optJSONObject("data")
                        ?: root.optJSONObject("data")
                    val musickey = data?.optString("musickey").orEmpty()
                    if (root.optInt("code", 0) != 0 || musickey.isEmpty()) {
                        Log.w(TAG, "QQLogin code=${root.optInt("code")}")
                        return@withContext null
                    }
                    val musicid = data?.optString("musicid").orEmpty()
                        .ifBlank { data?.optString("str_musicid").orEmpty() }
                        .ifBlank {
                            Regex("[?&]uin=(\\d+)").find(checkSigUrl)?.groupValues?.get(1) ?: "0"
                        }
                    QqAuth(
                        cookie = "uin=$musicid; qm_keyst=$musickey; tmeLoginType=2",
                        musicid = musicid,
                        musickey = musickey,
                        refreshKey = data?.optString("refresh_key", "") ?: ""
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "finishQqQr failed: ${e.message}")
                null
            }
        }

    /** 手动跟随重定向链（最多 maxHops 跳，仅限 *.qq.com），逐跳累积 cookie，记录每跳去向（桌面 qqmusic.ts:746-781） */
    private suspend fun followRaw(
        url: String,
        method: String,
        body: Map<String, String>?,
        seedJar: MutableMap<String, String>,
        maxHops: Int
    ): RawChain = withContext(Dispatchers.IO) {
        val jar = seedJar.toMutableMap()
        val hops = mutableListOf<String>()
        var cur = url
        var status = 0
        var location = ""
        var currentMethod = method
        var currentBody = body

        for (i in 0 until maxHops) {
            val cookieHeader = jar.map { "${it.key}=${it.value}" }.joinToString("; ")
            val reqBuilder = Request.Builder()
                .url(cur)
                .header("User-Agent", QqSign.UA)
                .header("Referer", PT_REFERER)
            if (cookieHeader.isNotEmpty()) reqBuilder.header("Cookie", cookieHeader)

            val resp = if (currentMethod.equals("POST", true) && currentBody != null) {
                val formBody = FormBody.Builder()
                    .apply { currentBody.forEach { (k, v) -> add(k, v) } }
                    .build()
                HttpClients.noRedirectClient.newCall(reqBuilder.post(formBody).build()).execute()
            } else {
                HttpClients.noRedirectClient.newCall(reqBuilder.get().build()).execute()
            }

            resp.use { r ->
                status = r.code
                location = r.header("location") ?: ""
                hops.add("$status ${cur.take(90)}")
                jar.putAll(cookiePairs(r.headers("Set-Cookie")))
            }

            if (status in 300..399 && location.isNotEmpty()) {
                val nextUrl = runCatching { java.net.URL(java.net.URL(cur), location).toString() }.getOrNull()
                val target = nextUrl ?: break
                val host = runCatching { java.net.URL(target).host }.getOrNull() ?: ""
                if (!host.endsWith(".qq.com") && host != "qq.com") break
                cur = nextUrl
                currentMethod = "GET"
                currentBody = null
            } else {
                break
            }
        }
        RawChain(status, location, jar, hops)
    }

    /** 从 Set-Cookie 数组提取 name=value 对（桌面 qqmusic.ts:574-583） */
    private fun cookiePairs(setCookies: List<String>): MutableMap<String, String> {
        val out = mutableMapOf<String, String>()
        for (c in setCookies) {
            val first = c.split(";")[0]
            val idx = first.indexOf('=')
            if (idx <= 0) continue
            out[first.substring(0, idx).trim()] = first.substring(idx + 1).trim()
        }
        return out
    }

    /** 解析 ptuiCB('0','0','url','0','提示','昵称') 的单引号参数（桌面 qqmusic.ts:616-624） */
    private fun parsePtuiArgs(text: String): List<String> {
        val m = Regex("ptuiCB\\((.*)\\)").find(text) ?: return emptyList()
        val body = m.groupValues[1]
        val out = mutableListOf<String>()
        Regex("'((?:\\\\.|[^'])*)'").findAll(body).forEach { out.add(it.groupValues[1]) }
        return out
    }

    /** 从 cookie 取登录 uin（无登录态返回 "0"；值可能带 o 前缀；微信登录可能叫 wx_uin/wxuin，桌面 qqmusic.ts:40-47） */
    private fun uinFromCookie(cookie: String): String {
        val patterns = listOf(
            "(?:^|;\\s*)uin=(o?\\d+)",
            "(?:^|;\\s*)wx_uin=(o?\\d+)",
            "(?:^|;\\s*)wxuin=(o?\\d+)"
        )
        for (p in patterns) {
            Regex(p).find(cookie)?.groupValues?.get(1)?.let { raw ->
                return if (raw.startsWith("o")) raw.substring(1) else raw
            }
        }
        return "0"
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private data class RawChain(
        val status: Int,
        val location: String,
        val jar: MutableMap<String, String>,
        val hops: List<String>
    )
}


/** URL 编码追加（等价桌面 `encodeURIComponent`，登录参数逐项拼接时用） */
private fun StringBuilder.enc(value: String?): StringBuilder =
    append(java.net.URLEncoder.encode(value ?: "", "UTF-8"))
