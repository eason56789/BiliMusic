package com.bilimusic.ui.screens.playlist

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPasteGo
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.bilimusic.data.model.Music
import com.bilimusic.ui.components.BiliAsyncImage
import com.bilimusic.ui.components.bottomScrollPadding
import com.bilimusic.ui.components.neri.NeriSongRow
import com.bilimusic.ui.theme.bounceSpring
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlaylistDetailScreen(
    args: DetailArgs,
    songs: List<Music>,
    playlistCoverUrl: String? = null,
    downloadedSongIds: Set<String>,
    isSelecting: Boolean,
    selectedSongIds: Set<String>,
    isSyncing: Boolean,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onRemoveSong: (String) -> Unit,
    onDeletePlaylist: () -> Unit,
    onToggleSelect: (String) -> Unit,
    onEnterSelection: (String) -> Unit,
    onSelectAll: () -> Unit,
    onExitSelection: () -> Unit,
    onShowCopyDialog: (Boolean) -> Unit,
    onBatchDownload: () -> Unit,
    onBatchRemove: () -> Unit,
    onDownloadSong: (String) -> Unit,
    onAddToPlaylist: (String) -> Unit,
    onCommitOrder: (List<String>) -> Unit,
    onEdit: () -> Unit,
    onSync: () -> Unit,
    coverSharedModifier: Modifier = Modifier
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }

    // ===== 拖拽排序状态 =====
    val listState = rememberLazyListState()
    var localOrderById by remember { mutableStateOf<List<String>?>(null) }
    if (isSelecting && localOrderById == null) localOrderById = songs.map { it.id }
    if (!isSelecting && localOrderById != null) localOrderById = null
    val handleExitSelection = {
        localOrderById?.let(onCommitOrder)
        onExitSelection()
    }
    var draggedId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val latestOrder by rememberUpdatedState(localOrderById)
    val latestListState by rememberUpdatedState(listState)

    // 拖拽到列表边缘自动滚动
    LaunchedEffect(draggedId, dragOffsetY) {
        val id = draggedId ?: return@LaunchedEffect
        val info = latestListState.layoutInfo
        val item = info.visibleItemsInfo.find { it.key == id } ?: return@LaunchedEffect
        val draggedTop = item.offset + dragOffsetY.roundToInt()
        val threshold = item.size
        if (draggedTop < info.viewportStartOffset + threshold) {
            latestListState.dispatchRawDelta(-item.size.toFloat())
        } else if (draggedTop + item.size > info.viewportEndOffset - threshold) {
            latestListState.dispatchRawDelta(item.size.toFloat())
        }
    }

    val displaySongs: List<Music> = if (isSelecting && localOrderById != null) {
        val songMap = songs.associateBy { it.id }
        localOrderById!!.mapNotNull { songMap[it] }
    } else songs

    Column(Modifier.fillMaxSize()) {
        // 多选顶栏
        AnimatedVisibility(
            visible = isSelecting,
            enter = fadeIn(bounceSpring()) + expandVertically(),
            exit = fadeOut(bounceSpring()) + shrinkVertically()
        ) {
            SelectionTopBar(
                selectedCount = selectedSongIds.size,
                onSelectAll = onSelectAll,
                onDownload = onBatchDownload,
                onCopy = { onShowCopyDialog(false) },
                onMove = { onShowCopyDialog(true) },
                onRemove = onBatchRemove,
                onExit = handleExitSelection
            )
        }

        // 顶部英雄头
        if (!isSelecting) {
            DetailHeroHeader(
                name = args.displayName,
                songCount = songs.size,
                coverUrl = playlistCoverUrl ?: songs.firstOrNull()?.coverUrl,
                coverSharedModifier = coverSharedModifier,
                isSyncing = isSyncing,
                canEdit = args.canEdit,
                canDelete = args.canDelete,
                canSync = args.canSync,
                onBack = onBack,
                onPlayAll = onPlayAll,
                onEdit = onEdit,
                onSync = onSync,
                onDelete = { showDeleteConfirm = true }
            )
        }

        // 歌曲列表
        if (songs.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("歌单为空", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = bottomScrollPadding(24.dp))) {
                itemsIndexed(displaySongs, key = { _, s -> s.id }) { index, song ->
                    val dragModifier = if (isSelecting && args.canReorder) {
                        Modifier
                            .zIndex(if (draggedId == song.id) 1f else 0f)
                            .offset { IntOffset(0, if (draggedId == song.id) dragOffsetY.roundToInt() else 0) }
                            .pointerInput(song.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { draggedId = song.id; dragOffsetY = 0f },
                                    onDrag = { change, dragAmount ->
                                        change.consume(); dragOffsetY += dragAmount.y
                                        val order = latestOrder ?: return@detectDragGesturesAfterLongPress
                                        val curIdx = order.indexOf(song.id)
                                        if (curIdx < 0) return@detectDragGesturesAfterLongPress
                                        val itemInfo = latestListState.layoutInfo.visibleItemsInfo.find { it.key == song.id }
                                        val itemH = itemInfo?.size?.toFloat() ?: return@detectDragGesturesAfterLongPress
                                        if (itemH <= 0f) return@detectDragGesturesAfterLongPress
                                        val delta = (dragOffsetY / itemH).roundToInt()
                                        val target = (curIdx + delta).coerceIn(0, order.lastIndex)
                                        if (target != curIdx) {
                                            val newOrder = order.toMutableList()
                                            val moved = newOrder.removeAt(curIdx)
                                            newOrder.add(target, moved)
                                            localOrderById = newOrder
                                            dragOffsetY -= delta * itemH
                                        }
                                    },
                                    onDragEnd = { draggedId = null; dragOffsetY = 0f },
                                    onDragCancel = { draggedId = null; dragOffsetY = 0f }
                                )
                            }
                    } else Modifier

                    SongRow(
                        song = song,
                        isSelecting = isSelecting,
                        isChecked = selectedSongIds.contains(song.id),
                        isDownloaded = song.id in downloadedSongIds,
                        reorderEnabled = args.canReorder,
                        modifier = dragModifier,
                        onToggleSelect = { onToggleSelect(song.id) },
                        onPlay = { onPlaySong(index) },
                        onDownload = { onDownloadSong(song.id) },
                        onAddToPlaylist = { onAddToPlaylist(song.id) },
                        onRemove = { onRemoveSong(song.id) },
                        onLongPress = { onEnterSelection(song.id) }
                    )
                }
            }
        }
    }

    if (showDeleteConfirm) {
        DeletePlaylistConfirmDialog(
            name = args.displayName,
            onConfirm = { showDeleteConfirm = false; onDeletePlaylist() },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

// ===== 歌曲行 =====
@Composable
private fun SongRow(
    song: Music,
    isSelecting: Boolean,
    isChecked: Boolean,
    isDownloaded: Boolean,
    reorderEnabled: Boolean,
    modifier: Modifier = Modifier,
    onToggleSelect: () -> Unit,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRemove: () -> Unit,
    onLongPress: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    if (isSelecting) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clickable { onToggleSelect() }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = isChecked, onCheckedChange = { onToggleSelect() })
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    song.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall, color = colors.onSurface
                )
                Text(
                    song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant
                )
            }
            Icon(
                Icons.Filled.DragHandle, contentDescription = "拖动排序",
                tint = colors.onSurfaceVariant.copy(alpha = if (reorderEnabled) 1f else 0.4f)
            )
        }
        return
    }

    var showMoreMenu by remember { mutableStateOf(false) }
    Box {
    NeriSongRow(
        title = song.title,
        subtitle = song.artist,
        onClick = onPlay,
        modifier = modifier,
        coverUrl = song.coverUrl,
        onLongClick = onLongPress,
        trailing = {
            IconButton(onClick = onPlay) {
                Icon(Icons.Filled.PlayArrow, "播放", Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            }
            IconButton(onClick = onDownload) {
                Icon(Icons.Filled.Download, "下载", Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            }
        },
        onMoreClick = { showMoreMenu = true },
        footer = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (song.source == "NETEASE") {
                    Spacer(Modifier.width(4.dp))
                    Text("网易云", style = MaterialTheme.typography.labelSmall, color = colors.primary)
                }
                if (isDownloaded) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Filled.CheckCircle, contentDescription = "已下载",
                        modifier = Modifier.size(14.dp), tint = colors.primary
                    )
                }
            }
        }
    )
        MoreMenu(song, onAddToPlaylist, onRemove, expanded = showMoreMenu, onDismiss = { showMoreMenu = false })
    }
}

// ===== 更多菜单（处理 null bvid）=====
@Composable
private fun MoreMenu(song: Music, onAddToPlaylist: () -> Unit, onRemove: () -> Unit, expanded: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val tokens = LocalNeriDesign.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = tokens.menuShape
    ) {
        DropdownMenuItem(
            text = { Text("添加到歌单") },
            onClick = { onDismiss(); onAddToPlaylist() },
            leadingIcon = { Icon(Icons.Filled.PlaylistAdd, null) }
        )
        if (song.bvid != null) {
            DropdownMenuItem(
                text = { Text("在哔哩哔哩App中打开") },
                onClick = {
                    onDismiss()
                    try {
                        context.startActivity(
                            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("bilibili://video/${song.bvid}"))
                                .setPackage("tv.danmaku.bili")
                        )
                    } catch (_: Exception) {
                        context.startActivity(
                            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.bilibili.com/video/${song.bvid}"))
                        )
                    }
                },
                leadingIcon = { Icon(Icons.Filled.OpenInBrowser, null) }
            )
        }
        DropdownMenuItem(
            text = { Text("分享") },
            onClick = {
                onDismiss()
                val text = if (song.source == "NETEASE")
                    "【${song.title}】- ${song.artist}\nhttps://music.163.com/song?id=${song.neteaseId ?: ""}"
                else
                    "【${song.title}】- ${song.artist}\nhttps://www.bilibili.com/video/${song.bvid}"
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, text)
                }
                context.startActivity(android.content.Intent.createChooser(intent, "分享"))
            },
            leadingIcon = { Icon(Icons.Filled.Share, null) }
        )
        DropdownMenuItem(
            text = { Text("移除") },
            onClick = { onDismiss(); onRemove() },
            leadingIcon = { Icon(Icons.Filled.Delete, null) }
        )
    }
}

// ===== 多选顶栏 =====
@Composable
private fun SelectionTopBar(
    selectedCount: Int,
    onSelectAll: () -> Unit,
    onDownload: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRemove: () -> Unit,
    onExit: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), color = colors.surfaceContainerHigh) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onSelectAll, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("全选", color = colors.primary)
                }
                IconButton(onClick = onDownload, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.Download, "下载", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                }
                IconButton(onClick = onCopy, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.ContentCopy, "复制到", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                }
                IconButton(onClick = onMove, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.ContentPasteGo, "剪切到", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                }
                IconButton(onClick = onRemove, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.Delete, "移除", Modifier.size(20.dp), tint = colors.error)
                }
                IconButton(onClick = onExit, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.Close, "退出多选", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                }
            }
            Text("已选 $selectedCount 项", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp))
        }
    }
}

// ===== 顶部英雄头 =====
@Composable
private fun DetailHeroHeader(
    name: String,
    songCount: Int,
    coverUrl: String?,
    coverSharedModifier: Modifier,
    isSyncing: Boolean,
    canEdit: Boolean,
    canDelete: Boolean,
    canSync: Boolean,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onEdit: () -> Unit,
    onSync: () -> Unit,
    onDelete: () -> Unit
) {
    val tokens = LocalNeriDesign.current
    // 背景层向上越绘到屏幕顶部：内容区被外层 Scaffold 的状态栏内边距整体下推，
    // 英雄头上移的 25dp 盖不住状态栏区域，顶部会露出一条空隙。
    // 越绘量取头部实际距窗口顶部的距离（实测几何，不依赖具体 inset 来源），
    // 保证任何内边距组合下背景都正好铺到屏幕最顶端。
    var heroTopPx by remember { mutableFloatStateOf(0f) }
    val heroTopDp = with(LocalDensity.current) { heroTopPx.toDp() }
    Box(
        Modifier
            .fillMaxWidth()
            .height(250.dp)
            .offset(y = (-25).dp)
            .onGloballyPositioned { heroTopPx = it.positionInRoot().y }
    ) {
        // 背景层：模糊首曲封面
        // 注意必须用 requiredHeight：普通 height 会被父 Box 固定 250dp 的约束钳制，
        // 越绘尺寸不生效，背景只是整体上移、顶部仍有缝隙且底部缺一块
        if (coverUrl != null) {
            BiliAsyncImage(model = coverUrl, null, Modifier.fillMaxWidth().requiredHeight(250.dp + heroTopDp).offset(y = -heroTopDp).blur(30.dp).alpha(0.7f), ContentScale.Crop)
            Box(Modifier.fillMaxWidth().requiredHeight(250.dp + heroTopDp).offset(y = -heroTopDp).background(Color.Black.copy(alpha = 0.4f)))
        } else {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh))
        }
        // 顶部操作栏
        Row(
            Modifier.fillMaxWidth().padding(4.dp).statusBarsPadding(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White) }
            Row {
                IconButton(onClick = onPlayAll, enabled = songCount > 0) { Icon(Icons.Filled.PlayArrow, "播放全部", tint = Color.White) }
                if (canEdit) IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, "编辑歌单", tint = Color.White) }
                if (canSync) {
                    IconButton(onClick = onSync, enabled = !isSyncing) {
                        if (isSyncing) LoadingIndicator(Modifier.size(20.dp), color = Color.White)
                        else Icon(Icons.Filled.Sync, "同步收藏夹", tint = Color.White)
                    }
                }
                if (canDelete) IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "删除", tint = Color.White) }
            }
        }
        // 底部信息
        Row(Modifier.fillMaxSize().padding(16.dp), verticalAlignment = Alignment.Bottom) {
            Box(
                modifier = Modifier
                    .size(100.dp)
                    .clip(tokens.coverLargeShape)
                    .then(coverSharedModifier),
            ) {
                if (coverUrl != null) {
                    BiliAsyncImage(coverUrl, "封面", Modifier.fillMaxSize(), ContentScale.Crop)
                } else {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.QueueMusic, null, Modifier.size(40.dp), tint = Color.White)
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text("$songCount 首", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(0.8f))
            }
        }
    }
}
