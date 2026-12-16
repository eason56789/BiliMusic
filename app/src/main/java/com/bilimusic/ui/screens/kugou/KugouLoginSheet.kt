package com.bilimusic.ui.screens.kugou

import androidx.compose.runtime.getValue
import android.graphics.Bitmap
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bilimusic.ui.components.neri.NeriCard
import com.bilimusic.ui.components.neri.NeriGlassIconButton
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/**
 * 酷狗扫码登录底部弹层（自包含文件，不改动 SettingsScreen）。
 *
 * 四态：等待扫码 / 已扫待确认 / 过期 / 错误；成功后展示昵称并回调 [onLoggedIn]、关闭弹层。
 * 二维码由已在 gradle 依赖里的 ZXing core 3.5.3 本地渲染（与设置页 B 站登录同一套）；
 * 渲染失败时退化为展示扫码链接文本 + 复制按钮，不阻塞登录流程。
 *
 * @param onDismiss 关闭弹层
 * @param onLoggedIn 登录成功回调（落库凭据后触发，供上层刷新登录态展示）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KugouLoginSheet(
    onDismiss: () -> Unit,
    onLoggedIn: () -> Unit,
    viewModel: KugouLoginSheetViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val clipboard = LocalClipboardManager.current
    val tokens = LocalNeriDesign.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = tokens.sheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "酷狗音乐登录",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                NeriGlassIconButton(
                    icon = Icons.Filled.Close,
                    contentDescription = "关闭",
                    onClick = onDismiss,
                    size = 36.dp,
                    iconSize = 18.dp,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            when (val s = state) {
                is KugouLoginUiState.Loading -> StatusPanel(
                    message = "正在生成二维码…",
                    loading = true
                )

                is KugouLoginUiState.Waiting -> QrPanel(
                    qrContent = s.qrContent,
                    message = s.message,
                    clipboard = clipboard,
                    onRefresh = viewModel::startLogin
                )

                is KugouLoginUiState.Scanned -> QrPanel(
                    qrContent = s.qrContent,
                    message = s.message,
                    clipboard = clipboard,
                    onRefresh = viewModel::startLogin,
                    highlightMessage = true
                )

                is KugouLoginUiState.Expired -> StatusPanel(
                    message = s.message,
                    actionLabel = "重新获取",
                    onAction = viewModel::startLogin
                )

                is KugouLoginUiState.Error -> StatusPanel(
                    message = s.message,
                    actionLabel = "重试",
                    onAction = viewModel::startLogin
                )

                is KugouLoginUiState.Success -> {
                    Text(
                        if (!s.nickname.isNullOrBlank()) "登录成功，欢迎 ${s.nickname}" else "登录成功",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    LaunchedEffect(Unit) {
                        kotlinx.coroutines.delay(700)
                        onLoggedIn()
                        onDismiss()
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

/** 二维码区：ZXing 渲染二维码图 + 状态文案 + 复制链接；渲染失败退化为链接文本。 */
@Composable
private fun QrPanel(
    qrContent: String,
    message: String,
    clipboard: androidx.compose.ui.platform.ClipboardManager,
    onRefresh: () -> Unit,
    highlightMessage: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val bitmap = remember(qrContent) { generateQrBitmap(qrContent) }

    NeriCard(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (bitmap != null) {
                androidx.compose.foundation.Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "酷狗登录二维码",
                    modifier = Modifier
                        .size(220.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
            } else {
                Text(
                    qrContent,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }

            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = if (highlightMessage) colors.primary else colors.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(qrContent)) }) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = "复制链接", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("复制扫码链接")
                }
                OutlinedButton(onClick = onRefresh) {
                    Icon(Icons.Filled.Refresh, contentDescription = "刷新", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("刷新")
                }
            }
        }
    }
}

/** 纯状态区：加载圈 / 错误图标 + 文案 + 可选重试按钮。 */
@Composable
private fun StatusPanel(
    message: String,
    loading: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when {
            loading -> androidx.compose.material3.CircularProgressIndicator(Modifier.size(32.dp))
            else -> androidx.compose.material3.Icon(
                Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(36.dp)
            )
        }
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (actionLabel != null && onAction != null) {
            OutlinedButton(onClick = onAction) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(actionLabel)
            }
        }
    }
}

/** ZXing 本地生成 512×512 二维码位图；失败返回 null（UI 退化为链接文本）。 */
private fun generateQrBitmap(content: String): Bitmap? = try {
    val writer = QRCodeWriter()
    val matrix = writer.encode(content, BarcodeFormat.QR_CODE, 512, 512)
    val w = matrix.width
    val h = matrix.height
    val pixels = IntArray(w * h)
    for (y in 0 until h) {
        for (x in 0 until w) {
            pixels[y * w + x] = if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
    }
    Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
} catch (e: Exception) {
    null
}
