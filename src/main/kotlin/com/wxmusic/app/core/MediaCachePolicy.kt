package com.wxmusic.app.core

import kotlin.math.roundToInt

/**
 * 播放缓存上限策略（v2.0.3，纯 Kotlin，可 JVM 单测）：
 * - 只限制「在线播放音频 / 封面 / 歌词」的缓存，**下载到手机的音乐不受此上限限制**（下载空间不设上限）。
 * - 可选档位 128MB / 256MB / 512MB / 1GB / 2GB；持久化的值统一 clamp 到 64MB–4GB，非法值回落 256MB。
 * - 修改后下一次启动生效（SimpleCache 创建后不能安全热切换上限；设置页有明确提示）。
 */
object MediaCachePolicy {
    const val DEFAULT_MB = 256
    const val MIN_MB = 64
    const val MAX_MB = 4096
    val OPTIONS_MB = listOf(128, 256, 512, 1024, 2048)

    fun clampMb(mb: Int): Int = if (mb <= 0) DEFAULT_MB else mb.coerceIn(MIN_MB, MAX_MB)

    /** 读取持久化值：非法/缺失回落默认值，并 clamp */
    fun normalizeMb(mb: Int?): Int = if (mb == null || mb <= 0) DEFAULT_MB else clampMb(mb)

    fun bytesOf(mb: Int): Long = clampMb(mb).toLong() * 1024L * 1024L

    fun mbOf(bytes: Long): Int = (bytes / (1024.0 * 1024.0)).roundToInt()

    fun label(mb: Int): String = when {
        mb >= 1024 && mb % 1024 == 0 -> "${mb / 1024} GB"
        mb >= 1024 -> String.format("%.1f GB", mb / 1024.0)
        else -> "${mb} MB"
    }

    fun isOption(mb: Int): Boolean = OPTIONS_MB.contains(clampMb(mb))
}
