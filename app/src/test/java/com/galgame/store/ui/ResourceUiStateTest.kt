package com.galgame.store.ui

import com.galgame.store.data.content.ContentMode
import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.resources.ResourceContentRating
import com.galgame.store.data.resources.ResourceRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceUiStateTest {

    private fun record(id: String, nsfw: Boolean) = ResourceRecord(
        id = id,
        workId = "g",
        provider = "test",
        pageTitle = id,
        pageUrl = "https://example.com/" + id,
        access = ResourceAccess.CLOUD,
        shareUrl = "https://pan.quark.cn/s/" + id,
        contentRating = if (nsfw) ResourceContentRating.NSFW else ResourceContentRating.SFW,
    )

    private val ready = ResourceUiState.Ready(
        records = listOf(record("sfw", false), record("nsfw", true)),
        provider = "test",
        providerId = "test",
        capturedAtMillis = 1L,
        note = "note",
    )

    @Test
    fun sfwHidesNsfwAndNsfwShowsAll() {
        assertEquals(listOf("sfw"), ready.visibleRecords(ContentMode.SFW).map { it.id })
        assertEquals(
            setOf("sfw", "nsfw"),
            ready.visibleRecords(ContentMode.NSFW).map { it.id }.toSet(),
        )
    }

    @Test
    fun nonReadyHasNoRecords() {
        assertTrue(ResourceUiState.Loading.visibleRecords(ContentMode.NSFW).isEmpty())
        assertTrue(ResourceUiState.Empty("none").visibleRecords(ContentMode.NSFW).isEmpty())
    }
}
