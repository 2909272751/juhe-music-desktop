package com.wxmusic.app.data

import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 全局唯一 OkHttpClient（连接池 / Dispatcher / 线程池共用）：
 * 之前 ApiClient、DownloadManager、KuwoClient、QqClient、QqLogin、PlaybackController 各自 new 一个 OkHttpClient，
 * 带来 6 套连接池与 6 个 Dispatcher 线程池（内存、线程、耗电）。现在全部通过 [forApi] / [forDownload] / [forMedia] / [forQq] 派生的
 * newBuilder() 视图共享同一个连接池与 Dispatcher，仅按需覆盖超时 / CookieJar / 重定向。
 */
object Http {
    /** 基础实例：懒加载，首次用到网络时才创建（冷启动零开销） */
    val shared: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .dispatcher(Dispatcher().apply { maxRequests = 48; maxRequestsPerHost = 8 })
            .build()
    }

    /** 万象 API：短超时、整体调用上限 14s（避免慢请求长挂） */
    fun forApi(): OkHttpClient = shared.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(14, TimeUnit.SECONDS)
        .build()

    /** 下载：长读超时、跟随重定向 */
    fun forDownload(): OkHttpClient = shared.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /** 酷我旧接口（mobi.s）：短超时 */
    fun forKuwo(): OkHttpClient = shared.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    /** QQ 音乐接口 */
    fun forQq(): OkHttpClient = shared.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(16, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    /** QQ 扫码登录：不自动跟随重定向（手工处理 302 的 Location），长轮询读超时 40s */
    fun forQqLogin(cookies: CookieJar, longPoll: Boolean = false): OkHttpClient = shared.newBuilder()
        .cookieJar(cookies)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(if (longPoll) 40 else 15, TimeUnit.SECONDS)
        .callTimeout(if (longPoll) 45 else 25, TimeUnit.SECONDS)
        .build()

    /** 媒体播放：读超时长、跟随重定向（http → https 等） */
    fun forMedia(): OkHttpClient = shared.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}
