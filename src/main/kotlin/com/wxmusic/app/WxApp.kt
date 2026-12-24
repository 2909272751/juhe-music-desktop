package com.wxmusic.app

import com.wxmusic.app.core.Song
import com.wxmusic.app.data.ApiClient
import com.wxmusic.app.data.AppPaths
import com.wxmusic.app.data.DiscoverRepository
import com.wxmusic.app.data.DownloadManager
import com.wxmusic.app.data.HistoryStore
import com.wxmusic.app.data.LibraryStore
import com.wxmusic.app.data.MediaProxy
import com.wxmusic.app.data.PlaybackStore
import com.wxmusic.app.data.PointLedger
import com.wxmusic.app.data.QqAccount
import com.wxmusic.app.data.QqClient
import com.wxmusic.app.data.RecommendRepository
import com.wxmusic.app.data.SearchRepository
import com.wxmusic.app.data.SettingsStore
import com.wxmusic.app.player.PlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 桌面端全局单例容器（对应 Android WxApp Application）：
 * 手动依赖注入；settings 同步加载（决定默认 Key/音质），其余懒加载；数据目录见 [AppPaths]。
 */
class WxApp {
    val settings: SettingsStore by lazy { SettingsStore() }
    val api: ApiClient by lazy { ApiClient().also { it.apiKey = settings.state.value.apiKey } }
    val store: LibraryStore by lazy { LibraryStore() }
    val qqClient: QqClient by lazy { QqClient() }
    val qqAccount: QqAccount by lazy { QqAccount(qqClient) }
    val ledger: PointLedger by lazy { PointLedger(File(AppPaths.filesDir, "point_stats.json")) }
    val repo: SearchRepository by lazy {
        SearchRepository(api, AppPaths.cacheDir, ledger, qqClient, qqAccount).also { it.qqAccountRef = qqAccount }
    }
    val recommender: RecommendRepository by lazy {
        // v2.2.11：推荐/智能续播跟随设置的默认音源；默认 qq_acct 时用 QQ 账号搜索（0 积分）
        RecommendRepository(
            api, ledger, store,
            defaultSourceProvider = { settings.state.value.defaultSource },
            qqSearch = { kw -> repo.searchQq(kw, 1) }
        )
    }
    val history: HistoryStore by lazy { HistoryStore() }
    val discover: DiscoverRepository by lazy { DiscoverRepository(api, ledger, qqClient, qqAccount) }
    /** 搜索/曲库共用的详情页导航（专辑/歌单/榜单/歌手/本地歌单详情覆盖层） */
    val discoverNav = com.wxmusic.app.ui.DiscoverNav()
    /** 「加入歌单」选中的待加入歌曲（非空时弹出本地歌单选择弹层） */
    private val _playlistPicker = MutableStateFlow<List<Song>>(emptyList())
    val playlistPicker: StateFlow<List<Song>> = _playlistPicker.asStateFlow()
    fun openPlaylistPicker(songs: List<Song>) { _playlistPicker.value = songs }
    fun closePlaylistPicker() { _playlistPicker.value = emptyList() }
    /** 桌面端媒体代理（注入 Referer / QMC 实时解密 / 边播边缓存） */
    val proxy: MediaProxy by lazy {
        MediaProxy().also { p -> p.maxCacheBytes = com.wxmusic.app.core.MediaCachePolicy.bytesOf(settings.state.value.maxCacheMb) }
    }
    val downloads: DownloadManager by lazy {
        DownloadManager(repo, store, api).also {
            it.onNotify = { m, err -> showToast(m, err) }
            it.qualityOverride = { song -> songPrefs[song.key] }
        }
    }
    /** 逐曲首选音质（song.key → quality），持久化到 song_quality_prefs.json */
    val songPrefs = ConcurrentHashMap<String, String>()
    private val songPrefsFile by lazy { File(AppPaths.filesDir, "song_quality_prefs.json") }
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val playback: PlaybackController by lazy { PlaybackController(this) }

    data class UiMessage(val id: Long, val text: String, val isError: Boolean = false)
    private val _toast = MutableStateFlow<UiMessage?>(null)
    val toast: StateFlow<UiMessage?> = _toast.asStateFlow()
    private var msgSeq = 0L
    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online.asStateFlow()

    init {
        settings
        appScope.launch {
            runCatching { loadPlaybackPrefs() }
            runCatching { store.refreshLocal() }
            runCatching { if (qqAccount.isLoggedIn) qqAccount.verifyAndEnrich() }
        }
    }

    fun loadPlaybackPrefs() {
        runCatching {
            if (songPrefsFile.exists()) {
                songPrefsFile.readText().split('\n').mapNotNull { line ->
                    val i = line.indexOf('='); if (i <= 0) null else line.substring(0, i) to line.substring(i + 1)
                }.forEach { (k, v) -> songPrefs[k] = v }
            }
        }
    }

    fun setSongPref(songKey: String, quality: String?) = synchronized(songPrefs) {
        if (quality == null) songPrefs.remove(songKey) else songPrefs[songKey] = quality
        runCatching { songPrefsFile.writeText(songPrefs.entries.joinToString("\n") { it.key + "=" + it.value }) }
    }

    fun showToast(text: String, isError: Boolean = false) { _toast.value = UiMessage(++msgSeq, text, isError) }
    fun clearToast(id: Long) { if (_toast.value?.id == id) _toast.value = null }
    fun setOnline(v: Boolean) { _online.value = v }

    /** v2.2.18：收藏 = 加入/移出「我的歌单」（0 积分）。返回操作后是否已收藏 */
    fun toggleRecord(song: Song): Boolean {
        if (song.isLocal) return false
        return if (store.isRecorded(song.source, song.id)) {
            store.removeRecord(song.source, song.id)
            showToast("已从我的歌单移除")
            false
        } else {
            store.addRecord(song)
            showToast("已加入我的歌单（0 积分，之后搜索优先命中）")
            true
        }
    }

    fun shutdown() {
        runCatching { playback.release() }
        runCatching { downloads.shutdown() }
        runCatching { proxy.shutdown() }
    }
}
