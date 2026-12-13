package com.bilimusic

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.bilimusic.data.preferences.AppPreferences
import com.bilimusic.player.MusicPlayer
import com.bilimusic.ui.components.LocalIsBackgroundActive
import com.bilimusic.ui.components.MiniPlayerBar
import com.bilimusic.ui.navigation.Screen
import com.bilimusic.ui.screens.charts.ChartsScreen
import com.bilimusic.ui.screens.downloads.DownloadsScreen
import com.bilimusic.ui.screens.favorites.FavoritesScreen
import com.bilimusic.ui.screens.firstlaunch.FirstLaunchScreen
import com.bilimusic.ui.screens.linkimport.LinkImportSheet

import com.bilimusic.ui.screens.player.PlayerScreen
import com.bilimusic.ui.screens.player.PlayerViewModel
import com.bilimusic.ui.screens.playlist.PlaylistScreen
import com.bilimusic.ui.screens.search.SearchScreen
import com.bilimusic.ui.screens.settings.SettingsScreen
import com.bilimusic.ui.screens.settings.SettingsViewModel
import com.bilimusic.ui.theme.AnimationConfig
import com.bilimusic.ui.theme.BiliMusicTheme
import com.bilimusic.ui.theme.bounceSpring
import com.bilimusic.ui.theme.bounceSpringIntOffset
import com.bilimusic.ui.theme.extractColorFromWallpaper
import com.bilimusic.ui.theme.smoothSpring
import com.bilimusic.ui.theme.smoothSpringIntOffset
import com.bilimusic.data.model.ThemeMode
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var musicPlayer: MusicPlayer

    @Inject
    lateinit var preferences: AppPreferences

    @Inject
    lateinit var repository: com.bilimusic.data.repository.MusicRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN

        // 退出应用时保存上次播放状态，下次打开恢复
        lifecycle.addObserver(object : androidx.lifecycle.LifecycleEventObserver {
            override fun onStateChanged(source: androidx.lifecycle.LifecycleOwner, event: androidx.lifecycle.Lifecycle.Event) {
                if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                    musicPlayer.savePlaybackState()
                }
            }
        })

        // Handle media button PendingIntents from notification
        handleMediaNotificationIntent(intent)

        setContent {
            val context = LocalContext.current

            val themeMode by preferences.themeMode.collectAsState(initial = ThemeMode.SYSTEM)
            val useDynamicColor by preferences.useDynamicColor.collectAsState(initial = true)
            val seedColor by preferences.seedColor.collectAsState(initial = 0xFF6750A4.toInt())
            val isFirstLaunch by preferences.isFirstLaunch.collectAsState(initial = null)
            val bgPath by preferences.backgroundImagePath.collectAsState(initial = "")
            val bgOpacity by preferences.backgroundOpacity.collectAsState(initial = 0.5f)
            val bgBlur by preferences.backgroundBlur.collectAsState(initial = 25f)
            // 文字颜色自动跟随主题：深色模式白色，浅色模式黑色
            val systemDark = isSystemInDarkTheme()
            val isDarkTheme = when (themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> systemDark
            }
            val autoTextColor = if (isDarkTheme) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()

            LaunchedEffect(isFirstLaunch) {
                if (isFirstLaunch == true) {
                    val wallpaperColor = extractColorFromWallpaper(context)
                    if (wallpaperColor != null) {
                        preferences.setSeedColor(wallpaperColor)
                        preferences.setUseDynamicColor(true)
                    }
                    // 不在此标记首次完成——由首次引导页的"开始使用"触发，保证引导页能正常显示
                }
            }

            val isBackgroundActive = bgPath.isNotBlank()

            // 全局"已下载"标记（仅手动下载，不含缓存）
            val downloadedIds by repository.getDownloadedSongIds().collectAsState(emptySet())
            // 全局"已缓存"标记（仅自动缓存，不含手动下载）
            val cachedIds by repository.getCachedSongIds().collectAsState(emptySet())

            // 启动时恢复上次播放的歌曲和进度
            LaunchedEffect(Unit) { musicPlayer.restorePlayback() }

            CompositionLocalProvider(
                com.bilimusic.ui.components.LocalDownloadedSongIds provides downloadedIds.toSet(),
                com.bilimusic.ui.components.LocalCachedSongIds provides cachedIds.toSet()
            ) {
            BiliMusicTheme(
                themeMode = themeMode,
                useDynamicColor = useDynamicColor,
                seedColor = seedColor,
                textColor = autoTextColor
            ) {
                CompositionLocalProvider(LocalIsBackgroundActive provides isBackgroundActive) {
                // 全局背景
                Box(modifier = Modifier.fillMaxSize()) {
                    // 有背景图时：显示模糊背景图
                    if (bgPath.isNotBlank()) {
                        AsyncImage(
                            model = coil.request.ImageRequest.Builder(context)
                                .data(android.net.Uri.parse(bgPath))
                                .crossfade(true)
                                .build(),
                            contentDescription = "背景",
                            modifier = Modifier
                                .fillMaxSize()
                                .blur(bgBlur.dp)
                                .alpha(bgOpacity),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        // 无背景图时：显示纯色涂层
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                        )
                    }

                    // 主界面：首次打开时先显示引导页，完成后淡出淡入切换到主界面
                    // isFirstLaunch == null 表示 DataStore 尚未读取完，此时不渲染（避免非首次打开闪过引导页）
                    if (isFirstLaunch != null) {
                        AnimatedContent(
                            targetState = isFirstLaunch == true,
                            transitionSpec = {
                                // 引导页淡出，主界面淡入
                                fadeIn(animationSpec = tween(600)) togetherWith
                                    fadeOut(animationSpec = tween(400))
                            },
                            label = "first_launch_transition"
                        ) { firstLaunch ->
                            if (firstLaunch) {
                                FirstLaunchScreen(
                                    preferences = preferences,
                                    onComplete = { /* isFirstLaunch 变为 false 后自动切换 */ }
                                )
                            } else {
                                MainScreen(musicPlayer = musicPlayer)
                            }
                        }
                    }
                }
                }
            }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleMediaNotificationIntent(intent)
    }

    private fun handleMediaNotificationIntent(intent: android.content.Intent?) {
        when (intent?.action) {
            "com.bilimusic.NEXT" -> musicPlayer.playNext()
            "com.bilimusic.PREV" -> musicPlayer.playPrevious()
            "com.bilimusic.PLAY" -> { if (!musicPlayer.isPlaying.value) musicPlayer.togglePlayPause() }
            "com.bilimusic.PAUSE" -> { if (musicPlayer.isPlaying.value) musicPlayer.togglePlayPause() }
        }
    }

    override fun onDestroy() {
        // 不在此释放播放器：Activity 销毁（旋转/滑掉任务）会中断后台播放。
        // 播放器与前台服务随进程存活；显式停止播放时才释放资源。
        super.onDestroy()
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MainScreen(musicPlayer: MusicPlayer) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showPlayer by remember { mutableStateOf(false) }
    // 桌面端「我的收藏 / 导入分享链接」在手机端以覆盖层承载（仓库无 NavHost，沿用 showPlayer 的覆盖层做法）
    var showFavorites by remember { mutableStateOf(false) }
    var showLinkImport by remember { mutableStateOf(false) }

    val playerViewModel: PlayerViewModel = hiltViewModel()
    val settingsViewModel: SettingsViewModel = hiltViewModel()

    val playerUiState by playerViewModel.uiState.collectAsState()
    val settingsUiState by settingsViewModel.uiState.collectAsState()

    // Haze state for behind-content blur on mini player only
    val hazeState = remember { HazeState() }

    // [NeriPlayer] Keep screen on during fullscreen playback
    val activity = LocalContext.current as? Activity
    DisposableEffect(activity, showPlayer) {
        val window = activity?.window
        val keepScreenOnFlag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val shouldKeepScreenOn = showPlayer
        val wasKeepScreenOn = window?.attributes?.flags?.and(keepScreenOnFlag) == keepScreenOnFlag
        if (shouldKeepScreenOn) {
            window?.addFlags(keepScreenOnFlag)
        }
        onDispose {
            if (shouldKeepScreenOn && !wasKeepScreenOn) {
                window?.clearFlags(keepScreenOnFlag)
            }
        }
    }

    // Back handler
    BackHandler(enabled = showPlayer && playerUiState.currentSong != null) {
        showPlayer = false
        playerViewModel.minimize()
    }
    BackHandler(enabled = !showPlayer && selectedTab != 0) {
        selectedTab = 0
    }

    // 背景内容高斯模糊关键帧动画：打开全屏播放时，播放器身后的界面内容（搜索/歌单等）
    // 从清晰渐变到模糊（小到大关键帧，与面板上滑同步）；收起时反向（大到小）。
    // 强度与恢复时长在 设置-个性化-播放设置 中可调。
    val bgContentBlur = remember { Animatable(0f) }
    val bgBlurIntensity = settingsUiState.playerBgBlurIntensity
    val bgBlurRecoverMs = settingsUiState.playerBgBlurRecoverMs
    LaunchedEffect(showPlayer) {
        if (showPlayer) {
            if (bgBlurIntensity > 0.5f) {
                bgContentBlur.animateTo(
                    targetValue = bgBlurIntensity,
                    animationSpec = keyframes {
                        durationMillis = 600
                        0f at 0
                        (bgBlurIntensity * 0.6f) at 220
                        bgBlurIntensity at 600
                    }
                )
            } else {
                bgContentBlur.snapTo(0f)
            }
        } else if (bgContentBlur.value > 0f) {
            val from = bgContentBlur.value
            bgContentBlur.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = bgBlurRecoverMs
                    from at 0
                    (from * 0.4f) at (bgBlurRecoverMs * 2 / 5).coerceAtLeast(1)
                    0f at bgBlurRecoverMs
                }
            )
        }
    }
    // 模糊量极小时去掉 blur 修饰符，避免 0dp blur 常驻渲染开销
    val bgContentBlurModifier = if (bgContentBlur.value > 0.5f) Modifier.blur(bgContentBlur.value.dp) else Modifier

    SharedTransitionLayout {
        // 封面共享元素 key 按歌词模式拆分：迷你条用"当前模式"的 key 配对，播放器内
        // 普通/歌词分支各自固定持有对应 key。任意时刻同一 key 只有一对候选，切歌词
        // 过渡进行中收起/展开也不会匹配到另一分支（此前两分支共用同一 key，会概率性
        // 闪现到错误位置）。分支侧的修饰符链保持恒定，内层歌词 morph 不受影响。
        val sharedCoverStateNormal = rememberSharedContentState(key = "cover_transition")
        val sharedCoverStateLyrics = rememberSharedContentState(key = "cover_transition_lyrics")
        // 转场覆盖层默认用矩形裁剪飞行中的封面（圆角一瞬间变方）；指定大圆角裁剪保持圆角
        val coverOverlayClip = OverlayClip(MaterialTheme.shapes.extraLarge)

        Box(modifier = Modifier.fillMaxSize()) {
            // 各页面内部的内容区域——不设 containerColor，由各页面自己控制
            // 有全局背景图时整个 MainScreen 由上一层 alpha 控制透出
            Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .then(bgContentBlurModifier)
            ) {
                // Tab content - marks blur source for mini player
                Box(modifier = Modifier.fillMaxSize().haze(state = hazeState)) {
                    // Inner content area — bottom padding is applied here to keep
                    // scroll content out from behind the NavigationBar/MiniPlayer.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = if (playerUiState.currentSong != null && !showPlayer) 136.dp else 80.dp)
                    ) {
                        AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            if (!AnimationConfig.springEnabled.value) {
                                // 关闭回弹：改为方向性滑动（平滑无过冲，不再僵硬 tween）
                                val direction = if (targetState > initialState) 1 else -1
                                (slideInHorizontally(smoothSpringIntOffset()) { width -> width * direction } + fadeIn(smoothSpring())) togetherWith
                                 (slideOutHorizontally(smoothSpringIntOffset()) { width -> -width * direction } + fadeOut(smoothSpring()))
                            } else when (settingsUiState.pageTransition) {
                                "fade" -> (fadeIn(animationSpec = bounceSpring()) togetherWith fadeOut(animationSpec = bounceSpring()))
                                "scale" -> (scaleIn(animationSpec = bounceSpring(), initialScale = 0.9f) + fadeIn(animationSpec = bounceSpring()) togetherWith scaleOut(animationSpec = bounceSpring(), targetScale = 0.9f) + fadeOut(animationSpec = bounceSpring()))
                                "default" -> (fadeIn(animationSpec = bounceSpring()) togetherWith fadeOut(animationSpec = bounceSpring()))
                                else -> {
                                    val direction = if (targetState > initialState) 1 else -1
                                    (slideInHorizontally(animationSpec = bounceSpringIntOffset()) { width -> width * direction } + fadeIn(animationSpec = bounceSpring()) togetherWith
                                     slideOutHorizontally(animationSpec = bounceSpringIntOffset()) { width -> -width * direction } + fadeOut(animationSpec = bounceSpring()))
                                }
                            }
                        },
                        label = "tab_animation"
                    ) { tab ->
                        when (tab) {
                            0 -> SearchScreen(musicPlayer = musicPlayer)
                            1 -> ChartsScreen(
                                onPlaySong = { song -> musicPlayer.playSong(song, listOf(song)) },
                                onPlayAll = { songs -> if (songs.isNotEmpty()) musicPlayer.playSongList(songs, 0) }
                            )
                            2 -> PlaylistScreen()
                            3 -> DownloadsScreen()
                            4 -> SettingsScreen(viewModel = settingsViewModel)
                }
            }
            }
        }
            }
    }

                // Bottom bars with frosted glass blur
                Column(modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter)) {
                    AnimatedVisibility(visible = !showPlayer, enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
                        MiniPlayerBar(
                            currentSong = playerUiState.currentSong,
                            isPlaying = playerUiState.isPlaying,
                            onPlayPauseClick = { playerViewModel.togglePlayPause() },
                            onNextClick = { playerViewModel.playNext() },
                            onPreviousClick = { playerViewModel.playPrevious() },
                            onClick = { playerViewModel.restore(); showPlayer = true },
                            coverSharedModifier = Modifier.sharedBounds(
                                sharedContentState = if (playerUiState.showLyrics) sharedCoverStateLyrics else sharedCoverStateNormal,
                                animatedVisibilityScope = this@AnimatedVisibility,
                                clipInOverlayDuringTransition = coverOverlayClip
                            ),
                            hazeState = hazeState,
                            alpha = settingsUiState.miniPlayerAlpha
                        )
                    }

                    Box(modifier = Modifier.fillMaxWidth()) {
                        NavigationBar(
                            containerColor = androidx.compose.ui.graphics.Color.Transparent
                        ) {
                            Screen.items.forEachIndexed { index, screen ->
                                    NavigationBarItem(
                                        icon = {
                                            Crossfade(
                                                targetState = selectedTab == index,
                                                animationSpec = bounceSpring(),
                                                label = "nav_icon"
                                            ) { isSelected ->
                                                Icon(
                                                    imageVector = if (isSelected) screen.selectedIcon else screen.unselectedIcon,
                                                    contentDescription = screen.title
                                                )
                                            }
                                        },
                                        label = { Text(screen.title) },
                                        selected = selectedTab == index,
                                        onClick = { selectedTab = index }
                                    )
                                }
                            }
                        }
                    }
                }

        // 歌单页右下角的两个入口（我的收藏 / 导入分享链接），对齐桌面端侧栏入口
        AnimatedVisibility(
            visible = !showPlayer && selectedTab == 2 && !showFavorites && !showLinkImport,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = androidx.compose.ui.Alignment.BottomEnd
            ) {
                Column(
                    modifier = Modifier.padding(end = 16.dp, bottom = 96.dp),
                    horizontalAlignment = androidx.compose.ui.Alignment.End
                ) {
                    SmallFloatingActionButton(
                        onClick = { showFavorites = true },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = "我的收藏"
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    SmallFloatingActionButton(
                        onClick = { showLinkImport = true },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AddLink,
                            contentDescription = "导入分享链接"
                        )
                    }
                }
            }
        }

        // 我的收藏覆盖层
        if (showFavorites) {
            BackHandler { showFavorites = false }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                FavoritesScreen(
                    onPlaySong = { song -> musicPlayer.playSong(song, listOf(song)) },
                    onPlayAll = { songs ->
                        if (songs.isNotEmpty()) {
                            musicPlayer.playSongList(songs, 0)
                            showFavorites = false
                        }
                    },
                    onRemoveFavorite = {},
                    onOpenPlaylist = {
                        showFavorites = false
                        selectedTab = 2
                    }
                )
            }
        }

        // 导入分享链接覆盖层（面板内自带 BackHandler 与状态机）
        if (showLinkImport) {
            LinkImportSheet(
                onDismiss = { showLinkImport = false },
                onImported = {
                    showLinkImport = false
                    selectedTab = 2
                }
            )
        }

        // Full screen player overlay (on top of EVERYTHING)
        AnimatedVisibility(
            visible = showPlayer && playerUiState.currentSong != null,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier.fillMaxSize()
        ) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                // BackHandler inside player — highest priority to close player first
                BackHandler {
                    showPlayer = false
                    playerViewModel.minimize()
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}  // Block clicks from passing through
                        )
                ) {
                    PlayerScreen(
                        viewModel = playerViewModel,
                        onMinimize = { showPlayer = false },
                        coverSharedModifierNormal = Modifier.sharedBounds(
                            sharedContentState = sharedCoverStateNormal,
                            animatedVisibilityScope = this@AnimatedVisibility,
                            clipInOverlayDuringTransition = coverOverlayClip
                        ),
                        coverSharedModifierLyrics = Modifier.sharedBounds(
                            sharedContentState = sharedCoverStateLyrics,
                            animatedVisibilityScope = this@AnimatedVisibility,
                            clipInOverlayDuringTransition = coverOverlayClip
                        )
                    )
                }
            }
        }
    }
}
