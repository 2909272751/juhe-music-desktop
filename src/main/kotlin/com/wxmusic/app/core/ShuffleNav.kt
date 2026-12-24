package com.wxmusic.app.core

import kotlin.random.Random

/**
 * v2.2.25：随机播放序列导航的纯逻辑（JVM 单测覆盖）。
 *
 * 修复「随机播放走到一轮末尾时『下一首』变成重播当前曲」：
 * - 游标到末尾 → 以当前曲为首重开新一轮（其余重排），返回新一轮第 1 首（≠ 当前曲）；
 * - 序列长度与队列不一致（失同步）→ 先按当前曲重建再取下一首（不再返回 null 卡死）；
 * - size ≤ 1 → 只有 0 号可播（单曲重播由调用方决定）。
 */
object ShuffleNav {
    /** 洗牌步进结果：新的序列 / 新游标 / 目标下标 */
    data class Step(val order: List<Int>, val cursor: Int, val index: Int)

    /** Fisher–Yates 洗牌：返回 [first, 其余乱序] */
    fun shuffled(size: Int, first: Int, rnd: Random = Random.Default): List<Int> {
        if (size <= 0) return emptyList()
        val f = first.coerceIn(0, size - 1)
        val rest = (0 until size).filter { it != f }.toMutableList()
        for (i in rest.size - 1 downTo 1) {
            val j = rnd.nextInt(i + 1)
            val t = rest[i]; rest[i] = rest[j]; rest[j] = t
        }
        return listOf(f) + rest
    }

    private fun validOrder(size: Int, order: List<Int>): Boolean =
        order.size == size && order.distinct().size == size && order.all { it in 0 until size }

    /**
     * 下一首（SHUFFLE）：
     * - size <= 0 → null；size == 1 → 0；
     * - 序列失同步（长度/内容不合法）→ 以当前曲为首重建，取新一轮第 1 首；
     * - 游标在末尾（cur + 1 >= ord.size）→ 以当前曲为首重开新一轮，取第 1 首（≠ 当前曲）；
     * - 否则前进一格。
     */
    fun next(size: Int, currentIndex: Int, order: List<Int>, cursor: Int, rnd: Random = Random.Default): Step? {
        if (size <= 0) return null
        if (size == 1) return Step(listOf(0), 0, 0)
        val cur = currentIndex.coerceIn(0, size - 1)
        if (!validOrder(size, order) || cursor < 0 || cursor >= order.size || order[cursor] != cur) {
            // 序列失同步 / 游标与当前曲不对应 → 以当前曲为首重建，取新一轮第 1 首
            val o = shuffled(size, cur, rnd)
            return Step(o, 1, o[1])
        }
        if (cursor + 1 < order.size) {
            return Step(order, cursor + 1, order[cursor + 1])
        }
        // 一轮放完：开新一轮（当前曲在首位，其余重排），取新的第 1 首（必然 != 当前曲）
        val o = shuffled(size, cur, rnd)
        return Step(o, 1, o[1])
    }

    /**
     * 上一首（SHUFFLE）：游标 > 0 → 回退一格；游标在开头 / 序列失同步 → 重建（以当前曲为首）并停在当前曲（重播）。
     */
    fun prev(size: Int, currentIndex: Int, order: List<Int>, cursor: Int, rnd: Random = Random.Default): Step? {
        if (size <= 0) return null
        if (size == 1) return Step(listOf(0), 0, 0)
        val cur = currentIndex.coerceIn(0, size - 1)
        if (!validOrder(size, order) || cursor < 0 || cursor >= order.size || order[cursor] != cur) {
            val o = shuffled(size, cur, rnd)
            return Step(o, 0, cur)
        }
        if (cursor > 0) {
            val c = cursor - 1
            return Step(order, c, order[c])
        }
        return Step(order, 0, cur)
    }
}
