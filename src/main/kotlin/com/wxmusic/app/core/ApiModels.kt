package com.wxmusic.app.core

/** 万象数据 API 错误（带 errcode / 用户可读文案） */
class ApiException(
    val errcode: Int? = null,
    val msg: String,
    val isAuth: Boolean = errcode == 11001 || errcode == 11002 || errcode == 401 || errcode == 403,
    val isMaintaining: Boolean = errcode == 11006,
    val retryable: Boolean = true,
    cause2: Throwable? = null
) : Exception(msg, cause2)

/** 解析出的播放地址 */
@kotlinx.serialization.Serializable
data class ResolvedUrl(
    val url: String,
    val quality: String,
    val type: String = "",
    val size: Long = 0L,
    val bitrate: Int = 0,
    val ext: String = "",
    val fromCache: Boolean = false,
    /** 加密容器类型："" 明文；"qmc" 需 QMC 解密（酷我 臻品母带 / 全景声 .mflac） */
    val encryption: String = "",
    /** QMC 解密 ekey（来自酷我 mobi.s 接口；为空则无法解密） */
    val ekey: String = "",
    /** 用户请求的音质（用于判断是否发生降级） */
    val requestedQuality: String = "",
    /** 媒体真实格式（按文件魔数探测：flac / mp3 / m4a / ogg / qmc-mflac …） */
    val realFormat: String = "",
    /** 说明文案（降级/加密等提示） */
    val note: String = ""
)

/** 接口返回的播放源响应（已做字段归一） */
data class SourceResponse(
    val url: String,
    val qualityRaw: String = "",
    val quality: String = "",
    val type: String = "",
    val size: Long = 0L,
    val bitrate: Int = 0,
    val filename: String = "",
    val error: String = "",
    /** 响应自带的扩展名（kugou 返回 ext:"flac"；网易云/汽水无） */
    val ext: String = ""
)

/** 一句话说明某首歌的接口响应里“能解析到的音质”是什么（不花积分，来自搜索结果的 qualities） */
object QualityPlan {
    /**
     * 每个来源真实支持（非误导）的音质档位（2026-12-22 全平台实测）：
     * - migu：无 qualities；flac 真 FLAC，320k/128k mp3；master/hires 等是假档 → 只保留 flac/320k/128k
     * - wangyi：hires 与 flac 是同一份 FLAC（归并为 flac，不显示 Hi-Res 假标）；master/flac24bit/atmos 会回退 320k mp3 → 去掉
     * - kuwo：master/atmos 为 QMC 加密（走酷我旧接口取 ekey），flac/320k/128k 明文
     * - kugou：声明 128k/320k/flac/hires；hires 是最高无损 FLAC（约 55MB），master 会静默回退 320k mp3 → 去掉 master，保留 hires
     * - joox/soda：flac 真 FLAC，320k/128k（soda 为 m4a）
     * - bili：qualities 为空，返回 dash m4s（请求 flac 也回 320k）→ 只保留 320k/128k
     */
    fun effectiveAvailable(source: String, available: List<String>): List<String> {
        val norm = available.map { it.lowercase() }.distinct()
        val dflt = listOf(Quality.FLAC, Quality.K320, Quality.K128)
        fun order(keys: List<String>, has: List<String>): List<String> {
            val set = keys.toSet()
            return has.filter { it in set }.distinct().let { list ->
                // 统一按 高质量→低质量 排序输出：master, atmos, hires, flac, 320k, 192k, 128k, 96k
                val rank = listOf("master", "atmos_plus", "atmos", "hires", "flac", "ogg640", "320k", "192k", "128k", "96k")
                list.sortedBy { rank.indexOf(it).let { r -> if (r < 0) 99 else r } }
            }
        }
        // 酷我未声明可用音质（空列表：搜索/榜单未带 qualities）：按酷我能力上限返回完整链（母带/全景声 QMC + FLAC/320K/128K），
        // 解析时先试母带（旧接口取 ekey，免费），拿不到 ekey / 无该档位资源则自动降级 FLAC（v1.5.0）
        if (source == Src.KUWO && norm.isEmpty()) return listOf(Quality.MASTER, "atmos_plus", Quality.ATMOS, Quality.FLAC, Quality.K320, Quality.K128)
        return when (source) {
            Src.MIGU -> order(listOf(Quality.FLAC, Quality.K320, Quality.K128, "192k", "96k"), norm).ifEmpty { dflt }
            Src.WANGYI -> {
                // 网易云 hires 与 flac 是同一份 FLAC：归并为 flac（不请求 hires、不显示 Hi-Res 假标）
                val merged = norm.filter { it != "master" && it != "atmos" && it != "atmos_plus" && it != "dolby" && it != "ogg640" && it != "flac24bit" }.map { if (it == "hires") Quality.FLAC else it }
                order(listOf(Quality.FLAC, Quality.K320, "192k", Quality.K128, "96k"), merged).ifEmpty { dflt }
            }
            Src.KUWO -> order(listOf(Quality.MASTER, Quality.ATMOS, "atmos_plus", Quality.FLAC, Quality.K320, Quality.K128, "96k"), norm).ifEmpty { dflt }
            Src.KUGOU -> order(listOf(Quality.HIRES, Quality.FLAC, Quality.K320, "192k", Quality.K128, "96k"), norm).ifEmpty { dflt }
            Src.QQ_ACCT, Src.QQ -> norm
            Src.SODA, Src.JOOX -> order(listOf(Quality.FLAC, Quality.K320, "192k", Quality.K128, "96k"), norm).ifEmpty { dflt }
            Src.BILI -> listOf(Quality.K320, Quality.K128)
            else -> order(listOf(Quality.FLAC, Quality.K320, Quality.K128), norm).ifEmpty { dflt }
        }
    }

    /** 最低档位（请求链末尾兜底） */
    private fun lowest(source: String, avail: List<String>): String = when {
        source == Src.BILI -> Quality.K128
        "128k" in avail -> Quality.K128
        "96k" in avail -> "96k"
        avail.isNotEmpty() -> avail.last()
        else -> Quality.K128
    }

    /**
     * 万物来源按偏好音质 + 可用音质，得到实际会依次尝试的解析顺序（万象 API 的降级链）：
     * 只保留可用音质里声明存在的档位（例如网易云只有 flac/320k/192k/128k 时，偏好母带也只会走 flac→320k→128k，不白花积分请求 master）。
     */
    fun plan(preferred: String, available: List<String>, source: String = ""): List<String> {
        val order = Quality.wxOrder(preferred)
        if (available.isEmpty() && source.isBlank()) return order
        // 未声明可用音质（available 为空）但来源已知：按该来源的能力兜底链过滤（酷我 → master/flac/320k/128k；B站 → 320k/128k；其他 → flac/320k/128k）
        val availList = if (source.isBlank()) available.map { it.lowercase() } else effectiveAvailable(source, available)
        val avail = availList.toSet()
        val filtered = order.filter { q ->
            when (q) {
                Quality.MASTER -> Quality.MASTER in avail
                Quality.ATMOS -> avail.any { it == "atmos" || it == "atmos_plus" }
                // 无损档：酷狗声明的 hires 是其最高真无损（FLAC ~55MB），与 flac 同属无损档
                Quality.FLAC -> avail.any { it == "flac" || it == "hires" }
                Quality.K320 -> Quality.K320 in avail || "192k" in avail
                Quality.K128 -> Quality.K128 in avail || "96k" in avail
                Quality.HIRES -> Quality.HIRES in avail
                else -> q in avail
            }
        }
        val base = (filtered.ifEmpty { order.filter { it != Quality.MASTER && it != Quality.ATMOS } }).toMutableList()
        if (base.isEmpty()) base += Quality.FLAC
        // 末尾补最低档兜底：仅当该源可用档位里存在比链尾更低档（如酷我只有 flac/320k → 补 320k；B 站补 128k）
        val low = lowest(source, availList)
        if (low == Quality.K128 && Quality.K128 !in base && "96k" !in base && !(Quality.K128 in avail)) base += low
        else if (low == Quality.K320 && Quality.K128 !in avail && "96k" !in avail && Quality.K320 !in base && "192k" !in avail) base += low
        return base.toList()
    }

    /** 取某档音质的声明大小（母带 不是 FLAC：没有该档时返回 0，而不是拿 FLAC 的大小冒充） */
    fun availableSize(infos: List<QualityInfo>, q: String): Long {
        val key = q.lowercase()
        if (key == Quality.ATMOS) return infos.filter { it.key.lowercase() == "atmos" || it.key.lowercase() == "atmos_plus" }.maxOfOrNull { it.size } ?: 0L
        return infos.firstOrNull { it.key.lowercase() == key }?.size ?: 0L
    }

    fun availableBitrate(infos: List<QualityInfo>, q: String): Int {
        val key = q.lowercase()
        if (key == Quality.ATMOS) return infos.filter { it.key.lowercase() == "atmos" || it.key.lowercase() == "atmos_plus" }.maxOfOrNull { it.bitrate } ?: 0
        return infos.firstOrNull { it.key.lowercase() == key }?.bitrate ?: 0
    }
}
