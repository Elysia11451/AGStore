package com.galgame.store.data

/** 列表页的查询条件（关键词 + 分类 + 只看收藏）。 */
data class GameQuery(
    val keyword: String = "",
    val genre: String? = null,
    val favoritesOnly: Boolean = false,
)

/**
 * 目录查询的纯函数实现，方便 JVM 单元测试（不依赖 Android 运行时）。
 */
object GameCatalog {
    const val ALL_GENRES = "全部"

    /** 从数据中收集分类，按首次出现顺序输出：全部 + 出现过的分类。 */
    fun genresOf(games: List<Game>): List<String> {
        val seen = LinkedHashSet<String>()
        games.forEach { game -> game.genres.forEach { seen.add(it) } }
        return listOf(ALL_GENRES) + seen
    }

    /**
     * 目录更新后，如果当前选中的分类已不存在，就回退到「全部」，
     * 避免刷新后列表空白。
     */
    fun resolveSelectedGenre(genres: List<String>, requested: String): String =
        if (genres.contains(requested)) requested else ALL_GENRES

    fun search(
        games: List<Game>,
        query: GameQuery,
        favoriteIds: Set<String> = emptySet(),
    ): List<Game> {
        val keyword = query.keyword.trim().lowercase()
        return games.filter { game ->
            val matchesKeyword = keyword.isEmpty() ||
                game.title.lowercase().contains(keyword) ||
                game.originalTitle?.lowercase()?.contains(keyword) == true ||
                game.aliases.any { it.lowercase().contains(keyword) } ||
                game.developer.lowercase().contains(keyword) ||
                game.tagline.lowercase().contains(keyword) ||
                game.genres.any { it.lowercase().contains(keyword) } ||
                game.languages.any { it.lowercase().contains(keyword) }

            val matchesGenre = query.genre == null ||
                query.genre == ALL_GENRES ||
                game.genres.contains(query.genre)

            val matchesFavorite = !query.favoritesOnly || favoriteIds.contains(game.id)

            matchesKeyword && matchesGenre && matchesFavorite
        }
    }
}
