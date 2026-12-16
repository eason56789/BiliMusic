package com.bilimusic.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.viewinterop.AndroidView
import com.bilimusic.data.api.netease.NeteaseApiClient
import com.bilimusic.data.api.netease.NeteaseSongParser
import com.bilimusic.data.disguise.DisguiseIds
import com.bilimusic.data.model.*
import com.bilimusic.ui.components.neri.NeriGlassIconButton
import com.bilimusic.ui.components.neri.NeriGroupCard
import com.bilimusic.ui.components.neri.NeriGroupDivider
import com.bilimusic.ui.components.neri.NeriLargeTitle
import com.bilimusic.ui.components.neri.NeriLargeTopBar
import com.bilimusic.ui.components.neri.NeriSettingRow
import com.bilimusic.ui.components.neri.NeriSwitch
import com.bilimusic.ui.theme.AnimationConfig
import com.bilimusic.ui.theme.bounceGentle
import com.bilimusic.ui.theme.bounceSpring
import com.bilimusic.ui.theme.bounceSpringIntOffset
import com.bilimusic.ui.theme.smoothSpring
import com.bilimusic.ui.theme.smoothSpringIntOffset
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SettingsCategory(val title: String, val icon: ImageVector) {
    PERSONALIZATION("个性化", Icons.Outlined.Tune),
    ACCOUNT("账号设置", Icons.Outlined.AccountCircle),
    DOWNLOAD("下载设置", Icons.Outlined.Download),
    SEARCH("搜索设置", Icons.Outlined.Search),
    SLEEP_TIMER("定时关闭", Icons.Outlined.Timer),
    BACKUP("备份与恢复", Icons.Outlined.Backup),
    ABOUT("关于", Icons.Outlined.Info)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedCategory by remember { mutableStateOf<SettingsCategory?>(null) }

    // 修复：子页面时系统返回键应返回设置主页面，而非搜索
    BackHandler(enabled = selectedCategory != null) {
        selectedCategory = null
    }

    // 分类切换动效：走 AnimationConfig（回弹开关+阻尼/刚度滑条可控），
    // 关闭回弹时改为方向性滑动（平滑无过冲 spring，不再僵硬 tween）
    val fastSpatial: androidx.compose.animation.core.FiniteAnimationSpec<Float> = bounceSpring()
    val defaultSpatial: androidx.compose.animation.core.FiniteAnimationSpec<Float> = bounceGentle()
    val fastSpatialInt: androidx.compose.animation.core.FiniteAnimationSpec<androidx.compose.ui.unit.IntOffset> = bounceSpringIntOffset()

    AnimatedContent(
        targetState = selectedCategory,
        transitionSpec = {
            if (!AnimationConfig.springEnabled.value) {
                val t = targetState
                val i = initialState
                val forward = when {
                    t == null -> false                       // 返回主页面 = 向后
                    i == null -> true                        // 进入子页面 = 向前
                    else -> t.ordinal > i.ordinal
                }
                val d = if (forward) 1 else -1
                (slideInHorizontally(smoothSpringIntOffset()) { width -> width * d } + fadeIn(smoothSpring())) togetherWith
                        (slideOutHorizontally(smoothSpringIntOffset()) { width -> -width * d } + fadeOut(smoothSpring()))
            } else {
                val transition = uiState.pageTransition
                when (transition) {
                    "fade" -> (fadeIn(animationSpec = defaultSpatial) togetherWith fadeOut(animationSpec = defaultSpatial))
                    "scale" -> (scaleIn(animationSpec = fastSpatial, initialScale = 0.9f) + fadeIn(animationSpec = fastSpatial) togetherWith scaleOut(animationSpec = fastSpatial, targetScale = 0.9f) + fadeOut(animationSpec = fastSpatial))
                    "default" -> (fadeIn(animationSpec = defaultSpatial) togetherWith fadeOut(animationSpec = defaultSpatial))
                    else -> {
                        (slideInHorizontally(animationSpec = fastSpatialInt) { width -> width } + fadeIn(animationSpec = fastSpatial)) togetherWith
                                (slideOutHorizontally(animationSpec = fastSpatialInt) { width -> -width } + fadeOut(animationSpec = fastSpatial))
                    }
                }
            }
        },
        label = "settings_category"
    ) { category ->
        when (category) {
            null -> SettingsMainPage(uiState = uiState, viewModel = viewModel, onSelectCategory = { selectedCategory = it })
            SettingsCategory.PERSONALIZATION -> PersonalizationPage(uiState = uiState, viewModel = viewModel, onBack = { selectedCategory = null })
            SettingsCategory.ACCOUNT -> AccountPage(uiState = uiState, viewModel = viewModel, onBack = { selectedCategory = null })
            SettingsCategory.DOWNLOAD -> DownloadPage(uiState = uiState, viewModel = viewModel, onBack = { selectedCategory = null })
            SettingsCategory.SEARCH -> SearchPage(uiState = uiState, viewModel = viewModel, onBack = { selectedCategory = null })
            SettingsCategory.SLEEP_TIMER -> SleepTimerPage(uiState = uiState, viewModel = viewModel, onBack = { selectedCategory = null })
            SettingsCategory.BACKUP -> BackupRestorePage(uiState = uiState, viewModel = viewModel, onBack = { selectedCategory = null })
            SettingsCategory.ABOUT -> AboutPage(uiState = uiState, viewModel = viewModel, onBack = { selectedCategory = null })
        }
    }
}

// ==================== Category Sub-pages ====================

@Composable
private fun SettingsMainPage(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    onSelectCategory: (SettingsCategory) -> Unit
) {
    val tokens = LocalNeriDesign.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(tokens.sectionSpacing)
    ) {
        item { NeriLargeTopBar("设置") }

        SettingsCategory.values().forEach { cat ->
            item {
                NeriGroupCard(Modifier.padding(horizontal = tokens.pageHorizontalPadding)) {
                    NeriSettingRow(
                        icon = cat.icon,
                        title = cat.title,
                        subtitle = categorySubtitle(cat, uiState),
                        onClick = { onSelectCategory(cat) }
                    )
                }
            }
        }
    }
}

private fun categorySubtitle(cat: SettingsCategory, uiState: SettingsUiState): String = when (cat) {
    SettingsCategory.PERSONALIZATION -> "播放、歌词、外观设置"
    SettingsCategory.ACCOUNT -> if (uiState.isLoggedIn || uiState.netseaseLoggedIn) "已登录" else "未登录"
    SettingsCategory.DOWNLOAD -> "下载目录、下载线程数"
    SettingsCategory.SEARCH -> "排序、过滤筛选"
    SettingsCategory.SLEEP_TIMER -> if (uiState.isTimerActive) {
        val m = uiState.sleepTimerRemaining / 60000; val s = (uiState.sleepTimerRemaining % 60000) / 1000
        "剩余 ${String.format("%02d:%02d", m, s)}"
    } else "关闭"
    SettingsCategory.BACKUP -> "备份歌单、设置与音乐文件"
    SettingsCategory.ABOUT -> "v2.0.0"
}

// ===== 个性化 =====
@Composable
private fun PersonalizationPage(uiState: SettingsUiState, viewModel: SettingsViewModel, onBack: () -> Unit) {
    var showPageTransitionDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showBgDialog by remember { mutableStateOf(false) }
    // 账号登录弹层（扫码）：音源云歌单入口
    var showQqLoginSheet by remember { mutableStateOf(false) }
    var showKugouLoginSheet by remember { mutableStateOf(false) }
    var bgImagePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) viewModel.setBackgroundImage(uri.toString())
    }

    val tokens = LocalNeriDesign.current
    Column(Modifier.fillMaxSize()) {
        SettingsPageHeader(title = "个性化", onBack = onBack)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = tokens.pageHorizontalPadding, end = tokens.pageHorizontalPadding, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.sectionSpacing)
        ) {
            // 音源
            item { SettingsGroupLabel("音源") }
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.Headphones,
                        title = "QQ 音乐",
                        subtitle = "关闭后搜索页不展示 QQ 音源",
                        trailing = { NeriSwitch(checked = uiState.sourceQqEnabled, onCheckedChange = { viewModel.setSourceQqEnabled(it) }) }
                    )
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.MusicNote,
                        title = "酷狗音乐",
                        subtitle = "关闭后搜索页不展示酷狗音源",
                        trailing = { NeriSwitch(checked = uiState.sourceKugouEnabled, onCheckedChange = { viewModel.setSourceKugouEnabled(it) }) }
                    )
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.QrCode2,
                        title = "QQ 音乐账号",
                        subtitle = "扫码登录后可读取云歌单（未登录仅匿名可用）",
                        onClick = { showQqLoginSheet = true }
                    )
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.QrCodeScanner,
                        title = "酷狗音乐账号",
                        subtitle = "扫码登录后可读取云歌单（未登录仅匿名可用）",
                        onClick = { showKugouLoginSheet = true }
                    )
                }
            }

            // 播放设置
            item { SettingsGroupLabel("播放设置") }
            item {
                NeriGroupCard {
                    NeriSliderRow(
                        icon = Icons.Outlined.BlurOn,
                        title = "播放器背景模糊程度",
                        subtitle = "${uiState.blurDegree.toInt()}%",
                        value = uiState.blurDegree / 100f,
                        onValueChange = { viewModel.setBlurDegree(it * 100f) }
                    )
                    NeriSliderRow(
                        icon = Icons.Outlined.BlurOn,
                        title = "全屏背景模糊强度",
                        subtitle = if (uiState.playerBgBlurIntensity < 0.5f) "关闭" else "${uiState.playerBgBlurIntensity.toInt()}dp",
                        value = uiState.playerBgBlurIntensity,
                        valueRange = 0f..40f,
                        onValueChange = { viewModel.setPlayerBgBlurIntensity(it) }
                    )
                    NeriSliderRow(
                        icon = Icons.Outlined.Speed,
                        title = "全屏背景模糊恢复时长",
                        subtitle = "收起全屏时 ${uiState.playerBgBlurRecoverMs}ms",
                        value = uiState.playerBgBlurRecoverMs.toFloat(),
                        valueRange = 80f..800f,
                        onValueChange = { viewModel.setPlayerBgBlurRecoverMs(it.toInt()) }
                    )
                    NeriGroupDivider()
                    val pt = mapOf("slide" to "滑动", "fade" to "淡入淡出", "scale" to "缩放", "default" to "默认")
                    NeriSettingRow(
                        icon = Icons.Outlined.Animation,
                        title = "页面过渡动画",
                        subtitle = pt[uiState.pageTransition] ?: "滑动",
                        onClick = { showPageTransitionDialog = true }
                    )
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.ColorLens,
                        title = "纯色背景",
                        subtitle = "关闭后使用模糊背景",
                        trailing = { NeriSwitch(checked = uiState.playerBgPureColor, onCheckedChange = { viewModel.setPlayerBgPureColor(it) }) }
                    )
                    if (!uiState.playerBgPureColor) {
                        NeriSliderRow(
                            icon = Icons.Outlined.Opacity,
                            title = "迷你播放器透明度",
                            subtitle = "${(uiState.miniPlayerAlpha * 100).toInt()}%",
                            value = uiState.miniPlayerAlpha,
                            onValueChange = { viewModel.setMiniPlayerAlpha(it) }
                        )
                    }
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.TextSnippet,
                        title = "菜单选项说明文字",
                        subtitle = "显示/隐藏播放器更多菜单中的说明",
                        trailing = { NeriSwitch(checked = uiState.showMenuSubtitle, onCheckedChange = { viewModel.setShowMenuSubtitle(it) }) }
                    )
                }
            }

            // 播放与歌词（高潮点 + 悬浮歌词增强）
            item { SettingsGroupLabel("播放与歌词") }
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.GraphicEq,
                        title = "进度条高潮点",
                        subtitle = "在进度条上标记歌曲高潮段落",
                        trailing = { NeriSwitch(checked = uiState.chorusEnabled, onCheckedChange = { viewModel.setChorusEnabled(it) }) }
                    )
                    NeriGroupDivider()
                    NeriSliderRow(
                        icon = Icons.Outlined.TextFields,
                        title = "悬浮歌词字号",
                        subtitle = "${uiState.floatLyricFontSp.toInt()}sp",
                        value = uiState.floatLyricFontSp,
                        valueRange = 12f..34f,
                        onValueChange = { viewModel.setFloatLyricFontSp(it) }
                    )
                    NeriSliderRow(
                        icon = Icons.Outlined.Opacity,
                        title = "悬浮歌词背景透明度",
                        subtitle = "${(uiState.floatLyricAlpha * 100).toInt()}%",
                        value = uiState.floatLyricAlpha,
                        valueRange = 0.2f..1f,
                        onValueChange = { viewModel.setFloatLyricAlpha(it) }
                    )
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.ViewColumn,
                        title = "悬浮歌词行数",
                        subtitle = "${uiState.floatLyricLines} 行（点击切换）",
                        showChevron = false,
                        onClick = { viewModel.setFloatLyricLines(when (uiState.floatLyricLines) { 1 -> 2; 2 -> 3; else -> 1 }) }
                    )
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.Lock,
                        title = "锁定悬浮歌词",
                        subtitle = "锁定后窗口穿透，不拦截触摸操作",
                        trailing = { NeriSwitch(checked = uiState.floatLyricLocked, onCheckedChange = { viewModel.setFloatLyricLocked(it) }) }
                    )
                }
            }

            // 歌词设置
            item { SettingsGroupLabel("歌词设置") }
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.GraphicEq,
                        title = "逐字发光",
                        subtitle = "当前句逐字卡拉OK发光效果（需歌词含逐字时间戳）",
                        trailing = { NeriSwitch(checked = uiState.lyricKaraokeEnabled, onCheckedChange = { viewModel.setLyricKaraokeEnabled(it) }) }
                    )
                    NeriSliderRow(icon = Icons.Outlined.BlurOn, title = "歌词模糊总体强度", subtitle = "${uiState.lyricBlurAmount.toInt()}", value = uiState.lyricBlurAmount, valueRange = 0f..30f, onValueChange = { viewModel.setLyricBlurAmount(it) })
                    NeriSliderRow(icon = Icons.Outlined.BlurOn, title = "当前句模糊", subtitle = "${uiState.lyricBlurCurrent.toInt()}", value = uiState.lyricBlurCurrent, valueRange = 0f..30f, onValueChange = { viewModel.setLyricBlurCurrent(it) })
                    NeriSliderRow(icon = Icons.Outlined.BlurOn, title = "隔1句模糊", subtitle = "${uiState.lyricBlurNear.toInt()}", value = uiState.lyricBlurNear, valueRange = 0f..30f, onValueChange = { viewModel.setLyricBlurNear(it) })
                    NeriSliderRow(icon = Icons.Outlined.BlurOn, title = "隔2句模糊", subtitle = "${uiState.lyricBlurMid.toInt()}", value = uiState.lyricBlurMid, valueRange = 0f..30f, onValueChange = { viewModel.setLyricBlurMid(it) })
                    NeriSliderRow(icon = Icons.Outlined.BlurOn, title = "其余歌词模糊", subtitle = "${uiState.lyricBlurFar.toInt()}", value = uiState.lyricBlurFar, valueRange = 0f..30f, onValueChange = { viewModel.setLyricBlurFar(it) })
                    NeriSliderRow(icon = Icons.Outlined.TextFields, title = "歌词字体大小", subtitle = "${uiState.lyricFontSize.toInt()}sp", value = uiState.lyricFontSize, valueRange = 12f..40f, onValueChange = { viewModel.setLyricFontSize(it) })
                    NeriSliderRow(icon = Icons.Outlined.Opacity, title = "当前歌词不透明度", subtitle = "${(uiState.lyricAlphaCurrent * 100).toInt()}%", value = uiState.lyricAlphaCurrent, valueRange = 0.3f..1f, onValueChange = { viewModel.setLyricAlphaCurrent(it) })
                    NeriSliderRow(icon = Icons.Outlined.Opacity, title = "非当前歌词不透明度", subtitle = "${(uiState.lyricAlphaInactive * 100).toInt()}%", value = uiState.lyricAlphaInactive, valueRange = 0.05f..1f, onValueChange = { viewModel.setLyricAlphaInactive(it) })
                    NeriSliderRow(icon = Icons.Outlined.SwapHoriz, title = "歌词水平位移", subtitle = "${uiState.lyricOffsetX.toInt()}dp", value = uiState.lyricOffsetX, valueRange = -80f..80f, onValueChange = { viewModel.setLyricOffsetX(it) })
                    NeriSliderRow(icon = Icons.Outlined.SwapVert, title = "歌词垂直位移", subtitle = "${uiState.lyricOffsetY.toInt()}dp", value = uiState.lyricOffsetY, valueRange = -200f..200f, onValueChange = { viewModel.setLyricOffsetY(it) })
                    NeriSliderRow(icon = Icons.Outlined.FormatLineSpacing, title = "歌词行间距", subtitle = "${uiState.lyricLineSpacing.toInt()}dp", value = uiState.lyricLineSpacing, valueRange = 2f..48f, onValueChange = { viewModel.setLyricLineSpacing(it) })
                    NeriSliderRow(icon = Icons.Outlined.ZoomIn, title = "当前句放大", subtitle = String.format("%.2fx", uiState.lyricScaleCurrent), value = uiState.lyricScaleCurrent, valueRange = 0.8f..1.5f, onValueChange = { viewModel.setLyricScaleCurrent(it) })
                    NeriSliderRow(icon = Icons.Outlined.ZoomIn, title = "当前句未亮放大", subtitle = String.format("%.2fx", uiState.lyricScaleInactive), value = uiState.lyricScaleInactive, valueRange = 0.8f..1.3f, onValueChange = { viewModel.setLyricScaleInactive(it) })
                    NeriSliderRow(icon = Icons.Outlined.ZoomIn, title = "附近句放大", subtitle = String.format("%.2fx", uiState.lyricScaleNear), value = uiState.lyricScaleNear, valueRange = 0.8f..1.3f, onValueChange = { viewModel.setLyricScaleNear(it) })
                    NeriSliderRow(icon = Icons.Outlined.ViewColumn, title = "歌词最大宽度", subtitle = "${(uiState.lyricMaxWidth * 100).toInt()}%", value = uiState.lyricMaxWidth, valueRange = 0.5f..1.0f, onValueChange = { viewModel.setLyricMaxWidth(it) })
                    NeriGroupDivider()
                    val alignOpts = mapOf("center" to "居中", "left" to "左对齐")
                    NeriSettingRow(
                        icon = Icons.Outlined.FormatAlignLeft,
                        title = "歌词对齐方式",
                        subtitle = alignOpts[uiState.lyricTextAlign] ?: "居中",
                        showChevron = false,
                        onClick = { viewModel.setLyricTextAlign(if (uiState.lyricTextAlign == "center") "left" else "center") }
                    )
                }
            }

            // 动画设置
            item { SettingsGroupLabel("动画设置") }
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.SportsBaseball,
                        title = "启用回弹动画",
                        subtitle = "关闭后所有动画使用线性过渡",
                        trailing = { NeriSwitch(checked = uiState.springEnabled, onCheckedChange = { viewModel.setSpringEnabled(it) }) }
                    )
                    if (uiState.springEnabled) {
                        NeriSliderRow(icon = Icons.Outlined.Timeline, title = "回弹阻尼", subtitle = String.format("%.1f", uiState.springDamping), value = uiState.springDamping, valueRange = 0.3f..2f, onValueChange = { viewModel.setSpringDamping(it) })
                        NeriSliderRow(icon = Icons.Outlined.Tune, title = "回弹刚度", subtitle = String.format("%.0f", uiState.springStiffness), value = uiState.springStiffness, valueRange = 50f..500f, onValueChange = { viewModel.setSpringStiffness(it) })
                        TextButton(
                            onClick = { viewModel.resetSpringAnimationDefaults() },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Filled.Restore, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("恢复动画默认值", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // 外观设置
            item { SettingsGroupLabel("外观设置") }
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.Palette,
                        title = "主题色",
                        subtitle = if (uiState.useDynamicColor) "动态取色" else "自定义",
                        onClick = { showThemeDialog = true }
                    )
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.DarkMode,
                        title = "深色模式",
                        subtitle = when (uiState.themeMode) { ThemeMode.SYSTEM -> "跟随系统"; ThemeMode.LIGHT -> "浅色"; ThemeMode.DARK -> "深色" },
                        showChevron = false,
                        onClick = {
                            when (uiState.themeMode) { ThemeMode.SYSTEM -> viewModel.setThemeMode(ThemeMode.LIGHT); ThemeMode.LIGHT -> viewModel.setThemeMode(ThemeMode.DARK); ThemeMode.DARK -> viewModel.setThemeMode(ThemeMode.SYSTEM) }
                        }
                    )
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.Image,
                        title = "播放器背景图",
                        subtitle = if (uiState.backgroundImagePath.isNotBlank()) "已设置" else "未设置",
                        onClick = { showBgDialog = true }
                    )
                }
            }
        }
    }

    if (showQqLoginSheet) {
        com.bilimusic.ui.screens.qq.QqLoginSheet(
            onDismiss = { showQqLoginSheet = false },
            onLoggedIn = { showQqLoginSheet = false }
        )
    }
    if (showKugouLoginSheet) {
        com.bilimusic.ui.screens.kugou.KugouLoginSheet(
            onDismiss = { showKugouLoginSheet = false },
            onLoggedIn = { showKugouLoginSheet = false }
        )
    }

    if (showPageTransitionDialog) SimpleSelectDialog("页面过渡动画", listOf("slide" to "滑动", "fade" to "淡入淡出", "scale" to "缩放", "default" to "默认"), uiState.pageTransition, onSelect = { viewModel.setPageTransition(it); showPageTransitionDialog = false }, onDismiss = { showPageTransitionDialog = false })
    if (showThemeDialog) ThemeDialog(useDynamicColor = uiState.useDynamicColor, seedColor = uiState.seedColor, onToggleDynamic = { viewModel.setUseDynamicColor(it) }, onSelectColor = { viewModel.setSeedColor(it) }, onDismiss = { showThemeDialog = false })
    if (showBgDialog) BackgroundImageDialog(
        currentPath = uiState.backgroundImagePath,
        currentOpacity = uiState.backgroundImageOpacity,
        currentBlur = uiState.backgroundImageBlur,
        onSelectImage = { bgImagePickerLauncher.launch("image/*") },
        onSetOpacity = { viewModel.setBackgroundImageOpacity(it) },
        onSetBlur = { viewModel.setBackgroundImageBlur(it) },
        onClear = { viewModel.setBackgroundImage("") },
        onDismiss = { showBgDialog = false }
    )
}

// ===== 账号设置 =====
@Composable
private fun AccountPage(uiState: SettingsUiState, viewModel: SettingsViewModel, onBack: () -> Unit) {
    var showCookieDialog by remember { mutableStateOf(false) }
    var showBiliLoginWebView by remember { mutableStateOf(false) }
    var showCaptcha by remember { mutableStateOf(false) }
    var captchaUrl by remember { mutableStateOf("") }
    var captchaPhone by remember { mutableStateOf("") }
    var showFolderSelectDialog by remember { mutableStateOf(false) }
    var showHistoryCountDialog by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            android.widget.Toast.makeText(context, "$it (・∀・)", android.widget.Toast.LENGTH_SHORT).show()
            viewModel.clearError()
        }
    }

    val tokens = LocalNeriDesign.current
    Column(Modifier.fillMaxSize()) {
        SettingsPageHeader(title = "账号设置", onBack = onBack)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = tokens.pageHorizontalPadding, end = tokens.pageHorizontalPadding, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.sectionSpacing)
        ) {
            item { SettingsGroupLabel("账号管理") }
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.AccountCircle,
                        title = "哔哩哔哩账号",
                        subtitle = if (uiState.isLoggedIn) uiState.userInfo?.let { "${it.nickname} (Lv.${it.level})" } ?: "已登录" else "未登录",
                        onClick = { showCookieDialog = true }
                    )
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.MusicNote,
                        title = "网易云音乐",
                        subtitle = if (uiState.netseaseLoggedIn) uiState.neteaseNickname.ifBlank { "已登录" } else "未登录",
                        onClick = { viewModel.showNeteaseLogin() }
                    )

                    if (uiState.netseaseLoggedIn) {
                        NeriGroupDivider()
                        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth()) {
                            if (uiState.neteaseAvatar.isNotBlank()) com.bilimusic.ui.components.BiliAsyncImage(model = uiState.neteaseAvatar, contentDescription = "头像", modifier = Modifier.size(40.dp).clip(CircleShape))
                            else Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) { Icon(Icons.Filled.MusicNote, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) }
                            Spacer(Modifier.width(12.dp))
                            Column { Text(uiState.neteaseNickname, style = MaterialTheme.typography.titleSmall); Text("网易云音乐", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        NeriGroupDivider()
                        var showNeteasePlaylistImport by remember { mutableStateOf(false) }
                        NeriSettingRow(
                            icon = Icons.Outlined.QueueMusic,
                            title = "导入网易云歌单",
                            subtitle = "将网易云歌单导入为本地歌单",
                            onClick = { showNeteasePlaylistImport = true }
                        )
                        if (showNeteasePlaylistImport) NeteasePlaylistImportDialog(onDismiss = { showNeteasePlaylistImport = false }, viewModel = viewModel)
                    }
                }
            }

            if (uiState.isLoggedIn && uiState.userInfo != null) {
                item {
                    NeriGroupCard {
                        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth()) {
                            if (uiState.userInfo!!.avatar.isNotBlank()) com.bilimusic.ui.components.BiliAsyncImage(model = uiState.userInfo!!.avatar, contentDescription = "头像", modifier = Modifier.size(40.dp).clip(CircleShape))
                            Spacer(Modifier.width(12.dp))
                            Column { Text(uiState.userInfo!!.nickname, style = MaterialTheme.typography.titleSmall); Text("UID: ${uiState.userInfo!!.uid}  Lv.${uiState.userInfo!!.level}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
            if (uiState.isLoggedIn) {
                item {
                    NeriGroupCard {
                        NeriSettingRow(
                            icon = Icons.Outlined.Bookmark,
                            title = "导入收藏夹",
                            subtitle = "将哔哩哔哩收藏夹导入为歌单",
                            onClick = { viewModel.loadFavoriteFolders(); showFolderSelectDialog = true }
                        )
                        NeriGroupDivider()
                        NeriSettingRow(
                            icon = Icons.Outlined.History,
                            title = "同步B站播放历史",
                            subtitle = "将哔哩哔哩观看/收听记录导入为本地歌单",
                            onClick = { showHistoryCountDialog = true }
                        )
                        NeriGroupDivider()
                        NeriSettingRow(
                            icon = Icons.AutoMirrored.Outlined.Logout,
                            title = "退出登录",
                            subtitle = "清除Cookie",
                            onClick = { viewModel.logoutBilibili() }
                        )
                    }
                }
            }

            // 导入本地音乐（也放在账号这边，或者也可以放在下载设置）
            item { SettingsGroupLabel("音乐管理") }
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.LibraryMusic,
                        title = "导入本地音乐",
                        subtitle = if (uiState.isImportingLocal) "导入中..." else "扫描设备中的音乐文件",
                        onClick = { viewModel.importLocalMusic() },
                        enabled = !uiState.isImportingLocal
                    )
                }
            }
        }
    }

    if (showCookieDialog) {
        CookieDialog(currentCookie = uiState.bilibiliCookie, onConfirm = { viewModel.loginWithCookie(it); showCookieDialog = false }, onDismiss = { showCookieDialog = false },
            onCaptchaNeeded = { url, phone -> showCookieDialog = false; captchaUrl = url; captchaPhone = phone; showCaptcha = true },
            onWebLogin = { showBiliLoginWebView = true })
    }
    if (showCaptcha) {
        val scope = rememberCoroutineScope()
        SimpleCaptchaWebView(url = captchaUrl, phone = captchaPhone, onDismiss = { showCaptcha = false }, onSmsSent = { showCaptcha = false; scope.launch { val (ok, msg) = com.bilimusic.data.api.BilibiliLoginClient.sendSmsCode(captchaPhone); if (ok) showCookieDialog = true } })
    }
    if (showBiliLoginWebView) BiliLoginWebView(onDismiss = { showBiliLoginWebView = false }, onLoginSuccess = { cookie -> showBiliLoginWebView = false; viewModel.loginWithCookie(cookie) })
    if (showFolderSelectDialog) FolderSelectDialog(folders = uiState.favoriteFolders, isLoading = uiState.isLoadingFolders, onSelect = { viewModel.importFavoriteFolder(it); showFolderSelectDialog = false }, onDismiss = { showFolderSelectDialog = false })
    if (showHistoryCountDialog) {
        var countText by remember { mutableStateOf("200") }
        AlertDialog(
            onDismissRequest = { showHistoryCountDialog = false },
            shape = LocalNeriDesign.current.dialogShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("同步播放历史") },
            text = {
                Column {
                    Text("请输入要同步的记录数量（最多50条/次）", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = countText,
                        onValueChange = { countText = it.filter { c -> c.isDigit() } },
                        label = { Text("数量") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    val count = countText.toIntOrNull() ?: 200
                    viewModel.syncBilibiliHistory(count)
                    showHistoryCountDialog = false
                }) { Text("确定") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showHistoryCountDialog = false }) { Text("取消") }
            }
        )
    }
    if (uiState.showNeteaseLoginDialog) NeteaseLoginDialog(onDismiss = { viewModel.hideNeteaseLogin() }, onLoginSuccess = { viewModel.neteaseLoginWithCookie(it) }, onLogout = { viewModel.logoutNetease() }, isLoggedIn = uiState.netseaseLoggedIn, nickname = uiState.neteaseNickname)
}

// ===== 下载设置 =====
@Composable
private fun DownloadPage(uiState: SettingsUiState, viewModel: SettingsViewModel, onBack: () -> Unit) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { viewModel.setDownloadPath(uri.path?.replace("/tree/primary:", "/storage/emulated/0/") ?: "") }
    }

    val tokens = LocalNeriDesign.current
    Column(Modifier.fillMaxSize()) {
        SettingsPageHeader(title = "下载设置", onBack = onBack)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = tokens.pageHorizontalPadding, end = tokens.pageHorizontalPadding, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.sectionSpacing)
        ) {
            item { SettingsGroupLabel("下载设置") }
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.Folder,
                        title = "下载位置",
                        subtitle = uiState.downloadPath.ifBlank { "Music/BiliMusic" },
                        onClick = { launcher.launch(null) }
                    )
                    if (uiState.downloadPath.isNotBlank()) {
                        NeriGroupDivider()
                        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(uiState.downloadPath, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            TextButton(onClick = { viewModel.setDownloadPath("") }) { Text("恢复默认", style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                    NeriSliderRow(
                        icon = Icons.Outlined.Speed,
                        title = "下载线程数",
                        subtitle = "${uiState.downloadThreadCount}",
                        value = uiState.downloadThreadCount.toFloat(),
                        valueRange = 1f..5f,
                        onValueChange = { viewModel.setDownloadThreadCount(it.toInt()) }
                    )
                }
            }
            item { SettingsGroupLabel("自动缓存") }
            item {
                var countText by remember { mutableStateOf(uiState.cacheCount.toString()) }
                var showCacheList by remember { mutableStateOf(false) }
                var showClearConfirm by remember { mutableStateOf(false) }

                NeriGroupCard {
                    ListItem(
                        headlineContent = { Text("最大缓存数量", style = MaterialTheme.typography.bodyLarge) },
                        supportingContent = { Text(if (uiState.cacheCount == 0) "关闭" else "${uiState.cacheCount} 首", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        leadingContent = { SettingsIconBadge(Icons.Outlined.Cached) },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = countText,
                                    onValueChange = { v -> countText = v.filter { it.isDigit() } },
                                    singleLine = true,
                                    modifier = Modifier.width(80.dp),
                                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                                )
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = {
                                    val v = countText.toIntOrNull() ?: uiState.cacheCount
                                    viewModel.setCacheCount(v.coerceIn(0, 9999))
                                    countText = v.coerceIn(0, 9999).toString()
                                }) { Text("确定") }
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                    )

                    // 缓存列表
                    val sizeText = when {
                        uiState.cacheTotalSize >= 1024*1024 -> String.format("%.1f MB", uiState.cacheTotalSize / (1024.0 * 1024.0))
                        uiState.cacheTotalSize >= 1024 -> String.format("%.1f KB", uiState.cacheTotalSize / 1024.0)
                        uiState.cacheTotalSize > 0 -> "${uiState.cacheTotalSize} B"
                        else -> "无缓存"
                    }
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.Storage,
                        title = "缓存列表",
                        subtitle = "${uiState.cachedSongs.size} 首 · $sizeText",
                        onClick = {
                            viewModel.loadCacheList()
                            showCacheList = true
                        }
                    )
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.Delete,
                        title = "清除所有缓存",
                        subtitle = "仅清除自动缓存，不影响手动下载",
                        onClick = { showClearConfirm = true }
                    )

                    // 清除确认
                    if (showClearConfirm) {
                        AlertDialog(
                            onDismissRequest = { showClearConfirm = false },
                            shape = LocalNeriDesign.current.dialogShape,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            title = { Text("清除缓存") },
                            text = { Text("确定要删除所有自动缓存的音频文件吗？手动下载的文件不受影响。") },
                            confirmButton = {
                                TextButton(onClick = { viewModel.clearCache(); showClearConfirm = false }) { Text("确定", color = MaterialTheme.colorScheme.error) }
                            },
                            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text("取消") } }
                        )
                    }

                    // 缓存列表弹窗
                    if (showCacheList) {
                        AlertDialog(
                            onDismissRequest = { showCacheList = false },
                            shape = LocalNeriDesign.current.dialogShape,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            title = {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("缓存列表 (${uiState.cachedSongs.size} 首)")
                                    Text(sizeText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            text = {
                                if (uiState.cachedSongs.isEmpty()) {
                                    Text("暂无缓存", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } else {
                                    LazyColumn(Modifier.heightIn(max = 400.dp)) {
                                        items(uiState.cachedSongs.size, key = { uiState.cachedSongs[it].songId }) { i ->
                                            val cs = uiState.cachedSongs[i]
                                            ListItem(
                                                headlineContent = { Text(cs.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                                supportingContent = {
                                                    val fsize = java.io.File(cs.url ?: "").let { f ->
                                                        if (f.exists()) {
                                                            when {
                                                                f.length() >= 1024*1024 -> String.format("%.1f MB", f.length() / (1024.0 * 1024.0))
                                                                f.length() >= 1024 -> String.format("%.1f KB", f.length() / 1024.0)
                                                                else -> "${f.length()} B"
                                                            }
                                                        } else "已删除"
                                                    }
                                                    Text("${cs.artist} · $fsize", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                },
                                                leadingContent = {
                                                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                                },
                                                trailingContent = {
                                                    IconButton(onClick = { viewModel.deleteCachedSong(cs.songId, cs.url) }) {
                                                        Icon(Icons.Outlined.Delete, "删除", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                                    }
                                                },
                                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                                modifier = Modifier.clickable { viewModel.playCachedSong(i) }
                                            )
                                        }
                                    }
                                }
                            },
                            confirmButton = { TextButton(onClick = { showCacheList = false }) { Text("关闭") } },
                            dismissButton = if (uiState.cachedSongs.isNotEmpty()) {
                                {
                                    var confirmDeleteAll by remember { mutableStateOf(false) }
                                    if (confirmDeleteAll) {
                                        Text("确定清除全部？", color = MaterialTheme.colorScheme.error)
                                        TextButton(onClick = { viewModel.clearCache(); showCacheList = false }) { Text("确定") }
                                    } else {
                                        TextButton(onClick = { confirmDeleteAll = true }) { Text("一键清除", color = MaterialTheme.colorScheme.error) }
                                        TextButton(onClick = { showCacheList = false }) { Text("关闭") }
                                    }
                                }
                            } else {
                                null
                            }
                        )
                    }
                }
            }
        }
    }
}

// ===== 搜索设置 =====
@Composable
private fun SearchPage(uiState: SettingsUiState, viewModel: SettingsViewModel, onBack: () -> Unit) {
    var showSearchSortDialog by remember { mutableStateOf(false) }

    val tokens = LocalNeriDesign.current
    Column(Modifier.fillMaxSize()) {
        SettingsPageHeader(title = "搜索设置", onBack = onBack)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = tokens.pageHorizontalPadding, end = tokens.pageHorizontalPadding, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.sectionSpacing)
        ) {
            item { SettingsGroupLabel("搜索") }
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.Sort,
                        title = "排序方式",
                        subtitle = searchSortDisplay(uiState.searchSort),
                        onClick = { showSearchSortDialog = true }
                    )
                }
            }
            item { SettingsGroupLabel("搜索筛选") }
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.FilterList,
                        title = "过滤超长视频",
                        subtitle = "默认隐藏10分钟以上的视频",
                        trailing = { NeriSwitch(checked = uiState.filterLongVideos, onCheckedChange = { viewModel.setFilterLongVideos(it) }) }
                    )
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.Loop,
                        title = "过滤\"循环\"标题",
                        subtitle = "默认隐藏标题含\"循环\"的视频",
                        trailing = { NeriSwitch(checked = uiState.filterLoopTitle, onCheckedChange = { viewModel.setFilterLoopTitle(it) }) }
                    )
                    NeriGroupDivider()
                    var showKwDialog by remember { mutableStateOf(false) }
                    var kwText by remember { mutableStateOf(uiState.filterKeywords) }
                    NeriSettingRow(
                        icon = Icons.Outlined.Block,
                        title = "自定义过滤词",
                        subtitle = if (uiState.filterKeywords.isBlank()) "点击设置，用|分隔多个词" else uiState.filterKeywords,
                        onClick = { kwText = uiState.filterKeywords; showKwDialog = true }
                    )
                    if (showKwDialog) AlertDialog(
                        onDismissRequest = { showKwDialog = false },
                        shape = LocalNeriDesign.current.dialogShape,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        title = { Text("自定义过滤词") },
                        text = { OutlinedTextField(value = kwText, onValueChange = { kwText = it }, label = { Text("过滤词（|分隔）") }, modifier = Modifier.fillMaxWidth()) },
                        confirmButton = { TextButton(onClick = { viewModel.setFilterKeywords(kwText); showKwDialog = false }) { Text("确定") } },
                        dismissButton = { TextButton(onClick = { showKwDialog = false }) { Text("取消") } }
                    )
                }
            }
        }
    }

    if (showSearchSortDialog) SimpleSelectDialog("排序方式", listOf("totalrank" to "综合", "click" to "播放量", "stow" to "收藏数", "dm" to "弹幕数", "pubdate" to "发布日期"), uiState.searchSort, onSelect = { viewModel.setSearchSort(it); showSearchSortDialog = false }, onDismiss = { showSearchSortDialog = false })
}

// ===== 定时关闭 =====
@Composable
private fun SleepTimerPage(uiState: SettingsUiState, viewModel: SettingsViewModel, onBack: () -> Unit) {
    var showTimerDialog by remember { mutableStateOf(false) }

    val tokens = LocalNeriDesign.current
    Column(Modifier.fillMaxSize()) {
        SettingsPageHeader(title = "定时关闭", onBack = onBack)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = tokens.pageHorizontalPadding, end = tokens.pageHorizontalPadding, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.sectionSpacing)
        ) {
            item { SettingsGroupLabel("定时关闭") }
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.Timer,
                        title = "定时关闭",
                        subtitle = if (uiState.isTimerActive) { val m = uiState.sleepTimerRemaining / 60000; val s = (uiState.sleepTimerRemaining % 60000) / 1000; "剩余 ${String.format("%02d:%02d", m, s)}" } else "关闭",
                        onClick = { showTimerDialog = true }
                    )
                }
            }
        }
    }

    if (showTimerDialog) TimerDialog(onSelect = { viewModel.setSleepTimer(it); showTimerDialog = false }, onClear = { viewModel.clearSleepTimer(); showTimerDialog = false }, onDismiss = { showTimerDialog = false })
}

// ===== 关于 =====
@Composable
private fun AboutPage(uiState: SettingsUiState, viewModel: SettingsViewModel, onBack: () -> Unit) {
    var showAboutDialog by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current

    val tokens = LocalNeriDesign.current
    Column(Modifier.fillMaxSize()) {
        SettingsPageHeader(title = "关于", onBack = onBack)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = tokens.pageHorizontalPadding, end = tokens.pageHorizontalPadding, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.sectionSpacing)
        ) {
            item { SettingsGroupLabel("关于") }
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.Info,
                        title = "关于 BiliMusic",
                        subtitle = "v2.0.0",
                        onClick = { showAboutDialog = true }
                    )
                }
            }

            // 更新
            item { SettingsGroupLabel("更新") }
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.Update,
                        title = "启动时检查更新",
                        subtitle = "启动应用后自动检查新版本",
                        trailing = { NeriSwitch(checked = uiState.updateCheckOnStart, onCheckedChange = { viewModel.setUpdateCheckOnStart(it) }) }
                    )
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.Refresh,
                        title = "立即检查更新",
                        subtitle = "检查 GitHub 上的最新版本",
                        onClick = { viewModel.checkUpdate(manual = true) }
                    )
                }
            }

            // 伪装图标
            item { SettingsGroupLabel("伪装图标") }
            item {
                NeriGroupCard {
                    val disguiseOptions = listOf(
                        DisguiseIds.DEFAULT to "默认图标",
                        DisguiseIds.CALCULATOR to "计算器",
                        DisguiseIds.NOTEBOOK to "记事本",
                        DisguiseIds.WEATHER to "天气"
                    )
                    disguiseOptions.forEachIndexed { index, (id, label) ->
                        if (index > 0) NeriGroupDivider()
                        NeriSettingRow(
                            icon = Icons.Outlined.Apps,
                            title = label,
                            subtitle = if (uiState.disguiseAlias == id) "当前使用（切换后可能需重启桌面图标）" else null,
                            onClick = { viewModel.setDisguise(id) }
                        )
                    }
                }
            }
        }
    }

    UpdateDialog(
        state = uiState.updateDialog,
        onDismiss = { viewModel.dismissUpdateDialog() },
        onRetry = { viewModel.checkUpdate(manual = true) },
        onSkip = { viewModel.skipUpdateVersion() },
        onInstall = { viewModel.downloadUpdate() }
    )

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            shape = LocalNeriDesign.current.dialogShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = { Icon(Icons.Outlined.MusicNote, null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("关于 BiliMusic") },
            text = {
                Column {
                    Text(
                        "BiliMusic 是一款专注于音频播放的第三方客户端，支持哔哩哔哩与网易云音乐双平台音源搜索与播放。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "功能特色：歌单管理、倍速/音调调节、均衡器、定时关闭、自动缓存、歌词显示、本地音乐导入、背景图自定义等。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                try {
                                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                        data = android.net.Uri.parse("bilibili://space/${88981336}")
                                        setPackage("tv.danmaku.bili")
                                    }
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                    try {
                                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                            data = android.net.Uri.parse("https://space.bilibili.com/${88981336}")
                                        })
                                    } catch (_: Exception) {}
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("作者B站主页")
                        }
                        OutlinedButton(
                            onClick = { /* TODO: GitHub 链接 */ },
                            modifier = Modifier.weight(1f),
                            enabled = false
                        ) {
                            Text("GitHub项目主页")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) { Text("关闭") }
            }
        )
    }
}

// ==================== Shared Dialogs & Components ====================

@Composable
private fun NeteasePlaylistImportDialog(onDismiss: () -> Unit, viewModel: SettingsViewModel) {
    var playlists by remember { mutableStateOf<List<com.bilimusic.data.api.netease.NeteasePlaylist>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        try {
            val resp = withContext(Dispatchers.IO) { NeteaseApiClient.getUserPlaylists(0) }
            playlists = withContext(Dispatchers.IO) { com.bilimusic.data.api.netease.NeteaseSongParser.parsePlaylists(resp) }
        } catch (_: Exception) {}
        isLoading = false
    }

    AlertDialog(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.dialogShape, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, title = { Text("导入网易云歌单") }, text = {
        if (isLoading) Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
        else if (playlists.isEmpty()) Text("没有找到歌单")
        else LazyColumn(Modifier.heightIn(max = 300.dp)) {
            items(playlists) { pl ->
                ListItem(headlineContent = { Text(pl.name) }, supportingContent = { Text("${pl.songCount} 首") },
                    leadingContent = { if (pl.coverUrl != null) com.bilimusic.ui.components.BiliAsyncImage(model = pl.coverUrl, contentDescription = "封面", modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.small), contentScale = ContentScale.Crop) else Icon(Icons.Filled.QueueMusic, null) },
                    modifier = Modifier.clickable { onDismiss(); viewModel.importNeteasePlaylist(pl.id) })
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
fun NeteaseLoginDialog(onDismiss: () -> Unit, onLoginSuccess: (String) -> Unit, onLogout: () -> Unit, isLoggedIn: Boolean, nickname: String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == -1) { val cookieJson = result.data?.getStringExtra(com.bilimusic.ui.screens.netease.NeteaseWebLoginActivity.RESULT_COOKIE); if (cookieJson != null) onLoginSuccess(cookieJson) }
    }

    if (isLoggedIn) {
        AlertDialog(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.dialogShape, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, title = { Text("网易云音乐") }, text = { Column { Text("已登录: $nickname"); Spacer(Modifier.height(12.dp)); Button(onClick = onLogout, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Icon(Icons.AutoMirrored.Filled.Logout, null); Spacer(Modifier.width(8.dp)); Text("退出登录") } } }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
    } else {
        var loginTab by remember { mutableIntStateOf(0) }; var phone by remember { mutableStateOf("") }; var password by remember { mutableStateOf("") }; var captcha by remember { mutableStateOf("") }; var countdown by remember { mutableIntStateOf(0) }; var isLoggingIn by remember { mutableStateOf(false) }
        LaunchedEffect(countdown) { if (countdown > 0) { kotlinx.coroutines.delay(1000); countdown-- } }
        AlertDialog(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.dialogShape, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, title = { Text("登录网易云音乐") }, text = {
            Column {
                TabRow(selectedTabIndex = loginTab) { Tab(selected = loginTab == 0, onClick = { loginTab = 0 }, text = { Text("验证码") }); Tab(selected = loginTab == 1, onClick = { loginTab = 1 }, text = { Text("密码") }); Tab(selected = loginTab == 2, onClick = { loginTab = 2 }, text = { Text("网页") }) }
                Spacer(Modifier.height(12.dp))
                when (loginTab) {
                    0 -> {
                        OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("手机号") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth()) {
                            OutlinedTextField(value = captcha, onValueChange = { captcha = it }, label = { Text("验证码") }, singleLine = true, modifier = Modifier.weight(1f)); Spacer(Modifier.width(8.dp))
                            Button(onClick = { scope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.bilimusic.data.api.netease.NeteaseApiClient.sendCaptcha(phone) }; countdown = 60 } }, enabled = phone.isNotBlank() && countdown == 0, modifier = Modifier.height(56.dp)) { Text(if (countdown > 0) "${countdown}s" else "发送") }
                        }
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { isLoggingIn = true; scope.launch { try { val resp = withContext(Dispatchers.IO) { com.bilimusic.data.api.netease.NeteaseApiClient.loginByCaptcha(phone, captcha) }; val code = org.json.JSONObject(resp).optInt("code"); if (code == 200) { val cookies = com.bilimusic.data.api.netease.NeteaseApiClient.getCookies(); onLoginSuccess(org.json.JSONObject(cookies as Map<*, *>).toString()) } else android.widget.Toast.makeText(context, "${org.json.JSONObject(resp).optString("message", "登录失败")} (｡ŏ﹏ŏ)", android.widget.Toast.LENGTH_SHORT).show() } catch (e: Exception) { android.widget.Toast.makeText(context, "${e.message} (｡ŏ﹏ŏ)", android.widget.Toast.LENGTH_SHORT).show() }; isLoggingIn = false } }, enabled = !isLoggingIn, modifier = Modifier.fillMaxWidth()) { if (isLoggingIn) LoadingIndicator(Modifier.size(24.dp)) else Text("登录") }
                    }
                    1 -> {
                        OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("手机号") }, singleLine = true, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp))
                        OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("密码") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(12.dp))
                        Button(onClick = { isLoggingIn = true; scope.launch { try { val resp = withContext(Dispatchers.IO) { com.bilimusic.data.api.netease.NeteaseApiClient.loginByPhone(phone, password) }; val code = org.json.JSONObject(resp).optInt("code"); if (code == 200) { val cookies = com.bilimusic.data.api.netease.NeteaseApiClient.getCookies(); onLoginSuccess(org.json.JSONObject(cookies as Map<*, *>).toString()) } else { val msg = org.json.JSONObject(resp).optString("message", ""); android.widget.Toast.makeText(context, if (msg.contains("确认")) "需要安全验证，请使用验证码或网页登录 (｡ŏ﹏ŏ)" else "${msg.ifBlank { "登录失败($code)" }} (｡ŏ﹏ŏ)", android.widget.Toast.LENGTH_LONG).show() } } catch (e: Exception) { android.widget.Toast.makeText(context, "${e.message} (｡ŏ﹏ŏ)", android.widget.Toast.LENGTH_SHORT).show() }; isLoggingIn = false } }, enabled = !isLoggingIn, modifier = Modifier.fillMaxWidth()) { if (isLoggingIn) LoadingIndicator(Modifier.size(24.dp)) else Text("登录") }
                    }
                    2 -> { Text("打开浏览器登录网易云音乐", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(12.dp)); Button(onClick = { val intent = android.content.Intent(context, com.bilimusic.ui.screens.netease.NeteaseWebLoginActivity::class.java); launcher.launch(intent) }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Filled.Language, null); Spacer(Modifier.width(8.dp)); Text("打开网页扫码登录") } }
                }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
    }
}

// ---- Settings Components（Clean 化）----

/** 个性形状图标徽章：primary 12% 淡染圆底 + primary 图标（仅旧 ListItem 行内使用） */
@Composable
private fun SettingsIconBadge(icon: ImageVector, enabled: Boolean = true) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

/** 分组标题：labelLarge onSurfaceVariant */
@Composable
private fun SettingsGroupLabel(title: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp)
    ) {
        Text(text = title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 子页面顶部：玻璃圆钮返回 + 大标题 */
@Composable
private fun SettingsPageHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = LocalNeriDesign.current.pageHorizontalPadding, end = LocalNeriDesign.current.pageHorizontalPadding, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NeriGlassIconButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "返回",
            onClick = onBack,
            size = 40.dp,
            iconSize = 20.dp
        )
        Spacer(Modifier.width(12.dp))
        NeriLargeTitle(title)
    }
}

/** Clean 滑块行：图标徽章 + 标题/副标题在上，滑块在下；primary 轨道/拇指，onSurface 12% 未激活轨道 */
@Composable
private fun NeriSliderRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChange: (Float) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.padding(start = 38.dp, end = 8.dp, top = 6.dp),
            colors = SliderDefaults.colors(
                thumbColor = colors.primary,
                activeTrackColor = colors.primary,
                inactiveTrackColor = colors.onSurface.copy(alpha = 0.12f)
            )
        )
    }
}

// ---- Dialogs ----

@Composable
fun CookieDialog(currentCookie: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit, onCaptchaNeeded: ((String, String) -> Unit)? = null, onWebLogin: (() -> Unit)? = null) {
    var selectedTab by remember { mutableIntStateOf(0) }; val tabs = listOf("扫码", "短信"); val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf("") }; var password by remember { mutableStateOf("") }; var phone by remember { mutableStateOf("") }; var smsCode by remember { mutableStateOf("") }; var smsCaptchaKey by remember { mutableStateOf("") }; var smsCountdown by remember { mutableIntStateOf(0) }; var smsMsg by remember { mutableStateOf("") }; var smsLoading by remember { mutableStateOf(false) }
    var showQR by remember { mutableStateOf(false) }; var showGeetest by remember { mutableStateOf(false) }; var captchaUrl by remember { mutableStateOf("") }; var geetestGt by remember { mutableStateOf("") }; var geetestChallenge by remember { mutableStateOf("") }; var geetestToken by remember { mutableStateOf("") }

    LaunchedEffect(smsCountdown) { if (smsCountdown > 0) { kotlinx.coroutines.delay(1000); smsCountdown-- } }
    if (showQR) { QRLoginDialog(onDismiss = { showQR = false }, onLoginSuccess = { cookie -> onConfirm(cookie) }); return }
    if (showGeetest) { PiliPlusGeetestDialog(gt = geetestGt, challenge = geetestChallenge, onDismiss = { showGeetest = false; smsMsg = "已取消" }, onSuccess = { gc, gv, gs -> showGeetest = false; scope.launch { smsLoading = true; smsMsg = "正在发送..."; val (ok, msg) = com.bilimusic.data.api.BilibiliLoginClient.sendSmsWithGeetest(phone, geetestToken, gc, gv, gs); if (ok) { smsCaptchaKey = msg; smsCountdown = 60; smsMsg = "已发送" } else smsMsg = msg; smsLoading = false } }); return }

    AlertDialog(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.dialogShape, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, icon = { Icon(Icons.Outlined.AccountCircle, null) }, title = { Text("哔哩哔哩账号登录") }, text = {
        Column {
            TabRow(selectedTabIndex = selectedTab) { tabs.forEachIndexed { i, t -> Tab(selected = selectedTab == i, onClick = { selectedTab = i }, text = { Text(t) }) } }; Spacer(Modifier.height(12.dp))
            when (selectedTab) {
                0 -> {
                    val context = androidx.compose.ui.platform.LocalContext.current; val vm: SettingsViewModel = hiltViewModel(); val state by vm.uiState.collectAsState()
                    LaunchedEffect(Unit) { vm.startQRLogin() }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = { try { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply { data = android.net.Uri.parse("bilibili://browser?url=${java.net.URLEncoder.encode(state.qrCodeUrl ?: "", "UTF-8")}"); setPackage("tv.danmaku.bili") }) } catch (_: Exception) {} }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Filled.OpenInBrowser, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("打开哔哩哔哩App登录") }
                        Spacer(Modifier.height(12.dp))
                        if (state.qrCodeBitmap != null) Image(bitmap = state.qrCodeBitmap!!.asImageBitmap(), contentDescription = "QR", modifier = Modifier.size(180.dp)) else Box(Modifier.size(180.dp), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(64.dp)) }
                        Text(state.qrCodeMessage.ifBlank { "获取二维码..." }, style = MaterialTheme.typography.bodySmall)
                    }
                }
                1 -> { Button(onClick = { onDismiss(); onWebLogin?.invoke() }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Filled.Language, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("打开哔哩哔哩网页登录") } }
            }
        }
    }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

@Composable
fun BiliLoginWebView(onDismiss: () -> Unit, onLoginSuccess: (String) -> Unit) {
    var loading by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "关闭") }; Text("哔哩哔哩登录", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { val cookies = android.webkit.CookieManager.getInstance().getCookie("https://passport.bilibili.com") ?: ""; if (cookies.contains("SESSDATA")) onLoginSuccess(cookies) }) { Text("已登录") }
            }
            if (loading) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            AndroidView(factory = { ctx -> android.webkit.WebView(ctx).apply { settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.userAgentString = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"; webViewClient = object : android.webkit.WebViewClient() { override fun onPageFinished(v: android.webkit.WebView?, u: String?) { loading = false; if (android.webkit.CookieManager.getInstance().getCookie("https://passport.bilibili.com")?.contains("SESSDATA") == true) onLoginSuccess(android.webkit.CookieManager.getInstance().getCookie("https://passport.bilibili.com") ?: "") } }; loadUrl("https://passport.bilibili.com/login?goto=https%3A%2F%2Fwww.bilibili.com%2F") } }, modifier = Modifier.weight(1f).fillMaxWidth())
        }
    }
}

private fun searchSortDisplay(sort: String) = when(sort) { "click"->"播放量"; "stow"->"收藏数"; "dm"->"弹幕数"; "pubdate"->"发布日期"; else->"综合" }

@Composable
fun SimpleCaptchaWebView(url: String, phone: String, onDismiss: () -> Unit, onSmsSent: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(0.5f)).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = {})) {
        Column(Modifier.fillMaxSize().padding(32.dp).align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("请完成滑块验证", color = Color.White, style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(8.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) { AndroidView(factory = { ctx -> android.webkit.WebView(ctx).apply { settings.javaScriptEnabled = true; settings.domStorageEnabled = true; addJavascriptInterface(object { @android.webkit.JavascriptInterface fun onSmsResult(jsonStr: String) { try { val json = org.json.JSONObject(jsonStr); if (json.optInt("code", -1) == 0) (context as? android.app.Activity)?.runOnUiThread { onSmsSent() } } catch (_: Exception) {} } }, "SmsBridge"); webViewClient = object : android.webkit.WebViewClient() {}; loadUrl(url) } }, modifier = Modifier.fillMaxSize()) }
            Spacer(Modifier.height(8.dp)); Button(onClick = { onSmsSent() }, modifier = Modifier.fillMaxWidth()) { Text("验证完成，发短信") }
        }
        IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)) { Icon(Icons.Filled.Close, "关闭", tint = Color.White, modifier = Modifier.size(28.dp)) }
    }
}

@Composable
private fun PiliPlusGeetestDialog(gt: String, challenge: String, onDismiss: () -> Unit, onSuccess: (gc: String, gv: String, gs: String) -> Unit) {
    var jsCode by remember { mutableStateOf("") }; var jsUrl by remember { mutableStateOf("https://static.geetest.com/static/js/fullpage.9.2.0-guwyxh.js") }; var isLoading by remember { mutableStateOf(true) }
    LaunchedEffect(gt) {
        withContext(Dispatchers.IO) {
            try { val client = com.bilimusic.data.api.BilibiliApiClient.sharedClient(); val resp = client.newCall(okhttp3.Request.Builder().url("https://api.geetest.com/gettype.php?gt=$gt").addHeader("User-Agent", "Mozilla/5.0").build()).execute(); val body = resp.body?.string() ?: ""; if (body.contains("\"status\":\"success\"")) { val jsonStr = body.substringAfter("(").substringBeforeLast(")"); val json = org.json.JSONObject(jsonStr); val data = json.getJSONObject("data"); jsUrl = "https://static.geetest.com/static/js/fullpage.0.0.0.js"; data.put("gt", gt); data.put("challenge", challenge); data.put("offline", false); data.put("new_captcha", true); data.put("product", "bind"); data.put("width", "100%"); data.put("https", true); data.put("protocol", "https://"); jsCode = "new Geetest($data).onSuccess(function(){R('success',this.getValidate())}).onError(function(e){R('error',e)}).onClose(function(){R('close',{})});this.onReady(function(){this.verify()})" } } catch (_: Exception) {}
        }; isLoading = false
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(0.5f)).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = {})) {
        if (isLoading) LoadingIndicator(Modifier.align(Alignment.Center).size(48.dp))
        else AndroidView(factory = { ctx -> android.webkit.WebView(ctx).apply { settings.javaScriptEnabled = true; addJavascriptInterface(object { @android.webkit.JavascriptInterface fun onResult(jsonStr: String) { try { val j = org.json.JSONObject(jsonStr); if (j.optString("geetest_validate", "").isNotBlank()) (context as? android.app.Activity)?.runOnUiThread { onSuccess(j.optString("geetest_challenge", challenge), j.optString("geetest_validate", ""), j.optString("geetest_seccode", "")) } } catch (_: Exception) {} } }, "GeetestBridge"); webViewClient = object : android.webkit.WebViewClient() { override fun onPageFinished(v: android.webkit.WebView?, u: String?) { v?.evaluateJavascript(jsCode, null) } }; loadDataWithBaseURL(null, "<!DOCTYPE html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1,maximum-scale=1\"><script src=\"$jsUrl\"></script></head><body style=\"margin:0;padding:0\"><script>function R(type,data){if(type==='success')GeetestBridge.onResult(JSON.stringify(data));}</script></body></html>", "text/html", "UTF-8", null) } }, modifier = Modifier.fillMaxSize().padding(32.dp).align(Alignment.Center))
        IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)) { Icon(Icons.Filled.Close, "关闭", tint = Color.White, modifier = Modifier.size(28.dp)) }
    }
}

@Composable
private fun GeetestWebView(url: String, onDismiss: () -> Unit, onVerified: () -> Unit) {
    var loading by remember { mutableStateOf(true) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("请完成滑块验证") }, shape = LocalNeriDesign.current.dialogShape, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, text = { Box(Modifier.fillMaxWidth().height(300.dp)) { if (loading) LoadingIndicator(Modifier.align(Alignment.Center)); AndroidView(factory = { ctx -> android.webkit.WebView(ctx).apply { settings.javaScriptEnabled = true; settings.domStorageEnabled = true; webViewClient = object : android.webkit.WebViewClient() { override fun onPageFinished(v: android.webkit.WebView?, u: String?) { loading = false } }; loadUrl(url) } }, modifier = Modifier.fillMaxSize()) } }, confirmButton = { TextButton(onClick = onVerified) { Text("验证完成") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
private fun QRLoginDialog(onDismiss: () -> Unit, onLoginSuccess: (String) -> Unit) {
    val vm: SettingsViewModel = hiltViewModel(); val state by vm.uiState.collectAsState()
    LaunchedEffect(Unit) { vm.startQRLogin() }
    LaunchedEffect(state.isQrPolling) { if (!state.isQrPolling && state.qrCodeMessage == "登录成功！") { val cookie = state.bilibiliCookie; if (cookie.isNotBlank()) onLoginSuccess(cookie) } }
    AlertDialog(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.dialogShape, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, title = { Text("扫码登录") }, text = {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            if (state.qrCodeBitmap != null) Image(bitmap = state.qrCodeBitmap!!.asImageBitmap(), contentDescription = "QR Code", modifier = Modifier.size(256.dp))
            else Box(Modifier.size(256.dp), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(64.dp)) }
            Text(state.qrCodeMessage.ifBlank { "获取二维码中..." }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
private fun TimerDialog(onSelect: (Long) -> Unit, onClear: () -> Unit, onDismiss: () -> Unit) {
    val timerOptions = listOf(15L*60*1000 to "15分钟", 30L*60*1000 to "30分钟", 45L*60*1000 to "45分钟", 60L*60*1000 to "60分钟", 90L*60*1000 to "90分钟", 120L*60*1000 to "120分钟")
    var showCustomDialog by remember { mutableStateOf(false) }; var customMins by remember { mutableStateOf("") }
    if (showCustomDialog) AlertDialog(onDismissRequest = { showCustomDialog = false }, shape = LocalNeriDesign.current.dialogShape, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, title = { Text("自定义时间") }, text = { OutlinedTextField(value = customMins, onValueChange = { customMins = it.filter { c -> c.isDigit() } }, label = { Text("分钟") }, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth()) }, confirmButton = { TextButton(onClick = { val mins = customMins.toLongOrNull(); if (mins != null && mins > 0) { onSelect(mins * 60 * 1000); showCustomDialog = false } }) { Text("确定") } }, dismissButton = { TextButton(onClick = { showCustomDialog = false }) { Text("取消") } })
    AlertDialog(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.dialogShape, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, title = { Text("定时关闭") }, text = {
        Column {
            TextButton(onClick = onClear, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Filled.Close, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("关闭定时", Modifier.weight(1f)) }; HorizontalDivider()
            timerOptions.forEach { (millis, label) -> TextButton(onClick = { onSelect(millis) }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Filled.Timer, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(label, Modifier.weight(1f)) } }; HorizontalDivider()
            TextButton(onClick = { showCustomDialog = true }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Filled.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("自定义…", Modifier.weight(1f)) }
        }
    }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
private fun ThemeDialog(useDynamicColor: Boolean, seedColor: Int, onToggleDynamic: (Boolean) -> Unit, onSelectColor: (Int) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val presetColors = listOf(0xFF6750A4.toInt() to "默认紫", 0xFFE91E63.toInt() to "粉色", 0xFFFF5722.toInt() to "橙色", 0xFFFFEB3B.toInt() to "黄色", 0xFF4CAF50.toInt() to "绿色", 0xFF2196F3.toInt() to "蓝色", 0xFF00BCD4.toInt() to "青色", 0xFF9C27B0.toInt() to "紫色", 0xFF607D8B.toInt() to "灰蓝", 0xFF000000.toInt() to "黑白")
    AlertDialog(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.dialogShape, containerColor = colors.surfaceContainerHigh, title = { Text("主题色设置") }, text = {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) { Text("动态取色（壁纸）", modifier = Modifier.weight(1f)); NeriSwitch(checked = useDynamicColor, onCheckedChange = onToggleDynamic) }
            Spacer(Modifier.height(16.dp))
            if (!useDynamicColor) {
                Text("选择主题色", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant); Spacer(Modifier.height(8.dp))
                presetColors.chunked(5).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        row.forEach { (color, _) ->
                            val selected = color == seedColor
                            Box(
                                Modifier.size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color(color))
                                    .then(
                                        if (selected) Modifier.border(2.dp, colors.primary, CircleShape)
                                        else Modifier.border(2.dp, Color.Transparent, CircleShape)
                                    )
                                    .clickable { onSelectColor(color) },
                                contentAlignment = Alignment.Center
                            ) {}
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } })
}

@Composable
private fun SimpleSelectDialog(title: String, options: List<Pair<String, String>>, current: String, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.dialogShape, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, title = { Text(title) }, text = { Column { options.forEach { (value, label) -> Row(Modifier.fillMaxWidth().clickable { onSelect(value) }.padding(vertical = 12.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(selected = current == value, onClick = { onSelect(value) }); Spacer(Modifier.width(12.dp)); Text(label, style = MaterialTheme.typography.bodyLarge) } } } }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
private fun ProgressStyleDialog(currentStyle: ProgressBarStyle, onSelect: (ProgressBarStyle) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.dialogShape, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, title = { Text("进度条样式") }, text = { Column { ProgressBarStyle.values().forEach { style -> Row(Modifier.fillMaxWidth().clickable { onSelect(style) }.padding(vertical = 12.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(selected = style == currentStyle, onClick = { onSelect(style) }); Spacer(Modifier.width(12.dp)); Text(style.displayName) } } } }, confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
private fun FolderSelectDialog(folders: List<BilibiliFavoriteFolder>, isLoading: Boolean, onSelect: (Long) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.dialogShape, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, title = { Text("选择收藏夹") }, text = { if (isLoading) Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } else if (folders.isEmpty()) Text("未找到收藏夹") else LazyColumn { items(folders) { folder -> ListItem(headlineContent = { Text(folder.title) }, supportingContent = { Text("${folder.songCount} 个视频") }, modifier = Modifier.clickable { onSelect(folder.id) }) } } }, confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

// ===== 备份与恢复 =====
@Composable
private fun BackupRestorePage(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val backupCreateLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) viewModel.backupData(uri)
    }
    val backupRestoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (uri != null) viewModel.restoreData(uri)
    }

    val tokens = LocalNeriDesign.current
    Column(modifier = Modifier.fillMaxSize()) {
        SettingsPageHeader(title = "备份与恢复", onBack = onBack)
        LazyColumn(
            Modifier.fillMaxWidth().padding(vertical = 16.dp),
            contentPadding = PaddingValues(start = tokens.pageHorizontalPadding, end = tokens.pageHorizontalPadding, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.sectionSpacing)
        ) {
            item {
                NeriGroupCard {
                    NeriSettingRow(
                        icon = Icons.Outlined.Backup,
                        title = "备份所有数据",
                        subtitle = "歌单、设置、登录信息、下载记录",
                        onClick = {
                            val ts = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT).format(java.util.Date())
                            backupCreateLauncher.launch("bilimusic_backup_$ts.zip")
                        }
                    )
                    NeriGroupDivider()
                    NeriSettingRow(
                        icon = Icons.Outlined.Restore,
                        title = "从备份恢复",
                        subtitle = "还原之前备份的zip文件",
                        onClick = {
                            val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
                                type = "application/zip"
                                addCategory(android.content.Intent.CATEGORY_OPENABLE)
                            }
                            backupRestoreLauncher.launch(intent)
                        }
                    )
                }
            }
            if (uiState.backupError != null) {
                item {
                    Text(uiState.backupError, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

// ===== 背景图设置弹窗 =====
@Composable
private fun BackgroundImageDialog(
    currentPath: String,
    currentOpacity: Float,
    currentBlur: Float,
    onSelectImage: () -> Unit,
    onSetOpacity: (Float) -> Unit,
    onSetBlur: (Float) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = LocalNeriDesign.current.dialogShape,
        containerColor = colors.surfaceContainerHigh,
        title = { Text("背景图设置") },
        text = {
            Column {
                Button(
                    onClick = onSelectImage,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary)
                ) {
                    Icon(Icons.Filled.FolderOpen, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (currentPath.isNotBlank()) "更换图片" else "选择图片")
                }
                Spacer(Modifier.height(12.dp))
                if (currentPath.isNotBlank()) {
                    com.bilimusic.ui.components.BiliAsyncImage(
                        model = currentPath,
                        contentDescription = "背景图预览",
                        modifier = Modifier.fillMaxWidth().height(120.dp)
                            .clip(MaterialTheme.shapes.small),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("不透明度: ${(currentOpacity * 100).toInt()}%", modifier = Modifier.width(110.dp), style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = currentOpacity,
                            onValueChange = onSetOpacity,
                            valueRange = 0.1f..1f,
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = colors.primary,
                                activeTrackColor = colors.primary,
                                inactiveTrackColor = colors.onSurface.copy(alpha = 0.12f)
                            )
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("模糊度: ${currentBlur.toInt()}", modifier = Modifier.width(110.dp), style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = currentBlur,
                            onValueChange = onSetBlur,
                            valueRange = 0f..50f,
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = colors.primary,
                                activeTrackColor = colors.primary,
                                inactiveTrackColor = colors.onSurface.copy(alpha = 0.12f)
                            )
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = onClear, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColors(contentColor = colors.error)) {
                        Icon(Icons.Filled.Delete, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("清除背景图")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } }
    )
}
