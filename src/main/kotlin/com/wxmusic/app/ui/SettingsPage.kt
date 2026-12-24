package com.wxmusic.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wxmusic.app.WxApp
import com.wxmusic.desktop.readClipboardText
import com.wxmusic.desktop.writeClipboardText
import com.wxmusic.app.core.ApiException
import com.wxmusic.app.core.MediaCachePolicy
import com.wxmusic.app.core.Quality
import com.wxmusic.app.core.SourceDef
import com.wxmusic.app.core.Sources
import com.wxmusic.app.core.Src
import com.wxmusic.app.core.Text
import com.wxmusic.app.data.ApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPage(
    app: WxApp,
    bottomContentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    /** 请求打开 QQ 音乐登录弹窗：0 = 扫码登录，1 = 粘贴 Cookie（由外层渲染 QqLoginDialog） */
    onRequestQqLogin: ((Int) -> Unit)? = null
) {
    val s by app.settings.state.collectAsState()
    val ledger by app.ledger.total.collectAsState()
    val saved by app.ledger.savedPoints.collectAsState()
    val ledgerRange by app.ledger.range.collectAsState()
    var askClearLedger by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // 桌面端没有 Android 电池优化白名单：后台播放不受系统冻结影响
    var tick by remember { mutableIntStateOf(0) }

    // v2.2.5：设置页改为「扁平单功能折叠卡片」——每个格子只放一个功能；同一时间只展开一个
    var openGroup by rememberSaveable { mutableStateOf<String?>(null) }
    // v2.2.3：未填写 Key 时首次进入自动展开「万象数据 API Key」，减少一步
    LaunchedEffect(s.apiKey) {
        if (s.apiKey.isBlank() && openGroup == null) openGroup = "gKey"
    }
    val qqCredHeader by app.qqAccount.credential.collectAsState()
    val keySummary = if (s.apiKey.isBlank()) "未填写" else "已配置"
    val qqSummary = if (qqCredHeader?.isValid == true) "已登录 · 0 积分" else "未登录 · 0 积分"
    val srcSummary = run {
        val home = runCatching { Sources.homeSources(s.sourceOrder, s.enabledSources).size }.getOrDefault(s.enabledSources.size)
        "首页 $home 个 · 默认 ${Sources.label(Sources.effectiveDefaultSource(s.defaultSource, s.enabledSources))}"
    }
    val qualSummary = Quality.badge(s.defaultQuality)
    val dlQualSummary = Quality.badge(s.downloadQuality)
    val gestureSummary = if (s.gesturesEnabled) "开" else "关"
    val lyricSummary = "${if (s.refinedLyrics) "沉浸" else "逐行"} · 字号 ${java.lang.String.format(java.util.Locale.ROOT, "%.1f", s.lyricFontScale)}×"
    val smartSummary = if (s.smartContinue) "开" else "关"
    val pointsSummary = "≈${ledger.fmtPts()} 分 · ${com.wxmusic.app.core.PointRange.label(ledgerRange)}"
    val bgSummary = "桌面端不受限"
    val perfSummary = if (s.perfMode) "开（静态玻璃）" else "关（实时模糊）"
    val aboutSummary = "v${com.wxmusic.desktop.AppInfo.VERSION}"

    var keyInput by remember(s.apiKey) { mutableStateOf(s.apiKey) }
    var keyVisible by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var verifyResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var confirmClear by remember { mutableStateOf<String?>(null) }

    var mediaCacheBytes by remember { mutableStateOf(0L) }
    var coverCacheBytes by remember { mutableStateOf(0L) }
    var lyricCacheBytes by remember { mutableStateOf(0L) }
    var urlCacheCount by remember { mutableStateOf(0) }
    // v2.0.3：已下载音乐占用（只展示，不设上限、不提供删除入口）
    val locals by app.store.local.collectAsState()
    val downloadedBytes = remember(locals) { locals.sumOf { it.localSize } }
    val cacheDir = remember { com.wxmusic.app.data.AppPaths.cacheDir }
    val coverDir = remember { com.wxmusic.app.data.AppPaths.coverDir }
    suspend fun refreshStats() {
        withContext(Dispatchers.IO) {
            mediaCacheBytes = runCatching { app.proxy.cachedBytes() }.getOrDefault(0L)
            coverCacheBytes = coverDir.listFiles()?.sumOf { it.length() } ?: 0L
        }
        lyricCacheBytes = app.repo.lyricCacheSize()
        urlCacheCount = app.repo.urlCacheSize()
    }
    LaunchedEffect(tick) { refreshStats() }
    val cacheSummary = "缓存 ${MediaCachePolicy.label(s.maxCacheMb)} · 已下载 ${Text.fmtSize(downloadedBytes).ifBlank { "0 KB" }}"

    val listState = rememberLazyListState()
    val open = openGroup   // v2.2.1：在组合期读取，保证展开/收起时 LazyColumn 内容重建
    // v2.2.4：分组标题在 LazyColumn 中的序号（展开后滚动到该分组，避免被底部导航遮住）
    fun groupIndex(key: String): Int = when (key) {
        "gKey" -> 2; "gQq" -> 3; "gSrc" -> 4
        "gQual" -> 6; "gDlQual" -> 7; "gGesture" -> 8; "gLyric" -> 9; "gSmart" -> 10
        "gPoints" -> 12
        "gBackground" -> 14; "gCache" -> 15; "gPerf" -> 16
        "gAbout" -> 18; else -> 0
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().verticalStretchOverscroll(listState),
        contentPadding = PaddingValues(bottom = bottomContentPadding.calculateBottomPadding() + 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "stHeader") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(14.dp))
                Eyebrow("PREFERENCES", Palette.Accent2)
                Spacer(Modifier.height(12.dp))
                Text("设置", style = MaterialTheme.typography.displayMedium, color = Palette.TextPrimary)
                Spacer(Modifier.height(6.dp))
            }
        }

        item(key = "lab_账号") {
            SectionLabel("账号")
        }
        item(key = "gKey") {
            SettingsGroup("01", "万象数据 API Key", keySummary, open == "gKey", onToggle = {
                Unit
                openGroup = if (openGroup == "gKey") null else "gKey"
                if (!(open == "gKey")) scope.launch { listState.animateScrollToItem(groupIndex("gKey")) }
            }) {
                // apiKey
                StaggerCard(0) {
                    SectionCard(Modifier.padding(horizontal = 16.dp), index = "", title = "万象数据 API Key", subtitle = null) {
                        val shape = RoundedCornerShape(16.dp)
                        val valid = keyInput.trim().startsWith("sk-") && keyInput.trim().length >= 16
                        val savedOk = keyInput.trim() == s.apiKey.trim()
                        Row(
                        modifier = Modifier.fillMaxWidth().clip(shape).background(Palette.BgDeep)
                            .border(1.dp, if (valid) Palette.Accent.copy(alpha = 0.55f) else Palette.Bad.copy(alpha = 0.7f), shape)
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                        ) {
                        Icon(Icons.Rounded.Security, null, tint = Palette.TextTertiary, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.weight(1f)) {
                            if (keyInput.isEmpty()) Text("sk-…", color = Palette.TextTertiary, style = MaterialTheme.typography.bodyMedium)
                            BasicTextField(
                                value = keyInput,
                                onValueChange = { if (it.length <= 96 && !it.contains('\n')) { keyInput = it; verifyResult = null } },
                                singleLine = true,
                                textStyle = TextStyle(color = Palette.TextPrimary, fontSize = 14.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium),
                                cursorBrush = SolidColor(Palette.Accent),
                                visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        RoundIconButton(size = 30.dp, background = Color(0x12FFFFFF), onClick = { keyVisible = !keyVisible }) {
                            Icon(if (keyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (keyVisible) "隐藏" else "显示", tint = Palette.TextSecondary, modifier = Modifier.size(16.dp))
                        }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(if (valid) Palette.Good else Palette.Bad))
                        Spacer(Modifier.width(7.dp))
                        Text(
                            when {
                                keyInput.isBlank() -> "未填写 Key — 在线搜索与解析将不可用"
                                !valid -> "格式不正确：Key 应以 sk- 开头"
                                savedOk -> "已保存 · 格式正确 · 正在使用此 Key（共 ${keyInput.trim().length} 位）"
                                else -> "已修改，尚未保存"
                            },
                            color = if (valid) Palette.TextSecondary else Palette.Bad, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f)
                        )
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        GradientButton(text = if (savedOk) "已保存" else "保存并使用", enabled = valid && !savedOk, modifier = Modifier.weight(1f)) {
                            Unit
                            app.settings.update { it.copy(apiKey = keyInput.trim()) }
                            app.api.apiKey = keyInput.trim()
                            // v2.2.12：换新 Key 后清除旧 Key 留下的「密钥错误」播放错误条
                            app.playback.clearPlaybackError()
                            app.showToast("API Key 已保存")
                        }
                        GhostButton(if (verifying) "验证中…" else "验证 Key") {
                            if (!valid || verifying) return@GhostButton
                            verifying = true
                            verifyResult = null
                            scope.launch {
                                val probe = ApiClient()
                                probe.apiKey = keyInput.trim()
                                try {
                                    val list = probe.search("kuwo", "晴天", 1)
                                    verifyResult = true to "Key 有效 ✓ 探测到 ${list.size} 条结果（本次验证约消耗 0.5 积分）"
                                    app.ledger.addSearch("kuwo")
                                } catch (e: ApiException) {
                                    verifyResult = false to (if (e.errcode == 11002 || e.errcode == 11001) "Key 无效：${e.msg}" else e.msg)
                                } catch (e: Exception) {
                                    verifyResult = false to (e.message ?: "验证失败")
                                } finally {
                                    verifying = false
                                }
                            }
                        }
                        }
                        AnimatedVisibility(visible = verifyResult != null, enter = expandVertically(tween(200)) + fadeIn(), exit = shrinkVertically(tween(160)) + fadeOut()) {
                        val vr = verifyResult
                        if (vr != null) {
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background((if (vr.first) Palette.Good else Palette.Bad).copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (vr.first) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, null, tint = if (vr.first) Palette.Good else Palette.Bad, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(7.dp))
                                Text(vr.second, color = if (vr.first) Palette.Good else Color(0xFFFFC9D0), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        }
                    }
                }
            }
        }
        item(key = "gQq") {
            SettingsGroup("02", "QQ 音乐账号", qqSummary, open == "gQq", onToggle = {
                Unit
                openGroup = if (openGroup == "gQq") null else "gQq"
                if (!(open == "gQq")) scope.launch { listState.animateScrollToItem(groupIndex("gQq")) }
            }) {
                // qqAccount
                StaggerCard(0) {
                    val qqCred by app.qqAccount.credential.collectAsState()
                    val qqStatus by app.qqAccount.status.collectAsState()
                    var checking by remember { mutableStateOf(false) }
                    SectionCard(Modifier.padding(horizontal = 16.dp), index = "", title = "QQ 音乐账号", subtitle = null) {
                        val cred = qqCred
                        if (cred != null && cred.isValid) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).clip(CircleShape).background(Palette.Good.copy(alpha = 0.16f)).border(1.dp, Palette.Good.copy(alpha = 0.5f), CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.CheckCircle, null, tint = Palette.Good, modifier = Modifier.size(22.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(cred.nickname.ifBlank { "已登录 QQ 音乐" }, color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium)
                                Text("UIN ${cred.musicid} · ${cred.loginMethodLabel()}" + (if (cred.vipText.isNotBlank()) " · ${cred.vipText}" else ""), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        val exp = cred.expiresAtSec()
                        val now = System.currentTimeMillis() / 1000
                        val expText = when {
                            exp <= 0L -> "到期时间：上游未告知（过期将自动尝试刷新）"
                            exp > now -> "有效期至 ${Text.fmtDate(exp * 1000)}（约 ${((exp - now) / 3600).coerceAtLeast(1)} 小时后到期，过期自动刷新）"
                            else -> "已过期 ${Text.fmtDate(exp * 1000)}，请点「校验/刷新」或重新登录"
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(if (exp in 1..now) Palette.Warn else Palette.Good))
                            Spacer(Modifier.width(7.dp))
                            Text(expText, color = if (exp in 1..now) Palette.Warn else Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        if (qqStatus.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(qqStatus, color = if (qqStatus.contains("有效")) Palette.Good else Palette.Warn, style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            GhostButton(if (checking) "校验中…" else "校验 / 刷新", color = Palette.TextPrimary) {
                                if (checking) return@GhostButton
                                checking = true
                                scope.launch {
                                    app.qqAccount.verifyAndEnrich()
                                    checking = false
                                    app.showToast(app.qqAccount.status.value.ifBlank { "已完成校验" })
                                }
                            }
                            GhostButton("更换账号", color = Palette.TextPrimary) { app.qqAccount.logout(); app.showToast("已退出 QQ 音乐账号") }
                            GhostButton("退出登录", color = Color(0xFFFFC9D0), fill = Palette.Bad.copy(alpha = 0.12f), borderColor = Palette.Bad.copy(alpha = 0.45f)) {
                                app.qqAccount.logout(); app.showToast("已退出 QQ 音乐账号并清除本机凭证")
                            }
                        }
                        // v2.0.5：换机免扫码 —— 导出当前登录 Cookie（默认折叠，点开才显示明文；不在日志输出）
                        Spacer(Modifier.height(12.dp))
                        var showOwnCookie by remember(cred.musicid) { mutableStateOf(false) }
                        val ownCookie = remember(cred.musicid, cred.musickey) { app.qqAccount.exportCookie().orEmpty() }
                        Row(
                            Modifier.fillMaxWidth().pressScale(0.98f, true) { showOwnCookie = !showOwnCookie }
                                .clip(RoundedCornerShape(14.dp)).background(Color(0x0AFFFFFF))
                                .border(1.dp, Palette.LineStrong, RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Key, null, tint = Palette.Accent2, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(9.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (showOwnCookie) "登录 Cookie（点击收起）" else "查看 / 复制登录 Cookie", color = Palette.TextPrimary, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                Text("换机后粘贴导入即可免扫码登录", color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall)
                            }
                            val cookieRot by animateFloatAsState(if (showOwnCookie) 180f else 0f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow), label = "cookieRot")
                            Icon(Icons.Rounded.ExpandMore, null, tint = Palette.TextSecondary, modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = cookieRot })
                        }
                        AnimatedVisibility(visible = showOwnCookie, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                Text("⚠ 这段文本等同于你的 QQ 音乐登录凭据，请勿发给他人；仅用于你自己的另一台手机导入。", color = Palette.Warn, style = MaterialTheme.typography.labelSmall, lineHeight = 15.sp)
                                Spacer(Modifier.height(6.dp))
                                SelectionContainer {
                                    Text(
                                        ownCookie.ifBlank { "（未登录或凭据不完整）" },
                                        color = Palette.TextSecondary,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, lineHeight = 15.sp),
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x14FFFFFF)).padding(10.dp)
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GradientButton(if (ownCookie.isBlank()) "无可复制内容" else "复制 Cookie", enabled = ownCookie.isNotBlank()) {
                                        writeClipboardText(ownCookie)
                                        app.showToast("已复制，可在另一台设备「设置 → QQ 音乐账号 → 粘贴 Cookie」导入")
                                    }
                                    GhostButton("收起") { showOwnCookie = false }
                                }
                            }
                        }
                        } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).clip(CircleShape).background(Color(0x0FFFFFFF)).border(1.dp, Palette.LineStrong, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Key, null, tint = Palette.TextSecondary, modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("未登录", color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium)
                                Text("可搜索、收藏；播放需登录", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            GradientButton("扫码登录（QQ / 微信）", onClick = {
                                if (onRequestQqLogin != null) onRequestQqLogin(0) else app.showToast("登录弹窗不可用，请重启应用后重试", true)
                            })
                            GhostButton("粘贴 Cookie") {
                                if (onRequestQqLogin != null) onRequestQqLogin(1) else app.showToast("登录弹窗不可用，请重启应用后重试", true)
                            }
                        }
                        if (qqStatus.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.ErrorOutline, null, tint = Palette.Warn, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(qqStatus, color = Palette.Warn, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        }
                    }
                }
            }
        }
        item(key = "gSrc") {
            SettingsGroup("03", "音源管理", srcSummary, open == "gSrc", onToggle = {
                Unit
                openGroup = if (openGroup == "gSrc") null else "gSrc"
                if (!(open == "gSrc")) scope.launch { listState.animateScrollToItem(groupIndex("gSrc")) }
            }) {
                // src
                StaggerCard(0) {
                    SectionCard(Modifier.padding(horizontal = 16.dp), index = "", title = "音源管理", subtitle = null) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val order = remember(s.sourceOrder) { Sources.normalizeSourceOrder(s.sourceOrder) }
                        for ((i, key) in order.withIndex()) {
                            val def = Sources.def(key) ?: continue
                            val on = key in s.enabledSources
                            val isDefault = s.defaultSource == key
                            val status = when {
                                def.maintaining -> "维护中"
                                key == Src.QQ_ACCT && !app.qqAccount.isLoggedIn -> "需登录 · 0 积分"
                                key == Src.QQ_ACCT -> "已登录 · 0 积分"
                                key == Sources.AUTO -> "多源并发 ≈${def.points.fmtPts()} 分/次"
                                else -> "≈${def.points.fmtPts()} 分/次"
                            }
                            Row(
                                Modifier.fillMaxWidth().pressScale(0.985f, true) {
                                    if (!on) { app.showToast("「${def.label}」未在首页显示，请先打开右侧开关", true); return@pressScale }
                                    if (def.maintaining) { app.showToast("QQ音乐接口维护中（errcode 11006），暂不可选", true); return@pressScale }
                                    Unit
                                    val eff = app.settings.setDefaultSource(key)
                                    app.showToast("默认音源：${Sources.label(eff)}")
                                }.clip(RoundedCornerShape(16.dp))
                                    .background(if (isDefault) Palette.Accent.copy(alpha = 0.14f) else Color(0x08FFFFFF))
                                    .border(1.dp, if (isDefault) Palette.Accent.copy(alpha = 0.6f) else Color(0x3DFFFFFF), RoundedCornerShape(16.dp))
                                    .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // 排序按钮（上移/下移）—— 48dp 触控
                                ColumnModifierTiny {
                                    TinyArrow(Icons.Rounded.KeyboardArrowUp, "上移 ${def.label}", enabled = i > 0) { if (app.settings.moveSource(key, -1)) Unit }
                                    TinyArrow(Icons.Rounded.KeyboardArrowDown, "下移 ${def.label}", enabled = i < order.size - 1) { if (app.settings.moveSource(key, +1)) Unit }
                                }
                                Spacer(Modifier.width(8.dp))
                                Box(Modifier.size(9.dp).clip(CircleShape).background(if (def.maintaining) Palette.Warn else Color(sourceColor(key))))
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(def.label, color = if (on) Palette.TextPrimary else Palette.TextTertiary, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp))
                                        if (isDefault && on) {
                                            Spacer(Modifier.width(6.dp))
                                            Box(Modifier.clip(RoundedCornerShape(6.dp)).background(Palette.Accent).padding(horizontal = 5.dp, vertical = 1.dp)) {
                                                Text("默认", color = Palette.Ink, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
                                            }
                                        }
                                    }
                                    Text(status + if (on) "" else " · 首页隐藏", color = if (def.maintaining) Palette.Warn else Palette.TextTertiary, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp), maxLines = 1)
                                }
                                androidx.compose.material3.Switch(
                                    checked = on,
                                    onCheckedChange = { v ->
                                        Unit
                                        if (!v && s.enabledSources.size <= 1) {
                                            app.showToast("至少保留 1 个来源", true); return@Switch
                                        }
                                        val now = app.settings.toggleSourceEnabled(key)
                                        val fellBack = !now && key == s.defaultSource
                                        app.showToast(
                                            when {
                                                now -> "首页已显示「${def.label}」"
                                                fellBack -> "首页已隐藏「${def.label}」· 默认音源已回落「自动」"
                                                else -> "首页已隐藏「${def.label}」"
                                            }
                                        )
                                    },
                                    colors = switchColors(), modifier = Modifier.scale(0.78f)
                                )
                            }
                        }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("· 默认显示：自动 / 酷我 / 网易云 / 咪咕 / QQ账号；其余来源（JOOX / 酷狗 / 汽水 / B站 / QQ音乐）按需打开。\n· 「自动」可隐藏但无法删除；关闭当前默认音源时自动回落「自动」。", color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp))
                    }
                }
            }
        }
        item(key = "lab_播放") {
            SectionLabel("播放")
        }
        item(key = "gQual") {
            SettingsGroup("04", "默认播放音质", qualSummary, open == "gQual", onToggle = {
                Unit
                openGroup = if (openGroup == "gQual") null else "gQual"
                if (!(open == "gQual")) scope.launch { listState.animateScrollToItem(groupIndex("gQual")) }
            }) {
                // qual
                StaggerCard(0) {
                    SectionCard(Modifier.padding(horizontal = 16.dp), index = "", title = "默认播放音质", subtitle = null) {
                        QualityChoices(selected = s.defaultQuality) { key ->
                        Unit
                        app.settings.update { it.copy(defaultQuality = key) }
                        // 正在播放且该曲未单独指定音质 → 立即按新默认音质热切（保持当前进度）
                        val cur = app.playback.current.value
                        if (cur != null && !cur.isLocal && app.songPrefs[cur.key] == null) app.playback.setSongQuality(key)
                        app.showToast("默认播放音质：${Quality.badge(key)}")
                        }
                        Spacer(Modifier.height(14.dp))
                        Hairline()
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("优先播放本地文件", color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium)
                            Text("0 积分 · 离线可播", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.width(10.dp))
                        Switch(checked = s.preferLocal, onCheckedChange = { v -> app.settings.update { it.copy(preferLocal = v) }; app.showToast(if (v) "已开启：优先播放本地文件" else "已关闭：始终在线播放") }, colors = switchColors())
                        }
                    }
                }
            }
        }
        item(key = "gDlQual") {
            SettingsGroup("05", "默认下载音质", dlQualSummary, open == "gDlQual", onToggle = {
                Unit
                openGroup = if (openGroup == "gDlQual") null else "gDlQual"
                if (!(open == "gDlQual")) scope.launch { listState.animateScrollToItem(groupIndex("gDlQual")) }
            }) {
                // dlQual
                StaggerCard(0) {
                    val local by app.store.local.collectAsState()
                    val dlFallback = remember(local) { local.count { it.localQuality.isNotBlank() && !Quality.isLossless(it.localQuality) } }
                    SectionCard(Modifier.padding(horizontal = 16.dp), index = "", title = "默认下载音质", subtitle = null) {
                        QualityChoices(selected = s.downloadQuality) { key ->
                        Unit
                        app.settings.update { it.copy(downloadQuality = key) }
                        app.showToast("默认下载音质：${Quality.badge(key)}")
                        }
                        if (dlFallback > 0) {
                        Spacer(Modifier.height(10.dp))
                        Note("本机已有 $dlFallback 首本地文件为降级音质")
                        }
                    }
                }
            }
        }
        item(key = "gGesture") {
            SettingsGroup("06", "播放手势", gestureSummary, open == "gGesture", onToggle = {
                Unit
                openGroup = if (openGroup == "gGesture") null else "gGesture"
                if (!(open == "gGesture")) scope.launch { listState.animateScrollToItem(groupIndex("gGesture")) }
            }) {
                // gesture
                StaggerCard(0) {
                    SectionCard(Modifier.padding(horizontal = 16.dp), index = "", title = "播放手势", subtitle = null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("播放页手势", color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium)
                            Text("封面左右滑切歌 · 双击进度条 ±10 秒", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        androidx.compose.material3.Switch(checked = s.gesturesEnabled, onCheckedChange = { v -> app.settings.setGesturesEnabled(v) }, colors = switchColors())
                        }
                    }
                }
            }
        }
        item(key = "gLyric") {
            SettingsGroup("07", "歌词与外观", lyricSummary, open == "gLyric", onToggle = {
                Unit
                openGroup = if (openGroup == "gLyric") null else "gLyric"
                if (!(open == "gLyric")) scope.launch { listState.animateScrollToItem(groupIndex("gLyric")) }
            }) {
                // lyric
                StaggerCard(0) {
                    SectionCard(Modifier.padding(horizontal = 16.dp), index = "", title = "歌词与外观", subtitle = null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Lyrics, null, tint = Palette.Accent2, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${(s.lyricFontScale * 100).toInt()}%", color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium)
                            Text("播放页歌词视图生效", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        Row(
                            Modifier.clip(CircleShape).background(Color(0x0FFFFFFF)).border(1.dp, Palette.LineStrong, CircleShape).pressScale(0.92f, true) { app.settings.update { it.copy(lyricFontScale = (it.lyricFontScale - 0.1f).coerceIn(0.8f, 1.4f)) } }.padding(horizontal = 14.dp, vertical = 8.dp)
                        ) { Text("A-", color = Palette.TextPrimary, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)) }
                        Spacer(Modifier.width(8.dp))
                        Row(
                            Modifier.clip(CircleShape).background(Palette.BrandGradient).pressScale(0.92f, true) { app.settings.update { it.copy(lyricFontScale = (it.lyricFontScale + 0.1f).coerceIn(0.8f, 1.4f)) } }.padding(horizontal = 14.dp, vertical = 8.dp)
                        ) { Text("A+", color = Palette.Ink, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold)) }
                        }
                        Spacer(Modifier.height(14.dp))
                        Hairline()
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("沉浸式歌词", color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium)
                            Text("上一句 / 当前句大字 / 下一句·句内进度；关闭为逐行长列表", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        androidx.compose.material3.Switch(checked = s.refinedLyrics, onCheckedChange = { v -> app.settings.update { it.copy(refinedLyrics = v) } }, colors = switchColors())
                        }
                    }
                }
            }
        }
        item(key = "gSmart") {
            SettingsGroup("08", "智能续播", smartSummary, open == "gSmart", onToggle = {
                Unit
                openGroup = if (openGroup == "gSmart") null else "gSmart"
                if (!(open == "gSmart")) scope.launch { listState.animateScrollToItem(groupIndex("gSmart")) }
            }) {
                // smartContinue
                StaggerCard(0) {
                    SectionCard(Modifier.padding(horizontal = 16.dp), index = "", title = "智能续播", subtitle = null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("智能续播", color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium)
                            Text("始终为当前之后保留至少 2 首（约 0.5–1 积分/天，同种子缓存 0 积分）", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        androidx.compose.material3.Switch(checked = s.smartContinue, onCheckedChange = { v -> app.settings.update { it.copy(smartContinue = v) }; app.showToast(if (v) "已开启智能续播" else "已关闭智能续播") }, colors = switchColors())
                        }
                    }
                }
            }
        }
        item(key = "lab_统计") {
            SectionLabel("统计")
        }
        item(key = "gPoints") {
            SettingsGroup("09", "积分与统计", pointsSummary, open == "gPoints", onToggle = {
                Unit
                openGroup = if (openGroup == "gPoints") null else "gPoints"
                if (!(open == "gPoints")) scope.launch { listState.animateScrollToItem(groupIndex("gPoints")) }
            }) {
                // points
                StaggerCard(0) {
                    SectionCard(Modifier.padding(horizontal = 16.dp), index = "", title = "积分与统计", subtitle = null) {
                        // 统计范围：一天 / 一个月 / 永久（持久化到本机，重启不清零）
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        for (r in com.wxmusic.app.core.PointRange.LIST) {
                            val sel = ledgerRange == r
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (sel) Palette.TextPrimary else Color(0x0DFFFFFF)).border(1.dp, if (sel) Color.Transparent else Palette.LineStrong, RoundedCornerShape(50))
                                    .pressScale(0.95f, true) { app.ledger.setRange(r) }.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) { Text(com.wxmusic.app.core.PointRange.label(r), color = if (sel) Palette.Ink else Palette.TextSecondary, style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold)) }
                        }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        MiniStat(com.wxmusic.app.core.PointStats.rangeLabel(ledgerRange), "≈${ledger.fmtPts()}", Palette.Accent2, Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        MiniStat("缓存/本地省下", "≈${saved.fmtPts()}", Palette.Good, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("我的歌单 / 本地文件 / QQ账号音源：0 积分 · 统计已持久化", color = Palette.Good, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                        GhostButton("手动清空积分统计", Modifier.fillMaxWidth(), color = Palette.Bad, borderColor = Palette.Bad.copy(alpha = 0.45f)) { askClearLedger = true }
                    }
                }
            }
        }
        item(key = "lab_后台与存储") {
            SectionLabel("后台与存储")
        }
        item(key = "gBackground") {
            SettingsGroup("10", "后台播放", bgSummary, open == "gBackground", onToggle = {
                Unit
                openGroup = if (openGroup == "gBackground") null else "gBackground"
                if (!(open == "gBackground")) scope.launch { listState.animateScrollToItem(groupIndex("gBackground")) }
            }) {
                // background
                StaggerCard(0) {
                    SectionCard(Modifier.padding(horizontal = 16.dp), index = "", title = "后台播放", subtitle = null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(Palette.Good))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("桌面端后台持续播放", color = Palette.Good, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                            Text("Windows 不会冻结窗口应用的音频输出；最小化后继续播放，窗口关闭时自动保存断点", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall, lineHeight = 17.sp)
                        }
                        }
                        Spacer(Modifier.height(14.dp))
                        Hairline()
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("关闭窗口时最小化到托盘", color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium)
                            Text("关闭后仍在托盘/媒体卡继续播放；托盘菜单「退出聚合音乐」彻底退出", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall, lineHeight = 17.sp)
                        }
                        Spacer(Modifier.width(10.dp))
                        androidx.compose.material3.Switch(checked = s.closeToTray, onCheckedChange = { v -> app.settings.update { it.copy(closeToTray = v) }; app.showToast(if (v) "关闭窗口将最小化到托盘" else "关闭窗口将退出程序") }, colors = switchColors())
                        }
                        Spacer(Modifier.height(12.dp))
                        CollapsibleNote(
                        title = "自律省电说明",
                        text = "仅播放/缓冲时轮询进度与持久化；暂停/停止后挂起等待状态变化，不空转。网络类播放错误自动静默重试（1s→2s→4s，最多 3 次，不重复花积分）。"
                        )
                    }
                }
            }
        }
        item(key = "gCache") {
            SettingsGroup("11", "缓存与存储", cacheSummary, open == "gCache", onToggle = {
                Unit
                openGroup = if (openGroup == "gCache") null else "gCache"
                if (!(open == "gCache")) scope.launch { listState.animateScrollToItem(groupIndex("gCache")) }
            }) {
                // cache
                StaggerCard(0) {
                    SectionCard(Modifier.padding(horizontal = 16.dp), index = "", title = "缓存与存储", subtitle = null) {
                        CacheRow("播放缓存", Text.fmtSize(mediaCacheBytes).ifBlank { "0 KB" } + " / 上限 " + MediaCachePolicy.label(s.maxCacheMb), Palette.Accent2) { confirmClear = "media" }
                        CacheRow("封面缓存", Text.fmtSize(coverCacheBytes).ifBlank { "0 KB" }, Palette.Gold) { confirmClear = "cover" }
                        CacheRow("歌词缓存", Text.fmtSize(lyricCacheBytes).ifBlank { "0 KB" }, Palette.Good) { confirmClear = "lyric" }
                        CacheRow("播放地址缓存", "$urlCacheCount / 160 条", Palette.Accent) { confirmClear = "url" }
                        Spacer(Modifier.height(12.dp))
                        Text("最大播放缓存空间", color = Palette.TextPrimary, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (mb in MediaCachePolicy.OPTIONS_MB) {
                            val on = s.maxCacheMb == mb
                            val shape = RoundedCornerShape(50)
                            Box(
                                Modifier.pressScale(0.93f, true) {
                                    Unit
                                    app.settings.setMaxCacheMb(mb)
                                    val active = runCatching { app.proxy.maxCacheBytes }.getOrDefault(0L)
                                    app.showToast(
                                        if (active > 0 && active != MediaCachePolicy.bytesOf(mb)) "已设为 ${MediaCachePolicy.label(mb)} · 下次启动生效"
                                        else "最大播放缓存：${MediaCachePolicy.label(mb)}"
                                    )
                                }.clip(shape)
                                    .background(if (on) Palette.Accent.copy(alpha = 0.20f) else Color(0x0FFFFFFF))
                                    .border(1.dp, if (on) Palette.Accent.copy(alpha = 0.7f) else Palette.LineStrong, shape)
                                    .padding(horizontal = 13.dp, vertical = 7.dp)
                            ) {
                                Text(MediaCachePolicy.label(mb), color = if (on) Palette.Accent2 else Palette.TextSecondary, style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Normal))
                            }
                        }
                        }
                        Spacer(Modifier.height(8.dp))
                        CollapsibleNote(
                        title = "缓存规则说明",
                        text = "· 修改后立即生效（播放器会在新文件下完时按新上限淘汰旧缓存）\n· 只限制在线播放音频 / 封面 / 歌词缓存；下载到手机的音乐不受此上限限制（下载空间不设上限）"
                        )
                        Spacer(Modifier.height(10.dp))
                        Hairline()
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("已下载音乐", color = Palette.TextPrimary, style = MaterialTheme.typography.titleSmall)
                            Text(Text.fmtSize(downloadedBytes).ifBlank { "0 KB" } + " · 不受播放缓存上限限制", color = Palette.Good, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"))
                        }
                        Text("不设上限", color = Palette.TextTertiary, style = MaterialTheme.typography.labelMedium)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("刷新", Modifier.weight(1f)) { tick++ }
                        GhostButton("清空全部缓存", Modifier.weight(1f), color = Color(0xFFFFC9D0), fill = Palette.Bad.copy(alpha = 0.12f), borderColor = Palette.Bad.copy(alpha = 0.45f)) { confirmClear = "all" }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("「清空全部缓存」只删除播放/封面/歌词/地址缓存，不会删除已下载的音乐文件", color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        item(key = "gPerf") {
            SettingsGroup("12", "性能模式", perfSummary, open == "gPerf", onToggle = {
                Unit
                openGroup = if (openGroup == "gPerf") null else "gPerf"
                if (!(open == "gPerf")) scope.launch { listState.animateScrollToItem(groupIndex("gPerf")) }
            }) {
                // perf
                StaggerCard(0) {
                    SectionCard(Modifier.padding(horizontal = 16.dp), index = "", title = "性能模式", subtitle = null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("性能模式（关闭实时模糊玻璃）", color = Palette.TextPrimary, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                            Text("开启后导航/迷你条/弹层改用静态渐变玻璃，更省电；低端机会自动启用", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        androidx.compose.material3.Switch(checked = s.perfMode, onCheckedChange = { v -> app.settings.setPerfMode(v); app.showToast(if (v) "已开启性能模式（静态玻璃）" else "已关闭性能模式（实时模糊玻璃）") }, colors = switchColors(), modifier = Modifier.scale(0.8f))
                        }
                    }
                }
            }
        }
        item(key = "lab_关于") {
            SectionLabel("关于")
        }
        item(key = "gAbout") {
            SettingsGroup("13", "关于", aboutSummary, open == "gAbout", onToggle = {
                Unit
                openGroup = if (openGroup == "gAbout") null else "gAbout"
                if (!(open == "gAbout")) scope.launch { listState.animateScrollToItem(groupIndex("gAbout")) }
            }) {
                // about
                StaggerCard(0) {
                    SectionCard(Modifier.padding(horizontal = 16.dp), index = "", title = "关于", subtitle = null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(Palette.BrandGradient), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.MusicNote, null, tint = Palette.Ink, modifier = Modifier.size(26.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("聚合音乐", style = MaterialTheme.typography.titleLarge, color = Palette.TextPrimary)
                            Text("v${com.wxmusic.desktop.AppInfo.VERSION} · ${com.wxmusic.desktop.AppInfo.APP_ID}", style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary)
                        }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("数据：万象数据 API · QQ 音乐 · 酷我　|　播放/缓存：libvlc（VLCJ）· OkHttp · Skia · Compose Multiplatform（Apache-2.0 / LGPL）", style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp), color = Palette.TextTertiary)
                    }
                }
            }
        }
    }

    if (askClearLedger) {
        ConfirmDialog(
            title = "清空积分统计？", message = "将清空全部消耗/省下记录与累计值（不可恢复），当前统计范围（${com.wxmusic.app.core.PointRange.label(ledgerRange)}）保持不变。",
            confirmText = "清空", danger = true,
            onConfirm = { askClearLedger = false; app.ledger.reset(); app.showToast("已清空积分统计") },
            onDismiss = { askClearLedger = false }
        )
    }

    confirmClear?.let { which ->
        val label = when (which) {
            "media" -> "播放边播边缓存"
            "cover" -> "封面缓存"
            "lyric" -> "歌词缓存"
            "url" -> "播放地址缓存"
            else -> "全部缓存（播放缓存、封面、歌词、播放地址缓存）"
        }
        ConfirmDialog(
            title = "清空$label？",
            message = "不影响我的歌单与已下载的本地文件。",
            confirmText = "清空", danger = true,
            onConfirm = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        when (which) {
                            "media" -> app.proxy.clearCache()
                            "cover" -> coverDir.listFiles()?.forEach { it.delete() }
                            "lyric" -> app.repo.clearLyricCache()
                            "url" -> app.repo.clearUrlCache()
                            else -> {
                                app.proxy.clearCache()
                                coverDir.listFiles()?.forEach { it.delete() }
                                app.repo.clearLyricCache()
                                app.repo.clearUrlCache()
                            }
                        }
                    }
                    confirmClear = null
                    delay(120)
                    tick++
                    app.showToast("已清理：$label")
                }
            },
            onDismiss = { confirmClear = null }
        )
    }
}

private val LibraryStore_ALBUM = com.wxmusic.app.data.LibraryStore.ALBUM_DIR

/** 三档音质单选列表（播放音质与下载音质共用） */
@Composable
private fun QualityChoices(selected: String, onSelect: (String) -> Unit) {
    // 7 档全部列出；每档右侧小字标注哪些来源提供（万象源没有的档位会自动降级到 FLAC/320K/128K）
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((key, title, desc) in Quality.CHOICES) {
            val isSel = selected == key || (key == Quality.MASTER && selected in setOf(Quality.MASTER, Quality.ATMOS, Quality.HIRES))
            val color = if (Quality.isLossless(key)) Palette.Good else if (key == Quality.K320) Palette.Accent2 else Palette.TextSecondary
            val shape = RoundedCornerShape(16.dp)
            Row(
                modifier = Modifier.fillMaxWidth().pressScale(0.98f, true) { onSelect(key) }.clip(shape)
                    .background(if (isSel) color.copy(alpha = 0.10f) else Color(0x06FFFFFF))
                    .border(1.dp, if (isSel) color.copy(alpha = 0.65f) else Palette.Line, shape).padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.width(58.dp).height(36.dp).clip(RoundedCornerShape(11.dp)).background(color.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    Text(Quality.badge(key), color = color, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = Palette.TextPrimary, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                    Text(desc, color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
                Box(
                    Modifier.size(22.dp).clip(CircleShape).background(if (isSel) color else Color.Transparent).border(1.5.dp, if (isSel) color else Palette.TextTertiary, CircleShape),
                    contentAlignment = Alignment.Center
                ) { if (isSel) Icon(Icons.Rounded.CheckCircle, null, tint = Palette.Ink, modifier = Modifier.size(15.dp)) }
            }
        }
    }
}

@Composable
fun switchColors() = SwitchDefaults.colors(
    checkedThumbColor = Palette.Ink,
    checkedTrackColor = Palette.Accent,
    uncheckedThumbColor = Palette.TextSecondary,
    uncheckedTrackColor = Color(0x22FFFFFF),
    uncheckedBorderColor = Color(0x33FFFFFF)
)

/** v2.2.5：顶部轻量分组标签（非折叠，仅作视觉分隔） */
@Composable
private fun SectionLabel(text: String) {
    Row(
        Modifier.padding(start = 20.dp, end = 16.dp).fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, color = Palette.TextTertiary, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).height(1.dp).background(Color(0x1AFFFFFF)))
    }
}

/**
 * v2.2.4：设置分组（单个 item）——分组头 + 可展开内容。
 * 参考 ColorOS 17 过渡：箭头旋转、标题着色、玻璃高亮随展开弹簧过渡；
 * 内容用 expandVertically + fadeIn + 轻微上滑，收起更快；子卡依次错峰淡入上移。
 */
@Composable
private fun SettingsGroup(
    index: String, title: String, summary: String, open: Boolean, onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    val rot by animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow),
        label = "arrowRot"
    )
    val hl by animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "groupHl"
    )
    val scale by animateFloatAsState(
        targetValue = if (open) 1.01f else 1f,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow),
        label = "groupScale"
    )
    val accent = Palette.Accent2
    val titleColor = androidx.compose.ui.graphics.lerp(Palette.TextPrimary, accent, hl)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .glassSurface(RoundedCornerShape(24.dp)).glassHighlight(RoundedCornerShape(24.dp))
                .border(1.dp, Color.White.copy(alpha = 0.12f + 0.20f * hl), RoundedCornerShape(24.dp))
                .pressScale(0.985f, true, onClick = onToggle, pressedOverlay = true)
                .padding(horizontal = 15.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(index, color = accent, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp, fontSize = 12.sp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.width(18.dp).height(1.dp).background(accent.copy(alpha = 0.6f)))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = titleColor)
                Spacer(Modifier.height(3.dp))
                Text(summary, style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Rounded.ExpandMore,
                if (open) "收起" else "展开",
                tint = androidx.compose.ui.graphics.lerp(Palette.TextTertiary, accent, hl),
                modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = rot }
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(
                animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
            ) + fadeIn(tween(180, delayMillis = 40)) + slideInVertically { -it / 8 },
            exit = shrinkVertically(
                animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)
            ) + fadeOut(tween(120))
        ) {
            Column(Modifier.fillMaxWidth()) { content() }
        }
    }
}

/** v2.2.4：分组内子卡错峰进入（展开时依次淡入上移；收起随父级快速隐藏） */
@Composable
private fun StaggerCard(index: Int, content: @Composable () -> Unit) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(30L + index * 40L)
        a.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow))
    }
    Column(
        Modifier.fillMaxWidth()
            .padding(top = 12.dp)   // 组内卡片间距（原 LazyColumn spacedBy 12dp）
            .alpha(a.value)
            .graphicsLayer { translationY = (1f - a.value) * 18.dp.toPx() }
    ) { content() }
}

/** 编辑式分组卡片：左上编号 + 标题 + 细分隔线 + 内容 */
@Composable
private fun SectionCard(modifier: Modifier = Modifier, index: String, title: String, subtitle: String?, content: @Composable () -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth()
            .glassSurface(RoundedCornerShape(24.dp)).glassHighlight(RoundedCornerShape(24.dp)).padding(15.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (index.isNotBlank()) {
                Text(index, color = Palette.Accent, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp, fontSize = 12.sp))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.width(18.dp).height(1.dp).background(Palette.Accent.copy(alpha = 0.6f)))
                Spacer(Modifier.width(10.dp))
            }
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = Palette.TextPrimary)
        }
        if (subtitle != null) {
            Spacer(Modifier.height(8.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary, lineHeight = 18.sp)
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun MiniStat(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Color(0x0FFFFFFF)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(label, color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
        Text(value, color = color, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = Palette.TextTertiary, style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp)
}

@Composable
private fun PointRow(label: String, value: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(9.dp))
        Text(label, color = Palette.TextPrimary, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.width(118.dp))
        Text(value, color = color, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

/** v2.0.5：默认折叠的长说明（点开才展开，避免设置页一进来就被大段文字干扰） */
@Composable
private fun CollapsibleNote(title: String, text: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().pressScale(0.985f, true) { open = !open }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(if (open) "收起${title}" else title, color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.width(4.dp))
            val rot by animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow), label = "noteRot")
            Icon(Icons.Rounded.ExpandMore, null, tint = Palette.TextTertiary, modifier = Modifier.size(15.dp).graphicsLayer { rotationZ = rot })
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(180, delayMillis = 30)) + slideInVertically { -it / 10 },
            exit = shrinkVertically(animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)) + fadeOut(tween(120))
        ) {
            Text(text, color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp))
        }
    }
}

@Composable
private fun CacheRow(label: String, value: String, color: Color, onClear: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Palette.TextPrimary, style = MaterialTheme.typography.titleSmall)
            Text(value, color = color, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"))
        }
        Row(
            Modifier.clip(CircleShape).background(Color(0x0FFFFFFF)).border(1.dp, Palette.LineStrong, CircleShape).pressScale(0.93f, true, onClear).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.CleaningServices, null, tint = Palette.TextSecondary, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(4.dp))
            Text("清理", color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun AboutLine(icon: ImageVector, text: String) {
    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = Palette.Accent2, modifier = Modifier.padding(top = 2.dp).size(15.dp))
        Spacer(Modifier.width(9.dp))
        Text(text, color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp), modifier = Modifier.weight(1f))
    }
}


/** 排序按钮容器（两行小箭头 22dp 高，触控区在 Column 内各占 24dp → 总 48dp） */
@Composable
private fun ColumnModifierTiny(content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) { content() }
}

@Composable
private fun TinyArrow(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 32.dp, height = 24.dp).pressScale(0.88f, enabled, onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, desc, tint = if (enabled) Palette.TextSecondary else Palette.TextTertiary.copy(alpha = 0.35f), modifier = Modifier.size(18.dp))
    }
}
