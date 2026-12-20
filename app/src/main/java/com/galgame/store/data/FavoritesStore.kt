package com.galgame.store.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 收藏的本地持久化。
 *
 * M0 使用 SharedPreferences（需求明确暂不引入数据库），只保存 id 集合；
 * 后续换 Room / DataStore 时保持 favorites 与 toggle 两个接口不变即可。
 */
class FavoritesStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _favorites = MutableStateFlow(load())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    fun isFavorite(gameId: String): Boolean = _favorites.value.contains(gameId)

    fun toggle(gameId: String) {
        val next = _favorites.value.toMutableSet()
        if (!next.add(gameId)) {
            next.remove(gameId)
        }
        persist(next)
    }

    private fun load(): Set<String> =
        prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet().orEmpty()

    private fun persist(next: Set<String>) {
        prefs.edit().putStringSet(KEY_FAVORITES, next).apply()
        _favorites.value = next.toSet()
    }

    private companion object {
        const val PREFS_NAME = "galgame_store_favorites"
        const val KEY_FAVORITES = "favorite_game_ids"
    }
}
