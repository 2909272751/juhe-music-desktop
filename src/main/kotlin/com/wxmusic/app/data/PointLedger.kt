package com.wxmusic.app.data

import com.wxmusic.app.core.PointRange
import com.wxmusic.app.core.PointRecord
import com.wxmusic.app.core.PointStats
import com.wxmusic.app.core.Quality
import com.wxmusic.app.core.Sources
import com.wxmusic.app.core.Src
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 积分消耗账本（本机估算统计；v1.5.1 起**持久化**到 `point_stats.json`，重启不再清零）：
 * - 每条消耗/省下记录带时间戳；统计范围可选 一天（今日）/ 一个月（本月）/ 永久（累计）
 * - 支持手动清空（清空记录、累计值与范围设置并落盘）；写入防抖 300ms 异步，不阻塞主线程
 */
class PointLedger(private val file: File? = null) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Serializable
    private data class Persisted(
        val records: List<PointRecord> = emptyList(),
        val spentAll: Double = 0.0,
        val savedAll: Double = 0.0,
        val range: String = PointRange.ALL,
        /** 被手动清空前的时间点：早于它的记录/累计值不计入（异步读盘回来也不会把已清空的数据合并回来） */
        val clearedAt: Long = 0L
    )

    data class LedgerEntry(val label: String, val points: Double, val time: Long)

    private var records: List<PointRecord> = emptyList()
    private var spentAll = 0.0
    private var savedAll = 0.0
    private var saveJob: kotlinx.coroutines.Job? = null
    @Volatile private var loaded = false
    private var clearedAt = 0L

    private val _range = MutableStateFlow(PointRange.ALL)
    val range: StateFlow<String> = _range.asStateFlow()

    private val _total = MutableStateFlow(0.0)
    /** 当前范围（一天/一个月/永久）的消耗估算合计 */
    val total: StateFlow<Double> = _total.asStateFlow()

    private val _last = MutableStateFlow<LedgerEntry?>(null)
    val last: StateFlow<LedgerEntry?> = _last.asStateFlow()

    private val _history = MutableStateFlow<List<LedgerEntry>>(emptyList())
    /** 最近 50 条消耗记录（新的在前） */
    val history: StateFlow<List<LedgerEntry>> = _history.asStateFlow()

    private val _savedPoints = MutableStateFlow(0.0)
    /** 当前范围的「缓存/本地省下」合计 */
    val savedPoints: StateFlow<Double> = _savedPoints.asStateFlow()

    init {
        // 异步读盘（小文件，不阻塞冷启动）；读到后与内存中已有的记录合并（启动瞬间可能已产生新记录）
        if (file != null) {
            scope.launch {
                val p = runCatching { if (file.exists() && file.length() > 0) json.decodeFromString(Persisted.serializer(), file.readText()) else null }.getOrNull()
                synchronized(this@PointLedger) {
                    if (p != null && p.clearedAt >= clearedAt) {
                        // 磁盘数据比内存新：以磁盘为准（保留启动后产生的新记录）
                        val mem = records
                        records = (mem + p.records).distinctBy { it.time to it.label }.sortedByDescending { it.time }.take(PointStats.MAX_RECORDS)
                        spentAll = maxOf(spentAll, p.spentAll)
                        savedAll = maxOf(savedAll, p.savedAll)
                        clearedAt = p.clearedAt
                        if (_last.value == null) _range.value = PointRange.norm(p.range)
                    }
                    loaded = true
                    recompute()
                }
            }
        } else {
            loaded = true
        }
    }

    private fun now(): Long = System.currentTimeMillis()

    private fun recompute() {
        val n = now()
        val r = _range.value
        _total.value = PointStats.sum(records, PointStats.KIND_SPEND, r, n, spentAll)
        _savedPoints.value = PointStats.sum(records, PointStats.KIND_SAVED, r, n, savedAll)
        _history.value = records.filter { it.kind == PointStats.KIND_SPEND }.take(50).map { LedgerEntry(it.label, it.points, it.time) }
        _last.value = _history.value.firstOrNull()
    }

    /** 切换统计范围：一天 / 一个月 / 永久（持久化） */
    fun setRange(range: String) {
        val r = PointRange.norm(range)
        synchronized(this) {
            if (_range.value == r) return
            _range.value = r
            recompute()
            scheduleSave()
        }
    }

    fun addSearch(source: String) {
        if (source == Src.QQ_ACCT) return   // QQ 账号音源直连腾讯，不消耗万象积分
        val p = if (source == Sources.AUTO) 1.5 else (Sources.def(source)?.points ?: 0.5)
        add("在线搜索 · ${Sources.label(source)}", p, PointStats.KIND_SPEND)
    }

    fun addResolve(source: String, quality: String) {
        if (source == Src.QQ_ACCT) return
        // 解析播放地址 0.5–1 积分/首：无损类按 1 积分，其他 0.5 积分估算
        val p = if (Quality.isLossless(quality)) 1.0 else 0.5
        add("解析播放地址 · ${Sources.label(source)}", p, PointStats.KIND_SPEND)
    }

    fun addSaved(points: Double) {
        synchronized(this) {
            val rec = PointRecord("缓存/本地省下", points, now(), PointStats.KIND_SAVED)
            records = (listOf(rec) + records).take(PointStats.MAX_RECORDS)
            savedAll += points
            recompute()
            scheduleSave()
        }
    }

    /** 兼容旧调用（测试/其他类）：默认记为消耗 */
    fun add(label: String, p: Double) = add(label, p, PointStats.KIND_SPEND)

    private fun add(label: String, p: Double, kind: String) {
        synchronized(this) {
            val rec = PointRecord(label, p, now(), kind)
            records = (listOf(rec) + records).take(PointStats.MAX_RECORDS)
            if (kind == PointStats.KIND_SPEND) spentAll += p else savedAll += p
            recompute()
            scheduleSave()
        }
    }

    /** 手动清空：清空全部记录与累计值（保留当前范围选择）并立即落盘 */
    fun reset() {
        synchronized(this) {
            records = emptyList()
            spentAll = 0.0
            savedAll = 0.0
            clearedAt = now()
            _last.value = null
            _history.value = emptyList()
            recompute()
            saveJob?.cancel()
            saveNow()
        }
    }

    private fun scheduleSave() {
        if (file == null) return
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(300)
            saveNow()
        }
    }

    private fun saveNow() {
        val f = file ?: return
        val data = synchronized(this) { Persisted(records = records, spentAll = spentAll, savedAll = savedAll, range = _range.value, clearedAt = clearedAt) }
        runCatching {
            val text = json.encodeToString(Persisted.serializer(), data)
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(f)) { f.writeText(text); tmp.delete() }
        }
    }
}
