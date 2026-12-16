package com.bilimusic.ui.screens.linkimport

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bilimusic.data.model.LinkImportResult
import com.bilimusic.ui.components.FrostedBackground
import com.bilimusic.ui.components.neri.NeriCard
import com.bilimusic.ui.components.neri.NeriLargeTopBar
import com.bilimusic.ui.components.neri.NeriSettingRow
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import com.bilimusic.ui.theme.neri.cleanTintedAccent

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
    val tokens = LocalNeriDesign.current
    val colors = MaterialTheme.colorScheme

    BackHandler { onDismiss() }

    FrostedBackground(
        modifier = Modifier.fillMaxSize(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        tintAlpha = 0.96f
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 顶部栏
            NeriLargeTopBar(
                title = "通过链接导入歌单",
                actions = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭", tint = colors.onSurfaceVariant)
                    }
                }
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = tokens.pageHorizontalPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = viewModel::onInputChange,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("粘贴歌单分享链接（网易云 / QQ音乐 / 酷狗）") },
                    leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null, tint = colors.onSurfaceVariant) },
                    trailingIcon = {
                        Row {
                            IconButton(onClick = {
                                val text = clipboard.getText()?.text.orEmpty()
                                if (text.isNotBlank()) viewModel.onInputChange(text)
                            }) {
                                Icon(Icons.Filled.ContentPaste, contentDescription = "粘贴剪贴板", tint = colors.onSurfaceVariant)
                            }
                            if (input.isNotEmpty()) {
                                IconButton(onClick = { viewModel.onInputChange("") }) {
                                    Icon(Icons.Filled.Close, contentDescription = "清除", tint = colors.onSurfaceVariant)
                                }
                            }
                        }
                    },
                    singleLine = false,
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

                // 支持范围说明
                Text(
                    text = "支持网易云 / QQ音乐 / 酷狗歌单分享链接：\n" +
                        "网易云：music.163.com/#/playlist?id=xxx、163cn.tv 短链\n" +
                        "QQ音乐：y.qq.com/n/ryqq/playlist/xxx\n" +
                        "酷狗：kugou.com 歌单链接；单曲链接暂不支持导入",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )

                // 导入结果
                result?.let { imported ->
                    NeriCard(
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.cleanTintedAccent(0.14f)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = colors.primary
                            )
                            Column {
                                Text(
                                    "导入成功",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.onSurface
                                )
                                Text(
                                    "《${imported.title}》 · 新增 ${(imported.songCount - imported.skipped).coerceAtLeast(0)} 首 · 跳过 ${imported.skipped} 首",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                    LaunchedEffect(imported) { onImported(imported) }
                }

                // 失败原因
                error?.let { message ->
                    NeriCard(
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                tint = colors.error
                            )
                            Text(
                                message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.error,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // 导入按钮
                Button(
                    onClick = { viewModel.importLink() },
                    enabled = !isImporting && input.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    shape = androidx.compose.foundation.shape.CircleShape
                ) {
                    if (isImporting) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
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
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(history, key = { it }) { link ->
                            NeriSettingRow(
                                title = link,
                                icon = Icons.Filled.History,
                                iconTint = colors.onSurfaceVariant,
                                onClick = { viewModel.fillFromHistory(link) },
                                showChevron = false
                            )
                        }
                    }
                }
            }
        }
    }
}
