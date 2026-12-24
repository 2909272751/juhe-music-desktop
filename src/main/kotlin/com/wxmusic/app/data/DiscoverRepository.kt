package com.wxmusic.app.data

import com.wxmusic.app.core.ApiException
import com.wxmusic.app.core.ArtistCard
import com.wxmusic.app.core.CollectionCard
import com.wxmusic.app.core.CollectionDetail
import com.wxmusic.app.core.DetailKind
import com.wxmusic.app.core.QqDiscoverCodec
import com.wxmusic.app.core.SearchType
import com.wxmusic.app.core.Song
import com.wxmusic.app.core.Src
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 搜索分段 / 详情页数据仓库（v1.9.0：发现页已移除，仅保留搜索页「专辑/歌单/歌手」分段与详情覆盖层所需）：
 * - 搜索分段：专辑/歌单（酷我，回退网易云）、歌手（酷我，回退网易云；1h 缓存）
 * - 榜单/专辑/歌单/歌手详情与歌手作品分页（30 分钟–1 小时缓存）
 * - 失败抛出可行动错误 [DiscoverError]；返回值附带是否命中缓存 [Fetched]，UI 据此提示「缓存命中 · 0 积分」。
 */
class DiscoverRepository(
    private val api: ApiClient,
    val ledger: PointLedger,
    /** QQ 账号音源（官方直连，0 积分）：专辑/歌单/歌手分段走 QQ 官方接口适配（v2.0.3） */
    private val qq: QqClient? = null,
    private val qqAccount: QqAccount? = null
) {

    /** 可行动错误：message 直接给用户看；offline / auth / points 供 UI 选择提示语气 */
    class DiscoverError(val title: String, val msg: String, val auth: Boolean = false, val offline: Boolean = false, val cause2: Throwable? = null) : Exception(msg, cause2)

    /** 带缓存命中标记的结果值 */
    data class Fetched<T>(val value: T, val fromCache: Boolean)

    private data class CacheEntry(val value: Any, val expiry: Long)
    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val ttl = 3_600_000L
    private val detailTtl = 1_800_000L
    private fun get(key: String): Any? = cache[key]?.let { if (it.expiry > System.currentTimeMillis()) it.value else { cache.remove(key); null } }
    private fun put(key: String, value: Any, ttlMs: Long = ttl) { cache[key] = CacheEntry(value, System.currentTimeMillis() + ttlMs) }
    fun clearCache() = cache.clear()

    /** 该 key 是否命中缓存（不触发网络）；UI 在重新进入页面时可显示「缓存命中 · 0 积分」 */
    fun peekCached(key: String): Boolean = get(key) != null

    /**
     * 统一失败包装：CancellationException 继续抛出；ApiException：
     * - 鉴权失败（Key 无效/未填）→ 引导去设置填写 Key
     * - 网络不可用/超时 → 提示检查网络后重试
     * - 其他 → 带上游原因，提示稍后重试
     */
    private fun fail(e: Throwable, what: String): Nothing {
        when (e) {
            is DiscoverError -> throw e
            is ApiException -> throw when {
                e.isAuth -> DiscoverError("API Key 无效", "请到「设置」填写有效的万象数据 API Key 后重试", auth = true, cause2 = e)
                e.msg.contains("网络") || e.msg.contains("超时") || e.msg.contains("连接") ->
                    DiscoverError("网络不可用", "${e.msg}（$what）", offline = true, cause2 = e)
                else -> DiscoverError("加载失败", "$what 失败：${e.msg}（可点重试，不重复扣费）", cause2 = e)
            }
            else -> {
                val msg = e.message.orEmpty()
                val offline = msg.contains("Unable to resolve host") || msg.contains("timeout", true) || msg.contains("Failed to connect", true) || e is java.io.IOException
                throw DiscoverError(if (offline) "网络不可用" else "加载失败", if (offline) "网络连接失败，请检查网络后重试（$what）" else "$what 失败：${msg.ifBlank { e.javaClass.simpleName }}（可点重试）", offline = offline, cause2 = e)
            }
        }
    }

    /** 多源依次尝试：空结果/异常时换下一个源；全部失败抛出最后一次的可行动错误 */
    private inline fun <T> trySources(what: String, sources: List<String>, block: (String) -> List<T>): List<T> {
        var lastErr: Throwable? = null
        for (src in sources) {
            try {
                val r = block(src)
                if (r.isNotEmpty()) return r
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastErr = e
                // 鉴权失败换源也没用，直接抛
                if (e is ApiException && e.isAuth) fail(e, what)
            }
        }
        if (lastErr != null) fail(lastErr, what)
        return emptyList()
    }

    suspend fun topDetail(source: String, card: CollectionCard): Fetched<CollectionDetail> = withContext(Dispatchers.IO) {
        val key = "top|$source|${card.id}"
        get(key)?.let { return@withContext Fetched(it as CollectionDetail, true) }
        val d = try { api.topListDetail(source, card.id, card) } catch (e: CancellationException) { throw e } catch (e: Throwable) { fail(e, "加载榜单《${card.title}》") }
        if (d.songs.isNotEmpty()) put(key, d, ttl)
        Fetched(d, false)
    }

    /** 专辑/歌单搜索（按用户选中的音源；自动=酷我→网易云）；1h 缓存 */
    suspend fun searchCollections(keyword: String, type: String, page: Int = 1, source: String = com.wxmusic.app.core.Sources.AUTO): Fetched<List<CollectionCard>> = withContext(Dispatchers.IO) {
        val key = "col|$type|$source|$page|$keyword"
        get(key)?.let { return@withContext Fetched(it as List<CollectionCard>, true) }
        if (source == Src.QQ_ACCT) {
            val out = try {
                qqCollections(keyword, type)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                fail(e, if (type == SearchType.ALBUM) "搜索 QQ 专辑" else "搜索 QQ 歌单")
            }
            if (out.isNotEmpty()) put(key, out)
            return@withContext Fetched(out, false)
        }
        val label = if (type == "album") "专辑" else "歌单"
        val res = trySources("搜索$label", collectionSources(source)) { src ->
            ledger.addSearch(src)
            api.searchCollections(src, keyword, type, page)
        }
        if (res.isNotEmpty()) put(key, res)
        Fetched(res, false)
    }

    /** 歌手搜索（按用户选中的音源；自动=酷我→网易云）；1h 缓存 */
    suspend fun searchArtists(keyword: String, page: Int = 1, source: String = com.wxmusic.app.core.Sources.AUTO): Fetched<List<ArtistCard>> = withContext(Dispatchers.IO) {
        val key = "artist|$source|$page|$keyword"
        get(key)?.let { return@withContext Fetched(it as List<ArtistCard>, true) }
        if (source == Src.QQ_ACCT) {
            val out = try {
                qqArtists(keyword)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                fail(e, "搜索 QQ 歌手")
            }
            if (out.isNotEmpty()) put(key, out)
            return@withContext Fetched(out, false)
        }
        val res = trySources("搜索歌手", collectionSources(source)) { src ->
            ledger.addSearch(src)
            api.searchArtists(src, keyword, page)
        }
        if (res.isNotEmpty()) put(key, res)
        Fetched(res, false)
    }

    /**
     * 专辑/歌单/歌手搜索的来源选择（策略见 core/SegmentedSearchSource）：
     * - 自动 → 酷我、网易云依次尝试；具体音源 → 只用该源；QQ账号 → 明确报错引导切换
     */
    private fun collectionSources(source: String): List<String> =
        com.wxmusic.app.core.SegmentedSearchSource.sourcesFor(source)
            ?: throw DiscoverError("该音源不支持", com.wxmusic.app.core.SegmentedSearchSource.QQ_ACCT_UNSUPPORTED_MSG)

    /** 专辑 / 歌单 / 榜单 详情（缓存 30 分钟，命中 0 积分） */
    suspend fun detail(kind: DetailKind, source: String, card: CollectionCard, page: Int = 1): Fetched<CollectionDetail> = withContext(Dispatchers.IO) {
        val key = "detail|${kind.name}|$source|${card.id}|$page"
        get(key)?.let { return@withContext Fetched(it as CollectionDetail, true) }
        val what = when (kind) { DetailKind.ALBUM -> "加载专辑《${card.title}》"; DetailKind.SHEET -> "加载歌单《${card.title}》"; DetailKind.TOP -> "加载榜单《${card.title}》"; DetailKind.ARTIST -> "加载歌手页" }
        if (source == Src.QQ_ACCT) {
            val d = try {
                when (kind) {
                    DetailKind.ALBUM -> qqAlbum(card)
                    DetailKind.SHEET -> qqSheet(card, page)
                    DetailKind.ARTIST -> qqArtistWorks(card.id, card.title, page)
                    DetailKind.TOP -> throw DiscoverError("QQ 账号音源暂无榜单", "QQ 账号音源没有榜单入口，可切换到酷我/网易云/咪咕查看榜单")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                fail(e, what)
            }
            if (d.songs.isNotEmpty()) put(key, d, detailTtl)
            return@withContext Fetched(d, false)
        }
        val d = try { api.collectionDetail(source, kind, card.id, card, page) } catch (e: CancellationException) { throw e } catch (e: Throwable) { fail(e, what) }
        if (d.songs.isNotEmpty()) put(key, d, detailTtl)
        Fetched(d, false)
    }

    // ------------------------------------------------------------ QQ 账号分段搜索/详情适配（v2.0.3）

    private fun requireQq(): QqClient = qq ?: throw DiscoverError("QQ 账号音源不可用", "QQ 账号模块未初始化，请重启应用后重试")

    /**
     * QQ 专辑搜索：单曲搜索结果的 album 聚合 + smartbox 联想专辑（QQ 官方已关闭匿名专辑搜索接口）。
     * 返回的卡片 id 是 albumMid，点开走 GetAlbumSongList（匿名可用，完整曲目）。
     */
    /** QQ 歌单广场热门（与关键词无关，仅在用户点「查看热门歌单」时展示，UI 会明确标注） */
    suspend fun qqHotPlaylists(): Fetched<List<CollectionCard>> = withContext(Dispatchers.IO) {
        val key = "col|${SearchType.SHEET}|${Src.QQ_ACCT}|hot"
        get(key)?.let { return@withContext Fetched(it as List<CollectionCard>, true) }
        val out = try {
            QqDiscoverCodec.parseDissSquare(requireQq().dissSquare())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            fail(e, "加载 QQ 热门歌单")
        }
        if (out.isNotEmpty()) put(key, out)
        Fetched(out, false)
    }

    /** QQ 搜索（v2.2.2 起）需要登录：未登录直接给出可行动错误，避免静默空列表 */
    private suspend fun requireQqCred(): com.wxmusic.app.core.QqCredential? {
        val acc = qqAccount ?: return null
        if (!acc.isLoggedIn) throw DiscoverError("QQ 音乐未登录", "请到「设置 → QQ 音乐账号」扫码或粘贴 Cookie 登录后再搜索（QQ 账号音源 0 积分）", auth = true)
        return acc.ensureFresh()
    }

    private suspend fun qqCollections(keyword: String, type: String): List<CollectionCard> {
        val q = requireQq()
        // 歌单：未登录时官方关键词搜索不可用（匿名返回空），回退歌单广场（匿名可用，不报错）；专辑：与旧行为一致要求登录
        val cred = if (type == SearchType.ALBUM) requireQqCred() else runCatching { requireQqCred() }.getOrNull()
        val out = LinkedHashMap<String, CollectionCard>()
        if (type == SearchType.ALBUM) {
            // v2.2.17：先用官方 desktop 专辑搜索（search_type=2）；失败再用 smartbox + 单曲聚合兜底
            if (cred != null) runCatching { QqDiscoverCodec.albumsFromSearch(q.searchAlbums(keyword, 1, cred)) }.getOrNull()?.forEach { out.putIfAbsent(it.id, it) }
            if (out.isEmpty()) {
                runCatching { q.searchSmartbox(keyword) }.getOrNull()?.let { QqDiscoverCodec.parseSmartbox(it).first.forEach { c -> out.putIfAbsent(c.id, c) } }
                runCatching { q.search(keyword, 1, cred = cred) }.getOrNull()?.let { root -> QqDiscoverCodec.albumsFromSongSearch(root).forEach { out.putIfAbsent(it.id, it) } }
            }
            return out.values.toList()
        }
        // v2.2.17：歌单改用官方 desktop 关键词搜索（search_type=3 → body.songlist），之前扫歌单广场前 60 条导致几乎搜不到；
        // 官方接口失败/为空时再回退到歌单广场本地匹配（旧行为）。
        if (cred != null) runCatching { QqDiscoverCodec.sheetsFromSearch(q.searchSheets(keyword, 1, cred)) }.getOrNull()?.forEach { out.putIfAbsent(it.id, it) }
        if (out.isEmpty()) {
            val square = runCatching { q.dissSquare().let { QqDiscoverCodec.parseDissSquare(it) } }.getOrNull() ?: emptyList()
            out.putAll(QqDiscoverCodec.filterDissSquare(square, keyword).associateBy { it.id })
        }
        return out.values.toList()
    }

    /** QQ 歌手搜索：v2.2.17 先用官方 desktop 歌手搜索（search_type=1）；失败再用 smartbox + 单曲聚合兜底 */
    private suspend fun qqArtists(keyword: String): List<ArtistCard> {
        val q = requireQq()
        val cred = requireQqCred()
        val out = LinkedHashMap<String, ArtistCard>()
        if (cred != null) runCatching { QqDiscoverCodec.singersFromSearch(q.searchSingers(keyword, 1, cred)) }.getOrNull()?.forEach { out.putIfAbsent(it.id, it) }
        if (out.isEmpty()) {
            runCatching { q.searchSmartbox(keyword) }.getOrNull()?.let { root -> QqDiscoverCodec.parseSmartbox(root).second.forEach { a -> out.putIfAbsent(a.id, a) } }
            runCatching { q.search(keyword, 1, cred = cred) }.getOrNull()?.let { root -> QqDiscoverCodec.artistsFromSongSearch(root).forEach { out.putIfAbsent(it.id, it) } }
        }
        return out.values.toList()
    }

    private suspend fun qqAlbum(card: CollectionCard): CollectionDetail {
        val root = requireQq().albumDetail(card.id)
        return QqDiscoverCodec.parseAlbumDetail(root, card)
    }

    private suspend fun qqSheet(card: CollectionCard, page: Int): CollectionDetail {
        val root = requireQq().dissInfo(card.id, page, 100)
        return QqDiscoverCodec.parseDissInfo(root, card, page, 100)
    }

    /** QQ 歌手作品：按歌手名搜单曲，只保留演唱者 mid 匹配的曲目（官方未开放匿名歌手歌曲列表接口） */
    private class QqArtistCursor {
        val songs = ArrayList<Song>()
        var nextPageId = 1
        var nextPageStart: kotlinx.serialization.json.JsonObject? = null
        var exhausted = false
    }
    private val qqArtistCursors = ConcurrentHashMap<String, QqArtistCursor>()
    private val qqArtistMutex = kotlinx.coroutines.sync.Mutex()

    /**
     * QQ 歌手作品（v2.0.5）：沿 `nextpage_start` cursor 翻页，按 `singer.mid` 过滤后去重累计，
     * 每次返回一页（[com.wxmusic.app.core.QqArtistPager.PAGE_SIZE] 首）；如过滤后不足会继续向后扫描（最多 8 页）。
     */
    private suspend fun qqArtistWorks(singerMid: String, singerName: String, page: Int): CollectionDetail {
        val q = requireQq()
        val key = "$singerMid|$singerName"
        val st = qqArtistCursors.getOrPut(key) { QqArtistCursor() }
        val cred = requireQqCred()
        qqArtistMutex.withLock {
            var guard = 0
            val target = page * com.wxmusic.app.core.QqArtistPager.PAGE_SIZE
            while (!st.exhausted && st.songs.size < target && guard < com.wxmusic.app.core.QqArtistPager.MAX_SCAN_PAGES) {
                guard++
                val root = q.search(singerName, st.nextPageId, st.nextPageStart, cred = cred)
                val pg = com.wxmusic.app.core.QqCodec.parseSearch(root, st.nextPageId)
                val found = QqDiscoverCodec.songsBySinger(root, singerMid)
                val merged = com.wxmusic.app.core.QqArtistPager.merge(st.songs, found)
                st.songs.clear(); st.songs.addAll(merged)
                st.nextPageId = com.wxmusic.app.core.QqArtistPager.nextPageId(pg.nextPage, st.nextPageId)
                st.nextPageStart = pg.nextPageStart
                st.exhausted = com.wxmusic.app.core.QqArtistPager.isExhausted(pg.nextPage, pg.nextPageStart)
            }
        }
        val slice = com.wxmusic.app.core.QqArtistPager.slice(st.songs, page)
        val card = CollectionCard(id = singerMid, title = singerName, artist = "歌手", artwork = QqDiscoverCodec.singerArt(singerMid), worksNum = st.songs.size, source = Src.QQ_ACCT)
        val isEnd = slice.isEmpty() || com.wxmusic.app.core.QqArtistPager.isEnd(st.songs, page, st.exhausted)
        return CollectionDetail(card = card, songs = slice, isEnd = isEnd, page = page)
    }

    /** 歌手作品分页（30 分钟缓存） */
    suspend fun artistWorks(artist: ArtistCard, page: Int): Fetched<CollectionDetail> = withContext(Dispatchers.IO) {
        val key = "works|${artist.source}|${artist.id}|$page"
        get(key)?.let { return@withContext Fetched(it as CollectionDetail, true) }
        if (artist.source == Src.QQ_ACCT) {
            val d = try { qqArtistWorks(artist.id, artist.name, page) } catch (e: CancellationException) { throw e } catch (e: Throwable) { fail(e, "加载歌手「${artist.name}」的作品") }
            if (d.songs.isNotEmpty()) put(key, d, detailTtl)
            return@withContext Fetched(d, false)
        }
        val card = CollectionCard(id = artist.id, title = artist.name, artist = "歌手", artwork = artist.avatar, worksNum = artist.worksNum, source = artist.source)
        val d = try { api.collectionDetail(artist.source, DetailKind.ARTIST, artist.id, card, page) } catch (e: CancellationException) { throw e } catch (e: Throwable) { fail(e, "加载歌手「${artist.name}」的作品") }
        if (d.songs.isNotEmpty()) put(key, d, detailTtl)
        Fetched(d, false)
    }
}
