package com.wxmusic.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wxmusic.app.WxApp
import com.wxmusic.app.core.Quality
import com.wxmusic.app.core.QualityInfo
import com.wxmusic.app.core.QualityPlan
import com.wxmusic.app.core.Song
import com.wxmusic.app.core.Src
import com.wxmusic.app.core.Text
import com.wxmusic.app.data.DownloadStatus

/**
 * 歌曲行（v1.4.0 收拢行操作）：
 * - 整行点击直接播放；右侧只保留 3 个 ≥48dp 触控按钮：♡ 收藏（加入我的歌单，0 积分）/ ▶ 播放 / ⋯ 更多
 * - 「更多」底部菜单：下载到手机（或 暂停/继续/重下）、加入歌单、下一首播放、切换音质
 * - 标题下：来源 / 音质角标（整组可点 → 音质弹层）/ 我的歌单 / 本地已下载 / 下载进度
 * - 摘要行（最高音质·大小·码率）点击展开逐档明细（等级·码率·大小）
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun SongRow(
    app: WxApp,
    song: Song,
    index: Int,
    recorded: Boolean,
    localMatch: Song?,
    /** v2.2.18：已弃用（入库与歌单合并）；保留参数仅为兼容旧调用点 */
    fromRecords: Boolean = false,
    playing: Boolean,
    playbackRunning: Boolean = true,
    modifier: Modifier = Modifier,
    /** v2.2.18：歌单多选删除模式（长按歌曲行进入） */
    selectMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    onPlay: () -> Unit,
    onToggleRecord: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onQueueNext: (() -> Unit)? = { app.playback.playNext(song); app.showToast("已设为下一首播放：${song.title}") },
    onRemove: (() -> Unit)? = null,
    onDeleteLocal: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = { app.openPlaylistPicker(listOf(song)) }
) {
    var expandQualities by remember(song.key) { mutableStateOf(false) }
    var qualityDialog by remember(song.key) { mutableStateOf(false) }
    var pickerOpen by remember(song.key) { mutableStateOf(false) }
    var moreOpen by remember(song.key) { mutableStateOf(false) }
    val songPref = app.songPrefs[song.key]
    val dlTask = app.downloads.tasks.collectAsState().value.firstOrNull { it.key == song.key && it.status != DownloadStatus.CANCELLED }
    val shape = RoundedCornerShape(20.dp)
    val bg by animateColorAsState(if (playing) Palette.Accent.copy(alpha = 0.09f) else Color.Transparent, tween(240), label = "rowBg")
    val lineColor by animateColorAsState(if (playing) Palette.Accent.copy(alpha = 0.55f) else Color.Transparent, tween(240), label = "rowLine")

    Column(
        modifier = modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .combinedPressable(
                scaleDown = 0.975f,
                onClick = {
                    // v2.2.21：行点击统一触觉（多选模式由 onToggleSelect 自己触发）
                    if (selectMode) onToggleSelect?.invoke() else {
                        Unit
                        onPlay()
                    }
                },
                onLongClick = if (selectMode) null else onLongPress
            )
            .clip(shape)
            .background(if (selectMode && selected) Palette.Accent.copy(alpha = 0.14f) else bg)
            .border(1.dp, if (selectMode && selected) Palette.Accent.copy(alpha = 0.6f) else lineColor, shape)
            .padding(start = 10.dp, end = 4.dp, top = 12.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selectMode) {
                val c = if (selected) Palette.Accent else Palette.TextTertiary
                Box(
                    Modifier.size(30.dp).padding(end = 6.dp).clip(CircleShape)
                        .background(if (selected) Palette.Accent else Color.Transparent)
                        .border(1.5.dp, c, CircleShape),
                    contentAlignment = Alignment.Center
                ) { if (selected) Icon(Icons.Rounded.Check, "已选中", tint = Palette.Ink, modifier = Modifier.size(17.dp)) }
            }
            Box(contentAlignment = Alignment.Center) {
                CoverImage(song, Modifier.size(60.dp), RoundedCornerShape(14.dp))
                if (playing) {
                    Box(Modifier.size(60.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                        PlayingBars(color = Palette.Accent2, playing = playbackRunning)
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, color = if (playing) Palette.Accent2 else Palette.TextPrimary, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(
                    buildString {
                        append(song.artist)
                        if (song.album.isNotBlank()) append(" · ").append(song.album)
                        if (song.duration > 0) append(" · ").append(Text.fmtTime(song.duration))
                    },
                    color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(7.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (song.isLocal) {
                        Tag("本地文件", Palette.Good)
                        val q = song.localQuality
                        if (q.isNotBlank()) Tag(Quality.badge(q) + " " + Quality.levelText(q), if (Quality.isLossless(q)) Palette.Good else Palette.Accent2)
                        if (song.localSize > 0) Tag(Text.fmtSize(song.localSize), Palette.Gold)
                    } else {
                        SourceTag(song.source)
                        // 音质标签整组可点：直接切换本曲首选音质（不必进播放页/展开明细），当前首选以「首选 xx」标出
                        Row(
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).pressScale(0.94f, true) { pickerOpen = true }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val displayInfos = remember(song.qualityInfo, song.source) {
                                val dispKeys = com.wxmusic.app.core.ApiCodec.normalizeDisplayQualities(song.source, song.qualityInfo).map { it.key }.toSet()
                                song.qualityInfo.filter { it.key in dispKeys }
                            }
                            if (displayInfos.isNotEmpty()) QualityTags(infos = displayInfos, max = if (expandQualities) 10 else 3)
                            else if (song.source == Src.KUWO) {
                                // 酷我榜单/推荐条目未声明 qualities（v1.5.0）：不写死「只有 FLAC/320K/128K」，按酷我能力显示可选高档位（母带/全景声 QMC 实时解密，失败自动降级）
                                val restricted = remember(song.key) { app.repo.kuwoRestriction() }
                                val caps = if (restricted == null) listOf(QualityInfo("master"), QualityInfo("flac"), QualityInfo("320k"), QualityInfo("128k"))
                                           else listOf(QualityInfo("flac"), QualityInfo("320k"), QualityInfo("128k"))
                                QualityTags(infos = caps, max = if (expandQualities) 10 else 3)
                            } else Tag("选音质", Palette.Accent2)
                            val defQ = app.settings.state.value.defaultQuality
                            val shown = songPref ?: defQ
                            Box(Modifier.clip(RoundedCornerShape(6.dp)).background(Palette.Accent.copy(alpha = if (songPref != null) 0.22f else 0.10f)).border(1.dp, Palette.Accent.copy(alpha = if (songPref != null) 0.7f else 0.32f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.5.dp)) {
                                Text((if (songPref != null) "首选 " else "切换·") + Quality.badge(shown) + " ▾", color = Palette.Accent2, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                        if (recorded) Tag("我的歌单", Palette.Bad.copy(alpha = 0.9f))
                        if (localMatch != null) Tag("本地已下载", Palette.Accent2)
                        if (dlTask != null) {
                            when (dlTask.status) {
                                DownloadStatus.DOWNLOADING, DownloadStatus.RESOLVING, DownloadStatus.QUEUED -> {
                                    val pct = if (dlTask.total > 0) "${(dlTask.progress * 100).toInt()}%" else Text.fmtSize(dlTask.bytes)
                                    Tag("下载中 $pct", Palette.Accent, filled = true)
                                }
                                DownloadStatus.PAUSED -> Tag("已暂停 ${(dlTask.progress * 100).toInt()}%", Palette.Warn)
                                DownloadStatus.FAILED -> Tag("下载失败", Palette.Bad)
                                DownloadStatus.COMPLETED -> Tag("已下载", Palette.Accent2)
                                else -> {}
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            // ---------- 行尾：只保留 收藏 / 播放 / 更多 三个按钮（触控 ≥48dp） ----------
            Row(verticalAlignment = Alignment.CenterVertically) {
                val touch = 48.dp
                if (onToggleRecord != null && onRemove == null && onDeleteLocal == null) {
                    Box(
                        modifier = Modifier.size(touch).pressScale(0.86f, true) { Unit; onToggleRecord() },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(if (recorded) Palette.Bad.copy(alpha = 0.16f) else Color.Transparent).border(1.dp, if (recorded) Palette.Bad.copy(alpha = 0.5f) else Palette.LineStrong, CircleShape),
                            contentAlignment = Alignment.Center
                        ) { Icon(if (recorded) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (recorded) "已在「我的歌单」（点击移出）" else "收藏到「我的歌单」（0 积分）", tint = if (recorded) Palette.Bad else Palette.TextSecondary, modifier = Modifier.size(17.dp)) }
                    }
                } else if (onRemove != null) {
                    // 歌单内条目（我的歌单/本地歌单）：实心心形，点击走「移除确认」
                    Box(
                        modifier = Modifier.size(touch).pressScale(0.86f, true) { onRemove() },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(Modifier.size(34.dp).clip(CircleShape).background(Palette.Bad.copy(alpha = 0.16f)).border(1.dp, Palette.Bad.copy(alpha = 0.5f), CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Favorite, "从歌单移除", tint = Palette.Bad, modifier = Modifier.size(17.dp))
                        }
                    }
                }
                Box(
                    modifier = Modifier.pressScale(0.88f, true) { Unit; onPlay() }.size(touch),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(if (playing) Palette.BrandGradient else Brush.horizontalGradient(listOf(Color(0x1FFFFFFF), Color(0x1FFFFFFF)))).border(1.dp, if (playing) Color.Transparent else Palette.LineStrong, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(if (playing) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow, "播放", tint = if (playing) Palette.Ink else Palette.TextPrimary, modifier = Modifier.size(22.dp))
                    }
                }
                Box(
                    modifier = Modifier.size(touch).pressScale(0.86f, true) { Unit; moreOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Color.Transparent).border(1.dp, Palette.LineStrong, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.MoreHoriz, "更多操作", tint = Palette.TextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        if (song.isLocal) return@Column

        // 摘要行：音质 / 大小 / 音效等级（点击展开明细）
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 74.dp, top = 8.dp, end = 52.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (song.qualityInfo.isNotEmpty()) {
                val text = if (expandQualities) "收起音质明细" else qualityBrief(song)
                Row(
                    modifier = Modifier.weight(1f).clip(CircleShape).pressScale(0.96f, true) { expandQualities = !expandQualities }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text, color = if (expandQualities) Palette.Accent2 else Palette.TextTertiary, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium, fontSize = 10.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(3.dp))
                    Box(Modifier.size(14.dp).clip(CircleShape).background(Color(0x0FFFFFFF)), contentAlignment = Alignment.Center) {
                        Text(if (expandQualities) "▴" else "▾", color = Palette.TextTertiary, fontSize = 8.sp, lineHeight = 8.sp)
                    }
                }
            }
        }

        // 精确信息展开：逐档音质 等级 / 码率 / 大小
        AnimatedVisibility(visible = expandQualities && song.qualityInfo.isNotEmpty(), enter = expandVertically(tween(240)) + fadeIn(), exit = shrinkVertically(tween(180)) + fadeOut()) {
            SongQualityDetail(app, song, fromRecords, Modifier.padding(start = 74.dp, end = 4.dp, top = 6.dp))
        }
    }
    if (qualityDialog) DownloadQualityDialog(app = app, song = song, currentTask = dlTask, onDismiss = { qualityDialog = false })
    if (pickerOpen) PlaybackQualityDialog(app = app, song = song, onDismiss = { pickerOpen = false })
    if (moreOpen) {
        val st = dlTask?.status
        val active = st == DownloadStatus.DOWNLOADING || st == DownloadStatus.RESOLVING || st == DownloadStatus.QUEUED
        val more: List<Pair<String, () -> Unit>> = buildList {
            if (onDeleteLocal != null) {
                add("删除本地文件" to onDeleteLocal)
            } else {
                if (onQueueNext != null) add("下一首播放" to onQueueNext)
                if (onDownload != null) {
                    val label = when (st) {
                        DownloadStatus.DOWNLOADING, DownloadStatus.RESOLVING, DownloadStatus.QUEUED -> "暂停下载（${(dlTask.progress * 100).toInt()}%）"
                        DownloadStatus.PAUSED -> "继续下载（${(dlTask.progress * 100).toInt()}%）"
                        DownloadStatus.COMPLETED -> "重新下载 / 换音质"
                        DownloadStatus.FAILED -> "重试下载"
                        else -> "下载到手机"
                    }
                    add(label to {
                        when (st) {
                            DownloadStatus.DOWNLOADING, DownloadStatus.RESOLVING, DownloadStatus.QUEUED -> { app.downloads.pause(song.key); app.showToast("已暂停：${song.title}") }
                            DownloadStatus.PAUSED -> { app.downloads.resume(song.key); app.showToast("继续下载：${song.title}") }
                            else -> qualityDialog = true
                        }
                    })
                }
                add("切换音质…" to { pickerOpen = true })
                if (onAddToPlaylist != null) add("加入歌单" to onAddToPlaylist)
            }
        }
        SongMoreSheet(song = song, onDismiss = { moreOpen = false }, actions = more)
    }
}

/** 一句话摘要：最高音质 + 等级 + 大小 + 码率 */
fun qualityBrief(song: Song): String {
    val infos = song.qualityInfo
    val best = Quality.sorted(infos.map { it.key }).firstOrNull() ?: return "音质信息：未知"
    val q = infos.firstOrNull { it.key == best }
    val sb = StringBuilder()
    sb.append("最高 ").append(Quality.badge(best))
    val lvl = Quality.levelText(best)
    if (lvl.isNotBlank()) sb.append(" · ").append(lvl)
    val size = q?.size ?: 0L
    if (size > 0) sb.append(" · ").append(Text.fmtSize(size))
    val br = q?.bitrate ?: 0
    if (br > 0) sb.append(" · ").append(Text.fmtBitrateKbps(br))
    val others = infos.map { it.key }.filter { it != best }
    if (others.isNotEmpty()) sb.append(" · 另含 ").append(others.joinToString(" / ") { Quality.badge(it) })
    return sb.toString()
}

/** 展开后的逐档音质明细：每档 名称 · 等级 · 码率 · 文件大小 · 是否默认解析目标 */
@Composable
private fun SongQualityDetail(app: WxApp, song: Song, fromRecords: Boolean, modifier: Modifier = Modifier) {
    val pref = app.settings.state.collectAsState().value.defaultQuality
    val userPick = app.songPrefs[song.key]
    // 实际生效的音质：该曲单独选择 > 默认音质
    val effective = userPick ?: pref
    val plan = remember(song.qualityInfo, effective, song.source) { QualityPlan.plan(effective, song.qualities, song.source) }
    val realAvail = remember(song.qualityInfo, song.source) { QualityPlan.effectiveAvailable(song.source, song.qualities) }
    val realInfos = remember(song.qualityInfo, realAvail) { song.qualityInfo.filter { it.key in realAvail } }
    Column(
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x0FFFFFFF)).border(1.dp, Palette.Line, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Eyebrow("AUDIO SPEC", Palette.Accent2, Modifier.weight(1f))
            Text(if (fromRecords) "歌单快照 · 不耗积分" else "搜索快照 · 不耗积分", color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall)
        }
        val losslessCount = realInfos.count { Quality.isLossless(it.key) }
        val losslessSize = realInfos.filter { Quality.isLossless(it.key) }.maxOfOrNull { it.size } ?: 0L
        val maxBr = realInfos.maxOfOrNull { it.bitrate } ?: 0
        Text(
            buildString {
                append("音效等级：共 ${song.qualityInfo.size} 档，含无损 $losslessCount 档")
                if (losslessSize > 0) append(" · 最大无损 ${Text.fmtSize(losslessSize)}")
                if (maxBr > 0) append(" · 峰值码率 ${Text.fmtBitrateKbps(maxBr)}")
                if ("master" in realAvail) append(" · 支持臻品母带")
            },
            color = Palette.Good, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
        )
        // 可真实解析的档位：点一下即可设为本曲首选音质（仅万象来源；QQ 账号来自其自身音质链）
        val selectable = song.source != Src.QQ_ACCT
        for (q in song.qualityInfo) {
            val supported = q.key in realAvail || song.source == Src.QQ_ACCT
            val isTarget = q.key == plan.firstOrNull()
            val isUserPick = userPick == q.key
            Row(
                Modifier.fillMaxWidth().then(
                    if (selectable && supported) Modifier.clip(RoundedCornerShape(8.dp)).pressScale(0.97f, true) {
                        // 设为本曲首选音质：在线播放与下载都优先走该档位（已在播放当前曲则立即按新音质重解析）
                        app.setSongPref(song.key, q.key)
                        if (app.playback.current.value?.key == song.key) app.playback.setSongQuality(q.key)
                        app.showToast("《${song.title}》首选音质：${Quality.badge(q.key)}" + if (q.key == Quality.MASTER && song.source == Src.KUWO) "（臻品母带 · QMC 实时解密）" else "")
                    }.padding(vertical = 2.dp) else Modifier.padding(vertical = 2.dp)
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val color = if (Quality.isLossless(q.key)) Palette.Good else if (q.key == "320k" || q.key == "192k") Palette.Accent2 else Palette.TextSecondary
                Tag(Quality.badge(q.key), color, filled = isTarget)
                Spacer(Modifier.width(8.dp))
                Text(Quality.levelText(q.key), color = Palette.TextPrimary, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), modifier = Modifier.width(56.dp))
                Text(if (q.bitrate > 0) Text.fmtBitrateKbps(q.bitrate) else "码率未知", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text(if (q.size > 0) Text.fmtSize(q.size) else "大小未知", color = if (q.size > 0) Palette.Gold else Palette.TextTertiary, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.width(52.dp), contentAlignment = Alignment.CenterEnd) {
                    when {
                        isUserPick -> Text(if (q.key == Quality.MASTER && song.source == Src.KUWO) "首选·加密" else "首选", color = Palette.Accent2, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                        isTarget && userPick != null -> Text("将解析", color = Palette.Accent, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                        isTarget -> Text("默认", color = Palette.Accent, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                        q.key == Quality.MASTER && song.source == Src.KUWO -> Text("选母带", color = Palette.Gold, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                    }
                }
            }
        }
        val hint = if (selectable) "点档位设为本曲首选；按 ${plan.joinToString(" → ") { Quality.badge(it) }} 依次解析" else ""
        Text(hint, color = Palette.TextTertiary, style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp))
    }
}

/** 播放中的跳动音柱 */
@Composable
fun PlayingBars(color: Color = Palette.Accent2, playing: Boolean = true, modifier: Modifier = Modifier) {
    // v1.7.0 省电：暂停时不启动无限动画（此前 playing=false 仍以 0.45↔0.55 无限摆动、每帧重组）
    if (!playing) {
        Row(modifier = modifier.height(18.dp), horizontalArrangement = Arrangement.spacedBy(2.5.dp), verticalAlignment = Alignment.CenterVertically) {
            for (h in listOf(0.45f, 0.6f, 0.5f, 0.55f)) {
                Box(Modifier.width(3.dp).height(18.dp * h).clip(CircleShape).background(color.copy(alpha = 0.6f)))
            }
        }
        return
    }
    // v2.1.5：最后一处 rememberInfiniteTransition 改为按需 30fps 时钟（仅播放中运行，节拍与原来一致）
    val phase = rememberAmbientPhase(active = true, periodMs = 520, fps = 30)
    val bars = listOf(
        (0.35f + 0.65f * waveOf(phase)).coerceIn(0.35f, 1f),
        (1f - 0.70f * waveOf(phase * (520f / 430f))).coerceIn(0.3f, 1f),
        (0.5f + 0.45f * waveOf(phase * (520f / 610f))).coerceIn(0.5f, 0.95f),
        (0.85f - 0.45f * waveOf(phase * (520f / 480f))).coerceIn(0.4f, 0.85f),
    )
    Row(modifier = modifier.height(18.dp), horizontalArrangement = Arrangement.spacedBy(2.5.dp), verticalAlignment = Alignment.CenterVertically) {
        for (h in bars) {
            Box(Modifier.width(3.dp).height(18.dp * h).clip(CircleShape).background(color))
        }
    }
}

/** 整行点击 + 长按（带按压缩放），列表行共用 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun Modifier.combinedPressable(scaleDown: Float = 0.975f, enabled: Boolean = true, onClick: () -> Unit, onLongClick: (() -> Unit)? = null): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) scaleDown else 1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium), label = "rowPress")
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        // 桌面端：右键（次要按键）等同于「长按」，用于歌单多选/卡片菜单；鼠标左键长按同样触发 onLongClick
        .then(
            if (enabled && onLongClick != null) Modifier.pointerInput(enabled, onLongClick) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val ev = currentEvent
                    if (ev.buttons.isSecondaryPressed) {
                        down.consume()
                        onLongClick.invoke()
                    }
                }
            } else Modifier
        )
        .combinedClickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick, onLongClick = onLongClick)
}
