package com.bilimusic.ui.screens.player

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bilimusic.data.api.hot.HotAggregator
import com.bilimusic.data.api.netease.NeteaseWikiApi
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.SongHotInfo
import com.bilimusic.data.model.SongWiki
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 歌曲百科数据面：曲风 / BPM / 语种 / 创作团队 / 相似歌曲 / 相关歌单 + 全网热度。
 *
 * 百科主体数据来自 [NeteaseWikiApi.getSongWiki]（仅网易云歌曲且 neteaseId > 0 时可拉取，
 * 其余音源 / 失败一律返回空壳，UI 展示友好空态）；全网热度来自 [HotAggregator.aggregate]，
 * 各平台口径不同，UI 不得跨平台相加比较。
 */
@HiltViewModel
class SongWikiViewModel @Inject constructor(
    private val hotAggregator: HotAggregator
) : ViewModel() {

    private val _wiki = MutableStateFlow<SongWiki?>(null)
    val wiki: StateFlow<SongWiki?> = _wiki.asStateFlow()

    private val _hot = MutableStateFlow<SongHotInfo?>(null)
    val hot: StateFlow<SongHotInfo?> = _hot.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private var loadedSongId: String? = null

    /** 绑定当前歌曲并拉取百科 / 热度；同一首歌重复打开不重复请求。 */
    fun attach(song: Music?) {
        if (song == null) {
            reset()
            return
        }
        if (song.id == loadedSongId && _wiki.value != null) return
        loadedSongId = song.id

        viewModelScope.launch {
            _loading.value = true
            _wiki.value = loadWiki(song)
            _hot.value = loadHot(song)
            _loading.value = false
        }
    }

    private suspend fun loadWiki(song: Music): SongWiki {
        return try {
            if (song.musicSource == MusicSource.NETEASE && song.neteaseId > 0L) {
                NeteaseWikiApi().getSongWiki(song.neteaseId)
            } else {
                emptyShell(song)
            }
        } catch (e: Exception) {
            Log.w("SongWikiViewModel", "百科请求失败，降级为空壳", e)
            emptyShell(song)
        }
    }

    private suspend fun loadHot(song: Music): SongHotInfo {
        return try {
            hotAggregator.aggregate(song)
        } catch (e: Exception) {
            Log.w("SongWikiViewModel", "全网热度聚合失败，降级为空", e)
            SongHotInfo(stats = emptyList())
        }
    }

    private fun emptyShell(song: Music): SongWiki = SongWiki(
        songId = song.id,
        title = song.title,
        artists = listOfNotNull(song.artist.takeIf { it.isNotBlank() }),
        album = song.album
    )

    private fun reset() {
        loadedSongId = null
        _wiki.value = null
        _hot.value = null
        _loading.value = false
    }
}
