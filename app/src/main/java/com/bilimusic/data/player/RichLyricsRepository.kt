package com.bilimusic.data.player

import android.util.Log
import com.bilimusic.data.api.AmllLyricsClient
import com.bilimusic.data.api.LyricLine
import com.bilimusic.data.api.LyricTextParser
import com.bilimusic.data.api.SourceRegistry
import com.bilimusic.data.api.netease.NeteaseApiClient
import com.bilimusic.data.api.netease.NeteaseSongParser
import com.bilimusic.data.api.qq.QqApi
import com.bilimusic.data.model.Music
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max

data class RichLyricsResult(
    val lines: List<LyricLine>,
    val translated: List<LyricLine> = emptyList(),
    val provider: String
) {
    val hasWordTiming: Boolean get() = LyricTextParser.hasWordTiming(lines)
}

/**
 * 多平台歌词获取 / 逐字补齐仓库。
 *
 * 对齐桌面端 `bilimusic-desktop/src/main/api/lyrics.ts` 的策略并扩展 AMLL：
 * 1. 先取歌曲所属音源的原生歌词（QQ QRC / 酷狗 KRC / 汽水逐字 / 网易云 YRC）；
 * 2. 没有逐字数据时，依次尝试：
 *    - 精确 QQ mid 的原生 QRC（若主来源不是 QQ）；
 *    - 按歌名+歌手跨源搜索 QQ QRC；
 *    - 跨源搜索网易云 YRC；
 *    - AMLL 社区 TTML 逐字库。
 * 每个候选都做行数、首行时间与时长 sanity 校验，防止拿到现场/翻唱版错位时间轴。
 */
@Singleton
class RichLyricsRepository @Inject constructor(
    private val registry: SourceRegistry,
    private val amllClient: AmllLyricsClient
) {
    private companion object {
        const val TAG = "RichLyrics"
        const val MAX_DURATION_DIFF_MS = 15_000L
        const val MAX_FIRST_LINE_DIFF_MS = 20_000L
    }

    /** 拉取歌曲所属音源的原生歌词；无逐字时自动跨源补齐（仍无则返回原生行级歌词）。 */
    suspend fun loadFromSource(song: Music): RichLyricsResult? {
        val raw = runCatching { registry.fetchLyric(song) }.getOrNull()
        val lines = LyricTextParser.parseAuto(raw)
        val base = if (lines.isNotEmpty()) {
            RichLyricsResult(lines = lines, provider = song.source.lowercase(Locale.ROOT))
        } else null
        if (base != null && base.hasWordTiming) {
            Log.d(TAG, "source=${song.source} direct word-timed lines=${base.lines.size}")
            return base
        }
        val enriched = enrich(song, base?.lines.orEmpty())
        if (enriched != null) {
            Log.d(TAG, "source=${song.source} enriched by ${enriched.provider} lines=${enriched.lines.size}")
            return enriched
        }
        Log.d(TAG, "source=${song.source} fallback line-level=${base?.lines?.size ?: 0}")
        return base
    }

    /**
     * 为只有行级时间的歌词补齐逐字版本。
     * @param baseLines 已有歌词（用于校验候选版本；可为空）
     */
    suspend fun enrich(song: Music, baseLines: List<LyricLine> = emptyList()): RichLyricsResult? {
        // 0) 精确 QQ mid：主来源不是 QQ 时尝试原生 QRC（QQ 主来源的 QRC 已在 loadFromSource 尝试过）
        if (!song.source.equals("QQMUSIC", ignoreCase = true) && !song.qqMid.isNullOrBlank()) {
            val qq = fetchQqRich(song.qqMid, song.qqId)
            if (qq != null && isCompatible(song, baseLines, qq.lines)) {
                Log.d(TAG, "enrich hit: exact qq mid=${song.qqMid}")
                return qq
            }
        }

        // 1) AMLL 社区 TTML：命中快、逐字质量高，支持按网易云/QQ 歌曲 ID 精确锁定版本
        val amll = searchAmll(song, baseLines)
        if (amll != null) return amll

        // 2) 跨源搜索 QQ 音乐拿原生 QRC（QQ 逐字覆盖最全，但匿名搜索偶发被风控）
        val qqCross = searchQqRich(song)
        if (qqCross != null && isCompatible(song, baseLines, qqCross.lines)) {
            Log.d(TAG, "enrich hit: qq cross-search")
            return qqCross
        }

        // 3) 跨源搜索网易云拿 YRC（含翻译）
        val netease = searchNeteaseYrc(song, baseLines)
        if (netease != null) return netease

        Log.d(TAG, "enrich miss for ${song.title} - ${song.artist}")
        return null
    }

    // ============================== QQ QRC ==============================

    private suspend fun fetchQqRich(songMid: String?, songId: Long?): RichLyricsResult? {
        val mid = songMid?.takeIf { it.isNotBlank() } ?: return null
        return try {
            val body = QqApi.fetchRichLyricBody(mid, songId) ?: return null
            val lines = LyricTextParser.parseAuto(body)
            if (lines.isNotEmpty() && LyricTextParser.hasWordTiming(lines)) {
                RichLyricsResult(lines = lines, provider = "qq")
            } else null
        } catch (e: Exception) {
            Log.w(TAG, "qq native qrc failed: ${e.message}")
            null
        }
    }

    private suspend fun searchQqRich(song: Music): RichLyricsResult? {
        if (song.source.equals("QQMUSIC", ignoreCase = true)) return null
        val queries = buildQueries(song)
        for (query in queries) {
            val cands = try {
                QqApi.searchSongs(query, page = 1, pageSize = 10)
            } catch (e: Exception) {
                Log.w(TAG, "qq search failed: ${e.message}")
                emptyList()
            }
            if (cands.isEmpty()) {
                Log.d(TAG, "qq search empty for query=$query")
                continue
            }
            val wantTitle = norm(song.title)
            val cleanedTitle = norm(cleanTitle(song.title))
            val firstArtist = norm(firstArtist(song.artist))
            var best: Pair<Music, Int>? = null
            for (c in cands) {
                if (c.qqMid.isNullOrBlank()) continue
                val ct = norm(c.title)
                val titleExact = ct == wantTitle || (cleanedTitle.isNotEmpty() && ct == cleanedTitle)
                val titleContained = ct.contains(wantTitle) || wantTitle.contains(ct) ||
                    (cleanedTitle.isNotEmpty() && (ct.contains(cleanedTitle) || cleanedTitle.contains(ct)))
                var score = when {
                    titleExact -> 60
                    titleContained -> 34
                    else -> continue
                }
                val ca = norm(c.artist)
                if (firstArtist.isNotEmpty() && ca.contains(firstArtist)) score += 26
                else if (ca.isNotEmpty() && firstArtist.isNotEmpty() && firstArtist.contains(ca)) score += 16
                if (isAltVersion(c.title) && !isAltVersion(song.title)) score -= 25
                if (song.duration > 0 && c.duration > 0) {
                    val diff = abs(song.duration - c.duration)
                    if (diff > MAX_DURATION_DIFF_MS) continue
                    score += when {
                        diff <= 3000 -> 22
                        diff <= 8000 -> 12
                        else -> -6
                    }
                }
                if (best == null || score > best!!.second) best = c to score
            }
            val chosen = best ?: continue
            if (chosen.second < 60) continue
            val rich = fetchQqRich(chosen.first.qqMid, chosen.first.qqId)
            if (rich != null) {
                Log.d(TAG, "qq cross-search hit: ${chosen.first.title} - ${chosen.first.artist}")
                return rich
            }
        }
        return null
    }

    // ============================== 网易云 YRC ==============================

    private suspend fun searchNeteaseYrc(song: Music, baseLines: List<LyricLine>): RichLyricsResult? {
        val queries = buildQueries(song)
        for (query in queries) {
            val songs = try {
                withContext(Dispatchers.IO) {
                    val json = NeteaseApiClient.searchSongs(query, limit = 8, offset = 0)
                    NeteaseSongParser.parseSearchResult(json)
                }
            } catch (e: Exception) {
                Log.w(TAG, "netease search failed: ${e.message}")
                emptyList()
            }
            if (songs.isEmpty()) continue
            val wantTitle = norm(song.title)
            val cleanedTitle = norm(cleanTitle(song.title))
            val firstArtist = norm(firstArtist(song.artist))
            val ranked = songs.mapNotNull { s ->
                val ct = norm(s.name)
                val titleExact = ct == wantTitle || (cleanedTitle.isNotEmpty() && ct == cleanedTitle)
                val titleContained = ct.contains(wantTitle) || wantTitle.contains(ct) ||
                    (cleanedTitle.isNotEmpty() && (ct.contains(cleanedTitle) || cleanedTitle.contains(ct)))
                if (!titleExact && !titleContained) return@mapNotNull null
                var score = if (titleExact) 60 else 30
                val ca = norm(s.artistName)
                if (firstArtist.isNotEmpty() && ca.contains(firstArtist)) score += 20
                else if (ca.isNotEmpty() && firstArtist.isNotEmpty() && firstArtist.contains(ca)) score += 12
                if (isAltVersion(s.name) && !isAltVersion(song.title)) score -= 20
                val diff = if (song.duration > 0 && s.duration > 0) abs(song.duration - s.duration) else Long.MAX_VALUE
                if (song.duration > 0 && s.duration > 0) {
                    if (diff > MAX_DURATION_DIFF_MS) return@mapNotNull null
                    score += when {
                        diff <= 3000 -> 18
                        diff <= 8000 -> 10
                        else -> -4
                    }
                }
                Triple(s, score, diff)
            }.sortedWith(compareByDescending<Triple<com.bilimusic.data.api.netease.NeteaseSong, Int, Long>> { it.second }
                .thenBy { it.third })
            for ((candidate, score, _) in ranked.take(4)) {
                if (score < 40) continue
                // 当前主来源就是网易云同一首歌时，精确 ID 已由上层拉取过，这里无需重复请求
                if (song.neteaseId > 0L && song.neteaseId == candidate.id) continue
                val rich = fetchNeteaseById(candidate.id) ?: continue
                if (!rich.hasWordTiming) continue
                if (isCompatible(song, baseLines, rich.lines)) {
                    Log.d(TAG, "netease cross-search hit: ${candidate.name} - ${candidate.artistName}")
                    return rich
                }
            }
        }
        return null
    }

    private suspend fun fetchNeteaseById(songId: Long): RichLyricsResult? {
        return try {
            val json = withContext(Dispatchers.IO) { NeteaseApiClient.getLyricNew(songId) }
            val root = JSONObject(json)
            val yrcRaw = root.optJSONObject("yrc")?.optString("lyric").orEmpty()
            val klyricRaw = root.optJSONObject("klyric")?.optString("lyric").orEmpty()
            val lrcRaw = root.optJSONObject("lrc")?.optString("lyric").orEmpty()
            val tlyricRaw = root.optJSONObject("tlyric")?.optString("lyric").orEmpty()

            val lrcLines = LyricTextParser.parseAuto(lrcRaw)
            val yrcLines = LyricTextParser.parseAuto(yrcRaw)
            val klyricLines = LyricTextParser.parseAuto(klyricRaw)
            val karaoke = when {
                LyricTextParser.hasWordTiming(yrcLines) &&
                    (lrcLines.isEmpty() || yrcLines.size >= lrcLines.size * 0.6) -> yrcLines
                LyricTextParser.hasWordTiming(klyricLines) &&
                    (lrcLines.isEmpty() || klyricLines.size >= lrcLines.size * 0.6) -> klyricLines
                else -> emptyList()
            }
            val lines = if (karaoke.isNotEmpty()) karaoke else if (lrcLines.isNotEmpty()) lrcLines else yrcLines
            if (lines.isEmpty()) return null
            val translated = LyricTextParser.parseAuto(tlyricRaw)
            RichLyricsResult(lines = lines, translated = translated, provider = "netease")
        } catch (e: Exception) {
            Log.w(TAG, "netease lyric fetch failed id=$songId: ${e.message}")
            null
        }
    }

    // ============================== AMLL TTML ==============================

    private suspend fun searchAmll(song: Music, baseLines: List<LyricLine>): RichLyricsResult? {
        val titles = titleVariants(song.title)
        val wantTitles = titles.map { norm(it) }.filter { it.isNotEmpty() }.toSet()
        val firstArtist = norm(firstArtist(song.artist))
        val songNcmId = song.neteaseId.takeIf { it > 0L }?.toString()
        val songQqIds = buildSet {
            song.qqId?.takeIf { it > 0L }?.toString()?.let { add(it) }
            song.qqMid?.takeIf { it.isNotBlank() }?.let { add(it) }
        }

        for (query in titles) {
            val candidates = try {
                amllClient.search(query)
            } catch (e: Exception) {
                Log.w(TAG, "amll search failed: ${e.message}")
                emptyList()
            }
            if (candidates.isEmpty()) {
                Log.d(TAG, "amll search empty for query=$query")
                continue
            }
            val ranked = candidates.mapNotNull { c ->
                val ct = norm(c.title)
                val titleExact = wantTitles.any { it == ct }
                val titleContained = wantTitles.any { want ->
                    want.isNotEmpty() && ct.isNotEmpty() && (ct.contains(want) || want.contains(ct))
                }
                val idMatch = (songNcmId != null && c.ncmIds.any { it == songNcmId }) ||
                    c.qqIds.any { it in songQqIds }
                // ID 命中时允许标题略有不一致（如官方译名/版本后缀差异）
                if (!titleExact && !titleContained && !idMatch) return@mapNotNull null
                var score = when {
                    titleExact -> 60
                    titleContained -> 32
                    else -> 20
                }
                if (idMatch) score += 100
                val artistMatch = firstArtist.isNotEmpty() && c.artists.any { a ->
                    val na = norm(a)
                    na.isNotEmpty() && (na.contains(firstArtist) || firstArtist.contains(na))
                } || c.artists.any { a ->
                    val na = norm(a)
                    // B 站视频标题常把歌手写在标题里（如「周杰伦《晴天》」），上传者并不是歌手
                    na.length >= 2 && norm(song.title).contains(na)
                }
                if (artistMatch) score += 24
                if (isAltVersion(c.title) && !isAltVersion(song.title)) score -= 30
                score += c.score.coerceIn(0, 10)
                c to score
            }.sortedByDescending { it.second }.take(5)

            for ((cand, score) in ranked) {
                if (score < 45) continue
                val raw = amllClient.fetchRaw(cand.file) ?: continue
                val lines = LyricTextParser.parseAuto(raw)
                if (lines.isEmpty() || !LyricTextParser.hasWordTiming(lines)) continue
                if (!isCompatible(song, baseLines, lines)) {
                    Log.d(TAG, "amll candidate rejected by sanity: ${cand.title} file=${cand.file}")
                    continue
                }
                Log.d(TAG, "amll hit: ${cand.title} - ${cand.artists.joinToString("/")} score=$score file=${cand.file}")
                return RichLyricsResult(lines = lines, provider = "amll")
            }
        }
        return null
    }

    // ============================== 校验与工具 ==============================

    private fun isCompatible(song: Music, baseLines: List<LyricLine>, candidate: List<LyricLine>): Boolean {
        if (candidate.isEmpty() || !LyricTextParser.hasWordTiming(candidate)) return false
        val baseContent = baseLines.filterNot { isCreditLine(it.text) }
        if (baseContent.isNotEmpty()) {
            // B 站字幕按短句切分，行数可能是歌词的 2~4 倍；行数校验应随主歌词粒度放宽
            val ratio = if (baseContent.size > 80) 0.25 else 0.5
            val minLines = max(4, (baseContent.size * ratio).toInt())
            if (candidate.size < minLines) {
                Log.d(TAG, "sanity: candidate lines ${candidate.size} < $minLines")
                return false
            }
            val firstDiff = abs(candidate.first().timeMs - baseContent.first().timeMs)
            if (firstDiff > MAX_FIRST_LINE_DIFF_MS) {
                Log.d(TAG, "sanity: first line diff ${firstDiff}ms > ${MAX_FIRST_LINE_DIFF_MS}ms")
                return false
            }
        }
        if (song.duration > 30_000L) {
            val last = candidate.maxOfOrNull { it.timeMs } ?: 0L
            if (last > song.duration + 30_000L) {
                Log.d(TAG, "sanity: last line ${last}ms beyond duration ${song.duration}ms")
                return false
            }
            if (last < song.duration * 35 / 100) {
                Log.d(TAG, "sanity: last line ${last}ms too early for duration ${song.duration}ms")
                return false
            }
        }
        return true
    }

    /** 作词/作曲等制作信息行不参与首行时间与行数校验。 */
    private fun isCreditLine(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return true
        return Regex("""^(作词|作詞|作曲|编曲|編曲|制作人|製作人|监制|監製|出品|发行|發行|词|詞|曲|演唱|原唱|翻唱|吉他|贝斯|鼓|录音|錄音|混音|母带|母帶|和声|和聲|企划|企劃|统筹|統籌|OP|SP|Producer|Lyricist|Composer|Arranger)\s*[:：]""",
            RegexOption.IGNORE_CASE).containsMatchIn(t)
    }

    private fun buildQueries(song: Music): List<String> {
        val titles = titleVariants(song.title).take(3)
        if (titles.all { it.isBlank() }) return emptyList()
        val artist = song.artist.trim()
        val out = mutableListOf<String>()
        val isBili = song.source.equals("BILIBILI", ignoreCase = true)
        val cleanedArtist = if (artist.isNotEmpty() && !isBili) cleanArtist(artist) else ""
        for (title in titles) {
            if (cleanedArtist.isNotEmpty()) out.add("$title $cleanedArtist".trim())
            out.add(title.trim())
        }
        return out.filter { it.isNotBlank() }.distinct()
    }

    private fun cleanTitle(raw: String): String {
        val stripped = raw
            .replace(Regex("""[（(\[【].*?[）)\]】]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return stripped.ifBlank { raw.trim() }
    }

    /** 从原始标题派生多个检索词，兼容 B 站视频标题的《》括歌名/「完整版」「4K」等装饰。 */
    private fun titleVariants(raw: String): List<String> {
        val out = mutableListOf<String>()
        fun add(s: String) {
            val t = s.replace(Regex("""\s+"""), " ").trim()
            if (t.isNotEmpty() && out.none { it.equals(t, ignoreCase = true) }) out.add(t)
        }
        val base = raw.trim()
        add(cleanTitle(base))
        val unbracketed = cleanTitle(base.replace('《', ' ').replace('》', ' ').replace('「', ' ').replace('」', ' '))
        add(unbracketed)
        Regex("""\s+[-–—|｜]\s+""").split(unbracketed).firstOrNull()?.let { add(it) }
        val denoised = unbracketed
            .replace(Regex("""(?i)\b(4k|1080p|720p|mv|live|official|video|audio|hd|remaster(?:ed)?)\b"""), " ")
            .replace(Regex("""完整版|官方版?|高清|动态歌词|歌词版?|中字|无损|纯享版?|正式版?|现场版?|超清"""), " ")
        add(denoised)
        add(cleanTitle(denoised.replace(Regex("""\s+"""), " ")))
        return out.ifEmpty { listOf(base) }
    }

    private fun cleanArtist(raw: String): String {
        val first = firstArtist(raw)
        return first.trim()
    }

    private fun firstArtist(raw: String): String {
        return raw.split(Regex("""[/、,&，;；]""")).firstOrNull()?.toString()?.trim().orEmpty()
    }

    private fun norm(s: String): String {
        return s.lowercase(Locale.ROOT)
            .replace(Regex("""[\s\-_·・,，.。()（）\[\]【】'"“”‘’!！?？/:：;；&]"""), "")
            .trim()
    }

    private fun isAltVersion(s: String): Boolean {
        if (Regex("""\b(live|remix|acoustic|instrumental|karaoke|cover|demo)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(s)) return true
        return Regex("""现场|演唱会|伴奏|翻唱|纯音乐|混音|新版|旧版|重制|女声|男声|片段|剪辑""").containsMatchIn(s)
    }
}