package com.wxmusic.app.ui

import androidx.compose.ui.draw.scale
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wxmusic.app.WxApp
import com.wxmusic.app.core.PlayMode
import com.wxmusic.app.core.Quality
import com.wxmusic.app.core.Song
import kotlinx.coroutines.launch

/**
 * 播放队列底部抽屉（可下拉关闭）。
 * v1.4.0 真机闪退根因：抽屉开合动画用默认弹簧 `spring(dampingRatio = 0.86f)` —— 阻尼比 < 1 是欠阻尼，`animateTo(1f)` 会过冲到 > 1，
 * 而 `padding(bottom = ((1f - p) * heightPx).dp)` 在 p > 1 时得到**负数 padding** → Compose `PaddingElement` 抛
 * `IllegalArgumentException: Padding must be non-negative`（开抽屉时足够高帧率就触发；模拟器软件渲染有时只采到 1.0 附近所以没触发）。
 * 修复：① 所有由动画值派生的 padding/位移一律 clamp（`(1f - p).coerceIn(0f, 1f)`），并改为 `graphicsLayer.translationY`（可任意过冲、不参与布局重测）；
 * ② 抽屉动画改无过冲临界阻尼 `spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)`；
 * ③ 所有 collectAsStateWithLifecycle 提到 composable 顶层（原布局 lambda 中间调用两次）；列表 key 用位置唯一 key（避免重复 key 异常）、animateScrollToItem 加 `index < queue.size` 保护、队列项图标触控 ≥48dp。
 */
@Composable
fun QueueSheet(app: WxApp, visible: Boolean, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    // 所有状态收集都在 composable 顶层（不在布局 lambda / 条件分支里）
    val queue by app.playback.queue.collectAsState()
    val index by app.playback.index.collectAsState()
    val playMode by app.playback.playMode.collectAsState()
    val note by app.playback.continueNote.collectAsState()
    val settings by app.settings.state.collectAsState()
    val smartContinue = settings.smartContinue
    val progress = remember { Animatable(0f) }
    val screenH = 800.dp   // 桌面端：抽屉最大高度按窗口常见高度估算
    val heightPx = with(density) { (screenH * 0.72f).toPx() }
    // 列表状态与滚动 effect 也必须无条件调用（放在 if 早退之前，避免重组时槽位/协程不一致）
    val listState = rememberLazyListState()

    LaunchedEffect(visible) {
        // 临界阻尼弹簧（dampingRatio = 1f，无过冲）：progress 严格 ∈ [0, 1]
        if (visible) progress.animateTo(1f, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.001f))
        else progress.animateTo(0f, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium, visibilityThreshold = 0.001f))
    }
    LaunchedEffect(visible, index, queue.size) {
        if (visible && index in queue.indices) runCatching { listState.animateScrollToItem((index - 2).coerceAtLeast(0).coerceAtMost(queue.size - 1)) }
    }
    // v1.7.0：不用早退 return —— 用 if 包裹全部 UI（组合槽位稳定；state/effect 已在上面无条件调用）
    if (visible || progress.value > 0.001f) {
    val p = progress.value.coerceIn(0f, 1f)
    val autoCount = queue.count { it.queueTag == "auto" }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = p }.background(Color.Black.copy(alpha = 0.62f)).clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null
            ) { onDismiss() }
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = screenH * 0.72f)
                // 位移用 graphicsLayer（不参与布局；即便动画值过冲也不会出现负 padding）
                .graphicsLayer { translationY = (1f - progress.value) * heightPx }
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .background(Brush.verticalGradient(listOf(Color(0xCC1A1712), Color(0xD90D0C10), Color.White.copy(alpha = 0.02f))))
                .border(1.2.dp, GlassTokens.borderBrush, RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .glassHighlight(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                
        ) {
            Column(
                Modifier.fillMaxWidth().pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { change, drag ->
                            change.consume()
                            scope.launch { progress.snapTo((progress.value - drag / heightPx).coerceIn(0f, 1f)) }
                        },
                        onDragEnd = {
                            if (progress.value < 0.7f) onDismiss() else scope.launch { progress.animateTo(1f, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.001f)) }
                        },
                        onDragCancel = { scope.launch { progress.animateTo(1f, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.001f)) } }
                    )
                }
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(38.dp).height(4.dp).clip(CircleShape).background(Color(0x55FFFFFF)))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Eyebrow("UP NEXT", Palette.Accent2)
                        Spacer(Modifier.height(3.dp))
                        Text("播放队列", style = MaterialTheme.typography.headlineMedium, color = Palette.TextPrimary)
                        Text("共 ${queue.size} 首 · ${playMode.label}" + (if (autoCount > 0) " · 含 $autoCount 首相似推荐" else "") + (if (smartContinue) " · 智能续播开" else " · 智能续播关"), style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RoundIconButton(size = 38.dp, background = Color(0x0FFFFFFF), border = Palette.LineStrong, onClick = {
                            app.showToast(app.playback.cyclePlayMode().label)
                        }) {
                            Icon(
                                when (playMode) { PlayMode.ORDER -> Icons.Rounded.Repeat; PlayMode.REPEAT_ONE -> Icons.Rounded.RepeatOne; PlayMode.SHUFFLE -> Icons.Rounded.Shuffle },
                                "播放模式：${playMode.label}", tint = if (playMode == PlayMode.ORDER) Palette.TextPrimary else Palette.Accent2, modifier = Modifier.size(19.dp)
                            )
                        }
                        RoundIconButton(size = 38.dp, background = Color(0x0FFFFFFF), border = Palette.LineStrong, onClick = {
                            if (queue.isNotEmpty()) { app.playback.clearQueue(); app.showToast("已清空播放队列"); onDismiss() }
                        }) { Icon(Icons.Rounded.DeleteSweep, "清空队列", tint = Palette.TextSecondary, modifier = Modifier.size(19.dp)) }
                    }
                }
            }
            // 智能续播提示 / 开关
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.AutoAwesome, "智能续播", tint = if (smartContinue) Palette.Accent2 else Palette.TextTertiary, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    note ?: (if (smartContinue) "智能续播：队列快播完时自动追加相似的歌（约 0.5–1 积分）" else "智能续播已关闭"),
                    color = if (note != null) Palette.Accent2 else Palette.TextTertiary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                androidx.compose.material3.Switch(
                    checked = smartContinue,
                    onCheckedChange = { v -> app.settings.update { it.copy(smartContinue = v) }; app.showToast(if (v) "已开启智能续播" else "已关闭智能续播") },
                    colors = switchColors(), modifier = Modifier.scale(0.8f)
                )
            }
            Spacer(Modifier.height(6.dp))
            if (queue.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(vertical = 52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0x0FFFFFFF)), contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, "队列为空", tint = Palette.TextTertiary, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("播放队列是空的", color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // key 用「位置 + 队列内唯一序号」：同一首歌在本地歌单/重试后可能重复出现，避免重复 key 崩溃
                    itemsIndexed(queue, key = { i, s -> com.wxmusic.app.core.UiCadence.queueItemKey(i, s.key) }) { i, song ->
                        QueueRow(app, song, i, i == index) { app.playback.jumpTo(i) }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun QueueRow(app: WxApp, song: Song, pos: Int, isCurrent: Boolean, onJump: () -> Unit) {
    val running by app.playback.isPlaying.collectAsState()
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier.fillMaxWidth().pressScale(0.98f, true, onJump).clip(shape)
            .background(if (isCurrent) Palette.Accent.copy(alpha = 0.13f) else Color(0x08FFFFFF))
            .border(1.dp, if (isCurrent) Palette.Accent.copy(alpha = 0.5f) else Palette.Line, shape)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
            if (isCurrent) PlayingBars(color = Palette.Accent2, playing = running, modifier = Modifier.width(18.dp))
            else Text(String.format("%02d", pos + 1), color = Palette.TextTertiary, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"))
        }
        Spacer(Modifier.width(6.dp))
        CoverImage(song, Modifier.size(44.dp), RoundedCornerShape(11.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, color = if (isCurrent) Palette.Accent2 else Palette.TextPrimary, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 14.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(song.artist, color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(6.dp))
                if (song.queueTag == "auto") Tag(if (song.recSource.isNotBlank()) "推荐·${song.recSource}" else "推荐", Palette.Accent2)
                else if (song.queueTag == "manual") Tag("手动", Palette.TextSecondary)
                if (song.isLocal) Tag("本地", Palette.Good)
                else {
                    val best = Quality.bestDisplay(song)
                    if (best != null) Tag(Quality.badge(best), if (Quality.isLossless(best)) Palette.Good else Palette.Accent2)
                }
            }
        }
        RoundIconButton(size = 32.dp, background = Color(0x0FFFFFFF), onClick = { app.playback.removeFromQueue(pos) }) {
            Icon(Icons.Rounded.Close, "从队列移除", tint = Palette.TextSecondary, modifier = Modifier.size(15.dp))
        }
    }
}
