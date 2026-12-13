package com.bilimusic.ui.screens.kugou

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bilimusic.data.api.kugou.KugouLogin
import com.bilimusic.data.api.kugou.KugouQrState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 酷狗登录弹层 UI 状态。
 *
 * 对应桌面 `kugouLogin.ts:87-96` 的四态：等待扫码 / 已扫待确认 / 过期 / 错误，外加成功态。
 */
sealed interface KugouLoginUiState {
    /** 建码中 */
    object Loading : KugouLoginUiState

    /** 等待扫码（带二维码内容，供渲染二维码 / 复制链接） */
    data class Waiting(val qrContent: String, val message: String) : KugouLoginUiState

    /** 已扫描，待手机确认 */
    data class Scanned(val qrContent: String, val message: String) : KugouLoginUiState

    /** 二维码过期 */
    data class Expired(val message: String) : KugouLoginUiState

    /** 请求 / 解析失败 */
    data class Error(val message: String) : KugouLoginUiState

    /** 登录成功（昵称可选，缺省展示通用成功文案） */
    data class Success(val nickname: String?) : KugouLoginUiState
}

/**
 * 酷狗扫码登录数据面：建码 → 轮询 → 落库凭据。
 *
 * 轮询带 120s 超时上限；弹层关闭（[onCleared]）时取消轮询协程，不继续占用网络。
 * 凭据持久化由 [KugouLogin] 内部写 AppPreferences，本 VM 不直接碰 DataStore。
 */
@HiltViewModel
class KugouLoginSheetViewModel @Inject constructor(
    private val login: KugouLogin
) : ViewModel() {

    private val _state = MutableStateFlow<KugouLoginUiState>(KugouLoginUiState.Loading)
    val state: StateFlow<KugouLoginUiState> = _state.asStateFlow()

    private var pollJob: Job? = null

    private companion object {
        const val POLL_TIMEOUT_MS = 120_000L
        const val POLL_INTERVAL_MS = 2_500L
    }

    init {
        startLogin()
    }

    /** 重新建码并开始轮询（过期 / 失败后的「重试」入口）。 */
    fun startLogin() {
        pollJob?.cancel()
        _state.value = KugouLoginUiState.Loading
        pollJob = viewModelScope.launch {
            val pair = runCatching { login.createQr() }.getOrNull()
            if (pair == null) {
                _state.value = KugouLoginUiState.Error("二维码生成失败，请重试")
                return@launch
            }
            val (key, content) = pair
            val deadline = System.currentTimeMillis() + POLL_TIMEOUT_MS
            while (System.currentTimeMillis() < deadline) {
                val st = runCatching { login.pollOnce(key) }
                    .getOrElse { KugouQrState.Error(it.message ?: "网络请求失败") }
                when (st) {
                    is KugouQrState.Waiting ->
                        _state.value = KugouLoginUiState.Waiting(content, st.message)
                    is KugouQrState.Scanned ->
                        _state.value = KugouLoginUiState.Scanned(content, st.message)
                    is KugouQrState.Expired -> {
                        _state.value = KugouLoginUiState.Expired(st.message)
                        return@launch
                    }
                    is KugouQrState.Error -> {
                        _state.value = KugouLoginUiState.Error(st.message)
                        return@launch
                    }
                    is KugouQrState.Ok -> {
                        _state.value = KugouLoginUiState.Success(st.credentials.nickname)
                        return@launch
                    }
                }
                delay(POLL_INTERVAL_MS)
            }
            _state.value = KugouLoginUiState.Expired("二维码已过期")
        }
    }

    override fun onCleared() {
        pollJob?.cancel()
        super.onCleared()
    }
}
