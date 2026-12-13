package com.bilimusic.ui.screens.linkimport

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bilimusic.data.api.link.LinkImportRepository
import com.bilimusic.data.model.LinkImportResult
import com.bilimusic.data.preferences.AppPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 链接导入面板 ViewModel。
 *
 * 解析 / 落库全部委托 [LinkImportRepository]；本类只维护输入框、导入进度、
 * 结果（新增 / 跳过计数）、失败原因与最近导入历史（[AppPreferences.linkImportHistory]）。
 */
@HiltViewModel
class LinkImportViewModel @Inject constructor(
    private val repository: LinkImportRepository,
    private val preferences: AppPreferences
) : ViewModel() {

    private val _input = MutableStateFlow("")
    private val _isImporting = MutableStateFlow(false)
    private val _result = MutableStateFlow<LinkImportResult?>(null)
    private val _error = MutableStateFlow<String?>(null)

    val input: StateFlow<String> = _input.asStateFlow()
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()
    val result: StateFlow<LinkImportResult?> = _result.asStateFlow()
    val error: StateFlow<String?> = _error.asStateFlow()

    val history: StateFlow<List<String>> = preferences.linkImportHistory
        .map { raw -> raw.split("\n".toRegex()).filter { it.isNotBlank() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun onInputChange(value: String) {
        _input.value = value
    }

    /** 触发导入：空链接 / 导入中直接忽略；失败原因写入 [error]。 */
    fun importLink() {
        val link = _input.value.trim()
        if (link.isBlank() || _isImporting.value) return
        viewModelScope.launch {
            _isImporting.value = true
            _error.value = null
            _result.value = null
            val imported = runCatching { repository.import(link) }.getOrNull()
            if (imported != null) {
                _result.value = imported
            } else {
                _error.value = "无法识别该分享链接，或歌单为空 / 不可访问，请检查后重试"
            }
            _isImporting.value = false
        }
    }

    /** 从历史记录回填到输入框。 */
    fun fillFromHistory(link: String) {
        _input.value = link
    }

    fun clearResult() {
        _result.value = null
        _error.value = null
    }
}
