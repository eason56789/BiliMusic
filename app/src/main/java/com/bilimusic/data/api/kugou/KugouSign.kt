package com.bilimusic.data.api.kugou

import java.security.MessageDigest

/**
 * 酷狗音乐三套 Android / Web 盐签名。
 *
 * 对应桌面端（只读参考，未做修改）：
 * - `bilimusic-desktop/src/main/api/kugouLogin.ts:16,36-42`：Bs（Web 盐，扫码登录）
 * - `bilimusic-desktop/src/main/api/qqkugou.ts:165-167,175-183`：Rs（普通版 Android 盐）
 * - `bilimusic-desktop/src/main/api/qqkugou.ts:216-222`：Lite（概念版盐，body 拼在中间）
 * - `bilimusic-desktop/src/main/api/qqkugou.ts:225-231`：kgWebSign（与 Bs 同一算法，Web 盐）
 *
 * 酷狗接口为纯 GET/POST JSON + MD5 盐签名，无私钥依赖，
 * 这里直接用 [MessageDigest]("MD5") 等价 Node `createHash('md5')`，未引入加密库。
 */
object KugouSign {

    /** Rs 主盐（普通版 Android 签名），qqkugou.ts:165 */
    private const val SALT_RS = "OIlwieks28dk2k092lksi2UIkp"

    /** Lite 概念版盐值（用错盐值会被拒），qqkugou.ts:167,203 */
    private const val SALT_LITE = "LnT6xpN3khm36zse0QzvmgTZ3waWdRSA"

    /** Bs / Web 盐（登录、云歌单 fallback），qqkugou.ts:202；kugouLogin.ts:16 */
    private const val SALT_WEB = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt"

    /** MD5 小写 hex（UTF-8），对齐 Node `createHash('md5').update(s,'utf8').digest('hex')` */
    private fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5")
        val bytes = digest.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Rs 签名（qqkugou.ts:175-183 `kgAndroidSign`）：
     * key 升序排序 → `k=v` 直接拼接（**无 `&` 分隔符**）→ md5(盐 + 拼接串 + 盐)。
     */
    fun rsSign(params: Map<String, String>): String {
        val joined = params.toSortedMap().entries.joinToString("") { (k, v) -> "$k=$v" }
        return md5Hex("$SALT_RS$joined$SALT_RS")
    }

    /**
     * Lite 签名（qqkugou.ts:216-222 `kgLiteSign`）：
     * key 升序 → `k=v` 拼接（无 `&`）→ md5(盐 + 拼接串 + body + 盐)，body 拼在中间。
     *
     * @param body 已序列化的请求体字符串（空 body 传 `""`）
     */
    fun liteSign(params: Map<String, String>, body: String): String {
        val joined = params.toSortedMap().entries.joinToString("") { (k, v) -> "$k=$v" }
        return md5Hex("$SALT_LITE$joined$body$SALT_LITE")
    }

    /**
     * Bs / Web 签名（qqkugou.ts:225-231 `kgWebSign`；kugouLogin.ts:36-42 `webSign`）：
     * 先拼成 `k=v` 串，再对**整串字典序排序**后拼接（无 `&`）→ md5(盐 + 拼接串 + 盐)，无 body。
     *
     * 注意与 Rs 的差别：Rs 是「先按 key 排序」，Bs 是「先拼 `k=v` 再对整串排序」；
     * 两者拼接都没有 `&`，不要写成 `k=v&k=v`。
     */
    fun webSign(params: Map<String, String>): String {
        val joined = params.map { (k, v) -> "$k=$v" }.sorted().joinToString("")
        return md5Hex("$SALT_WEB$joined$SALT_WEB")
    }

    /**
     * kgWebSign 别名（对齐 qqkugou.ts:225 导出函数名），实现与 [webSign] 完全一致。
     */
    fun kgWebSign(params: Map<String, String>): String = webSign(params)
}
