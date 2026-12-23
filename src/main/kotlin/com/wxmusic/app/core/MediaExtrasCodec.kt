package com.wxmusic.app.core

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * ColorOS 流体云 / 系统媒体卡兼容的 MediaMetadata extras（v2.0.4，纯 Kotlin，可 JVM 单测）：
 * 依据 ColorOS 逆向资料与 QQ 音乐 APK 静态分析（docs/流体云调研.md §3/§5.1）：
 * - `ratingUri`：系统心形按钮点击时打开的深链，这里用 `wxmusic://media/like`（App 内部对当前曲调用 toggleRecord）；
 * - `lyricInfo`：JSON 字符串，字段与 QQ 一致：songName / artist / songId / lyricType / lyric / noLyric / transLyric / txtLyric；
 * - 另在 extras 里同时写 `android.media.metadata.RATING` / `USER_RATING`（RatingCompat HeartRating），供读取旧 key 的厂商系统使用。
 * 注意：写入这些 key 不会破坏其他品牌/标准媒体卡；是否渲染心形/歌词由 ColorOS SystemUI 白名单与 policy 决定。
 */
object MediaExtrasCodec {
    const val KEY_RATING_URI = "ratingUri"
    const val KEY_LYRIC_INFO = "lyricInfo"
    const val RATING_URI_LIKE = "wxmusic://media/like"
    const val RATING_URI_LYRICS = "wxmusic://media/lyrics"

    fun isLikeDeepLink(uri: String?): Boolean = uri != null && uri.startsWith(RATING_URI_LIKE)

    fun isLyricsDeepLink(uri: String?): Boolean = uri != null && uri.startsWith(RATING_URI_LYRICS)

    /**
     * 构造 lyricInfo JSON（QQ 同名字段）。[lyric] 为带时间轴的原始 LRC；无歌词时 [noLyric]=true 且 lyric 为空。
     * 使用 JSON 序列化保证换行/引号正确转义。
     */
    fun lyricInfoJson(
        songName: String,
        artist: String,
        songId: String,
        lyric: String,
        noLyric: Boolean,
        transLyric: String = "",
        txtLyric: String = ""
    ): String = buildJsonObject {
        put("songName", songName)
        put("artist", artist)
        put("songId", songId)
        put("lyricType", 0)
        put("lyric", if (noLyric) "" else lyric)
        put("noLyric", noLyric)
        put("transLyric", if (noLyric) "" else transLyric)
        put("txtLyric", if (noLyric) "" else txtLyric)
    }.toString()

    /** 当前曲是否已有可展示歌词（原始 LRC 或纯文本任一非空） */
    fun hasLyric(raw: String, plain: String): Boolean = raw.isNotBlank() || plain.isNotBlank()
}
