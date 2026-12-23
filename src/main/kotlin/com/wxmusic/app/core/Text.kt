package com.wxmusic.app.core

import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** 纯文本 / 评分 / 格式化工具（全部为纯 Kotlin，可在 JVM 单测中直接验证）。 */
object Text {
    /** 保留字母、数字、汉字（\w 在 Java 正则里默认 ASCII，这里显式补上汉字区间），其余去掉 */
    private val NON_WORD = Regex("[^\\p{L}\\p{N}_]+")
    private val VARIANT = Regex("(live|演唱会|演唱會|现场|現場|伴奏|翻唱|串烧|串燒|dj|remix|medley|纯音乐|純音樂|钢琴|鋼琴|cover|片段|抢听|搶聽)", RegexOption.IGNORE_CASE)

    fun norm(s: String?): String = NON_WORD.replace((s ?: "").lowercase(Locale.ROOT), "")

    /** 去重 key：规范化 歌名|歌手 */
    fun normKey(title: String, artist: String): String = norm(title) + "|" + norm(artist)

    fun tokens(q: String): List<String> = q.lowercase(Locale.ROOT).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

    /**
     * 搜索匹配度评分（沿用已验证的规则）：
     * 歌名完全相等 +12、前缀且长度相近(≤+4) +6、包含 +2、专辑 +1、歌手包含 +4；
     * 歌名含 live/演唱会/伴奏/翻唱… 且查询词没有时 −6；标题过长每字 −0.2。
     */
    fun score(q: String, title: String, artist: String, album: String): Double {
        val ql = q.lowercase(Locale.ROOT).trim()
        val t = title.lowercase(Locale.ROOT)
        val a = artist.lowercase(Locale.ROOT)
        val al = album.lowercase(Locale.ROOT)
        var s = 0.0
        for (tok in tokens(ql)) {
            if (t == tok) s += 12.0
            else if (t.startsWith(tok) && t.length <= tok.length + 4) s += 6.0
            else if (t.contains(tok)) s += 2.0
            else if (al.contains(tok)) s += 1.0
            if (a.contains(tok)) s += 4.0
        }
        if (VARIANT.containsMatchIn(title) && !VARIANT.containsMatchIn(q)) s -= 6.0
        s -= max(0, title.length - 12) * 0.2
        return s
    }

    fun score(q: String, song: Song): Double = score(q, song.title, song.artist, song.album)

    /** 秒 → m:ss 或 h:mm:ss */
    fun fmtTime(sec: Int): String {
        val s = max(0, sec)
        val h = s / 3600
        val m = (s % 3600) / 60
        val r = s % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, r) else String.format(Locale.ROOT, "%d:%02d", m, r)
    }

    fun fmtSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.ROOT, "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return if (mb >= 100) String.format(Locale.ROOT, "%.0f MB", mb) else String.format(Locale.ROOT, "%.1f MB", mb)
        return String.format(Locale.ROOT, "%.2f GB", mb / 1024.0)
    }

    fun fmtBitrate(bps: Int): String {
        if (bps <= 0) return ""
        return if (bps >= 1000) String.format(Locale.ROOT, "%.1f Mbps", bps / 1000.0).let {
            if (bps >= 100000) String.format(Locale.ROOT, "%.2f Mbps", bps / 1_000_000.0) else it
        } else "${bps} kbps"
    }

    fun fmtBitrateKbps(bps: Int): String {
        if (bps <= 0) return ""
        return if (bps >= 1_000_000) String.format(Locale.ROOT, "%.2f Mbps", bps / 1_000_000.0)
        else "${(bps / 1000.0).roundToInt()} kbps"
    }

    fun fmtDate(ms: Long): String {
        if (ms <= 0) return ""
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
        return sdf.format(java.util.Date(ms))
    }

    /** 生成安全的文件名（保留中文，替换非法字符） */
    fun safeName(s: String?, fallback: String = "未知", maxLen: Int = 80): String {
        var out = (s ?: "").replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_").trim().trim('.')
        out = out.replace(Regex("\\s+"), " ")
        if (out.length > maxLen) out = out.substring(0, maxLen)
        return out.ifBlank { fallback }
    }

    /** 由 URL / 类型 / 音质推断扩展名 */
    fun guessExt(url: String, type: String, quality: String): String {
        val u = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        val m = Regex("\\.(flac|mp3|m4a|wav|ogg|opus|ape|aac|m4s)$").find(u)
        if (m != null) {
            val e = m.groupValues[1]
            return if (e == "m4s") "m4a" else e
        }
        val t = type.lowercase(Locale.ROOT)
        return when {
            t.contains("flac") -> "flac"
            t.contains("m4a") || t.contains("mp4") || t.contains("aac") -> "m4a"
            t.contains("wav") -> "wav"
            t.contains("ogg") || t.contains("opus") -> "ogg"
            t.contains("mpeg") || t == "mp3" -> "mp3"
            quality == "flac" -> "flac"
            else -> "mp3"
        }
    }

    /** 播放地址里的“真实文件名”（酷狗等签名地址路径含 hash，用响应里的 filename/size 更准） */
    fun mimeFor(ext: String): String = when (ext.lowercase(Locale.ROOT)) {
        "flac" -> "audio/flac"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        "ogg" -> "audio/ogg"
        "ape" -> "audio/ape"
        "aac" -> "audio/aac"
        else -> "audio/mpeg"
    }
}
