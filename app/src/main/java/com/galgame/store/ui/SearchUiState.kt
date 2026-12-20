package com.galgame.store.ui

import com.galgame.store.data.search.SearchWork
import com.galgame.store.data.search.SourceSearchStatus

data class DiscoveredSearchUiState(
    val query: String = "",
    val loading: Boolean = false,
    val works: List<SearchWork> = emptyList(),
    val statuses: List<SourceSearchStatus> = emptyList(),
    val message: String? = null,
    val allFailed: Boolean = false,
    val partial: Boolean = false,
    val searched: Boolean = false,
    val fromCache: Boolean = false,
    /** 本轮结果已经先用本地索引立即展示（Local First）。 */
    val localOnly: Boolean = false,
    /** 后台还在核验新候选身份；界面显示「正在补充搜索结果」，不假装已匹配。 */
    val verifying: Boolean = false,
) {
    val sourceCount: Int get() = statuses.size
    val failedCount: Int get() = statuses.count { it.state == com.galgame.store.data.search.SourceSearchState.FAILED }
    val readyCount: Int get() = statuses.count { it.state == com.galgame.store.data.search.SourceSearchState.READY }
}
