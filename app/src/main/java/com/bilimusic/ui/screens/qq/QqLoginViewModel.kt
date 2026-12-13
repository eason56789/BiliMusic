package com.bilimusic.ui.screens.qq

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bilimusic.data.api.qq.QqLogin
import com.bilimusic.data.preferences.AppPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 登录弹层状态：二维码加载中 / 待扫 / 已扫待确认 / 已过期 / 成功 / 失败 */
enum class QqLoginStatus { Loading, Waiting, Scanned, Expired, Success, Failed }

data class QqLoginUiState(
    val isLoggedIn: Boolean = false,
    val nickname: String = "",
    /** ptqrshow 直接返回的二维码 PNG 解码位图（无独立二维码库，无需 zxing 编码） */
    val qrBitmap: Bitmap? = null,
    val status: QqLoginStatus = QqLoginStatus.Loading,
    val message: String = "",
    val isPolling: Boolean = false,
    val error: String? = null
)

/**
 * QQ 音乐扫码登录弹层 ViewModel。
 *
 * 流程委托 [QqLogin]（建码 / 轮询 / 三步收尾 / 持久化）；本类只维护弹层状态、轮询 Job
 * 与超时上限（桌面 ~120s，这里按 1.5s 间隔 × 80 次封顶，不无限轮询）。
 */
@HiltViewModel
class QqLoginViewModel @Inject constructor(
    private val login: QqLogin,
    private val preferences: AppPreferences
) : ViewModel() {

    private companion object {
        const val TAG = "QqLoginViewModel"
        /** 轮询间隔（毫秒） */
        const val POLL_INTERVAL_MS = 1500L
        /** 最大轮询次数：1.5s × 80 ≈ 120s，与桌面扫码有效期一致 */
        const val MAX_POLL_ROUNDS = 80
    }

    private val _uiState = MutableStateFlow(QqLoginUiState())
    val uiState: StateFlow<QqLoginUiState> = _uiState.asStateFlow()

    private var pollJob: Job? = null

    init {
        viewModelScope.launch {
            preferences.qqCookie.first().let { cookie ->
                if (cookie.isNotBlank()) {
                    val profile = login.profile()
                    _uiState.value = _uiState.value.copy(
                        isLoggedIn = true,
                        nickname = profile?.nickname ?: "",
                        status = QqLoginStatus.Success,
                        message = if (profile?.nickname != null) "已登录：${profile.nickname}" else "已登录"
                    )
                }
            }
        }
    }

    /** 发起建码 + 轮询；重复调用先取消上一次轮询任务。已登录态不重复建码。 */
    fun startLogin() {
        if (_uiState.value.isLoggedIn) return
        pollJob?.cancel()
        _uiState.value = QqLoginUiState(status = QqLoginStatus.Loading, message = "获取二维码中…")
        pollJob = viewModelScope.launch {
            val session = login.createQr()
            if (session == null) {
                _uiState.value = _uiState.value.copy(
                    status = QqLoginStatus.Failed,
                    message = "获取二维码失败，请检查网络后重试",
                    error = "ptqrshow 返回空数据"
                )
                return@launch
            }
            val bitmap = BitmapFactory.decodeByteArray(session.qrBytes, 0, session.qrBytes.size)
            _uiState.value = _uiState.value.copy(
                qrBitmap = bitmap,
                status = QqLoginStatus.Waiting,
                message = "请使用 QQ 客户端扫码",
                isPolling = true
            )

            repeat(MAX_POLL_ROUNDS) { round ->
                delay(POLL_INTERVAL_MS)
                if (pollJob?.isActive != true) return@launch
                when (val result = login.pollOnce(session)) {
                    is QqLogin.QqQrResult.Waiting -> _uiState.value = _uiState.value.copy(
                        status = QqLoginStatus.Waiting, message = result.message
                    )
                    is QqLogin.QqQrResult.Scanned -> _uiState.value = _uiState.value.copy(
                        status = QqLoginStatus.Scanned, message = result.message
                    )
                    is QqLogin.QqQrResult.Expired -> {
                        _uiState.value = _uiState.value.copy(
                            status = QqLoginStatus.Expired, message = "二维码已过期", isPolling = false
                        )
                        return@launch
                    }
                    is QqLogin.QqQrResult.Ok -> {
                        val profile = login.profile()
                        _uiState.value = _uiState.value.copy(
                            isLoggedIn = true,
                            nickname = profile?.nickname ?: "",
                            status = QqLoginStatus.Success,
                            message = "登录成功${profile?.nickname?.let { "：$it" } ?: ""}",
                            isPolling = false,
                            qrBitmap = null
                        )
                        return@launch
                    }
                    is QqLogin.QqQrResult.Error -> {
                        _uiState.value = _uiState.value.copy(
                            status = QqLoginStatus.Failed,
                            message = result.message,
                            error = result.message,
                            isPolling = false
                        )
                        Log.w(TAG, "poll error: ${result.message}")
                        return@launch
                    }
                }
            }
            // 超过有效期仍未完成
            _uiState.value = _uiState.value.copy(
                status = QqLoginStatus.Expired,
                message = "二维码已过期",
                isPolling = false,
                qrBitmap = null
            )
        }
    }

    /** 过期 / 失败后刷新二维码（重新建码 + 轮询）。 */
    fun refresh() = startLogin()

    /** 登出并清除本地 cookie。 */
    fun logout() {
        pollJob?.cancel()
        viewModelScope.launch {
            login.logout()
            _uiState.value = QqLoginUiState(status = QqLoginStatus.Loading, message = "已退出登录")
        }
    }

    override fun onCleared() {
        pollJob?.cancel()
        super.onCleared()
    }
}
