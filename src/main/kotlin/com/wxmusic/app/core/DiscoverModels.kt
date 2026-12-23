package com.wxmusic.app.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 搜索对象的类型（万象 action=search&type=...） */
object SearchType {
    const val MUSIC = "music"
    const val ALBUM = "album"
    const val SHEET = "sheet"
    const val ARTIST = "artist"
}

/** 专辑 / 歌单 / 榜单 卡片 */
@Serializable
data class CollectionCard(
    val id: String,
    val title: String,
    val artist: String = "",
    val artwork: String = "",
    val description: String = "",
    val date: String = "",
    val worksNum: Int = 0,
    val playCount: String = "",
    val source: String = ""
)

/** 歌手卡片 */
@Serializable
data class ArtistCard(
    val id: String,
    val name: String,
    val avatar: String = "",
    val worksNum: Int = 0,
    val source: String = ""
)

/** 歌单/榜单/专辑详情 */
data class CollectionDetail(
    val card: CollectionCard,
    val songs: List<Song> = emptyList(),
    val isEnd: Boolean = true,
    val page: Int = 1
)

/** 榜单分组（topLists 返回 [{title, data:[{id,title,description?,coverImg}]}]） */
data class TopListGroup(val title: String, val lists: List<CollectionCard>)

/** 详情页类型（决定加载哪个 action） */
enum class DetailKind(val action: String) { ALBUM("albumInfo"), SHEET("sheetInfo"), TOP("topListDetail"), ARTIST("artistWorks") }

/**
 * 发现页分类主题：用「歌单搜索关键词 + 备用搜索词」在万象（酷我 0.5 积分/次）拉取歌单/专辑/单曲。
 * 每个主题的 keywords 会以 type=sheet 搜歌单（第一词），点开歌单再 sheetInfo 取歌。
 */
data class DiscoverTopic(val key: String, val label: String, val keywords: List<String>, val type: String = SearchType.SHEET, val fromWangyi: Boolean = false)

object DiscoverTopics {
    val LIST: List<DiscoverTopic> = listOf(
        DiscoverTopic("cantonese", "粤语金曲", listOf("粤语金曲", "粤语 经典")),
        DiscoverTopic("classic", "华语经典", listOf("华语经典", "经典老歌")),
        DiscoverTopic("retro", "怀旧老歌", listOf("怀旧老歌", "怀旧金曲")),
        DiscoverTopic("gangaotai", "港台金曲", listOf("港台金曲", "港台 经典")),
        DiscoverTopic("pop", "流行热歌", listOf("流行热歌", "热门歌曲")),
        DiscoverTopic("folk", "民谣", listOf("民谣", "民谣 精选")),
        DiscoverTopic("rock", "摇滚", listOf("摇滚", "摇滚 经典")),
        DiscoverTopic("light", "轻音乐", listOf("轻音乐", "纯音乐 轻音乐")),
        DiscoverTopic("guofeng", "古风", listOf("古风", "国风 古风")),
        DiscoverTopic("english", "英文经典", listOf("英文经典", "欧美经典")),
        DiscoverTopic("japanese", "日语", listOf("日语 经典", "日本 经典")),
        DiscoverTopic("korean", "韩语", listOf("韩语 热门", "韩国 流行")),
        DiscoverTopic("rap", "说唱", listOf("说唱", "中文说唱")),
        DiscoverTopic("acg", "ACG 动漫", listOf("动漫 歌曲", "ACG"))
    )

    fun byKey(key: String): DiscoverTopic = LIST.firstOrNull { it.key == key } ?: LIST.first()
}

/** 发现/搜索/详情响应的纯 Kotlin 解析（JVM 单测覆盖；兼容 kuwo / wangyi / migu 字段差异） */
object DiscoverCodec {
    private fun str(el: JsonElement?): String = when (el) {
        is JsonPrimitive -> el.contentOrNull.orEmpty()
        else -> ""
    }
    private fun int(el: JsonElement?, def: Int = 0): Int = str(el).toDoubleOrNull()?.toInt() ?: def

    private fun upgradeArt(art: String): String {
        var a = art.trim()
        if (a.startsWith("http://") && (a.contains("music.126.net") || a.contains("126.net"))) a = "https://" + a.removePrefix("http://")
        return a
    }

/** 解析专辑/歌单搜索结果（type=album|sheet） */
    fun parseCollectionSearch(source: String, obj: JsonObject, type: String): List<CollectionCard> {
        val arr = obj["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = firstNonBlank(str(o["id"]).takeIf { it.isNotBlank() }, str(o["albumId"]).takeIf { it.isNotBlank() }, str(o["sheetId"]).takeIf { it.isNotBlank() }) ?: return@mapNotNull null
            val title = firstNonBlank(str(o["title"]), str(o["name"]), str(o["albumName"]))?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val artist = firstNonBlank(str(o["artist"]), str(o["singer"]), str(o["nickname"]), str(o["creator"])).trim()
            val artwork = upgradeArt(firstNonBlank(str(o["artwork"]), str(o["coverImg"]), str(o["cover"]), str(o["pic"]), str(o["img"]), ""))
            CollectionCard(
                id = id, title = title, artist = artist, artwork = artwork,
                description = str(o["description"]).trim(),
                date = str(o["date"]).trim(),
                worksNum = int(o["worksNum"]).let { if (it > 0) it else int(o["songCount"]) },
                playCount = str(o["playCount"]).ifBlank { str(o["listenCount"]) },
                source = source
            )
        }
    }

    /** 解析歌手搜索结果（type=artist） */
    fun parseArtistSearch(source: String, obj: JsonObject): List<ArtistCard> {
        val arr = obj["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = firstNonBlank(str(o["id"]), str(o["artistId"]), str(o["mid"]))?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = firstNonBlank(str(o["name"]), str(o["artist"]), str(o["title"]))?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val avatar = upgradeArt(firstNonBlank(str(o["avatar"]), str(o["artwork"]), str(o["pic"]), str(o["coverImg"]), ""))
            ArtistCard(id = id, name = name, avatar = avatar, worksNum = int(o["worksNum"]).let { if (it > 0) it else int(o["songCount"]) }, source = source)
        }
    }

    /** 解析 albumInfo / sheetInfo 响应（顶层 musicList；kuwo sheetItem.title 常为空 → 由调用方用搜索卡片兜底） */
    fun parseDetail(source: String, kind: DetailKind, obj: JsonObject, fallbackCard: CollectionCard): CollectionDetail {
        val itemKey = when (kind) { DetailKind.ALBUM -> "albumItem"; DetailKind.SHEET -> "sheetItem"; DetailKind.TOP -> "topItem"; DetailKind.ARTIST -> "artistItem" }
        val item = obj[itemKey] as? JsonObject
        val card = fallbackCard.copy(
            id = firstNonBlank(item?.let { str(it["id"]) }, fallbackCard.id).ifBlank { fallbackCard.id },
            title = firstNonBlank(item?.let { str(it["title"]) }, fallbackCard.title).ifBlank { fallbackCard.title },
            artist = firstNonBlank(item?.let { str(it["artist"]) }, fallbackCard.artist).ifBlank { fallbackCard.artist },
            artwork = upgradeArt(firstNonBlank(item?.let { str(it["artwork"]) }, item?.let { str(it["coverImg"]) }, fallbackCard.artwork).ifBlank { fallbackCard.artwork }),
            description = firstNonBlank(item?.let { str(it["description"]) }, fallbackCard.description).ifBlank { fallbackCard.description },
            date = firstNonBlank(item?.let { str(it["date"]) }, item?.let { str(it["releaseDate"]) }, fallbackCard.date).ifBlank { fallbackCard.date },
            worksNum = int(item?.get("worksNum")).let { if (it > 0) it else fallbackCard.worksNum },
            source = source
        )
        val listEl = obj["musicList"] as? JsonArray ?: obj["data"] as? JsonArray ?: JsonArray(emptyList())
        val songs = listEl.mapNotNull { ApiCodec.normalizeItem(source, it) }
        // kuwo 的 albumInfo / sheetInfo 的 musicList 条目偶尔缺 artwork：用详情封面兜底
        val withArt = if (card.artwork.isNotBlank()) songs.map { if (it.artwork.isBlank()) it.copy(artwork = card.artwork) else it } else songs
        return CollectionDetail(card = card, songs = withArt, isEnd = (obj["isEnd"] as? JsonPrimitive)?.contentOrNull?.let { it != "false" && it != "0" } ?: true, page = 1)
    }

    /** 解析 artistWorks：{isEnd, data:[...]} */
    fun parseArtistWorks(source: String, obj: JsonObject, artist: ArtistCard, page: Int): CollectionDetail {
        val listEl = obj["data"] as? JsonArray ?: obj["musicList"] as? JsonArray ?: JsonArray(emptyList())
        val songs = listEl.mapNotNull { ApiCodec.normalizeItem(source, it) }
        val isEnd = (obj["isEnd"] as? JsonPrimitive)?.contentOrNull?.let { it != "false" && it != "0" } ?: true
        return CollectionDetail(card = CollectionCard(id = artist.id, title = artist.name, artist = "歌手", artwork = artist.avatar, worksNum = artist.worksNum, source = source), songs = songs, isEnd = isEnd, page = page)
    }

    /** 解析 topLists：顶层数组 [{title, data:[{id,title,description?,coverImg}]}] 或 {data:[...]} */
    fun parseTopLists(source: String, root: JsonElement): List<TopListGroup> {
        val arr = when (root) {
            is JsonArray -> root
            is JsonObject -> root["data"] as? JsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        val out = ArrayList<TopListGroup>()
        for (g in arr) {
            val go = g as? JsonObject ?: continue
            val title = str(go["title"]).ifBlank { "榜单" }
            val data = go["data"] as? JsonArray ?: continue
            val lists = data.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val id = str(o["id"]).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val t = str(o["title"]).ifBlank { str(o["name"]) }.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                CollectionCard(id = id, title = t, description = str(o["description"]).trim(), artwork = upgradeArt(firstNonBlank(str(o["coverImg"]), str(o["cover"]), str(o["artwork"]), "").orEmpty()), source = source)
            }
            if (lists.isNotEmpty()) out += TopListGroup(title, lists)
        }
        return out
    }

    /** 解析 topListDetail：{id, musicList:[...]} */
    fun parseTopDetail(source: String, obj: JsonObject, list: CollectionCard, page: Int = 1): CollectionDetail {
        val listEl = obj["musicList"] as? JsonArray ?: obj["data"] as? JsonArray ?: JsonArray(emptyList())
        // 过滤明显异常的条目（时长 0 或 <10 秒的短视频片段）
        val songs = listEl.mapNotNull { ApiCodec.normalizeItem(source, it) }.filter { it.title.isNotBlank() }
        return CollectionDetail(card = list.copy(source = source), songs = songs, isEnd = ((obj["isEnd"] as? JsonPrimitive)?.contentOrNull ?: "true") != "false", page = page)
    }

    private fun firstNonBlank(vararg v: String?): String = v.firstOrNull { !it.isNullOrBlank() } ?: ""
}

/** v2.0.1：搜索分段（专辑/歌单/歌手）的来源选择策略（纯逻辑，JVM 单测覆盖） */
object SegmentedSearchSource {
    const val QQ_ACCT_UNSUPPORTED_MSG = "QQ账号音源只支持按单曲搜索"
    /**
     * - 自动（auto）→ 酷我、网易云依次尝试（保持旧行为）
     * - 用户选中具体音源 → 只用该音源，不再静默回退到酷我
     * - QQ账号（qq_acct）只支持单曲 → 返回 null（由调用方给出可行动错误）
     * - 其它（含维护中的 qq）→ 交给 API 返回维护错误
     */
    fun sourcesFor(source: String): List<String>? = when (source) {
        Sources.AUTO -> listOf(Src.KUWO, Src.WANGYI)
        Src.QQ_ACCT -> listOf(source)   // v2.0.3：QQ 账号分段搜索由 DiscoverRepository 的 QQ 适配层处理
        else -> listOf(source)
    }
}
