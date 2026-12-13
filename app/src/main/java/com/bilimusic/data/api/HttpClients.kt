package com.bilimusic.data.api

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * 统一 HTTP 客户端。
 *
 * 桌面端的音源请求跑在 Electron 主进程（undici / node:http），可任意设置 UA/Referer/Cookie。
 * Android 侧用 OkHttp 等价：默认 UA 伪装成移动端浏览器，按需在请求级覆盖头。
 */
object HttpClients {

    const val UA_MOBILE =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    const val UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** 不自动跟随重定向的客户端：QQ/酷狗 登录链需要逐跳读取 Location / Set-Cookie */
    val noRedirectClient: OkHttpClient by lazy {
        client.newBuilder().followRedirects(false).build()
    }

    fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        referer: String? = null,
        ua: String = UA_MOBILE,
        client: OkHttpClient = this.client
    ): Response {
        val builder = Request.Builder().url(url).get()
        builder.header("User-Agent", ua)
        referer?.let { builder.header("Referer", it) }
        headers.forEach { (k, v) -> builder.header(k, v) }
        return client.newCall(builder.build()).execute()
    }

    fun postForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
        referer: String? = null,
        ua: String = UA_MOBILE,
        client: OkHttpClient = this.client
    ): Response {
        val body = okhttp3.FormBody.Builder()
            .apply { form.forEach { (k, v) -> add(k, v) } }
            .build()
        val builder = Request.Builder().url(url).post(body)
        builder.header("User-Agent", ua)
        referer?.let { builder.header("Referer", it) }
        headers.forEach { (k, v) -> builder.header(k, v) }
        return client.newCall(builder.build()).execute()
    }

    fun postJson(
        url: String,
        json: String,
        headers: Map<String, String> = emptyMap(),
        referer: String? = null,
        ua: String = UA_MOBILE,
        client: OkHttpClient = this.client
    ): Response {
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
        val builder = Request.Builder().url(url).post(body)
        builder.header("User-Agent", ua)
        referer?.let { builder.header("Referer", it) }
        headers.forEach { (k, v) -> builder.header(k, v) }
        return client.newCall(builder.build()).execute()
    }

}

/**
 * 小工具：执行并读 body 字符串（调用方负责在 IO 线程）。
 *
 * 必须是文件级扩展而不是 [HttpClients] 的成员扩展——成员扩展只能在对象内部调用，
 * 而 QQ/酷狗/网易等 Provider 都在包外使用它。
 */
fun Response.textAndClose(): String = use { it.body?.string().orEmpty() }
