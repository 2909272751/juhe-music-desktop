package com.wxmusic.app.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 万象数据 API 响应解析 / 归一（纯 Kotlin，无 Android 依赖，可在 JVM 单测中验证）。
 * 兼容各平台的字段差异：
 * - artist 可能是字符串、数组（字符串或 {name} 对象）、对象
 * - id 可能是数字或字符串
 * - qualities 可能是对象 {flac:{size,bitrate,level}}、数组、缺失/空（migu、bili 默认 flac/320k/128k）
 * - duration 可能为 null（酷狗）
 */
object ApiCodec {
    val json = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false }
    private val QUALITY_KEYS = listOf("master", "hires", "flac", "flac24bit", "atmos_plus", "atmos", "dolby", "ogg640", "320k", "192k", "128k", "96k")

    fun parseObject(body: String): JsonObject {
        val el: JsonElement = try {
            json.parseToJsonElement(body)
        } catch (e: Exception) {
            throw ApiException(null, "上游返回异常：${body.take(60)}", retryable = true, cause2 = e)
        }
        return el as? JsonObject ?: throw ApiException(null, "上游返回异常：不是 JSON 对象")
    }

    /** 统一错误处理：{code:0,msg:"...",errcode:11006} 形态。正常响应直接返回。 */
    fun checkError(obj: JsonObject): JsonObject {
        val hasPayload = obj["data"] != null || (obj["url"] != null && obj["url"]?.primitiveStr()?.isNotBlank() == true) || obj["rawLrc"] != null
        val code = obj["code"]?.primitiveInt()
        val errcode = obj["errcode"]?.primitiveInt()
        if (!hasPayload && errcode != null && errcode != 0) {
            val m = obj["msg"]?.primitiveStr()?.takeIf { it.isNotBlank() } ?: errText(errcode)
            throw ApiException(errcode, explain(errcode, m), isAuth = errcode == 11001 || errcode == 11002, isMaintaining = errcode == 11006, retryable = errcode !in listOf(11001, 11002, 11003))
        }
        if (!hasPayload && code == 0 && obj["msg"] != null && obj["url"] == null) {
            val m = obj["msg"]?.primitiveStr()?.takeIf { it.isNotBlank() } ?: "请求失败"
            throw ApiException(errcode ?: 0, explain(errcode, m), isAuth = errcode == 11001 || errcode == 11002, isMaintaining = errcode == 11006)
        }
        return obj
    }

    fun explain(errcode: Int?, msg: String): String = when (errcode) {
        11001, 11002 -> "$msg（请到「设置」检查 API Key）"
        else -> if (errcode != null && errcode != 0) "$msg（错误码 $errcode）" else msg
    }

    fun errText(errcode: Int): String = when (errcode) {
        11001, 11002 -> "API Key 无效或已过期"
        11006 -> "该接口维护中"
        else -> "接口返回错误 $errcode"
    }

    fun errCodeName(errcode: Int?): String = when (errcode) {
        11001 -> "Key 缺失"
        11002 -> "密钥错误"
        11006 -> "接口维护中"
        else -> if (errcode == null) "网络/解析错误" else "错误码 $errcode"
    }

    private fun at(head: ByteArray, i: Int, s: String): Boolean {
        if (i < 0 || i + s.length > head.size) return false
        for (k in s.indices) if (head[i + k] != s[k].code.toByte()) return false
        return true
    }

    /**
     * 按文件头魔数判断真实媒体格式：flac / mp3 / m4a / ogg / "" 未知/加密。
     * 不信任 Content-Type（网易云把 FLAC 标成 audio/mpeg）。容错：
     * - ID3v2 头（"ID3" + 版本 + flags + synchsafe size）之后若是 fLaC → 识别为 flac（有些 FLAC 会带 ID3 前导）
     * - 纯 "ID3" 开头且其后不是 fLaC → mp3
     * - 0xFF Ex/Fx 帧同步 → mp3；"OggS" → ogg；"....ftyp"（M4A/isom/mp4/dash）→ m4a
     */
    fun sniffFormat(head: ByteArray, len: Int = head.size): String {
        val n = minOf(len, head.size)
        if (n < 4) return ""
        if (at(head, 0, "fLaC")) return "flac"
        if (at(head, 0, "OggS")) return "ogg"
        if (at(head, 0, "ID3")) {
            // ID3v2：size 为 synchsafe 整数（每字节 7 位）
            if (n >= 10) {
                val size = ((head[6].toInt() and 0x7F) shl 21) or ((head[7].toInt() and 0x7F) shl 14) or ((head[8].toInt() and 0x7F) shl 7) or (head[9].toInt() and 0x7F)
                val after = 10 + size
                if (after + 4 <= n && at(head, after, "fLaC")) return "flac"
            }
            return "mp3"
        }
        if ((head[0].toInt() and 0xFF) == 0xFF && (head[1].toInt() and 0xE0) == 0xE0) return "mp3"
        if (n >= 12 && at(head, 4, "ftyp")) return "m4a"
        // 某些封装器在 fLaC 前留了少量填充字节：前 64 字节内出现 "fLaC" 且不是随机文本
        val lim = minOf(n - 4, 64)
        var i = 1
        while (i <= lim) { if (at(head, i, "fLaC")) return "flac"; i++ }
        return ""
    }

    /** 真实格式 → 扩展名（m4s/mp4 视频音轨按 m4a 处理） */
    fun extOfFormat(format: String): String = when (format) {
        "flac" -> "flac"; "ogg" -> "ogg"; "mp3" -> "mp3"; "m4a" -> "m4a"; else -> ""
    }

    /** 真实格式判定对应的音质档位（雨露均沾地按真实内容校正回显的 quality） */
    fun qualityFromFormat(format: String): String = when (format) {
        "flac" -> "flac"; "ogg" -> "atmos"; "mp3" -> "mp3"; "m4a" -> "m4a"; else -> ""
    }

    /**
     * 用真实文件头校正「声称的音质」：
     * - 声称 flac/hires 但实际是 mp3 → 实际按 320k/128k 按文件大小或码率未知时记为 "mp3"
     * - 声称 320k/128k 但实际是 flac → 实际就是 flac
     * 返回校正后的 quality key（无法判断时原样返回）。
     */
    fun correctQuality(claimed: String, format: String, size: Long): String {
        val c = claimed.lowercase()
        when (format) {
            "flac" -> return if (c == "master" || c == "atmos") c else "flac"
            "ogg" -> return if (c == "atmos" || c == "atmos_plus") "atmos" else "ogg640"
            "mp3" -> return when {
                c == "128k" || c == "96k" -> c
                c == "320k" || c == "192k" -> c
                // 声称无损/母带但实际是 mp3：按大小粗判 128k/320k（网易云/酷狗/咪咕的假高档）
                c == "flac" || c == "hires" || c == "master" || c == "atmos" || c == "atmos_plus" || c == "ogg640" ->
                    if (size in 1..2_500_000) "128k" else "320k"
                size in 1..2_500_000 -> "128k"
                else -> "320k"
            }
            // m4a：汽水 320k/128k 实际是 m4a 容器 → 保留原档位；只有声称母带/全景声等不存在于该容器的才改回 m4a
            "m4a" -> return when (c) {
                "128k", "96k", "320k", "192k" -> c
                "flac", "hires", "master", "atmos", "atmos_plus", "ogg640" -> "m4a"
                else -> c.ifBlank { "m4a" }
            }
            else -> return claimed
        }
    }

    // ------------------------------------------------------------------ search

    /** 解析搜索结果列表 */
    fun parseSearch(source: String, obj: JsonObject): List<Song> {
        val arr = obj["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { normalizeItem(source, it) }
    }

    fun normalizeItem(src: String, el: JsonElement): Song? {
        val it = el as? JsonObject ?: return null
        val sid = firstNonBlank(
            it["id"]?.primitiveStr(), it["songmid"]?.primitiveStr(), it["mid"]?.primitiveStr(),
            it["hash"]?.primitiveStr(), it["bvid"]?.primitiveStr()
        )
        if (sid.isNullOrBlank()) return null
        val title = firstNonBlank(
            it["title"]?.primitiveStr(), it["name"]?.primitiveStr(), it["songname"]?.primitiveStr()
        )?.trim().orEmpty()
        if (title.isBlank()) return null
        val artist = artistToStr(it["artist"] ?: it["singer"] ?: it["singerList"] ?: it["author"]).ifBlank { "未知歌手" }
        val album = firstNonBlank(it["album"]?.primitiveStr(), it["albumName"]?.primitiveStr(), it["albumname"]?.primitiveStr()).orEmpty().trim()
        var dur = (it["duration"] ?: it["interval"])?.primitiveLong() ?: 0L
        if (dur < 0) dur = 0
        var artwork = firstNonBlank(
            it["artwork"]?.primitiveStr(), it["pic"]?.primitiveStr(), it["cover"]?.primitiveStr(),
            it["coverImg"]?.primitiveStr(), it["img"]?.primitiveStr()
        ).orEmpty()
        // 网易云封面是 http://p3.music.126.net，统一升级 https 避免明文/混合内容加载失败
        if (artwork.startsWith("http://") && artwork.contains("music.126.net")) artwork = "https://" + artwork.removePrefix("http://")
        val qualities = normalizeDisplayQualities(src, parseQualities(it["qualities"]))
        val platform = it["platform"]?.primitiveStr().orEmpty()
        val fee = it["fee"]?.primitiveInt() ?: -1
        return Song(
            source = src, id = sid, title = title, artist = artist, album = album,
            duration = dur.toInt(), artwork = artwork, qualities = qualities.map { q -> q.key },
            qualityInfo = qualities, platform = platform, fee = fee
        )
    }

    /**
     * 列表展示用的音质归一（与解析能力一致，避免「显示母带/Hi-Res 却解析不到」）：
     * - wangyi / joox：声明的 hires 实为 FLAC 同源（网易云 hires 与 flac 是同一 fLaC 文件）→ 归并为 flac，不显示 Hi-Res 假标
     * - migu：接口声明的 master/atmos/hires 等是假档（请求即回退 128k mp3）→ 只保留 flac/320k/128k
     * - kugou：从不声明 master/atmos（请求 master 静默回退 320k mp3）→ 去掉；hires 是最高无损 FLAC，保留
     * - bili：qualities 为空数组时默认给的是假 FLAC（实际返回 dash m4s，请求 flac 也回 320k）→ 只保留 320k/128k
     */
    fun normalizeDisplayQualities(src: String, list: List<QualityInfo>): List<QualityInfo> {
        return when (src) {
            Src.WANGYI, Src.JOOX -> {
                val flacSize = list.filter { it.key == "flac" || it.key == "hires" }.maxOfOrNull { it.size } ?: 0L
                val flacBr = list.filter { it.key == "flac" || it.key == "hires" }.maxOfOrNull { it.bitrate } ?: 0
                val flacLevel = list.firstOrNull { it.key == "hires" }?.level?.takeIf { it.isNotBlank() } ?: ""
                val mapped = list.filter { it.key != "hires" && it.key != "master" && it.key != "atmos" && it.key != "atmos_plus" && it.key != "dolby" && it.key != "flac24bit" && it.key != "ogg640" }.map {
                    if (it.key == "flac") it.copy(size = flacSize, bitrate = it.bitrate.takeIf { b -> b > 0 } ?: flacBr) else it
                }.toMutableList()
                if (mapped.none { it.key == "flac" } && flacSize > 0) mapped.add(QualityInfo("flac", flacSize, flacBr, flacLevel))
                // 网易云/JOOX 列表未声明 qualities 时：按该源已知能力兜底三档（与旧行为一致）
                if (mapped.isEmpty()) listOf(QualityInfo("flac"), QualityInfo("320k"), QualityInfo("128k"))
                else Quality.sorted(mapped.map { it.key }).map { k -> mapped.first { it.key == k } }
            }
            Src.MIGU -> list.filter { it.key == "flac" || it.key == "320k" || it.key == "128k" || it.key == "192k" }
                .ifEmpty { listOf(QualityInfo("flac"), QualityInfo("320k"), QualityInfo("128k")) }
            Src.KUGOU -> list.filter { it.key != "master" && it.key != "atmos" && it.key != "atmos_plus" && it.key != "dolby" && it.key != "ogg640" }
                .ifEmpty { listOf(QualityInfo("flac"), QualityInfo("320k"), QualityInfo("128k")) }
            Src.BILI -> listOf(QualityInfo("320k"), QualityInfo("128k"))
            // 酷我及其他来源：空 qualities 表示「未声明/未知」（如 topListDetail 的 musicList 每首 qualities=[]），保留空列表，
            // 让 QualityChooser / QualityPlan 按「未声明 → 可用档位未知，允许母带/全景声等高档位，解析失败自动降级」处理（v1.5.0 修复）
            else -> list
        }
    }

    fun artistToStr(el: JsonElement?): String = when (el) {
        is JsonPrimitive -> el.contentOrNull.orEmpty()
        is JsonArray -> el.mapNotNull { x ->
            when (x) {
                is JsonObject -> x["name"]?.primitiveStr()?.takeIf { it.isNotBlank() }
                    ?: x["singerName"]?.primitiveStr()?.takeIf { it.isNotBlank() }
                is JsonPrimitive -> x.contentOrNull
                else -> null
            }
        }.filter { it.isNotBlank() }.joinToString(" / ")
        is JsonObject -> el["name"]?.primitiveStr() ?: el["singerName"]?.primitiveStr() ?: ""
        else -> ""
    }

    /**
     * qualities 归一：对象 / 数组 / 缺失 / 空数组 → List<QualityInfo>。
     * v1.5.0：缺失或为空时返回**空列表**（表示「未声明/未知」），不再默认三档——
     * 默认三档由 normalizeDisplayQualities / QualityPlan 按来源兜底（migu/kugou/wangyi 兜底三档；kuwo 保留空 → 允许母带/全景声，解析时按旧接口取 ekey 失败则降级 FLAC）。
     */
    fun parseQualities(el: JsonElement?): List<QualityInfo> {
        val out = ArrayList<QualityInfo>()
        when (el) {
            is JsonObject -> {
                for ((k, v) in el) {
                    val key = k.lowercase()
                    if (key !in QUALITY_KEYS) continue
                    val o = v as? JsonObject
                    val size = o?.get("size")?.primitiveLong() ?: (v as? JsonPrimitive)?.primitiveLong() ?: 0L
                    val br = o?.get("bitrate")?.primitiveInt() ?: 0
                    val lvl = o?.get("level")?.primitiveStr() ?: o?.get("qishuiQuality")?.primitiveStr().orEmpty()
                    out += QualityInfo(key, size, br, lvl)
                }
            }
            is JsonArray -> {
                for (v in el) {
                    val s = (v as? JsonPrimitive)?.contentOrNull?.lowercase() ?: continue
                    if (s.isNotBlank()) out += QualityInfo(s)
                }
            }
            else -> {}
        }
        if (out.isEmpty()) return emptyList()
        return Quality.sorted(out.map { it.key }).map { k -> out.first { it.key == k } }
    }

    // ---------------------------------------------------------------- resolve

    /**
     * 解析 musicSource 响应。
     * - 有 url → SourceResponse
     * - url 为空 / {url:"",error:"..."} → 返回带 error 的 SourceResponse（由调用方决定是否降级重试）
     */
    fun parseSource(obj: JsonObject, askedQuality: String): SourceResponse {
        val u = obj["url"]?.primitiveStr().orEmpty().trim()
        val err = obj["error"]?.primitiveStr().orEmpty()
        if (u.isBlank()) return SourceResponse(url = "", error = err.ifBlank { "该音质暂无可用地址" })
        val rawQual = obj["quality"]?.primitiveStr().orEmpty()
        val effQual = normalizeResolvedQuality(rawQual, askedQuality)
        val type = obj["type"]?.primitiveStr()?.takeIf { it.isNotBlank() } ?: obj["format"]?.primitiveStr().orEmpty()
        var size = obj["size"]?.primitiveLong() ?: 0L
        if (size <= 0L) size = obj["filesize"]?.primitiveLong() ?: 0L
        val bitrate = obj["bitrate"]?.primitiveInt() ?: 0
        val filename = obj["filename"]?.primitiveStr().orEmpty()
        // 响应自带的扩展名（酷狗 ext:"flac"）；忽略 "None"/"null" 之类的占位
        val respExt = (obj["ext"]?.primitiveStr().orEmpty()).trim().lowercase().trimStart('.').let { if (it == "none" || it == "null" || !it.matches(Regex("[a-z0-9]{2,5}"))) "" else it }
        return SourceResponse(url = u, qualityRaw = rawQual, quality = effQual, type = type, size = size, bitrate = bitrate, filename = filename, error = err, ext = respExt)
    }

    /**
     * 咪咕返回 quality:"SQ"、网易云可能返回 "hires"、汽水带 sourceQuality/format，统一映射到界面角标用的 key。
     */
    fun normalizeResolvedQuality(raw: String, asked: String): String {
        val r = raw.lowercase()
        return when {
            r.isBlank() -> asked
            r == "sq" || r == "lossless" || r == "flac" || r == "hires" || r == "master" || r == "jymaster" -> if (asked == "flac" || asked == "hires" || asked == "master") asked else "flac"
            r == "hq" || r == "exhigh" || r == "320k" || r == "highest" -> "320k"
            r == "standard" || r == "128k" || r == "medium" -> "128k"
            r in Quality.FALLBACK -> r
            else -> asked
        }
    }

    // ------------------------------------------------------------------ lyric

    fun parseLyric(obj: JsonObject): String {
        var text = firstString(obj, "rawLrc", "lyric", "lrc", "text", "raw")
        if (text.isBlank()) {
            when (val d = obj["data"]) {
                is JsonObject -> text = firstString(d, "lyric", "lrc", "rawLrc", "text")
                is JsonPrimitive -> text = d.contentOrNull.orEmpty()
                else -> {}
            }
        }
        return text
    }

    private fun firstString(o: JsonObject, vararg keys: String): String {
        for (k in keys) {
            val v = o[k]
            if (v is JsonPrimitive && v.isString) {
                val s = v.contentOrNull.orEmpty()
                if (s.isNotBlank()) return s
            }
        }
        return ""
    }

    // --------------------------------------------------------------- helpers

    fun JsonElement?.primitiveStr(): String? = when (this) {
        is JsonPrimitive -> contentOrNull
        null, is JsonNull -> null
        else -> null
    }

    fun JsonElement?.primitiveInt(): Int? = when (this) {
        is JsonPrimitive -> contentOrNull?.let { it.toDoubleOrNull()?.toInt() ?: it.toIntOrNull() }
        else -> null
    }

    fun JsonElement?.primitiveLong(): Long? = when (this) {
        is JsonPrimitive -> contentOrNull?.let { it.toDoubleOrNull()?.toLong() ?: it.toLongOrNull() }
        else -> null
    }

    fun firstNonBlank(vararg v: String?): String? = v.firstOrNull { !it.isNullOrBlank() }
}
