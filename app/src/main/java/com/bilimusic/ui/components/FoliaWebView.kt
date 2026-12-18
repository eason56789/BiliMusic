package com.bilimusic.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import android.graphics.Color
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import com.bilimusic.ui.components.neri.NeriChoiceChip
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import org.json.JSONArray
import org.json.JSONObject

/**
 * folia 可视化样式条目(与 WebView 侧 folia-webview/src/host/registry.ts 的元数据一一对应)。
 *
 * @param ready true=本包内可真实渲染
 * @param unavailable 依赖桌面自研舞台、手机端确实起不来(pv 逐字PV / tempera 凝彩),
 *        弹层里明确标注「不可用」并禁止选中,不再静默回退经典。
 */
data class FoliaStyle(
    val id: String,
    val label: String,
    val ready: Boolean,
    val unavailable: Boolean = false,
    val note: String? = null
)

/**
 * 17 项样式,顺序与桌面 SettingsPage.STYLE_TILES 一致。
 *
 * 2026-12-15:pixi.js 8.x / three 0.185 已打进 WebView 包,
 * lumiere / hanabi / sonnet / machi 四款由「降级」转为真实渲染。
 */
val FOLIA_STYLES: List<FoliaStyle> = listOf(
    FoliaStyle(
        "pv", "逐字PV", ready = false, unavailable = true,
        note = "桌面自研 FluentUI 舞台(pvLayout/pvGlyph/pvMotion),手机端未移植"
    ),
    FoliaStyle("partita", "云阶", ready = true),
    FoliaStyle("claddagh", "回环", ready = true),
    FoliaStyle("still", "时计", ready = true),
    FoliaStyle(
        "tempera", "凝彩", ready = false, unavailable = true,
        note = "桌面自研 FluentUI 舞台(temperaPrims/temperaShots),手机端未移植"
    ),
    FoliaStyle("jizura", "印刷分镜", ready = true, note = "Canvas2D 引擎,支持情绪 / 风格"),
    FoliaStyle("classic", "经典", ready = true),
    FoliaStyle("cadenza", "商籁", ready = true),
    FoliaStyle("fume", "雾里", ready = true),
    FoliaStyle("cappella", "群唱", ready = true),
    FoliaStyle("monet", "莫奈", ready = true),
    FoliaStyle("pendolo", "钟摆", ready = true),
    FoliaStyle("lumiere", "绘光", ready = true, note = "pixi.js WebGL"),
    FoliaStyle("hanabi", "花火", ready = true, note = "pixi.js WebGL"),
    FoliaStyle("nebbia", "雾笺", ready = true),
    FoliaStyle("sonnet", "诗节", ready = true, note = "pixi.js WebGL"),
    FoliaStyle("machi", "町景", ready = true, note = "three.js WebGL")
)

fun foliaStyleById(id: String): FoliaStyle =
    FOLIA_STYLES.firstOrNull { it.id == id } ?: FOLIA_STYLES.first { it.id == "classic" }

/** jizura 情绪(与桌面 SettingsPage.JIZURA_MOODS 同值同序,auto = 引擎按种子自选) */
val FOLIA_JIZURA_MOODS: List<Pair<String, String>> = listOf(
    "auto" to "自动",
    "glitch" to "故障",
    "calm" to "静谧",
    "pop" to "流行",
    "graphic" to "图形",
    "editorial" to "编辑",
    "emotional" to "情绪",
    "chaos" to "全混"
)

/** jizura 风格(与桌面 JIZURA_STYLES 同值同序) */
val FOLIA_JIZURA_STYLES: List<Pair<String, String>> = listOf(
    "auto" to "自动",
    "noir" to "Noir",
    "crimson" to "绯红",
    "caution" to "警示黄",
    "magenta" to "洋红",
    "paper" to "纸感",
    "hud" to "HUD",
    "mint" to "薄荷",
    "specimen" to "标本",
    "transit" to "交通",
    "blueprint" to "蓝图",
    "rouge" to "胭脂",
    "mono" to "单色"
)

/**
 * 歌词行 → WebView 契约 JSON。
 *
 * 2026-12-15 补全粒度:
 *  - words:优先用解析出的真实分段(line.words,带起止时间);没有就由 wordTimes 合成
 *    逐字分段(起 = 该字时间戳,止 = 下一字时间戳 / 行末),让 folia 能吃逐字高亮;
 *  - trans:按时间最接近的译文行合并进本行,双语字幕由样式自己排;
 *  - endMs:行末 = 下一行起点,末行给「起点 + 兜底时长」。
 */
private fun lyricsToJson(
    lines: List<com.bilimusic.data.api.LyricLine>,
    translated: List<com.bilimusic.data.api.LyricLine>,
    fallbackDurMs: Long = 6000L
): JSONArray {
    val arr = JSONArray()
    for (i in lines.indices) {
        val line = lines[i]
        val nextStart = lines.getOrNull(i + 1)?.timeMs
        val lineEnd = if (nextStart != null && nextStart > line.timeMs) nextStart else line.timeMs + fallbackDurMs
        val obj = JSONObject()
        obj.put("timeMs", line.timeMs)
        obj.put("endMs", lineEnd)
        obj.put("text", line.text)

        // 逐字时间戳(兜底通道)
        val wordTimes = JSONArray()
        for (w in line.wordTimes) wordTimes.put(w)
        obj.put("wordTimes", wordTimes)

        // 独立 words 分段(优先真实分段,否则按字符合成)
        val words = buildWords(line, lineEnd)
        if (words.length() > 0) obj.put("words", words)

        // 译文(时间最接近的译文行,允许 ±1.5s 容差)
        val trans = nearestTranslation(line.timeMs, translated)
        if (!trans.isNullOrBlank()) obj.put("trans", trans)

        arr.put(obj)
    }
    return arr
}

private fun buildWords(line: com.bilimusic.data.api.LyricLine, lineEndMs: Long): JSONArray {
    val arr = JSONArray()
    if (line.words.isNotEmpty()) {
        for (w in line.words) {
            if (w.text.isEmpty()) continue
            arr.put(
                JSONObject()
                    .put("text", w.text)
                    .put("timeMs", w.timeMs)
                    .put("endMs", if (w.endMs > w.timeMs) w.endMs else lineEndMs)
            )
        }
        return arr
    }
    val times = line.wordTimes
    if (times.isEmpty()) return arr
    // 按字符切(text 与 wordTimes 一一对应;长度不一致时只取较短的一侧,避免错位)
    val chars = line.text.codePoints().toArray().map { String(Character.toChars(it)) }
    val n = minOf(chars.size, times.size)
    for (i in 0 until n) {
        val start = times[i]
        val end = if (i + 1 < n) times[i + 1] else maxOf(lineEndMs, start + 120L)
        arr.put(
            JSONObject()
                .put("text", chars[i])
                .put("timeMs", start)
                .put("endMs", if (end > start) end else start + 120L)
        )
    }
    return arr
}

private fun nearestTranslation(
    timeMs: Long,
    translated: List<com.bilimusic.data.api.LyricLine>
): String? {
    if (translated.isEmpty()) return null
    var best: com.bilimusic.data.api.LyricLine? = null
    var bestDelta = Long.MAX_VALUE
    for (t in translated) {
        val d = kotlin.math.abs(t.timeMs - timeMs)
        if (d < bestDelta) {
            bestDelta = d
            best = t
        }
    }
    val hit = best ?: return null
    // 译文行与原文行时间戳常有几十毫秒到几百毫秒差,容差 1.5s
    if (bestDelta > 1500L) return null
    return hit.text.takeIf { it.isNotBlank() }
}

/**
 * folia 可视化 WebView 载体。
 *
 * - 以 file:///android_asset/folia/index.html 加载本地构建产物;
 * - JS 桥:window.Folia.setStyle / setLyrics / setMeta / setPosition / setJizura / setTuning;
 * - 进度按 ~200ms 节流推 positionMs(WebView 侧再按 rAF 插值到 60fps),歌词行只在歌词 /
 *   时长 / 播放态变化时整包下发;
 * - 最新状态缓存在 ref,onPageFinished 统一 flush,避免首帧早于 WebView 就绪丢包。
 *
 * 与原生歌词的**同源性**(2026-12-15):
 *  - 进度:与 PlayerLyrics 的 LyricsView 吃同一条 positionFlow;
 *  - 偏移:与 AppleMusicLyricView / LyricsView 同一公式 `position + lyricOffsetMs`,
 *    在推送前统一加上(不在 JS 侧二次偏移),所以切样式不会错位;
 *  - 暂停态:同一 isPlaying,暂停时不再插值推进。
 *
 * @param lyrics 当前歌词行(行级时间 + 逐字 wordTimes / words)
 * @param translatedLyrics 译文行(与歌词同时间轴)
 * @param positionFlow 播放位置流(ms)
 * @param isPlaying 播放状态
 * @param durationMs 总时长(ms),未知传 0
 * @param lyricOffsetMs 歌词时间偏移(ms),与原生歌词视图同源
 * @param fontScale 字号缩放(与原生 lyricScaleCurrent 同源)
 * @param lineSpacing 行间距倍数(与原生 lyricLineSpacing 同源)
 * @param showTranslation 是否显示译文
 * @param jizuraMood jizura 情绪(auto/glitch/calm/...)
 * @param jizuraStyle jizura 风格(auto/noir/crimson/...)
 * @param styleId 当前样式 id
 * @param onStyleChange 样式切换回调(由弹层选中时触发)
 */
@Composable
fun FoliaWebView(
    lyrics: List<com.bilimusic.data.api.LyricLine>,
    translatedLyrics: List<com.bilimusic.data.api.LyricLine>,
    positionFlow: StateFlow<Long>,
    isPlaying: Boolean,
    durationMs: Long,
    title: String?,
    artist: String?,
    coverUrl: String?,
    styleId: String,
    lyricOffsetMs: Int,
    fontScale: Float,
    lineSpacing: Float,
    showTranslation: Boolean,
    jizuraMood: String,
    jizuraStyle: String,
    onStyleChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // 产物是否存在:缺失时展示降级提示,不挂 WebView(避免白屏)
    val assetsAvailable = remember {
        runCatching { context.assets.list("folia")?.contains("index.html") == true }.getOrDefault(false)
    }

    var webView by remember { mutableStateOf<WebView?>(null) }

    // 最新状态缓存:页面就绪后统一下发
    val styleRef = remember { mutableStateOf(styleId) }
    val metaRef = remember { mutableStateOf(JSONObject()) }
    val lyricsRef = remember { mutableStateOf(JSONObject()) }
    val jizuraRef = remember { mutableStateOf(JSONObject()) }
    val tuningRef = remember { mutableStateOf(JSONObject()) }
    val positionRef = remember { mutableStateOf(positionFlow.value + lyricOffsetMs) }

    LaunchedEffect(styleId) {
        styleRef.value = styleId
        // 页面就绪后样式切换即时下发；若尚未就绪，onPageFinished 的握手 flush 会用 styleRef 补发
        webView?.evaluateJavascript(
            "window.Folia && window.Folia.setStyle(${JSONObject.quote(styleId)})", null
        )
    }

    LaunchedEffect(title, artist, coverUrl) {
        val payload = JSONObject().apply {
            put("title", title)
            put("artist", artist)
            put("coverUrl", coverUrl)
        }
        metaRef.value = payload
        webView?.evaluateJavascript("window.Folia && window.Folia.setMeta($payload)", null)
    }

    LaunchedEffect(jizuraMood, jizuraStyle) {
        val payload = JSONObject().apply {
            put("mood", jizuraMood)
            put("style", jizuraStyle)
        }
        jizuraRef.value = payload
        webView?.evaluateJavascript("window.Folia && window.Folia.setJizura($payload)", null)
    }

    LaunchedEffect(fontScale, lineSpacing, showTranslation) {
        val payload = JSONObject().apply {
            put("fontScale", fontScale.toDouble())
            put("lineSpacing", lineSpacing.toDouble())
            put("showTranslation", showTranslation)
        }
        tuningRef.value = payload
        webView?.evaluateJavascript("window.Folia && window.Folia.setTuning($payload)", null)
    }

    // 歌词行整包:歌词 / 译文 / 时长变化时重建(不随播放态变化白跑一遍分词)
    LaunchedEffect(lyrics, translatedLyrics, durationMs) {
        val payload = JSONObject().apply {
            put("lines", lyricsToJson(lyrics, translatedLyrics))
            put("positionMs", positionFlow.value + lyricOffsetMs)
            put("playing", isPlaying)
            put("durationMs", durationMs)
        }
        lyricsRef.value = payload
        webView?.evaluateJavascript("window.Folia && window.Folia.setLyrics($payload)", null)
    }

    // 播放态单独推:避免重发歌词行
    LaunchedEffect(isPlaying) {
        val view = webView ?: return@LaunchedEffect
        view.evaluateJavascript("window.Folia && window.Folia.setPlaying($isPlaying)", null)
    }

    // 进度节流:~200ms 只推 positionMs(带 lyricOffsetMs,与原生歌词视图同一公式)
    LaunchedEffect(lyricOffsetMs) {
        var lastPush = 0L
        positionFlow.collect { raw ->
            val position = (raw + lyricOffsetMs).coerceAtLeast(0L)
            positionRef.value = position
            val view = webView ?: return@collect
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastPush >= 200L) {
                lastPush = now
                view.evaluateJavascript("window.Folia && window.Folia.setPosition($position)", null)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                destroy()
            }
            webView = null
        }
    }

    if (!assetsAvailable) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "可视化资源未打包\n请重新构建应用",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
        return
    }

    // 页面加载完成:把缓存的最新状态一次性 flush 进引擎
    fun flush(view: WebView) {
        view.evaluateJavascript("window.Folia && window.Folia.setStyle(${JSONObject.quote(styleRef.value)})", null)
        view.evaluateJavascript("window.Folia && window.Folia.setMeta(${metaRef.value})", null)
        view.evaluateJavascript("window.Folia && window.Folia.setJizura(${jizuraRef.value})", null)
        view.evaluateJavascript("window.Folia && window.Folia.setTuning(${tuningRef.value})", null)
        view.evaluateJavascript("window.Folia && window.Folia.setLyrics(${lyricsRef.value})", null)
        view.evaluateJavascript("window.Folia && window.Folia.setPosition(${positionRef.value})", null)
    }

    // window.Folia 由 React useEffect 注册，时机可能晚于 onPageFinished（页面 load 事件先到），
    // 因此轮询等待桥对象可用后再 flush，避免首次下发全部落空导致舞台空白。
    fun flushWhenReady(view: WebView, attempt: Int) {
        if (webView !== view) return
        view.evaluateJavascript("typeof window.Folia === 'object' && window.Folia !== null") { result ->
            if (webView !== view) return@evaluateJavascript
            if (result == "true") {
                flush(view)
            } else if (attempt < 100) {
                view.postDelayed({ if (webView === view) flushWhenReady(view, attempt + 1) }, 100)
            } else {
                android.util.Log.w("FoliaWebView", "window.Folia not ready after $attempt attempts")
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    // 禁缩放
                    settings.setSupportZoom(false)
                    settings.builtInZoomControls = false
                    settings.displayZoomControls = false
                    // 透明背景
                    setBackgroundColor(Color.TRANSPARENT)
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            view?.let { flushWhenReady(it, 0) }
                        }
                    }
                    loadUrl("file:///android_asset/folia/index.html")
                    webView = this
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * 样式选择底部弹层:17 项样式 + jizura 情绪 / 风格。
 *
 * - ready 样式可点,选中即回调;当前样式打勾;
 * - unavailable 样式(pv / tempera)整行置灰、点击无效,并用副标题写明不可用原因,
 *   不再「静默回退经典」(WebView 侧遇到也会画明确占位而不是 classic)。
 * - jizura 选中时展开情绪(8 项含自动)与风格(13 项含自动)设置,改动即时生效并落库。
 */
@Composable
@androidx.compose.foundation.layout.ExperimentalLayoutApi
fun FoliaStyleSheet(
    currentStyleId: String,
    currentMood: String,
    currentStyle: String,
    onSelect: (String) -> Unit,
    onMoodChange: (String) -> Unit,
    onJizuraStyleChange: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = LocalNeriDesign.current.sheetShape
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                "可视化样式",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )
            HorizontalDivider()
            LazyColumn(Modifier.fillMaxWidth()) {
                items(FOLIA_STYLES) { style ->
                    val selected = style.id == currentStyleId
                    val enabled = style.ready
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = enabled) {
                                onSelect(style.id)
                                // jizura 常驻在同一弹层里,选完不关;其它样式选完关掉
                                if (style.id != "jizura") onDismiss()
                            }
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                style.label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = when {
                                    !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                    selected -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                            val sub = when {
                                style.unavailable -> "不可用 · ${style.note ?: ""}"
                                !style.ready -> "不可用"
                                else -> style.note
                            }
                            if (!sub.isNullOrBlank()) {
                                Text(
                                    sub,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            }
                        }
                        if (selected) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = "当前样式",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    // jizura 被选中时,紧跟其后展开情绪 / 风格
                    if (selected && style.id == "jizura") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
                            Text(
                                "情绪",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            androidx.compose.foundation.layout.FlowRow(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FOLIA_JIZURA_MOODS.forEach { (value, label) ->
                                    NeriChoiceChip(
                                        text = label,
                                        selected = value == currentMood,
                                        onClick = { onMoodChange(value) }
                                    )
                                }
                            }
                            Text(
                                "风格",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                            androidx.compose.foundation.layout.FlowRow(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FOLIA_JIZURA_STYLES.forEach { (value, label) ->
                                    NeriChoiceChip(
                                        text = label,
                                        selected = value == currentStyle,
                                        onClick = { onJizuraStyleChange(value) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}