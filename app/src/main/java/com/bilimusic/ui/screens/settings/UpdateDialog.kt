package com.bilimusic.ui.screens.settings

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bilimusic.data.update.UpdateInfo
import com.bilimusic.ui.theme.neri.LocalNeriDesign

enum class UpdateStatus { Idle, Checking, UpdateAvailable, Latest, Error }

/** 更新弹窗的界面状态，由 SettingsViewModel 持有并驱动。 */
data class UpdateDialogUiState(
    val status: UpdateStatus = UpdateStatus.Idle,
    val info: UpdateInfo? = null,
    val message: String? = null,
    val progress: Int = 0,
    val downloading: Boolean = false,
    val downloadFailed: Boolean = false
)

@Composable
fun UpdateDialog(
    state: UpdateDialogUiState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onSkip: () -> Unit,
    onInstall: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalNeriDesign.current
    if (state.status == UpdateStatus.Idle) return

    val info = state.info
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = tokens.dialogShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                when (state.status) {
                    UpdateStatus.Checking -> "检查更新"
                    UpdateStatus.UpdateAvailable -> "发现新版本"
                    UpdateStatus.Latest -> "关于更新"
                    UpdateStatus.Error -> "更新检查失败"
                    UpdateStatus.Idle -> ""
                }
            )
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                when (state.status) {
                    UpdateStatus.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("正在检查更新…", style = MaterialTheme.typography.bodyMedium)
                    }

                    UpdateStatus.Latest -> Text(
                        "当前已是最新版本。",
                        style = MaterialTheme.typography.bodyMedium
                    )

                    UpdateStatus.Error -> Text(
                        state.message ?: "检查更新失败，请稍后重试。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    UpdateStatus.UpdateAvailable -> {
                        if (info != null) {
                            Text(
                                "新版本 v${info.version}（${info.tagName}）",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(8.dp))
                            val notes = info.notes.ifBlank { "暂无更新说明。" }
                            Text(
                                notes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 12,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (state.downloading || state.downloadFailed) {
                                Spacer(Modifier.height(12.dp))
                                if (state.downloadFailed) {
                                    Text(
                                        "下载失败，请重试。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        progress = { state.progress / 100f },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "正在下载 ${state.progress}%",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }

                    UpdateStatus.Idle -> Unit
                }
            }
        },
        confirmButton = {
            when (state.status) {
                UpdateStatus.Checking -> TextButton(onClick = onDismiss) { Text("取消") }

                UpdateStatus.Latest -> TextButton(onClick = onDismiss) { Text("关闭") }

                UpdateStatus.Error -> Row {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    TextButton(onClick = onRetry) { Text("重试") }
                }

                UpdateStatus.UpdateAvailable -> Row {
                    TextButton(onClick = onSkip) { Text("跳过此版本") }
                    TextButton(onClick = onDismiss) { Text("稍后") }
                    if (info?.apkUrl != null) {
                        Button(
                            onClick = onInstall,
                            enabled = !state.downloading
                        ) {
                            Text(if (state.downloading) "下载中…" else "下载安装")
                        }
                    } else {
                        OutlinedButton(onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW).apply {
                                        data = android.net.Uri.parse(info?.releaseUrl ?: "")
                                    }
                                )
                            }
                        }) {
                            Text("前往发布页")
                        }
                    }
                }

                UpdateStatus.Idle -> Unit
            }
        }
    )
}
