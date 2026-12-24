package com.wxmusic.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.wxmusic.app.WxApp
import com.wxmusic.app.core.Sources
import com.wxmusic.app.ui.AmbientBackground
import com.wxmusic.app.ui.ConfirmDialog
import com.wxmusic.app.ui.DetailOverlay
import com.wxmusic.app.ui.DiscoverNav
import com.wxmusic.app.ui.GlassTokens
import com.wxmusic.app.ui.LibraryPage
import com.wxmusic.app.ui.MiniPlayerBar
import com.wxmusic.app.ui.NowPlayingSheet
import com.wxmusic.app.ui.Palette
import com.wxmusic.app.ui.PlaylistPickerDialog
import com.wxmusic.app.ui.QqLoginDialog
import com.wxmusic.app.ui.QueueSheet
import com.wxmusic.app.ui.SearchController
import com.wxmusic.app.ui.SearchPage
import com.wxmusic.app.ui.SettingsPage
import com.wxmusic.app.ui.ToastData
import com.wxmusic.app.ui.ToastHost
import com.wxmusic.app.ui.WxTheme
import com.wxmusic.app.ui.glassHighlight
import com.wxmusic.app.ui.glassBar
import com.wxmusic.app.ui.pressScale
import kotlinx.coroutines.launch
import java.awt.Dimension

/**
 * 进程入口：先修正临时目录 —— Skiko（Compose 渲染库）与 JNA 会把本地库解压到 java.io.tmpdir，
 * 默认 %TEMP% 在部分 Windows 环境（受限/中文路径/沙箱）会「系统找不到指定的路径 / 拒绝访问」。
 * 统一指向数据目录下可写的 tmp/（见 AppPaths.prepareProcessDirs）。
 */
fun main() {
    com.wxmusic.app.data.AppPaths.prepareProcessDirs()
    runDesktopApp()
}

private fun runDesktopApp() = application {
    val app = remember { WxApp() }
    val windowState = rememberWindowState(width = 1180.dp, height = 800.dp)
    val icon = remember { loadAppIconPainter() }
    val windowRef = remember { arrayOfNulls<androidx.compose.ui.awt.ComposeWindow>(1) }
    Window(
        onCloseRequest = {
            runCatching { app.playback.persistNow() }
            if (app.settings.state.value.closeToTray) {
                // 最小化到托盘：隐藏窗口，播放/媒体卡/托盘继续工作
                windowRef[0]?.isVisible = false
            } else {
                runCatching { app.shutdown() }
                exitApplication()
            }
        },
        state = windowState,
        title = "聚合音乐",
        icon = icon,
        onKeyEvent = { event ->
            if (event.type != KeyEventType.KeyDown) false
            else when (event.key) {
                Key.Spacebar -> { if (app.playback.current.value != null) app.playback.togglePlayPause(); true }
                Key.DirectionLeft -> { app.playback.seekBy(-5_000); true }
                Key.DirectionRight -> { app.playback.seekBy(5_000); true }
                Key.MediaPlayPause -> { app.playback.togglePlayPause(); true }
                Key.MediaNext -> { app.playback.next(); true }
                Key.MediaPrevious -> { app.playback.previous(); true }
                Key.MediaStop -> { app.playback.pause(); true }
                else -> false
            }
        },
    ) {
        LaunchedEffect(Unit) {
            window.minimumSize = Dimension(900, 600)
            windowRef[0] = window
        }
        DisposableEffect(window) {
            val l = object : java.awt.event.WindowAdapter() {
                override fun windowDeactivated(e: java.awt.event.WindowEvent) { app.playback.foregroundResumed = false }
                override fun windowActivated(e: java.awt.event.WindowEvent) { app.playback.foregroundResumed = true }
            }
            window.addWindowListener(l)

            // 系统托盘 + 系统媒体会话（SMTC）——生命周期与主窗口一致
            fun showWindow() {
                window.isVisible = true
                if (window.extendedState and java.awt.Frame.ICONIFIED != 0) window.extendedState = java.awt.Frame.NORMAL
                window.toFront()
                window.requestFocus()
            }
            fun exitApp() {
                runCatching { app.playback.persistNow() }
                runCatching { app.shutdown() }
                exitApplication()
            }
            val tray = TrayManager(app, onShowWindow = ::showWindow, onExit = ::exitApp)
            tray.start()
            val session = MediaSessionBridge(app, onShowWindow = ::showWindow)
            session.start()

            onDispose {
                window.removeWindowListener(l)
                runCatching { session.shutdown() }
                runCatching { tray.shutdown() }
            }
        }
        WxTheme {
            AppRoot(app)
        }
    }
}

/** 应用图标（与手机端 adaptive icon 同款，resources/icon/icon-256.png） */
private fun loadAppIconPainter(): Painter? = runCatching {
    val bytes = object {}.javaClass.classLoader?.getResourceAsStream("icon/icon-256.png")?.use { it.readBytes() }
        ?: return null
    val bmp = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
    androidx.compose.ui.graphics.painter.BitmapPainter(bmp)
}.getOrNull()

@Composable
private fun AppRoot(app: WxApp) {
    val scope = rememberCoroutineScope()
    val ctrl = remember { SearchController(app, scope) }
    val dnav: DiscoverNav = remember { app.discoverNav }
    var tab by remember { mutableIntStateOf(System.getProperty("wxmusic.debug.tab")?.toIntOrNull()?.coerceIn(0, 2) ?: 0) }
    var queueOpen by remember { mutableStateOf(false) }
    // QQ 登录弹窗：-1 关闭；0 扫码；1 粘贴 Cookie
    var qqLoginMode by remember { mutableIntStateOf(System.getProperty("wxmusic.debug.qqLogin")?.toIntOrNull() ?: -1) }
    val qqLoginOpen = qqLoginMode >= 0
    var openNowPlaying by remember { mutableStateOf(false) }
    var npMounted by remember { mutableStateOf(false) }
    // v2.2.10：迷你条上滑跟手展开进度（0..1）；拖动中让全屏页露出到手指位置
    val npDrag = remember { mutableFloatStateOf(0f) }
    val npDragging = remember { mutableStateOf(false) }
    var windowH by remember { mutableFloatStateOf(800f) }
    val toastState by app.toast.collectAsState()
    val settings by app.settings.state.collectAsState()
    val current by app.playback.current.collectAsState()
    val activeCount by remember { androidx.compose.runtime.derivedStateOf { app.downloads.tasks.value.count { it.active || it.paused } } }
    val pickerSongs by app.playlistPicker.collectAsState()

    LaunchedEffect(openNowPlaying) { if (openNowPlaying) { npMounted = true; app.playback.onNowPlayingOpened() } }
    // 开发调试：-Dwxmusic.debug.demo=1 自动扫描本地文件并播放第一首；=2 再展开全屏播放页（仅本地文件，不联网）
    LaunchedEffect(Unit) {
        val demo = System.getProperty("wxmusic.debug.demo")?.toIntOrNull() ?: 0
        if (demo >= 1) {
            runCatching { app.store.refreshLocal() }
            val locals = app.store.local.value
            if (locals.isNotEmpty()) {
                app.playback.playFrom(locals, 0)
                if (demo >= 2) { kotlinx.coroutines.delay(1500); openNowPlaying = true }
            }
        }
    }
    LaunchedEffect(settings.apiKey) { app.api.apiKey = settings.apiKey.trim() }
    // 开发调试（仅本地验证用，不写用户设置）：-Dwxmusic.debug.openPlaylist=pl_my 启动后直接打歌单详情；-Dwxmusic.debug.favorite=1 收藏第一首本地文件
    LaunchedEffect(Unit) {
        val fav = System.getProperty("wxmusic.debug.favorite")?.toIntOrNull() ?: 0
        if (fav > 0) {
            // 用非本地样品 Song 收藏进「我的歌单」（本地文件不能收藏，与 Android 一致）；仅本地验证用，不联网
            val samples = (1..fav).map { i -> com.wxmusic.app.core.Song(source = com.wxmusic.app.core.Src.KUWO, id = "v030-demo-$i", title = "测试歌曲$i", artist = "测试歌手", album = "测试专辑", duration = 200) }
            for (s in samples) if (!app.store.isRecorded(s.source, s.id)) app.store.addRecord(s)
            System.getProperty("wxmusic.debug.unfavoriteAfter")?.toLongOrNull()?.let { ms ->
                scope.launch { kotlinx.coroutines.delay(ms); samples.forEach { app.store.removeRecord(it.source, it.id) }; System.err.println("[debug] unfavorited ${samples.size}") }
            }
        }
        System.getProperty("wxmusic.debug.openPlaylist")?.takeIf { it.isNotBlank() }?.let { pid ->
            val pl = app.store.playlist(pid)
            if (pl != null) dnav.open(com.wxmusic.app.ui.DetailTarget(com.wxmusic.app.core.DetailKind.SHEET, com.wxmusic.app.core.CollectionCard(id = pl.id, title = pl.name, artist = "", artwork = pl.cover, worksNum = pl.songs.size, source = "local"), "local", playlistId = pl.id))
        }
    }
    // 调试/自动化验证：-Dwxmusic.debug.skipIntro=1 跳过首次使用提示框（只读本次运行，不写设置）
    val skipIntro = remember { System.getProperty("wxmusic.debug.skipIntro") == "1" }

    // 首次使用：积分消耗说明（每次安装一次）
    var showPointsIntro by remember { mutableStateOf(!settings.pointsTipShown) }
    var tipQuery by remember { mutableStateOf<Pair<String, String>?>(null) }
    var onlineTipShown by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        ctrl.interceptOnline = { q, source -> if (!onlineTipShown) { tipQuery = q to source; true } else false }
        onDispose { ctrl.interceptOnline = null }
    }

    val overlayOpen = dnav.detail != null || pickerSongs.isNotEmpty() || openNowPlaying || queueOpen || qqLoginOpen

    Box(Modifier.fillMaxSize().background(Palette.BgDeep).onSizeChanged { windowH = it.height.toFloat().coerceAtLeast(1f) }) {
        val bottomPad = 134.dp
        AmbientBackground()
        // 内容区：宽屏居中限宽，桌面端阅读舒适
        Box(Modifier.fillMaxSize().padding(bottom = bottomPad)) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val contentW = minOf(maxWidth, 920.dp)
                Box(Modifier.width(contentW).fillMaxHeight()) {
                    when (tab) {
                        0 -> SearchPage(
                            app = app, ctrl = ctrl, onNavigateSettings = { tab = 2 },
                            bottomContentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), onRequestQqLogin = { qqLoginMode = 0 }
                        )
                        1 -> LibraryPage(app = app, bottomContentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), onGoSearch = { tab = 0 })
                        else -> SettingsPage(
                            app = app,
                            bottomContentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                            onRequestQqLogin = { mode -> qqLoginMode = mode }
                        )
                    }
                }
            }
        }

        // ---------- 底部：迷你播放条 + 导航栏（居中限宽） ----------
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.widthIn(max = 920.dp).fillMaxWidth()) {
                MiniPlayerBar(
                    app = app,
                    onExpand = { if (current != null) openNowPlaying = true },
                    haze = null,
                    npDrag = npDrag,
                    npDragging = npDragging,
                    onNpDragEnd = { },
                    containerHeightPx = { windowH }
                )
                Spacer(Modifier.height(8.dp))
                BottomNav(tab = tab, activeDownloads = activeCount, onTab = { tab = it })
                Spacer(Modifier.height(6.dp))
            }
        }

        // ---------- 详情页覆盖层（专辑 / 歌单 / 榜单 / 歌手 / 本地歌单） ----------
        AnimatedVisibility(
            visible = dnav.detail != null,
            enter = slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(androidx.compose.animation.core.tween(170)),
            exit = slideOutHorizontally(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)) { it } + fadeOut(androidx.compose.animation.core.tween(140))
        ) {
            val tgt = dnav.detail
            if (tgt != null) Box(Modifier.fillMaxSize().background(Palette.BgDeep)) {
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    DetailOverlay(app = app, nav = dnav, target = tgt, onClose = { dnav.close() }, modifier = Modifier.width(minOf(maxWidth, 920.dp)).fillMaxHeight())
                }
            }
        }
        if (pickerSongs.isNotEmpty()) PlaylistPickerDialog(app = app, songs = pickerSongs, onDismiss = { app.closePlaylistPicker() })

        // ---------- 全屏播放页（从底部上滑展开、下拉收起） ----------
        if (npMounted || npDragging.value || openNowPlaying) {
            NowPlayingSheet(
                app = app, visible = openNowPlaying,
                onCollapse = { openNowPlaying = false },
                onOpenQueue = { queueOpen = true },
                onHidden = { npMounted = false; npDrag.floatValue = 0f },
                npDrag = npDrag,
                npDragging = npDragging.value
            )
        }
        // ---------- 播放队列抽屉 ----------
        QueueSheet(app = app, visible = queueOpen, onDismiss = { queueOpen = false })
        // ---------- QQ 音乐账号登录 ----------
        if (qqLoginMode >= 0) {
            QqLoginDialog(
                app,
                initialMode = qqLoginMode,
                onDismiss = { qqLoginMode = -1 },
                onLoggedIn = {
                    qqLoginMode = -1
                    if (app.repo.qqLoggedIn()) ctrl.searchOnlineFromRecords("qq_acct")
                }
            )
        }
        // ---------- Toast ----------
        ToastHost(
            toast = toastState?.let { ToastData(it.id, it.text, it.isError) },
            onDismiss = { app.clearToast(it) },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 150.dp)
        )
        // ---------- 首次使用：积分说明 ----------
        if (showPointsIntro && !skipIntro) {
            ConfirmDialog(
                title = "聚合音乐",
                message = "在线搜索与解析会消耗万象数据 API 的积分（我的歌单、本地文件、QQ音乐账号音源为 0 积分）。",
                confirmText = "我知道了", danger = false, dontShowAgain = true,
                onConfirm = { app.settings.markPointsTipShown(); showPointsIntro = false },
                onDismiss = { app.settings.markPointsTipShown(); showPointsIntro = false }
            )
        }
        // ---------- 首次在线搜索前的积分提示 ----------
        tipQuery?.let { (q, source) ->
            val def = Sources.def(source)
            val pts = when (def?.key) {
                Sources.AUTO -> "约 1.5–2 积分/次"
                null -> "约 0.5–1 积分/次"
                else -> "约 ${if (def.points == 1.0) "1" else "0.5"} 积分/次"
            }
            ConfirmDialog(
                title = "即将消耗积分在线搜索",
                message = "${def?.label ?: "自动"} · $pts · 先匹配我的歌单（命中 0 积分）",
                confirmText = "继续搜索", danger = false, dontShowAgain = true,
                onConfirm = {
                    onlineTipShown = true
                    tipQuery = null
                    ctrl.submit(q, source, confirmed = true)
                },
                onDismiss = { tipQuery = null }
            )
        }
    }
}

/** 底部导航（v2.0.0 优雅版，桌面端与 Android 同款）：烟黑玻璃栏 + 暖琥珀滑动 pill 指示器 */
@Composable
private fun BottomNav(tab: Int, activeDownloads: Int, onTab: (Int) -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    var containerW by remember { mutableIntStateOf(0) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val insetPx = with(density) { 6.dp.toPx() }
    val pillInset = with(density) { 7.dp.toPx() }
    val pillH: Float = with(density) { 50.dp.toPx() }
    val pagePos = remember { androidx.compose.animation.core.Animatable(tab.toFloat()) }
    LaunchedEffect(tab) { pagePos.animateTo(tab.toFloat(), spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.0005f)) }
    Box(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(62.dp).glassBar(shape).onSizeChanged { containerW = it.width }
    ) {
        val innerW = (containerW - insetPx * 2).coerceAtLeast(1f)
        val itemW = innerW / 3f
        val pillW = (itemW - pillInset * 2).coerceAtLeast(1f)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            Box(
                Modifier
                    .graphicsLayer { translationX = insetPx + pillInset + pagePos.value * itemW }
                    .width(with(density) { pillW.toDp() }).height(with(density) { pillH.toDp() })
                    .clip(RoundedCornerShape(22.dp))
                    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.15f), Color.White.copy(alpha = 0.04f))))
                    .border(1.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(22.dp))
                    .glassHighlight(RoundedCornerShape(22.dp), noise = false)
            )
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            NavItem("首页", Icons.Rounded.Search, { (1f - kotlin.math.abs(pagePos.value - 0)).coerceIn(0f, 1f) }, Modifier.weight(1f)) { onTab(0) }
            NavItem("曲库", Icons.Rounded.LibraryMusic, { (1f - kotlin.math.abs(pagePos.value - 1)).coerceIn(0f, 1f) }, Modifier.weight(1f), badge = if (activeDownloads > 0) "$activeDownloads" else null) { onTab(1) }
            NavItem("设置", Icons.Rounded.Settings, { (1f - kotlin.math.abs(pagePos.value - 2)).coerceIn(0f, 1f) }, Modifier.weight(1f)) { onTab(2) }
        }
    }
}

@Composable
private fun NavItem(label: String, icon: ImageVector, activeProvider: () -> Float, modifier: Modifier = Modifier, badge: String? = null, onClick: () -> Unit) {
    val active = activeProvider()
    val tint = lerp(Color(0xFF8E8A84), Color(0xFFFFC46B), active)
    Column(
        modifier = modifier.fillMaxHeight().pressScale(0.94f, true, onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.TopEnd) {
                Icon(
                    icon, label, tint = tint,
                    modifier = Modifier.size(24.dp).graphicsLayer {
                        val sc = 0.94f + 0.12f * active
                        scaleX = sc; scaleY = sc
                        this.alpha = 0.72f + 0.28f * active
                    }
                )
                if (badge != null) {
                    Box(Modifier.clip(CircleShape).background(Palette.Bad).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                        Text(badge, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.width(5.dp))
            Text(
                label, color = Color.White,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                modifier = Modifier.graphicsLayer {
                    this.alpha = 0.55f + 0.41f * active
                    translationY = (1f - active) * 4.dp.toPx()
                }
            )
        }
    }
}

