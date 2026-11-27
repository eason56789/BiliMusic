package com.bilimusic.ui.screens.playlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.bilimusic.data.model.BilibiliFavoriteFolder
import com.bilimusic.data.model.Playlist
import com.bilimusic.ui.components.BiliAsyncImage

// ===== 创建歌单 =====
@Composable
internal fun CreatePlaylistDialog(
    name: String,
    description: String,
    onNameChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("创建歌单") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    label = { Text("歌单名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = onDescriptionChange,
                    label = { Text("歌单描述（可选）") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = name.isNotBlank()) { Text("创建") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

// ===== 编辑歌单 =====
@Composable
internal fun EditPlaylistDialog(
    name: String,
    description: String,
    coverUrl: String?,
    onNameChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onCoverChange: (String?) -> Unit,
    onPickImage: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑歌单") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BiliAsyncImage(
                        model = coverUrl,
                        contentDescription = "歌单封面",
                        modifier = Modifier.size(64.dp).clip(MaterialTheme.shapes.small)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        TextButton(onClick = onPickImage) { Text("选择图片") }
                        TextButton(onClick = { onCoverChange(null) }) { Text("使用首曲封面") }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    label = { Text("歌单名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = onDescriptionChange,
                    label = { Text("歌单描述") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = name.isNotBlank()) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

// ===== 目标歌单选择（复制/移动）=====
@Composable
internal fun TargetPlaylistDialog(
    isCopyMode: Boolean,
    playlists: List<Playlist>,
    excludedPlaylistId: String?,
    onTargetSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isCopyMode) "复制到歌单" else "移动到歌单") },
        text = {
            val available = playlists.filter { it.id != excludedPlaylistId }
            if (available.isEmpty()) {
                Text("没有可用的歌单")
            } else {
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(count = available.size) { index ->
                        val target = available[index]
                        ListItem(
                            headlineContent = { Text(target.name) },
                            supportingContent = { Text("${target.songCount} 首") },
                            modifier = Modifier.clickable { onTargetSelected(target.id) }
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

// ===== 同步（阶段1：方向/收藏夹/删除式）=====
@Composable
internal fun SyncDialog(
    direction: Int,
    deleteMode: Boolean,
    folders: List<BilibiliFavoriteFolder>,
    selectedFolderId: Long?,
    loadingFolders: Boolean,
    onDirectionChange: (Int) -> Unit,
    onDeleteModeChange: (Boolean) -> Unit,
    onFolderSelected: (Long) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("同步哔哩哔哩收藏夹") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = direction == 0,
                        onClick = { onDirectionChange(0) },
                        label = { Text("从B站拉取") }
                    )
                    FilterChip(
                        selected = direction == 1,
                        onClick = { onDirectionChange(1) },
                        label = { Text("推送到B站") }
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text("选择收藏夹", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                if (loadingFolders) {
                    Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                        LoadingIndicator()
                    }
                } else if (folders.isEmpty()) {
                    Text("暂无收藏夹，请先在哔哩哔哩添加收藏", style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyColumn(Modifier.heightIn(max = 200.dp)) {
                        items(count = folders.size) { index ->
                            val folder = folders[index]
                            ListItem(
                                headlineContent = { Text(folder.title) },
                                supportingContent = { Text("${folder.songCount} 首") },
                                leadingContent = {
                                    RadioButton(
                                        selected = selectedFolderId == folder.id,
                                        onClick = { onFolderSelected(folder.id) }
                                    )
                                },
                                modifier = Modifier.clickable { onFolderSelected(folder.id) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = deleteMode, onCheckedChange = onDeleteModeChange)
                    Spacer(Modifier.width(8.dp))
                    Text("删除式同步（删除另一侧不存在的歌曲）", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = selectedFolderId != null && !loadingFolders) { Text("同步") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

// ===== 同步差异过大警告（阶段2）=====
@Composable
internal fun SyncDiffWarningDialog(
    addCount: Int,
    removeCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("差异较大") },
        text = { Text("本次同步将新增 $addCount 首，删除 $removeCount 首，是否继续？") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("继续") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

// ===== 删除歌单确认 =====
@Composable
internal fun DeletePlaylistConfirmDialog(
    name: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.AccountCircle, null) },
        title = { Text("删除歌单") },
        text = { Text("确定要删除「$name」吗？歌曲不会被删除。") },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("删除", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
