package com.galgame.store.data.resources

import org.junit.Assert.assertEquals
import org.junit.Test

class ResourceSortTest {

    private fun record(
        id: String,
        verified: Boolean = false,
        resourceUpdated: Long? = null,
        downloads: Long? = null,
    ) = ResourceRecord(
        id = id,
        workId = "g",
        provider = "test",
        pageTitle = id,
        pageUrl = "https://example.com/" + id,
        access = ResourceAccess.CLOUD,
        shareUrl = "https://pan.quark.cn/s/" + id,
        resourceUpdatedAtMillis = resourceUpdated,
        downloadCount = downloads,
        sourceVerified = verified,
    )

    @Test
    fun sourceVerifiedComesFirstEvenIfOlder() {
        val records = listOf(
            record("new", resourceUpdated = 300L),
            record("verified", verified = true, resourceUpdated = 100L),
        )
        assertEquals(listOf("verified", "new"), ResourceSort.sorted(records).map { it.id })
    }

    @Test
    fun resourceUpdateTimeBreaksTies() {
        val records = listOf(
            record("old", resourceUpdated = 100L),
            record("new", resourceUpdated = 200L),
        )
        assertEquals(listOf("new", "old"), ResourceSort.sorted(records).map { it.id })
    }

    @Test
    fun downloadCountBreaksRemainingTies() {
        val records = listOf(
            record("few", downloads = 1L),
            record("many", downloads = 9L),
        )
        assertEquals(listOf("many", "few"), ResourceSort.sorted(records).map { it.id })
    }

    @Test
    fun missingTimeAndCountStayStable() {
        val records = listOf(record("b"), record("a"), record("c"))
        assertEquals(listOf("a", "b", "c"), ResourceSort.sorted(records).map { it.id })
    }

    @Test
    fun nullTimeDoesNotBeatRealTime() {
        val records = listOf(record("null"), record("real", resourceUpdated = 1L))
        assertEquals(listOf("real", "null"), ResourceSort.sorted(records).map { it.id })
    }
}
