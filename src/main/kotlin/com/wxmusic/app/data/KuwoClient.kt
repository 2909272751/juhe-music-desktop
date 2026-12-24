package com.wxmusic.app.data

import com.wxmusic.app.core.ApiCodec
import com.wxmusic.app.core.ApiException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 酷我加密音质（臻品母带 / 全景声 .mflac）的取链结果 */
data class KuwoEncryptedLink(
    val url: String,
    val ekey: String,
    val format: String,   // mflac / mgg / mp3 ...
    val quality: String   // master / atmos_plus / atmos / ...
)

/** 取链失败原因（用于界面提示与短期熔断，不再每首歌重复失败请求） */
enum class KuwoFail { REGION, NO_EKEY, ERROR }

/** 取链结果：成功（link）或失败（fail + 用户可读原因） */
data class KuwoLinkResult(val link: KuwoEncryptedLink? = null, val fail: KuwoFail? = null, val reason: String = "")

/**
 * 酷我旧版取链接口（手机直连 nmobi.kuwo.cn，不经过万象、不耗万象积分）：
 * 万象 API 的 musicSource?quality=master 只返回加密 .mflac 的 url，没有解密所需的 ekey；
 * 该接口同样的音质档位会额外返回 ekey（DES 加密的 QMC rawKey），配合 QmcCrypto 即可实时解密出真·臻品母带 FLAC。
 * 支持档位（br 参数）：20900kmflac=臻品母带、20201kmflac=全景声 2.0、20501kmflac=全景声 5.1。
 * 实测（2026-12-22）：日本等海外出口 IP 会返回 code=407「This resource is not available in your region or country due to
 * copyright protection」；小米手机国内网络正常返回 code=200 + url(car-er.kuwo.cn/….mflac) + ekey(952)。
 * 失败时给出明确原因（地区限制 / 未取到密钥 / 网络错误），由 KuwoLinkCache 做 10 分钟短期熔断，直接降级明文 FLAC。
 */
class KuwoClient(
    private val client: OkHttpClient = KuwoClient.defaultHttp()
) {
    companion object {
        const val MOBI = "http://nmobi.kuwo.cn/mobi.s"
        const val MOBI_ALT = "http://mobi.kuwo.cn/mobi.s"
        const val SOURCE = "kwplayerhd_ar_6.6.6.6_tianbao_T1A_qirui.apk"
        const val UA = "okhttp/4.9.0"
        /** 单曲级 NO_EKEY 负缓存时长（v2.2.14：10 分钟 → 2 分钟，久退回来不再被旧负缓存挡住） */
        const val FAIL_HOLD_MS = 2 * 60_000L
        /** 接口异常/不可达的全局熔断时长（v2.2.14：10 分钟 → 5 分钟） */
        const val ERROR_HOLD_MS = 5 * 60_000L
        /** 地区限制（407）熔断时长（保持 30 分钟） */
        const val REGION_HOLD_MS = 30 * 60_000L

        fun defaultHttp(): OkHttpClient = Http.forKuwo()

        /** 音质 key → 酷我 br 参数（仅加密高档位） */
        fun brFor(quality: String): String? = when (quality.lowercase()) {
            "master" -> "20900kmflac"
            "atmos" -> "20201kmflac"
            "atmos_plus" -> "20501kmflac"
            else -> null
        }

        /** 所在音质档位需要加密 ekey 才能解密 */
        fun needsEkey(quality: String): Boolean = brFor(quality) != null

        private fun str(v: JsonElement?): String = when (v) {
            is JsonPrimitive -> v.contentOrNull.orEmpty()
            else -> ""
        }

        /** data 可能是对象，也可能是 JSON 字符串（容错二次解析） */
        private fun dataObject(json: JsonObject): JsonObject? {
            val d = json["data"] ?: return null
            if (d is JsonObject) return d
            if (d is JsonPrimitive) {
                val txt = d.contentOrNull.orEmpty().trim()
                if (txt.startsWith("{")) return runCatching { ApiCodec.json.parseToJsonElement(txt) as? JsonObject }.getOrNull()
            }
            return null
        }

        /**
         * 解析 mobi.s 响应（纯函数，便于单测）：
         * - code=407 或 msg 含 region/copyright → REGION
         * - url 为 "None"/空 或 ekey 为空 → NO_EKEY（例如免费曲/无该档位）
         * - 正常 → link（url 必须用本接口返回的 car-er 等 CDN 地址，不要与万象返回的 other-er 混用）
         */
        fun parseResponse(body: String, quality: String): KuwoLinkResult {
            val json = runCatching { ApiCodec.json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                ?: return KuwoLinkResult(fail = KuwoFail.ERROR, reason = "酷我接口返回异常")
            val code = str(json["code"]).toIntOrNull() ?: 0
            val msg = str(json["msg"])
            if (code == 407 || msg.contains("region", true) || msg.contains("country", true) || msg.contains("版权", true)) {
                return KuwoLinkResult(fail = KuwoFail.REGION, reason = "酷我母带/全景声受地区版权限制（当前网络出口不在中国大陆，请关闭代理/VPN 后重试），已降级为 FLAC")
            }
            if (code != 0 && code != 200) {
                // v2.2.14：上游返回「会员已到期/没会员/vip」等文案时不原样透出给用户（实际多为 ekey/链接过期），给友好文案
                if (com.wxmusic.app.core.CacheFreshness.isVipExpiredMessage(msg)) {
                    return KuwoLinkResult(fail = KuwoFail.NO_EKEY, reason = "酷我链接可能已过期，已重新获取并降级为 FLAC")
                }
                return KuwoLinkResult(fail = KuwoFail.ERROR, reason = "酷我接口返回 $code${if (msg.isNotBlank()) "：$msg" else ""}，已降级为 FLAC")
            }
            val data = dataObject(json) ?: return KuwoLinkResult(fail = KuwoFail.NO_EKEY, reason = "未取到解密密钥，已降级为 FLAC")
            val u = str(data["url"]).trim()
            val ekey = str(data["ekey"]).trim()
            val format = str(data["format"]).trim()
            if (u.isBlank() || u.equals("none", true) || u.equals("null", true)) {
                return KuwoLinkResult(fail = KuwoFail.NO_EKEY, reason = "酷我未提供该档位链接，已降级为 FLAC")
            }
            if (ekey.isBlank() || ekey.equals("none", true)) {
                return KuwoLinkResult(fail = KuwoFail.NO_EKEY, reason = "未取到解密密钥，已降级为 FLAC")
            }
            return KuwoLinkResult(link = KuwoEncryptedLink(url = u, ekey = ekey, format = format, quality = quality.lowercase()))
        }
    }

    /** 取加密高档位链接：成功返回 link；失败返回原因（地区限制 / 无密钥 / 网络错误） */
    suspend fun requestEncrypted(rid: String, quality: String): KuwoLinkResult = withContext(Dispatchers.IO) {
        val br = brFor(quality) ?: return@withContext KuwoLinkResult(fail = KuwoFail.ERROR, reason = "该档位无需酷我接口")
        var last = KuwoLinkResult(fail = KuwoFail.ERROR, reason = "酷我接口不可达，已降级为 FLAC")
        for (base in listOf(MOBI, MOBI_ALT)) {
            val url = "$base?f=web&user=0&source=${encodeParam(SOURCE)}&type=convert_url_with_sign&rid=${encodeParam(rid)}&br=$br"
            val body = try {
                val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept", "application/json").get().build()
                client.newCall(req).execute().use { r -> if (!r.isSuccessful) return@use null; r.body?.string() }
            } catch (e: IOException) {
                null
            }
            if (body.isNullOrBlank()) continue
            val res = parseResponse(body, quality)
            // 地区限制/无密钥是确定性结果，换备用域名也一样 → 直接返回；只有异常响应才试备用域名
            if (res.link != null || res.fail == KuwoFail.REGION || res.fail == KuwoFail.NO_EKEY) return@withContext res
            last = res
        }
        last
    }

    /** 兼容旧调用：成功返回 link，否则 null */
    suspend fun encryptedLink(rid: String, quality: String): KuwoEncryptedLink? = requestEncrypted(rid, quality).link

    private fun encodeParam(s: String): String = com.wxmusic.app.core.UrlCodec.encode(s)
}

/**
 * 带内存缓存 + 失败熔断的酷我加密链接仓库：
 * - 成功结果缓存 200 秒（同一首歌同一档位复用 url + ekey）
 * - 地区限制（407，如海外/VPN 出口）熔断 30 分钟；接口异常/不可达熔断 10 分钟 → 期间直接走明文 FLAC，不再每首歌多一次失败请求
 * - v1.5.0：NO_EKEY（该曲没有这个档位 / 未提供链接）只按「单曲+档位」负缓存 10 分钟，**不触发全局熔断**——
 *   榜单/推荐里未声明音质的酷我歌会先试母带，个别歌没有母带不该连累其他有母带的歌 10 分钟都用不了母带
 */
class KuwoLinkCache(private val client: KuwoClient) {
    private data class Entry(val link: KuwoEncryptedLink, val expiry: Long)
    private data class NegEntry(val reason: String, val expiry: Long)
    private val map = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {}
    private val neg = object : LinkedHashMap<String, NegEntry>(32, 0.75f, true) {}
    @Volatile private var failUntil: Long = 0L
    @Volatile private var failReason: String = ""
    @Volatile private var failKind: KuwoFail? = null
    private val lock = Any()

    /** 当前是否处于失败熔断期（界面可据此把母带/全景声置灰并显示原因） */
    fun restrictedReason(): String? = if (System.currentTimeMillis() < failUntil) failReason.ifBlank { "酷我母带/全景声暂不可用，已降级为 FLAC" } else null
    fun isRestricted(): Boolean = restrictedReason() != null

    /** 当前熔断类型（REGION = 地区限制，关闭代理后可能恢复） */
    fun restrictionKind(): KuwoFail? = if (System.currentTimeMillis() < failUntil) failKind else null

    fun resetRestriction() { failUntil = 0L; failReason = ""; failKind = null }

    suspend fun get(rid: String, quality: String): KuwoEncryptedLink? = request(rid, quality).link

    /**
     * 取链接（带熔断）：熔断期内直接返回失败原因，不发网络请求。
     * v2.2.14：[force]=true 时忽略正向缓存/负缓存并清熔断重新请求；[maxAgeMs] 控制 ekey 最大复用时长（默认 200s，播放器侧可传 20 分钟）。
     */
    suspend fun request(rid: String, quality: String, force: Boolean = false, maxAgeMs: Long = 200_000L): KuwoLinkResult {
        val key = "$rid|${quality.lowercase()}"
        synchronized(lock) {
            if (force) {
                map.remove(key); neg.remove(key); resetRestriction()
            } else {
                map[key]?.let { if (it.expiry > System.currentTimeMillis()) return KuwoLinkResult(link = it.link) else map.remove(key) }
                neg[key]?.let { if (it.expiry > System.currentTimeMillis()) return KuwoLinkResult(fail = KuwoFail.NO_EKEY, reason = it.reason) else neg.remove(key) }
                restrictedReason()?.let { return KuwoLinkResult(fail = restrictionKind() ?: KuwoFail.ERROR, reason = it) }
            }
        }
        val res = client.requestEncrypted(rid, quality)
        synchronized(lock) {
            val link = res.link
            if (link != null) {
                map[key] = Entry(link, System.currentTimeMillis() + maxAgeMs.coerceAtLeast(1_000L))
                while (map.size > 40) { val it = map.entries.iterator(); if (it.hasNext()) { it.next(); it.remove() } else break }
            } else if (res.fail == KuwoFail.NO_EKEY) {
                // 单曲级结果：只缓存该曲该档位，不触发全局熔断（v2.2.14：负缓存 2 分钟）
                neg[key] = NegEntry(res.reason, System.currentTimeMillis() + KuwoClient.FAIL_HOLD_MS)
                while (neg.size > 80) { val it = neg.entries.iterator(); if (it.hasNext()) { it.next(); it.remove() } else break }
            } else {
                failReason = res.reason
                failKind = res.fail
                failUntil = System.currentTimeMillis() + when (res.fail) {
                    KuwoFail.REGION -> KuwoClient.REGION_HOLD_MS
                    else -> KuwoClient.ERROR_HOLD_MS
                }
            }
        }
        return res
    }

    fun clear() = synchronized(lock) { map.clear(); neg.clear(); resetRestriction() }
}
