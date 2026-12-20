package com.galgame.store.data.matcher

import com.galgame.store.data.search.SearchWork
import java.util.Locale

/**
 * R6.4 匹配关系索引：把持久化的 [WorkSourceMatch] 变成 O(1) 查询。
 *
 * R6.3 的 `GameListUiState.matchFor` 对每个作品线性扫描全部匹配关系；
 * 首页/搜索每帧、每个卡片都会触发一次，目录越大越慢。这里在匹配关系变化时
 * 一次性建立索引，之后按 canonical ID 或 VNDB ID 直接读取。
 *
 * 只读视图：不修改、不删除任何匹配关系；待确认/已拒绝关系仍然保留在原始列表里。
 */
class MatchRegistry private constructor(
    private val source: List<WorkSourceMatch>,
    private val allByCanonical: Map<String, List<WorkSourceMatch>>,
    private val bestByCanonical: Map<String, WorkSourceMatch>,
    private val bestByVndb: Map<String, WorkSourceMatch>,
) {

    val size: Int get() = source.size

    /** 与 [source] 顺序一致；用于需要完整列表的界面（匹配管理页）。 */
    fun all(): List<WorkSourceMatch> = source

    fun allFor(workId: String): List<WorkSourceMatch> = allByCanonical[workId].orEmpty()

    /**
     * 作品最相关的匹配关系：已确认优先，其次分数，再按更新时间。
     * 同 canonical ID 找不到时用 VNDB ID 兜底（搜索合并可能刚改变 canonical ID）。
     */
    fun forWork(work: SearchWork): WorkSourceMatch? {
        bestByCanonical[work.id]?.let { return it }
        val vndb = work.vndbId?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return if (vndb.isBlank()) null else bestByVndb[vndb]
    }

    fun forWorkId(workId: String): WorkSourceMatch? = bestByCanonical[workId]

    /** 只有确认关系才算「身份已确认」；待确认/未匹配不得冒充。 */
    fun confirmedFor(work: SearchWork): WorkSourceMatch? = forWork(work)?.takeIf { it.matchStatus.isConfirmed }

    /** 找出指向同一 VNDB 的其他来源关系（用于展示「多来源」标签）。 */
    fun confirmedByVndb(vndbId: String): List<WorkSourceMatch> =
        bestByVndb[vndbId.trim().lowercase(Locale.ROOT)]?.let { listOf(it) }.orEmpty()

    companion object {
        val EMPTY: MatchRegistry = MatchRegistry(emptyList(), emptyMap(), emptyMap(), emptyMap())

        fun of(matches: List<WorkSourceMatch>): MatchRegistry {
            if (matches.isEmpty()) return EMPTY
            val allByCanonical = matches.groupBy { it.canonicalWorkId }
            val bestByCanonical = allByCanonical.mapValues { (_, rows) -> bestOf(rows) }
            val bestByVndb = matches
                .filter { it.vndbId.isNotBlank() }
                .groupBy { it.vndbId.trim().lowercase(Locale.ROOT) }
                .mapValues { (_, rows) -> bestOf(rows) }
            return MatchRegistry(matches, allByCanonical, bestByCanonical, bestByVndb)
        }

        private fun bestOf(rows: List<WorkSourceMatch>): WorkSourceMatch =
            rows.maxWithOrNull(
                compareBy<WorkSourceMatch> { if (it.matchStatus.isConfirmed) 1 else 0 }
                    .thenBy { if (it.matchStatus == MatchStatus.MANUAL_CONFIRMED) 1 else 0 }
                    .thenBy { it.confidenceScore }
                    .thenBy { it.updatedAt },
            ) ?: rows.first()
    }
}
