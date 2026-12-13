package com.bilimusic.ui.screens.player

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bilimusic.data.api.SourceRegistry
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.SongChorus
import com.bilimusic.data.preferences.AppPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 高潮点（副歌区间）数据面。
 *
 * 独立于 [PlayerViewModel]：只经 [SourceRegistry.chorus] 取 [SongChorus]，
 * 供进度条组件绘制高亮段。
 *
 * - 尊重 [AppPreferences.chorusEnabled]：开关关闭时不发起请求，直接清空；
 * - 任何异常 / 无可用音源一律静默降级为 null（进度条回退普通样式），不向上抛错。
 */
@HiltViewModel
class ChorusViewModel @Inject constructor(
    private val registry: SourceRegistry,
    private val preferences: AppPreferences
) : ViewModel() {

    private val _chorus = MutableStateFlow<SongChorus?>(null)
    val chorus: StateFlow<SongChorus?> = _chorus.asStateFlow()

    /** 绑定当前歌曲；切歌时先清空旧区间，再按开关决定是否请求。 */
    fun attach(song: Music?) {
        _chorus.value = null
        if (song == null) return
        viewModelScope.launch {
            try {
                val enabled = preferences.chorusEnabled.first()
                if (!enabled) return@launch
                val chorus = registry.chorus(song) ?: return@launch
                _chorus.value = chorus
            } catch (e: Exception) {
                Log.w("ChorusViewModel", "高潮点获取失败，静默降级为空", e)
                _chorus.value = null
            }
        }
    }
}
