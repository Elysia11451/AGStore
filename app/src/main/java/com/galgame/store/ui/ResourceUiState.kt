package com.galgame.store.ui

import com.galgame.store.data.content.ContentMode
import com.galgame.store.data.resources.ResourceProviderStatus
import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.resources.ResourceSort

sealed interface ResourceUiState {
    data object Idle : ResourceUiState
    data object Loading : ResourceUiState

    data class Ready(
        val records: List<ResourceRecord>,
        val provider: String,
        val providerId: String,
        val capturedAtMillis: Long?,
        val note: String,
        val providerStatuses: List<ResourceProviderStatus> = emptyList(),
    ) : ResourceUiState

    data class Empty(val message: String) : ResourceUiState
    data class Unavailable(val message: String) : ResourceUiState
    data class Failed(val message: String) : ResourceUiState
}

/** 按内容模式过滤并排序；Ready 里保留全部记录，切换模式不需要重新请求。 */
fun ResourceUiState.visibleRecords(mode: ContentMode): List<ResourceRecord> {
    if (this !is ResourceUiState.Ready) return emptyList()
    return ResourceSort.sorted(records.filter { mode.includes(it.isNsfw) })
}
