package com.bilimusic.ui.screens.player

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.ContentScale
import androidx.hilt.navigation.compose.hiltViewModel
import com.bilimusic.ui.components.BiliAsyncImage
import com.bilimusic.ui.components.FoliaStyleSheet
import com.bilimusic.ui.components.FoliaWebView
import com.bilimusic.ui.components.foliaStyleById
import com.bilimusic.ui.components.neri.NeriGlassIconButton
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import com.bilimusic.data.model.PlayMode
import com.bilimusic.data.model.ProgressBarStyle
import com.bilimusic.data.model.SongChorus
import com.bilimusic.ui.theme.expressiveDefaultEffects
import com.bilimusic.ui.theme.expressiveDefaultSpatial
import com.bilimusic.ui.theme.expressiveFastEffects
import com.bilimusic.ui.theme.expressiveFastSpatial
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel = hiltViewModel(),
    onMinimize: () -> Unit = {},
    // 外层共享元素（小窗↔全屏）按歌词模式拆成两个固定 key 的修饰符，
    // 分支内恒定挂载，保证修饰符链稳定（内层歌词 morph 不被打断）
    coverSharedModifierNormal: Modifier = Modifier,
    coverSharedModifierLyrics: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val playlistViewModel: com.bilimusic.ui.screens.playlist.PlaylistViewModel = hiltViewModel()
    val playlistUiState by playlistViewModel.uiState.collectAsState()
    var showPlaylistDialog by remember { mutableStateOf(false) }
    // song 变化时强制重置 sharedElement 状态，避免跨歌曲状态残留
    var currentSongId by remember { mutableStateOf("") }

    // Playlist selection dialog
    if (showPlaylistDialog && uiState.currentSong != null) {
        val song = uiState.currentSong!!
        AlertDialog(
            onDismissRequest = { showPlaylistDialog = false },
            title = { Text("添加到歌单") },
            text = {
                if (playlistUiState.playlists.isEmpty()) {
                    Text("还没有歌单，请先去歌单页面创建")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                        items(playlistUiState.playlists) { playlist ->
                            ListItem(
                                headlineContent = { Text(playlist.name) },
                                supportingContent = { Text("${playlist.songCount} 首") },
                                modifier = Modifier.clickable {
                                    viewModel.addCurrentSongToPlaylist(song, playlist.id)
                                    showPlaylistDialog = false
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPlaylistDialog = false }) { Text("取消") }
            }
        )
    }

    // Animated visibility
    AnimatedVisibility(
        visible = uiState.currentSong != null && !uiState.isMinimized,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
        modifier = Modifier.fillMaxSize()
    ) {
        if (uiState.currentSong != null) {
            PlayerContent(
                uiState = uiState,
                onPlayPause = { viewModel.togglePlayPause() },
                onNext = { viewModel.playNext() },
                onPrevious = { viewModel.playPrevious() },
                onSeek = { viewModel.seekTo(it) },
                onCyclePlayMode = { viewModel.cyclePlayMode() },
                onMinimize = {
                    viewModel.minimize()
                    onMinimize()
                },
                onPlaySongAt = { viewModel.playSongAt(it) },
                onRemoveFromPlaylist = { viewModel.removeFromPlaylist(it) },
                onAddToPlaylist = { showPlaylistDialog = true },
                onToggleLyrics = { viewModel.toggleLyrics() },
                onCycleLyricsMode = { viewModel.cycleLyricsMode() },
                onDownload = { viewModel.downloadCurrentSong() },
                onEditLyrics = { viewModel.updateLyrics(it); android.widget.Toast.makeText(context, "歌词已更新 (๑•̀ㅂ•́)و✧", android.widget.Toast.LENGTH_SHORT).show() },
                onSetSleepTimer = { viewModel.setSleepTimer(it) },
                onClearSleepTimer = { viewModel.clearSleepTimer() },
                onSetPlaybackSpeed = { viewModel.setPlaybackSpeed(it) },
                onSetPitch = { viewModel.setPitch(it) },
                onSetPitchFollowsSpeed = { viewModel.setPitchFollowsSpeed(it) },
                onSetAppVolume = { viewModel.setAppVolume(it) },
                onSetAudioQuality = { viewModel.setAudioQuality(it); android.widget.Toast.makeText(context, "音质已切换，下一首歌生效 (◕‿◕)", android.widget.Toast.LENGTH_SHORT).show() },
                onImportLyrics = { viewModel.importLyricsFromFile(it) },
                onReplaceLyrics = { neteaseId -> viewModel.replaceLyricsWithNetease(neteaseId) },
                onSetLyricOffset = { viewModel.setLyricOffsetMs(it) },
                onSetJizuraMood = { viewModel.setJizuraMood(it) },
                onSetJizuraStyle = { viewModel.setJizuraStyle(it) },
                onSwitchAudioSource = { url, bvid, neteaseId, source, isLocal, localPath ->
                    viewModel.switchAudioSource(url, bvid, neteaseId, source, isLocal, localPath)
                },
                coverSharedModifierNormal = coverSharedModifierNormal,
                coverSharedModifierLyrics = coverSharedModifierLyrics,
                onPlayVideoPage = { viewModel.playVideoPage(it) },
                onShare = {
                    val text = viewModel.getCurrentSongShareText()
                    if (text.isNotBlank()) {
                        context.startActivity(
                            android.content.Intent.createChooser(
                                android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, text)
                                },
                                "分享"

                            )
                        )
                    }
                },
                onOpenInBilibili = {
                    if (viewModel.uiState.value.currentSong?.bvid != null) {
                        val bvid = viewModel.uiState.value.currentSong!!.bvid!!
                        viewModel.togglePlayPause()
                        try {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                data = android.net.Uri.parse("bilibili://video/$bvid")
                                setPackage("tv.danmaku.bili")
                            })
                        } catch (_: Exception) {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                data = android.net.Uri.parse("https://www.bilibili.com/video/$bvid")
                            })
                        }
                    }
                },
                musicPlayer = viewModel.musicPlayerInstance()
            )

        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PlayerContent(
    uiState: PlayerUiState,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onCyclePlayMode: () -> Unit,
    onMinimize: () -> Unit,
    onPlaySongAt: (Int) -> Unit,
    onRemoveFromPlaylist: (Int) -> Unit,
    onAddToPlaylist: () -> Unit = {},
    onToggleLyrics: () -> Unit = {},
    onCycleLyricsMode: () -> Unit = {},
    onDownload: () -> Unit = {},
    onShare: () -> Unit = {},
    onEditLyrics: (List<com.bilimusic.data.api.LyricLine>) -> Unit = {},
    onSetSleepTimer: (Long) -> Unit = {},
    onClearSleepTimer: () -> Unit = {},
    onSetPlaybackSpeed: (Float) -> Unit = {},
    onSetPitch: (Float) -> Unit = {},
    onSetPitchFollowsSpeed: (Boolean) -> Unit = {},
    onSetAppVolume: (Float) -> Unit = {},
    onSetAudioQuality: (String) -> Unit = {},
    onImportLyrics: (String) -> Unit = {},
    onReplaceLyrics: (Long) -> Unit = {},
    onSetLyricOffset: (Int) -> Unit = {},
    // jizura(印刷分镜)情绪 / 风格:由 PlayerViewModel 落库,弹层改动即时生效
    onSetJizuraMood: (String) -> Unit = {},
    onSetJizuraStyle: (String) -> Unit = {},
    onSwitchAudioSource: (url: String?, bvid: String?, neteaseId: Long, source: String, isLocal: Boolean, localPath: String?) -> Unit = { _, _, _, _, _, _ -> },
    onPlayVideoPage: (com.bilimusic.data.api.VideoPage) -> Unit = {},
    onOpenInBilibili: () -> Unit = {},
    musicPlayer: com.bilimusic.player.MusicPlayer? = null,
    coverSharedModifierNormal: Modifier = Modifier,
    coverSharedModifierLyrics: Modifier = Modifier
) {
    val song = uiState.currentSong ?: return
    var showPlaylist by remember { mutableStateOf(false) }

    // Dialog states (shared across bottom-bar interactions)
    var showSongDetailDialog by remember { mutableStateOf(false) }
    var showLyricEditDialog by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showTimerDialog by remember { mutableStateOf(false) }
    var showAudioAdjustSheet by remember { mutableStateOf(false) }
    var showVolumeSheet by remember { mutableStateOf(false) }
    var showEqualizerSheet by remember { mutableStateOf(false) }
    var showSourceSwitchSheet by remember { mutableStateOf(false) }
    var showLyricSearchSheet by remember { mutableStateOf(false) }
    var showLyricOffsetSheet by remember { mutableStateOf(false) }
    var showCommentsSheet by remember { mutableStateOf(false) }
    var showPageSheet by remember { mutableStateOf(false) }
    var showWikiSheet by remember { mutableStateOf(false) }

    // folia 可视化:歌词列表 ↔ WebView 舞台切换;样式选择弹层与当前样式 id(本地记忆)
    var showFoliaVisual by remember { mutableStateOf(false) }
    var showFoliaSheet by remember { mutableStateOf(false) }
    var foliaStyleId by remember { mutableStateOf("classic") }

    // 高潮点（副歌区间）：独立 VM，经 SourceRegistry 取数，失败静默降级为空
    val chorusViewModel: ChorusViewModel = hiltViewModel()
    val chorus by chorusViewModel.chorus.collectAsState()
    LaunchedEffect(song.id) { chorusViewModel.attach(song) }
    // 歌曲百科数据面（曲风/BPM/团队/相似曲/相关歌单/全网热度）
    val wikiViewModel: SongWikiViewModel = hiltViewModel()

    // Import lyrics file picker
    val context = androidx.compose.ui.platform.LocalContext.current
    val lyricImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                val text = inputStream?.bufferedReader()?.readText() ?: ""
                inputStream?.close()
                if (text.isNotBlank()) onImportLyrics(text)
            } catch (_: Exception) {}
        }
    }
    // Floating lyric overlay permission launcher
    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (android.provider.Settings.canDrawOverlays(context)) com.bilimusic.service.FloatLyricService.launch(context)
    }

    // Track song switch direction for cover animation (from NeriPlayer)
    var prevSongId by remember { mutableStateOf(song.id) }
    var songDirection by remember { mutableIntStateOf(0) } // -1 left (prev), 1 right (next)
    LaunchedEffect(song.id) {
        songDirection = if (prevSongId.isNotEmpty() && song.id > prevSongId) -1 else 1
        prevSongId = song.id
    }

    // 切歌淡出淡入：song 变化时先淡出（1->0），再淡入新歌（0->1）
    var hasComposedSongOnce by remember { mutableStateOf(false) }
    val songFade = remember { Animatable(1f) }
    // Expressive motion：规格先在组合期解析好（LaunchedEffect 协程内不能调用 @Composable getter）
    val songFadeOutSpec = expressiveFastEffects<Float>()
    val songFadeInSpec = expressiveDefaultEffects<Float>()
    LaunchedEffect(song.id) {
        // 首帧不淡出（直接显示初始歌）
        if (!hasComposedSongOnce) {
            hasComposedSongOnce = true
            songFade.snapTo(1f)
            return@LaunchedEffect
        }
        // 淡出旧歌（Expressive motion：快速效果 spring，替代硬编码 tween）
        songFade.animateTo(
            targetValue = 0f,
            animationSpec = songFadeOutSpec
        )
        // 淡入新歌
        songFade.animateTo(
            targetValue = 1f,
            animationSpec = songFadeInSpec
        )
    }

    // 切歌时歌词会先清空（lyrics=empty），期间保留上一首歌词避免闪"暂无可用歌词"。
    // 歌词变化（新歌加载完成）时更新为新歌词。
    var displayedLyrics by remember { mutableStateOf(uiState.lyrics) }
    LaunchedEffect(uiState.lyrics) {
        if (uiState.lyrics.isNotEmpty()) {
            displayedLyrics = uiState.lyrics
        }
    }

    // Animated progress bar (skip animation during drag)
    var isDragging by remember { mutableStateOf(false) }
    // 播放位置流（250ms 轮询）：只交给进度条/歌词组件在各自内部窄范围收集，
    // 避免位置更新时整棵播放器 UI（模糊背景/封面/控件）以 4Hz 重组导致动画卡顿。
    val positionFlow: StateFlow<Long> = remember(musicPlayer) {
        musicPlayer?.currentPosition ?: MutableStateFlow(0L)
    }

    // Clean 设计令牌（封面/弹层圆角等）
    val tokens = LocalNeriDesign.current
    // 歌词舞台模式(歌词页内且舞台开启): 舞台直接铺满全屏作为播放器背景
    val foliaStageActive = showFoliaVisual && uiState.showLyrics

    // Background fills entire screen including behind system bars：
    // Clean 中性暗色底 + background→surfaceContainerLow 垂直渐变，
    // 其上叠放大模糊封面（氛围色），最后压一层柔和暗色 scrim 保证可读性。
    // 歌词舞台激活时跳过这些原生背景层,由全屏 FoliaWebView 接管整个背景。
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (!foliaStageActive) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    )
                )
        )
        // Background: blurred cover on the entire screen
        if (!uiState.playerBgPureColor && song.coverUrl != null) {
            coil.compose.AsyncImage(
                model = coil.request.ImageRequest.Builder(androidx.compose.ui.platform.LocalContext.current)
                    .data(song.coverUrl)
                    .crossfade(true)
                    .addHeader("Referer", "https://www.bilibili.com/")
                    .addHeader("User-Agent", "Mozilla/5.0")
                    .build(),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(uiState.blurDegree.dp)
                    .alpha(0.5f * songFade.value),
                contentScale = ContentScale.Crop
            )
        }

        // Dark scrim
        Box(modifier = Modifier.fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.30f * songFade.value)))
        }

        // ==================== 歌词舞台全屏背景 ====================
        // 舞台铺满整个播放器(延伸到状态栏/导航栏下方),顶部信息与底部控件叠加其上。
        if (foliaStageActive) {
            FoliaWebView(
                lyrics = displayedLyrics,
                translatedLyrics = uiState.translatedLyrics,
                positionFlow = positionFlow,
                isPlaying = uiState.isPlaying,
                durationMs = uiState.duration,
                title = song.title,
                artist = song.artist,
                coverUrl = song.coverUrl,
                styleId = foliaStyleId,
                // 与原生歌词视图严格同源:偏移 / 字号 / 行距 / 译文开关都取同一份 uiState
                lyricOffsetMs = uiState.lyricOffsetMs,
                fontScale = uiState.lyricScaleCurrent,
                lineSpacing = uiState.lyricLineSpacing,
                showTranslation = uiState.showCombinedLyrics,
                jizuraMood = uiState.jizuraMood,
                jizuraStyle = uiState.jizuraStyle,
                onStyleChange = { foliaStyleId = it },
                modifier = Modifier.fillMaxSize()
            )
        }

        // ==================== MAIN CONTENT ====================
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 24.dp)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // ===== ANIMATED LAYOUT: Normal ↔ Lyrics =====
            // Buttons are inside AnimatedContent in both branches at the same position,
            // so sharedElement animates A/B/C to the correct top-left location.
            // Both Row heights are matched via IntrinsicSize.Min so buttons don't shift.
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SharedTransitionLayout {
                    val coverState = rememberSharedContentState(key = "cover")
                    val titleState = rememberSharedContentState(key = "title")
                    val artistState = rememberSharedContentState(key = "artist")

                    // Expressive motion：规格统一在组合期解析（transitionSpec 是非 Composable lambda，
                    // 内部不能调用 MaterialTheme.motionScheme 的 @Composable getter）
                    val layoutFadeInSpec = expressiveDefaultEffects<Float>()
                    val layoutFadeOutSpec = expressiveFastEffects<Float>()
                    val coverSlideInSpec = expressiveFastSpatial<IntOffset>()
                    val coverFadeInSpec = expressiveDefaultEffects<Float>()
                    val coverSlideOutSpec = expressiveFastSpatial<IntOffset>()
                    val coverFadeOutSpec = expressiveFastEffects<Float>()

                    AnimatedContent(
                        targetState = uiState.showLyrics,
                        transitionSpec = {
                            // Expressive 动效：普通/歌词两种布局用弹性淡入淡出，禁止生硬瞬变
                            fadeIn(layoutFadeInSpec) togetherWith fadeOut(layoutFadeOutSpec)
                        },
                        label = "player_layout"
                    ) { isLyrics ->
                        if (isLyrics) {
                            // ========== LYRICS MODE ==========
                            Column(Modifier.fillMaxSize()) {
                                // Top row: mini cover + title/artist (buttons moved to bottom)
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .height(IntrinsicSize.Min),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    // Element A: Mini cover (sharedElement from 260dp center)
                                    // coverSharedModifierLyrics：本分支固定持有的外层共享边界（小窗↔全屏）。
                                    // clip 排在共享修饰符之前：转场覆盖层绘制的是已裁圆角的内容，
                                    // 否则收起/展开瞬间圆角会闪变为直角
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .shadow(8.dp, tokens.coverSmallShape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
                                            .clip(tokens.coverSmallShape)
                                            .then(coverSharedModifierLyrics)
                                            .sharedElement(
                                                sharedContentState = coverState,
                                                animatedVisibilityScope = this@AnimatedContent
                                            )
                                    ) {
                                        // 内层再裁一次圆角，保证切歌词的 sharedElement 过渡覆盖层也保持圆角
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(tokens.coverSmallShape)
                                        ) {
                                            AnimatedContent(
                                                targetState = song.coverUrl ?: "",
                                                transitionSpec = {
                                                    (slideInHorizontally(coverSlideInSpec) { width -> width } + fadeIn(coverFadeInSpec)) togetherWith
                                                            (slideOutHorizontally(coverSlideOutSpec) { width -> -width } + fadeOut(coverFadeOutSpec))
                                                },
                                                label = "cover_slide_compact"
                                            ) { url ->
                                                if (url.isNotEmpty()) {
                                                    BiliAsyncImage(model = url, contentDescription = "专辑封面", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                                } else {
                                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                        Icon(Icons.Filled.MusicNote, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    Spacer(Modifier.width(6.dp))

                                    // Element B + C
                                    Column(Modifier.weight(1f).widthIn(max = 200.dp), verticalArrangement = Arrangement.Center) {
                                        Text(
                                            text = song.title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = song.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis
                                            )
                                            if (song.source == "NETEASE") { Spacer(Modifier.width(4.dp)); Text("网易云", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }; if (song.isLocal || song.source == "LOCAL") { Spacer(Modifier.width(4.dp)); Text("本地", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) } else if (song.source != "NETEASE") { Spacer(Modifier.width(4.dp)); Text("哔哩哔哩", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                                            val cachedIds = com.bilimusic.ui.components.LocalCachedSongIds.current
                                            if (!song.isLocal && song.source != "LOCAL" && song.id in cachedIds) {
                                                Spacer(Modifier.width(4.dp))
                                                Text("缓存", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                    }
                                    // folia 可视化入口:切到 WebView 舞台;旁边按钮打开样式选择弹层
                                    NeriGlassIconButton(
                                        icon = if (showFoliaVisual) Icons.Filled.Palette else Icons.Outlined.Palette,
                                        contentDescription = "可视化",
                                        onClick = { showFoliaVisual = !showFoliaVisual },
                                        tint = if (showFoliaVisual) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        size = 40.dp,
                                        iconSize = 20.dp
                                    )
                                    if (showFoliaVisual) {
                                        NeriGlassIconButton(
                                            icon = Icons.Outlined.Style,
                                            contentDescription = "可视化样式",
                                            onClick = { showFoliaSheet = true },
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            size = 40.dp,
                                            iconSize = 20.dp
                                        )
                                    }
                                    // 收起在右上角
                                    NeriGlassIconButton(
                                        icon = Icons.Filled.KeyboardArrowDown,
                                        contentDescription = "收起",
                                        onClick = onMinimize,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        size = 40.dp,
                                        iconSize = 22.dp
                                    )
                                }

                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    if (!showFoliaVisual) {
                                    if (displayedLyrics.isNotEmpty()) {
                                        LyricsView(
                                            lyrics = displayedLyrics, positionFlow = positionFlow,
                                            isPlaying = uiState.isPlaying,
                                            isDragging = isDragging,
                                            lyricBlurEnabled = uiState.lyricBlurEnabled, lyricBlurAmount = uiState.lyricBlurAmount,
                                            lyricBlurCurrent = uiState.lyricBlurCurrent, lyricBlurNear = uiState.lyricBlurNear,
                                            lyricBlurMid = uiState.lyricBlurMid, lyricBlurFar = uiState.lyricBlurFar,
                                            lyricScaleCurrent = uiState.lyricScaleCurrent, lyricScaleInactive = uiState.lyricScaleInactive, lyricScaleNear = uiState.lyricScaleNear,
                                            lyricMaxWidth = uiState.lyricMaxWidth, lyricLineSpacing = uiState.lyricLineSpacing,
                                            lyricOffsetX = uiState.lyricOffsetX, lyricOffsetY = uiState.lyricOffsetY, lyricOffsetMs = uiState.lyricOffsetMs,
                                            lyricKaraokeEnabled = uiState.lyricKaraokeEnabled,
                                            lyricAlphaCurrent = uiState.lyricAlphaCurrent, lyricAlphaInactive = uiState.lyricAlphaInactive,
                                            textAlign = if (uiState.lyricTextAlign == "left") androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.Center,
                                            fontSize = uiState.lyricFontSize.sp, translatedLyrics = if (uiState.showCombinedLyrics) uiState.translatedLyrics else emptyList(),
                                            onLyricClick = { position -> onSeek(position + 200L) }, modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = songFade.value }
                                        )
                                    } else {
                                        Text(if (song.bvid != null) "暂无可用歌词\n（登录哔哩哔哩后可获取AI字幕）" else "当前歌曲无字幕",
                                            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), textAlign = TextAlign.Center)
                                    }
                                    }
                                }
                            }
                        } else {
                            // ========== NORMAL MODE ==========
                            Column(Modifier.fillMaxSize()) {
                                // Top row: "正在播放" (buttons moved to bottom)
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .height(IntrinsicSize.Min),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("正在播放", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                                    Spacer(Modifier.weight(1f))
                                    // 收起在右上角
                                    NeriGlassIconButton(
                                        icon = Icons.Filled.KeyboardArrowDown,
                                        contentDescription = "收起",
                                        onClick = onMinimize,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        size = 40.dp,
                                        iconSize = 22.dp
                                    )
                                }

                                // Centered content (cover, title, artist)
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Box(
                                                modifier = Modifier
                                                    .size(260.dp)
                                                    .shadow(28.dp, tokens.coverLargeShape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
                                                    .clip(tokens.coverLargeShape)
                                                    .then(coverSharedModifierNormal)
                                                    .sharedElement(sharedContentState = coverState, animatedVisibilityScope = this@AnimatedContent)
                                            ) {
                                                // 内层再裁一次圆角：sharedElement 转场期间内容在覆盖层单独绘制，
                                                // 只在外层 clip 不足以保证覆盖层里的圆角，内层 clip 会随内容一起绘制
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .clip(tokens.coverLargeShape)
                                                ) {
                                                    AnimatedContent(
                                                        targetState = song.coverUrl ?: "",
                                                        transitionSpec = {
                                                            (slideInHorizontally(coverSlideInSpec) { width -> width } + fadeIn(coverFadeInSpec)) togetherWith
                                                                    (slideOutHorizontally(coverSlideOutSpec) { width -> -width } + fadeOut(coverFadeOutSpec))
                                                        },
                                                        label = "cover_slide_full"
                                                    ) { url ->
                                                        if (url.isNotEmpty()) {
                                                            BiliAsyncImage(model = url, contentDescription = "专辑封面", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                                        } else {
                                                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                                Icon(Icons.Filled.MusicNote, null, Modifier.size(80.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(16.dp))
                                        Text(
                                            text = song.title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
                                        ) {
                                            Text(text = song.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (song.source == "NETEASE") { Spacer(Modifier.width(4.dp)); Text("网易云", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }; if (song.isLocal || song.source == "LOCAL") { Spacer(Modifier.width(4.dp)); Text("本地", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) } else if (song.source != "NETEASE") { Spacer(Modifier.width(4.dp)); Text("哔哩哔哩", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                                            val cachedIds2 = com.bilimusic.ui.components.LocalCachedSongIds.current
                                            if (!song.isLocal && song.source != "LOCAL" && song.id in cachedIds2) {
                                                Spacer(Modifier.width(4.dp))
                                                Text("缓存", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                        // 分P选择入口（仅多P视频显示）
                                        if (uiState.videoPages.size > 1) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            TextButton(
                                                onClick = { showPageSheet = true },
                                                shape = MaterialShapes.Pill.toShape(),
                                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
                                            ) {
                                                Text(
                                                    text = "P${song.page} · 共${uiState.videoPages.size}P",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ===== ALWAYS VISIBLE: Progress bar + Controls (two rows) =====
            Spacer(modifier = Modifier.height(16.dp))

            PlaybackProgressSection(
                positionFlow = positionFlow,
                duration = uiState.duration,
                progressBarStyle = uiState.progressBarStyle,
                activeColor = MaterialTheme.colorScheme.primary,
                inactiveColor = MaterialTheme.colorScheme.surfaceVariant,
                isDragging = isDragging,
                onDraggingChange = { isDragging = it },
                onSeek = onSeek,
                chorus = chorus
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Row 1: Playback controls (prev/play/next) — centered
            // 恢复旧版 Expressive 样式：两侧按钮带 spring 点按缩放；播放主按钮用
            // MaterialShapes.Cookie9Sided 个性形状容器，按下时缩放 + 容器色调双重反馈。
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val prevInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onPrevious,
                    interactionSource = prevInteraction,
                    modifier = Modifier.pressScale(prevInteraction)
                ) {
                    Icon(Icons.Filled.SkipPrevious, "上一首", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(40.dp))
                }
                Spacer(Modifier.width(24.dp))

                // 播放主按钮：MaterialShapes.Cookie9Sided.toShape() 个性容器
                val playInteraction = remember { MutableInteractionSource() }
                val playPressed by playInteraction.collectIsPressedAsState()
                val playButtonShape = MaterialShapes.Cookie9Sided.toShape()
                val playButtonColor by animateColorAsState(
                    targetValue = if (playPressed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary,
                    animationSpec = expressiveDefaultEffects(),
                    label = "play_button_color"
                )
                // 图标切换动效规格（组合期解析，transitionSpec 内不能调用 @Composable getter）
                val playIconScaleInSpec = expressiveFastSpatial<Float>()
                val playIconFadeInSpec = expressiveDefaultEffects<Float>()
                val playIconScaleOutSpec = expressiveFastSpatial<Float>()
                val playIconFadeOutSpec = expressiveFastEffects<Float>()
                Box(
                    modifier = Modifier
                        .pressScale(playInteraction, pressedScale = 0.9f)
                        .size(72.dp)
                        .clip(playButtonShape)
                        .background(playButtonColor)
                        .clickable(interactionSource = playInteraction, indication = null) { onPlayPause() },
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = uiState.isPlaying,
                        transitionSpec = {
                            (scaleIn(initialScale = 0.5f, animationSpec = playIconScaleInSpec) +
                                    fadeIn(playIconFadeInSpec)) togetherWith
                                    (scaleOut(targetScale = 0.5f, animationSpec = playIconScaleOutSpec) +
                                            fadeOut(playIconFadeOutSpec))
                        },
                        label = "play_pause_icon"
                    ) { playing ->
                        Icon(
                            if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            if (playing) "暂停" else "播放",
                            tint = if (playPressed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
                Spacer(Modifier.width(24.dp))
                val nextInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onNext,
                    interactionSource = nextInteraction,
                    modifier = Modifier.pressScale(nextInteraction)
                ) {
                    Icon(Icons.Filled.SkipNext, "下一首", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(40.dp))
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Row 2: Utility buttons (play mode, lyrics, download, more) — spread evenly
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 循环模式
                val playModeInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onCyclePlayMode,
                    interactionSource = playModeInteraction,
                    modifier = Modifier.pressScale(playModeInteraction)
                ) {
                    Icon(
                        when (uiState.playMode) { PlayMode.LOOP -> Icons.Outlined.Loop; PlayMode.SHUFFLE -> Icons.Outlined.Shuffle; PlayMode.SINGLE -> Icons.Outlined.RepeatOne },
                        "播放模式",
                        tint = if (uiState.playMode != PlayMode.LOOP) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        modifier = Modifier.size(24.dp)
                    )
                }
                // 歌词
                val lyricsInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = { onToggleLyrics() },
                    interactionSource = lyricsInteraction,
                    modifier = Modifier.pressScale(lyricsInteraction)
                ) {
                    Icon(
                        // Article 为方向性图标，改用 AutoMirrored 版本消除弃用警告
                        if (uiState.showLyrics) Icons.AutoMirrored.Filled.Article else Icons.AutoMirrored.Outlined.Article,
                        contentDescription = "歌词",
                        tint = when {
                            uiState.showLyrics -> MaterialTheme.colorScheme.primary
                            uiState.lyrics.isNotEmpty() -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                        },
                        modifier = Modifier.size(24.dp)
                    )
                }
                // 歌词语言切换（仅当歌曲确实存在可切换的多语言/翻译时显示）
                if (uiState.lyrics.isNotEmpty() && uiState.lyricsCanCycle) {
                    val modeLabel = when (uiState.lyricsMode) { 0 -> "中"; 1 -> "EN"; else -> "中EN" }
                    val modeTint = when (uiState.lyricsMode) { 2 -> MaterialTheme.colorScheme.primary; else -> MaterialTheme.colorScheme.onSurface }
                    TextButton(onClick = { onCycleLyricsMode() }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                        Text(text = modeLabel, style = MaterialTheme.typography.labelMedium, color = modeTint)
                    }
                }
                // 下载（本地歌曲不显示）
                if (!song.isLocal && song.source != "LOCAL") {
                    val downloadInteraction = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = onDownload,
                        interactionSource = downloadInteraction,
                        modifier = Modifier.pressScale(downloadInteraction)
                    ) {
                        Icon(Icons.Filled.Download, "下载", tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.size(24.dp))
                    }
                }
                // 更多
                var showMoreMenu by remember { mutableStateOf(false) }
                val moreInteraction = remember { MutableInteractionSource() }
                Box {
                    IconButton(
                        onClick = { showMoreMenu = true },
                        interactionSource = moreInteraction,
                        modifier = Modifier.pressScale(moreInteraction)
                    ) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "更多", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
                    }
                    if (showMoreMenu) {
                        ModalBottomSheet(
                            onDismissRequest = { showMoreMenu = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = tokens.sheetShape
                        ) {
                            Column(Modifier.fillMaxWidth().padding(bottom = 32.dp).verticalScroll(rememberScrollState())) {
                                Text("更多操作", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
                                HorizontalDivider()
                                ListItem(headlineContent = { Text("评论") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("查看视频/歌曲评论") }} else null, leadingContent = { Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showCommentsSheet = true })
                                // 分P选择（仅多P视频显示）
                                if (uiState.videoPages.size > 1) {
                                    ListItem(headlineContent = { Text("选择分P") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("本视频共 ${uiState.videoPages.size} 个分P") }} else null, leadingContent = { Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showPageSheet = true })
                                }
                                ListItem(headlineContent = { Text(if (android.provider.Settings.canDrawOverlays(context) && com.bilimusic.service.FloatLyricService.isRunning) "关闭悬浮歌词" else "悬浮窗歌词") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text(if (com.bilimusic.service.FloatLyricService.isRunning) "正在显示，双击悬浮框退出" else "开启悬浮歌词（需允许悬浮窗）") }} else null, leadingContent = { Icon(Icons.Outlined.TextFields, contentDescription = null) }, modifier = Modifier.clickable {
                            showMoreMenu = false
                            if (android.provider.Settings.canDrawOverlays(context) && com.bilimusic.service.FloatLyricService.isRunning) {
                                com.bilimusic.service.FloatLyricService.stop(context)
                            } else if (!android.provider.Settings.canDrawOverlays(context)) {
                                overlayPermissionLauncher.launch(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + context.packageName)))
                            } else {
                                com.bilimusic.service.FloatLyricService.launch(context)
                            }
                        })
                                ListItem(headlineContent = { Text("在哔哩哔哩打开") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("在哔哩哔哩App或网页中查看原视频") }} else null, leadingContent = { Icon(Icons.Filled.OpenInBrowser, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; onOpenInBilibili() })
                                ListItem(headlineContent = { Text("分享") }, leadingContent = { Icon(Icons.Filled.Share, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; onShare() })
                                ListItem(headlineContent = { Text("添加到歌单") }, leadingContent = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; onAddToPlaylist() })
                                ListItem(headlineContent = { Text("播放列表") }, leadingContent = { Icon(Icons.AutoMirrored.Outlined.QueueMusic, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showPlaylist = true })
                                // 下载（本地歌曲不显示，与底部下载按钮一致）
                                if (!song.isLocal && song.source != "LOCAL") {
                                    ListItem(headlineContent = { Text("下载") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("将当前歌曲加入下载列表") }} else null, leadingContent = { Icon(Icons.Filled.Download, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; onDownload() })
                                }
                                HorizontalDivider()
                                ListItem(headlineContent = { Text("歌曲详情") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("查看歌手、专辑、曲风等信息") }} else null, leadingContent = { Icon(Icons.Outlined.Info, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showSongDetailDialog = true })
                                ListItem(headlineContent = { Text("歌曲百科") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("曲风/BPM/创作团队/相似歌曲/全网热度") }} else null, leadingContent = { Icon(Icons.AutoMirrored.Filled.Article, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showWikiSheet = true })
                                ListItem(headlineContent = { Text("歌词编辑") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("修改当前歌词内容") }} else null, leadingContent = { Icon(Icons.Outlined.Edit, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showLyricEditDialog = true })
                                ListItem(headlineContent = { Text("更换歌词") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("从网易云搜索并替换歌词") }} else null, leadingContent = { Icon(Icons.Outlined.Lyrics, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showLyricSearchSheet = true })
                                ListItem(headlineContent = { Text("歌词偏移") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("调整歌词与音乐的时间对齐（${formatOffset(uiState.lyricOffsetMs)}）") }} else null, leadingContent = { Icon(Icons.Outlined.Schedule, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showLyricOffsetSheet = true })
                                ListItem(headlineContent = { Text("导入歌词文件") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("从本地选择 .lrc 文件") }} else null, leadingContent = { Icon(Icons.Outlined.FileUpload, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; lyricImportLauncher.launch(arrayOf("text/*", "application/octet-stream")) })
                                ListItem(headlineContent = { Text("音质选项") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("当前: " + uiState.audioQuality) }} else null, leadingContent = { Icon(Icons.Outlined.Tune, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showQualityDialog = true })
                                ListItem(headlineContent = { Text("更换音源") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("哔哩哔哩/网易云/本地音频") }} else null, leadingContent = { Icon(Icons.Outlined.SwapHoriz, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showSourceSwitchSheet = true })
                                ListItem(headlineContent = { Text("定时关闭") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text(if (uiState.isTimerActive) { val m = uiState.sleepTimerRemaining / 60000; val s = (uiState.sleepTimerRemaining % 60000) / 1000; "剩余 ${String.format("%02d:%02d", m, s)}" } else "关闭") }} else null, leadingContent = { Icon(Icons.Outlined.Timer, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showTimerDialog = true })
                                ListItem(headlineContent = { Text("倍速/音调") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text(String.format("%.1fx / %.1f", uiState.playbackSpeed, uiState.pitch)) }} else null, leadingContent = { Icon(Icons.Outlined.Speed, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showAudioAdjustSheet = true })
                                ListItem(headlineContent = { Text("音量调节") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("${(uiState.appVolume * 100).toInt()}%") }} else null, leadingContent = { Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showVolumeSheet = true })
                                ListItem(headlineContent = { Text("均衡器") }, supportingContent = if (uiState.showMenuSubtitle) {{ Text("调节音效") }} else null, leadingContent = { Icon(Icons.Outlined.Tune, contentDescription = null) }, modifier = Modifier.clickable { showMoreMenu = false; showEqualizerSheet = true })
                            }
                        }
                    }
                }
                // 收起
            }

            // 更多功能弹窗（移到底部后用同一个状态）
            TopButtonsRowDialogs(
                uiState = uiState,
                showSongDetailDialog = showSongDetailDialog, onDismissSongDetail = { showSongDetailDialog = false },
                showLyricEditDialog = showLyricEditDialog, lyrics = uiState.lyrics, onSaveLyrics = { onEditLyrics(it); showLyricEditDialog = false }, onDismissLyricEdit = { showLyricEditDialog = false },
                showQualityDialog = showQualityDialog, qualityCurrent = uiState.audioQuality, onSelectQuality = { onSetAudioQuality(it); showQualityDialog = false }, onDismissQuality = { showQualityDialog = false },
                showTimerDialog = showTimerDialog, timerActive = uiState.isTimerActive, timerRemaining = uiState.sleepTimerRemaining, onSelectTimer = { onSetSleepTimer(it); showTimerDialog = false }, onClearTimer = { onClearSleepTimer(); showTimerDialog = false }, onDismissTimer = { showTimerDialog = false },
                showAudioAdjustSheet = showAudioAdjustSheet, speedCurrent = uiState.playbackSpeed, pitchCurrent = uiState.pitch, pitchFollowsSpeed = uiState.pitchFollowsSpeed, onSetSpeed = { onSetPlaybackSpeed(it) }, onSetPitch = { onSetPitch(it) }, onSetPitchFollowsSpeed = { onSetPitchFollowsSpeed(it) }, onDismissAudioAdjust = { showAudioAdjustSheet = false },
                showVolumeSheet = showVolumeSheet, appVolume = uiState.appVolume, onSetVolume = { onSetAppVolume(it) }, onDismissVolume = { showVolumeSheet = false },
                showEqualizerSheet = showEqualizerSheet, onDismissEqualizer = { showEqualizerSheet = false },
                musicPlayer = musicPlayer,
            )

            if (showSourceSwitchSheet) {
                SourceSwitchSheet(
                    songTitle = song.title,
                    songArtist = song.artist,
                    onSelect = { url, bvid, neteaseId, source, isLocal, localPath ->
                        showSourceSwitchSheet = false
                        onSwitchAudioSource(url, bvid, neteaseId, source, isLocal, localPath)
                    },
                    onDismiss = { showSourceSwitchSheet = false }
                )
            }

            if (showLyricSearchSheet) {
                LyricSearchBottomSheet(
                    songTitle = song.title,
                    songArtist = song.artist,
                    onSelect = { neteaseId ->
                        showLyricSearchSheet = false
                        onReplaceLyrics(neteaseId)
                    },
                    onDismiss = { showLyricSearchSheet = false }
                )
            }

            if (showLyricOffsetSheet) {
                LyricOffsetBottomSheet(
                    currentOffsetMs = uiState.lyricOffsetMs,
                    onOffsetChange = { onSetLyricOffset(it) },
                    onDismiss = { showLyricOffsetSheet = false }
                )
            }

            if (showCommentsSheet) {
                CommentsSheet(
                    song = uiState.currentSong,
                    onDismiss = { showCommentsSheet = false }
                )
            }

            if (showWikiSheet) {
                SongWikiSheet(
                    song = song,
                    viewModel = wikiViewModel,
                    onPlaySong = { target ->
                        showWikiSheet = false
                        musicPlayer?.playSong(target, listOf(target))
                    },
                    onOpenPlaylist = { summary ->
                        showWikiSheet = false
                        android.widget.Toast.makeText(
                            context,
                            "远端歌单「${summary.name}」打开入口待接入",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    },
                    onDismiss = { showWikiSheet = false }
                )
            }

            // folia 可视化样式选择弹层
            if (showFoliaSheet) {
                FoliaStyleSheet(
                    currentStyleId = foliaStyleId,
                    currentMood = uiState.jizuraMood,
                    currentStyle = uiState.jizuraStyle,
                    onSelect = { id ->
                        // 不可用样式的点击已在弹层内屏蔽;这里再兜一层,避免状态被打脏
                        if (foliaStyleById(id).ready) foliaStyleId = id
                    },
                    onMoodChange = { onSetJizuraMood(it) },
                    onJizuraStyleChange = { onSetJizuraStyle(it) },
                    onDismiss = { showFoliaSheet = false }
                )
            }

            // 分P选择弹窗（多P视频）
            if (showPageSheet) {
                ModalBottomSheet(
                    onDismissRequest = { showPageSheet = false },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = tokens.sheetShape
                ) {
                    Column(Modifier.fillMaxWidth().padding(bottom = 32.dp)) {
                        Text(
                            text = "选择分P（共 ${uiState.videoPages.size} 个）",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                        )
                        HorizontalDivider()
                        LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                            itemsIndexed(uiState.videoPages) { _, page ->
                                val isCurrent = song.page == page.page
                                ListItem(
                                    headlineContent = {
                                        Text(
                                            text = page.part.ifBlank { "P${page.page}" },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    supportingContent = { Text("P${page.page} · ${formatDuration(page.duration * 1000)}") },
                                    leadingContent = {
                                        if (isCurrent) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        } else {
                                            Text("P${page.page}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    },
                                    modifier = Modifier.clickable {
                                        showPageSheet = false
                                        onPlayVideoPage(page)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Error message display
            if (uiState.playerError != null) {
                Text(
                    text = uiState.playerError!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }

        // Playlist drawer overlay (fills entire player, on top)
        AnimatedVisibility(
            visible = showPlaylist,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier.fillMaxSize()
        ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Playlist header
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                                .statusBarsPadding(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "当前播放 (${uiState.playlist.size})",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            IconButton(onClick = { showPlaylist = false }) {
                                Icon(Icons.Filled.Close, contentDescription = "关闭")
                            }
                        }

                        HorizontalDivider()

                        // Playlist items
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            itemsIndexed(uiState.playlist) { index, songItem ->
                                val isCurrent = songItem.id == uiState.currentSong?.id
                                ListItem(
                                    headlineContent = {
                                        Text(
                                            songItem.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = if (isCurrent) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    supportingContent = {
                                        Text(
                                            songItem.artist,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingContent = {
                                        if (isCurrent) {
                                            Icon(
                                                Icons.Filled.PlayArrow,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        } else {
                                            Text(
                                                "${index + 1}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    },
                                    trailingContent = {
                                        IconButton(onClick = { onRemoveFromPlaylist(index) }) {
                                            Icon(
                                                Icons.Outlined.Close,
                                                contentDescription = "移除",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    },
                                    modifier = Modifier.clickable { onPlaySongAt(index) }
                                )
                                if (isCurrent) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

/**
 * 播放进度条 + 时间显示。
 *
 * 在组件内部窄范围收集播放位置流（播放器 250ms 轮询），位置更新时只重组本区块，
 * 避免整棵播放器 UI（全屏模糊背景/封面/控件）以 4Hz 频率重组导致动画卡顿。
 * 高潮段高亮由 [ChorusProgressBar] 按 [SongChorus] 区间绘制；无高潮点时退化为普通进度条。
 */
@Composable
private fun PlaybackProgressSection(
    positionFlow: StateFlow<Long>,
    duration: Long,
    progressBarStyle: ProgressBarStyle,
    activeColor: Color,
    inactiveColor: Color,
    isDragging: Boolean,
    onDraggingChange: (Boolean) -> Unit,
    onSeek: (Long) -> Unit,
    chorus: SongChorus? = null
) {
    val currentPosition by positionFlow.collectAsState()

    ChorusProgressBar(
        position = currentPosition,
        duration = duration,
        onSeekChange = { onDraggingChange(true); onSeek(it) },
        onSeekChangeFinished = { onDraggingChange(false) },
        chorus = chorus,
        activeColor = activeColor,
        inactiveColor = inactiveColor,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
    )

    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatDuration(currentPosition), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        Text("-${formatDuration((duration - currentPosition).coerceAtLeast(0))}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
    }
}

/**
 * Expressive 点按缩放反馈：按下时整体缩至 [pressedScale]，松开弹性回弹。
 * 规格统一走 MaterialTheme.motionScheme（Expressive MotionScheme），替代生硬的 alpha 变化。
 * 需要调用方把同一 [interactionSource] 传给 IconButton/clickable 才能感知按压态。
 */
@Composable
private fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.88f
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = expressiveFastEffects(),
        label = "press_scale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
