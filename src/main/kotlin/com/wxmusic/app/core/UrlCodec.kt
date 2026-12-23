package com.wxmusic.app.core

/**
 * URL 百分号编码（纯 Kotlin，JVM 单测可直接用；与 JS encodeURIComponent 等价：除 A-Z a-z 0-9 - _ . ! ~ * ' ( ) 外全部编码）。
 * 注意：酷我/网易云等 id 里可能有 + / = 等字符，必须正确编码，且空格编码为 %20 而不是 +。
 */
object UrlCodec {
    private const val HEX = "0123456789ABCDEF"

    fun encode(s: String): String {
        val bytes = s.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder(bytes.size * 3)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '_' || ch == '.' || ch == '!' || ch == '~' || ch == '*' || ch == '\'' || ch == '(' || ch == ')') {
                sb.append(ch)
            } else {
                sb.append('%').append(HEX[c shr 4]).append(HEX[c and 0x0F])
            }
        }
        return sb.toString()
    }
}
