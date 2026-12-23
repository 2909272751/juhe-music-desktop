package com.wxmusic.app.data

import com.wxmusic.app.core.Quality
import com.wxmusic.app.core.Sources
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** 与 Android 版 SettingsStore 的 AppSettings 字段一一对应（桌面端持久化为本地 JSON） */
@Serializable
data class AppSettings(
    val apiKey: String = SettingsStore.DEFAULT_KEY,
    val defaultSource: String = Sources.AUTO,
    val defaultQuality: String = Quality.FLAC,
    val downloadQuality: String = Quality.FLAC,
    val preferLocal: Boolean = true,
    val lyricFontScale: Float = 1f,
    val refinedLyrics: Boolean = true,
    val smartContinue: Boolean = true,
    val searchHistory: List<String> = emptyList(),
    val starterPicks: List<String> = emptyList(),
    val pointsTipShown: Boolean = false,
    val qqTipShown: Boolean = false,
    val batteryTipShown: Boolean = true,
    val sourceOrder: List<String> = Sources.DEFAULT_HOME_KEYS + (Sources.ALL.map { it.key } - Sources.DEFAULT_HOME_KEYS.toSet()),
    val enabledSources: List<String> = Sources.DEFAULT_HOME_KEYS,
    val perfMode: Boolean = false,
    val maxCacheMb: Int = com.wxmusic.app.core.MediaCachePolicy.DEFAULT_MB,
    val gesturesEnabled: Boolean = true,
    /** 关闭主窗口时最小化到系统托盘（后台继续播放） */
    val closeToTray: Boolean = false
)

class SettingsStore(private val file: File = File(AppPaths.filesDir, "settings.json")) {
    companion object {
        /** 默认不内置任何 Key：未填写时在线搜索/解析不可用，界面引导去设置填写 */
        const val DEFAULT_KEY = ""
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    private fun load(): AppSettings {
        val raw = runCatching { if (file.exists()) file.readText() else null }.getOrNull() ?: return AppSettings()
        val s = runCatching { json.decodeFromString(AppSettings.serializer(), raw) }.getOrNull() ?: return AppSettings()
        return s.copy(
            sourceOrder = Sources.normalizeSourceOrder(s.sourceOrder),
            enabledSources = if (s.enabledSources.isEmpty()) Sources.DEFAULT_HOME_KEYS else s.enabledSources,
            maxCacheMb = com.wxmusic.app.core.MediaCachePolicy.normalizeMb(s.maxCacheMb)
        )
    }

    private fun save(next: AppSettings) {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(AppSettings.serializer(), next))
            if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
        }
    }

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        val next = transform(_state.value)
        save(next)
        _state.value = next
        return next
    }

    fun pushSearchHistory(q: String) {
        val s = q.trim()
        if (s.isEmpty()) return
        update { cur -> cur.copy(searchHistory = (listOf(s) + cur.searchHistory.filter { it != s }).take(12)) }
    }

    fun removeSearchHistory(q: String) = update { cur -> cur.copy(searchHistory = cur.searchHistory.filter { it != q }) }
    fun clearSearchHistory() = update { cur -> cur.copy(searchHistory = emptyList()) }

    fun toggleStarterPick(key: String) = update { cur ->
        if (key in cur.starterPicks) cur.copy(starterPicks = cur.starterPicks - key)
        else cur.copy(starterPicks = (cur.starterPicks + key).distinct().takeLast(60))
    }

    fun markPointsTipShown() { if (!_state.value.pointsTipShown) update { it.copy(pointsTipShown = true) } }

    // ------------------------------------------------------------------ 音源自定义（与 Android 一致）

    @Synchronized
    fun toggleSourceEnabled(key: String): Boolean {
        val cur = _state.value
        val on = cur.enabledSources.toMutableList()
        val nowOn: Boolean
        if (key in on) {
            if (on.size <= 1) return true
            on.remove(key); nowOn = false
        } else { on += key; nowOn = true }
        val enabledNorm = Sources.normalizeSourceOrder(on).filter { it in on }
        update { it.copy(enabledSources = enabledNorm) }
        val after = _state.value
        if (after.defaultSource !in after.enabledSources) {
            update { it.copy(defaultSource = Sources.AUTO) }
        }
        return nowOn
    }

    @Synchronized
    fun moveSource(key: String, delta: Int): Boolean {
        val cur = _state.value
        val order = cur.sourceOrder.toMutableList()
        val i = order.indexOf(key)
        val j = i + delta
        if (i < 0 || j !in order.indices) return false
        val t = order[i]; order[i] = order[j]; order[j] = t
        update { it.copy(sourceOrder = order) }
        return true
    }

    @Synchronized
    fun setDefaultSource(key: String): String {
        val eff = Sources.effectiveDefaultSource(key, _state.value.enabledSources)
        if (eff != _state.value.defaultSource) update { it.copy(defaultSource = eff) }
        return eff
    }

    fun setPerfMode(on: Boolean) = update { it.copy(perfMode = on) }
    fun setGesturesEnabled(on: Boolean) = update { it.copy(gesturesEnabled = on) }

    fun setMaxCacheMb(mb: Int): Int {
        val v = com.wxmusic.app.core.MediaCachePolicy.clampMb(mb)
        update { it.copy(maxCacheMb = v) }
        return v
    }
}
