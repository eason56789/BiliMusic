package com.bilimusic.ui.theme

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.WindowCompat
import androidx.palette.graphics.Palette
import com.bilimusic.data.model.ThemeMode
import com.bilimusic.ui.theme.neri.CleanDesignTokens
import com.bilimusic.ui.theme.neri.CleanShapes
import com.bilimusic.ui.theme.neri.CleanTypography
import com.bilimusic.ui.theme.neri.LocalHasCustomBackground
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import com.bilimusic.ui.theme.neri.cleanColorScheme
import com.bilimusic.ui.theme.neri.rememberCleanPressIndication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Neri Clean 默认强调色（蓝），替代旧 Material 紫作为「未自定义主题色」的默认 accent */
private val CleanDefaultSeed = Color(0xFF0061A4)

private val LightColorScheme = lightColorScheme(
    primary = Purple40,
    onPrimary = Color.White,
    primaryContainer = Purple80,
    onPrimaryContainer = Color(0xFF21005D),
    secondary = PurpleGrey40,
    onSecondary = Color.White,
    secondaryContainer = PurpleGrey80,
    onSecondaryContainer = Color(0xFF1D192B),
    tertiary = Pink40,
    onTertiary = Color.White,
    tertiaryContainer = Pink80,
    onTertiaryContainer = Color(0xFF31111D),
    background = Color(0xFFFFFBFE),
    onBackground = Color(0xFF1C1B1F),
    surface = Color(0xFFFFFBFE),
    onSurface = Color(0xFF1C1B1F),
    surfaceVariant = Color(0xFFE7E0EC),
    onSurfaceVariant = Color(0xFF49454F),
    error = Color(0xFFB3261E),
    onError = Color.White,
    outline = Color(0xFF79747E),
)

private val DarkColorScheme = darkColorScheme(
    primary = Purple80,
    onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF4F378B),
    onPrimaryContainer = Purple80,
    secondary = PurpleGrey80,
    onSecondary = Color(0xFF332D41),
    secondaryContainer = Color(0xFF4A4458),
    onSecondaryContainer = PurpleGrey80,
    tertiary = Color(0xFFEFB8C8),
    onTertiary = Color(0xFF492532),
    tertiaryContainer = Color(0xFF633B48),
    onTertiaryContainer = Color(0xFFEFB8C8),
    background = Color(0xFF1C1B1F),
    onBackground = Color(0xFFE6E1E5),
    surface = Color(0xFF1C1B1F),
    onSurface = Color(0xFFE6E1E5),
    surfaceVariant = Color(0xFF49454F),
    onSurfaceVariant = Color(0xFFCAC4D0),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    outline = Color(0xFF938F99),
)

@Composable
fun BiliMusicTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    useDynamicColor: Boolean = true,
    seedColor: Int = 0xFF6750A4.toInt(),
    textColor: Int? = null,
    darkTheme: Boolean = isSystemInDarkTheme(),
    hasCustomBackground: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val actualDarkTheme = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> darkTheme
    }

    // 1) 先用既有逻辑得到「accent 配色」（dynamic 或 seed 派生）
    val accentScheme = when {
        useDynamicColor -> {
            if (actualDarkTheme) dynamicDarkColorScheme(context)
            else dynamicLightColorScheme(context)
        }
        seedColor != 0xFF6750A4.toInt() -> {
            // 用 seed 完整派生配色（不只改 primary），让主题色真正生效
            if (actualDarkTheme) seedColorScheme(seedColor, dark = true)
            else seedColorScheme(seedColor, dark = false)
        }
        else -> {
            // 未自定义主题色：Clean 默认蓝（不再回落到 Material 紫）
            if (actualDarkTheme) seedColorScheme(CleanDefaultSeed.toArgb(), dark = true)
            else seedColorScheme(CleanDefaultSeed.toArgb(), dark = false)
        }
    }

    // 2) 套 Neri Clean 中性色：以 1.0%(亮) / 1.6%(暗) 把 accent 混入中性色板
    val cleanScheme = cleanColorScheme(accentScheme, actualDarkTheme)

    // 3) 如果启用了自定义字体颜色，覆盖所有文字色
    val actualColorScheme = if (textColor != null) {
        val tc = Color(textColor)
        cleanScheme.copy(
            onSurface = tc,
            onSurfaceVariant = tc.copy(alpha = 0.72f),
            onBackground = tc,
            onPrimary = tc,
            onSecondary = tc,
            onTertiary = tc,
            primary = cleanScheme.primary,
            outline = tc.copy(alpha = 0.5f)
        )
    } else cleanScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = actualColorScheme.surface.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !actualDarkTheme
        }
    }

    // Clean 排版 + Clean 形状 + 按压反馈 + 设计令牌
    MaterialTheme(
        colorScheme = actualColorScheme,
        shapes = CleanShapes,
        typography = CleanTypography
    ) {
        val indication = rememberCleanPressIndication(CleanDesignTokens.pressScaleEnabled)
        val currentIndication = LocalIndication.current
        CompositionLocalProvider(
            LocalIndication provides (indication ?: currentIndication),
            LocalNeriDesign provides CleanDesignTokens,
            LocalHasCustomBackground provides hasCustomBackground
        ) {
            if (textColor != null) {
                CompositionLocalProvider(
                    LocalContentColor provides Color(textColor)
                ) {
                    content()
                }
            } else {
                content()
            }
        }
    }
}

/**
 * 全屏播放等需要「局部强制暗色」的场景：用 Clean 暗色中性色 + Clean 排版/形状/按压反馈，
 * 替代原先的 `MaterialTheme(colorScheme = darkColorScheme())`（默认紫）。
 */
@Composable
fun NeriCleanSubTheme(
    isDark: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val accent = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    val scheme = cleanColorScheme(accent, isDark)
    MaterialTheme(
        colorScheme = scheme,
        shapes = CleanShapes,
        typography = CleanTypography
    ) {
        val indication = rememberCleanPressIndication(CleanDesignTokens.pressScaleEnabled)
        val currentIndication = LocalIndication.current
        CompositionLocalProvider(
            LocalIndication provides (indication ?: currentIndication)
        ) {
            content()
        }
    }
}

/**
 * 从壁纸提取主题色
 */
suspend fun extractColorFromWallpaper(context: Context): Int? {
    return withContext(Dispatchers.IO) {
        try {
            val wallpaperManager = android.app.WallpaperManager.getInstance(context)
            val drawable = wallpaperManager.drawable ?: return@withContext null
            val bitmap = drawable.toBitmap(
                (drawable.intrinsicWidth).coerceAtLeast(100),
                (drawable.intrinsicHeight).coerceAtLeast(100)
            )
            val palette = Palette.from(bitmap).generate()
            palette?.getVibrantColor(palette.getMutedColor(0xFF6750A4.toInt()))
                ?: palette?.getMutedColor(0xFF6750A4.toInt())
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * 由 seed 派生一套完整配色（亮/暗两版），让自定义主题色真正生效。
 * 基于 seed 计算主色、容器色、次色、强调色，而不是只改 primary。
 */
private fun seedColorScheme(seedInt: Int, dark: Boolean): ColorScheme {
    val seed = Color(seedInt)
    // 基于 seed 的亮度/饱和度派生容器色
    val isDark = dark
    val primary = if (isDark) {
        // 暗色下把 seed 提亮，保证 Clean 暗底上对比度足够
        blend(seed, Color.White, 0.42f)
    } else {
        // 亮色下让 seed 稍沉一点，避免过亮唱主角（Clean 中性底）
        blend(seed, Color.Black, if (seed.luminance() > 0.72f) 0.28f else 0.08f)
    }
    val primaryContainer = if (isDark) {
        seed.copy(alpha = 0.30f).let { blend(it, Color.White, 0.12f) }
    } else {
        seed.copy(alpha = 0.75f).let { blend(it, Color.White, 0.55f) }
    }
    val secondary = if (isDark) {
        blend(seed, Color(0xFFB8C4F0), 0.55f)
    } else {
        blend(seed, Color(0xFF5A5D7A), 0.55f)
    }
    val tertiary = if (isDark) {
        blend(seed, Color(0xFFEFB8C8), 0.50f)
    } else {
        blend(seed, Color(0xFF72575F), 0.55f)
    }
    return if (isDark) {
        darkColorScheme(
            primary = primary,
            onPrimary = blend(primary, Color.Black, 0.72f),
            primaryContainer = primaryContainer,
            onPrimaryContainer = blend(primary, Color.White, 0.85f),
            secondary = secondary,
            onSecondary = blend(secondary, Color.Black, 0.72f),
            secondaryContainer = blend(secondary, Color.White, 0.15f),
            onSecondaryContainer = blend(secondary, Color.White, 0.85f),
            tertiary = tertiary,
            onTertiary = blend(tertiary, Color.Black, 0.72f),
            tertiaryContainer = blend(tertiary, Color.White, 0.15f),
            onTertiaryContainer = blend(tertiary, Color.White, 0.85f),
            error = Color(0xFFF2B8B5),
            onError = Color(0xFF601410),
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = Color.White,
            primaryContainer = primaryContainer,
            onPrimaryContainer = blend(primary, Color.Black, 0.55f),
            secondary = secondary,
            onSecondary = Color.White,
            secondaryContainer = blend(secondary, Color.White, 0.80f),
            onSecondaryContainer = blend(secondary, Color.Black, 0.60f),
            tertiary = tertiary,
            onTertiary = Color.White,
            tertiaryContainer = blend(tertiary, Color.White, 0.82f),
            onTertiaryContainer = blend(tertiary, Color.Black, 0.60f),
            error = Color(0xFFB3261E),
            onError = Color.White,
        )
    }
}

/** 按 alpha 比例混合两色 */
private fun blend(a: Color, b: Color, bRatio: Float): Color {
    val r = a.red * (1 - bRatio) + b.red * bRatio
    val g = a.green * (1 - bRatio) + b.green * bRatio
    val bl = a.blue * (1 - bRatio) + b.blue * bRatio
    return Color(r, g, bl)
}