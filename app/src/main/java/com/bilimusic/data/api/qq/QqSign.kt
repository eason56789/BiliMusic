package com.bilimusic.data.api.qq

import com.bilimusic.data.api.HttpClients
import org.json.JSONObject

/**
 * QQ 音乐签名 / 公共常量 / 文本解码工具。
 *
 * 移植自桌面端 `bilimusic-desktop/src/main/api/qqmusic.ts`:
 * - [hash33]: qqmusic.ts:50-53（QQ g_tk / ptqrtoken 同源的 33 进制散列）
 * - [comm]:  qqmusic.ts:140 / 191 / 262 等 musicu.fcg 请求体的 comm 字段
 * - UA / Referer: qqmusic.ts:19-20 / 56-59
 *
 * QQ 匿名接口无强加密：只有 hash33 散列 + 明文 JSON，不需要额外签名通道。
 */
object QqSign {

    /** 音乐播放页 Referer（防盗链），取流 / 接口请求均带 */
    const val REFERER = "https://y.qq.com/"

    /** musicu.fcg 统一网关（搜索 / 歌手信息 / vkey / 歌词均走它） */
    const val MUSICU_URL = "https://u.y.qq.com/cgi-bin/musicu.fcg"

    /** 桌面端 UA（qqmusic.ts:19-20 为 Chrome 120，这里复用共享的桌面 Chrome UA，语义等价） */
    val UA: String get() = HttpClients.UA_DESKTOP

    /**
     * QQ 33 进制散列（桌面 qqmusic.ts:50-53）。
     *
     * 原始 JS：`for (i...) h += (h << 5) + charCodeAt(i); return h & 0x7fffffff`。
     * Kotlin 侧用 Long 累加避免 int32 溢出，最后按 31 位掩码截断，与 JS 位运算结果一致。
     *
     * @param s 待散列字符串
     * @param h 初始值（桌面端算 ptqrtoken 默认 0；算 g_tk 时传 5381）
     */
    fun hash33(s: String, h: Long = 0L): Long {
        var acc = h
        for (ch in s) {
            acc += (acc shl 5) + ch.code
        }
        return acc and 0x7fffffffL
    }

    /**
     * 构造 musicu.fcg 请求体里的 comm 公共字段（桌面 qqmusic.ts:140 等）。
     *
     * @param ct   客户端类型（搜索 / 歌手信息默认 19，vkey 为 24）
     * @param cv   客户端版本（搜索 / 歌手信息默认 1859，vkey 为 0）
     * @param uin  登录 uin，匿名态为 "0"
     * @param format 响应格式，固定 "json"
     */
    fun comm(
        ct: String = "19",
        cv: String = "1859",
        uin: String = "0",
        format: String = "json"
    ): JSONObject = JSONObject().apply {
        put("ct", ct)
        put("cv", cv)
        put("uin", uin)
        put("format", format)
    }

    /**
     * HTML 实体解码（QQ 返回的歌名 / 歌手名里常见 &amp; 等）。
     * 移植自桌面 qqmusic.ts:72-80。
     */
    fun decodeEntities(s: String): String = s
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
}
