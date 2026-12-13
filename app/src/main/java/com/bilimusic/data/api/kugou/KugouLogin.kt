package com.bilimusic.data.api.kugou

import android.util.Log
import com.bilimusic.data.api.HttpClients
import com.bilimusic.data.api.textAndClose
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.RemotePlaylistSummary
import com.bilimusic.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 酷狗登录成功凭据（对应桌面 `kugouLogin.ts:8,117-130`）。
 *
 * @param userid 酷狗用户 id（响应里的 `userid` / `user_id` / `KugooID`）
 * @param token 登录 token（后续云歌单请求的 `Authorization: KugooToken <token>`）
 * @param vipToken 可选 VIP token（响应 `vip_token`，缺省 null）
 * @param nickname 可选昵称（部分成功响应带，缺省 null）
 */
data class KugouCredentials(
    val userid: String,
    val token: String,
    val vipToken: String?,
    val nickname: String?
)

/** 扫码轮询状态（对齐 `kugouLogin.ts:87-96`：等待 / 已扫待确认 / 过期 / 错误 / 成功） */
sealed interface KugouQrState {
    /** 等待扫码（状态 1 / 默认） */
    data class Waiting(val message: String) : KugouQrState

    /** 已扫描，待手机确认（状态 2） */
    data class Scanned(val message: String) : KugouQrState

    /** 二维码过期（状态 0） */
    data class Expired(val message: String) : KugouQrState

    /** 请求 / 解析失败 */
    data class Error(val message: String) : KugouQrState

    /** 授权成功（状态 4，已带 token/userid） */
    data class Ok(val credentials: KugouCredentials) : KugouQrState
}

/**
 * 登录态云歌单列表结果。
 *
 * 与「请求失败」区分：未登录（无 token/userid）走 [NotLoggedIn]；
 * 已登录但所有通道都失败走 [Failed]；成功走 [Success]。
 */
sealed interface KugouUserPlaylists {
    data class Success(val lists: List<RemotePlaylistSummary>) : KugouUserPlaylists
    object NotLoggedIn : KugouUserPlaylists
    data class Failed(val message: String) : KugouUserPlaylists
}

/**
 * 酷狗扫码登录 + 登录态云歌单客户端。
 *
 * 对应桌面端（只读参考，未做修改）：
 * - 建码 / 轮询：`kugouLogin.ts:1-135`，`v2/qrcode`（appid=1001）→
 *   `v2/get_userinfo_qrcode`（appid=3116），Bs/Web 签名。
 * - 云歌单：`qqkugou.ts:185-494`，主路径 gateway `/v7/get_all_list`（Lite 盐签名，body 居中），
 *   失败降级到三个 web 端点（Bs 签名 GET）。
 *
 * 网络调用一律 [Dispatchers.IO]；异常 catch 后 `Log.w` 并落到对应失败状态。
 */
@Singleton
class KugouLogin @Inject constructor(
    private val prefs: AppPreferences
) {

    companion object {
        private const val TAG = "KugouLogin"

        /** 建码接口（kugouLogin.ts:19,23） */
        private const val CREATE_HOST = "https://login-user.kugou.com/v2/qrcode"

        /** 轮询接口（kugouLogin.ts:20,24） */
        private const val POLL_HOST = "https://login-user.kugou.com/v2/get_userinfo_qrcode"

        private const val QR_TEXT_BASE = "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid="
        private const val QR_CREATE_APPID = "1001"
        private const val QR_IDENTITY_APPID = "3116"
        private const val SRC_APPID = "2919"
        private const val QR_CLIENTVER = "11440"

        /** 网关请求 UA（qqkugou.ts:207，Android 协议 UA，实测必需） */
        private const val GATEWAY_UA = "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi"
        private const val GATEWAY_BASE = "https://gateway.kugou.com"

        /** 轮询默认超时 120s（kugouLogin.ts 未设上限，这里给显式超时） */
        private const val POLL_TIMEOUT_MS = 120_000L
        private const val POLL_INTERVAL_MS = 2_500L
    }

    // ============================== 登录态 ==============================

    /** 读取已落库的登录凭据；未登录返回 null。 */
    suspend fun currentCredentials(): KugouCredentials? {
        val token = prefs.kugouToken.first()
        val userid = prefs.kugouUserId.first()
        if (token.isBlank() || userid.isBlank()) return null
        return KugouCredentials(
            userid = userid,
            token = token,
            vipToken = prefs.kugouVipToken.first().ifBlank { null },
            nickname = null
        )
    }

    /** 保存登录凭据到 AppPreferences（cookie 由 token/userid 派生，qqkugou.ts:241-246）。 */
    suspend fun saveCredentials(cred: KugouCredentials) {
        prefs.setKugouCredentials(
            cookie = buildAuthCookie(cred.userid, cred.token, cred.vipToken),
            token = cred.token,
            userId = cred.userid,
            vipToken = cred.vipToken
        )
    }

    /** 退出登录：清空全部酷狗登录态。 */
    suspend fun logout() = prefs.clearKugou()

    /** 派生请求 Cookie（对齐 qqkugou.ts:241-246：userid/KugooID/token/t，可选 vip_token）。 */
    private fun buildAuthCookie(userid: String, token: String, vipToken: String?): String {
        val parts = mutableListOf("userid=$userid", "KugooID=$userid", "token=$token", "t=$token")
        if (!vipToken.isNullOrBlank()) parts += "vip_token=$vipToken"
        return parts.joinToString("; ")
    }

    /** 设备指纹 mid：复用已落库值，否则生成 32 位随机串并持久化（对应 getOrCreateKugouMid）。 */
    private suspend fun ensureMid(): String {
        val saved = prefs.kugouMid.first()
        if (saved.isNotBlank()) return saved
        val mid = UUID.randomUUID().toString().replace("-", "").take(32)
        prefs.setKugouMid(mid)
        return mid
    }

    // ============================== 扫码建码 / 轮询 ==============================

    /**
     * 生成扫码登录二维码。
     *
     * @return `(qrcodeKey, 扫码内容链接)`；建码失败返回 null。
     */
    suspend fun createQr(): Pair<String, String>? = withContext(Dispatchers.IO) {
        val mid = ensureMid()
        val params = linkedMapOf(
            "dfid" to "-",
            "mid" to mid,
            "uuid" to mid,
            "clientver" to QR_CLIENTVER,
            "clienttime" to (System.currentTimeMillis() / 1000).toString(),
            "appid" to QR_CREATE_APPID,
            "type" to "1",
            "plat" to "4",
            "qrcode_txt" to "${QR_TEXT_BASE}$QR_IDENTITY_APPID&",
            "srcappid" to SRC_APPID
        )
        val json = signedGet(CREATE_HOST, params) ?: return@withContext null
        val data = json.optJSONObject("data") ?: JSONObject()
        val key = data.optString("qrcode")
            .ifBlank { data.optString("qrcode_key") }
            .ifBlank { data.optString("key") }
            .ifBlank { json.optString("qrcode") }
            .ifBlank { json.optString("key") }
            .trim()
        if (key.isBlank()) return@withContext null
        key to "${QR_TEXT_BASE}$QR_IDENTITY_APPID&qrcode=$key"
    }

    /**
     * 轮询一次扫码状态（状态 0 过期 / 1 等待 / 2 已扫待确认 / 4 成功）。
     * 成功时直接落库凭据；异常返回 [KugouQrState.Error]。
     */
    suspend fun pollOnce(key: String): KugouQrState = withContext(Dispatchers.IO) {
        val mid = ensureMid()
        val params = linkedMapOf(
            "dfid" to "-",
            "mid" to mid,
            "uuid" to mid,
            "clientver" to QR_CLIENTVER,
            "clienttime" to (System.currentTimeMillis() / 1000).toString(),
            "plat" to "4",
            "appid" to QR_IDENTITY_APPID,
            "srcappid" to SRC_APPID,
            "qrcode" to key
        )
        val json = signedGet(POLL_HOST, params)
            ?: return@withContext KugouQrState.Error("网络请求失败，请检查网络")
        val data = json.optJSONObject("data") ?: JSONObject()
        val status = data.optString("status")
            .ifBlank { json.optString("status") }
            .toIntOrNull() ?: -1
        when (status) {
            2 -> KugouQrState.Scanned("已扫描，请在手机上确认登录")
            0 -> KugouQrState.Expired("二维码已过期")
            4 -> {
                val token = data.optString("token")
                val userid = data.optString("userid")
                    .ifBlank { data.optString("user_id") }
                    .ifBlank { data.optString("KugooID") }
                if (token.isBlank() || userid.isBlank()) {
                    KugouQrState.Error("授权成功但未返回凭据")
                } else {
                    val vipToken = data.optString("vip_token").ifBlank { null }
                    val nickname = data.optString("nickname").ifBlank { null }
                    val cred = KugouCredentials(userid, token, vipToken, nickname)
                    saveCredentials(cred)
                    KugouQrState.Ok(cred)
                }
            }
            else -> KugouQrState.Waiting("等待扫码…")
        }
    }

    /**
     * 带超时的轮询循环：直到终态（成功 / 过期 / 错误）或超过 [timeoutMs]。
     * 协程被取消时立即返回 [KugouQrState.Error]，不继续占用资源。
     */
    suspend fun loginWithPolling(
        key: String,
        timeoutMs: Long = POLL_TIMEOUT_MS,
        intervalMs: Long = POLL_INTERVAL_MS
    ): KugouQrState {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val state = pollOnce(key)
            if (state !is KugouQrState.Waiting && state !is KugouQrState.Scanned) return state
            if (kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]?.isCancelled == true) {
                return KugouQrState.Error("登录已取消")
            }
            delay(intervalMs)
        }
        return KugouQrState.Expired("二维码已过期")
    }

    /** Bs/Web 签名 GET：签名拼在 query 上，UA 走桌面浏览器。 */
    private suspend fun signedGet(url: String, params: Map<String, String>): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val all = params.toMutableMap()
            all["signature"] = KugouSign.webSign(all)
            val qs = all.map { "${it.key}=${KugouApi.urlEncode(it.value)}" }.joinToString("&")
            val resp = HttpClients.get("$url?$qs", referer = "https://www.kugou.com/", ua = HttpClients.UA_DESKTOP)
            JSONObject(resp.textAndClose())
        } catch (e: Exception) {
            Log.w(TAG, "signedGet failed: $url", e)
            null
        }
    }

    // ============================== 登录态云歌单 ==============================

    /**
     * 拉取登录用户的自建 / 收藏歌单（qqkugou.ts:388-493）。
     *
     * 主路径 gateway `/v7/get_all_list`（Lite 盐签名）失败后，依次降级三个 web 端点（Bs 签名 GET）；
     * 未登录返回 [KugouUserPlaylists.NotLoggedIn]，全部通道失败返回 [KugouUserPlaylists.Failed]。
     */
    suspend fun fetchUserPlaylists(): KugouUserPlaylists = withContext(Dispatchers.IO) {
        val cred = currentCredentials() ?: return@withContext KugouUserPlaylists.NotLoggedIn
        val mid = ensureMid()

        // 主路径：gateway + Lite 签名（body 居中）
        val primary = collectUserLists { type, page -> fetchPrimary(cred, mid, type, page) }
        if (primary.isNotEmpty()) return@withContext KugouUserPlaylists.Success(toSummaries(primary))

        // fallback：三个 web 端点 + Bs 签名（qqkugou.ts:457-466）
        val fallbacks = listOf(
            "https://wwwapi.kugou.com/cloudlist.service/v1/get_all_list",
            "https://wwwapi.kugou.com/cloudlist/v1/get_all_list",
            "$GATEWAY_BASE/cloudlist.service/v1/get_all_list"
        )
        for (fb in fallbacks) {
            val got = collectUserLists { type, page -> fetchFallback(cred, mid, fb, type, page) }
            if (got.isNotEmpty()) return@withContext KugouUserPlaylists.Success(toSummaries(got))
        }
        KugouUserPlaylists.Failed("酷狗歌单列表拉取失败（所有通道均不可用）")
    }

    /** 遍历 type∈[2,0,1]、每页 100、最多 10 页；某 type 首页失败即换下一个 type（qqkugou.ts:418-453）。 */
    private suspend fun collectUserLists(
        fetch: suspend (type: Int, page: Int) -> JSONObject?
    ): List<JSONObject> {
        for (type in listOf(2, 0, 1)) {
            val items = mutableListOf<JSONObject>()
            var anyOk = false
            for (page in 1..10) {
                val json = try {
                    fetch(type, page)
                } catch (e: Exception) {
                    Log.w(TAG, "user list fail type=$type page=$page", e)
                    null
                }
                if (json == null || !isRespOk(json)) break
                val list = pickListArray(json)
                items += list
                anyOk = true
                if (list.size < 100) break
            }
            if (anyOk && items.isNotEmpty()) return items
        }
        return emptyList()
    }

    /** 主路径：POST gateway `/v7/get_all_list`，Lite 盐签名（body 拼在签名中间）。 */
    private suspend fun fetchPrimary(
        cred: KugouCredentials,
        mid: String,
        type: Int,
        page: Int
    ): JSONObject? = withContext(Dispatchers.IO) {
        val clienttime = (System.currentTimeMillis() / 1000).toString()
        val body = JSONObject().apply {
            put("userid", cred.userid)
            put("token", cred.token)
            put("total_ver", 979)
            put("type", type)
            put("page", page)
            put("pagesize", 100)
        }
        val bodyStr = body.toString()
        val params = linkedMapOf(
            "dfid" to "-",
            "mid" to mid,
            "uuid" to "-",
            "appid" to "3116",
            "clientver" to "11440",
            "clienttime" to clienttime,
            "token" to cred.token,
            "userid" to cred.userid,
            "plat" to "1"
        )
        params["signature"] = KugouSign.liteSign(params, bodyStr)
        val qs = params.map { "${it.key}=${KugouApi.urlEncode(it.value)}" }.joinToString("&")
        val cookie = buildAuthCookie(cred.userid, cred.token, cred.vipToken)
        val resp = HttpClients.postJson(
            url = "$GATEWAY_BASE/v7/get_all_list?$qs",
            json = bodyStr,
            headers = mapOf(
                "Cookie" to cookie,
                "dfid" to "-",
                "clienttime" to clienttime,
                "mid" to mid,
                "kg-rc" to "1",
                "kg-thash" to "5d816a0",
                "kg-rec" to "1",
                "kg-rf" to "B9EDA08A64250DEFFBCADDEE00F8F25F",
                "Authorization" to "KugooToken ${cred.token}",
                "x-router" to "cloudlist.service.kugou.com"
            ),
            ua = GATEWAY_UA
        )
        JSONObject(resp.textAndClose())
    }

    /** fallback：web 端点 GET，Bs/Web 签名（qqkugou.ts:305-342）。 */
    private suspend fun fetchFallback(
        cred: KugouCredentials,
        mid: String,
        url: String,
        type: Int,
        page: Int
    ): JSONObject? = withContext(Dispatchers.IO) {
        val params = linkedMapOf(
            "appid" to "1014",
            "clientver" to "9003",
            "clienttime" to (System.currentTimeMillis() / 1000).toString(),
            "mid" to mid,
            "uuid" to mid,
            "dfid" to "-",
            "userid" to cred.userid,
            "token" to cred.token,
            "type" to type.toString(),
            "page" to page.toString(),
            "pagesize" to "100",
            "plat" to "1"
        )
        params["signature"] = KugouSign.webSign(params)
        val qs = params.map { "${it.key}=${KugouApi.urlEncode(it.value)}" }.joinToString("&")
        val cookie = buildAuthCookie(cred.userid, cred.token, cred.vipToken)
        val resp = HttpClients.get(
            "$url?$qs",
            headers = mapOf("Cookie" to cookie, "Accept" to "application/json, text/plain, */*"),
            referer = "https://www.kugou.com/",
            ua = HttpClients.UA_DESKTOP
        )
        JSONObject(resp.textAndClose())
    }

    /** 响应成功判定（qqkugou.ts:345-349）：status===1，或 error_code===0 且 status 非 0。 */
    private fun isRespOk(json: JSONObject): Boolean {
        val status = json.optString("status", "1").ifBlank { "1" }.toIntOrNull() ?: 1
        val errorCode = json.optInt("error_code", -1)
        return status == 1 || (errorCode == 0 && status != 0)
    }

    /** 按桌面 Js() 的路径顺序取第一个非空数组（qqkugou.ts:352-381，多版本字段兼容）。 */
    private fun pickListArray(json: JSONObject): List<JSONObject> {
        val rootData = json.optJSONArray("data")
        if (rootData != null && rootData.length() > 0) {
            return (0 until rootData.length()).mapNotNull { rootData.optJSONObject(it) }
        }
        val data = json.optJSONObject("data") ?: JSONObject()
        val nested = data.optJSONObject("data") ?: JSONObject()
        val candidates = listOf(
            data.optJSONArray("info"),
            data.optJSONArray("files"),
            data.optJSONArray("songs"),
            data.optJSONArray("list"),
            data.optJSONArray("lists"),
            data.optJSONArray("playlist"),
            data.optJSONArray("playlists"),
            data.optJSONArray("list_info"),
            data.optJSONArray("listInfo"),
            data.optJSONArray("info_list"),
            data.optJSONArray("collection_list"),
            data.optJSONArray("collections"),
            nested.optJSONArray("info"),
            nested.optJSONArray("list"),
            nested.optJSONArray("files"),
            json.optJSONArray("info"),
            json.optJSONArray("list"),
            json.optJSONArray("lists"),
            json.optJSONArray("files")
        )
        for (arr in candidates) {
            if (arr != null && arr.length() > 0) {
                return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            }
        }
        return emptyList()
    }

    /** 归一化为 [RemotePlaylistSummary]：remoteId 取 global_collection_id，否则 specialid。 */
    private fun toSummaries(list: List<JSONObject>): List<RemotePlaylistSummary> {
        val out = mutableListOf<RemotePlaylistSummary>()
        for (it in list) {
            val gcid = it.optString("global_collection_id").trim()
            val specialId = it.optString("specialid").ifBlank { it.optString("special_id") }.trim()
            val id = gcid.ifBlank { if (specialId != "0") specialId else "" }
            val name = KugouApi.decodeEntities(
                it.optString("name").ifBlank { it.optString("specialname") }.ifBlank { it.optString("list_name") }.trim()
            )
            if (id.isBlank() || name.isBlank()) continue
            val coverRaw = it.optString("imgurl")
                .ifBlank { it.optString("pic") }
                .ifBlank { it.optString("img") }
                .ifBlank { it.optString("s_cover") }
            val count = it.optString("count")
                .ifBlank { it.optString("songcount") }
                .ifBlank { it.optString("song_count") }
                .toIntOrNull() ?: 0
            val creator = KugouApi.decodeEntities(it.optString("nickname").ifBlank { it.optString("username") })
                .ifBlank { null }
            out += RemotePlaylistSummary(
                source = MusicSource.KUGOU,
                remoteId = id,
                name = name,
                coverUrl = KugouApi.normalizeCover(coverRaw),
                songCount = count,
                creator = creator,
                description = null,
                syncable = true
            )
        }
        return out
    }
}
