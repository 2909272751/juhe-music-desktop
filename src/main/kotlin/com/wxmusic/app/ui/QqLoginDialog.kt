package com.wxmusic.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wxmusic.app.WxApp
import com.wxmusic.desktop.readClipboardText
import com.wxmusic.desktop.writeClipboardText
import com.wxmusic.app.data.QqLoginSession
import com.wxmusic.app.data.QrEvent
import com.wxmusic.app.data.QrState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * QQ 音乐账号登录弹窗：
 * - 扫码登录：QQ 扫码 / 微信扫码（二维码实时拉取、状态轮询、过期刷新）
 * - Cookie 手动导入：粘贴浏览器 Cookie（uin + qqmusic_key）
 */
@Composable
fun QqLoginDialog(app: WxApp, onDismiss: () -> Unit, onLoggedIn: () -> Unit, initialMode: Int = 0) {
    var mode by remember { mutableStateOf(initialMode) }   // 0 扫码 1 Cookie
    var qrType by remember { mutableStateOf(QqLoginSession.Type.QQ) }
    var qrBytes by remember { mutableStateOf<ByteArray?>(null) }
    var qrState by remember { mutableStateOf(QrState(QrEvent.NEW_QR, "正在获取二维码…")) }
    var qrError by remember { mutableStateOf<String?>(null) }
    var cookieText by remember { mutableStateOf("") }
    var cookieError by remember { mutableStateOf<String?>(null) }
    var verifying by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    var pollJob by remember { mutableStateOf<Job?>(null) }

    // 自动化验证钩子：-Dwxmusic.debug.uiAction=cookie|paste|validate（仅开发调试使用，不写任何文件）
    LaunchedEffect(Unit) {
        when (System.getProperty("wxmusic.debug.uiAction")) {
            "cookie" -> mode = 1
            "paste" -> { mode = 1; kotlinx.coroutines.delay(400); cookieText = readClipboardText().trim(); System.err.println("[uiAction] pasted ${cookieText.length} chars") }
            "validate" -> {
                mode = 1
                kotlinx.coroutines.delay(400)
                cookieText = readClipboardText().trim()
                kotlinx.coroutines.delay(300)
                val err = app.qqAccount.importCookie(cookieText)
                if (err != null) { cookieError = err; System.err.println("[uiAction] cookie error: $err") }
                else {
                    // 与「保存并验证登录」按钮完全相同的分支
                    verifying = true
                    val ok = app.qqAccount.verifyAndEnrich()
                    verifying = false
                    if (ok) {
                        onLoggedIn()
                    } else {
                        val st = app.qqAccount.status.value
                        cookieError = if (st.isNotBlank()) "$st（Cookie 可能已过期，请重新从浏览器复制）" else "验证失败：Cookie 无效或已过期，请重新获取"
                        app.qqAccount.logout()
                    }
                    System.err.println("[uiAction] verify ok=$ok status=${app.qqAccount.status.value} loggedIn=${app.qqAccount.isLoggedIn} error=${cookieError.orEmpty()}")
                }
            }
        }
    }

    // 扫码会话：拉二维码 → 轮询
    LaunchedEffect(mode, qrType, refreshTick) {
        pollJob?.cancel()
        if (mode != 0) return@LaunchedEffect
        qrBytes = null
        qrError = null
        qrState = QrState(QrEvent.NEW_QR, "正在获取二维码…")
        val session = QqLoginSession(app.qqClient, qrType)
        pollJob = scope.launch {
            try {
                // 部分网络环境下 OkHttp CookieJar 对 IP/域名不同的 Set-Cookie 不落盘，回退用请求头里的 qrsig
                val bytes = session.fetchQrImage()
                qrBytes = bytes
                qrState = QrState(QrEvent.SCAN_WAIT, if (qrType == QqLoginSession.Type.QQ) "请使用手机 QQ 扫码登录" else "请使用微信扫码登录")
                val cred = session.pollUntilDone(onEvent = { st ->
                    qrState = st
                    if (st.event == QrEvent.TIMEOUT) qrError = "二维码已过期，请点击刷新"
                })
                if (cred != null && cred.isValid) {
                    app.qqAccount.save(cred)
                    app.showToast("QQ 音乐登录成功")
                    // 拉取昵称 / 校验
                    launch { runCatching { app.qqAccount.verifyAndEnrich() } }
                    onLoggedIn()
                    onDismiss()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                qrError = "获取二维码失败：${e.message ?: "网络异常，请检查网络后重试"}"
                qrState = QrState(QrEvent.ERROR, qrError.orEmpty())
            }
        }
    }

    Dialog(onDismissRequest = { pollJob?.cancel(); onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Palette.SurfaceHigh)
                .border(1.dp, Palette.LineStrong, RoundedCornerShape(28.dp)).verticalScroll(rememberScrollState()).padding(22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Eyebrow("QQ MUSIC ACCOUNT", Palette.Accent2, Modifier.weight(1f))
                RoundIconButton(size = 32.dp, background = Color(0x0FFFFFFF), onClick = { pollJob?.cancel(); onDismiss() }) {
                    Icon(Icons.Rounded.Close, "关闭", tint = Palette.TextSecondary, modifier = Modifier.size(17.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("登录官方 QQ 音乐账号", style = MaterialTheme.typography.headlineSmall, color = Palette.TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text("官方直连 · 0 积分 · 凭证仅加密保存在本机", style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary, lineHeight = 17.sp)
            Spacer(Modifier.height(14.dp))
            // 方式切换
            Row(Modifier.fillMaxWidth().clip(CircleShape).background(Color(0x0DFFFFFF)).padding(3.dp)) {
                ModeTab("扫码登录", mode == 0, Modifier.weight(1f)) { mode = 0 }
                ModeTab("粘贴 Cookie", mode == 1, Modifier.weight(1f)) { mode = 1 }
            }
            Spacer(Modifier.height(16.dp))

            if (mode == 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    TypeTab("QQ 扫码", qrType == QqLoginSession.Type.QQ, Modifier.weight(1f)) { qrType = QqLoginSession.Type.QQ }
                    TypeTab("微信扫码", qrType == QqLoginSession.Type.WX, Modifier.weight(1f)) { qrType = QqLoginSession.Type.WX }
                }
                Spacer(Modifier.height(16.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(216.dp).clip(RoundedCornerShape(22.dp)).background(Color.White).padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val bytes = qrBytes
                        if (bytes != null && qrError == null) {
                            val bmp = remember(bytes) { runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull() }
                            if (bmp != null) Image(bitmap = bmp, contentDescription = "登录二维码", contentScale = ContentScale.Fit, modifier = Modifier.size(192.dp), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
                            else Icon(Icons.Rounded.QrCode2, null, tint = Palette.Ink, modifier = Modifier.size(80.dp))
                            if (qrState.event == QrEvent.TIMEOUT || qrState.event == QrEvent.REFUSED) {
                                Box(Modifier.matchParentSize().clip(RoundedCornerShape(14.dp)).background(Color(0xCC0A0A0F)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { refreshTick++ }, contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.Refresh, null, tint = Color.White, modifier = Modifier.size(28.dp))
                                        Spacer(Modifier.height(6.dp))
                                        Text(if (qrState.event == QrEvent.REFUSED) "已取消，点击刷新" else "二维码已过期，点击刷新", color = Color.White, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        } else if (qrError != null) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(8.dp)) {
                                Icon(Icons.Rounded.ErrorOutline, null, tint = Palette.Bad, modifier = Modifier.size(28.dp))
                                Spacer(Modifier.height(6.dp))
                                Text(qrError ?: "", color = Palette.Ink, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(8.dp))
                                GhostButton("重试", color = Palette.Ink, fill = Color(0x11000000), borderColor = Color(0x33000000)) { refreshTick++ }
                            }
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                LoadingRing(size = 28.dp, stroke = 2.5.dp, color = Palette.Accent)
                                Spacer(Modifier.height(10.dp))
                                Text("正在获取二维码…", color = Palette.Ink, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                val (dot, msg) = when (qrState.event) {
                    QrEvent.SCAN_WAIT -> Palette.Accent to qrState.message
                    QrEvent.SCANNED -> Palette.Warn to qrState.message
                    QrEvent.CONFIRMED -> Palette.Accent2 to qrState.message
                    QrEvent.REFUSED, QrEvent.TIMEOUT -> Palette.Bad to qrState.message
                    QrEvent.ERROR -> Palette.Bad to qrState.message
                    else -> Palette.TextTertiary to qrState.message
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
                    Spacer(Modifier.width(7.dp))
                    Text(msg.ifBlank { "请使用手机扫码" }, color = Palette.TextPrimary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (qrType == QqLoginSession.Type.QQ) "手机 QQ → 右上角「+」→ 扫一扫" else "打开微信 → 扫一扫；确认授权后自动完成登录。",
                    color = Palette.TextTertiary, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Row(
                        Modifier.clip(CircleShape).pressScale(0.94f, true) { refreshTick++ }.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Refresh, null, tint = Palette.TextSecondary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("刷新二维码", color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
                    }
                }
            } else {
                // Cookie 导入
                val shape = RoundedCornerShape(16.dp)
                Box(
                    Modifier.fillMaxWidth().height(148.dp).clip(shape).background(Palette.BgDeep)
                        .border(1.dp, if (cookieError != null) Palette.Bad.copy(alpha = 0.7f) else Palette.LineStrong, shape).padding(12.dp)
                ) {
                    if (cookieText.isEmpty()) {
                        Text("在此粘贴 y.qq.com 的 Cookie，例如：\nuin=o123456789; qqmusic_key=Q_H_L_...; qm_keyst=...", color = Palette.TextTertiary, style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp)
                    }
                    BasicTextField(
                        value = cookieText, onValueChange = { if (it.length <= 8192) { cookieText = it; cookieError = null } },
                        textStyle = TextStyle(color = Palette.TextPrimary, fontSize = 12.5.sp, fontFamily = FontFamily.Monospace, lineHeight = 18.sp),
                        cursorBrush = SolidColor(Palette.Accent), modifier = Modifier.fillMaxWidth().height(124.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GhostButton("从剪贴板粘贴", color = Palette.TextPrimary) {
                        val txt = readClipboardText()
                        if (txt.isNotBlank()) { cookieText = txt.trim(); cookieError = null }
                    }
                    Spacer(Modifier.width(8.dp))
                    if (cookieText.isNotEmpty()) {
                        Text("清空", color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clip(CircleShape).pressScale(0.94f, true) { cookieText = "" }.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                }
                if (cookieError != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ErrorOutline, null, tint = Palette.Bad, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(cookieError ?: "", color = Color(0xFFFFC9D0), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("y.qq.com 登录 → F12 → Application → Cookies → 复制全部（含 uin、qqmusic_key）", color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp))
                }
                Spacer(Modifier.height(14.dp))
                GradientButton(
                    text = when { verifying -> "正在验证…"; else -> "保存并验证登录" }, enabled = cookieText.isNotBlank() && !verifying, modifier = Modifier.fillMaxWidth(), large = true
                ) {
                    val err = app.qqAccount.importCookie(cookieText)
                    if (err != null) { cookieError = err; return@GradientButton }
                    verifying = true
                    cookieError = null
                    scope.launch {
                        val ok = app.qqAccount.verifyAndEnrich()
                        verifying = false
                        if (ok) {
                            app.showToast("QQ 音乐登录成功")
                            onLoggedIn()
                            onDismiss()
                        } else {
                            val st = app.qqAccount.status.value
                            cookieError = if (st.isNotBlank()) "$st（Cookie 可能已过期，请重新从浏览器复制）" else "验证失败：Cookie 无效或已过期，请重新获取"
                            app.qqAccount.logout()   // 验证失败则清除无效凭证
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(if (app.qqAccount.status.value.isNotBlank()) app.qqAccount.status.value else "Cookie 仅本机加密保存，用于换取播放凭证", color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall, lineHeight = 16.sp)
            }
        }
    }
}

@Composable
private fun ModeTab(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier.pressScale(0.96f, true, onClick).clip(CircleShape).background(if (selected) Palette.TextPrimary else Color.Transparent).padding(vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (selected) Palette.Ink else Palette.TextSecondary, style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium))
    }
}

@Composable
private fun TypeTab(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier.pressScale(0.95f, true, onClick).clip(shape).background(if (selected) Palette.Accent.copy(alpha = 0.18f) else Color(0x08FFFFFF)).border(1.dp, if (selected) Palette.Accent.copy(alpha = 0.7f) else Palette.Line, shape).padding(vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.QrCode2, null, tint = if (selected) Palette.Accent2 else Palette.TextSecondary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, color = if (selected) Palette.TextPrimary else Palette.TextSecondary, style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium))
        }
    }
}
