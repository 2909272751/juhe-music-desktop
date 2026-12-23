package com.wxmusic.app.core

import kotlinx.serialization.json.JsonObject

/**
 * QQ 账号歌手页分页纯逻辑（v2.0.5，可 JVM 单测）：
 * `do_search_v2` 的翻页不能只递增 `page_id`，必须带上上一页 `meta.nextpage_start` 作为 `page_start`；
 * 匿名返回每页 30 首（第 2 页起 10 首），需按 `singer.mid` 过滤后去重、切片给 UI。
 */
object QqArtistPager {
    /** 每次「加载更多」返回给 UI 的条数 */
    const val PAGE_SIZE = 20
    /** 一次调用最多向后扫描的搜索页数（避免过滤后为空时无限翻页） */
    const val MAX_SCAN_PAGES = 8

    /** 去重合并（按 Song.key，保持已有顺序、新歌追加） */
    fun merge(existing: List<Song>, incoming: List<Song>): List<Song> {
        if (incoming.isEmpty()) return existing
        val seen = existing.mapTo(HashSet(existing.size * 2)) { it.key }
        val out = ArrayList<Song>(existing.size + incoming.size)
        out.addAll(existing)
        for (s in incoming) if (seen.add(s.key)) out.add(s)
        return out
    }

    /** 取第 [page] 页（1 开始） */
    fun slice(all: List<Song>, page: Int, pageSize: Int = PAGE_SIZE): List<Song> {
        val from = (page.coerceAtLeast(1) - 1) * pageSize
        if (from >= all.size) return emptyList()
        return all.subList(from, minOf(all.size, from + pageSize)).toList()
    }

    /** 下一页的 page_id（上游 nextpage<=0 时退化为 +1，仍会被 exhausted 拦住） */
    fun nextPageId(nextPage: Int, current: Int): Int = if (nextPage > 0) nextPage else current + 1

    /**
     * 是否已无更多搜索页：nextpage<=0 → 到底；
     * 主接口（desktop，page_num 翻页）没有 nextpage_start，nextPage>0 即还有下一页；
     * 旧接口若给了 cursor 但为空对象，也视为到底。
     */
    fun isExhausted(nextPage: Int, nextStart: JsonObject?): Boolean {
        if (nextPage <= 0) return true
        if (nextStart == null) return false
        val t = nextStart.toString().trim()
        return t == "{}" || t == "null"
    }

    /** UI 的 isEnd：搜索已到底且累计结果不超过当前页末 */
    fun isEnd(all: List<Song>, page: Int, exhausted: Boolean, pageSize: Int = PAGE_SIZE): Boolean =
        exhausted && all.size <= page.coerceAtLeast(1) * pageSize
}
