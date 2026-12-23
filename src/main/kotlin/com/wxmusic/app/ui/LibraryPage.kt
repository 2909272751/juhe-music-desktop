package com.wxmusic.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wxmusic.app.WxApp
import com.wxmusic.app.core.Quality
import com.wxmusic.app.core.Song
import com.wxmusic.app.core.Text
import com.wxmusic.app.data.DownloadStatus
import com.wxmusic.app.data.DownloadTask
import com.wxmusic.app.data.LibraryStore
import kotlinx.coroutines.launch

@Composable
fun LibraryPage(app: WxApp, bottomContentPadding: PaddingValues, onGoSearch: () -> Unit, modifier: Modifier = Modifier) {
    val records by app.store.records.collectAsState()
    val local by app.store.local.collectAsState()
    val tasks by app.downloads.tasks.collectAsState()
    val current by app.playback.current.collectAsState()
    val playbackRunning by app.playback.isPlaying.collectAsState()
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var pendingDeleteRecord by remember { mutableStateOf<Song?>(null) }
    var pendingRecentAll by remember { mutableStateOf(false) }
    var showAllRecent by remember { mutableStateOf(false) }
    var pendingDeleteLocal by remember { mutableStateOf<Song?>(null) }
    val activeCount = tasks.count { it.active || it.paused }
    val playlists by app.store.playlists.collectAsState()
    val recentPlays by app.playback.recent.collectAsState()
    val current2 by app.playback.current.collectAsState()

    LaunchedEffect(Unit) { runCatching { app.store.refreshLocal() } }

    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().verticalStretchOverscroll(listState),
        contentPadding = PaddingValues(bottom = bottomContentPadding.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item(key = "libHeader") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("YOUR LIBRARY", Palette.Accent2, Modifier.weight(1f))
                    RoundIconButton(size = 38.dp, background = Color(0x0FFFFFFF), border = Palette.Line, onClick = {
                        scope.launch { app.store.refreshLocal(); app.showToast("已刷新本地文件（${app.store.local.value.size} 首）") }
                    }) { Icon(Icons.Rounded.Refresh, "刷新本地文件", tint = Palette.TextPrimary, modifier = Modifier.size(18.dp)) }
                }
                Spacer(Modifier.height(12.dp))
                Text("我的曲库", style = MaterialTheme.typography.displayMedium, color = Palette.TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text("入库记录与本地文件都可 0 积分播放，离线也能听", style = MaterialTheme.typography.bodyMedium, color = Palette.TextSecondary)
                Spacer(Modifier.height(18.dp))
                // 统计四栏：入库 / 本地 / 歌单 / 下载任务
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("入库", "${records.size}", "首 · 0 积分", Palette.Good, tab == 0, Modifier.weight(1f)) { tab = 0 }
                    StatTile("本地", "${local.size}", Text.fmtSize(local.sumOf { it.localSize }).ifBlank { "0 KB" }, Palette.Accent2, tab == 1, Modifier.weight(1f)) { tab = 1 }
                    StatTile("歌单", "${playlists.size}", "本地歌单", Palette.Gold, tab == 3, Modifier.weight(1f)) { tab = 3 }
                    StatTile("下载", "$activeCount", if (activeCount > 0) "进行中" else "空闲", Palette.Accent, tab == 2, Modifier.weight(1f)) { tab = 2 }
                }
                if (recentPlays.isNotEmpty() && tab != 3) {
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Eyebrow("最近播放 · ${recentPlays.size}", Palette.TextTertiary, Modifier.weight(1f))
                        Text("全部", color = Palette.Accent2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.pressScale(0.93f, true) { pendingRecentAll = true }.padding(4.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((i, r) in recentPlays.take(12).withIndex()) {
                            Column(Modifier.width(84.dp).pressScale(0.95f, true) { app.playback.playFrom(recentPlays, i) }) {
                                CoverImage(r, Modifier.size(84.dp), RoundedCornerShape(14.dp))
                                Spacer(Modifier.height(4.dp))
                                Text(r.title, color = if (current2?.key == r.key) Palette.Accent2 else Palette.TextPrimary, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 11.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(r.artist, color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }

        when (tab) {
            0 -> {
                if (records.isEmpty()) {
                    item(key = "recEmpty") {
                        StateMessage(
                            title = "还没有入库记录",
                            subtitle = "点行尾 ☆ 入库 · 0 积分",
                            icon = { Icon(Icons.Rounded.Star, null, tint = Palette.Good, modifier = Modifier.size(28.dp)) },
                            actionText = "去搜索", onAction = onGoSearch, accent = Palette.Good, modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                } else {
                    item(key = "recTip") {
                        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(3.dp).height(12.dp).clip(CircleShape).background(Palette.Good))
                            Spacer(Modifier.width(8.dp))
                            Text("${records.size} 首已入库 · 搜索优先命中 · 在线播放首解析约 0.5–1 分", color = Palette.TextTertiary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    itemsIndexed(records, key = { _, s -> "rec-" + s.key }) { idx, song ->
                        SongRow(
                            app = app, song = song, index = idx, recorded = true, localMatch = app.store.findLocalFor(song),
                            fromRecords = true, playing = current?.key == song.key, playbackRunning = playbackRunning,
                            modifier = Modifier.animateItem(),
                            onPlay = {
                                Unit
                                app.playback.playFrom(records, idx)
                            },
                            onDownload = { app.downloads.enqueue(song, app.settings.state.value.downloadQuality) },
                            onRemove = { pendingDeleteRecord = song }
                        )
                    }
                }
            }
            1 -> {
                if (local.isEmpty()) {
                    item(key = "localEmpty") {
                        StateMessage(
                            title = "还没有下载到手机的歌",
                            subtitle = "点行尾下载 · 0 积分",
                            icon = { Icon(Icons.Rounded.FolderOpen, null, tint = Palette.Accent2, modifier = Modifier.size(28.dp)) },
                            actionText = "去搜索", onAction = onGoSearch, accent = Palette.Accent2, modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                } else {
                    item(key = "localTip") {
                        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(3.dp).height(12.dp).clip(CircleShape).background(Palette.Accent2))
                            Spacer(Modifier.width(8.dp))
                            Text("${local.size} 首本地文件 · 共 ${Text.fmtSize(local.sumOf { it.localSize })} · Music/${LibraryStore.ALBUM_DIR}/", color = Palette.TextTertiary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    itemsIndexed(local, key = { _, s -> "loc-" + s.key }) { idx, song ->
                        SongRow(
                            app = app, song = song, index = idx, recorded = false, localMatch = null, fromRecords = false,
                            playing = current?.key == song.key, playbackRunning = playbackRunning,
                            modifier = Modifier.animateItem(),
                            onPlay = {
                                Unit
                                app.playback.playFrom(local, idx)
                            },
                            onDeleteLocal = { pendingDeleteLocal = song }
                        )
                    }
                }
            }
            3 -> {
                item(key = "playlists") { PlaylistSection(app = app, nav = app.discoverNav) }
            }
            else -> {
                val finishedCount = tasks.count { it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.FAILED }
                if (tasks.isEmpty()) {
                    item(key = "taskEmpty") {
                        StateMessage(
                            title = "暂无下载任务",
                            subtitle = "搜索页点行尾下载即可",
                            icon = { Icon(Icons.Rounded.CloudDownload, null, tint = Palette.Accent, modifier = Modifier.size(28.dp)) },
                            accent = Palette.Accent, modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                } else {
                    if (finishedCount > 0) {
                        item(key = "taskClear") {
                            Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("共 ${tasks.size} 个任务", color = Palette.TextTertiary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Text("清除已完成/失败", color = Palette.Accent2, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clip(CircleShape).pressScale(0.94f, true) { app.downloads.clearFinished() }.padding(horizontal = 10.dp, vertical = 5.dp))
                            }
                        }
                    }
                    items(tasks, key = { "task-" + it.key }) { t ->
                        DownloadTaskCard(app, t, Modifier.padding(horizontal = 16.dp, vertical = 5.dp).animateItem())
                    }
                }
            }
        }
    }

    if (pendingRecentAll) {
        pendingRecentAll = false
        app.playback.playFrom(recentPlays, 0)
    }
    pendingDeleteRecord?.let { s ->
        ConfirmDialog(
            title = "移除入库记录？",
            message = "《${s.title}》- ${s.artist}\n只删除这条本地记录（不影响已下载的文件），之后搜索它需要重新在线搜索。",
            confirmText = "移除", danger = true,
            onConfirm = { app.store.removeRecord(s.source, s.id); app.showToast("已从入库记录移除"); pendingDeleteRecord = null },
            onDismiss = { pendingDeleteRecord = null }
        )
    }
    pendingDeleteLocal?.let { s ->
        ConfirmDialog(
            title = "删除本地文件？",
            message = "《${s.title}》- ${s.artist}\n将从手机中永久删除该音频文件（${Text.fmtSize(s.localSize)}），删除后只能在线播放。",
            confirmText = "删除", danger = true,
            onConfirm = {
                val ok = app.store.deleteLocal(s)
                pendingDeleteLocal = null
                scope.launch {
                    app.store.refreshLocal()
                    app.showToast(if (ok) "已删除本地文件：${s.title}" else "删除失败，文件可能已被移除", !ok)
                }
            },
            onDismiss = { pendingDeleteLocal = null }
        )
    }
}

/** 统计小卡片（点击切换下方列表） */
@Composable
private fun StatTile(label: String, number: String, sub: String, color: Color, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) color.copy(alpha = 0.14f) else Palette.Surface, tween(200), label = "statBg")
    val border by animateColorAsState(if (selected) color.copy(alpha = 0.6f) else Palette.Line, tween(200), label = "statBorder")
    Column(
        modifier = modifier.pressScale(0.96f, true, onClick).clip(RoundedCornerShape(20.dp)).background(bg).border(1.dp, border, RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(5.dp))
            Text(label, color = if (selected) Palette.TextPrimary else Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(8.dp))
        Text(number, color = if (selected) color else Palette.TextPrimary, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold))
        Text(sub, color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), maxLines = 1)
    }
}

/** 下载任务卡片：封面 + 进度条 + 百分比/速度 + 质量/大小 + 暂停/继续/取消/重试 */
@Composable
private fun DownloadTaskCard(app: WxApp, t: DownloadTask, modifier: Modifier = Modifier) {
    val song = t.song
    var qualityOpen by remember(t.key) { mutableStateOf(false) }
    val statusColor = when (t.status) {
        DownloadStatus.COMPLETED -> Palette.Good
        DownloadStatus.FAILED -> Palette.Bad
        DownloadStatus.PAUSED -> Palette.Warn
        DownloadStatus.RESOLVING, DownloadStatus.QUEUED -> Palette.Accent
        else -> Palette.Accent2
    }
    Column(
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Palette.Surface).border(1.dp, Palette.Line, RoundedCornerShape(22.dp))
            .padding(start = 12.dp, end = 10.dp, top = 12.dp, bottom = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverImage(song, Modifier.size(52.dp), RoundedCornerShape(13.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(5.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val q = t.quality.lowercase()
                    val req = t.requestedQuality.lowercase()
                    val qc = if (Quality.isLossless(q)) Palette.Good else Palette.Accent2
                    if (t.status == DownloadStatus.QUEUED || t.status == DownloadStatus.RESOLVING) {
                        // 尚未解析出实际音质：显示所选档位
                        val shown = req.ifBlank { q }
                        if (shown.isNotBlank()) {
                            Row(
                                Modifier.clip(RoundedCornerShape(8.dp)).pressScale(0.93f, true) { qualityOpen = true }.padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Tag("所选 " + Quality.badge(shown), if (Quality.isLossless(shown)) Palette.Good else Palette.Accent2)
                                Text(" ▾", color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    } else if (q.isNotBlank()) {
                        // 实际音质（可点击改选音质 → 按新档位重新下载）
                        Row(
                            Modifier.clip(RoundedCornerShape(8.dp)).pressScale(0.93f, true) { qualityOpen = true }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Tag(Quality.badge(q) + " " + Quality.levelText(q), qc)
                            if (t.status != DownloadStatus.COMPLETED) Text(" ▾", color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall)
                        }
                        // 无权限/来源不支持 → 实际音质低于所选：明确标注「所选 X → 实际 Y」
                        if (req.isNotBlank() && req != q && t.status == DownloadStatus.DOWNLOADING || (req.isNotBlank() && req != q && t.status == DownloadStatus.PAUSED)) {
                            Tag("降级", Palette.Warn)
                        }
                    }
                    if (t.ext.isNotBlank() && t.status == DownloadStatus.COMPLETED) Tag(t.ext.uppercase(), Palette.TextSecondary)
                    StatusTag(t)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (t.status) {
                    DownloadStatus.DOWNLOADING, DownloadStatus.RESOLVING, DownloadStatus.QUEUED -> {
                        RoundIconButton(size = 36.dp, background = Palette.Warn.copy(alpha = 0.16f), border = Palette.Warn.copy(alpha = 0.5f), onClick = { app.downloads.pause(t.key); app.showToast("已暂停：${song.title}") }) {
                            Icon(Icons.Rounded.Pause, "暂停", tint = Palette.Warn, modifier = Modifier.size(17.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        RoundIconButton(size = 36.dp, background = Color(0x0FFFFFFF), border = Palette.LineStrong, onClick = { app.downloads.cancel(t.key) }) {
                            Icon(Icons.Rounded.Cancel, "取消", tint = Palette.TextSecondary, modifier = Modifier.size(17.dp))
                        }
                    }
                    DownloadStatus.PAUSED -> {
                        RoundIconButton(size = 36.dp, background = Palette.Accent2.copy(alpha = 0.16f), border = Palette.Accent2.copy(alpha = 0.5f), onClick = { app.downloads.resume(t.key); app.showToast("继续下载：${song.title}") }) {
                            Icon(Icons.Rounded.PlayArrow, "继续", tint = Palette.Accent2, modifier = Modifier.size(17.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        RoundIconButton(size = 36.dp, background = Color(0x0FFFFFFF), border = Palette.LineStrong, onClick = { app.downloads.cancel(t.key) }) {
                            Icon(Icons.Rounded.Cancel, "取消", tint = Palette.TextSecondary, modifier = Modifier.size(17.dp))
                        }
                    }
                    DownloadStatus.FAILED -> {
                        RoundIconButton(size = 36.dp, background = Palette.Accent.copy(alpha = 0.16f), border = Palette.Accent.copy(alpha = 0.5f), onClick = { app.downloads.retry(t.key) }) {
                            Icon(Icons.Rounded.Refresh, "重试", tint = Palette.Accent2, modifier = Modifier.size(17.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        RoundIconButton(size = 36.dp, background = Color(0x0FFFFFFF), border = Palette.LineStrong, onClick = { app.downloads.remove(t.key) }) {
                            Icon(Icons.Rounded.Cancel, "移除", tint = Palette.TextSecondary, modifier = Modifier.size(17.dp))
                        }
                    }
                    DownloadStatus.COMPLETED -> {
                        RoundIconButton(size = 36.dp, background = Palette.Good.copy(alpha = 0.16f), border = Palette.Good.copy(alpha = 0.5f), onClick = { app.playback.playNow(app.store.findLocalFor(song) ?: song) }) {
                            Icon(Icons.Rounded.PlayArrow, "播放本地文件", tint = Palette.Good, modifier = Modifier.size(17.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        RoundIconButton(size = 36.dp, background = Color(0x0FFFFFFF), border = Palette.LineStrong, onClick = { app.downloads.remove(t.key) }) {
                            Icon(Icons.Rounded.Cancel, "移除记录", tint = Palette.TextSecondary, modifier = Modifier.size(17.dp))
                        }
                    }
                    else -> {}
                }
            }
        }
        AnimatedContent(targetState = t.status, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) }, label = "taskProg") { status ->
            when (status) {
                DownloadStatus.QUEUED, DownloadStatus.RESOLVING -> {
                    Column(Modifier.padding(top = 10.dp, start = 2.dp, end = 2.dp)) {
                        IndeterminateBar(Palette.Accent)
                        Spacer(Modifier.height(6.dp))
                        val sel = t.requestedQuality.ifBlank { t.quality }.ifBlank { "flac" }
                        Text(if (status == DownloadStatus.QUEUED) "排队中…" else "正在解析（${Quality.badge(sel)} 优先，不支持时自动降级）…", color = statusColor, style = MaterialTheme.typography.labelSmall)
                    }
                }
                DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED -> {
                    Column(Modifier.padding(top = 10.dp, start = 2.dp, end = 2.dp)) {
                        val frac = if (t.total > 0) t.progress else 0f
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0x1AFFFFFF))) {
                            if (t.total > 0) Box(Modifier.fillMaxWidth(frac).height(4.dp).clip(CircleShape).background(if (status == DownloadStatus.PAUSED) Brush.horizontalGradient(listOf(Palette.Warn, Palette.Warn)) else Palette.BrandGradient))
                            else Box(Modifier.fillMaxWidth(0.35f).height(4.dp).clip(CircleShape).background(Brush.horizontalGradient(listOf(Color(0xFFFF6A00), Color(0xFFFFB347), Color(0xFFFF6A00)))))
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val pct = if (t.total > 0) "${(t.progress * 100).toInt()}%" else "已下载 ${Text.fmtSize(t.bytes)}"
                            Text(
                                buildString {
                                    append(pct)
                                    if (t.total > 0) append(" · ${Text.fmtSize(t.bytes)} / ${Text.fmtSize(t.total)}") else append(" · 大小未知")
                                    if (status == DownloadStatus.DOWNLOADING && t.speedBps > 0) append(" · ${Text.fmtSize(t.speedBps)}/s")
                                    if (status == DownloadStatus.PAUSED) append(" · 已暂停")
                                },
                                color = if (status == DownloadStatus.PAUSED) Palette.Warn else Palette.TextSecondary, style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }
                DownloadStatus.COMPLETED -> {
                    Row(Modifier.padding(top = 10.dp, start = 2.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = Palette.Good, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "已完成 · ${Text.fmtSize(if (t.total > 0) t.total else t.bytes)}" + (if (t.savedPath.isNotBlank()) " · ${t.savedPath}" else "") + " · 0 积分播放",
                            color = Palette.Good, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                DownloadStatus.FAILED -> {
                    Row(Modifier.padding(top = 10.dp, start = 2.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ErrorOutline, null, tint = Palette.Bad, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("下载失败：${t.error.ifBlank { "未知错误" }}", color = Palette.Bad, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                else -> {}
            }
        }
        // 自动降级提示：所选档位未能获取，实际下载为更低档位
        val req = t.requestedQuality.lowercase()
        val act = t.quality.lowercase()
        if (req.isNotBlank() && act.isNotBlank() && req != act && (t.status == DownloadStatus.DOWNLOADING || t.status == DownloadStatus.PAUSED || t.status == DownloadStatus.COMPLETED)) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Info, null, tint = Palette.Warn, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(5.dp))
                Text("所选 ${Quality.badge(req)} 不可用或无权限，已自动降级为 ${Quality.badge(act)}", color = Palette.Warn, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    if (qualityOpen) DownloadQualityDialog(app = app, song = song, currentTask = t, onDismiss = { qualityOpen = false })
}

/** 不确定进度条（暖色光带来回扫动） */
@Composable
private fun IndeterminateBar(color: Color) {
    // v2.1.2：30fps 节流（只在下条下载中显示；离开列表即停止）
    val phase = rememberAmbientPhase(active = true, periodMs = 1100, fps = 30)
    val x = -0.35f + 1.35f * phase
    Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color(0x1AFFFFFF))) {
        Box(
            Modifier.fillMaxWidth(0.35f).height(3.dp).graphicsLayer { translationX = x * size.width }.clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, color, Color.Transparent)))
        )
    }
}

@Composable
private fun StatusTag(t: DownloadTask) {
    when (t.status) {
        DownloadStatus.QUEUED -> Tag("排队中", Palette.Accent)
        DownloadStatus.RESOLVING -> Tag("解析地址中", Palette.Accent)
        DownloadStatus.DOWNLOADING -> {
            val pct = if (t.total > 0) "${(t.progress * 100).toInt()}%" else Text.fmtSize(t.bytes)
            Tag("下载中 $pct", Palette.Accent2, filled = true)
        }
        DownloadStatus.PAUSED -> Tag("已暂停 ${if (t.total > 0) "${(t.progress * 100).toInt()}%" else Text.fmtSize(t.bytes)}", Palette.Warn)
        DownloadStatus.COMPLETED -> Tag("已完成", Palette.Good)
        DownloadStatus.FAILED -> Tag("失败", Palette.Bad)
        else -> {}
    }
}

/** 通用确认对话框（墨色卡片 + 琥珀主按钮 / 红色危险按钮） */
@Composable
fun ConfirmDialog(title: String, message: String, confirmText: String, danger: Boolean = false, dontShowAgain: Boolean = false, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        // 深色实底卡片（不用 glassSurface 半透明渐变）：完全不透出底层内容，保证首次使用提示的文字清晰可读
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF23222A), Color(0xFF16151C), Color(0xFF101016)
                        )
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(28.dp))
                .padding(22.dp)
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = Palette.TextPrimary)
            Spacer(Modifier.height(10.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFE9E4DB), lineHeight = 23.sp)
            if (dontShowAgain) {
                Spacer(Modifier.height(10.dp))
                Text("确认后不再提示", style = MaterialTheme.typography.labelSmall, color = Color(0xFFB8B2A8))
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                GhostButton("取消", Modifier.weight(1f), color = Palette.TextPrimary, onClick = { onDismiss() })
                if (danger) {
                    Box(
                        modifier = Modifier.weight(1f).pressScale(0.95f, true, onConfirm).clip(CircleShape).background(Palette.Bad).padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) { Text(confirmText, color = Color.White, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)) }
                } else {
                    GradientButton(confirmText, Modifier.weight(1f), onClick = onConfirm)
                }
            }
        }
    }
}
