package com.bilimusic.ui.components.neri

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.hazeChild

/**
 * Neri「液态玻璃」表面（简化版，基于现有 haze 0.5.4）：
 * - 有 hazeState 且 API 31+：hazeChild 背景模糊 + 半透明 surface tint
 * - 无 hazeState / API<31：退回半透明实色（有自定义壁纸背景时保持更透明）
 * - 0.5dp onSurface 8% 发丝描边 + 柔和阴影
 */
@Composable
fun NeriGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    hazeState: HazeState? = null,
    tintColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    tintAlpha: Float = 0.72f,
    borderColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
    borderWidth: Dp = 0.5.dp,
    shadowElevation: Dp = 18.dp,
    blurRadius: Dp = 24.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val blurEnabled = hazeState != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val sheenStrength = if (dark) 0.11f else 0.28f

    val glassModifier = if (blurEnabled) {
        Modifier.hazeChild(
            state = hazeState!!,
            shape = shape,
            style = HazeStyle(
                tint = tintColor.copy(alpha = tintAlpha),
                blurRadius = blurRadius,
                noiseFactor = 0f
            )
        )
    } else {
        // API<31 无 RenderEffect 模糊：退回半透明底，但保留透明度而不是近不透明实色
        val fallbackAlpha = (tintAlpha + 0.10f).coerceIn(0.35f, 0.72f)
        Modifier.background(tintColor.copy(alpha = fallbackAlpha), shape)
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = if (shadowElevation > 0.dp) shadowElevation else 0.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.06f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.30f else 0.12f)
            )
            .then(glassModifier)
            .border(borderWidth, borderColor, shape)
    ) {
        // 顶部高光 + 底部微弱反光：玻璃质感（深色底上也能看出通透层次）
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = sheenStrength),
                        0.42f to Color.White.copy(alpha = sheenStrength * 0.12f),
                        0.78f to Color.Transparent,
                        1f to Color.White.copy(alpha = sheenStrength * 0.20f)
                    ),
                    shape
                )
        )
        content()
    }
}

/**
 * 玻璃圆形图标按钮（播放页顶部 down chevron / more，右下角入口圆钮）。
 */
@Composable
fun NeriGlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    hazeState: HazeState? = null,
    containerColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
    glass: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val base = modifier.size(size)
    if (glass) {
        NeriGlassSurface(
            modifier = base.clip(CircleShape).clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
            shape = CircleShape,
            hazeState = hazeState,
            tintColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            tintAlpha = 0.62f,
            shadowElevation = 8.dp,
            blurRadius = 18.dp
        ) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(iconSize))
            }
        }
    } else {
        Box(
            modifier = base
                .clip(CircleShape)
                .background(containerColor)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(iconSize))
        }
    }
}

/**
 * 玻璃胶囊按钮（歌单页右下入口「我的收藏」「导入分享链接」等）。
 */
@Composable
fun NeriGlassPillButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    containerTint: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    containerAlpha: Float = 0.72f,
    content: (@Composable RowScope.() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    NeriGlassSurface(
        modifier = modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        shape = CircleShape,
        hazeState = hazeState,
        tintColor = containerTint,
        tintAlpha = containerAlpha,
        shadowElevation = 10.dp,
        blurRadius = 18.dp
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
            if (content != null) content() else Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 读取当前 Clean 设计令牌的便捷入口 */
@Composable
fun neriTokens() = LocalNeriDesign.current