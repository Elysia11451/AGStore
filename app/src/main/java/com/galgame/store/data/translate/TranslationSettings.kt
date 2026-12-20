package com.galgame.store.data.translate

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 简介翻译的用户设置：总开关与「优先离线」；原文与译文始终分开保存。 */
class TranslationSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("r6_translation", Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _preferOffline = MutableStateFlow(prefs.getBoolean(KEY_OFFLINE, true))
    val preferOffline: StateFlow<Boolean> = _preferOffline.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        _enabled.value = value
    }

    fun setPreferOffline(value: Boolean) {
        prefs.edit().putBoolean(KEY_OFFLINE, value).apply()
        _preferOffline.value = value
    }

    private companion object {
        const val KEY_ENABLED = "synopsis_translation_enabled"
        const val KEY_OFFLINE = "synopsis_translation_prefer_offline"
    }
}
