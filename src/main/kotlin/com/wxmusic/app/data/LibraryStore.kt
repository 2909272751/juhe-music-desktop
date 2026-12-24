package com.wxmusic.app.data

import com.wxmusic.app.core.LocalPlaylist
import com.wxmusic.app.core.Song
import com.wxmusic.app.core.Src
import com.wxmusic.app.core.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 本地曲库（桌面端对应 Android LibraryStore）：
 * 1. 入库记录（只存歌曲信息，0 积分）：JSON 持久化到 library.json
 * 2. 已下载到本机的本地文件：扫描 %USERPROFILE%\Music\聚合音乐\ + 私有 downloads/，并用 sidecar 元数据补齐歌手/专辑/封面/来源/音质
 * 3. 本地歌单（存完整 Song）与封面缓存文件
 */
class LibraryStore {
    companion object {
        const val ALBUM_DIR = "聚合音乐"
        const val LEGACY_ALBUM_DIR = "万象点歌台"
        const val COVER_DIR = "covers"
        val AUDIO_EXTS = setOf("flac", "mp3", "m4a", "wav", "ogg", "opus", "ape", "aac")
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val libFile = File(AppPaths.filesDir, "library.json")

    private val _records = MutableStateFlow<List<Song>>(emptyList())
    val records: StateFlow<List<Song>> = _records.asStateFlow()
    private val _local = MutableStateFlow<List<Song>>(emptyList())
    val local: StateFlow<List<Song>> = _local.asStateFlow()
    private val _playlists = MutableStateFlow<List<LocalPlaylist>>(emptyList())
    val playlists: StateFlow<List<LocalPlaylist>> = _playlists.asStateFlow()
    private val _recent = MutableStateFlow<List<Song>>(emptyList())
    val recent: StateFlow<List<Song>> = _recent.asStateFlow()
    private val _searchHistory = MutableStateFlow<List<String>>(emptyList())
    val searchHistory: StateFlow<List<String>> = _searchHistory.asStateFlow()

    private val localMeta = HashMap<String, Song>()   // 文件名(不含扩展名) -> 元数据
    private var migrated: Boolean = false

    @kotlinx.serialization.Serializable
    private data class Persisted(
        /** v0.3.0（对齐 Android v2.2.18）：旧「入库记录」字段仅用于一次性迁移到「我的歌单」；迁移后清空不再写 */
        val records: List<Song> = emptyList(),
        val playlists: List<LocalPlaylist> = emptyList(),
        val localMeta: List<Song> = emptyList(),
        val searchHistory: List<String> = emptyList(),
        /** 「入库记录 → 我的歌单」迁移标记（幂等） */
        val migratedMyPlaylistV1: Boolean = false
    )

    init {
        val p = runCatching {
            if (libFile.exists() && libFile.length() > 0) json.decodeFromString(Persisted.serializer(), libFile.readText()) else null
        }.getOrNull()
        if (p != null) {
            _records.value = p.records
            _playlists.value = p.playlists
            for (s in p.localMeta) localMeta[fileBase(s.localPath)] = s
            _searchHistory.value = p.searchHistory
            migrated = p.migratedMyPlaylistV1
        }
        migrateRecordsIntoMyPlaylist()
    }

    /** v2.2.18：「入库记录」并入「我的歌单」（幂等：按 key 去重，重复启动不重复加歌）；迁移后旧 records 清空 */
    private fun migrateRecordsIntoMyPlaylist() {
        if (!migrated) {
            val migratedList = com.wxmusic.app.core.MyPlaylist.migrateRecords(_records.value, _playlists.value)
            _playlists.value = migratedList
            migrated = true
            _records.value = _playlists.value.firstOrNull { it.id == com.wxmusic.app.core.MyPlaylist.ID }?.songs.orEmpty()
            saveAll()
        } else {
            val ensured = com.wxmusic.app.core.MyPlaylist.ensure(_playlists.value)
            if (ensured != _playlists.value) {
                _playlists.value = ensured
                _records.value = ensured.firstOrNull { it.id == com.wxmusic.app.core.MyPlaylist.ID }?.songs.orEmpty()
                saveAll()
            }
        }
    }

    private fun saveAll() {
        runCatching {
            // v2.2.18：records 与「我的歌单」保持一致（records 字段不再单独持久化，留空）
            _records.value = _playlists.value.firstOrNull { it.id == com.wxmusic.app.core.MyPlaylist.ID }?.songs.orEmpty()
            val data = Persisted(records = emptyList(), playlists = _playlists.value, localMeta = synchronized(localMeta) { localMeta.values.toList() }, searchHistory = _searchHistory.value, migratedMyPlaylistV1 = migrated)
            val tmp = File(libFile.parentFile, libFile.name + ".tmp")
            tmp.writeText(json.encodeToString(Persisted.serializer(), data))
            if (!tmp.renameTo(libFile)) { libFile.writeText(tmp.readText()); tmp.delete() }
        }
    }

    // ------------------------------------------------------------- records（v2.2.18 起是「我的歌单」的薄封装）

    /** 收藏 = 加入「我的歌单」（只保存歌曲信息，不下载文件、不调用 API、0 积分） */
    @Synchronized
    fun addRecord(song: Song): Song {
        val rec = song.copy(recordedAt = System.currentTimeMillis(), localUri = "", localPath = "", localSize = 0L, localQuality = "")
        val mine = _playlists.value.firstOrNull { it.id == com.wxmusic.app.core.MyPlaylist.ID }
            ?: com.wxmusic.app.core.LocalPlaylist(id = com.wxmusic.app.core.MyPlaylist.ID, name = com.wxmusic.app.core.MyPlaylist.NAME, createdAt = System.currentTimeMillis())
        val rest = mine.songs.filter { !(it.source == rec.source && it.id == rec.id) }
        val updated = mine.copy(songs = listOf(rec) + rest, updatedAt = System.currentTimeMillis())
        _playlists.value = listOf(updated) + _playlists.value.filter { it.id != com.wxmusic.app.core.MyPlaylist.ID }
        saveAll()
        return rec
    }

    @Synchronized
    fun removeRecord(source: String, id: String) {
        val mine = _playlists.value.firstOrNull { it.id == com.wxmusic.app.core.MyPlaylist.ID } ?: return
        val rest = mine.songs.filter { !(it.source == source && it.id == id) }
        if (rest.size == mine.songs.size) return
        _playlists.value = _playlists.value.map {
            if (it.id == com.wxmusic.app.core.MyPlaylist.ID) it.copy(songs = rest, updatedAt = System.currentTimeMillis()) else it
        }
        saveAll()
    }

    fun isRecorded(source: String, id: String): Boolean = myPlaylist()?.songs?.any { it.source == source && it.id == id } == true
    fun findRecord(source: String, id: String): Song? = myPlaylist()?.songs?.firstOrNull { it.source == source && it.id == id }

    /** 「我的歌单」（系统歌单，恒置顶） */
    fun myPlaylist(): LocalPlaylist? = _playlists.value.firstOrNull { it.id == com.wxmusic.app.core.MyPlaylist.ID }

    /** v2.2.18：全部本地歌单里的歌（先去重，按歌单顺序）——搜索「歌单命中 0 积分」用 */
    fun allPlaylistSongs(): List<Song> {
        val seen = HashSet<String>()
        val out = ArrayList<Song>()
        for (pl in _playlists.value) for (s in pl.songs) if (seen.add(s.key)) out.add(s)
        return out
    }

    /** v2.2.18：整张外部歌单加入本地歌单（使用外部原名，同名复用并按 key 去重）。返回 (歌单名, 实际新增数) */
    @Synchronized
    fun addToPlaylistNamed(name: String, songs: List<Song>): Pair<String, Int> {
        val clean = songs.filter { !it.isLocal || it.localUri.isNotBlank() }.map { it.copy(queueTag = "") }
        val id = "pl_" + System.currentTimeMillis().toString(36) + (100..999).random()
        val (pl, created) = com.wxmusic.app.core.MyPlaylist.byNameOrCreate(name, _playlists.value, id)
        if (clean.isEmpty()) {
            if (created) { _playlists.value = _playlists.value + pl; saveAll() }
            return pl.name to 0
        }
        val keys = pl.songs.map { it.key }.toHashSet()
        val fresh = clean.filter { keys.add(it.key) }
        val updated = pl.copy(songs = pl.songs + fresh, updatedAt = System.currentTimeMillis())
        _playlists.value = if (created) _playlists.value + updated
            else _playlists.value.map { if (it.id == pl.id) updated else it }
        saveAll()
        return pl.name to fresh.size
    }

    // ------------------------------------------------------------- playlists / search history

    @Synchronized
    fun createPlaylist(name: String): LocalPlaylist {
        val n = name.trim().ifBlank { "新歌单" }.take(30)
        val pl = LocalPlaylist(id = "pl_" + System.currentTimeMillis().toString(36), name = n, createdAt = System.currentTimeMillis())
        // v2.2.18：「我的歌单」始终置顶
        _playlists.value = com.wxmusic.app.core.MyPlaylist.ensure(_playlists.value) + pl
        saveAll()
        return pl
    }

    @Synchronized
    fun renamePlaylist(id: String, name: String) {
        if (!com.wxmusic.app.core.MyPlaylist.canModify(id)) return   // 「我的歌单」不可重命名
        val n = name.trim().take(30).ifBlank { return }
        _playlists.value = _playlists.value.map { if (it.id == id) it.copy(name = n) else it }
        saveAll()
    }

    @Synchronized
    fun deletePlaylist(id: String) {
        if (!com.wxmusic.app.core.MyPlaylist.canModify(id)) return   // 「我的歌单」不可删除
        _playlists.value = _playlists.value.filter { it.id != id }
        saveAll()
    }

    @Synchronized
    fun addToPlaylist(id: String, songs: List<Song>): Int {
        val clean = songs.filter { !it.isLocal || it.localUri.isNotBlank() }.map { it.copy(queueTag = "") }
        if (clean.isEmpty()) return 0
        var added = 0
        _playlists.value = _playlists.value.map { pl ->
            if (pl.id != id) pl else {
                val keys = pl.songs.map { it.key }.toHashSet()
                val fresh = clean.filter { keys.add(it.key) }
                added = fresh.size
                if (fresh.isEmpty()) pl else pl.copy(songs = pl.songs + fresh, updatedAt = System.currentTimeMillis())
            }
        }
        if (added > 0) saveAll()
        return added
    }

    @Synchronized
    fun removeFromPlaylist(id: String, songKey: String) {
        removeFromPlaylist(id, listOf(songKey))
    }

    /** v2.2.18：批量从歌单移除（不存在的 key 容错）；返回实际移除数量（一次写盘） */
    @Synchronized
    fun removeFromPlaylist(id: String, songKeys: List<String>): Int {
        if (songKeys.isEmpty()) return 0
        var removed = 0
        _playlists.value = _playlists.value.map { pl ->
            if (pl.id != id) pl else {
                val (rest, n) = com.wxmusic.app.core.MyPlaylist.removeKeys(pl.songs, songKeys)
                removed = n
                if (n == 0) pl else pl.copy(songs = rest, updatedAt = System.currentTimeMillis())
            }
        }
        if (removed > 0) saveAll()
        return removed
    }

    /**
     * v2.2.20：合并歌单（去重追加后删除源歌单；「我的歌单」不可作为源被删除）。
     * @return (实际新增数（-1 = 源是系统歌单，拒绝）, 目标合并后总数)
     */
    @Synchronized
    fun mergePlaylist(sourceId: String, targetId: String): Pair<Int, Int> {
        val (out, res) = com.wxmusic.app.core.MyPlaylist.merge(sourceId, targetId, _playlists.value)
        if (res.added < 0) return -1 to 0
        _playlists.value = com.wxmusic.app.core.MyPlaylist.ensure(out)
        saveAll()
        return res.added to res.total
    }

    fun playlist(id: String): LocalPlaylist? = _playlists.value.firstOrNull { it.id == id }

    @Synchronized
    fun pushSearch(q: String) {
        val s = q.trim()
        if (s.isEmpty()) return
        val next = (listOf(s) + _searchHistory.value.filter { it != s }).take(30)
        _searchHistory.value = next
        saveAll()
    }

    // ------------------------------------------------------------- local meta

    private fun fileBase(path: String): String = path.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')

    fun putLocalMeta(song: Song, path: String, uri: String, size: Long, quality: String) {
        val meta = song.copy(source = Src.LOCAL, id = path, localPath = path, localUri = uri, localSize = size, localQuality = quality, recordedAt = 0L)
        synchronized(localMeta) { localMeta[fileBase(path)] = meta; saveAll() }
    }

    fun removeLocalMeta(path: String) {
        synchronized(localMeta) { if (localMeta.remove(fileBase(path)) != null) saveAll() }
    }

    fun metaFor(path: String): Song? = synchronized(localMeta) { localMeta[fileBase(path)] }

    // ------------------------------------------------------------- local scan

    suspend fun refreshLocal() = withContext(Dispatchers.IO) {
        val out = ArrayList<Song>()
        val seen = HashSet<String>()
        val dirs = listOf(AppPaths.musicDir, File(AppPaths.filesDir, "downloads"))
        for (dir in dirs) {
            val files = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (f in files) {
                if (!f.isFile || f.length() <= 4096 || f.extension.lowercase() !in AUDIO_EXTS) continue
                val path = f.absolutePath.replace('\\', '/')
                if (!seen.add(path)) continue
                out += buildLocalSong(path, f)
            }
        }
        out.sortByDescending { it.localPath.lowercase() }
        _local.value = out
    }

    private fun buildLocalSong(path: String, f: File): Song {
        val meta = metaFor(path)
        val fileName = f.name
        val base = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', "").uppercase()
        val sep = base.indexOf(" - ")
        val nameArtist = if (sep > 0) base.substring(0, sep).trim() else ""
        val nameTitle = if (sep > 0) base.substring(sep + 3).trim() else base
        return Song(
            source = Src.LOCAL, id = path,
            title = meta?.title ?: nameTitle.ifBlank { base },
            artist = meta?.artist ?: nameArtist.ifBlank { "未知歌手" },
            album = meta?.album ?: "",
            duration = meta?.duration ?: 0,
            artwork = meta?.artwork.orEmpty(),
            qualities = listOf(ext.ifBlank { "audio" }),
            platform = "本地文件",
            localUri = f.toURI().toString(), localPath = path, localSize = f.length(),
            localQuality = meta?.localQuality ?: ext.lowercase()
        )
    }

    fun findLocalFor(song: Song): Song? {
        val list = _local.value
        if (list.isEmpty()) return null
        val tn = Text.norm(song.title)
        val an = Text.norm(song.artist)
        val exact = list.firstOrNull { l -> Text.norm(l.title) == tn && (an.isEmpty() || Text.norm(l.artist) == an) }
        if (exact != null) return exact
        return list.firstOrNull { l -> Text.norm(l.title) == tn && an.isNotEmpty() && Text.norm(l.artist).contains(an) }
    }

    fun fileNameFor(song: Song, ext: String): String = "${Text.safeName(song.artist, "未知歌手")} - ${Text.safeName(song.title, "track")}.$ext"
    fun publicDisplayPath(song: Song, ext: String): String = "Music/$ALBUM_DIR/${fileNameFor(song, ext)}"

    /** 封面缓存文件（离线也能显示） */
    fun coverFile(song: Song): File {
        val dir = AppPaths.coverDir
        return File(dir, Text.norm(song.artist + song.title).take(40) + "_" + (song.artwork.hashCode() and 0x7fffffff) + ".img")
    }

    fun deleteLocal(song: Song): Boolean {
        var ok = false
        runCatching { ok = File(song.localPath).delete() }
        removeLocalMeta(song.localPath)
        return ok
    }
}
