package com.bilimusic.ui.screens.playlist

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.bilimusic.data.model.BilibiliFavoriteFolder
import com.bilimusic.data.model.Playlist
import com.bilimusic.ui.components.BiliAsyncImage
import com.bilimusic.ui.components.neri.NeriChoiceChip
import com.bilimusic.ui.components.neri.NeriSettingRow
import com.bilimusic.ui.components.neri.NeriSwitch
import com.bilimusic.ui.theme.neri.LocalNeriDesign

/** Clean 对话框输入框：18dp 圆角、聚焦 primary 细环、未聚焦 onSurface 12% 边 */
@Composable
private fun CleanDialogField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    singleLine: Boolean,
    maxLines: Int = 1
) {
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = singleLine,
        maxLines = maxLines,
        modifier = Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.primary,
            unfocusedBorderColor = colors.onSurface.copy(alpha = 0.12f),
            focusedLabelColor = colors.primary,
            unfocusedLabelColor = colors.onSurfaceVariant,
            focusedLeadingIconColor = colors.primary,
            unfocusedLeadingIconColor = colors.onSurfaceVariant
        )
    )
}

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
    val tokens = LocalNeriDesign.current
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = tokens.dialogShape,
        containerColor = colors.surfaceContainerHigh,
        title = { Text("创建歌单") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CleanDialogField(
                    value = name,
                    onValueChange = onNameChange,
                    label = "歌单名称",
                    singleLine = true
                )
                CleanDialogField(
                    value = description,
                    onValueChange = onDescriptionChange,
                    label = "歌单描述（可选）",
                    singleLine = false,
                    maxLines = 3
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = name.isNotBlank()) {
                Text("创建", color = colors.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceVariant)
            }
        }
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
    val tokens = LocalNeriDesign.current
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = tokens.dialogShape,
        containerColor = colors.surfaceContainerHigh,
        title = { Text("编辑歌单") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BiliAsyncImage(
                        model = coverUrl,
                        contentDescription = "歌单封面",
                        modifier = Modifier.size(64.dp).clip(tokens.coverLargeShape)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        TextButton(onClick = onPickImage) {
                            Text("选择图片", color = colors.primary)
                        }
                        TextButton(onClick = { onCoverChange(null) }) {
                            Text("使用首曲封面", color = colors.onSurfaceVariant)
                        }
                    }
                }
                CleanDialogField(
                    value = name,
                    onValueChange = onNameChange,
                    label = "歌单名称",
                    singleLine = true
                )
                CleanDialogField(
                    value = description,
                    onValueChange = onDescriptionChange,
                    label = "歌单描述",
                    singleLine = false,
                    maxLines = 3
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = name.isNotBlank()) {
                Text("保存", color = colors.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceVariant)
            }
        }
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
    val tokens = LocalNeriDesign.current
    val colors = MaterialTheme.colorScheme
    val available = playlists.filter { it.id != excludedPlaylistId }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = tokens.dialogShape,
        containerColor = colors.surfaceContainerHigh,
        title = { Text(if (isCopyMode) "复制到歌单" else "移动到歌单") },
        text = {
            if (available.isEmpty()) {
                Text("没有可用的歌单", color = colors.onSurfaceVariant)
            } else {
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(count = available.size) { index ->
                        val target = available[index]
                        NeriSettingRow(
                            title = target.name,
                            subtitle = "${target.songCount} 首",
                            onClick = { onTargetSelected(target.id) },
                            showChevron = false
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceVariant)
            }
        }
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
    val tokens = LocalNeriDesign.current
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = tokens.dialogShape,
        containerColor = colors.surfaceContainerHigh,
        title = { Text("同步哔哩哔哩收藏夹") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeriChoiceChip(
                        text = "从B站拉取",
                        selected = direction == 0,
                        onClick = { onDirectionChange(0) }
                    )
                    NeriChoiceChip(
                        text = "推送到B站",
                        selected = direction == 1,
                        onClick = { onDirectionChange(1) }
                    )
                }
                Text("选择收藏夹", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                if (loadingFolders) {
                    Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.CircularProgressIndicator()
                    }
                } else if (folders.isEmpty()) {
                    Text("暂无收藏夹，请先在哔哩哔哩添加收藏", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                } else {
                    LazyColumn(Modifier.heightIn(max = 200.dp)) {
                        items(count = folders.size) { index ->
                            val folder = folders[index]
                            NeriSettingRow(
                                title = folder.title,
                                subtitle = "${folder.songCount} 首",
                                onClick = { onFolderSelected(folder.id) },
                                showChevron = false,
                                trailing = {
                                    RadioButton(
                                        selected = selectedFolderId == folder.id,
                                        onClick = { onFolderSelected(folder.id) },
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = colors.primary,
                                            unselectedColor = colors.onSurfaceVariant
                                        )
                                    )
                                }
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NeriSwitch(checked = deleteMode, onCheckedChange = onDeleteModeChange)
                    Spacer(Modifier.width(8.dp))
                    Text("删除式同步（删除另一侧不存在的歌曲）", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = selectedFolderId != null && !loadingFolders) {
                Text("同步", color = colors.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceVariant)
            }
        }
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
    val tokens = LocalNeriDesign.current
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = tokens.dialogShape,
        containerColor = colors.surfaceContainerHigh,
        title = { Text("差异较大") },
        text = { Text("本次同步将新增 $addCount 首，删除 $removeCount 首，是否继续？") },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("继续", color = colors.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceVariant)
            }
        }
    )
}

// ===== 删除歌单确认 =====
@Composable
internal fun DeletePlaylistConfirmDialog(
    name: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalNeriDesign.current
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = tokens.dialogShape,
        containerColor = colors.surfaceContainerHigh,
        icon = { Icon(Icons.Filled.Delete, null, tint = colors.error) },
        title = { Text("删除歌单") },
        text = { Text("确定要删除「$name」吗？歌曲不会被删除。") },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", color = colors.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceVariant)
            }
        }
    )
}
