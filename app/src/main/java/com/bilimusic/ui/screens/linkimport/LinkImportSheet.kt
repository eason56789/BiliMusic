package com.bilimusic.ui.screens.linkimport

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bilimusic.data.model.LinkImportResult

/**
 * 链接导入面板（全屏 Column 覆盖层，由宿主以 overlay 状态 + BackHandler 接入）。
 *
 * 输入 / 粘贴剪贴板 / 导入进度 / 结果（新增 N 首 · 跳过 M 首）/ 失败原因 / 最近导入历史。
 * 导入成功后通过 [onImported] 回调上交结果，页面本体不直接操作播放器单例。
 */
@Composable
fun LinkImportSheet(
    viewModel: LinkImportViewModel = hiltViewModel(),
    onDismiss: () -> Unit = {},
    onImported: (LinkImportResult) -> Unit = {}
) {
    val input by viewModel.input.collectAsState()
    val isImporting by viewModel.isImporting.collectAsState()
    val result by viewModel.result.collectAsState()
    val error by viewModel.error.collectAsState()
    val history by viewModel.history.collectAsState()
    val clipboard = LocalClipboardManager.current

    BackHandler { onDismiss() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 顶部栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("通过链接导入歌单", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = "关闭", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = viewModel::onInputChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("粘贴歌单分享链接（网易云 / QQ音乐 / 酷狗）") },
                leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
                trailingIcon = {
                    Row {
                        IconButton(onClick = {
                            val text = clipboard.getText()?.text.orEmpty()
                            if (text.isNotBlank()) viewModel.onInputChange(text)
                        }) {
                            Icon(Icons.Filled.ContentPaste, contentDescription = "粘贴剪贴板")
                        }
                        if (input.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onInputChange("") }) {
                                Icon(Icons.Filled.Close, contentDescription = "清除")
                            }
                        }
                    }
                },
                singleLine = false,
                shape = MaterialTheme.shapes.extraLarge,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                )
            )

            // 支持范围说明
            Text(
                text = "支持网易云 / QQ音乐 / 酷狗歌单分享链接：\n" +
                    "网易云：music.163.com/#/playlist?id=xxx、163cn.tv 短链\n" +
                    "QQ音乐：y.qq.com/n/ryqq/playlist/xxx\n" +
                    "酷狗：kugou.com 歌单链接；单曲链接暂不支持导入",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // 导入结果
            result?.let { imported ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                "导入成功",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                "《${imported.title}》 · 新增 ${(imported.songCount - imported.skipped).coerceAtLeast(0)} 首 · 跳过 ${imported.skipped} 首",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
                LaunchedEffect(imported) { onImported(imported) }
            }

            // 失败原因
            error?.let { message ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Text(
                            message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 导入按钮
            Button(
                onClick = { viewModel.importLink() },
                enabled = !isImporting && input.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isImporting) {
                    LoadingIndicator(Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("导入中…")
                } else {
                    Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("导入")
                }
            }

            // 最近导入历史
            if (history.isNotEmpty()) {
                Text(
                    "最近导入",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(history, key = { it }) { link ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    link,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            },
                            leadingContent = {
                                Icon(
                                    Icons.Filled.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            modifier = Modifier.clickable { viewModel.fillFromHistory(link) },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
                        )
                    }
                }
            }
        }
    }
}
