package com.wxmusic.desktop

import com.wxmusic.app.data.MediaProxy
import com.wxmusic.app.player.VlcAudioEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 联网代理冒烟（只访问公开示例音频，不涉及任何 API Key/积分）：
 * 1) MediaProxy 拉取公网 MP3 / FLAC：完整 200、Range 206 字节一致、边播边缓存落盘、二次请求命中缓存
 * 2) VLC 引擎经代理播放公网 MP3：时长、播放、seek、暂停/继续、播完 endReached
 */
object ProxyNetTest {
    @JvmStatic
    fun main(args: Array<String>) = runBlocking {
        val home = File("build/net-home").apply { deleteRecursively(); mkdirs() }
        System.setProperty("wxmusic.home", home.absolutePath)
        System.setProperty("wxmusic.musicDir", File(home, "music").absolutePath)
        com.wxmusic.app.data.AppPaths.prepareProcessDirs()
        val proxy = MediaProxy()
        val ok = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
        var pass = true
        fun expect(name: String, cond: Boolean, extra: String = "") { println((if (cond) "  PASS " else "  FAIL ") + name + (if (extra.isNotBlank()) " · $extra" else "")); if (!cond) pass = false }

        // ---- 1) MP3 3 秒 ----
        val mp3 = "https://download.samplelib.com/mp3/sample-3s.mp3"
        val mp3Proxy = proxy.proxyUrl(mp3, quality = "320k", cacheKey = "net_mp3")
        val direct = ok.newCall(Request.Builder().url(mp3).build()).execute().use { it.body!!.bytes() }
        val full = ok.newCall(Request.Builder().url(mp3Proxy).build()).execute().use { r -> r.code to r.body!!.bytes() }
        expect("MP3 完整 200 且字节一致", full.first == 200 && full.second.contentEquals(direct), "len=${full.second.size}")
        delay(300)
        expect("MP3 完整下载后写入缓存", proxy.cachedBytes() >= direct.size.toLong(), "cached=${proxy.cachedBytes()}")
        val r1 = ok.newCall(Request.Builder().url(mp3Proxy).header("Range", "bytes=1000-1999").build()).execute().use { r -> Triple(r.code, r.body!!.bytes(), r.header("Content-Range")) }
        expect("MP3 Range 206 命中缓存且字节一致", r1.first == 206 && r1.second.contentEquals(direct.copyOfRange(1000, 2000)), "cr=${r1.third}")
        val r2 = ok.newCall(Request.Builder().url(mp3Proxy).header("Range", "bytes=1000-").build()).execute().use { r -> Triple(r.code, r.body!!.bytes(), r.header("Content-Range")) }
        expect("MP3 开区间 Range 206", r2.first == 206 && r2.second.size == direct.size - 1000 && r2.second.contentEquals(direct.copyOfRange(1000, direct.size)), "cr=${r2.third}")

        // ---- 2) FLAC（公网，~12MB，无缓存键 → 不落盘） ----
        val flac = "https://filesamples.com/samples/audio/flac/sample1.flac"
        val flacProxy = proxy.proxyUrl(flac, quality = "flac")
        val flacHead = ok.newCall(Request.Builder().url(flacProxy).header("Range", "bytes=0-4095").build()).execute().use { r -> r.code to r.body!!.bytes() }
        expect("FLAC Range 206 头部为 fLaC", flacHead.first == 206 && String(flacHead.second.copyOfRange(0, 4)) == "fLaC", "len=${flacHead.second.size}")

        // ---- 3) VLC 经代理播放公网 MP3 ----
        val engine = VlcAudioEngine()
        expect("VLC 引擎可用", engine.available)
        if (engine.available) {
            var playing = false; var ended = false; var err: String? = null; var dur = 0L
            engine.listener = object : com.wxmusic.app.player.AudioEngine.Listener {
                override fun onPlayingChanged(p: Boolean) { playing = p }
                override fun onBufferingChanged(b: Boolean) {}
                override fun onEndReached() { ended = true }
                override fun onError(codeName: String, httpCode: Int?, message: String) { err = "$codeName/$httpCode/$message" }
                override fun onDurationChanged(durationMs: Long) { if (durationMs > 0) dur = durationMs }
            }
            engine.play(mp3Proxy, 0, true)
            var waited = 0
            while ((!playing || dur <= 0) && waited < 15000) { delay(100); waited += 100 }
            expect("VLC 播放公网 MP3（经代理）", playing && dur in 1000..30000, "waited=${waited}ms dur=$dur err=$err")
            // 等位置真正推进后再 seek（网络流首帧可能还在缓冲）
            var w2 = 0
            while (engine.positionMs < 600 && w2 < 8000) { delay(100); w2 += 100; if (w2 % 1000 == 0) println("  [dbg] w2=$w2 pos=${engine.positionMs} playing=${engine.isPlaying} buffering=${engine.isBuffering} dur=${engine.durationMs} err=$err") }
            val target = (dur / 2).coerceAtLeast(1000)
            engine.seekTo(target)
            var pos = engine.positionMs
            var w3 = 0
            while (pos < target - 150 && w3 < 4000) { delay(100); w3 += 100; pos = engine.positionMs; if (pos < 200 && w3 == 1500) engine.seekTo(target) }
            expect("VLC seek 到 ${target}ms 附近", pos >= target - 150, "pos=$pos waited=${w2}+${w3}ms")
            engine.pause(); delay(300); val pPaused = engine.positionMs; delay(400)
            expect("VLC 暂停", !engine.isPlaying && kotlin.math.abs(engine.positionMs - pPaused) < 150, "pos=$pPaused")
            engine.resume(); delay(300)
            expect("VLC 继续播放", engine.isPlaying)
            waited = 0
            while (!ended && waited < 6000) { delay(100); waited += 100 }
            expect("VLC 播完触发 endReached", ended)
            engine.release()
        }
        proxy.shutdown()
        println(if (pass) "PROXY NET PASS" else "PROXY NET FAIL")
        Runtime.getRuntime().halt(if (pass) 0 else 1)
    }
}
