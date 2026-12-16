package com.bilimusic.ui.theme.neri

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * NeriPlayer 「Clean」 设计令牌（移植自 NeriPlayer `theme/NeriDesign.kt` 的 CleanDesignTokens）。
 *
 * 几何：卡片 20dp、分组 22dp、控件/胶囊 CircleShape、小封面 10dp 连续曲率、大封面 18dp 连续曲率、
 * 弹窗 30dp、底部 sheet 顶角 30dp、菜单 18dp、迷你条 22dp、页面水平边距 20dp、分区间距 28dp。
 */
@Immutable
data class NeriDesignTokens(
    val cardShape: Shape = RoundedCornerShape(20.dp),
    val groupShape: Shape = RoundedCornerShape(22.dp),
    val controlShape: Shape = CircleShape,
    val chipShape: Shape = CircleShape,
    val coverSmallShape: Shape = ContinuousRoundedCornerShape(10.dp),
    val coverLargeShape: Shape = ContinuousRoundedCornerShape(18.dp),
    val dialogShape: Shape = RoundedCornerShape(30.dp),
    val sheetShape: Shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
    val menuShape: Shape = RoundedCornerShape(18.dp),
    val miniPlayerShape: Shape = RoundedCornerShape(22.dp),
    val pageHorizontalPadding: Dp = 20.dp,
    val sectionSpacing: Dp = 28.dp,
    val hairlineAlpha: Float = 0.06f,
    val pressScaleEnabled: Boolean = true,
    val liquidGlass: Boolean = true,
    val enhancedEffects: Boolean = false,
) {
    /** BiliMusic 只有一套 Clean 外观 */
    val isClean: Boolean get() = true
}

val CleanDesignTokens = NeriDesignTokens()

/** 全局设计令牌（BiliMusic 固定 Clean） */
val LocalNeriDesign = staticCompositionLocalOf { CleanDesignTokens }

/** 是否启用了自定义壁纸背景（玻璃需要保持半透明让壁纸透出） */
val LocalHasCustomBackground = staticCompositionLocalOf { false }

object NeriDesign {
    val tokens: NeriDesignTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalNeriDesign.current

    val isClean: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalNeriDesign.current.isClean
}

/**
 * NeriPlayer 动效参数：Emphasized 曲线 + 三档 spring（smooth / snappy / bouncy）。
 */
object NeriMotion {
    val Emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val SmoothInOut: Easing = CubicBezierEasing(0.45f, 0f, 0.15f, 1f)
    val EmphasizedAccelerateSoft: Easing = CubicBezierEasing(0.55f, 0f, 0.3f, 1f)

    const val SmoothDamping: Float = 0.88f
    const val SmoothStiffness: Float = 380f

    const val SnappyDamping: Float = 0.8f
    const val SnappyStiffness: Float = 700f

    const val BouncyDamping: Float = 0.7f
    const val BouncyStiffness: Float = 460f

    fun <T> smooth(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = SmoothDamping,
        stiffness = SmoothStiffness,
        visibilityThreshold = visibilityThreshold
    )

    fun <T> snappy(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = SnappyDamping,
        stiffness = SnappyStiffness,
        visibilityThreshold = visibilityThreshold
    )

    fun <T> bouncy(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = BouncyDamping,
        stiffness = BouncyStiffness,
        visibilityThreshold = visibilityThreshold
    )
}