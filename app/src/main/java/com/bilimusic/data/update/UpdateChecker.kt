package com.bilimusic.data.update

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.bilimusic.data.api.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/**
 * 一条可用的新版本信息（对应桌面端 update.ts 的 UpdateInfo）。
 */
data class UpdateInfo(
    val version: String,
    val tagName: String,
    val releaseUrl: String,
    val notes: String,
    val publishedAt: String?,
    val apkName: String?,
    val apkUrl: String?
)

/**
 * 检查结果三态：有更新 / 已是最新 / 检查失败。
 * 区分「没有新版本」与「没查到」，UI 才能如实提示，不会把网络故障说成最新。
 */
sealed class UpdateCheckResult {
    data class UpdateAvailable(val info: UpdateInfo) : UpdateCheckResult()
    data object Latest : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object UpdateChecker {

    private const val TAG = "UpdateChecker"
    private const val OWNER = "eason56789"
    private const val REPO = "BiliMusic"

    /**
     * 读取当前安装版本号。本工程 BuildConfig 未开启，统一走 PackageManager 的 versionName，
     * 不在代码里写死版本号。
     */
    fun currentVersionName(context: Context): String {
        return try {
            context.packageManager
                .getPackageInfo(context.packageName, 0)
                .versionName ?: "0.0.0"
        } catch (e: PackageManager.NameNotFoundException) {
            Log.w(TAG, "current version lookup failed", e)
            "0.0.0"
        }
    }

    /**
     * 语义化版本比较：a > b 返回 1，a < b 返回 -1，相等 0（忽略 v 前缀与非数字后缀）。
     */
    fun compareVersions(a: String, b: String): Int {
        fun parse(v: String): List<Int> =
            v.replace(Regex("^[vV]"), "")
                .split(Regex("[.\\-+]"))
                .map { part -> part.trim().toIntOrNull() ?: 0 }
        val pa = parse(a)
        val pb = parse(b)
        val len = maxOf(pa.size, pb.size)
        for (i in 0 until len) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x > y) return 1
            if (x < y) return -1
        }
        return 0
    }

    /**
     * 检查 GitHub Releases 最新版本。网络/文件操作均在 IO 线程，异常只记日志不外抛。
     *
     * @param currentVersion 当前 versionName（由调用方通过 [currentVersionName] 取得）
     */
    suspend fun checkUpdate(currentVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://api.github.com/repos/$OWNER/$REPO/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .get()
                .build()

            HttpClients.client.newCall(request).execute().use { response ->
                // 404 = 仓库还没有任何 release：当作「暂无新版本」，而不是失败
                if (response.code == 404) return@withContext UpdateCheckResult.Latest
                if (!response.isSuccessful) {
                    return@withContext UpdateCheckResult.Error("GitHub 返回 HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "")
                if (tag.isBlank()) return@withContext UpdateCheckResult.Latest

                if (compareVersions(tag, currentVersion) <= 0) {
                    return@withContext UpdateCheckResult.Latest
                }

                // 只认 .apk 安装包（桌面端的 .dmg / .exe / .zip 都不参与）；
                // 没有 APK 资产时退回 release 页面，避免引导用户下载错误资产。
                var apkName: String? = null
                var apkUrl: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkName = name
                            apkUrl = asset.optString("browser_download_url", "")
                            break
                        }
                    }
                }

                val notes = json.optString("body", "")
                val publishedAt = json.optString("published_at", "").ifBlank { null }
                val info = UpdateInfo(
                    version = tag.replace(Regex("^[vV]"), ""),
                    tagName = tag,
                    releaseUrl = json.optString("html_url", ""),
                    notes = notes,
                    publishedAt = publishedAt,
                    apkName = apkName,
                    apkUrl = apkUrl
                )
                UpdateCheckResult.UpdateAvailable(info)
            }
        } catch (e: Exception) {
            Log.w(TAG, "check update failed", e)
            UpdateCheckResult.Error("网络请求失败（可能无网络或无法访问 GitHub）")
        }
    }
}
