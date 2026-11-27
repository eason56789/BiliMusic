package com.bilimusic.ui.theme

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.WindowCompat
import androidx.palette.graphics.Palette
import com.bilimusic.data.model.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val actualDarkTheme = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> darkTheme
    }

    val baseScheme = when {
        useDynamicColor -> {
            if (actualDarkTheme) dynamicDarkColorScheme(context)
            else dynamicLightColorScheme(context)
        }
        seedColor != 0xFF6750A4.toInt() -> {
            // 用 seed 完整派生配色（不只改 primary），让主题色真正生效
            if (actualDarkTheme) seedColorScheme(seedColor, dark = true)
            else seedColorScheme(seedColor, dark = false)
        }
        else -> if (actualDarkTheme) DarkColorScheme else LightColorScheme
    }

    // 如果启用了自定义字体颜色，覆盖所有文字色
    val actualColorScheme = if (textColor != null) {
        val tc = Color(textColor)
        baseScheme.copy(
            onSurface = tc,
            onSurfaceVariant = tc.copy(alpha = 0.72f),
            onBackground = tc,
            onPrimary = tc,
            onSecondary = tc,
            onTertiary = tc,
            primary = baseScheme.primary,
            outline = tc.copy(alpha = 0.5f)
        )
    } else baseScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = actualColorScheme.surface.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !actualDarkTheme
        }
    }

    MaterialExpressiveTheme(
        colorScheme = actualColorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = Typography
    ) {
        if (textColor != null) {
            androidx.compose.runtime.CompositionLocalProvider(
                LocalContentColor provides Color(textColor)
            ) {
                content()
            }
        } else {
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
    val primary = seed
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
            background = Color(0xFF1C1B1F),
            onBackground = Color(0xFFE6E1E5),
            surface = Color(0xFF1C1B1F),
            onSurface = Color(0xFFE6E1E5),
            surfaceVariant = Color(0xFF49454F),
            onSurfaceVariant = Color(0xFFCAC4D0),
            error = Color(0xFFF2B8B5),
            onError = Color(0xFF601410),
            outline = Color(0xFF938F99)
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
            background = Color(0xFFFFFBFE),
            onBackground = Color(0xFF1C1B1F),
            surface = Color(0xFFFFFBFE),
            onSurface = Color(0xFF1C1B1F),
            surfaceVariant = Color(0xFFE7E0EC),
            onSurfaceVariant = Color(0xFF49454F),
            error = Color(0xFFB3261E),
            onError = Color.White,
            outline = Color(0xFF79747E)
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
