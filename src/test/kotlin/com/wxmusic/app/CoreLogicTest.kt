package com.wxmusic.app

import com.wxmusic.app.core.CacheFreshness
import com.wxmusic.app.core.LocalPlaylist
import com.wxmusic.app.core.MyPlaylist
import com.wxmusic.app.core.PlaybackNav
import com.wxmusic.app.core.QqDiscoverCodec
import com.wxmusic.app.core.ShuffleNav
import com.wxmusic.app.core.Song
import com.wxmusic.app.core.Src
import com.wxmusic.app.data.KuwoClient
import com.wxmusic.app.data.KuwoFail
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 桌面端离线纯逻辑单测（与 Android v2.2.18–v2.2.25 的 CoreLogicTest / QqDiscoverCodecTest 同一组用例）：
 * MyPlaylist（迁移/保护/removeKeys/merge）、ShuffleNav（末尾/失同步/边界）、PlaybackNav 随机末尾、
 * CacheFreshness / KuwoClient 会员到期文案、QqDiscoverCodec 的 sheetsFromSearch/albumsFromSearch/singersFromSearch。
 */
class CoreLogicTest {
    private fun obj(s: String): JsonObject = Json.parseToJsonElement(s) as JsonObject

    // ------------------------------------------------------------ MyPlaylist（v2.2.18）

    @Test fun myPlaylist_migrateAndProtect() {
        val now = 1_000L
        val r1 = Song(source = Src.KUWO, id = "1", title = "A").copy(recordedAt = 300L)
        val r2 = Song(source = Src.KUWO, id = "2", title = "B").copy(recordedAt = 200L)
        val r3dup = Song(source = Src.KUWO, id = "1", title = "A").copy(recordedAt = 100L)
        val other = LocalPlaylist(id = "pl_x", name = "粤语金曲", songs = listOf(Song(source = Src.KUWO, id = "9", title = "Z")))
        val out = MyPlaylist.migrateRecords(listOf(r1, r2, r3dup), listOf(other), now)
        assertEquals(MyPlaylist.ID, out.first().id)
        assertEquals(MyPlaylist.NAME, out.first().name)
        assertEquals(listOf("1", "2"), out.first().songs.map { it.id })
        assertEquals(2, out.size)
        // 幂等
        val again = MyPlaylist.migrateRecords(listOf(r1, r2), out, now)
        assertEquals(2, again.first().songs.size)
        // ensure 把「我的歌单」提到首位并统一名称
        val mixed = listOf(other, LocalPlaylist(id = MyPlaylist.ID, name = "随便起", songs = emptyList()))
        val ensured = MyPlaylist.ensure(mixed, now)
        assertEquals(MyPlaylist.ID, ensured.first().id)
        assertEquals(MyPlaylist.NAME, ensured.first().name)
        // 系统歌单不可改名/删除
        assertFalse(MyPlaylist.canModify(MyPlaylist.ID))
        assertTrue(MyPlaylist.canModify("pl_x"))
        // 同名复用（忽略大小写/首尾空白）；名称是「我的歌单」时落到系统歌单
        val (pl1, created1) = MyPlaylist.byNameOrCreate("粤语金曲", out, "pl_new", now)
        assertEquals("pl_x", pl1.id); assertFalse(created1)
        val (pl2, created2) = MyPlaylist.byNameOrCreate(" 周杰伦 ", out, "pl_new", now)
        assertEquals("周杰伦", pl2.name); assertTrue(created2)
        val (pl3, created3) = MyPlaylist.byNameOrCreate("我的歌单", out, "pl_new", now)
        assertEquals(MyPlaylist.ID, pl3.id); assertFalse(created3)
    }

    @Test fun myPlaylist_removeKeys() {
        val a = Song(source = Src.KUWO, id = "1", title = "A")
        val b = Song(source = Src.KUWO, id = "2", title = "B")
        val c = Song(source = Src.WANGYI, id = "3", title = "C")
        val songs = listOf(a, b, c)
        val (r1, n1) = MyPlaylist.removeKeys(songs, listOf(a.key, b.key))
        assertEquals(2, n1); assertEquals(listOf(c.key), r1.map { it.key })
        val (r2, n2) = MyPlaylist.removeKeys(songs, listOf("kuwo|999"))
        assertEquals(0, n2); assertEquals(3, r2.size)
        assertEquals(0, MyPlaylist.removeKeys(songs, emptyList()).second)
        assertEquals(0, MyPlaylist.removeKeys(emptyList(), listOf(a.key)).second)
        val (r3, n3) = MyPlaylist.removeKeys(songs, songs.map { it.key })
        assertEquals(3, n3); assertTrue(r3.isEmpty())
    }

    @Test fun myPlaylist_merge() {
        val a = Song(source = Src.KUWO, id = "1", title = "A")
        val b = Song(source = Src.KUWO, id = "2", title = "B")
        val c = Song(source = Src.WANGYI, id = "3", title = "C")
        val mine = LocalPlaylist(id = MyPlaylist.ID, name = MyPlaylist.NAME, songs = listOf(a))
        val p1 = LocalPlaylist(id = "pl_a", name = "A 单", songs = listOf(a, b))
        val p2 = LocalPlaylist(id = "pl_b", name = "B 单", songs = listOf(b, c))
        val all = listOf(mine, p1, p2)
        val (out, res) = MyPlaylist.merge("pl_a", "pl_b", all)
        assertEquals(1, res.added)
        assertEquals(3, res.total)
        assertEquals(listOf(MyPlaylist.ID, "pl_b"), out.map { it.id })
        assertEquals(listOf("2", "3", "1"), out.first { it.id == "pl_b" }.songs.map { it.id })
        // 源是「我的歌单」：拒绝且不改变任何歌单
        val (out2, res2) = MyPlaylist.merge(MyPlaylist.ID, "pl_b", all)
        assertEquals(-1, res2.added)
        assertEquals(all, out2)
        assertEquals(0, MyPlaylist.merge("pl_a", "pl_x", all).second.added)
        assertEquals(0, MyPlaylist.merge("pl_a", "pl_a", all).second.added)
    }

    // ------------------------------------------------------------ ShuffleNav（v2.2.25）

    @Test fun shuffleNav_endOfRoundAndDesync() {
        val rnd = Random(42)
        val order = listOf(2, 0, 4, 1, 3)
        val curIdx = order[4]
        val st = ShuffleNav.next(5, curIdx, order, 4, rnd)!!
        assertTrue(st.index != curIdx)
        assertEquals(5, st.order.size)
        assertEquals(5, st.order.distinct().size)
        assertEquals(curIdx, st.order[0])
        assertEquals(1, st.cursor)
        assertEquals(st.index, st.order[st.cursor])
        var o = st.order; var c = st.cursor; var idx = st.index
        for (k in 0 until 4) {
            val nx = ShuffleNav.next(5, idx, o, c, rnd)!!
            assertTrue(nx.index != idx)
            o = nx.order; c = nx.cursor; idx = nx.index
        }
        val again = ShuffleNav.next(5, idx, o, c, rnd)!!
        assertTrue(again.index != idx)
        // 失同步自愈
        val d1 = ShuffleNav.next(5, 3, listOf(1, 2), 0, rnd)!!
        assertTrue(d1.index != 3 && d1.index in 0 until 5 && d1.order.size == 5)
        val d2 = ShuffleNav.next(5, 3, order, 99, rnd)!!
        assertTrue(d2.index != 3 && d2.index in 0 until 5)
        val d3 = ShuffleNav.next(5, 3, order, 0, rnd)!!
        assertTrue(d3.index != 3 && d3.order.size == 5 && d3.order[0] == 3)
        // 边界
        assertTrue(ShuffleNav.next(0, 0, emptyList(), 0, rnd) == null)
        assertEquals(0, ShuffleNav.next(1, 0, listOf(0), 0, rnd)!!.index)
        val mid = ShuffleNav.next(5, 4, listOf(2, 0, 4, 1, 3), 2, rnd)!!
        assertEquals(1, mid.index); assertEquals(3, mid.cursor)
        // 上一首
        val pv = ShuffleNav.prev(5, 1, listOf(2, 0, 4, 1, 3), 3, rnd)!!
        assertEquals(4, pv.index); assertEquals(2, pv.cursor)
        val pv0 = ShuffleNav.prev(5, 2, listOf(2, 0, 4, 1, 3), 0, rnd)!!
        assertEquals(2, pv0.index); assertEquals(0, pv0.cursor)
        val pvd = ShuffleNav.prev(5, 3, listOf(1, 2), 0, rnd)!!
        assertEquals(3, pvd.index); assertEquals(0, pvd.cursor); assertEquals(3, pvd.order[0])
    }

    @Test fun playbackNav_shuffleEndAndButtons() {
        // v2.2.25：随机模式下只要 size > 0 就允许上/下一首（末尾自动开新一轮）
        assertTrue(PlaybackNav.canNext(3, 0, true, 3, 0))
        assertTrue(PlaybackNav.canNext(3, 0, true, 3, 2))
        assertTrue(PlaybackNav.canNext(103, 102, true, 103, 102))
        assertTrue(PlaybackNav.canPrevious(3, 0, true, 3, 0))
        assertFalse(PlaybackNav.canNext(0, 0, true, 0, 0))
        assertTrue(PlaybackNav.canNext(1, 0, false, 0, -1))
        assertEquals(2, PlaybackNav.needUpcoming(1, 0))
        assertEquals(0, PlaybackNav.needUpcoming(3, 0))
    }

    // ------------------------------------------------------------ v2.2.14 CacheFreshness / Kuwo 文案

    @Test fun cacheFreshness_ttlAndVipMessage() {
        assertEquals(30 * 60_000L, CacheFreshness.urlMaxAgeMs("kuwo"))
        assertEquals(Long.MAX_VALUE, CacheFreshness.urlMaxAgeMs("wangyi"))
        assertEquals(20 * 60_000L, CacheFreshness.ekeyMaxAgeMs("kuwo"))
        assertTrue(!CacheFreshness.isStale(29 * 60_000L, CacheFreshness.urlMaxAgeMs("kuwo")))
        assertTrue(CacheFreshness.isStale(31 * 60_000L, CacheFreshness.urlMaxAgeMs("kuwo")))
        assertTrue(CacheFreshness.isStaleOnResume(16 * 60_000L))
        assertFalse(CacheFreshness.isStaleOnResume(14 * 60_000L))
        assertTrue(CacheFreshness.isVipExpiredMessage("会员账号已到期，请续费"))
        assertTrue(CacheFreshness.isVipExpiredMessage("您不是VIP会员"))
        assertTrue(CacheFreshness.isVipExpiredMessage("vip expired"))
        assertFalse(CacheFreshness.isVipExpiredMessage("未取到解密密钥"))
        assertTrue(CacheFreshness.friendlyExpiredMessage().contains("已过期"))
    }

    @Test fun kuwoParseResponse_vipMessageMapped() {
        val res = KuwoClient.parseResponse("""{"code":-1,"msg":"会员账号已到期"}""", "master")
        assertEquals(KuwoFail.NO_EKEY, res.fail)
        assertTrue(res.reason.contains("已过期") || res.reason.contains("降级"))
        assertFalse(res.reason.contains("会员"))
        val ok = KuwoClient.parseResponse("""{"code":200,"data":{"url":"http://car-er.kuwo.cn/x.mflac","ekey":"952","format":"mflac"}}""", "master")
        assertTrue(ok.link != null)
        assertEquals(KuwoFail.REGION, KuwoClient.parseResponse("""{"code":407,"msg":"not available in your region"}""", "master").fail)
    }

    // ------------------------------------------------------------ v2.2.17 QQ 分段搜索解析

    private val sheetRoot = obj("""
        {"req_0":{"code":0,"data":{"body":{"songlist":{"list":[
          {"dissid":"7021234567","dissname":"100首粤语金曲：重温港乐经典","song_count":100,
           "creator":{"name":"港乐研究所"},"imgurl":"https://p.qpic.cn/music_cover/abc/300?n=1",
           "listennum":12345678,"introduction":"经典粤语","createtime":"2019-05-01 12:00:00"},
          {"dissid":"7021234567","dissname":"重复项应被去重","song_count":1},
          {"dissid":"","dissname":"无 id 应跳过"},
          {"dissid":"7029999999","dissname":""}
        ]}}}}}
    """.trimIndent())

    @Test fun sheetsFromSearch_parsesAndDedupes() {
        val list = QqDiscoverCodec.sheetsFromSearch(sheetRoot)
        assertEquals(1, list.size)
        val c = list[0]
        assertEquals("7021234567", c.id)
        assertEquals("100首粤语金曲：重温港乐经典", c.title)
        assertEquals("港乐研究所", c.artist)
        assertEquals("https://p.qpic.cn/music_cover/abc/300", c.artwork)
        assertEquals("1234.6万", c.playCount)
        assertEquals("经典粤语", c.description)
        assertEquals(100, c.worksNum)
        assertEquals("2019-05-01", c.date)
        assertEquals(Src.QQ_ACCT, c.source)
        assertTrue(QqDiscoverCodec.sheetsFromSearch(obj("""{"req_0":{"data":{"body":{}}}}""")).isEmpty())
        assertTrue(QqDiscoverCodec.sheetsFromSearch(obj("""{}""")).isEmpty())
        // 「粤语金曲」关键词：标题命中
        assertTrue(QqDiscoverCodec.sheetsFromSearch(sheetRoot).any { it.title.contains("粤语金曲") })
    }

    private val albumRoot = obj("""
        {"req_0":{"code":0,"data":{"body":{"album":{"list":[
          {"albumMID":"000MkMni19ClKG","albumName":"叶惠美","singerName":"周杰伦","publicTime":"2003-07-31","song_count":11},
          {"albumMID":"000MkMni19ClKG","albumName":"重复项"},
          {"albumName":"缺 mid"},
          {"albumMID":"000OnlyMid"}
        ]}}}}}
    """.trimIndent())

    @Test fun albumsFromSearch_parsesAndDedupes() {
        val list = QqDiscoverCodec.albumsFromSearch(albumRoot)
        assertEquals(1, list.size)
        val c = list[0]
        assertEquals("000MkMni19ClKG", c.id)
        assertEquals("叶惠美", c.title)
        assertEquals("周杰伦", c.artist)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R500x500M000000MkMni19ClKG.jpg", c.artwork)
        assertEquals("2003-07-31", c.date)
        assertEquals(11, c.worksNum)
        assertTrue(QqDiscoverCodec.albumsFromSearch(obj("""{"data":{"body":{"album":{}}}}""")).isEmpty())
        assertTrue(QqDiscoverCodec.albumsFromSearch(obj("""{"req_0":null}""")).isEmpty())
    }

    private val singerRoot = obj("""
        {"req_0":{"code":0,"data":{"body":{"singer":{"list":[
          {"singerMID":"0025NhlN2yWrP4","singerName":"周杰伦","singerPic":"https://y.gtimg.cn/x.jpg"},
          {"singerMID":"0025NhlN2yWrP4","singerName":"重复"},
          {"singerName":"缺 mid"}
        ]}}}}}
    """.trimIndent())

    @Test fun singersFromSearch_parsesAndFallbacks() {
        val list = QqDiscoverCodec.singersFromSearch(singerRoot)
        assertEquals(1, list.size)
        assertEquals("0025NhlN2yWrP4", list[0].id)
        assertEquals("周杰伦", list[0].name)
        assertEquals(Src.QQ_ACCT, list[0].source)
        val alt = QqDiscoverCodec.singersFromSearch(obj("""{"body":{"singer":{"list":[{"mid":"m9","name":"某歌手"}]}}}"""))
        assertEquals("m9", alt.single().id)
        assertEquals("某歌手", alt.single().name)
        assertTrue(QqDiscoverCodec.singersFromSearch(obj("""{"req_0":{"data":{"body":{}}}}""")).isEmpty())
    }

    @Test fun playCountText_formats() {
        assertEquals("1.2亿", QqDiscoverCodec.playCountText(123_456_789L))
        assertEquals("8.6万", QqDiscoverCodec.playCountText(85_801L))
        assertEquals("999", QqDiscoverCodec.playCountText(999L))
        assertEquals("", QqDiscoverCodec.playCountText(0L))
    }
}
