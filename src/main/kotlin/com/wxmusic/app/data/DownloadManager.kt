package com.wxmusic.app.data

import com.wxmusic.app.core.QmcCrypto
import com.wxmusic.app.core.Quality
import com.wxmusic.app.core.ResolvedUrl
import com.wxmusic.app.core.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile

/** 下载任务状态（与 Android DownloadManager.DownloadStatus 同名同义） */
enum class DownloadStatus { QUEUED, RESOLVING, DOWNLOADING, PAUSED, COMPLETED, FAILED, CANCELLED }

data class DownloadTask(
    val key: String,
    val song: Song,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val bytes: Long = 0L,
    val total: Long = 0L,
    val quality: String = "",
    val requestedQuality: String = "",
    val ext: String = "",
    val error: String = "",
    val speedBps: Long = 0L,
    val savedPath: String = "",
    val savedUri: String = ""
) {
    val progress: Float get() = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
    val active: Boolean get() = status == DownloadStatus.QUEUED || status == DownloadStatus.RESOLVING || status == DownloadStatus.DOWNLOADING
    val paused: Boolean get() = status == DownloadStatus.PAUSED
}

/**
 * 桌面端下载管理器（对应 Android DownloadManager，去掉 MediaStore/通知栏/Service）：
 * - 下载到 %USERPROFILE%\Music\聚合音乐\歌手 - 歌名.ext（sidecar 元数据登记到 LibraryStore，离线可展示）
 * - 明文音频：Range 断点续传（暂停/取消/失败后从 .part 已有字节继续）
 * - 酷我 臻品母带 / 全景声（QMC 加密 .mflac）：先下密文到 .part，完成后用 QmcCrypto.decryptAll 整体解密写为 .flac
 * - 并发上限 2；暂停/取消/重试/换音质重下；状态保存在 tasks StateFlow
 */
class DownloadManager(
    private val repo: SearchRepository,
    private val library: LibraryStore,
    private val api: ApiClient
) {
    companion object { private const val MAX_CONCURRENT = 2 }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http: OkHttpClient = Http.forDownload()
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()
    private val jobs = HashMap<String, Job>()
    /** 某首歌在播放页手动选过音质 → 下载时优先用它（否则用默认下载音质） */
    var qualityOverride: ((Song) -> String?)? = null
    var onNotify: ((String, Boolean) -> Unit)? = null

    private fun update(key: String, transform: (DownloadTask) -> DownloadTask) {
        _tasks.value = _tasks.value.map { if (it.key == key) transform(it) else it }
    }

    fun taskFor(song: Song): DownloadTask? = _tasks.value.firstOrNull { it.key == song.key && it.status != DownloadStatus.CANCELLED }
    fun hasActive(): Boolean = _tasks.value.any { it.active }

    @Synchronized
    fun enqueue(song: Song, preferredQuality: String, requestedQuality: String? = null) {
        if (song.isLocal) return
        val existing = _tasks.value.firstOrNull { it.key == song.key }
        val req = (requestedQuality ?: preferredQuality).lowercase()
        if (existing != null && existing.active) return
        val task = DownloadTask(key = song.key, song = song, status = DownloadStatus.QUEUED, requestedQuality = req, quality = "")
        _tasks.value = _tasks.value.filter { it.key != song.key } + task
        pump()
    }

    fun enqueueAll(songs: List<Song>, preferredQuality: String? = null) {
        for (s in songs) if (taskFor(s) == null) enqueue(s, preferredQuality ?: qualityOverride?.invoke(s) ?: Quality.FLAC)
    }

    private fun pump() {
        val running = jobs.count { it.value.isActive }
        var slots = MAX_CONCURRENT - running
        if (slots <= 0) return
        val queued = _tasks.value.filter { it.status == DownloadStatus.QUEUED }
        for (t in queued) {
            if (slots-- <= 0) break
            jobs[t.key]?.cancel()
            jobs[t.key] = scope.launch { runTask(t.key) }
        }
    }

    fun pause(key: String) {
        val t = _tasks.value.firstOrNull { it.key == key } ?: return
        if (!t.active) return
        jobs[key]?.cancel()
        update(key) { it.copy(status = DownloadStatus.PAUSED, speedBps = 0) }
        pump()
    }

    fun resume(key: String) {
        val t = _tasks.value.firstOrNull { it.key == key } ?: return
        if (t.status != DownloadStatus.PAUSED) return
        update(key) { it.copy(status = DownloadStatus.QUEUED, error = "") }
        pump()
    }

    fun cancel(key: String) {
        jobs[key]?.cancel()
        val t = _tasks.value.firstOrNull { it.key == key } ?: return
        runCatching { partFile(t.song, t.ext.ifBlank { "flac" }).delete() }
        update(key) { it.copy(status = DownloadStatus.CANCELLED, speedBps = 0) }
        _tasks.value = _tasks.value.filter { it.key != key }
        pump()
    }

    fun remove(key: String) {
        jobs[key]?.cancel()
        _tasks.value = _tasks.value.filter { it.key != key }
        pump()
    }

    fun retry(key: String) {
        val t = _tasks.value.firstOrNull { it.key == key } ?: return
        update(key) { it.copy(status = DownloadStatus.QUEUED, error = "", speedBps = 0) }
        pump()
    }

    fun redownload(key: String, newQuality: String) {
        val t = _tasks.value.firstOrNull { it.key == key } ?: return
        jobs[key]?.cancel()
        update(key) { it.copy(status = DownloadStatus.QUEUED, requestedQuality = newQuality.lowercase(), quality = "", bytes = 0, total = 0, error = "", speedBps = 0) }
        pump()
    }

    fun clearFinished() {
        _tasks.value = _tasks.value.filter { it.active || it.status == DownloadStatus.PAUSED }
    }

    fun shutdown() {
        for ((_, j) in jobs) j.cancel()
        jobs.clear()
    }

    private fun partFile(song: Song, ext: String): File = File(AppPaths.musicDir, library.fileNameFor(song, ext) + ".part")

    private suspend fun runTask(key: String) {
        val task0 = _tasks.value.firstOrNull { it.key == key } ?: return
        val song = task0.song
        val reqQ = task0.requestedQuality.ifBlank { Quality.FLAC }
        try {
            update(key) { it.copy(status = DownloadStatus.RESOLVING, error = "", speedBps = 0) }
            val r: ResolvedUrl = repo.resolve(song.source, song.id, reqQ, force = false)
            var ext = r.ext.ifBlank { if (r.encryption == "qmc") "mflac" else "flac" }.lowercase().trimStart('.')
            if (ext == "m4s" || ext == "mp4") ext = "m4a"
            val finalExt = if (r.encryption == "qmc") "flac" else ext
            val part = partFile(song, finalExt)
            val dst = File(AppPaths.musicDir, library.fileNameFor(song, finalExt))
            val encPart = if (r.encryption == "qmc") File(AppPaths.musicDir, library.fileNameFor(song, "mflac") + ".part") else part
            if (dst.exists()) dst.delete()
            val downgraded = QualityRole.isDowngrade(reqQ, r.quality)
            update(key) { it.copy(status = DownloadStatus.DOWNLOADING, quality = r.quality, ext = finalExt, total = r.size) }

            // 1) 下载到 part（明文支持 Range 续传；加密流不支持续传时从头下）
            val target = if (r.encryption == "qmc") encPart else part
            var existing = if (target.exists()) target.length() else 0L
            if (r.encryption == "qmc" && existing > 0) { target.delete(); existing = 0L }
            val rb = Request.Builder().url(r.url).header("User-Agent", ApiClient.UA)
            MediaReferer.forUrl(r.url)?.let { rb.header("Referer", it) }
            if (existing > 0) rb.header("Range", "bytes=$existing-")
            val resp = http.newCall(rb.build()).execute()
            resp.use { rs ->
                if (!rs.isSuccessful) {
                    // 416：已有文件长度已等于总长（上次刚好下完）
                    if (!(rs.code == 416 && existing > 0)) throw java.io.IOException("下载失败：HTTP ${rs.code}")
                }
                val append = rs.code == 206 && existing > 0
                val cl = rs.body?.contentLength() ?: -1L
                val total = if (append && r.size > 0) r.size else if (cl >= 0) (if (append) existing + cl else cl) else r.size
                if (!append) existing = 0L
                update(key) { it.copy(total = if (total > 0) total else it.total, bytes = existing) }
                val body = rs.body ?: throw java.io.IOException("空响应")
                val raf = RandomAccessFile(target, "rw")
                raf.use { rf ->
                    rf.setLength(existing)
                    rf.seek(existing)
                    val ch = rf.channel
                    val buf = ByteArray(128 * 1024)
                    val ins = body.byteStream()
                    var written = existing
                    var lastTick = System.currentTimeMillis()
                    var lastBytes = written
                    val ctx = currentCoroutineContext()
                    while (ctx.isActive) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        ch.write(java.nio.ByteBuffer.wrap(buf, 0, n))
                        written += n
                        val now = System.currentTimeMillis()
                        if (now - lastTick >= 500) {
                            val sp = ((written - lastBytes) * 1000.0 / (now - lastTick)).toLong()
                            update(key) { it.copy(bytes = written, speedBps = sp, total = if (it.total > 0) it.total else written) }
                            lastTick = now; lastBytes = written
                        }
                    }
                    ch.close()
                    update(key) { it.copy(bytes = written, total = if (written > 0) maxOf(total, written) else total, speedBps = 0) }
                    if (!ctx.isActive) return
                    if (total > 0 && written < total) throw java.io.IOException("连接中断（$written / $total）")
                }
            }

            // 2) 加密流：QMC 整体解密为 FLAC
            if (r.encryption == "qmc") {
                // 母带约 180–200 MB：用 QmcCrypto.decryptAll（ByteArray）整体解密，完成后删除密文
                val plain = QmcCrypto.decryptAll(encPart.readBytes(), r.ekey)
                dst.writeBytes(plain)
                encPart.delete()
            } else {
                if (dst.exists()) dst.delete()
                if (!part.renameTo(dst)) { part.copyTo(dst, overwrite = true); part.delete() }
            }
            val size = dst.length()
            library.putLocalMeta(song, dst.absolutePath.replace('\\', '/'), dst.toURI().toString(), size, r.quality)
            runCatching { library.refreshLocal() }
            update(key) { it.copy(status = DownloadStatus.COMPLETED, bytes = size, total = size, savedPath = "Music/${LibraryStore.ALBUM_DIR}/${dst.name}", savedUri = dst.toURI().toString(), speedBps = 0) }
            onNotify?.invoke("下载完成：${song.title}" + if (downgraded) "（已降级为 ${Quality.badge(r.quality)}）" else "", false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cur = _tasks.value.firstOrNull { it.key == key }
            if (cur != null && cur.status != DownloadStatus.PAUSED && cur.status != DownloadStatus.CANCELLED) {
                update(key) { it.copy(status = DownloadStatus.FAILED, error = e.message ?: "下载失败", speedBps = 0) }
                onNotify?.invoke("下载失败：${song.title}（${e.message ?: "未知错误"}）", true)
            }
        } finally {
            pump()
        }
    }
}
