package com.wxmusic.app.core

import kotlinx.serialization.Serializable
import java.util.Calendar

/** 积分统计范围（v1.5.1：一天 / 一个月 / 永久，可选；由 PointLedger 持久化） */
object PointRange {
    const val DAY = "day"
    const val MONTH = "month"
    const val ALL = "all"
    val LIST = listOf(DAY, MONTH, ALL)
    fun label(r: String): String = when (r) { DAY -> "一天"; MONTH -> "一个月"; else -> "永久" }
    fun norm(r: String?): String = if (r in LIST) r!! else ALL
}

/** 一条积分记录：kind = spend（消耗）或 saved（缓存/本地省下） */
@Serializable
data class PointRecord(val label: String, val points: Double, val time: Long, val kind: String = "spend")

/**
 * 积分统计纯逻辑（JVM 单测覆盖）：
 * - 范围过滤：一天 = 今天 00:00 起；一个月 = 本月 1 日 00:00 起；永久 = 全部
 * - 中文默认时区（Calendar.getInstance）与系统一致
 */
object PointStats {
    const val KIND_SPEND = "spend"
    const val KIND_SAVED = "saved"
    /** 记录最多保留条数（超出丢弃最旧；永久总额另由累计值保证不丢） */
    const val MAX_RECORDS = 2000

    fun dayStart(now: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = now
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    fun monthStart(now: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = now
        c.set(Calendar.DAY_OF_MONTH, 1)
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    fun inRange(time: Long, now: Long, range: String): Boolean = when (PointRange.norm(range)) {
        PointRange.DAY -> time >= dayStart(now)
        PointRange.MONTH -> time >= monthStart(now)
        else -> true
    }

    /**
     * 某个范围（一天/一个月/永久）的合计：
     * 永久 = 记录之和与累计值 [allTime] 的较大者（记录超过 MAX_RECORDS 被裁剪后仍不丢总额）；
     * 一天/一个月 = 当前记录列表中该范围内该 kind 之和（只统计已保留的记录，足够精确）。
     */
    fun sum(records: List<PointRecord>, kind: String, range: String, now: Long, allTime: Double): Double {
        val r = PointRange.norm(range)
        if (r == PointRange.ALL) {
            val s = records.filter { it.kind == kind }.sumOf { it.points }
            return maxOf(s, allTime)
        }
        return records.filter { it.kind == kind && inRange(it.time, now, r) }.sumOf { it.points }
    }

    fun rangeLabel(range: String): String = when (PointRange.norm(range)) {
        PointRange.DAY -> "今日估算消耗"
        PointRange.MONTH -> "本月估算消耗"
        else -> "累计估算消耗"
    }
}
