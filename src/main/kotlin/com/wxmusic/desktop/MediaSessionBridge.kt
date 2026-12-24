package com.wxmusic.desktop

import com.wxmusic.app.WxApp
import com.wxmusic.app.core.PlayMode
import com.wxmusic.app.core.Song
import com.wxmusic.app.player.PlaybackController
import com.wxmusic.app.ui.CoverLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Windows 系统媒体会话（SMTC）桥：
 * - 启动同目录下的 `JuheMusic.Media.exe`（.NET Framework 4.8 助手，Windows 10/11 自带运行时；找不到则静默降级）
 * - Java → 助手（stdin）：META / STATUS / POS / CAPS / SHUFFLE / REPEAT / ENABLE / QUIT
 * - 助手 → Java（stdout）：READY / BUTTON <Play|Pause|Next|Previous|Stop> / SEEK <ms> / SHUFFLE_REQ / REPEAT_REQ / ERROR
 * 作用：Windows 11 媒体弹层（锁屏/音量浮层）的媒体卡（封面/标题/歌手/进度/播放暂停/上下首/拖动 seek）与键盘硬件媒体键。
 */
class MediaSessionBridge(
    private val app: WxApp,
    private val onShowWindow: () -> Unit = {}
) : PlaybackController.SessionHook {
    companion object {
        private fun b64(s: String): String = Base64.getEncoder().encodeToString(s.toByteArray(StandardCharsets.UTF_8))

        /** 查找媒体助手 exe：-Dwxmusic.mediaSession.exe > 程序目录/helper/app 目录 > 开发目录 */
        fun locateHelper(): File? {
            val candidates = ArrayList<File>()
            System.getProperty("wxmusic.mediaSession.exe")?.takeIf { it.isNotBlank() }?.let { candidates += File(it) }
            val cwd = File(System.getProperty("user.dir", ".")).absoluteFile
            var p: File? = cwd
            repeat(3) {
                if (p != null) {
                    candidates += File(p, "JuheMusic.Media.exe")
                    candidates += File(p, "helper/JuheMusic.Media.exe")
                    candidates += File(p, "media-helper/bin/Release/net48/JuheMusic.Media.exe")
                    p = p.parentFile
                }
            }
            runCatching {
                val codeSource = File(MediaSessionBridge::class.java.protectionDomain.codeSource.location.toURI())
                val dir = if (codeSource.isFile) codeSource.parentFile else codeSource
                for (d in listOf(dir, dir.parentFile)) {
                    if (d == null) continue
                    candidates += File(d, "JuheMusic.Media.exe")
                    candidates += File(d, "helper/JuheMusic.Media.exe")
                }
            }
            return candidates.firstOrNull { it.isFile }
        }
    }

    private var proc: Process? = null
    private var writer: BufferedWriter? = null
    private var readerJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    @Volatile private var ready = false
    @Volatile var available: Boolean = false
        private set
    private var tickJob: Job? = null
    private var lastPosSentAt = 0L
    private var lastStatus: String? = null

    fun start() {
        if (!started.compareAndSet(false, true)) return
        val exe = locateHelper()
        if (exe == null) {
            System.err.println("[MediaSession] helper not found, SMTC disabled")
            return
        }
        runCatching {
            val pb = ProcessBuilder(exe.absolutePath)
            pb.directory(exe.parentFile)
            pb.redirectErrorStream(false)
            val p = pb.start()
            proc = p
            writer = BufferedWriter(OutputStreamWriter(p.outputStream, StandardCharsets.UTF_8))
            readerJob = scope.launch {
                runCatching {
                    val reader = BufferedReader(InputStreamReader(p.inputStream, StandardCharsets.UTF_8))
                    while (isActive) {
                        val line = reader.readLine() ?: break
                        handleEvent(line)
                    }
                }.onFailure { System.err.println("[MediaSession] reader stopped: ${it.message}") }
                available = false
            }
            tickJob = scope.launch {
                while (isActive) {
                    delay(1000)
                    if (available) sendPosition(force = false)
                }
            }
            app.playback.sessionHook = this
        }.onFailure { System.err.println("[MediaSession] start failed: $it") }
    }

    fun shutdown() {
        runCatching { send("QUIT") }
        tickJob?.cancel()
        readerJob?.cancel()
        runCatching { writer?.close() }
        runCatching { proc?.destroy() }
        proc = null
        writer = null
        if (app.playback.sessionHook === this) app.playback.sessionHook = null
    }

    // ---------------------------------------------------------------- outbound

    private fun send(line: String) {
        val w = writer ?: return
        runCatching {
            synchronized(this) { w.write(line); w.newLine(); w.flush() }
        }
    }

    private fun coverPathFor(song: Song): String {
        return runCatching {
            val f = CoverLoader.coverFile(song)
            if (f.exists() && f.length() > 0) f.absolutePath else ""
        }.getOrDefault("")
    }

    private fun sendMeta(song: Song) {
        // 封面先在 IO 线程准备好（CoverLoader 会把远程封面落盘缓存），再发给助手
        scope.launch {
            val f = runCatching { CoverLoader.load(song.artwork, CoverLoader.coverFile(song), 320) }.getOrNull()
            val path = if (f != null) coverPathFor(song) else ""
            send("META\t${b64(song.title)}\t${b64(song.artist)}\t${b64(song.album)}\t$path")
        }
    }

    private fun sendStatus(playing: Boolean) {
        val st = when {
            app.playback.current.value == null -> "closed"
            playing -> "playing"
            else -> "paused"
        }
        if (st != lastStatus) {
            lastStatus = st
            send("STATUS\t$st")
        }
    }

    private fun sendPosition(force: Boolean) {
        val pb = app.playback
        val dur = pb.durationMs.value
        val pos = pb.positionMs.value
        if (dur <= 0 && pos <= 0 && !force) return
        val now = System.currentTimeMillis()
        if (!force && now - lastPosSentAt < 900) return
        lastPosSentAt = now
        send("POS\t$pos\t$dur")
    }

    private fun sendCapsAndMode() {
        val pb = app.playback
        val canNext = pb.queue.value.size > 1
        send("CAPS\t1\t1\t${if (canNext) 1 else 0}\t${if (canNext) 1 else 0}")
        val mode = pb.playMode.value
        send("SHUFFLE\t${if (mode == PlayMode.SHUFFLE) 1 else 0}")
        send("REPEAT\t${if (mode == PlayMode.REPEAT_ONE) "track" else "list"}")
    }

    // ---------------------------------------------------------------- session hook

    override fun onSongChanged(song: Song) {
        sendMeta(song)
        sendCapsAndMode()
        sendStatus(app.playback.isPlaying.value)
        sendPosition(force = true)
    }

    override fun onPlaybackState(playing: Boolean) {
        sendStatus(playing)
        sendPosition(force = true)
    }

    override fun onSeek(ms: Long) {
        sendPosition(force = true)
    }

    override fun onLyricLoaded() {}

    // ---------------------------------------------------------------- inbound

    private fun handleEvent(line: String) {
        val parts = line.split('\t')
        if (System.getProperty("wxmusic.debug.mediaSession") != null) System.err.println("[MediaSession] <- $line")
        when (parts[0]) {
            "READY" -> {
                ready = true
                available = true
                System.err.println("[MediaSession] SMTC ready")
                sendCapsAndMode()
                val cur = app.playback.current.value
                if (cur != null) onSongChanged(cur) else sendStatus(false)
            }
            "BUTTON" -> {
                val action = parts.getOrNull(1) ?: return
                when (action) {
                    "Play" -> app.playback.play()
                    "Pause" -> app.playback.pause()
                    "Next" -> { val ok = app.playback.next(); System.err.println("[MediaSession] next()=$ok q=${app.playback.queue.value.size} idx=${app.playback.index.value}") }
                    "Previous" -> { app.playback.previous(restartIfLong = false); System.err.println("[MediaSession] previous(restartIfLong=false) q=${app.playback.queue.value.size} idx=${app.playback.index.value}") }
                    "Stop" -> app.playback.pause()
                }
            }
            "SEEK" -> {
                val ms = parts.getOrNull(1)?.toLongOrNull() ?: return
                app.playback.seekTo(ms)
            }
            "SHUFFLE_REQ" -> {
                val on = parts.getOrNull(1) == "1"
                app.playback.setPlayMode(if (on) PlayMode.SHUFFLE else PlayMode.ORDER)
                sendCapsAndMode()
            }
            "REPEAT_REQ" -> {
                val mode = parts.getOrNull(1)?.toIntOrNull() ?: 0
                app.playback.setPlayMode(when (mode) { 1 -> PlayMode.REPEAT_ONE; else -> PlayMode.ORDER })
                sendCapsAndMode()
            }
            "ERROR" -> System.err.println("[MediaSession] helper error: ${parts.getOrNull(1)}")
        }
    }
}
