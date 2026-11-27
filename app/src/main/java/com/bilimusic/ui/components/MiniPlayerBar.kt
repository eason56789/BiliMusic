package com.bilimusic.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bilimusic.data.model.Music
import com.bilimusic.ui.theme.expressiveFastEffects
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeChild

/**
 * 迷你播放条，MD3 Expressive 化：
 * - 播放/下一首按钮装进个性 MaterialShapes 容器（Cookie9Sided），带 spring 缩放点按反馈
 * - 切歌 AnimatedContent 配 expressive spring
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
    AnimatedVisibility(
        visible = currentSong != null,
        enter = slideInVertically(animationSpec = spring(dampingRatio = 0.8f, stiffness = 380f), initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(animationSpec = spring(dampingRatio = 0.8f, stiffness = 380f), targetOffsetY = { it }) + fadeOut(),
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
            val fogMod = if (hazeState != null) Modifier.hazeChild(state = hazeState) else Modifier
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(fogMod)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = alpha))
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.20f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = 3f
                            )
                        )
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onClick() }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (currentSong?.coverUrl != null) {
                            BiliAsyncImage(
                                model = currentSong.coverUrl,
                                contentDescription = "封面",
                                // clip 在共享边界修饰符之前：转场期间圆角保持，不闪变直角
                                modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.small).then(coverSharedModifier),
                                contentScale = ContentScale.Crop
                            )
                        }

                        AnimatedContent(
                            targetState = currentSong?.id ?: "",
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            transitionSpec = {
                                // 始终从右侧滑入（统一为"下一首"方向），expressive spring
                                val floatSpec: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.8f, stiffness = 380f)
                                val intSpec: FiniteAnimationSpec<IntOffset> = spring(dampingRatio = 0.8f, stiffness = 380f)
                                (slideInHorizontally(intSpec) { width -> width } + fadeIn(floatSpec) + scaleIn(floatSpec, initialScale = 0.85f)) togetherWith
                                        (slideOutHorizontally(intSpec) { width -> -width } + fadeOut(floatSpec) + scaleOut(floatSpec, targetScale = 0.85f))
                            },
                            label = "mini_player_song"
                        ) { Column {
                            // 切歌时高斯模糊动画：切换后从 6dp 模糊在 800ms 内渐变为 0dp
                            val blurAnim = remember { androidx.compose.animation.core.Animatable(6f) }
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
                        } }

                        // 播放/暂停：Expressive 个性形状主按钮（Cookie9Sided）
                        ExpressiveIconButton(
                            icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            shape = MaterialShapes.Cookie6Sided.toShape(),
                            container = MaterialTheme.colorScheme.primary,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            onClick = onPlayPauseClick
                        )
                        ExpressiveIconButton(
                            icon = Icons.Filled.SkipNext,
                            contentDescription = "下一首",
                            shape = MaterialTheme.shapes.small,
                            container = Color.Transparent,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = onNextClick
                        )
                    }
                }
            }
        }
    }
}

/** 带 spring 缩放点按反馈的圆形/个性形状图标按钮 */
@Composable
private fun ExpressiveIconButton(
    icon: ImageVector,
    contentDescription: String?,
    shape: androidx.compose.ui.graphics.Shape,
    container: Color,
    tint: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        animationSpec = expressiveFastEffects(),
        label = "mini_icon_scale"
    )
    Box(
        modifier = Modifier
            .size(44.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(container)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint)
    }
}
