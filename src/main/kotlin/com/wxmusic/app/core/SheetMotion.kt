package com.wxmusic.app.core

/**
 * 全屏播放页下拉收起 / 开合过渡的纯数值逻辑（v1.8.0，JVM 单测覆盖）：
 * p ∈ [0,1]：1 = 完全展开（在屏幕原位），0 = 完全收起（在屏幕下方 heightPx 处）。
 * - 位移/缩放/圆角/透明度都是 p 的连续函数且对 p 先 clamp：任何输入都产出合法值（不会出现负 padding/负透明度）
 * - 松手吸附：下拉超过 8% 屏高（p < 0.92）或 向下速度 ≥ 420 px/s → 收起；否则回弹展开（v2.2.8）
 */
object SheetMotion {
    /** 松手时 p 低于该值（= 下拉约 8% 屏高）即收起（v2.2.8：0.86 → 0.92，更易收起） */
    const val COLLAPSE_FRACTION = 0.92f
    /** 快速下滑轻扫：向下速度达到 420px/s 即收起（v2.2.8：600 → 420，轻扫更容易触发） */
    const val COLLAPSE_VELOCITY = 420f
    /** 跟手增益：手指拖动 1px 对应 1.15px 位移（体感更灵敏） */
    const val DRAG_GAIN = 1.15f
    const val MIN_SCALE = 0.93f
    /** 下拉过程中圆角反馈（v1.9.0：26 → 32dp 更明显） */
    const val CORNER_DP = 32f
    const val SWIPE_UP_TO_LYRICS_VELOCITY = -500f
    /** 上滑切歌词要求页面几乎完全展开（未下拉过），避免稍微上滑就切歌词 */
    const val SWIPE_UP_MIN_P = 0.98f

    fun clamp(p: Float): Float = if (p.isNaN()) 0f else p.coerceIn(0f, 1f)
    /** 向下拖 dragPx（正=向下）后的新 p（含 1.15 倍跟手增益） */
    fun dragTo(p: Float, dragPx: Float, heightPx: Float): Float = clamp(p - dragPx * DRAG_GAIN / heightPx.coerceAtLeast(1f))
    /** 松手：按位移比例或向下速度决定是否收起（轻扫速度达标时无论拖多短都收起） */
    fun shouldCollapse(p: Float, velocityY: Float): Boolean = clamp(p) < COLLAPSE_FRACTION || velocityY >= COLLAPSE_VELOCITY
    /** 上滑（较快且页面几乎未下拉）是否切到歌词 */
    fun isSwipeUpToLyrics(velocityY: Float, p: Float): Boolean = velocityY < SWIPE_UP_TO_LYRICS_VELOCITY && clamp(p) > SWIPE_UP_MIN_P
    fun translationY(p: Float, heightPx: Float): Float = (1f - clamp(p)) * heightPx
    fun scale(p: Float): Float = 1f - (1f - clamp(p)) * (1f - MIN_SCALE)
    fun alpha(p: Float): Float = clamp(p)
    fun cornerDp(p: Float): Float = (1f - clamp(p)) * CORNER_DP
}
