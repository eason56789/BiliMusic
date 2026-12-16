package com.bilimusic.ui.screens.player

import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import com.bilimusic.ui.theme.expressiveDefaultEffects
import com.bilimusic.ui.theme.expressiveDefaultSpatial
import com.bilimusic.ui.theme.expressiveFastEffects
import com.bilimusic.ui.theme.expressiveFastSpatial
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.floor
import kotlinx.coroutines.delay

/**
 * 滚动 LazyList，使目标 item 中心停在「视口中心 + verticalOffsetPx」处。
 *
 * immediate=true（打开/seek/切歌/调位移）：用官方 scrollToItem(index, offset) 一步到位。
 *   scrollOffset 语义：目标 item 顶部距视口顶部的像素。目标中心在 (vh/2+offsetPx)，
 *   则 item 顶部应在 (vh/2 + offsetPx - itemHeight/2)。官方 API 内部会滚动并触发布局，
 *   目标行无需先可见，因此立即定位可靠、无死等。
 *
 * immediate=false（正常播放切句）：目标行通常已可见，用 applied 累计驱动 0.5s 平滑动画；
 *   若目标行不可见（大幅跳转），退回 scrollToItem 兜底，保证不丢定位。
 */
private suspend fun androidx.compose.foundation.lazy.LazyListState.animatedScrollToItem(
    index: Int,
    verticalOffsetPx: Float,
    immediate: Boolean = false
) {
    if (index < 0) return

    // 目标行高度：已布局则用真实值；未布局（打开/seek/大幅跳转）则先用 scrollToItem 触发其布局。
    // 此前仅 immediate 走此兜底，播放切句时若目标行不可见会直接 return，
    // 歌词停在视口外、后续"突然追回"造成瞬移感——现在两种路径统一兜底。
    var li = this.layoutInfo
    var it = li.visibleItemsInfo.firstOrNull { it.index == index }
    if (it == null) {
        this.scrollToItem(index)
        li = this.layoutInfo
        it = li.visibleItemsInfo.firstOrNull { it.index == index }
    }
    if (it == null) return

    val viewportH = li.viewportSize.height.toFloat()
    val itemHeight = it.size.toFloat()
    // 目标 item 顶部应处的滚动偏移：让 item 中心停在 (vh/2 + offsetPx)
    val targetTopOffset = viewportH / 2f + verticalOffsetPx - itemHeight / 2f

    if (immediate) {
        this.scrollToItem(index, targetTopOffset.toInt())
        return
    }

    // 播放切句：目标行已布局，平滑动画到位
    val itemCenterAbs = it.offset + it.size / 2f
    val targetScroll = itemCenterAbs - viewportH / 2f - verticalOffsetPx
    val startScroll = li.viewportStartOffset.toFloat()
    val total = targetScroll - startScroll

    this.scroll(androidx.compose.foundation.MutatePriority.Default) {
        if (kotlin.math.abs(total) < 0.5f) {
            return@scroll
        }
        val progress = androidx.compose.animation.core.Animatable(0f)
        var applied = 0f
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(500, easing = FastOutSlowInEasing)
        ) {
            val desired = total * this.value
            val remaining = desired - applied
            if (kotlin.math.abs(remaining) > 0.5f) {
                val consumed = scrollBy(remaining)
                applied += consumed
            }
        }
    }
}
/**
 * 播放位置帧插值：把低频的 currentPosition 采样（播放器轮询 250ms）
 * 用墙钟锚点插值成逐帧平滑位置，供逐字发光/当前句判定使用（消除轮询滞后）。
 * 播放中：位置 = 锚点 + (当前帧时间 - 锚点时间)。
 * 暂停/缓冲/拖动时：直接跟随 currentPosition。
 */
@Composable
private fun rememberSmoothPositionMs(currentPositionMs: Long, isPlaying: Boolean): State<Long> {
    val rendered = remember { mutableLongStateOf(currentPositionMs) }
    // 锚点：最近一次收到的位置 + 墙钟时间
    val anchorPos = remember { mutableLongStateOf(currentPositionMs) }
    val anchorNanos = remember { mutableLongStateOf(0L) }

    // 播放/暂停切换时重置锚点：暂停后直接跟随外部位置，避免插值继续空转推进
    LaunchedEffect(isPlaying) {
        anchorPos.longValue = currentPositionMs
        anchorNanos.longValue = System.nanoTime()
    }

    // 外部位置更新（250ms 轮询 / seek / 切歌）时校正锚点
    LaunchedEffect(currentPositionMs) {
        val predicted = if (anchorNanos.longValue > 0L) {
            anchorPos.longValue + ((System.nanoTime() - anchorNanos.longValue) / 1_000_000L)
        } else anchorPos.longValue
        val drift = kotlin.math.abs(currentPositionMs - predicted)
        // 偏差超过 40ms 或位置回退时重锚（seek/播放器时钟校正）
        if (drift > 40L || currentPositionMs < predicted - 20L) {
            anchorPos.longValue = currentPositionMs
            anchorNanos.longValue = System.nanoTime()
        }
    }

    LaunchedEffect(isPlaying) {
        while (true) {
            // 播放时 30fps 推进插值；暂停/缓冲时低频空转并直接跟随外部位置，
            // 避免常驻高频循环造成高功耗。
            kotlinx.coroutines.delay(if (isPlaying) 33 else 500)
            val frameNanos = System.nanoTime()
            if (isPlaying && anchorNanos.longValue > 0L) {
                rendered.longValue = anchorPos.longValue + ((frameNanos - anchorNanos.longValue) / 1_000_000L)
            } else {
                rendered.longValue = currentPositionMs
            }
        }
    }
    return rendered
}
/**
 * 计算逐字发光进度（返回已唱字符数的浮点值，含字内线性插值）。
 * 有 wordTimes 时按逐字时间戳推进；无逐字数据时退化为整行线性。
 * lineEndMs 用于无逐字时的行末推算（取下一行起始或兜底）。
 */
private fun calcRevealChars(
    text: String,
    wordTimes: List<Long>,
    currentTimeMs: Long,
    lineStartMs: Long,
    lineEndMs: Long
): Float {
    if (text.isEmpty()) return 0f
    if (wordTimes.isEmpty()) {
        // 无逐字：按整行线性推进
        val span = (lineEndMs - lineStartMs).coerceAtLeast(1L)
        val p = ((currentTimeMs - lineStartMs).toFloat() / span).coerceIn(0f, 1f)
        return text.length * p
    }
    // 有逐字：按时间戳分组推进（相邻同时间戳的字共享过渡，如"弱 "空格），字内线性插值
    val n = wordTimes.size
    // 组：去重后的 (时间戳, 该组字符数)
    val groups = mutableListOf<Pair<Long, Int>>()
    var gi = 0
    while (gi < n) {
        val t = wordTimes[gi]
        var cnt = 0
        while (gi < n && wordTimes[gi] == t) { cnt++; gi++ }
        groups.add(t to cnt)
    }
    // 找到 currentTime 落在哪个组
    var gidx = -1
    for (i in groups.indices) {
        if (currentTimeMs >= groups[i].first) gidx = i else break
    }
    if (gidx == -1) return 0f
    // 组首字符累计偏移
    var charOffset = 0
    for (i in 0 until gidx) charOffset += groups[i].second
    val curStart = groups[gidx].first
    val curCount = groups[gidx].second
    // 下一组起始时间
    val nextStart = if (gidx + 1 < groups.size) groups[gidx + 1].first else lineEndMs
    val MIN_WORD_MS = 200L
    val dur = (nextStart - curStart).coerceAtLeast(MIN_WORD_MS)
    val frac = ((currentTimeMs - curStart).toFloat() / dur).coerceIn(0f, 1f)
    // 已亮字符数 = 组前字符 + 本组内按 frac 推进
    return charOffset + frac * curCount
}
/** 逐字走光渐变：按已唱字符数裁剪高亮层，只显示已唱部分 */
private fun Modifier.multilineGradientReveal(
    layout: TextLayoutResult,
    revealCharsProvider: () -> Float,
    textLength: Int,
    fadeWidth: Dp
): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        if (textLength == 0) { drawContent(); return@drawWithContent }
        // 进度在绘制阶段读取：状态更新只触发重绘，不触发重组/重排版
        val revealOffsetChars = revealCharsProvider()
        if (revealOffsetChars >= textLength) { drawContent(); return@drawWithContent }

        val safeChars = revealOffsetChars.coerceIn(0f, textLength.toFloat())
        val totalLines = layout.lineCount
        val fadePx = fadeWidth.toPx()

        for (lineIndex in 0 until totalLines) {
            val lineStartIdx = layout.getLineStart(lineIndex)
            val lineEndIdx = layout.getLineEnd(lineIndex, true)

            if (safeChars >= lineEndIdx) {
                clipRect(
                    left = layout.getLineLeft(lineIndex),
                    top = layout.getLineTop(lineIndex),
                    right = layout.getLineRight(lineIndex),
                    bottom = layout.getLineBottom(lineIndex)
                ) { this@drawWithContent.drawContent() }
            } else if (safeChars >= lineStartIdx) {
                val currentIdxInLine = (safeChars - lineStartIdx).coerceAtLeast(0f)
                val currentCharIdx = lineStartIdx + floor(currentIdxInLine).toInt()
                val frac = (currentIdxInLine - floor(currentIdxInLine)).coerceIn(0f, 1f)

                val x0 = try { layout.getBoundingBox(currentCharIdx).left }
                catch (_: Exception) { layout.getHorizontalPosition(currentCharIdx, true) }
                val nextCharIdx = if (currentCharIdx >= lineEndIdx - 1) lineEndIdx else currentCharIdx + 1
                val x1 = if (currentCharIdx >= lineEndIdx - 1) layout.getLineRight(lineIndex) else {
                    try { layout.getBoundingBox(nextCharIdx).left }
                    catch (_: Exception) { layout.getHorizontalPosition(nextCharIdx, true) }
                }

                val lineLeft = layout.getLineLeft(lineIndex)
                val lineRight = layout.getLineRight(lineIndex)
                val x = (x0 + (x1 - x0) * frac).coerceIn(lineLeft, lineRight)

                clipRect(
                    left = lineLeft, top = layout.getLineTop(lineIndex),
                    right = lineRight, bottom = layout.getLineBottom(lineIndex)
                ) {
                    this@drawWithContent.drawContent()
                    val start = (x - fadePx).coerceAtLeast(lineLeft)
                    val s1 = ((start - lineLeft) / (lineRight - lineLeft).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val s2 = ((x - lineLeft) / (lineRight - lineLeft).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val leftStop = minOf(s1, s2)
                    val rightStop = maxOf(s1, s2)
                    val brush = Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0f to Color.White, leftStop to Color.White,
                            rightStop to Color.Transparent, 1f to Color.Transparent
                        ),
                        startX = lineLeft, endX = lineRight
                    )
                    drawRect(
                        brush = brush,
                        topLeft = Offset(lineLeft, layout.getLineTop(lineIndex)),
                        size = androidx.compose.ui.geometry.Size(
                            lineRight - lineLeft,
                            layout.getLineBottom(lineIndex) - layout.getLineTop(lineIndex)
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
            }
        }
    }
@androidx.compose.foundation.layout.ExperimentalLayoutApi
@Composable
internal fun LyricsView(
    lyrics: List<com.bilimusic.data.api.LyricLine>,
    positionFlow: StateFlow<Long>,
    isPlaying: Boolean,
    isDragging: Boolean = false,
    lyricBlurEnabled: Boolean = true,
    lyricBlurAmount: Float = 8f,
    lyricBlurCurrent: Float = 0f,
    lyricBlurNear: Float = 0f,
    lyricBlurMid: Float = 4f,
    lyricBlurFar: Float = 12f,
    lyricScaleCurrent: Float = 1.15f,
    lyricScaleInactive: Float = 1.05f,
    lyricScaleNear: Float = 1.0f,
    lyricMaxWidth: Float = 0.9f,
    lyricLineSpacing: Float = 6f,
    lyricOffsetX: Float = 0f,
    lyricOffsetY: Float = 0f,
    lyricOffsetMs: Int = 0,
    lyricKaraokeEnabled: Boolean = true,
    lyricAlphaCurrent: Float = 1f,
    lyricAlphaInactive: Float = 0.5f,
    translatedLyrics: List<com.bilimusic.data.api.LyricLine> = emptyList(),
    onLyricClick: ((Long) -> Unit)? = null,
    modifier: Modifier = Modifier,
    textAlign: androidx.compose.ui.text.style.TextAlign = androidx.compose.ui.text.style.TextAlign.Center,
    fontSize: androidx.compose.ui.unit.TextUnit = 18.sp
) {
    val listState = rememberLazyListState()
    var isAutoScrolling by remember { mutableStateOf(false) }
    // Track whether user has manually scrolled
    var hasManualScrolled by remember { mutableStateOf(false) }
    // 已应用到滚动位置的垂直位移值，用于区分「位移被调整」与「仅切句」
    var lastAppliedOffsetY by remember { mutableStateOf(lyricOffsetY) }
    // 记录上一次触发滚动的 index，用于判断「正常切句」vs「seek 跳转/首开」
    var lastScrolledIndex by remember { mutableIntStateOf(-1) }
    // 记录上一次定位时歌词的首行标识(timeMs:text)，用于检测「切歌」（歌词内容刷新）。
    // 用首行标识比用行数更可靠：新旧歌行数可能相同，但首行几乎必不相同。
    val firstLineKey = lyrics.firstOrNull()?.let { "${it.timeMs}:${it.text}" }
    var lastLyricsKey by remember { mutableStateOf(firstLineKey) }
    // 首次组合标记：打开全屏首帧强制定位（立即到位，不播放 0.5s 慢动画）
    var hasComposedOnce by remember { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    // 播放位置：内部窄范围收集（250ms 轮询），本组件的重组不会扩散到播放器其余 UI
    val currentPosition by positionFlow.collectAsState()
    // 帧插值后的平滑播放位置（与音频时钟同步）：供逐字发光（绘制阶段读取）与当前句判定
    val smoothPositionState = rememberSmoothPositionMs(currentPosition, isPlaying)
    // 当前歌词句索引：用帧插值位置计算，消除 250ms 轮询导致的 ~0.2s 切句滞后；
    // derivedStateOf 保证只在真正切句时触发重组/滚动，不会每帧重组。
    val currentIndex = remember(lyrics, lyricOffsetMs) {
        derivedStateOf {
            val pos = smoothPositionState.value + lyricOffsetMs
            var idx = -1
            var i = 0
            while (i < lyrics.size && lyrics[i].timeMs <= pos) { idx = i; i++ }
            idx
        }
    }.value
    // 倒计时等粗粒度判断直接用播放器位置即可，无需帧插值。
    val coarsePositionMs = (currentPosition + lyricOffsetMs).coerceAtLeast(0L)

    // 尚未开始演唱（播放时间在第一句歌词之前）：显示卡拉OK式倒计时圆点
    val firstLineTimeMs = lyrics.firstOrNull()?.timeMs
    val isBeforeFirstLine = firstLineTimeMs != null && coarsePositionMs < firstLineTimeMs
    val countdownRemainingMs = if (firstLineTimeMs != null)
        (firstLineTimeMs - coarsePositionMs).coerceAtLeast(0L) else 0L

    // 切句/位移/打开/seek/切歌时滚动到目标句：
    // - 正常切句（播放中，index 任意变化）：0.5s 平滑动画
    // - 打开全屏首帧 / 用户拖进度条 seek / 位移调整 / 切歌：立即到位（无动画）
    LaunchedEffect(currentIndex, lyrics.size, lyricOffsetY, firstLineKey, isDragging) {
        val isOffsetChange = lyricOffsetY != lastAppliedOffsetY
        val isSongSwitch = lyrics.isNotEmpty() && firstLineKey != null && firstLineKey != lastLyricsKey
        val isManualScrolling = hasManualScrolled && listState.isScrollInProgress
        // 定位目标：切歌且还没当前句（currentIndex=-1）时定位到第一句；否则用当前句
        val targetIndex = if (currentIndex >= 0) currentIndex else 0
        if (lyrics.isNotEmpty() && targetIndex in lyrics.indices && (!isManualScrolling || isOffsetChange)) {
            isAutoScrolling = true
            try {
                val offsetPx = with(density) { lyricOffsetY.dp.toPx() }
                val isFirstFrame = !hasComposedOnce
                // 提前标记首帧已完成：即使 0.5s 动画被下一次切句取消（rap 快词等），
                // 也不会被误判为首帧而走"瞬移"定位
                hasComposedOnce = true
                // 只有用户拖进度条才算 seek（立即跳）；播放中无论 index 跳几行都走 0.5s 动画
                val immediate = isFirstFrame || isOffsetChange || isSongSwitch || isDragging
                // 等一帧让本次重组的布局生效后再读取几何信息，避免用旧布局计算滚动目标
                withFrameNanos { }
                listState.animatedScrollToItem(
                    index = targetIndex,
                    verticalOffsetPx = offsetPx,
                    immediate = immediate
                )
                lastAppliedOffsetY = lyricOffsetY
                lastScrolledIndex = targetIndex
                lastLyricsKey = firstLineKey
            } finally {
                isAutoScrolling = false
            }
        }
    }

    // 手动滚动：滚动期间/停止后短暂时间内抑制自动滚动与模糊；
    // 停止 1.2s 后自动恢复（此前该标记一旦置位永不重置，
    // 导致用户手动滚动过一次后歌词模糊永久消失）。
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && !isAutoScrolling) {
            hasManualScrolled = true
        } else if (!listState.isScrollInProgress) {
            kotlinx.coroutines.delay(1200)
            hasManualScrolled = false
        }
    }

    val isUserInteracting by remember {
        derivedStateOf { listState.isScrollInProgress && !isAutoScrolling }
    }
    // Clear text ONLY while actively dragging
    val shouldUseClearText = isUserInteracting

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopStart
    ) {
        val centerPad = maxHeight / 2.5f

        LazyColumn(
            state = listState,
            // 水平位移用渲染层平移即可（横向无虚拟化问题，不会缺行）；
            // 垂直位移已并入滚动居中目标（见 animatedScrollToItem），不能再用渲染层平移，
            // 否则渲染与虚拟化不同步，导致顶部留空/底部缺句。
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = lyricOffsetX.dp.toPx()
                },
            horizontalAlignment = Alignment.Start,
            contentPadding = PaddingValues(top = centerPad, bottom = centerPad)
        ) {
        itemsIndexed(lyrics) { index, line ->
            val isCurrent = index == currentIndex
            // 倒计时期间：第一句歌词上方正在显示圆点，此时该句应弱化（不点亮、不模糊）
            val isCountdownItem = isBeforeFirstLine && index == 0
            val distance = kotlin.math.abs(index - currentIndex)

            // Smooth scale animation for active/inactive lines (from NeriPlayer)
            // 当前句整体用「当前句放大」(lyricScaleCurrent)，附近句用「附近句放大」
            // Expressive：缩放走 motionScheme 弹性规格（快速空间 spring），切句更有生命感
            // 未亮(非当前)行的目标比例统一由 lyricScaleInactive 兜底:
            // 附近句用 lyricScaleNear 过渡,再远的两档按 lyricScaleInactive 递减排布,
            // 否则「未亮放大」这个设置项在 distance>=3 时完全不起作用(旧实现写死 0.90/0.85)。
            val inactiveScale = lyricScaleInactive.coerceIn(0.5f, 1.5f)
            val targetScale = if (isCurrent) lyricScaleCurrent else {
                when {
                    distance <= 1 -> lyricScaleNear
                    distance <= 2 -> (lyricScaleNear * 0.95f).coerceAtMost(lyricScaleNear)
                    distance <= 3 -> (inactiveScale * 1.02f).coerceAtMost(lyricScaleNear)
                    else -> inactiveScale
                }
            }
            val animScale by animateFloatAsState(
                targetValue = targetScale,
                animationSpec = expressiveFastSpatial(),
                label = "lyric_scale"
            )

            // Smooth alpha animation
            val targetAlpha = when {
                currentIndex < 0 -> if (index == 0) 1f else lyricAlphaInactive
                isCurrent -> lyricAlphaCurrent
                else -> lyricAlphaInactive
            }
            val animAlpha by animateFloatAsState(
                targetValue = targetAlpha,
                animationSpec = expressiveDefaultEffects(),
                label = "lyric_alpha"
            )

            // Blur:
            // - 播放中按距离模糊；切句过渡动画期间【保持模糊】（此前 isAutoScrolling 期间
            //   强制为 0，导致每切一句歌词模糊闪没再闪回）。
            // - 仅用户手动拖动滚动时（isUserInteracting）以及滚动停止后短暂缓冲期内不模糊；
            // - 倒计时期间（isCountdownItem）也不模糊（圆点与首句清晰）。
            // - 模糊取整值直用（去掉 400ms 渐变）：消除逐帧重建 renderEffect 的高频开销。
            val targetBlurRadius = if (!lyricBlurEnabled || isUserInteracting || hasManualScrolled || isCountdownItem) 0f else {
                if (lyricBlurAmount <= 0f) 0f else {
                    // 距离规则：当前句不模糊；隔一句 4；隔两句 8；更远 12
                    when {
                        distance == 0 -> lyricBlurCurrent
                        distance == 1 -> lyricBlurNear
                        distance == 2 -> lyricBlurMid
                        else -> lyricBlurFar
                    }
                }
            }
            val blurRadiusPx = targetBlurRadius

            val renderEffect = remember(blurRadiusPx) {
                if (blurRadiusPx > 0.1f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    BlurEffect(blurRadiusPx, blurRadiusPx, TileMode.Clamp)
                } else null
            }

            // Clean 配色：当前行 primary 加粗，非当前行 onSurfaceVariant（低透明由 animAlpha 控制）；
            // 仅颜色 token 对齐，未改动任何缩放/模糊/透明/对齐/行距/位移参数与绘制逻辑。
            val activeColor = MaterialTheme.colorScheme.primary
            val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant
            val columnWidth = if (lyricMaxWidth > 0f) maxWidth * lyricMaxWidth else maxWidth

            Column(
                modifier = Modifier
                    .width(columnWidth)
                    .graphicsLayer {
                        scaleX = animScale
                        scaleY = animScale
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                        this.alpha = animAlpha
                        if (renderEffect != null) {
                            this.renderEffect = renderEffect
                        }
                    }
                    // 所有行统一垂直 padding：当前句此前多 4dp，切句瞬间下方整块
                    // 会下移 8dp（"向下瞬移"的元凶之一）
                    .padding(vertical = lyricLineSpacing.dp)
                    .padding(start = 8.dp)
                    .clickable { onLyricClick?.invoke(line.timeMs) },
                horizontalAlignment = Alignment.Start
            ) {
                // Primary lyric text
                // 未开唱时，在第一句歌词上方显示呼吸的卡拉OK倒计时圆点；
                // 开唱瞬间以「缩小+淡出」动画消失，而不是生硬跳没。
                if (index == 0 && firstLineTimeMs != null) {
                    val dotsVisible = remember(firstLineTimeMs) { MutableTransitionState(isBeforeFirstLine) }
                    dotsVisible.targetState = isBeforeFirstLine
                    AnimatedVisibility(
                        visibleState = dotsVisible,
                        // 锚点设回左缘中间（圆点贴在左侧），缩小/放大镜头贴近圆点位置而非屏幕中轴线
                        // Expressive：入场/退场改用 motionScheme 弹性规格，开唱瞬间更柔和
                        enter = fadeIn(animationSpec = expressiveDefaultEffects()) +
                            scaleIn(
                                initialScale = 0.6f,
                                animationSpec = expressiveFastEffects(),
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                            ),
                        exit = fadeOut(animationSpec = expressiveFastEffects()) +
                            scaleOut(
                                targetScale = 0.3f,
                                animationSpec = expressiveFastEffects(),
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                            )
                    ) {
                        CountdownDots(
                            remainingMs = countdownRemainingMs,
                            dotColor = inactiveColor
                        )
                    }
                }
                if (isCurrent && lyricKaraokeEnabled) {
                    // 当前句：双层 Text + 逐字走光（卡拉OK发光）
                    // 两层严格同尺寸同位置（不缩放），仅颜色不同，避免错位
                    val nextStart = lyrics.getOrNull(index + 1)?.timeMs ?: (line.timeMs + 5000L)
                    val text = line.text
                    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
                    val isLayoutReady = layout != null
                    val baseStyle = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = fontSize,
                        letterSpacing = 0.sp
                    )
                    // 逐字进度改为「绘制阶段」读取插值位置：每次帧更新只重绘、不重组/重排版，
                    // 消除 30fps 状态驱动的每帧重组带来的卡顿。
                    val revealCharsProvider = remember(text, line.wordTimes, line.timeMs, nextStart) {
                        {
                            calcRevealChars(
                                text = text,
                                wordTimes = line.wordTimes,
                                currentTimeMs = smoothPositionState.value + lyricOffsetMs,
                                lineStartMs = line.timeMs,
                                lineEndMs = nextStart
                            )
                        }
                    }
                    Box {
                        // 底层：整句灰色（未唱部分）
                        Text(
                            text = text,
                            style = baseStyle.copy(color = inactiveColor.copy(alpha = 0.35f)),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Start,
                            maxLines = Int.MAX_VALUE,
                            softWrap = true,
                            onTextLayout = { layout = it }
                        )
                        // 上层：已唱部分高亮（走光），软渐变边缘
                        if (isLayoutReady) {
                            Text(
                                text = text,
                                style = baseStyle.copy(color = activeColor),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Start,
                                maxLines = Int.MAX_VALUE,
                                softWrap = true,
                                modifier = Modifier.multilineGradientReveal(
                                    layout = layout!!,
                                    revealCharsProvider = revealCharsProvider,
                                    textLength = text.length,
                                    fadeWidth = 6.dp
                                )
                            )
                        }
                    }
                } else {
                    // 倒计时期间首句弱化显示（跟随设置中的「非当前歌词不透明度」），突出圆点
                    val lineAlpha = if (isCountdownItem) lyricAlphaInactive else 1f
                    Text(
                        text = line.text,
                        style = MaterialTheme.typography.titleLarge.copy(
                            // 统一字重（Bold）：此前当前句 Bold / 其他句 Medium，
                            // 长句在切句瞬间字重变化导致换行数变化、整块歌词瞬跳
                            fontWeight = FontWeight.Bold,
                            fontSize = fontSize
                        ),
                        color = inactiveColor.copy(alpha = (animAlpha * lineAlpha).coerceIn(0f, 1f)),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Start,
                    )
                }

                // Translated lyric (combined mode)
                if (translatedLyrics.isNotEmpty() && index < translatedLyrics.size) {
                    val tl = translatedLyrics[index]
                    val isTranslationMatch = kotlin.math.abs(tl.timeMs - line.timeMs) < 2000
                    if (isTranslationMatch && tl.text.isNotBlank()) {
                        Text(
                            text = tl.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = inactiveColor.copy(
                                alpha = (animAlpha * 0.7f * (if (isCountdownItem) lyricAlphaInactive else 1f)).coerceIn(0f, 1f)
                            ),
                            textAlign = textAlign,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }
        }
        }
    }
}
/**
 * 卡拉OK式倒计时圆点：歌曲尚未开唱时，在第一句歌词上方呼吸放大缩小。
 * - 三个球呼吸完全同步（共用一个动画值，每拍 1400ms）；
 * - 对齐歌词左缘排列；
 * - 点亮节奏：最后 3s 内逐个亮起（剩 3s → 2s → 1s 依次点亮第 1/2/3 个球）；
 * - 开唱瞬间由外部动画缩小消失。
 */
@Composable
private fun CountdownDots(
    remainingMs: Long,
    dotColor: Color
) {
    val transition = rememberInfiniteTransition(label = "lyric_countdown_dots")
    // 呼吸动画只以 State 形式持有，「只在绘制阶段读取」，避免逐帧重组/布局
    val breatheState = transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot_breathe"
    )
    // 点亮阈值：剩余毫秒 <= 阈值时该圆点亮起（顺序从第1个到第3个）
    val litThresholds = listOf(3000L, 2000L, 1000L)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        litThresholds.forEachIndexed { index, threshold ->
            val lit = remainingMs <= threshold
            // Expressive：点亮缩放/透明度走 motionScheme 弹性规格，与整体动效语言一致
            val litScaleState = animateFloatAsState(
                targetValue = if (lit) 1.2f else 1f,
                animationSpec = expressiveFastEffects(),
                label = "dot_lit_scale_$index"
            )
            val litAlphaState = animateFloatAsState(
                targetValue = if (lit) 1f else 0.22f,
                animationSpec = expressiveDefaultEffects(),
                label = "dot_lit_alpha_$index"
            )
            // 呼吸缩放 + 点亮缩放/透明度全部在绘制阶段读取：帧更新只重绘三个小圆点
            Box(
                modifier = Modifier
                    .padding(horizontal = 5.dp)
                    .size(10.dp)
                    .drawBehind {
                        val scale = breatheState.value * litScaleState.value
                        val alpha = litAlphaState.value
                        drawCircle(
                            color = dotColor.copy(alpha = alpha),
                            radius = this.size.minDimension / 2f * scale,
                            center = this.center
                        )
                    }
            )
        }
    }
}
