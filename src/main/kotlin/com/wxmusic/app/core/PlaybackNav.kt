package com.wxmusic.app.core

/**
 * 队列导航与「后续歌曲」纯逻辑（v2.2.1，JVM 单测覆盖）：
 * - 系统媒体卡/锁屏/流体云的上一首/下一首可用性（ExoPlayer 只持有 1 个 MediaItem，需按队列判断）；
 * - 自动补歌：当前曲目之后至少保留 [minUpcoming] 首，不足时计算需要补几首；
 * - 补歌去重：排除队列已有、本地文件与空标题。
 */
object PlaybackNav {

    /** 当前之后还有几首（不含当前）；index 非法时返回 0 */
    fun upcomingCount(queueSize: Int, index: Int): Int {
        if (queueSize <= 0 || index !in 0 until queueSize) return 0
        return (queueSize - index - 1).coerceAtLeast(0)
    }

    /** 为保证当前之后至少 [minUpcoming] 首，还需要补几首（0 = 不用补） */
    fun needUpcoming(queueSize: Int, index: Int, minUpcoming: Int = 2): Int {
        if (queueSize <= 0 || index !in 0 until queueSize) return 0
        return (minUpcoming.coerceAtLeast(0) - upcomingCount(queueSize, index)).coerceAtLeast(0)
    }

    /** 补歌候选过滤：排除队列已有 key、本地文件、空标题；保持原顺序 */
    fun dedupeUpcoming(existingKeys: Set<String>, candidates: List<Song>): List<Song> {
        val seen = HashSet<String>()
        return candidates.filter { s ->
            s.key.isNotBlank() && !s.isLocal && s.title.isNotBlank() &&
                s.key !in existingKeys && seen.add(s.key)
        }
    }

    /** 能否「下一首」（与 PlaybackController.next 的判定一致；单曲不置灰系统按钮） */
    fun canNext(queueSize: Int, index: Int, shuffle: Boolean, shuffleOrderSize: Int, shuffleCursor: Int): Boolean {
        if (queueSize <= 0 || index !in 0 until queueSize) return false
        // v2.2.3：单曲队列也允许「下一首」（重播当前曲），避免系统媒体卡把按钮置灰；真正补歌由智能续播决定
        if (queueSize == 1) return true
        return if (shuffle) shuffleOrderSize == queueSize && shuffleCursor + 1 < shuffleOrderSize else true
    }

    /** 能否「上一首」 */
    fun canPrevious(queueSize: Int, index: Int, shuffle: Boolean, shuffleOrderSize: Int, shuffleCursor: Int): Boolean {
        if (queueSize <= 0 || index !in 0 until queueSize) return false
        if (queueSize == 1) return true
        return if (shuffle) shuffleOrderSize == queueSize && shuffleCursor > 0 else true
    }
}
