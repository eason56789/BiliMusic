package com.bilimusic.ui.screens.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bilimusic.ui.components.BiliAsyncImage
import com.bilimusic.ui.components.bottomScrollPadding
import com.bilimusic.data.download.DownloadProgress
import com.bilimusic.data.model.DownloadStatus
import com.bilimusic.data.model.DownloadTask
import com.bilimusic.ui.components.neri.NeriCard
import com.bilimusic.ui.components.neri.NeriGlassIconButton
import com.bilimusic.ui.components.neri.NeriGroupCard
import com.bilimusic.ui.components.neri.NeriGroupDivider
import com.bilimusic.ui.components.neri.NeriLargeTopBar
import com.bilimusic.ui.theme.neri.LocalNeriDesign

@Composable
fun DownloadsScreen(
    viewModel: DownloadsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val progressMap by viewModel.downloadProgress.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current

    val activeTasks = uiState.downloadTasks.filter {
        it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.PENDING
    }
    val pausedTasks = uiState.downloadTasks.filter { it.status == DownloadStatus.PAUSED }
    val completedTasks = uiState.downloadTasks.filter { it.status == DownloadStatus.COMPLETED }
    val errorTasks = uiState.downloadTasks.filter { it.status == DownloadStatus.ERROR }

    Column(modifier = Modifier.fillMaxSize()) {
        NeriLargeTopBar(
            title = "下载",
            subtitle = if (uiState.activeCount > 0) "${uiState.activeCount} 个任务进行中" else null
        )

        if (uiState.downloadTasks.isNotEmpty()) {
            NeriGroupCard(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    DownloadStatItem(label = "全部", value = uiState.downloadTasks.size.toString())
                    DownloadStatItem(label = "进行中", value = uiState.activeCount.toString())
                    DownloadStatItem(label = "已完成", value = completedTasks.size.toString())
                }
                NeriGroupDivider(startIndent = 16.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    NeriGlassIconButton(
                        icon = Icons.Filled.PlayArrow,
                        contentDescription = "全部开始",
                        onClick = { viewModel.startAll() },
                        glass = false,
                        size = 40.dp,
                        iconSize = 20.dp,
                        tint = MaterialTheme.colorScheme.primary,
                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    )
                    NeriGlassIconButton(
                        icon = Icons.Filled.Pause,
                        contentDescription = "全部暂停",
                        onClick = { viewModel.pauseAll() },
                        glass = false,
                        size = 40.dp,
                        iconSize = 20.dp,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                    )
                    NeriGlassIconButton(
                        icon = Icons.Filled.DeleteSweep,
                        contentDescription = "全部删除",
                        onClick = { viewModel.deleteAll() },
                        glass = false,
                        size = 40.dp,
                        iconSize = 20.dp,
                        tint = MaterialTheme.colorScheme.error,
                        containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                    )
                }
            }
        }

        if (uiState.downloadTasks.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(36.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        "暂无下载任务",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "在搜索结果中点击下载按钮添加",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = bottomScrollPadding(24.dp))
            ) {
                // Group: Active downloads
                if (activeTasks.isNotEmpty()) {
                    item {
                        Text(
                            "下载中",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(activeTasks, key = { it.id }) { task ->
                        DownloadTaskItem(
                            task = task,
                            progress = progressMap[task.id],
                            onPause = { viewModel.pauseDownload(task.id) },
                            onResume = { viewModel.resumeDownload(task.id) },
                            onDelete = { viewModel.deleteDownload(task.id) }
                        )
                    }
                }

                // Group: Paused
                if (pausedTasks.isNotEmpty()) {
                    item {
                        Text(
                            "已暂停",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(pausedTasks, key = { it.id }) { task ->
                        DownloadTaskItem(
                            task = task,
                            onPause = { viewModel.pauseDownload(task.id) },
                            onResume = { viewModel.resumeDownload(task.id) },
                            onDelete = { viewModel.deleteDownload(task.id) }
                        )
                    }
                }

                // Group: Completed
                if (completedTasks.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "已完成",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = { viewModel.clearCompleted() }) {
                                Text("清空已完成", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    items(completedTasks, key = { it.id }) { task ->
                        DownloadTaskItem(
                            task = task,
                            onPlay = { viewModel.playDownloadedTask(task) },
                            onRemoveTask = { viewModel.deleteDownload(task.id) },
                            onDeleteWithFile = { viewModel.deleteTaskAndFile(task.id) },
                            onShareLink = {
                                val text = viewModel.getShareText(task)
                                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, text)
                                }
                                context.startActivity(android.content.Intent.createChooser(intent, "分享"))
                            },
                            onShareFile = { viewModel.shareFile(task) }
                        )
                    }
                }

                // Group: Error
                if (errorTasks.isNotEmpty()) {
                    item {
                        Text(
                            "下载失败",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    items(errorTasks, key = { it.id }) { task ->
                        DownloadTaskItem(
                            task = task,
                            onResume = { viewModel.resumeDownload(task.id) },
                            onDelete = { viewModel.deleteDownload(task.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadStatItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DownloadTaskItem(
    task: DownloadTask,
    progress: DownloadProgress? = null,
    onPause: () -> Unit = {},
    onResume: () -> Unit = {},
    onDelete: () -> Unit = {},
    onPlay: () -> Unit = {},
    onRemoveTask: () -> Unit = {},
    onDeleteWithFile: () -> Unit = {},
    onShareLink: () -> Unit = {},
    onShareFile: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val tokens = LocalNeriDesign.current
    val progressVal = if (progress != null) {
        if (progress.totalBytes > 0) progress.downloadedBytes.toFloat() / progress.totalBytes
        else 0f
    } else if (task.totalBytes > 0) {
        task.downloadedBytes.toFloat() / task.totalBytes
    } else 0f

    NeriCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BiliAsyncImage(
                model = task.coverUrl,
                contentDescription = null,
                modifier = Modifier
                    .size(44.dp)
                    .clip(tokens.coverSmallShape),
                contentScale = ContentScale.Crop
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = colors.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))

                when (task.status) {
                    DownloadStatus.DOWNLOADING -> {
                        if (progress != null) {
                            LinearWavyProgressIndicator(
                                progress = { progressVal },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${String.format("%.2f", progressVal * 100)}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.primary
                                )
                                Text(
                                    text = formatSpeed(progress.speedBytesPerSec),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${formatSize(progress.downloadedBytes)} / ${formatSize(progress.totalBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                                if (progress.etaSeconds > 0) {
                                    Text(
                                        text = "剩余 ${formatTime(progress.etaSeconds)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    DownloadStatus.PENDING -> {
                        Text(
                            "等待中",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    DownloadStatus.PAUSED -> {
                        val pct = if (task.totalBytes > 0) task.downloadedBytes * 100 / task.totalBytes else 0
                        Text(
                            "已暂停 - ${pct}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    DownloadStatus.COMPLETED -> {
                        Text(
                            "下载完成",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.primary
                        )
                    }
                    DownloadStatus.ERROR -> {
                        Text(
                            task.errorMessage ?: "下载失败",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Action button
            when (task.status) {
                DownloadStatus.DOWNLOADING -> {
                    NeriGlassIconButton(
                        icon = Icons.Filled.Pause,
                        contentDescription = "暂停",
                        onClick = onPause,
                        glass = false,
                        size = 40.dp,
                        iconSize = 20.dp,
                        tint = colors.onSurfaceVariant,
                        containerColor = colors.onSurface.copy(alpha = 0.06f)
                    )
                }
                DownloadStatus.PAUSED, DownloadStatus.PENDING, DownloadStatus.ERROR -> {
                    NeriGlassIconButton(
                        icon = Icons.Filled.PlayArrow,
                        contentDescription = "继续",
                        onClick = onResume,
                        glass = false,
                        size = 40.dp,
                        iconSize = 20.dp,
                        tint = colors.onSurfaceVariant,
                        containerColor = colors.onSurface.copy(alpha = 0.06f)
                    )
                }
                DownloadStatus.COMPLETED -> {
                    var showMenu by remember { mutableStateOf(false) }
                    Box {
                        NeriGlassIconButton(
                            icon = Icons.Filled.MoreVert,
                            contentDescription = "更多",
                            onClick = { showMenu = true },
                            glass = false,
                            size = 40.dp,
                            iconSize = 20.dp,
                            tint = colors.onSurfaceVariant,
                            containerColor = colors.onSurface.copy(alpha = 0.06f)
                        )
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("播放") },
                                onClick = { showMenu = false; onPlay() },
                                leadingIcon = { Icon(Icons.Filled.PlayArrow, null) }
                            )
                            DropdownMenuItem(
                                text = { Text("移除任务") },
                                onClick = { showMenu = false; onRemoveTask() },
                                leadingIcon = { Icon(Icons.Filled.Close, null) }
                            )
                            DropdownMenuItem(
                                text = { Text("删除任务和文件", color = colors.error) },
                                onClick = { showMenu = false; onDeleteWithFile() },
                                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = colors.error) }
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("分享链接") },
                                onClick = { showMenu = false; onShareLink() },
                                leadingIcon = { Icon(Icons.Filled.Link, null) }
                            )
                            DropdownMenuItem(
                                text = { Text("分享音频文件") },
                                onClick = { showMenu = false; onShareFile() },
                                leadingIcon = { Icon(Icons.Filled.Share, null) }
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatSpeed(bytesPerSec: Double): String {
    val mbps = bytesPerSec / 1024 / 1024
    return "${String.format("%.2f", mbps)} MB/s"
}

private fun formatSize(bytes: Long): String {
    return when {
        bytes >= 1024 * 1024 * 1024 -> String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024))
        bytes >= 1024 * 1024 -> String.format("%.2f MB", bytes / (1024.0 * 1024))
        bytes >= 1024 -> String.format("%.2f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

private fun formatTime(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
    else String.format("%02d:%02d", m, s)
}
