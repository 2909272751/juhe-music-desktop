package com.wxmusic.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.OpenInFull
import com.wxmusic.app.core.LyricFollow
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import com.wxmusic.app.core.Src
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wxmusic.app.WxApp
import com.wxmusic.app.core.LrcLine
import com.wxmusic.app.core.PlayMode
import com.wxmusic.app.core.Quality
import com.wxmusic.app.core.QualityPlan
import com.wxmusic.app.core.ResolvedUrl
import com.wxmusic.app.core.Song
import com.wxmusic.app.core.Sources
import com.wxmusic.app.core.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

// ====================================================================== 主色调提取（Palette）

/** 让提取的颜色与墨色底融合：保留约一半原色 + 琥珀暖色基底，避免过曝或发灰 */
private fun tuneColor(c: Color, mix: Float = 0.5f): Color {
    val base = Color(0xFF3A2412)
    return Color(
        red = c.red * mix + base.red * (1 - mix),
        green = c.green * mix + base.green * (1 - mix),
        blue = c.blue * mix + base.blue * (1 - mix),
        alpha = 1f
    )
}

// ====================================================================== 迷你播放条（悬浮胶囊）

@Composable
fun MiniPlayerBar(
    app: WxApp, onExpand: () -> Unit, modifier: Modifier = Modifier,
    haze: Any? = null,
    npDrag: androidx.compose.runtime.MutableFloatState? = null,
    npDragging: androidx.compose.runtime.MutableState<Boolean>? = null,
    onNpDragEnd: ((open: Boolean) -> Unit)? = null,
    /** 桌面端：容器（窗口）高度像素；上滑跟手的比例以容器高度为基准 */
    containerHeightPx: (() -> Float)? = null
) {
    val current by app.playback.current.collectAsState()
    val isPlaying by app.playback.isPlaying.collectAsState()
    val buffering by app.playback.buffering.collectAsState()
    val resolving by app.playback.resolving.collectAsState()
    val position by app.playback.positionMs.collectAsState()
    val duration by app.playback.durationMs.collectAsState()
    val restored by app.playback.restored.collectAsState()
    val playMode by app.playback.playMode.collectAsState()
    val lyricState by app.playback.lyric.collectAsState()
    val lyricIdx by app.playback.lyricIndex.collectAsState()
    val song = current
    val tint = rememberAlbumColor(song)
    val scope = rememberCoroutineScope()
    val screenHPx = (containerHeightPx?.invoke() ?: with(androidx.compose.ui.platform.LocalDensity.current) {
        800.dp.toPx()
    }).coerceAtLeast(1f)
    // v1.5.1：播放时迷你条第二行显示当前歌词（无歌词/未播放/已还原待播时退回歌名/状态文案）
    val lyricLine: String? = remember(lyricState, lyricIdx, isPlaying) {
        com.wxmusic.app.core.MiniLyric.pick(lyricState.lines.map { it.text }, lyricState.plain, lyricIdx, isPlaying)
    }

    AnimatedVisibility(
        visible = song != null,
        enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(),
        exit = slideOutVertically(tween(200)) { it / 2 } + fadeOut(),
        modifier = modifier
    ) {
        if (song == null) return@AnimatedVisibility
        Box(
            modifier = Modifier
                .padding(horizontal = 14.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    // v2.2.11 补：拖动中迷你条保持原位（页面从它下方/底部升起并盖住它），不做抬起/缩小/变淡
                    val d = if (npDragging?.value == true) 0f else 0f
                    translationY = d
                }
                .pressScale(0.985f, true, onExpand)
                // v2.2.11：上滑跟手 —— 页面露出比例与手指 1:1（以页面高度为基准），只在 d>0.01 才挂载页面
                .pointerInput(song.key) {
                    var acc = 0f
                    val samples = ArrayDeque<Pair<Long, Float>>()
                    detectVerticalDragGestures(
                        onDragStart = {
                            acc = 0f; samples.clear()
                            samples.addLast(System.nanoTime() / 1_000_000L to 0f)
                        },
                        onDragCancel = {
                            acc = 0f; samples.clear()
                            scope.launch {
                                androidx.compose.animation.core.animate(initialValue = npDrag?.floatValue ?: 0f, targetValue = 0f, initialVelocity = 0f,
                                    animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.001f)) { v, _ -> npDrag?.floatValue = v }
                                npDrag?.floatValue = 0f
                                npDragging?.value = false
                            }
                        },
                        onDragEnd = {
                            val now = System.nanoTime() / 1_000_000L
                            val d = npDrag?.floatValue ?: 0f
                            val old = samples.firstOrNull { now - it.first >= 80L } ?: samples.firstOrNull()
                            val dt = (((now - (old?.first ?: now)).coerceAtLeast(16L)) / 1000f)
                            val vUp = if (old != null) (-(acc - old.second) / dt) else 0f
                            val open = d >= 0.35f || (vUp > 900f && d > 0.08f)
                            acc = 0f; samples.clear()
                            if (open) {
                                scope.launch {
                                    androidx.compose.animation.core.animate(initialValue = d, targetValue = 1f, initialVelocity = vUp,
                                        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.001f)) { v, _ -> npDrag?.floatValue = v }
                                    npDrag?.floatValue = 1f
                                    npDragging?.value = false
                                    onExpand()
                                }
                            } else {
                                scope.launch {
                                    androidx.compose.animation.core.animate(initialValue = d, targetValue = 0f, initialVelocity = vUp,
                                        animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.001f)) { v, _ -> npDrag?.floatValue = v }
                                    npDrag?.floatValue = 0f
                                    npDragging?.value = false
                                }
                            }
                        },
                        onVerticalDrag = { change, drag ->
                            change.consume()
                            acc += drag
                            val now = System.nanoTime() / 1_000_000L
                            samples.addLast(now to acc)
                            while (samples.size > 2 && now - samples.first().first > 140L) samples.removeFirst()
                            val d = (-acc / screenHPx).coerceIn(0f, 1f)
                            npDrag?.floatValue = d
                            if (d > 0.01f && npDragging?.value != true) npDragging?.value = true
                        }
                    )
                }
                // 桌面端：静态玻璃（深色基底 + 10% 主色 + 白高光 + 噪点），与 Android 静态回退对齐
                .clip(RoundedCornerShape(24.dp)).background(
                    Brush.verticalGradient(
                        listOf(
                            androidx.compose.ui.graphics.lerp(Color(0xFF16151A), tint, 0.10f).copy(alpha = 0.72f),
                            Color.White.copy(alpha = 0.02f).compositeOver(Color(0xFF16151A).copy(alpha = 0.78f))
                        )
                    )
                )
                .border(1.2.dp, GlassTokens.borderBrush, RoundedCornerShape(24.dp)).glassHighlight(RoundedCornerShape(24.dp))
        ) {
            Column {
                Row(
                    modifier = Modifier.padding(start = 9.dp, end = 8.dp, top = 9.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        CoverImage(song, Modifier.size(46.dp), RoundedCornerShape(13.dp))
                        if (resolving || buffering) {
                            Box(Modifier.size(46.dp).clip(RoundedCornerShape(13.dp)).background(Color(0x77000000)), contentAlignment = Alignment.Center) {
                                LoadingRing(size = 22.dp, color = Palette.Accent2)
                            }
                        }
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, color = Color.White, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when {
                                restored && !isPlaying -> "上次播放到 ${com.wxmusic.app.core.Text.fmtTime((position / 1000).toInt())} · 点播放继续"
                                resolving -> "正在解析播放地址…"
                                buffering -> "缓冲中… · ${song.artist}"
                                lyricLine != null -> lyricLine
                                else -> song.artist
                            },
                            color = when { restored && !isPlaying -> Palette.Accent2; lyricLine != null -> Palette.Accent2.copy(alpha = 0.95f); else -> Color(0xB8FFFFFF) },
                            style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    // 播放模式（v1.5.0：自底部 Tab 栏移到迷你播放条，顺序 → 单曲 → 随机 循环切换）
                    AnimatedContent(targetState = playMode, transitionSpec = { (scaleIn(tween(150)) + fadeIn(tween(150))) togetherWith (scaleOut(tween(110)) + fadeOut(tween(110))) }, label = "miniMode") { m ->
                        RoundIconButton(size = 36.dp, background = Color(0x14FFFFFF), onClick = {
                            val nm = app.playback.cyclePlayMode()
                            app.showToast(nm.label)
                        }) {
                            Icon(
                                when (m) { PlayMode.ORDER -> Icons.Rounded.Repeat; PlayMode.REPEAT_ONE -> Icons.Rounded.RepeatOne; PlayMode.SHUFFLE -> Icons.Rounded.Shuffle },
                                "播放模式：${m.label}", tint = if (m == PlayMode.ORDER) Color(0xD9FFFFFF) else Palette.Accent2, modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (resolving || buffering) {
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { LoadingRing(size = 26.dp, stroke = 2.5.dp, color = Palette.Accent2) }
                    } else {
                        RoundIconButton(size = 44.dp, background = Color(0x1FFFFFFF), onClick = { app.playback.togglePlayPause() }) {
                            AnimatedContent(targetState = isPlaying, transitionSpec = { (scaleIn(tween(160)) + fadeIn(tween(160))) togetherWith (scaleOut(tween(120)) + fadeOut(tween(120))) }, label = "miniPlay") { playing ->
                                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "暂停" else "播放", tint = Color.White, modifier = Modifier.size(26.dp))
                            }
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    RoundIconButton(size = 40.dp, background = Color.Transparent, onClick = { app.playback.next() }) {
                        Icon(Icons.Rounded.SkipNext, "下一首", tint = Color.White, modifier = Modifier.size(26.dp))
                    }
                }
                // v2.2.0：迷你条进度可点按/拖动 seek（凝光色，compact 形态；26dp 透明触控热区，不挡播放/下一首按钮）
                ColorOSSeekBar(
                    positionMs = position,
                    durationMs = duration,
                    enabled = duration > 0,
                    playing = isPlaying,
                    compact = true,
                    accent = progressAccentOf(tint),
                    reducedFx = app.settings.state.value.perfMode,
                    onSeek = { app.playback.seekTo(it) },
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }
        }
    }
}

// ====================================================================== 全屏播放页（整页可下拉收起；v1.8.0 重做：任意位置跟手 + 歌词 overscroll 接管 + 先动画后销毁）

/**
 * 全屏播放页（v1.8.0 重做下拉收起与开合过渡）：
 * - 整页任何非交互区域（顶部栏/封面/标题/进度区背景/控制区/沉浸歌词）向下拖即跟随手指：p ∈ [0,1]（1=完全展开，0=完全在屏幕下方），
 *   位移/缩放/圆角/透明度全部在 graphicsLayer 里读 p（不进组合读取 → 拖拽与动画不触发内容重组，不参与布局，无负 padding 风险）；
 * - 逐行歌词列表（LazyColumn）滚到顶部后继续下拉：由 nestedScroll 的 onPostScroll 把剩余位移转给 p（列表先滚，到顶再带出页面）；
 * - 松手吸附：下拉超过 1/3 屏高 或 速度 > 1200px/s → 滑回底部后 onCollapse()；否则临界阻尼弹簧（无过冲）回弹到展开；
 * - 收起（下滑/收起键/返回键）都先播完「滑回底部 + 缩小 + 淡出」动画再通知销毁（onHidden），底下的迷你播放条始终在原位；
 * - 向上滑（较快）仍切换封面/歌词（保留原交互）；打开时内容区 60ms 后淡入上移（错峰）。
 */
@Composable
fun NowPlayingSheet(
    app: WxApp, visible: Boolean, onCollapse: () -> Unit, onOpenQueue: () -> Unit, onHidden: () -> Unit = {},
    npDrag: androidx.compose.runtime.MutableFloatState? = null,
    npDragging: Boolean = false
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    // 桌面端：整页下拉收起的位移基准取窗口高度（由外层传入或按常见窗口高度 800dp 估算）
    val heightPx = with(density) { 800.dp.toPx() }

    // p：0 = 收起（屏幕下方）… 1 = 展开。只在 graphicsLayer / 手势里读取，不进组合（避免每帧重组）
    var p by remember { mutableFloatStateOf(0f) }
    var rendered by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val showLyrics = remember { mutableStateOf(false) }
    var dragVel by remember { mutableFloatStateOf(0f) }
    val motion = remember { MotionHandle() }
    val nestedSettle = remember { MotionHandle() }

    // 临界阻尼弹簧（dampingRatio=1f，无过冲）：开合都用 MediumLow（收起约 220–280ms）
    fun springFor(target: Float): androidx.compose.animation.core.SpringSpec<Float> =
        spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.0005f)

    fun launchTo(target: Float, after: (() -> Unit)? = null) {
        motion.job?.cancel()
        val spec = springFor(target)
        motion.job = scope.launch {
            androidx.compose.animation.core.animate(initialValue = p, targetValue = target, animationSpec = spec) { v, _ -> p = v }
            p = target
            after?.invoke()
        }
    }

    fun settle(velocityY: Float) {
        if (closing) return
        val cur = p
        if (cur <= 0.002f) { onCollapse(); return }
        if (com.wxmusic.app.core.SheetMotion.shouldCollapse(cur, velocityY)) {
            closing = true
            Unit
            launchTo(0f) { onCollapse() }
        } else {
            launchTo(1f)
        }
    }

    // v2.2.10：拖动迷你条时挂载页面，并让 p 直接跟随 npDrag（在 graphicsLayer 读取，不重组内容）
    LaunchedEffect(npDragging) {
        if (npDragging) { rendered = true; closing = false }
    }

    // visible 驱动：打开动画 / 外部收起（返回键、收起按钮）先动画再销毁
    LaunchedEffect(visible) {
        if (visible) {
            if (!rendered) rendered = true
            // 从迷你条跟手拖动到的位置衔接（未拖动则为 0），不闪回底部
            val d = (npDrag?.floatValue ?: 0f).coerceIn(0f, 1f)
            if (d > p) p = d
            npDrag?.floatValue = 0f
            closing = false
            launchTo(1f)
        } else if (rendered) {
            closing = true
            nestedSettle.job?.cancel()
            if (p > 0.001f) launchTo(0f)
            motion.job?.join()
            rendered = false
            closing = false
            onHidden()
        }
    }

    // 进度轮询节拍（v1.4.0）：全屏播放页真正可见时才启用 100ms 高频 ticker；收起后回落 250ms
    androidx.compose.runtime.DisposableEffect(visible, rendered) {
        app.playback.nowPlayingExpanded = visible && rendered
        onDispose { app.playback.nowPlayingExpanded = false }
    }

    if (!rendered && !visible && !npDragging) return

    // 歌词列表 overscroll：列表已到顶仍继续下拉 → 剩余位移转给页面下拉；列表未到顶时先滚列表（列表自己消费，不经过这里）
    val nestedConn = remember(heightPx) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                // 页面被半拉下时向上拖：先把页面推回展开（优先级高于列表本身继续滚动）
                if (source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput && available.y < -0.5f && p < 1f && !closing) {
                    p = com.wxmusic.app.core.SheetMotion.dragTo(p, available.y, heightPx)
                    return androidx.compose.ui.geometry.Offset(0f, available.y)
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput && available.y > 0.5f && !closing) {
                    p = com.wxmusic.app.core.SheetMotion.dragTo(p, available.y, heightPx)
                    dragVel = available.y * 60f
                    // 手指停止 140ms 仍无新位移 → 视为松手，按位移/速度吸附（与 onPostFling 双保险）
                    nestedSettle.job?.cancel()
                    nestedSettle.job = scope.launch {
                        delay(140)
                        val v = dragVel
                        dragVel = 0f
                        settle(v)
                    }
                    return androidx.compose.ui.geometry.Offset(0f, available.y)
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                // v2.2.11 补：拖动中只由手指进度 d 驱动 —— 第一帧 d=0 时完全在屏幕下方、scale=1/圆角 0/alpha=1（不缩放弹出）；
                // 只在 d>0.6 后才开始轻微缩小（→0.93）与圆角（→26dp）；松手后交给弹簧 p
                val d = (npDrag?.floatValue ?: 0f).coerceIn(0f, 1f)
                if (npDragging) {
                    val k = ((d - 0.6f) / 0.4f).coerceIn(0f, 1f)
                    translationY = (1f - d) * heightPx
                    val sc = 1f - k * 0.07f
                    scaleX = sc; scaleY = sc
                    alpha = 1f
                    val radiusPx = k * 26.dp.toPx()
                    shape = RoundedCornerShape(radiusPx)
                    clip = k > 0.001f
                } else {
                    val pc = p.coerceIn(0f, 1f)
                    translationY = (1f - pc) * heightPx
                    val sc = 1f - (1f - pc) * 0.07f
                    scaleX = sc; scaleY = sc
                    alpha = pc
                    val radiusPx = (1f - pc) * 26.dp.toPx()
                    shape = RoundedCornerShape(radiusPx)
                    clip = pc < 0.999f
                }
            }
            .nestedScroll(nestedConn)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { dragVel = 0f },
                    onVerticalDrag = { change, dragAmount ->
                        if (change.isConsumed) return@detectVerticalDragGestures
                        change.consume()
                        dragVel = dragAmount * 60f
                        // 向下拖 dragAmount > 0 → p 减小（页面跟手向下离开）；向上拖 → p 增大（最多到 1）
                        p = com.wxmusic.app.core.SheetMotion.dragTo(p, dragAmount, heightPx)
                    },
                    onDragEnd = {
                        val v = dragVel
                        dragVel = 0f
                        when {
                            com.wxmusic.app.core.SheetMotion.isSwipeUpToLyrics(v, p) -> showLyrics.value = true   // 上滑：切到歌词（保留原交互）
                            v > 0f || p < 0.999f -> settle(v)
                            else -> Unit
                        }
                    },
                    onDragCancel = {
                        dragVel = 0f
                        if (p < 0.999f) settle(0f)
                    }
                )
            }
            .background(Palette.BgDeep)
    ) {
        NowPlayingContent(
            app = app,
            showLyrics = showLyrics.value,
            onShowLyrics = { showLyrics.value = it },
            onCollapse = onCollapse,
            onOpenQueue = onOpenQueue,
            npDrag = npDrag,
            npDragging = npDragging
        )
    }
}

/** 动画任务持有者（避免把 Job 写进 Compose State 触发额外重组） */
private class MotionHandle { var job: kotlinx.coroutines.Job? = null }

@Composable
private fun NowPlayingContent(
    app: WxApp,
    showLyrics: Boolean,
    onShowLyrics: (Boolean) -> Unit,
    onCollapse: () -> Unit,
    onOpenQueue: () -> Unit,
    npDrag: androidx.compose.runtime.MutableFloatState? = null,
    npDragging: Boolean = false
) {
    val current by app.playback.current.collectAsState()
    val isPlaying by app.playback.isPlaying.collectAsState()
    val buffering by app.playback.buffering.collectAsState()
    val resolving by app.playback.resolving.collectAsState()
    val resolved by app.playback.resolvedInfo.collectAsState()
    // v2.1.4：position/duration/buffered（100ms ticker）改由 SeekBarHost / LyricsPanelHost / LyricsMiniHost 自行订阅，
    // 不再在整页顶层 collect —— 进度更新只重组进度条/歌词，不再每 100ms 重组整页（封面、标题、按钮）
    val playMode by app.playback.playMode.collectAsState()
    val volume by app.playback.volume.collectAsState()
    val speed by app.playback.speed.collectAsState()
    val lyric by app.playback.lyric.collectAsState()
    val lyricIndex by app.playback.lyricIndex.collectAsState()
    val playingLocal by app.playback.playingLocal.collectAsState()
    val error by app.playback.error.collectAsState()
    val lyricScale = app.settings.state.collectAsState().value.lyricFontScale
    val refinedLyrics = app.settings.state.collectAsState().value.refinedLyrics
    val restored by app.playback.restored.collectAsState()
    var qualitySheetOpen by remember { mutableStateOf(false) }

    val song = current
    val albumColor = rememberAlbumColor(song)
    val tint = tuneColor(albumColor, 0.55f)
    val saturated = Color(
        red = (albumColor.red * 0.85f + Palette.Accent.red * 0.15f).coerceIn(0f, 1f),
        green = (albumColor.green * 0.85f + Palette.Accent.green * 0.15f).coerceIn(0f, 1f),
        blue = (albumColor.blue * 0.85f + Palette.Accent.blue * 0.15f).coerceIn(0f, 1f)
    )
    var fullLyrics by remember { mutableStateOf(false) }

    // 打开过渡：内容区在页面滑入后 60ms 错峰淡入 + 轻微上移（只在 layer 读动画值，不重组）
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(60)
        reveal.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
    }

    LaunchedEffect(song?.key) { onShowLyrics(false); fullLyrics = false }

    Box(Modifier.fillMaxSize()) {
        // v2.2.7：底部暗角，把播放页与下方迷你条在视觉上分开（避免收起时贴在一起）
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(64.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.30f))))
        )
        // ---------- 背景：封面模糊 + 主色调渐变（桌面端：CoverLoader 加载缩略图 + Skia 高斯模糊） ----------
        if (song != null && song.artwork.isNotBlank()) {
            val bgBmp = rememberCoverImage(song, maxSize = 240)
            if (bgBmp != null) {
                Image(
                    bitmap = bgBmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().blur(48.dp, BlurredEdgeTreatment.Unbounded).graphicsLayer { scaleX = 1.6f; scaleY = 1.6f; alpha = 0.50f }
                )
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            // 顶部与底部保持墨色（保证文字高对比），中段透出封面主色调的暖光
            drawRect(Brush.verticalGradient(colorStops = arrayOf(
                0f to Color(0xF20A0A0F), 0.16f to Color(0xB30A0A0F), 0.38f to tint.copy(alpha = 0.55f),
                0.62f to Color(0xD90C0C12), 0.80f to Color(0xF508080C), 1f to Color(0xFF07070A)
            )))
            val p1 = Offset(size.width * 0.5f, size.height * 0.40f)
            drawCircle(Brush.radialGradient(listOf(saturated.copy(alpha = 0.34f), Color.Transparent), center = p1, radius = size.width * 0.95f), radius = size.width * 0.95f, center = p1)
            val p2 = Offset(size.width * 0.96f, size.height * 0.22f)
            drawCircle(Brush.radialGradient(listOf(Palette.Accent.copy(alpha = 0.14f), Color.Transparent), center = p2, radius = size.width * 0.6f), radius = size.width * 0.6f, center = p2)
        }

        if (song == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("还没有播放中的歌曲", color = Palette.TextSecondary) }
            return@Box
        }

        Column(Modifier.fillMaxSize().graphicsLayer {
            // v2.2.11 补：拖动期间内容直接可见（alpha=1、无错峰/上移），页面只是从屏幕底部平移出来；松手后由打开动画 reveal 接管
            val rv = if (npDragging) 1f else reveal.value
            alpha = rv
            translationY = if (npDragging) 0f else (1f - rv) * 18.dp.toPx()
        }) {
            // ---------- 顶部栏（下拉手势由整页 NowPlayingSheet 根布局统一处理） ----------
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(38.dp).height(4.dp).clip(CircleShape).background(Color(0x55FFFFFF)))
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RoundIconButton(size = 42.dp, background = Color(0x1FFFFFFF), border = Color(0x1FFFFFFF), onClick = {
                        Unit
                        onCollapse()
                    }) { Icon(Icons.Rounded.KeyboardArrowDown, "收起", tint = Color.White, modifier = Modifier.size(26.dp)) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Eyebrow("NOW PLAYING", Color(0xCCFFFFFF))
                        val sub = buildString {
                            append(if (song.isLocal) "本地文件" else Sources.label(song.source))
                            append(" · ")
                            append(song.album.ifBlank { "未知专辑" })
                        }
                        Text(sub, color = Color(0xB3FFFFFF), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // v2.2.18（对齐 Android）：播放页顶部栏心形收藏（与「我的歌单」同源；点按弹一下）
                    val fav = app.store.isRecorded(song.source, song.id)
                    val favScale = remember { Animatable(1f) }
                    val heartScope = rememberCoroutineScope()
                    RoundIconButton(size = 40.dp, background = if (fav) Palette.Bad.copy(alpha = 0.18f) else Color(0x1FFFFFFF), border = if (fav) Palette.Bad.copy(alpha = 0.5f) else Color(0x1FFFFFFF), onClick = {
                        if (!song.isLocal) app.toggleRecord(song)
                        heartScope.launch {
                            favScale.snapTo(0.78f)
                            favScale.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMedium))
                        }
                    }) {
                        Icon(
                            if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            if (fav) "已收藏（点击移出我的歌单）" else "收藏到我的歌单",
                            tint = if (fav) Palette.Bad else Color.White,
                            modifier = Modifier.size(21.dp).graphicsLayer { scaleX = favScale.value; scaleY = favScale.value }
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Row(modifier = Modifier.clip(CircleShape).background(Color(0x1FFFFFFF)).border(1.dp, Color(0x1FFFFFFF), CircleShape).padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
                        ViewModePill("封面", !showLyrics) { Unit; onShowLyrics(false) }
                        ViewModePill("歌词", showLyrics) { Unit; onShowLyrics(true) }
                    }
                    Spacer(Modifier.width(8.dp))
                    RoundIconButton(size = 40.dp, background = Color(0x1FFFFFFF), border = Color(0x1FFFFFFF), onClick = onOpenQueue) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, "播放队列", tint = Color.White, modifier = Modifier.size(21.dp))
                    }
                }
            }

            // ---------- 中部：封面 或 歌词 ----------
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Crossfade(targetState = showLyrics, animationSpec = tween(320), label = "coverLyrics") { lyricsMode ->
                    if (!lyricsMode) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            AlbumCover(
                                song = song, isPlaying = isPlaying, tint = albumColor, busy = resolving || buffering,
                                resolved = resolved, playingLocal = playingLocal,
                                gesturesEnabled = app.settings.state.value.gesturesEnabled,
                                onSwipeNext = {
                                    Unit
                                    app.playback.next()
                                },
                                onSwipePrev = {
                                    Unit
                                    app.playback.previous()
                                },
                                onClick = {
                                    Unit
                                    onShowLyrics(!showLyrics)
                                }
                            )
                        }
                    } else {
                        Box(Modifier.fillMaxSize()) {
                            LyricsPanelHost(
                                app = app, lyric = lyric, lyricIndex = lyricIndex, tint = albumColor,
                                fontScale = lyricScale, onSeekLine = { ms -> app.playback.seekTo(ms) },
                                expanded = fullLyrics, refined = refinedLyrics,
                                modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp)
                            )
                            // 歌词样式切换：沉浸（上一句/当前句/下一句）/ 逐行滚动
                            Row(
                                modifier = Modifier.align(Alignment.TopStart).padding(top = 6.dp, start = 10.dp).clip(CircleShape)
                                    .background(Color(0x991C1A18)).border(1.dp, Color(0x33FFFFFF), CircleShape)
                                    .pressScale(0.93f, true) {
                                        Unit
                                        app.settings.update { it.copy(refinedLyrics = !refinedLyrics) }
                                        app.showToast(if (!refinedLyrics) "歌词：沉浸模式" else "歌词：逐行滚动")
                                    }.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Lyrics, "歌词样式", tint = Color(0xE6FFFFFF), modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (refinedLyrics) "逐行" else "沉浸", color = Color(0xE6FFFFFF), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                            // 展开为全屏歌词 / 收起（顶部右侧小胶囊）
                            Row(
                                modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 10.dp).clip(CircleShape)
                                    .background(Color(0x991C1A18)).border(1.dp, Color(0x33FFFFFF), CircleShape)
                                    .pressScale(0.93f, true) { Unit; fullLyrics = !fullLyrics }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(if (fullLyrics) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull, if (fullLyrics) "收起歌词" else "全屏歌词", tint = Color(0xE6FFFFFF), modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (fullLyrics) "收起" else "全屏", color = Color(0xE6FFFFFF), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                        }
                    }
                }
            }

            // ---------- 错误提示条 ----------
            AnimatedVisibility(visible = error != null, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
                val msg = error
                if (msg != null) {
                    Row(
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(Palette.Bad.copy(alpha = 0.16f)).border(1.dp, Palette.Bad.copy(alpha = 0.45f), RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.ErrorOutline, "播放出错", tint = Palette.Bad, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(msg, color = Color(0xFFFFC9D0), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(8.dp))
                        Row(
                            Modifier.clip(CircleShape).background(Palette.Bad).pressScale(0.92f, true) { app.playback.retryCurrent() }.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Refresh, "重试", tint = Color.White, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("重试", color = Color.White, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // ---------- 歌曲信息 + 音质/大小标签（全屏歌词时隐藏，把整屏让给歌词） ----------
            if (!fullLyrics) Column(Modifier.fillMaxWidth().padding(horizontal = 26.dp)) {
                Text(song.title, color = Color.White, style = MaterialTheme.typography.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString {
                        append(song.artist)
                        if (song.album.isNotBlank()) append("  —  ").append(song.album)
                    },
                    color = Color(0xB8FFFFFF), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(12.dp))
                if (restored && !isPlaying) {
                    Row(
                        modifier = Modifier.padding(bottom = 8.dp).clip(CircleShape).background(Palette.Accent.copy(alpha = 0.18f)).border(1.dp, Palette.Accent.copy(alpha = 0.5f), CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.History, "上次播放进度", tint = Palette.Accent2, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(5.dp))
                        // 已还原待播时进度不变 → 直接读 value，不订阅 StateFlow（避免整页随 ticker 重组）
                        Text("上次播放到 ${com.wxmusic.app.core.Text.fmtTime((app.playback.positionMs.value / 1000).toInt())}，点播放继续", color = Palette.Accent2, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                    }
                }
                NowPlayingQualityRow(app = app, song = song, resolved = resolved, playingLocal = playingLocal, onQualityClick = { qualitySheetOpen = true })
                Spacer(Modifier.height(14.dp))
            }

            if (fullLyrics) {
                // 全屏歌词：仅保留细进度条 + 迷你控制条
                Spacer(Modifier.height(4.dp))
                LyricsMiniControlsHost(app = app, isPlaying = isPlaying, busy = resolving || buffering, song = song, accent = progressAccentOf(albumColor))
            }
            // ---------- 进度条 ----------
            if (!fullLyrics) SeekBarHost(
                app = app,
                enabled = !resolving,
                songDurationMs = song.duration * 1000L,
                accent = progressAccentOf(albumColor),
                onUserSeek = { Unit },
                modifier = Modifier.padding(horizontal = 24.dp)
            )

            // ---------- 控制按钮 ----------
            if (!fullLyrics) Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val modeIcon = when (playMode) {
                    PlayMode.ORDER -> Icons.Rounded.Repeat
                    PlayMode.REPEAT_ONE -> Icons.Rounded.RepeatOne
                    PlayMode.SHUFFLE -> Icons.Rounded.Shuffle
                }
                val modeColor = if (playMode == PlayMode.ORDER) Color(0xCCFFFFFF) else Palette.Accent2
                RoundIconButton(size = 44.dp, background = Color.Transparent, onClick = {
                    Unit
                    app.showToast(app.playback.cyclePlayMode().label)
                }) { Icon(modeIcon, playMode.label, tint = modeColor, modifier = Modifier.size(23.dp)) }

                RoundIconButton(size = 58.dp, background = Color(0x1FFFFFFF), border = Color(0x24FFFFFF), onClick = { app.playback.previous() }) {
                    Icon(Icons.Rounded.SkipPrevious, "上一首", tint = Color.White, modifier = Modifier.size(34.dp))
                }

                PlayPauseOrb(isPlaying = isPlaying, busy = resolving || buffering, onClick = { app.playback.togglePlayPause() })

                RoundIconButton(size = 58.dp, background = Color(0x1FFFFFFF), border = Color(0x24FFFFFF), onClick = { app.playback.next() }) {
                    Icon(Icons.Rounded.SkipNext, "下一首", tint = Color.White, modifier = Modifier.size(34.dp))
                }

                val speedLabel = when {
                    abs(speed - 1f) < 0.01f -> "1.0x"
                    abs(speed - 0.75f) < 0.01f -> "0.75x"
                    else -> String.format(Locale.ROOT, "%.2f".trimEnd('0').let { if (it.endsWith(".")) it + "0" else it }, speed).trimEnd('0').let { if (it.endsWith(".")) it + "0x" else it + "x" }
                }
                RoundIconButton(size = 44.dp, background = Color.Transparent, onClick = {
                    Unit
                    val speeds = listOf(1f, 1.25f, 1.5f, 2f, 0.75f, 0.5f)
                    val next = speeds[(speeds.indexOfFirst { abs(it - speed) < 0.01f } + 1) % speeds.size]
                    app.playback.setSpeed(next)
                    app.showToast("倍速 ${next}x")
                }) {
                    Text(speedLabel, color = if (abs(speed - 1f) > 0.01f) Palette.Accent2 else Color(0xCCFFFFFF), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold, fontSize = 13.sp))
                }
            }

            // ---------- 音量 ----------
            if (!fullLyrics) Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val volIcon = if (volume <= 0.01f) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp
                Icon(volIcon, "音量", tint = Color(0xCCFFFFFF), modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(12.dp))
                VolumeSlider(value = volume, onChange = { app.playback.setVolume(it) }, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Text("${(volume * 100).roundToInt()}%", color = Color(0x99FFFFFF), style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), modifier = Modifier.width(38.dp), textAlign = TextAlign.End)
            }
            if (!fullLyrics) Spacer(Modifier.height(12.dp)) else Spacer(Modifier.height(8.dp))
        }
        // 音质选择底部弹层（点「音质胶囊」打开）
        if (qualitySheetOpen) PlaybackQualityDialog(app = app, song = song, onDismiss = { qualitySheetOpen = false })
    }
}

/** v2.1.4：进度条宿主 —— 只在这里订阅 100ms 的 position/duration/buffered，重组范围限定在进度条本身 */
@Composable
private fun SeekBarHost(app: WxApp, enabled: Boolean, songDurationMs: Long, accent: Color, onUserSeek: () -> Unit, modifier: Modifier = Modifier) {
    val position by app.playback.positionMs.collectAsState()
    val duration by app.playback.durationMs.collectAsState()
    val buffered by app.playback.bufferedMs.collectAsState()
    val isPlaying by app.playback.isPlaying.collectAsState()
    val gestures by app.settings.state.collectAsState()
    val durMs = if (duration > 0) duration else songDurationMs
    ColorOSSeekBar(
        positionMs = position,
        durationMs = durMs,
        bufferedMs = buffered,
        enabled = enabled,
        playing = isPlaying,
        accent = accent,
        reducedFx = app.settings.state.value.perfMode,
        onSeek = { ms ->
            app.playback.seekTo(ms)
            onUserSeek()
        },
        onDoubleTapSeek = if (gestures.gesturesEnabled) { delta ->
            app.playback.seekBy(delta)
            onUserSeek()
        } else null,
        modifier = modifier
    )
}

/** v2.1.4：歌词宿主 —— 只在这里订阅 position，避免整页重组 */
@Composable
private fun LyricsPanelHost(
    app: WxApp, lyric: com.wxmusic.app.player.PlaybackController.LyricState, lyricIndex: Int, tint: Color,
    fontScale: Float, onSeekLine: (Long) -> Unit, expanded: Boolean, refined: Boolean, modifier: Modifier = Modifier
) {
    val position by app.playback.positionMs.collectAsState()
    LyricsPanel(
        lyric = lyric, lyricIndex = lyricIndex, positionMs = position, tint = tint,
        fontScale = fontScale, onSeekLine = onSeekLine, expanded = expanded, refined = refined, modifier = modifier
    )
}

/** v2.1.4：全屏歌词底部迷你条宿主 —— 订阅 position/duration */
@Composable
private fun LyricsMiniControlsHost(app: WxApp, isPlaying: Boolean, busy: Boolean, song: Song, accent: Color) {
    val position by app.playback.positionMs.collectAsState()
    val duration by app.playback.durationMs.collectAsState()
    LyricsMiniControls(app, isPlaying, busy, position, if (duration > 0) duration else song.duration * 1000L, song.title, song.artist, accent)
}

/** 全屏歌词底部的迷你控制条：歌名 + 细进度 + 上一首/播放/下一首 */
@Composable
private fun LyricsMiniControls(app: WxApp, isPlaying: Boolean, busy: Boolean, position: Long, duration: Long, songTitle: String, artist: String, accent: Color) {
    val frac = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(songTitle, color = Color.White, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(artist, color = Color(0xB3FFFFFF), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            RoundIconButton(size = 44.dp, background = Color(0x1FFFFFFF), border = Color(0x24FFFFFF), onClick = { app.playback.previous() }) {
                Icon(Icons.Rounded.SkipPrevious, "上一首", tint = Color.White, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(8.dp))
            RoundIconButton(size = 52.dp, background = Palette.Accent, onClick = { app.playback.togglePlayPause() }) {
                if (busy) LoadingRing(size = 24.dp, color = Palette.Ink) else Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (isPlaying) "暂停" else "播放", tint = Palette.Ink, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(8.dp))
            RoundIconButton(size = 44.dp, background = Color(0x1FFFFFFF), border = Color(0x24FFFFFF), onClick = { app.playback.next() }) {
                Icon(Icons.Rounded.SkipNext, "下一首", tint = Color.White, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        // v2.1.0/2.1.2：与 ColorOS 系统一致的白色细线进度（2dp，无 thumb）
        ColorOSProgressTrack(frac, modifier = Modifier.fillMaxWidth(), height = 2.dp, accent = accent)
    }
}

/** 顶部栏的 封面/歌词 小胶囊：选中为暖白实心墨字 */
@Composable
private fun ViewModePill(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) Palette.TextPrimary else Color.Transparent, tween(180), label = "pill")
    Box(
        modifier = Modifier.clip(CircleShape).background(bg).pressScale(0.92f, true, onClick).padding(horizontal = 13.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (selected) Palette.Ink else Color(0xB3FFFFFF), style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium))
    }
}

/**
 * 专辑封面（不再画仿黑胶）：圆角大封面 + 投影；播放时缓慢呼吸并带一圈金色光晕，
 * 暂停时轻微上浮回弹；解析/缓冲时中心显示进度环。点击可切到歌词。
 */
@Composable
private fun AlbumCover(
    song: Song, isPlaying: Boolean, tint: Color, busy: Boolean, resolved: ResolvedUrl?, playingLocal: Boolean,
    gesturesEnabled: Boolean, onSwipeNext: () -> Unit, onSwipePrev: () -> Unit,
    onClick: () -> Unit
) {
    // v2.1.2：装饰呼吸动画改为 30fps 节流 + 仅播放中运行（暂停/不可见时协程退出 → 零帧请求）
    val glowPhase = rememberAmbientPhase(active = isPlaying, periodMs = 2800, fps = 30)
    val glow = 0.35f + 0.65f * waveOf(glowPhase)
    val breath = 1f + 0.018f * waveOf(glowPhase)
    val lift by animateFloatAsState(if (isPlaying) 1f else 0.985f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessLow), label = "lift")
    // 切换封面时的交叉淡入 + 轻微放大
    val appear = remember(song.key) { Animatable(0.92f) }
    LaunchedEffect(song.key) { appear.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)) }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val maxD = minOf(maxWidth.value, maxHeight.value)
        val d = (maxD * 0.74f).coerceIn(150f, 310f).dp
        Box(contentAlignment = Alignment.Center) {
            // 暖色底光（随音乐呼吸）
            Canvas(Modifier.size(d + 110.dp)) {
                val ga = (if (isPlaying) 0.50f else 0.26f) * glow
                drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = ga), Color.Transparent)), radius = size.minDimension / 2)
            }
            // 封面下方的“倒影/投影”椭圆
            Canvas(Modifier.size(d).offset(y = d + 10.dp).height(36.dp).width(d * 0.8f)) {
                drawOval(Brush.radialGradient(listOf(Color(0x99000000), Color.Transparent), center = Offset(size.width / 2, size.height / 2), radius = size.width / 2))
            }
            Box(
                modifier = Modifier
                    .size(d)
                    .graphicsLayer {
                        val s = lift * appear.value * (if (isPlaying) breath else 1f)
                        scaleX = s; scaleY = s
                    }
                    // v2.2.4：去掉双击封面播放/暂停（用户反馈没人这样用）；单击仍切封面↔歌词，无双击等待延迟
                    .pressScale(0.97f, true, onClick = onClick)
                    .pointerInput(gesturesEnabled, song.key) {
                        if (!gesturesEnabled) return@pointerInput
                        // v2.1.1：封面区左右滑→上一首/下一首（水平方向识别；垂直下拉收起由父层处理）
                        var acc = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { acc = 0f },
                            onDragCancel = { acc = 0f },
                            onDragEnd = {
                                val threshold = 56.dp.toPx()
                                if (acc <= -threshold) onSwipeNext() else if (acc >= threshold) onSwipePrev()
                                acc = 0f
                            },
                            onHorizontalDrag = { change, drag ->
                                change.consume()
                                acc += drag
                            }
                        )
                    }
                    .clip(RoundedCornerShape(28.dp))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(28.dp))
            ) {
                CoverImage(song, Modifier.fillMaxSize(), RoundedCornerShape(28.dp))
                // 顶部柔光
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x22FFFFFF), Color.Transparent, Color(0x33000000)))))
                if (busy) {
                    Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                        LoadingRing(size = 38.dp, stroke = 3.dp, color = Palette.Accent2)
                    }
                }
            }
            // 封面角标：以实际解析到的音质为准（解析中显示目标音质），并带上文件大小
            val actual = resolved?.quality?.takeIf { it.isNotBlank() && it != "local" }
            val badgeText = when {
                busy -> "正在解析 ${Quality.badge(song.qualities.firstOrNull() ?: Quality.FLAC)}…"
                playingLocal -> "本地文件${resolved?.quality?.takeIf { it.isNotBlank() && it != "local" }?.let { " · " + Quality.badge(it) } ?: ""} · 0 积分"
                actual != null -> {
                    val lossless = Quality.isLossless(actual)
                    val size = resolved.size.takeIf { it > 0 } ?: QualityPlan.availableSize(song.qualityInfo, actual)
                    (if (lossless) "无损音质 · ${Quality.badge(actual)}" else "${Quality.badge(actual)} · ${Quality.levelText(actual)}") + (if (size > 0) " · " + Text.fmtSize(size) else "")
                }
                else -> null
            }
            if (badgeText != null) {
                val good = busy || playingLocal || (actual != null && Quality.isLossless(actual))
                Row(
                    modifier = Modifier.align(Alignment.TopStart).offset(x = 6.dp, y = 4.dp).clip(CircleShape).background(Color(0xCC0A0A0F)).border(1.dp, Color(0x33FFFFFF), CircleShape).padding(horizontal = 11.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(if (good) Palette.Good else Palette.Accent2))
                    Spacer(Modifier.width(6.dp))
                    Text(badgeText, color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.5.sp))
                }
            }
        }
    }
}

/** 大播放按钮：琥珀渐变圆 + 按压缩放 + 播放时呼吸光环 */
@Composable
private fun PlayPauseOrb(isPlaying: Boolean, busy: Boolean, onClick: () -> Unit) {
    // v2.1.2：光环呼吸改为 30fps 节流 + 仅播放中运行
    val orbPhase = rememberAmbientPhase(active = isPlaying && !busy, periodMs = 2800, fps = 30)
    val breathe = 1f + 0.14f * waveOf(orbPhase)
    Box(contentAlignment = Alignment.Center) {
        if (isPlaying && !busy) {
            Canvas(Modifier.size(96.dp).graphicsLayer { scaleX = breathe; scaleY = breathe; alpha = ((1.14f - breathe) / 0.14f).coerceIn(0f, 1f) * 0.7f }) {
                drawCircle(Brush.radialGradient(listOf(Palette.Accent.copy(alpha = 0.45f), Color.Transparent)), radius = size.minDimension / 2)
            }
        }
        Box(
            modifier = Modifier
                .pressScale(0.88f, true, onClick)
                .size(78.dp)
                .clip(CircleShape)
                .background(Palette.BrandGradient)
                .border(1.5.dp, Color(0x55FFFFFF), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(targetState = busy to isPlaying, transitionSpec = { (scaleIn(spring(dampingRatio = 0.5f)) + fadeIn(tween(120))) togetherWith (scaleOut(tween(120)) + fadeOut(tween(120))) }, label = "orbIcon") { st ->
                when {
                    st.first -> LoadingRing(size = 30.dp, stroke = 3.dp, color = Palette.Ink)
                    st.second -> Icon(Icons.Rounded.Pause, "暂停", tint = Palette.Ink, modifier = Modifier.size(40.dp))
                    else -> Icon(Icons.Rounded.PlayArrow, "播放", tint = Palette.Ink, modifier = Modifier.size(42.dp))
                }
            }
        }
    }
}

/**
 * 正在播放页的音质区（参考 QQ 音乐：封面下方显眼的「音质」胶囊按钮）：
 * - 主按钮：当前实际音质 + 等级 + 大小/码率 + ▾（如「音质 · 母带 臻品母带 · 200 MB ▾」/「FLAC 无损 · 34 MB ▾」）——
 *   一眼可见、点一下直接弹出底部音质选择弹层（7 档，不可用置灰+原因），无需找小字入口
 * - 副标签：来源 · 本地/QMC 解密/缓存命中/降级提示等小标签
 */
@Composable
private fun NowPlayingQualityRow(app: WxApp, song: Song, resolved: ResolvedUrl?, playingLocal: Boolean, onQualityClick: () -> Unit) {
    val settings by app.settings.state.collectAsState()
    val actualQ = resolved?.quality?.takeIf { it.isNotBlank() && it != "local" }
    val pref = app.songPrefs[song.key] ?: settings.defaultQuality
    val infos = song.qualityInfo
    // 主按钮文案：实际音质（解析完成后）或 首选档位（解析中/还原待播）
    val mainQ = actualQ ?: if (song.isLocal) "" else pref
    val lossless = mainQ.isNotBlank() && Quality.isLossless(mainQ)
    val pillColor = when {
        playingLocal || resolved?.encryption == "qmc" -> Palette.Good
        lossless -> Palette.Good
        mainQ == "320k" || mainQ == "192k" -> Palette.Accent2
        else -> Palette.TextSecondary
    }
    val title = when {
        playingLocal -> "本地文件" + resolved?.quality?.takeIf { it.isNotBlank() && it != "local" }?.let { " · " + Quality.badge(it) }.orEmpty()
        actualQ != null -> Quality.levelText(actualQ).ifBlank { Quality.badge(actualQ) }
        song.isLocal -> "本地文件"
        else -> Quality.levelText(pref).ifBlank { Quality.badge(pref) } + " · 待解析"
    }
    val sub = when {
        playingLocal -> resolved?.ext?.uppercase(Locale.ROOT).orEmpty().takeIf { it.isNotBlank() } ?: "0 积分"
        actualQ != null -> {
            val size = (resolved?.size ?: 0L).takeIf { it > 0 } ?: QualityPlan.availableSize(infos, actualQ)
            val br = (resolved?.bitrate ?: 0).takeIf { it > 0 } ?: QualityPlan.availableBitrate(infos, actualQ)
            when {
                resolved?.encryption == "qmc" -> "QMC 实时解密" + if (size > 0) " · " + Text.fmtSize(size) else ""
                size > 0 -> Quality.badge(actualQ) + " · " + Text.fmtSize(size)
                br > 0 -> Quality.badge(actualQ) + " · " + Text.fmtBitrateKbps(br)
                else -> Quality.badge(actualQ)
            }
        }
        else -> {
            val size = QualityPlan.availableSize(infos, pref)
            if (size > 0) Text.fmtSize(size) + " · 按当前歌单解析" else "按所选档位解析 · 点此切换"
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 音质胶囊主按钮
            Row(
                modifier = Modifier.clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(pillColor.copy(alpha = 0.26f), Color(0x14FFFFFF))))
                    .border(1.dp, pillColor.copy(alpha = 0.62f), CircleShape)
                    .pressScale(0.95f, true, onQualityClick)
                    .padding(start = 6.dp, end = 11.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.clip(CircleShape).background(pillColor.copy(alpha = 0.92f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text("音质", color = Palette.Ink, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold, fontSize = 10.5.sp, letterSpacing = 0.5.sp), maxLines = 1)
                }
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(title, color = Color.White, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(sub, color = Color(0xB8FFFFFF), style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Rounded.ExpandMore, "音质详情", tint = pillColor, modifier = Modifier.size(20.dp))
            }
            // 次级信息标签（来源 / QMC / 缓存命中 / 降级）
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    SmallPill(if (song.isLocal) "本地" else Sources.label(song.source), if (playingLocal) Palette.Good else Color(0xFFD9D2C6))
                    if (resolved?.encryption == "qmc") SmallPill("QMC 解密", Palette.Accent2)
                    if (resolved?.fromCache == true && !playingLocal) SmallPill("缓存命中 · 0 积分", Palette.Accent2)
                    if (playingLocal) SmallPill("0 积分", Palette.Good)
                }
                if (!playingLocal && resolved != null && resolved.note.isNotBlank() && resolved.encryption != "qmc") {
                    Text(resolved.note, color = Palette.Warn, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (playingLocal || song.isLocal) {
            // 本地文件没有在线音质档位，不显示切换
        }
    }
}

@Composable
private fun SmallPill(text: String, color: Color) {
    Box(
        Modifier.clip(RoundedCornerShape(7.dp)).background(Color(0x1FFFFFFF)).border(1.dp, color.copy(alpha = if (color == Color(0xFFD9D2C6)) 0.22f else 0.38f), RoundedCornerShape(7.dp)).padding(horizontal = 7.dp, vertical = 2.5.dp)
    ) { Text(text, color = color, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp), maxLines = 1, softWrap = false) }
}

// ====================================================================== 进度条（拖动时显示预览时间与剩余时间，松手 seek）

@Composable
private fun SeekBar(positionMs: Long, durationMs: Long, bufferedMs: Long, enabled: Boolean, onSeek: (Long) -> Unit, modifier: Modifier = Modifier, onDoubleTapSeek: ((Long) -> Unit)? = null) {
    // v2.1.0：统一 ColorOS 风格（细轨道 + 柔和光点 + 平滑跟随）；v2.1.1：双击左/右快退/快进（由设置开关控制）
    ColorOSSeekBar(
        positionMs = positionMs,
        durationMs = durationMs,
        bufferedMs = bufferedMs,
        enabled = enabled,
        playing = true,
        onSeek = onSeek,
        onDoubleTapSeek = onDoubleTapSeek,
        modifier = modifier
    )
}

// ====================================================================== 音量滑块

@Composable
private fun VolumeSlider(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .height(30.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { off -> onChange((off.x / size.width).coerceIn(0f, 1f)) },
                    onHorizontalDrag = { change, _ -> change.consume(); onChange((change.position.x / size.width).coerceIn(0f, 1f)) }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { off -> onChange((off.x / size.width).coerceIn(0f, 1f)) }
            }
    ) {
        val cy = size.height / 2
        val h = 3.5.dp.toPx()
        val r = CornerRadius(h / 2, h / 2)
        drawRoundRect(Color(0x26FFFFFF), Offset(0f, cy - h / 2), Size(size.width, h), r)
        val w = size.width * value.coerceIn(0f, 1f)
        drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFFFF9A3C), Color(0xFFFFC46B))), Offset(0f, cy - h / 2), Size(w.coerceAtLeast(h), h), r)
        drawCircle(Color(0xFFFFF4E0), radius = 6.5.dp.toPx(), center = Offset(w.coerceIn(6.5.dp.toPx(), size.width - 6.5.dp.toPx()), cy))
    }
}

// ====================================================================== 歌词面板（锚点居中 · 可靠自动滚动 · 手动滚动暂停跟随 · 逐行动画）

/**
 * 歌词面板（参考 QQ 音乐 / Apple Music / 椒盐音乐 的「当前行固定居中」体验）：
 * 1. 锚点布局：LazyColumn 顶部/底部 contentPadding = 视口高度/2 - 半行高，使任意一行都能滚动到视口正中；
 *    当前行始终垂直居中于此区域（BoxWithConstraints 取真实容器高度，横竖屏/分屏/字号缩放都准确）。
 * 2. 可靠自动滚动：lyricIndex 变化 → 把当前行滚动到锚点位置，并按 layoutInfo 里该 item 的真实 offset/高度
 *    计算微调量（LyricFollow.centerDelta），再等两帧校正一次（当前行加粗放大导致行高变化后仍保持正中）；
 *    首次进入歌词 / 切歌 / 加载完成 → 直接无动画定位到当前行。
 * 3. 手动滚动：检测到用户拖动/惯性（isScrollInProgress 且非程序滚动）→ 暂停自动跟随；停止 3 秒后自动恢复并回到当前行。
 * 4. 点击任意行 → 跳转到该行时间并立即居中。
 * 5. 逐行动画：当前行 21.5sp 加粗 + 暖金渐变 + 轻微放大回弹，上下行按距离递减透明度，长行自动换行不截断。
 */
@Composable
fun LyricsPanel(
    lyric: com.wxmusic.app.player.PlaybackController.LyricState,
    lyricIndex: Int,
    positionMs: Long,
    tint: Color,
    fontScale: Float = 1f,
    onSeekLine: (Long) -> Unit,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Center,
    expanded: Boolean = false,
    refined: Boolean = false
) {
    val timed = lyric.lines.isNotEmpty()
    val plainLines = remember(lyric.plain) { lyric.plain.split('\n').map { it.trim() }.filter { it.isNotBlank() }.map { LrcLine(-1, it) } }
    val lines: List<LrcLine> = if (timed) lyric.lines else plainLines
    val count = lines.size

    when {
        lyric.loading && count == 0 -> {
            Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                LoadingRing(size = 30.dp, stroke = 2.5.dp)
                Spacer(Modifier.height(14.dp))
                Text("歌词加载中…", color = Color(0xB3FFFFFF), style = MaterialTheme.typography.bodyMedium)
            }
        }
        count == 0 -> {
            Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0x1FFFFFFF)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Lyrics, "暂无歌词", tint = Color(0x99FFFFFF), modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text(if (lyric.error.isNotBlank() && lyric.error != "暂无歌词") lyric.error else "暂无歌词，请欣赏", color = Color(0xCCFFFFFF), style = MaterialTheme.typography.titleMedium)
            }
        }
        refined && LyricFollow.shouldRefine(lines, timed) -> LyricsRefinedView(
            lines = lines, lyricIndex = lyricIndex, positionMs = positionMs, tint = tint, fontScale = fontScale,
            onSeekLine = onSeekLine, modifier = modifier, expanded = expanded
        )
        else -> LyricsAnchoredList(
            lines = lines, timed = timed, lyricIndex = lyricIndex, tint = tint, fontScale = fontScale,
            align = textAlign, onSeekLine = onSeekLine, modifier = modifier, expanded = expanded, refined = false
        )
    }
}

/**
 * 沉浸式歌词（参考 QQ 音乐 / Apple Music）：
 * - 上半：上一句（轻量淡化，可点：回到上一句）；中间：当前句大字暖金渐变 + 译文 + 本句时间进度条；下半：下一句（稍亮，可点跳到下一句）
 * - 当前句切换用 AnimatedContent（上滑淡入），进度条随播放平滑推进；无歌词索引（首句前）时把第 1 句作为「即将唱到」显示
 */
@Composable
private fun LyricsRefinedView(
    lines: List<LrcLine>,
    lyricIndex: Int,
    positionMs: Long,
    tint: Color,
    fontScale: Float,
    onSeekLine: (Long) -> Unit,
    modifier: Modifier,
    expanded: Boolean
) {
    val n = lines.size
    val fs = fontScale.coerceIn(0.8f, 1.4f) * if (expanded) 1.08f else 1f
    val curIdx = when {
        lyricIndex < 0 -> 0
        else -> lyricIndex.coerceAtMost(n - 1)
    }
    val upcoming = lyricIndex < 0
    val cur = lines[curIdx]
    val prevIdx = if (upcoming) -1 else curIdx - 1
    val prev = if (prevIdx >= 0) lines[prevIdx] else null
    val next = lines.getOrNull(curIdx + 1)
    val curStart = cur.timeMs
    val curEnd = next?.timeMs?.takeIf { it > curStart } ?: (curStart + 6000L)
    val lineFrac = if (upcoming) 0f else ((positionMs - curStart).toFloat() / (curEnd - curStart).toFloat()).coerceIn(0f, 1f)
    // 长句自动降字号（v1.4.0）：当前句 >18 字 29→24sp、>26 字 29→21sp；>34 字 18sp（长英文按字符数同样生效），避免两行把进度条挤走
    val baseCur = if (expanded) 33f else 29f
    val curFontSp = when {
        cur.text.length > 34 -> 18f
        cur.text.length > 26 -> 21f
        cur.text.length > 18 -> 24f
        else -> baseCur
    }
    val curLineSp = (curFontSp * 1.34f)

    BoxWithConstraints(modifier = modifier.fillMaxSize().clipToBounds()) {
        // 背景暖光（随主色），比逐行模式更克制
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width * 0.5f, size.height * 0.34f)
            drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.30f), Color.Transparent), center = c, radius = size.width * 0.85f), radius = size.width * 0.85f, center = c)
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) {
            // ---------- 上一句 ----------
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                AnimatedContent(
                    targetState = prev?.let { it.timeMs to it.text } ?: (-1L to ""),
                    transitionSpec = { (fadeIn(tween(420)) + slideInVertically(tween(420, easing = FastOutSlowInEasing)) { -it / 3 }) togetherWith fadeOut(tween(240)) },
                    label = "lyPrev"
                ) { (t, txt) ->
                    if (txt.isBlank()) {
                        Row(
                            modifier = Modifier.pressScale(0.95f, true) { if (!upcoming) onSeekLine((lines.getOrNull(curIdx)?.timeMs ?: 0L).coerceAtLeast(0L)) }.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Replay10, "重听当前句", tint = Color(0x66FFFFFF), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("点击「上一句」重听这一句", color = Color(0x66FFFFFF), style = MaterialTheme.typography.bodySmall.copy(fontSize = (14.5f * fs).sp), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().pressScale(0.97f, true) { onSeekLine(t) }.padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Replay10, "重听上一句", tint = Palette.Accent2.copy(alpha = 0.75f), modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("上一句", color = Palette.Accent2.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(txt, color = Color(0x8CFFFFFF), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = (17.5f * fs).sp, lineHeight = (27f * fs).sp, textAlign = TextAlign.Center), maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            // ---------- 当前句 + 译文 + 句内进度 ----------
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                AnimatedContent(
                    targetState = Triple(cur.timeMs, cur.text, cur.translation),
                    transitionSpec = { (fadeIn(tween(360)) + slideInVertically(spring(dampingRatio = 0.82f, stiffness = 260f)) { it / 4 }) togetherWith fadeOut(tween(200)) },
                    label = "lyCur"
                ) { (_, txt, tr) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val bump = remember(cur.timeMs) { Animatable(0.94f) }
                        LaunchedEffect(cur.timeMs) { bump.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 240f)) }
                        if (upcoming) {
                            Text("即将开始", color = Palette.Accent.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp))
                            Spacer(Modifier.height(8.dp))
                        }
                        Text(
                            text = txt.ifBlank { "♪" },
                            modifier = Modifier.graphicsLayer { scaleX = bump.value; scaleY = bump.value },
                            style = androidx.compose.ui.text.TextStyle(
                                brush = if (upcoming) Brush.linearGradient(listOf(Color(0xCCFFFFFF), Color(0xB3FFE2B0))) else Brush.linearGradient(listOf(Color(0xFFFFF6E5), Color(0xFFFFC46B), Color(0xFFFFE2B0))),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = curFontSp.times(fs).sp,
                                lineHeight = curLineSp.times(fs).sp,
                                letterSpacing = 0.6.sp,
                                textAlign = TextAlign.Center,
                                shadow = androidx.compose.ui.graphics.Shadow(color = Color(0x66000000), offset = Offset(0f, 4f), blurRadius = 18f)
                            )
                        )
                        if (tr.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(tr, color = Palette.Accent2.copy(alpha = 0.95f), style = MaterialTheme.typography.titleMedium.copy(fontSize = (16.5f * fs).sp, lineHeight = (24f * fs).sp, textAlign = TextAlign.Center, fontWeight = FontWeight.Medium), maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                // 本句时间进度（卡拉 OK 式：已唱过的部分暖金）
                Box(Modifier.width(180.dp).height(3.dp).clip(CircleShape).background(Color(0x2EFFFFFF))) {
                    Box(Modifier.fillMaxWidth(if (upcoming) 0f else lineFrac.coerceAtLeast(0.02f)).height(3.dp).clip(CircleShape).background(Palette.BrandGradient))
                }
            }
            // ---------- 下一句 ----------
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                AnimatedContent(
                    targetState = next?.let { it.timeMs to it.text } ?: (-1L to ""),
                    transitionSpec = { (fadeIn(tween(420)) + slideInVertically(tween(420, easing = FastOutSlowInEasing)) { it / 3 }) togetherWith fadeOut(tween(240)) },
                    label = "lyNext"
                ) { (t, txt) ->
                    if (txt.isNotBlank()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().pressScale(0.97f, true) { onSeekLine(t) }.padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(txt, color = Color(0xB3FFFFFF), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = (19f * fs).sp, lineHeight = (29f * fs).sp, textAlign = TextAlign.Center), maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("下一句", color = Palette.Accent2.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                                Spacer(Modifier.width(5.dp))
                                Icon(Icons.Rounded.KeyboardArrowDown, "下一句", tint = Palette.Accent2.copy(alpha = 0.75f), modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
        }
        // 底部渐隐，避免文字贴边
        Box(Modifier.fillMaxWidth().height(56.dp).align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x800C0C12)))))
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LyricsAnchoredList(
    lines: List<LrcLine>,
    timed: Boolean,
    lyricIndex: Int,
    tint: Color,
    fontScale: Float,
    align: TextAlign,
    onSeekLine: (Long) -> Unit,
    modifier: Modifier,
    expanded: Boolean,
    refined: Boolean = false
) {
    val listState = rememberLazyListState()
    val count = lines.size
    val anchor = LyricFollow.anchorIndex(lyricIndex, count)

    // 自动跟随状态
    var autoFollow by remember { mutableStateOf(true) }
    var programmatic by remember { mutableStateOf(false) }
    var recenterTick by remember { mutableIntStateOf(0) }
    var userScrollTick by remember { mutableIntStateOf(0) }
    var firstDone by remember(lines) { mutableStateOf(false) }
    var lastAnchor by remember { mutableIntStateOf(-1) }

    BoxWithConstraints(modifier = modifier.fillMaxSize().clipToBounds()) {
        val density = LocalDensity.current
        val viewportH = constraints.maxHeight
        val spacing = if (expanded) 24.dp else 20.dp
        // 上下留白 = 半个视口 - 8dp：必须略大于「半视口 - 半行高」，这样即使第一行/最后一行在滚动边界，
        // 它的中心也略微越过正中、可再向前/向后滚动几 dp 精确对齐到正中（否则会被边界夹住而偏上/偏下）
        val edgePad = with(density) { (viewportH / 2 - 8.dp.toPx()).coerceAtLeast(0f).toDp() }

        // ---- 手动滚动检测：只认「用户手指拖动」（DragInteraction），程序自身的自动滚动不会误触发 ----
        LaunchedEffect(listState) {
            listState.interactionSource.interactions.collect { inter ->
                if (inter is androidx.compose.foundation.interaction.DragInteraction.Start) {
                    autoFollow = false
                }
            }
        }
        // 用户滚动（含惯性滑动）停下来后 → 3 秒后自动恢复跟随并回到当前句
        LaunchedEffect(listState) {
            snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
                if (!scrolling && !autoFollow) userScrollTick++
            }
        }
        LaunchedEffect(userScrollTick) {
            if (userScrollTick == 0) return@LaunchedEffect
            delay(LyricFollow.MANUAL_HOLD_MS)
            if (!listState.isScrollInProgress && !autoFollow) {
                autoFollow = true
                recenterTick++
            }
        }

        // ---- 当前行变化 → 锚点居中 ----
        LaunchedEffect(anchor, recenterTick, timed, count, viewportH) {
            if (!timed || count == 0 || viewportH <= 0) return@LaunchedEffect
            if (!autoFollow && recenterTick == 0) return@LaunchedEffect
            if (!autoFollow) return@LaunchedEffect
            val animate = firstDone && lastAnchor >= 0 && recenterTick == 0
            val from = lastAnchor
            programmatic = true
            try {
                // 初次：无动画直接定位；之后：平滑滚动（相邻行 ~380ms，大跨度 ~540ms）
                centerAnchor(listState, anchor, viewportH, animate = animate, durationMs = LyricFollow.scrollDurationMs(from.coerceAtLeast(0), anchor))
                firstDone = true
                lastAnchor = anchor
                // 等当前行字号/字重切换引发的行高变化完成重组布局后，再校正两次确保严格居中
                repeat(if (animate) 3 else 2) {
                    delay(if (animate) 80 else 48)
                    val info = listState.layoutInfo
                    val v = info.visibleItemsInfo.firstOrNull { it.index == anchor } ?: return@repeat
                    // 行顶边在容器中的真实位置 = visibleItemsInfo.offset - viewportStartOffset（顶部 contentPadding 计入 viewportStartOffset）
                    val d = LyricFollow.centerDelta(v.offset, v.size, viewportH, info.viewportStartOffset)
                    if (abs(d) > 1.5f) {
                        if (animate) listState.animateScrollBy(d, tween(140, easing = FastOutSlowInEasing)) else listState.scrollBy(d)
                    } else return@repeat
                }
            } catch (_: CancellationException) {
            } finally {
                programmatic = false
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(top = edgePad, bottom = edgePad),
            verticalArrangement = Arrangement.spacedBy(spacing)
        ) {
            itemsIndexed(lines, key = { i, l -> "$i-${l.timeMs}" }) { i, line ->
                val active = timed && i == lyricIndex
                val distance = if (!timed) 0 else if (lyricIndex < 0) abs(i) + 1 else abs(i - lyricIndex)
                LyricLineView(
                    line = line, active = active, distance = distance, timed = timed,
                    tint = tint, fontScale = fontScale, align = align, expanded = expanded,
                    modifier = Modifier.animateItem(),
                    onClick = {
                        if (timed && line.timeMs >= 0) {
                            // 点击跳转：恢复自动跟随并立即定位到该行
                            autoFollow = true
                            userScrollTick = 0
                            recenterTick++
                            onSeekLine(line.timeMs)
                        }
                    }
                )
            }
        }
        // 上下渐隐遮罩（不拦截触摸）
        Box(Modifier.fillMaxWidth().height(if (expanded) 96.dp else 64.dp).align(Alignment.TopCenter).background(Brush.verticalGradient(listOf(Color(0xE60A0A0F), Color(0xB30A0A0F).copy(alpha = 0.35f), Color.Transparent))))
        Box(Modifier.fillMaxWidth().height(if (expanded) 110.dp else 80.dp).align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x990C0C12), Color(0xE60C0C12)))))
        // 用户在浏览歌词时右侧显示「回到当前句」提示，方便一键回正
        AnimatedVisibility(visible = !autoFollow && timed, enter = fadeIn(tween(160)), exit = fadeOut(tween(160)), modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 14.dp)) {
            Row(
                modifier = Modifier.clip(CircleShape).background(Color(0xE61C1A18)).border(1.dp, Palette.Accent.copy(alpha = 0.55f), CircleShape)
                    .pressScale(0.93f, true) {
                        programmatic = true
                        recenterTick++
                        autoFollow = true
                    }.padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Lyrics, "歌词", tint = Palette.Accent2, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(5.dp))
                Text("回到当前句", color = Palette.Accent2, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
            }
        }
    }
}

/** 把 anchor 行滚到视口正中：目标行已可见 → 直接按真实 layoutInfo 计算微调量；不可见 → 先滚到它再微调 */
private suspend fun centerAnchor(listState: androidx.compose.foundation.lazy.LazyListState, anchor: Int, viewportH: Int, animate: Boolean, durationMs: Int) {
    fun deltaNow(): Float? {
        val info = listState.layoutInfo
        val v = info.visibleItemsInfo.firstOrNull { it.index == anchor } ?: return null
        return LyricFollow.centerDelta(v.offset, v.size, viewportH, info.viewportStartOffset)
    }
    var d = deltaNow()
    if (d == null) {
        if (animate) listState.animateScrollToItem(anchor) else listState.scrollToItem(anchor)
        withFrameNanos { }
        d = deltaNow()
        if (d == null) {
            // 极少见：目标行仍未测量（视口极小），再等一帧
            withFrameNanos { }
            d = deltaNow()
        }
    }
    if (d != null && abs(d) > 0.5f) {
        if (animate) listState.animateScrollBy(d, tween(durationMs, easing = FastOutSlowInEasing)) else listState.scrollBy(d)
    }
}

@Composable
private fun LyricLineView(
    line: LrcLine, active: Boolean, distance: Int, timed: Boolean, tint: Color, fontScale: Float, align: TextAlign, expanded: Boolean,
    modifier: Modifier = Modifier, onClick: () -> Unit
) {
    // 当前行：21.5sp 加粗 + 暖金渐变 + 轻微放大回弹；其他行 16.5sp，按与当前行的距离逐级变淡
    val scale by animateFloatAsState(if (active) 1.03f else 1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow), label = "lyScale")
    val alpha by animateFloatAsState(LyricFollow.lineAlpha(distance, timed), tween(360), label = "lyAlpha")
    val fs = fontScale.coerceIn(0.8f, 1.4f) * if (expanded) 1.06f else 1f
    val activeSize = (21.5f * fs).sp
    val idleSize = (16.5f * fs).sp
    val idleColor by animateColorAsState(Color(0xFFF5F1EA), tween(260), label = "lyColor")
    val interaction = remember { MutableInteractionSource() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 26.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.5f)
            }
            .clickable(interactionSource = interaction, indication = null, enabled = timed, onClick = onClick),
        horizontalAlignment = when (align) {
            TextAlign.Start -> Alignment.Start
            TextAlign.End -> Alignment.End
            else -> Alignment.CenterHorizontally
        }
    ) {
        if (active) {
            Text(
                text = line.text.ifBlank { "♪" },
                style = androidx.compose.ui.text.TextStyle(
                    brush = Brush.linearGradient(listOf(Color(0xFFFFF3DC), Color(0xFFFFC46B), Color(0xFFFFE2B0))),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = activeSize,
                    lineHeight = (30.5f * fs).sp,
                    letterSpacing = 0.4.sp,
                    textAlign = align
                )
            )
        } else {
            Text(
                text = line.text.ifBlank { "♪" },
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = idleSize, lineHeight = (25.5f * fs).sp, textAlign = align),
                color = idleColor
            )
        }
        if (line.translation.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = line.translation,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = ((if (active) 14f else 12.5f) * fs).sp, lineHeight = (20f * fs).sp, textAlign = align),
                color = if (active) Palette.Accent2.copy(alpha = 0.95f) else Color(0xFFA39E96)
            )
        }
    }
}
