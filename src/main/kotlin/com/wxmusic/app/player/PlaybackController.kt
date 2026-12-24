package com.wxmusic.app.player

import com.wxmusic.app.WxApp
import com.wxmusic.app.core.ApiException
import com.wxmusic.app.core.LrcLine
import com.wxmusic.app.core.LrcParser
import com.wxmusic.app.core.MediaExtrasCodec
import com.wxmusic.app.core.PlayMode
import com.wxmusic.app.core.PlaybackNav
import com.wxmusic.app.core.PlaybackRestore
import com.wxmusic.app.core.PlaybackSnapshot
import com.wxmusic.app.core.Quality
import com.wxmusic.app.core.RecommendLogic
import com.wxmusic.app.core.ResolvedUrl
import com.wxmusic.app.core.Song
import com.wxmusic.app.core.Src
import com.wxmusic.app.core.Text
import com.wxmusic.app.core.UiCadence
import com.wxmusic.app.data.PlaybackStore
import com.wxmusic.app.core.TrackError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 桌面端播放控制器（对应 Android player/PlaybackController.kt，1:1 移植状态机与全部交互语义）：
 * - 队列管理（顺序 / 单曲循环 / 随机；洗牌序 + 可预测「上一首」）
 * - 播放地址解析（240s 缓存；优先本地已下载文件 0 积分；失败自动降级音质；QQ 账号直连；酷我母带/全景声 QMC 实时解密）
 * - 歌词加载（1 小时缓存）与逐行同步索引
 * - 播放失败：网络类错误静默退避重试（1s→2s→4s 最多 3 次）→ 强制重新解析一次 → 候选同名其他源 → 报错
 * - 智能续播：队列剩余 ≤ 2 且末尾无用户手动新加的歌 → 推荐追加到队尾；并保证当前之后至少 2 首
 * - 断点续播（冷启动恢复上次歌曲/队列/位置；点播放从上次位置继续）；最近播放（200 首）；听歌历史
 * - 音频输出走 [AudioEngine]（桌面为 VLCJ/libvlc；URL 经 MediaProxy 注入 Referer / 解密 / 缓存）
 */
class PlaybackController(private val app: WxApp, private val engine: AudioEngine = VlcAudioEngine()) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)

    data class LyricState(
        val raw: String = "",
        val lines: List<LrcLine> = emptyList(),
        val plain: String = "",
        val loading: Boolean = false,
        val error: String = ""
    )

    private val _queue = MutableStateFlow<List<Song>>(emptyList())
    val queue: StateFlow<List<Song>> = _queue.asStateFlow()
    private val _index = MutableStateFlow(-1)
    val index: StateFlow<Int> = _index.asStateFlow()
    private val _current = MutableStateFlow<Song?>(null)
    val current: StateFlow<Song?> = _current.asStateFlow()
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()
    private val _buffering = MutableStateFlow(false)
    val buffering: StateFlow<Boolean> = _buffering.asStateFlow()
    private val _resolving = MutableStateFlow(false)
    val resolving: StateFlow<Boolean> = _resolving.asStateFlow()
    private val _resolvedInfo = MutableStateFlow<ResolvedUrl?>(null)
    val resolvedInfo: StateFlow<ResolvedUrl?> = _resolvedInfo.asStateFlow()
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()
    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()
    private val _bufferedMs = MutableStateFlow(0L)
    val bufferedMs: StateFlow<Long> = _bufferedMs.asStateFlow()
    private val _playMode = MutableStateFlow(PlayMode.ORDER)
    val playMode: StateFlow<PlayMode> = _playMode.asStateFlow()
    private val _volume = MutableStateFlow(1f)
    val volume: StateFlow<Float> = _volume.asStateFlow()
    private val _speed = MutableStateFlow(1f)
    val speed: StateFlow<Float> = _speed.asStateFlow()
    private val _lyric = MutableStateFlow(LyricState())
    val lyric: StateFlow<LyricState> = _lyric.asStateFlow()
    private val _lyricIndex = MutableStateFlow(-1)
    val lyricIndex: StateFlow<Int> = _lyricIndex.asStateFlow()
    private val _playingLocal = MutableStateFlow(false)
    val playingLocal: StateFlow<Boolean> = _playingLocal.asStateFlow()
    private val _songQuality = MutableStateFlow<String?>(null)
    val songQuality: StateFlow<String?> = _songQuality.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private val _restored = MutableStateFlow(false)
    val restored: StateFlow<Boolean> = _restored.asStateFlow()
    private var pendingResumeMs: Long = 0L
    private var pendingNextIndex: Int = -1
    private val _recent = MutableStateFlow<List<Song>>(emptyList())
    val recent: StateFlow<List<Song>> = _recent.asStateFlow()
    private val _recentLoaded = MutableStateFlow(false)
    val recentLoaded: StateFlow<Boolean> = _recentLoaded.asStateFlow()
    private val store = PlaybackStore()
    @Volatile private var lastSavedAt = 0L
    private var persistJob: Job? = null
    private val _shuffleOrder = MutableStateFlow<List<Int>>(emptyList())
    private val _shuffleCursor = MutableStateFlow(-1)
    /** 播放状态变化回调（桌面端用于更新系统媒体控制/托盘提示，可空） */
    var onPlayerChanged: (() -> Unit)? = null
    /** 引擎不可用（未找到 VLC 运行库）时的提示 */
    val engineAvailable: Boolean get() = engine.available

    private val CONTINUE_THRESHOLD = 2
    private var continueJob: Job? = null
    @Volatile private var continueConsumed = false
    private val _continueNote = MutableStateFlow<String?>(null)
    val continueNote: StateFlow<String?> = _continueNote.asStateFlow()
    /** 系统媒体会话钩子（桌面端：Windows SMTC / 任务栏缩略图按钮 / 托盘提示）；Android 版由 MediaSession 承担 */
    interface SessionHook {
        fun onSongChanged(song: com.wxmusic.app.core.Song) {}
        fun onPlaybackState(playing: Boolean) {}
        fun onSeek(ms: Long) {}
        fun onLyricLoaded() {}
    }
    var sessionHook: SessionHook? = null

    /** 播放页是否展开（决定 ticker 节拍：展开 100ms / 折叠 250ms） */
    @Volatile var nowPlayingExpanded: Boolean = false
    /** 窗口是否在前台（失焦时降频到 500ms，仅用于节流持久化与进度刷新） */
    @Volatile var foregroundResumed: Boolean = true

    // ------------------------------------------------------------------ engine wiring

    private var engineReadyForPlay = false
    private var engineStartAtMs = 0L
    private var engineAutoPlay = false

    init {
        engine.listener = object : AudioEngine.Listener {
            override fun onPlayingChanged(playing: Boolean) {
                _isPlaying.value = playing
                if (playing) {
                    _restored.value = false
                    // v2.2.12：播放成功即清除之前残留的错误（例如换 Key 前的「密钥错误」）
                    _error.value = null
                    logAudioLatency()
                    persistIfDue(important = true)
                    val cur = _current.value
                    if (cur != null) { playedFromMs = _positionMs.value; app.history.onPlay(cur) }
                    runCatching { sessionHook?.onPlaybackState(true) }
                    // v2.2.13：每次真正开始播放都检查一次自动补歌（断点续播/暂停继续/系统下一首等路径）
                    scope.launch { delay(600); runCatching { maybeSmartContinue() } }
                } else {
                    val pos = runCatching { engine.positionMs }.getOrDefault(-1L)
                    if (pos >= 0) _positionMs.value = pos
                    persistIfDue(important = true)
                }
                tickerSignal.value += 1
                onPlayerChanged?.invoke()
                if (!playing || _restored.value) runCatching { sessionHook?.onPlaybackState(false) }
            }
            override fun onBufferingChanged(buffering: Boolean) {
                _buffering.value = buffering
                tickerSignal.value += 1
            }
            override fun onEndReached() { scope.launch { onTrackEnded() } }
            override fun onDurationChanged(durationMs: Long) {
                if (durationMs > 0) {
                    _durationMs.value = durationMs
                    logReadyLatency()
                }
            }
            override fun onError(codeName: String, httpCode: Int?, message: String) {
                scope.launch { handlePlaybackError(codeName, httpCode, message) }
            }
        }
        scope.launch(Dispatchers.IO) {
            val recent = runCatching { store.loadRecent() }.getOrDefault(emptyList())
            if (recent.isNotEmpty()) _recent.value = recent
            _recentLoaded.value = true
            withContext(Dispatchers.Swing) { restoreFromDisk() }
        }
        attachTicker()
    }

    private val tickerSignal = MutableStateFlow(0)
    private fun attachTicker() {
        scope.launch(Dispatchers.Swing) {
            while (true) {
                val playing = engine.isPlaying
                val buffering = engine.isBuffering
                if (_isPlaying.value != playing) {
                    // 轮询兜底（事件偶发丢失时也能同步状态）
                    _isPlaying.value = playing
                    if (!playing) { val pos = runCatching { engine.positionMs }.getOrDefault(-1L); if (pos >= 0) _positionMs.value = pos }
                    onPlayerChanged?.invoke()
                }
                if (playing || buffering) {
                    _positionMs.value = engine.positionMs.coerceAtLeast(0L)
                    val d = engine.durationMs
                    if (d > 0) _durationMs.value = d
                    _bufferedMs.value = engine.bufferedMs.coerceAtLeast(0L)
                    val lines = _lyric.value.lines
                    if (lines.isNotEmpty()) {
                        val idx = LrcParser.indexAt(lines, _positionMs.value)
                        if (idx != _lyricIndex.value) _lyricIndex.value = idx
                    }
                    persistIfDue(important = false)
                    delay(UiCadence.tickDelayMs(playing, buffering, foregroundResumed, nowPlayingExpanded))
                } else {
                    // 暂停/结束/空闲：挂起等待状态变化（不空转）
                    tickerSignal.first { it != tickerSignal.value || engine.isPlaying || engine.isBuffering }
                }
            }
        }
    }

    // ------------------------------------------------------------------ first-play latency

    private var latStart = 0L
    private var latReadyLogged = false
    private var latAudioLogged = false
    var lastFirstPlayReadyMs: Long = -1L
    var lastFirstPlayAudioMs: Long = -1L
    private fun beginPlayLatency() { latStart = System.nanoTime(); latReadyLogged = false; latAudioLogged = false }
    private fun logReadyLatency() {
        if (latStart <= 0L || latReadyLogged) return
        latReadyLogged = true
        lastFirstPlayReadyMs = ((System.nanoTime() - latStart) / 1_000_000L).coerceAtLeast(0L)
    }
    private fun logAudioLatency() {
        if (latStart <= 0L || latAudioLogged) return
        latAudioLogged = true
        lastFirstPlayAudioMs = ((System.nanoTime() - latStart) / 1_000_000L).coerceAtLeast(0L)
    }

    // ------------------------------------------------------------------ persistence / restore

    private fun restoreFromDisk() {
        val snap = PlaybackRestore.sanitize(store.load()) ?: return
        val song = snap.song ?: return
        val q = snap.queue
        val idx = snap.index
        val durMs = PlaybackRestore.totalDurationMs(snap)
        _queue.value = q
        _index.value = idx
        _playMode.value = PlaybackRestore.parseMode(snap.mode)
        _current.value = song
        _durationMs.value = durMs
        _positionMs.value = snap.positionMs.coerceIn(0L, if (durMs > 0) durMs else Long.MAX_VALUE)
        _resolvedInfo.value = snap.resolvedInfo
        _playingLocal.value = snap.local || song.isLocal
        _restored.value = true
        _isPlaying.value = false
        _songQuality.value = app.songPrefs[song.key]
        if (PlaybackRestore.wasFinished(snap.positionMs, durMs)) {
            pendingResumeMs = 0L
            pendingNextIndex = if (_playMode.value == PlayMode.REPEAT_ONE) idx else ((idx + 1) % q.size.coerceAtLeast(1))
        } else {
            pendingResumeMs = PlaybackRestore.resumePosition(snap.positionMs, durMs)
            pendingNextIndex = -1
        }
        lastSavedAt = 0L
    }

    private fun currentSnapshot(): PlaybackSnapshot? = PlaybackRestore.snapshot(
        queue = _queue.value, index = _index.value, mode = _playMode.value,
        positionMs = _positionMs.value, durationMs = _durationMs.value, local = _playingLocal.value, now = System.currentTimeMillis(),
        resolved = if (isPendingRestore()) null else _resolvedInfo.value
    )

    fun persistIfDue(important: Boolean) {
        val now = System.currentTimeMillis()
        if (!PlaybackRestore.shouldSave(now, lastSavedAt, important)) return
        val snap = currentSnapshot() ?: return
        lastSavedAt = now
        val job = persistJob
        if (job != null && job.isActive && !important) return
        persistJob = scope.launch(Dispatchers.IO) { runCatching { store.save(snap) } }
    }

    private fun persistSnapshotNow(song: Song) {
        val snap = PlaybackRestore.snapshot(_queue.value, _index.value, _playMode.value, _positionMs.value, _durationMs.value, _playingLocal.value || song.isLocal, System.currentTimeMillis(), resolved = if (song.isLocal) _resolvedInfo.value else null) ?: return
        lastSavedAt = System.currentTimeMillis()
        persistJob?.cancel()
        persistJob = scope.launch(Dispatchers.IO) { runCatching { store.save(snap) } }
    }

    fun persistNow() {
        if (_current.value == null) return
        val snap = currentSnapshot() ?: return
        lastSavedAt = System.currentTimeMillis()
        persistJob?.cancel()
        persistJob = scope.launch(Dispatchers.IO) { runCatching { store.save(snap) } }
    }

    private fun recordRecent(song: Song) {
        if (song.isLocal) return
        val cur = _recent.value
        val next = (listOf(song) + cur.filter { it.key != song.key }).take(200)
        _recent.value = next
        scope.launch(Dispatchers.IO) { runCatching { store.saveRecent(next) } }
    }

    // ------------------------------------------------------------------ queue ops

    fun playFrom(list: List<Song>, index: Int) {
        if (list.isEmpty() || index !in list.indices) return
        _restored.value = false; pendingResumeMs = 0L; pendingNextIndex = -1
        continueConsumed = false
        _continueNote.value = null
        _queue.value = list.map { if (it.queueTag == "auto") it.copy(queueTag = "") else it }
        _index.value = index
        resetShuffle(index)
        loadCurrent(autoPlay = true)
    }

    fun playNow(song: Song) {
        _restored.value = false; pendingResumeMs = 0L; pendingNextIndex = -1
        val q = _queue.value
        val existing = q.indexOfFirst { it.key == song.key && it.source == song.source }
        if (existing >= 0) {
            _index.value = existing
            resetShuffle(existing)
        } else {
            _queue.value = q + song.copy(queueTag = "manual")
            _index.value = _queue.value.size - 1
            continueConsumed = false
            resetShuffle(_index.value)
        }
        loadCurrent(autoPlay = true)
    }

    fun addToQueue(songs: List<Song>): Int {
        val q = _queue.value.toMutableList()
        val keys = q.map { it.key }.toHashSet()
        val add = songs.filter { !it.isLocal && keys.add(it.key) }.map { it.copy(queueTag = "manual", recordedAt = 0L) }
        if (add.isEmpty()) return 0
        q.addAll(add)
        _queue.value = q
        continueConsumed = false
        if (_playMode.value == PlayMode.SHUFFLE) rebuildShuffle(q.size, _index.value.coerceAtLeast(0))
        persistIfDue(important = true)
        return add.size
    }

    fun playNextAll(list: List<Song>) {
        val cur = _current.value
        val q = _queue.value
        if (cur == null || _index.value !in q.indices || list.isEmpty()) { playFrom(list, 0); return }
        val next = list.filter { it.key != cur.key }.map { it.copy(queueTag = "manual", recordedAt = 0L) }
        if (next.isEmpty()) return
        _queue.value = q.subList(0, _index.value + 1).toList() + next
        continueConsumed = false
        resetShuffle(_index.value)
        persistIfDue(important = true)
    }

    fun playNext(song: Song) {
        val q = _queue.value.toMutableList()
        q.removeAll { it.key == song.key && it.source == song.source }
        val at = (_index.value + 1).coerceIn(0, q.size)
        q.add(at, song.copy(queueTag = "manual"))
        continueConsumed = false
        _queue.value = q
        if (_playMode.value == PlayMode.SHUFFLE) rebuildShuffle(q.size, _index.value)
    }

    fun appendAutoRecommended(songs: List<Song>, basedOn: Song, note: String = "已为你追加相似推荐 · 基于《${basedOn.title}》"): Int {
        if (songs.isEmpty()) return 0
        val q = _queue.value.toMutableList()
        val keys = q.map { it.key }.toHashSet()
        val add = songs.filter { it.key !in keys && !it.isLocal }.map { it.copy(queueTag = "auto", recordedAt = 0L, recSource = it.recSource) }
        if (add.isEmpty()) return 0
        q.addAll(add)
        _queue.value = q
        _continueNote.value = note
        if (_playMode.value == PlayMode.SHUFFLE) rebuildShuffle(q.size, _index.value.coerceAtLeast(0))
        persistIfDue(important = true)
        return add.size
    }

    fun setContinueNote(note: String?) { _continueNote.value = note }

    fun shouldSmartContinue(): Boolean =
        RecommendLogic.shouldAutoContinue(_queue.value, _index.value, app.settings.state.value.smartContinue, continueConsumed, CONTINUE_THRESHOLD)

    private fun maybeSmartContinue() {
        if (!app.settings.state.value.smartContinue) return
        val q = _queue.value
        val idx = _index.value
        if (q.isEmpty() || idx !in q.indices) return
        if (PlaybackNav.needUpcoming(q.size, idx, 2) == 0) return
        if (continueJob?.isActive == true) return
        continueJob = scope.launch {
            val seed = _current.value ?: _queue.value.getOrNull(_index.value) ?: return@launch
            val prefSrc = app.settings.state.value.defaultSource
            _continueNote.value = if (prefSrc == "qq_acct") "正在用 QQ 账号（0 积分）挑选与《${seed.title}》相似的歌曲…" else "正在为你挑选与《${seed.title}》相似的歌曲…"
            var added = 0
            for (attempt in 0..1) {
                try {
                    val exclude = (_queue.value + _recent.value.take(10)).distinctBy { it.key }
                    val recs = app.recommender.similar(seed, limit = 8, exclude = exclude)
                    if (recs.isNotEmpty()) { added = appendAutoRecommended(recs, seed); break }
                } catch (e: CancellationException) { throw e } catch (e: Exception) { if (attempt == 0) delay(1500) }
            }
            if (added == 0) _continueNote.value = null
        }
    }

    fun removeFromQueue(position: Int) {
        val q = _queue.value.toMutableList()
        if (position !in q.indices) return
        q.removeAt(position)
        val cur = _index.value
        _queue.value = q
        if (q.isEmpty()) { stop(); return }
        if (position < cur) {
            _index.value = cur - 1
            rebuildShuffle(q.size, _index.value)
        } else if (position == cur) {
            _index.value = position.coerceAtMost(q.size - 1)
            resetShuffle(_index.value)
            loadCurrent(autoPlay = _isPlaying.value)
        }
    }

    fun clearQueue() {
        stop()
        continueConsumed = false
        _continueNote.value = null
        _queue.value = emptyList()
        _index.value = -1
        _shuffleOrder.value = emptyList()
        _shuffleCursor.value = -1
    }

    fun jumpTo(position: Int) {
        val q = _queue.value
        if (position !in q.indices) return
        if (!isPendingRestore()) settleHistory()
        _restored.value = false; pendingResumeMs = 0L; pendingNextIndex = -1
        _index.value = position
        if (_playMode.value == PlayMode.SHUFFLE) {
            _shuffleOrder.value = shuffled(q.size, position)
            _shuffleCursor.value = 0
        }
        loadCurrent(autoPlay = true)
    }

    fun next(userInitiated: Boolean = true): Boolean {
        val q = _queue.value
        if (q.isEmpty()) return false
        if (!isPendingRestore()) settleHistory()
        val n = nextIndex(q.size, userInitiated)
        // v2.2.25（对齐 Android）：只有「队列真的只有 1 首」才走「尽力补歌 → 不行就重播当前」；队列 >1 时 nextIndex 必然返回不同的下一首
        // （ORDER 取下一格、SHUFFLE 到末尾自动开新一轮），不能再落到重播当前。
        if (n == null || (q.size == 1 && n == _index.value)) {
            if (userInitiated && q.isNotEmpty()) {
                recoverContinueThen { loadCurrent(autoPlay = true) }
                return true
            }
            if (n != null) { _index.value = n; loadCurrent(autoPlay = true); return true }
            return false
        }
        _index.value = n
        loadCurrent(autoPlay = true)
        return true
    }

    /** v2.2.13：单曲/队列不足时「下一首」的兜底：等最多 4 秒看能否补到新歌，补到就直接切到新歌；否则重播当前曲 */
    private fun recoverContinueThen(fallback: () -> Unit) {
        val q0 = _queue.value.size
        val idx0 = _index.value
        val token = ++loadToken
        loadJob?.cancel()
        loadJob = scope.launch {
            try {
                _resolving.value = true
                maybeSmartContinue()
                val cj = continueJob
                if (cj != null && cj.isActive) withTimeoutOrNull(4000L) { cj.join() }
                if (token != loadToken) return@launch
                _resolving.value = false
                val q = _queue.value
                if (q.size > q0 && idx0 >= 0 && idx0 < q.size) {
                    val nextIdx = (idx0 + 1).coerceAtMost(q.size - 1)
                    _index.value = nextIdx
                    loadCurrent(autoPlay = true)
                } else fallback()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == loadToken) { _resolving.value = false; fallback() }
            }
        }
    }

    /** v2.2.16：系统媒体卡/媒体键的「上一首」直接切上一首（restartIfLong=false）；站内按钮保留「>3 秒先回本曲开头」 */
    fun previous(restartIfLong: Boolean = true) {
        val q = _queue.value
        if (q.isEmpty()) return
        if (restartIfLong && _positionMs.value > 3000L) { seekTo(0L); return }
        val n = prevIndex(q.size) ?: return
        if (!isPendingRestore()) settleHistory()
        _index.value = n
        loadCurrent(autoPlay = true)
    }

    private fun onTrackEnded() {
        val q = _queue.value
        if (q.isEmpty()) return
        settleHistory(ended = true)
        _positionMs.value = _durationMs.value.takeIf { it > 0 } ?: _positionMs.value
        when (_playMode.value) {
            PlayMode.REPEAT_ONE -> { seekTo(0L); engine.resume() }
            PlayMode.ORDER -> {
                if (_index.value >= q.size - 1) { _isPlaying.value = false; onPlayerChanged?.invoke() }
                else { _index.value = _index.value + 1; loadCurrent(autoPlay = true) }
            }
            PlayMode.SHUFFLE -> {
                // v2.2.25：一轮放完 → 以当前曲为首开新一轮继续播（不再停播）
                val n = nextIndex(q.size, userInitiated = false)
                if (n == null) { _isPlaying.value = false; onPlayerChanged?.invoke() }
                else { _index.value = n; loadCurrent(autoPlay = true) }
            }
        }
    }

    /** 下一首下标（v2.2.25）：SHUFFLE 走 ShuffleNav —— 末尾自动开新一轮、序列失同步自愈 */
    private fun nextIndex(size: Int, userInitiated: Boolean): Int? {
        if (size <= 0) return null
        if (size == 1) return 0
        return when (_playMode.value) {
            PlayMode.ORDER, PlayMode.REPEAT_ONE -> (_index.value + 1) % size
            PlayMode.SHUFFLE -> {
                val step = com.wxmusic.app.core.ShuffleNav.next(size, _index.value, _shuffleOrder.value, _shuffleCursor.value)
                if (step != null) { _shuffleOrder.value = step.order; _shuffleCursor.value = step.cursor }
                step?.index
            }
        }
    }

    private fun prevIndex(size: Int): Int? {
        if (size <= 0) return null
        if (size == 1) return 0
        return when (_playMode.value) {
            PlayMode.ORDER, PlayMode.REPEAT_ONE -> (_index.value - 1 + size) % size
            PlayMode.SHUFFLE -> {
                val step = com.wxmusic.app.core.ShuffleNav.prev(size, _index.value, _shuffleOrder.value, _shuffleCursor.value)
                if (step != null) { _shuffleOrder.value = step.order; _shuffleCursor.value = step.cursor }
                step?.index
            }
        }
    }

    private fun shuffled(size: Int, first: Int): List<Int> = com.wxmusic.app.core.ShuffleNav.shuffled(size, first)
    private fun rebuildShuffle(size: Int, around: Int) {
        if (_playMode.value != PlayMode.SHUFFLE) return
        _shuffleOrder.value = shuffled(size, around.coerceIn(0, (size - 1).coerceAtLeast(0)))
        _shuffleCursor.value = 0
    }
    private fun resetShuffle(index: Int) {
        if (_playMode.value == PlayMode.SHUFFLE) rebuildShuffle(_queue.value.size, index)
        else { _shuffleOrder.value = emptyList(); _shuffleCursor.value = -1 }
    }

    fun setPlayMode(mode: PlayMode) {
        _playMode.value = mode
        if (mode == PlayMode.SHUFFLE) rebuildShuffle(_queue.value.size, _index.value.coerceAtLeast(0))
        if (!isPendingRestore()) persistIfDue(important = true)
    }

    fun cyclePlayMode(): PlayMode {
        val n = when (_playMode.value) { PlayMode.ORDER -> PlayMode.REPEAT_ONE; PlayMode.REPEAT_ONE -> PlayMode.SHUFFLE; PlayMode.SHUFFLE -> PlayMode.ORDER }
        setPlayMode(n)
        return n
    }

    // ------------------------------------------------------------------ transport

    fun isPendingRestore(): Boolean = _restored.value

    private fun resumeFromRestore() {
        val q = _queue.value
        val idx = _index.value
        _restored.value = false
        val nextIdx = pendingNextIndex
        val startAt = pendingResumeMs
        pendingResumeMs = 0L
        pendingNextIndex = -1
        if (nextIdx >= 0 && nextIdx in q.indices && nextIdx != idx) {
            _index.value = nextIdx
            resetShuffle(nextIdx)
            // v2.2.14：从断点恢复一律 force 重解析（久退后内存缓存/ekey 可能已过期）
            startLoad(q[nextIdx], autoPlay = true, force = true, startAtMs = 0L)
        } else {
            val song = q.getOrNull(idx) ?: _current.value ?: return
            startLoad(song, autoPlay = true, force = true, startAtMs = startAt)
        }
    }

    fun togglePlayPause() {
        if (_current.value == null) return
        if (isPendingRestore()) { resumeFromRestore(); return }
        when {
            engine.isPlaying -> { engine.pause(); runCatching { sessionHook?.onPlaybackState(false) } }
            !engineReadyForPlay -> loadCurrent(autoPlay = true)
            else -> { engine.resume(); _isPlaying.value = true; runCatching { sessionHook?.onPlaybackState(true) } }
        }
    }

    fun play() {
        if (_current.value == null) return
        if (isPendingRestore()) { resumeFromRestore(); return }
        if (!engineReadyForPlay) loadCurrent(autoPlay = true) else { engine.resume(); _isPlaying.value = true; runCatching { sessionHook?.onPlaybackState(true) } }
    }

    fun pause() {
        if (isPendingRestore()) return
        settleHistory()
        engine.pause()
        runCatching { sessionHook?.onPlaybackState(false) }
    }

    fun stop() {
        runCatching { engine.stop() }
        engineReadyForPlay = false
        _isPlaying.value = false
        _buffering.value = false
        _resolving.value = false
        _current.value = null
        _resolvedInfo.value = null
        _lyric.value = LyricState()
        _lyricIndex.value = -1
        _positionMs.value = 0L
        _durationMs.value = 0L
        _bufferedMs.value = 0L
        _error.value = null
        _playingLocal.value = false
        _restored.value = false
        pendingResumeMs = 0L
        pendingNextIndex = -1
        lastSavedAt = 0L
        persistJob?.cancel()
        scope.launch(Dispatchers.IO) { runCatching { store.clear() } }
        onPlayerChanged?.invoke()
        runCatching { sessionHook?.onPlaybackState(false) }
    }

    fun seekTo(ms: Long) {
        val dur = _durationMs.value
        val target = ms.coerceIn(0L, if (dur > 0) dur else Long.MAX_VALUE)
        if (isPendingRestore()) {
            _positionMs.value = target
            pendingResumeMs = if (dur > 0 && target >= dur - 2000L) 0L else target
            _restored.value = true
            persistIfDue(important = true)
            return
        }
        if (engineReadyForPlay) engine.seekTo(target)
        _positionMs.value = target
        val lines = _lyric.value.lines
        if (lines.isNotEmpty()) _lyricIndex.value = LrcParser.indexAt(lines, target)
        persistIfDue(important = true)
        runCatching { sessionHook?.onSeek(target) }
    }

    fun seekBy(deltaMs: Long) = seekTo(_positionMs.value + deltaMs)

    fun setVolume(v: Float) {
        val c = v.coerceIn(0f, 1f)
        engine.volume = c
        _volume.value = c
    }

    fun setSpeed(s: Float) {
        val c = s.coerceIn(0.5f, 2f)
        engine.speed = c
        _speed.value = c
    }

    // ------------------------------------------------------------------ loading

    private var loadJob: Job? = null
    private var loadToken = 0
    private var lyricJob: Job? = null
    private var retryCount = 0
    private var triedFallback = false
    private var netRetry = 0
    private var netRetryJob: Job? = null
    private var currentUrl: String = ""
    private var resumeAtMs: Long = 0L
    private var playedFromMs: Long = 0L

    private fun settleHistory(ended: Boolean = false) {
        val cur = _current.value ?: return
        if (cur.isLocal) return
        val dur = _durationMs.value
        val pos = _positionMs.value
        val listened = (pos - playedFromMs).coerceAtLeast(0L)
        val completed = ended || (dur > 0 && pos >= dur - 4000L)
        val skipped = !completed && dur > 20_000L && listened in 1..9_000L
        app.history.onProgress(cur.key, completed, skipped)
    }

    private fun loadCurrent(autoPlay: Boolean) {
        val song = _queue.value.getOrNull(_index.value) ?: return
        startLoad(song, autoPlay, force = false)
    }

    fun effectiveQuality(song: Song? = _current.value): String {
        if (song == null) return app.settings.state.value.defaultQuality
        return app.songPrefs[song.key] ?: app.settings.state.value.defaultQuality
    }

    fun preferredFor(song: Song): String = app.songPrefs[song.key] ?: app.settings.state.value.defaultQuality

    fun setSongQuality(quality: String) {
        val song = _current.value ?: return
        app.setSongPref(song.key, quality)
        _songQuality.value = quality
        if (isPendingRestore()) return
        val keepAt = _positionMs.value
        startLoad(song, autoPlay = _isPlaying.value || engine.isPlaying, force = false, startAtMs = keepAt)
    }

    fun clearSongQuality() {
        val song = _current.value ?: return
        app.setSongPref(song.key, null)
        _songQuality.value = null
        if (isPendingRestore()) return
        val keepAt = _positionMs.value
        startLoad(song, autoPlay = _isPlaying.value || engine.isPlaying, force = false, startAtMs = keepAt)
    }

    private fun startLoad(song: Song, autoPlay: Boolean, force: Boolean, startAtMs: Long = 0L) {
        val token = ++loadToken
        loadJob?.cancel()
        lyricJob?.cancel()
        netRetryJob?.cancel()
        netRetry = 0
        retryCount = 0
        triedFallback = false
        resumeAtMs = startAtMs.coerceAtLeast(0L)
        currentUrl = ""
        _error.value = null
        _restored.value = false
        engineReadyForPlay = false
        // v2.2.16：切到另一首歌时不清旧地址、不提前 stop（旧歌继续播到新地址解析完成再同帧换曲）；同一首重载保持原逻辑
        val switchingTrack = _current.value?.key != song.key
        if (!switchingTrack) _resolvedInfo.value = null
        _current.value = song
        _positionMs.value = resumeAtMs
        _durationMs.value = song.duration.toLong() * 1000L
        _bufferedMs.value = 0L
        _lyric.value = LyricState(loading = true)
        _lyricIndex.value = -1
        _playingLocal.value = false
        _resolving.value = false
        _songQuality.value = app.songPrefs[song.key]
        beginPlayLatency()
        lastSavedAt = 0L
        persistSnapshotNow(song)
        onPlayerChanged?.invoke()
        scope.launch { delay(300); maybeSmartContinue() }

        if (!switchingTrack) engine.stop()
        if (!song.isLocal) lyricJob = scope.launch(Dispatchers.IO) { loadLyric(song, token) }

        loadJob = scope.launch {
            try {
                // 1) 优先本地已下载文件（0 积分、离线可播）
                val local = if (app.settings.state.value.preferLocal) app.store.findLocalFor(song) else null
                if (local != null) {
                    _playingLocal.value = true
                    val r = ResolvedUrl(url = local.localPath, quality = local.localQuality.ifBlank { "local" }, ext = local.localPath.substringAfterLast('.', "flac"))
                    _resolvedInfo.value = r
                    currentUrl = r.url
                    setMedia(local.localPath, song.copy(title = local.title, artist = local.artist, album = local.album.ifBlank { song.album }, artwork = local.artwork.ifBlank { song.artwork }), autoPlay, isLocal = true)
                    if (token != loadToken) return@launch
                    if (resumeAtMs > 0) app.showToast("从 ${Text.fmtTime((resumeAtMs / 1000).toInt())} 继续播放（本地文件，0 积分）") else app.showToast("正在播放本地文件（${local.localQuality.uppercase()}，0 积分）")
                    recordRecent(song)
                    return@launch
                }
                // 2) 在线解析（240s 缓存；命中缓存 0 积分；QQ 账号音源直连腾讯、不走万象积分）
                _resolving.value = true
                val pref = preferredFor(song)
                app.repo.rememberSong(song)
                if (song.source == Src.QQ_ACCT) app.repo.rememberQqSong(song)
                val r = app.repo.resolve(song.source, song.id, pref, force = force)
                if (token != loadToken) return@launch
                _resolving.value = false
                _resolvedInfo.value = r
                currentUrl = r.url
                if (song.source == Src.QQ_ACCT) {
                    app.repo.lastQqDowngrade?.let { app.showToast(it, isError = false) }
                } else {
                    if (r.fromCache) app.ledger.addSaved(if (Quality.isLossless(r.quality)) 1.0 else 0.5)
                    if (r.note.isNotBlank()) app.showToast(r.note, isError = false)
                }
                // 通过本地代理播放（注入 Referer；QMC 实时解密；明文边播边缓存）
                val cacheKey = "${song.source}_${song.id}_${r.quality}_${r.encryption}"
                val playUrl = app.proxy.proxyUrl(r.url, ekey = if (r.encryption == "qmc") r.ekey else "", quality = r.quality, cacheKey = if (r.encryption == "qmc") "" else cacheKey)
                setMedia(playUrl, song, autoPlay, isLocal = false)
                recordRecent(song)
                if (resumeAtMs >= PlaybackRestore.MIN_RESUME_MS) app.showToast("从 ${Text.fmtTime((resumeAtMs / 1000).toInt())} 继续播放")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != loadToken) return@launch
                _resolving.value = false
                _error.value = when (e) {
                    is ApiException -> e.msg
                    else -> e.message ?: "解析播放地址失败"
                }
                _buffering.value = false
                _isPlaying.value = false
                engine.stop()
                app.showToast("解析失败：${_error.value}", isError = true)
                onPlayerChanged?.invoke()
            }
        }
    }

    private fun setMedia(uri: String, song: Song, autoPlay: Boolean, isLocal: Boolean) {
        val startAt = resumeAtMs
        resumeAtMs = 0L
        engineReadyForPlay = true
        engineStartAtMs = startAt
        engineAutoPlay = autoPlay
        _buffering.value = autoPlay
        if (startAt > 0) _positionMs.value = startAt
        engine.play(uri, startAtMs = startAt, autoPlay = autoPlay)
        if (autoPlay) _isPlaying.value = true
        runCatching { sessionHook?.onSongChanged(song) }
        runCatching { sessionHook?.onPlaybackState(autoPlay) }
    }

    private suspend fun loadLyric(song: Song, token: Int) {
        val raw = app.repo.lyric(song.source, song.id)
        val parsed = withContext(Dispatchers.Default) { LrcParser.parseWithMeta(raw) }
        if (token != loadToken) return
        _lyric.value = LyricState(raw = raw, lines = parsed.lines, plain = parsed.plain, loading = false, error = if (raw.isBlank()) "暂无歌词" else "")
        _lyricIndex.value = LrcParser.indexAt(parsed.lines, _positionMs.value)
        runCatching { sessionHook?.onLyricLoaded() }
    }

    /** v2.2.12：清除残留播放错误（换新 Key / 成功播放 / 设置页保存后调用） */
    fun clearPlaybackError() { if (_error.value != null) _error.value = null }

    /** v2.2.12：兜底——每次全屏播放页打开都检查一次补歌（不足 2 首才补，不会重复花积分） */
    fun onNowPlayingOpened() {
        scope.launch { delay(300); runCatching { maybeSmartContinue() } }
    }

    fun retryCurrent() {
        val song = _current.value ?: return
        if (!song.isLocal) app.repo.invalidateUrl(song.source, song.id)
        startLoad(song, autoPlay = true, force = true)
    }

    // ------------------------------------------------------------------ error handling

    private suspend fun handlePlaybackError(codeName: String, httpCode: Int?, message: String) {
        val song = _current.value ?: return
        val detail = TrackError.describe(codeName, httpCode, message)
        if (_playingLocal.value || song.isLocal) {
            _isPlaying.value = false
            _error.value = "本地文件无法播放（可能已被移动或删除）"
            app.showToast("播放失败：${_error.value}", isError = true)
            return
        }
        // 网络类错误：静默退避重试（1s→2s→4s，最多 3 次，直接重试原地址不花积分）
        if (com.wxmusic.app.core.BgPolicy.isNetworkishError(codeName, httpCode) && netRetry < com.wxmusic.app.core.BgPolicy.MAX_NET_RETRIES) {
            netRetry++
            val waitMs = com.wxmusic.app.core.BgPolicy.retryDelayMs(netRetry)
            val token = loadToken
            netRetryJob?.cancel()
            netRetryJob = scope.launch {
                delay(waitMs)
                if (token != loadToken) return@launch
                val pos = _positionMs.value
                engine.play(currentUrl, startAtMs = pos, autoPlay = true)
            }
            return
        }
        // 第一次失败：视为地址过期 / 403 / 网络抖动 → 强制重新解析一次并重试
        if (retryCount == 0) {
            retryCount = 1
            val token = ++loadToken
            loadJob?.cancel()
            val posBefore = _positionMs.value.takeIf { it > 0 } ?: resumeAtMs
            val friendly = if (song.source == Src.KUWO) com.wxmusic.app.core.CacheFreshness.friendlyExpiredMessage() else null
            app.showToast(friendly ?: "播放出错（${codeName}${if (httpCode != null) " · HTTP $httpCode" else ""}），正在重新解析地址…", isError = true)
            loadJob = scope.launch {
                try {
                    _resolving.value = true
                    val r = app.repo.resolve(song.source, song.id, preferredFor(song), force = true)
                    if (token != loadToken) return@launch
                    _resolving.value = false
                    _resolvedInfo.value = r
                    currentUrl = r.url
                    if (song.source == Src.QQ_ACCT) app.repo.lastQqDowngrade?.let { app.showToast(it, isError = false) }
                    else if (r.note.isNotBlank()) app.showToast(r.note, isError = false)
                    val cacheKey = "${song.source}_${song.id}_${r.quality}_${r.encryption}"
                    val playUrl = app.proxy.proxyUrl(r.url, ekey = if (r.encryption == "qmc") r.ekey else "", quality = r.quality, cacheKey = if (r.encryption == "qmc") "" else cacheKey)
                    resumeAtMs = posBefore
                    setMedia(playUrl, song, autoPlay = true, isLocal = false)
                } catch (e: Exception) {
                    if (token != loadToken) return@launch
                    _resolving.value = false
                    tryFallbackOrFail(song, detail, (e as? ApiException)?.msg ?: e.message ?: "")
                }
            }
            return
        }
        tryFallbackOrFail(song, detail, "")
    }

    private fun tryFallbackOrFail(song: Song, codeName: String, extra: String) {
        if (!triedFallback) {
            triedFallback = true
            val q = _queue.value
            val alt = q.firstOrNull { s -> !s.isLocal && s.normKey == song.normKey && !(s.source == song.source && s.id == song.id) }
            if (alt != null) {
                app.showToast("《${song.title}》此源播放失败（$codeName），自动尝试候选：${alt.displayPlatform}", isError = true)
                val keepAt = _positionMs.value
                val q2 = _queue.value.toMutableList()
                if (_index.value in q2.indices) q2[_index.value] = alt
                _queue.value = q2
                startLoad(alt, autoPlay = true, force = false, startAtMs = keepAt)
                return
            }
        }
        val safeExtra = if (com.wxmusic.app.core.CacheFreshness.isVipExpiredMessage(extra)) com.wxmusic.app.core.CacheFreshness.friendlyExpiredMessage() else extra
        val detail = TrackError.failText(codeName, safeExtra)
        _error.value = detail
        _isPlaying.value = false
        _buffering.value = false
        engine.stop()
        app.showToast("$detail，可点重试或换一个音源", isError = true)
        onPlayerChanged?.invoke()
    }

    fun release() {
        loadJob?.cancel(); lyricJob?.cancel(); netRetryJob?.cancel(); continueJob?.cancel()
        engine.release()
    }
}
