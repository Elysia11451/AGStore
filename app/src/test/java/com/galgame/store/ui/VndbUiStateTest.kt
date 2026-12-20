package com.galgame.store.ui

import com.galgame.store.data.testGame
import com.galgame.store.data.testSource
import com.galgame.store.data.vndb.testMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VndbUiStateTest {

    private val metadata = testMetadata()

    @Test
    fun cachedAndFreshExposeMetadata() {
        assertEquals(metadata, VndbUiState.Cached(metadata, 1).metadataOrNull)
        assertEquals(metadata, VndbUiState.Fresh(metadata, 2).metadataOrNull)
        assertEquals(1L, VndbUiState.Cached(metadata, 1).savedAtMillisOrNull)
        assertEquals(2L, VndbUiState.Fresh(metadata, 2).savedAtMillisOrNull)
    }

    @Test
    fun loadingAndFailureExposeStaleMetadata() {
        assertEquals(metadata, VndbUiState.Loading(metadata, 3).metadataOrNull)
        assertEquals(metadata, VndbUiState.Failed("offline", metadata, 4).metadataOrNull)
        assertEquals(3L, VndbUiState.Loading(metadata, 3).savedAtMillisOrNull)
        assertEquals(4L, VndbUiState.Failed("offline", metadata, 4).savedAtMillisOrNull)
    }

    @Test
    fun nonLoadedStatesHaveNoMetadata() {
        assertNull(VndbUiState.Idle.metadataOrNull)
        assertNull(VndbUiState.NotLinked.metadataOrNull)
        assertNull(VndbUiState.Invalid("missing").metadataOrNull)
        assertNull(VndbUiState.Loading().metadataOrNull)
    }

    @Test
    fun sourceCountsKeepMatchedAndUnmatchedSeparate() {
        val state = GameListUiState(
            games = listOf(testGame("a"), testGame("b")),
            sources = listOf(
                testSource("s1", workId = "a"),
                testSource("s2"),
                testSource("s3", workId = "b"),
            ),
        )
        assertEquals(2, state.matchedSourceCount)
        assertEquals(1, state.unmatchedSourceCount)
    }

    @Test
    fun vndbLinkedCountIgnoresMissingIds() {
        val state = GameListUiState(
            games = listOf(
                testGame("a", vndbId = "v10"),
                testGame("b"),
                testGame("c", vndbId = "v4"),
            ),
        )
        assertEquals(2, state.vndbLinkedGameCount)
    }

    @Test
    fun defaultStateHasNoVndbData() {
        assertEquals(emptyMap<String, VndbUiState>(), GameListUiState().vndbByGameId)
    }

    @Test
    fun vndbFailureDoesNotTouchFavoritesCatalogOrSources() {
        val sources = listOf(testSource("s1", workId = "a"))
        val state = GameListUiState(
            games = listOf(testGame("a", vndbId = "v10")),
            sources = sources,
            favorites = setOf("a"),
        )
        val withFailure = state.copy(
            vndbByGameId = mapOf("a" to VndbUiState.Failed("offline")),
        )

        assertEquals(setOf("a"), withFailure.favorites)
        assertEquals(sources, withFailure.sources)
        assertEquals("a", withFailure.games.single().id)
    }
}
