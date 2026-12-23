package com.wxmusic.app.core

import kotlin.math.abs

/**
 * 垂直列表的 rubber-band 拉扯（stretch overscroll）纯数值逻辑（v2.0.2，JVM 单测覆盖）：
 * 与横向 Pager 到边界的「微光 + 轻触觉」同一套物理手感：越拉越难、到极限有触觉，松手弹簧回弹。
 * - 拖动 Δ（px）→ 拉伸量 stretch = clamp(stretch + Δ * gain / (1 + |stretch| / maxPx), -maxPx, maxPx)：
 *   阻力随拉伸量增大（阻尼式 rubber-band），最大拉伸 maxPx（默认 72dp 对应像素）。
 * - 视觉派生：容器 translationY = stretch * 0.5，scaleY = 1 + |stretch| / heightPx（上限 +6%），
 *   边缘高光 alpha = |stretch| / maxPx * 0.08（与 Pager 边缘 8% 白微光一致）。
 * - 松手回弹：临界阻尼 spring(dampingRatio 0.95f)，返回 0。
 */
object StretchOverscroll {
    /** 最大拉伸（dp 值，实际像素由调用方按 density 换算） */
    const val MAX_DP = 72f
    const val GAIN = 0.50f
    const val TRANSLATION_FACTOR = 0.5f
    const val MAX_SCALE_ADD = 0.06f
    const val EDGE_GLOW_ALPHA = 0.08f
    const val HAPTIC_TRIGGER_RATIO = 0.92f

    fun maxPx(density: Float): Float = MAX_DP * density.coerceAtLeast(1f)

    /** 累计拉伸：Δ 为手指位移（正=向下拉顶部 / 向上推底部由调用方取符号），max 为最大像素 */
    fun accumulate(stretch: Float, deltaPx: Float, max: Float): Float {
        if (deltaPx == 0f || deltaPx.isNaN()) return clamp(stretch, max)
        val m = max.coerceAtLeast(1f)
        val cur = clamp(stretch, max)
        val next = cur + deltaPx * GAIN / (1f + abs(cur) / m)
        return clamp(next, m)
    }

    fun clamp(stretch: Float, max: Float): Float = if (stretch.isNaN()) 0f else stretch.coerceIn(-max.coerceAtLeast(1f), max.coerceAtLeast(1f))

    fun translationY(stretch: Float): Float = stretch * TRANSLATION_FACTOR

    fun scaleY(stretch: Float, max: Float, heightPx: Float): Float {
        if (heightPx <= 0f) return 1f
        val ratio = abs(clamp(stretch, max)) / max.coerceAtLeast(1f)
        return 1f + ratio * MAX_SCALE_ADD
    }

    fun edgeGlowAlpha(stretch: Float, max: Float): Float = (abs(clamp(stretch, max)) / max.coerceAtLeast(1f)) * EDGE_GLOW_ALPHA

    /** 是否刚越过触觉阈值（用于「到极限时一次轻触觉」：由未达阈值 → 达到阈值 的那一步返回 true） */
    fun crossedHaptic(prevAbs: Float, nowAbs: Float, max: Float): Boolean {
        val m = max.coerceAtLeast(1f)
        return prevAbs / m < HAPTIC_TRIGGER_RATIO && nowAbs / m >= HAPTIC_TRIGGER_RATIO
    }
}
