package com.wxmusic.app.player

/**
 * 音频引擎抽象（桌面端 PlaybackController 只依赖此接口）：
 * - 桌面实现见 [VlcAudioEngine]（VLCJ / libvlc 直链播放）
 * - 测试可用假实现
 * 位置 / 时长 / 缓冲用轮询读取（100–250ms），状态变化通过回调通知。
 */
interface AudioEngine {
    interface Listener {
        fun onPlayingChanged(playing: Boolean) {}
        fun onBufferingChanged(buffering: Boolean) {}
        fun onEndReached() {}
        /** 播放出错：codeName 便于 UI 归类（NETWORK / TIMEOUT / HTTP_403 / DECODE …） */
        fun onError(codeName: String, httpCode: Int?, message: String) {}
        /** 已拿到时长（毫秒；0 未知） */
        fun onDurationChanged(durationMs: Long) {}
    }

    var listener: Listener?

    /** 是否已准备好可播放（libvlc 可用） */
    val available: Boolean
    val isPlaying: Boolean
    val isBuffering: Boolean
    /** 当前播放位置（毫秒） */
    val positionMs: Long
    val durationMs: Long
    /** 已缓冲/已下载进度（毫秒；libvlc 只给比例时按 duration 换算；未知为 0） */
    val bufferedMs: Long
    var volume: Float     // 0..1
    var speed: Float      // 0.5..2

    /** 载入并播放一个地址（http/https/file），从 startAtMs 起播；autoPlay=false 只准备不播放 */
    fun play(uri: String, startAtMs: Long = 0L, autoPlay: Boolean = true)
    fun pause()
    fun resume()
    fun stop()
    fun seekTo(ms: Long)
    /** 用户强制重试（如网络错误后）：对当前地址重新播放 */
    fun release()
}
