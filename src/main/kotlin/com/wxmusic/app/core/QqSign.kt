package com.wxmusic.app.core

import java.security.MessageDigest

/**
 * QQ 音乐接口签名（v2.2.2，zzc 签名；纯算法，自行按公开算法描述用 Kotlin 实现）：
 * - 对请求体原文（与 POST body 完全一致的 JSON 字符串）取 SHA-1 大写十六进制；
 * - 取固定位置字符拼 part1/part2，再用 SCRAMBLE 与哈希字节异或生成 part3，Base64 后去掉 `\ / + =`；
 * - 结果 `zzc` + part1 + b64 + part2 并整体小写，作为 `musics.fcg?sign=` 查询参数。
 * 带签名入口为 `musics.fcg`（签名专用），失败时上层回退不带签名的 `musicu.fcg`。
 */
object QqSign {
    private val PART1 = intArrayOf(23, 14, 6, 36, 16, 7, 19)
    private val PART2 = intArrayOf(16, 1, 32, 12, 19, 27, 8, 5)
    private val SCRAMBLE = intArrayOf(89, 39, 179, 150, 218, 82, 58, 252, 177, 52, 186, 123, 120, 64, 242, 133, 143, 161, 121, 179)

    fun sha1HexUpper(text: String): String {
        val d = MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(d.size * 2)
        for (b in d) sb.append(String.format("%02X", b.toInt() and 0xFF))
        return sb.toString()
    }

    /** 计算 zzc 签名（空 payload 会返回空串，调用方不应签名空请求） */
    fun zzc(payload: String): String {
        if (payload.isBlank()) return ""
        val h = sha1HexUpper(payload)
        if (h.length != 40) return ""
        val part1 = buildString { for (i in PART1) append(h[i]) }
        val part2 = buildString { for (i in PART2) append(h[i]) }
        // 只取前 19 个字节（与参考实现一致；SCRAMBLE 第 20 项不参与）
        val bytes = ByteArray(19) { i ->
            val hex = h.substring(i * 2, i * 2 + 2).toInt(16)
            (SCRAMBLE[i] xor hex).toByte()
        }
        // 用 java.util.Base64（API 26+ 可用，JVM 单测也可直接跑），不依赖 android.util
        val b64 = java.util.Base64.getEncoder().encodeToString(bytes)
            .filter { it != '\\' && it != '/' && it != '+' && it != '=' }
        return ("zzc" + part1 + b64 + part2).lowercase()
    }
}
