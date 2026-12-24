package com.wxmusic.app.data

import com.wxmusic.app.core.ApiCodec
import com.wxmusic.app.core.ApiException
import com.wxmusic.app.core.Quality
import com.wxmusic.app.core.ResolvedUrl
import com.wxmusic.app.core.Song
import com.wxmusic.app.core.SourceResponse
import com.wxmusic.app.core.Text
import com.wxmusic.app.core.UrlCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * 万象数据 API 客户端（纯客户端直连 https://api.vsaa.cn，不经过任何自建服务器）。
 * 接口：GET /api/music/{ep}/index.php?key=KEY&action=...
 */
class ApiClient(private val baseUrl: String = DEFAULT_BASE) {

    companion object {
        const val DEFAULT_BASE = "https://api.vsaa.cn/api/music/"
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
    }

    @Volatile var apiKey: String = ""

    // 共享全局 OkHttp 连接池（见 Http.kt），仅覆盖 API 短超时
    private val http: OkHttpClient = Http.forApi()

    private fun url(ep: String, params: List<Pair<String, String>>): String {
        val sb = StringBuilder(baseUrl)
        if (!sb.endsWith("/")) sb.append('/')
        sb.append(ep).append("/index.php?key=").append(UrlCodec.encode(apiKey.trim()))
        for ((k, v) in params) sb.append('&').append(k).append('=').append(UrlCodec.encode(v))
        return sb.toString()
    }

    private fun friendlyIO(e: Throwable): ApiException {
        val m = when (e) {
            is UnknownHostException -> "网络不可用：无法连接服务器，请检查网络后重试"
            is SocketTimeoutException -> "请求超时：服务器响应较慢，请稍后重试"
            is ConnectException -> "连接失败：无法连接万象数据服务器，请检查网络"
            is IOException -> "网络异常：${e.message ?: e.javaClass.simpleName}"
            else -> "请求失败：${e.message ?: e.javaClass.simpleName}"
        }
        return ApiException(null, m, false, false, true, e)
    }

    private fun getJson(ep: String, params: List<Pair<String, String>>): JsonObject {
        // 非鉴权/非 4xx 的瞬时网络错误（超时/连接中断）自动短重试 1 次，避免一次抖动就失败
        try {
            return getJsonOnce(ep, params)
        } catch (e: ApiException) {
            if (e.isAuth || e.errcode == 11001 || e.errcode == 11002 || (e.errcode != null && e.errcode in 400..499) || !e.retryable) throw e
            return getJsonOnce(ep, params)
        }
    }

    private fun getJsonOnce(ep: String, params: List<Pair<String, String>>): JsonObject {
        if (apiKey.isBlank()) throw ApiException(11002, "尚未填写万象数据 API Key，请到「设置」中填写", isAuth = true, retryable = false)
        val req = Request.Builder().url(url(ep, params)).header("User-Agent", UA).header("Accept", "application/json").get().build()
        val body: String
        try {
            http.newCall(req).execute().use { r ->
                body = r.body?.string() ?: ""
                if (!r.isSuccessful) {
                    val parsed = runCatching { ApiCodec.parseObject(body) }.getOrNull()
                    val msg = parsed?.get("msg")?.let { ApiCodec.run { it.primitiveStr() } }
                    val errcode = parsed?.get("errcode")?.let { ApiCodec.run { it.primitiveInt() } }
                    throw ApiException(errcode ?: r.code, msg?.takeIf { it.isNotBlank() } ?: "服务器返回 HTTP ${r.code}", isAuth = r.code == 401 || r.code == 403)
                }
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            throw friendlyIO(e)
        }
        return ApiCodec.checkError(ApiCodec.parseObject(body))
    }

    // ------------------------------------------------------------------ search

    /** 搜索一个平台的一页结果 */
    suspend fun search(source: String, keyword: String, page: Int = 1): List<Song> = withContext(Dispatchers.IO) {
        val obj = getJson(source, listOf("action" to "search", "keyword" to keyword, "page" to page.toString()))
        ApiCodec.parseSearch(source, obj)
    }

    // ---------------------------------------------------------------- resolve

    /**
     * 解析播放地址（万象 API 来源；不含 QQ 账号音源）：
     * - 请求链 = QualityPlan.plan(偏好, 该歌声明可用音质, 来源)：只对真实可用档位按降级链请求，不白花积分
     *   （酷狗声明的 hires 是其最高真无损 FLAC，选「母带 / FLAC」都会先请求 hires；酷我母带/全景声走酷我旧接口；B 站只走 320k/128k）
     * - 酷我 臻品母带/全景声：旧接口 nmobi.kuwo.cn 返回加密 url + ekey（免费、不耗万象积分）；海外出口 407 地区限制 / 无密钥时
     *   给出明确原因并熔断 10–30 分钟，直接降级明文 FLAC（继续走万象，不阻塞）
     * - 回应里的 quality 不可信：拿首个 URL 的前 2KB（Range 0-2047，只对未带 ext/size 的来源探测）按魔数判断真实格式，
     *   并据此校正实际音质（咪咕声称 SQ 的假档、网易云 hires=flac、酷狗 master 回退 mp3、汽水 m4a 等）；探测失败时不改写声称的音质
     * - 结果附带 requestedQuality / note（降级原因提示）
     */
    suspend fun resolve(source: String, id: String, preferredQuality: String, availableQualities: List<String> = emptyList(), kuwoLinks: KuwoLinkCache? = null, force: Boolean = false, ekeyMaxAgeMs: Long = 200_000L): ResolvedUrl = withContext(Dispatchers.IO) {
        var lastErr: ApiException? = null
        val requested = preferredQuality.lowercase()
        val chain = planChain(source, preferredQuality, availableQualities)
        var encryptFallbackNote: String? = null
        var rawFallback: String = ""
        val isKuwo = source == com.wxmusic.app.core.Src.KUWO
        for (q in chain) {
            try {
                if (isKuwo && (q == Quality.MASTER || q == "atmos" || q == "atmos_plus")) {
                    // 酷我 臻品母带 / 全景声：旧接口（免费、直连）返回加密 url + ekey；CDN 必须用旧接口返回的地址
                    // v2.2.14：force 时强制重取 ekey 并清熔断；否则 ekey 最长复用 ekeyMaxAgeMs（酷我 20 分钟）
                    var res = kuwoLinks?.request(id, q, force = force, maxAgeMs = ekeyMaxAgeMs)
                    // 上游返回「会员到期/没会员」类文案（多为链接/ekey 过期）→ 已失效缓存 + 重置熔断 + 强制重试一次
                    if (res != null && res.link == null && (com.wxmusic.app.core.CacheFreshness.isVipExpiredMessage(res.reason) || res.fail == KuwoFail.ERROR)) {

                        res = kuwoLinks?.request(id, q, force = true, maxAgeMs = ekeyMaxAgeMs)
                    }
                    val link = res?.link
                    if (link != null) {
                        val size = probeSize(link.url)
                        val label = if (q == Quality.MASTER) "臻品母带" else "全景声"
                        return@withContext ResolvedUrl(
                            url = link.url, quality = q, type = "mflac", size = size, ext = "mflac",
                            encryption = "qmc", ekey = link.ekey, requestedQuality = requested, realFormat = "qmc-flac",
                            note = "$label（QMC 加密，已实时解密为 FLAC 播放）"
                        )
                    }
                    // 失败：记录明确原因（地区限制 / 未取到密钥），降级继续走明文 FLAC
                    rawFallback = res?.reason.orEmpty()
                    encryptFallbackNote = res?.reason?.takeIf { it.isNotBlank() } ?: "未取到${if (q == Quality.MASTER) "母带" else "全景声"}解密密钥，已降级为 FLAC"
                    continue
                }
                val obj = getJson(source, listOf("action" to "musicSource", "id" to id, "quality" to q))
                val sr: SourceResponse = ApiCodec.parseSource(obj, q)
                if (sr.url.isBlank()) {
                    // v2.2.14：上游「会员到期/无权限」类文案不透出，统一友好提示
                    val em = sr.error.ifBlank { "该音质暂无可用地址" }
                    lastErr = ApiException(null, if (com.wxmusic.app.core.CacheFreshness.isVipExpiredMessage(em)) com.wxmusic.app.core.CacheFreshness.friendlyExpiredMessage() else em)
                    continue
                }
                var quality = sr.quality.ifBlank { q }
                var errType = sr.type.ifBlank { sr.qualityRaw }
                // 扩展名初判：响应自带 ext（酷狗）> 文件名/URL 后缀 > type/quality 推断
                var ext = when {
                    sr.ext.isNotBlank() && sr.ext != "mflac" && sr.ext != "mgg" -> sr.ext
                    else -> Text.guessExt(sr.filename.ifBlank { sr.url }, if (errType.isNotBlank()) errType else sr.qualityRaw, quality)
                }
                // 万象 API 的 kuwo 加密档兜底（没有 ekey 时绝不把 .mflac 交给播放器；只对酷我母带/全景声判定，酷狗 master 实为 mp3）
                val urlPath = sr.url.substringBefore('?').lowercase()
                val declaresEncrypted = urlPath.endsWith(".mflac") || urlPath.endsWith(".mgg") || sr.ext == "mflac" || sr.ext == "mgg"
                if (declaresEncrypted || (isKuwo && (q == Quality.MASTER || q == "atmos") && sr.ext.isBlank())) {
                    lastErr = ApiException(null, "该音质为加密格式且缺少解密密钥")
                    continue
                }
                // 真实格式嗅探：只对「响应没给 ext 且没给 size」的来源做（咪咕/网易云/汽水/酷我/B站），减少首播延迟；
                // 酷狗响应已带 ext/size（hires→flac 55MB），直接信任 ext，不再多一次 Range 请求
                val needSniff = sr.size <= 0L && sr.ext.isBlank() && sr.type.isBlank()
                val head = if (needSniff) probeHead(sr.url) else null
                val realFmt = if (head != null) ApiCodec.sniffFormat(head) else ""
                if (realFmt.isNotBlank()) {
                    val corrected = ApiCodec.correctQuality(quality, realFmt, sr.size)
                    val ext2 = ApiCodec.extOfFormat(realFmt)
                    if (quality != corrected) {
                        quality = corrected
                        if (ext2.isNotBlank()) ext = ext2
                        errType = realFmt
                    } else if (ext2.isNotBlank() && (ext.isBlank() || ext == "mp3" || ext == "mflac")) {
                        // 扩展名与实际一致化（例如网易云 hires 实为 FLAC、汽水 320k 实为 m4a）
                        ext = ext2
                    }
                } else if (ext == "m4s" || ext == "mp4") {
                    ext = "m4a"
                }
                // 实际格式明显低于请求档位（如携带 size 的响应里 flac 请求回了 mp3 容器）→ 按大小再校正一次
                if (realFmt.isBlank() && sr.size in 1..2_500_000 && (ext == "mp3" || sr.ext == "mp3") && Quality.isLossless(quality) && q != "master" && q != "atmos") {
                    quality = "128k"
                }
                val note = when {
                    rawFallback.isNotBlank() && com.wxmusic.app.core.CacheFreshness.isVipExpiredMessage(rawFallback) ->
                        com.wxmusic.app.core.CacheFreshness.friendlyExpiredMessage()
                    encryptFallbackNote != null -> encryptFallbackNote
                    quality != requested && QualityRole.isDowngrade(requested, quality) -> "当前来源不提供 ${Quality.badge(requested)}（或需会员），已自动降级为 ${Quality.badge(quality)}"
                    else -> ""
                }
                return@withContext ResolvedUrl(
                    url = sr.url, quality = quality, type = errType, size = sr.size, bitrate = sr.bitrate, ext = ext,
                    requestedQuality = requested, realFormat = realFmt.ifBlank { quality }, note = note
                )
            } catch (e: ApiException) {
                lastErr = e
                if (e.isAuth) throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastErr = friendlyIO(e)
            }
        }
        throw lastErr ?: ApiException(null, "无法获取播放地址")
    }

    /** 实际请求顺序：QualityPlan.plan（偏好音质对应的降级链 ∩ 该歌声明的真实可用音质；声明为空时按偏好链） */
    internal fun planChain(source: String, preferred: String, available: List<String>): List<String> =
        com.wxmusic.app.core.QualityPlan.plan(preferred, available, source)

    /** 读取文件前 2048 字节用于魔数判断（只花极小流量，复用连接池）；失败返回 null（失败时不改写音质） */
    private fun probeHead(url: String): ByteArray? {
        try {
            val req = Request.Builder().url(url).header("User-Agent", UA).header("Range", "bytes=0-2047")
                .apply { refererFor(url)?.let { header("Referer", it) } }
                .build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return null
                val body = r.body ?: return null
                val buf = ByteArray(2048)
                var n = 0
                val ins = body.byteStream()
                while (n < buf.size) {
                    val k = ins.read(buf, n, buf.size - n)
                    if (k < 0) break
                    n += k
                }
                return if (n >= 12) buf.copyOf(n) else null
            }
        } catch (e: Exception) {
            return null
        }
    }

    private fun refererFor(url: String): String? = MediaReferer.forUrl(url)

    private fun probeSize(url: String): Long {
        try {
            val req = Request.Builder().url(url).header("User-Agent", UA).header("Range", "bytes=0-0").build()
            http.newCall(req).execute().use { r ->
                val cr = r.header("Content-Range")
                if (cr != null) {
                    val total = cr.substringAfterLast('/').toLongOrNull()
                    if (total != null && total > 0) return total
                }
                return r.header("Content-Length")?.toLongOrNull() ?: 0L
            }
        } catch (e: Exception) {
            return 0L
        }
    }

    // ------------------------------------------------------------------ discover（专辑 / 歌单 / 歌手 / 榜单）

    suspend fun searchCollections(source: String, keyword: String, type: String, page: Int = 1): List<com.wxmusic.app.core.CollectionCard> = withContext(Dispatchers.IO) {
        val obj = getJson(source, listOf("action" to "search", "keyword" to keyword, "type" to type, "page" to page.toString()))
        com.wxmusic.app.core.DiscoverCodec.parseCollectionSearch(source, obj, type)
    }

    suspend fun searchArtists(source: String, keyword: String, page: Int = 1): List<com.wxmusic.app.core.ArtistCard> = withContext(Dispatchers.IO) {
        val obj = getJson(source, listOf("action" to "search", "keyword" to keyword, "type" to "artist", "page" to page.toString()))
        com.wxmusic.app.core.DiscoverCodec.parseArtistSearch(source, obj)
    }

    suspend fun collectionDetail(source: String, kind: com.wxmusic.app.core.DetailKind, id: String, fallback: com.wxmusic.app.core.CollectionCard, page: Int = 1): com.wxmusic.app.core.CollectionDetail = withContext(Dispatchers.IO) {
        val params = ArrayList<Pair<String, String>>()
        params += "action" to kind.action
        params += "id" to id
        if (kind == com.wxmusic.app.core.DetailKind.ARTIST) params += "page" to page.toString()
        val obj = getJson(source, params)
        if (kind == com.wxmusic.app.core.DetailKind.ARTIST) com.wxmusic.app.core.DiscoverCodec.parseArtistWorks(source, obj, com.wxmusic.app.core.ArtistCard(id = fallback.id, name = fallback.title, avatar = fallback.artwork, worksNum = fallback.worksNum, source = source), page)
        else com.wxmusic.app.core.DiscoverCodec.parseDetail(source, kind, obj, fallback)
    }

    suspend fun topLists(source: String): List<com.wxmusic.app.core.TopListGroup> = withContext(Dispatchers.IO) {
        com.wxmusic.app.core.DiscoverCodec.parseTopLists(source, getRawElement(source, listOf("action" to "topLists")))
    }

    /** topLists 顶层可能是数组（不是 JSON 对象）：单独取原始 JSON 元素 */
    private fun getRawElement(ep: String, params: List<Pair<String, String>>): kotlinx.serialization.json.JsonElement {
        if (apiKey.isBlank()) throw ApiException(11002, "尚未填写万象数据 API Key，请到「设置」中填写", isAuth = true, retryable = false)
        val req = Request.Builder().url(url(ep, params)).header("User-Agent", UA).header("Accept", "application/json").get().build()
        val body: String
        try {
            http.newCall(req).execute().use { r ->
                body = r.body?.string() ?: ""
                if (!r.isSuccessful) throw ApiException(r.code, "服务器返回 HTTP ${r.code}", isAuth = r.code == 401 || r.code == 403)
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw friendlyIO(e)
        }
        val el = runCatching { ApiCodec.json.parseToJsonElement(body) }.getOrNull() ?: throw ApiException(null, "上游返回异常：${body.take(60)}")
        return when (el) {
            is kotlinx.serialization.json.JsonArray -> el
            is JsonObject -> ApiCodec.checkError(el)
            else -> throw ApiException(null, "上游返回异常：不是 JSON")
        }
    }

    suspend fun topListDetail(source: String, id: String, fallback: com.wxmusic.app.core.CollectionCard): com.wxmusic.app.core.CollectionDetail = withContext(Dispatchers.IO) {
        val obj = getJson(source, listOf("action" to "topListDetail", "id" to id))
        com.wxmusic.app.core.DiscoverCodec.parseTopDetail(source, obj, fallback)
    }

    // ------------------------------------------------------------------ lyric

    suspend fun lyric(source: String, id: String): String = withContext(Dispatchers.IO) {
        val obj = getJson(source, listOf("action" to "lyric", "id" to id))
        ApiCodec.parseLyric(obj)
    }
}

/** 音质档位关系工具：判断是否降级、给出等级序 */
object QualityRole {
    private fun rank(q: String): Int = when (q.lowercase()) {
        "master" -> 6; "atmos_plus", "atmos" -> 5; "flac", "hires" -> 4; "ogg640" -> 3; "320k", "192k" -> 2; "m4a", "mp3" -> 1; "128k", "96k", "ogg" -> 0; else -> 1
    }

    /** requested 相对 resolved 是否属于降级（resolved 低于 requested） */
    fun isDowngrade(requested: String, resolved: String): Boolean = rank(resolved) < rank(requested)
}
