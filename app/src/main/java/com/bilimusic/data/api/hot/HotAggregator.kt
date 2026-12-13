package com.bilimusic.data.api.hot

import android.util.Log
import com.bilimusic.data.api.SourceRegistry
import com.bilimusic.data.api.netease.NeteaseApiClient
import com.bilimusic.data.model.HotStat
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.SongHotInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.inject.Inject

/**
 * 全网热度聚合。
 *
 * 对应桌面端 `bilimusic-desktop/src/main/api/songHot.ts`（共 192 行）：
 *  - `getSongHot`（songHot.ts:173-192）：按歌名 + 歌手到各可搜索音源各取一条匹配结果，单平台失败不影响其它；
 *  - 酷狗 `kugouHot`（songHot.ts:43-66）：搜索结果 OwnerCount 即收藏量；
 *  - QQ `qqHot`（songHot.ts:69-78）：hotness 热度指数（非收藏数）；
 *  - 网易云 `neteaseHot`（songHot.ts:114-170）：搜索挑最匹配一条，再查详情取 popularity（0~100 归一化热度）。
 *
 * **指标口径（不可横向比较）**：
 *  - 酷狗 = 真实收藏数；
 *  - QQ 音乐 / 网易云 = 平台热度指数（归一化分值，不是收藏数）；
 *  - B 站 / 汽水 / 本地未接入热度指标，直接跳过。
 * 不同平台的 value 口径不同，UI 不得把各平台数值直接相加或排序比较。
 *
 * 本类只通过 [SourceRegistry] 按能力查询音源，**不硬依赖 QQ / 酷狗的具体类**；
 * 即使只有 B 站 + 网易云注册，也能编译与运行：未注册 / 无指标 / 匹配失败的音源一律跳过（[Log.w] 记录），不抛异常。
 */
class HotAggregator @Inject constructor(
    private val registry: SourceRegistry
) {

    companion object {
        private const val TAG = "HotAggregator"
    }

    /**
     * 聚合一首歌曲在各可搜索音源的热度。
     *
     * @param song 待查询歌曲（标题 / 歌手 / 音源字段用于匹配）
     * @return 只包含查到数据的平台的 [SongHotInfo]；全部缺失时 [SongHotInfo.stats] 为空
     */
    suspend fun aggregate(song: Music): SongHotInfo = withContext(Dispatchers.IO) {
        val stats = mutableListOf<HotStat>()
        for (source in registry.searchableSources()) {
            val provider = registry.search(source) ?: continue
            try {
                val keyword = "${song.title} ${firstArtist(song.artist)}".trim()
                if (keyword.isBlank()) continue
                val results = provider.search(keyword, 1, 20)
                val best = pickBest(results, song) ?: continue
                buildStat(source, best)?.let { stats.add(it) }
            } catch (e: Exception) {
                Log.w(TAG, "音源 $source 热度聚合失败，跳过", e)
            }
        }
        SongHotInfo(stats = stats)
    }

    /**
     * 按音源口径构造 [HotStat]；该音源无可用指标时返回 null（跳过）。
     */
    private fun buildStat(source: MusicSource, matched: Music): HotStat? {
        return when (source) {
            MusicSource.KUGOU -> {
                val fav = matched.favCount ?: return null
                HotStat(source = source, value = fav.toLong(), label = "收藏数")
            }
            MusicSource.QQMUSIC -> {
                val hot = matched.favCount ?: return null
                HotStat(source = source, value = hot.toLong(), label = "热度指数")
            }
            MusicSource.NETEASE -> {
                // 详情 popularity 优先；拿不到再退回搜索结果自带的 favCount
                val popularity = if (matched.neteaseId > 0L) neteasePopularity(matched.neteaseId) else null
                val value = popularity ?: matched.favCount?.toLong() ?: return null
                HotStat(source = source, value = value, label = "热度指数")
            }
            // B 站 / 汽水 / 本地未接入热度指标
            else -> null
        }
    }

    /** 网易云详情 popularity（0~100）；失败或非正数返回 null */
    private fun neteasePopularity(neteaseId: Long): Long? {
        return try {
            val resp = NeteaseApiClient.getSongDetail(listOf(neteaseId))
            val root = JSONObject(resp)
            val song = root.optJSONArray("songs")?.optJSONObject(0) ?: return null
            val pop = song.optDouble("popularity", song.optDouble("pop", 0.0))
            if (pop.isFinite() && pop > 0) Math.round(pop) else null
        } catch (e: Exception) {
            Log.w(TAG, "网易云详情热度失败 neteaseId=$neteaseId", e)
            null
        }
    }

    /**
     * 标题 + 歌手最接近的一条（对齐 songHot.ts:46-62 评分）：
     * 标题精确 +3 / 包含 +1；歌手精确 +3 / 包含 +1；总分需 ≥3 才采纳。
     */
    private fun pickBest(results: List<Music>, target: Music): Music? {
        if (results.isEmpty()) return null
        val nt = normTitle(target.title)
        val na = normArtist(target.artist)
        var best: Music? = null
        var bestScore = -1
        for (s in results) {
            var score = 0
            val st = normTitle(s.title)
            if (st == nt) score += 3
            else if (st.isNotEmpty() && nt.isNotEmpty() && (st.contains(nt) || nt.contains(st))) score += 1
            val sa = normArtist(s.artist)
            if (sa == na) score += 3
            else if (sa.isNotEmpty() && na.isNotEmpty() && (sa.contains(na) || na.contains(sa))) score += 1
            if (score > bestScore) {
                bestScore = score
                best = s
            }
        }
        return if (best != null && bestScore >= 3) best else null
    }

    /** 归一化标题：去括号后缀 / 空白，转小写（对齐 songHot.ts:29-35） */
    private fun normTitle(s: String): String =
        s.replace(Regex("\\([^)]*\\)|（[^）]*）|\\[[^\\]]*]"), "")
            .replace(Regex("\\s+"), "")
            .lowercase()
            .trim()

    /** 归一化歌手：取第一个歌手（跨平台多歌手写法差异大），去空白转小写（对齐 songHot.ts:38-40） */
    private fun normArtist(s: String): String =
        s.split(Regex("[/,&、]")).firstOrNull()
            ?.replace(Regex("\\s+"), "")
            ?.lowercase()
            ?.trim()
            .orEmpty()

    private fun firstArtist(s: String): String = normArtist(s)
}
