package com.bilimusic.data.api.charts

import android.util.Log
import com.bilimusic.data.api.HttpClients
import com.bilimusic.data.api.netease.NeteaseChartsApi
import com.bilimusic.data.model.ChartCatalogItem
import com.bilimusic.data.model.ChartSection
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.inject.Inject

/**
 * 统一榜单仓库：合并 B 站音乐分区榜 + 网易云榜单，对外输出统一的
 * [ChartCatalogItem] 与 [ChartSection]，UI 层按 [ChartCatalogItem.id] 渲染，不关心音源。
 *
 * 对应桌面端：
 *  - B 站目录/曲目：`bilimusic-desktop/src/main/api/bilibili.ts` 的 `getChartCatalog`（:982-990）
 *    与 `getChartSongs`（:996-1023）；B 站无“榜名目录”接口，用音乐分区固定 rid 列表自建目录。
 *  - 网易云目录/曲目：`bilimusic-desktop/src/main/api/netease.ts` 的 `getChartCatalog`（:830-861）
 *    与 `getChartSongs`（:867-888）。
 *
 * 榜单 id 约定：B 站 `bili:<rid>`，网易云 `netease:<id>`。
 * 各音源失败降级为空集合 / null + [Log.w]，不向上抛异常。
 */
class ChartRepository @Inject constructor(
    /** 音源开关快照：关掉 QQ / 酷狗后，榜单目录里也不再出现对应源 */
    private val availability: com.bilimusic.data.api.SourceAvailability
) {

    private val biliChartApi = BilibiliChartApi()
    private val neteaseChartsApi = NeteaseChartsApi()
    private val qqChartsApi = com.bilimusic.data.api.qq.QqChartsApi()
    private val kugouChartsApi = com.bilimusic.data.api.kugou.KugouChartsApi()

    /** 全部榜单目录（B 站 + 网易云 + QQ + 酷狗），按音源顺序合并 */
    suspend fun getCatalog(): List<ChartCatalogItem> = withContext(Dispatchers.IO) {
        val bili = runCatching { biliChartApi.getChartCatalog() }
            .getOrElse { e -> Log.w(TAG, "B 站榜单目录失败", e); emptyList() }
        val netease = runCatching { neteaseChartsApi.getChartCatalog() }
            .getOrElse { e -> Log.w(TAG, "网易云榜单目录失败", e); emptyList() }
        val qq = runCatching { qqChartsApi.catalog() }
            .getOrElse { e -> Log.w(TAG, "QQ 榜单目录失败", e); emptyList() }
        val kugou = runCatching { kugouChartsApi.catalog() }
            .getOrElse { e -> Log.w(TAG, "酷狗榜单目录失败", e); emptyList() }
        (bili + netease + qq + kugou).filter { availability.isEnabled(it.source) }
    }

    /**
     * 按统一榜单 id 分发到对应音源拉取曲目详情。
     *
     * @param chartId `bili:<rid>` 或 `netease:<id>`
     * @return 榜单分区；id 无法识别或接口失败返回 null
     */
    suspend fun getChart(chartId: String): ChartSection? = withContext(Dispatchers.IO) {
        val sourceOfId = when {
            chartId.startsWith(BILI_PREFIX) -> MusicSource.BILIBILI
            chartId.startsWith(NETEASE_PREFIX) -> MusicSource.NETEASE
            chartId.startsWith(QQ_PREFIX) -> MusicSource.QQMUSIC
            chartId.startsWith(KUGOU_PREFIX) -> MusicSource.KUGOU
            else -> null
        }
        if (sourceOfId != null && !availability.isEnabled(sourceOfId)) {
            Log.w(TAG, "榜单所属音源已关闭: $chartId")
            return@withContext null
        }
        when {
            chartId.startsWith(BILI_PREFIX) -> {
                val rid = chartId.removePrefix(BILI_PREFIX)
                runCatching { biliChartApi.getChartSongs(rid) }
                    .getOrElse { e -> Log.w(TAG, "B 站榜单曲目失败 chartId=$chartId", e); null }
            }
            chartId.startsWith(NETEASE_PREFIX) -> {
                val id = chartId.removePrefix(NETEASE_PREFIX)
                runCatching { neteaseChartsApi.getChartSongs(id) }
                    .getOrElse { e -> Log.w(TAG, "网易云榜单曲目失败 chartId=$chartId", e); null }
            }
            chartId.startsWith(QQ_PREFIX) -> {
                runCatching { qqChartsApi.sectionResult(chartId) }
                    .getOrElse { e -> Log.w(TAG, "QQ 榜单曲目失败 chartId=$chartId", e); null }
                    ?.let { ChartSection(it.catalog, it.songs) }
            }
            chartId.startsWith(KUGOU_PREFIX) -> {
                runCatching {
                    val songs = kugouChartsApi.section(chartId)
                    if (songs.isEmpty()) {
                        null
                    } else {
                        // 酷狗只给曲目，目录元信息从合并目录里回查
                        val meta = getCatalog().firstOrNull { it.id == chartId }
                            ?: ChartCatalogItem(
                                id = chartId,
                                name = "酷狗榜单",
                                source = MusicSource.KUGOU
                            )
                        ChartSection(meta, songs)
                    }
                }.getOrElse { e -> Log.w(TAG, "酷狗榜单曲目失败 chartId=$chartId", e); null }
            }
            else -> {
                Log.w(TAG, "无法识别的榜单 id: $chartId")
                null
            }
        }
    }

    companion object {
        private const val TAG = "ChartRepository"
        private const val BILI_PREFIX = "bili:"
        private const val NETEASE_PREFIX = "netease:"
        private const val QQ_PREFIX = "qq:"
        private const val KUGOU_PREFIX = "kugou:"
    }
}

/**
 * B 站音乐分区榜单（内置在本文件，避免改动只读的 `BilibiliApi.kt`）。
 *
 * 对应桌面 `bilibili.ts:963-1023`：
 *  - rid 为音乐分区 id（与网页 /v/music 子分区一致）；
 *  - 曲目走 legacy 接口 `x/web-interface/ranking/region?rid=<rid>&day=3`，无需 WBI 签名，返回三日排行。
 */
private class BilibiliChartApi {

    companion object {
        private const val TAG = "BilibiliChartApi"

        /** 固定分区 rid 表（对齐桌面 bilibili.ts:969-980） */
        private val BILI_RIDS = listOf(
            3 to "音乐",
            28 to "原创音乐",
            31 to "翻唱",
            30 to "VOCALOID·UTAU",
            194 to "电音",
            59 to "演奏",
            130 to "音乐综合",
            29 to "三次元音乐",
            26 to "鬼畜调教",
            95 to "数码"
        )
    }

    /** 固定分区目录：更新提示统一为「三日排行」 */
    fun getChartCatalog(): List<ChartCatalogItem> {
        return BILI_RIDS.map { (rid, name) ->
            ChartCatalogItem(
                id = "bili:$rid",
                name = name,
                source = MusicSource.BILIBILI,
                coverUrl = null,
                updateHint = "三日排行"
            )
        }
    }

    /**
     * 分区排行：返回该分区三日内榜单，顺序即榜单顺序（1 为第一）。
     *
     * @param rid 分区 id（已去掉 `bili:` 前缀）
     * @return 榜单分区；接口失败或无曲目返回 null
     */
    suspend fun getChartSongs(rid: String): ChartSection? = withContext(Dispatchers.IO) {
        if (rid.isBlank()) return@withContext null
        try {
            val url = "https://api.bilibili.com/x/web-interface/ranking/region?rid=$rid&day=3"
            val resp = HttpClients.get(
                url = url,
                referer = "https://www.bilibili.com/",
                ua = HttpClients.UA_DESKTOP
            )
            val body = resp.use { it.body?.string().orEmpty() }
            val json = JSONObject(body)
            if (json.optInt("code", -1) != 0) {
                Log.w(TAG, "B 站排行接口 code=${json.optInt("code")} msg=${json.optString("message")}")
                return@withContext null
            }

            val data = json.optJSONArray("data") ?: return@withContext null
            val songs = mutableListOf<Music>()
            for (i in 0 until data.length()) {
                val it = data.optJSONObject(i) ?: continue
                val bvid = it.optString("bvid")
                if (bvid.isBlank()) continue
                val title = it.optString("title").replace(Regex("<[^>]*>"), "")
                val author = it.optString("author").ifBlank { "未知" }
                var cover = it.optString("pic")
                if (cover.startsWith("//")) cover = "https:$cover"
                val durationSec = parseDuration(it.optString("duration", "0:00"))
                songs.add(
                    Music(
                        id = bvid,
                        title = title,
                        artist = author,
                        coverUrl = cover.ifBlank { null },
                        duration = durationSec,
                        source = MusicSource.BILIBILI.name,
                        bvid = bvid,
                        page = 1
                    )
                )
            }
            if (songs.isEmpty()) return@withContext null

            val name = BILI_RIDS.firstOrNull { it.first.toString() == rid }?.second ?: ""
            val catalog = ChartCatalogItem(
                id = "bili:$rid",
                name = name,
                source = MusicSource.BILIBILI,
                coverUrl = null,
                updateHint = "三日排行"
            )
            ChartSection(catalog = catalog, songs = songs)
        } catch (e: Exception) {
            Log.w(TAG, "B 站分区排行失败 rid=$rid", e)
            null
        }
    }

    /** "0:15" / "1:02:03" → 秒（对齐桌面 bilibili.ts:169-176 parseDuration） */
    private fun parseDuration(d: String): Long {
        if (d.isBlank()) return 0L
        val parts = d.split(":")
        return when (parts.size) {
            3 -> (parts[0].toLongOrNull() ?: 0) * 3600 +
                (parts[1].toLongOrNull() ?: 0) * 60 +
                (parts[2].toLongOrNull() ?: 0)
            2 -> (parts[0].toLongOrNull() ?: 0) * 60 + (parts[1].toLongOrNull() ?: 0)
            else -> d.toLongOrNull() ?: 0
        }
    }
}
