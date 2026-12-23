package com.wxmusic.app.player

import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.base.State
import uk.co.caprica.vlcj.player.component.AudioPlayerComponent
import java.io.File

/**
 * 桌面端音频引擎：VLCJ（libvlc 3.0.21 便携版，位于 <项目>/runtime/vlc-3.0.21 或系统已装 VLC）。
 * - 用 AudioPlayerComponent（纯音频、无窗口、无画面组件）只出声；
 * - 所有 libvlc 调用都切到 AWT EDT（SwingUtilities.isEventDispatchThread）；
 * - 状态/位置/时长由 PlaybackController 的 ticker 轮询，事件回调转发给 Listener。
 */
class VlcAudioEngine : AudioEngine {
    companion object {
        /** 定位便携版 VLC 目录（libvlc.dll 所在目录） */
        fun locateVlc(): File? {
            val candidates = ArrayList<File>()
            System.getProperty("wxmusic.vlc")?.takeIf { it.isNotBlank() }?.let { candidates += File(it) }
            val cwd = File(System.getProperty("user.dir", "."))
            var p: File? = cwd.absoluteFile
            repeat(4) {
                if (p != null) {
                    runCatching { File(p, "runtime").listFiles()?.filter { it.isDirectory && it.name.startsWith("vlc") }?.sortedByDescending { it.name }?.let { candidates += it } }
                    p = p.parentFile
                }
            }
            runCatching {
                val codeSource = File(VlcAudioEngine::class.java.protectionDomain.codeSource.location.toURI())
                val dir = if (codeSource.isFile) codeSource.parentFile else codeSource
                candidates += dir
                // 打包后的 app-image：<app>/app/<jar>，VLC 放在 <app>/vlc-3.0.21 或 <app>/runtime/vlc-3.0.21
                for (d in listOf(dir, dir.parentFile, dir.parentFile?.parentFile)) {
                    if (d == null || !d.isDirectory) continue
                    runCatching { d.listFiles()?.filter { it.isDirectory && it.name.startsWith("vlc") }?.sortedByDescending { it.name }?.forEach { candidates += it } }
                    runCatching { File(d, "runtime").listFiles()?.filter { it.isDirectory && it.name.startsWith("vlc") }?.sortedByDescending { it.name }?.forEach { candidates += it } }
                }
            }
            return candidates.firstOrNull { File(it, "libvlc.dll").exists() || File(it, "libvlc.so").exists() || File(it, "libvlc.dylib").exists() }
        }
    }

    override var listener: AudioEngine.Listener? = null
    private var component: AudioPlayerComponent? = null
    private var player: MediaPlayer? = null
    override var available: Boolean = false
        private set
    private var currentUri: String = ""
    private var pendingStartMs: Long = 0L
    private var pendingAutoPlay: Boolean = true
    private var endFired = false
    @Volatile private var wantPlaying = false
    @Volatile private var vlcError = false

    init {
        runCatching { initVlc() }.onFailure { available = false }
    }

    private fun initVlc() {
        // JNA 会把 jnidispatch.dll 解压到 jna.tmpdir：默认 java.io.tmpdir 在中文路径/受限目录下可能「拒绝访问」，固定到 ASCII 可写目录
        runCatching {
            val jnaTmp = File(com.wxmusic.app.data.AppPaths.root, "jna-tmp").apply { mkdirs() }
            if (System.getProperty("jna.tmpdir").isNullOrBlank()) System.setProperty("jna.tmpdir", jnaTmp.absolutePath)
        }
        val portable = locateVlc()
        if (portable != null) {
            // 让 JNA 在便携版目录里找 libvlc.dll（NativeDiscovery 也会看 jna.library.path / VLC_HOME）
            System.setProperty("jna.library.path", portable.absolutePath + File.pathSeparator + (System.getProperty("jna.library.path") ?: ""))
            runCatching { NativeDiscovery().discover() }
        } else {
            runCatching { NativeDiscovery().discover() }
        }
        val args = ArrayList<String>(listOf(
            "--no-video", "--no-video-title-show", "--quiet", "--no-osd", "--no-stats", "--no-snapshot-preview",
            "--no-sub-autodetect-file", "--no-metadata-network-access", "--intf=dummy", "--no-lua", "--no-plugins-cache",
            "--network-caching=1500", "--file-caching=1500"
        ))
        val comp = AudioPlayerComponent(MediaPlayerFactory(*args.toTypedArray()))
        component = comp
        val mp = comp.mediaPlayer()
        player = mp
        mp.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer: MediaPlayer) { vlcError = false; listener?.onPlayingChanged(true) }
            override fun paused(mediaPlayer: MediaPlayer) { listener?.onPlayingChanged(false) }
            override fun stopped(mediaPlayer: MediaPlayer) { listener?.onPlayingChanged(false) }
            override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) {
                listener?.onBufferingChanged(newCache < 99.5f && wantPlaying)
            }
            override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) {
                if (newLength > 0) listener?.onDurationChanged(newLength)
            }
            override fun finished(mediaPlayer: MediaPlayer) {
                listener?.onPlayingChanged(false)
                if (!endFired) { endFired = true; listener?.onEndReached() }
            }
            override fun error(mediaPlayer: MediaPlayer) {
                vlcError = true
                listener?.onError(lastHttpError ?: "VLC_ERROR", lastHttpStatus, "libvlc 播放出错")
            }
            override fun mediaChanged(mediaPlayer: MediaPlayer, mediaRef: uk.co.caprica.vlcj.media.MediaRef) {
                vlcError = false
            }
        })
        available = true
    }

    @Volatile private var lastHttpError: String? = null
    @Volatile private var lastHttpStatus: Int? = null

    private fun onEdt(block: () -> Unit) {
        if (javax.swing.SwingUtilities.isEventDispatchThread()) runCatching(block)
        else javax.swing.SwingUtilities.invokeLater { runCatching(block) }
    }

    override val isPlaying: Boolean get() = player?.status()?.isPlaying ?: false
    override val isBuffering: Boolean get() = runCatching { player?.status()?.state() == State.BUFFERING }.getOrDefault(false)
    override val positionMs: Long get() = runCatching { (player?.status()?.time() ?: 0L).coerceAtLeast(0L) }.getOrDefault(0L)
    override val durationMs: Long get() = runCatching { (player?.status()?.length() ?: 0L).coerceAtLeast(0L) }.getOrDefault(0L)
    override val bufferedMs: Long get() = 0L

    override var volume: Float = 1f
        set(value) {
            field = value.coerceIn(0f, 1f)
            onEdt { player?.audio()?.setVolume((field * 100).toInt().coerceIn(0, 100)) }
        }

    override var speed: Float = 1f
        set(value) {
            field = value.coerceIn(0.5f, 2f)
            onEdt { player?.controls()?.setRate(field) }
        }

    override fun play(uri: String, startAtMs: Long, autoPlay: Boolean) {
        if (!available) { listener?.onError("VLC_UNAVAILABLE", null, "未找到 VLC 运行库（runtime/vlc-3.0.21）"); return }
        currentUri = uri
        pendingStartMs = startAtMs.coerceAtLeast(0L)
        pendingAutoPlay = autoPlay
        wantPlaying = autoPlay
        endFired = false
        vlcError = false
        onEdt {
            val mp = player ?: return@onEdt
            val opts = ArrayList<String>()
            // 起始位置：libvlc 的 :start-time 单位为秒（浮点）
            if (pendingStartMs > 0) opts += ":start-time=${pendingStartMs / 1000.0}"
            runCatching { mp.audio().setVolume((volume * 100).toInt().coerceIn(0, 100)) }
            runCatching { mp.media().play(uri, *opts.toTypedArray()) }
            runCatching { mp.controls().setRate(speed) }
            if (!pendingAutoPlay) {
                javax.swing.Timer(600) { if (!wantPlaying) runCatching { mp.controls().pause() } }.apply { isRepeats = false; start() }
            }
        }
    }

    override fun pause() { wantPlaying = false; onEdt { runCatching { player?.controls()?.setPause(true) } } }
    override fun resume() { wantPlaying = true; onEdt { runCatching { player?.controls()?.setPause(false) } } }
    override fun stop() {
        wantPlaying = false; endFired = true
        onEdt { runCatching { player?.controls()?.stop() } }
    }

    override fun seekTo(ms: Long) {
        val t = ms.coerceAtLeast(0L)
        onEdt { runCatching { player?.controls()?.setTime(t) } }
    }

    override fun release() {
        onEdt {
            runCatching { player?.controls()?.stop() }
            runCatching { component?.release() }
        }
        available = false
    }
}
