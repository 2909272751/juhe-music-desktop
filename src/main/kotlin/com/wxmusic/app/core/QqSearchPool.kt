package com.wxmusic.app.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * QQ 账号搜索接口备用池（v2.2.2）：QQ 的搜索接口近年频繁被风控/下线（do_search_v2 已返回 2001 空），
 * 这里按「健康度优先 + 顺序回退」组织多个当前可用接口，一个失败自动换下一个：
 *
 * 1. `music.search.SearchCgiService / DoSearchForQQMusicDesktop`（POST musicu.fcg，需登录，page_num 翻页）—— 主用；
 * 2. `c.y.qq.com/soso/fcgi-bin/client_search_cp`（GET，`w/n/p/new_json=1`，p 翻页）—— 备用 1；
 * 3. `c.y.qq.com/soso/fcgi-bin/search_cp`（GET，旧字段 songname/songmid，p 翻页）—— 备用 2；
 * 4. `c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg`（GET，联想，按「歌名 歌手」补 mid）—— 兜底。
 *
 * 健康度：连续失败 [failThreshold] 次或返回空/非 0 视为失败并冷却 [cooldownMs]（默认 10 分钟）；
 * 成功则提升为下次首选。冷却中的接口排在最后（全部冷却时仍会尝试，避免整体不可用）。
 * 纯逻辑，可 JVM 单测；网络适配在 data/QqClient。
 */
object QqEndpoint {
    const val DESKTOP = "desktop"
    const val CLIENT_SEARCH = "client_search_cp"
    const val SEARCH_CP = "search_cp"
    const val SMARTBOX = "smartbox"

    val DEFAULT_ORDER = listOf(DESKTOP, CLIENT_SEARCH, SEARCH_CP, SMARTBOX)

    fun label(id: String): String = when (id) {
        DESKTOP -> "官方搜索（desktop）"
        CLIENT_SEARCH -> "搜索接口 1（client_search_cp）"
        SEARCH_CP -> "搜索接口 2（search_cp）"
        SMARTBOX -> "联想兜底（smartbox）"
        else -> id
    }
}

/** 接口健康度与顺序（内存态；同一进程内跨搜索复用） */
class QqSearchPool(
    private val endpoints: List<String> = QqEndpoint.DEFAULT_ORDER,
    private val failThreshold: Int = 2,
    private val cooldownMs: Long = 600_000L,
    private val now: () -> Long = { System.currentTimeMillis() }
) {
    private val fails = HashMap<String, Int>()
    private val coolUntil = HashMap<String, Long>()
    @Volatile private var preferred: String? = null

    /** 当前尝试顺序：首选（未冷却）→ 其余未冷却按默认顺序 → 冷却中的（最后） */
    @Synchronized
    fun order(): List<String> {
        val t = now()
        val cool = endpoints.filter { (coolUntil[it] ?: 0L) > t }
        val hot = endpoints.filter { (coolUntil[it] ?: 0L) <= t }
        val head = preferred?.let { p -> if (hot.contains(p)) listOf(p) else emptyList() } ?: emptyList()
        val mid = hot.filter { it != head.firstOrNull() }
        return head + mid + cool
    }

    @Synchronized
    fun isCooling(id: String): Boolean = (coolUntil[id] ?: 0L) > now()

    @Synchronized
    fun markOk(id: String) {
        fails.remove(id)
        coolUntil.remove(id)
        preferred = id
    }

    @Synchronized
    fun markFail(id: String) {
        val n = (fails[id] ?: 0) + 1
        fails[id] = n
        if (n >= failThreshold) {
            coolUntil[id] = now() + cooldownMs
            fails.remove(id)
            if (preferred == id) preferred = null
        }
    }
}

/**
 * 把备用接口的响应归一成 **desktop 结构**（`req_0.data.body.song.list`，歌曲字段与 desktop 一致），
 * 这样上层 `QqCodec.parseSearch`、`QqDiscoverCodec`（专辑/歌手聚合、歌手作品）无需关心来源接口。
 */
object QqSearchCodec {

    private fun str(el: JsonElement?): String = (el as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.arr(): JsonArray? = this as? JsonArray

    /** 包成 desktop 结构；[items] 已归一；[total] > 0 时写入 totalnum */
    private fun wrap(items: List<JsonObject>, total: Int): JsonObject = buildJsonObject {
        putJsonObject("req_0") {
            put("code", 0)
            putJsonObject("data") {
                putJsonObject("body") {
                    putJsonObject("song") {
                        put("list", buildJsonArray { for (it in items) add(it) })
                        if (total > 0) put("totalnum", total)
                    }
                }
            }
        }
    }

    /** `client_search_cp`：`data.song.list`（字段与 desktop 基本一致，含 album.mid 与 file.media_mid） */
    fun normalizeClientSearch(root: JsonObject): JsonObject {
        val data = root["data"].obj() ?: return wrap(emptyList(), 0)
        val song = data["song"].obj() ?: return wrap(emptyList(), 0)
        val list = song["list"].arr() ?: JsonArray(emptyList())
        val total = (str(song["totalnum"]).toDoubleOrNull()?.toInt()) ?: (str(song["total"]).toDoubleOrNull()?.toInt()) ?: 0
        val items = list.mapNotNull { el -> desktopItemFrom(el.obj() ?: return@mapNotNull null) }
        return wrap(items, total)
    }

    /**
     * `search_cp`：旧字段 `songname / songmid / media_mid / interval / singer / albumname`；
     * 归一为 desktop 字段（`name / mid / file.media_mid / album { name }`）。
     */
    fun normalizeSearchCp(root: JsonObject): JsonObject {
        val data = root["data"].obj() ?: return wrap(emptyList(), 0)
        val song = data["song"].obj() ?: return wrap(emptyList(), 0)
        val list = song["list"].arr() ?: JsonArray(emptyList())
        val total = (str(song["totalnum"]).toDoubleOrNull()?.toInt()) ?: 0
        val items = list.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val mid = str(o["mid"]).ifBlank { str(o["songmid"]) }.ifBlank { return@mapNotNull null }
            val name = str(o["name"]).ifBlank { str(o["songname"]) }
            if (name.isBlank()) return@mapNotNull null
            val singers = o["singer"].arr()?.mapNotNull { s ->
                val so = s.obj() ?: return@mapNotNull null
                val n = str(so["name"]).ifBlank { str(so["title"]) }
                if (n.isBlank()) null else buildJsonObject {
                    put("name", n)
                    val sm = str(so["mid"])
                    if (sm.isNotBlank()) put("mid", sm)
                }
            } ?: emptyList()
            buildJsonObject {
                put("mid", mid)
                put("name", name)
                put("interval", str(o["interval"]))
                put("singer", buildJsonArray { for (s in singers) add(s) })
                val albumName = str(o["albumname"]).ifBlank { str(o["album"]?.obj()?.get("name")) }
                if (albumName.isNotBlank()) putJsonObject("album") { put("name", albumName) }
                val mediaMid = str(o["media_mid"]).ifBlank { str(o["file"]?.obj()?.get("media_mid")) }
                if (mediaMid.isNotBlank()) putJsonObject("file") { put("media_mid", mediaMid) }
            }
        }
        return wrap(items, total)
    }

    /** `smartbox_new.fcg`：`data.song.itemlist[{name, singer, mid}]`（联想结果，无专辑/大小） */
    fun normalizeSmartbox(root: JsonObject, keyword: String): JsonObject {
        val list = root["data"].obj()?.get("song").obj()?.get("itemlist").arr() ?: JsonArray(emptyList())
        val items = list.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val mid = str(o["mid"]).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = str(o["name"]).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            buildJsonObject {
                put("mid", mid)
                put("name", name)
                val singer = str(o["singer"])
                if (singer.isNotBlank()) put("singer", buildJsonArray {
                    for (part in singer.split('/', '、', '&')) {
                        val n = part.trim()
                        if (n.isNotEmpty()) add(buildJsonObject { put("name", n) })
                    }
                })
            }
        }
        return wrap(items, items.size)
    }

    /** 已是 desktop 结构的条目：只挑需要的字段，避免把无关大字段带下去 */
    private fun desktopItemFrom(o: JsonObject): JsonObject? {
        val mid = str(o["mid"]).takeIf { it.isNotBlank() } ?: return null
        val name = str(o["name"]).takeIf { it.isNotBlank() } ?: return null
        return buildJsonObject {
            put("mid", mid)
            put("name", name)
            val interval = str(o["interval"])
            if (interval.isNotBlank()) put("interval", interval)
            val singer = o["singer"].arr()
            if (singer != null) put("singer", buildJsonArray {
                for (s in singer) {
                    val so = s.obj() ?: continue
                    val n = str(so["name"])
                    if (n.isBlank()) continue
                    add(buildJsonObject {
                        put("name", n)
                        val sm = str(so["mid"])
                        if (sm.isNotBlank()) put("mid", sm)
                    })
                }
            })
            val album = o["album"].obj()
            if (album != null) {
                val an = str(album["name"])
                if (an.isNotBlank()) putJsonObject("album") {
                    put("name", an)
                    val am = str(album["mid"])
                    if (am.isNotBlank()) put("mid", am)
                }
            }
            val file = o["file"].obj()
            if (file != null) put("file", file)
        }
    }
}
