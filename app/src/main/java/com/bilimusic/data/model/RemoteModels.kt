package com.bilimusic.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 远端歌单摘要（QQ / 酷狗 / 网易云通用）。
 *
 * 桌面端对应 `src/shared/types.ts` 里的远端歌单结构；手机端此前只有网易云一种，
 * 这里抽成与音源无关的统一模型，避免 QQ / 酷狗 / 链接导入各写一套。
 */
data class RemotePlaylistSummary(
    val source: MusicSource,
    /** 远端歌单 id（字符串以兼容 QQ 的字符串 id 与酷狗的 hash） */
    val remoteId: String,
    val name: String,
    val coverUrl: String? = null,
    val songCount: Int = 0,
    val creator: String? = null,
    val description: String? = null,
    /** 是否可增量同步（含远端快照能力） */
    val syncable: Boolean = true
)

/** 远端歌单详情：摘要 + 已归一化的曲目 */
data class RemotePlaylistDetail(
    val summary: RemotePlaylistSummary,
    val songs: List<Music>
)

/** 歌手/用户歌单列表的容器（部分平台需要 uid 才能拉歌单） */
data class RemotePlaylistPage(
    val lists: List<RemotePlaylistSummary>,
    val hasMore: Boolean = false
)

/**
 * 排行榜目录项。桌面端 `bilibili.getChartCatalog` + 各平台榜单目录合并后的统一形态。
 */
data class ChartCatalogItem(
    val id: String,
    val name: String,
    val source: MusicSource,
    val coverUrl: String? = null,
    val updateHint: String? = null
)

/** 榜单详情：目录项 + 曲目 */
data class ChartSection(
    val catalog: ChartCatalogItem,
    val songs: List<Music>
)

/**
 * 进度条高潮点（桌面端 `lib/chorus.ts` 的产出形态）。
 *
 * 酷狗接口直接给出副歌起止；其余平台由歌词/时长启发式推断，统一换算成毫秒区间，
 * 供进度条绘制高亮段。
 */
data class SongChorus(
    val startMs: Long,
    val endMs: Long,
    /** 多段副歌（部分编曲有 2~3 段），按时间升序 */
    val segments: List<LongRange> = emptyList(),
    /** 是否为接口直接给出（false = 启发式推断） */
    val fromApi: Boolean = false
) {
    val allSegments: List<LongRange>
        get() = if (segments.isNotEmpty()) segments else listOf(startMs..endMs)

    fun normalized(durationMs: Long): SongChorus {
        if (durationMs <= 0L) return this
        val fixed = allSegments.map { r ->
            val s = r.first.coerceIn(0L, durationMs)
            val e = r.last.coerceIn(s + 1, durationMs)
            s..e
        }
        return copy(startMs = fixed.first().first, endMs = fixed.first().last, segments = fixed)
    }
}

/** 链接导入解析结果（纯解析，不含网络） */
data class ParsedShareLink(
    val source: MusicSource,
    /** 歌单 id / 短链 token */
    val id: String,
    /** 原始链接 */
    val rawUrl: String,
    /** 是否为短链，需要先跟随重定向 */
    val needsResolve: Boolean = false
)

/** 链接导入落库结果 */
data class LinkImportResult(
    val source: MusicSource,
    val playlistId: String,
    val title: String,
    val songCount: Int,
    val skipped: Int = 0
)

/** 全网热度（桌面 songHot：三平台歌名+歌手匹配后取收藏数/热度指数） */
data class HotStat(
    val source: MusicSource,
    val value: Long,
    /** 指标口径文案，如「收藏数」「热度」 */
    val label: String
)

data class SongHotInfo(
    val stats: List<HotStat>
) {
    val total: Long get() = stats.sumOf { it.value }
}

/** 网易云百科的创作团队成员 */
data class WikiCreator(
    val name: String,
    val role: String,
    val avatarUrl: String? = null
)

/**
 * 歌曲百科（桌面 SongWikiDialog 的数据面）：曲风/BPM/语种/创作团队/相似曲/相关歌单。
 */
data class SongWiki(
    val songId: String,
    val title: String,
    val artists: List<String> = emptyList(),
    val album: String? = null,
    val genres: List<String> = emptyList(),
    val bpm: Int? = null,
    val languages: List<String> = emptyList(),
    val summary: String? = null,
    val creators: List<WikiCreator> = emptyList(),
    val similarSongs: List<Music> = emptyList(),
    val relatedPlaylists: List<RemotePlaylistSummary> = emptyList(),
    /** 艺人资料板块（网易云 /v1/artist/{id} + 粉丝数） */
    val artist: WikiArtist? = null
) {
    val isEmpty: Boolean
        get() = genres.isEmpty() && bpm == null && creators.isEmpty() &&
            similarSongs.isEmpty() && relatedPlaylists.isEmpty() && summary.isNullOrBlank() &&
            artist == null
}

/**
 * 歌曲所属艺人资料（桌面 `getArtistDetail`）：头像/简介/曲数/专辑数/粉丝数。
 * 作为 [SongWiki.artist] 的加分支，取不到时整块为 null（不影响其他板块）。
 */
data class WikiArtist(
    val id: Long,
    val name: String,
    val avatarUrl: String? = null,
    val briefDesc: String? = null,
    val musicSize: Int? = null,
    val albumSize: Int? = null,
    val fansCount: Long? = null,
    val alias: List<String> = emptyList()
)

/**
 * 每首歌的歌词偏移（桌面 lyricOffsets: songId → ms）。
 * 与全局 `lyric_offset_ms` 并存：单曲偏移优先。
 */
@Entity(tableName = "lyric_offset")
data class LyricOffset(
    @PrimaryKey
    val songId: String,
    val offsetMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)

/** 歌单同步计划（桌面 syncDelta.computeSyncPlan 的 Kotlin 形态） */
data class SyncPlan(
    val toAdd: List<String>,
    val toRemove: List<String>,
    /** 需要更新的本地顺序（远端定序，手动加入的曲目保持末尾） */
    val orderedIds: List<String>
) {
    val isNoop: Boolean get() = toAdd.isEmpty() && toRemove.isEmpty()
}
