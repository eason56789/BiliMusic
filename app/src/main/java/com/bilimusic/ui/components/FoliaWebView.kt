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
import org.json.JSONArray
import org.json.JSONObject

/**
 * folia 可视化样式条目(与 WebView 侧 folia-webview/src/host/registry.ts 的元数据一一对应)。
 *
 * @param ready true=本包内可真实渲染;false=运行时回退经典布局
 * @param degraded 非 ready 时的细分:degraded=true 为依赖 pixi/three 运行时;false 为尚未接入
 */
data class FoliaStyle(
    val id: String,
    val label: String,
    val ready: Boolean,
    val degraded: Boolean = false
)

/** 17 项样式,顺序与桌面 SettingsPage.STYLE_TILES 一致 */
val FOLIA_STYLES: List<FoliaStyle> = listOf(
    FoliaStyle("pv", "逐字PV", ready = false, degraded = false),
    FoliaStyle("partita", "云阶", ready = true),
    FoliaStyle("claddagh", "回环", ready = true),
    FoliaStyle("still", "时计", ready = true),
    FoliaStyle("tempera", "凝彩", ready = false, degraded = false),
    FoliaStyle("jizura", "印刷分镜", ready = true),
    FoliaStyle("classic", "经典", ready = true),
    FoliaStyle("cadenza", "商籁", ready = true),
    FoliaStyle("fume", "雾里", ready = true),
    FoliaStyle("cappella", "群唱", ready = true),
    FoliaStyle("monet", "莫奈", ready = true),
    FoliaStyle("pendolo", "钟摆", ready = true),
    FoliaStyle("lumiere", "绘光", ready = false, degraded = true),
    FoliaStyle("hanabi", "花火", ready = false, degraded = true),
    FoliaStyle("nebbia", "雾笺", ready = true),
    FoliaStyle("sonnet", "诗节", ready = false, degraded = true),
    FoliaStyle("machi", "町景", ready = false, degraded = true)
)

fun foliaStyleById(id: String): FoliaStyle =
    FOLIA_STYLES.firstOrNull { it.id == id } ?: FOLIA_STYLES.first { it.id == "classic" }

/** 歌词行(对齐 com.bilimusic.data.api.LyricLine)序列化成 WebView 契约 JSON */
private fun lyricsToJson(lines: List<com.bilimusic.data.api.LyricLine>): JSONArray {
    val arr = JSONArray()
    for (line in lines) {
        val obj = JSONObject()
        obj.put("timeMs", line.timeMs)
        obj.put("text", line.text)
        val wordTimes = JSONArray()
        for (w in line.wordTimes) wordTimes.put(w)
        obj.put("wordTimes", wordTimes)
        arr.put(obj)
    }
    return arr
}

/**
 * folia 可视化 WebView 载体。
 *
 * - 以 file:///android_asset/folia/index.html 加载本地构建产物;
 * - JS 桥:window.Folia.setStyle / setLyrics / setMeta / setPosition;
 * - 进度按 ~200ms 节流,只推 positionMs(不每帧整包 JSON);歌词行只在歌词列表变化时整包下发;
 * - 最新状态缓存在 ref,onPageFinished 统一 flush,避免首帧 effect 早于 WebView 就绪而丢首包。
 *
 * @param lyrics 当前歌词行(行级时间 + 可选逐字 wordTimes;现有结构缺独立 words 分段)
 * @param positionFlow 播放位置流(ms)
 * @param isPlaying 播放状态
 * @param durationMs 总时长(ms),未知传 0
 * @param styleId 当前样式 id
 * @param onStyleChange 样式切换回调(由弹层选中时触发)
 */
@Composable
fun FoliaWebView(
    lyrics: List<com.bilimusic.data.api.LyricLine>,
    positionFlow: StateFlow<Long>,
    isPlaying: Boolean,
    durationMs: Long,
    title: String?,
    artist: String?,
    coverUrl: String?,
    styleId: String,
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
    val positionRef = remember { mutableStateOf(positionFlow.value) }

    LaunchedEffect(styleId) { styleRef.value = styleId }

    LaunchedEffect(title, artist, coverUrl) {
        metaRef.value = JSONObject().apply {
            put("title", title)
            put("artist", artist)
            put("coverUrl", coverUrl)
        }
    }

    LaunchedEffect(lyrics, durationMs, isPlaying) {
        lyricsRef.value = JSONObject().apply {
            put("lines", lyricsToJson(lyrics))
            put("positionMs", positionFlow.value)
            put("playing", isPlaying)
            put("durationMs", durationMs)
        }
    }

    // 进度节流:~200ms 只推 positionMs,不重发歌词行
    LaunchedEffect(Unit) {
        var lastPush = 0L
        positionFlow.collect { position ->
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
        view.evaluateJavascript("window.Folia && window.Folia.setMeta($metaRef.value)", null)
        view.evaluateJavascript("window.Folia && window.Folia.setLyrics($lyricsRef.value)", null)
        view.evaluateJavascript("window.Folia && window.Folia.setPosition(${positionRef.value})", null)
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
                            view?.let { flush(it) }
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
 * 样式选择底部弹层:列表展示 17 项样式,选中即回调 onStyleChange。
 * 未接入/降级样式仍可点击,WebView 侧回退经典布局,并在条目上标注状态。
 */
@Composable
fun FoliaStyleSheet(
    currentStyleId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                "可视化样式",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )
            HorizontalDivider()
            LazyColumn(Modifier.fillMaxWidth()) {
                items(FOLIA_STYLES) { style ->
                    val selected = style.id == currentStyleId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelect(style.id)
                                onDismiss()
                            }
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                style.label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                            if (!style.ready) {
                                Text(
                                    if (style.degraded) "依赖 WebGL 引擎,暂回退经典" else "尚未接入,暂回退经典",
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
                }
            }
        }
    }
}
