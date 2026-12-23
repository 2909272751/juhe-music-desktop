package com.wxmusic.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.runtime.rememberCoroutineScope
import com.wxmusic.app.core.Text
import kotlinx.coroutines.launch

/**
 * ColorOS 17「凝光视效」进度条（v2.2.0，参照官方媒体卡 docs/screenshots/coloros17-niguang.png）：
 * - 轨道 2.5dp（拖动时 3.5dp）圆角，白 16%；缓冲白 22%；
 * - 已播放段为橙金渐变（尾淡 → 头亮：#FF7A1A 25% → 70% → #FFB066 → #FFF1DF），
 *   头部再叠一团随进度移动的柔和凝光（径向，无大圆形 thumb）；
 * - 静止无 thumb；拖动时出现 6dp 白点并轻微放大；播放中 220ms 线性平滑跟随，暂停/拖动不空转；
 * - 大条（播放页，含时间）、迷你条（compact，无时间，可 tap/拖动 seek）、歌词页细线统一同一套绘制。
 * 所有尺寸/颜色集中在这里，禁止在页面里散落常量。
 */
object ColorOSProgressTokens {
    // v2.2.6：按 ColorOS 17 锁屏实测（1264×2780 @560dpi，1dp≈3.5px）：轨道 14px≈4dp，全圆角
    val trackHeight = 4.dp
    val trackHeightDragging = 5.dp
    val compactTrackHeight = 2.5.dp
    val track = Color(0xFF3A414C).copy(alpha = 0.9f)   // 深底上实测 RGB≈(55,62,76)
    val buffered = Color.White.copy(alpha = 0.22f)
    /** 默认进度色（无封面场景）：品牌橙金 */
    val defaultAccent = Color(0xFFFF7A1A)
    /** 头部热核：已播放段最后 12% 过渡到近白 #FFFDFD */
    val headWhite = Color(0xFFFFFDFD)
    val thumb = Color.White
    val thumbSize = 6.dp
    val timeSize = 11.5.sp
    val timeColor = Color.White.copy(alpha = 0.95f)
    val timeColorRest = Color.White.copy(alpha = 0.6f)
    const val animMs = 180
    /** 流光周期（仅播放中跑，30fps）；v2.2.6 很淡，主要靠拖尾 */
    const val flowPeriodMs = 2800
    val touchHeight = 34.dp
    val compactTouchHeight = 40.dp
}

/**
 * v2.2.9：凝光"活"时钟 —— 60fps 用 withFrameNanos 外推进度（不按 ticker 跳），
 * 同时记录速度（frac/s）与相位秒数；暂停时 snap 到真实值并冻结相位，零帧请求。
 * 只写 State（在 Canvas draw 里读取 → 仅重绘，不重组）。
 */
@Stable
class ProgressAnim {
    var frac by mutableFloatStateOf(0f)
    var speed by mutableFloatStateOf(0f)
    var sec by mutableFloatStateOf(0f)
}

@Composable
fun rememberProgressAnim(positionMs: Long, durationMs: Long, playing: Boolean, active: Boolean = true): ProgressAnim {
    val anim = remember { ProgressAnim() }
    val dur = durationMs.coerceAtLeast(1L)
    LaunchedEffect(positionMs, dur, playing, active) {
        val base = positionMs.coerceAtLeast(0L)
        if (!playing || !active) {
            anim.frac = (base.toFloat() / dur).coerceIn(0f, 1f)
            anim.speed = 0f
            return@LaunchedEffect
        }
        var t0 = 0L
        var lastT = 0L
        var lastFrac = (base.toFloat() / dur).coerceIn(0f, 1f)
        while (true) {
            withFrameNanos { now ->
                if (t0 == 0L) { t0 = now; lastT = now }
                val f = ((base + (now - t0) / 1_000_000L).toFloat() / dur).coerceIn(0f, 1f)
                val dt = ((now - lastT).coerceAtLeast(1L)) / 1_000_000_000f
                val v = kotlin.math.abs(f - lastFrac) / dt
                anim.speed = anim.speed * 0.86f + v * 0.14f
                anim.frac = f
                anim.sec = (now - t0) / 1_000_000_000f
                lastT = now
                lastFrac = f
            }
        }
    }
    return anim
}

/** 60fps 呼吸/流光时钟（State 持有：Canvas draw 读取 → 只重绘不重组）；[active]=false 时冻结 */
@Stable
class GlowClock { var sec by mutableFloatStateOf(0f) }

@Composable
fun rememberGlowClock(active: Boolean): GlowClock {
    val clock = remember { GlowClock() }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var t0 = 0L
        while (true) {
            withFrameNanos { now ->
                if (t0 == 0L) t0 = now
                clock.sec = (now - t0) / 1_000_000_000f
            }
        }
    }
    return clock
}

/** v2.2.6：封面主色 → 进度色（过暗混白 30%，过艳降饱和 15%；无封面用品牌橙金） */
fun progressAccentOf(albumColor: Color?): Color {
    val base = albumColor ?: return ColorOSProgressTokens.defaultAccent
    val r = base.red; val g = base.green; val b = base.blue
    val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
    var c = base
    if (lum < 0.28f) c = lerp(c, Color.White, 0.30f)
    val mx = maxOf(c.red, c.green, c.blue); val mn = minOf(c.red, c.green, c.blue)
    val sat = if (mx <= 0f) 0f else (mx - mn) / mx
    if (sat > 0.85f) {
        val gray = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
        c = lerp(c, Color(gray, gray, gray), 0.15f)
    }
    return c
}

/**
 * 统一绘制（v2.2.9「活的光」）：
 * - 几何保持真机实测：轨道 4dp、颜色随封面、头部白热核、向左彗尾；
 * - 动态：[sec] 驱动头部呼吸与两条流动高光；[speed]（frac/s）动态拉长/收窄彗尾；
 * - 质量：径向渐变 6 段平滑衰减；主拖尾 3 层；大条且 API 29+ 用加色混合（Plus），低端/性能模式降级；
 * - 全部在 draw 阶段读取 state，只重绘不重组。
 */
private fun DrawScope.drawColorOSProgress(
    frac: Float,
    bufFrac: Float,
    trackH: Float,
    dragging: Boolean,
    showThumb: Boolean,
    accent: Color = ColorOSProgressTokens.defaultAccent,
    glowScale: Float = 1f,
    sec: Float = 0f,
    speed: Float = 0f,
    compact: Boolean = false,
    dragDir: Float = 0f,
    reducedFx: Boolean = false
) {
    val safeFrac = if (frac.isNaN()) 0f else frac.coerceIn(0f, 1f)
    val safeBuf = if (bufFrac.isNaN()) 0f else bufFrac.coerceIn(0f, 1f)
    val cy = size.height / 2
    val top = cy - trackH / 2
    val r = CornerRadius(trackH / 2, trackH / 2)
    // 轨道 + 缓冲
    drawRoundRect(ColorOSProgressTokens.track, Offset(0f, top), Size(size.width, trackH), r)
    if (safeBuf > 0.01f) drawRoundRect(ColorOSProgressTokens.buffered, Offset(0f, top), Size(size.width * safeBuf, trackH), r)
    val w = size.width * safeFrac
    if (w <= 0.5f) return
    val bandW = w.coerceAtLeast(trackH)
    // 颜色层次：尾深、中纯、头亮
    val tailC = lerp(accent, Color.Black, 0.15f)
    val midC = accent
    val brightC = lerp(accent, Color.White, 0.55f)
    drawRoundRect(
        Brush.horizontalGradient(0f to tailC.copy(alpha = 0.88f), 0.55f to midC, 0.88f to brightC, 1f to ColorOSProgressTokens.headWhite, startX = 0f, endX = bandW),
        Offset(0f, top), Size(bandW, trackH), r
    )
    // 头部呼吸（2.6s 周期）
    val breathe = 1f + 0.10f * kotlin.math.sin(2.0 * Math.PI * sec / 2.6).toFloat()
    val breatheA = 0.90f + 0.08f * kotlin.math.sin(2.0 * Math.PI * sec / 2.6 + 0.6).toFloat()
    val headX = (w + (if (dragging) dragDir.coerceIn(-1f, 1f) * 1.5.dp.toPx() else 0f)).coerceIn(0f, size.width)
    val head = Offset(headX, cy)
    val s = (if (compact) 0.55f else 1f) * glowScale
    val plus = !reducedFx
    val blend = if (plus) BlendMode.Plus else BlendMode.SrcOver
    // 速度拖尾：基础 38dp，速度越快越长（最多 1.2 倍额外），拖动时额外 1.15×
    val speedK = (speed * 8f).coerceIn(0f, 1.2f)
    val dragK = if (dragging) 1.15f else 1f
    val baseLen = 38.dp.toPx() * s * dragK * (1f + speedK)
    fun tailLayer(lenDp: Float, hDp: Float, alpha: Float, offsetDp: Float, phase: Float) {
        val tw = (lenDp * (baseLen / (38.dp.toPx() * s * dragK).coerceAtLeast(1f))).dp.toPx()
        val th = hDp.dp.toPx() * s
        val wob = 1f + 0.05f * kotlin.math.sin(2.0 * Math.PI * sec / 3.1 + phase).toFloat()
        val cx = (headX - offsetDp.dp.toPx() * s - tw * 0.18f).coerceIn(-tw, size.width)
        drawOval(
            Brush.radialGradient(
                listOf(accent.copy(alpha = alpha * wob), accent.copy(alpha = alpha * 0.35f), Color.Transparent),
                center = Offset(cx, cy), radius = maxOf(tw, th) / 2
            ),
            topLeft = Offset(cx - tw / 2, cy - th / 2), size = Size(tw, th), blendMode = blend
        )
    }
    tailLayer(60f, 14f, if (reducedFx) 0.16f else 0.22f, 24f, 0f)
    tailLayer(44f, 11f, if (reducedFx) 0.28f else 0.40f, 18f, 1.3f)
    tailLayer(78f, 4f, if (reducedFx) 0.10f else 0.16f, 30f, 2.4f)
    // 内部流动高光（两条，周期 2.4s / 3.7s），裁在已播放段内
    if (bandW > trackH * 3f) {
        clipRect(0f, top, bandW, top + trackH) {
            fun flow(pPeriod: Float, alpha: Float, phase: Float) {
                val p = ((sec / pPeriod) + phase) - kotlin.math.floor((sec / pPeriod) + phase)
                val band = bandW * 0.32f
                val cx = -band + (bandW + band * 2f) * p
                val sx = (cx - band).coerceAtLeast(-band)
                val ex = (cx + band).coerceAtMost(bandW + band)
                if (ex > sx) drawRect(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = alpha * 0.55f), Color.White.copy(alpha = alpha), Color.White.copy(alpha = alpha * 0.55f), Color.Transparent),
                        startX = sx, endX = ex
                    ),
                    Offset(0f, top), Size(bandW, trackH), blendMode = blend
                )
            }
            flow(2.4f, if (reducedFx) 0.12f else 0.30f, 0f)
            flow(3.7f, if (reducedFx) 0.06f else 0.12f, 0.37f)
        }
    }
    // 头部热核：6 段平滑衰减 + 横向拉伸（1.6:1）
    val dw = 10.dp.toPx() * s * breathe * dragK
    val dh = 4.5.dp.toPx() * s * breathe * dragK
    val glowR = maxOf(dw, dh)
    drawOval(
        Brush.radialGradient(
            listOf(
                Color(0xFFFFFDF6).copy(alpha = (0.75f * breatheA).coerceIn(0f, 1f)),
                Color(0xFFFFF3E2).copy(alpha = 0.55f),
                accent.copy(alpha = 0.35f),
                accent.copy(alpha = 0.18f),
                accent.copy(alpha = 0.07f),
                Color.Transparent
            ),
            center = head, radius = glowR
        ),
        topLeft = Offset(head.x - dw / 2, head.y - dh / 2), size = Size(dw * 2f, dh * 2f), blendMode = blend
    )
    // 拖动白点
    if (showThumb && dragging) {
        drawCircle(ColorOSProgressTokens.thumb, radius = ColorOSProgressTokens.thumbSize.toPx() / 2f, center = head, blendMode = blend)
    }
}

/** 迷你条 / 歌词页用的细进度线（2dp、无 thumb）：同一套凝光，简易时钟呼吸 + 无速度拖尾 */
@Composable
fun ColorOSProgressTrack(frac: Float, modifier: Modifier = Modifier, height: Dp = 2.dp, accent: Color = ColorOSProgressTokens.defaultAccent, playing: Boolean = true) {
    val f = if (frac.isNaN()) 0f else frac.coerceIn(0f, 1f)
    val clock = rememberGlowClock(playing)
    Canvas(modifier.fillMaxWidth().height(height)) {
        drawColorOSProgress(f, 0f, size.height, dragging = false, showThumb = false, accent = accent, glowScale = 0.9f, sec = clock.sec, compact = true)
    }
}

/**
 * 统一进度条（拖动手势在这里）：
 * - [compact] = true：迷你条形态，无时间标签、触控热区 40dp、细线；
 * - tap 定位、水平拖动 seek（拖动时显示白点），大条可选双击左/右半区 ±10s；
 * - [playing] 决定是否平滑跟随；拖动/暂停时 `tween(0)` 跟手不空转。
 */
@Composable
fun ColorOSSeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long = 0L,
    enabled: Boolean,
    playing: Boolean = true,
    compact: Boolean = false,
    accent: Color = ColorOSProgressTokens.defaultAccent,
    reducedFx: Boolean = false,
    onSeek: (Long) -> Unit,
    onDoubleTapSeek: ((deltaMs: Long) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var dragging by remember { mutableStateOf(false) }
    var dragMs by remember { mutableFloatStateOf(0f) }
    var dragDir by remember { mutableFloatStateOf(0f) }
    val dur = durationMs.coerceAtLeast(1L)
    // v2.2.9：60fps 连续外推进度（ticker 只做校正），暂停/拖动时 snap 到真实值
    val anim = rememberProgressAnim(positionMs = positionMs, durationMs = dur, playing = playing, active = playing && !dragging)
    // 呼吸/流光用独立连续时钟（不随 ticker 重置），暂停/拖动冻结
    val clock = rememberGlowClock(playing && !dragging)
    val target = ((if (dragging) dragMs.toLong() else positionMs).toFloat() / dur).coerceIn(0f, 1f)
    val frac = if (dragging) target else anim.frac
    val bufFrac = (bufferedMs.toFloat() / dur).coerceIn(0f, 1f)
    val shownMs = (frac * dur).toLong()
    // v2.2.9：tap 涟漪（在点击处扩张淡出的柔光）
    val scope = rememberCoroutineScope()
    val ripple = remember { Animatable(1f) }
    var rippleX by remember { mutableFloatStateOf(0.5f) }

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) ColorOSProgressTokens.compactTouchHeight else ColorOSProgressTokens.touchHeight)
                .pointerInput(enabled, durationMs, compact) {
                    // v2.2.3：compact（迷你条）只做拖动，并消费 down —— 点/拖进度线不再触发外层「打开播放页」
                    if (!enabled || !compact) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        var lastX = down.position.x
                        var moved = 0f
                        var started = false
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            val x = ch.position.x
                            moved += kotlin.math.abs(x - lastX)
                            lastX = x
                            ch.consume()
                            if (!started && moved > viewConfiguration.touchSlop) {
                                started = true
                                dragging = true
                                Unit
                            }
                            if (started) {
                                val nx = (lastX / size.width).coerceIn(0f, 1f) * dur
                                dragDir = if (nx > dragMs) 1f else if (nx < dragMs) -1f else 0f
                                dragMs = nx
                            }
                            if (!ch.pressed) break
                        }
                        if (started) onSeek(dragMs.toLong())
                        dragging = false
                    }
                }
                .pointerInput(enabled, durationMs, compact) {
                    if (!enabled || compact) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { off ->
                            dragging = true
                            dragMs = (off.x / size.width).coerceIn(0f, 1f) * dur
                            Unit
                        },
                        onDragEnd = {
                            if (dragging) { onSeek(dragMs.toLong()); dragging = false }
                        },
                        onDragCancel = { dragging = false },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val nx = (change.position.x / size.width).coerceIn(0f, 1f) * dur
                            dragDir = if (nx > dragMs) 1f else if (nx < dragMs) -1f else 0f
                            dragMs = nx
                        }
                    )
                }
                .pointerInput(enabled, durationMs, onDoubleTapSeek != null, compact) {
                    if (!enabled || compact) return@pointerInput
                    detectTapGestures(
                        onTap = { off ->
                            val f = (off.x / size.width).coerceIn(0f, 1f)
                            rippleX = f
                            scope.launch { ripple.snapTo(0f); ripple.animateTo(1f, tween(140, easing = LinearOutSlowInEasing)) }
                            Unit
                            onSeek((f * dur).toLong())
                        },
                        onDoubleTap = if (onDoubleTapSeek == null) null else { off ->
                            val delta = if (off.x < size.width / 2f) -10_000L else 10_000L
                            onDoubleTapSeek.invoke(delta)
                        }
                    )
                }
        ) {
            val baseH = if (compact) ColorOSProgressTokens.compactTrackHeight else (if (dragging) ColorOSProgressTokens.trackHeightDragging else ColorOSProgressTokens.trackHeight)
            // tap 涟漪
            if (ripple.value < 1f) {
                val rp = ripple.value
                val cx = size.width * rippleX
                val rr = size.width * 0.05f + size.width * 0.12f * rp
                drawCircle(
                    Brush.radialGradient(listOf(Color.White.copy(alpha = 0.35f * (1f - rp)), Color.Transparent), center = Offset(cx, size.height / 2), radius = rr),
                    radius = rr, center = Offset(cx, size.height / 2)
                )
            }
            drawColorOSProgress(
                frac, bufFrac, baseH.toPx(), dragging = dragging, showThumb = true, accent = accent,
                sec = clock.sec, speed = if (dragging) 0f else anim.speed,
                compact = compact, dragDir = dragDir, reducedFx = reducedFx
            )
        }
        if (!compact) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 1.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                val timeStyle = MaterialTheme.typography.labelSmall.copy(fontSize = ColorOSProgressTokens.timeSize, fontFeatureSettings = "tnum")
                Text(Text.fmtTime((shownMs / 1000L).toInt()), color = ColorOSProgressTokens.timeColor, style = timeStyle)
                Text(
                    if (dragging) "-" + Text.fmtTime(((dur - shownMs) / 1000L).coerceAtLeast(0).toInt()) else Text.fmtTime((dur / 1000L).toInt()),
                    color = ColorOSProgressTokens.timeColorRest, style = timeStyle
                )
            }
        }
    }
}
