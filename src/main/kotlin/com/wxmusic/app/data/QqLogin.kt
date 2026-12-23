package com.wxmusic.app.data

import com.wxmusic.app.core.QqCodec
import com.wxmusic.app.core.QqCredential
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.random.Random

/**
 * QQ 音乐扫码登录（QQ / 微信），纯客户端实现（桌面端与 Android 版 QqLogin.kt 逻辑一致，仅去掉 android.util.Log）：
 * - QQ：ptqrshow 取二维码与 qrsig → ptqrlogin 轮询（hash33(qrsig) 作 ptqrtoken）→ 已确认后 check_sig 拿 p_skey →
 *   graph.qq.com/oauth2.0/authorize 拿 code → musicu QQConnectLogin.LoginServer/QQLogin 换凭证
 * - 微信：open.weixin.qq.com/connect/qrconnect 取 uuid → /connect/qrcode/{uuid} 取二维码图 → 长轮询 lp.open.weixin.qq.com/connect/l/qrconnect →
 *   wx_errcode=405 拿到 code → musicu music.login.LoginServer/Login（tmeLoginType=1）换凭证
 */
enum class QrEvent { NEW_QR, SCAN_WAIT, SCANNED, CONFIRMED, DONE, REFUSED, TIMEOUT, ERROR }

data class QrState(val event: QrEvent, val message: String = "")

class QqLoginSession(
    private val qqClient: QqClient,
    val type: Type
) {
    enum class Type(val label: String) { QQ("QQ 扫码"), WX("微信扫码") }

    private val ua = QqClient.UA
    private val memJar = object : CookieJar {
        private val store = ArrayList<Cookie>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(store) { for (c in cookies) { store.removeAll { it.name == c.name && it.domain == c.domain }; store.add(c) } }
        }
        override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(store) {
            store.filter { c -> c.matches(url) || (c.domain.startsWith(".") && url.host.endsWith(c.domain.removePrefix("."))) || c.domain == url.host }
        }
        fun header(): String = synchronized(store) { store.joinToString("; ") { "${it.name}=${it.value}" } }
        fun get(name: String): String? = synchronized(store) { store.firstOrNull { it.name == name }?.value }
    }

    private val http = Http.forQqLogin(memJar, longPoll = true)

    private fun get(url: String, referer: String, extraCookie: String? = null): Pair<Int, String> {
        val rb = Request.Builder().url(url).header("User-Agent", ua).header("Referer", referer)
        if (extraCookie != null) rb.header("Cookie", extraCookie)
        http.newCall(rb.build()).execute().use { r -> return r.code to (r.body?.string() ?: "") }
    }

    private var qrIdentifier: String = ""
    private var wxCode: String? = null

    // ------------------------------------------------------------ QQ

    private val qqStatusRe = Regex("ptuiCB\\((.*?)\\)")
    private val qqArgsRe = Regex("'((?:\\\\.|[^'])*)'")

    suspend fun fetchQrImage(): ByteArray = withContext(Dispatchers.IO) {
        if (type == Type.WX) fetchWxQr() else fetchQqQr()
    }

    private fun fetchQqQr(): ByteArray {
        val t = Random.nextDouble()
        val url = "https://ssl.ptlogin2.qq.com/ptqrshow?appid=716027609&e=2&l=M&s=3&d=72&v=4&t=$t&daid=383&pt_3rd_aid=100497308"
        val req = Request.Builder().url(url).header("User-Agent", ua).header("Referer", "https://xui.ptlogin2.qq.com/").build()
        http.newCall(req).execute().use { r ->
            val bytes = r.body?.bytes() ?: throw IOException("二维码响应为空")
            val qrsig = r.headers("Set-Cookie").firstOrNull { it.startsWith("qrsig=") }?.substringAfter("qrsig=")?.substringBefore(";")
                ?: memJar.get("qrsig")
            if (qrsig.isNullOrBlank()) throw IOException("未获取到 qrsig")
            qrIdentifier = qrsig
            memJar.saveFromResponse(url.toHttpUrl(), listOf(Cookie.Builder().name("qrsig").value(qrsig).domain("ptlogin2.qq.com").path("/").build()))
            return bytes
        }
    }

    private fun pollQq(): Pair<QrEvent, String> {
        val token = QqCodec.hash33(qrIdentifier)
        val url = "https://ssl.ptlogin2.qq.com/ptqrlogin?u1=https%3A%2F%2Fgraph.qq.com%2Foauth2.0%2Flogin_jump&ptqrtoken=$token&ptredirect=0&h=1&t=1&g=1&from_ui=1&ptlang=2052&action=0-0-${System.currentTimeMillis()}&js_ver=20102616&js_type=1&pt_uistyle=40&aid=716027609&daid=383&pt_3rd_aid=100497308&has_onekey=1"
        val (_, body) = get(url, "https://xui.ptlogin2.qq.com/", extraCookie = "qrsig=$qrIdentifier")
        val m = qqStatusRe.find(body) ?: return QrEvent.ERROR to "无法解析二维码状态"
        val args = qqArgsRe.findAll(m.groupValues[1]).map { it.groupValues[1] }.toList()
        val code = args.firstOrNull()?.toIntOrNull() ?: return QrEvent.ERROR to "无效状态码"
        return when (code) {
            66 -> QrEvent.SCAN_WAIT to "请使用手机 QQ 扫码"
            67 -> QrEvent.SCANNED to "已扫码，请在手机 QQ 上点击确认登录"
            68 -> QrEvent.REFUSED to "已取消登录"
            65 -> QrEvent.TIMEOUT to "二维码已失效"
            0 -> {
                val redirect = args.getOrNull(2).orEmpty()
                val sigx = Regex("ptsigx=(.+?)&s_url").find(redirect)?.groupValues?.get(1)
                val uin = Regex("uin=(.+?)&service").find(redirect)?.groupValues?.get(1)
                if (sigx.isNullOrBlank() || uin.isNullOrBlank()) return QrEvent.ERROR to "无法解析登录参数"
                QrEvent.CONFIRMED to (uin + "|" + sigx)
            }
            else -> QrEvent.ERROR to "未知状态码 $code"
        }
    }

    private fun qqAuthorize(uin: String, sigx: String): QqCredential? {
        val check = "https://ssl.ptlogin2.graph.qq.com/check_sig?uin=$uin&pttype=1&service=ptqrlogin&nodirect=0&ptsigx=$sigx&s_url=https%3A%2F%2Fgraph.qq.com%2Foauth2.0%2Flogin_jump&ptlang=2052&ptredirect=100&aid=716027609&daid=383&j_later=0&low_login_hour=0&regmaster=0&pt_login_type=3&pt_aid=0&pt_aaid=16&pt_light=0&pt_3rd_aid=100497308"
        get(check, "https://xui.ptlogin2.qq.com/")
        val pSkey = memJar.get("p_skey") ?: return null
        val cookieHdr = memJar.header()
        val gtk = QqCodec.hash33(pSkey, 5381)
        val form = FormBody.Builder()
            .add("response_type", "code").add("client_id", "100497308")
            .add("redirect_uri", "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/")
            .add("scope", "get_user_info,get_app_friends").add("state", "state").add("switch", "")
            .add("from_ptlogin", "1").add("src", "1").add("update_auth", "1").add("openapi", "1010_1030")
            .add("g_tk", gtk.toString()).add("auth_time", System.currentTimeMillis().toString())
            .add("ui", java.util.UUID.randomUUID().toString()).build()
        val req = Request.Builder().url("https://graph.qq.com/oauth2.0/authorize").header("User-Agent", ua)
            .header("Referer", "https://xui.ptlogin2.qq.com/").header("Cookie", cookieHdr).post(form).build()
        var location = ""
        http.newCall(req).execute().use { r -> location = r.header("Location").orEmpty() }
        val code = Regex("code=(.+?)(?:&|$)").find(location)?.groupValues?.get(1) ?: return null
        return kotlinx.coroutines.runBlocking { qqClient.loginByQqCode(code) }
    }

    // ------------------------------------------------------------ WX

    private val wxUuidRe = Regex("uuid=(.+?)\"")
    private val wxStatusRe = Regex("window\\.wx_errcode=(\\d+);window\\.wx_code='([^']*)'")

    private fun fetchWxQr(): ByteArray {
        val url = "https://open.weixin.qq.com/connect/qrconnect?appid=wx48db31d50e334801&redirect_uri=https%3A%2F%2Fy.qq.com%2Fportal%2Fwx_redirect.html%3Flogin_type%3D2%26surl%3Dhttps%3A%2F%2Fy.qq.com%2F&response_type=code&scope=snsapi_login&state=STATE&href=https%3A%2F%2Fy.qq.com%2Fmediastyle%2Fmusic_v17%2Fsrc%2Fcss%2Fpopup_wechat.css%23wechat_redirect"
        val (_, html) = get(url, "https://y.qq.com/")
        val uuid = wxUuidRe.find(html)?.groupValues?.get(1) ?: throw IOException("未获取到微信二维码 uuid")
        qrIdentifier = uuid
        val req = Request.Builder().url("https://open.weixin.qq.com/connect/qrcode/$uuid").header("User-Agent", ua).header("Referer", "https://open.weixin.qq.com/connect/qrconnect").build()
        http.newCall(req).execute().use { r -> return r.body?.bytes() ?: throw IOException("微信二维码为空") }
    }

    private fun pollWx(): Pair<QrEvent, String> {
        val url = "https://lp.open.weixin.qq.com/connect/l/qrconnect?uuid=$qrIdentifier&_=${System.currentTimeMillis()}"
        val (_, body) = try { get(url, "https://open.weixin.qq.com/") } catch (e: SocketTimeoutException) { return QrEvent.SCAN_WAIT to "请使用微信扫码" }
        val m = wxStatusRe.find(body) ?: return QrEvent.SCAN_WAIT to "请使用微信扫码"
        val code = m.groupValues[1].toIntOrNull() ?: 408
        return when (code) {
            408 -> QrEvent.SCAN_WAIT to "请使用微信扫码"
            404 -> QrEvent.SCANNED to "已扫码，请在微信上确认登录"
            403 -> QrEvent.REFUSED to "已取消登录"
            402 -> QrEvent.TIMEOUT to "二维码已失效"
            405 -> {
                wxCode = m.groupValues[2]
                if (wxCode.isNullOrBlank()) return QrEvent.ERROR to "未获取到授权 code"
                QrEvent.CONFIRMED to ""
            }
            else -> QrEvent.SCAN_WAIT to "请使用微信扫码"
        }
    }

    suspend fun pollUntilDone(onEvent: (QrState) -> Unit, timeoutSeconds: Int = 180): QqCredential? = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + timeoutSeconds * 1000L
        var errorRetries = 0
        while (System.currentTimeMillis() < deadline) {
            try {
                val (ev, msg) = if (type == Type.WX) pollWx() else pollQq()
                errorRetries = 0
                when (ev) {
                    QrEvent.SCAN_WAIT -> onEvent(QrState(ev, msg))
                    QrEvent.SCANNED -> onEvent(QrState(ev, msg))
                    QrEvent.REFUSED -> { onEvent(QrState(ev, msg)); return@withContext null }
                    QrEvent.TIMEOUT -> { onEvent(QrState(ev, msg)); return@withContext null }
                    QrEvent.ERROR -> onEvent(QrState(ev, msg))
                    QrEvent.CONFIRMED -> {
                        onEvent(QrState(QrEvent.CONFIRMED, "已确认，正在获取登录凭证…"))
                        val cred: QqCredential? = if (type == Type.WX) {
                            val code = wxCode
                            if (code.isNullOrBlank()) null else qqClient.loginByWxCode(code)
                        } else {
                            val parts = msg.split("|")
                            if (parts.size == 2) qqAuthorize(parts[0], parts[1]) else null
                        }
                        if (cred != null && cred.isValid) {
                            onEvent(QrState(QrEvent.DONE, "登录成功"))
                            return@withContext cred
                        }
                        onEvent(QrState(QrEvent.ERROR, "换取登录凭证失败，请重试"))
                        return@withContext null
                    }
                    QrEvent.NEW_QR, QrEvent.DONE -> {}
                }
                val sleep = when {
                    type == Type.WX && ev == QrEvent.SCAN_WAIT -> 600L
                    ev == QrEvent.SCANNED -> 800L
                    else -> 1500L
                }
                delay(sleep)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorRetries++
                if (errorRetries >= 6) { onEvent(QrState(QrEvent.ERROR, "网络异常：${e.message ?: "请检查网络"}")); return@withContext null }
                delay(minOf(4000L, 800L * errorRetries))
            }
        }
        onEvent(QrState(QrEvent.TIMEOUT, "二维码已过期，请刷新"))
        null
    }
}
