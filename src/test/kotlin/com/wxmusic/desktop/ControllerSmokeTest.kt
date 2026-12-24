package com.wxmusic.desktop

import com.wxmusic.app.WxApp
import com.wxmusic.app.core.PlayMode
import com.wxmusic.app.core.Song
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * 离线端到端冒烟：PlaybackController + VlcAudioEngine + 本地曲库（不联网、不花积分）
 * - 在数据目录 music/ 写入 2 个本地 WAV（文件名「歌手 - 歌名.wav」）
 * - LibraryStore.refreshLocal() 扫描 → playback.playFrom(local, 0)
 * - 验证：播放状态、时长、位置推进、seek、暂停/继续、下一首/上一首、播放模式、断点快照、队列操作
 */
object ControllerSmokeTest {
    @JvmStatic
    fun main(args: Array<String>) = runBlocking {
        val home = File("build/ctl-home").apply { deleteRecursively(); mkdirs() }
        System.setProperty("wxmusic.home", home.absolutePath)
        System.setProperty("wxmusic.musicDir", File(home, "music").absolutePath)
        com.wxmusic.app.data.AppPaths.prepareProcessDirs()
        val musicDir = com.wxmusic.app.data.AppPaths.musicDir
        writeWav(File(musicDir, "测试歌手 - 第一首歌.wav"), 8.0, 440.0)
        writeWav(File(musicDir, "测试歌手 - 第二首歌.wav"), 6.0, 660.0)
        writeWav(File(musicDir, "另一位 - 第三首歌.wav"), 6.0, 330.0)
        println("musicDir=$musicDir")

        val app = WxApp()
        val store = app.store
        store.refreshLocal()
        val locals = store.local.value
        println("local scanned: ${locals.size} -> ${locals.map { it.title + "/" + it.artist + "/" + it.duration }}")
        check(locals.size == 3) { "expect 3 local files" }
        val first = locals.first { it.title.contains("第一首") }

        val pb = app.playback
        var ok = true
        fun expect(name: String, cond: Boolean, extra: String = "") { println((if (cond) "  PASS " else "  FAIL ") + name + (if (extra.isNotBlank()) " · $extra" else "")); if (!cond) ok = false }

        pb.playFrom(locals, locals.indexOf(first))
        var waited = 0
        while (!pb.isPlaying.value && waited < 8000) { delay(100); waited += 100 }
        println("playing after ${waited}ms: isPlaying=${pb.isPlaying.value} current=${pb.current.value?.title} dur=${pb.durationMs.value} pos=${pb.positionMs.value}")
        expect("开始播放本地文件", pb.isPlaying.value && pb.current.value?.title == first.title)
        expect("引擎可用", pb.engineAvailable)
        delay(1200)
        val pos1 = pb.positionMs.value
        println("pos after 1.2s = $pos1, dur=${pb.durationMs.value}, resolved=${pb.resolvedInfo.value?.quality}, playingLocal=${pb.playingLocal.value}")
        expect("位置推进", pos1 > 500)
        expect("时长识别", pb.durationMs.value in 7500..8500)

        // seek
        pb.seekTo(4000)
        delay(600)
        val pos2 = pb.positionMs.value
        println("after seek(4000) pos=$pos2")
        expect("seek 到 4s 附近", pos2 >= 3800 && pos2 < 7500)

        // pause / resume
        pb.togglePlayPause()
        delay(500)
        expect("暂停", !pb.isPlaying.value)
        val pausedPos = pb.positionMs.value
        delay(500)
        expect("暂停后位置不动", kotlin.math.abs(pb.positionMs.value - pausedPos) < 150)
        pb.togglePlayPause()
        delay(600)
        expect("继续播放", pb.isPlaying.value)

        // 下一首（本地扫描顺序按路径倒序：取「当前曲在队列中的下一个」作为期望）
        val q0 = pb.queue.value
        val curIdx0 = pb.index.value
        val nextExpected = q0[(curIdx0 + 1) % q0.size]
        pb.next()
        waited = 0
        while (pb.current.value?.title != nextExpected.title && waited < 6000) { delay(100); waited += 100 }
        var playWait = 0
        while (!pb.isPlaying.value && playWait < 3000) { delay(100); playWait += 100 }
        val curAfterNext = pb.current.value?.title
        val playingAfterNext = pb.isPlaying.value
        println("after next: current=$curAfterNext expected=${nextExpected.title} playing=$playingAfterNext index=${pb.index.value} waited=${waited}ms/+${playWait}ms")
        expect("下一首切到队列下一首并播放", curAfterNext == nextExpected.title && playingAfterNext)
        val second = nextExpected

        // 播放模式循环
        expect("模式 ORDER→REPEAT_ONE", pb.cyclePlayMode() == PlayMode.REPEAT_ONE)
        expect("模式 REPEAT_ONE→SHUFFLE", pb.cyclePlayMode() == PlayMode.SHUFFLE)
        expect("模式 SHUFFLE→ORDER", pb.cyclePlayMode() == PlayMode.ORDER)

        // 队列：playNext / addToQueue / removeFromQueue
        // 用两条「未入队」的虚拟在线曲目测队列操作（不触发播放/网络）
        val extraA = Song(source = "kuwo", id = "smoke-a", title = "队列测试A", artist = "测试")
        val extraB = Song(source = "kuwo", id = "smoke-b", title = "队列测试B", artist = "测试")
        val qBefore = pb.queue.value.size
        pb.playNext(extraA)
        expect("下一首播放插入到 index+1", pb.queue.value.getOrNull(pb.index.value + 1)?.key == extraA.key && pb.queue.value.size == qBefore + 1)
        expect("addToQueue 跳过已存在", pb.addToQueue(listOf(extraA)) == 0)
        expect("addToQueue 追加新歌", pb.addToQueue(listOf(extraB)) == 1 && pb.queue.value.last().key == extraB.key)
        pb.removeFromQueue(pb.queue.value.indexOfFirst { it.key == extraA.key })
        pb.removeFromQueue(pb.queue.value.indexOfFirst { it.key == extraB.key })
        expect("removeFromQueue 回到原队列", pb.queue.value.size == qBefore && pb.queue.value.none { it.key == extraA.key || it.key == extraB.key })

        // 断点快照
        pb.persistNow()
        delay(500)
        val snap = com.wxmusic.app.data.PlaybackStore().load()
        println("snapshot: song=${snap?.song?.title} index=${snap?.index} queue=${snap?.queue?.size} pos=${snap?.positionMs} mode=${snap?.mode}")
        expect("快照落盘", snap?.song?.title == second.title && snap.queue.size == pb.queue.value.size && snap.index == pb.index.value, "song=${snap?.song?.title} index=${snap?.index} queue=${snap?.queue?.size}")

        // 音量/倍速
        pb.setVolume(0.5f); expect("音量 0.5", kotlin.math.abs(pb.volume.value - 0.5f) < 0.01f)
        pb.setSpeed(1.25f); expect("倍速 1.25", kotlin.math.abs(pb.speed.value - 1.25f) < 0.01f)
        delay(300)
        pb.setSpeed(1f); pb.setVolume(1f)

        // 上一首（位置 > 3s 回开头；此处位置较小 → 上一首）
        pb.seekTo(0); delay(150)
        val qNow = pb.queue.value
        val prevExpected = qNow[(pb.index.value - 1 + qNow.size) % qNow.size]
        pb.previous()
        waited = 0
        while ((pb.current.value?.title != prevExpected.title || !pb.isPlaying.value) && waited < 6000) { delay(100); waited += 100 }
        expect("上一首回到队列上一首", pb.current.value?.title == prevExpected.title, "cur=${pb.current.value?.title} exp=${prevExpected.title}")

        // v2.2.25（对齐 Android）：随机播放把队列调到末尾 → 下一首切到新歌（不是重播当前曲）
        pb.setPlayMode(PlayMode.SHUFFLE)
        // 直接构造随机序：当前在末尾
        val q = pb.queue.value
        val curIdx = pb.index.value
        val orderField = pb.javaClass.getDeclaredField("_shuffleOrder").apply { isAccessible = true }
        val cursorField = pb.javaClass.getDeclaredField("_shuffleCursor").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val orderFlow = orderField.get(pb) as kotlinx.coroutines.flow.MutableStateFlow<List<Int>>
        @Suppress("UNCHECKED_CAST")
        val cursorFlow = cursorField.get(pb) as kotlinx.coroutines.flow.MutableStateFlow<Int>
        orderFlow.value = listOf(1, 2, 0) // 当前在末尾
        cursorFlow.value = 2
        print("shuffle-tail: curIdx=$curIdx order=${orderFlow.value} cursor=${cursorFlow.value} -> ")
        val okNext = pb.next()
        println("next()=$okNext newIdx=${pb.index.value} cur=${pb.current.value?.title}")
        expect("随机末尾下一首开新一轮(不重播)", okNext && pb.current.value?.key != q[curIdx].key && pb.index.value != curIdx)
        pb.setPlayMode(PlayMode.ORDER)

        // 停止
        pb.stop()
        delay(400)
        expect("stop 清空当前曲", pb.current.value == null && !pb.isPlaying.value)

        app.shutdown()
        println(if (ok) "CONTROLLER SMOKE PASS" else "CONTROLLER SMOKE FAIL")
        Runtime.getRuntime().halt(if (ok) 0 else 1)
    }

    private fun writeWav(f: File, seconds: Double, freq: Double) {
        val sr = 44100; val n = (sr * seconds).toInt()
        val data = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = (Math.sin(2 * Math.PI * freq * i / sr) * 6000).toInt()
            data[i * 2] = (v and 0xFF).toByte(); data[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        val out = java.io.ByteArrayOutputStream()
        fun le32(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF); out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF) }
        fun le16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
        out.write("RIFF".toByteArray()); le32(36 + data.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); le32(16); le16(1); le16(1); le32(sr); le32(sr * 2); le16(2); le16(16)
        out.write("data".toByteArray()); le32(data.size); out.write(data)
        f.writeBytes(out.toByteArray())
    }
}
