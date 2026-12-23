package com.wxmusic.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos

/**
 * 低功耗装饰动画时钟（v2.1.2，审计 GpuWorkReport 99.5% / 120fps 后的优化）：
 * - 只在 [active] 为 true 时运行（暂停/不可见 → 协程直接退出，零帧请求）；
 * - 节流到 [fps]（默认 30fps）：只在跨过 1/fps 的帧上写入新相位，其余帧不产生状态变更 → 不触发重组/重绘；
 * - 返回 0..1 线性相位（周期 [periodMs]），调用方在 graphicsLayer/draw 里派生缩放/位移/透明度。
 * 替代原来的 rememberInfiniteTransition（随刷新率 120Hz 每帧驱动，且暂停时仍在跑）。
 */
@Composable
fun rememberAmbientPhase(active: Boolean, periodMs: Int, fps: Int = 30): Float {
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active, periodMs, fps) {
        if (!active) { phase = 0f; return@LaunchedEffect }
        val periodNs = periodMs.coerceAtLeast(1).toLong() * 1_000_000L
        val frameStepNs = 1_000_000_000L / fps.coerceIn(1, 60)
        var t0 = 0L
        var next = 0L
        while (true) {
            withFrameNanos { now ->
                if (t0 == 0L) { t0 = now; next = now }
                if (now >= next) {
                    next = now + frameStepNs
                    phase = (((now - t0) % periodNs).toFloat() / periodNs.toFloat()).coerceIn(0f, 1f)
                }
            }
        }
    }
    return phase
}

/** 0..1..0 的平滑往复（cos 缓动），phase ∈ [0,1) */
fun waveOf(phase: Float): Float = 0.5f - 0.5f * kotlin.math.cos(phase * 6.2831855f)

/** 0..1..0 的线性往复（三角波），phase ∈ [0,1) */
fun triangleOf(phase: Float): Float {
    val p = phase - kotlin.math.floor(phase)
    return if (p < 0.5f) p * 2f else 2f - p * 2f
}
