package com.wxmusic.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.wxmusic.app.core.Song
import com.wxmusic.app.data.AppPaths
import com.wxmusic.app.data.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 封面加载（替代 Android 的 Coil）：
 * - OkHttp 拉取 artwork → Skia 解码为 ImageBitmap（内存 LRU 缓存，按 URL + 目标尺寸）
 * - 同步落盘到 covers/（LibraryStore.coverFile），离线也能显示
 * - 同时提供从封面提取主色调（替代 androidx.palette）
 */
object CoverLoader {
    private const val MAX_MEM = 120
    private val mem = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > MAX_MEM
    }
    val colorCache = ConcurrentHashMap<String, Color>()
    private val client = Http.forDownload()

    fun coverFile(song: Song): File = File(AppPaths.coverDir, com.wxmusic.app.core.Text.norm(song.artist + song.title).take(40) + "_" + (song.artwork.hashCode() and 0x7fffffff) + ".img")

    /** 阻塞加载（IO 线程调用）；失败返回 null */
    fun load(url: String, coverFile: File? = null, maxSize: Int = 640): ImageBitmap? {
        if (url.isBlank() && coverFile == null) return null
        val key = (url.ifBlank { coverFile?.absolutePath.orEmpty() }) + "#" + maxSize
        synchronized(mem) { mem[key]?.let { return it } }
        val bytes: ByteArray = runCatching {
            if (coverFile != null && coverFile.exists() && coverFile.length() > 0) coverFile.readBytes()
            else if (url.startsWith("http")) {
                val req = Request.Builder().url(url).header("User-Agent", com.wxmusic.app.data.ApiClient.UA).get().build()
                client.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
            } else null
        }.getOrNull() ?: return null
        val bmp = runCatching {
            val img = Image.makeFromEncoded(bytes)
            val w = img.width; val h = img.height
            if (w > maxSize || h > maxSize) {
                val scale = maxSize.toFloat() / maxOf(w, h)
                val nw = (w * scale).toInt().coerceAtLeast(1); val nh = (h * scale).toInt().coerceAtLeast(1)
                val surface = Surface.makeRasterN32Premul(nw, nh)
                surface.canvas.drawImageRect(img, org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()), org.jetbrains.skia.Rect.makeWH(nw.toFloat(), nh.toFloat()), org.jetbrains.skia.SamplingMode.LINEAR, null, true)
                surface.makeImageSnapshot().toComposeImageBitmap()
            } else img.toComposeImageBitmap()
        }.getOrNull() ?: return null
        synchronized(mem) { mem[key] = bmp }
        if (coverFile != null && !coverFile.exists() && url.startsWith("http")) runCatching { coverFile.writeBytes(bytes) }
        return bmp
    }

    /** 从封面提取主色调（按网格采样，饱和度 + 亮度加权取「活跃色」；失败返回 null） */
    fun dominantColor(bitmap: ImageBitmap): Color? = runCatching {
        val w = bitmap.width; val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val buf = IntArray(w * h)
        bitmap.readPixels(buf)
        val stepX = (w / 32).coerceAtLeast(1); val stepY = (h / 32).coerceAtLeast(1)
        var best = -1f; var br = 0; var bg = 0; var bb = 0
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val p = buf[y * w + x]
                val a = (p ushr 24) and 0xFF
                if (a > 32) {
                    val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val bl = p and 0xFF
                    val mx = maxOf(r, g, bl); val mn = minOf(r, g, bl)
                    val sat = if (mx == 0) 0f else (mx - mn) / mx.toFloat()
                    val lum = (0.2126f * r + 0.7152f * g + 0.0722f * bl) / 255f
                    val score = sat * 1.4f - kotlin.math.abs(lum - 0.55f) * 0.9f
                    if (score > best) { best = score; br = r; bg = g; bb = bl }
                }
                x += stepX
            }
            y += stepY
        }
        if (best < 0f) null else Color(br / 255f, bg / 255f, bb / 255f)
    }.getOrNull()
}

/** 异步加载封面（首帧 null → 占位）；url 为空或加载失败返回 null */
@Composable
fun rememberCoverImage(song: Song?, maxSize: Int = 640): ImageBitmap? {
    val url = song?.artwork.orEmpty()
    val title = song?.title.orEmpty(); val artist = song?.artist.orEmpty()
    val state by produceState<ImageBitmap?>(initialValue = null, url, title, artist, maxSize) {
        if (song == null) { value = null; return@produceState }
        val file = runCatching { CoverLoader.coverFile(song) }.getOrNull()
        value = withContext(Dispatchers.IO) { CoverLoader.load(url, file, maxSize) }
    }
    return state
}

/** 从封面提取主色调（与 Android rememberAlbumColor 同语义：加载 96px 缩略图 → 取活跃色） */
@Composable
fun rememberAlbumColor(song: Song?): Color {
    val fallback = Color(0xFFB85A18)
    val url = song?.artwork.orEmpty()
    val key = (song?.key ?: "") + "|" + url
    val color by produceState<Color>(initialValue = CoverLoader.colorCache[key] ?: fallback, key) {
        if (song == null) { value = fallback; return@produceState }
        CoverLoader.colorCache[key]?.let { value = it; return@produceState }
        val file = runCatching { CoverLoader.coverFile(song) }.getOrNull()
        val c = withContext(Dispatchers.IO) {
            val bmp = CoverLoader.load(url, file, 96)
            if (bmp != null) CoverLoader.dominantColor(bmp) else null
        }
        if (c != null) CoverLoader.colorCache[key] = c
        value = c ?: fallback
    }
    return color
}

/** 远程图片（专辑/歌单/歌手头像等，不走 Song 模型）：CoverLoader 加载 → Image */
@Composable
fun rememberRemoteImage(url: String, maxSize: Int = 480): ImageBitmap? {
    val state by produceState<ImageBitmap?>(initialValue = null, url, maxSize) {
        value = if (url.isBlank()) null else withContext(Dispatchers.IO) { CoverLoader.load(url, null, maxSize) }
    }
    return state
}

@Composable
fun RemoteImage(url: String, contentDescription: String?, modifier: Modifier = Modifier, maxSize: Int = 480) {
    val bmp = rememberRemoteImage(url, maxSize)
    if (bmp != null) {
        androidx.compose.foundation.Image(bitmap = bmp, contentDescription = contentDescription, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = modifier)
    }
}
