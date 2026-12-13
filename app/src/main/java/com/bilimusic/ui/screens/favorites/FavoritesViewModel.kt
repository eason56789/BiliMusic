package com.bilimusic.ui.screens.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.Playlist
import com.bilimusic.data.repository.MusicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 我的收藏 ViewModel。
 *
 * v8 起收藏是 music 表上的独立标记（[Music.isFavorite]），与「曲目是否在库」解耦：
 * 取消收藏只把标记置 false，不再删除曲目。音源筛选 / 本地搜索仍在 UI 层完成。
 */
@HiltViewModel
class FavoritesViewModel @Inject constructor(
    private val repository: MusicRepository
) : ViewModel() {

    private val _query = MutableStateFlow("")
    private val _sourceFilter = MutableStateFlow<MusicSource?>(null)

    val query: StateFlow<String> = _query.asStateFlow()
    val sourceFilter: StateFlow<MusicSource?> = _sourceFilter.asStateFlow()

    /** 已收藏曲目（favorite = 1），未做搜索 / 音源过滤。 */
    val library: StateFlow<List<Music>> = repository.getFavoriteSongs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 本地歌单（含「我的收藏」歌单 / 导入歌单 / B 站收藏夹）。 */
    val playlists: StateFlow<List<Playlist>> = repository.getAllPlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setQuery(q: String) {
        _query.value = q
    }

    fun setSourceFilter(source: MusicSource?) {
        _sourceFilter.value = source
    }

    /** 取消收藏：只清掉收藏标记，不删除曲目本身。 */
    fun removeFavorite(song: Music) {
        viewModelScope.launch {
            repository.setFavorite(song, false)
        }
    }

    /** 收藏/取消收藏切换（供其他页面复用，例如播放页 ♡ 按钮）。 */
    fun toggleFavorite(song: Music) {
        viewModelScope.launch {
            repository.toggleFavorite(song)
        }
    }
}
