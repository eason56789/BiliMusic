package com.bilimusic.ui.screens.player

import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bilimusic.data.model.HotStat
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.RemotePlaylistSummary
import com.bilimusic.data.model.SongWiki
import com.bilimusic.data.model.WikiArtist
import com.bilimusic.data.model.WikiCreator
import com.bilimusic.ui.components.BiliAsyncImage

/**
 * 歌曲百科底部弹窗：专辑封面、曲风、BPM、语种、创作团队（作词/作曲/编曲分列）、
 * 相似歌曲（点击播放）、相关歌单（点击打开）、全网热度（按音源分条，标注口径）。
 *
 * 数据由 [SongWikiViewModel] 提供；空百科展示友好空态，加载中显示进度圈。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongWikiSheet(
    song: Music,
    viewModel: SongWikiViewModel = hiltViewModel(),
    onPlaySong: (Music) -> Unit,
    onOpenPlaylist: (RemotePlaylistSummary) -> Unit,
    onDismiss: () -> Unit
) {
    val wiki by viewModel.wiki.collectAsState()
    val hot by viewModel.hot.collectAsState()
    val loading by viewModel.loading.collectAsState()

    LaunchedEffect(song.id) { viewModel.attach(song) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                top = 4.dp,
                bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ===== 头部：封面 + 标题 + 歌手 + 关闭 =====
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val cover = song.coverUrl
                    if (!cover.isNullOrBlank()) {
                        BiliAsyncImage(
                            model = cover,
                            contentDescription = "专辑封面",
                            modifier = Modifier
                                .size(56.dp)
                                .clip(MaterialTheme.shapes.medium),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (song.artist.isNotBlank()) {
                            Text(
                                text = song.artist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭", tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            // ===== 加载中 =====
            if (loading && wiki == null) {
                item {
                    Box(
                        Modifier.fillMaxWidth().height(200.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.material3.CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                return@LazyColumn
            }

            val wikiData = wiki
            if (wikiData == null || wikiData.isEmpty) {
                // ===== 友好空态 =====
                item {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(88.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Outlined.Info,
                                    contentDescription = null,
                                    modifier = Modifier.size(34.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = "暂无该歌曲的百科信息",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                // ===== 基础信息：曲风 / BPM / 语种 / 专辑 / 简介 =====
                item { BasicInfoCard(wiki = wikiData) }

                // ===== 艺人资料（v8 新增板块） =====
                wikiData.artist?.let { artist ->
                    item { ArtistCard(artist = artist) }
                }

                // ===== 创作团队 =====
                if (wikiData.creators.isNotEmpty()) {
                    item { CreatorsCard(creators = wikiData.creators) }
                }

                // ===== 相似歌曲 =====
                if (wikiData.similarSongs.isNotEmpty()) {
                    item { SectionTitle("相似歌曲") }
                    items(wikiData.similarSongs, key = { it.id }) { similar ->
                        SimilarSongRow(song = similar, onClick = { onPlaySong(similar) })
                    }
                }

                // ===== 相关歌单 =====
                if (wikiData.relatedPlaylists.isNotEmpty()) {
                    item { SectionTitle("相关歌单") }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(wikiData.relatedPlaylists, key = { it.remoteId }) { playlist ->
                                RelatedPlaylistCard(
                                    playlist = playlist,
                                    onClick = { onOpenPlaylist(playlist) }
                                )
                            }
                        }
                    }
                }
            }

            // ===== 全网热度（按音源分条，标注口径；空列表不展示） =====
            val stats = hot?.stats.orEmpty()
            if (stats.isNotEmpty()) {
                item { SectionTitle("全网热度") }
                item {
                    Column(Modifier.fillMaxWidth()) {
                        stats.forEach { stat -> HotStatRow(stat = stat) }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "注：各平台统计口径不同，热度指数≠收藏数，不可跨平台相加或排序比较。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun BasicInfoCard(wiki: SongWiki) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (wiki.genres.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "曲风",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.widthIn(min = 56.dp)
                )
                wiki.genres.forEach { genre ->
                    Box(
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(genre, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        if (wiki.bpm != null) {
            InfoRow(label = "BPM", value = "${wiki.bpm}")
        }

        if (wiki.languages.isNotEmpty()) {
            InfoRow(label = "语种", value = wiki.languages.joinToString("、"))
        }

        if (!wiki.album.isNullOrBlank()) {
            InfoRow(label = "专辑", value = wiki.album)
        }

        if (!wiki.summary.isNullOrBlank()) {
            Text(
                text = wiki.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 56.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * 艺人资料卡：头像 / 别名 / 曲数·专辑数·粉丝数 / 简介（折叠 4 行）。
 * 数据来自 NeteaseWikiApi.getArtistDetail，取不到时整块不渲染。
 */
@Composable
private fun ArtistCard(artist: WikiArtist) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionTitle("艺人")
        Row(verticalAlignment = Alignment.CenterVertically) {
            BiliAsyncImage(
                model = artist.avatarUrl,
                contentDescription = artist.name,
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    artist.name.ifBlank { "未知艺人" },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val alias = artist.alias.joinToString(" / ")
                if (alias.isNotBlank()) {
                    Text(
                        alias,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val counters = buildList {
                    artist.musicSize?.let { add("$it 首") }
                    artist.albumSize?.let { add("$it 张专辑") }
                    artist.fansCount?.let { add("${formatCount(it)} 粉丝") }
                }
                if (counters.isNotEmpty()) {
                    Text(
                        counters.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        artist.briefDesc?.takeIf { it.isNotBlank() }?.let { desc ->
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CreatorsCard(creators: List<WikiCreator>) {
    // 按角色分组：作词 / 作曲 / 编曲 / 制作人等分列
    val grouped = creators.groupBy { it.role }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionTitle("创作团队")
        grouped.forEach { (role, members) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    role,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.widthIn(min = 56.dp)
                )
                Text(
                    members.joinToString("、") { it.name },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SimilarSongRow(song: Music, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val cover = song.coverUrl
        if (!cover.isNullOrBlank()) {
            BiliAsyncImage(
                model = cover,
                contentDescription = "封面",
                modifier = Modifier
                    .size(44.dp)
                    .clip(MaterialTheme.shapes.medium),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                song.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (song.artist.isNotBlank()) {
                Text(
                    song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            Icons.Filled.PlayArrow,
            contentDescription = "播放",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun RelatedPlaylistCard(playlist: RemotePlaylistSummary, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(120.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(4.dp)
    ) {
        val cover = playlist.coverUrl
        if (!cover.isNullOrBlank()) {
            BiliAsyncImage(
                model = cover,
                contentDescription = "歌单封面",
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(MaterialTheme.shapes.medium),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            playlist.name,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val countText = if (playlist.songCount > 0) "${playlist.songCount} 首" else playlist.creator.orEmpty()
        if (countText.isNotBlank()) {
            Text(
                countText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HotStatRow(stat: HotStat) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stat.source.label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.widthIn(min = 72.dp)
        )
        Text(
            formatCount(stat.value),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "（${stat.label}）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
