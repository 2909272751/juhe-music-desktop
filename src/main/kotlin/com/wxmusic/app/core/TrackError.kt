package com.wxmusic.app.core

/** 播放错误描述（codeName · HTTP 状态 · 异常类），纯逻辑（与 Android core/PlayLatency.kt 中的 TrackError 一致） */
object TrackError {
    fun describe(codeName: String, httpCode: Int?, causeClass: String): String = buildString {
        append(codeName)
        if (httpCode != null) append(" · HTTP ").append(httpCode)
        if (causeClass.isNotBlank()) append(" · ").append(causeClass)
    }

    fun failText(codeName: String, extra: String = "", httpCode: Int? = null): String = buildString {
        append("播放失败（")
        append(codeName)
        if (httpCode != null) append(" · HTTP ").append(httpCode)
        if (extra.isNotBlank()) append("：").append(extra)
        append("）")
    }
}
