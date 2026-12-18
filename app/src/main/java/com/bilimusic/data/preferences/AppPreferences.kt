package com.bilimusic.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.bilimusic.data.model.PlayMode
import com.bilimusic.data.model.ProgressBarStyle
import com.bilimusic.data.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.math.BigInteger
import java.security.SecureRandom

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "bilimusic_settings")

class AppPreferences(private val context: Context) {

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        private val KEY_SEED_COLOR = intPreferencesKey("seed_color")
        private val KEY_BLUR_DEGREE = floatPreferencesKey("blur_degree")
        private val KEY_PROGRESS_STYLE = stringPreferencesKey("progress_style")
        private val KEY_PLAY_MODE = stringPreferencesKey("play_mode")
        private val KEY_BILIBILI_COOKIE = stringPreferencesKey("bilibili_cookie")
        private val KEY_NETEASE_COOKIE = stringPreferencesKey("netease_cookie")
        private val KEY_QQ_COOKIE = stringPreferencesKey("qq_cookie")
        private val KEY_SLEEP_TIMER_MILLIS = longPreferencesKey("sleep_timer_millis")
        private val KEY_SLEEP_TIMER_START = longPreferencesKey("sleep_timer_start")
        private val KEY_LAST_PLAYED_SONG_ID = stringPreferencesKey("last_played_song_id")
        private val KEY_LAST_PLAYED_POSITION = longPreferencesKey("last_played_position")
        private val KEY_LAST_PLAYLIST_ID = stringPreferencesKey("last_playlist_id")
        private val KEY_LAST_PLAYED_SONG_JSON = stringPreferencesKey("last_played_song_json")
        private val KEY_LAST_PLAYLIST_JSON = stringPreferencesKey("last_playlist_json")
        private val KEY_PLAYER_BG_PURE_COLOR = booleanPreferencesKey("player_bg_pure_color")
        private val KEY_DOWNLOAD_PATH = stringPreferencesKey("download_path")
        private val KEY_AUDIO_QUALITY = stringPreferencesKey("audio_quality")
        private val KEY_FIRST_LAUNCH = booleanPreferencesKey("first_launch")
        private val KEY_SPRING_DAMPING = floatPreferencesKey("spring_damping")
        private val KEY_SPRING_STIFFNESS = floatPreferencesKey("spring_stiffness")
        private val KEY_SPRING_ENABLED = booleanPreferencesKey("spring_enabled")
        private val KEY_NETEASE_PLAYLIST_SORT = stringPreferencesKey("netease_playlist_sort")
        private val KEY_BACKGROUND_IMAGE_PATH = stringPreferencesKey("background_image_path")
        private val KEY_BACKGROUND_OPACITY = floatPreferencesKey("background_opacity")
        private val KEY_BACKGROUND_BLUR = floatPreferencesKey("background_blur")
        private val KEY_QISHUI_DEVICE_ID = stringPreferencesKey("qishui_device_id")
        private val QISHUI_DEVICE_ID_REGEX = Regex("^\\d{19}$")
    }

    // ===== Theme =====
    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        when (prefs[KEY_THEME_MODE]) {
            "light" -> ThemeMode.LIGHT
            "dark" -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name.lowercase()
        }
    }

    val useDynamicColor: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_USE_DYNAMIC_COLOR] ?: true
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_USE_DYNAMIC_COLOR] = enabled
        }
    }

    val seedColor: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[KEY_SEED_COLOR] ?: 0xFF6750A4.toInt()
    }

    suspend fun setSeedColor(color: Int) {
        context.dataStore.edit { prefs ->
            prefs[KEY_SEED_COLOR] = color
        }
    }

    // ===== Player =====
    val blurDegree: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_BLUR_DEGREE] ?: 100f
    }

    suspend fun setBlurDegree(degree: Float) {
        context.dataStore.edit { prefs ->
            prefs[KEY_BLUR_DEGREE] = degree
        }
    }

    val progressBarStyle: Flow<ProgressBarStyle> = context.dataStore.data.map { prefs ->
        try {
            ProgressBarStyle.valueOf(prefs[KEY_PROGRESS_STYLE] ?: "LINEAR")
        } catch (e: Exception) {
            ProgressBarStyle.LINEAR
        }
    }

    suspend fun setProgressBarStyle(style: ProgressBarStyle) {
        context.dataStore.edit { prefs ->
            prefs[KEY_PROGRESS_STYLE] = style.name
        }
    }

    val playMode: Flow<PlayMode> = context.dataStore.data.map { prefs ->
        try {
            PlayMode.valueOf(prefs[KEY_PLAY_MODE] ?: "LOOP")
        } catch (e: Exception) {
            PlayMode.LOOP
        }
    }

    suspend fun setPlayMode(mode: PlayMode) {
        context.dataStore.edit { prefs ->
            prefs[KEY_PLAY_MODE] = mode.name
        }
    }

    // ===== Account =====
    val bilibiliCookie: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_BILIBILI_COOKIE] ?: ""
    }

    suspend fun setBilibiliCookie(cookie: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_BILIBILI_COOKIE] = cookie
        }
    }

    // ===== NetEase =====
    val neteaseCookie: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_NETEASE_COOKIE] ?: ""
    }

    suspend fun setNeteaseCookie(cookie: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_NETEASE_COOKIE] = cookie
        }
    }

    val neteaseUserId: Flow<Long> = context.dataStore.data.map { prefs ->
        prefs[longPreferencesKey("netease_user_id")] ?: 0L
    }

    suspend fun setNeteaseUserId(id: Long) {
        context.dataStore.edit { prefs ->
            prefs[longPreferencesKey("netease_user_id")] = id
        }
    }

    // ===== QQ Music =====
    /** QQ 登录态 cookie 串（`uin=...; qm_keyst=...; tmeLoginType=2`），空串=未登录 */
    val qqCookie: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_QQ_COOKIE] ?: ""
    }

    suspend fun setQqCookie(cookie: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_QQ_COOKIE] = cookie
        }
    }

    suspend fun clearQqCookie() {
        context.dataStore.edit { prefs ->
            prefs.remove(KEY_QQ_COOKIE)
        }
    }

    // ===== Search Sort =====
    private val KEY_SEARCH_SORT = stringPreferencesKey("search_sort")

    val searchSort: Flow<String> = context.dataStore.data.map { it[KEY_SEARCH_SORT] ?: "totalrank" }
    suspend fun setSearchSort(sort: String) { context.dataStore.edit { it[KEY_SEARCH_SORT] = sort } }

    // ===== Search Filters =====
    private val KEY_FILTER_LONG = booleanPreferencesKey("filter_long_videos")
    private val KEY_FILTER_LOOP = booleanPreferencesKey("filter_loop_title")

    val filterLongVideos: Flow<Boolean> = context.dataStore.data.map { it[KEY_FILTER_LONG] ?: true }
    val filterLoopTitle: Flow<Boolean> = context.dataStore.data.map { it[KEY_FILTER_LOOP] ?: true }

    suspend fun setFilterLongVideos(enabled: Boolean) { context.dataStore.edit { it[KEY_FILTER_LONG] = enabled } }
    suspend fun setFilterLoopTitle(enabled: Boolean) { context.dataStore.edit { it[KEY_FILTER_LOOP] = enabled } }

    private val KEY_FILTER_KEYWORDS = stringPreferencesKey("filter_keywords")
    val filterKeywords: Flow<String> = context.dataStore.data.map { it[KEY_FILTER_KEYWORDS] ?: "" }
    suspend fun setFilterKeywords(keywords: String) { context.dataStore.edit { it[KEY_FILTER_KEYWORDS] = keywords } }

    // ===== Page Transition =====
    private val KEY_PAGE_TRANSITION = stringPreferencesKey("page_transition")

    val pageTransition: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_PAGE_TRANSITION] ?: "slide"
    }

    suspend fun setPageTransition(transition: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_PAGE_TRANSITION] = transition
        }
    }

    // ===== Sleep Timer =====
    val sleepTimerMillis: Flow<Long> = context.dataStore.data.map { prefs ->
        prefs[KEY_SLEEP_TIMER_MILLIS] ?: 0L
    }

    val sleepTimerStart: Flow<Long> = context.dataStore.data.map { prefs ->
        prefs[KEY_SLEEP_TIMER_START] ?: 0L
    }

    suspend fun setSleepTimer(millis: Long) {
        context.dataStore.edit { prefs ->
            prefs[KEY_SLEEP_TIMER_MILLIS] = millis
            prefs[KEY_SLEEP_TIMER_START] = System.currentTimeMillis()
        }
    }

    suspend fun clearSleepTimer() {
        context.dataStore.edit { prefs ->
            prefs.remove(KEY_SLEEP_TIMER_MILLIS)
            prefs.remove(KEY_SLEEP_TIMER_START)
        }
    }

    // ===== Player State =====
    val lastPlayedSongId: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_LAST_PLAYED_SONG_ID] ?: ""
    }

    suspend fun setLastPlayedSongId(id: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LAST_PLAYED_SONG_ID] = id
        }
    }

    val lastPlayedPosition: Flow<Long> = context.dataStore.data.map { prefs ->
        prefs[KEY_LAST_PLAYED_POSITION] ?: 0L
    }

    suspend fun setLastPlayedPosition(position: Long) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LAST_PLAYED_POSITION] = position
        }
    }

    val lastPlaylistId: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_LAST_PLAYLIST_ID] ?: ""
    }

    suspend fun setLastPlaylistId(id: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LAST_PLAYLIST_ID] = id
        }
    }

    // 上次播放的完整歌曲信息（JSON，用于重启后重建 Music 恢复播放）
    val lastPlayedSongJson: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_LAST_PLAYED_SONG_JSON] ?: ""
    }

    suspend fun setLastPlayedSongJson(json: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LAST_PLAYED_SONG_JSON] = json
        }
    }

    // 上次播放的完整歌单列表（JSON 数组，用于重启后恢复播放列表）
    val lastPlaylistJson: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_LAST_PLAYLIST_JSON] ?: ""
    }

    suspend fun setLastPlaylistJson(json: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LAST_PLAYLIST_JSON] = json
        }
    }

    // ===== Player Background =====
    val playerBgPureColor: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_PLAYER_BG_PURE_COLOR] ?: false
    }

    suspend fun setPlayerBgPureColor(pure: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_PLAYER_BG_PURE_COLOR] = pure
        }
    }

    // ===== Lyrics =====
    private val KEY_LYRIC_BLUR_AMOUNT = floatPreferencesKey("lyric_blur_amount")
    val lyricBlurAmount: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_BLUR_AMOUNT] ?: 8f
    }

    suspend fun setLyricBlurAmount(amount: Float) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LYRIC_BLUR_AMOUNT] = amount
        }
    }

    private val KEY_LYRIC_BLUR_CURRENT = floatPreferencesKey("lyric_blur_current")
    val lyricBlurCurrent: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_BLUR_CURRENT] ?: 0f
    }
    suspend fun setLyricBlurCurrent(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_BLUR_CURRENT] = v }
    }
    private val KEY_LYRIC_BLUR_NEAR = floatPreferencesKey("lyric_blur_near")
    val lyricBlurNear: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_BLUR_NEAR] ?: 4f
    }
    suspend fun setLyricBlurNear(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_BLUR_NEAR] = v }
    }
    private val KEY_LYRIC_BLUR_MID = floatPreferencesKey("lyric_blur_mid")
    val lyricBlurMid: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_BLUR_MID] ?: 8f
    }
    suspend fun setLyricBlurMid(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_BLUR_MID] = v }
    }
    private val KEY_LYRIC_BLUR_FAR = floatPreferencesKey("lyric_blur_far")
    val lyricBlurFar: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_BLUR_FAR] ?: 12f
    }
    suspend fun setLyricBlurFar(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_BLUR_FAR] = v }
    }

    private val KEY_LYRIC_SCALE_CURRENT = floatPreferencesKey("lyric_scale_current")
    val lyricScaleCurrent: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_SCALE_CURRENT] ?: 1.15f
    }
    suspend fun setLyricScaleCurrent(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_SCALE_CURRENT] = v }
    }
    private val KEY_LYRIC_SCALE_INACTIVE = floatPreferencesKey("lyric_scale_inactive")
    val lyricScaleInactive: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_SCALE_INACTIVE] ?: 1.05f
    }
    suspend fun setLyricScaleInactive(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_SCALE_INACTIVE] = v }
    }
    private val KEY_LYRIC_SCALE_NEAR = floatPreferencesKey("lyric_scale_near")
    val lyricScaleNear: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_SCALE_NEAR] ?: 1.0f
    }
    suspend fun setLyricScaleNear(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_SCALE_NEAR] = v }
    }
    private val KEY_LYRIC_MAX_WIDTH = floatPreferencesKey("lyric_max_width")
    val lyricMaxWidth: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_MAX_WIDTH] ?: 0.9f
    }
    suspend fun setLyricMaxWidth(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_MAX_WIDTH] = v }
    }

    private val KEY_LYRIC_TEXT_ALIGN = stringPreferencesKey("lyric_text_align")
    val lyricTextAlign: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_TEXT_ALIGN] ?: "center"
    }

    suspend fun setLyricTextAlign(align: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LYRIC_TEXT_ALIGN] = align
        }
    }

    // ===== Mini Player =====
    private val KEY_MINI_PLAYER_ALPHA = floatPreferencesKey("mini_player_alpha")
    val miniPlayerAlpha: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_MINI_PLAYER_ALPHA] ?: 0f
    }

    suspend fun setMiniPlayerAlpha(alpha: Float) {
        context.dataStore.edit { prefs ->
            prefs[KEY_MINI_PLAYER_ALPHA] = alpha
        }
    }

    private val KEY_LYRIC_OFFSET_X = floatPreferencesKey("lyric_offset_x")
    val lyricOffsetX: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_OFFSET_X] ?: 0f
    }
    suspend fun setLyricOffsetX(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_OFFSET_X] = v }
    }
    private val KEY_LYRIC_OFFSET_Y = floatPreferencesKey("lyric_offset_y")
    val lyricOffsetY: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_OFFSET_Y] ?: -120f
    }
    suspend fun setLyricOffsetY(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_OFFSET_Y] = v }
    }
    private val KEY_LYRIC_OFFSET_MS = intPreferencesKey("lyric_offset_ms")
    val lyricOffsetMs: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_OFFSET_MS] ?: 0
    }
    suspend fun setLyricOffsetMs(v: Int) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_OFFSET_MS] = v }
    }

    // ===== jizura(印刷分镜)舞台的情绪 / 风格 =====
    // 对齐桌面 store 的 pvJizuraMood / pvJizuraStyle:'auto' 表示交给引擎按种子自选。
    private val KEY_JIZURA_MOOD = stringPreferencesKey("jizura_mood")
    val jizuraMood: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_JIZURA_MOOD] ?: "auto"
    }
    suspend fun setJizuraMood(v: String) {
        context.dataStore.edit { prefs -> prefs[KEY_JIZURA_MOOD] = v }
    }
    private val KEY_JIZURA_STYLE = stringPreferencesKey("jizura_style")
    val jizuraStyle: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_JIZURA_STYLE] ?: "auto"
    }
    suspend fun setJizuraStyle(v: String) {
        context.dataStore.edit { prefs -> prefs[KEY_JIZURA_STYLE] = v }
    }

    private val KEY_LYRIC_ALPHA_CURRENT = floatPreferencesKey("lyric_alpha_current")
    val lyricAlphaCurrent: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_ALPHA_CURRENT] ?: 1f
    }
    suspend fun setLyricAlphaCurrent(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_ALPHA_CURRENT] = v }
    }
    private val KEY_LYRIC_ALPHA_INACTIVE = floatPreferencesKey("lyric_alpha_inactive")
    val lyricAlphaInactive: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_ALPHA_INACTIVE] ?: 0.30f
    }
    suspend fun setLyricAlphaInactive(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_ALPHA_INACTIVE] = v }
    }
    private val KEY_LYRIC_KARAOKE_ENABLED = booleanPreferencesKey("lyric_karaoke_enabled")
    val lyricKaraokeEnabled: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_KARAOKE_ENABLED] ?: false
    }
    suspend fun setLyricKaraokeEnabled(v: Boolean) {
        context.dataStore.edit { prefs -> prefs[KEY_LYRIC_KARAOKE_ENABLED] = v }
    }

    // ===== Lyric Font Size =====
    private val KEY_LYRIC_FONT_SIZE = floatPreferencesKey("lyric_font_size")
    val lyricFontSize: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_FONT_SIZE] ?: 24f
    }

    suspend fun setLyricFontSize(size: Float) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LYRIC_FONT_SIZE] = size
        }
    }

    // ===== Download =====
    val downloadPath: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_DOWNLOAD_PATH] ?: "/storage/emulated/0/Music/BiliMusic"
    }

    suspend fun setDownloadPath(path: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_DOWNLOAD_PATH] = path
        }
    }

    private val KEY_DOWNLOAD_THREAD_COUNT = intPreferencesKey("download_thread_count")
    val downloadThreadCount: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[KEY_DOWNLOAD_THREAD_COUNT] ?: 3
    }

    suspend fun setDownloadThreadCount(count: Int) {
        context.dataStore.edit { prefs ->
            prefs[KEY_DOWNLOAD_THREAD_COUNT] = count.coerceIn(1, 5)
        }
    }

    // ===== Audio Quality =====
    val audioQuality: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_AUDIO_QUALITY] ?: "lossless"
    }
    suspend fun setAudioQuality(quality: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_AUDIO_QUALITY] = quality
        }
    }

    // ===== Spring Animation =====
    val springDamping: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_SPRING_DAMPING] ?: 0.7f
    }
    suspend fun setSpringDamping(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_SPRING_DAMPING] = v }
    }
    val springStiffness: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_SPRING_STIFFNESS] ?: 260f
    }
    suspend fun setSpringStiffness(v: Float) {
        context.dataStore.edit { prefs -> prefs[KEY_SPRING_STIFFNESS] = v }
    }
    val springEnabled: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_SPRING_ENABLED] ?: true
    }
    suspend fun setSpringEnabled(v: Boolean) {
        context.dataStore.edit { prefs -> prefs[KEY_SPRING_ENABLED] = v }
    }

    suspend fun resetSpringAnimationDefaults() {
        context.dataStore.edit { prefs ->
            prefs.remove(KEY_SPRING_DAMPING)
            prefs.remove(KEY_SPRING_STIFFNESS)
            prefs.remove(KEY_SPRING_ENABLED)
        }
    }

    // ===== Menu Subtitle =====
    private val KEY_SHOW_MENU_SUBTITLE = booleanPreferencesKey("show_menu_subtitle")
    val showMenuSubtitle: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_SHOW_MENU_SUBTITLE] ?: true
    }
    suspend fun setShowMenuSubtitle(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_SHOW_MENU_SUBTITLE] = enabled
        }
    }

    // ===== First Launch =====
    val isFirstLaunch: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_FIRST_LAUNCH] ?: true
    }

    suspend fun setFirstLaunchDone() {
        context.dataStore.edit { prefs ->
            prefs[KEY_FIRST_LAUNCH] = false
        }
    }

    // ===== NetEase Playlist Sort =====
    val neteasePlaylistSort: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_NETEASE_PLAYLIST_SORT] ?: "default"
    }

    suspend fun setNeteasePlaylistSort(sort: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_NETEASE_PLAYLIST_SORT] = sort
        }
    }

    // ===== Background Image =====
    val backgroundImagePath: Flow<String> = context.dataStore.data.map { prefs ->
        val p = prefs[KEY_BACKGROUND_IMAGE_PATH] ?: ""
        // 兼容旧数据：裸绝对路径补 file:// 前缀，保证 Coil 能加载
        if (p.startsWith("/")) "file://$p" else p
    }

    suspend fun setBackgroundImagePath(path: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_BACKGROUND_IMAGE_PATH] = path
        }
    }

    val backgroundOpacity: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_BACKGROUND_OPACITY] ?: 0.5f
    }

    suspend fun setBackgroundOpacity(opacity: Float) {
        context.dataStore.edit { prefs ->
            prefs[KEY_BACKGROUND_OPACITY] = opacity
        }
    }

    val backgroundBlur: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_BACKGROUND_BLUR] ?: 25f
    }

    suspend fun setBackgroundBlur(blur: Float) {
        context.dataStore.edit { prefs ->
            prefs[KEY_BACKGROUND_BLUR] = blur
        }
    }

    // ===== 全屏播放背景模糊（打开全屏时身后主界面内容的模糊效果） =====
    // 模糊强度（dp）：打开全屏播放时身后界面最终模糊到的半径，0=关闭
    private val KEY_PLAYER_BG_BLUR_INTENSITY = floatPreferencesKey("player_bg_blur_intensity")
    val playerBgBlurIntensity: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_PLAYER_BG_BLUR_INTENSITY] ?: 16f
    }
    suspend fun setPlayerBgBlurIntensity(v: Float) {
        context.dataStore.edit { prefs ->
            prefs[KEY_PLAYER_BG_BLUR_INTENSITY] = v.coerceIn(0f, 40f)
        }
    }
    // 收起全屏时模糊恢复时长（毫秒）：越小恢复越快
    private val KEY_PLAYER_BG_BLUR_RECOVER_MS = intPreferencesKey("player_bg_blur_recover_ms")
    val playerBgBlurRecoverMs: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[KEY_PLAYER_BG_BLUR_RECOVER_MS] ?: 250
    }
    suspend fun setPlayerBgBlurRecoverMs(v: Int) {
        context.dataStore.edit { prefs ->
            prefs[KEY_PLAYER_BG_BLUR_RECOVER_MS] = v.coerceIn(80, 1000)
        }
    }

    // ===== 缓存设置 =====
    // 自动缓存最近播放的N首歌曲（0=关闭）
    private val KEY_CACHE_COUNT = intPreferencesKey("cache_count")
    val cacheCount: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[KEY_CACHE_COUNT] ?: 20
    }
    suspend fun setCacheCount(count: Int) {
        context.dataStore.edit { prefs ->
            prefs[KEY_CACHE_COUNT] = count.coerceIn(0, 200)
        }
    }

    // ===== 应用内音量 =====
    private val KEY_APP_VOLUME = floatPreferencesKey("app_volume")
    val appVolume: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_APP_VOLUME] ?: 1f
    }
    suspend fun setAppVolume(vol: Float) {
        context.dataStore.edit { prefs ->
            prefs[KEY_APP_VOLUME] = vol.coerceIn(0f, 1f)
        }
    }

    // ===== 倍速/音调 =====
    private val KEY_PITCH_FOLLOWS_SPEED = booleanPreferencesKey("pitch_follows_speed")
    val pitchFollowsSpeed: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_PITCH_FOLLOWS_SPEED] ?: false
    }
    suspend fun setPitchFollowsSpeed(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_PITCH_FOLLOWS_SPEED] = enabled
        }
    }

    // ===== 开发者设置 =====
    // 歌单网格卡片背景透明度（歌单名称/歌曲数量区域的背景，0=完全透明）
    private val KEY_GRID_CARD_ALPHA = floatPreferencesKey("grid_card_alpha")

    // ===== 歌词间距 =====
    private val KEY_LYRIC_LINE_SPACING = floatPreferencesKey("lyric_line_spacing")
    val lyricLineSpacing: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_LYRIC_LINE_SPACING] ?: 24f  // 默认 24.dp
    }
    suspend fun setLyricLineSpacing(spacing: Float) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LYRIC_LINE_SPACING] = spacing.coerceIn(2f, 24f)
        }
    }
    val gridCardBackgroundAlpha: Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[KEY_GRID_CARD_ALPHA] ?: 0f
    }
    suspend fun setGridCardBackgroundAlpha(alpha: Float) {
        context.dataStore.edit { prefs ->
            prefs[KEY_GRID_CARD_ALPHA] = alpha
        }
    }

    // ===== v7 新增设置项（桌面端对齐） =====

    // 音源开关：QQ / 酷狗（关闭后搜索页不展示对应 Tab）
    private val KEY_SOURCE_QQ_ENABLED = booleanPreferencesKey("source_qq_enabled")
    private val KEY_SOURCE_KUGOU_ENABLED = booleanPreferencesKey("source_kugou_enabled")
    val sourceQqEnabled: Flow<Boolean> = context.dataStore.data.map { it[KEY_SOURCE_QQ_ENABLED] ?: true }
    val sourceKugouEnabled: Flow<Boolean> = context.dataStore.data.map { it[KEY_SOURCE_KUGOU_ENABLED] ?: true }
    suspend fun setSourceQqEnabled(enabled: Boolean) { context.dataStore.edit { it[KEY_SOURCE_QQ_ENABLED] = enabled } }
    suspend fun setSourceKugouEnabled(enabled: Boolean) { context.dataStore.edit { it[KEY_SOURCE_KUGOU_ENABLED] = enabled } }

    // 进度条高潮点
    private val KEY_CHORUS_ENABLED = booleanPreferencesKey("chorus_enabled")
    val chorusEnabled: Flow<Boolean> = context.dataStore.data.map { it[KEY_CHORUS_ENABLED] ?: true }
    suspend fun setChorusEnabled(enabled: Boolean) { context.dataStore.edit { it[KEY_CHORUS_ENABLED] = enabled } }

    // 悬浮歌词增强：字号 / 透明度 / 是否锁定（锁定后不拦截触摸）/ 行数
    private val KEY_FLOAT_LYRIC_FONT = floatPreferencesKey("float_lyric_font_sp")
    private val KEY_FLOAT_LYRIC_ALPHA = floatPreferencesKey("float_lyric_alpha")
    private val KEY_FLOAT_LYRIC_LOCKED = booleanPreferencesKey("float_lyric_locked")
    private val KEY_FLOAT_LYRIC_LINES = intPreferencesKey("float_lyric_lines")
    private val KEY_FLOAT_LYRIC_X = intPreferencesKey("float_lyric_x")
    private val KEY_FLOAT_LYRIC_Y = intPreferencesKey("float_lyric_y")
    val floatLyricFontSp: Flow<Float> = context.dataStore.data.map { it[KEY_FLOAT_LYRIC_FONT] ?: 18f }
    val floatLyricAlpha: Flow<Float> = context.dataStore.data.map { it[KEY_FLOAT_LYRIC_ALPHA] ?: 1f }
    val floatLyricLocked: Flow<Boolean> = context.dataStore.data.map { it[KEY_FLOAT_LYRIC_LOCKED] ?: false }
    val floatLyricLines: Flow<Int> = context.dataStore.data.map { it[KEY_FLOAT_LYRIC_LINES] ?: 2 }
    val floatLyricX: Flow<Int> = context.dataStore.data.map { it[KEY_FLOAT_LYRIC_X] ?: -1 }
    val floatLyricY: Flow<Int> = context.dataStore.data.map { it[KEY_FLOAT_LYRIC_Y] ?: -1 }
    suspend fun setFloatLyricFontSp(value: Float) { context.dataStore.edit { it[KEY_FLOAT_LYRIC_FONT] = value.coerceIn(12f, 34f) } }
    suspend fun setFloatLyricAlpha(value: Float) { context.dataStore.edit { it[KEY_FLOAT_LYRIC_ALPHA] = value.coerceIn(0.2f, 1f) } }
    suspend fun setFloatLyricLocked(value: Boolean) { context.dataStore.edit { it[KEY_FLOAT_LYRIC_LOCKED] = value } }
    suspend fun setFloatLyricLines(value: Int) { context.dataStore.edit { it[KEY_FLOAT_LYRIC_LINES] = value.coerceIn(1, 3) } }
    suspend fun setFloatLyricPosition(x: Int, y: Int) { context.dataStore.edit { it[KEY_FLOAT_LYRIC_X] = x; it[KEY_FLOAT_LYRIC_Y] = y } }

    // 自动更新：启动时检查 / 上次检查时间 / 跳过版本
    private val KEY_UPDATE_CHECK_ON_START = booleanPreferencesKey("update_check_on_start")
    private val KEY_UPDATE_LAST_CHECK = longPreferencesKey("update_last_check")
    private val KEY_UPDATE_SKIPPED_VERSION = stringPreferencesKey("update_skipped_version")
    val updateCheckOnStart: Flow<Boolean> = context.dataStore.data.map { it[KEY_UPDATE_CHECK_ON_START] ?: true }
    val updateLastCheck: Flow<Long> = context.dataStore.data.map { it[KEY_UPDATE_LAST_CHECK] ?: 0L }
    val updateSkippedVersion: Flow<String> = context.dataStore.data.map { it[KEY_UPDATE_SKIPPED_VERSION] ?: "" }
    suspend fun setUpdateCheckOnStart(enabled: Boolean) { context.dataStore.edit { it[KEY_UPDATE_CHECK_ON_START] = enabled } }
    suspend fun setUpdateLastCheck(ts: Long) { context.dataStore.edit { it[KEY_UPDATE_LAST_CHECK] = ts } }
    suspend fun setUpdateSkippedVersion(version: String) { context.dataStore.edit { it[KEY_UPDATE_SKIPPED_VERSION] = version } }

    // 伪装图标（activity-alias 名称，空串=默认图标）
    private val KEY_DISGUISE_ALIAS = stringPreferencesKey("disguise_alias")
    val disguiseAlias: Flow<String> = context.dataStore.data.map { it[KEY_DISGUISE_ALIAS] ?: "" }
    suspend fun setDisguiseAlias(alias: String) { context.dataStore.edit { it[KEY_DISGUISE_ALIAS] = alias } }

    // 链接导入历史（最近 20 条，逗号分隔）
    private val KEY_LINK_IMPORT_HISTORY = stringPreferencesKey("link_import_history")
    val linkImportHistory: Flow<String> = context.dataStore.data.map { it[KEY_LINK_IMPORT_HISTORY] ?: "" }
    suspend fun addLinkImportHistory(link: String) {
        context.dataStore.edit { prefs ->
            val list = (prefs[KEY_LINK_IMPORT_HISTORY] ?: "").split("\n".toRegex()).filter { it.isNotBlank() }.toMutableList()
            list.remove(link)
            list.add(0, link)
            prefs[KEY_LINK_IMPORT_HISTORY] = list.take(20).joinToString("\n")
        }
    }

    // ===== 酷狗登录态（仅追加新 key；对应桌面 kugouLogin.ts:1-135 / qqkugou.ts:185-494） =====
    private val KEY_KUGOU_COOKIE = stringPreferencesKey("kugou_cookie")
    private val KEY_KUGOU_TOKEN = stringPreferencesKey("kugou_token")
    private val KEY_KUGOU_USER_ID = stringPreferencesKey("kugou_user_id")
    private val KEY_KUGOU_VIP_TOKEN = stringPreferencesKey("kugou_vip_token")
    /** 设备指纹 mid（桌面 getOrCreateKugouMid，登录 / 云歌单请求都带） */
    private val KEY_KUGOU_MID = stringPreferencesKey("kugou_mid")

    val kugouCookie: Flow<String> = context.dataStore.data.map { it[KEY_KUGOU_COOKIE] ?: "" }
    val kugouToken: Flow<String> = context.dataStore.data.map { it[KEY_KUGOU_TOKEN] ?: "" }
    val kugouUserId: Flow<String> = context.dataStore.data.map { it[KEY_KUGOU_USER_ID] ?: "" }
    val kugouVipToken: Flow<String> = context.dataStore.data.map { it[KEY_KUGOU_VIP_TOKEN] ?: "" }
    val kugouMid: Flow<String> = context.dataStore.data.map { it[KEY_KUGOU_MID] ?: "" }

    /** 保存酷狗登录凭据（cookie 由 token/userid 派生，vipToken 可选） */
    suspend fun setKugouCredentials(cookie: String, token: String, userId: String, vipToken: String?) {
        context.dataStore.edit { prefs ->
            prefs[KEY_KUGOU_COOKIE] = cookie
            prefs[KEY_KUGOU_TOKEN] = token
            prefs[KEY_KUGOU_USER_ID] = userId
            if (!vipToken.isNullOrBlank()) prefs[KEY_KUGOU_VIP_TOKEN] = vipToken
        }
    }

    /** 落 / 复用设备指纹 mid（空串时由调用方生成后写入） */
    suspend fun setKugouMid(mid: String) {
        context.dataStore.edit { prefs -> prefs[KEY_KUGOU_MID] = mid }
    }

    /** 退出酷狗登录：清空全部登录态 */
    suspend fun clearKugou() {
        context.dataStore.edit { prefs ->
            prefs.remove(KEY_KUGOU_COOKIE)
            prefs.remove(KEY_KUGOU_TOKEN)
            prefs.remove(KEY_KUGOU_USER_ID)
            prefs.remove(KEY_KUGOU_VIP_TOKEN)
        }
    }

    // ===== 汽水音乐（匿名设备指纹；协议要求 19 位纯数字 deviceId） =====

    val qishuiDeviceId: Flow<String> = context.dataStore.data.map { it[KEY_QISHUI_DEVICE_ID] ?: "" }

    /**
     * 读取 / 生成汽水匿名设备指纹。
     *
     * 协议要求 deviceId 为 19 位纯数字；已存值合法则直接复用，否则按
     * `(randomBytes(8).readBigUInt64BE() % 9000000000000000000 + 1000000000000000000)`
     * 等价规则生成并落盘。生成与写入在同一个 DataStore.edit 事务内原子完成。
     */
    suspend fun getOrCreateQishuiDeviceId(): String {
        var result = ""
        context.dataStore.edit { prefs ->
            val saved = prefs[KEY_QISHUI_DEVICE_ID]
            result = if (saved != null && QISHUI_DEVICE_ID_REGEX.matches(saved)) {
                saved
            } else {
                generateQishuiDeviceId()
            }
            if (result != saved) prefs[KEY_QISHUI_DEVICE_ID] = result
        }
        return result
    }

    private fun generateQishuiDeviceId(): String {
        val bytes = ByteArray(8)
        SecureRandom().nextBytes(bytes)
        val unsigned = BigInteger(1, bytes)
        val value = unsigned.mod(BigInteger("9000000000000000000"))
            .add(BigInteger("1000000000000000000"))
        return value.toString()
    }
}
