package com.wxmusic.app.data

import com.wxmusic.app.core.CollectionCard
import com.wxmusic.app.core.DetailKind
import com.wxmusic.app.core.RecommendLogic
import com.wxmusic.app.core.RecommendSources
import com.wxmusic.app.core.Sources
import com.wxmusic.app.core.SearchLogic
import com.wxmusic.app.core.SearchType
import com.wxmusic.app.core.Song
import com.wxmusic.app.core.Src
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 相似歌曲 / 智能续播推荐仓库（v1.4.0）：
 * - 同歌手：以种子歌手名搜最便宜的源（酷我 0.5 积分）；同歌手候选直接合格，同一歌手最多 2 首
 * - 同语种歌单：种子为粤语/日语/韩语/英文歌手时，召回对应「经典歌单」前 80 首（可信候选，按天缓存）
 * - 其他歌手：只有同专辑 / 标题相关 / 已入库才合格（仅同语种不再放行）
 * - 热门兜底：候选不足时用热歌榜（topLists → topListDetail，1 小时缓存，约 0–0.5 积分）中同语种的歌补足，
 *   并标注来源（同歌手 / 同语种歌单 / 同专辑 / 热门 / 相似）
 * - 结果按「种子 key」缓存当天，同一首歌重复请求不再消耗积分
 */
class RecommendRepository(
    private val api: ApiClient,
    private val ledger: PointLedger,
    private val store: LibraryStore,
    /** v2.2.11：读取设置里的默认音源（生成推荐时实时读取） */
    private val defaultSourceProvider: () -> String = { Sources.AUTO },
    /** v2.2.11：QQ 账号搜索（0 积分；默认源为 qq_acct 时使用） */
    private val qqSearch: (suspend (String) -> List<Song>)? = null
) {
    private data class Entry(val list: List<Song>, val day: String)
    private val cache = ConcurrentHashMap<String, Entry>()
    private fun today(): String { val c = java.util.Calendar.getInstance(); return "${c.get(java.util.Calendar.YEAR)}-${c.get(java.util.Calendar.DAY_OF_YEAR)}" }

    /** 某个推荐缓存键当天是否已有结果（UI 据此显示「缓存命中 0 积分」） */
    fun peekCached(key: String): Boolean = cache[key]?.takeIf { it.day == today() } != null

    fun clearCache() = cache.clear()

    /**
     * 取与 [seed] 相似的歌曲（最多 [limit] 首，不含种子自身与 [exclude] 里的歌）；结果带 recSource 来源标注。
     * 成本：1–2 次单源搜索（酷我 0.5 积分/次）+ 可选语种歌单（按天缓存）+ 热歌榜兜底（1h 缓存）。
     */
    suspend fun similar(seed: Song, limit: Int = 8, exclude: List<Song> = emptyList()): List<Song> = withContext(Dispatchers.IO) {
        val pref = RecommendSources.normalize(defaultSourceProvider())
        val ck = RecommendSources.cacheKey(seed.key + "|" + (seed.artist + seed.title).hashCode(), pref)
        val hit = cache[ck]?.takeIf { it.day == today() }?.list
        val recorded = store.records.value.map { it.key }.toHashSet()
        val excludeKeys = exclude.map { it.key }.toHashSet()
        if (hit != null) return@withContext hit.filter { it.key !in excludeKeys }.take(limit)
        val artistMain = seed.artist.split('/', '&', '、', ',').firstOrNull()?.trim().orEmpty()
        val pool = LinkedHashMap<String, Song>()
        val trusted = HashSet<String>()
        val hot = HashSet<String>()
        // 1) 同歌手（歌手名搜索）；年代明确的种子追加一次「歌手 + 年代/经典」关键词限制，避免混入跨年代热歌
        if (artistMain.length >= 2 && !artistMain.contains("未知")) {
            val era = RecommendLogic.eraOf(seed)
            val eraKw = when (era) { "80s" -> "80年代"; "90s" -> "90年代"; "70s" -> "70年代"; "classic" -> "经典"; else -> null }
            val q = if (eraKw != null) "$artistMain $eraKw" else artistMain
            val first = searchByDefault(q, pref)
            val base = if (first.isNotEmpty()) first else searchByDefault(artistMain, pref)
            for (s in base) pool.putIfAbsent(s.key, s)
        }
        // 2) 同语种经典歌单（可信候选）
        val sheetKw = localeSheetKeyword(seed)
        if (sheetKw != null) {
            for (s in localeSheetSongs(sheetKw, pref)) { pool.putIfAbsent(s.key, s); trusted += s.key }
        }
        // 3) 热门榜兜底（同语种热门）
        for (s in hotSongs(pref)) { if (pool.putIfAbsent(s.key, s) == null) hot += s.key }
        // 排名（只保留合格候选）；热门只占少量基础分，强相关仍排在前面
        val ranked10 = RecommendLogic.rank(seed, pool.values.toList(), emptySet(), recorded, maxOf(limit.coerceAtLeast(10), 16), jitterSeed = 0L, trustedKeys = trusted, hotKeys = hot)
            .map { it.copy(recSource = RecommendLogic.sourceOf(seed, it, trusted, hot)) }
        if (ranked10.isNotEmpty()) cache[ck] = Entry(ranked10, today())
        ranked10.filter { it.key !in excludeKeys }.take(limit)
    }

    /** 种子语种 → 经典歌单关键词 */
    fun localeSheetKeyword(seed: Song): String? = when (RecommendLogic.localeOf(seed)) {
        "cantonese" -> "粤语金曲"
        "japanese" -> "日语 经典"
        "korean" -> "韩语 热门"
        "english" -> "英文经典"
        else -> null
    }

    private suspend fun similarInternal(seed: Song, history: List<HistoryEntry>, limit: Int): List<Song> {
        val pref = RecommendSources.normalize(defaultSourceProvider())
        val ck = RecommendSources.cacheKey("seed|" + seed.key + "|" + (seed.artist + seed.title).hashCode(), pref)
        val recorded = store.records.value.map { it.key }.toHashSet()
        val excludeKeys = history.map { it.song.key }.toHashSet()
        val hit = cache[ck]?.takeIf { it.day == today() }?.list
        if (hit != null) return hit.filter { it.key !in excludeKeys }.take(limit)
        val pool = LinkedHashMap<String, Song>()
        val trusted = HashSet<String>()
        val hot = HashSet<String>()
        val artistMain = seed.artist.split('/', '&', '、', ',').firstOrNull()?.trim().orEmpty()
        if (artistMain.length >= 2 && !artistMain.contains("未知")) {
            val era = RecommendLogic.eraOf(seed)
            val eraKw = when (era) { "80s" -> "80年代"; "90s" -> "90年代"; "70s" -> "70年代"; "classic" -> "经典"; else -> null }
            val q = if (eraKw != null) "$artistMain $eraKw" else artistMain
            val first = searchByDefault(q, pref)
            val base = if (first.isNotEmpty()) first else searchByDefault(artistMain, pref)
            for (s in base) pool.putIfAbsent(s.key, s)
        }
        // 语种增强：种子为粤语/日语/韩语/英文歌手时，把对应「经典歌单」的前若干首也作为候选（歌单按天缓存，只在当天首次多花约 1 积分）
        val sheetKw = localeSheetKeyword(seed)
        if (sheetKw != null) {
            for (s in localeSheetSongs(sheetKw, pref)) { pool.putIfAbsent(s.key, s); trusted += s.key }
        }
        // 热门榜兜底（1h 缓存）：候选不足时补足同语种热门
        for (s in hotSongs(pref)) { if (pool.putIfAbsent(s.key, s) == null) hot += s.key }
        val ranked10 = RecommendLogic.rank(seed, pool.values.toList(), emptySet(), recorded, 16, jitterSeed = 0L, trustedKeys = trusted, hotKeys = hot)
            .map { it.copy(recSource = RecommendLogic.sourceOf(seed, it, trusted, hot)) }
        if (ranked10.isNotEmpty()) cache[ck] = Entry(ranked10, today())
        return ranked10.filter { it.key !in excludeKeys }.take(limit)
    }

    /** 语种经典歌单：酷我 type=sheet 搜第一个歌单（约 0.5 积分）→ sheetInfo 取歌（约 0.5 积分）；结果按天缓存，失败静默返回空 */
    private val localeSheets = ConcurrentHashMap<String, Pair<List<Song>, String>>()
    private suspend fun localeSheetSongs(keyword: String, pref: String = Sources.AUTO): List<Song> {
        // v2.2.11：歌单能力仅万象源提供；QQ 账号默认源不做语种歌单（用歌手搜索即可），auto 用最便宜源酷我
        val src = when (val n = RecommendSources.normalize(pref)) {
            Src.QQ_ACCT -> return emptyList()
            Sources.AUTO -> Src.KUWO
            else -> n
        }
        val ck = "$src|$keyword"
        localeSheets[ck]?.takeIf { it.second == today() }?.let { return it.first }
        return try {
            if (Sources.isWxApi(src)) ledger.addSearch(src)
            val sheets = api.searchCollections(src, keyword, SearchType.SHEET, 1)
            val best = sheets.firstOrNull { it.worksNum >= 20 || it.worksNum == 0 } ?: sheets.firstOrNull() ?: return emptyList()
            if (Sources.isWxApi(src)) ledger.addSearch(src)
            val d = api.collectionDetail(src, DetailKind.SHEET, best.id, best, 1)
            val list = d.songs.take(80)
            if (list.isNotEmpty()) localeSheets[ck] = list to today()
            list
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 热歌榜（兜底候选）：topLists → 找「热歌榜」（找不到取第一个榜单）→ topListDetail 前 60 首；缓存 1 小时 */
    private val hotCache = ConcurrentHashMap<String, Pair<List<Song>, Long>>()
    suspend fun hotSongs(pref: String = Sources.AUTO): List<Song> {
        // v2.2.11：榜单仅万象源提供；QQ 账号默认源跳过热歌榜兜底（返回空），auto 用酷我
        val src = when (val n = RecommendSources.normalize(pref)) {
            Src.QQ_ACCT -> return emptyList()
            Sources.AUTO -> Src.KUWO
            else -> n
        }
        hotCache[src]?.let { (list, exp) -> if (exp > System.currentTimeMillis()) return list }
        return try {
            val groups = api.topLists(src)
            val lists = groups.flatMap { it.lists }
            val card: CollectionCard = lists.firstOrNull { it.title.contains("热歌") } ?: lists.firstOrNull() ?: return emptyList()
            if (Sources.isWxApi(src)) ledger.addSearch(src)
            val d = api.topListDetail(src, card.id, card)
            val list = d.songs.filter { it.title.isNotBlank() }.take(60)
            if (list.isNotEmpty()) hotCache[src] = list to (System.currentTimeMillis() + 3_600_000L)
            list
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** v2.2.11：按设置里的默认音源搜索（QQ 账号 0 积分走 QQ 搜索；具体源优先，失败/空回退最便宜源；auto 用最便宜顺序） */
    suspend fun searchByDefault(keyword: String, pref: String = defaultSourceProvider()): List<Song> {
        val n = RecommendSources.normalize(pref)
        if (n == Src.QQ_ACCT) {
            val q = qqSearch ?: return emptyList()
            return try {
                q(keyword)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
        }
        for (src in RecommendSources.candidates(n)) {
            try {
                if (Sources.isWxApi(src)) ledger.addSearch(src)
                val list = api.search(src, keyword, 1)
                if (list.isNotEmpty()) return list

            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {

                // 换下一个来源
            }
        }
        return emptyList()
    }

    /** 兼容旧调用：按当前默认源搜索 */
    private suspend fun searchCheapest(keyword: String): List<Song> = searchByDefault(keyword)

}
