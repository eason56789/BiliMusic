package com.bilimusic.data.api.kugou

import android.util.Log
import com.bilimusic.data.api.HttpClients
import com.bilimusic.data.api.textAndClose
import com.bilimusic.data.model.ChartCatalogItem
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 酷狗音乐榜单目录与曲目。
 *
 * 移植自桌面端（只读参考，未做修改）`bilimusic-desktop/src/main/api/kugou.ts`：
 * - 目录：`kugou.ts:346-374` `getChartCatalog`，`api/v3/rank/list?version=9108&plat=0&showtype=2`
 *   （56 个榜，含 TOP500 / 电音 / 纯音乐 / 国潮等；该域名走 HTTP，证书主机名在部分网络下不匹配）
 * - 曲目：`kugou.ts:380-399` `getChartSongs`，`api/v3/rank/song?rankid=<id>`，
 *   曲目只有 `filename`（"歌手 - 歌名"）+ hash + album_id，复用 [KugouApi.songFromFileItem] 拆分归一化。
 *
 * 榜单 id 统一约定为 `kugou:<rankId>`，与 B 站 `bili:<rid>`、网易云 `netease:<id>` 同构。
 * 网络失败一律降级为空列表 + [Log.w]，不向上抛异常。
 */
@Singleton
class KugouChartsApi @Inject constructor() {

    companion object {
        private const val TAG = "KugouChartsApi"

        /** 榜单 id 前缀（与目录项、歌单 remoteId 共用） */
        const val ID_PREFIX = "kugou:"

        private const val RANK_LIST = "http://mobilecdnbj.kugou.com/api/v3/rank/list"
        private const val RANK_SONG = "http://mobilecdnbj.kugou.com/api/v3/rank/song"
    }

    /**
     * 榜单目录：id / 名称 / 更新提示。
     *
     * @return 统一目录项列表；接口失败返回空列表
     */
    suspend fun catalog(): List<ChartCatalogItem> = withContext(Dispatchers.IO) {
        try {
            val url = "$RANK_LIST?version=9108&plat=0&showtype=2"
            val resp = HttpClients.get(url, referer = "https://www.kugou.com/", ua = HttpClients.UA_DESKTOP)
            val info = JSONObject(resp.textAndClose())
                .optJSONObject("data")?.optJSONArray("info") ?: JSONArray()

            val out = mutableListOf<ChartCatalogItem>()
            for (i in 0 until info.length()) {
                val r = info.optJSONObject(i) ?: continue
                val id = r.optString("rankid")
                val name = KugouApi.decodeEntities(r.optString("rankname").trim())
                if (id.isBlank() || name.isBlank()) continue

                // rank/list 不返回榜单封面（kugou.ts:361-366）；更新提示取 update_frequency，缺省回退简介前 80 字
                val updateHint = r.optString("update_frequency")
                    .ifBlank { r.optString("intro").take(80) }
                    .ifBlank { null }

                out += ChartCatalogItem(
                    id = "$ID_PREFIX$id",
                    name = name,
                    source = MusicSource.KUGOU,
                    coverUrl = null,
                    updateHint = updateHint
                )
            }
            out
        } catch (e: Exception) {
            Log.w(TAG, "catalog failed", e)
            emptyList()
        }
    }

    /**
     * 榜单曲目详情（按 rankid 拉取并归一化为 [Music]，id 统一 `kg_<hash>`）。
     *
     * @param chartId 统一榜单 id（`kugou:<rankId>`）；兼容直接传入纯数字 rankId
     * @return 归一化曲目列表；接口失败或无曲目返回空列表
     */
    suspend fun section(chartId: String): List<Music> = withContext(Dispatchers.IO) {
        val rawId = chartId.removePrefix(ID_PREFIX)
        if (rawId.isBlank()) return@withContext emptyList()
        try {
            val url = "$RANK_SONG?version=9108&plat=0&pagesize=100&page=1&rankid=${KugouApi.urlEncode(rawId)}"
            val resp = HttpClients.get(url, referer = "https://www.kugou.com/", ua = HttpClients.UA_DESKTOP)
            val info = JSONObject(resp.textAndClose())
                .optJSONObject("data")?.optJSONArray("info") ?: JSONArray()

            val songs = mutableListOf<Music>()
            for (i in 0 until info.length()) {
                KugouApi.songFromFileItem(info.optJSONObject(i) ?: continue)?.let(songs::add)
            }
            songs
        } catch (e: Exception) {
            Log.w(TAG, "section failed: $chartId", e)
            emptyList()
        }
    }
}
