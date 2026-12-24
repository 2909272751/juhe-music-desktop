package com.wxmusic.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wxmusic.app.core.Src
import androidx.compose.ui.unit.sp
import com.wxmusic.app.WxApp
import com.wxmusic.app.core.Quality
import com.wxmusic.app.core.QualityInfo
import com.wxmusic.app.core.Song
import com.wxmusic.app.core.Sources
import com.wxmusic.app.core.Text
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 按下的弹性缩放点击修饰（列表行、按钮共用） */
@Composable
fun Modifier.pressScale(scaleDown: Float = 0.96f, enabled: Boolean = true, onClick: () -> Unit): Modifier =
    pressScaleImpl(scaleDown, enabled, null, false, onClick)

/** v2.2.8：带按压高亮的版本（ColorOS 风格按下灰底）；保持原三参签名不变，避免影响既有调用点 */
@Composable
fun Modifier.pressScale(scaleDown: Float, enabled: Boolean, onClick: () -> Unit, pressedOverlay: Boolean): Modifier =
    pressScaleImpl(scaleDown, enabled, null, pressedOverlay, onClick)

/** v2.1.1：可选双击回调（如播放页封面双击播放/暂停）；onClick 仍是单击 */
@Composable
fun Modifier.pressScale(scaleDown: Float, enabled: Boolean, onDoubleClick: (() -> Unit)?, onClick: () -> Unit): Modifier =
    pressScaleImpl(scaleDown, enabled, onDoubleClick, false, onClick)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Modifier.pressScaleImpl(scaleDown: Float, enabled: Boolean, onDoubleClick: (() -> Unit)?, pressedOverlay: Boolean, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    // v1.9.0：更「弹」的按压反馈——欠阻尼弹簧（dampingRatio 0.42），松开时轻微回弹过冲，轻点也有弹性
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) scaleDown else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMedium, visibilityThreshold = 0.001f), label = "pressScale"
    )
    // v2.2.8：按压态圆角高亮（ColorOS 风格：按下 8–10% 白底渐显，松手淡出）
    val glow by animateFloatAsState(if (pressed && enabled) 1f else 0f, tween(120), label = "pressGlow")
    // v2.2.3：点击层放在缩放之前（命中区域不受缩放影响），避免小按钮缩放后热区漂移
    return this
        .then(
            if (pressedOverlay) Modifier.drawBehind {
                if (glow > 0.01f) drawRoundRect(
                    color = Color.White.copy(alpha = 0.09f * glow),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx())
                )
            } else Modifier
        )
        .then(
            if (onDoubleClick != null) Modifier.combinedClickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick, onDoubleClick = onDoubleClick)
            else Modifier.clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
        )
        .graphicsLayer { scaleX = scale; scaleY = scale }
}

/**
 * 背景：墨黑底 + 顶部一束极克制的琥珀暖光 + 细噪点。
 * v1.4.0：去掉 30 秒无限动画（原先每帧重绘 90 个噪点圆 + 2 个径向渐变，软件渲染首帧/后台都很贵）→ 静态绘制一次，
 * 只在尺寸/主色变化时重绘；省电且减少首帧栅格化开销。intensity / tint 参数保留兼容。
 */
@Composable
fun AmbientBackground(modifier: Modifier = Modifier, tint: Color? = null, intensity: Float = 1f) {
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF0B0B12), Palette.Bg, Palette.BgDeep)))
        val w = size.width
        val h = size.height
        val warm = tint ?: Palette.Accent
        // 顶部暖光（静态）：全 App 唯一环境色，三页共用 → 色调统一
        val p1 = Offset(w * 0.86f, h * (-0.04f))
        drawCircle(Brush.radialGradient(listOf(warm.copy(alpha = 0.24f * intensity), warm.copy(alpha = 0.06f * intensity), Color.Transparent), center = p1, radius = w * 1.15f), radius = w * 1.15f, center = p1)
        // 底部一缕极淡的暖金回光（与主色同族，替代原先的冷蓝，避免与琥珀冲突）
        val p2 = Offset(w * 0.08f, h * 0.96f)
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFF9A3C).copy(alpha = 0.07f * intensity), Color.Transparent), center = p2, radius = w * 0.85f), radius = w * 0.85f, center = p2)
        // 胶片颗粒（静态伪随机细点）
        var seed = 11L
        for (i in 0 until 90) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val rx = ((seed ushr 33) and 0xFFFF) / 65535f
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val ry = ((seed ushr 33) and 0xFFFF) / 65535f
            drawCircle(Color.White.copy(alpha = 0.018f + (i % 4) * 0.006f), radius = (0.7f + (i % 3) * 0.35f) * density, center = Offset(rx * w, ry * h))
        }
    }
}

/** 深色卡片：比背景略亮的表面 + 1px 发丝线 */
@Composable
fun InkCard(modifier: Modifier = Modifier, shape: Shape = CardShape, color: Color = Palette.Surface, border: Color = Palette.Line, contentPadding: PaddingValues = PaddingValues(16.dp), content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(color)
            .border(1.dp, border, shape)
            .padding(contentPadding),
        content = content
    )
}

/** 小标签（胶囊，可选实心） */
@Composable
fun Tag(text: String, color: Color, modifier: Modifier = Modifier, filled: Boolean = false) {
    Box(
        modifier = modifier
            .clip(SmallShape)
            .background(if (filled) color else color.copy(alpha = 0.13f))
            .then(if (filled) Modifier else Modifier.border(1.dp, color.copy(alpha = 0.30f), SmallShape))
            .padding(horizontal = 6.dp, vertical = 1.5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (filled) Palette.Ink else color, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.3.sp, maxLines = 1)
    }
}

/** 来源标签：各自品牌色（在暖色主题下已调成低饱和） */
@Composable
fun SourceTag(source: String, modifier: Modifier = Modifier) {
    val def = Sources.def(source)
    Tag(def?.label ?: source, Color(sourceColor(source)), modifier)
}

fun sourceColor(source: String): Long = when (source) {
    "kuwo" -> 0xFFFFB84D
    "wangyi" -> 0xFFFF7D8E
    "migu" -> 0xFF5BD3A4
    "joox" -> 0xFF4FD1C5
    "kugou" -> 0xFF6FB1FF
    "soda" -> 0xFFFF94B8
    "bili" -> 0xFFFB8FA1
    "qq" -> 0xFFFFCF8A
    "qq_acct" -> 0xFF3ED598
    "local" -> 0xFF5FD4A0
    else -> 0xFFC9C2B8
}

/** 音质角标组：无损类薄荷绿，320K/192K 琥珀，128K/96K 暖灰 */
@Composable
fun QualityTags(infos: List<QualityInfo>, max: Int = 4, showSize: Boolean = false, modifier: Modifier = Modifier) {
    val list = remember(infos) { Quality.sorted(infos.map { it.key }).mapNotNull { k -> infos.firstOrNull { it.key == k } }.take(max) }
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        for (q in list) {
            val lossless = Quality.isLossless(q.key)
            val color = when {
                lossless -> Palette.Good
                q.key == "320k" || q.key == "192k" -> Palette.Accent2
                else -> Palette.TextSecondary
            }
            val label = buildString {
                append(Quality.badge(q.key))
                if (showSize && q.size > 0) {
                    append(' ')
                    append(Text.fmtSize(q.size))
                }
            }
            Tag(label, color)
        }
    }
}

/** 封面图（桌面端：CoverLoader 异步加载 + 内存/磁盘缓存；本地已缓存封面作离线兜底；无图时深色渐变 + 音符） */
@Composable
fun CoverImage(song: Song, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(12.dp)) {
    val bmp = rememberCoverImage(song, maxSize = 560)
    val placeholder: @Composable () -> Unit = {
        Box(
            modifier = Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2A231C), Color(0xFF15131A)))),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color(0x55FFFFFF), modifier = Modifier.size(22.dp))
        }
    }
    Box(modifier = modifier.clip(shape)) {
        if (bmp == null) placeholder()
        else Image(
            bitmap = bmp,
            contentDescription = song.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/** 骨架屏 shimmer 块（暖白高光扫过） */
@Composable
fun ShimmerBox(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    // v2.1.2：30fps 节流（骨架屏只在加载中出现，120Hz 每帧重算渐变没必要）
    val phase = rememberAmbientPhase(active = true, periodMs = 1300, fps = 30)
    val x = -600f + 2100f * phase
    Box(
        modifier = modifier
            .clip(shape)
            .drawWithCache {
                val brush = Brush.linearGradient(
                    colors = listOf(Color(0x0AFFFFFF), Color(0x08FFFFFF), Color(0x1AFFFFFF), Color(0x08FFFFFF), Color(0x0AFFFFFF)),
                    start = Offset(x, 0f), end = Offset(x + 420f, 160f)
                )
                onDrawBehind { drawRect(brush) }
            }
    )
}

/** 列表加载骨架（与 SongRow 同一版式） */
@Composable
fun ListSkeleton(count: Int = 6, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(count) { i ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(16.dp))
                ShimmerBox(Modifier.size(60.dp), RoundedCornerShape(14.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShimmerBox(Modifier.fillMaxWidth(if (i % 2 == 0) 0.58f else 0.44f).height(15.dp))
                    ShimmerBox(Modifier.fillMaxWidth(0.72f).height(11.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ShimmerBox(Modifier.width(36.dp).height(15.dp), RoundedCornerShape(5.dp))
                        ShimmerBox(Modifier.width(40.dp).height(15.dp), RoundedCornerShape(5.dp))
                    }
                }
                Spacer(Modifier.width(16.dp))
            }
        }
    }
}

/** 空态 / 错误态（带重试） */
@Composable
fun StateMessage(
    title: String, subtitle: String = "", icon: @Composable () -> Unit,
    actionText: String? = null, onAction: (() -> Unit)? = null,
    secondaryText: String? = null, onSecondary: (() -> Unit)? = null,
    modifier: Modifier = Modifier, accent: Color = Palette.Accent, actionFill: Brush? = null, actionTextColor: Color = Color(0xFF1A0D00)
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(72.dp).clip(CircleShape).background(accent.copy(alpha = 0.10f)).border(1.dp, accent.copy(alpha = 0.28f), CircleShape),
            contentAlignment = Alignment.Center
        ) { icon() }
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = Palette.TextPrimary, textAlign = TextAlign.Center)
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Palette.TextSecondary, textAlign = TextAlign.Center, lineHeight = 21.sp)
        }
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(22.dp))
            GradientButton(text = actionText, large = true, fill = actionFill, textColor = actionTextColor, onClick = onAction)
        }
        if (secondaryText != null && onSecondary != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                secondaryText, color = Palette.TextSecondary, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.pressScale(0.95f, true, onSecondary).padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
fun ErrorState(title: String, message: String, onRetry: (() -> Unit)?, modifier: Modifier = Modifier, offline: Boolean = false) {
    StateMessage(
        title = title,
        subtitle = message,
        icon = { Icon(if (offline) Icons.Rounded.WifiOff else Icons.Rounded.ErrorOutline, null, tint = Palette.Bad, modifier = Modifier.size(30.dp)) },
        actionText = if (onRetry != null) "重试" else null,
        onAction = onRetry,
        modifier = modifier,
        accent = Palette.Bad
    )
}

/** 主按钮：琥珀渐变胶囊，墨色文字，按下回弹 */
@Composable
fun GradientButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, large: Boolean = false, fill: Brush? = null, textColor: Color = Color(0xFF1A0D00), onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .pressScale(0.95f, enabled, onClick = onClick, pressedOverlay = true)
            .clip(shape)
            .background(if (enabled) (fill ?: Palette.BrandGradient) else Brush.horizontalGradient(listOf(Color(0xFF2A2A33), Color(0xFF22222B))))
            .border(1.dp, if (enabled) Color(0x33FFFFFF) else Color.Transparent, shape)
            .padding(horizontal = if (large) 30.dp else 20.dp, vertical = if (large) 14.dp else 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (enabled) textColor else Palette.TextTertiary, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = if (large) 15.sp else 13.5.sp, letterSpacing = 0.3.sp))
    }
}

/** 次要按钮：描边胶囊 */
@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, color: Color = Palette.TextPrimary, fill: Color? = Color(0x0AFFFFFF), borderColor: Color = Palette.LineStrong, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .pressScale(0.95f, true, onClick)
            .clip(shape)
            .background(fill ?: Color.Transparent)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = color, style = MaterialTheme.typography.labelLarge)
    }
}

/** 圆形图标按钮（按下回弹） */
@Composable
fun RoundIconButton(modifier: Modifier = Modifier, size: Dp = 44.dp, background: Color = Color(0x0FFFFFFF), border: Color = Color.Transparent, onClick: () -> Unit, content: @Composable () -> Unit) {
    // 触控区至少 44dp，视觉尺寸仍为 size（紧凑行内 34dp 图标也能轻松点中）
    val touch = maxOf(size, 44.dp)
    Box(
        modifier = modifier.size(touch).pressScale(0.88f, true, onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(background)
                .then(if (border != Color.Transparent) Modifier.border(1.dp, border, CircleShape) else Modifier),
            contentAlignment = Alignment.Center
        ) { content() }
    }
}

/** 自定义 Toast（墨色卡片 + 左侧状态色条） */
data class ToastData(val id: Long, val text: String, val isError: Boolean)

@Composable
fun ToastHost(toast: ToastData?, onDismiss: (Long) -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(toast?.id) {
        if (toast != null) {
            delay(if (toast.isError) 3200 else 2200)
            onDismiss(toast.id)
        }
    }
    val shown = toast
    AnimatedVisibility(
        visible = shown != null,
        enter = fadeIn(tween(200)) + slideInVertically(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)) { it / 2 },
        exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 3 },
        modifier = modifier
    ) {
        val t = shown ?: return@AnimatedVisibility
        val edge = if (t.isError) Palette.Bad else Palette.Good
        Row(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.verticalGradient(listOf(Color(0xE0222230), Color(0xD9151520))))
                .border(1.2.dp, GlassTokens.borderBrush, RoundedCornerShape(18.dp))
                .glassHighlight(RoundedCornerShape(18.dp))
                .padding(start = 12.dp, end = 18.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(3.dp).height(18.dp).clip(CircleShape).background(edge))
            Spacer(Modifier.width(11.dp))
            Text(t.text, color = Palette.TextPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 三点跳动的 “正在加载” 指示 */
@Composable
fun BouncingDots(color: Color = Palette.Accent, modifier: Modifier = Modifier) {
    // v2.1.2：改为 30fps 节流时钟（原 rememberInfiniteTransition 随 120Hz 每帧驱动）
    val phase = rememberAmbientPhase(active = true, periodMs = 1320, fps = 30)
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until 3) {
            val p = (phase + i * 0.16f) % 1f
            val y = -6f * waveOf(p)
            Box(Modifier.size(5.dp).graphicsLayer { translationY = y * density }.clip(CircleShape).background(color))
        }
    }
}

/** 小圆环进度 */
@Composable
fun LoadingRing(modifier: Modifier = Modifier, size: Dp = 18.dp, stroke: Dp = 2.dp, color: Color = Palette.Accent) {
    CircularProgressIndicator(modifier = modifier.size(size), color = color, strokeWidth = stroke, trackColor = color.copy(alpha = 0.15f))
}

/** 给内容加状态栏内边距 */
fun Modifier.topInset(): Modifier = this

/** 积分等小数格式化：整数不带小数点，否则保留 1 位 */
fun Double.fmtPts(): String = if (this == toLong().toDouble()) toLong().toString() else String.format(java.util.Locale.ROOT, "%.1f", this)

/** 小号全大写英文字母间距标签（杂志式眉题） */
@Composable
fun Eyebrow(text: String, color: Color = Palette.Accent2, modifier: Modifier = Modifier) {
    Text(
        text, color = color,
        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.2.sp, fontWeight = FontWeight.Bold),
        modifier = modifier, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
    )
}

/** 横向细分割线 */
@Composable
fun Hairline(modifier: Modifier = Modifier, color: Color = Palette.Line) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}


/**
 * 统一音质选项列表（播放页切换音质、下载音质选择、曲库本地文件重下共用）：
 * 7 档（臻品母带 / 全景声 / Hi-Res / FLAC / OGG640 / 320K / 128K）全部列出；按当前音源与歌曲实际支持情况判断可选，
 * 不可用项置灰并显示简短原因（如「仅 QQ账号 音源提供」「该曲无母带资源」）。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun QualityOptionsList(
    song: Song,
    current: String,
    qqLoggedIn: Boolean,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    kuwoRestricted: String? = null,
    disabledReasonOverride: (String) -> String? = { null }
) {
    val options = remember(song.key, song.qualities, song.source, qqLoggedIn, kuwoRestricted) { com.wxmusic.app.core.QualityChooser.optionsFor(song, qqLoggedIn, kuwoRestricted) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (q in options) {
            val selected = current == q.key
            val override = if (q.available) null else disabledReasonOverride(q.key)?.takeIf { it.isNotBlank() }
            val usable = q.available || override != null
            val reason = if (q.available) q.reason else (override ?: q.reason)
            val color = when {
                !usable -> Palette.TextTertiary
                Quality.isLossless(q.key) -> Palette.Good
                q.key == "320k" || q.key == "192k" -> Palette.Accent2
                else -> Palette.TextSecondary
            }
            val shape = RoundedCornerShape(18.dp)
            Row(
                modifier = Modifier.fillMaxWidth()
                    .then(if (usable) Modifier.pressScale(0.98f, true) { onPick(q.key) } else Modifier)
                    .clip(shape)
                    .background(if (selected) color.copy(alpha = 0.14f) else Color(0x06FFFFFF))
                    .border(1.dp, if (selected) color.copy(alpha = 0.7f) else Palette.Line, shape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(46.dp).clip(RoundedCornerShape(13.dp)).background(color.copy(alpha = if (usable) 0.14f else 0.06f)), contentAlignment = Alignment.Center) {
                    Text(Quality.badge(q.key), color = color, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            q.label.ifBlank { Quality.badge(q.key) },
                            color = if (usable) Palette.TextPrimary else Palette.TextTertiary,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold)
                        )
                        if (q.key == Quality.MASTER) {
                            Spacer(Modifier.width(6.dp))
                            Box(Modifier.clip(RoundedCornerShape(6.dp)).background(Palette.Gold.copy(alpha = if (usable) 0.18f else 0.06f)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                                Text("最高", color = if (usable) Palette.Gold else Palette.TextTertiary, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp))
                            }
                        }
                    }
                    val sub = buildString {
                        if (!usable) {
                            append(reason)
                        } else {
                            if (q.size > 0) append(Text.fmtSize(q.size)) else if (q.bitrate > 0) append(Text.fmtBitrateKbps(q.bitrate)) else append(Quality.shortDesc(q.key).substringAfter("· ").let { if (it == Quality.shortDesc(q.key)) "" else it })
                            if (q.size > 0 && q.bitrate > 0) append(" · ").append(Text.fmtBitrateKbps(q.bitrate))
                            if (reason.isNotBlank()) { if (isNotEmpty()) append(" · "); append(reason) }
                            if (q.key == "master" && song.source == Src.KUWO) { if (isNotEmpty()) append(" · "); append("加密流实时解密") }
                        }
                    }
                    if (sub.isNotBlank()) {
                        Text(sub, color = if (usable) Palette.TextSecondary else Palette.TextTertiary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Box(
                    Modifier.size(22.dp).clip(CircleShape).background(if (selected) color else Color.Transparent).border(1.5.dp, if (selected) color else Color(0x33FFFFFF), CircleShape),
                    contentAlignment = Alignment.Center
                ) { if (selected) Icon(Icons.Rounded.CheckCircle, null, tint = Palette.Ink, modifier = Modifier.size(15.dp)) }
            }
        }
    }
}


/**
 * 底部选择弹层（参考 QQ 音乐 / Apple Music 的 ModalBottomSheet）：
 * - 遮罩淡入 + 弹层从底部 spring 滑入；点遮罩 / 下拉 / 返回键关闭；圆角顶 + 拖拽把手
 * - 用全屏宽 Dialog 自绘，不依赖 Experimental Material3 API
 */
/** v2.2.23：弹层内容可用高度（dp），子内容据此 heightIn(max) + verticalScroll，保证任何窗口/字号都完整可见 */
internal val LocalSheetMaxHeight = androidx.compose.runtime.compositionLocalOf { 560.dp }

@Composable
internal fun BottomSheetHost(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    // 阻尼比 ≥ 1（无过冲）：progress 严格落在 [0,1]，避免 p>1 时 (1f - p) * 900f 之类的派生值变成负 padding / 反向位移
    LaunchedEffect(Unit) { progress.animateTo(1f, spring(dampingRatio = 1f, stiffness = 340f, visibilityThreshold = 0.001f)) }
    val close: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch {
                progress.animateTo(0f, tween(180, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                onDismiss()
            }
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = close, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        val maxH = 640.dp   // 桌面端：弹层最高 640dp（超出内部滚动），不再依赖 Android LocalConfiguration
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = progress.value }
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() }
            )
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    // v2.2.23：整体高度封顶为 90% 窗口高，内容区在其内滚动——长标题/大字号绝不裁切最后一项
                    .heightIn(max = maxH)
                    .graphicsLayer { translationY = (1f - progress.value.coerceIn(0f, 1f)) * 900f }
                    .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                    // v2.2.22：弹层底色改为不透明实底（之前半透明会让底部导航/迷你条透出来）
                    .background(Brush.verticalGradient(listOf(Color(0xFF221E19), Color(0xFF101016), Color(0xFF0A0A0E))))
                    .border(1.2.dp, GlassTokens.borderBrush, RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                    .glassHighlight(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onVerticalDrag = { change, drag ->
                                change.consume()
                                scope.launch { progress.snapTo((progress.value - drag / 900f).coerceIn(0f, 1f)) }
                            },
                            onDragEnd = {
                                if (progress.value < 0.72f) close() else scope.launch { progress.animateTo(1f, spring(dampingRatio = 1f, stiffness = 340f, visibilityThreshold = 0.001f)) }
                            },
                            onDragCancel = { scope.launch { progress.animateTo(1f, spring(dampingRatio = 1f, stiffness = 340f, visibilityThreshold = 0.001f)) } }
                        )
                    }
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(40.dp).height(4.dp).clip(CircleShape).background(Color(0x59FFFFFF)))
                }
                // v2.2.23：内容容器 = 剩余高度，内部可滚动；CompositionLocal 把可用高度告诉子内容
                val density = androidx.compose.ui.platform.LocalDensity.current
                val sheetMaxFallback = (maxH - 80.dp).coerceAtLeast(120.dp)
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    val available = if (constraints.hasBoundedHeight) with(density) { constraints.maxHeight.toDp() } else sheetMaxFallback
                    androidx.compose.runtime.CompositionLocalProvider(LocalSheetMaxHeight provides available.coerceAtLeast(120.dp)) {
                        Column(Modifier.padding(bottom = 8.dp).verticalScroll(rememberScrollState())) { content() }
                    }
                }
            }
        }
    }
}

/**
 * 播放/首选音质底部弹层：播放页「音质胶囊」与搜索结果行音质标签共用。
 * 7 档全列出（臻品母带 / 全景声 / Hi-Res / FLAC / OGG640 / 320K / 128K），不可用置灰并说明原因；
 * 点选一档 → 记为本曲首选音质（app.songPrefs），正在播放当前曲则立即按新音质重新解析并「保持当前进度」热切；下载也沿用。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PlaybackQualityDialog(app: WxApp, song: Song, onDismiss: () -> Unit) {
    val settings by app.settings.state.collectAsState()
    val qqLoggedIn = app.qqAccount.isLoggedIn
    val cur by app.playback.current.collectAsState()
    val resolved by app.playback.resolvedInfo.collectAsState()
    val kuwoRestricted = remember { app.repo.kuwoRestriction() }
    val current = app.songPrefs[song.key] ?: settings.defaultQuality
    val actual = resolved?.quality?.takeIf { cur?.key == song.key && it.isNotBlank() && it != "local" }
    BottomSheetHost(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow("PLAYBACK QUALITY", Palette.Accent2)
                    Spacer(Modifier.height(3.dp))
                    Text("播放音质 · 《${song.title}》", style = MaterialTheme.typography.titleLarge, color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        buildString {
                            append(Sources.label(song.source)).append(" 来源")
                            if (actual != null) append(" · 正在播放 ").append(Quality.badge(actual!!))
                        },
                        style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary
                    )
                }
                RoundIconButton(size = 32.dp, background = Color(0x0FFFFFFF), onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭", tint = Palette.TextSecondary, modifier = Modifier.size(17.dp)) }
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                QualityOptionsList(song = song, current = current, qqLoggedIn = qqLoggedIn, kuwoRestricted = kuwoRestricted, onPick = { key ->
                    val playing = app.playback.current.value?.key == song.key
                    app.setSongPref(song.key, key)
                    if (playing) app.playback.setSongQuality(key)   // 保持当前进度热切
                    val extra = if (key == Quality.MASTER && song.source == Src.KUWO) "（实时解密）" else ""
                    app.showToast("已切换：${Quality.levelText(key).ifBlank { Quality.badge(key) }}$extra" + if (playing) "" else " · 播放时生效")
                    onDismiss()
                })
                Spacer(Modifier.height(8.dp))
                val follow = app.songPrefs[song.key] == null
                Row(
                    modifier = Modifier.fillMaxWidth().pressScale(0.98f, true) {
                        app.setSongPref(song.key, null)
                        val playing = app.playback.current.value?.key == song.key
                        if (playing) app.playback.clearSongQuality()
                        app.showToast("跟随默认音质：${Quality.badge(app.settings.state.value.defaultQuality)}")
                        onDismiss()
                    }.clip(CircleShape).background(Color(0x0DFFFFFF)).border(1.dp, Palette.LineStrong, CircleShape).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(18.dp).clip(CircleShape).background(if (follow) Palette.TextPrimary else Color.Transparent).border(1.5.dp, if (follow) Palette.TextPrimary else Palette.TextTertiary, CircleShape))
                    Spacer(Modifier.width(10.dp))
                    Text("跟随默认音质（${Quality.badge(app.settings.state.value.defaultQuality)}）", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/**
 * 下载音质选择底部弹层：7 档按当前音源/歌曲实际支持情况列出（不可用置灰 + 原因）。
 * - 点选一档：记住为本曲首选（app.songPrefs）→ 未下载立即开始；已有任务（暂停/失败/已完成/进行中）按新音质重新下载
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DownloadQualityDialog(app: WxApp, song: Song, currentTask: com.wxmusic.app.data.DownloadTask?, onDismiss: () -> Unit) {
    val settings by app.settings.state.collectAsState()
    val qqLoggedIn = app.qqAccount.isLoggedIn
    val effective = app.songPrefs[song.key] ?: settings.downloadQuality
    val hasTask = currentTask != null && currentTask.status != com.wxmusic.app.data.DownloadStatus.CANCELLED
    BottomSheetHost(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow("DOWNLOAD QUALITY", Palette.Accent2)
                    Spacer(Modifier.height(3.dp))
                    Text((if (hasTask) "重新下载 · " else "下载 · ") + "《${song.title}》", style = MaterialTheme.typography.titleLarge, color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${Sources.label(song.source)} 来源 · 保存到 Music/${com.wxmusic.app.data.LibraryStore.ALBUM_DIR}/", style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary)
                }
                RoundIconButton(size = 32.dp, background = Color(0x0FFFFFFF), onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭", tint = Palette.TextSecondary, modifier = Modifier.size(17.dp)) }
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                QualityOptionsList(song = song, current = effective, qqLoggedIn = qqLoggedIn, onPick = { key ->
                    app.setSongPref(song.key, key)
                    if (hasTask) {
                        app.downloads.redownload(song.key, key)
                        app.showToast("按 ${Quality.badge(key)} 重新下载：${song.title}")
                    } else {
                        app.downloads.enqueue(song, key, key)
                        app.showToast("开始下载（${Quality.badge(key)}）：${song.title}")
                    }
                    onDismiss()
                })
                Spacer(Modifier.height(8.dp))
                Text("无权限或来源不支持所选档位时会自动降级，并在任务卡片与通知中标注实际音质。", style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp), color = Palette.TextTertiary)
            }
        }
    }
}


/**
 * 歌曲行「更多」底部菜单（v1.4.0）：行尾只保留 收藏 / 播放 / 更多，下载、加入歌单、下一首播放、其他 收进这里。
 * 复用 BottomSheetHost（弹簧滑入、遮罩淡入、下拉/返回关闭），每项 ≥48dp 触控高度。
 */
@Composable
fun SongMoreSheet(
    song: Song,
    onDismiss: () -> Unit,
    actions: List<Pair<String, () -> Unit>>
) {
    BottomSheetHost(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow("MORE ACTIONS", Palette.Accent2)
                    Spacer(Modifier.height(3.dp))
                    Text(song.title, style = MaterialTheme.typography.titleLarge, color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist + (if (song.album.isNotBlank()) " · " + song.album else ""), style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                RoundIconButton(size = 32.dp, background = Color(0x0FFFFFFF), onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭", tint = Palette.TextSecondary, modifier = Modifier.size(17.dp)) }
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((label, act) in actions) {
                    Row(
                        modifier = Modifier.fillMaxWidth().pressScale(0.98f, true) { onDismiss(); act() }
                            .clip(RoundedCornerShape(18.dp)).background(Color(0x0DFFFFFF)).border(1.dp, Palette.Line, RoundedCornerShape(18.dp))
                            .padding(horizontal = 16.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("点击歌曲行直接播放；♡ 收藏＝加入「我的歌单」（0 积分，之后搜索优先命中）。", color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** 通用确认弹层的底部样式入口（重命名歌单等输入场景）：带输入框的底部弹层 */
@Composable
fun NameInputSheet(title: String, eyebrow: String, placeholder: String, initial: String = "", confirmText: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember(initial) { mutableStateOf(initial) }
    BottomSheetHost(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow(eyebrow, Palette.Accent2)
                    Spacer(Modifier.height(3.dp))
                    Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                RoundIconButton(size = 32.dp, background = Color(0x0FFFFFFF), onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭", tint = Palette.TextSecondary, modifier = Modifier.size(17.dp)) }
            }
            Spacer(Modifier.height(14.dp))
            val focusReq = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focusReq.requestFocus() } }
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x0DFFFFFF)).border(1.dp, Palette.Accent.copy(alpha = 0.55f), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
                if (name.isEmpty()) Text(placeholder, color = Palette.TextTertiary, style = MaterialTheme.typography.bodyMedium)
                androidx.compose.foundation.text.BasicTextField(
                    value = name, onValueChange = { if (it.length <= 30) name = it }, singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Palette.Accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focusReq)
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GradientButton(confirmText, Modifier.weight(1f)) { onConfirm(name); onDismiss() }
                GhostButton("取消", Modifier.weight(1f)) { onDismiss() }
            }
        }
    }
}
