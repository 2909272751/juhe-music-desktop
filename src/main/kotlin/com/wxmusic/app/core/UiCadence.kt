package com.wxmusic.app.core

/**
 * 播放进度轮询（ticker）与动画节拍（纯逻辑，JVM 单测覆盖）。
 * 目标：只在「用户真的看得见进度条在动」时用 100ms，其余场景降频省电：
 * - 前台 + 沉浸播放页展开 + 播放中：100ms（进度条 / 歌词逐字顺滑）
 * - 前台 + 仅迷你条/列表可见 + 播放中：250ms
 * - 缓冲中：400ms
 * - 暂停：1000ms
 * - App 在后台（退到桌面/锁屏）：播放/缓冲 500ms 仅用于节流持久化，暂停 1500ms
 */
object UiCadence {
    const val PLAYING_EXPANDED_MS = 100L
    const val PLAYING_COLLAPSED_MS = 250L
    const val BUFFERING_MS = 400L
    const val PAUSED_MS = 1000L
    const val BACKGROUND_PLAYING_MS = 500L
    const val BACKGROUND_PAUSED_MS = 1500L

    fun tickDelayMs(playing: Boolean, buffering: Boolean, foregroundResumed: Boolean, nowPlayingExpanded: Boolean): Long {
        if (!foregroundResumed) return if (playing || buffering) BACKGROUND_PLAYING_MS else BACKGROUND_PAUSED_MS
        if (playing) return if (nowPlayingExpanded) PLAYING_EXPANDED_MS else PLAYING_COLLAPSED_MS
        if (buffering) return BUFFERING_MS
        return PAUSED_MS
    }

    /** 队列抽屉列表项唯一 key（位置 + song.key）：同 key 歌曲重复出现也不冲突（避免 LazyColumn 重复 key 异常） */
    fun queueItemKey(position: Int, songKey: String): String = "$position#$songKey"
}

/** 迷你播放条歌词行（v1.5.1 纯逻辑，JVM 单测覆盖）：播放中优先当前句 → 下一句 → 纯文本首句；未播放/无歌词返回 null（界面退回歌名/状态） */
object MiniLyric {
    fun pick(lines: List<String>, plain: String, lyricIndex: Int, isPlaying: Boolean): String? {
        if (!isPlaying) return null
        val idx = if (lines.isNotEmpty() && lyricIndex in lines.indices) lyricIndex else -1
        val cur = lines.getOrNull(idx)?.trim().orEmpty()
        if (cur.isNotEmpty()) return cur
        val next = lines.getOrNull(idx + 1)?.trim().orEmpty()
        if (next.isNotEmpty()) return next
        if (lines.isEmpty() && plain.isNotBlank()) return plain.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
        return null
    }
}
