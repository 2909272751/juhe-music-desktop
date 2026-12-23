package com.wxmusic.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wxmusic.app.WxApp
import com.wxmusic.app.core.ApiException
import com.wxmusic.app.core.Quality
import com.wxmusic.app.core.QualityPlan
import com.wxmusic.app.core.RecordMatch
import com.wxmusic.app.core.Song
import com.wxmusic.app.core.SourceDef
import com.wxmusic.app.core.Sources
import com.wxmusic.app.core.Src
import com.wxmusic.app.core.Text
import com.wxmusic.app.data.DownloadStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// ====================================================================== 顶部积分胶囊

/** 积分消耗估算胶囊（点击看明细） */
@Composable
internal fun PointsPill(app: WxApp) {
    val total by app.ledger.total.collectAsState()
    val saved by app.ledger.savedPoints.collectAsState()
    val range by app.ledger.range.collectAsState()
    var open by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val history by app.ledger.history.collectAsState()
    Box {
        Row(
            modifier = Modifier.clip(CircleShape).background(Color(0x0FFFFFFF)).border(1.dp, Palette.Line, CircleShape)
                .pressScale(0.94f, true) { open = true }.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Bolt, "积分消耗估算", tint = Palette.Accent2, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(3.dp))
            Text("≈${total.fmtPts()}", color = Palette.TextPrimary, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"))
        }
        if (open) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { open = false }) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Palette.Surface).border(1.dp, Palette.LineStrong, RoundedCornerShape(28.dp)).padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Eyebrow("ESTIMATE · ${com.wxmusic.app.core.PointRange.label(range)}", Palette.Accent2, Modifier.weight(1f))
                        RoundIconButton(size = 32.dp, background = Color(0x0FFFFFFF), onClick = { open = false }) { Icon(Icons.Rounded.Close, "关闭", tint = Palette.TextSecondary, modifier = Modifier.size(17.dp)) }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("积分消耗估算", style = MaterialTheme.typography.headlineSmall, color = Palette.TextPrimary)
                    Spacer(Modifier.height(12.dp))
                    // 统计范围：一天 / 一个月 / 永久（持久化，重启不清零）
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (r in com.wxmusic.app.core.PointRange.LIST) {
                            val sel = range == r
                            Box(
                                Modifier.weight(1f).clip(CircleShape).background(if (sel) Palette.TextPrimary else Color(0x0DFFFFFF)).border(1.dp, if (sel) Color.Transparent else Palette.LineStrong, CircleShape)
                                    .pressScale(0.95f, true) { app.ledger.setRange(r) }.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) { Text(com.wxmusic.app.core.PointRange.label(r), color = if (sel) Palette.Ink else Palette.TextSecondary, style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold)) }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MiniStat(com.wxmusic.app.core.PointStats.rangeLabel(range), "≈${total.fmtPts()}", Palette.Accent2, Modifier.weight(1f))
                        MiniStat("缓存/本地省下", "≈${saved.fmtPts()}", Palette.Good, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(14.dp))
                    // v2.1.0：极简文案（积分规则压成一句，细节留在各来源 chips 上）
                    Text("搜索 1.5–2 分/次 · 解析 0.5–1 分/首 · 入库/本地 0 积分", style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary, lineHeight = 18.sp)
                    if (history.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        Hairline()
                        Spacer(Modifier.height(10.dp))
                        for (h in history.take(6)) {
                            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(h.label, color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("-${h.points.fmtPts()}", color = Palette.Accent2, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"))
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    GhostButton("清空统计", Modifier.fillMaxWidth(), color = Palette.Bad, borderColor = Palette.Bad.copy(alpha = 0.45f)) { confirmClear = true }
                }
            }
        }
        if (confirmClear) {
            ConfirmDialog(
                title = "清空积分统计？", message = "将清空全部消耗/省下记录与累计值（不可恢复），当前统计范围保持不变。",
                confirmText = "清空", danger = true,
                onConfirm = { confirmClear = false; app.ledger.reset(); app.showToast("已清空积分统计") },
                onDismiss = { confirmClear = false }
            )
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(Color(0x0FFFFFFF)).border(1.dp, Palette.Line, RoundedCornerShape(18.dp)).padding(14.dp)) {
        Text(label, color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(4.dp))
        Text(value, color = color, style = MaterialTheme.typography.headlineMedium)
    }
}

// ====================================================================== 搜索框

@Composable
internal fun SearchBox(value: String, onValueChange: (String) -> Unit, onSearch: () -> Unit, searching: Boolean, onCancel: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val glow by animateFloatAsState(if (focused) 1f else 0f, tween(240), label = "glow")
    val shape = RoundedCornerShape(20.dp)
    val borderColor = if (glow > 0.5f) Palette.Accent.copy(alpha = 0.7f) else Palette.LineStrong
    Row(
        modifier = Modifier.fillMaxWidth().clip(shape).background(com.wxmusic.app.ui.GlassTokens.panelBrush)
            .border(1.dp, borderColor, shape)
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Search, null, tint = if (focused) Palette.Accent2 else Palette.TextSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).padding(vertical = 6.dp)) {
            if (value.isEmpty()) {
                Text("歌曲、歌手或专辑…", color = Palette.TextTertiary, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = { if (it.length <= 60) onValueChange(it) },
                singleLine = true,
                textStyle = TextStyle(color = Palette.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                cursorBrush = SolidColor(Palette.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            )
        }
        AnimatedVisibility(visible = value.isNotEmpty(), enter = fadeIn(tween(150)), exit = fadeOut(tween(120))) {
            RoundIconButton(size = 30.dp, background = Color(0x12FFFFFF), onClick = { onValueChange("") }) {
                Icon(Icons.Rounded.Close, "清除", tint = Palette.TextSecondary, modifier = Modifier.size(15.dp))
            }
        }
        Spacer(Modifier.width(6.dp))
        AnimatedContent(targetState = searching, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) }, label = "searchBtn") { busy ->
            if (busy) {
                Box(
                    modifier = Modifier.clip(CircleShape).background(Color(0x14FFFFFF)).border(1.dp, Palette.LineStrong, CircleShape).pressScale(0.93f, true, onCancel).padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) { Text("取消", color = Palette.TextSecondary, style = MaterialTheme.typography.labelLarge) }
            } else {
                Box(
                    modifier = Modifier.clip(CircleShape).background(Palette.BrandGradient).pressScale(0.92f, true, onSearch).padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) { Text("搜索", color = Color(0xFF1A0D00), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold)) }
            }
        }
    }
}

// ====================================================================== 来源 chips

/**
 * 来源 chip：自动 / 酷我 / 网易云 / 咪咕 / JOOX / 酷狗 / 汽水 / B站 / QQ音乐(维护中)
 * 每个来源都标注单次搜索积分；选中为暖白实心墨字（反色），其余为描边。
 */
@Composable
internal fun SourceChip(def: SourceDef, selected: Boolean, accent: Color? = null, pointsText: String? = null, onSelect: (String) -> Unit) {
    val shape = RoundedCornerShape(50)
    val dotColor = Color(sourceColor(def.key))
    val acc = accent
    val bg by animateColorAsState(
        when {
            def.maintaining -> Color(0x08FFFFFF)
            selected && acc != null -> acc.copy(alpha = 0.9f)
            selected -> Palette.TextPrimary
            else -> Color(0x1AFFFFFF)   // v2.0.0 玻璃 chip：未选中白 0.10
        }, tween(200), label = "srcBg"
    )
    val border by animateColorAsState(
        when {
            selected -> Color.Transparent
            def.maintaining -> Palette.Warn.copy(alpha = 0.28f)
            acc != null -> acc.copy(alpha = 0.55f)
            else -> Color(0x3DFFFFFF)   // v2.0.0 玻璃描边白 0.24
        }, tween(200), label = "srcBorder"
    )
    Row(
        modifier = Modifier
            .pressScale(0.93f, true) { onSelect(def.key) }
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (def.maintaining) {
            Icon(Icons.Rounded.ErrorOutline, null, tint = Palette.Warn.copy(alpha = 0.8f), modifier = Modifier.size(12.dp))
        } else {
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (def.key == Sources.AUTO) Palette.Accent else dotColor))
        }
        Spacer(Modifier.width(6.dp))
        val labelColor = when {
            selected && acc != null -> Palette.Ink
            selected -> Palette.Ink
            def.maintaining -> Palette.TextTertiary
            acc != null -> acc
            else -> Palette.TextPrimary
        }
        Text(def.label, color = labelColor, style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold), maxLines = 1)
        Spacer(Modifier.width(5.dp))
        Text(
            pointsText ?: if (def.maintaining) "维护中" else "≈${def.points.fmtPts()}分",
            color = when {
                selected -> Palette.Ink.copy(alpha = 0.66f)
                def.maintaining -> Palette.Warn.copy(alpha = 0.75f)
                acc != null -> acc.copy(alpha = 0.8f)
                else -> Palette.TextTertiary
            },
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold)
        )
    }
}

@Composable
internal fun HotChip(text: String, highlighted: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .pressScale(0.93f, true, onClick)
            .clip(shape)
            .background(if (highlighted) Palette.Accent.copy(alpha = 0.16f) else Color(0x08FFFFFF))
            .border(1.dp, if (highlighted) Palette.Accent.copy(alpha = 0.55f) else Palette.Line, shape)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (highlighted) Palette.Accent2 else Palette.TextPrimary.copy(alpha = 0.86f), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium, fontSize = 12.5.sp), maxLines = 1)
    }
}

// ====================================================================== 结果头部组件


/** 自动搜索渐进进度条：显示已到达的来源 */
@Composable
internal fun InlineProgress(query: String, source: String, done: Int, total: Int, arrived: List<String>, count: Int) {
    val frac by animateFloatAsState(if (total > 0) done.toFloat() / total else 0f, tween(360), label = "prog")
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BouncingDots()
            Spacer(Modifier.width(10.dp))
            Text(
                if (source == Sources.AUTO) "并发搜索 $done/$total 个来源 · 已到 $count 首" else "正在搜索「$query」 · 已到 $count 首",
                color = Palette.TextPrimary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)
            )
            if (source == Sources.AUTO) {
                for (k in (Sources.AUTO_KEYS + com.wxmusic.app.core.Src.QQ_ACCT).filter { it != com.wxmusic.app.core.Src.QQ_ACCT || arrived.contains(it) || done >= total }) {
                    val ok = k in arrived
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(if (ok) Color(sourceColor(k)) else Color(0x33FFFFFF)))
                        Spacer(Modifier.width(3.dp))
                        Text(Sources.label(k), color = if (ok) Palette.TextSecondary else Palette.TextTertiary, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp))
                        Spacer(Modifier.width(8.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(2.dp).clip(CircleShape).background(Color(0x14FFFFFF))) {
            Box(Modifier.fillMaxWidth(frac).height(2.dp).clip(CircleShape).background(Palette.BrandGradient))
        }
    }
}

@Composable
internal fun ResultSummary(
    query: String, source: String, count: Int, arrived: List<String>, points: Double,
    recordsHit: Boolean = false, onOnline: (() -> Unit)? = null
) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val arrivedLabel = (Sources.AUTO_KEYS + Src.QQ_ACCT).filter { it in arrived }.joinToString(" + ") { Sources.label(it) }
            Eyebrow(
                if (recordsHit) "RECORDS · 入库记录" else if (source == Sources.AUTO) "RESULTS · ${arrivedLabel.ifBlank { "在线搜索" }}" else "RESULTS · ${Sources.label(source)}",
                if (recordsHit) Palette.Good else Palette.Accent2
            )
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text("“$query”", color = Palette.TextPrimary, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                Text("$count 首", color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(2.dp))
            Text(
                if (recordsHit) "入库记录直接播放 0 积分 · 未调用在线接口" else "本次在线操作 ≈${points.fmtPts()} 积分 · 点音质标签看明细",
                color = Palette.TextTertiary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        if (recordsHit && onOnline != null) {
            Spacer(Modifier.width(10.dp))
            Row(
                Modifier.clip(CircleShape).background(Color(0x0FFFFFFF)).border(1.dp, Palette.LineStrong, CircleShape)
                    .pressScale(0.94f, true, onOnline).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Search, null, tint = Palette.Accent2, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text("在线搜索", color = Palette.Accent2, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
            }
        }
    }
}

// ====================================================================== 空闲首页引导

@Composable
internal fun IdleHome(records: List<Song>, localList: List<Song>, onNavigateLibrary: () -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickEntry(Modifier.weight(1f), Icons.Rounded.Star, Palette.Good, "${records.size}", "已入库 · 0 积分", onNavigateLibrary)
            QuickEntry(Modifier.weight(1f), Icons.Rounded.DownloadDone, Palette.Accent2, "${localList.size}", "已下载 · 0 积分", onNavigateLibrary)
        }
    }
}

@Composable
internal fun TipLine(no: String, text: String) {
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Text(no, color = Palette.Accent, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, letterSpacing = 1.sp), modifier = Modifier.width(30.dp).padding(top = 2.dp))
        Text(text, color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp), modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun QuickEntry(modifier: Modifier = Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, number: String, label: String, onClick: () -> Unit) {
    Column(
        modifier = modifier.pressScale(0.96f, true, onClick).glassSurface(RoundedCornerShape(22.dp)).padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(17.dp))
            Spacer(Modifier.weight(1f))
            Text("→", color = Palette.TextTertiary, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(14.dp))
        Text(number, color = Palette.TextPrimary, style = MaterialTheme.typography.displayMedium)
        Spacer(Modifier.height(2.dp))
        Text(label, color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}
