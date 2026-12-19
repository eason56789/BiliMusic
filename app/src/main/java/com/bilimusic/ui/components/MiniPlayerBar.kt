package com.bilimusic.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.bilimusic.data.model.Music
import com.bilimusic.ui.components.neri.NeriGlassSurface
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import com.bilimusic.ui.theme.neri.NeriMotion
import dev.chrisbanes.haze.HazeState

/**
 * Neri Clean 悬浮玻璃迷你播放条（参照 NeriPlayer `NeriMiniPlayer.kt`）：
 * - 悬浮胶囊：左右 16dp、高 64dp、22dp 圆角、距底栏 6dp、haze 背景模糊 + 发丝描边 + 柔和阴影
 * - 40dp 连续圆角封面 / 标题 / 歌手 / 实心 primary 圆形播放键 + 无底座下一首
 * - 保留：横向拖拽切歌、切歌 6dp→0dp 模糊渐隐、`coverSharedModifier` 共享元素封面、
 *   外层 AnimatedVisibility(currentSong != null)
 */
@Composable
fun MiniPlayerBar(
    currentSong: Music?,
    isPlaying: Boolean,
    onPlayPauseClick: () -> Unit,
    onNextClick: () -> Unit,
    onPreviousClick: () -> Unit = {},
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverSharedModifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    alpha: Float = 0.72f
) {
    val tokens = LocalNeriDesign.current
    AnimatedVisibility(
        visible = currentSong != null,
        enter = slideInVertically(animationSpec = NeriMotion.smooth(), initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(animationSpec = NeriMotion.smooth(), targetOffsetY = { it }) + fadeOut(),
        modifier = modifier
    ) {
        var dragTotal by remember { mutableFloatStateOf(0f) }
        val swipeThreshold = 150f
        val dragFraction by animateFloatAsState(
            targetValue = (kotlin.math.abs(dragTotal) / swipeThreshold).coerceIn(0f, 1f),
            animationSpec = snap(),
            label = "drag_fraction"
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
                .graphicsLayer {
                    translationX = dragTotal
                    this.alpha = 1f - dragFraction * 0.3f
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (dragTotal > swipeThreshold) onPreviousClick()
                            else if (dragTotal < -swipeThreshold) onNextClick()
                            dragTotal = 0f
                        },
                        onDragCancel = { dragTotal = 0f },
                        onHorizontalDrag = { _, dragAmount -> dragTotal += dragAmount }
                    )
                }
        ) {
            NeriGlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(tokens.miniPlayerShape),
                shape = tokens.miniPlayerShape,
                hazeState = hazeState,
                tintColor = MaterialTheme.colorScheme.surfaceContainerLow,
                // 设置里的「迷你播放器透明度」继续可调，但上限封在 55%，保证始终能透出模糊背景
                tintAlpha = (0.30f + alpha.coerceIn(0f, 1f) * 0.25f),
                borderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                shadowElevation = 16.dp,
                blurRadius = 28.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable { onClick() }
                        .padding(start = 12.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (currentSong?.coverUrl != null) {
                        BiliAsyncImage(
                            model = currentSong.coverUrl,
                            contentDescription = "封面",
                            // clip 在共享边界修饰符之前：转场期间圆角保持，不闪变直角
                            modifier = Modifier
                                .size(40.dp)
                                .clip(tokens.coverSmallShape)
                                .then(coverSharedModifier),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(tokens.coverSmallShape)
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                        )
                    }

                    AnimatedContent(
                        targetState = currentSong?.id ?: "",
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                        transitionSpec = {
                            val floatSpec: FiniteAnimationSpec<Float> = NeriMotion.smooth()
                            val intSpec: FiniteAnimationSpec<IntOffset> = NeriMotion.smooth()
                            (slideInHorizontally(intSpec) { width -> width } + fadeIn(floatSpec) + scaleIn(floatSpec, initialScale = 0.92f)) togetherWith
                                    (slideOutHorizontally(intSpec) { width -> -width } + fadeOut(floatSpec) + scaleOut(floatSpec, targetScale = 0.92f))
                        },
                        label = "mini_player_song"
                    ) { _ ->
                        Column {
                            // 切歌时高斯模糊动画：切换后从 6dp 模糊在 800ms 内渐变为 0dp
                            val blurAnim = remember { Animatable(6f) }
                            LaunchedEffect(currentSong?.id) {
                                blurAnim.snapTo(6f)
                                blurAnim.animateTo(
                                    targetValue = 0f,
                                    animationSpec = tween(durationMillis = 800, delayMillis = 100)
                                )
                            }
                            val blurDp = blurAnim.value.dp
                            Text(
                                currentSong?.title ?: "",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = if (blurAnim.value > 0.5f) Modifier.blur(blurDp) else Modifier
                            )
                            Text(
                                currentSong?.artist ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = if (blurAnim.value > 0.5f) Modifier.blur(blurDp) else Modifier
                            )
                        }
                    }

                    // 播放/暂停：Clean 风居中实心 primary 圆形主按钮
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                            .clickable(onClick = onPlayPauseClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    // 下一首：无底座大图标
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onNextClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SkipNext,
                            contentDescription = "下一首",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }
}