package com.bilimusic.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import com.bilimusic.data.api.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/**
 * APK 下载与安装。
 *
 * 约束：不可静默安装，最终必须交给系统包安装器（ACTION_VIEW + package-archive MIME）。
 * Android 8+ 安装未知来源应用前，先检查 [canRequestPackageInstalls]，未授权时引导用户
 * 跳系统设置页（[requestInstallPermissionIntent]），不做任何静默授权。
 */
object ApkInstaller {

    private const val TAG = "ApkInstaller"
    private const val UPDATE_DIR = "update"

    /** 安装包下载到 cacheDir/update/，缓存清理后随系统回收。 */
    fun cacheFile(context: Context, fileName: String): File {
        val dir = File(context.cacheDir, UPDATE_DIR)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, fileName)
    }

    /** Android 8+ 是否允许安装未知来源应用；低版本默认允许。 */
    fun canRequestPackageInstalls(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return context.packageManager.canRequestPackageInstalls()
    }

    /** 跳系统「未知来源应用」管理页（本应用包名定位）。 */
    fun requestInstallPermissionIntent(context: Context): Intent {
        return Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * 下载 APK 到缓存目录。进度通过 [onProgress] 回传 0..100（长度未知时不回传）。
     * 失败返回 null，异常只记日志不外抛。
     */
    suspend fun downloadApk(
        context: Context,
        url: String,
        fileName: String,
        onProgress: (Int) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        try {
            val target = cacheFile(context, fileName)
            val request = Request.Builder().url(url).get().build()
            HttpClients.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful || response.body == null) {
                    Log.w(TAG, "download failed: HTTP ${response.code}")
                    return@withContext null
                }
                val body = response.body!!
                val contentLength = body.contentLength()
                body.byteStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var totalRead = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            totalRead += read
                            if (contentLength > 0) {
                                onProgress((totalRead * 100 / contentLength).toInt().coerceIn(0, 100))
                            }
                        }
                    }
                }
            }
            target
        } catch (e: Exception) {
            Log.w(TAG, "download apk failed", e)
            null
        }
    }

    /**
     * 调起系统包安装器安装已下载的 APK。
     *
     * FileProvider authority 与 AndroidManifest 中 `${applicationId}.fileprovider` 保持一致；
     * 授予 FLAG_GRANT_READ_URI_PERMISSION，安装器才能读取该文件。
     */
    fun installApk(context: Context, file: File) {
        val authority = "${context.packageName}.fileprovider"
        val uri: Uri = FileProvider.getUriForFile(context, authority, file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
