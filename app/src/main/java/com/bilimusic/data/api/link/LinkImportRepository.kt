package com.bilimusic.data.api.link

import android.util.Log
import com.bilimusic.data.api.HttpClients
import com.bilimusic.data.api.textAndClose
import com.bilimusic.data.api.SourceRegistry
import com.bilimusic.data.database.MusicDao
import com.bilimusic.data.model.LinkImportResult
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.Playlist
import com.bilimusic.data.model.PlaylistSong
import com.bilimusic.data.model.RemotePlaylistDetail
import com.bilimusic.data.model.RemotePlaylistSummary
import com.bilimusic.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 分享链接导入歌单（网易云 / QQ 音乐 / 酷狗音乐）。
 *
 * 结构对齐桌面端 `src/main/api/linkImport.ts`：
 *  - 纯解析在 [LinkShareParser]（不联网、不依赖 Context）；
 *  - 本类负责短链跟随、按音源注册表拉取歌单详情、落库为本地歌单。
 *
 * 桌面端对应关系：
 *  - `followShortLink`（linkImport.ts 第 111–126 行）→ [resolveShortLink]
 *  - `extractKugouSpecialId`（linkImport.ts 第 132–172 行）→ [extractKugouEmbeddedId]
 *  - `fetchPlaylistByLink`（linkImport.ts 第 175–249 行）→ [import]
 *
 * 落库规则：
 *  - 同 `sourcePlatform + sourceId` 已存在时不重复建歌单，改为增量补曲，跳过歌单内已存在的 songId；
 *  - 新建歌单 `id` 用 [UUID]（与 `MusicRepository.createPlaylist` 一致），曲目 `addedAt` 递增保证顺序；
 *  - 歌单写入 `sourcePlatform` / `sourceId` / `syncedIds` 快照，供后续增量同步。
 */
@Singleton
class LinkImportRepository @Inject constructor(
    private val dao: MusicDao,
    private val registry: SourceRegistry,
    private val prefs: AppPreferences
) {

    companion object {
        private const val TAG = "LinkImport"

        /** 短链最多跟随跳数（桌面端未限跳，手机端兜底防环） */
        private const val MAX_HOPS = 4
    }

    /**
     * 跟随短链重定向，逐跳读取 `Location`，最多 [MAX_HOPS] 跳。
     *
     * 使用 [HttpClients.noRedirectClient]（不自动跟随），手动解析相对/绝对 Location；
     * 全程跑在 [Dispatchers.IO]，异常返回 null 并打 `Log.w`（对齐桌面第 122–125 行 catch 分支）。
     *
     * @return 最终真实 URL；首跳即非重定向（无跳转发生）或失败时返回 null
     */
    suspend fun resolveShortLink(url: String): String? = withContext(Dispatchers.IO) {
        var current = normalizeUrl(url) ?: return@withContext null
        var followed = false
        try {
            repeat(MAX_HOPS) {
                val request = Request.Builder()
                    .url(current)
                    .get()
                    .header("User-Agent", HttpClients.UA_MOBILE)
                    .build()
                HttpClients.noRedirectClient.newCall(request).execute().use { response: Response ->
                    val location = response.header("Location")
                    if (location.isNullOrBlank()) {
                        current
                    } else {
                        val next = current.toHttpUrlOrNull()?.resolve(location)?.toString()
                        if (next.isNullOrBlank()) {
                            current
                        } else {
                            current = next
                            followed = true
                            next
                        }
                    }
                }
            }
            if (followed) current else null
        } catch (e: Exception) {
            Log.w(TAG, "resolveShortLink failed: ${e.message}", e)
            null
        }
    }

    /**
     * 识别链接并导入为本地歌单。
     *
     * 流程（对齐桌面 `fetchPlaylistByLink` 第 176–222 行）：
     *  1. [LinkShareParser] 纯解析；
     *  2. 短链先 [resolveShortLink] 跟随重定向，再用最终 URL 重新解析；酷狗短链额外抓页面内嵌 id；
     *  3. 通过 [SourceRegistry.playlist] 取歌单详情（`playlistDetail`）；
     *  4. 落库：已存在同 `sourceId` 歌单则增量补曲，否则新建歌单。
     *
     * @return 导入结果；链接无法识别、音源未注册、歌单为空或请求失败时返回 null
     */
    suspend fun import(link: String): LinkImportResult? = withContext(Dispatchers.IO) {
        try {
            var parsed = LinkShareParser.parse(link) ?: return@withContext null

            // 短链 / 解析不出 id：先跟随重定向拿真实 URL 再解析
            if (parsed.needsResolve || parsed.id.isBlank()) {
                val resolved = resolveShortLink(parsed.rawUrl)
                if (!resolved.isNullOrBlank()) {
                    LinkShareParser.parse(resolved)?.let { parsed = it }
                }
                // 酷狗短链（如 m.kugou.com/plist/list/xxx）无重定向，页面内嵌 specialid / global_specialid
                if (parsed.source == MusicSource.KUGOU && parsed.id.isBlank()) {
                    val embedded = extractKugouEmbeddedId(parsed.rawUrl)
                        ?: resolved?.let { extractKugouEmbeddedId(it) }
                    if (!embedded.isNullOrBlank()) parsed = parsed.copy(id = embedded)
                }
            }

            if (parsed.id.isBlank()) {
                Log.w(TAG, "import: 无法解析出远端 id: ${parsed.rawUrl}")
                return@withContext null
            }

            // 单曲链接：走 SourceSongProvider 按远端 id 拉一首，落库为「单曲目歌单」
            if (parsed.kind == LinkKind.SONG) {
                val songProvider = registry.song(parsed.source) ?: run {
                    Log.w(TAG, "import: 未注册 ${parsed.source.label} 单曲提供方（或该音源已被关闭）")
                    return@withContext null
                }
                val song = songProvider.song(parsed.id) ?: run {
                    Log.w(TAG, "import: 单曲详情为空或不可访问: ${parsed.source.label} ${parsed.id}")
                    return@withContext null
                }
                val singleDetail = RemotePlaylistDetail(
                    summary = RemotePlaylistSummary(
                        source = parsed.source,
                        remoteId = parsed.id,
                        name = song.title.ifBlank { "单曲导入" },
                        coverUrl = song.coverUrl,
                        songCount = 1,
                        creator = song.artist.ifBlank { null },
                        description = "单曲分享导入",
                        syncable = false
                    ),
                    songs = listOf(song)
                )
                val singleResult = upsertImportedPlaylist(parsed, singleDetail)
                prefs.addLinkImportHistory(link)
                return@withContext singleResult
            }

            val provider = registry.playlist(parsed.source) ?: run {
                Log.w(TAG, "import: 未注册 ${parsed.source.label} 歌单提供方")
                return@withContext null
            }
            val detail = provider.playlistDetail(parsed.id) ?: run {
                Log.w(TAG, "import: 歌单详情为空或不可访问: ${parsed.source.label} ${parsed.id}")
                return@withContext null
            }
            if (detail.songs.isEmpty()) {
                Log.w(TAG, "import: 歌单曲目为空: ${parsed.source.label} ${parsed.id}")
                return@withContext null
            }

            val result = upsertImportedPlaylist(parsed, detail)
            prefs.addLinkImportHistory(link)
            result
        } catch (e: Exception) {
            Log.w(TAG, "import failed: ${e.message}", e)
            null
        }
    }

    /**
     * 新建或增量补曲落库。
     *
     * 增量基准：歌单内已存在的 songId 直接跳过（`skipped` 计数），新曲目按远端顺序追加到末尾；
     * 快照 `syncedIds` 始终以本次远端全量曲目 id 为准，覆盖旧快照。
     */
    private suspend fun upsertImportedPlaylist(
        parsed: ParsedLink,
        detail: RemotePlaylistDetail
    ): LinkImportResult {
        val summary = detail.summary
        val now = System.currentTimeMillis()

        val existing = dao.getAllPlaylistsOnce().firstOrNull {
            it.sourcePlatform == parsed.source.name && it.sourceId == parsed.id
        }

        val playlistId: String
        val title: String
        if (existing == null) {
            val playlist = Playlist(
                id = UUID.randomUUID().toString(),
                name = summary.name.ifBlank { "${parsed.source.label}歌单 ${parsed.id}" },
                description = summary.description ?: "",
                coverUrl = summary.coverUrl,
                createdAt = now,
                updatedAt = now,
                songCount = 0,
                neteasePlaylistId = if (parsed.source == MusicSource.NETEASE) parsed.id.toLongOrNull() else null,
                qqPlaylistId = if (parsed.source == MusicSource.QQMUSIC) parsed.id else null,
                kugouPlaylistId = if (parsed.source == MusicSource.KUGOU) parsed.id else null,
                sourcePlatform = parsed.source.name,
                sourceId = parsed.id,
                syncedIds = ""
            )
            dao.insertPlaylist(playlist)
            playlistId = playlist.id
            title = playlist.name
        } else {
            playlistId = existing.id
            title = existing.name
        }

        val existingSongs = dao.getSongsInPlaylistOnce(playlistId).map { it.id }.toSet()
        val fresh = detail.songs.filter { it.id !in existingSongs }
        val skipped = detail.songs.size - fresh.size

        if (fresh.isNotEmpty()) {
            dao.insertMusicList(fresh)
            val base = existingSongs.size
            val relations = fresh.mapIndexed { index, song ->
                PlaylistSong(
                    playlistId = playlistId,
                    songId = song.id,
                    order = base + index,
                    addedAt = now + index
                )
            }
            dao.addSongsToPlaylist(relations)
        }

        dao.updatePlaylistSongCount(playlistId, now)
        val snapshot = detail.songs.joinToString(",") { it.id }
        dao.updatePlaylistSyncedIds(playlistId, snapshot, now)

        return LinkImportResult(
            source = parsed.source,
            playlistId = playlistId,
            title = title,
            songCount = detail.songs.size,
            skipped = skipped
        )
    }

    /**
     * 酷狗短链页面内嵌 id 兜底提取（对齐桌面 `extractKugouSpecialId` 第 132–172 行）。
     *
     * 仅请求 kugou.com 域名；先从最终 URL / HTML 找概念版 `global_specialid`（collection_ 开头），
     * 找不到再退化为普通 `specialid` 数字。失败返回 null。
     */
    private suspend fun extractKugouEmbeddedId(url: String): String? = withContext(Dispatchers.IO) {
        try {
            val response = HttpClients.get(
                url = url,
                ua = HttpClients.UA_DESKTOP,
                client = HttpClients.noRedirectClient
            )
            val html = response.textAndClose()

            val globalId = Regex("global_specialid=(collection_[\\d_]+)").find(html)?.groupValues?.get(1)
                ?: Regex("global_specialid[\"'\\s:=]+(collection_[\\d_]+)").find(html)?.groupValues?.get(1)
            if (globalId != null) return@withContext globalId

            Regex("specialid\\s*[:=]\\s*[\"']?(\\d+)").find(html)?.groupValues?.get(1)
                ?: Regex("special/[^/]+/(\\d+)").find(html)?.groupValues?.get(1)
        } catch (e: Exception) {
            Log.w(TAG, "extractKugouEmbeddedId failed: ${e.message}", e)
            null
        }
    }

    /** 补全协议头；空串返回 null */
    private fun normalizeUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }
}
