package com.wxmusic.app.data

import java.io.File

/**
 * 桌面端数据目录（对应 Android 的 filesDir / cacheDir / SharedPreferences）：
 * 默认 %APPDATA%\JuheMusicDesktop，可用 -Dwxmusic.home=... 覆盖（便携模式/开发调试）。
 * 结构：
 *   settings.json / qq_account.json / library.json / playback_state.json / recent_plays.json / history.json / point_stats.json / song_quality_prefs.json
 *   cache/wx_cache/lyrics、cache/media_cache（边播边缓存）、covers/、downloads/、tmp/（Skiko / JNA 本地库解压目录）
 * 下载的音频保存在 %USERPROFILE%\Music\聚合音乐\。
 */
object AppPaths {
    /** 依次尝试候选目录，取第一个「可创建并可写 tmp 子目录」的作为数据根目录 */
    private fun resolveRoot(): File {
        val override = System.getProperty("wxmusic.home")?.takeIf { it.isNotBlank() }?.let { File(it) }
        val candidates = ArrayList<File>()
        if (override != null) candidates += override
        System.getenv("APPDATA")?.takeIf { it.isNotBlank() }?.let { candidates += File(it, "JuheMusicDesktop") }
        System.getProperty("user.home")?.takeIf { it.isNotBlank() }?.let { candidates += File(it, ".juhe-music-desktop") }
        candidates += File(System.getProperty("user.dir", "."), "juhe-music-data")
        for (c in candidates) {
            val tmp = File(c, "tmp")
            val ok = runCatching {
                if (!tmp.isDirectory) tmp.mkdirs()
                val probe = File(tmp, "probe_${System.nanoTime()}.tmp")
                probe.writeText("ok")
                probe.delete()
                true
            }.getOrDefault(false)
            if (ok) return c.apply { mkdirs() }
        }
        return (override ?: candidates.first()).apply { mkdirs() }
    }

    val root: File by lazy { resolveRoot() }

    /** 进程启动最早调用：把 Skiko / JNA 的本地库解压目录（java.io.tmpdir / jna.tmpdir）指到数据目录下可写的 tmp/ */
    @Synchronized
    fun prepareProcessDirs() {
        runCatching {
            val tmp = File(root, "tmp").apply { mkdirs() }
            if (tmp.isDirectory && tmp.canWrite()) {
                System.setProperty("java.io.tmpdir", tmp.absolutePath)
                System.setProperty("jna.tmpdir", tmp.absolutePath)
                // Skiko 把 skiko-awt-runtime 本地库解压到 skiko.data.path（默认 ~/.skiko），同样指到数据目录
                System.setProperty("skiko.data.path", File(tmp, "skiko").apply { mkdirs() }.absolutePath)
            }
        }
    }

    /** 对应 Android filesDir */
    val filesDir: File get() = root.apply { mkdirs() }
    /** 对应 Android cacheDir/wx_cache */
    val cacheDir: File get() = File(root, "cache/wx_cache").apply { mkdirs() }
    val coverDir: File get() = File(root, "covers").apply { mkdirs() }
    /** 下载目录（用户可见）：%USERPROFILE%\Music\聚合音乐 */
    val musicDir: File by lazy {
        System.getProperty("wxmusic.musicDir")?.takeIf { it.isNotBlank() }?.let { return@lazy File(it).apply { mkdirs() } }
        val userMusic = System.getProperty("user.home")?.let { File(it, "Music") } ?: File(root, "music")
        File(userMusic, LibraryStore.ALBUM_DIR).apply { mkdirs() }
    }
    val mediaCacheDir: File get() = File(root, "cache/media_cache").apply { mkdirs() }
}
