package com.wxmusic.app.core

import kotlinx.serialization.Serializable

/**
 * 断点续播快照（纯数据，可序列化；JVM 单测覆盖边界逻辑）：
 * 记住上次播放到哪 —— 当前歌曲（完整 Song）、队列与索引、播放模式、播放位置/总时长、是否本地文件、更新时间。
 */
@Serializable
data class PlaybackSnapshot(
    val song: Song? = null,
    val queue: List<Song> = emptyList(),
    val index: Int = -1,
    val mode: String = PlayMode.ORDER.name,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val local: Boolean = false,
    val updatedAt: Long = 0L,
    /** 上次解析到的实际音质/大小（重启后界面仍可显示「FLAC · 无损 · 34 MB」并标记为上次结果） */
    val resolvedInfo: ResolvedUrl? = null
) {
    val isEmpty: Boolean get() = song == null
}

/** 断点续播的边界逻辑（不依赖 Android，便于 JVM 单测） */
object PlaybackRestore {
    /** 小于该位置视为「从头开始」（没必要续播） */
    const val MIN_RESUME_MS = 3_000L
    /** 距结尾不足该值视为「上次已播完」→ 不续播旧位置 */
    const val END_GUARD_MS = 2_000L
    /** 位置持久化节流间隔 */
    const val SAVE_INTERVAL_MS = 5_000L
    /** 队列最多持久化的条目数（避免文件过大） */
    const val MAX_QUEUE = 200

    /** 队列长度上限：保留当前索引附近的一段，保证索引仍指向同一首歌 */
    fun trimQueue(queue: List<Song>, index: Int, max: Int = MAX_QUEUE): Pair<List<Song>, Int> {
        if (queue.size <= max || max <= 0) return queue to index
        val half = max / 2
        val start = (index - half).coerceIn(0, queue.size - max)
        return queue.subList(start, start + max).toList() to (index - start)
    }

    /** 生成待保存快照（音乐结束/停止时返回 null 表示清空记录） */
    fun snapshot(queue: List<Song>, index: Int, mode: PlayMode, positionMs: Long, durationMs: Long, local: Boolean, now: Long, resolved: ResolvedUrl? = null): PlaybackSnapshot? {
        val song = queue.getOrNull(index) ?: return null
        val (q, i) = trimQueue(queue, index)
        // 不把带 ekey 的加密流信息写进磁盘快照之外的字段：ResolvedUrl 为明文 url/ekey 仅本机私有文件使用（已随播放缓存，重启后需重新解析拿新 ekey）
        return PlaybackSnapshot(song = song, queue = q, index = i, mode = mode.name, positionMs = positionMs.coerceAtLeast(0L), durationMs = durationMs.coerceAtLeast(0L), local = local, updatedAt = now,
            resolvedInfo = resolved?.let { r -> r.copy(ekey = "") })
    }

    /**
     * 恢复时校验/修补快照：索引越界则按当前歌在队列里找回，找不到则只保留当前歌（队列=[song]）。
     * 返回 null 表示没有可恢复内容。
     */
    fun sanitize(s: PlaybackSnapshot?): PlaybackSnapshot? {
        val song = s?.song ?: return null
        val q = s.queue
        var idx = s.index
        if (q.isEmpty() || idx !in q.indices || q[idx].key != song.key) {
            idx = q.indexOfFirst { it.key == song.key }
            if (idx < 0) return s.copy(queue = listOf(song), index = 0)
        }
        return s.copy(index = idx)
    }

    /**
     * 恢复后点击播放时的起始位置（毫秒）：
     * - 上次已播完（position ≥ 时长 − 2s）或时长为 0 且位置异常 → 0（从头 / 由调用方决定下一首）
     * - 位置 < 3 秒 → 0
     * - 其余 → 续播位置（不超过时长）
     */
    fun resumePosition(positionMs: Long, durationMs: Long): Long {
        if (positionMs < MIN_RESUME_MS) return 0L
        if (durationMs > 0) {
            if (positionMs >= durationMs - END_GUARD_MS) return 0L
            return positionMs.coerceAtMost(durationMs)
        }
        return positionMs
    }

    /** 上次是否已播完（用于决定恢复后从头还是续播） */
    fun wasFinished(positionMs: Long, durationMs: Long): Boolean = durationMs > 0 && positionMs >= durationMs - END_GUARD_MS && positionMs >= MIN_RESUME_MS

    /** 是否到该写入磁盘的时间（节流：普通进度更新每 5 秒最多一次；important=true 的事件如暂停/切歌/退后台立即写） */
    fun shouldSave(now: Long, lastSave: Long, important: Boolean): Boolean = important || now - lastSave >= SAVE_INTERVAL_MS

    /** 根据快照总时长（优先快照里记录的时长，否则用歌曲声明时长） */
    fun totalDurationMs(s: PlaybackSnapshot): Long = when {
        s.durationMs > 0 -> s.durationMs
        s.song != null && s.song.duration > 0 -> s.song.duration * 1000L
        else -> 0L
    }

    fun parseMode(name: String): PlayMode = runCatching { PlayMode.valueOf(name) }.getOrDefault(PlayMode.ORDER)
}
