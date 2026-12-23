package com.wxmusic.app.core

/**
 * 后台播放保活 / 自律省电策略（纯逻辑，JVM 单测覆盖；v1.7.0）：
 * - 国产 ROM（ColorOS / HyperOS / EMUI / OriginOS…）锁屏或后台一段时间会冻结应用的网络与 CPU（省电策略 / 应用速冻），
 *   即使有前台服务 + MediaSession 也可能断流 → 引导用户把本 App 加入电池优化白名单 + 厂商「完全后台行为」设置。
 * - 同时「解锁后要自律」：非播放状态不轮询、不持锁；网络被冻结后恢复时静默退避重试（1s→2s→4s，最多 3 次，不重复花积分）。
 */
object BgPolicy {
    /** 网络类错误静默重试的最大次数（退避 1s/2s/4s） */
    const val MAX_NET_RETRIES = 3

    /** 第 [attempt] 次重试前的等待（ms，attempt 从 1 起）：1s → 2s → 4s，超过上限按上限 */
    fun retryDelayMs(attempt: Int): Long {
        val a = attempt.coerceIn(1, MAX_NET_RETRIES)
        return 1000L shl (a - 1)
    }

    /** 是否为「网络被冻结/断开/超时」类播放错误（不含 HTTP 4xx 地址失效——那种要走强制重新解析） */
    fun isNetworkishError(codeName: String, httpCode: Int?): Boolean {
        if (httpCode != null) return false
        val c = codeName.uppercase()
        return c.contains("NETWORK") || c.contains("TIMEOUT") || c.contains("CONNECTION") || c.contains("IO_")
    }

    /** HTTP 状态码是否属于「地址失效/过期」（需要重新解析地址） */
    fun isExpiredHttp(httpCode: Int?): Boolean = httpCode == 403 || httpCode == 404 || httpCode == 410

    /** 按厂商给出 2–3 行简短的自启动 / 后台运行设置路径（ColorOS 为重点） */
    fun vendorGuide(manufacturer: String?): Pair<String, String> {
        val m = manufacturer.orEmpty().lowercase()
        return when {
            m.contains("oppo") || m.contains("realme") || m.contains("oneplus") ->
                "ColorOS / realme UI" to "设置 → 电池 → 应用耗电管理 → 聚合音乐：开启「允许完全后台行为」「允许自启动」\n或：设置 → 应用 → 自启动管理 → 允许聚合音乐"
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") ->
                "MIUI / HyperOS" to "设置 → 应用设置 → 应用管理 → 聚合音乐：省电策略选「无限制」并开启「自启动」\n最近任务里下拉/长按聚合音乐卡片加锁"
            m.contains("huawei") || m.contains("honor") ->
                "EMUI / 鸿蒙" to "设置 → 应用 → 应用启动管理 → 聚合音乐：关闭「自动管理」，全部开关允许（自启动/关联启动/后台活动）"
            m.contains("vivo") || m.contains("iqoo") ->
                "OriginOS / Funtouch" to "设置 → 电池 → 后台耗电管理 → 聚合音乐：允许后台高耗电\ni管家 → 应用管理 → 自启动管理 → 允许聚合音乐"
            m.contains("samsung") ->
                "One UI" to "设置 → 电池 → 后台使用限制 → 从不自动休眠的应用：添加聚合音乐"
            m.contains("meizu") ->
                "Flyme" to "手机管家 → 权限管理 → 后台管理 → 聚合音乐：保持后台运行"
            else ->
                "通用" to "设置 → 应用信息 → 电池 → 选择「无限制 / 不优化」；并在最近任务里锁定聚合音乐\n若仍被冻结：开发者选项或手机管家中关闭对该应用的省电限制"
        }
    }
}
