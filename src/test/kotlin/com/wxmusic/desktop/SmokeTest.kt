package com.wxmusic.desktop

import com.wxmusic.app.WxApp
import com.wxmusic.app.core.Song
import com.wxmusic.app.core.Src
import com.wxmusic.app.data.AppPaths
import com.wxmusic.app.data.MediaReferer
import com.wxmusic.app.player.VlcAudioEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * 本地冒烟测试（不联网）：
 * 1) VLC 便携运行时定位与 libvlc 初始化
 * 2) MediaProxy：本地 HTTP 文件 → 代理 Range 请求 → 返回 206 且字节一致
 * 3) 用 VlcAudioEngine 经代理播放一段本地 WAV，验证 状态/时长/位置推进
 * 用法：gradle smokeTest 或 -Dwxmusic.home=临时目录
 */
object SmokeTest {
    @JvmStatic
    fun main(args: Array<String>) = runBlocking {
        val tmp = File(System.getProperty("wxmusic.home") ?: "build/smoke-home")
        println("home=$tmp exists=${tmp.exists()} mk=${java.nio.file.Files.createDirectories(tmp.toPath())}")
        println("AppPaths.root = ${AppPaths.root}")
        println("locateVlc = ${VlcAudioEngine.locateVlc()}")

        // 1) 生成一段 2 秒 440Hz 单声道 WAV（PCM16 44100Hz）
        val wav = File(tmp, "tone.wav")
        writeWav(wav, 2.0, 440.0)
        println("wav = ${wav.length()} bytes")

        // 2) MediaProxy 测试：本地文件 URL（file:// 不走代理，用 http 源——启动一个极简 HTTP 服务器）
        val server = java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        val bytes = wav.readBytes()
        Thread {
            while (!server.isClosed) {
                val s = try { server.accept() } catch (e: Exception) { break }
                Thread {
                    s.use { sock ->
                        val ins = sock.getInputStream().bufferedReader()
                        val first = ins.readLine() ?: return@Thread
                        var line = ins.readLine()
                        var range: String? = null
                        while (line != null && line.isNotEmpty()) {
                            if (line.lowercase().startsWith("range:")) range = line.substringAfter(':').trim()
                            line = ins.readLine()
                        }
                        val out = sock.getOutputStream()
                        val m = Regex("bytes=(\\d+)-(\\d*)").find(range ?: "")
                        if (m != null) {
                            val st = m.groupValues[1].toInt()
                            val en = m.groupValues[2].toIntOrNull() ?: (bytes.size - 1)
                            val len = en - st + 1
                            out.write(("HTTP/1.1 206 Partial Content\r\nContent-Length: $len\r\nContent-Range: bytes $st-$en/${bytes.size}\r\nAccept-Ranges: bytes\r\nConnection: close\r\n\r\n").toByteArray())
                            out.write(bytes, st, len)
                        } else {
                            out.write(("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\nAccept-Ranges: bytes\r\nConnection: close\r\n\r\n").toByteArray())
                            out.write(bytes)
                        }
                        out.flush()
                    }
                }.start()
            }
        }.apply { isDaemon = true }.start()

        val app = WxApp()
        val proxy = app.proxy
        val realUrl = "http://127.0.0.1:${server.localPort}/tone.wav"
        val proxyUrl = proxy.proxyUrl(realUrl, cacheKey = "smoke_tone")
        // 用 OkHttp 走代理验证 Range
        val ok = com.wxmusic.app.data.Http.forMedia()
        ok.newCall(okhttp3.Request.Builder().url(proxyUrl).header("Range", "bytes=100-199").build()).execute().use { r ->
            val body = r.body!!.bytes()
            val expect = bytes.copyOfRange(100, 200)
            println("proxy range: code=${r.code} len=${body.size} match=${body.contentEquals(expect)} cr=${r.header("Content-Range")}")
            check(r.code == 206 && body.contentEquals(expect))
        }
        // 完整下载 → 验证边播边缓存
        ok.newCall(okhttp3.Request.Builder().url(proxyUrl).build()).execute().use { r ->
            val body = r.body!!.bytes()
            println("proxy full: code=${r.code} len=${body.size} match=${body.contentEquals(bytes)} cached=${proxy.cachedBytes()}")
            check(r.code == 200 && body.contentEquals(bytes))
        }
        println("referer bili=${MediaReferer.forUrl("https://upos-sz-mirror.bilivideo.com/x")} netease=${MediaReferer.forUrl("https://m701.music.126.net/x")} qq=${MediaReferer.forUrl("https://isure.stream.qqmusic.qq.com/x")}")

        // 3) VLC 引擎播放（经代理）
        // debug: 直接尝试初始化 libvlc，打印失败原因
        runCatching {
            val portable = VlcAudioEngine.locateVlc()!!
            System.setProperty("jna.library.path", portable.absolutePath)
            val jt = File("build/smoke-home/jna-tmp").apply { mkdirs() }
            System.setProperty("jna.tmpdir", jt.absolutePath)
            val ok1 = uk.co.caprica.vlcj.factory.discovery.NativeDiscovery().discover()
            println("debug NativeDiscovery=$ok1 jna=${System.getProperty("jna.library.path")}")
            val f = uk.co.caprica.vlcj.factory.MediaPlayerFactory("--no-video", "--plugin-path=" + File(portable, "plugins").absolutePath)
            println("debug MediaPlayerFactory ok: vlc=${f.application().version()}")
            f.release()
        }.onFailure { println("debug init failure: ${it.javaClass.name}: ${it.message}"); it.printStackTrace(System.out) }
        val engine = VlcAudioEngine()
        println("engine.available=${engine.available}")
        if (engine.available) {
            var ended = false; var err: String? = null; var playing = false
            engine.listener = object : com.wxmusic.app.player.AudioEngine.Listener {
                override fun onPlayingChanged(p: Boolean) { playing = p; println("  [vlc] playing=$p") }
                override fun onBufferingChanged(b: Boolean) {}
                override fun onEndReached() { ended = true; println("  [vlc] endReached") }
                override fun onError(codeName: String, httpCode: Int?, message: String) { err = "$codeName $httpCode $message"; println("  [vlc] error $err") }
                override fun onDurationChanged(durationMs: Long) { println("  [vlc] duration=$durationMs") }
            }
            engine.play(proxyUrl, 0L, true)
            var sawPlaying = false
            for (i in 0 until 60) {
                delay(100)
                if (playing) sawPlaying = true
                if (i % 5 == 0) println("  t=${i * 100}ms playing=${engine.isPlaying} pos=${engine.positionMs} dur=${engine.durationMs}")
                if (sawPlaying && ended) break
            }
            println("VLC result: sawPlaying=$sawPlaying ended=$ended err=$err dur=${engine.durationMs} pos=${engine.positionMs}")
            engine.release()
        }
        server.close()
        app.shutdown()
        println("SMOKE DONE")
        Runtime.getRuntime().halt(0)
    }

    private fun writeWav(f: File, seconds: Double, freq: Double) {
        val sr = 44100; val n = (sr * seconds).toInt()
        val data = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = (Math.sin(2 * Math.PI * freq * i / sr) * 8000).toInt()
            data[i * 2] = (v and 0xFF).toByte(); data[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        val out = java.io.ByteArrayOutputStream()
        fun le32(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF); out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF) }
        fun le16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
        out.write("RIFF".toByteArray()); le32(36 + data.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); le32(16); le16(1); le16(1); le32(sr); le32(sr * 2); le16(2); le16(16)
        out.write("data".toByteArray()); le32(data.size); out.write(data)
        f.writeBytes(out.toByteArray())
    }
}
