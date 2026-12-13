package com.bilimusic.data.api.link

import com.bilimusic.data.model.MusicSource
import com.bilimusic.data.model.ParsedShareLink

/**
 * 链接形态：歌单 / 单曲。
 *
 * 桌面端 `linkImport.ts` 只做歌单导入；手机端在此基础上额外识别单曲链接，
 * 单曲落库（按远端 id 拉取单首 Music）由 Repository 在音源提供方补齐单曲详情接口后接入。
 */
enum class LinkKind {
    /** 歌单分享链接 */
    PLAYLIST,

    /** 单曲分享链接（导入时只落一首） */
    SONG
}

/**
 * 分享链接解析结果（解析层纯数据）。
 *
 * 对应桌面端 `src/main/api/linkImport.ts` 第 12–20 行的 `ParsedLink`：
 * [source] 平台、[id] 歌单/单曲 id（短链时为空串）、[rawUrl] 原始链接、
 * [needsResolve] 是否需要先跟随重定向。
 *
 * @param kind 链接形态，歌单 / 单曲
 */
data class ParsedLink(
    val source: MusicSource,
    val id: String,
    val rawUrl: String,
    val needsResolve: Boolean = false,
    val kind: LinkKind = LinkKind.PLAYLIST
) {
    /** 映射到模型层共享契约 [ParsedShareLink] */
    fun toModel(): ParsedShareLink = ParsedShareLink(
        source = source,
        id = id,
        rawUrl = rawUrl,
        needsResolve = needsResolve
    )
}

/**
 * 分享链接纯解析器。
 *
 * 结构对齐桌面端 `linkImport.ts` 第 46–108 行 `parsePlaylistLink`：
 * 本对象**不发起任何网络请求、不依赖 Android Context**，可直接跑 JVM 单测；
 * 短链跟随、页面内嵌 id 提取等网络逻辑全部放在 [com.bilimusic.data.api.link.LinkImportRepository]。
 *
 * 支持识别（整段分享文案里夹带中文也能抽出 URL）：
 *  - 网易云：`music.163.com/#/playlist?id=xxx`、`music.163.com/playlist/xxx`、`music.163.com/#/song?id=xxx`、短链 `163cn.tv/xxx`
 *  - QQ 音乐：`y.qq.com/n/ryqq/playlist/xxx`、`y.qq.com/playlist_detail/xxx`、`c6.y.qq.com/base/fcgi-bin/u?__=xxx`（App 短链）
 *  - 酷狗：`www.kugou.com/yy/special/single/xxx.html`、`activity.kugou.com/share/...?global_specialid=collection_xxx`、`t1.kugou.com/xxx`（短链）
 */
object LinkShareParser {

    /** 带协议的 URL（排除中文/全角标点与空白，适配分享文案夹带中文的场景） */
    private val HTTP_URL_REGEX = Regex(
        """https?://[^\s　，。、；,;！!？?）)】」》“”‘’<>]+""",
        RegexOption.IGNORE_CASE
    )

    /** 裸域名（分享文案里被裁掉协议头时兜底匹配） */
    private val BARE_HOST_REGEX = Regex(
        """(?:music\.163\.com|y\.qq\.com|c6\.y\.qq\.com|qq\.music\.com|www\.kugou\.com|m\.kugou\.com|t\d*\.kugou\.com|activity\.kugou\.com|kugou\.com|163cn\.tv|163cn\.cn)[^\s　，。、；,;！!？?）)】」》“”‘’<>]*""",
        RegexOption.IGNORE_CASE
    )

    /**
     * 从整段分享文本中解析平台与 id。
     *
     * 无法识别时返回 null（调用方可尝试跟随后再解析一次，对齐桌面端第 44 行注释）。
     */
    fun parse(input: String): ParsedLink? {
        val raw = input.trim()
        if (raw.isEmpty()) return null

        val matched = HTTP_URL_REGEX.find(raw)?.value ?: BARE_HOST_REGEX.find(raw)?.value ?: return null
        val url = if (matched.startsWith("http://", true) || matched.startsWith("https://", true)) {
            matched
        } else {
            "https://$matched"
        }

        val parts = decompose(url) ?: return null
        val host = parts.host
        val path = parts.path
        val all = parts.path + parts.query + parts.hash

        // ---- 网易云（桌面 linkImport.ts 第 61–67 行）----
        if (hostEqualsOrSub(host, "music.163.com")) {
            val idFromQuery = Regex("[?&#]id=(\\d+)").find(parts.query + parts.hash)?.groupValues?.get(1)
            val idFromPath = Regex("playlist/(\\d+)").find(path)?.groupValues?.get(1)
            // 单曲：/song?id= 语境，避免把 album/song 误判成歌单
            if (all.contains("/song", ignoreCase = true)) {
                val id = idFromQuery ?: return null
                return ParsedLink(MusicSource.NETEASE, id, url, needsResolve = false, kind = LinkKind.SONG)
            }
            // 歌单：必须带 playlist 语境
            if (all.contains("/playlist", ignoreCase = true)) {
                val id = idFromQuery ?: idFromPath ?: return null
                return ParsedLink(MusicSource.NETEASE, id, url, needsResolve = false, kind = LinkKind.PLAYLIST)
            }
            return null
        }

        // ---- QQ 音乐（桌面 linkImport.ts 第 70–81 行）----
        if (hostEqualsOrSub(host, "y.qq.com") || hostEqualsOrSub(host, "qq.music.com")) {
            val playlistId = Regex("/playlist/(\\d+)").find(path)?.groupValues?.get(1)
                ?: Regex("/playlist_detail/(\\d+)").find(path)?.groupValues?.get(1)
                ?: Regex("disstid=(\\d+)").find(all)?.groupValues?.get(1)
                ?: if (all.contains("playlist", ignoreCase = true)
                    || all.contains("taoge", ignoreCase = true)
                    || Regex("[?&#]type=cd").containsMatchIn(all)
                ) {
                    Regex("[?&#]id=(\\d+)").find(all)?.groupValues?.get(1)
                } else null

            if (playlistId != null) {
                return ParsedLink(MusicSource.QQMUSIC, playlistId, url, needsResolve = false, kind = LinkKind.PLAYLIST)
            }

            // 单曲：songDetail/<mid>、/song/<mid> 或 mid= 参数（QQ 单曲 mid 为非串数字）
            val songMid = Regex("/songDetail/([A-Za-z0-9_-]+)").find(path)?.groupValues?.get(1)
                ?: Regex("/song/([A-Za-z0-9_-]+)").find(path)?.groupValues?.get(1)
                ?: Regex("[?&#]mid=([A-Za-z0-9_-]+)").find(all)?.groupValues?.get(1)
            if (songMid != null) {
                return ParsedLink(MusicSource.QQMUSIC, songMid, url, needsResolve = false, kind = LinkKind.SONG)
            }

            // QQ 音乐 App 短链（c6.y.qq.com/base/fcgi-bin/u?__=xxx）：302 跳完整分享页后再解析
            if (path.endsWith("/u")) {
                return ParsedLink(MusicSource.QQMUSIC, "", url, needsResolve = true, kind = LinkKind.PLAYLIST)
            }
            return null
        }

        // ---- 酷狗（桌面 linkImport.ts 第 84–101 行）----
        if (hostEqualsOrSub(host, "kugou.com")) {
            // 概念版分享页：global_specialid / global_collection_id（collection_ 开头）
            val globalId = Regex("global_specialid=(collection_[\\d_]+)").find(all)?.groupValues?.get(1)
                ?: Regex("global_collection_id=(collection_[\\d_]+)").find(all)?.groupValues?.get(1)
            if (globalId != null) {
                return ParsedLink(MusicSource.KUGOU, globalId, url, needsResolve = false, kind = LinkKind.PLAYLIST)
            }

            val specialId = Regex("/special/[^/]+/(\\d+)").find(path)?.groupValues?.get(1)
                ?: Regex("specialid=(\\d+)").find(all)?.groupValues?.get(1)
                ?: if (all.contains("playlist", ignoreCase = true)) {
                    Regex("[?&#]id=(\\d+)").find(all)?.groupValues?.get(1)
                } else null
            if (specialId != null) {
                return ParsedLink(MusicSource.KUGOU, specialId, url, needsResolve = false, kind = LinkKind.PLAYLIST)
            }

            // 短链（m.kugou.com/plist/list/xxx、t1.kugou.com/xxx）：id 为空，
            // 由 Repository 跟随重定向 / 抓页面内嵌 specialid（桌面第 96–99 行）
            if (Regex("/(plist|playlist)/").containsMatchIn(path)
                || Regex("(^|\\.)t\\d*\\.kugou\\.com$").matches(host)
            ) {
                return ParsedLink(MusicSource.KUGOU, "", url, needsResolve = true, kind = LinkKind.PLAYLIST)
            }
            return null
        }

        // ---- 网易云短链（桌面 linkImport.ts 第 104–106 行）----
        if (hostEqualsOrSub(host, "163cn.tv") || hostEqualsOrSub(host, "163cn.cn")) {
            return ParsedLink(MusicSource.NETEASE, "", url, needsResolve = true, kind = LinkKind.PLAYLIST)
        }

        return null
    }

    /** host == domain 或 host 为 domain 的子域（如 c6.y.qq.com 属于 y.qq.com） */
    private fun hostEqualsOrSub(host: String, domain: String): Boolean =
        host == domain || host.endsWith(".$domain")

    /** 手工拆分 URL 的 host / path / query / hash（纯字符串处理，不联网、不抛域名解析异常） */
    private fun decompose(url: String): UrlParts? {
        val noScheme = Regex("^https?://", RegexOption.IGNORE_CASE).replace(url, "")
        val slashIdx = noScheme.indexOf('/')
        val authority = if (slashIdx < 0) noScheme else noScheme.substring(0, slashIdx)
        val rest = if (slashIdx < 0) "" else noScheme.substring(slashIdx)
        val host = authority.substringBefore(':').lowercase()
        if (host.isBlank()) return null

        val hashIdx = rest.indexOf('#')
        val (pathQuery, hash) = if (hashIdx >= 0) {
            rest.substring(0, hashIdx) to rest.substring(hashIdx)
        } else {
            rest to ""
        }
        val queryIdx = pathQuery.indexOf('?')
        val (path, query) = if (queryIdx >= 0) {
            pathQuery.substring(0, queryIdx) to pathQuery.substring(queryIdx)
        } else {
            pathQuery to ""
        }
        return UrlParts(host, path, query, hash)
    }

    private data class UrlParts(
        val host: String,
        val path: String,
        val query: String,
        val hash: String
    )
}
