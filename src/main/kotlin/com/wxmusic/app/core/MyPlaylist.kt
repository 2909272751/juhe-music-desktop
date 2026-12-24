package com.wxmusic.app.core

/**
 * v2.2.18：「我的歌单」系统歌单与「入库」合并的纯逻辑（JVM 单测覆盖）。
 *
 * - 固定 id [ID]，名称「我的歌单」，置顶、不可删除、不可重命名；
 * - 旧「入库记录」（records）首次启动整体迁入「我的歌单」（按 key 去重、保留 recordedAt 顺序）；
 * - 外部歌单加入本地歌单时同名复用（不再要求用户起名）。
 */
object MyPlaylist {
    const val ID = "pl_my"
    const val NAME = "我的歌单"

    fun isSystem(id: String?): Boolean = id == ID

    /** 保证「我的歌单」存在且置顶（放在首位）；返回新列表 */
    fun ensure(playlists: List<LocalPlaylist>, now: Long = System.currentTimeMillis()): List<LocalPlaylist> {
        val mine = playlists.firstOrNull { it.id == ID }
            ?: LocalPlaylist(id = ID, name = NAME, createdAt = now, updatedAt = now)
        val others = playlists.filter { it.id != ID }
        return listOf(if (mine.name == NAME) mine else mine.copy(name = NAME)) + others
    }

    /**
     * 把旧「入库记录」迁入「我的歌单」（幂等：按 key 去重，重复执行不会重复添加）。
     * [records] 为原有顺序（新→旧）；迁移后「我的歌单」里按 recordedAt 新→旧排列。
     */
    fun migrateRecords(records: List<Song>, playlists: List<LocalPlaylist>, now: Long = System.currentTimeMillis()): List<LocalPlaylist> {
        val base = ensure(playlists, now)
        if (records.isEmpty()) return base
        val mine = base.first { it.id == ID }
        val existing = mine.songs.map { it.key }.toHashSet()
        val incoming = records
            .filter { !it.isLocal && it.title.isNotBlank() }
            .distinctBy { it.key }
            .filter { existing.add(it.key) }
            .map { it.copy(queueTag = "") }
        if (incoming.isEmpty()) return base
        val merged = (incoming + mine.songs)
            .distinctBy { it.key }
            .sortedByDescending { it.recordedAt }
        return listOf(
            mine.copy(songs = merged, updatedAt = now)
        ) + base.drop(1)
    }

    /**
     * 按名称找歌单（忽略首尾空白与大小写），找不到则新建。用于「整张外部歌单加入本地歌单」：
     * 直接使用外部歌单原名，同名复用。
     * @return (歌单, 是否为新建)
     */
    fun byNameOrCreate(name: String, playlists: List<LocalPlaylist>, newId: String, now: Long = System.currentTimeMillis()): Pair<LocalPlaylist, Boolean> {
        val n = name.trim().ifBlank { "未命名歌单" }.take(30)
        if (n == NAME) {
            val mine = playlists.firstOrNull { it.id == ID } ?: LocalPlaylist(id = ID, name = NAME, createdAt = now, updatedAt = now)
            return mine to (mine.id != ID || playlists.none { it.id == ID })
        }
        playlists.firstOrNull { it.id != ID && it.name.trim().equals(n, ignoreCase = true) }?.let { return it to false }
        return LocalPlaylist(id = newId, name = n, createdAt = now, updatedAt = now) to true
    }

    /**
     * v2.2.18：从歌单移除若干 key（不存在的 key 容错）。
     * @return (剩余歌曲, 实际移除数量)
     */
    fun removeKeys(songs: List<Song>, keys: Collection<String>): Pair<List<Song>, Int> {
        if (keys.isEmpty() || songs.isEmpty()) return songs to 0
        val set = keys.toHashSet()
        val rest = songs.filter { it.key !in set }
        return rest to (songs.size - rest.size)
    }

    /** 合并结果：added = 实际新增数（-1 = 源是系统歌单，不允许删除源）；total = 目标歌单合并后总数 */
    data class MergeResult(val added: Int, val total: Int)

    /**
     * v2.2.20：把 [source] 合并进 [target]（按 key 去重、保持目标原顺序、新歌追加到末尾）。
     * 「我的歌单」不可作为源被删除（返回 added = -1，不改变任何歌单）；
     * 源与目标相同或目标不存在返回 added = 0、total = 0。合并成功后源歌单被删除（除非源是系统歌单）。
     */
    fun merge(sourceId: String, targetId: String, playlists: List<LocalPlaylist>, now: Long = System.currentTimeMillis()): Pair<List<LocalPlaylist>, MergeResult> {
        if (sourceId == targetId) return playlists to MergeResult(0, 0)
        if (isSystem(sourceId)) return playlists to MergeResult(-1, 0)
        val source = playlists.firstOrNull { it.id == sourceId } ?: return playlists to MergeResult(0, 0)
        val target = playlists.firstOrNull { it.id == targetId } ?: return playlists to MergeResult(0, 0)
        val keys = target.songs.map { it.key }.toHashSet()
        val fresh = source.songs.filter { !it.isLocal && it.title.isNotBlank() && keys.add(it.key) }
        val mergedTarget = target.copy(songs = target.songs + fresh, updatedAt = now)
        val out = playlists.map {
            when (it.id) {
                targetId -> mergedTarget
                else -> it
            }
        }.filter { it.id != sourceId }
        return out to MergeResult(fresh.size, mergedTarget.songs.size)
    }

    /** 是否允许重命名/删除（系统歌单不允许） */
    fun canModify(id: String?): Boolean = !isSystem(id)
}
