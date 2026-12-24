package com.wxmusic.app.core

/**
 * v2.2.14：播放地址 / 酷我 ekey 的时效与「会员到期」类文案归一（纯逻辑，JVM 单测覆盖）。
 *
 * 背景：酷我走万象 API 明文 URL + 旧接口 nmobi.kuwo.cn（母带/全景声加密 url + ekey），App 并不保存酷我账号；
 * 用户「久退后再回来提示会员已到期/没会员」实际是缓存的链接/ekey 过期后上游返回了类似「会员到期」的文案。
 * 策略：
 * - 酷我 URL 缓存超过 [KUWO_URL_MAX_AGE_MS]（30 分钟）/ ekey 超过 [KUWO_EKEY_MAX_AGE_MS]（20 分钟）→ 视为过期，主动重新解析；
 * - 久退回前台（进程存活但后台超过 [STALE_ON_RESUME_MS] 15 分钟）→ 静默 force 重新解析并从当前位置续播；
 * - 上游返回含 会员/到期/vip/expired 的文案 → 不直接透出，先失效缓存 + 重置熔断重试一次，仍失败给友好文案。
 */
object CacheFreshness {
    const val KUWO_URL_MAX_AGE_MS = 30 * 60_000L
    const val KUWO_EKEY_MAX_AGE_MS = 20 * 60_000L
    const val STALE_ON_RESUME_MS = 15 * 60_000L

    /** 某来源的 URL 最大复用年龄（ms）：酷我 30 分钟，其他来源沿用原有短 TTL，不额外限制 */
    fun urlMaxAgeMs(source: String): Long = if (source == Src.KUWO) KUWO_URL_MAX_AGE_MS else Long.MAX_VALUE

    /** 某来源 ekey 最大复用年龄（ms）：酷我母带/全景声 20 分钟 */
    fun ekeyMaxAgeMs(source: String): Long = if (source == Src.KUWO) KUWO_EKEY_MAX_AGE_MS else Long.MAX_VALUE

    /** 已缓存 ageMs 是否超过 maxAgeMs（maxAgeMs<=0 表示不限制） */
    fun isStale(ageMs: Long, maxAgeMs: Long): Boolean = maxAgeMs > 0L && ageMs > maxAgeMs

    /** 回前台/恢复播放时：距上次解析超过 15 分钟视为可能过期，需要静默重解析 */
    fun isStaleOnResume(ageMs: Long): Boolean = ageMs > STALE_ON_RESUME_MS

    /** 上游文案是否像「会员到期 / 无会员 / 权限过期」（这类文案不直接给用户看） */
    fun isVipExpiredMessage(msg: String): Boolean {
        if (msg.isBlank()) return false
        val t = msg.lowercase()
        val words = listOf("会员", "到期", "过期", "vip", "expired", "expire", "no privilege", "无权限", "权限不足", "not vip", "购买")
        return words.any { t.contains(it) }
    }

    /** 友好文案（酷我地址过期时给用户看的） */
    fun friendlyExpiredMessage(): String = "酷我播放地址已过期，已尝试重新获取；如仍失败请切换音源或稍后重试"
}
