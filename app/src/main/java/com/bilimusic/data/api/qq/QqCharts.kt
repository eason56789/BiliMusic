package com.bilimusic.data.api.qq

import android.util.Log
import com.bilimusic.data.model.ChartCatalogItem
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * QQ 音乐排行榜目录与曲目。
 *
 * 移植自桌面端 `bilimusic-desktop/src/main/api/qqmusic.ts:435-508`：
 * - 目录：`musicToplist.ToplistInfoServer/GetAll`，返回 `req.data.group[]`（巅峰榜/地区榜/
 *   特色榜/全球榜四组），每组 `toplist[]` 平铺为统一榜单目录。
 * - 曲目：`musicToplist.ToplistInfoServer/GetDetail`，`songInfoList` 与搜索结果同构，
 *   复用 [QqApi.songFromItem] 归一化为 [Music]。
 *
 * 榜单 id 约定：`qq:<topId>`（与 `bili:<rid>`、`netease:<id>` 同一命名风格）。
 * 所有调用在 [Dispatchers.IO]，失败返回空集合 / null 并 [Log.w]，不向上抛异常。
 */
@Singleton
class QqChartsApi @Inject constructor() {

    /** 目录条目 + 曲目（供歌单详情分流时复用目录元信息） */
    internal data class ChartResult(
        val catalog: ChartCatalogItem,
        val songs: List<Music>
    )

    /**
     * 全部榜单目录（跨四组平铺）。
     * @return 目录列表；接口失败返回空列表
     */
    suspend fun catalog(): List<ChartCatalogItem> = withContext(Dispatchers.IO) {
        try {
            val req = JSONObject().apply {
                put("module", "musicToplist.ToplistInfoServer")
                put("method", "GetAll")
                put("param", JSONObject())
            }
            // 榜单 comm：ct=24 / cv=0（桌面 qqmusic.ts:444）
            val data = QqApi.musicu(req, QqSign.comm(ct = "24", cv = "0"))
                ?: return@withContext emptyList()
            val groups = data.optJSONArray("group") ?: return@withContext emptyList()
            val out = mutableListOf<ChartCatalogItem>()
            for (g in 0 until groups.length()) {
                val group = groups.optJSONObject(g) ?: continue
                val toplist = group.optJSONArray("toplist") ?: continue
                for (i in 0 until toplist.length()) {
                    val t = toplist.optJSONObject(i) ?: continue
                    val id = t.optString("topId", "")
                    val name = QqSign.decodeEntities(t.optString("title").trim())
                    if (id.isEmpty() || name.isEmpty()) continue
                    out.add(
                        ChartCatalogItem(
                            id = "$PREFIX$id",
                            name = name,
                            source = MusicSource.QQMUSIC,
                            coverUrl = chartCover(
                                t.optString("frontPicUrl").ifBlank {
                                    t.optString("headPicUrl").ifBlank { t.optString("picUrl") }
                                }
                            ),
                            updateHint = t.optString("updateTime").ifBlank { t.optString("period") }
                                .ifBlank { null }
                        )
                    )
                }
            }
            out
        } catch (e: Exception) {
            Log.w(TAG, "catalog failed: ${e.message}")
            emptyList()
        }
    }

    /**
     * 榜单曲目（仅返回归一化后的歌曲列表）。
     *
     * @param chartId `qq:<topId>` 或裸 topId
     * @return 曲目列表；接口失败 / 空榜返回空列表
     */
    suspend fun section(chartId: String): List<Music> =
        sectionResult(chartId)?.songs ?: emptyList()

    /**
     * 榜单曲目 + 目录元信息（歌单详情分流用）。
     * 底层接口：`GetDetail`（桌面 qqmusic.ts:484-508），与 qzone 歌单详情接口不同，按 id 前缀分流。
     */
    internal suspend fun sectionResult(chartId: String): ChartResult? = withContext(Dispatchers.IO) {
        val topId = chartId.removePrefix(PREFIX)
        if (topId.isBlank()) return@withContext null
        try {
            val param = JSONObject().apply {
                put("topId", topId)
                put("offset", 0)
                put("num", 100)
                put("period", "")
            }
            val req = JSONObject().apply {
                put("module", "musicToplist.ToplistInfoServer")
                put("method", "GetDetail")
                put("param", param)
            }
            val root = QqApi.musicu(req, QqSign.comm(ct = "24", cv = "0"))
                ?: return@withContext null
            val list = root.optJSONArray("songInfoList") ?: return@withContext null
            val songs = (0 until list.length()).mapNotNull { i ->
                QqApi.songFromItem(list.getJSONObject(i))
            }
            if (songs.isEmpty()) return@withContext null

            // 榜名 / 封面 / 简介在 root.data（与 songInfoList 同挂在 req.data 下，桌面 qqmusic.ts:496-507）
            val meta = root.optJSONObject("data")
            val name = QqSign.decodeEntities(
                meta?.optString("title") ?: root.optString("title")
            ).ifBlank { "QQ音乐榜单 $topId" }
            val cover = chartCover(
                meta?.optString("frontPicUrl") ?: meta?.optString("headPicUrl") ?:
                    meta?.optString("picUrl") ?: root.optString("frontPicUrl")
            )
            val updateHint: String? = (meta?.optString("updateTips").orEmpty()
                .ifBlank { meta?.optString("updateTime").orEmpty() }
                .ifBlank { root.optString("period") }).ifBlank { null }
            val catalog = ChartCatalogItem(
                id = "$PREFIX$topId",
                name = name,
                source = MusicSource.QQMUSIC,
                coverUrl = cover,
                updateHint = updateHint
            )
            ChartResult(catalog, songs)
        } catch (e: Exception) {
            Log.w(TAG, "sectionResult failed chartId=$chartId: ${e.message}")
            null
        }
    }

    /** 榜单封面：接口常返回 `{size}` 占位或小图，统一提升到 300 档（桌面 qqmusic.ts:476-481） */
    private fun chartCover(raw: String?): String? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        return if (s.contains("{size}")) s.replace("{size}", "300") else s
    }

    companion object {
        private const val TAG = "QqChartsApi"
        const val PREFIX = "qq:"
    }
}
