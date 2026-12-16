package com.bilimusic.ui.theme.neri

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NeriPlayer Clean 主题（移植自 NeriPlayer `theme/CleanTheme.kt`）：
 * - 中性色板（亮 bg #F4F4F7 / surface #FFFFFF / onSurface #1D1D1F ... 暗 bg #0E0E10 / container #1B1B1E #212125 #2A2A2F / onSurface #F2F2F5）
 * - cleanColorScheme(accent, isDark)：以 1.0%(亮) / 1.6%(暗) 把 accent 混入中性色，得到极淡的主题色倾向
 * - CleanTypography：标题 Bold/SemiBold、更紧字距
 * - CleanShapes：14 / 16 / 18 / 24 / 30dp
 */

private data class CleanNeutrals(
    val background: Color,
    val surfaceDim: Color,
    val surfaceBright: Color,
    val containerLowest: Color,
    val containerLow: Color,
    val container: Color,
    val containerHigh: Color,
    val containerHighest: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val outlineVariant: Color,
    val inverseSurface: Color,
    val inverseOnSurface: Color,
)

private val CleanLightNeutrals = CleanNeutrals(
    background = Color(0xFFF4F4F7),
    surfaceDim = Color(0xFFE3E3E8),
    surfaceBright = Color(0xFFFFFFFF),
    containerLowest = Color(0xFFFFFFFF),
    containerLow = Color(0xFFFFFFFF),
    container = Color(0xFFF9F9FB),
    containerHigh = Color(0xFFFFFFFF),
    containerHighest = Color(0xFFEAEAEF),
    onSurface = Color(0xFF1D1D1F),
    onSurfaceVariant = Color(0xFF5E5E64),
    outline = Color(0xFF85858C),
    outlineVariant = Color(0xFFE1E1E7),
    inverseSurface = Color(0xFF2C2C30),
    inverseOnSurface = Color(0xFFF2F2F6),
)

private val CleanDarkNeutrals = CleanNeutrals(
    background = Color(0xFF0E0E10),
    surfaceDim = Color(0xFF0A0A0C),
    surfaceBright = Color(0xFF2B2B30),
    containerLowest = Color(0xFF09090B),
    containerLow = Color(0xFF17171A),
    container = Color(0xFF1B1B1E),
    containerHigh = Color(0xFF212125),
    containerHighest = Color(0xFF2A2A2F),
    onSurface = Color(0xFFF2F2F5),
    onSurfaceVariant = Color(0xFFADADB5),
    outline = Color(0xFF8A8A93),
    outlineVariant = Color(0xFF2E2E34),
    inverseSurface = Color(0xFFE6E6EB),
    inverseOnSurface = Color(0xFF1C1C1F),
)

const val CleanNeutralTintLight = 0.01f
const val CleanNeutralTintDark = 0.016f

/** 把 accent 主题色以极低比例混入 Clean 中性色，得到整套 Clean 配色 */
fun cleanColorScheme(accent: ColorScheme, isDark: Boolean): ColorScheme {
    val n = if (isDark) CleanDarkNeutrals else CleanLightNeutrals
    val tint = accent.primary
    val tintAmount = if (isDark) CleanNeutralTintDark else CleanNeutralTintLight
    fun neutral(c: Color): Color = lerp(c, tint, tintAmount)

    val selectionContainer = lerp(
        n.containerLow,
        accent.primary,
        if (isDark) 0.20f else 0.12f
    )
    val onSelectionContainer = lerp(n.onSurface, accent.primary, 0.12f)

    return accent.copy(
        secondaryContainer = selectionContainer,
        onSecondaryContainer = onSelectionContainer,
        background = neutral(n.background),
        onBackground = n.onSurface,
        surface = neutral(n.background),
        onSurface = n.onSurface,
        surfaceVariant = neutral(n.containerHighest),
        onSurfaceVariant = n.onSurfaceVariant,
        surfaceTint = Color.Transparent,
        inverseSurface = n.inverseSurface,
        inverseOnSurface = n.inverseOnSurface,
        outline = n.outline,
        outlineVariant = n.outlineVariant,
        scrim = Color.Black,
        surfaceBright = neutral(n.surfaceBright),
        surfaceDim = neutral(n.surfaceDim),
        surfaceContainerLowest = neutral(n.containerLowest),
        surfaceContainerLow = neutral(n.containerLow),
        surfaceContainer = neutral(n.container),
        surfaceContainerHigh = neutral(n.containerHigh),
        surfaceContainerHighest = neutral(n.containerHighest),
    )
}

/** 主题色淡染底：primary 14% 叠在 surfaceContainerHigh 上 */
fun ColorScheme.cleanTintedAccent(alpha: Float = 0.14f): Color =
    primary.copy(alpha = alpha).compositeOver(surfaceContainerHigh)

private fun TextStyle.clean(
    size: Int,
    lineHeight: Int,
    weight: FontWeight,
    trackingEm: Float
): TextStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = (trackingEm * size).sp,
)

/** NeriPlayer CleanTypography：标题 Bold/SemiBold、更紧字距 */
val CleanTypography: Typography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.clean(52, 58, FontWeight.Bold, -0.022f),
        displayMedium = base.displayMedium.clean(42, 48, FontWeight.Bold, -0.020f),
        displaySmall = base.displaySmall.clean(34, 40, FontWeight.Bold, -0.018f),
        headlineLarge = base.headlineLarge.clean(30, 36, FontWeight.Bold, -0.016f),
        headlineMedium = base.headlineMedium.clean(26, 32, FontWeight.Bold, -0.014f),
        headlineSmall = base.headlineSmall.clean(22, 28, FontWeight.SemiBold, -0.012f),
        titleLarge = base.titleLarge.clean(20, 26, FontWeight.SemiBold, -0.010f),
        titleMedium = base.titleMedium.clean(17, 22, FontWeight.SemiBold, -0.006f),
        titleSmall = base.titleSmall.clean(14, 20, FontWeight.Medium, -0.004f),
        bodyLarge = base.bodyLarge.clean(16, 23, FontWeight.Normal, -0.006f),
        bodyMedium = base.bodyMedium.clean(14, 20, FontWeight.Normal, -0.002f),
        bodySmall = base.bodySmall.clean(12, 17, FontWeight.Normal, 0f),
        labelLarge = base.labelLarge.clean(14, 20, FontWeight.SemiBold, -0.004f),
        labelMedium = base.labelMedium.clean(12, 16, FontWeight.Medium, 0f),
        labelSmall = base.labelSmall.clean(11, 14, FontWeight.Medium, 0.01f),
    )
}

/** CleanShapes：extraSmall 14 / small 16 / medium 18 / large 24 / extraLarge 30 */
val CleanShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(14.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)