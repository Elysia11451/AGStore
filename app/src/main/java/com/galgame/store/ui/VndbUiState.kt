package com.galgame.store.ui

import com.galgame.store.data.vndb.VisualNovelMetadata

/** 详情页里 VNDB 补充资料的界面状态。 */
sealed interface VndbUiState {
    /** 尚未进入详情页或尚未触发加载。 */
    data object Idle : VndbUiState

    /** 本地目录没有关联 VNDB ID。绝不按标题猜测外部记录。 */
    data object NotLinked : VndbUiState

    /** 正在请求；[stale] 用于手动重试时继续展示上一份资料。 */
    data class Loading(
        val stale: VisualNovelMetadata? = null,
        val staleSavedAtMillis: Long? = null,
    ) : VndbUiState

    /** TTL 内命中本地缓存，未发起网络请求。 */
    data class Cached(
        val metadata: VisualNovelMetadata,
        val savedAtMillis: Long,
    ) : VndbUiState

    /** 本次从 VNDB 获取成功。 */
    data class Fresh(
        val metadata: VisualNovelMetadata,
        val savedAtMillis: Long,
    ) : VndbUiState

    /** 获取失败；如果有旧缓存，继续展示并标注「可能不是最新」。 */
    data class Failed(
        val message: String,
        val stale: VisualNovelMetadata? = null,
        val staleSavedAtMillis: Long? = null,
    ) : VndbUiState

    /** VNDB 明确没有该 ID（可能已失效）。 */
    data class Invalid(
        val message: String,
        val checkedAtMillis: Long? = null,
    ) : VndbUiState
}

/** 当前状态里可以展示的资料（失败时是过期缓存）。 */
val VndbUiState.metadataOrNull: VisualNovelMetadata?
    get() = when (this) {
        is VndbUiState.Cached -> metadata
        is VndbUiState.Fresh -> metadata
        is VndbUiState.Loading -> stale
        is VndbUiState.Failed -> stale
        else -> null
    }

/** 当前资料对应的真实获取时间；没有就不返回 0 或「刚刚」。 */
val VndbUiState.savedAtMillisOrNull: Long?
    get() = when (this) {
        is VndbUiState.Cached -> savedAtMillis
        is VndbUiState.Fresh -> savedAtMillis
        is VndbUiState.Loading -> staleSavedAtMillis
        is VndbUiState.Failed -> staleSavedAtMillis
        else -> null
    }
