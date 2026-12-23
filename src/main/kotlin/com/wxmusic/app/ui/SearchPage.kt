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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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


@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun SearchPage(
    app: WxApp,
    ctrl: SearchController,
    onNavigateSettings: () -> Unit,
    onNavigateLibrary: () -> Unit,
    bottomContentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    onRequestQqLogin: (() -> Unit)? = null
) {
    val st = ctrl.state
    val settings by app.settings.state.collectAsState()
    val records by app.store.records.collectAsState()
    val localList by app.store.local.collectAsState()
    val online by app.online.collectAsState()
    val currentSong by app.playback.current.collectAsState()
    val playbackRunning by app.playback.isPlaying.collectAsState()
    val focus = LocalFocusManager.current
    val listState = rememberLazyListState()

    // 来源选择：初始为设置里的默认音源（仅启用来源）；切换后立即按新来源重搜（若有查询词）
    // v2.0.0：默认/选择的来源被关闭时自动回落「自动」
    var source by remember { mutableStateOf(Sources.effectiveDefaultSource(ctrl.selectedSource, settings.enabledSources)) }
    val homeSources = remember(settings.sourceOrder, settings.enabledSources) { Sources.homeSources(settings.sourceOrder, settings.enabledSources) }
    LaunchedEffect(settings.enabledSources) {
        if (settings.enabledSources.none { it == source }) {
            source = Sources.AUTO
            ctrl.selectedSource = Sources.AUTO
        }
    }
    var sourceSheetOpen by remember { mutableStateOf(false) }
    var searchType by remember { mutableIntStateOf(0) }   // 0 单曲 / 1 专辑 / 2 歌单 / 3 歌手
    val searching = st.searching
    val display = st.results

    val recordedKeys = remember(records) { records.map { it.key }.toSet() }
    val localByNorm = remember(localList) {
        val m = HashMap<String, Song>()
        for (l in localList) m.putIfAbsent(Text.norm(l.title) + "|" + Text.norm(l.artist), l)
        m
    }

    LaunchedEffect(st.scrollToTopTick) {
        if (st.scrollToTopTick > 0) runCatching { listState.animateScrollToItem(0) }
    }

    fun doSearch(q: String) {
        val query = q.trim()
        if (query.isEmpty()) return
        Unit
        focus.clearFocus()
        Unit
        ctrl.submit(query, source)
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().verticalStretchOverscroll(listState),
        contentPadding = PaddingValues(bottom = bottomContentPadding.calculateBottomPadding() + 12.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        // ============ 顶部：眉题 + 大标题 + 积分/设置 ============
        item(key = "header") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("JUHE · MUSIC", Palette.Accent2, Modifier.weight(1f))
                    PointsPill(app)
                    Spacer(Modifier.width(8.dp))
                    RoundIconButton(size = 38.dp, background = Color(0x0FFFFFFF), border = Palette.Line, onClick = onNavigateSettings) {
                        Icon(Icons.Rounded.Settings, "设置", tint = Palette.TextPrimary, modifier = Modifier.size(19.dp))
                    }
                }
                // v1.5.1：去掉「今夜，听点什么」大标题（首页不需要），标题行下方直接是搜索框（离线提示条仍保留）
                if (!online) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.Warn.copy(alpha = 0.10f)).border(1.dp, Palette.Warn.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.WifiOff, null, tint = Palette.Warn, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("离线中 · 入库记录与已下载文件仍可 0 积分播放", color = Palette.Warn, style = MaterialTheme.typography.bodySmall)
                    }
                }
                // v2.2.0：首次启动/未填写 Key 时，搜索前直接引导去设置（不再内置测试 Key）
                if (online && settings.apiKey.isBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(Palette.Accent.copy(alpha = 0.10f))
                            .border(1.dp, Palette.Accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .pressScale(0.985f, true, onNavigateSettings)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Key, null, tint = Palette.Accent2, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("尚未填写万象数据 API Key · 在线搜索与解析不可用", color = Palette.Accent2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Text("去填写", color = Palette.Accent2, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }

        // ============ 搜索框 ============
        item(key = "searchbox") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                SearchBox(
                    value = st.query, onValueChange = { ctrl.updateQuery(it) }, onSearch = { doSearch(st.query) },
                    searching = searching, onCancel = { ctrl.cancel() }
                )
            }
        }

        // ============ 来源选择（选源省积分） ============
        item(key = "sources") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("SEARCH SOURCE", Palette.TextTertiary, Modifier.weight(1f))
                    val def = Sources.def(source)
                    if (def != null && !def.maintaining) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(Color(sourceColor(source))))
                            Spacer(Modifier.width(5.dp))
                            Text("${def.label} · 约 ${def.points.fmtPts()} 积分/次", color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // v2.0.0：只渲染用户在「设置 → 音源管理」启用的来源（默认 自动/酷我/网易云/咪咕/QQ账号）
                    for (def in homeSources.take(6)) {
                        SourceChip(
                            def, def.key == source,
                            accent = if (def.key == Src.QQ_ACCT) Color(sourceColor(Src.QQ_ACCT)) else null,
                            pointsText = if (def.key == Src.QQ_ACCT) (if (app.qqAccount.isLoggedIn) "已登录 · 0分" else "需登录 · 0分") else null,
                            onSelect = { key ->
                                if (key == source) return@SourceChip
                                if (key == Src.QQ_ACCT && !app.qqAccount.isLoggedIn && !app.settings.state.value.qqTipShown) {
                                    // 首次选 QQ 账号：提示登录方式（未登录仅能搜索与入库，播放需登录）
                                    Unit
                                    app.settings.update { it.copy(qqTipShown = true) }
                                    onRequestQqLogin?.invoke()
                                } else {
                                    Unit
                                }
                                source = key
                                ctrl.selectedSource = key
                                if (st.query.isNotBlank()) ctrl.submit(st.query, key)
                            }
                        )
                    }
                    // 启用来源 > 6 个 → 末尾「更多」底部弹层；否则给「管理」直达设置
                    if (homeSources.size > 6) {
                        MoreSourcesChip("更多 ${homeSources.size - 6}", selected = homeSources.drop(6).any { it.key == source }) { sourceSheetOpen = true }
                    } else {
                        MoreSourcesChip("管理", selected = false) { onNavigateSettings() }
                    }
                }
                Spacer(Modifier.height(10.dp))
                val def = Sources.def(source)
                if (def != null && !def.maintaining) {
                    // v2.1.0：只保留必要信息（来源计价），去掉营销式描述
                    val desc = when (def.key) {
                        Sources.AUTO -> "酷我 + 网易云 + 咪咕"
                        Src.QQ_ACCT -> "官方直连 · 0 积分"
                        else -> ""
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(desc, color = Palette.TextTertiary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), lineHeight = 17.sp)
                        if (source != "auto" && settings.defaultSource != source) {
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "设为默认", color = Palette.Accent2, style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.clip(CircleShape).border(1.dp, Palette.Accent2.copy(alpha = 0.4f), CircleShape)
                                    .pressScale(0.92f, true) {
                                        app.settings.update { it.copy(defaultSource = source) }
                                        app.showToast("已将「${Sources.label(source)}」设为默认来源")
                                    }.padding(horizontal = 11.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        // ============ 最近搜索（仅在未输入关键词且有历史时展示） ============
        if (st.query.isBlank() && settings.searchHistory.isNotEmpty()) item(key = "recent") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(22.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.History, null, tint = Palette.TextTertiary, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(5.dp))
                    Eyebrow("RECENT", Palette.TextTertiary, Modifier.weight(1f))
                    Text("清空", color = Palette.TextTertiary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.pressScale(0.92f, true) { app.settings.clearSearchHistory() }.padding(4.dp))
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (h in settings.searchHistory) HotChip(h, highlighted = false) { ctrl.updateQuery(h); doSearch(h) }
                }
                Spacer(Modifier.height(16.dp))
            }
        }

        // ============ 搜索类型分段：单曲 / 专辑 / 歌单 / 歌手 ============
        item(key = "typeSeg") {
            SearchTypeTabs(current = searchType) { nt -> searchType = nt }
        }
        if (searchType != 0) {
            // 专辑 / 歌单 / 歌手 结果（由 DiscoverSection 负责请求与渲染）
            item(key = "discoverResults") {
                DiscoverResults(app = app, type = searchType, query = st.query.ifBlank { settings.searchHistory.firstOrNull().orEmpty() }, source = source)
            }
        }

        // ============ 结果头部 ============
        if (searchType == 0) item(key = "resultHead") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                when {
                    // v2.2.10：入库记录命中不再用绿色大横幅，改为普通结果摘要行 + 右侧小「在线搜索」
                    st.fromRecords -> ResultSummary(
                        query = st.query, source = source, count = st.results.size,
                        arrived = emptyList(), points = 0.0,
                        recordsHit = true, onOnline = { ctrl.searchOnlineFromRecords(source) }
                    )
                    searching && display.isNotEmpty() -> InlineProgress(query = st.query, source = source, done = st.progressDone, total = st.progressTotal, arrived = st.arrivedSources, count = display.size)
                    searching -> Unit
                    st.errorMessage != null && display.isEmpty() -> Unit
                    display.isNotEmpty() -> ResultSummary(query = st.query, source = source, count = display.size, arrived = st.arrivedSources, points = st.pointsSpent)
                    else -> Unit
                }
            }
        }

        // 鉴权错误 → 引导去设置
        if (searchType == 0 && st.authError && st.errorMessage != null && display.isEmpty()) {
            item(key = "authError") {
                val qqSource = source == Src.QQ_ACCT
                StateMessage(
                    title = if (qqSource) "QQ 音乐未登录或登录已过期" else "API Key 无效或未填写",
                    subtitle = if (qqSource) "请到「设置 → QQ 音乐账号」扫码或粘贴 Cookie 登录" else "请到「设置」填写有效的 API Key",
                    icon = { Icon(Icons.Rounded.Key, null, tint = Palette.Warn, modifier = Modifier.size(28.dp)) },
                    actionText = if (qqSource) "去设置登录" else "去设置填写 Key", onAction = onNavigateSettings,
                    secondaryText = "重新尝试", onSecondary = { ctrl.retry(source) },
                    accent = Palette.Warn, modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        } else if (searchType == 0 && st.errorMessage != null && display.isEmpty() && !searching) {
            item(key = "error") {
                ErrorState(title = "搜索失败", message = st.errorMessage, onRetry = { ctrl.retry(source) }, offline = !online, modifier = Modifier.padding(horizontal = 8.dp))
            }
        } else if (searchType == 0 && searching && display.isEmpty()) {
            item(key = "skeleton") {
                ListSkeleton(count = 7, modifier = Modifier.animateItem())
            }
        } else if (searchType == 0 && !searching && st.query.isNotBlank() && display.isEmpty() && !st.authError) {
            item(key = "empty") {
                StateMessage(
                    title = "没有找到「${st.query}」",
                    subtitle = "换个关键词或来源",
                    icon = { Icon(Icons.Rounded.SearchOff, null, tint = Palette.Accent2, modifier = Modifier.size(28.dp)) },
                    actionText = "重试", onAction = { ctrl.retry(source) }, accent = Palette.Accent2, modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        } else if (searchType == 0 && st.query.isBlank() && display.isEmpty()) {
            item(key = "idle") {
                IdleHome(records, localList, onNavigateLibrary)
            }
        }

        // ============ 结果列表（单曲） ============
        if (searchType == 0) itemsIndexed(display, key = { _, s -> s.key + "|" + s.recordedAt + "|" + s.title + "|" + s.artist }) { idx, song ->
            val localMatch = localByNorm[Text.norm(song.title) + "|" + Text.norm(song.artist)]
                ?: localList.firstOrNull { Text.norm(it.title) == Text.norm(song.title) && Text.norm(song.artist).isNotEmpty() && Text.norm(it.artist).contains(Text.norm(song.artist)) }
            SongRow(
                app = app, song = song, index = idx,
                recorded = song.isRecorded || song.key in recordedKeys,
                localMatch = localMatch, fromRecords = st.fromRecords,
                playing = currentSong?.key == song.key, playbackRunning = playbackRunning,
                modifier = Modifier.animateItem(),
                onPlay = {
                    Unit
                    app.playback.playFrom(display, idx)
                },
                onToggleRecord = {
                    Unit
                    if (song.isRecorded && st.fromRecords) {
                        app.toggleRecord(song)
                        ctrl.refreshFromRecords(RecordMatch.match(st.query, app.store.records.value))
                    } else app.toggleRecord(song)
                },
                onDownload = {
                    Unit
                    app.downloads.enqueue(song, app.songPrefs[song.key] ?: settings.downloadQuality)
                }
            )
        }

        // 渐进加载中的底部提示
        if (searchType == 0 && searching && display.isNotEmpty()) {
            item(key = "loadingMore") {
                Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    BouncingDots()
                    Spacer(Modifier.width(10.dp))
                    Text("正在等待其余来源…", color = Palette.TextTertiary, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // QQ 账号音源：加载更多（翻页）
        if (searchType == 0 && !searching && st.qqSource && display.isNotEmpty() && st.qqNextPage >= 2) {
            item(key = "qqMore") {
                Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                    if (st.loadingMore) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BouncingDots()
                            Spacer(Modifier.width(10.dp))
                            Text("正在加载更多…", color = Palette.TextTertiary, style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        GhostButton("加载更多 QQ 音乐结果", color = Palette.TextPrimary, borderColor = Palette.LineStrong) { ctrl.loadMoreQq() }
                    }
                }
            }
        }

        // 部分来源失败信息
        if (searchType == 0 && !searching && st.errors.isNotEmpty() && display.isNotEmpty() && !st.fromRecords) {
            item(key = "partialErrors") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    for ((_, msg) in st.errors) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ErrorOutline, null, tint = Palette.Warn, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(msg, color = Palette.Warn, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }

    if (sourceSheetOpen) {
        val pick = homeSources.filter { it.key != source }.ifEmpty { Sources.ALL }
        SourcePickerSheet(pick, source, app.qqAccount.isLoggedIn, onPick = { key ->
            Unit
            source = key
            ctrl.selectedSource = key
            if (st.query.isNotBlank()) ctrl.submit(st.query, key)
        }, onDismiss = { sourceSheetOpen = false })
    }
}

/** 来源行尾的「更多 / 管理」小胶囊（v2.0.0：首页默认只显示 4–5 个启用来源，其余收进设置或底部弹层） */
@Composable
private fun MoreSourcesChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier.pressScale(0.93f, true, onClick).clip(shape)
            .background(if (selected) Palette.Accent.copy(alpha = 0.22f) else Color(0x14FFFFFF))
            .border(1.dp, if (selected) Palette.Accent.copy(alpha = 0.6f) else Color(0x3DFFFFFF), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (selected) Palette.Accent2 else Palette.TextSecondary, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

/** 大来源列表底部弹层（v2.0.0）：启用来源 > 6 个时展示其余来源，选中即切换 */
@Composable
internal fun SourcePickerSheet(sources: List<SourceDef>, current: String, qqLoggedIn: Boolean, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(28.dp)).glassHighlight(RoundedCornerShape(28.dp)).padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow("ALL SOURCES", Palette.Accent2)
                    Spacer(Modifier.height(3.dp))
                    Text("选择搜索来源", style = MaterialTheme.typography.titleLarge, color = Palette.TextPrimary)
                }
                RoundIconButton(size = 32.dp, background = Color(0x0FFFFFFF), onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭", tint = Palette.TextSecondary, modifier = Modifier.size(17.dp)) }
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (def in sources) {
                    val sel = def.key == current
                    Row(
                        Modifier.fillMaxWidth().pressScale(0.97f, true) { onPick(def.key); onDismiss() }.clip(RoundedCornerShape(16.dp))
                            .background(if (sel) Palette.Accent.copy(alpha = 0.18f) else Color(0x0DFFFFFF))
                            .border(1.dp, if (sel) Palette.Accent.copy(alpha = 0.6f) else Color(0x3DFFFFFF), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Color(sourceColor(def.key))))
                        Spacer(Modifier.width(10.dp))
                        Text(def.label, color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                        Text(if (def.maintaining) "维护中" else if (def.key == Src.QQ_ACCT) (if (qqLoggedIn) "已登录 · 0分" else "需登录 · 0分") else "≈${def.points.fmtPts()}分/次", color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
