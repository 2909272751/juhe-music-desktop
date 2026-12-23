package com.wxmusic.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.wxmusic.app.core.StretchOverscroll as Physics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 垂直列表的 rubber-band 拉扯 + 松手弹簧回弹（v2.0.2）：
 * 首页 / 曲库 / 设置 三个 LazyColumn 统一使用（此前首页没有：其 LazyColumn 带 imePadding 且处在 Pager 嵌套滚动里，
 * 系统默认 stretch overscroll 表现与曲库/设置不一致）。统一到本组件后三页手感一致：
 * - 到顶继续下拉 / 到底继续上推：剩余位移 available.y 转成拉伸量（越拉越难，最大 72dp），只改 graphicsLayer（不重组、不参与布局）；
 * - translationY = stretch * 0.5、scaleY 1 → 1.06（压缩方向）、顶部/底部 8% 白边缘微光（与 Pager 边界微光同风格）；
 * - 拉伸到 92% 最大量时一次轻触觉（节流）；松手（onPostFling 或 140ms 无新位移）临界阻尼弹簧回 0；
 * - 不消费点击、不影响横向 Pager（只在纵轴到边界时工作）。
 * 用法：LazyColumn(state = listState, modifier = Modifier.fillMaxSize().verticalStretchOverscroll(listState))
 */
@Composable
fun Modifier.verticalStretchOverscroll(state: LazyListState): Modifier {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val maxPx = remember(density) { Physics.maxPx(density.density) }
    val holder = remember { StretchHolder() }

    val connection = remember(state, maxPx) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val dy = available.y
                if (dy == 0f) return Offset.Zero
                // 手指向下拖（dy < 0）到顶 → 内容跟随下沉（stretch 正向拉长）；手指向上推（dy > 0）到底 → 反向拉伸
                val atTop = dy < 0f && !state.canScrollBackward
                val atBottom = dy > 0f && !state.canScrollForward
                if (!atTop && !atBottom) return Offset.Zero
                val prev = holder.value
                val next = Physics.accumulate(prev, -dy, maxPx)
                if (Physics.crossedHaptic(abs(prev), abs(next), maxPx)) Unit
                holder.value = next
                holder.settleJob?.cancel()
                holder.settleJob = scope.launch {
                    kotlinx.coroutines.delay(140)
                    springBack(holder, scope)
                }
                return Offset(0f, dy)
            }
            override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                if (holder.value != 0f) springBack(holder, scope)
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }

    return this
        .nestedScroll(connection)
        .graphicsLayer {
            val s = holder.value
            translationY = Physics.translationY(s)
            val sy = Physics.scaleY(s, maxPx, size.height)
            scaleX = 1f + (sy - 1f) * 0.5f
            scaleY = sy
        }
        .drawWithCache {
            val h = size.height
            val w = size.width
            val gh = 72.dp.toPx()
            onDrawWithContent {
                drawContent()
                val s = holder.value
                if (s != 0f) {
                    val a = Physics.edgeGlowAlpha(s, maxPx)
                    if (s > 0f) drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = a), Color.Transparent), startY = 0f, endY = gh), size = androidx.compose.ui.geometry.Size(w, gh))
                    else drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = a)), startY = h - gh, endY = h), topLeft = Offset(0f, h - gh), size = androidx.compose.ui.geometry.Size(w, gh))
                }
            }
        }
}

private class StretchHolder {
    var value: Float = 0f
    var settleJob: Job? = null
}

private fun springBack(holder: StretchHolder, scope: CoroutineScope) {
    val from = holder.value
    if (from == 0f) return
    holder.settleJob?.cancel()
    holder.settleJob = scope.launch {
        val anim = Animatable(from)
        anim.animateTo(0f, spring(dampingRatio = 0.95f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.5f)) {
            holder.value = value
        }
        holder.value = 0f
    }
}
