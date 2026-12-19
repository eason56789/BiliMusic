package com.bilimusic.data.api

import android.util.Xml
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import kotlin.math.ceil
import kotlin.math.pow

/**
 * 多格式歌词归一化解析器。
 *
 * 支持：
 * - 网易云 YRC / QQ QRC：`[行起点,行时长](字起点,字时长,0)字...`
 * - 酷狗 KRC / 汽水逐字：`[行起点,行时长]<字相对起点,字时长,0>字...`
 * - TTML（AMLL 社区歌词库）：`<p begin=...><span begin=...>字</span></p>`
 * - 增强 LRC：`[mm:ss.xx]<mm:ss.xx>字...`
 * - 普通 LRC 与网易云 YRC 的逐行 JSON 变体
 *
 * 所有结果统一成 [LyricLine]，带真实词级 [LyricWord] 与逐字 [LyricLine.wordTimes]，
 * 供 Folia 歌词舞台与原生播放页逐字高亮消费。
 */
object LyricTextParser {
    private val TTML_ROOT = Regex("""<\s*tt(?:\s|>)""", RegexOption.IGNORE_CASE)
    private val WORD_HEAD = Regex("""^\s*\[\s*(\d{1,19})\s*,\s*(\d{1,19})\s*](.*)$""")
    private val ANGLE_LINE = Regex("""(?m)^\s*\[\d{1,19}\s*,\s*\d{1,19}\s*][^\n]*?<\d{1,19}\s*,\s*\d{1,19}\s*,?""")
    private val PAREN_LINE = Regex("""(?m)^\s*\[\d{1,19}\s*,\s*\d{1,19}\s*][^\n]*?\(\d{1,19}\s*,\s*\d{1,19}\s*,?""")
    private val JSON_YRC_LINE = Regex("""(?m)^\s*\{.*"t"\s*:""")
    private val ANGLE_TAG = Regex("""<(\d{1,19})\s*,\s*(\d{1,19})\s*(?:,\s*-?\d{1,19})?\s*>""")
    private val PAREN_TAG = Regex("""\((\d{1,19})\s*,\s*(\d{1,19})\s*(?:,\s*-?\d{1,19})?\)""")
    private val LRC_TAG = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val LEADING_LRC_TAGS = Regex("""^(?:\s*\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?])+""")
    private val ENHANCED_WORD_TAG = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")
    private val LAYOUT_WHITESPACE = Regex("""[\r\n]\s*""")
    private val TIME_ONLY = Regex("""^\s*(?:(\d{1,3}):)?(\d{1,2}):(\d{1,2})(?:[.,](\d+))?\s*$""")

    /** 抽样判断整首歌词是否具备逐字/逐词时间（个别行缺数据不算失败）。 */
    fun hasWordTiming(lines: List<LyricLine>): Boolean {
        if (lines.isEmpty()) return false
        val sample = lines.filter { it.text.trim().length > 1 }.take(12)
            .ifEmpty { lines.take(12) }
        if (sample.isEmpty()) return false
        val rich = sample.count { it.words.size > 1 || it.wordTimes.size > 1 }
        return rich >= ceil(sample.size * 0.5).toInt()
    }

    fun parseAuto(raw: String?): List<LyricLine> {
        val content = raw?.trim()?.removePrefix("\uFEFF").orEmpty()
        if (content.isBlank()) return emptyList()
        return runCatching {
            when {
                TTML_ROOT.containsMatchIn(content) -> parseTtml(content)
                ANGLE_LINE.containsMatchIn(content) -> parseWordLines(content, relativeWordTime = true, angleTags = true)
                PAREN_LINE.containsMatchIn(content) -> parseWordLines(content, relativeWordTime = false, angleTags = false)
                else -> {
                    // 网易云现在会把 JSON 行（作词/作曲元信息、或 YRC JSON 变体）和普通 LRC
                    // 行混在同一个 lyric 字段里；必须分别解析后合并，不能二选一丢掉正文。
                    val hasJson = JSON_YRC_LINE.containsMatchIn(content)
                    val hasLrc = LRC_TAG.containsMatchIn(content)
                    when {
                        hasJson && hasLrc -> mergeLines(parseYrcJsonLines(content), parseLrc(content))
                        hasJson -> parseYrcJsonLines(content)
                        else -> parseLrc(content)
                    }
                }
            }
        }.getOrElse { emptyList() }
    }

    /** 合并 JSON / LRC 两路解析结果；同一时间点优先保留带词级时间或文本更完整的一行。 */
    private fun mergeLines(a: List<LyricLine>, b: List<LyricLine>): List<LyricLine> {
        val byTime = LinkedHashMap<Long, LyricLine>()
        for (line in (a + b).sortedBy { it.timeMs }) {
            val old = byTime[line.timeMs]
            if (old == null) {
                byTime[line.timeMs] = line
            } else {
                val oldRich = old.words.size > 1 || old.wordTimes.size > 1
                val newRich = line.words.size > 1 || line.wordTimes.size > 1
                if ((newRich && !oldRich) || (newRich == oldRich && line.text.length > old.text.length)) {
                    byTime[line.timeMs] = line
                }
            }
        }
        return byTime.values.sortedBy { it.timeMs }
    }

    // ============================== YRC / QRC / KRC / 汽水 ==============================

    private fun parseWordLines(content: String, relativeWordTime: Boolean, angleTags: Boolean): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        val tagRegex = if (angleTags) ANGLE_TAG else PAREN_TAG

        for (raw in content.split(Regex("\r?\n"))) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val head = WORD_HEAD.matchEntire(line) ?: continue
            val lineStart = head.groupValues[1].toLongOrNull() ?: continue
            val lineDur = head.groupValues[2].toLongOrNull() ?: 0L
            val body = head.groupValues[3]
            val tags = tagRegex.findAll(body).toList()

            if (tags.isEmpty()) {
                val text = body.trim()
                if (text.isNotEmpty()) out.add(LyricLine(timeMs = lineStart, text = text))
                continue
            }

            val words = if (angleTags) {
                parseAngleWords(body, tags, lineStart)
            } else {
                parseParenWords(body, tags)
            }
            if (words.isEmpty()) continue

            val text = words.joinToString("") { it.text }.trim()
            if (text.isEmpty()) continue
            // 去掉首尾空白后同步裁剪 words，保证 wordTimes 与 text 的字符一一对齐
            val trimmedWords = trimWordsToText(words, text)
            val wordTimes = buildCharTimes(trimmedWords)
            out.add(
                LyricLine(
                    timeMs = lineStart,
                    text = text,
                    wordTimes = wordTimes,
                    words = trimmedWords
                )
            )
        }
        return out.sortedBy { it.timeMs }
    }

    /**
     * `<offset,dur,0>字`：KRC / 汽水的字起点相对行首，需加 lineStart。
     * 文本取每个标签之后、下一个标签之前的内容。
     */
    private fun parseAngleWords(body: String, tags: List<MatchResult>, lineStart: Long): List<LyricWord> {
        val words = mutableListOf<LyricWord>()
        for (i in tags.indices) {
            val m = tags[i]
            val offset = m.groupValues[1].toLongOrNull() ?: continue
            val dur = m.groupValues[2].toLongOrNull() ?: 0L
            val textStart = m.range.last + 1
            val textEnd = tags.getOrNull(i + 1)?.range?.first ?: body.length
            if (textStart > textEnd || textStart >= body.length) continue
            val text = body.substring(textStart, textEnd)
            if (text.isEmpty()) continue
            val start = lineStart + offset
            words.add(LyricWord(text = text, timeMs = start, endMs = if (dur > 0) start + dur else 0L))
        }
        return words
    }

    /**
     * `(字起点,dur,0)字` 或 `字(字起点,dur,0)`：QQ QRC 两种布局都见过，
     * 网易 YRC 为标在字前；按首段/末段是否为空判断标在字后还是字前。
     */
    private fun parseParenWords(body: String, tags: List<MatchResult>): List<LyricWord> {
        val segs = mutableListOf<String>()
        var cursor = 0
        for (m in tags) {
            segs.add(body.substring(cursor, m.range.first))
            cursor = m.range.last + 1
        }
        segs.add(body.substring(cursor))

        val tagAfterWord = segs.first().trim().isNotEmpty() && segs.last().trim().isEmpty()
        val tagBeforeWord = segs.first().trim().isEmpty() && segs.last().trim().isNotEmpty()
        val words = mutableListOf<LyricWord>()
        for (i in tags.indices) {
            val before = segs.getOrElse(i) { "" }
            val after = segs.getOrElse(i + 1) { "" }
            val text = when {
                tagAfterWord -> before
                tagBeforeWord || (after.trim().isNotEmpty() && before.trim().isEmpty()) -> after
                before.trim().isNotEmpty() && after.trim().isEmpty() -> before
                else -> if (after.length >= before.length) after else before
            }
            if (text.isEmpty()) continue
            val start = tags[i].groupValues[1].toLongOrNull() ?: continue
            val dur = tags[i].groupValues[2].toLongOrNull() ?: 0L
            words.add(LyricWord(text = text, timeMs = start, endMs = if (dur > 0) start + dur else 0L))
        }
        return words
    }

    /** 网易云 YRC 的逐行 JSON 变体：{"t":0,"c":[{"tx":"..."}]}（无逐字时间，仅整行）。 */
    private fun parseYrcJsonLines(content: String): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        for (raw in content.split(Regex("\r?\n"))) {
            val line = raw.trim()
            if (!line.startsWith("{")) continue
            runCatching {
                val obj = JSONObject(line)
                if (!obj.has("t")) return@runCatching
                val start = obj.optLong("t")
                val cells = obj.optJSONArray("c") ?: return@runCatching
                val text = buildString {
                    for (i in 0 until cells.length()) {
                        val tx = cells.optJSONObject(i)?.optString("tx").orEmpty()
                        append(tx)
                    }
                }.trim()
                if (text.isNotEmpty()) out.add(LyricLine(timeMs = start, text = text))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    // ============================== Enhanced LRC / LRC ==============================

    private fun parseLrc(content: String): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        for (raw in content.split(Regex("\r?\n"))) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            // 只消费行首连续的 [mm:ss.xx] 标签；行内残留的方括号（如 [副歌]）属于歌词文本
            val leadMatch = LEADING_LRC_TAGS.find(line) ?: continue
            val times = LRC_TAG.findAll(leadMatch.value).toList()
            if (times.isEmpty()) continue
            val body = line.substring(leadMatch.range.last + 1).trim()
            if (body.isEmpty()) continue
            val markers = ENHANCED_WORD_TAG.findAll(body).toList()
            val rawWords = if (markers.isEmpty()) emptyList() else {
                val list = mutableListOf<LyricWord>()
                for (i in markers.indices) {
                    val m = markers[i]
                    val start = lrcTimeMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                    val textStart = m.range.last + 1
                    val textEnd = markers.getOrNull(i + 1)?.range?.first ?: body.length
                    val text = body.substring(textStart, textEnd)
                    if (text.isNotEmpty()) list.add(LyricWord(text = text, timeMs = start, endMs = 0L))
                }
                list
            }
            val text = if (rawWords.isNotEmpty()) rawWords.joinToString("") { it.text }.trim() else body
            if (text.isEmpty()) continue
            val words = if (rawWords.isEmpty()) emptyList() else trimWordsToText(rawWords, text)
            val wordTimes = buildCharTimes(words)
            for (t in times) {
                val start = lrcTimeMs(t.groupValues[1], t.groupValues[2], t.groupValues[3])
                out.add(
                    LyricLine(
                        timeMs = start,
                        text = text,
                        wordTimes = wordTimes,
                        words = if (words.isEmpty()) emptyList() else words.map { it.copy() }
                    )
                )
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun lrcTimeMs(min: String, sec: String, frac: String): Long {
        val m = min.toLongOrNull() ?: 0L
        val s = sec.toLongOrNull() ?: 0L
        val f = when (frac.length) {
            0 -> 0L
            1 -> (frac.toLongOrNull() ?: 0L) * 100L
            2 -> (frac.toLongOrNull() ?: 0L) * 10L
            else -> frac.take(3).padEnd(3, '0').toLongOrNull() ?: 0L
        }
        return m * 60_000L + s * 1_000L + f
    }

    // ============================== TTML (AMLL) ==============================

    private fun parseTtml(content: String): List<LyricLine> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(content))
        val out = mutableListOf<LyricLine>()

        var inP = false
        var pStart = 0L
        val pWords = mutableListOf<LyricWord>()
        val pText = StringBuilder()

        var inSpan = false
        var spanStart = 0L
        var spanEnd = 0L
        var spanSkip = false
        val spanText = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val local = localName(parser.name)
                    if (local == "p") {
                        inP = true
                        pStart = parseTtmlTime(attr(parser, "begin")) ?: 0L
                        pWords.clear()
                        pText.clear()
                    } else if (local == "span" && inP) {
                        inSpan = true
                        spanStart = parseTtmlTime(attr(parser, "begin")) ?: pStart
                        spanEnd = parseTtmlTime(attr(parser, "end")) ?: 0L
                        val role = attr(parser, "role").orEmpty().lowercase()
                        spanSkip = role.contains("translation") || role.contains("roman") || role.contains("phonetic")
                        spanText.clear()
                    }
                }
                XmlPullParser.TEXT -> {
                    val text = parser.text.orEmpty()
                    if (inSpan) {
                        if (!spanSkip) spanText.append(text)
                    } else if (inP) {
                        // TTML 的英文单词间空格通常位于 span 之外（<span>We</span> <span>were</span>），
                        // 必须保留为文本与带时间的占位词，否则渲染时会连成 "Wewere"。
                        val clean = text.replace(LAYOUT_WHITESPACE, "")
                        if (clean.isNotEmpty()) {
                            pText.append(clean)
                            val prev = pWords.lastOrNull()
                            val time = prev?.let { if (it.endMs > 0L) it.endMs else it.timeMs } ?: pStart
                            pWords.add(LyricWord(text = clean, timeMs = time, endMs = 0L))
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val local = localName(parser.name)
                    if (local == "span" && inSpan) {
                        if (!spanSkip) {
                            val clean = spanText.toString().replace(LAYOUT_WHITESPACE, "")
                            if (clean.isNotBlank()) {
                                pWords.add(
                                    LyricWord(
                                        text = clean,
                                        timeMs = spanStart,
                                        endMs = if (spanEnd > spanStart) spanEnd else 0L
                                    )
                                )
                            }
                        }
                        inSpan = false
                    } else if (local == "p" && inP) {
                        val wordsText = pWords.joinToString("") { it.text }
                        val plain = pText.toString().replace(LAYOUT_WHITESPACE, "").trim()
                        val text = wordsText.trim().ifEmpty { plain }
                        if (text.isNotEmpty()) {
                            val trimmedWords = trimWordsToText(pWords, text)
                            val wordTimes = mutableListOf<Long>()
                            for (w in trimmedWords) repeat(w.text.length) { wordTimes.add(w.timeMs) }
                            val start = pStart.takeIf { it > 0L || trimmedWords.isEmpty() }
                                ?: trimmedWords.first().timeMs
                            out.add(
                                LyricLine(
                                    timeMs = start,
                                    text = text,
                                    wordTimes = wordTimes,
                                    words = trimmedWords
                                )
                            )
                        }
                        inP = false
                        pWords.clear()
                        pText.clear()
                    }
                }
            }
            event = parser.next()
        }
        return out.sortedBy { it.timeMs }
    }

    /** 逐词时间展开为与行文本逐字符对齐的时间数组（按 UTF-16 长度，与 Compose 字符索引一致）。 */
    private fun buildCharTimes(words: List<LyricWord>): List<Long> {
        val out = ArrayList<Long>()
        for (w in words) {
            repeat(w.text.length) { out.add(w.timeMs) }
        }
        return out
    }

    /** 去掉 span 拼接首尾空白，同时尽量保持 words 与最终 text 的字符对齐。 */
    private fun trimWordsToText(words: List<LyricWord>, text: String): List<LyricWord> {
        if (words.isEmpty()) return emptyList()
        val joined = words.joinToString("") { it.text }
        val lead = joined.indexOfFirst { !it.isWhitespace() }
        val trail = joined.indexOfLast { !it.isWhitespace() }
        if (lead < 0 || trail < lead) return emptyList()
        if (lead == 0 && trail == joined.length - 1) return words
        val startIndex = lead
        val endIndex = trail + 1
        val out = mutableListOf<LyricWord>()
        var cursor = 0
        for (w in words) {
            val wStart = cursor
            val wEnd = cursor + w.text.length
            cursor = wEnd
            val from = maxOf(wStart, startIndex)
            val to = minOf(wEnd, endIndex)
            if (to > from) {
                val slice = joined.substring(from, to)
                out.add(w.copy(text = slice))
            }
        }
        return out
    }

    private fun localName(name: String?): String = name.orEmpty().substringAfter(':')

    private fun attr(parser: XmlPullParser, name: String): String? {
        for (i in 0 until parser.attributeCount) {
            if (localName(parser.getAttributeName(i)) == name) return parser.getAttributeValue(i)
        }
        return null
    }

    private fun parseTtmlTime(raw: String?): Long? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        TIME_ONLY.matchEntire(s)?.let { m ->
            val h = m.groupValues[1].toLongOrNull() ?: 0L
            val min = m.groupValues[2].toLongOrNull() ?: 0L
            val sec = m.groupValues[3].toLongOrNull() ?: 0L
            val fracRaw = m.groupValues[4]
            val fracMs = if (fracRaw.isEmpty()) 0.0 else {
                fracRaw.toDoubleOrNull()?.div(10.0.pow(fracRaw.length))?.times(1000.0) ?: 0.0
            }
            return ((h * 3600 + min * 60 + sec) * 1000.0 + fracMs).toLong()
        }
        if (s.endsWith("ms", ignoreCase = true)) {
            return s.dropLast(2).trim().toDoubleOrNull()?.toLong()
        }
        if (s.endsWith("s", ignoreCase = true)) {
            return s.dropLast(1).trim().toDoubleOrNull()?.times(1000.0)?.toLong()
        }
        return s.toDoubleOrNull()?.toLong()
    }
}