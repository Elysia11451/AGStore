package com.galgame.store.data.recommend

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 首页设置。默认「显示仅有资料的作品」关闭：
 * 只有 VNDB 资料、没有已确认资源匹配的作品不进入首页。
 */
class HomeFeedSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _showMetadataOnly = MutableStateFlow(prefs.getBoolean(KEY_METADATA_ONLY, false))
    val showMetadataOnly: StateFlow<Boolean> = _showMetadataOnly.asStateFlow()

    fun setShowMetadataOnly(value: Boolean) {
        if (_showMetadataOnly.value == value) return
        prefs.edit().putBoolean(KEY_METADATA_ONLY, value).apply()
        _showMetadataOnly.value = value
    }

    private companion object {
        const val PREFS_NAME = "r6_home_feed"
        const val KEY_METADATA_ONLY = "show_metadata_only"
    }
}
