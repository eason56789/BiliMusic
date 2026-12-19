package com.bilimusic.ui.screens.player

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import com.bilimusic.ui.theme.expressiveFastSpatial
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bilimusic.ui.components.BiliAsyncImage
import com.bilimusic.ui.components.neri.NeriChoiceChip
import com.bilimusic.ui.components.neri.NeriSwitch
import com.bilimusic.ui.theme.neri.LocalNeriDesign
import com.bilimusic.data.model.BilibiliVideo
import com.bilimusic.data.api.netease.NeteaseSong
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

// ===== Dialog states rendered inside TopButtonsRow =====
@Composable
internal fun TopButtonsRowDialogs(
    uiState: PlayerUiState,
    showSongDetailDialog: Boolean,
    onDismissSongDetail: () -> Unit,
    showLyricEditDialog: Boolean,
    lyrics: List<com.bilimusic.data.api.LyricLine>,
    onSaveLyrics: (List<com.bilimusic.data.api.LyricLine>) -> Unit,
    onDismissLyricEdit: () -> Unit,
    showQualityDialog: Boolean,
    qualityCurrent: String,
    onSelectQuality: (String) -> Unit,
    onDismissQuality: () -> Unit,
    showTimerDialog: Boolean,
    timerActive: Boolean,
    timerRemaining: Long,
    onSelectTimer: (Long) -> Unit,
    onClearTimer: () -> Unit,
    onDismissTimer: () -> Unit,
    showAudioAdjustSheet: Boolean,
    speedCurrent: Float,
    pitchCurrent: Float,
    pitchFollowsSpeed: Boolean,
    onSetSpeed: (Float) -> Unit,
    onSetPitch: (Float) -> Unit,
    onSetPitchFollowsSpeed: (Boolean) -> Unit,
    onDismissAudioAdjust: () -> Unit,
    showVolumeSheet: Boolean,
    appVolume: Float,
    onSetVolume: (Float) -> Unit,
    onDismissVolume: () -> Unit,
    showEqualizerSheet: Boolean,
    onDismissEqualizer: () -> Unit,
    musicPlayer: com.bilimusic.player.MusicPlayer? = null,
) {
    // Note: SpeedSheet and PitchSheet are already ModalBottomSheet instances.
    // SongDetail, LyricEdit, Quality, Timer are AlertDialog — they can be wrapped
    // in ModalBottomSheet but for simplicity keep them as AlertDialog with BottomSheet for speed/pitch.
    // The user wants all 6 as BottomSheet, so wrap them all:

    if (showSongDetailDialog) {
        SongDetailBottomSheet(uiState = uiState, onDismiss = onDismissSongDetail)
    }
    if (showLyricEditDialog) {
        LyricEditBottomSheet(lyrics = lyrics, onSave = onSaveLyrics, onDismiss = onDismissLyricEdit)
    }
    if (showQualityDialog) {
        QualityBottomSheet(current = qualityCurrent, onSelect = onSelectQuality, onDismiss = onDismissQuality)
    }
    if (showTimerDialog) {
        TimerBottomSheet(isActive = timerActive, remaining = timerRemaining, onSelect = onSelectTimer, onClear = onClearTimer, onDismiss = onDismissTimer)
    }
    if (showAudioAdjustSheet) {
        AudioAdjustSheet(
            currentSpeed = speedCurrent, currentPitch = pitchCurrent,
            pitchFollowsSpeed = pitchFollowsSpeed,
            onSetSpeed = onSetSpeed, onSetPitch = onSetPitch,
            onSetPitchFollowsSpeed = onSetPitchFollowsSpeed,
            onDismiss = onDismissAudioAdjust
        )
    }
    if (showVolumeSheet) {
        VolumeSliderSheet(appVolume = appVolume, onSetVolume = onSetVolume, onDismiss = onDismissVolume)
    }
    if (showEqualizerSheet) {
        if (musicPlayer != null) {
            EqualizerSheet(musicPlayer = musicPlayer, onDismiss = onDismissEqualizer)
        }
    }
}
// ===== BottomSheet-based Dialogs =====

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SongDetailBottomSheet(uiState: PlayerUiState, onDismiss: () -> Unit) {
    val song = uiState.currentSong ?: return
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val playerViewModel: PlayerViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    var info by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val cachedIds = com.bilimusic.ui.components.LocalCachedSongIds.current
    val downloadedIds = com.bilimusic.ui.components.LocalDownloadedSongIds.current

    LaunchedEffect(song.id) {
        try {
            val items = mutableListOf<Pair<String, String>>()
            // 网易云补详情（专辑/曲风/语种/热度）
            if (song.neteaseId > 0) {
                try {
                    val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        com.bilimusic.data.api.netease.NeteaseApiClient.getSongDetail(listOf(song.neteaseId))
                    }
                    val s = com.bilimusic.data.api.netease.NeteaseSongParser.parseSongDetail(r).firstOrNull()
                    if (s != null) {
                        if (s.album != null) items.add("专辑" to s.album.name)
                        if (s.genre.isNotBlank()) items.add("曲风" to s.genre)
                        if (s.language.isNotBlank()) items.add("语种" to s.language)
                        if (s.pop > 0f) items.add("热度" to "${s.pop.toInt()}%")
                    }
                } catch (_: Exception) {}
            }
            // 哔哩哔哩补详情（播放量/点赞量，来自 x/web-interface/view 接口的 stat）
            if (song.bvid != null && song.bvid.isNotBlank()) {
                try {
                    val stat = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        com.bilimusic.data.api.BilibiliApiClient.getVideoStats(song.bvid!!)
                    }
                    if (stat != null && (stat.view > 0 || stat.like > 0)) {
                        items.add("播放量" to formatCount(stat.view))
                        items.add("点赞量" to formatCount(stat.like))
                    }
                } catch (_: Exception) {}
            }
            // 歌曲名称
            items.add("歌曲名称" to song.title)
            // 歌手
            items.add("歌手" to (song.artist.ifBlank { "未知" }))
            // 歌曲来源（非音频来源，标记的原始来源）
            items.add("歌曲来源" to when (song.source) {
                "NETEASE" -> "网易云"; "LOCAL" -> "本地"; else -> "哔哩哔哩"
            })
            // 音频流来源（实际播放的音源）：
            // 若 song.bvid 非空说明最终用了 B 站音源（网易云可能走了 B 站兜底）；
            // LOCAL 用本地文件；否则看原始 source。
            val actualAudioSource = when {
                song.isLocal || song.source == "LOCAL" -> "本地文件"
                song.bvid != null -> "哔哩哔哩"
                song.source == "NETEASE" -> "网易云"
                else -> "哔哩哔哩"
            }
            items.add("音频流来源" to actualAudioSource)
            // 音频流直链
            items.add("音频直链" to (song.url ?: song.localPath ?: "无"))
            // 时长：优先用播放器实际时长（部分入口的 song.duration 为 0，导致显示 00:00）
            val realDuration = uiState.duration.coerceAtLeast(0).let { if (it > 0) it else song.duration.coerceAtLeast(0) }
            items.add("时长" to formatDuration(realDuration))
            // 是否已下载 / 已缓存
            val isDownloaded = downloadedIds.contains(song.id)
            val isCached = cachedIds.contains(song.id)
            items.add("是否已下载" to if (isDownloaded) "是" else "否")
            items.add("是否已缓存" to if (isCached) "是" else "否")
            // 音频大小（下载/缓存时从文件算）
            if (isDownloaded || isCached) {
                var sizeBytes = 0L
                try {
                    val path = song.localPath ?: song.url
                    if (path != null && path.startsWith("content://")) {
                        context.contentResolver.query(android.net.Uri.parse(path), arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
                            if (c.moveToFirst() && !c.isNull(0)) sizeBytes = c.getLong(0)
                        }
                    } else if (path != null) {
                        sizeBytes = java.io.File(path).length()
                    }
                } catch (_: Exception) {}
                if (sizeBytes > 0) items.add("音频大小" to formatBytes(sizeBytes))
            }
            // 所在歌单
            try {
                val playlists = playerViewModel.getPlaylistsForSong(song.id)
                items.add("所在歌单" to (playlists.joinToString("、") { it.name }.ifBlank { "无" }))
            } catch (_: Exception) { items.add("所在歌单" to "—") }
            // 歌词来源
            val lyricSource = when {
                uiState.selectedLyricsLanguage == "netease" -> "网易云"
                uiState.selectedLyricsLanguage.isNotBlank() -> "哔哩哔哩"
                else -> "未知"
            }
            items.add("歌词来源" to lyricSource)
            info = items
        } catch (_: Exception) { info = listOf("歌曲名称" to song.title) }
        loading = false
    }

    fun copyToClipboard(text: String) {
        clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
        android.widget.Toast.makeText(context, "已复制 (๑•̀ㅂ•́)و✧", android.widget.Toast.LENGTH_SHORT).show()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.sheetShape, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        // 内容可能超过屏幕高度，必须可滚动（此前无法划到下方的"所在歌单"等字段）
        Column(
            Modifier
                .fillMaxWidth()
                .padding(24.dp)
                .padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text("歌曲详情", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            if (loading) {
                Box(Modifier.fillMaxWidth().height(100.dp)) { LoadingIndicator(Modifier.align(Alignment.Center)) }
            } else {
                // 封面
                val cv = song.coverUrl
                if (!cv.isNullOrBlank()) {
                    BiliAsyncImage(
                        model = cv,
                        contentDescription = "封面",
                        modifier = Modifier.fillMaxWidth().height(120.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit
                    )
                    Spacer(Modifier.height(8.dp))
                }
                info.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("$label: ", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                            modifier = Modifier.widthIn(min = 90.dp))
                        Text(value, style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f).padding(end = 4.dp))
                        // 可复制字段加复制按钮
                        if (label == "歌曲名称" || label == "歌手" || label == "音频直链") {
                            TextButton(onClick = { copyToClipboard(value) }, contentPadding = PaddingValues(4.dp)) {
                                Text("复制", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LyricEditBottomSheet(lyrics: List<com.bilimusic.data.api.LyricLine>, onSave: (List<com.bilimusic.data.api.LyricLine>) -> Unit, onDismiss: () -> Unit) {
    var txt by remember(lyrics) { mutableStateOf(lyrics.joinToString("\n") { "${it.timeMs}:${it.text}" }) }
    ModalBottomSheet(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.sheetShape, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(24.dp).padding(bottom = 32.dp)) {
            Text("歌词编辑", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("格式: 时间戳:文本 每行一句", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = txt, onValueChange = { txt = it }, modifier = Modifier.fillMaxWidth().heightIn(max = 250.dp), maxLines = 15)
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                val nl = txt.lines().filter { it.isNotBlank() }.mapNotNull { ln -> val ci = ln.indexOf(':'); if (ci > 0) { val t = ln.substring(0, ci).toLongOrNull(); val text = ln.substring(ci + 1); if (t != null) com.bilimusic.data.api.LyricLine(timeMs = t, text = text) else null } else null }
                if (nl.isNotEmpty()) onSave(nl)
            }, modifier = Modifier.fillMaxWidth()) { Text("保存") }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QualityBottomSheet(current: String, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val opts = listOf(
        "standard" to "标准",
        "higher" to "较高",
        "exhigh" to "极高",
        "lossless" to "无损",
        "hires" to "Hi-Res",
        "jyeffect" to "高清环绕声",
        "sky" to "沉浸环绕声",
        "jymaster" to "超清母带"
    )
    ModalBottomSheet(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.sheetShape, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(24.dp).padding(bottom = 32.dp)) {
            Text("音质选项", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            opts.forEach { (v, l) ->
                val selected = current == v
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                        .clickable { onSelect(v); onDismiss() }
                        .padding(vertical = 12.dp, horizontal = 4.dp)
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = { onSelect(v); onDismiss() },
                        colors = RadioButtonDefaults.colors(
                            selectedColor = MaterialTheme.colorScheme.primary,
                            unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        l,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TimerBottomSheet(isActive: Boolean, remaining: Long, onSelect: (Long) -> Unit, onClear: () -> Unit, onDismiss: () -> Unit) {
    val opts = listOf(15L*60*1000 to "15分钟", 30L*60*1000 to "30分钟", 45L*60*1000 to "45分钟", 60L*60*1000 to "60分钟", 90L*60*1000 to "90分钟", 120L*60*1000 to "120分钟")
    val context = androidx.compose.ui.platform.LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.sheetShape, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(24.dp).padding(bottom = 32.dp)) {
            Text("定时关闭", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            if (isActive) { Text("剩余 ${String.format("%02d:%02d", remaining/60000, (remaining%60000)/1000)}", style = MaterialTheme.typography.bodyLarge); Spacer(Modifier.height(8.dp)) }
            if (isActive) { TextButton(onClick = { onClear(); onDismiss() }, modifier = Modifier.fillMaxWidth()) { Text("关闭定时", Modifier.weight(1f)) }; HorizontalDivider() }
            opts.forEach { (m, l) -> TextButton(onClick = { onSelect(m); onDismiss() }, modifier = Modifier.fillMaxWidth()) { Text(l, Modifier.weight(1f)) } }
            HorizontalDivider()
            TextButton(onClick = {
                android.app.TimePickerDialog(context, { _, h, min ->
                    val millis = (h * 60L + min) * 60 * 1000L
                    if (millis > 0) { onSelect(millis); onDismiss() }
                }, 0, 0, true).show()
            }, modifier = Modifier.fillMaxWidth()) { Text("自定义...", Modifier.weight(1f)) }
        }
    }
}
// ===== Equalizer Sheet =====
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EqualizerSheet(musicPlayer: com.bilimusic.player.MusicPlayer, onDismiss: () -> Unit) {
    var bands by remember { mutableStateOf<List<Triple<Int,Int,Int>>>(emptyList()) }
    // 均衡器默认关闭：只有用户明确打开开关才会创建系统 AudioEffect（避免部分机型出现底噪/啸叫）
    var enabled by remember { mutableStateOf(musicPlayer.isEqualizerEnabled()) }
    var selectedPreset by remember { mutableStateOf(com.bilimusic.player.model.EqualizerPresetId.FLAT) }
    // 当前各频段滑块值（-1..1 对应 -15..+15dB）
    var bandLevels by remember { mutableStateOf<Map<Int, Float>>(emptyMap()) }

    LaunchedEffect(Unit) {
        enabled = musicPlayer.isEqualizerEnabled()
        // 仅在均衡器已经由用户开启并挂载时读取真实频段；打开面板本身不创建 AudioEffect
        val real = musicPlayer.getEqualizerBands()
        if (real.isNotEmpty()) {
            bands = real
            bandLevels = real.associate { (idx, _, levelMb) -> idx to (levelMb / 15f).coerceIn(-1f, 1f) }
        } else {
            val fallback = listOf(
                Triple(0, 60, 0), Triple(1, 230, 0), Triple(2, 910, 0),
                Triple(3, 3600, 0), Triple(4, 14000, 0)
            )
            bands = fallback
            val saved = musicPlayer.getStoredEqualizerBandLevels()
            bandLevels = fallback.associate { (idx, _, _) -> idx to ((saved[idx] ?: 0) / 15f).coerceIn(-1f, 1f) }
        }
    }

    // 应用预设：把预设 dB 值写入真实频段
    fun applyPreset(preset: com.bilimusic.player.model.EqualizerPreset) {
        selectedPreset = preset.id
        val newLevels = mutableMapOf<Int, Float>()
        preset.anchorLevelsDb.forEachIndexed { i, db ->
            if (i < bands.size) {
                val bandIndex = bands[i].first
                val levelMb = (db * 100).toInt().coerceIn(-1500, 1500)
                musicPlayer.setEqualizerBandLevel(bandIndex, levelMb)
                newLevels[bandIndex] = (db / 15f).coerceIn(-1f, 1f)
            }
        }
        bandLevels = newLevels
    }

    ModalBottomSheet(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.sheetShape, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(24.dp).padding(bottom = 32.dp)) {
            Text("均衡器", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            // 启用开关
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("启用均衡器", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                NeriSwitch(checked = enabled, onCheckedChange = { checked ->
                    musicPlayer.setEqualizerEnabled(checked)
                    enabled = musicPlayer.isEqualizerEnabled()
                    if (checked) {
                        // 挂载成功后读取真实频段（不同机型段数/中心频率可能不同）
                        val real = musicPlayer.getEqualizerBands()
                        if (real.isNotEmpty()) {
                            bands = real
                            bandLevels = real.associate { (idx, _, levelMb) -> idx to (levelMb / 15f).coerceIn(-1f, 1f) }
                        }
                    }
                })
            }
            Spacer(Modifier.height(8.dp))
            // Presets row
            Text("预设", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            val rows = com.bilimusic.player.model.EqualizerPresets.chunked(5)
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { preset ->
                        NeriChoiceChip(
                            text = preset.label,
                            selected = selectedPreset == preset.id,
                            onClick = { applyPreset(preset) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("频段", style = MaterialTheme.typography.titleSmall)
            bands.forEach { (index, freq, _) ->
                val freqLabel = if (freq < 1000) "${freq}Hz" else "${freq/1000}kHz"
                val sliderValue = bandLevels[index] ?: 0f
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(freqLabel, Modifier.width(52.dp), style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = sliderValue,
                        onValueChange = { v ->
                            bandLevels = bandLevels + (index to v)
                            val levelMb = (v * 15 * 100).toInt().coerceIn(-1500, 1500)
                            musicPlayer.setEqualizerBandLevel(index, levelMb)
                        },
                        valueRange = -1f..1f,
                        modifier = Modifier.weight(1f)
                    )
                    Text("%+ddB".format((sliderValue * 15).toInt()), Modifier.width(40.dp),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
// ===== 应用内音量调节 =====
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VolumeSliderSheet(
    appVolume: Float,
    onSetVolume: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    var vol by remember { mutableFloatStateOf(appVolume) }
    ModalBottomSheet(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.sheetShape, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(24.dp).padding(bottom = 32.dp)) {
            Text("音量调节", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("应用内独立音量，不影响系统音量", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.VolumeDown, null, modifier = Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(
                    value = vol,
                    onValueChange = { vol = it; onSetVolume(it) },
                    valueRange = 0f..1f,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                )
                Icon(Icons.Outlined.VolumeUp, null, modifier = Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "${(vol * 100).toInt()}%",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}
// ===== 倍速/音调合并窗口 =====
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AudioAdjustSheet(
    currentSpeed: Float,
    currentPitch: Float,
    pitchFollowsSpeed: Boolean,
    onSetSpeed: (Float) -> Unit,
    onSetPitch: (Float) -> Unit,
    onSetPitchFollowsSpeed: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var speed by remember { mutableFloatStateOf(currentSpeed) }
    var pitch by remember { mutableFloatStateOf(currentPitch) }
    var follows by remember { mutableStateOf(pitchFollowsSpeed) }

    // 音调跟随倍速时，pitch = speed（MusicPlayer 内同样处理），保持变调效果
    fun speedToPitch(s: Float): Float = s.coerceIn(0.1f, 5.0f)

    ModalBottomSheet(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.sheetShape, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(24.dp).padding(bottom = 32.dp)) {
            Text("倍速 / 音调", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))

            // 倍速
            Text("倍速播放", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(String.format("%.1f", speed) + "x", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Slider(
                value = speed,
                onValueChange = {
                    speed = kotlin.math.round(it * 10f) / 10f
                    onSetSpeed(speed)
                    if (follows) {
                        pitch = kotlin.math.round(speedToPitch(speed) * 10f) / 10f
                        onSetPitch(pitch)
                    }
                },
                valueRange = 0.1f..5.0f, steps = 49, modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("0.1x"); Text("5.0x") }

            Spacer(Modifier.height(16.dp))

            // 音调
            Text("音调调节", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(String.format("%.1f", pitch), style = MaterialTheme.typography.headlineMedium,
                color = if (follows) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
            Slider(
                value = pitch,
                onValueChange = {
                    pitch = kotlin.math.round(it * 10f) / 10f
                    onSetPitch(pitch)
                },
                valueRange = 0.1f..5.0f, steps = 49,
                modifier = Modifier.fillMaxWidth(),
                enabled = !follows
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("0.1"); Text("5.0") }

            Spacer(Modifier.height(12.dp))

            // 音调跟随倍速 开关
            Row(
                Modifier.fillMaxWidth().clickable {
                    follows = !follows
                    onSetPitchFollowsSpeed(follows)
                    if (follows) {
                        pitch = kotlin.math.round(speedToPitch(speed) * 10f) / 10f
                        onSetPitch(pitch)
                    }
                }.padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("音调跟随倍速", style = MaterialTheme.typography.bodyLarge)
                    Text("调整倍速时自动调节音调以保持听感", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                NeriSwitch(checked = follows, onCheckedChange = { checked ->
                    follows = checked
                    onSetPitchFollowsSpeed(checked)
                    if (checked) {
                        pitch = kotlin.math.round(speedToPitch(speed) * 10f) / 10f
                        onSetPitch(pitch)
                    }
                })
            }
        }
    }
}
// ===== 歌词偏移 BottomSheet =====
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LyricOffsetBottomSheet(
    currentOffsetMs: Int,
    onOffsetChange: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var offsetMs by remember { mutableStateOf(currentOffsetMs) }
    ModalBottomSheet(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.sheetShape, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(bottom = 32.dp)) {
            Text("歌词偏移", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
            HorizontalDivider()
            // 当前偏移值
            Text(
                text = if (offsetMs == 0) "无偏移" else "偏移 ${formatOffset(offsetMs)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            )
            // 滑块：-10s ~ +10s
            Slider(
                value = offsetMs.toFloat(),
                onValueChange = { offsetMs = it.toInt(); onOffsetChange(it.toInt()) },
                valueRange = -10000f..10000f,
                steps = 79, // 步进约 250ms
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            // 快捷按钮
            Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(-500, -250, 0, 250, 500).forEach { preset ->
                    OutlinedButton(onClick = { offsetMs = preset; onOffsetChange(preset) }, modifier = Modifier.weight(1f)) {
                        Text(if (preset == 0) "归零" else formatOffset(preset), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Text("正值=歌词提前，负值=歌词延迟", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            TextButton(onClick = onDismiss, modifier = Modifier.padding(horizontal = 16.dp)) {
                Text("完成")
            }
        }
    }
}
// ===== 更换音源 BottomSheet =====
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SourceSwitchSheet(
    songTitle: String,
    songArtist: String,
    onSelect: (url: String?, bvid: String?, neteaseId: Long, source: String, isLocal: Boolean, localPath: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var tab by remember { mutableIntStateOf(0) } // 0=哔哩哔哩, 1=网易云, 2=本地
    var keyword by remember { mutableStateOf("$songTitle $songArtist") }
    var searchTrigger by remember { mutableIntStateOf(0) }
    var biliResults by remember { mutableStateOf<List<com.bilimusic.data.model.BilibiliVideo>?>(null) }
    var neteaseResults by remember { mutableStateOf<List<com.bilimusic.data.api.netease.NeteaseSong>?>(null) }
    var loadingBili by remember { mutableStateOf(false) }
    var loadingNetease by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    fun doSearch() {
        biliResults = null
        neteaseResults = null
        searchTrigger++
    }

    // Local audio picker
    val context = androidx.compose.ui.platform.LocalContext.current
    val localAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val cursor = context.contentResolver.query(uri, null, null, null, null)
                val name = cursor?.use {
                    val nameIdx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && it.moveToFirst()) it.getString(nameIdx) else "本地音频"
                } ?: "本地音频"
                cursor?.close()
                // Copy to app cache so Media3 can play it
                val cacheFile = java.io.File(context.cacheDir, "source_switch_${System.currentTimeMillis()}_$name")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    cacheFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                onSelect(cacheFile.absolutePath, null, 0L, "LOCAL", true, cacheFile.absolutePath)
            } catch (_: Exception) {}
        }
    }

    // 按关键词搜索（tab 或关键词变化时触发）
    LaunchedEffect(tab, searchTrigger) {
        if (tab == 0 && biliResults == null) {
            loadingBili = true
            try {
                val results = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.bilimusic.data.api.BilibiliApiClient.searchVideos(keyword, 1, "totalrank")
                }
                biliResults = results
            } catch (_: Exception) { biliResults = emptyList() }
            loadingBili = false
        }
        if (tab == 1 && neteaseResults == null) {
            loadingNetease = true
            try {
                val resp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.bilimusic.data.api.netease.NeteaseApiClient.searchSongs(keyword)
                }
                val results = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.bilimusic.data.api.netease.NeteaseSongParser.parseSearchResult(resp)
                }
                neteaseResults = results
            } catch (_: Exception) { neteaseResults = emptyList() }
            loadingNetease = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, shape = LocalNeriDesign.current.sheetShape, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        // Expressive：Tab 切换/搜索结果高度变化时用 expressive spring 尺寸过渡
        Column(Modifier.fillMaxWidth().animateContentSize(expressiveFastSpatial()).padding(bottom = 32.dp)) {
            Text("更换音源", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
            // 可编辑的搜索关键词
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                label = { Text("搜索关键词") },
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = { doSearch() }) { Icon(Icons.Filled.Search, "搜索") }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("哔哩哔哩") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("网易云") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("本地") })
            }
            when (tab) {
                0 -> {
                    if (loadingBili) {
                        Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    } else if (biliResults.isNullOrEmpty()) {
                        Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { Text("未找到结果") }
                    } else {
                        LazyColumn(Modifier.heightIn(max = 300.dp)) {
                            val videos: List<com.bilimusic.data.model.BilibiliVideo> = biliResults?.take(20) ?: emptyList()
                            items(videos, key = { it.bvid }) { video ->
                                ListItem(
                                    headlineContent = { Text(video.title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                                    supportingContent = { Text(video.author) },
                                    leadingContent = { Icon(Icons.Filled.PlayArrow, null) },
                                    modifier = Modifier.clickable {
                                        coroutineScope.launch {
                                            try {
                                                val detail = com.bilimusic.data.api.BilibiliApiClient.getVideoDetail(video.bvid)
                                                if (detail != null) {
                                                    val url = com.bilimusic.data.api.BilibiliApiClient.getAudioUrl(video.bvid, detail.cid)
                                                    if (url != null) onSelect(url, video.bvid, 0L, "BILIBILI", false, null)
                                                }
                                            } catch (_: Exception) {}
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
                1 -> {
                    if (loadingNetease) {
                        Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    } else if (neteaseResults.isNullOrEmpty()) {
                        Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { Text("未找到结果") }
                    } else {
                        LazyColumn(Modifier.heightIn(max = 300.dp)) {
                            val songs: List<com.bilimusic.data.api.netease.NeteaseSong> = neteaseResults?.take(20) ?: emptyList()
                            items(songs, key = { it.id }) { song ->
                                ListItem(
                                    headlineContent = { Text(song.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                                    supportingContent = { Text(song.artistName) },
                                    leadingContent = { Icon(Icons.Filled.MusicNote, null) },
                                    modifier = Modifier.clickable {
                                        coroutineScope.launch {
                                            try {
                                                val resp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                    com.bilimusic.data.api.netease.NeteaseApiClient.getSongUrl(song.id)
                                                }
                                                val url = com.bilimusic.data.api.netease.NeteaseSongParser.parseSongUrlRaw(resp)
                                                if (url != null && url != "__VIP_ONLY__") onSelect(url, null, song.id, "NETEASE", false, null)
                                            } catch (_: Exception) {}
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
                2 -> {
                    Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                        Button(onClick = { localAudioLauncher.launch(arrayOf("audio/*")) }) {
                            Icon(Icons.Filled.FolderOpen, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("选择本地音频文件")
                        }
                    }
                }
            }
        }
    }
}
// ===== 更换歌词 BottomSheet（网易云搜索歌词）=====
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LyricSearchBottomSheet(
    songTitle: String,
    songArtist: String,
    onSelect: (neteaseId: Long) -> Unit,
    onDismiss: () -> Unit
) {
    var keyword by remember { mutableStateOf("$songTitle $songArtist") }
    var results by remember { mutableStateOf<List<com.bilimusic.data.api.netease.NeteaseSong>?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun doSearch() {
        scope.launch {
            loading = true
            try {
                val resp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.bilimusic.data.api.netease.NeteaseApiClient.searchSongs(keyword)
                }
                results = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.bilimusic.data.api.netease.NeteaseSongParser.parseSearchResult(resp)
                }
            } catch (_: Exception) { results = emptyList() }
            loading = false
        }
    }

    // 打开时用当前歌名+歌手自动搜索一次
    LaunchedEffect(Unit) { doSearch() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = LocalNeriDesign.current.sheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxHeight(0.75f)
    ) {
        Column(Modifier.fillMaxSize().padding(bottom = 32.dp)) {
            Text("更换歌词", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                label = { Text("搜索网易云歌曲") },
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = { doSearch() }) { Icon(Icons.Filled.Search, "搜索") }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            } else if (results.isNullOrEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("未找到结果", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(results!!, key = { _, s -> s.id }) { index, song ->
                        ListItem(
                            headlineContent = { Text(song.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(song.artistName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingContent = {
                                if (song.coverUrl != null) com.bilimusic.ui.components.BiliAsyncImage(model = song.coverUrl, null, Modifier.size(44.dp).clip(MaterialTheme.shapes.small), ContentScale.Crop)
                                else Icon(Icons.Filled.MusicNote, null)
                            },
                            modifier = Modifier.clickable { onSelect(song.id) }
                        )
                    }
                }
            }
        }
    }
}
