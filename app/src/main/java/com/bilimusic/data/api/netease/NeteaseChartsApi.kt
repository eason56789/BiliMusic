package com.bilimusic.data.api.netease

import android.util.Log
import com.bilimusic.data.model.ChartCatalogItem
import com.bilimusic.data.model.ChartSection
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 网易云榜单目录与详情（网易云侧能力）。
 *
 * 对应桌面端 `bilimusic-desktop/src/main/api/netease.ts`：
 *  - [getChartCatalog] ← `getChartCatalog`（netease.ts:830-861）：`/api/toplist` 明文公开接口，返回全部榜单
 *  - [getChartSongs] ← `getChartSongs`（netease.ts:867-888）：`/api/playlist/detail?id=<toplistId>`，
 *    曲目明细被裁掉时按 trackIds 批量补详情（netease.ts:874-877）
 *
 * 榜单 id 统一约定为 `netease:<id>`，便于 UI 与 B 站榜单（`bili:<rid>`）统一渲染。
 * 网络失败一律降级为空集合 / null + [Log.w]，不向上抛异常。
 */
class NeteaseChartsApi {

    companion object {
        private const val TAG = "NeteaseChartsApi"
        private const val ID_PREFIX = "netease:"
    }

    /**
     * 榜单目录：飙升/新歌/原创/热歌 + 电音/说唱/国风/ACG/日语/韩语等分类榜。
     *
     * @return 统一目录项列表；接口失败返回空集合
     */
    suspend fun getChartCatalog(): List<ChartCatalogItem> = withContext(Dispatchers.IO) {
        try {
            val json = requestGet("https://music.163.com/api/toplist")
            val list = json.optJSONArray("list") ?: return@withContext emptyList()
            val out = mutableListOf<ChartCatalogItem>()
            for (i in 0 until list.length()) {
                val c = list.optJSONObject(i) ?: continue
                val id = c.optLong("id", 0L)
                val name = c.optString("name").trim()
                if (id <= 0 || name.isEmpty()) continue
                out.add(
                    ChartCatalogItem(
                        id = "$ID_PREFIX$id",
                        name = name,
                        source = MusicSource.NETEASE,
                        coverUrl = c.optString("coverImgUrl").ifBlank { null },
                        updateHint = c.optString("updateFrequency").ifBlank { null }
                    )
                )
            }
            out
        } catch (e: Exception) {
            Log.w(TAG, "网易云榜单目录请求失败", e)
            emptyList()
        }
    }

    /**
     * 榜单曲目详情。
     *
     * @param chartId 统一榜单 id（`netease:<id>`）；兼容直接传入纯数字 id
     * @return 目录项 + 归一化曲目；接口失败或无曲目返回 null
     */
    suspend fun getChartSongs(chartId: String): ChartSection? = withContext(Dispatchers.IO) {
        val rawId = chartId.removePrefix(ID_PREFIX)
        if (rawId.isBlank()) return@withContext null
        try {
            val json = requestGet("https://music.163.com/api/playlist/detail?id=$rawId")
            val result = json.optJSONObject("result") ?: return@withContext null

            var tracks = result.optJSONArray("tracks")
            var songs: List<Music> = if (tracks != null) parseTracks(tracks) else emptyList()

            // 该接口偶发只回 trackIds（曲目明细被裁掉），按 id 批量补详情
            if (songs.isEmpty()) {
                val trackIds = result.optJSONArray("trackIds")
                if (trackIds != null && trackIds.length() > 0) {
                    val ids = mutableListOf<Long>()
                    for (i in 0 until trackIds.length()) {
                        val tid = trackIds.optJSONObject(i)?.optLong("id", 0L) ?: 0L
                        if (tid > 0) ids.add(tid)
                    }
                    if (ids.isNotEmpty()) {
                        val detailResp = NeteaseApiClient.getSongDetail(ids.take(100))
                        songs = NeteaseSongParser.parseSongDetail(detailResp).map { s ->
                            Music(
                                id = "netease_${s.id}",
                                title = s.name,
                                artist = s.artistName,
                                coverUrl = s.coverUrl,
                                duration = if (s.duration > 0L) s.duration / 1000L else 0L,
                                source = MusicSource.NETEASE.name,
                                neteaseId = s.id,
                                album = s.album?.name
                            )
                        }
                    }
                }
            }

            if (songs.isEmpty()) return@withContext null

            val catalog = ChartCatalogItem(
                id = "$ID_PREFIX$rawId",
                name = result.optString("name").ifBlank { "网易云榜单" },
                source = MusicSource.NETEASE,
                coverUrl = result.optString("coverImgUrl").ifBlank { null },
                updateHint = result.optString("updateFrequency").ifBlank { null }
            )
            ChartSection(catalog = catalog, songs = songs)
        } catch (e: Exception) {
            Log.w(TAG, "网易云榜单曲目失败 chartId=$chartId", e)
            null
        }
    }

    /** 老接口字段兼容：ar/artists、al/album、dt/duration 均可读 */
    private fun parseTracks(tracks: JSONArray): List<Music> {
        val out = mutableListOf<Music>()
        for (i in 0 until tracks.length()) {
            val t = tracks.optJSONObject(i) ?: continue
            val id = t.optLong("id", 0L)
            if (id <= 0) continue
            val name = t.optString("name").ifBlank { "未知" }
            val artistArr = t.optJSONArray("ar") ?: t.optJSONArray("artists")
            val artist = artistArr?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name") }
                    .joinToString(" / ")
            }?.ifBlank { "未知" } ?: "未知"
            val albumObj = t.optJSONObject("al") ?: t.optJSONObject("album")
            val albumName = albumObj?.optString("name")
            val cover = albumObj?.optString("picUrl")?.ifBlank { null }
                ?: albumObj?.optString("pic")?.ifBlank { null }
            val durationMs = t.optLong("dt", 0L).takeIf { it > 0 }
                ?: t.optLong("duration", 0L)
            val fee = t.optInt("fee", 0)
            val privilege = t.optJSONObject("privilege")
            val blocked = privilege != null && privilege.optInt("st", 0) < 0
            out.add(
                Music(
                    id = "netease_$id",
                    title = name,
                    artist = artist,
                    coverUrl = cover,
                    duration = if (durationMs > 0L) durationMs / 1000L else 0L,
                    source = MusicSource.NETEASE.name,
                    neteaseId = id,
                    album = albumName,
                    vipOnly = fee == 1 || fee == 4 || blocked
                )
            )
        }
        return out
    }

    private fun requestGet(url: String): JSONObject {
        val raw = NeteaseApiClient.request(url, emptyMap(), CryptoMode.API, "GET")
        if (raw.isBlank()) throw IllegalStateException("榜单响应为空")
        return JSONObject(raw)
    }
}
