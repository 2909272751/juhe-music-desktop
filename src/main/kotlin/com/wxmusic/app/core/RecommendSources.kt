package com.wxmusic.app.core

/**
 * v2.2.11：智能续播/推荐跟随设置里的「默认音源」（纯逻辑，JVM 单测覆盖）。
 * - 默认 auto → 自动三源按最便宜顺序（酷我→咪咕→网易云）；
 * - 默认具体源 → 只用该源，失败/空才回退最便宜源一次（结果上的 source 反映实际来源）；
 * - 默认 qq_acct → 走 QQ 账号搜索（0 积分，不调万象 API）；
 * - 维护中/本地等非法值回落 auto。
 */
object RecommendSources {
    val CHEAPEST: List<String> = listOf(Src.KUWO, Src.MIGU, Src.WANGYI)

    fun normalize(pref: String): String = when {
        pref == Src.QQ_ACCT -> Src.QQ_ACCT
        pref.isBlank() || pref == Sources.AUTO || pref == Src.LOCAL -> Sources.AUTO
        Sources.def(pref)?.maintaining == true -> Sources.AUTO
        Sources.isWxApi(pref) -> pref
        else -> Sources.AUTO
    }

    /** 该默认源下的候选搜索顺序（QQ 账号不在内，走独立通道；AUTO 即最便宜顺序） */
    fun candidates(pref: String): List<String> = when (val src = normalize(pref)) {
        Src.QQ_ACCT -> emptyList()
        Sources.AUTO -> CHEAPEST
        else -> listOf(src) + CHEAPEST.filter { it != src }
    }

    /** 缓存键带默认源：切换默认源后不复用旧源缓存 */
    fun cacheKey(base: String, pref: String): String = "$base|${normalize(pref)}"
}