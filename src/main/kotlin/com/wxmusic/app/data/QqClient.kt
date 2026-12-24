package com.wxmusic.app.data

import com.wxmusic.app.core.ApiCodec
import com.wxmusic.app.core.ApiException
import com.wxmusic.app.core.QqCodec
import com.wxmusic.app.core.QqCredential
import com.wxmusic.app.core.QqProbe
import com.wxmusic.app.core.QqVkeyResponse
import com.wxmusic.app.core.ResolvedUrl
import com.wxmusic.app.core.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** QQ 音乐（官方账号音源）直连客户端：搜索 / 取 vkey / 歌词 / 登录态校验，全部手机直连腾讯接口 */
class QqClient(
    private val client: OkHttpClient = Http.forQq()
) {
    companion object {
        const val MUSICU = "https://u.y.qq.com/cgi-bin/musicu.fcg"
        const val MUSICS = "https://u.y.qq.com/cgi-bin/musics.fcg"
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        /** 搜索无需登录；此处 uin 固定为 0 */
        private val WEB_COMM = linkedMapOf(
            "ct" to 24, "cv" to 4747474, "platform" to "yqq.json", "uin" to "0", "format" to "json",
            "g_tk_new_20200303" to 5381, "g_tk" to 5381, "inCharset" to "utf-8", "outCharset" to "utf-8", "notice" to 0, "needNewCode" to 1
        )
    }

    private fun ioErr(e: Throwable): ApiException {
        val m = when (e) {
            is UnknownHostException -> "网络不可用：无法连接 QQ 音乐服务器，请检查网络"
            is SocketTimeoutException -> "请求超时：QQ 音乐服务器响应较慢"
            is ConnectException -> "连接失败：无法连接 QQ 音乐服务器"
            is IOException -> "网络异常：${e.message ?: e.javaClass.simpleName}"
            else -> "请求失败：${e.message ?: e.javaClass.simpleName}"
        }
        return ApiException(null, m, isAuth = false, retryable = true, cause2 = e)
    }

    private fun execute(req: Request): String {
        try {
            client.newCall(req).execute().use { r ->
                val body = r.body?.string() ?: ""
                if (!r.isSuccessful) throw ApiException(r.code, "QQ 音乐返回 HTTP ${r.code}")
                return body
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            throw ioErr(e)
        }
    }

    private fun postMusicu(payload: JsonObject, cookie: String? = null, referer: String = "https://y.qq.com/"): JsonObject {
        val rb = Request.Builder().url(MUSICU).header("User-Agent", UA).header("Referer", referer)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
        if (!cookie.isNullOrBlank()) rb.header("Cookie", cookie)
        val body = execute(rb.build())
        return ApiCodec.parseObject(body)
    }

    /** v2.2.2：musics.fcg 带 zzc 签名的 POST（签名对 body 原文计算；失败时上层回退不带签名的 postMusicu） */
    private fun postSigned(payload: JsonObject, cookie: String? = null, referer: String = "https://y.qq.com/"): JsonObject {
        val raw = payload.toString()
        val sign = com.wxmusic.app.core.QqSign.zzc(raw)
        if (sign.isBlank()) return postMusicu(payload, cookie, referer)
        val url = "$MUSICS?_=${System.currentTimeMillis()}&sign=$sign"
        val rb = Request.Builder().url(url).header("User-Agent", UA).header("Referer", referer)
            .post(raw.toRequestBody(JSON_MEDIA))
        if (!cookie.isNullOrBlank()) rb.header("Cookie", cookie)
        return ApiCodec.parseObject(execute(rb.build()))
    }

    /** 先签名（musics.fcg）→ 失败回退不带签名（musicu.fcg）；都失败抛最后一次异常 */
    private fun postWithFallback(payload: JsonObject, cookie: String? = null, referer: String = "https://y.qq.com/", useSign: Boolean = true): JsonObject {
        if (!useSign) return postMusicu(payload, cookie, referer)
        return try {
            val r = postSigned(payload, cookie, referer)
            val code = ((r["req_0"] as? JsonObject)?.get("code") as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
            val topCode = (r["code"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
            if (code != 0 || topCode != 0) throw ApiException(code.takeIf { it != 0 } ?: topCode, "签名通道返回 code=$code")
            r
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            postMusicu(payload, cookie, referer)
        }
    }

    // ------------------------------------------------------------ 搜索备用池（v2.2.2）

    /** 搜索接口健康度/顺序（内存）：desktop 优先 → client_search_cp → search_cp → smartbox 兜底 */
    val searchPool = com.wxmusic.app.core.QqSearchPool()

    /**
     * 搜索一页（page 从 1 开始），走备用池：健康度优先 + 顺序回退。
     * 每个接口失败/空/非 0 都记入健康度（连续 2 次冷却 10 分钟），成功则提为首选；
     * 全部失败抛出可行动错误（含每个接口的失败原因摘要），不静默空列表。
     * 翻页：desktop 用 page_num、client_search_cp / search_cp 用 p，同一 page 语义通用。
     */
    suspend fun search(keyword: String, page: Int = 1, pageStart: JsonObject? = null, cred: QqCredential? = null): JsonObject = withContext(Dispatchers.IO) {
        if (cred == null || !cred.isValid) {
            throw ApiException(null, "QQ 音乐搜索需要登录：请到「设置 → QQ 音乐账号」扫码或粘贴 Cookie 登录", isAuth = true, retryable = false)
        }
        val errors = ArrayList<String>()
        var last: Throwable? = null
        for (ep in searchPool.order()) {
            try {
                val root: JsonObject = when (ep) {
                    com.wxmusic.app.core.QqEndpoint.DESKTOP -> desktopSearch(keyword, page, cred)
                    com.wxmusic.app.core.QqEndpoint.CLIENT_SEARCH -> com.wxmusic.app.core.QqSearchCodec.normalizeClientSearch(getJson(clientSearchUrl(keyword, page), "https://y.qq.com/portal/search.html"))
                    com.wxmusic.app.core.QqEndpoint.SEARCH_CP -> com.wxmusic.app.core.QqSearchCodec.normalizeSearchCp(getJson(searchCpUrl(keyword, page)))
                    com.wxmusic.app.core.QqEndpoint.SMARTBOX -> com.wxmusic.app.core.QqSearchCodec.normalizeSmartbox(searchSmartboxBlocking(keyword), keyword)
                    else -> continue
                }
                val pg = QqCodec.parseSearch(root, page)
                if (pg.songs.isEmpty()) {
                    searchPool.markFail(ep)
                    errors += "${com.wxmusic.app.core.QqEndpoint.label(ep)}：无结果"
                    continue
                }
                searchPool.markOk(ep)
                return@withContext root
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                searchPool.markFail(ep)
                errors += "${com.wxmusic.app.core.QqEndpoint.label(ep)}：${(e as? ApiException)?.msg ?: e.message ?: e.javaClass.simpleName}"
                last = e
            }
        }
        val summary = errors.joinToString("；")
        throw ApiException(null, "QQ 音乐搜索暂时不可用（已尝试 ${errors.size} 个接口）：$summary", retryable = true, cause2 = last)
    }

    /** 主接口：music.search.SearchCgiService / DoSearchForQQMusicDesktop（需登录 Cookie；v2.2.2 起先签名 musics.fcg 再回退 musicu.fcg） */
    private suspend fun desktopSearch(keyword: String, page: Int, cred: QqCredential): JsonObject =
        searchTyped(keyword, page, 0, cred)

    /**
     * v2.2.17：分段搜索（官方 desktop 接口）
     * search_type = 0 单曲 / 1 歌手 / 2 专辑 / 3 歌单（songlist）。
     * 之前误以为「QQ 已关闭歌单关键词搜索」而只扫歌单广场前 60 条做本地匹配，导致「粤语金曲/刘德华/周杰伦」等几乎什么都搜不到；
     * 实测该接口在登录态下 songlist/album/singer 都正常返回（匿名 uin=0 返回空列表）。
     */
    private suspend fun searchTyped(keyword: String, page: Int, type: Int, cred: QqCredential, pageSize: Int = 20): JsonObject {
        val uin = cred.musicid.takeIf { it.isNotBlank() } ?: "0"
        val payload = buildJsonObject {
            put("comm", buildJsonObject {
                put("ct", "19"); put("cv", "1859"); put("uin", uin); put("format", "json")
            })
            putJsonObject("req_0") {
                put("module", "music.search.SearchCgiService")
                put("method", "DoSearchForQQMusicDesktop")
                put("param", buildJsonObject {
                    put("num_per_page", pageSize.toString())
                    put("page_num", page)
                    put("query", keyword)
                    put("search_type", type)
                })
            }
        }
        return postWithFallback(payload, cookie = cred.cookieHeader())
    }

    /** 歌单关键词搜索（登录态；返回 desktop 原始 root，交给 QqDiscoverCodec.sheetsFromSearch 解析） */
    suspend fun searchSheets(keyword: String, page: Int, cred: QqCredential): JsonObject = withContext(Dispatchers.IO) {
        searchTyped(keyword, page, 3, cred, pageSize = 30)
    }

    /** 专辑关键词搜索（登录态） */
    suspend fun searchAlbums(keyword: String, page: Int, cred: QqCredential): JsonObject = withContext(Dispatchers.IO) {
        searchTyped(keyword, page, 2, cred, pageSize = 30)
    }

    /** 歌手关键词搜索（登录态） */
    suspend fun searchSingers(keyword: String, page: Int, cred: QqCredential): JsonObject = withContext(Dispatchers.IO) {
        searchTyped(keyword, page, 1, cred, pageSize = 30)
    }

    private fun clientSearchUrl(keyword: String, page: Int): String =
        "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?w=${com.wxmusic.app.core.UrlCodec.encode(keyword)}&format=json&n=20&p=$page&cr=1&new_json=1"

    private fun searchCpUrl(keyword: String, page: Int): String =
        "https://c.y.qq.com/soso/fcgi-bin/search_cp?w=${com.wxmusic.app.core.UrlCodec.encode(keyword)}&format=json&n=20&p=$page"

    /** smartbox 阻塞版（备用池在 IO 协程里按顺序调用） */
    private suspend fun searchSmartboxBlocking(keyword: String): JsonObject {
        val url = "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?_=${System.currentTimeMillis()}&key=${com.wxmusic.app.core.UrlCodec.encode(keyword)}&format=json&inCharset=utf-8&outCharset=utf-8&notice=0&platform=yqq&needNewCode=0"
        return getJson(url)
    }

    // ------------------------------------------------------------ vkey（需登录态；无登录态也能探测：全部返回 104003）

    /**
     * 一次请求探测整条音质链：按顺序给出 filename 数组，返回每项 purl/result。
     * 凭据为空时以 uin=0 匿名请求（所有项 104003，可据此给出「未登录」提示）。
     */
    suspend fun getVkey(mid: String, mediaMid: String, chain: List<QqProbe>, cred: QqCredential?): QqVkeyResponse = withContext(Dispatchers.IO) {
        val guid = Random.nextLong(100_000_000L, 999_999_999L).toString()
        val uin = cred?.musicid?.takeIf { it.isNotBlank() } ?: "0"
        val reqs = QqCodec.buildRequests(chain, mid, mediaMid)
        val payload = buildJsonObject {
            put("comm", buildJsonObject {
                put("uin", uin); put("format", "json"); put("ct", 24); put("cv", 0); put("authst", cred?.musickey ?: "")
            })
            putJsonObject("req_0") {
                put("module", "music.vkey.GetVkey"); put("method", "UrlGetVkey")
                put("param", buildJsonObject {
                    put("guid", guid)
                    put("songmid", buildJsonArray { repeat(reqs.size) { add(JsonPrimitive(mid)) } })
                    put("songtype", buildJsonArray { repeat(reqs.size) { add(JsonPrimitive(0)) } })
                    put("uin", uin)
                    put("loginflag", 1)
                    put("platform", "20")
                    put("filename", buildJsonArray { for (r in reqs) add(JsonPrimitive(r.filename)) })
                })
            }
            putJsonObject("req_1") {
                put("module", "music.audioCdnDispatch.cdnDispatch"); put("method", "GetCdnDispatch")
                put("param", buildJsonObject { put("guid", guid); put("uid", "0"); put("use_new_domain", 1); put("use_ipv6", 1) })
            }
        }
        val root = postWithFallback(payload, cookie = cred?.cookieHeader(), referer = "https://y.qq.com/")
        QqCodec.parseVkey(root)
    }

    // ------------------------------------------------------------ 专辑 / 歌单 / 歌手（v2.0.3，官方账号分段搜索适配；匿名可用）

    private fun getJson(url: String, referer: String = "https://y.qq.com/"): JsonObject {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Referer", referer).get().build()
        return ApiCodec.parseObject(execute(req))
    }

    /** smartbox 联想：返回专辑（2 张）与歌手（2 位）候选，动态转专辑/自由度最高的匿名接口 */
    suspend fun searchSmartbox(keyword: String): JsonObject = withContext(Dispatchers.IO) {
        getJson("https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?_=${System.currentTimeMillis()}&key=${com.wxmusic.app.core.UrlCodec.encode(keyword)}&format=json&inCharset=utf-8&outCharset=utf-8&notice=0&platform=yqq&needNewCode=0")
    }

    /** 专辑详情：req_0 = GetAlbumSongList（全部曲目），req_1 = GetAlbumDetail（名称/发行日期/简介/歌手） */
    suspend fun albumDetail(albumMid: String): JsonObject = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("comm", buildJsonObject { put("ct", 24); put("cv", 4747474); put("platform", "yqq.json"); put("uin", "0"); put("format", "json"); put("g_tk", 5381) })
            putJsonObject("req_0") {
                put("module", "music.musichallAlbum.AlbumSongList"); put("method", "GetAlbumSongList")
                put("param", buildJsonObject { put("albumMid", albumMid); put("begin", 0); put("num", 500); put("order", 2) })
            }
            putJsonObject("req_1") {
                put("module", "music.musichallAlbum.AlbumInfoServer"); put("method", "GetAlbumDetail")
                put("param", buildJsonObject { put("albumMid", albumMid) })
            }
        }
        postMusicu(payload)
    }

    /** 歌单广场（分类热门歌单，匿名可用；QQ 官方已关闭歌单关键词搜索，这里按名称在本地筛选） */
    suspend fun dissSquare(categoryId: Int = 10000000, sortId: Int = 5, sin: Int = 0, ein: Int = 60): JsonObject = withContext(Dispatchers.IO) {
        getJson("https://c.y.qq.com/splcloud/fcgi-bin/fcg_get_diss_by_tag.fcg?picmid=1&rnd=${System.currentTimeMillis() / 1000.0}&g_tk=5381&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0&categoryId=$categoryId&sortId=$sortId&sin=$sin&ein=$ein")
    }

    /** 歌单详情（uniform_get_Dissinfo，分页；disstid 为数字 id 字符串） */
    suspend fun dissInfo(disstid: String, page: Int = 1, pageSize: Int = 100): JsonObject = withContext(Dispatchers.IO) {
        val id = disstid.toLongOrNull() ?: 0L
        val payload = buildJsonObject {
            put("comm", buildJsonObject { put("ct", 24); put("cv", 4747474); put("platform", "yqq.json"); put("uin", "0"); put("format", "json"); put("g_tk", 5381) })
            putJsonObject("req_0") {
                put("module", "music.srfDissInfo.aiDissInfo"); put("method", "uniform_get_Dissinfo")
                put("param", buildJsonObject {
                    put("disstid", id)
                    put("disstid_list", buildJsonArray { add(JsonPrimitive(id)) })
                    put("onlysonglist", 0); put("userinfo", 1); put("tag", 1)
                    put("song_begin", ((page - 1).coerceAtLeast(0)) * pageSize)
                    put("song_num", pageSize)
                })
            }
        }
        postMusicu(payload)
    }

    // ------------------------------------------------------------ 歌词

    suspend fun lyric(mid: String): String = withContext(Dispatchers.IO) {
        try {
            val payload = buildJsonObject {
                put("comm", buildJsonObject { put("ct", 24); put("cv", 0); put("uin", "0"); put("format", "json") })
                putJsonObject("req") {
                    put("module", "music.musichallSong.PlayLyricInfo"); put("method", "GetPlayLyricInfo")
                    put("param", buildJsonObject {
                        put("songMid", mid); put("songID", 0); put("trans", 0); put("roma", 0); put("qrc", 0); put("type", 1); put("crypt", 0); put("lrc_t", 0)
                    })
                }
            }
            val root = postMusicu(payload)
            val lrc = ((root["req"] as? JsonObject)?.get("data") as? JsonObject)?.get("lyric")?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
            if (lrc.isBlank()) return@withContext ""
            // 上游 lyric 字段为 base64(LRC)；若已是明文（含 '['）则直接返回
            if (lrc.contains("[00:") || lrc.trimStart().startsWith("[")) return@withContext lrc
            runCatching { String(java.util.Base64.getMimeDecoder().decode(lrc), Charsets.UTF_8) }.getOrElse { "" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ""
        }
    }

    // ------------------------------------------------------------ 登录态校验

    /** GetLoginUserInfo：返回 (有效, 昵称, VIP 文案) */
    suspend fun checkLogin(cred: QqCredential): Triple<Boolean, String, String> = withContext(Dispatchers.IO) {
        try {
            val payload = buildJsonObject {
                put("comm", buildJsonObject { put("ct", 24); put("cv", 0); put("uin", cred.musicid); put("format", "json"); put("g_tk", QqCodec.gTk(cred.musickey)) })
                putJsonObject("req") {
                    put("module", "music.UserInfo.userInfoServer"); put("method", "GetLoginUserInfo")
                    put("param", buildJsonObject { put("uin", cred.musicid); put("tmeAppID", "qqmusic") })
                }
            }
            val root = postMusicu(payload, cookie = cred.cookieHeader())
            QqCodec.parseUserInfo(root)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Triple(false, "", "")
        }
    }

    /** 刷新凭证（music.login.LoginServer / Login，loginMode=2）；失败返回 null */
    suspend fun refresh(cred: QqCredential): QqCredential? = withContext(Dispatchers.IO) {
        try {
            val param = buildJsonObject {
                put("openid", cred.openid)
                put("access_token", cred.accessToken)
                put("refresh_token", cred.refreshToken)
                put("expired_in", cred.expiredAt)
                put("str_musicid", cred.musicid)
                put("musicid", cred.musicid.toLongOrNull() ?: 0L)
                put("musickey", cred.musickey)
                put("unionid", cred.unionid)
                put("refresh_key", cred.refreshKey)
                put("loginMode", 2)
            }
            val payload = buildJsonObject {
                put("comm", buildJsonObject { put("tmeLoginType", cred.loginType) })
                putJsonObject("req") { put("module", "music.login.LoginServer"); put("method", "Login"); put("param", param) }
            }
            val root = postMusicu(payload)
            if (QqCodec.loginResultCode(root) != 0) return@withContext null
            QqCodec.parseCredential(root, fallbackLoginType = cred.loginType)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** QQConnect 扫码拿到 code 之后换取凭证 */
    suspend fun loginByQqCode(code: String): QqCredential? = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("comm", buildJsonObject { put("tmeLoginType", 2) })
            putJsonObject("req") { put("module", "QQConnectLogin.LoginServer"); put("method", "QQLogin"); put("param", buildJsonObject { put("code", code) }) }
        }
        val root = postMusicu(payload)
        if (QqCodec.loginResultCode(root) != 0) null else QqCodec.parseCredential(root, fallbackLoginType = 2)
    }

    /** 微信扫码拿到 code 之后换取凭证 */
    suspend fun loginByWxCode(code: String): QqCredential? = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("comm", buildJsonObject { put("tmeLoginType", 1) })
            putJsonObject("req") { put("module", "music.login.LoginServer"); put("method", "Login"); put("param", buildJsonObject { put("code", code); put("strAppid", "wx48db31d50e334801") }) }
        }
        val root = postMusicu(payload)
        if (QqCodec.loginResultCode(root) != 0) null else QqCodec.parseCredential(root, fallbackLoginType = 1)
    }
}
