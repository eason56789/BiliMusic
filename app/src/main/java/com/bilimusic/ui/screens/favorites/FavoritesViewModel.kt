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
 * 说明：当前 Android 库尚未落地独立的收藏标记表（桌面端 `favoriteIds` 的 Room 对应物），
 * 本页歌曲落点为本地音乐库（music 表）；音源筛选 / 本地搜索在 UI 层完成。
 * 取消收藏当前走 [MusicRepository.deleteMusic]，待收藏标记表补齐后替换为仅取消标记。
 */
@HiltViewModel
class FavoritesViewModel @Inject constructor(
    private val repository: MusicRepository
) : ViewModel() {

    private val _query = MutableStateFlow("")
    private val _sourceFilter = MutableStateFlow<MusicSource?>(null)

    val query: StateFlow<String> = _query.asStateFlow()
    val sourceFilter: StateFlow<MusicSource?> = _sourceFilter.asStateFlow()

    /** 本地音乐库（收藏落点），未做搜索 / 音源过滤。 */
    val library: StateFlow<List<Music>> = repository.getAllMusic()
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

    /** 取消收藏：当前从本地库移除该曲目（详见类注释的落点说明）。 */
    fun removeFavorite(song: Music) {
        viewModelScope.launch {
            repository.deleteMusic(song)
        }
    }
}
