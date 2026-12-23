package com.wxmusic.app.core

/**
 * 相似推荐排序/过滤/多样性（纯逻辑，JVM 单测覆盖）。
 * 参考音乐 App 的「相似歌曲 / 电台自动连播」的简化实现（无协同过滤数据，采用 内容相似度 + 多样性重排）：
 * - 评分：同歌手（+3）、同专辑（+2）、语种/地区相近（国语/粤语/英文/日语/韩语，+2）、同年代特征（+1）、
 *   热歌/同名（+1）、已入库（+1）、非变体（live/伴奏/DJ/翻唱/remix/钢琴版 等扣分）
 * - 过滤：当前歌曲自身、已在队列/已听过的、明显的变体（除非种子本身也是变体）
 * - 多样性：同一歌手最多 2 首（重排），并带少量随机抖动避免每次结果完全一样
 */
object RecommendLogic {
    /** 语种/地区特征关键词 → 标签 */
    private val CANTONESE_HINT = listOf("粤语", "香港", "港", "TVB", "陈奕迅", "Beyond", "张学友", "刘德华", "黎明", "郭富城", "梅艳芳", "张国荣", "谭咏麟", "陈百强", "杨千嬅", "容祖儿", "李克勤", "王菲", "古巨基", "Twins", "谢霆锋", "郑秀文", "林子祥", "叶倩文", "关淑怡", "陈慧娴", "邝美云", "许冠杰", "罗文", "甄妮")
    private val JAPANESE_HINT = listOf("日语", "日本", "J-Pop", "米津玄師", "YOASOBI", "宇多田", "久石让", "仓木麻衣", "坂本龙一", "泽野弘之", "Aimer", "LiSA", "あいみょん", "Official髭男dism", "King Gnu", "菅田将暉", "星野源")
    private val KOREAN_HINT = listOf("韩语", "韩国", "K-Pop", "BTS", "BLACKPINK", "IU", "EXO", "TWICE", "aespa", "NewJeans", "SEVENTEEN", "Stray Kids", "G-DRAGON", "BIGBANG", "少女时代", "东方神起", "Super Junior", "NCT", "IVE", "LE SSERAFIM")
    private val ENGLISH_HINT = listOf("英文", "欧美", "Taylor Swift", "Ed Sheeran", "Adele", "Justin Bieber", "Bruno Mars", "Billie Eilish", "Coldplay", "Maroon 5", "Eminem", "Queen", "Michael Jackson", "The Beatles", "Avril Lavigne", "Westlife", "Backstreet Boys", "Lady Gaga", "Rihanna", "Katy Perry", "Ariana Grande", "The Weeknd", "Post Malone", "Dua Lipa")
    /** 变体关键词：live/伴奏/DJ/翻唱/remix/钢琴/片段/铃声/纯音乐/卡拉OK/instrumental/karaoke/cover/remix */
    private val VARIANT_WORDS = listOf("伴奏", "dj", "remix", "live", "现场", "翻唱", "cover", "钢琴", "纯音乐", "纯享", "片段", "铃声", "karaoke", "卡拉ok", "instrumental", "inst.", "版)", "(版", "女声版", "男声版", "烟嗓", "加速版", "慢速版", "改编", "串烧", "混音", "0.8x", "1.2x", "降调", "升调", "演奏")
    private val CLASSIC_HINTS = listOf("经典", "怀旧", "老歌", "金曲", "90年代", "80年代", "70年代", "回忆", "岁月", "留声")

    /** 推断歌曲的“语种/地区”标签（近似）：返回 cantonese/japanese/korean/english/chinese/unknown */
    fun localeOf(song: Song): String {
        val text = song.artist + " " + song.album + " " + song.title
        // 先按文字书写系统判定（日文假名 / 韩文谚文）
        if (song.title.any { it in '぀'..'ヿ' } || song.artist.any { it in '぀'..'ヿ' }) return "japanese"
        if (song.title.any { it in '가'..'힯' } || song.artist.any { it in '가'..'힯' }) return "korean"
        if (JAPANESE_HINT.any { text.contains(it, ignoreCase = true) }) return "japanese"
        if (KOREAN_HINT.any { text.contains(it, ignoreCase = true) }) return "korean"
        if (ENGLISH_HINT.any { text.contains(it, ignoreCase = true) }) return "english"
        // 纯英文歌名+歌手（无汉字）
        if (song.title.none { it in '一'..'鿿' } && song.title.count { it.isLetter() } >= 3) return "english"
        if (CANTONESE_HINT.any { text.contains(it, ignoreCase = true) }) return "cantonese"
        if (song.title.any { it in '一'..'鿿' } || song.artist.any { it in '一'..'鿿' }) return "chinese"
        return "unknown"
    }

    /** 是否变体版本（伴奏/DJ/live/翻唱等） */
    fun isVariant(title: String): Boolean {
        val t = title.lowercase()
        return VARIANT_WORDS.any { t.contains(it) }
    }

    /** 年代特征标签（v1.4.0 推荐约束）：从标题/专辑/简介中识别 70/80/90/00/10 年代与「经典/怀旧/老歌/新歌/热歌/流行」 */
    fun eraOf(song: Song): String {
        val t = song.title + " " + song.album + " " + song.artist
        return when {
            Regex("(19)?[6-7]0年代|七十年代|70后").containsMatchIn(t) -> "70s"
            Regex("(19)?80年代|八十年代|80后").containsMatchIn(t) -> "80s"
            Regex("(19)?90年代|九十年代|90后").containsMatchIn(t) -> "90s"
            Regex("2000年代|千禧|00年代|2000s").containsMatchIn(t) -> "00s"
            Regex("2010年代|2010s").containsMatchIn(t) -> "10s"
            CLASSIC_HINTS.any { t.contains(it) } -> "classic"
            t.contains("新歌") || t.contains("新曲") || t.contains("首发") -> "new"
            t.contains("热歌") || t.contains("流行") || t.contains("热门") -> "hot"
            else -> ""
        }
    }

    /**
     * 年代/风格约束（v1.4.0）：种子有明确年代标签时，其他歌手的候选要么同为该年代、要么没有年代标签（未知不排斥）；
     * 明确属于其他年代（如 80s 种子 vs 00s/新歌）则不合格；同歌手始终放行。可信语种歌单与热门榜候选不受此限（它们按语种/热度选）。
     */
    fun passesEraGate(seed: Song, cand: Song): Boolean {
        if (sameArtist(seed, cand)) return true
        val e1 = eraOf(seed); val e2 = eraOf(cand)
        if (e1.isEmpty() || e2.isEmpty()) return true
        if (e1 == e2) return true
        val groups = listOf(setOf("70s", "80s", "90s", "classic"), setOf("00s", "10s", "new", "hot"))
        val g1 = groups.indexOfFirst { e1 in it }; val g2 = groups.indexOfFirst { e2 in it }
        // 同属「经典怀旧」组或同属「新近流行」组视为兼容；跨组排斥
        if (g1 >= 0 && g1 == g2) return true
        return false
    }

    /** 是否年代/怀旧类（可接 80-90 港台金曲 关键词） */
    fun isClassicEra(song: Song, recentCandidates: List<Song> = emptyList()): Boolean = CLASSIC_HINTS.any { (song.album + song.title + song.artist).contains(it) }

    /** 评分权重（集中常量，便于调优） */
    object W {
        const val SAME_ARTIST = 3.0
        const val SAME_ALBUM = 2.0
        const val SAME_LOCALE = 2.0
        const val TITLE_CONTAINS = 1.0
        const val TEXT_OVERLAP = 0.8
        const val RECORDED = 1.0
        const val LOSSLESS = 0.4
        const val VARIANT = -3.5
        const val JITTER = 0.6
        /** 热门榜兜底候选的基础分（同语种热门曲：低于同歌手/同专辑等强相关，高于无关噪声） */
        const val HOT_RANK = 1.5
    }

    /** 推荐来源（v1.4.0 UI 标注）：同歌手 / 同语种歌单 / 同专辑 / 热门 / 相似 */
    object Source {
        const val SAME_ARTIST = "同歌手"
        const val LOCALE_SHEET = "同语种歌单"
        const val SAME_ALBUM = "同专辑"
        const val HOT = "热门"
        const val SIMILAR = "相似"
    }

    /** 给出候选歌曲的来源标注（供推荐结果 UI 显示，如「同歌手」「同语种歌单」「热门」） */
    fun sourceOf(seed: Song, cand: Song, trustedKeys: Set<String> = emptySet(), hotKeys: Set<String> = emptySet()): String {
        if (sameArtist(seed, cand)) return Source.SAME_ARTIST
        if (cand.key in trustedKeys) return Source.LOCALE_SHEET
        if (seed.album.isNotBlank() && Text.norm(seed.album) == Text.norm(cand.album)) return Source.SAME_ALBUM
        if (cand.key in hotKeys) return Source.HOT
        return Source.SIMILAR
    }

    /** 生成带来源标注的候选序列：sourceOf → 「标注|key」映射 */
    fun sourceMap(seed: Song, songs: List<Song>, trustedKeys: Set<String> = emptySet(), hotKeys: Set<String> = emptySet()): Map<String, String> =
        songs.associate { it.key to sourceOf(seed, it, trustedKeys, hotKeys) }

    /**
     * 同语种约束收紧（v1.4.0）：其他歌手的候选必须与种子语种一致（种子语种未知时不限制）；
     * 同歌手不受语种限制（歌手可能跨语种）。用于 eligible 之外的显式校验与单测。
     */
    fun passesLocaleGate(seed: Song, cand: Song): Boolean {
        if (sameArtist(seed, cand)) return true
        val l1 = localeOf(seed); val l2 = localeOf(cand)
        if (l1 == "unknown") return true
        return l1 == l2
    }

    /** 是否同一歌手（含合唱拆分后的部分匹配） */
    fun sameArtist(seed: Song, cand: Song): Boolean {
        val sa = Text.norm(seed.artist); val ca = Text.norm(cand.artist)
        if (sa.isEmpty() || ca.isEmpty()) return false
        if (sa == ca || ca.contains(sa) || sa.contains(ca)) return true
        val parts = seed.artist.split('/', '&', '、', ',').map { Text.norm(it) }.filter { it.length >= 2 }
        return parts.any { p -> ca.contains(p) }
    }

    /** 候选歌曲相对种子歌曲的相似度评分（不含随机抖动） */
    fun score(seed: Song, cand: Song, recordedKeys: Set<String> = emptySet()): Double {
        if (seed.key == cand.key) return -100.0
        var s = 0.0
        val artist = sameArtist(seed, cand)
        if (artist) s += W.SAME_ARTIST
        if (seed.album.isNotBlank() && Text.norm(seed.album) == Text.norm(cand.album)) s += W.SAME_ALBUM
        val l1 = localeOf(seed); val l2 = localeOf(cand)
        if (l1 != "unknown" && l1 == l2) s += W.SAME_LOCALE
        val overlap = textOverlapWords(seed.album + seed.title, cand.album + cand.title)
        if (seed.title.isNotBlank() && (cand.title.contains(seed.title) || seed.title.contains(cand.title))) s += W.TITLE_CONTAINS
        if (overlap > 0.4) s += W.TEXT_OVERLAP
        if (cand.key in recordedKeys) s += W.RECORDED
        if (cand.qualities.any { Quality.isLossless(it) }) s += W.LOSSLESS
        if (isVariant(cand.title) && !isVariant(seed.title)) s += W.VARIANT
        return s
    }

    /**
     * 是否「够相似」可进入推荐（质量门槛，解决无关歌手误召回）：
     * - 同歌手：直接可入（变体已在 rank 里过滤）
     * - 其他歌手：需有强信号 —— 同专辑 / 标题相关（翻唱、致敬、同名曲）/ 同语种且已入库；
     *   仅靠「同语种」的普通华语歌不再进入（之前 A20 LITE 等无关歌被误召回的原因）
     */
    fun eligible(seed: Song, cand: Song, recordedKeys: Set<String> = emptySet(), trusted: Boolean = false): Boolean {
        if (sameArtist(seed, cand)) return true
        val l1 = localeOf(seed); val l2 = localeOf(cand)
        // 可信来源（如「粤语经典」歌单）：同为该语种即合格（歌单本身就是该语种的高质量曲库）
        if (trusted && l1 != "unknown" && l1 == l2) return true
        val sameLocale = l1 != "unknown" && l1 == l2
        val sameAlbum = seed.album.isNotBlank() && Text.norm(seed.album) == Text.norm(cand.album)
        val titleRelated = seed.title.isNotBlank() && (cand.title.contains(seed.title) || seed.title.contains(cand.title) || textOverlapWords(seed.album + seed.title, cand.album + cand.title) > 0.4)
        val recorded = cand.key in recordedKeys
        // 强信号：同专辑 / 标题相关（翻唱/致敬/同名曲）→ 直接合格；或同语种且已入库
        if (sameAlbum) return true
        if (titleRelated) return true
        return sameLocale && recorded
    }

    private fun textOverlapWords(a: String, b: String): Double {
        val sa = Text.norm(a); val sb = Text.norm(b)
        if (sa.length < 2 || sb.length < 2) return 0.0
        val gramsA = (0..sa.length - 2).map { sa.substring(it, it + 2) }.toSet()
        val gramsB = (0..sb.length - 2).map { sb.substring(it, it + 2) }.toSet()
        if (gramsA.isEmpty() || gramsB.isEmpty()) return 0.0
        return gramsA.intersect(gramsB).size.toDouble() / minOf(gramsA.size, gramsB.size)
    }

    /**
     * 排序 + 过滤 + 多样性重排：
     * - 去掉种子自身、排除列表里的、变体（种子非变体时）
     * - 按分数降序；同一歌手最多 [maxPerArtist] 首（默认 2）
     * - 取前 [limit] 首；如果去掉变体/同歌手限制后不够，再从剩余里按分数补足（保持不去重）
     */
    fun rank(seed: Song, candidates: List<Song>, excludeKeys: Set<String> = emptySet(), recordedKeys: Set<String> = emptySet(), limit: Int = 10, maxPerArtist: Int = 2, jitterSeed: Long = 0L, trustedKeys: Set<String> = emptySet(), hotKeys: Set<String> = emptySet()): List<Song> {
        val rnd = java.util.Random(jitterSeed)
        val seen = HashSet<String>()
        seen += seed.key
        seen += excludeKeys
        val scored = ArrayList<Pair<Song, Double>>()
        for (c in candidates) {
            if (c.isLocal) continue
            if (!seen.add(c.key)) continue
            if (isVariant(c.title) && !isVariant(seed.title)) continue
            // 热门榜兜底（v1.4.0）：来自热歌榜的候选走「同语种门槛」（种子语种未知时放行）+ 少量基础分；
            // 其他候选必须通过质量门槛 eligible（同歌手 / 同专辑 / 标题相关 / 可信语种歌单 / 已入库同语种）
            val fromHot = c.key in hotKeys
            val isTrusted = c.key in trustedKeys
            if (fromHot) {
                if (!passesLocaleGate(seed, c)) continue
            } else {
                if (!eligible(seed, c, recordedKeys, trusted = isTrusted)) continue
                // 年代约束收紧：非可信歌单、非同歌手的其他歌手候选须通过年代兼容检查（未知年代放行）
                // 注：同语种约束已在 eligible 内（其他歌手须同专辑/标题相关/已入库且同语种/可信歌单同语种），
                //     eh 跨语种的标题相关/同专辑（如国语歌手翻唱粤语名曲）仍保留；同语种门槛用于热门榜兜底候选。
                if (!isTrusted && !passesEraGate(seed, c)) continue
            }
            val base = score(seed, c, recordedKeys) + (if (fromHot && !sameArtist(seed, c)) W.HOT_RANK else 0.0)
            if (base <= 0.0) continue
            scored += c to (base + rnd.nextDouble() * W.JITTER)
        }
        // 种子歌手名（用于多样性上限）
        val seedArtistNorm = Text.norm(seed.artist)
        scored.sortByDescending { it.second }
        val out = ArrayList<Song>()
        val artistCount = HashMap<String, Int>()
        val rest = ArrayList<Pair<Song, Double>>()
        for ((c, sc) in scored) {
            val an = Text.norm(c.artist)
            val sameAsSeed = an == seedArtistNorm
            val cap = if (sameAsSeed) maxPerArtist else maxPerArtist
            val n = artistCount[an] ?: 0
            if (n >= cap) { rest += c to sc; continue }
            // 同歌手与种子歌手：保证至少先取 2 首，其余歌手穿插
            artistCount[an] = n + 1
            out += c
            if (out.size >= limit) break
        }
        if (out.size < limit) {
            for ((c, _) in rest) { out += c; if (out.size >= limit) break }
        }
        return out
    }

    /**
     * 智能续播的触发条件（纯逻辑）：
     * 设置开 + 队列非空 + 剩余（含当前）≤ threshold + 当前之后没有用户手动新加（manual）的歌 + 本次尚未触发
     */
    fun shouldAutoContinue(queue: List<Song>, index: Int, enabled: Boolean, alreadyTriggered: Boolean, threshold: Int = 2): Boolean {
        if (!enabled || alreadyTriggered) return false
        if (queue.isEmpty() || index !in queue.indices) return false
        if (queue.size - index > threshold) return false
        for (i in (index + 1) until queue.size) if (queue[i].queueTag == "manual") return false
        return true
    }
}
