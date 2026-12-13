package com.bilimusic.data.api.netease

import android.util.Log
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.RemotePlaylistSummary
import com.bilimusic.data.model.SongWiki
import com.bilimusic.data.model.WikiArtist
import com.bilimusic.data.model.WikiCreator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 歌曲百科（网易云侧能力）。
 *
 * 对应桌面端 `bilimusic-desktop/src/main/api/neteaseWiki.ts`（共 303 行）：
 *  - `getSongWiki`（neteaseWiki.ts:149-303）：四组匿名接口聚合
 *  - `/api/song/play/about/block/page`（neteaseWiki.ts:163）：曲风/语种/BPM/奖项 + 相似歌曲 + 相关歌单
 *  - `/api/song/detail`（neteaseWiki.ts:236）：专辑名/封面/发行公司
 *  - `/api/song/creators`（neteaseWiki.ts:250）：创作团队（作词/作曲/编曲/制作人）
 *  - 艺人资料接口（neteaseWiki.ts:284-300）：共享模型 [SongWiki] 不含艺人头像/简介字段，本端未实现，见完成通知清单。
 *
 * 四个接口均匿名可用；任一接口失败只降级对应板块，不抛异常。
 * 整体拿不到数据时返回 [SongWiki.isEmpty] 为 true 的空壳（字段取默认值）。
 */
class NeteaseWikiApi {

    companion object {
        private const val TAG = "NeteaseWikiApi"

        /** 主板块：曲风/语种/BPM/奖项/影视出演 */
        private const val BLOCK_BASIC = "SONG_PLAY_ABOUT_SONG_BASIC"

        /** 相似歌曲板块 */
        private const val BLOCK_SIMILAR = "SONG_PLAY_ABOUT_SIMILAR_SONG"

        /** 相关歌单板块 */
        private const val BLOCK_PLAYLIST = "SONG_PLAY_ABOUT_RELATED_PLAYLIST"
    }

    /**
     * 组装歌曲百科。
     *
     * @param songId 网易云歌曲 id
     * @return 归一化后的 [SongWiki]；无数据时返回空壳，绝不向上抛异常
     */
    suspend fun getSongWiki(songId: Long): SongWiki = withContext(Dispatchers.IO) {
        var title: String = ""
        var artists: List<String> = emptyList()
        var album: String? = null
        var genres: List<String> = emptyList()
        var bpm: Int? = null
        var languages: List<String> = emptyList()
        var summary: String? = null
        var creators: List<WikiCreator> = emptyList()
        var similarSongs: List<Music> = emptyList()
        var relatedPlaylists: List<RemotePlaylistSummary> = emptyList()

        // 1) 百科主板块：曲风/语种/BPM/奖项 + 相似歌曲 + 相关歌单（同一份响应，不重复请求）
        val summaryJson = try {
            wikiGet("https://music.163.com/api/song/play/about/block/page?songId=$songId")
        } catch (e: Exception) {
            Log.w(TAG, "wiki 主板块请求失败 songId=$songId", e)
            null
        }

        if (summaryJson != null && summaryJson.optInt("code", -1) == 200) {
            genres = resourceTitles(summaryJson, BLOCK_BASIC, "songTag")
            val langText = firstTextLink(firstCreative(summaryJson, BLOCK_BASIC, "language"))
            if (!langText.isNullOrBlank()) languages = listOf(langText)
            val bpmText = firstTextLink(firstCreative(summaryJson, BLOCK_BASIC, "bpm"))
            val bpmNum = bpmText?.toDoubleOrNull() ?: Double.NaN
            if (bpmNum.isFinite() && bpmNum > 0) bpm = Math.round(bpmNum).toInt()

            // 奖项：主标题 + 副标题拼接，并入 summary
            val awardBlock = findBlock(summaryJson, BLOCK_BASIC)
            val awardTexts = mutableListOf<String>()
            for (creative in arr(awardBlock?.optJSONArray("creatives"))) {
                if (creative.optString("creativeType") != "songAward") continue
                for (res in arr(creative.optJSONArray("resources"))) {
                    val mainTitle = trimStr(res.optJSONObject("uiElement")?.optJSONObject("mainTitle")?.optString("title"))
                    if (mainTitle == null) continue
                    val detail = arr(res.optJSONObject("uiElement")?.optJSONArray("subTitles"))
                        .mapNotNull { trimStr(it.optString("title")) }
                        .joinToString(" ")
                    awardTexts.add(if (detail.isBlank()) mainTitle else "$mainTitle $detail")
                }
            }
            // 影视出演（entertainment）同样并入 summary
            val appearanceTexts = resourceTitles(summaryJson, BLOCK_BASIC, "entertainment")
            summary = (awardTexts + appearanceTexts).filter { it.isNotBlank() }.joinToString("；")
                .ifBlank { null }

            // 相似歌曲
            val simBlock = findBlock(summaryJson, BLOCK_SIMILAR)
            val simList = mutableListOf<Music>()
            for (creative in arr(simBlock?.optJSONArray("creatives"))) {
                for (res in arr(creative.optJSONArray("resources"))) {
                    if (res.optString("resourceType") != "SONG") continue
                    if (res.optBoolean("valid", true).not()) continue
                    val simId = positiveNum(res.opt("resourceId")) ?: continue
                    val name = trimStr(res.optJSONObject("uiElement")?.optJSONObject("mainTitle")?.optString("title")) ?: continue
                    val artist = arr(res.optJSONObject("uiElement")?.optJSONArray("subTitles"))
                        .mapNotNull { trimStr(it.optString("title")) }
                        .firstOrNull() ?: ""
                    val cover = trimStr(
                        res.optJSONObject("uiElement")?.optJSONArray("images")?.optJSONObject(0)?.optString("imageUrl")
                    )?.replace("http://", "https://")
                    simList.add(
                        Music(
                            id = "netease_$simId",
                            title = name,
                            artist = artist,
                            coverUrl = cover,
                            source = MusicSource.NETEASE.name,
                            neteaseId = simId
                        )
                    )
                }
            }
            similarSongs = simList

            // 相关歌单
            val plBlock = findBlock(summaryJson, BLOCK_PLAYLIST)
            val plList = mutableListOf<RemotePlaylistSummary>()
            for (creative in arr(plBlock?.optJSONArray("creatives"))) {
                for (res in arr(creative.optJSONArray("resources"))) {
                    if (res.optString("resourceType") != "PLAYLIST") continue
                    val plId = positiveNum(res.opt("resourceId")) ?: continue
                    val name = trimStr(res.optJSONObject("uiElement")?.optJSONObject("mainTitle")?.optString("title")) ?: continue
                    val cover = trimStr(
                        res.optJSONObject("uiElement")?.optJSONArray("images")?.optJSONObject(0)?.optString("imageUrl")
                    )?.replace("http://", "https://")
                    plList.add(
                        RemotePlaylistSummary(
                            source = MusicSource.NETEASE,
                            remoteId = plId.toString(),
                            name = name,
                            coverUrl = cover
                        )
                    )
                }
            }
            relatedPlaylists = plList
        }

        // 2) 歌曲详情：专辑名/封面/艺人（失败留空）
        var detailSong: JSONObject? = null
        var firstArtistId: Long = 0L
        try {
            val detail = wikiGet("https://music.163.com/api/song/detail?ids=%5B$songId%5D")
            detailSong = detail.optJSONArray("songs")?.optJSONObject(0)
            if (detailSong != null) {
                val albumObj = detailSong.optJSONObject("album")
                album = trimStr(albumObj?.optString("name"))
                title = trimStr(detailSong.optString("name")) ?: ""
                val artistArr = detailSong.optJSONArray("artists") ?: detailSong.optJSONArray("ar")
                artists = arr(artistArr).mapNotNull { trimStr(it.optString("name")) }
                firstArtistId = positiveNum(arr(artistArr).firstOrNull()?.opt("id")) ?: 0L
            }
        } catch (e: Exception) {
            Log.w(TAG, "wiki 歌曲详情失败 songId=$songId", e)
        }

        // 3) 创作团队（失败留空）
        try {
            val cr = wikiGet("https://music.163.com/api/song/creators?songId=$songId")
            val roles = arr(cr.optJSONObject("data")?.optJSONArray("songCreatorsRoleVos"))
            val creatorList = mutableListOf<WikiCreator>()
            for (role in roles) {
                val roleName = trimStr(role.optString("roleName")) ?: continue
                val names = arr(role.optJSONArray("creatorMetaVOS"))
                    .mapNotNull { meta ->
                        trimStr(meta.optString("artistName"))?.let { name ->
                            val avatar = trimStr(meta.optString("picUrl")) ?: trimStr(meta.optString("avatarUrl"))
                            name to avatar
                        }
                    }
                if (names.isEmpty()) continue
                names.forEach { (name, avatar) ->
                    creatorList.add(WikiCreator(name = name, role = roleName, avatarUrl = avatar))
                }
            }
            creators = creatorList
        } catch (e: Exception) {
            Log.w(TAG, "wiki 创作团队失败 songId=$songId", e)
        }

        // 4) 艺人资料（加分项，失败留空；对齐 neteaseWiki.ts:284-300）
        val wikiArtist = if (firstArtistId > 0L) getArtistDetail(firstArtistId) else null

        SongWiki(
            songId = songId.toString(),
            title = title,
            artists = artists,
            album = album,
            genres = genres,
            bpm = bpm,
            languages = languages,
            summary = summary,
            creators = creators,
            similarSongs = similarSongs,
            relatedPlaylists = relatedPlaylists,
            artist = wikiArtist
        )
    }

    /**
     * 艺人资料：基础信息走 `/v1/artist/{id}`（web 加密接口，含 briefDesc/musicSize/albumSize），
     * 粉丝数单独走 `/artist/follow/count/get`（拿不到不影响主流程）。
     * 对齐桌面 `netease.ts:761-785` 的 `getArtistDetail`。
     */
    suspend fun getArtistDetail(artistId: Long): WikiArtist? = withContext(Dispatchers.IO) {
        if (artistId <= 0L) return@withContext null
        try {
            val raw = NeteaseApiClient.callWeApi("/v1/artist/$artistId", emptyMap())
            if (raw.isBlank()) return@withContext null
            val a = JSONObject(raw).optJSONObject("artist") ?: return@withContext null
            var fans: Long? = null
            try {
                val fansRaw = NeteaseApiClient.callWeApi(
                    "/artist/follow/count/get",
                    mapOf("id" to artistId.toString())
                )
                val n = JSONObject(fansRaw).optJSONObject("data")?.optLong("fansCnt", -1L) ?: -1L
                if (n >= 0L) fans = n
            } catch (e: Exception) {
                Log.w(TAG, "艺人粉丝数失败 artistId=$artistId", e)
            }
            val alias = arr(a.optJSONArray("alias")).mapNotNull { trimStr(it.toString()) }
            WikiArtist(
                id = artistId,
                name = trimStr(a.optString("name")).orEmpty(),
                avatarUrl = trimStr(a.optString("picUrl"))?.replace("http://", "https://")
                    ?: trimStr(a.optString("cover"))?.replace("http://", "https://"),
                briefDesc = trimStr(a.optString("briefDesc")),
                musicSize = a.optInt("musicSize", -1).takeIf { it >= 0 },
                albumSize = a.optInt("albumSize", -1).takeIf { it >= 0 },
                fansCount = fans,
                alias = alias
            )
        } catch (e: Exception) {
            Log.w(TAG, "艺人资料失败 artistId=$artistId", e)
            null
        }
    }

    /** 走已有加密客户端的明文 GET 通道（复用 cookie 与 UA/Referer 拦截） */
    private fun wikiGet(url: String): JSONObject {
        val raw = NeteaseApiClient.request(url, emptyMap(), CryptoMode.API, "GET")
        if (raw.isBlank()) throw IllegalStateException("wiki 响应为空")
        return JSONObject(raw)
    }

    // ===== 解析辅助：缺失 / null / 空一律按“无数据”处理（对齐 neteaseWiki.ts:91-133） =====

    private fun arr(v: JSONArray?): List<JSONObject> {
        if (v == null) return emptyList()
        val out = mutableListOf<JSONObject>()
        for (i in 0 until v.length()) v.optJSONObject(i)?.let { out.add(it) }
        return out
    }

    private fun findBlock(json: JSONObject, code: String): JSONObject? {
        val blocks = arr(json.optJSONObject("data")?.optJSONArray("blocks"))
        return blocks.firstOrNull { trimStr(it.optString("code")) == code }
    }

    /** creative 按类型过滤后取每个 resource 的主标题（曲风/标签/影视节目共用） */
    private fun resourceTitles(json: JSONObject, blockCode: String, creativeType: String): List<String> {
        val block = findBlock(json, blockCode) ?: return emptyList()
        val out = mutableListOf<String>()
        for (creative in arr(block.optJSONArray("creatives"))) {
            if (creative.optString("creativeType") != creativeType) continue
            for (res in arr(creative.optJSONArray("resources"))) {
                val title = trimStr(res.optJSONObject("uiElement")?.optJSONObject("mainTitle")?.optString("title"))
                if (title != null) out.add(title)
            }
        }
        return out
    }

    private fun firstCreative(json: JSONObject, blockCode: String, creativeType: String): JSONObject? {
        val block = findBlock(json, blockCode) ?: return null
        return arr(block.optJSONArray("creatives"))
            .firstOrNull { it.optString("creativeType") == creativeType }
    }

    /** textLinks 的第一个 text（语种 / BPM 的取值处） */
    private fun firstTextLink(creative: JSONObject?): String? {
        val links = creative?.optJSONObject("uiElement")?.optJSONArray("textLinks") ?: return null
        return arr(links).mapNotNull { trimStr(it.optString("text")) }.firstOrNull()
    }

    private fun trimStr(v: String?): String? {
        if (v == null) return null
        val s = v.trim()
        return if (s.isEmpty()) null else s
    }

    private fun positiveNum(v: Any?): Long? {
        val n = when (v) {
            is Number -> v.toDouble()
            else -> v?.toString()?.toDoubleOrNull() ?: Double.NaN
        }
        return if (n.isFinite() && n > 0) n.toLong() else null
    }
}
