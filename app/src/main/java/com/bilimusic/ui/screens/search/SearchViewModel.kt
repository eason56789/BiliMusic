package com.bilimusic.ui.screens.search

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bilimusic.data.api.BilibiliApiClient
import com.bilimusic.data.api.SourceRegistry
import com.bilimusic.data.api.kugou.KugouApi
import com.bilimusic.data.api.netease.NeteaseApiClient
import com.bilimusic.data.api.netease.NeteasePlaylist
import com.bilimusic.data.api.netease.NeteaseSong
import com.bilimusic.data.api.netease.NeteaseSongParser
import com.bilimusic.data.api.netease.parseSearchArtists
import com.bilimusic.data.api.netease.parseSearchPlaylists
import com.bilimusic.data.api.qishui.QishuiApi
import com.bilimusic.data.api.qq.QqApi
import com.bilimusic.data.model.*
import com.bilimusic.data.player.PlaybackSourceResolver
import com.bilimusic.data.preferences.AppPreferences
import com.bilimusic.data.repository.MusicRepository
import com.bilimusic.player.MusicPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** QQ / 酷狗 歌手搜索结果（统一展示用） */
data class RemoteArtistItem(
    val source: MusicSource,
    val id: String,
    val name: String,
    val avatar: String? = null,
    val musicCount: Int? = null
)

/** QQ / 酷狗 歌手详情页状态（overlay） */
data class ArtistDetailUi(
    val source: MusicSource,
    val artistId: String,
    val name: String,
    val coverUrl: String? = null,
    val songs: List<Music> = emptyList(),
    val isLoading: Boolean = true,
    val hint: String? = null
)

data class SearchUiState(
    val query: String = "",
    val searchResults: List<BilibiliVideo> = emptyList(),
    val neteaseResults: List<NeteaseSong> = emptyList(),
    val neteaseSongs: List<NeteaseSong> = emptyList(),
    val neteaseArtists: List<NeteaseSong> = emptyList(),
    val neteasePlaylists: List<NeteasePlaylist> = emptyList(),
    // QQ / 酷狗 / 汽水 搜索结果：直接使用各 API 产出的 Music / Summary，保留全部音源字段
    val remoteSongs: List<Music> = emptyList(),
    val remotePlaylists: List<RemotePlaylistSummary> = emptyList(),
    val remoteArtists: List<RemoteArtistItem> = emptyList(),
    /** 非 B 站音源的检索类型：0=歌曲, 1=歌单, 2=歌手（汽水仅 0/1） */
    val searchType: Int = 0,
    val searchHistory: List<SearchHistory> = emptyList(),
    val isSearching: Boolean = false,
    val isShowingResults: Boolean = false,
    val error: String? = null,
    val errorTitle: String? = null,
    /** 空结果时的可读提示（如 QQ 要求登录 code 2001），null 时展示默认「未找到结果」 */
    val emptyHint: String? = null,
    val currentPage: Int = 1,
    val hasMore: Boolean = false,
    val searchSource: Int = 0,
    val isSelecting: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    // 远端歌单预览（全部音源通用，网易云推荐区/搜索结果也走这里）
    val previewSource: MusicSource? = null,
    val previewPlaylistId: String? = null,
    val previewPlaylistName: String = "",
    val previewSongs: List<Music> = emptyList(),
    val isLoadingPreview: Boolean = false,
    val previewError: String? = null,
    // QQ / 酷狗 歌手详情（overlay）
    val artistDetail: ArtistDetailUi? = null,
    // Recommended content (shown when not searching)
    val recommendedPlaylists: List<NeteasePlaylist> = emptyList(),
    val hotSongs: List<NeteaseSong> = emptyList(),
    val radarSongs: List<NeteaseSong> = emptyList(),
    val dailySongs: List<NeteaseSong> = emptyList(),
    val isLoadingRecommend: Boolean = false,
    val recommendError: String? = null
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repository: MusicRepository,
    private val musicPlayer: MusicPlayer,
    private val preferences: AppPreferences,
    private val registry: SourceRegistry,
    private val playbackResolver: PlaybackSourceResolver,
    private val qishuiApi: QishuiApi,
    @ApplicationContext private val context: Context
) : ViewModel() {

    companion object {
        const val SOURCE_BILIBILI = 0
        const val SOURCE_NETEASE = 1
        const val SOURCE_QQ = 2
        const val SOURCE_KUGOU = 3
        const val SOURCE_QISHUI = 4

        val SOURCE_LABELS = listOf("哔哩哔哩", "网易云", "QQ音乐", "酷狗", "汽水")

        const val TYPE_SONG = 0
        const val TYPE_PLAYLIST = 1
        const val TYPE_ARTIST = 2

        /** QQ 匿名搜索被要求登录（req.code=2001）时的可读提示 */
        const val QQ_LOGIN_HINT = "QQ音乐匿名搜索暂时被要求登录（code 2001），请稍后重试，或切换到其它音源"

        fun sourceToMusicSource(index: Int): MusicSource? = when (index) {
            SOURCE_NETEASE -> MusicSource.NETEASE
            SOURCE_QQ -> MusicSource.QQMUSIC
            SOURCE_KUGOU -> MusicSource.KUGOU
            SOURCE_QISHUI -> MusicSource.QISHUI
            else -> null
        }

        /** 各音源允许的检索类型：B 站只有视频；汽水只有歌曲/歌单；其余三类全支持 */
        fun normalizeType(sourceIndex: Int, type: Int): Int = when (sourceIndex) {
            SOURCE_BILIBILI -> TYPE_SONG
            SOURCE_QISHUI -> if (type == TYPE_PLAYLIST) TYPE_PLAYLIST else TYPE_SONG
            else -> type.coerceIn(TYPE_SONG, TYPE_ARTIST)
        }
    }

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.getSearchHistory().collect { history ->
                _uiState.update { it.copy(searchHistory = history) }
            }
        }
        loadRecommendedContent()
    }

    // ===== Recommended Content (热力飙升, 私人雷达, 为你推荐) =====
    fun loadRecommendedContent() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingRecommend = true, recommendError = null) }
            try {
                // 1. 推荐歌单 (为你推荐)
                val playlistResp = withContext(Dispatchers.IO) {
                    NeteaseApiClient.getPersonalizedPlaylists(6)
                }
                val playlists = withContext(Dispatchers.IO) {
                    parseSearchPlaylists(playlistResp)
                }

                // 2. 热歌 (热力飙升)
                val hotResp = withContext(Dispatchers.IO) {
                    NeteaseApiClient.searchSongs("热歌", 20, 0)
                }
                val hot = withContext(Dispatchers.IO) {
                    NeteaseSongParser.parseSearchResult(hotResp)
                }

                // 3. 私人雷达
                val radarResp = withContext(Dispatchers.IO) {
                    NeteaseApiClient.searchSongs("私人雷达", 20, 0)
                }
                val radar = withContext(Dispatchers.IO) {
                    NeteaseSongParser.parseSearchResult(radarResp)
                }

                // 4. 每日推荐歌曲 (先试推荐API，失敗用关键词搜索兜底)
                var daily = emptyList<NeteaseSong>()
                try {
                    val dailyResp = withContext(Dispatchers.IO) {
                        NeteaseApiClient.getDailyRecommendSongs()
                    }
                    daily = withContext(Dispatchers.IO) {
                        NeteaseSongParser.parseDailyRecommend(dailyResp)
                    }
                } catch (_: Exception) {}
                if (daily.isEmpty()) {
                    try {
                        val fallbackResp = withContext(Dispatchers.IO) {
                            NeteaseApiClient.searchSongs("每日推荐", 15, 0)
                        }
                        daily = withContext(Dispatchers.IO) {
                            NeteaseSongParser.parseSearchResult(fallbackResp)
                        }
                    } catch (_: Exception) {}
                }

                _uiState.update { it.copy(
                    recommendedPlaylists = playlists,
                    hotSongs = hot,
                    radarSongs = radar,
                    dailySongs = daily,
                    isLoadingRecommend = false,
                    recommendError = null
                )}
            } catch (e: Exception) {
                Log.e("SearchVM", "loadRecommendedContent failed", e)
                _uiState.update { it.copy(isLoadingRecommend = false, recommendError = e.localizedMessage ?: "加载失败") }
            }
        }
    }

    fun onQueryChange(query: String) {
        _uiState.update { it.copy(query = query) }
    }

    private var searchJob: Job? = null

    fun onSearch(query: String) {
        try {
            if (query.isBlank()) return
            val state = _uiState.value
            val sourceIndex = state.searchSource
            val type = normalizeType(sourceIndex, state.searchType)
            _uiState.update {
                it.copy(
                    query = query,
                    searchType = type,
                    isShowingResults = true,
                    isSearching = true,
                    currentPage = 1,
                    error = null,
                    errorTitle = null,
                    emptyHint = null
                )
            }

            if (sourceIndex == SOURCE_BILIBILI) {
                searchJob?.cancel()
                searchJob = viewModelScope.launch {
                    try {
                        try { repository.addSearchHistory(query) } catch (_: Exception) {}
                        // 哔哩哔哩搜索
                        val results = try {
                            BilibiliApiClient.searchVideos(query, 1, searchSort)
                        } catch (e: Exception) {
                            Log.e("SearchVM", "searchVideos threw", e)
                            emptyList()
                        }
                        _uiState.update {
                            it.copy(
                                searchResults = results.distinctBy { it.bvid }.filter { !shouldFilter(it) },
                                isSearching = false,
                                hasMore = results.size >= 20,
                                error = if (results.isEmpty()) "没有找到相关结果" else null
                            )
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("SearchVM", "onSearch failed", e)
                        _uiState.update {
                            it.copy(
                                isSearching = false,
                                error = "搜索失败: ${e.localizedMessage ?: "未知错误"}",
                                errorTitle = "搜索失败"
                            )
                        }
                    }
                }
                return
            }

            val source = sourceToMusicSource(sourceIndex) ?: return
            if (!registry.isEnabled(source)) {
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        error = "${source.label}已在设置中关闭，请开启后再搜索",
                        errorTitle = "音源不可用"
                    )
                }
                return
            }

            // 仅清空当前来源/类型的结果段，避免切换后串台
            clearSection(source, type)

            searchJob?.cancel()
            searchJob = viewModelScope.launch {
                try { repository.addSearchHistory(query) } catch (_: Exception) {}
                try {
                    searchRemote(source, type, query)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("SearchVM", "searchRemote failed", e)
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            error = "搜索失败: ${e.localizedMessage ?: "未知错误"}",
                            errorTitle = "搜索失败"
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("SearchVM", "onSearch OUTER failed", e)
        }
    }

    private fun clearSection(source: MusicSource, type: Int) {
        _uiState.update { state ->
            if (source == MusicSource.NETEASE) {
                when (type) {
                    TYPE_PLAYLIST -> state.copy(neteasePlaylists = emptyList())
                    TYPE_ARTIST -> state.copy(neteaseArtists = emptyList())
                    else -> state.copy(neteaseSongs = emptyList(), neteaseResults = emptyList())
                }
            } else {
                when (type) {
                    TYPE_PLAYLIST -> state.copy(remotePlaylists = emptyList())
                    TYPE_ARTIST -> state.copy(remoteArtists = emptyList())
                    else -> state.copy(remoteSongs = emptyList())
                }
            }
        }
    }

    /** 网易云 / QQ音乐 / 酷狗 / 汽水 的统一搜索入口（按来源 + 类型分发） */
    private suspend fun searchRemote(source: MusicSource, type: Int, query: String) {
        when (source) {
            MusicSource.NETEASE -> when (type) {
                TYPE_PLAYLIST -> {
                    val playlists = withContext(Dispatchers.IO) {
                        try {
                            parseSearchPlaylists(NeteaseApiClient.searchPlaylists(query, 30, 0))
                        } catch (e: Exception) {
                            Log.w("SearchVM", "netease playlists failed: ${e.message}")
                            emptyList()
                        }
                    }
                    _uiState.update {
                        it.copy(
                            neteasePlaylists = playlists,
                            isSearching = false,
                            emptyHint = if (playlists.isEmpty()) "没有找到相关歌单" else null
                        )
                    }
                }
                TYPE_ARTIST -> {
                    val artists = withContext(Dispatchers.IO) {
                        try {
                            parseSearchArtists(NeteaseApiClient.searchArtists(query, 30, 0))
                        } catch (e: Exception) {
                            Log.w("SearchVM", "netease artists failed: ${e.message}")
                            emptyList()
                        }
                    }
                    _uiState.update {
                        it.copy(
                            neteaseArtists = artists,
                            isSearching = false,
                            emptyHint = if (artists.isEmpty()) "没有找到相关歌手" else null
                        )
                    }
                }
                else -> {
                    val songs = withContext(Dispatchers.IO) {
                        try {
                            NeteaseSongParser.parseSearchResult(NeteaseApiClient.searchSongs(query, 30, 0))
                        } catch (e: Exception) {
                            Log.w("SearchVM", "netease songs failed: ${e.message}")
                            emptyList()
                        }
                    }
                    _uiState.update {
                        it.copy(
                            neteaseResults = songs,
                            neteaseSongs = songs,
                            isSearching = false,
                            emptyHint = if (songs.isEmpty()) "没有找到相关歌曲" else null
                        )
                    }
                }
            }

            MusicSource.QQMUSIC -> when (type) {
                TYPE_PLAYLIST -> {
                    val lists = withContext(Dispatchers.IO) { QqApi.searchPlaylists(query, 1, 30) }
                    _uiState.update {
                        it.copy(
                            remotePlaylists = lists,
                            isSearching = false,
                            emptyHint = if (lists.isEmpty()) qqEmptyHint("歌单") else null
                        )
                    }
                }
                TYPE_ARTIST -> {
                    val artists = withContext(Dispatchers.IO) { QqApi.searchArtists(query, 1, 30) }
                        .map { RemoteArtistItem(MusicSource.QQMUSIC, it.mid, it.name, it.avatar, it.musicCount) }
                    _uiState.update {
                        it.copy(
                            remoteArtists = artists,
                            isSearching = false,
                            emptyHint = if (artists.isEmpty()) qqEmptyHint("歌手") else null
                        )
                    }
                }
                else -> {
                    val songs = withContext(Dispatchers.IO) { QqApi.searchSongs(query, 1, 30) }
                    _uiState.update {
                        it.copy(
                            remoteSongs = songs,
                            isSearching = false,
                            emptyHint = if (songs.isEmpty()) qqEmptyHint("歌曲") else null
                        )
                    }
                }
            }

            MusicSource.KUGOU -> when (type) {
                TYPE_PLAYLIST -> {
                    val lists = withContext(Dispatchers.IO) { KugouApi.searchPlaylists(query, 1, 30) }
                    _uiState.update {
                        it.copy(
                            remotePlaylists = lists,
                            isSearching = false,
                            emptyHint = if (lists.isEmpty()) "没有找到相关歌单" else null
                        )
                    }
                }
                TYPE_ARTIST -> {
                    val artists = withContext(Dispatchers.IO) { KugouApi.searchArtists(query, 1, 30) }
                        .map { RemoteArtistItem(MusicSource.KUGOU, it.id, it.name, it.avatar, it.musicCount) }
                    _uiState.update {
                        it.copy(
                            remoteArtists = artists,
                            isSearching = false,
                            emptyHint = if (artists.isEmpty()) "没有找到相关歌手" else null
                        )
                    }
                }
                else -> {
                    val songs = withContext(Dispatchers.IO) { KugouApi.searchSongs(query, 1, 30) }
                    _uiState.update {
                        it.copy(
                            remoteSongs = songs,
                            isSearching = false,
                            emptyHint = if (songs.isEmpty()) "没有找到相关歌曲" else null
                        )
                    }
                }
            }

            MusicSource.QISHUI -> when (type) {
                TYPE_PLAYLIST -> {
                    val lists = withContext(Dispatchers.IO) { qishuiApi.searchPlaylists(query, 1, 30) }
                    _uiState.update {
                        it.copy(
                            remotePlaylists = lists,
                            isSearching = false,
                            emptyHint = if (lists.isEmpty()) "没有找到相关歌单" else null
                        )
                    }
                }
                else -> {
                    val songs = withContext(Dispatchers.IO) { qishuiApi.searchTracks(query, 1, 30) }
                    _uiState.update {
                        it.copy(
                            remoteSongs = songs,
                            isSearching = false,
                            emptyHint = if (songs.isEmpty()) "没有找到相关歌曲" else null
                        )
                    }
                }
            }

            else -> _uiState.update { it.copy(isSearching = false) }
        }
    }

    /** QQ 空结果的可读提示：req.code=2001 表示匿名请求被要求登录 */
    private fun qqEmptyHint(section: String): String {
        return if (QqApi.lastResponseCode == 2001) QQ_LOGIN_HINT else "没有找到相关$section"
    }

    fun loadMore() {
        val state = _uiState.value
        // 仅 B 站支持分页加载（其它音源至少第一页可用）
        if (state.searchSource != SOURCE_BILIBILI) return
        if (state.isSearching || !state.hasMore) return

        val nextPage = state.currentPage + 1
        _uiState.update { it.copy(isSearching = true) }

        viewModelScope.launch {
            runCatching {
                val results = BilibiliApiClient.searchVideos(state.query, nextPage, searchSort)
                _uiState.update {
                    it.copy(
                        searchResults = it.searchResults + results.filter { !shouldFilter(it) },
                        isSearching = false,
                        currentPage = nextPage,
                        hasMore = results.size >= 20
                    )
                }
            }.onFailure { e ->
                _uiState.update { it.copy(isSearching = false) }
            }
        }
    }

    fun hideResults() {
        searchJob?.cancel()
        _uiState.update { it.copy(isShowingResults = false, query = "", error = null, errorTitle = null, emptyHint = null, isSearching = false) }
    }

    /** 切换来源 tab：重置所有结果段与检索类型，并用当前 query 重新搜索 */
    fun setSearchSource(sourceIndex: Int) {
        if (sourceIndex !in SOURCE_LABELS.indices) return
        val cur = _uiState.value
        val nextType = normalizeType(sourceIndex, cur.searchType)
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                searchSource = sourceIndex,
                searchType = nextType,
                isSearching = false,
                error = null,
                errorTitle = null,
                emptyHint = null,
                isSelecting = false,
                selectedIds = emptySet(),
                currentPage = 1,
                hasMore = false,
                neteaseResults = emptyList(),
                neteaseSongs = emptyList(),
                neteaseArtists = emptyList(),
                neteasePlaylists = emptyList(),
                remoteSongs = emptyList(),
                remotePlaylists = emptyList(),
                remoteArtists = emptyList()
            )
        }
        if (cur.isShowingResults && cur.query.isNotBlank()) onSearch(cur.query)
    }

    /** 切换「歌曲 / 歌单 / 歌手」：重置当前类型结果并用当前 query 重新搜索 */
    fun setSearchType(type: Int) {
        val cur = _uiState.value
        if (cur.searchSource == SOURCE_BILIBILI) return
        val next = normalizeType(cur.searchSource, type)
        if (next == cur.searchType && cur.isShowingResults) {
            // 同一类型重复点击：不重复请求
            return
        }
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                searchType = next,
                isSearching = false,
                error = null,
                errorTitle = null,
                emptyHint = null,
                currentPage = 1,
                hasMore = false
            )
        }
        if (cur.isShowingResults && cur.query.isNotBlank()) onSearch(cur.query)
    }

    // ===== 远端歌单预览（全部音源通用） =====

    /** 兼容旧入口：网易云推荐区/搜索结果的歌单点击 */
    fun previewNeteasePlaylist(playlistId: Long, playlistName: String) {
        openRemotePlaylist(MusicSource.NETEASE, playlistId.toString(), playlistName)
    }

    fun openRemotePlaylist(source: MusicSource, remoteId: String, name: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    previewSource = source,
                    previewPlaylistId = remoteId,
                    previewPlaylistName = name,
                    previewSongs = emptyList(),
                    isLoadingPreview = true,
                    previewError = null
                )
            }
            try {
                if (!registry.isEnabled(source)) {
                    _uiState.update {
                        it.copy(isLoadingPreview = false, previewError = "${source.label}已在设置中关闭")
                    }
                    return@launch
                }
                if (source == MusicSource.NETEASE) {
                    val id = remoteId.toLongOrNull()
                    if (id == null || id <= 0L) {
                        _uiState.update { it.copy(isLoadingPreview = false, previewError = "歌单 id 无效") }
                        return@launch
                    }
                    val resp = withContext(Dispatchers.IO) { NeteaseApiClient.getPlaylistDetail(id) }
                    val songs = withContext(Dispatchers.IO) { NeteaseSongParser.parsePlaylistSongs(resp) }
                    val list = songs.map { song ->
                        Music(
                            id = "netease_${song.id}",
                            title = song.name,
                            artist = song.artistName,
                            coverUrl = song.coverUrl,
                            duration = song.duration,
                            source = "NETEASE",
                            neteaseId = song.id
                        )
                    }
                    _uiState.update {
                        it.copy(
                            previewSongs = list,
                            isLoadingPreview = false,
                            previewError = if (list.isEmpty()) "歌单为空或加载失败" else null
                        )
                    }
                } else {
                    val detail = withContext(Dispatchers.IO) {
                        registry.playlist(source)?.playlistDetail(remoteId)
                    }
                    if (detail == null) {
                        _uiState.update {
                            it.copy(isLoadingPreview = false, previewError = "歌单加载失败，可能已失效或需要登录")
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                previewSongs = detail.songs,
                                previewPlaylistName = detail.summary.name.ifBlank { name },
                                isLoadingPreview = false,
                                previewError = if (detail.songs.isEmpty()) "歌单为空" else null
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("SearchVM", "openRemotePlaylist failed", e)
                _uiState.update {
                    it.copy(isLoadingPreview = false, previewError = "加载失败: ${e.localizedMessage ?: "未知错误"}")
                }
            }
        }
    }

    fun hidePreview() {
        _uiState.update {
            it.copy(
                previewSource = null,
                previewPlaylistId = null,
                previewPlaylistName = "",
                previewSongs = emptyList(),
                isLoadingPreview = false,
                previewError = null
            )
        }
    }

    /** 歌单预览里点歌：网易云走既有取流/兜底链路，其它音源走 PlaybackSourceResolver */
    fun playPreviewSong(index: Int) {
        val state = _uiState.value
        val song = state.previewSongs.getOrNull(index) ?: return
        if (state.previewSource == MusicSource.NETEASE || song.musicSource == MusicSource.NETEASE) {
            playNeteasePreviewSong(index)
        } else {
            playRemoteSong(song, state.previewSongs)
        }
    }

    fun playNeteasePreviewSong(index: Int) {
        val songs = _uiState.value.previewSongs
        val song = songs.getOrNull(index) ?: return
        viewModelScope.launch {
            try {
                val resp = withContext(Dispatchers.IO) { NeteaseApiClient.getSongUrl(song.neteaseId) }
                val url = NeteaseSongParser.parseSongUrlRaw(resp)
                if (url != null && url != "__VIP_ONLY__") {
                    val music = song.copy(url = url)
                    val list = songs.toMutableList().also { it[index] = music }
                    musicPlayer.playSongList(list, index)
                } else {
                    fallbackToBilibiliForPreview(song)
                }
            } catch (e: Exception) {
                Log.e("SearchVM", "playNeteasePreviewSong failed", e)
                fallbackToBilibiliForPreview(song)
            }
        }
    }

    private suspend fun fallbackToBilibiliForPreview(song: Music) {
        try {
            val keyword = "${song.title} ${song.artist}"
            val best = BilibiliApiClient.pickClosestVideo(keyword, song.duration / 1000L) ?: return
            val detail = BilibiliApiClient.getVideoDetail(best.bvid) ?: return
            val streamUrl = BilibiliApiClient.getAudioUrl(best.bvid, detail.cid) ?: return
            // 保留所有预览歌曲在队列中
            val allSongs = _uiState.value.previewSongs.toMutableList()
            val idx = allSongs.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
            allSongs[idx] = song.copy(url = streamUrl, bvid = best.bvid)
            musicPlayer.playSongList(allSongs, idx)
        } catch (e: Exception) {
            _uiState.update { it.copy(error = "播放失败: 所有音源均不可用") }
        }
    }

    /** 把当前预览的歌单复制为本地歌单（全部音源通用） */
    fun addPreviewToPlaylist() {
        val state = _uiState.value
        val songs = state.previewSongs
        val playlistName = state.previewPlaylistName.ifBlank { "导入歌单" }
        if (songs.isEmpty()) return
        viewModelScope.launch {
            try {
                val playlist = Playlist(name = playlistName, description = "")
                repository.insertPlaylist(playlist)
                repository.batchAddSongsToPlaylist(playlist.id, songs)
                _uiState.update { it.copy(error = "已创建歌单「$playlistName」并添加 ${songs.size} 首歌曲") }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "创建失败: ${e.localizedMessage}") }
            }
        }
    }

    // ===== QQ / 酷狗 歌手详情 =====

    fun openRemoteArtist(artist: RemoteArtistItem) {
        if (artist.source != MusicSource.QQMUSIC && artist.source != MusicSource.KUGOU) return
        _uiState.update {
            it.copy(
                artistDetail = ArtistDetailUi(
                    source = artist.source,
                    artistId = artist.id,
                    name = artist.name,
                    coverUrl = artist.avatar,
                    isLoading = true,
                    hint = null
                )
            )
        }
        viewModelScope.launch {
            if (!registry.isEnabled(artist.source)) {
                _uiState.update { s ->
                    s.artistDetail?.takeIf { it.source == artist.source && it.artistId == artist.id }?.let { cur ->
                        s.copy(artistDetail = cur.copy(isLoading = false, hint = "${artist.source.label}已在设置中关闭"))
                    } ?: s
                }
                return@launch
            }
            val songs = withContext(Dispatchers.IO) {
                when (artist.source) {
                    MusicSource.QQMUSIC -> QqApi.getArtistSongs(artist.id, 1, 50)
                    MusicSource.KUGOU -> KugouApi.getArtistSongs(artist.id, 1, 50)
                    else -> emptyList()
                }
            }
            val hint = when {
                songs.isNotEmpty() -> null
                artist.source == MusicSource.QQMUSIC && QqApi.lastResponseCode == 2001 -> QQ_LOGIN_HINT
                else -> "该歌手的歌曲暂时无法加载"
            }
            _uiState.update { s ->
                s.artistDetail?.takeIf { it.source == artist.source && it.artistId == artist.id }?.let { cur ->
                    s.copy(artistDetail = cur.copy(songs = songs, isLoading = false, hint = hint))
                } ?: s
            }
        }
    }

    fun closeArtistDetail() {
        _uiState.update { it.copy(artistDetail = null) }
    }

    fun playArtistSong(song: Music) {
        playRemoteSong(song, _uiState.value.artistDetail?.songs)
    }

    // ===== QQ / 酷狗 / 汽水 歌曲播放（resolver 取流 + B 站兜底） =====

    /**
     * 播放非 B 站/网易云音源的歌曲：
     * 1. [PlaybackSourceResolver.resolve] 取流（QQ/酷狗走各自 StreamResolver，汽水无取流 → 自动 B 站兜底）；
     * 2. 拿到 [com.bilimusic.data.player.PlayableSource] 后 `musicPlayer.playSong(source, song, queue, autoPlay = true)`；
     * 3. 解析失败（null）回退 `playSongList(queue, idx)` 并提示。
     */
    fun playRemoteSong(song: Music, list: List<Music>? = null) {
        playJob?.cancel()
        playJob = viewModelScope.launch {
            val queue = list?.takeIf { it.isNotEmpty() }
                ?: _uiState.value.remoteSongs.takeIf { it.isNotEmpty() }
                ?: listOf(song)
            val idx = queue.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
            try {
                val resolved = playbackResolver.resolve(song)
                if (resolved != null) {
                    musicPlayer.playSong(resolved, song, queue, autoPlay = true)
                } else {
                    musicPlayer.playSongList(queue, idx)
                    Toast.makeText(context, "没有可用音源 (｡ŏ﹏ŏ)", Toast.LENGTH_SHORT).show()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("SearchVM", "playRemoteSong failed", e)
                Toast.makeText(context, "播放失败: ${e.localizedMessage ?: "未知错误"}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ===== 添加到歌单（QQ/酷狗/汽水 歌曲 & 网易云歌曲） =====

    fun addRemoteSongToPlaylist(song: Music, playlistId: String) {
        viewModelScope.launch {
            try {
                _uiState.update { it.copy(error = null) }
                repository.addSongToPlaylist(playlistId, song)
                _uiState.update { it.copy(error = "已添加到歌单") }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "添加失败: ${e.localizedMessage}", errorTitle = "错误") }
            }
        }
    }

    fun addNeteaseSongToPlaylist(song: NeteaseSong, playlistId: String) {
        viewModelScope.launch {
            try {
                _uiState.update { it.copy(error = null) }
                val music = Music(
                    id = "netease_${song.id}",
                    title = song.name,
                    artist = song.artistName,
                    coverUrl = song.coverUrl,
                    duration = song.duration,
                    source = "NETEASE",
                    neteaseId = song.id
                )
                repository.addSongToPlaylist(playlistId, music)
                _uiState.update { it.copy(error = "已添加到歌单") }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "添加失败: ${e.localizedMessage}", errorTitle = "错误") }
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            runCatching { repository.clearSearchHistory() }
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch {
            runCatching { repository.deleteSearchHistoryItem(id) }
        }
    }

    private var playJob: Job? = null

    fun playNeteaseSong(song: NeteaseSong) {
        playJob?.cancel()
        playJob = viewModelScope.launch {
            try {
                _uiState.update { it.copy(isSearching = true, error = null) }
                val resp = withContext(Dispatchers.IO) {
                    NeteaseApiClient.getSongUrl(song.id)
                }
                val url = NeteaseSongParser.parseSongUrlRaw(resp)

                if (url != null && url != "__VIP_ONLY__") {
                    val allResults = _uiState.value.neteaseResults
                    val playlist = if (allResults.isNotEmpty()) {
                        // 搜索结果列表 → 全部加入队列
                        allResults.map { s ->
                            Music(
                                id = "netease_${s.id}",
                                title = s.name, artist = s.artistName, coverUrl = s.coverUrl,
                                duration = s.duration / 1000L,
                                url = if (s.id == song.id) url else null,
                                source = "NETEASE", neteaseId = s.id
                            )
                        }
                    } else {
                        // 从推荐/热歌/雷达等非搜索入口播放 → 单曲队列
                        listOf(Music(
                            id = "netease_${song.id}",
                            title = song.name, artist = song.artistName, coverUrl = song.coverUrl,
                            duration = song.duration / 1000L,
                            url = url, source = "NETEASE", neteaseId = song.id
                        ))
                    }
                    val playIndex = playlist.indexOfFirst { it.neteaseId == song.id }.coerceAtLeast(0)
                    musicPlayer.playSongList(playlist, playIndex)
                    _uiState.update { it.copy(isSearching = false) }
                } else {
                    // NetEase doesn't have playable URL (VIP trial) → fallback to 哔哩哔哩
                    _uiState.update { it.copy(isSearching = false, error = null) }
                    Toast.makeText(context, "网易云无完整音源，自动切换到哔哩哔哩播放 (・∀・)", Toast.LENGTH_SHORT).show()
                    fallbackToBilibili(song)
                }
            } catch (e: Exception) {
                Log.e("SearchVM", "playNeteaseSong failed", e)
                Toast.makeText(context, "网易云播放失败，自动切换到哔哩哔哩 (｡ŏ﹏ŏ)", Toast.LENGTH_SHORT).show()
                fallbackToBilibili(song)
            }
        }
    }

    private suspend fun fallbackToBilibili(song: NeteaseSong) {
        try {
            val keyword = "${song.name} ${song.artistName}"
            val best = BilibiliApiClient.pickClosestVideo(keyword, song.duration / 1000L) ?: return
            val detail = BilibiliApiClient.getVideoDetail(best.bvid) ?: return
            val streamUrl = BilibiliApiClient.getAudioUrl(best.bvid, detail.cid) ?: return

            // 将所有网易云搜索结果加入队列；当前歌曲用哔哩哔哩音源替代
            val allResults = _uiState.value.neteaseResults
            val playlist = if (allResults.isNotEmpty()) {
                allResults.map { s ->
                    if (s.id == song.id) {
                        Music(id = best.bvid, title = song.name, artist = song.artistName,
                            coverUrl = song.coverUrl ?: best.coverUrl, duration = song.duration,
                            url = streamUrl, bvid = best.bvid, source = "NETEASE", neteaseId = song.id)
                    } else {
                        Music(id = "netease_${s.id}", title = s.name, artist = s.artistName,
                            coverUrl = s.coverUrl, duration = s.duration / 1000L,
                            url = null, source = "NETEASE", neteaseId = s.id)
                    }
                }
            } else {
                listOf(Music(id = best.bvid, title = song.name, artist = song.artistName,
                    coverUrl = song.coverUrl ?: best.coverUrl, duration = song.duration,
                    url = streamUrl, bvid = best.bvid, source = "NETEASE", neteaseId = song.id))
            }
            val playIndex = playlist.indexOfFirst { it.neteaseId == song.id }.coerceAtLeast(0)
            musicPlayer.playSongList(playlist, playIndex)
        } catch (e: Exception) {
            Log.e("SearchVM", "fallbackToBilibili failed", e)
            _uiState.update { it.copy(error = "播放失败: 所有音源均不可用", errorTitle = "播放失败") }
        }
    }

    fun playSongFromSearch(song: NeteaseSong) {
        playNeteaseSong(song)
    }

    fun downloadNeteaseSong(song: NeteaseSong) {
        viewModelScope.launch {
            try {
                val resp = withContext(Dispatchers.IO) { NeteaseApiClient.getSongUrl(song.id) }
                val url = NeteaseSongParser.parseSongUrlRaw(resp)
                if (url != null && url != "__VIP_ONLY__") {
                    val task = DownloadTask(
                        id = "netease_${song.id}",
                        musicId = "netease_${song.id}",
                        title = song.name,
                        artist = song.artistName,
                        coverUrl = song.coverUrl,
                        url = url,
                        status = DownloadStatus.PENDING
                    )
                    repository.addDownloadTask(task)
                    _uiState.update { it.copy(error = "已添加到下载列表") }
                } else {
                    Toast.makeText(context, "该歌曲无可用下载源 (｡ŏ﹏ŏ)", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e("SearchVM", "downloadNeteaseSong failed", e)
            }
        }
    }
    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()

    fun fetchSuggestions(keyword: String) {
        if (keyword.isBlank()) { _suggestions.value = emptyList(); return }
        viewModelScope.launch {
            try {
                val tags = BilibiliApiClient.fetchSearchSuggestions(keyword)
                if (_suggestions.value != tags) _suggestions.value = tags
            } catch (_: Exception) {}
        }
    }

    var filterLongVideos = true
    var filterLoopTitle = true
    var searchSort = "totalrank"
    var filterKeywords = ""

    init {
        viewModelScope.launch { preferences.searchSort.collect { searchSort = it } }
        viewModelScope.launch { preferences.filterLongVideos.collect { filterLongVideos = it } }
        viewModelScope.launch { preferences.filterLoopTitle.collect { filterLoopTitle = it } }
        viewModelScope.launch { preferences.filterKeywords.collect { filterKeywords = it } }
    }

    private fun shouldFilter(video: BilibiliVideo): Boolean {
        if (filterLongVideos && video.duration > 600) return true
        if (filterLoopTitle && video.title.contains("循环")) return true
        if (filterKeywords.isNotBlank()) {
            filterKeywords.split("|").forEach { kw ->
                if (kw.isNotBlank() && video.title.contains(kw.trim(), ignoreCase = true)) return true
            }
        }
        return false
    }

    fun playSong(video: BilibiliVideo) {
        if (video.bvid.isBlank()) return
        // 取消上一次播放任务
        playJob?.cancel()
        playJob = viewModelScope.launch {
            try {
                _uiState.update { it.copy(isSearching = true, error = null) }
                val detail = BilibiliApiClient.getVideoDetail(video.bvid)
                if (detail != null) {
                    // 直接获取流式URL（不等待完整下载）
                    val streamUrl = BilibiliApiClient.getAudioUrl(video.bvid, detail.cid)
                    if (streamUrl != null) {
                        // 将所有搜索结果加入播放队列，URL 在切歌时按需解析
                        val allResults = _uiState.value.searchResults
                        val playlist = allResults.map { v ->
                            Music(
                                id = v.bvid,
                                title = v.title,
                                artist = v.author,
                                coverUrl = v.coverUrl,
                                duration = v.duration * 1000,
                                url = if (v.bvid == video.bvid) streamUrl else null,
                                bvid = v.bvid
                            )
                        }
                        val playIndex = playlist.indexOfFirst { it.bvid == video.bvid }.coerceAtLeast(0)
                        repository.saveMusic(playlist[playIndex])
                        musicPlayer.playSongList(playlist, playIndex)
                        _uiState.update { it.copy(isSearching = false) }
                        return@launch
                    }
                }
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        error = "无法获取音频源 (可能: 版权限制 / 接口限制 / 网络问题)\nBVID: ${video.bvid}",
                        errorTitle = "播放失败"
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 被取消，忽略
            } catch (e: Exception) {
                Log.e("SearchVM", "playSong failed", e)
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        error = "播放失败: ${e.localizedMessage ?: "未知网络错误"}",
                        errorTitle = "播放失败"
                    )
                }
            }
        }
    }

    fun downloadSong(video: BilibiliVideo) {
        if (video.bvid.isBlank()) return
        viewModelScope.launch {
            try {
                _uiState.update { it.copy(error = null) }
                val detail = BilibiliApiClient.getVideoDetail(video.bvid)
                if (detail != null) {
                    val audioUrl = BilibiliApiClient.getAudioUrl(video.bvid, detail.cid)
                    if (audioUrl != null) {
                        val task = DownloadTask(
                            id = video.bvid,
                            musicId = video.bvid,
                            title = video.title.ifBlank { detail.title },
                            artist = video.author.ifBlank { detail.owner?.name ?: "未知" },
                            coverUrl = video.coverUrl ?: detail.pic,
                            url = audioUrl,
                            status = DownloadStatus.PENDING
                        )
                        repository.addDownloadTask(task)
                        _uiState.update { it.copy(error = "已添加到下载列表") }
                    } else {
                        _uiState.update { it.copy(error = "获取音频链接失败", errorTitle = "下载失败") }
                    }
                }
            } catch (e: Exception) {
                Log.e("SearchVM", "download failed", e)
                _uiState.update {
                    it.copy(error = "下载失败: ${e.localizedMessage ?: "未知错误"}", errorTitle = "下载失败")
                }
            }
        }
    }

    // ===== Batch Selection =====
    fun toggleSelection(id: String) {
        _uiState.update {
            val newSet = it.selectedIds.toMutableSet()
            if (newSet.contains(id)) newSet.remove(id) else newSet.add(id)
            it.copy(selectedIds = newSet, isSelecting = newSet.isNotEmpty())
        }
    }

    fun enterSelectionMode(firstId: String) {
        _uiState.update { it.copy(isSelecting = true, selectedIds = setOf(firstId)) }
    }

    fun exitSelectionMode() {
        _uiState.update { it.copy(isSelecting = false, selectedIds = emptySet()) }
    }

    fun selectAll() {
        _uiState.update { it.copy(selectedIds = it.searchResults.map { v -> v.bvid }.toSet()) }
    }

    fun batchAddToPlaylist(playlistId: String) {
        val selected = _uiState.value.selectedIds
        viewModelScope.launch {
            selected.forEach { bvid ->
                val video = _uiState.value.searchResults.find { it.bvid == bvid } ?: return@forEach
                try {
                    val detail = BilibiliApiClient.getVideoDetail(bvid)
                    if (detail != null) {
                        val audioUrl = BilibiliApiClient.getAudioUrl(bvid, detail.cid)
                        val music = Music(
                            id = bvid, title = video.title, artist = video.author,
                            coverUrl = video.coverUrl, duration = video.duration * 1000,
                            url = audioUrl, bvid = bvid
                        )
                        repository.addSongToPlaylist(playlistId, music)
                    }
                } catch (_: Exception) {}
            }
            _uiState.update { it.copy(error = "已添加到歌单", isSelecting = false, selectedIds = emptySet()) }
        }
    }

    fun batchDownload() {
        val selected = _uiState.value.selectedIds
        selected.forEach { bvid ->
            val video = _uiState.value.searchResults.find { it.bvid == bvid } ?: return@forEach
            downloadSong(video)
        }
        _uiState.update { it.copy(error = "已添加到下载列表", isSelecting = false, selectedIds = emptySet()) }
    }

    fun addToPlaylist(video: BilibiliVideo, playlistId: String) {
        viewModelScope.launch {
            try {
                _uiState.update { it.copy(error = null) }
                val detail = BilibiliApiClient.getVideoDetail(video.bvid)
                if (detail != null) {
                    val audioUrl = BilibiliApiClient.getAudioUrl(video.bvid, detail.cid)
                    val music = Music(
                        id = video.bvid,
                        title = video.title.ifBlank { detail.title },
                        artist = video.author.ifBlank { detail.owner?.name ?: "未知" },
                        coverUrl = video.coverUrl ?: detail.pic,
                        duration = video.duration * 1000,
                        url = audioUrl,
                        bvid = video.bvid
                    )
                    repository.addSongToPlaylist(playlistId, music)
                    _uiState.update { it.copy(error = "已添加到歌单") }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "添加失败: ${e.localizedMessage}", errorTitle = "错误") }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null, errorTitle = null) }
    }
}