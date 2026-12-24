package com.wxmusic.app.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * QQ 账号音源的「专辑 / 歌单 / 歌手」分段解析（v2.0.3，纯 Kotlin，可 JVM 单测）：
 *
 * 背景：QQ 音乐的官方「搜索」接口（SearchCgiService/DoSearchForQQMusicDesktop、legacy client_search_cp）
 * 现在要求签名且匿名请求一律返回空列表，官方账号音源（0 积分直连）无法直接搜专辑/歌单/歌手。适配方式：
 * - 专辑：用**单曲搜索**结果（do_search_v2，每页 30 首，含 album.mid/name/singer）聚合出专辑 + smartbox 联想（返回 2 张专辑）；
 *   点开专辑 → `music.musichallAlbum.AlbumSongList/GetAlbumSongList`（匿名可用）+ `AlbumInfoServer/GetAlbumDetail`（匿名可用）。
 * - 歌手：用单曲搜索结果聚合歌手 + smartbox 歌手联想（含头像）；点开歌手 → 按歌手名搜单曲并过滤 singer.mid 匹配（分页）。
 * - 歌单：QQ 官方歌单关键词搜索不可用 → 用**歌单广场**（`fcg_get_diss_by_tag`，按热度，匿名可用）按名称筛选；
 *   点开歌单 → `music.srfDissInfo.aiDissInfo/uniform_get_Dissinfo`（匿名可用，分页取曲目）。
 *
 * 协议字段全部做容错（缺字段跳过本条），不依赖任何 GPL 代码。
 */
object QqDiscoverCodec {

    // ------------------------------------------------------------------ 通用工具

    private fun str(v: JsonElement?): String = (v as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
    private fun int(v: JsonElement?): Int = str(v).toDoubleOrNull()?.toInt() ?: 0
    private fun long(v: JsonElement?): Long = str(v).toDoubleOrNull()?.toLong() ?: 0L
    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.arr(): JsonArray? = this as? JsonArray

    fun albumArt(mid: String): String = if (mid.isBlank()) "" else "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg"
    fun singerArt(mid: String): String = if (mid.isBlank()) "" else "https://y.gtimg.cn/music/photo_new/T001R500x500M000$mid.jpg"

    private fun httpsUrl(u: String): String = when {
        u.isBlank() -> ""
        u.startsWith("//") -> "https:" + u
        u.startsWith("http://") -> "https://" + u.removePrefix("http://")
        else -> u
    }

    /** 播放量文案（歌单广场只有 listennum） */
    fun playCountText(n: Long): String = when {
        n >= 100_000_000L -> String.format("%.1f亿", n / 100_000_000.0)
        n >= 10_000L -> String.format("%.1f万", n / 10_000.0)
        n > 0 -> n.toString()
        else -> ""
    }

    // ------------------------------------------------------------------ smartbox 联想（专辑 / 歌手）

    /** smartbox_new.fcg → (专辑卡片, 歌手卡片)；只取名称/封面/歌手，mid 用于后续详情 */
    fun parseSmartbox(root: JsonObject): Pair<List<CollectionCard>, List<ArtistCard>> {
        val data = root["data"].obj() ?: return emptyList<CollectionCard>() to emptyList()
        val albums = data["album"].obj()?.get("itemlist").arr()?.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val mid = str(o["mid"]).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = str(o["name"]).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            CollectionCard(
                id = mid, title = name, artist = str(o["singer"]),
                artwork = albumArt(mid).ifBlank { httpsUrl(str(o["pic"])) }, source = Src.QQ_ACCT
            )
        } ?: emptyList()
        val singers = data["singer"].obj()?.get("itemlist").arr()?.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val mid = str(o["mid"]).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = str(o["name"]).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ArtistCard(id = mid, name = name, avatar = singerArt(mid).ifBlank { httpsUrl(str(o["pic"])) }, source = Src.QQ_ACCT)
        } ?: emptyList()
        return albums to singers
    }

    // ------------------------------------------------------------------ 单曲搜索聚合（专辑 / 歌手）

    /** 单曲搜索结果条目：兼容主接口 desktop（body.song.list）与旧 do_search_v2（body.item_song.items） */
    private fun songItems(root: JsonObject): List<JsonObject> {
        val req0 = root["req_0"].obj() ?: root
        val body = req0["data"].obj()?.get("body").obj() ?: return emptyList()
        val desktop = body["song"].obj()?.get("list").arr()
        if (desktop != null) return desktop.mapNotNull { it.obj() }
        val items = body["item_song"].obj()?.get("items").arr() ?: return emptyList()
        return items.mapNotNull { it.obj() }
    }

    /** 单曲搜索结果 → 去重后的专辑（按出现顺序，最多 [limit] 张） */
    fun albumsFromSongSearch(root: JsonObject, limit: Int = 30): List<CollectionCard> {
        val out = LinkedHashMap<String, CollectionCard>()
        for (it in songItems(root)) {
            val a = it["album"].obj() ?: continue
            val mid = str(a["mid"]).takeIf { it.isNotBlank() } ?: continue
            if (out.containsKey(mid)) continue
            val name = str(a["name"]).takeIf { it.isNotBlank() } ?: continue
            val singer = (it["singer"].arr())?.joinToString(" / ") { s -> str(s.obj()?.get("name")) }?.trim().orEmpty()
            out[mid] = CollectionCard(
                id = mid, title = name, artist = singer.ifBlank { "未知歌手" },
                artwork = albumArt(mid), date = str(it["time_public"]).take(10), source = Src.QQ_ACCT
            )
            if (out.size >= limit) break
        }
        return out.values.toList()
    }

    /** 单曲搜索结果 → 去重后的歌手（按出现顺序，最多 [limit] 位）；同一歌手出现在多首里只算一次 */
    fun artistsFromSongSearch(root: JsonObject, limit: Int = 30): List<ArtistCard> {
        val out = LinkedHashMap<String, ArtistCard>()
        for (it in songItems(root)) {
            val singers = it["singer"].arr() ?: continue
            for (s in singers) {
                val o = s.obj() ?: continue
                val mid = str(o["mid"]).takeIf { it.isNotBlank() } ?: continue
                if (out.containsKey(mid)) continue
                val name = str(o["name"]).takeIf { it.isNotBlank() } ?: continue
                out[mid] = ArtistCard(id = mid, name = name, avatar = singerArt(mid), source = Src.QQ_ACCT)
                if (out.size >= limit) break
            }
            if (out.size >= limit) break
        }
        return out.values.toList()
    }

    /** 单曲搜索结果里，只保留演唱者包含 [singerMid] 的歌（歌手页「作品」用） */
    fun songsBySinger(root: JsonObject, singerMid: String): List<Song> {
        val out = ArrayList<Song>()
        for (el in songItems(root)) {
            val singers = el["singer"].arr() ?: continue
            val hit = singers.any { str(it.obj()?.get("mid")) == singerMid }
            if (!hit) continue
            QqCodec.normalizeSearchItem(el)?.let { out += it }
        }
        return out
    }

    // ------------------------------------------------------------------ 专辑详情（GetAlbumSongList + GetAlbumDetail）

    /** 专辑曲目：root 里 req_0 = AlbumSongList，req_1 = AlbumDetail（可选）；返回完整 CollectionDetail */
    fun parseAlbumDetail(root: JsonObject, fallback: CollectionCard): CollectionDetail {
        val listData = root["req_0"].obj()?.get("data").obj()
        val infoData = root["req_1"].obj()?.get("data").obj()
        val basic = infoData?.get("basicInfo").obj()
        val singerName = (infoData?.get("singer").obj()?.get("singerList").arr()?.firstOrNull()?.obj()?.let { str(it["name"]) }).orEmpty()
        val mid = str(basic?.get("albumMid")).ifBlank { fallback.id }
        val title = str(basic?.get("albumName")).ifBlank { fallback.title }
        val total = int(listData?.get("totalNum"))
        val card = fallback.copy(
            id = mid, title = title, source = Src.QQ_ACCT,
            artist = singerName.ifBlank { fallback.artist },
            artwork = albumArt(mid).ifBlank { fallback.artwork },
            description = str(basic?.get("desc")).ifBlank { fallback.description },
            date = str(basic?.get("publishDate")).ifBlank { fallback.date },
            worksNum = if (total > 0) total else fallback.worksNum
        )
        val songs = listData?.get("songList").arr()?.mapNotNull { el ->
            val info = el.obj()?.get("songInfo").obj() ?: return@mapNotNull null
            QqCodec.normalizeSearchItem(info)
        } ?: emptyList()
        return CollectionDetail(card = card, songs = songs, isEnd = true, page = 1)
    }

    // ------------------------------------------------------------------ 歌单广场（diss_by_tag）与歌单详情（uniform_get_Dissinfo）

    /** 歌单广场列表：root.data.list[{dissid, dissname, imgurl, listennum, creator.name}] */
    fun parseDissSquare(root: JsonObject): List<CollectionCard> {
        val list = root["data"].obj()?.get("list").arr() ?: return emptyList()
        return list.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val id = str(o["dissid"]).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = str(o["dissname"]).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            CollectionCard(
                id = id, title = name,
                artist = str(o["creator"].obj()?.get("name")).ifBlank { "QQ音乐" },
                artwork = httpsUrl(str(o["imgurl"])),
                playCount = playCountText(long(o["listennum"])),
                description = str(o["introduction"]),
                source = Src.QQ_ACCT
            )
        }
    }

    /**
     * 歌单广场本地相关性筛选（v2.0.3）：QQ 官方已关闭歌单关键词搜索，只能从「歌单广场」候选里按词筛选。
     * - 规范化：全角→半角、统一小写、标点转空格、去多余空白；查询按空白拆 token；
     * - 评分：名称完全等于查询 +8；名称包含某 token +4；创建者包含 +2；简介包含 +1；
     * - **只保留 score>0**，按分数从高到低（同分保持原顺序），按 id 去重；
     * - 空查询返回原列表（不筛选）。
     */
    fun filterDissSquare(items: List<CollectionCard>, query: String): List<CollectionCard> {
        val q = normalizeText(query)
        if (q.isBlank()) return items
        val tokens = q.split(' ').filter { it.isNotBlank() }.distinct()
        val scored = ArrayList<Pair<Int, CollectionCard>>()
        for (c in items) {
            val title = normalizeText(c.title)
            val creator = normalizeText(c.artist)
            val desc = normalizeText(c.description)
            var score = 0
            if (title == q) score += 8
            for (t in tokens) {
                if (title.contains(t)) score += 4
                if (creator.contains(t)) score += 2
                if (desc.contains(t)) score += 1
            }
            if (score > 0) scored += score to c
        }
        return scored.sortedByDescending { it.first }.map { it.second }.distinctBy { it.id }
    }

    // ------------------------------------------------------------------ v2.2.17：desktop 分段搜索（songlist / album / singer）

    /** desktop root → body（容错 req_0.data.body / data.body / body） */
    private fun desktopBody(root: JsonObject): JsonObject? {
        val req0 = root["req_0"].obj()
        val data = (req0?.get("data").obj()) ?: root["data"].obj()
        return data?.get("body").obj() ?: root["body"].obj()
    }

    /** 歌单关键词搜索结果（desktop search_type=3 → body.songlist.list） */
    fun sheetsFromSearch(root: JsonObject, limit: Int = 40): List<CollectionCard> {
        val body = desktopBody(root) ?: return emptyList()
        val list = (body["songlist"].obj()?.get("list").arr()) ?: (body["disslist"].obj()?.get("list").arr()) ?: return emptyList()
        val out = LinkedHashMap<String, CollectionCard>()
        for (el in list) {
            val o = el.obj() ?: continue
            val id = (str(o["dissid"]).takeIf { it.isNotBlank() } ?: str(o["docid"]).takeIf { it.isNotBlank() }) ?: continue
            val name = str(o["dissname"]).takeIf { it.isNotBlank() } ?: continue
            val creator = str(o["creator"].obj()?.get("name")).ifBlank { "QQ音乐" }
            val cover = httpsUrl(str(o["imgurl"]).removeSuffix("?n=1"))
            out.putIfAbsent(
                id,
                CollectionCard(
                    id = id, title = name, artist = creator,
                    artwork = cover.ifBlank { albumArt(str(o["imgurl"]).substringAfterLast("M000").take(14)) },
                    playCount = playCountText(long(o["listennum"])),
                    description = str(o["introduction"]),
                    worksNum = int(o["song_count"]),
                    date = str(o["createtime"]).take(10),
                    source = Src.QQ_ACCT
                )
            )
            if (out.size >= limit) break
        }
        return out.values.toList()
    }

    /** 专辑关键词搜索结果（desktop search_type=2 → body.album.list） */
    fun albumsFromSearch(root: JsonObject, limit: Int = 40): List<CollectionCard> {
        val body = desktopBody(root) ?: return emptyList()
        val list = body["album"].obj()?.get("list").arr() ?: return emptyList()
        val out = LinkedHashMap<String, CollectionCard>()
        for (el in list) {
            val o = el.obj() ?: continue
            val mid = (str(o["albumMID"]).takeIf { it.isNotBlank() } ?: str(o["albummid"])).takeIf { it.isNotBlank() } ?: continue
            val name = (str(o["albumName"]).takeIf { it.isNotBlank() } ?: str(o["albumname"])).takeIf { it.isNotBlank() } ?: continue
            val singer = str(o["singerName"]).ifBlank {
                (o["singer_list"].arr()?.joinToString(" / ") { s -> str(s.obj()?.get("name")) } ?: "").trim()
            }
            out.putIfAbsent(
                mid,
                CollectionCard(
                    id = mid, title = name, artist = singer.ifBlank { "未知歌手" },
                    artwork = albumArt(mid).ifBlank { httpsUrl(str(o["albumPic"])) },
                    date = str(o["publicTime"]).take(10),
                    worksNum = int(o["song_count"]),
                    source = Src.QQ_ACCT
                )
            )
            if (out.size >= limit) break
        }
        return out.values.toList()
    }

    /** 歌手关键词搜索结果（desktop search_type=1 → body.singer.list） */
    fun singersFromSearch(root: JsonObject, limit: Int = 40): List<ArtistCard> {
        val body = desktopBody(root) ?: return emptyList()
        val list = body["singer"].obj()?.get("list").arr() ?: return emptyList()
        val out = LinkedHashMap<String, ArtistCard>()
        for (el in list) {
            val o = el.obj() ?: continue
            val mid = (str(o["singerMID"]).takeIf { it.isNotBlank() } ?: str(o["mid"])).takeIf { it.isNotBlank() } ?: continue
            val name = (str(o["singerName"]).takeIf { it.isNotBlank() } ?: str(o["name"])).takeIf { it.isNotBlank() } ?: continue
            out.putIfAbsent(
                mid,
                ArtistCard(
                    id = mid, name = name,
                    avatar = singerArt(mid).ifBlank { httpsUrl(str(o["singerPic"])) },
                    source = Src.QQ_ACCT
                )
            )
            if (out.size >= limit) break
        }
        return out.values.toList()
    }

    /** 全角→半角 + 小写 + 标点转空格 + 折叠空白（中文标点也视为分隔符） */
    fun normalizeText(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            val c = when {
                ch in '\uFF01'..'\uFF5E' -> (ch.code - 0xFEE0).toChar()
                ch == '\u3000' -> ' '
                else -> ch
            }
            sb.append(if (c.isLetterOrDigit()) c.lowercaseChar() else ' ')
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /** 歌单详情：root.req_0.data = {dirinfo:{title, songnum, picurl, desc, creator}, songlist:[...]}；[page] 从 1 开始 */
    fun parseDissInfo(root: JsonObject, fallback: CollectionCard, page: Int, pageSize: Int): CollectionDetail {
        val data = root["req_0"].obj()?.get("data").obj()
        val dir = data?.get("dirinfo").obj()
        val total = int(dir?.get("songnum")).let { if (it > 0) it else fallback.worksNum }
        val title = str(dir?.get("title")).ifBlank { fallback.title }
        val card = fallback.copy(
            title = title, source = Src.QQ_ACCT,
            artist = str(dir?.get("creator").obj()?.get("name")).ifBlank {
                str(dir?.get("nickname")).ifBlank { fallback.artist }
            },
            artwork = httpsUrl(str(dir?.get("picurl")).ifBlank { str(dir?.get("picurl2")) }).ifBlank { fallback.artwork },
            description = str(dir?.get("desc")).ifBlank { fallback.description },
            worksNum = total
        )
        val songs = data?.get("songlist").arr()?.mapNotNull { el -> QqCodec.normalizeSearchItem(el) } ?: emptyList()
        val isEnd = songs.isEmpty() || (page * pageSize >= total)
        return CollectionDetail(card = card, songs = songs, isEnd = isEnd, page = page)
    }
}
