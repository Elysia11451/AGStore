package com.galgame.store.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 搜索与筛选逻辑的纯 JVM 测试。 */
class GameCatalogTest {

    private fun game(
        id: String,
        title: String,
        genres: List<String>,
        languages: List<String> = listOf("简体中文"),
        developer: String = "测试社",
        aliases: List<String> = emptyList(),
    ): Game = Game(
        id = id,
        title = title,
        developer = developer,
        releaseYear = 2024,
        ageRating = "全年龄（12+）",
        tagline = "tagline of " + id,
        summary = "summary of " + id,
        genres = genres,
        languages = languages,
        aliases = aliases,
    )

    private val games = listOf(
        game("a", "星屑信箱", listOf("悬疑", "校园")),
        game("b", "Tideglass", listOf("奇幻"), listOf("English")),
        game("c", "轨道咖啡馆", listOf("科幻", "治愈")),
    )

    @Test
    fun emptyQueryReturnsEverything() {
        val result = GameCatalog.search(games, GameQuery())
        assertEquals(3, result.size)
    }

    @Test
    fun keywordMatchesTitleCaseInsensitive() {
        val result = GameCatalog.search(games, GameQuery(keyword = "tideglass"))
        assertEquals(listOf("b"), result.map { it.id })
    }

    @Test
    fun keywordMatchesChineseTitle() {
        val result = GameCatalog.search(games, GameQuery(keyword = "星屑"))
        assertEquals(listOf("a"), result.map { it.id })
    }

    @Test
    fun keywordMatchesGenreAndLanguage() {
        assertEquals(listOf("c"), GameCatalog.search(games, GameQuery(keyword = "科幻")).map { it.id })
        assertEquals(listOf("b"), GameCatalog.search(games, GameQuery(keyword = "english")).map { it.id })
    }

    @Test
    fun keywordIsTrimmed() {
        val result = GameCatalog.search(games, GameQuery(keyword = "  星屑  "))
        assertEquals(listOf("a"), result.map { it.id })
    }

    @Test
    fun genreFilterWorks() {
        val result = GameCatalog.search(games, GameQuery(genre = "校园"))
        assertEquals(listOf("a"), result.map { it.id })
    }

    @Test
    fun allGenreReturnsEverything() {
        val result = GameCatalog.search(games, GameQuery(genre = GameCatalog.ALL_GENRES))
        assertEquals(3, result.size)
    }

    @Test
    fun favoritesOnlyFilter() {
        val result = GameCatalog.search(
            games = games,
            query = GameQuery(favoritesOnly = true),
            favoriteIds = setOf("b"),
        )
        assertEquals(listOf("b"), result.map { it.id })
    }

    @Test
    fun genreAndKeywordCombine() {
        val result = GameCatalog.search(games, GameQuery(keyword = "星", genre = "悬疑"))
        assertEquals(listOf("a"), result.map { it.id })
    }

    @Test
    fun genresAreDeduplicatedAndStable() {
        val genres = GameCatalog.genresOf(games)
        assertEquals(GameCatalog.ALL_GENRES, genres.first())
        assertEquals(genres.size, genres.toSet().size)
        assertTrue(genres.contains("悬疑"))
    }

    @Test
    fun emptyKeywordWithNoMatchReturnsEmpty() {
        val result = GameCatalog.search(games, GameQuery(keyword = "不存在的关键字"))
        assertTrue(result.isEmpty())
    }

    @Test
    fun keywordMatchesAliases() {
        val aliasGame = game(
            id = "d",
            title = "星轨列车",
            genres = listOf("科幻"),
            aliases = listOf("Star Rail Diary", "星轨日记"),
        )

        assertEquals(
            listOf("d"),
            GameCatalog.search(listOf(aliasGame), GameQuery(keyword = "star rail")).map { it.id },
        )
        assertEquals(
            listOf("d"),
            GameCatalog.search(listOf(aliasGame), GameQuery(keyword = "星轨日记")).map { it.id },
        )
    }

    @Test
    fun aliasDoesNotAffectGenreOrFavoriteFilters() {
        val aliasGame = game(
            id = "e",
            title = "潮汐玻璃",
            genres = listOf("奇幻"),
            aliases = listOf("Tideglass"),
        )
        val result = GameCatalog.search(
            games = listOf(aliasGame),
            query = GameQuery(keyword = "tideglass", genre = "科幻"),
        )
        assertTrue("别名命中也要受分类筛选约束", result.isEmpty())
    }
}
