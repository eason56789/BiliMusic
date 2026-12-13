package com.bilimusic.data.api.qq

import java.util.zip.Inflater

/**
 * QQ 音乐原生逐字歌词（QRC）解密与解析。
 *
 * 移植自桌面端 `bilimusic-desktop/src/main/api/qqLyrics.ts:26-241`：
 * - 私有 DES：S 盒 / 初始置换 / 逆置换 / Feistel / 密钥编排，位序按 QQ 实现原样翻译。
 *   **不能用 javax.crypto 的标准 des-ede3 代替**（桌面 qqLyrics.ts:12-13 已实测密文不匹配）。
 * - 解压：先按 zlib（带 78 9c 头）解压，失败再按 raw deflate 解压。
 * - 解析：`[行起点ms,行时长ms]逐字(起点ms,时长ms)`，产出「行 → 字」两级时间戳。
 */
object QqQrc {

    /** 逐字时间戳 */
    data class QrcWord(val text: String, val timeMs: Long)

    /** 一行歌词：行时间 + 逐字文本 / 逐字时间 */
    data class QrcLine(
        val timeMs: Long,
        val text: String,
        val wordTimes: List<Long>,
        val words: List<QrcWord>
    )

    // ============================== 私有 DES（qqLyrics.ts:26-141） ==============================

    /** S 盒（8×64），qqLyrics.ts:26-35 */
    private val SBOX: Array<IntArray> = arrayOf(
        intArrayOf(14, 4, 13, 1, 2, 15, 11, 8, 3, 10, 6, 12, 5, 9, 0, 7, 0, 15, 7, 4, 14, 2, 13, 1, 10, 6, 12, 11, 9, 5, 3, 8, 4, 1, 14, 8, 13, 6, 2, 11, 15, 12, 9, 7, 3, 10, 5, 0, 15, 12, 8, 2, 4, 9, 1, 7, 5, 11, 3, 14, 10, 0, 6, 13),
        intArrayOf(15, 1, 8, 14, 6, 11, 3, 4, 9, 7, 2, 13, 12, 0, 5, 10, 3, 13, 4, 7, 15, 2, 8, 15, 12, 0, 1, 10, 6, 9, 11, 5, 0, 14, 7, 11, 10, 4, 13, 1, 5, 8, 12, 6, 9, 3, 2, 15, 13, 8, 10, 1, 3, 15, 4, 2, 11, 6, 7, 12, 0, 5, 14, 9),
        intArrayOf(10, 0, 9, 14, 6, 3, 15, 5, 1, 13, 12, 7, 11, 4, 2, 8, 13, 7, 0, 9, 3, 4, 6, 10, 2, 8, 5, 14, 12, 11, 15, 1, 13, 6, 4, 9, 8, 15, 3, 0, 11, 1, 2, 12, 5, 10, 14, 7, 1, 10, 13, 0, 6, 9, 8, 7, 4, 15, 14, 3, 11, 5, 2, 12),
        intArrayOf(7, 13, 14, 3, 0, 6, 9, 10, 1, 2, 8, 5, 11, 12, 4, 15, 13, 8, 11, 5, 6, 15, 0, 3, 4, 7, 2, 12, 1, 10, 14, 9, 10, 6, 9, 0, 12, 11, 7, 13, 15, 1, 3, 14, 5, 2, 8, 4, 3, 15, 0, 6, 10, 10, 13, 8, 9, 4, 5, 11, 12, 7, 2, 14),
        intArrayOf(2, 12, 4, 1, 7, 10, 11, 6, 8, 5, 3, 15, 13, 0, 14, 9, 14, 11, 2, 12, 4, 7, 13, 1, 5, 0, 15, 10, 3, 9, 8, 6, 4, 2, 1, 11, 10, 13, 7, 8, 15, 9, 12, 5, 6, 3, 0, 14, 11, 8, 12, 7, 1, 14, 2, 13, 6, 15, 0, 9, 10, 4, 5, 3),
        intArrayOf(12, 1, 10, 15, 9, 2, 6, 8, 0, 13, 3, 4, 14, 7, 5, 11, 10, 15, 4, 2, 7, 12, 9, 5, 6, 1, 13, 14, 0, 11, 3, 8, 9, 14, 15, 5, 2, 8, 12, 3, 7, 0, 4, 10, 1, 13, 11, 6, 4, 3, 2, 12, 9, 5, 15, 10, 11, 14, 1, 7, 6, 0, 8, 13),
        intArrayOf(4, 11, 2, 14, 15, 0, 8, 13, 3, 12, 9, 7, 5, 10, 6, 1, 13, 0, 11, 7, 4, 9, 1, 10, 14, 3, 5, 12, 2, 15, 8, 6, 1, 4, 11, 13, 12, 3, 7, 14, 10, 15, 6, 8, 0, 5, 9, 2, 6, 11, 13, 8, 1, 4, 10, 7, 9, 5, 0, 15, 14, 2, 3, 12),
        intArrayOf(13, 2, 8, 4, 6, 15, 11, 1, 10, 9, 3, 14, 5, 0, 12, 7, 1, 15, 13, 8, 10, 3, 7, 4, 12, 5, 6, 11, 0, 14, 9, 2, 7, 11, 4, 1, 9, 12, 14, 2, 0, 6, 10, 13, 15, 3, 5, 8, 2, 1, 14, 7, 4, 10, 8, 13, 15, 12, 9, 0, 3, 5, 6, 11)
    )

    /** 从 64 位块（8 字节数组）按 QQ 位序取第 t 位放到输出第 n 位（qqLyrics.ts:38-42） */
    private fun bitAt(block: ByteArray, t: Int, n: Int): Int {
        val byte = (t / 32) * 4 + 3 - (t % 32) / 8
        val bit = 7 - (t % 8)
        return ((block[byte].toInt() shr bit) and 1) shl n
    }

    /** 从 32 位整数取第 t 位（高位起）放到输出第 n 位（qqLyrics.ts:45-47） */
    private fun bitFromWord(e: Int, t: Int, n: Int): Int =
        ((e ushr (31 - t)) and 1) shl n

    /** (e<<t) 截断到 32 位后右移 n（qqLyrics.ts:50-52） */
    private fun shl32(e: Int, t: Int, n: Int): Int =
        ((e shl t) and 0x80000000.toInt()) ushr n

    /** S 盒行/列换算（QQ 位序，qqLyrics.ts:55-57） */
    private fun sboxIdx(e: Int): Int =
        (e and 32) or ((e and 31) shr 1) or ((e and 1) shl 4)

    /** 初始置换 IP：8 字节块 → [L0, R0]（qqLyrics.ts:60-65） */
    private fun ipSplit(e: ByteArray): Pair<Int, Int> {
        val l = (bitAt(e, 57, 31) or bitAt(e, 49, 30) or bitAt(e, 41, 29) or bitAt(e, 33, 28) or
            bitAt(e, 25, 27) or bitAt(e, 17, 26) or bitAt(e, 9, 25) or bitAt(e, 1, 24) or
            bitAt(e, 59, 23) or bitAt(e, 51, 22) or bitAt(e, 43, 21) or bitAt(e, 35, 20) or
            bitAt(e, 27, 19) or bitAt(e, 19, 18) or bitAt(e, 11, 17) or bitAt(e, 3, 16) or
            bitAt(e, 61, 15) or bitAt(e, 53, 14) or bitAt(e, 45, 13) or bitAt(e, 37, 12) or
            bitAt(e, 29, 11) or bitAt(e, 21, 10) or bitAt(e, 13, 9) or bitAt(e, 5, 8) or
            bitAt(e, 63, 7) or bitAt(e, 55, 6) or bitAt(e, 47, 5) or bitAt(e, 39, 4) or
            bitAt(e, 31, 3) or bitAt(e, 23, 2) or bitAt(e, 15, 1) or bitAt(e, 7, 0))
        val r = (bitAt(e, 56, 31) or bitAt(e, 48, 30) or bitAt(e, 40, 29) or bitAt(e, 32, 28) or
            bitAt(e, 24, 27) or bitAt(e, 16, 26) or bitAt(e, 8, 25) or bitAt(e, 0, 24) or
            bitAt(e, 58, 23) or bitAt(e, 50, 22) or bitAt(e, 42, 21) or bitAt(e, 34, 20) or
            bitAt(e, 26, 19) or bitAt(e, 18, 18) or bitAt(e, 10, 17) or bitAt(e, 2, 16) or
            bitAt(e, 60, 15) or bitAt(e, 52, 14) or bitAt(e, 44, 13) or bitAt(e, 36, 12) or
            bitAt(e, 28, 11) or bitAt(e, 20, 10) or bitAt(e, 12, 9) or bitAt(e, 4, 8) or
            bitAt(e, 62, 7) or bitAt(e, 54, 6) or bitAt(e, 46, 5) or bitAt(e, 38, 4) or
            bitAt(e, 30, 3) or bitAt(e, 22, 2) or bitAt(e, 14, 1) or bitAt(e, 6, 0))
        return l to r
    }

    /** 逆初始置换：32 位 R/L → 8 字节（qqLyrics.ts:68-79） */
    private fun ipInverse(l: Int, r: Int): ByteArray {
        val out = ByteArray(8)
        out[3] = (bitFromWord(r, 7, 7) or bitFromWord(l, 7, 6) or bitFromWord(r, 15, 5) or bitFromWord(l, 15, 4) or
            bitFromWord(r, 23, 3) or bitFromWord(l, 23, 2) or bitFromWord(r, 31, 1) or bitFromWord(l, 31, 0) ).toByte()
        out[2] = (bitFromWord(r, 6, 7) or bitFromWord(l, 6, 6) or bitFromWord(r, 14, 5) or bitFromWord(l, 14, 4) or
            bitFromWord(r, 22, 3) or bitFromWord(l, 22, 2) or bitFromWord(r, 30, 1) or bitFromWord(l, 30, 0) ).toByte()
        out[1] = (bitFromWord(r, 5, 7) or bitFromWord(l, 5, 6) or bitFromWord(r, 13, 5) or bitFromWord(l, 13, 4) or
            bitFromWord(r, 21, 3) or bitFromWord(l, 21, 2) or bitFromWord(r, 29, 1) or bitFromWord(l, 29, 0) ).toByte()
        out[0] = (bitFromWord(r, 4, 7) or bitFromWord(l, 4, 6) or bitFromWord(r, 12, 5) or bitFromWord(l, 12, 4) or
            bitFromWord(r, 20, 3) or bitFromWord(l, 20, 2) or bitFromWord(r, 28, 1) or bitFromWord(l, 28, 0) ).toByte()
        out[7] = (bitFromWord(r, 3, 7) or bitFromWord(l, 3, 6) or bitFromWord(r, 11, 5) or bitFromWord(l, 11, 4) or
            bitFromWord(r, 19, 3) or bitFromWord(l, 19, 2) or bitFromWord(r, 27, 1) or bitFromWord(l, 27, 0) ).toByte()
        out[6] = (bitFromWord(r, 2, 7) or bitFromWord(l, 2, 6) or bitFromWord(r, 10, 5) or bitFromWord(l, 10, 4) or
            bitFromWord(r, 18, 3) or bitFromWord(l, 18, 2) or bitFromWord(r, 26, 1) or bitFromWord(l, 26, 0) ).toByte()
        out[5] = (bitFromWord(r, 1, 7) or bitFromWord(l, 1, 6) or bitFromWord(r, 9, 5) or bitFromWord(l, 9, 4) or
            bitFromWord(r, 17, 3) or bitFromWord(l, 17, 2) or bitFromWord(r, 25, 1) or bitFromWord(l, 25, 0) ).toByte()
        out[4] = (bitFromWord(r, 0, 7) or bitFromWord(l, 0, 6) or bitFromWord(r, 8, 5) or bitFromWord(l, 8, 4) or
            bitFromWord(r, 16, 3) or bitFromWord(l, 16, 2) or bitFromWord(r, 24, 1) or bitFromWord(l, 24, 0) ).toByte()
        return out
    }

    /** 轮函数 f(R, 子密钥)（qqLyrics.ts:82-88） */
    private fun feistel(e: Int, t: IntArray): Int {
        val expL = (shl32(e, 31, 0) or ((e and 0xF0000000.toInt()) ushr 1) or shl32(e, 4, 5) or
            shl32(e, 3, 6) or ((e and 0x0F000000) ushr 3) or shl32(e, 8, 11) or shl32(e, 7, 12) or
            ((e and 0x00F00000) ushr 5) or shl32(e, 12, 17) or shl32(e, 11, 18) or
            ((e and 0x000F0000) ushr 7) or shl32(e, 16, 23))
        val expR = (shl32(e, 15, 0) or ((e and 61440) shl 15) or shl32(e, 20, 5) or shl32(e, 19, 6) or
            ((e and 3840) shl 13) or shl32(e, 24, 11) or shl32(e, 23, 12) or ((e and 240) shl 11) or
            shl32(e, 28, 17) or shl32(e, 27, 18) or ((e and 15) shl 9) or shl32(e, 0, 23))
        val xored = intArrayOf(
            expL ushr 24 and 255,
            expL ushr 16 and 255,
            expL ushr 8 and 255,
            expR ushr 24 and 255,
            expR ushr 16 and 255,
            expR ushr 8 and 255
        ).mapIndexed { i, v -> v xor t[i] }.toIntArray()

        val s = (SBOX[0][sboxIdx(xored[0] ushr 2)] shl 28) or
            (SBOX[1][sboxIdx(((xored[0] and 3) shl 4) or (xored[1] ushr 4))] shl 24) or
            (SBOX[2][sboxIdx(((xored[1] and 15) shl 2) or (xored[2] ushr 6))] shl 20) or
            (SBOX[3][sboxIdx(xored[2] and 63)] shl 16) or
            (SBOX[4][sboxIdx(xored[3] ushr 2)] shl 12) or
            (SBOX[5][sboxIdx(((xored[3] and 3) shl 4) or (xored[4] ushr 4))] shl 8) or
            (SBOX[6][sboxIdx(((xored[4] and 15) shl 2) or (xored[5] ushr 6))] shl 4) or
            SBOX[7][sboxIdx(xored[5] and 63)]

        return (shl32(s, 15, 0) or shl32(s, 6, 1) or shl32(s, 19, 2) or shl32(s, 20, 3) or
            shl32(s, 28, 4) or shl32(s, 11, 5) or shl32(s, 27, 6) or shl32(s, 16, 7) or
            shl32(s, 0, 8) or shl32(s, 14, 9) or shl32(s, 22, 10) or shl32(s, 25, 11) or
            shl32(s, 4, 12) or shl32(s, 17, 13) or shl32(s, 30, 14) or shl32(s, 9, 15) or
            shl32(s, 1, 16) or shl32(s, 7, 17) or shl32(s, 23, 18) or shl32(s, 13, 19) or
            shl32(s, 31, 20) or shl32(s, 26, 21) or shl32(s, 2, 22) or shl32(s, 8, 23) or
            shl32(s, 18, 24) or shl32(s, 12, 25) or shl32(s, 29, 26) or shl32(s, 5, 27) or
            shl32(s, 21, 28) or shl32(s, 10, 29) or shl32(s, 3, 30) or shl32(s, 24, 31))
    }

    /** 单块 DES（dir=1 加密轮序 / dir=0 解密轮序，qqLyrics.ts:91-100） */
    private fun desBlock(e: ByteArray, t: Array<IntArray>): ByteArray {
        var (l, r) = ipSplit(e)
        for (i in 0 until 15) {
            val prev = r
            r = feistel(r, t[i]) xor l
            l = prev
        }
        l = feistel(r, t[15]) xor l
        return ipInverse(l, r)
    }

    /** 8 字节密钥 → 16 轮子密钥（dir=0 时轮序反转，qqLyrics.ts:103-124） */
    private fun keySchedule(e: ByteArray, dir: Int): Array<IntArray> {
        val subkeys = Array(16) { IntArray(6) }
        val shifts = intArrayOf(1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1)
        val pc1L = intArrayOf(56, 48, 40, 32, 24, 16, 8, 0, 57, 49, 41, 33, 25, 17, 9, 1, 58, 50, 42, 34, 26, 18, 10, 2, 59, 51, 43, 35)
        val pc1R = intArrayOf(62, 54, 46, 38, 30, 22, 14, 6, 61, 53, 45, 37, 29, 21, 13, 5, 60, 52, 44, 36, 28, 20, 12, 4, 27, 19, 11, 3)
        val pc2 = intArrayOf(13, 16, 10, 23, 0, 4, 2, 27, 14, 5, 20, 9, 22, 18, 11, 3, 25, 7, 15, 6, 26, 19, 12, 1, 40, 51, 30, 36, 46, 54, 29, 39, 50, 44, 32, 47, 43, 48, 38, 55, 33, 52, 45, 41, 49, 35, 28, 31)

        var c = 0
        for (i in 0 until 28) c = c or bitAt(e, pc1L[i], 31 - i)
        var d = 0
        for (i in 0 until 28) d = d or bitAt(e, pc1R[i], 31 - i)

        for (round in 0 until 16) {
            c = (((c shl shifts[round]) or (c ushr (28 - shifts[round]))) and 0xFFFFFFF0.toInt())
            d = (((d shl shifts[round]) or (d ushr (28 - shifts[round]))) and 0xFFFFFFF0.toInt())
            val idx = if (dir == 0) 15 - round else round
            val sk = subkeys[idx]
            for (i in 0 until 24) sk[i / 8] = sk[i / 8] or bitFromWord(c, pc2[i], 7 - (i % 8))
            for (i in 24 until 48) sk[i / 8] = sk[i / 8] or bitFromWord(d, pc2[i] - 27, 7 - (i % 8))
        }
        return subkeys
    }

    /** 24 字节盐拆三段 8 字节密钥（qqLyrics.ts:127-134） */
    private fun tripleKeys(e: ByteArray, dir: Int): Array<Array<IntArray>> {
        val k1 = e.copyOfRange(0, 8)
        val k2 = e.copyOfRange(8, 16)
        val k3 = e.copyOfRange(16, 24)
        return if (dir == 1) {
            arrayOf(keySchedule(k1, 1), keySchedule(k2, 0), keySchedule(k3, 1))
        } else {
            arrayOf(keySchedule(k3, 0), keySchedule(k2, 1), keySchedule(k1, 0))
        }
    }

    /** 3DES 逐块：三段密钥依次各处理一块（qqLyrics.ts:137-141） */
    private fun desTriple(e: ByteArray, keys: Array<Array<IntArray>>): ByteArray {
        var block = e
        for (i in 0 until 3) block = desBlock(block, keys[i])
        return block
    }

    /** QRC 固定解密盐（24 字节，qqLyrics.ts:144） */
    private val QRC_KEY_SALT = "!@#)(*$%123ZXC!@!@#)(NHL".encodeToByteArray()

    /**
     * QRC 密文（hex）→ 解密 → zlib/raw 解压 → 明文（qqLyrics.ts:147-170）。
     *
     * @throws IllegalArgumentException 密文为空时
     * @throws Exception 解压 / 解密失败时抛出，由调用方 catch
     */
    fun decryptQrcPayload(hex: String): String {
        val trimmed = hex.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("QRC 密文为空")
        val data = trimmed.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        if (data.isEmpty()) throw IllegalArgumentException("QRC 密文为空")

        val keys = tripleKeys(QRC_KEY_SALT, 0)
        val out = ByteArray(data.size)
        var off = 0
        while (off < data.size) {
            val segLen = minOf(8, data.size - off)
            val block = ByteArray(8)
            System.arraycopy(data, off, block, 0, segLen)
            val dec = desTriple(block, keys)
            System.arraycopy(dec, 0, out, off, segLen)
            off += 8
        }
        return inflateQrc(out)
    }

    /** 先按 zlib（带 78 9c 头）解压，失败再按 raw deflate（qqLyrics.ts:165-169） */
    private fun inflateQrc(data: ByteArray): String {
        return try {
            inflate(data, nowrap = false)
        } catch (e: Exception) {
            inflate(data, nowrap = true)
        }
    }

    private fun inflate(data: ByteArray, nowrap: Boolean): String {
        val inflater = Inflater(nowrap)
        inflater.setInput(data)
        val buf = ByteArray(65536)
        val sb = StringBuilder()
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n <= 0) break
            sb.append(String(buf, 0, n, Charsets.UTF_8))
        }
        inflater.end()
        return sb.toString()
    }

    // ============================== QRC 文本解析（qqLyrics.ts:175-241） ==============================

    /** 从 QRC XML 里抽 LyricContent 属性正文（失败则原样返回，qqLyrics.ts:175-178） */
    fun extractLyricContent(text: String): String {
        val m = Regex("LyricContent=\"([\\s\\S]*)\"\\s*/?>").find(text)
        return m?.groupValues?.get(1) ?: text
    }

    /**
     * 解析 QRC 逐字行，产出「行 → 字」两级时间戳（qqLyrics.ts:186-241）。
     * wordTimes / words 语义与网易 YRC 一致：words 拼接为行文本，timeMs 为字起点 ms。
     */
    fun parseQrc(content: String): List<QrcLine> {
        val lines = mutableListOf<QrcLine>()
        val headRe = Regex("^\\[(\\d+),(\\d+)](.*)")
        val tagRe = Regex("\\((\\d+),(\\d+)(?:,\\d+)?\\)")

        for (raw in content.removePrefix("\uFEFF").split(Regex("\r?\n"))) {
            val head = headRe.find(raw) ?: continue
            val startMs = head.groupValues[1].toLong()
            val body = head.groupValues[3]

            val tags = tagRe.findAll(body).map { m ->
                Tag(
                    startMs = m.groupValues[1].toLong(),
                    durMs = m.groupValues[2].toLong(),
                    segStart = m.range.first,
                    segEnd = m.range.last + 1
                )
            }.toList()
            if (tags.isEmpty()) continue

            val segs = mutableListOf<String>()
            var cursor = 0
            for (t in tags) {
                segs.add(body.substring(cursor, t.segStart))
                cursor = t.segEnd
            }
            segs.add(body.substring(cursor))

            // 布局判断：首段非空且末段为空 → 标在字后；反之取标后（qqLyrics.ts:216-217）
            val tagAfterWord = segs.first().trim().isNotEmpty() && segs.last().trim().isEmpty()
            val tagBeforeWord = segs.first().trim().isEmpty() && segs.last().trim().isNotEmpty()

            val words = mutableListOf<QrcWord>()
            for (i in tags.indices) {
                val before = segs.getOrElse(i) { "" }
                val after = segs.getOrElse(i + 1) { "" }
                val text: String = when {
                    tagAfterWord -> before
                    tagBeforeWord || (after.trim().isNotEmpty() && before.trim().isEmpty()) -> after
                    before.trim().isNotEmpty() && after.trim().isEmpty() -> before
                    else -> if (after.length >= before.length) after else before
                }
                if (text.isEmpty()) continue
                words.add(QrcWord(text, tags[i].startMs))
            }
            val text = words.joinToString("") { it.text }.trim()
            if (text.isEmpty()) continue
            lines.add(
                QrcLine(
                    timeMs = startMs,
                    text = text,
                    wordTimes = words.map { it.timeMs },
                    words = words
                )
            )
        }
        return lines.sortedBy { it.timeMs }
    }

    private data class Tag(
        val startMs: Long,
        val durMs: Long,
        val segStart: Int,
        val segEnd: Int
    )
}
