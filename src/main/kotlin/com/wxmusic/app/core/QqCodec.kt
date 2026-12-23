package com.wxmusic.app.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * QQ 音乐（官方账号音源）相关模型与纯逻辑：协议字段映射、凭证、Cookie 解析、音质探测链、hash33。
 * 全部为纯 Kotlin，可在 JVM 单测直接验证。协议细节参考 QQMusicApi（仅按协议自行实现，未拷贝其 GPL 代码）。
 */
@Serializable
data class QqCredential(
    val musicid: String = "",        // uin / musicid（字符串形式）
    val musickey: String = "",       // Q_H_L_...（QQ）或 W_X_...（微信）
    val refreshKey: String = "",
    val refreshToken: String = "",
    val accessToken: String = "",
    val openid: String = "",
    val unionid: String = "",
    val loginType: Int = 0,          // 0 手动 Cookie；1 微信扫码；2 QQ 扫码；6 手机 QQ 扫码
    val loginAt: Long = 0,           // 登录时间（秒）
    val keyExpiresIn: Long = 0,      // 凭证有效秒数
    val expiredAt: Long = 0,         // 到期时间（秒，上游返回）
    val nickname: String = "",
    val vipText: String = ""
) {
    val isValid: Boolean get() = musicid.isNotBlank() && musickey.isNotBlank()

    /** 到期时间（秒）；0 表示上游未告知 */
    fun expiresAtSec(): Long = when {
        loginAt > 0 && keyExpiresIn > 0 -> loginAt + keyExpiresIn
        expiredAt > 0 -> expiredAt
        else -> 0L
    }

    fun isExpiring(nowSec: Long, marginSec: Long = 1800): Boolean {
        val e = expiresAtSec()
        return e > 0 && nowSec >= e - marginSec
    }

    fun loginMethodLabel(): String = when (loginType) {
        1 -> "微信扫码"
        2 -> "QQ 扫码"
        6 -> "手机 QQ 扫码"
        else -> "Cookie 手动导入"
    }

    /** Cookie 头（vkey 请求用） */
    fun cookieHeader(): String = "uin=$musicid; qqmusic_uin=$musicid; qqmusic_key=$musickey; qm_keyst=$musickey"
}

/** QQ 音乐音质探测项：prefix + 命名规则 + 扩展名 */
data class QqProbe(val key: String, val prefix: String, val ext: String, val useSongMid: Boolean, val label: String)

/**
 * QQ 音乐音质探测链。默认按 臻品母带 → 臻品全景声 → Hi-Res → SQ无损(FLAC) → OGG 640K → 320K → 128K；
 * 全部放在同一次 vkey 请求里（文件名数组），服务端按账号权限逐项返回 purl，取第一个有权限的。
 */
object QqQuality {
    const val MASTER = "master"
    const val ATMOS = "atmos"
    const val HIRES = "hires"
    const val FLAC = "flac"
    const val OGG640 = "ogg640"
    const val K320 = "320k"
    const val K128 = "128k"

    private val MASTER_P = QqProbe(MASTER, "AI00", ".flac", false, "臻品母带")
    private val ATMOS_2_P = QqProbe(ATMOS, "Q000", ".flac", false, "臻品全景声")
    private val ATMOS_51_P = QqProbe(ATMOS, "Q001", ".flac", false, "臻品全景声 5.1")
    private val HIRES_P = QqProbe(HIRES, "F000", ".flac", false, "Hi-Res")
    private val FLAC_P = QqProbe(FLAC, "F000", ".flac", false, "SQ无损")
    private val OGG640_P = QqProbe(OGG640, "O801", ".ogg", false, "OGG 640K")
    private val K320_P = QqProbe(K320, "M800", ".mp3", false, "HQ 320K")
    private val K128_P = QqProbe(K128, "M500", ".mp3", false, "标准 128K")

    val FULL: List<QqProbe> = listOf(MASTER_P, ATMOS_2_P, ATMOS_51_P, HIRES_P, FLAC_P, OGG640_P, K320_P, K128_P)

    /**
     * 依据偏好音质得到探测顺序（母带 → 全景声 → Hi-Res → FLAC → OGG640 → 320K → 128K 逐级降级）：
     * master → 完整链；atmos → 全景声起；hires → Hi-Res 起；flac → SQ 无损起；ogg640 → OGG640 起；320k → [320K,128K]；128k → [128K]。
     * 一次请求带整条链的文件名，服务端按账号权限逐项返回 purl，取第一个可用的。
     */
    fun chain(preferred: String): List<QqProbe> = when (preferred.lowercase()) {
        MASTER -> FULL
        ATMOS -> listOf(ATMOS_2_P, ATMOS_51_P, HIRES_P, FLAC_P, OGG640_P, K320_P, K128_P)
        HIRES -> listOf(HIRES_P, FLAC_P, OGG640_P, K320_P, K128_P)
        FLAC -> listOf(FLAC_P, OGG640_P, K320_P, K128_P)
        OGG640 -> listOf(OGG640_P, K320_P, K128_P)
        K320 -> listOf(K320_P, K128_P)
        K128 -> listOf(K128_P)
        else -> FULL
    }

    fun label(key: String): String = when (key.lowercase()) {
        MASTER -> "臻品母带"
        ATMOS -> "全景声"
        HIRES -> "Hi-Res"
        FLAC -> "SQ无损"
        OGG640 -> "OGG 640K"
        K320 -> "320K"
        K128 -> "128K"
        else -> key
    }
}

/** 单次 vkey 请求中的一项 */
data class QqProbeRequest(val probe: QqProbe, val filename: String)

/** vkey 响应中的单项（已归一） */
data class QqVkeyItem(val filename: String, val purl: String, val vkey: String, val result: Int, val errtype: String, val tips: String)

data class QqVkeyResponse(
    val items: List<QqVkeyItem>,
    val sip: List<String>,
    val dispatchSip: List<String>,
    val dispatchVkey: String,
    val expirationSec: Int
)

/** 搜索结果一页 */
data class QqSearchPage(val songs: List<Song>, val total: Int, val hasMore: Boolean, val nextPage: Int, val nextPageStart: JsonObject?)

object QqCodec {
    val json = com.wxmusic.app.core.ApiCodec.json

    // ------------------------------------------------------------- 工具

    /** QQ 登录/接口通用 hash33（用于 ptqrtoken 与 g_tk） */
    fun hash33(s: String, h: Int = 0): Int {
        var v = h
        for (c in s) v = (v shl 5) + v + c.code
        return v and 0x7FFFFFFF
    }

    fun gTk(musickey: String): Int = if (musickey.isBlank()) 5381 else hash33(musickey, 5381)

    /** 构造 vkey 文件名：默认 `前缀 + mediaMid + 扩展名`（无 mediaMid 时 `前缀 + mid + mid + 扩展名`）；useSongMid=true 强制用 songmid 双写形式 */
    fun buildFilename(probe: QqProbe, mid: String, mediaMid: String): String =
        if (!probe.useSongMid && mediaMid.isNotBlank()) "${probe.prefix}$mediaMid${probe.ext}" else "${probe.prefix}$mid$mid${probe.ext}"

    fun buildRequests(chain: List<QqProbe>, mid: String, mediaMid: String): List<QqProbeRequest> =
        chain.map { QqProbeRequest(it, buildFilename(it, mid, mediaMid)) }

    /** vkey 业务结果码说明 */
    fun resultText(result: Int): String = when (result) {
        0 -> "成功"
        104003 -> "无权限（未登录或账号等级不足）"
        104004 -> "VKey 获取失败"
        104013 -> "播放设备受限"
        else -> "错误码 $result"
    }

    // ------------------------------------------------------------- 搜索响应

    /**
     * 解析 QQ 搜索响应（v2.2.2）：
     * - 主接口 `music.search.SearchCgiService / DoSearchForQQMusicDesktop`：`req_0.data.body.song.list`
     *   （page_num 翻页，无 cursor）；
     * - 兜底旧接口 `music.adaptor.SearchAdaptor / do_search_v2`：`data.body.item_song.items` + `meta.nextpage_start`。
     * [page] 用于计算 desktop 的下一页页码。
     */
    fun parseSearch(root: JsonObject, page: Int = 1): QqSearchPage {
        val req0 = root["req_0"] as? JsonObject ?: root
        val data = req0["data"] as? JsonObject
        val body = data?.get("body") as? JsonObject
        // 主接口：body.song.list
        val desktopSong = body?.get("song") as? JsonObject
        val desktopList = desktopSong?.get("list") as? JsonArray
        if (desktopList != null) {
            val songs = desktopList.mapNotNull { normalizeSearchItem(it) }
            val total = desktopSong["totalnum"]?.primitiveInt() ?: desktopSong["total_num"]?.primitiveInt() ?: songs.size
            val hasMore = if (total > 0) page * 20 < total else songs.size >= 20
            val nextPage = if (hasMore) page + 1 else -1
            return QqSearchPage(songs, total, hasMore, nextPage, null)
        }
        // 兜底旧接口
        val itemSong = body?.get("item_song") as? JsonObject
        val items = itemSong?.get("items") as? JsonArray ?: JsonArray(emptyList())
        val songs = items.mapNotNull { normalizeSearchItem(it) }
        val total = itemSong?.get("total_num")?.primitiveInt() ?: songs.size
        val meta = data?.get("meta") as? JsonObject
        val nextPage = meta?.get("nextpage")?.primitiveInt() ?: -1
        val nextStart = meta?.get("nextpage_start") as? JsonObject
        return QqSearchPage(songs, total, nextPage > 0, nextPage, nextStart)
    }

    /** 文件名 / purl 是否为 QQ 加密容器（.mflac / .mgg 等）：这类没有 ekey 无法解密，解析时跳过并降级 */
    fun isEncryptedName(nameOrUrl: String): Boolean {
        val n = nameOrUrl.substringBefore('?').substringBefore('#').lowercase()
        return n.endsWith(".mflac") || n.endsWith(".mflac0") || n.endsWith(".mflac2") ||
            n.endsWith(".mgg") || n.endsWith(".mgg0") || n.endsWith(".mgg1") || n.endsWith(".mgg3") ||
            n.contains(".mflac?") || n.contains(".mgg?")
    }

    fun normalizeSearchItem(el: JsonElement): Song? {
        val it = el as? JsonObject ?: return null
        val mid = it["mid"]?.primitiveStr()?.takeIf { it.isNotBlank() } ?: return null
        val name = (it["name"]?.primitiveStr() ?: it["title"]?.primitiveStr() ?: "").trim()
        if (name.isEmpty()) return null
        val subtitle = it["subtitle"]?.primitiveStr().orEmpty().trim()
        val title = if (subtitle.isNotBlank() && !name.contains(subtitle)) "$name ($subtitle)" else name
        val singer = (it["singer"] as? JsonArray)?.mapNotNull { s ->
            ((s as? JsonObject)?.get("name")?.primitiveStr() ?: (s as? JsonPrimitive)?.contentOrNull)?.trim()?.takeIf { n -> n.isNotEmpty() }
        }?.joinToString(" / ").orEmpty().ifBlank { "未知歌手" }
        val albumObj = it["album"] as? JsonObject
        val albumName = albumObj?.get("name")?.primitiveStr().orEmpty().trim()
        val albumMid = albumObj?.get("mid")?.primitiveStr().orEmpty().trim()
        val interval = it["interval"]?.primitiveInt() ?: 0
        val file = it["file"] as? JsonObject
        val mediaMid = file?.get("media_mid")?.primitiveStr().orEmpty()
        val artwork = if (albumMid.isNotBlank()) "https://y.gtimg.cn/music/photo_new/T002R500x500M000$albumMid.jpg" else ""
        val qualities = parseQualities(it, file)
        val pay = it["pay"] as? JsonObject
        val fee = when {
            pay == null -> -1
            // pay_play=1 付费播放；pay_month=1 会员专享（SVIP）→ 都按“需权限”标记
            (pay["pay_play"]?.primitiveInt() ?: 0) == 1 || (pay["pay_month"]?.primitiveInt() ?: 0) == 1 -> 1
            else -> 0
        }
        return Song(
            source = Src.QQ_ACCT, id = mid, title = title, artist = singer, album = albumName,
            duration = interval, artwork = artwork, qualities = qualities.map { q -> q.key },
            qualityInfo = qualities, platform = "QQ音乐", fee = fee, mediaMid = mediaMid
        )
    }

    /** 从搜索结果的 file 字段提取可用音质（size>0 才存在） */
    fun parseQualities(item: JsonObject, file: JsonObject?): List<QualityInfo> {
        if (file == null) return emptyList()
        val sn = (file["size_new"] as? JsonArray)?.map { it.primitiveLong() ?: 0L } ?: emptyList()
        fun snAt(i: Int): Long = sn.getOrElse(i) { 0L }
        fun sizeOf(key: String): Long = file[key]?.primitiveLong() ?: item[key]?.primitiveLong() ?: 0L
        val out = ArrayList<QualityInfo>()
        val master = snAt(0)
        if (master > 0) out += QualityInfo(QqQuality.MASTER, master, 0, "臻品母带")
        val atmos = maxOf(snAt(1), snAt(2), snAt(6), sizeOf("size_dolby"))
        if (atmos > 0) out += QualityInfo(QqQuality.ATMOS, atmos, 0, "全景声")
        val hires = maxOf(sizeOf("size_hires"), snAt(8))
        if (hires > 0 && hires != master && hires != snAt(1)) out += QualityInfo(QqQuality.HIRES, hires, 0, "Hi-Res")
        val flac = sizeOf("size_flac")
        if (flac > 0) out += QualityInfo(QqQuality.FLAC, flac, 0, "SQ无损")
        val ogg640 = snAt(5)
        if (ogg640 > 0) out += QualityInfo(QqQuality.OGG640, ogg640, 640000, "OGG 640K")
        val k320 = sizeOf("size_320mp3")
        if (k320 > 0) out += QualityInfo(QqQuality.K320, k320, 320000, "HQ")
        val k128 = sizeOf("size_128mp3")
        if (k128 > 0) out += QualityInfo(QqQuality.K128, k128, 128000, "标准")
        return Quality.sorted(out.map { it.key }).map { k -> out.first { it.key == k } }
    }

    // ------------------------------------------------------------- vkey 响应

    fun parseVkey(root: JsonObject): QqVkeyResponse {
        val req0 = (root["req_0"] as? JsonObject)?.get("data") as? JsonObject
        val infos = (req0?.get("midurlinfo") as? JsonArray) ?: JsonArray(emptyList())
        val items = infos.map { e ->
            val o = e as? JsonObject
            QqVkeyItem(
                filename = o?.get("filename")?.primitiveStr().orEmpty(),
                purl = o?.get("purl")?.primitiveStr().orEmpty(),
                vkey = o?.get("vkey")?.primitiveStr().orEmpty(),
                result = o?.get("result")?.primitiveInt() ?: 0,
                errtype = o?.get("errtype")?.primitiveStr().orEmpty(),
                tips = o?.get("tips")?.primitiveStr().orEmpty()
            )
        }
        val sip = strList(req0?.get("sip"))
        val req1 = (root["req_1"] as? JsonObject)?.get("data") as? JsonObject
        val dispatchSip = strList(req1?.get("sip"))
        val dispatchVkey = req1?.get("vkey")?.primitiveStr().orEmpty()
        val exp = (req0?.get("expiration")?.primitiveInt() ?: 0).let { if (it <= 0) (req1?.get("expiration")?.primitiveInt() ?: 0) else it }
        return QqVkeyResponse(items, sip, dispatchSip, dispatchVkey, exp)
    }

    private fun strList(el: JsonElement?): List<String> = (el as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } } ?: emptyList()

    /**
     * 从 vkey 响应里按请求顺序挑选第一个有权限的结果（v2.2.2：跳过 .mflac/.mgg 加密容器）。
     * 返回 (命中的请求项, 可播直链)。全部无权限/全部加密返回 null。
     */
    fun pickFirstPlayable(reqs: List<QqProbeRequest>, resp: QqVkeyResponse): Pair<QqProbeRequest, String>? {
        // 优先顺序：调度中心 sip（更稳）→ req_0.sip → 兜底域名
        val orderedSips = (resp.dispatchSip + resp.sip).filter { it.startsWith("http") }.distinct().ifEmpty { listOf(QQ_FALLBACK_SIP) }
        for (r in reqs) {
            val name = r.filename.lowercase()
            val item = resp.items.firstOrNull { it.filename.lowercase() == name } ?: continue
            if (item.purl.isBlank()) continue
            if (isEncryptedName(item.filename) || isEncryptedName(item.purl)) continue
            val purl = item.purl.trimStart('/')
            val base = orderedSips.firstOrNull { s -> s.isNotBlank() } ?: QQ_FALLBACK_SIP
            val url = if (purl.startsWith("http")) purl else base.trimEnd('/') + "/" + purl
            return r to url
        }
        return null
    }

    /** 响应里是否存在「有 purl 但都是加密容器」的项（用于给出准确的错误原因） */
    fun hasOnlyEncrypted(resp: QqVkeyResponse): Boolean =
        resp.items.any { it.purl.isNotBlank() } && resp.items.filter { it.purl.isNotBlank() }.all { isEncryptedName(it.filename) || isEncryptedName(it.purl) }

    const val QQ_FALLBACK_SIP = "https://isure.stream.qqmusic.qq.com/"

    // ------------------------------------------------------------- 凭证

    /** 解析 musicu 登录/刷新响应（req.data 或 data）→ QqCredential；缺少 musicid/musickey 返回 null */
    fun parseCredential(root: JsonObject, fallbackLoginType: Int = 0, nowSec: Long = System.currentTimeMillis() / 1000): QqCredential? {
        val req = root["req"] as? JsonObject ?: root
        val d = (req["data"] as? JsonObject) ?: (root["data"] as? JsonObject) ?: return null
        val musicid = firstNonBlank(d["musicid"]?.primitiveStr(), d["str_musicid"]?.primitiveStr(), d["uin"]?.primitiveStr(), d["strMusicId"]?.primitiveStr()).orEmpty()
        val musickey = firstNonBlank(d["musickey"]?.primitiveStr(), d["musicKey"]?.primitiveStr()).orEmpty()
        if (musicid.isBlank() || musickey.isBlank()) return null
        val loginType = d["loginType"]?.primitiveInt()?.takeIf { it != 0 } ?: fallbackLoginType.takeIf { it != 0 }
            ?: (if (musickey.startsWith("W_X")) 1 else 2)
        return QqCredential(
            musicid = musicid, musickey = musickey,
            refreshKey = d["refresh_key"]?.primitiveStr().orEmpty(),
            refreshToken = d["refresh_token"]?.primitiveStr().orEmpty(),
            accessToken = d["access_token"]?.primitiveStr().orEmpty(),
            openid = d["openid"]?.primitiveStr().orEmpty(),
            unionid = d["unionid"]?.primitiveStr().orEmpty(),
            loginType = loginType,
            loginAt = d["musickeyCreateTime"]?.primitiveLong()?.takeIf { it > 0 } ?: nowSec,
            keyExpiresIn = d["keyExpiresIn"]?.primitiveLong() ?: 0L,
            expiredAt = d["expired_at"]?.primitiveLong() ?: 0L
        )
    }

    /** 登录/刷新响应里的业务码（req.code）：0 成功；1000/104400/104401 凭证失效 */
    fun loginResultCode(root: JsonObject): Int = ((root["req"] as? JsonObject)?.get("code")?.primitiveInt()) ?: (root["code"]?.primitiveInt() ?: 0)

    /**
     * 解析浏览器 Cookie 文本 → QqCredential（loginType = 0）。
     * 支持 `k=v; k2=v2`、带换行、带 `Cookie:` 前缀。识别 uin/p_uin/wxuin/qqmusic_uin/musicid 与 qqmusic_key/qm_keyst/musickey/p_skey/skey。
     */
    fun parseCookie(text: String): QqCredential? {
        val cleaned = text.trim().removePrefix("Cookie:").removePrefix("cookie:").replace("\r", ";").replace("\n", ";")
        val map = HashMap<String, String>()
        for (part in cleaned.split(';')) {
            val p = part.trim()
            val i = p.indexOf('=')
            if (i <= 0) continue
            var k = p.substring(0, i).trim().lowercase()
            if (k.startsWith("$")) k = k.removePrefix("$")
            val v = p.substring(i + 1).trim().trim('"')
            if (v.isNotEmpty()) map[k] = v
        }
        fun pick(vararg keys: String): String = keys.firstNotNullOfOrNull { map[it]?.takeIf { v -> v.isNotBlank() } }.orEmpty()
        var uin = pick("uin", "p_uin", "qqmusic_uin", "wxuin", "musicid", "str_musicid")
        if (uin.startsWith("o") && uin.length > 1 && uin.substring(1).all { it.isDigit() }) uin = uin.substring(1)
        if (uin.isBlank() || uin == "0") {
            // 尝试从 qqmusic_key 推断？无 uin 无法请求，直接失败
            return null
        }
        val key = pick("qqmusic_key", "qm_keyst", "musickey", "p_skey", "skey")
        if (key.isBlank()) return null
        // v2.0.5：「导出 Cookie」会额外带上刷新凭据与登录元信息；普通浏览器 Cookie 没有这些字段时按手动导入处理
        fun pickLong(vararg keys: String): Long = pick(*keys).toLongOrNull() ?: 0L
        val refreshKey = pick("refresh_key", "wx_refresh_key")
        val refreshToken = pick("refresh_token", "wx_refresh_token")
        val accessToken = pick("access_token", "wx_access_token")
        val openid = pick("openid", "wx_openid")
        val unionid = pick("unionid", "wx_unionid")
        val loginType = pick("login_type", "wx_login_type").toIntOrNull() ?: 0
        val loginAt = pickLong("login_at", "wx_login_at")
        val keyExpiresIn = pickLong("key_expires_in", "wx_key_expires_in")
        val expiredAt = pickLong("expired_at", "wx_expired_at")
        return QqCredential(
            musicid = uin, musickey = key,
            refreshKey = refreshKey, refreshToken = refreshToken, accessToken = accessToken,
            openid = openid, unionid = unionid,
            loginType = loginType,
            loginAt = loginAt.takeIf { it > 0 } ?: (System.currentTimeMillis() / 1000),
            keyExpiresIn = keyExpiresIn, expiredAt = expiredAt
        )
    }

    /**
     * v2.0.5：导出「可直接导入」的 Cookie 文本（自包含，含可刷新凭据的字段）。
     * 与 [parseCookie] 严格往返：exportCookie(c) → parseCookie(...) 得到同一份凭据（nickname/vipText 除外）。
     * 格式沿用 y.qq.com Cookie 的 `k=v; k2=v2`，额外带 refresh_key/refresh_token/access_token/openid/unionid/login_type/login_at/key_expires_in/expired_at。
     * 注意：这是明文凭据，UI 只在用户主动展开时显示并提示不要转发；不做任何日志输出。
     */
    fun exportCookie(c: QqCredential): String {
        val sb = StringBuilder()
        fun kv(k: String, v: String) {
            if (v.isBlank()) return
            if (sb.isNotEmpty()) sb.append("; ")
            sb.append(k).append('=').append(v)
        }
        kv("uin", c.musicid)
        kv("qqmusic_uin", c.musicid)
        kv("musicid", c.musicid)
        kv("qqmusic_key", c.musickey)
        kv("qm_keyst", c.musickey)
        kv("refresh_key", c.refreshKey)
        kv("refresh_token", c.refreshToken)
        kv("access_token", c.accessToken)
        kv("openid", c.openid)
        kv("unionid", c.unionid)
        if (c.loginType > 0) kv("login_type", c.loginType.toString())
        if (c.loginAt > 0) kv("login_at", c.loginAt.toString())
        if (c.keyExpiresIn > 0) kv("key_expires_in", c.keyExpiresIn.toString())
        if (c.expiredAt > 0) kv("expired_at", c.expiredAt.toString())
        return sb.toString()
    }

    /** 解析 GetLoginUserInfo 响应：code==0 视为登录态有效；尽量带出昵称/VIP 文案 */
    fun parseUserInfo(root: JsonObject): Triple<Boolean, String, String> {
        val req = root["req"] as? JsonObject ?: return Triple(false, "", "")
        val code = req["code"]?.primitiveInt() ?: -1
        val d = req["data"] as? JsonObject
        if (code != 0) return Triple(false, "", "")
        val nick = firstNonBlank(d?.get("nick")?.primitiveStr(), d?.get("nickname")?.primitiveStr(), d?.get("name")?.primitiveStr()).orEmpty()
        // VIP 信息字段名可能随版本变化，尽量提取
        val vip = firstNonBlank(
            d?.get("vipname")?.primitiveStr(), (d?.get("vipInfo") as? JsonObject)?.get("vipName")?.primitiveStr(),
            d?.get("vipName")?.primitiveStr(), d?.get("greyIconUrl")?.primitiveStr().let { null }
        ).orEmpty()
        return Triple(true, nick, vip)
    }

    private fun firstNonBlank(vararg v: String?): String? = v.firstOrNull { !it.isNullOrBlank() }

    private fun JsonElement?.primitiveStr(): String? = when (this) {
        is JsonPrimitive -> contentOrNull
        else -> null
    }

    private fun JsonElement?.primitiveInt(): Int? = when (this) {
        is JsonPrimitive -> contentOrNull?.let { it.toDoubleOrNull()?.toInt() ?: it.toIntOrNull() }
        else -> null
    }

    private fun JsonElement?.primitiveLong(): Long? = when (this) {
        is JsonPrimitive -> contentOrNull?.let { it.toDoubleOrNull()?.toLong() ?: it.toLongOrNull() }
        else -> null
    }
}
