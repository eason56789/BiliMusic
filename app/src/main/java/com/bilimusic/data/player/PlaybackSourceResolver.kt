package com.bilimusic.data.player

import android.util.Log
import com.bilimusic.data.api.BilibiliApiClient
import com.bilimusic.data.api.SourceRegistry
import com.bilimusic.data.database.MusicDao
import com.bilimusic.data.model.Music
import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.BilibiliVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 播放取流结果（数据层模型，不下放 UI 层）。
 *
 * 对齐桌面端 `bilimusic-desktop/src/main/audio.ts` 的 `PreparedAudio`：
 * - [url]：可直连播放的音频地址（桌面端为 `bmedia://proxy` 代理地址，Android 侧为真实直链）；
 * - [headers]：防盗链请求头（Referer / UA 等），由注册表取流结果给出；
 * - [fromFallback]：是否为「B 站垫底」兜底音源（桌面端 store.ts:250-251 的 fallback 链）；
 * - [quality]：音质描述（可空），如「B站兜底」「无损」等。
 */
data class PlayableSource(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val fromFallback: Boolean = false,
    val quality: String? = null
)

/**
 * 播放前取流 + 「B 站垫底」兜底解析器。
 *
 * 移植自桌面端：
 * - 音源直链与请求头：`bilimusic-desktop/src/main/audio.ts:415-575`（prepareAudioInner）；
 *   其中 QQ 音乐 Referer 见 audio.ts:475，酷狗 Referer 见 audio.ts:496，B 站 Referer 见 audio.ts:557；
 * - 兜底候选评分与时长匹配：`bilimusic-desktop/src/renderer/src/store.ts:617-634`（标题评分）、
 *   `store.ts:601-611`（时长最接近兜底）。
 *
 * 行为约定：
 * 1. 本地歌曲直接放行本地路径，不联网；
 * 2. B 站 / 网易云 保留既有播放链路（B 站 bvid→cid→getAudioUrl；网易云 NeteaseApiClient），
 *    本解析器对这两条链路短路返回 null，避免重复取流；
 * 3. 其余音源（QQ / 酷狗 / 汽水等已注册 [SourceRegistry] 的平台）先走注册表取流；
 *    拿不到（VIP / 无版权 / 未实现）且原音源不是 B 站时，执行 B 站同曲兜底；
 * 4. 取流结果按 [ResolvedStream][com.bilimusic.data.api.ResolvedStream].expiresAt 做内存缓存，
 *    避免每次切歌重复请求；成功后把直链落库（失败忽略）。
 */
@Singleton
class PlaybackSourceResolver @Inject constructor(
    private val registry: SourceRegistry,
    private val dao: MusicDao
) {
    private companion object {
        const val TAG = "PlaybackResolver"

        /** 直链签名过期时间未知（expiresAt=0）时的默认缓存时长：2 小时（ms） */
        const val DEFAULT_TTL_MS = 2L * 60 * 60 * 1000

        /** B 站兜底直链缓存时长：2 小时（ms），过期后重新搜索取流 */
        const val FALLBACK_TTL_MS = 2L * 60 * 60 * 1000

        /** 兜底匹配时长容忍区间：±5 秒（秒），落在区间内再按标题相似度排序 */
        const val DURATION_TOLERANCE_SEC = 5L

        /** 桌面 Chrome UA（与 BilibiliApiClient / HttpClients.UA_DESKTOP 同源） */
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        /** B 站 CDN 防盗链 Referer（audio.ts:557） */
        const val BILI_REFERER = "https://www.bilibili.com/"
    }

    /** songId → 缓存条目；并发切歌时由 ConcurrentHashMap 保证可见性 */
    private val cache = java.util.concurrent.ConcurrentHashMap<String, CacheEntry>()

    /**
     * 解析一首歌曲的可播放音源。
     *
     * @return [PlayableSource]；无可播放音源（且兜底失败）时返回 null，调用方走旧链路或报错。
     */
    suspend fun resolve(song: Music): PlayableSource? {
        // 本地歌曲：直接放行本地路径，不联网取流
        if (song.musicSource == MusicSource.LOCAL || song.isLocal) {
            val local = song.localPath ?: song.url
            if (local.isNullOrBlank()) return null
            return PlayableSource(
                url = local,
                headers = emptyMap(),
                fromFallback = false,
                quality = "本地文件"
            )
        }

        // B 站 / 网易云：既有链路已覆盖，短路返回 null，不在此重复取流
        if (song.musicSource == MusicSource.BILIBILI || song.musicSource == MusicSource.NETEASE) {
            return null
        }

        // 1) 内存缓存命中（未过期）直接返回
        cache[song.id]?.let { entry ->
            if (!entry.expired()) return entry.source
            cache.remove(song.id)
        }

        // 2) 按音源走注册表取流（QQ / 酷狗 / 汽水等已注册 StreamResolver 的平台）
        val stream = withContext(Dispatchers.IO) {
            runCatching { registry.resolveStream(song) }.getOrNull()
        }
        if (stream != null && stream.url.isNotBlank()) {
            val source = PlayableSource(
                url = stream.url,
                headers = stream.headers,
                fromFallback = false,
                quality = stream.quality
            )
            val expiresAt = if (stream.expiresAt > 0) {
                stream.expiresAt
            } else {
                System.currentTimeMillis() + DEFAULT_TTL_MS
            }
            cache[song.id] = CacheEntry(source, expiresAt)
            persistUrl(song.id, stream.url)
            Log.i(
                TAG,
                "直链取流: source=${song.source} title=${song.title} artist=${song.artist} quality=${stream.quality}"
            )
            return source
        }

        // 3) 注册表无音源（VIP / 无版权 / 未实现）→ B 站垫底
        val fallback = resolveFromBilibili(song) ?: return null
        cache[song.id] = CacheEntry(fallback, System.currentTimeMillis() + FALLBACK_TTL_MS)
        persistUrl(song.id, fallback.url)
        return fallback
    }

    /**
     * B 站兜底：用「标题 歌手」搜索，按标题相似度 + 时长差挑一条候选，再取其音频直链。
     *
     * 匹配规则（对齐桌面 store.ts:617-634 / 601-611）：
     * - 先在 ±5 秒时长容忍区间内筛选候选；区间内按标题相似度（歌名 + 歌手）取最高；
     * - 若全部超出容忍区间，则取时长差最小的一条；
     * - 标题含「伴奏」重罚，「翻唱 / live / 现场」扣分，避免选中翻唱或现场版；
     * - 搜索 / 详情 / 取流任一环节失败都返回 null，不抛异常影响播放器。
     */
    private suspend fun resolveFromBilibili(song: Music): PlayableSource? = withContext(Dispatchers.IO) {
        try {
            val keyword = "${song.title} ${song.artist}".trim()
            if (keyword.isBlank()) return@withContext null

            val results = BilibiliApiClient.searchVideos(keyword, 1, "totalrank")
            if (results.isEmpty()) {
                Log.w(TAG, "Bilibili fallback: 无搜索结果 keyword=$keyword")
                return@withContext null
            }

            val targetSec = song.duration / 1000L
            val best = pickBest(results, song.title, song.artist, targetSec) ?: return@withContext null

            val detail = BilibiliApiClient.getVideoDetail(best.bvid)
            val cid = detail?.cid ?: 0L
            if (cid <= 0L) {
                Log.w(TAG, "Bilibili fallback: 取不到 cid bvid=${best.bvid}")
                return@withContext null
            }
            val audioUrl = BilibiliApiClient.getAudioUrl(best.bvid, cid)
            if (audioUrl.isNullOrBlank()) {
                Log.w(TAG, "Bilibili fallback: 取不到音频直链 bvid=${best.bvid}")
                return@withContext null
            }

            Log.i(
                TAG,
                "兜底命中: 原音源=${song.source} 《${song.title}》- ${song.artist} -> Bilibili " +
                    "bvid=${best.bvid} 《${best.title}》- ${best.author} ${best.duration}s"
            )
            PlayableSource(
                url = audioUrl,
                headers = mapOf(
                    "Referer" to BILI_REFERER,
                    "User-Agent" to UA
                ),
                fromFallback = true,
                quality = "B站兜底"
            )
        } catch (e: Exception) {
            Log.w(TAG, "Bilibili fallback 异常: ${e.message}")
            null
        }
    }

    /**
     * 从候选列表中挑最优 B 站视频。
     *
     * @param targetSec 原曲时长（秒），<=0 表示时长未知，此时只按标题相似度排序
     */
    private fun pickBest(
        results: List<BilibiliVideo>,
        title: String,
        artist: String,
        targetSec: Long
    ): BilibiliVideo? {
        val normTitle = normalize(title)
        val normArtist = normalize(artist)

        val withinTolerance = if (targetSec > 0) {
            results.filter { kotlin.math.abs(it.duration - targetSec) <= DURATION_TOLERANCE_SEC }
        } else {
            results
        }

        // 容忍区间内：标题相似度（歌名权重 2 + 歌手权重 1）最高者
        if (withinTolerance.isNotEmpty()) {
            return withinTolerance.maxByOrNull { candidate ->
                similarity(candidate.title, normTitle) * 2f + similarity(candidate.author, normArtist)
            }
        }

        // 全部超出 ±5 秒：取时长差最小的一条（相似度仅作并列 tie-break）
        return results.minByOrNull { kotlin.math.abs(it.duration - targetSec) }
    }

    /** 标题归一化：小写、去括号内注释（Live/伴奏/翻唱/歌词）、剔除非中英文数字字符 */
    private fun normalize(raw: String): String = raw
        .lowercase()
        .replace(Regex("""[\[\(【].*?[\]\)】]"""), "")
        .replace(Regex("[^a-z0-9\\u4e00-\\u9fff]"), "")

    /**
     * 标题相似度评分（0f~1f）：
     * 完全相等 1f；互相包含 0.8f；其余按字符集合 Jaccard 相似度；
     * 「伴奏」「翻唱」「live/现场」按桌面 store.ts:622-624 规则扣分。
     */
    private fun similarity(candidate: String, normalizedTarget: String): Float {
        val normCandidate = normalize(candidate)
        if (normCandidate.isEmpty() || normalizedTarget.isEmpty()) return 0f
        if (normCandidate == normalizedTarget) return 1f
        var score = when {
            normCandidate.contains(normalizedTarget) || normalizedTarget.contains(normCandidate) -> 0.8f
            else -> {
                val setA = normCandidate.toSet()
                val setB = normalizedTarget.toSet()
                val inter = setA.count { it in setB }
                val union = setA.size + setB.size - inter
                if (union == 0) 0f else inter.toFloat() / union
            }
        }
        val lower = candidate.lowercase()
        when {
            lower.contains("伴奏") -> score -= 1.0f
            lower.contains("翻唱") -> score -= 0.3f
            lower.contains("live") || lower.contains("现场") -> score -= 0.15f
        }
        return score.coerceAtLeast(0f)
    }

    /** 取流成功后把直链落库；数据库写入失败仅记日志，不影响播放 */
    private suspend fun persistUrl(songId: String, url: String) {
        withContext(Dispatchers.IO) {
            try {
                dao.updateMusicUrl(songId, url)
            } catch (e: Exception) {
                Log.w(TAG, "updateMusicUrl 落库失败 songId=$songId: ${e.message}")
            }
        }
    }

    /** 内存缓存条目：直链 + 过期时间戳（ms）；expiresAt=0 表示不过期 */
    private class CacheEntry(val source: PlayableSource, val expiresAt: Long) {
        fun expired(): Boolean = expiresAt > 0 && System.currentTimeMillis() >= expiresAt
    }
}
