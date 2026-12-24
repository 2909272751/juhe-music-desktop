package com.wxmusic.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wxmusic.app.WxApp
import com.wxmusic.app.core.ArtistCard
import com.wxmusic.app.core.CollectionCard
import com.wxmusic.app.core.CollectionDetail
import com.wxmusic.app.core.DetailKind
import com.wxmusic.app.core.Song
import com.wxmusic.app.core.Sources
import com.wxmusic.app.data.DiscoverRepository
import kotlinx.coroutines.launch

/**
 * 协程安全调用：捕获普通异常返回 failure，但 CancellationException 必须继续抛出
 * （runCatching 会把挂起函数被取消时的 CancellationException 也吞掉，随后在已离开组合的 scope 上写状态 →
 *  报 "The coroutine scope left the composition" 或被当成加载失败）。
 */
internal inline fun <T> safeRun(block: () -> T): Result<T> = try { Result.success(block()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { Result.failure(e) }

/** 搜索/曲库可进入的详情目标（非空时由 MainActivity 的返回键先关闭详情） */
data class DetailTarget(
    val kind: DetailKind,
    val card: CollectionCard,
    val source: String,
    val playlistId: String = "",
    val artist: ArtistCard? = null
)

/** 详情导航状态（MainActivity 持有，用于预测性返回逐级关闭详情） */
class DiscoverNav {
    var detail by mutableStateOf<DetailTarget?>(null)
    fun open(t: DetailTarget) { detail = t }
    fun close() { detail = null }
}

// ====================================================================== 详情页（专辑 / 歌单 / 榜单 / 歌手 / 本地歌单）—— 覆盖层，带返回

@Composable
fun DetailOverlay(app: WxApp, nav: DiscoverNav, target: DetailTarget, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var loading by remember(target) { mutableStateOf(true) }
    var error by remember(target) { mutableStateOf<String?>(null) }
    var errorAuth by remember(target) { mutableStateOf(false) }
    var detail by remember(target) { mutableStateOf<CollectionDetail?>(null) }
    var songs by remember(target) { mutableStateOf<List<Song>>(emptyList()) }
    var page by remember(target) { mutableIntStateOf(1) }
    var isEnd by remember(target) { mutableStateOf(true) }
    var loadingMore by remember(target) { mutableStateOf(false) }
    var reload by remember(target) { mutableIntStateOf(0) }
    var expandDesc by remember(target) { mutableStateOf(false) }
    var cacheHint by remember(target) { mutableStateOf("") }
    var renameOpen by remember(target) { mutableStateOf(false) }
    // v2.2.18：歌单内多选删除（长按歌曲行进入）
    var selectMode by remember(target) { mutableStateOf(false) }
    val selectedKeys = remember(target) { androidx.compose.runtime.mutableStateOf<Set<String>>(emptySet()) }
    var confirmRemove by remember(target) { mutableStateOf(false) }
    // 本地歌单
    val playlists by app.store.playlists.collectAsState()
    val localPl = remember(target.playlistId, playlists) { playlists.firstOrNull { it.id == target.playlistId } }
    // 开发调试（仅本地验证用）：-Dwxmusic.debug.selectFirst=1 打开本地歌单时自动进入多选并选中首两首
    LaunchedEffect(target.playlistId, localPl?.songs?.size) {
        val flag = System.getProperty("wxmusic.debug.selectFirst")?.toIntOrNull() ?: 0
        if (flag > 0 && target.playlistId.isNotBlank() && localPl != null && localPl.songs.isNotEmpty() && !selectMode) {
            selectMode = true
            selectedKeys.value = localPl.songs.take(minOf(flag, localPl.songs.size)).map { it.key }.toSet()
        }
    }


    LaunchedEffect(target, reload) {
        if (target.playlistId.isNotBlank()) { loading = false; songs = localPl?.songs ?: emptyList(); cacheHint = ""; return@LaunchedEffect }
        loading = true; error = null; errorAuth = false
        try {
            val r: DiscoverRepository.Fetched<CollectionDetail> = when (target.kind) {
                DetailKind.ARTIST -> target.artist?.let { app.discover.artistWorks(it, 1) } ?: app.discover.detail(DetailKind.ARTIST, target.source, target.card, 1)
                DetailKind.TOP -> app.discover.topDetail(target.source, target.card)
                DetailKind.SHEET -> app.discover.detail(DetailKind.SHEET, target.source, target.card, 1)
                DetailKind.ALBUM -> app.discover.detail(DetailKind.ALBUM, target.source, target.card, 1)
            }
            detail = r.value; songs = r.value.songs; isEnd = r.value.isEnd; page = 1
            cacheHint = if (r.fromCache) "缓存命中 · 0 积分" else ""
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: DiscoverRepository.DiscoverError) {
            error = e.msg; errorAuth = e.auth
        } catch (e: Exception) { error = "加载失败：${e.message ?: "请检查网络"}，可点重试" }
        loading = false
    }
    // v2.2.21：本地歌单不用快照 —— 歌单数据一变化（如点心形取消收藏）行立即消失（animateItem 淡出）
    LaunchedEffect(localPl?.id, localPl?.songs) {
        if (target.playlistId.isNotBlank()) songs = localPl?.songs ?: emptyList()
    }
    fun loadMore() {
        if (target.kind != DetailKind.ARTIST || isEnd || loadingMore || loading) return
        loadingMore = true
        scope.launch {
            safeRun { target.artist?.let { app.discover.artistWorks(it, page + 1) } ?: app.discover.detail(DetailKind.ARTIST, target.source, target.card, page + 1) }
                .onSuccess { r -> val d = r.value; val keys = songs.map { it.key }.toHashSet(); songs = songs + d.songs.filter { keys.add(it.key) }; isEnd = d.isEnd; page++ }
            loadingMore = false
        }
    }

    val card = detail?.card ?: target.card
    val isLocalList = target.playlistId.isNotBlank()
    fun exitSelect() { selectMode = false; selectedKeys.value = emptySet() }
    // 返回键优先退出多选模式（不关闭详情页）
    // 桌面端快捷键：多选模式下 Esc 退出多选、Delete 请求删除选中；非多选 Esc 关闭详情
    val keyFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { keyFocus.requestFocus() } }
    Box(
        modifier.fillMaxSize().background(Palette.BgDeep)
            .focusRequester(keyFocus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) false
                else when (ev.key) {
                    Key.Escape -> { if (selectMode) { exitSelect(); true } else { onClose(); true } }
                    Key.Delete -> { if (selectMode && isLocalList && selectedKeys.value.isNotEmpty()) { confirmRemove = true; true } else false }
                    else -> false
                }
            }
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
            // ---------- 头部：封面 + 标题 + 操作 ----------
            item(key = "dh") {
                Box(Modifier.fillMaxWidth().heightIn(max = 300.dp).height(if (isLocalList) 224.dp else 300.dp)) {
                    val cover = card.artwork.ifBlank { if (target.kind == DetailKind.ARTIST) target.artist?.avatar.orEmpty() else "" }
                    if (cover.isNotBlank()) {
                        RemoteImage(url = cover, contentDescription = null, modifier = Modifier.fillMaxSize().graphicsLayerBlur(), maxSize = 480)
                    }
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xB30A0A0F), 0.45f to Color(0x800A0A0F), 1f to Palette.BgDeep)))
                    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            RoundIconButton(size = 40.dp, background = Color(0x33FFFFFF), onClick = { if (selectMode) exitSelect() else onClose() }) {
                                Icon(if (selectMode) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack, if (selectMode) "退出多选" else "返回", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.weight(1f))
                            if (selectMode && isLocalList) {
                                val allSelected = songs.isNotEmpty() && selectedKeys.value.size >= songs.size
                                Text("已选 ${selectedKeys.value.size} 首", color = Color.White, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"), maxLines = 1)
                                Spacer(Modifier.width(8.dp))
                                ActionPillDark(if (allSelected) "取消全选" else "全选") { selectedKeys.value = if (allSelected) emptySet() else songs.map { it.key }.toSet() }
                                Spacer(Modifier.width(8.dp))
                                ActionPillDark("删除", danger = true, enabled = selectedKeys.value.isNotEmpty()) { confirmRemove = true }
                            }
                            if (!selectMode && isLocalList) {
                                // 本地歌单：重命名 + 删除（二次确认）；v2.2.21：「我的歌单」不显示（不可改名/删除）
                                if (com.wxmusic.app.core.MyPlaylist.canModify(target.playlistId)) {
                                    RoundIconButton(size = 40.dp, background = Color(0x33FFFFFF), onClick = { renameOpen = true }) { Icon(Icons.Rounded.Edit, "重命名歌单", tint = Color.White, modifier = Modifier.size(18.dp)) }
                                    Spacer(Modifier.width(8.dp))
                                    ConfirmDeletePlaylistButton(app = app) { app.store.deletePlaylist(target.playlistId); app.showToast("已删除歌单"); onClose() }
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Box(Modifier.size(if (isLocalList) 92.dp else 112.dp).clip(if (target.kind == DetailKind.ARTIST) CircleShape else RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(Color(0xFF2A2118), Color(0xFF141218)))).border(1.dp, Color(0x26FFFFFF), if (target.kind == DetailKind.ARTIST) CircleShape else RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                                val art = card.artwork.ifBlank { target.artist?.avatar.orEmpty() }
                                if (art.isNotBlank()) RemoteImage(url = art, contentDescription = card.title, modifier = Modifier.fillMaxSize(), maxSize = 320)
                                else if (isLocalList) Icon(
                                    if (com.wxmusic.app.core.MyPlaylist.isSystem(target.playlistId)) Icons.Rounded.Favorite else Icons.AutoMirrored.Rounded.QueueMusic,
                                    null, tint = if (com.wxmusic.app.core.MyPlaylist.isSystem(target.playlistId)) Palette.Bad else Palette.Accent2,
                                    modifier = Modifier.size(if (isLocalList) 34.dp else 38.dp)
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f).padding(bottom = 4.dp)) {
                                val kindLabel: String = when { isLocalList -> "我的歌单"; target.kind == DetailKind.ALBUM -> "专辑"; target.kind == DetailKind.SHEET -> "歌单"; target.kind == DetailKind.TOP -> "榜单"; else -> "歌手" }
                                Eyebrow(kindLabel, Palette.Accent2)
                                Spacer(Modifier.height(4.dp))
                                Text((if (isLocalList) localPl?.name else null)?.ifBlank { null } ?: card.title.ifBlank { "未命名" }, color = Color.White, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(3.dp))
                                val meta = buildString {
                                    if (isLocalList) {
                                        // v2.2.22：本地歌单计数只显示一次，从歌单实时数据派生（取消收藏后立即变 0 / 空）
                                        val n = localPl?.songs?.size ?: songs.size
                                        append(if (n > 0) "$n 首" else "空歌单")
                                        if (com.wxmusic.app.core.MyPlaylist.isSystem(target.playlistId)) append(" · 0 积分")
                                    } else {
                                        if (card.artist.isNotBlank() && card.artist != "歌手") append(card.artist)
                                        if (card.date.isNotBlank()) { if (isNotEmpty()) append(" · "); append(card.date) }
                                        val n = songs.size.takeIf { it > 0 } ?: card.worksNum
                                        if (n > 0) { if (isNotEmpty()) append(" · "); append("$n 首") }
                                        if (target.source.isNotBlank()) append(if (isNotEmpty()) "  ·  " else "").append(Sources.label(target.source))
                                    }
                                }
                                Text(meta, color = Color(0xCCFFFFFF), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (cacheHint.isNotBlank()) Text(cacheHint, color = Palette.Good, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp))
                            }
                        }
                        Spacer(Modifier.height(if (isLocalList) 16.dp else 12.dp))
                    }
                }
            }
            if (card.description.isNotBlank() && target.kind != DetailKind.TOP) {
                item(key = "desc") {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(card.description, color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = if (expandDesc) 20 else 2, overflow = TextOverflow.Ellipsis)
                        if (card.description.length > 60) Text(if (expandDesc) "收起" else "展开", color = Palette.Accent2, style = MaterialTheme.typography.labelMedium, modifier = Modifier.pressScale(0.93f, true) { expandDesc = !expandDesc }.padding(vertical = 4.dp))
                    }
                }
            }
            // ---------- 操作条：播放全部 / 加入队列 / 加入歌单 / 下载全部 ----------
            item(key = "dactions") {
                // v2.2.21 曲库专项 R2：窄屏/大字体下操作条可横向滚动，4 个按钮不再被裁切
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.clip(CircleShape).background(Palette.BrandGradient).pressScale(0.95f, true) {
                            Unit
                            if (songs.isNotEmpty()) { app.playback.playFrom(songs, 0); app.showToast("播放全部：${songs.size} 首") } else app.showToast("列表为空", true)
                        }.padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.PlayArrow, "播放全部", tint = Palette.Ink, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("播放全部", color = Palette.Ink, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold))
                    }
                    ActionPill("加入队列") { val n = app.playback.addToQueue(songs); app.showToast(if (n > 0) "已加入播放队列：$n 首" else "已在队列中", n == 0) }
                    ActionPill("加入歌单") {
                        if (songs.isNotEmpty()) {
                            // v2.2.18：整张外部歌单加入本地歌单时直接用外部歌单原名（同名复用，不再弹选择器）
                            if (!isLocalList && target.playlistId.isBlank() && card.title.isNotBlank()) {
                                val (name, n) = app.store.addToPlaylistNamed(card.title, songs)
                                app.showToast(if (n > 0) "已加入《$name》 $n 首" else "已在《$name》中", n == 0)
                            } else app.openPlaylistPicker(songs)
                        }
                    }
                    ActionPill("下载") { app.downloads.enqueueAll(songs); app.showToast("已添加 ${songs.size} 首到下载") }
                }
            }
            when {
                loading -> item(key = "dl") { ListSkeleton(count = 6, modifier = Modifier.padding(horizontal = 8.dp)) }
                error != null -> item(key = "de") {
                    if (errorAuth) StateMessage(
                        title = "API Key 无效", subtitle = error ?: "", icon = { Icon(Icons.Rounded.Refresh, null, tint = Palette.Warn, modifier = Modifier.size(28.dp)) },
                        actionText = "重试", onAction = { reload++ }, accent = Palette.Warn
                    ) else ErrorState(title = "加载失败", message = error ?: "", onRetry = { reload++ })
                }
                songs.isEmpty() -> item(key = "dempty") { StateMessage(title = if (isLocalList) "歌单还是空的" else "暂无歌曲", subtitle = if (isLocalList) (if (com.wxmusic.app.core.MyPlaylist.isSystem(target.playlistId)) "点歌曲行尾的 ♡ 即可收藏到这里；也可在专辑/歌单页点「加入歌单」" else "在歌曲行或专辑/歌单页点「加入歌单」即可添加") else "换个内容试试", icon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = Palette.TextTertiary, modifier = Modifier.size(28.dp)) }, accent = Palette.Accent2) }
                else -> itemsIndexed(songs, key = { i, s -> "ds-$i-${s.key}" }) { idx, song ->
                    SongRow(
                        app = app, song = song, index = idx, recorded = app.store.isRecorded(song.source, song.id),
                        localMatch = app.store.findLocalFor(song), fromRecords = false,
                        playing = app.playback.current.collectAsState().value?.key == song.key,
                        playbackRunning = app.playback.isPlaying.collectAsState().value,
                        modifier = Modifier.animateItem(),
                        selectMode = selectMode,
                        selected = song.key in selectedKeys.value,
                        onToggleSelect = {
                            Unit
                            val cur = selectedKeys.value
                            selectedKeys.value = if (song.key in cur) cur - song.key else cur + song.key
                        },
                        onLongPress = if (isLocalList) ({
                            Unit
                            selectMode = true
                            selectedKeys.value = setOf(song.key)
                        }) else null,
                        onPlay = { app.playback.playFrom(songs, idx) },
                        onToggleRecord = { app.toggleRecord(song) },
                        onDownload = { app.downloads.enqueue(song, app.songPrefs[song.key] ?: app.settings.state.value.downloadQuality) },
                        onRemove = if (isLocalList) ({ app.store.removeFromPlaylist(target.playlistId, song.key); app.showToast("已从歌单移除") }) else null
                    )
                }
            }
            if (target.kind == DetailKind.ARTIST && !isEnd && songs.isNotEmpty()) {
                item(key = "dmore") {
                    Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                        GhostButton(if (loadingMore) "加载中…" else "加载更多作品", color = Palette.TextPrimary) { loadMore() }
                    }
                }
            }
        }
        // v2.2.18：批量移出歌单二次确认
        if (confirmRemove) {
            val keys = selectedKeys.value
            val plName = localPl?.name ?: card.title
            ConfirmDialog(
                title = "从《$plName》移除 ${keys.size} 首歌？",
                message = "只从该歌单移除，不影响已下载的文件与在线可播性。",
                confirmText = "移除", danger = true,
                onConfirm = {
                    songs = songs.filter { it.key !in keys }
                    app.store.removeFromPlaylist(target.playlistId, keys.toList())
                    app.showToast("已从《$plName》移除 ${keys.size} 首")
                    confirmRemove = false
                    exitSelect()
                },
                onDismiss = { confirmRemove = false }
            )
        }
        // 重命名歌单（本地歌单）
        if (renameOpen && isLocalList) {
            NameInputSheet(
                title = "重命名歌单", eyebrow = "RENAME PLAYLIST", placeholder = "歌单名称", initial = localPl?.name ?: card.title,
                confirmText = "保存",
                onConfirm = { n -> val trimmed = n.trim(); if (trimmed.isNotEmpty()) { app.store.renamePlaylist(target.playlistId, trimmed); app.showToast("已重命名为《$trimmed》") } },
                onDismiss = { renameOpen = false }
            )
        }
    }
}

/** v2.2.23：歌单卡片长按菜单——居中卡片弹窗（3 项以内最简洁；不依赖底部 insets，任何字号都不裁切） */
@Composable
private fun PlaylistActionDialog(
    title: String,
    subtitle: String,
    actions: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    // 0→1 入场（缩放 + 淡入），1→0 退场（稍快），关窗等动画播完再真正 dismiss
    val progress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow, visibilityThreshold = 0.001f))
    }
    val animateOut: (() -> Unit) -> Unit = { after ->
        if (!closing) {
            closing = true
            scope.launch {
                progress.animateTo(0f, androidx.compose.animation.core.tween(130, easing = androidx.compose.animation.core.FastOutLinearInEasing))
                after()
            }
        }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { animateOut(onDismiss) },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val p = progress.value.coerceIn(0f, 1f)
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // 遮罩
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = p }
                    .background(Color.Black.copy(alpha = 0.66f))
                    .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { animateOut(onDismiss) }
            )
            Column(
                Modifier.fillMaxWidth(0.88f).widthIn(max = 340.dp)
                    .graphicsLayer {
                        alpha = p
                        scaleX = 0.92f + 0.08f * p
                        scaleY = 0.92f + 0.08f * p
                        translationY = (1f - p) * 28.dp.toPx()
                    }
                    .clip(RoundedCornerShape(26.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF262229), Color(0xFF14131A), Color(0xFF0D0C11))))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(26.dp))
                    
                    
            ) {
                Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 6.dp)) {
                    Eyebrow("PLAYLIST", Palette.Accent2)
                    Spacer(Modifier.height(4.dp))
                    Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
                // 动作列表：超高时可滚动（字号极大时也不会裁切）
                // 可用高度按屏幕 82% 估算（居中卡片不依赖 sheet 的 insets），极端字号下动作列表可滚动
                val maxList = 520.dp   // 桌面端：动作列表最大高度（超高滚动）
                Column(Modifier.fillMaxWidth().heightIn(max = maxList).verticalScroll(rememberScrollState())) {
                    for ((label, act) in actions) {
                        val danger = label.startsWith("删除")
                        Row(
                            Modifier.fillMaxWidth().pressScale(0.985f, true) {
                                Unit
                                animateOut { onDismiss(); act() }
                            }.padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                label, color = if (danger) Color(0xFFFF9AA6) else Palette.TextPrimary,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (label != actions.last().first) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x0FFFFFFF)))
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
                // 取消（与动作区区分）
                Row(
                    Modifier.fillMaxWidth().pressScale(0.985f, true) {
                        Unit
                        animateOut(onDismiss)
                    }.padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
                ) {
                    Text("取消", color = Palette.TextSecondary, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium))
                }
            }
        }
    }
}

/** v2.2.20：歌单卡片长按菜单（弹层版，v2.2.23 起仅用于「合并到其他歌单…」的目标选择列表） */
@Composable
private fun PlaylistActionSheet(title: String, subtitle: String, actions: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    BottomSheetHost(onDismiss = onDismiss) {
        val sheetMax = LocalSheetMaxHeight.current
        // 头部固定（约 96dp：eyebrow + 单行标题 + 可选副标题 + 间距），其余全给动作列表
        val listMax = (sheetMax - 112.dp).coerceAtLeast(120.dp)
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow("PLAYLIST", Palette.Accent2)
                    Spacer(Modifier.height(3.dp))
                    // 长歌单名：单行省略，绝不把菜单项挤出屏幕
                    Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                RoundIconButton(size = 32.dp, background = Color(0x0FFFFFFF), onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭", tint = Palette.TextSecondary, modifier = Modifier.size(17.dp)) }
            }
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier.fillMaxWidth().heightIn(max = listMax).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for ((label, act) in actions) {
                    val danger = label.startsWith("删除")
                    Row(
                        modifier = Modifier.fillMaxWidth().pressScale(0.98f, true) {
                            Unit
                            onDismiss(); act()
                        }
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (danger) Palette.Bad.copy(alpha = 0.12f) else Color(0x0DFFFFFF))
                            .border(1.dp, if (danger) Palette.Bad.copy(alpha = 0.45f) else Palette.Line, RoundedCornerShape(18.dp))
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            label, color = if (danger) Color(0xFFFFC9D0) else Palette.TextPrimary,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

/** v2.2.18：深色/危险样式的小胶囊（多选工具条用） */
@Composable
private fun ActionPillDark(text: String, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val fg = when { !enabled -> Color(0x66FFFFFF); danger -> Color(0xFFFFC9D0); else -> Color.White }
    Box(
        Modifier.clip(CircleShape)
            .background(if (danger) Palette.Bad.copy(alpha = if (enabled) 0.85f else 0.35f) else Color(0x2EFFFFFF))
            .border(1.dp, if (danger) Palette.Bad.copy(alpha = 0.9f) else Color(0x44FFFFFF), CircleShape)
            .pressScale(0.93f, enabled) {
                if (enabled) Unit
                onClick()
            }
            .padding(horizontal = 13.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = fg, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), maxLines = 1) }
}

@Composable
private fun ActionPill(text: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape).background(Color(0x14FFFFFF)).border(1.dp, Palette.LineStrong, CircleShape).pressScale(0.93f, true) {
            Unit
            onClick()
        }.padding(horizontal = 10.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = Palette.TextPrimary, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1) }
}

private fun Modifier.graphicsLayerBlur(): Modifier = this.blur(28.dp)

// ====================================================================== 本地歌单（曲库 Tab 内嵌）

@Composable
fun PlaylistSection(app: WxApp, nav: DiscoverNav, modifier: Modifier = Modifier) {
    val playlists by app.store.playlists.collectAsState()
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<com.wxmusic.app.core.LocalPlaylist?>(null) }
    // v2.2.20：歌单卡片长按菜单（重命名 / 合并 / 删除）；合并 = 选目标歌单去重追加后删除源歌单
    var menuFor by remember { mutableStateOf<com.wxmusic.app.core.LocalPlaylist?>(null) }
    // 开发调试（仅本地验证用）：-Dwxmusic.debug.playlistMenu=<id> 自动打开该歌单卡片菜单
    LaunchedEffect(playlists.size) {
        val id = System.getProperty("wxmusic.debug.playlistMenu")
        if (!id.isNullOrBlank() && menuFor == null) playlists.firstOrNull { it.id == id }?.let { menuFor = it }
    }
    var mergeSource by remember { mutableStateOf<com.wxmusic.app.core.LocalPlaylist?>(null) }
    var deleteFor by remember { mutableStateOf<com.wxmusic.app.core.LocalPlaylist?>(null) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("我的歌单 · ${playlists.size}", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                if (playlists.size > 1) Text("长按歌单卡片可重命名 / 合并 / 删除", color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), maxLines = 1)
            }
            Row(
                Modifier.clip(CircleShape).background(Palette.Accent.copy(alpha = 0.18f)).border(1.dp, Palette.Accent.copy(alpha = 0.5f), CircleShape).pressScale(0.93f, true) { Unit; creating = true; newName = "" }.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Add, "新建歌单", tint = Palette.Accent2, modifier = Modifier.size(14.dp))
                Text("新建歌单", color = Palette.Accent2, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
            }
        }
        if (creating) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(Palette.Surface).border(1.dp, Palette.Line, RoundedCornerShape(16.dp)).padding(12.dp)) {
                val focusReq = remember { androidx.compose.ui.focus.FocusRequester() }
                LaunchedEffect(Unit) { runCatching { focusReq.requestFocus() } }
                Box(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                    if (newName.isEmpty()) Text("歌单名称（如：粤语金曲）", color = Palette.TextTertiary, style = MaterialTheme.typography.bodyMedium)
                    BasicTextField(
                        value = newName, onValueChange = { if (it.length <= 30) newName = it }, singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(Palette.Accent),
                        modifier = Modifier.fillMaxWidth().focusRequester(focusReq)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GradientButton("创建", Modifier.weight(1f)) {
                        val pl = app.store.createPlaylist(newName.trim().ifBlank { "新歌单" }); creating = false; app.showToast("已创建歌单《${pl.name}》")
                    }
                    GhostButton("取消", Modifier.weight(1f)) { creating = false }
                }
            }
        }
        if (playlists.isEmpty()) {
            StateMessage(title = "还没有歌单", subtitle = "搜索页「加入歌单」或点下方新建", icon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = Palette.Accent2, modifier = Modifier.size(28.dp)) }, actionText = "新建歌单", onAction = { creating = true }, accent = Palette.Accent2)
        } else {
            for (pl in playlists) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).combinedPressable(
                        scaleDown = 0.98f,
                        onClick = {
                            nav.open(DetailTarget(DetailKind.SHEET, CollectionCard(id = pl.id, title = pl.name, artist = "", artwork = pl.cover, worksNum = pl.songs.size, source = "local"), "local", playlistId = pl.id))
                        },
                        onLongClick = {
                            Unit
                            // v2.2.22：没有可用动作时不弹空面板（系统歌单不可改名/删除，且只有 1 个歌单时也无从合并）
                            val hasActions = !com.wxmusic.app.core.MyPlaylist.isSystem(pl.id) || playlists.size > 1
                            if (hasActions) menuFor = pl
                            else app.showToast("「${pl.name}」是系统歌单，不可重命名或删除", true)
                        }
                    ).clip(RoundedCornerShape(18.dp)).background(Palette.Surface).border(1.dp, Palette.Line, RoundedCornerShape(18.dp)).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isSystem = com.wxmusic.app.core.MyPlaylist.isSystem(pl.id)
                    // v2.2.21 曲库专项 R2：封面 56→52dp、圆角 14→12dp，与歌曲行 60dp 封面 / 18dp 卡片形成比例层级
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(Color(0xFF2A2118), Color(0xFF141218)))), contentAlignment = Alignment.Center) {
                        if (pl.cover.isNotBlank()) RemoteImage(url = pl.cover, contentDescription = pl.name, modifier = Modifier.fillMaxSize(), maxSize = 180)
                        // v2.2.18：「我的歌单」专用封面（心形）
                        else Icon(if (isSystem) Icons.Rounded.Favorite else Icons.AutoMirrored.Rounded.QueueMusic, null, tint = if (isSystem) Palette.Bad else Palette.Accent2, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(pl.name, color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            pl.songs.firstOrNull()?.let { "${pl.songs.size} 首 · ${it.title} 等" }
                                ?: if (com.wxmusic.app.core.MyPlaylist.isSystem(pl.id)) "收藏的歌会出现在这里" else "空歌单 · 点开可添加或删除",
                            color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    // 重命名（v1.4.0）；v2.2.18：「我的歌单」不可重命名/删除
                    if (!isSystem) {
                        RoundIconButton(size = 38.dp, background = Color(0x0FFFFFFF), border = Palette.Line, onClick = { Unit; renaming = pl }) {
                            Icon(Icons.Rounded.Edit, "重命名歌单", tint = Palette.TextSecondary, modifier = Modifier.size(17.dp))
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    RoundIconButton(size = 38.dp, background = Palette.Accent.copy(alpha = 0.18f), border = Palette.Accent.copy(alpha = 0.5f), onClick = {
                        Unit
                        if (pl.songs.isNotEmpty()) { app.playback.playFrom(pl.songs, 0); app.showToast("播放歌单《${pl.name}》") }
                    }) {
                        Icon(Icons.Rounded.PlayArrow, "播放歌单", tint = Palette.Accent2, modifier = Modifier.size(19.dp))
                    }
                }
            }
        }
        renaming?.let { pl ->
            NameInputSheet(
                title = "重命名歌单", eyebrow = "RENAME PLAYLIST", placeholder = "歌单名称", initial = pl.name, confirmText = "保存",
                onConfirm = { n -> val trimmed = n.trim(); if (trimmed.isNotEmpty()) { app.store.renamePlaylist(pl.id, trimmed); app.showToast("已重命名为《$trimmed》") } },
                onDismiss = { renaming = null }
            )
        }
        // v2.2.20：歌单卡片长按菜单
        menuFor?.let { pl ->
            val isSystem = com.wxmusic.app.core.MyPlaylist.isSystem(pl.id)
            PlaylistActionDialog(
                title = pl.name,
                subtitle = "${pl.songs.size} 首" + (if (isSystem) " · 系统歌单" else ""),
                actions = buildList {
                    if (!isSystem) add("重命名" to { menuFor = null; renaming = pl })
                    if (playlists.size > 1) add("合并到其他歌单…" to { menuFor = null; mergeSource = pl })
                    if (!isSystem) add("删除歌单" to { menuFor = null; deleteFor = pl })
                },
                onDismiss = { menuFor = null }
            )
        }
        // 合并：选择目标歌单（源为「我的歌单」时仅允许并入它，不允许删除它）
        mergeSource?.let { src ->
            val targets = playlists.filter { it.id != src.id }
            PlaylistActionSheet(
                title = "合并《${src.name}》到…",
                subtitle = "去重追加后删除源歌单" + if (com.wxmusic.app.core.MyPlaylist.isSystem(src.id)) "（「我的歌单」本身保留）" else "",
                actions = targets.map { t ->
                    "《${t.name}》（${t.songs.size} 首）" to {
                        val (added, total) = app.store.mergePlaylist(src.id, t.id)
                        mergeSource = null
                        app.showToast(
                            when {
                                added < 0 -> "「我的歌单」不能作为合并源删除"
                                added == 0 && total == 0 -> "两个歌单都是空的，已删除源歌单"
                                added == 0 -> "目标歌单已包含全部歌曲，源歌单已删除"
                                else -> "已合并 $added 首到《${t.name}》" + if (com.wxmusic.app.core.MyPlaylist.isSystem(src.id)) "" else "，已删除《${src.name}》"
                            },
                            added < 0
                        )
                    }
                },
                onDismiss = { mergeSource = null }
            )
        }
        deleteFor?.let { pl ->
            ConfirmDialog(
                title = "删除歌单《${pl.name}》？",
                message = "只删除这个歌单（${pl.songs.size} 首），不会删除已下载的文件；歌曲仍在「我的歌单」或其他歌单里时不受影响。",
                confirmText = "删除", danger = true,
                onConfirm = { app.store.deletePlaylist(pl.id); app.showToast("已删除歌单《${pl.name}》"); deleteFor = null },
                onDismiss = { deleteFor = null }
            )
        }
    }
}

// ====================================================================== 加入歌单弹层（任意来源的歌曲/整张专辑/歌单 一键加入本地歌单）

@Composable
fun PlaylistPickerDialog(app: WxApp, songs: List<Song>, onDismiss: () -> Unit) {
    val playlists by app.store.playlists.collectAsState()
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Palette.SurfaceHigh).border(1.dp, Palette.LineStrong, RoundedCornerShape(28.dp)).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow("ADD TO PLAYLIST", Palette.Accent2)
                    Spacer(Modifier.height(3.dp))
                    Text(if (songs.size == 1) "把《${songs[0].title}》加入歌单" else "把 ${songs.size} 首歌加入歌单", style = MaterialTheme.typography.titleLarge, color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                RoundIconButton(size = 32.dp, background = Color(0x0FFFFFFF), onClick = onDismiss) { Icon(Icons.Rounded.Add, "关闭", tint = Palette.TextSecondary, modifier = Modifier.rotate45().size(17.dp)) }
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (pl in playlists.sortedBy { if (com.wxmusic.app.core.MyPlaylist.isSystem(it.id)) 0 else 1 }) {
                    Row(
                        Modifier.fillMaxWidth().pressScale(0.97f, true) {
                            Unit
                            val n = app.store.addToPlaylist(pl.id, songs)
                            app.showToast(if (n > 0) "已添加 $n 首到《${pl.name}》" else "这些歌已在《${pl.name}》中", n == 0)
                            onDismiss()
                        }.clip(RoundedCornerShape(16.dp)).background(Color(0x0DFFFFFF)).border(1.dp, Palette.Line, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(Brush.linearGradient(listOf(Color(0xFF2A2118), Color(0xFF141218)))), contentAlignment = Alignment.Center) {
                            val sys = com.wxmusic.app.core.MyPlaylist.isSystem(pl.id)
                            Icon(if (sys) Icons.Rounded.Favorite else Icons.AutoMirrored.Rounded.QueueMusic, null, tint = if (sys) Palette.Bad else Palette.Accent2, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(pl.name, color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${pl.songs.size} 首", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(Icons.Rounded.Add, "加入", tint = Palette.Accent2, modifier = Modifier.size(20.dp))
                    }
                }
                if (playlists.isEmpty() && !creating) Text("还没有歌单，新建一个吧", color = Palette.TextTertiary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
                if (creating) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x0DFFFFFF)).border(1.dp, Palette.Accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp)).padding(12.dp)) {
                        val focusReq = remember { androidx.compose.ui.focus.FocusRequester() }
                        LaunchedEffect(Unit) { runCatching { focusReq.requestFocus() } }
                        Box(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                            if (newName.isEmpty()) Text("新歌单名称（如：粤语金曲）", color = Palette.TextTertiary, style = MaterialTheme.typography.bodyMedium)
                            BasicTextField(
                                value = newName, onValueChange = { if (it.length <= 30) newName = it }, singleLine = true,
                                textStyle = androidx.compose.ui.text.TextStyle(color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(Palette.Accent),
                                modifier = Modifier.fillMaxWidth().focusRequester(focusReq)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GradientButton("创建并添加", Modifier.weight(1f)) {
                                val pl = app.store.createPlaylist(newName.trim().ifBlank { "新歌单" })
                                val n = app.store.addToPlaylist(pl.id, songs)
                                app.showToast("已新建《${pl.name}》并添加 $n 首")
                                onDismiss()
                            }
                            GhostButton("取消", Modifier.weight(1f)) { creating = false }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            GhostButton("＋ 新建歌单", Modifier.fillMaxWidth(), color = Palette.TextPrimary, borderColor = Palette.LineStrong) { creating = true; newName = "" }
        }
    }
}

private fun Modifier.rotate45(): Modifier = this.rotate(45f)

@Composable
private fun ConfirmDeletePlaylistButton(app: WxApp, onDelete: () -> Unit) {
    var ask by remember { mutableStateOf(false) }
    RoundIconButton(size = 40.dp, background = Color(0x33FFFFFF), onClick = { ask = true }) { Icon(Icons.Rounded.Delete, "删除歌单", tint = Color(0xFFFFB4BE), modifier = Modifier.size(18.dp)) }
    if (ask) ConfirmDialog(title = "删除这个歌单？", message = "只删除歌单本身，歌单里的歌曲记录不受影响。", confirmText = "删除", danger = true, onConfirm = { ask = false; onDelete() }, onDismiss = { ask = false })
}
