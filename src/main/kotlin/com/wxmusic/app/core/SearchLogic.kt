package com.wxmusic.app.core

/** 搜索结果合并 / 排序 / 分页附带的纯逻辑 */
object SearchLogic {
    data class Ranked(val song: Song, val score: Double, val srcOrder: Int, val seq: Int)

    /**
     * 多源结果合并：
     * - 按规范化 title|artist 去重（保留先出现的，自动模式下 kuwo > wangyi > migu）
     * - 按评分从高到低，同分按来源顺序、再按原顺序
     */
    fun merge(query: String, lists: List<Pair<String, List<Song>>>): List<Song> {
        val seen = HashSet<String>()
        val ranked = ArrayList<Ranked>()
        var seq = 0
        for ((src, items) in lists) {
            val ord = Sources.AUTO_KEYS.indexOf(src).let { if (it < 0) 9 else it }
            for (it in items) {
                val k = it.normKey
                if (!seen.add(k)) continue
                ranked += Ranked(it, Text.score(query, it), ord, seq++)
            }
        }
        return ranked.sortedWith(compareByDescending<Ranked> { it.score }.thenBy { it.srcOrder }.thenBy { it.seq }).map { it.song }
    }

    /** 单源结果：保留原顺序（接口自身已按相关度排序），仅去除重复 key */
    fun dedupe(items: List<Song>): List<Song> {
        val seen = HashSet<String>()
        return items.filter { seen.add(it.normKey) }
    }
}

/**
 * 「我的歌单」匹配（0 积分；原入库记录已并入歌单）：
 * 歌单条目只保存歌曲信息（不下载文件）。搜索时先按关键词匹配本地入库记录：
 * 标题 / 歌手 / 专辑 任一命中即可；多个关键词需全部命中（跨越 标题+歌手+专辑）。
 * 命中后按匹配度排序：歌名完全相等 > 歌名前缀 > 歌名包含 > 歌手/专辑包含。
 */
object RecordMatch {
    fun match(query: String, records: List<Song>): List<Song> {
        val q = query.trim()
        if (q.isEmpty() || records.isEmpty()) return emptyList()
        val toks = Text.tokens(q).map { Text.norm(it) }.filter { it.isNotEmpty() }
        val qn = Text.norm(q)
        if (toks.isEmpty() && qn.isEmpty()) return emptyList()
        val hits = ArrayList<Pair<Double, Song>>()
        for (r in records) {
            val tn = Text.norm(r.title)
            val an = Text.norm(r.artist)
            val aln = Text.norm(r.album)
            val hay = tn + an + aln
            val ok = if (toks.isNotEmpty()) toks.all { it in hay } || (qn.isNotEmpty() && qn in hay) else qn in hay
            if (!ok) continue
            var score = 0.0
            if (qn.isNotEmpty()) {
                if (qn == tn) score += 6.0
                else if (tn.startsWith(qn)) score += 3.0
                else if (tn.contains(qn)) score += 2.0
                if (an.contains(qn)) score += 2.0
                if (aln.contains(qn)) score += 1.0
            }
            for (t in toks) {
                if (tn == t) score += 12.0
                else if (tn.startsWith(t)) score += 5.0
                else if (tn.contains(t)) score += 3.0
                else if (aln.contains(t)) score += 1.0
                if (an.contains(t)) score += 4.0
            }
            hits += score to r
        }
        return hits.sortedWith(compareByDescending<Pair<Double, Song>> { it.first }.thenByDescending { it.second.recordedAt }).map { it.second }
    }
}
