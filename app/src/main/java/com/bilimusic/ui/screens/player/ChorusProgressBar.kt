package com.bilimusic.ui.screens.player

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bilimusic.data.model.SongChorus

/**
 * 带高潮段高亮的进度条。
 *
 * 在普通轨道之上，按 [SongChorus.allSegments] 的 startMs/endMs 绘制高亮区间
 * （与已填充部分用不同深浅的同色系色值区分，不做复杂 Canvas 特效）。
 * 拖动 seek 能力与原线性进度条一致：[onSeekChange] 回传毫秒位置，
 * 拖动结束回调 [onSeekChangeFinished]。
 *
 * 本组件不依赖 PlayerScreen 的任何私有函数，可独立复用。
 *
 * @param position 当前播放位置（毫秒）
 * @param duration 歌曲总时长（毫秒）；<=0 时进度按 0 处理且不画高亮
 * @param onSeekChange 拖动过程中回调目标位置（毫秒）
 * @param onSeekChangeFinished 拖动松手回调
 * @param chorus 高潮点数据；null 或区间为空时退化为普通进度条
 * @param activeColor 已填充段颜色（默认主题 primary）
 * @param inactiveColor 未填充轨道颜色（默认主题 surfaceVariant）
 * @param highlightColor 高潮段高亮颜色（默认 activeColor 半透明）
 */
@Composable
fun ChorusProgressBar(
    position: Long,
    duration: Long,
    onSeekChange: (Long) -> Unit,
    onSeekChangeFinished: () -> Unit = {},
    chorus: SongChorus? = null,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
    highlightColor: Color = activeColor.copy(alpha = 0.30f),
    modifier: Modifier = Modifier
) {
    val progress = if (duration > 0L) {
        (position.toFloat() / duration).coerceIn(0f, 1f)
    } else 0f

    // 拖动时本地快照跟随手指，避免外部 250ms 轮询回灌造成抖动
    var localProgress by remember { mutableFloatStateOf(progress) }
    localProgress = progress

    // 归一化到当前时长，防止接口区间越界
    val segments = remember(chorus, duration) {
        chorus?.normalized(duration)?.allSegments.orEmpty()
    }

    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.Center)
                .height(12.dp)
        ) {
            val barHeight = 3.5.dp.toPx()
            val y = size.height / 2
            val radius = CornerRadius(barHeight / 2)

            // 未填充轨道
            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(0f, y - barHeight / 2),
                size = Size(size.width, barHeight),
                cornerRadius = radius
            )

            // 高潮段高亮（画在轨道之上、已填充段之下）
            if (duration > 0L) {
                segments.forEach { range ->
                    val start = (range.first.toFloat() / duration).coerceIn(0f, 1f)
                    val end = (range.last.toFloat() / duration).coerceIn(0f, 1f)
                    if (end > start) {
                        drawRoundRect(
                            color = highlightColor,
                            topLeft = Offset(start * size.width, y - barHeight / 2),
                            size = Size((end - start) * size.width, barHeight),
                            cornerRadius = radius
                        )
                    }
                }
            }

            // 已填充段
            if (progress > 0f) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(0f, y - barHeight / 2),
                    size = Size(progress * size.width, barHeight),
                    cornerRadius = radius
                )
            }
        }

        // 透明 Slider 承载触摸与 thumb，轨道由上方 Canvas 绘制
        Slider(
            value = localProgress,
            onValueChange = {
                localProgress = it
                onSeekChange((it * duration).toLong())
            },
            onValueChangeFinished = onSeekChangeFinished,
            colors = SliderDefaults.colors(
                thumbColor = activeColor,
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
