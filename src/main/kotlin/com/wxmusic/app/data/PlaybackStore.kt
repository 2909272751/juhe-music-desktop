package com.wxmusic.app.data

import com.wxmusic.app.core.PlaybackSnapshot
import com.wxmusic.app.core.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 断点续播持久化（桌面端对应 Android PlaybackStore）：
 * - playback_state.json：上次播放的歌曲 / 队列 / 索引 / 模式 / 位置
 * - recent_plays.json：最近播放列表（首页「最近播放」使用）
 * 写入采用「临时文件 + 原子重命名」，IO 线程执行，不阻塞界面。
 */
class PlaybackStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val stateFile = File(AppPaths.filesDir, "playback_state.json")
    private val recentFile = File(AppPaths.filesDir, "recent_plays.json")
    private val ioLock = Any()

    fun load(): PlaybackSnapshot? = runCatching {
        if (!stateFile.exists() || stateFile.length() <= 0L) null
        else json.decodeFromString(PlaybackSnapshot.serializer(), stateFile.readText())
    }.getOrNull()

    fun save(snapshot: PlaybackSnapshot) {
        val text = runCatching { json.encodeToString(PlaybackSnapshot.serializer(), snapshot) }.getOrNull() ?: return
        synchronized(ioLock) {
            runCatching {
                val tmp = File(stateFile.parentFile, "playback_state.json.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(stateFile)) { stateFile.writeText(text); tmp.delete() }
            }
        }
    }

    fun clear() { synchronized(ioLock) { runCatching { stateFile.delete() } } }

    fun loadRecent(): List<Song> = runCatching {
        if (!recentFile.exists() || recentFile.length() <= 0L) emptyList()
        else json.decodeFromString(ListSerializer(Song.serializer()), recentFile.readText())
    }.getOrDefault(emptyList())

    fun saveRecent(list: List<Song>) {
        val text = runCatching { json.encodeToString(ListSerializer(Song.serializer()), list) }.getOrNull() ?: return
        synchronized(ioLock) {
            runCatching {
                val tmp = File(recentFile.parentFile, "recent_plays.json.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(recentFile)) { recentFile.writeText(text); tmp.delete() }
            }
        }
    }
}

/** 听歌历史条目（含播放状态，用于推荐与「最近播放」） */
@Serializable
data class HistoryEntry(
    val song: Song,
    val playedAt: Long = 0L,
    val playCount: Int = 1,
    val completed: Boolean = false,
    val skipped: Boolean = false
)

/**
 * 听歌历史持久化（history.json）：最近 200 首，含播放次数/完播/跳过；同时暴露给推荐模块作种子与去重。
 * 写入防抖（1.2 秒合并），不阻塞播放。
 */
class HistoryStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file = File(AppPaths.filesDir, "history.json")
    private val _entries = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val entries: StateFlow<List<HistoryEntry>> = _entries
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null

    init {
        scope.launch { runCatching { if (file.exists() && file.length() > 0) _entries.value = json.decodeFromString(ListSerializer(HistoryEntry.serializer()), file.readText()) } }
    }

    private fun saveSoon() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1200)
            val text = runCatching { json.encodeToString(ListSerializer(HistoryEntry.serializer()), _entries.value) }.getOrNull() ?: return@launch
            runCatching {
                val tmp = File(file.parentFile, "history.json.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(file)) { file.writeText(text); tmp.delete() }
            }
        }
    }

    @Synchronized
    fun onPlay(song: Song) {
        if (song.isLocal) return
        val now = System.currentTimeMillis()
        val cur = _entries.value
        val old = cur.firstOrNull { it.song.key == song.key }
        val entry = HistoryEntry(song = song.copy(recordedAt = old?.song?.recordedAt ?: 0L), playedAt = now, playCount = (old?.playCount ?: 0) + 1, completed = old?.completed ?: false, skipped = false)
        _entries.value = (listOf(entry) + cur.filter { it.song.key != song.key }).take(200)
        saveSoon()
    }

    @Synchronized
    fun onProgress(key: String, completed: Boolean, skipped: Boolean) {
        val cur = _entries.value
        val idx = cur.indexOfFirst { it.song.key == key }
        if (idx < 0) return
        val e = cur[idx]
        if ((completed && e.completed) || (skipped && e.skipped)) return
        val next = cur.toMutableList()
        next[idx] = e.copy(completed = e.completed || completed, skipped = e.skipped || skipped)
        _entries.value = next
        saveSoon()
    }

    fun clear() { _entries.value = emptyList(); saveSoon() }
    fun seeds(max: Int = 6): List<Song> = _entries.value.filter { !it.skipped || it.completed }.take(max).map { it.song }
    fun listenedKeys(): Set<String> = _entries.value.map { it.song.key }.toHashSet()
}
