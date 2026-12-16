package com.bilimusic.ui.screens.qq

import androidx.compose.runtime.getValue
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bilimusic.ui.components.neri.NeriCard
import com.bilimusic.ui.components.neri.NeriGlassIconButton
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import kotlinx.coroutines.delay

/**
 * QQ 音乐扫码登录底部弹层（自包含，不改动既有 SettingsScreen）。
 *
 * - 二维码由 `ptqrshow` 直接返回 PNG 字节，解码为位图展示；仓库已含 zxing core 3.5.3，
 *   这里不需要额外编码，也未新增 gradle 依赖。
 * - 状态文案：待扫描 / 已扫描待确认 / 已过期可刷新 / 成功显示昵称；成功后回调 [onLoggedIn] 并关闭。
 *
 * @param onDismiss   关闭弹层
 * @param onLoggedIn  登录成功回调（宿主可据此刷新歌单 / 用户区）
 */
@Composable
fun QqLoginSheet(
    onDismiss: () -> Unit = {},
    onLoggedIn: () -> Unit = {},
    viewModel: QqLoginViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val tokens = LocalNeriDesign.current

    // 弹层打开即开始建码 + 轮询（已登录态 ViewModel 内部直接跳过）
    LaunchedEffect(Unit) {
        viewModel.startLogin()
    }

    // 登录成功：上交成功回调，稍候关闭弹层
    LaunchedEffect(state.status) {
        if (state.status == QqLoginStatus.Success) {
            onLoggedIn()
            delay(600)
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = tokens.sheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 顶部栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "QQ 音乐登录",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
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

            when (state.status) {
                QqLoginStatus.Success -> SuccessContent(
                    nickname = state.nickname,
                    onLogout = viewModel::logout
                )

                QqLoginStatus.Expired -> ExpiredContent(
                    message = state.message,
                    onRefresh = viewModel::refresh
                )

                QqLoginStatus.Failed -> FailedContent(
                    message = state.message,
                    onRefresh = viewModel::refresh
                )

                QqLoginStatus.Loading -> {
                    Box(
                        modifier = Modifier.size(220.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                    Text(
                        state.message.ifBlank { "获取二维码中…" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                QqLoginStatus.Waiting, QqLoginStatus.Scanned -> QrContent(
                    bitmap = state.qrBitmap?.asImageBitmap(),
                    message = state.message,
                    isScanned = state.status == QqLoginStatus.Scanned
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun QrContent(
    bitmap: ImageBitmap?,
    message: String,
    isScanned: Boolean
) {
    val colors = MaterialTheme.colorScheme
    NeriCard(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier.size(220.dp),
                contentAlignment = Alignment.Center
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = "QQ 登录二维码",
                        modifier = Modifier.size(220.dp),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    Text(
                        "二维码加载失败",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isScanned) colors.primary else colors.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Text(
                "打开手机 QQ → 扫一扫，确认登录",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SuccessContent(nickname: String, onLogout: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "登录成功",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary
        )
        if (nickname.isNotBlank()) {
            Text(
                nickname,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        OutlinedButton(onClick = onLogout) {
            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text("退出登录")
        }
    }
}

@Composable
private fun ExpiredContent(message: String, onRefresh: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            message.ifBlank { "二维码已过期" },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Button(onClick = onRefresh) {
            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text("刷新二维码")
        }
    }
}

@Composable
private fun FailedContent(message: String, onRefresh: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            message.ifBlank { "登录失败，请稍后重试" },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center
        )
        OutlinedButton(onClick = onRefresh) {
            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text("重试")
        }
    }
}
