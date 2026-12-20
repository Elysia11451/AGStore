package com.galgame.store.data.appearance

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 应用内明暗模式，默认跟随系统。 */
enum class ThemePreference(val displayName: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
}

/**
 * 两套官方 Material 3 调色：
 * - 2021：Material 3 初始基线，lightColorScheme() / darkColorScheme()；
 * - 2025：Material 3 Expressive，浅色使用 expressiveLightColorScheme()，
 *   深色沿用官方 darkColorScheme()（Material3 目前未提供 expressiveDarkColorScheme）。
 */
enum class ColorPalette(val displayName: String, val supporting: String) {
    M3_2021("2021 经典", "Material 3 官方基线配色"),
    M3_2025("2025 灵动", "Material 3 Expressive 官方配色"),
}

data class AppearanceSettings(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    /** 壁纸动态取色（Material You）。按需求默认关闭，用户可在外观页手动开启。 */
    val dynamicColor: Boolean = false,
    val palette: ColorPalette = ColorPalette.M3_2025,
    /** 开启 M3 Expressive 弹簧；关闭后使用标准 MotionScheme。 */
    val springMotion: Boolean = true,
)

/**
 * 外观偏好的唯一持久化入口。使用 SharedPreferences 而非 DataStore，
 * 保持当前项目轻量、可同步读取初始状态的风格。
 */
class AppearanceStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppearanceSettings> = _settings.asStateFlow()

    fun setThemePreference(value: ThemePreference) {
        prefs.edit().putString(KEY_THEME, value.name).apply()
        _settings.value = _settings.value.copy(themePreference = value)
    }

    fun setDynamicColor(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC, enabled).apply()
        _settings.value = _settings.value.copy(dynamicColor = enabled)
    }

    fun setPalette(value: ColorPalette) {
        prefs.edit().putString(KEY_PALETTE, value.name).apply()
        _settings.value = _settings.value.copy(palette = value)
    }

    fun setSpringMotion(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SPRING, enabled).apply()
        _settings.value = _settings.value.copy(springMotion = enabled)
    }

    private fun read(): AppearanceSettings {
        val defaults = AppearanceSettings()
        return AppearanceSettings(
            themePreference = ThemePreference.entries.firstOrNull {
                it.name == prefs.getString(KEY_THEME, null)
            } ?: defaults.themePreference,
            dynamicColor = prefs.getBoolean(KEY_DYNAMIC, defaults.dynamicColor),
            palette = ColorPalette.entries.firstOrNull {
                it.name == prefs.getString(KEY_PALETTE, null)
            } ?: defaults.palette,
            springMotion = prefs.getBoolean(KEY_SPRING, defaults.springMotion),
        )
    }

    private companion object {
        const val PREFS_NAME = "appearance"
        const val KEY_THEME = "theme_preference"
        const val KEY_DYNAMIC = "dynamic_color"
        const val KEY_PALETTE = "palette"
        const val KEY_SPRING = "spring_motion"
    }
}
