package com.bilimusic.ui.screens.charts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bilimusic.data.api.charts.ChartRepository
import com.bilimusic.data.model.ChartCatalogItem
import com.bilimusic.data.model.ChartSection
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 排行榜页 UI 状态。
 *
 * 目录（[ChartCatalogItem]）与曲目（[ChartSection]）分别管理加载 / 错误态，
 * 对应桌面端 `ChartsPage.tsx` 的 catalog / detail 两套 spinner。
 */
data class ChartsUiState(
    val catalog: List<ChartCatalogItem> = emptyList(),
    val selectedChartId: String? = null,
    val section: ChartSection? = null,
    val isCatalogLoading: Boolean = false,
    val isSectionLoading: Boolean = false,
    val catalogError: String? = null,
    val sectionError: String? = null
)

@HiltViewModel
class ChartsViewModel @Inject constructor(
    private val repository: ChartRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChartsUiState())
    val uiState: StateFlow<ChartsUiState> = _uiState.asStateFlow()

    private var catalogJob: Job? = null
    private var sectionJob: Job? = null

    init {
        loadCatalog()
    }

    /** 拉取全部榜单目录（B 站 + 网易云合并），成功后默认选中第一个榜单。 */
    fun loadCatalog() {
        catalogJob?.cancel()
        catalogJob = viewModelScope.launch {
            _uiState.update { it.copy(isCatalogLoading = true, catalogError = null) }
            runCatching { repository.getCatalog() }
                .onSuccess { catalog ->
                    val prevSelected = _uiState.value.selectedChartId
                    val firstId = catalog.firstOrNull()?.id
                    _uiState.update { state ->
                        state.copy(
                            catalog = catalog,
                            isCatalogLoading = false,
                            catalogError = null,
                            selectedChartId = prevSelected ?: firstId
                        )
                    }
                    if (prevSelected == null) {
                        firstId?.let { loadSection(it) }
                    }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(
                            isCatalogLoading = false,
                            catalogError = e.message ?: "榜单目录获取失败"
                        )
                    }
                }
        }
    }

    /** 选中某个榜单并拉取其曲目。 */
    fun selectChart(chartId: String) {
        if (chartId == _uiState.value.selectedChartId && _uiState.value.section != null) return
        _uiState.update { it.copy(selectedChartId = chartId) }
        loadSection(chartId)
    }

    private fun loadSection(chartId: String) {
        sectionJob?.cancel()
        sectionJob = viewModelScope.launch {
            _uiState.update { it.copy(isSectionLoading = true, sectionError = null, section = null) }
            runCatching { repository.getChart(chartId) }
                .onSuccess { section ->
                    _uiState.update {
                        it.copy(
                            section = section,
                            isSectionLoading = false,
                            sectionError = if (section == null) "榜单曲目获取失败，请稍后重试" else null
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(
                            isSectionLoading = false,
                            sectionError = e.message ?: "榜单曲目获取失败，请稍后重试"
                        )
                    }
                }
        }
    }

    /** 目录与当前榜单曲目一并重试。 */
    fun retry() {
        val current = _uiState.value.selectedChartId
        loadCatalog()
        if (current != null) loadSection(current)
    }
}
