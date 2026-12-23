package com.wxmusic.app.data

import com.wxmusic.app.data.ApiClient
import com.wxmusic.app.core.QmcCipher
import com.wxmusic.app.core.QmcCrypto
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** CDN Referer 规则（与 Android MediaHttpFactory.MediaReferer 一致；纯 Kotlin，无 media3 依赖） */
object MediaReferer {
    fun forUrl(url: String): String? = when {
        url.contains("bilivideo.com") || url.contains("bilibili.com") || url.contains("hdslb.com") -> "https://www.bilibili.com/"
        url.contains("music.126.net") || url.contains("126.net") -> "https://music.163.com/"
        url.contains("music.qq.com") || url.contains("y.qq.com") || url.contains("qqmusic.qq.com") -> "https://y.qq.com/"
        else -> null
    }
}

/**
 * 桌面端媒体代理（替代 Android 的 MediaHttpFactory / QmcDataSource / ExoPlayer CacheDataSource）：
 * 桌面端 libvlc 播放本地回环 HTTP 地址 http://127.0.0.1:PORT/stream?u=<编码后的真实URL>&e=<ekey>&q=<音质>&k=<缓存键>：
 * - 按 CDN 域名注入 Referer（B站/网易云/QQ 必须）
 * - 酷我 臻品母带 / 全景声 .mflac（QMC 加密）：按文件偏移实时解密（QmcCrypto.cipherFromEkey + QmcCipher.decrypt），
 *   支持 Range 任意偏移（QMC 是 1:1 异或流）；上游不支持 Range 时手动跳过前缀
 * - 明文音频：边播边缓存到 cache/media_cache（LRU 按 maxCacheMb 上限淘汰），命中缓存直接 200/206 输出
 * - 统一透传 Range / Content-Range / Accept-Ranges，让 libvlc 可以 seek
 */
class MediaProxy(private val ua: String = ApiClient.UA) {
    companion object {
        /** 缓存键长度上限（避免 URL 过长） */
        private const val MAX_CACHE_KEY = 180
        private fun sanitizeKey(k: String): String = k.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(MAX_CACHE_KEY)
    }

    private val ok: OkHttpClient = Http.forMedia()
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "media-proxy").apply { isDaemon = true } }
    private val seq = AtomicInteger(0)
    val port: Int get() = server.localPort

    /** 缓存目录与上限（maxCacheMb 来自设置；修改后下一次调用 effectiveLimit 生效） */
    private val cacheDir: File get() = AppPaths.mediaCacheDir
    @Volatile var maxCacheBytes: Long = 256L * 1024 * 1024
    private val cacheSize = AtomicLong(0L)

    init {
        // 启动时统计已有缓存体积
        cacheSize.set(cacheDir.listFiles()?.sumOf { it.length() } ?: 0L)
        pool.execute { acceptLoop() }
    }

    private fun acceptLoop() {
        while (!server.isClosed) {
            val sock = try { server.accept() } catch (e: Exception) { break }
            pool.execute { runCatching { handle(sock) }; runCatching { sock.close() } }
        }
    }

    /** 生成给 libvlc 播放的代理 URL。ekey 为空表示明文 */
    fun proxyUrl(realUrl: String, ekey: String = "", quality: String = "", cacheKey: String = ""): String {
        val sb = StringBuilder("http://127.0.0.1:").append(port).append("/stream?u=")
            .append(com.wxmusic.app.core.UrlCodec.encode(realUrl))
        if (ekey.isNotBlank()) sb.append("&e=").append(com.wxmusic.app.core.UrlCodec.encode(ekey))
        if (quality.isNotBlank()) sb.append("&q=").append(com.wxmusic.app.core.UrlCodec.encode(quality))
        if (cacheKey.isNotBlank()) sb.append("&k=").append(com.wxmusic.app.core.UrlCodec.encode(sanitizeKey(cacheKey)))
        return sb.toString()
    }

    /** 当前缓存占用字节 */
    fun cachedBytes(): Long = cacheDir.listFiles()?.sumOf { it.length() } ?: 0L
    fun clearCache() { runCatching { cacheDir.listFiles()?.forEach { it.delete() } }; cacheSize.set(0L) }
    private fun cacheFileFor(key: String): File? = if (key.isBlank()) null else File(cacheDir, key + ".bin")

    private fun evictIfNeeded(keep: File?) {
        if (cacheSize.get() <= maxCacheBytes) return
        val files = cacheDir.listFiles()?.filter { it != keep && it.isFile }?.sortedBy { it.lastModified() } ?: return
        var cur = cacheSize.get()
        for (f in files) {
            if (cur <= maxCacheBytes) break
            val len = f.length()
            if (f.delete()) cur -= len
        }
        cacheSize.set(cur)
    }

    private fun handle(sock: Socket) {
        val ins = sock.getInputStream().buffered()
        val head = readHeader(ins) ?: return
        val lines = head.split("\r\n")
        val reqLine = lines.firstOrNull() ?: return
        val parts = reqLine.split(" ")
        if (parts.size < 2) return
        val method = parts[0].uppercase()
        val path = parts[1]
        val headers = HashMap<String, String>()
        for (l in lines.drop(1)) {
            val i = l.indexOf(':')
            if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
        }
        val rangeHeader = headers["range"]
        val out = sock.getOutputStream()
        if (method == "HEAD" || method == "GET") {
            runCatching { serve(path, rangeHeader, out, headOnly = method == "HEAD") }.onFailure { _ ->
                runCatching { writeError(out, 502, "Bad Gateway") }
            }
        } else {
            writeError(out, 405, "Method Not Allowed")
        }
    }

    private fun readHeader(ins: InputStream): String? {
        val sb = StringBuilder()
        var state = 0
        while (true) {
            val b = ins.read()
            if (b < 0) return if (sb.isNotEmpty()) sb.toString() else null
            sb.append(b.toChar())
            state = when {
                b == '\r'.code && (state == 0 || state == 2) -> state + 1
                b == '\n'.code && (state == 1 || state == 3) -> state + 1
                else -> if (b == '\r'.code) 1 else if (b == '\n'.code) 2 else 0
            }
            if (state == 4) return sb.toString()
            if (sb.length > 16384) return null
        }
    }

    private fun parseQuery(path: String): Map<String, String> {
        val q = path.substringAfter('?', "")
        val map = HashMap<String, String>()
        for (kv in q.split('&')) {
            val i = kv.indexOf('=')
            if (i <= 0) continue
            map[java.net.URLDecoder.decode(kv.substring(0, i), "UTF-8")] = java.net.URLDecoder.decode(kv.substring(i + 1), "UTF-8")
        }
        return map
    }

    private fun writeError(out: java.io.OutputStream, code: Int, msg: String) {
        val body = msg.toByteArray()
        val h = "HTTP/1.1 $code $msg\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        runCatching { out.write(h.toByteArray()); out.write(body); out.flush() }
    }

    private fun parseRange(h: String?): Pair<Long, Long?>? {
        if (h == null) return null
        val m = Regex("bytes=(\\d*)-(\\d*)").find(h) ?: return null
        val s = m.groupValues[1].toLongOrNull()
        val e = m.groupValues[2].toLongOrNull()
        return when {
            s != null -> s to e
            e != null -> -e to null   // 后缀范围：最后 N 字节
            else -> null
        }
    }

    private fun serve(path: String, rangeHeader: String?, out: java.io.OutputStream, headOnly: Boolean) {
        val p = path.substringBefore('?')
        if (p != "/stream") { writeError(out, 404, "Not Found"); return }
        val q = parseQuery(path)
        val url = q["u"] ?: run { writeError(out, 400, "Bad Request"); return }
        val ekey = q["e"].orEmpty()
        val quality = q["q"].orEmpty()
        val cacheKey = q["k"].orEmpty()
        val encrypted = ekey.isNotBlank()
        val range = parseRange(rangeHeader)
        val start = when {
            range == null -> 0L
            range.first >= 0 -> range.first
            else -> 0L   // 后缀范围较少见：按 0 起处理（仍满足大多数播放器）
        }
        val endWanted = when {
            range == null -> null
            range.first >= 0 -> range.second
            else -> null
        }

        // ---- 明文：先查完整缓存 ----
        val cacheFile = if (!encrypted) cacheFileFor(cacheKey) else null
        if (cacheFile != null && cacheFile.exists() && cacheFile.length() > 4096) {
            runCatching { cacheFile.setLastModified(System.currentTimeMillis()) }
            serveFile(cacheFile, start, endWanted, rangeHeader, out, headOnly, "audio/flac")
            return
        }

        val rb = Request.Builder().url(url).header("User-Agent", ua)
        MediaReferer.forUrl(url)?.let { rb.header("Referer", it) }
        // 明文：请求 Range 从 start 到末尾（也用于边下边存；若上游不支持 Range 则 200 全量返回）
        if (start > 0 || endWanted != null) {
            rb.header("Range", if (endWanted != null) "bytes=$start-$endWanted" else "bytes=$start-")
        }
        val call = ok.newCall(rb.build())
        val resp = try { call.execute() } catch (e: IOException) { writeError(out, 502, "Upstream Error"); return }
        resp.use { r ->
            if (!r.isSuccessful) { writeError(out, r.code.coerceIn(400, 599), r.message.ifBlank { "Upstream" }); return }
            val body = r.body ?: run { writeError(out, 502, "Empty Body"); return }
            val upstreamLen = body.contentLength()
            val code = r.code
            // 计算总长度与 Content-Range
            val total: Long
            val crHeader: String?
            var skip = 0L
            if (code == 206) {
                val cr = r.header("Content-Range")
                val totalFromCr = cr?.substringAfterLast('/')?.toLongOrNull()
                total = totalFromCr ?: -1L
                crHeader = cr
            } else {
                total = if (upstreamLen >= 0) upstreamLen else -1L
                crHeader = if (total >= 0 && rangeHeader != null) "bytes $start-${total - 1}/$total" else null
                if (code == 200 && start > 0) skip = start
            }
            val bytesToSend: Long = when {
                code == 206 -> if (upstreamLen >= 0) upstreamLen else -1L
                total >= 0 -> {
                    val e = endWanted?.coerceAtMost(total - 1) ?: (total - 1)
                    (e - start + 1).coerceAtLeast(0L)
                }
                else -> -1L
            }
            val status = if (rangeHeader != null && (code == 206 || code == 200)) "206 Partial Content" else "200 OK"
            val hsb = StringBuilder()
            hsb.append("HTTP/1.1 ").append(status).append("\r\n")
            hsb.append("Content-Type: ").append(contentTypeFor(quality, url)).append("\r\n")
            if (bytesToSend >= 0) hsb.append("Content-Length: ").append(bytesToSend).append("\r\n")
            hsb.append("Accept-Ranges: bytes\r\n")
            if (crHeader != null) hsb.append("Content-Range: ").append(crHeader).append("\r\n")
            hsb.append("Connection: close\r\n\r\n")
            out.write(hsb.toString().toByteArray())
            if (headOnly) { out.flush(); return }

            val cipher: QmcCipher? = if (encrypted) runCatching { QmcCrypto.cipherFromEkey(ekey) }.getOrNull() else null
            if (encrypted && cipher == null) { return }
            val ins = body.byteStream()
            // 上游忽略 Range：手动跳过 start 字节（加密流：密文与明文 1:1，文件偏移仍从 start 开始）
            if (skip > 0) skipFully(ins, skip)
            var filePos = start
            var remaining = bytesToSend
            // 明文缓存：从头开始播放才写入缓存文件（Range 从中间开始的不缓存，避免文件不完整）
            val cacheOut: java.io.OutputStream? = if (!encrypted && cacheKey.isNotBlank() && start == 0L && total > 0 && total <= 2L * 1024 * 1024 * 1024) {
                runCatching { File(cacheDir, cacheKey + ".part").outputStream() }.getOrNull()
            } else null
            val buf = ByteArray(64 * 1024)
            try {
                while (true) {
                    val want = if (remaining >= 0) minOf(buf.size.toLong(), remaining).toInt() else buf.size
                    if (want <= 0) break
                    val n = ins.read(buf, 0, want)
                    if (n < 0) break
                    if (cipher != null) cipher.decrypt(buf, 0, n, filePos.toInt())
                    out.write(buf, 0, n)
                    out.flush()
                    cacheOut?.write(buf, 0, n)
                    filePos += n
                    if (remaining >= 0) remaining -= n
                }
            } catch (_: Exception) {
                // 客户端断开 / 网络中断
            } finally {
                runCatching { cacheOut?.close() }
                runCatching { ins.close() }
                runCatching { call.cancel() }
                // 完整下载后转正缓存
                if (cacheOut != null && remaining <= 0L && total > 0) {
                    runCatching {
                        val part = File(cacheDir, cacheKey + ".part")
                        if (part.length() >= total) {
                            val dst = File(cacheDir, cacheKey + ".bin")
                            if (dst.exists()) dst.delete()
                            if (!part.renameTo(dst)) { part.copyTo(dst, overwrite = true); part.delete() }
                            cacheSize.addAndGet(dst.length())
                            evictIfNeeded(dst)
                        } else part.delete()
                    }
                }
            }
        }
    }

    private fun serveFile(file: File, start: Long, endWanted: Long?, rangeHeader: String?, out: java.io.OutputStream, headOnly: Boolean, ct: String) {
        val total = file.length()
        if (start >= total) { writeError(out, 416, "Range Not Satisfiable"); return }
        val end = (endWanted ?: (total - 1)).coerceAtMost(total - 1)
        val len = end - start + 1
        val partial = rangeHeader != null
        val hsb = StringBuilder()
        hsb.append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
        hsb.append("Content-Type: ").append(ct).append("\r\n")
        hsb.append("Content-Length: ").append(len).append("\r\n")
        hsb.append("Accept-Ranges: bytes\r\n")
        if (partial) hsb.append("Content-Range: bytes $start-$end/$total\r\n")
        hsb.append("Connection: close\r\n\r\n")
        out.write(hsb.toString().toByteArray())
        if (headOnly) { out.flush(); return }
        file.inputStream().use { ins ->
            ins.skipNBytes(start)
            val buf = ByteArray(64 * 1024)
            var left = len
            while (left > 0) {
                val n = ins.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) break
                out.write(buf, 0, n)
                out.flush()
                left -= n
            }
        }
    }

    private fun skipFully(ins: InputStream, n: Long) {
        var left = n
        while (left > 0) {
            val s = ins.skip(left)
            if (s <= 0) { if (ins.read() < 0) break; left-- } else left -= s
        }
    }

    private fun contentTypeFor(quality: String, url: String): String {
        val u = url.substringBefore('?').lowercase()
        return when {
            u.endsWith(".flac") || u.endsWith(".mflac") || quality == "flac" || quality == "hires" || quality == "master" -> "audio/flac"
            u.endsWith(".ogg") || u.endsWith(".mgg") || quality == "atmos" || quality == "ogg640" -> "audio/ogg"
            u.endsWith(".m4a") || u.endsWith(".mp4") || u.endsWith(".m4s") -> "audio/mp4"
            else -> "audio/mpeg"
        }
    }

    fun shutdown() { runCatching { server.close() }; pool.shutdownNow() }
}
