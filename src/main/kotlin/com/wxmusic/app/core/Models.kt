package com.wxmusic.app.core

import kotlinx.serialization.Serializable

/** 一个来源支持的音质（含文件大小、码率、等级说明）。 */
@Serializable
data class QualityInfo(
    val key: String,            // flac / hires / master / atmos / 320k / 192k / 128k ...
    val size: Long = 0L,        // 字节，0 表示未知
    val bitrate: Int = 0,       // bps，0 表示未知
    val level: String = ""      // 上游等级说明（如 lossless / exhigh / SQ / qishuiQuality）
)

/** 一首歌（统一模型）。source == "local" 表示已下载到手机的文件。 */
@Serializable
data class Song(
    val source: String,
    val id: String,
    val title: String,
    val artist: String = "未知歌手",
    val album: String = "",
    val duration: Int = 0,                 // 秒
    val artwork: String = "",
    val qualities: List<String> = emptyList(),
    val qualityInfo: List<QualityInfo> = emptyList(),
    val platform: String = "",
    val recordedAt: Long = 0L,             // >0 表示已收藏（加入「我的歌单」）时间戳（或已收藏的搜索结果）
    val localUri: String = "",
    val localPath: String = "",
    val localSize: Long = 0L,
    val localQuality: String = "",
    val fee: Int = -1,                     // -1 未知；0 免费；1 付费/需会员（网易云等）
    val mediaMid: String = "",              // QQ 音乐：用于拼接 vkey 文件名的 media_mid（为空则用 songmid 双写）
    val queueTag: String = "",             // 队列内标记：auto=智能续播自动追加的推荐；manual=用户手动新加；空=普通
    val recSource: String = ""             // 推荐来源标注（v1.4.0）：同歌手 / 同语种歌单 / 同专辑 / 热门 / 相似
) {
    val key: String get() = "$source|$id"
    val isLocal: Boolean get() = source == Src.LOCAL
    val isRecorded: Boolean get() = recordedAt > 0L
    val displayPlatform: String get() = platform.ifBlank { Sources.label(source) }

    /** 用于去重与「我的歌单」匹配的规范化 key */
    val normKey: String get() = Text.normKey(title, artist)

    /** 最高可用音质的角标文字（如 FLAC / 仅 128K） */
    val bestQualityLabel: String
        get() {
            if (isLocal) return localQuality.uppercase().ifBlank { "本地" }
            val sorted = Quality.sorted(qualities)
            return if (sorted.isEmpty()) "未知音质" else Quality.badge(sorted.first())
        }
}

object Src {
    const val KUWO = "kuwo"
    const val WANGYI = "wangyi"
    const val MIGU = "migu"
    const val JOOX = "joox"
    const val KUGOU = "kugou"
    const val SODA = "soda"
    const val BILI = "bili"
    const val QQ = "qq"
    /** 官方 QQ 音乐账号音源（直连腾讯接口，不走万象积分） */
    const val QQ_ACCT = "qq_acct"
    const val LOCAL = "local"
}

data class SourceDef(
    val key: String,
    val label: String,
    val points: Double,       // 单次搜索积分
    val maintaining: Boolean = false,
    val color: Long           // 标签色（ARGB）
)

object Sources {
    const val AUTO = "auto"
    /** 自动搜索并发源，顺序即同分时的优先顺序 */
    val AUTO_KEYS = listOf(Src.KUWO, Src.WANGYI, Src.MIGU)

    val ALL: List<SourceDef> = listOf(
        SourceDef(AUTO, "自动", 1.5, false, 0xFF7B6CFF),
        SourceDef(Src.KUWO, "酷我", 0.5, false, 0xFFFFB84D),
        SourceDef(Src.WANGYI, "网易云", 1.0, false, 0xFFFF6B8A),
        SourceDef(Src.MIGU, "咪咕", 0.5, false, 0xFF42D392),
        SourceDef(Src.JOOX, "JOOX", 0.5, false, 0xFF3FD0C9),
        SourceDef(Src.KUGOU, "酷狗", 1.0, false, 0xFF5AA9FF),
        SourceDef(Src.SODA, "汽水", 1.0, false, 0xFFFF8FB1),
        SourceDef(Src.BILI, "B站", 0.5, false, 0xFFFB7299),
        SourceDef(Src.QQ, "QQ音乐", 1.0, true, 0xFFFFCF8A),
        SourceDef(Src.QQ_ACCT, "QQ账号", 0.0, false, 0xFF3ED598)
    )

    fun def(key: String): SourceDef? = ALL.firstOrNull { it.key == key }
    fun label(key: String): String = def(key)?.label ?: key
    fun color(key: String): Long = def(key)?.color ?: 0xFF9AA3BD
    fun onlineSources(): List<SourceDef> = ALL.filter { it.key != AUTO }

    /** 是否走万象数据 API（计费）；QQ 账号音源直连腾讯、不消耗万象积分 */
    fun isWxApi(key: String): Boolean = key != AUTO && key != Src.QQ_ACCT && key != Src.LOCAL

    // ------------------------------------------------------------------ v2.0.0 首页来源自定义（顺序 + 启用集合）

    /** 默认在首页显示的来源（顺序即展示顺序）：自动 / 酷我 / 网易云 / 咪咕 / QQ账号；其余（JOOX/酷狗/汽水/B站/QQ音乐·维护）默认隐藏，用户可在设置「音源管理」打开 */
    val DEFAULT_HOME_KEYS: List<String> = listOf(AUTO, Src.KUWO, Src.WANGYI, Src.MIGU, Src.QQ_ACCT)

    /** 归一化来源顺序：只保留已知来源、去重，并补全未出现的来源（按 ALL 顺序追加到末尾） */
    fun normalizeSourceOrder(order: List<String>): List<String> {
        val known = ALL.map { it.key }.toSet()
        val out = ArrayList<String>()
        for (k in order) if (k in known && k !in out) out += k
        for (d in ALL) if (d.key !in out) out += d.key
        return out
    }

    /** 首页实际展示的来源（按自定义顺序）：只含启用项；若全关则兜底只显示「自动」 */
    fun homeSources(order: List<String>, enabled: List<String>): List<SourceDef> {
        val on = enabled.toSet()
        val list = normalizeSourceOrder(order).filter { it in on }.mapNotNull { def(it) }
        return list.ifEmpty { listOfNotNull(def(AUTO)) }
    }

    /** 默认音源回落：默认源被关闭/不存在时回落「自动」 */
    fun effectiveDefaultSource(defaultSource: String, enabled: List<String>): String =
        if (defaultSource in enabled && def(defaultSource) != null) defaultSource else AUTO
}

/**
 * 全局音质档位（设置默认播放/下载音质、逐曲选择、下载选择共用）：
 * 臻品母带 → 全景声 → Hi-Res → FLAC → OGG 640K → 320K → 128K。各来源实际可用档位由 QualityPlan / QualityChooser 判定。
 */
object Quality {
    const val MASTER = "master"
    const val ATMOS = "atmos"
    const val HIRES = "hires"
    const val FLAC = "flac"
    const val OGG640 = "ogg640"
    const val K320 = "320k"
    const val K128 = "128k"
    /** 从高到低的完整档位顺序 */
    val ALL_KEYS = listOf(MASTER, ATMOS, HIRES, FLAC, OGG640, K320, K128)
    /** 万象 API 来源的解析降级顺序（每个 key 都会真实发给接口；只对声明了该音质的歌尝试） */
    val FALLBACK = listOf(MASTER, FLAC, K320, K128)

    /**
     * 偏好音质 → 通用降级链（QQ 账号音源与界面说明用）：
     * master → master, atmos, hires, flac, ogg640, 320k, 128k … 依次向下。
     */
    fun order(preferred: String): List<String> {
        val k = preferred.lowercase()
        val idx = ALL_KEYS.indexOf(k).let { if (it < 0) ALL_KEYS.indexOf(FLAC) else it }
        return ALL_KEYS.drop(idx)
    }

    /**
     * 万象 API 来源（酷我/网易云/咪咕/酷狗…）的偏好 → 尝试顺序（降级链）：
     * master → master, hires, flac, 320k, 128k（hires 只有酷狗声明，QualityPlan 会按可用档位过滤）
     * atmos → atmos, hires, flac, 320k, 128k
     * hires → hires, flac, 320k, 128k（酷狗 Hi-Res 真 FLAC 优先；无 hires 声明的来源被过滤为 flac 起）
     * ogg640 / flac → flac, 320k, 128k；320k → 320k, 128k；128k → 128k。
     */
    fun wxOrder(preferred: String): List<String> = when (preferred.lowercase()) {
        MASTER -> listOf(MASTER, HIRES, FLAC, K320, K128)
        ATMOS -> listOf(ATMOS, HIRES, FLAC, K320, K128)
        HIRES -> listOf(HIRES, FLAC, K320, K128)
        K320 -> listOf(K320, K128)
        K128 -> listOf(K128)
        else -> listOf(FLAC, K320, K128)
    }

    /** 卡片上的音质角标顺序：母带 → 无损类 → 640K → 320K / 128K */
    private val rank = listOf("master", "flac", "atmos", "atmos_plus", "dolby", "hires", "ogg640", "320k", "192k", "128k", "96k")

    fun sorted(keys: List<String>): List<String> = keys.distinct().sortedBy { rank.indexOf(it.lowercase()).let { i -> if (i < 0) 99 else i } }

    fun badge(q: String): String = when (q.lowercase()) {
        "flac" -> "FLAC"
        "hires" -> "Hi-Res"
        "master" -> "母带"
        "atmos", "atmos_plus" -> "全景声"
        "dolby" -> "杜比"
        "ogg640" -> "OGG640"
        "ogg320" -> "OGG320"
        "320k" -> "320K"
        "192k" -> "192K"
        "128k" -> "128K"
        "96k" -> "96K"
        "mp3" -> "MP3"
        "m4a" -> "M4A"
        "ogg" -> "OGG"
        else -> q.uppercase()
    }

    fun isLossless(q: String): Boolean = q.lowercase() in setOf("flac", "hires", "master", "atmos", "atmos_plus", "dolby", "ogg640")

    /** 音质等级中文说明 */
    fun levelText(q: String): String = when (q.lowercase()) {
        "flac" -> "无损"
        "hires" -> "高解析无损"
        "master" -> "臻品母带"
        "atmos", "atmos_plus" -> "全景声"
        "dolby" -> "杜比"
        "ogg640" -> "无损 640K"
        "ogg320" -> "高品质 320K"
        "320k" -> "高品"
        "192k" -> "较高"
        "128k" -> "标准"
        "96k" -> "流畅"
        "mp3" -> "MP3 音轨"
        "m4a" -> "M4A/AAC"
        "ogg" -> "OGG"
        else -> ""
    }

    /** 列表角标用的「真实最高可用档位」（按来源过滤假档：网易云 hires→flac、咪咕只 flac、酷狗 master 去掉、B站只 320k） */
    fun bestDisplay(song: Song): String? {
        if (song.isLocal) return null
        val avail = QualityPlan.effectiveAvailable(song.source, song.qualities)
        val sorted = sorted(avail)
        return sorted.firstOrNull() ?: song.qualities.firstOrNull()
    }

    /** 档位一句短说明（设置页用，保持简洁） */
    fun shortDesc(q: String): String = when (q.lowercase()) {
        MASTER -> "约 180–200 MB · 酷我（需国内网络）"
        ATMOS -> "空间音频 · 酷我（需国内网络）"
        HIRES -> "最高无损 FLAC · 酷狗 / QQ"
        FLAC -> "无损 · 约 20–55 MB"
        OGG640 -> "无损 640K · QQ"
        K320 -> "高品质 320K"
        K128 -> "标准 128K"
        else -> ""
    }

    /** 设置页默认音质选项（4 档，映射到 7 个 key；实际可用性由 QualityPlan / QualityChooser 决定） */
    val CHOICES: List<Triple<String, String, String>> = listOf(
        Triple(MASTER, "最高无损 · 臻品母带", "酷我母带 / 酷狗 Hi-Res / QQ Hi-Res，按来源自动取最高无损"),
        Triple(FLAC, "无损 · FLAC", "约 20–55 MB/首，无损首选"),
        Triple(K320, "高品质 · 320K", "更省流量、解析更快"),
        Triple(K128, "标准 · 128K", "最省流量与存储")
    )
}

/** 某首歌在具体音源下各档位是否可选 + 不可选原因（逐曲音质选择、下载音质选择共用） */
data class QualityOption(val key: String, val label: String, val available: Boolean, val reason: String, val size: Long = 0L, val bitrate: Int = 0)

object QualityChooser {
    /**
     * 按音源/歌曲实际支持情况给出 7 档的可选状态。不可用时 available=false 并给出简短原因（置灰显示）。
     * kuwoRestricted：酷我旧接口被地区限制/熔断时的原因（母带/全景声置灰并显示）；qqLoggedIn：QQ 账号音源是否已登录。
     */
    fun optionsFor(song: Song, qqLoggedIn: Boolean = true, kuwoRestricted: String? = null): List<QualityOption> {
        val src = song.source
        val declared = song.qualities.map { it.lowercase() }.toSet()
        val empty = declared.isEmpty()
        val avail: Set<String> = if (src == Src.QQ_ACCT) declared else QualityPlan.effectiveAvailable(src, song.qualities).toSet()
        val infos = song.qualityInfo
        fun has(vararg keys: String): Boolean = empty || keys.any { it in avail }
        return Quality.ALL_KEYS.map { key ->
            val qi = infos.firstOrNull { it.key.lowercase() == key }
            val (ok, reason) = when (src) {
                Src.QQ_ACCT -> when (key) {
                    // v2.2.2：QQ 的母带(AI00)/全景声(Q000/Q001)/Hi-Res/FLAC/OGG640 现返回明文 .flac/.ogg（实测），
                    // 按歌曲声明的 file.size_* 与登录态允许选择；真正返回 .mflac/.mgg 时才在解析层跳过并降级。
                    Quality.MASTER -> when {
                        !has("master") -> false to "该曲无母带资源"
                        !qqLoggedIn -> false to "需登录 QQ"
                        else -> true to ""
                    }
                    Quality.ATMOS -> when {
                        !has("atmos") -> false to "该曲无全景声资源"
                        !qqLoggedIn -> false to "需登录 QQ"
                        else -> true to ""
                    }
                    Quality.HIRES -> if (has("hires")) true to "需 SVIP 权限" else if (has("flac")) true to "该曲无 Hi-Res，取 FLAC" else false to "该曲无无损资源"
                    Quality.FLAC -> if (has("flac", "hires")) (true to (if (qqLoggedIn) "" else "需登录 QQ")) else false to "该曲无无损资源"
                    Quality.OGG640 -> when {
                        !has("ogg640") -> false to "该曲无 640K 资源"
                        !qqLoggedIn -> false to "需登录 QQ"
                        else -> true to ""
                    }
                    Quality.K320 -> if (has("320k")) (true to (if (qqLoggedIn) "" else "需登录 QQ")) else false to "该曲无 320K 资源"
                    else -> if (has("128k")) true to "" else false to "该曲无 128K 资源"
                }
                Src.KUWO -> when (key) {
                    Quality.MASTER -> when {
                        !has("master") -> false to "该曲无母带资源"
                        kuwoRestricted != null -> false to kuwoRestricted
                        else -> true to "加密流 · 实时解密"
                    }
                    Quality.ATMOS -> when {
                        !has("atmos", "atmos_plus") -> false to "该曲无全景声资源"
                        kuwoRestricted != null -> false to kuwoRestricted
                        else -> true to "加密流 · 实时解密"
                    }
                    Quality.HIRES, Quality.OGG640 -> false to "仅酷狗 / QQ账号 音源提供"
                    Quality.FLAC -> has("flac", "hires") to (if (has("flac", "hires")) "" else "该曲无无损资源")
                    Quality.K320 -> has("320k") to (if (has("320k")) "" else "该曲无 320K 资源")
                    else -> has("128k") to (if (has("128k")) "" else "该曲无 128K 资源")
                }
                Src.KUGOU -> when (key) {
                    // 酷狗从不声明 master/atmos（请求 master 会静默回退 320k mp3）；hires 是其最高无损 FLAC（约 55MB）
                    Quality.MASTER -> false to "酷狗无母带 · 选 Hi-Res 即最高无损"
                    Quality.ATMOS -> false to "该来源不提供全景声"
                    Quality.HIRES -> has("hires") to (if (has("hires")) "最高无损 FLAC（约 55 MB）" else "该曲无 Hi-Res 资源")
                    Quality.FLAC -> has("flac", "hires") to (if (has("flac", "hires")) "约 27 MB FLAC" else "该曲无无损资源")
                    Quality.OGG640 -> false to "仅 QQ账号 音源提供"
                    Quality.K320 -> has("320k") to (if (has("320k")) "" else "该曲无 320K 资源")
                    else -> has("128k") to (if (has("128k")) "" else "该曲无 128K 资源")
                }
                Src.BILI -> when (key) {
                    Quality.K320 -> true to "视频音轨"
                    Quality.K128 -> true to ""
                    else -> false to "B站仅 320K/128K 视频音轨"
                }
                else -> when (key) {
                    Quality.MASTER -> false to "仅酷我 / QQ账号 提供"
                    Quality.ATMOS -> false to "仅酷我 / QQ账号 提供"
                    Quality.HIRES -> false to (if (src == Src.WANGYI) "网易云 Hi-Res 实为 FLAC" else "仅酷狗 / QQ账号 音源提供")
                    Quality.OGG640 -> false to "仅 QQ账号 音源提供"
                    Quality.FLAC -> has("flac", "hires") to (if (has("flac", "hires")) "" else "该曲无无损资源")
                    Quality.K320 -> has("320k") to (if (has("320k")) "" else "该曲无 320K 资源")
                    else -> has("128k") to (if (has("128k")) "" else "该曲无 128K 资源")
                }
            }
            QualityOption(key, Quality.levelText(key).ifBlank { Quality.badge(key) }, ok, reason, qi?.size ?: 0L, qi?.bitrate ?: 0)
        }
    }
}

/** 本地歌单（存完整 Song：任意来源均可加入） */
@Serializable
data class LocalPlaylist(
    val id: String,
    val name: String,
    val songs: List<Song> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    val cover: String get() = songs.firstOrNull { it.artwork.isNotBlank() }?.artwork ?: ""
}

/** 播放模式 */
enum class PlayMode(val label: String) { ORDER("顺序播放"), REPEAT_ONE("单曲循环"), SHUFFLE("随机播放") }

