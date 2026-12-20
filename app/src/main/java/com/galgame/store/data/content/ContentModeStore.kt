package com.galgame.store.data.content

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 内容模式持久化；默认 SFW，切换后立即生效。 */
class ContentModeStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _mode = MutableStateFlow(ContentMode.fromStored(prefs.getString(KEY_MODE, null)))
    val mode: StateFlow<ContentMode> = _mode.asStateFlow()

    fun set(mode: ContentMode) {
        if (_mode.value == mode) return
        prefs.edit().putString(KEY_MODE, mode.name).apply()
        _mode.value = mode
    }

    private companion object {
        const val PREFS_NAME = "content-mode"
        const val KEY_MODE = "mode"
    }
}
