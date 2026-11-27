package com.bilimusic.ui.screens.playlist

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import com.bilimusic.data.model.Playlist
import com.bilimusic.ui.theme.bounceSpring
import com.bilimusic.ui.theme.bounceSpringIntOffset

private const val RECENT_PLAYLIST_MARKER = "__recent__"

/** 详情页参数：集中处理虚拟歌单（最近播放/已下载）的门控 */
internal data class DetailArgs(
    val id: String,
    val displayName: String,
    val playlist: Playlist?
) {
    val isVirtual: Boolean get() = playlist == null
    val favoriteFolderId: Long? get() = playlist?.favoriteFolderId
    val canEdit: Boolean get() = !isVirtual
    val canDelete: Boolean get() = !isVirtual
    val canReorder: Boolean get() = !isVirtual
    val canSync: Boolean get() = favoriteFolderId != null
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PlaylistScreen(
    viewModel: PlaylistViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    // 编辑歌单封面选图
    val coverPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) viewModel.pickCoverImage(uri) }

    // 单曲"添加到歌单"标记：关闭目标对话框后退出多选，避免"取消后留一行选中"
    var singleAddPending by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.showTargetPlaylistDialog) {
        if (!uiState.showTargetPlaylistDialog && singleAddPending) {
            singleAddPending = false
            viewModel.exitSelectionMode()
        }
    }

    LaunchedEffect(uiState.error) {
        uiState.error?.let { Toast.makeText(context, "$it (・∀・)", Toast.LENGTH_LONG).show(); viewModel.clearError() }
    }

    BackHandler(enabled = uiState.isShowingDetail) { viewModel.hidePlaylistDetail() }

    // 集中推导当前详情参数（虚拟歌单门控）
    val detailArgs = remember(uiState.selectedPlaylistId, uiState.playlists) {
        val pid = uiState.selectedPlaylistId
        when {
            pid == null -> null
            pid == RECENT_PLAYLIST_MARKER -> DetailArgs(pid, "最近播放", null)
            pid == PlaylistViewModel.DOWNLOADED_PLAYLIST_MARKER -> DetailArgs(pid, "已下载", null)
            else -> uiState.playlists.find { it.id == pid }?.let { DetailArgs(it.id, it.name, it) }
        }
    }

    SharedTransitionLayout {
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = if (uiState.isShowingDetail && detailArgs != null) detailArgs.id else null,
                transitionSpec = {
                    val dir = if (targetState != null) 1 else -1
                    (slideInHorizontally(bounceSpringIntOffset()) { w -> w * dir } + fadeIn(bounceSpring())) togetherWith
                            (slideOutHorizontally(bounceSpringIntOffset()) { w -> -w * dir } + fadeOut(bounceSpring()))
                },
                label = "playlist_transition"
            ) { animPid ->
                if (animPid != null && detailArgs != null) {
                    val args = detailArgs
                    // 不用共享元素转场（sharedElement 动画期间会丢圆角），封面作为普通卡片随转场滑动
                    val coverModifier: Modifier = Modifier
                    val playlistCoverUrl = uiState.playlists.find { it.id == args.id }?.coverUrl
                    PlaylistDetailScreen(
                        args = args,
                        songs = uiState.currentPlaylistSongs,
                        playlistCoverUrl = playlistCoverUrl,
                        downloadedSongIds = uiState.downloadedSongIds,
                        isSelecting = uiState.isSelecting,
                        selectedSongIds = uiState.selectedSongIds,
                        isSyncing = uiState.isSyncing,
                        onBack = { viewModel.hidePlaylistDetail() },
                        onPlayAll = {
                            when {
                                args.isVirtual && args.id == RECENT_PLAYLIST_MARKER -> viewModel.playAllRecent()
                                args.isVirtual -> viewModel.playDownloadedSong(0)
                                else -> viewModel.playPlaylist(args.id)
                            }
                        },
                        onPlaySong = { index ->
                            when {
                                args.isVirtual && args.id == RECENT_PLAYLIST_MARKER -> viewModel.playRecentSong(index)
                                args.isVirtual -> viewModel.playDownloadedSong(index)
                                else -> viewModel.playPlaylist(args.id, index)
                            }
                        },
                        onRemoveSong = { songId ->
                            if (args.isVirtual) viewModel.removeDownloadedSong(songId)
                            else viewModel.removeSongFromPlaylist(args.id, songId)
                        },
                        onDeletePlaylist = { if (args.canDelete) viewModel.deletePlaylist(args.id) },
                        onToggleSelect = { viewModel.toggleSongSelection(it) },
                        onEnterSelection = { viewModel.enterSelectionMode(it) },
                        onSelectAll = { viewModel.selectAllSongs() },
                        onExitSelection = { viewModel.exitSelectionMode() },
                        onShowCopyDialog = { isCopy -> viewModel.showCopyDialog(isCopy) },
                        onBatchDownload = { viewModel.batchDownloadSongs() },
                        onBatchRemove = { if (args.isVirtual) viewModel.batchRemoveDownloaded() else viewModel.batchRemoveSongs() },
                        onDownloadSong = { viewModel.downloadSong(it) },
                        onAddToPlaylist = { songId ->
                            singleAddPending = true
                            viewModel.toggleSongSelection(songId)
                            viewModel.showCopyDialog(false)
                        },
                        onCommitOrder = { ids -> if (args.canReorder) viewModel.commitSongOrder(args.id, ids) },
                        onEdit = { if (args.canEdit) viewModel.showEditPlaylist() },
                        onSync = { if (args.canSync) viewModel.showSyncDialog() },
                        coverSharedModifier = coverModifier
                    )
                } else {
                    val getCoverModifier: @Composable (Playlist) -> Modifier = { Modifier }
                    PlaylistListScreen(
                        playlists = uiState.playlists,
                        selectedTab = uiState.selectedTab,
                        isGridView = uiState.isGridView,
                        recentSongs = uiState.recentSongs,
                        downloadedCount = uiState.completedDownloads.size,
                        gridCardBackgroundAlpha = uiState.gridCardBackgroundAlpha,
                        onTabSelected = { viewModel.setPlaylistTab(it) },
                        onToggleGridView = { viewModel.toggleGridView() },
                        onCreatePlaylist = { viewModel.showCreatePlaylist() },
                        onOpenRecent = { viewModel.showRecentPlaylist() },
                        onOpenDownloaded = { viewModel.showDownloadedPlaylist() },
                        onPlaylistClick = { viewModel.showPlaylistDetail(it.id) },
                        onDeletePlaylist = { viewModel.deletePlaylist(it.id) },
                        coverSharedModifier = getCoverModifier
                    )
                }
            }
        }
    }

    // ===== 对话框分发 =====
    if (uiState.isCreatingPlaylist) {
        CreatePlaylistDialog(
            name = uiState.newPlaylistName,
            description = uiState.newPlaylistDescription,
            onNameChange = { viewModel.setNewPlaylistName(it) },
            onDescriptionChange = { viewModel.setNewPlaylistDescription(it) },
            onConfirm = { viewModel.createPlaylist() },
            onDismiss = { viewModel.hideCreatePlaylist() }
        )
    }
    if (uiState.isEditingPlaylist) {
        EditPlaylistDialog(
            name = uiState.editName,
            description = uiState.editDescription,
            coverUrl = uiState.editCoverUrl,
            onNameChange = { viewModel.setEditName(it) },
            onDescriptionChange = { viewModel.setEditDescription(it) },
            onCoverChange = { viewModel.setEditCoverUrl(it) },
            onPickImage = {
                coverPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onSave = { viewModel.saveEditPlaylist() },
            onDismiss = { viewModel.hideEditPlaylist() }
        )
    }
    if (uiState.showTargetPlaylistDialog) {
        TargetPlaylistDialog(
            isCopyMode = uiState.isCopyMode,
            playlists = uiState.playlists,
            excludedPlaylistId = uiState.selectedPlaylistId,
            onTargetSelected = { viewModel.batchCopyOrMoveToPlaylist(it) },
            onDismiss = { viewModel.hideTargetDialog() }
        )
    }
    if (uiState.showSyncDialog) {
        SyncDialog(
            direction = uiState.syncDirection,
            deleteMode = uiState.syncDeleteMode,
            folders = uiState.syncFolders,
            selectedFolderId = uiState.syncSelectedFolderId,
            loadingFolders = uiState.syncLoadingFolders,
            onDirectionChange = { viewModel.setSyncDirection(it) },
            onDeleteModeChange = { viewModel.setSyncDeleteMode(it) },
            onFolderSelected = { viewModel.setSyncSelectedFolder(it) },
            onConfirm = { viewModel.startSync() },
            onDismiss = { viewModel.hideSyncDialog() }
        )
    }
    if (uiState.showSyncDiffWarning) {
        SyncDiffWarningDialog(
            addCount = uiState.syncDiffAdd,
            removeCount = uiState.syncDiffRemove,
            onConfirm = { viewModel.confirmSync() },
            onDismiss = { viewModel.hideSyncDiffWarning() }
        )
    }
}
