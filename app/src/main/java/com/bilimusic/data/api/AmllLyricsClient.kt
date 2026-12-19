package com.bilimusic.data.api

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AMLL 社区逐字歌词库客户端（amlldb.bikonoo.com）。
 *
 * 与 NeriPlayer 的 `AmllTtmlClient` 同源：
 * - POST `/api/search-lyrics` `{query, type:"title"}` 搜索候选项；
 * - GET `/raw-lyrics/<file>.ttml` 拉 TTML 原文；
 * - TTML 由 [LyricTextParser] 解析为带逐字时间的 [LyricLine]。
 */
@Singleton
class AmllLyricsClient @Inject constructor() {
    data class Candidate(
        val file: String,
        val title: String,
        val artists: List<String>,
        val score: Int,
        val ncmIds: List<String> = emptyList(),
        val qqIds: List<String> = emptyList()
    )

    private val client = HttpClients.client.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun search(title: String): List<Candidate> = withContext(Dispatchers.IO) {
        val query = title.trim()
        if (query.isEmpty()) return@withContext emptyList()
        try {
            val body = JSONObject().apply {
                put("query", query)
                put("type", "title")
            }.toString()
            val response = HttpClients.postJson(
                url = "$BASE_URL/api/search-lyrics",
                json = body,
                headers = mapOf("Accept" to "application/json"),
                ua = USER_AGENT,
                client = client
            )
            val text = response.textAndClose()
            if (!response.isSuccessful || text.isBlank()) return@withContext emptyList()
            parseCandidates(text)
        } catch (e: Exception) {
            Log.w(TAG, "search failed: ${e.message}")
            emptyList()
        }
    }

    suspend fun fetchRaw(file: String): String? = withContext(Dispatchers.IO) {
        val safe = file.trim()
        if (!safe.endsWith(".ttml") || safe.contains('/') || safe.contains('\\')) return@withContext null
        try {
            val encoded = URLEncoder.encode(safe, "UTF-8").replace("+", "%20")
            val response = HttpClients.get(
                url = "$BASE_URL/raw-lyrics/$encoded",
                headers = mapOf("Accept" to "application/xml, text/xml, */*"),
                ua = USER_AGENT,
                client = client
            )
            val text = response.textAndClose()
            if (!response.isSuccessful) return@withContext null
            text.takeIf { it.isNotBlank() && it.contains("<tt", ignoreCase = true) }
        } catch (e: Exception) {
            Log.w(TAG, "fetchRaw failed: ${e.message}")
            null
        }
    }

    private fun parseCandidates(body: String): List<Candidate> {
        val array = JSONArray(body)
        val out = mutableListOf<Candidate>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val file = item.optString("file").trim()
            if (!file.endsWith(".ttml") || file.contains('/')) continue
            val title = item.optString("title").ifBlank {
                item.optJSONArray("titles")?.optString(0).orEmpty()
            }
            val artists = mutableListOf<String>()
            item.optJSONArray("artists")?.let { arr ->
                for (j in 0 until arr.length()) {
                    val a = arr.optString(j).trim()
                    if (a.isNotEmpty()) artists.add(a)
                }
            }
            if (artists.isEmpty()) {
                val single = item.optString("artist").trim()
                if (single.isNotEmpty()) artists.add(single)
            }
            out.add(
                Candidate(
                    file = file,
                    title = title,
                    artists = artists,
                    score = item.optInt("score", 0),
                    ncmIds = parseStringArray(item, "ncmIds"),
                    qqIds = parseStringArray(item, "qqIds")
                )
            )
        }
        return out
    }

    private fun parseStringArray(item: JSONObject, name: String): List<String> {
        val arr = item.optJSONArray(name) ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optString(i).trim()
            if (v.isNotEmpty()) out.add(v)
        }
        return out
    }

    private companion object {
        const val TAG = "AmllLyricsClient"
        const val BASE_URL = "https://amlldb.bikonoo.com"
        const val USER_AGENT = "BiliMusic/2.0 (Android)"
    }
}