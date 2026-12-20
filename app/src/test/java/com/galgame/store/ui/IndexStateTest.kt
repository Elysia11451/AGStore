package com.galgame.store.ui

import com.galgame.store.data.GameCatalog
import com.galgame.store.data.GameQuery
import com.galgame.store.data.IndexOrigin
import com.galgame.store.data.content.ContentMode
import com.galgame.store.data.testGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 索引刷新对界面状态的影响：只允许替换 games / genres / 来源信息，
 * 不能顺手清掉收藏、关键词或分类选择。
 */
class IndexStateTest {

    private fun stateWithFavorites(): GameListUiState = GameListUiState(
        loading = false,
        games = listOf(
            testGame("a", title = "星屑信箱", genres = listOf("悬疑")),
            testGame("b", title = "潮汐玻璃", genres = listOf("奇幻")),
        ),
        genres = listOf(GameCatalog.ALL_GENRES, "悬疑", "奇幻"),
        keyword = "星",
        selectedGenre = "悬疑",
        favorites = setOf("a", "removed-game"),
        origin = IndexOrigin.BUNDLED,
    )

    @Test
    fun swappingIndexKeepsFavoritesKeywordAndGenre() {
        val current = stateWithFavorites()
        val newGames = listOf(
            testGame("a", title = "星屑信箱（新版）", genres = listOf("悬疑")),
            testGame("c", title = "星轨列车", genres = listOf("科幻")),
        )

        val refreshed = current.copy(
            games = newGames,
            genres = GameCatalog.genresOf(newGames),
            origin = IndexOrigin.REMOTE,
        )

        assertEquals("收藏不能被刷新清掉", setOf("a", "removed-game"), refreshed.favorites)
        assertEquals("关键词应保留", "星", refreshed.keyword)
        assertEquals("已存在的分类应保留", "悬疑", refreshed.selectedGenre)
        // 关键词「星」+ 分类「悬疑」同时生效，所以只剩 a（c 属于科幻）。
        assertEquals(listOf("a"), refreshed.visibleGames.map { it.id })
        assertEquals(IndexOrigin.REMOTE, refreshed.origin)
    }

    @Test
    fun favoriteOfRemovedGameStaysInStoreButLeavesList() {
        val current = stateWithFavorites()
        val newGames = listOf(testGame("b", title = "潮汐玻璃", genres = listOf("奇幻")))

        val refreshed = current.copy(
            games = newGames,
            genres = GameCatalog.genresOf(newGames),
            keyword = "",
            selectedGenre = GameCatalog.ALL_GENRES,
        )

        assertTrue("收藏 id 仍保留，作品回归时会自动恢复", refreshed.favorites.contains("a"))
        assertTrue("b 本来就没被收藏", refreshed.favoriteGames.isEmpty())
    }

    @Test
    fun searchStillWorksAfterIndexSwap() {
        val current = stateWithFavorites().copy(keyword = "", selectedGenre = GameCatalog.ALL_GENRES)
        val newGames = listOf(
            testGame("x", title = "夏夜邮局", genres = listOf("治愈")),
            testGame("y", title = "Tideglass", genres = listOf("奇幻")),
        )

        val refreshed = current.copy(games = newGames, genres = GameCatalog.genresOf(newGames))

        assertEquals(
            listOf("x"),
            GameCatalog.search(newGames, GameQuery(keyword = "邮局")).map { it.id },
        )
        assertEquals(
            listOf("y"),
            GameCatalog.search(newGames, GameQuery(keyword = "tideglass")).map { it.id },
        )
        assertEquals(
            listOf("y"),
            GameCatalog.search(newGames, GameQuery(genre = "奇幻")).map { it.id },
        )
        assertEquals(listOf("x", "y"), refreshed.visibleGames.map { it.id })
    }

    @Test
    fun missingSelectedGenreFallsBackToAll() {
        val genres = listOf(GameCatalog.ALL_GENRES, "科幻")
        assertEquals(GameCatalog.ALL_GENRES, GameCatalog.resolveSelectedGenre(genres, "悬疑"))
        assertEquals("科幻", GameCatalog.resolveSelectedGenre(genres, "科幻"))
    }

    @Test
    fun defaultStateShowsR6CatalogOrigin() {
        val state = GameListUiState()
        assertEquals("作品目录", state.originLabel)
        assertTrue(state.visibleGames.isEmpty())
        assertEquals(listOf(GameCatalog.ALL_GENRES), state.genres)
    }

    @Test
    fun remoteOriginIsLabeled() {
        val state = GameListUiState(origin = IndexOrigin.REMOTE)
        assertEquals("远程索引", state.originLabel)
    }

    @Test
    fun remoteDiscoveredWorkIsFoundByUnifiedLookupAndFavorites() {
        val remote = testGame("vndb:v4", title = "CLANNAD").copy(discovered = true)
        val state = GameListUiState(
            loading = false,
            games = emptyList(),
            discoveredGames = mapOf(remote.id to remote),
            favorites = setOf(remote.id),
        )
        assertEquals(remote, state.gameById(remote.id))
        assertEquals(listOf(remote), state.favoriteGames)
    }

    @Test
    fun homeSubtitleDescribesR6MultiSourceScope() {
        val real = GameListUiState(loading = false, isDemoData = false, origin = null)
        assertEquals("发现下一部想读的故事", real.homeSubtitle)

        val loading = GameListUiState(loading = true)
        assertEquals("正在整理书架…", loading.homeSubtitle)
        assertTrue("加载中不能用旧 M1 文案", !loading.homeSubtitle.contains("M1"))
        assertTrue("加载中不能提前宣称真实目录", !loading.homeSubtitle.contains("真实封面"))
    }

    @Test
    fun demoFlagDoesNotBringBackLegacyHomeCatalog() {
        val demo = GameListUiState(loading = false, isDemoData = true)
        assertEquals("发现下一部想读的故事", demo.homeSubtitle)
        assertTrue("R6 首页不能出现演示目录文案", !demo.homeSubtitle.contains("演示目录"))
    }

    @Test
    fun sfwModeHidesAdultWorksAndNsfwShowsThem() {
        val games = listOf(
            testGame("sfw", title = "全年龄作品"),
            testGame("adult", title = "成人向作品", ageRating = "R18"),
        )
        val sfw = GameListUiState(loading = false, games = games, contentMode = ContentMode.SFW)
        val nsfw = sfw.copy(contentMode = ContentMode.NSFW)

        assertEquals(listOf("sfw"), sfw.visibleGames.map { it.id })
        assertEquals(listOf("sfw", "adult"), nsfw.visibleGames.map { it.id })
    }
}
