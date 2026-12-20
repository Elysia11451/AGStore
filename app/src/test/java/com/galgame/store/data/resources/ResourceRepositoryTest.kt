package com.galgame.store.data.resources

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceRepositoryTest {

    private class FakeProvider(
        private val result: ResourceCatalogResult,
    ) : ResourceCatalogProvider {
        var calls = 0
        override val id = "fake"
        override val displayName = "Fake"

        override suspend fun load(workId: String): ResourceCatalogResult {
            calls += 1
            return result
        }
    }

    private fun record(id: String) = ResourceRecord(
        id = id,
        workId = "g",
        provider = "test",
        pageTitle = id,
        pageUrl = "https://example.com/" + id,
        access = ResourceAccess.CLOUD,
        shareUrl = "https://pan.quark.cn/s/" + id,
    )

    @Test
    fun successMapsRecordsAndProviderMetadata() = runBlocking {
        val provider = FakeProvider(
            ResourceCatalogResult.Success(
                records = listOf(record("r1")),
                provider = "Kun",
                providerId = "kun",
                capturedAtMillis = 123L,
                note = "note",
            ),
        )
        val load = ResourceRepository(provider).load("g")
        assertTrue(load is ResourceLoad.Ready)
        load as ResourceLoad.Ready
        assertEquals("Kun", load.provider)
        assertEquals(123L, load.capturedAtMillis)
        assertEquals(listOf("r1"), load.records.map { it.id })
    }

    @Test
    fun emptySuccessBecomesEmptyNotReady() = runBlocking {
        val load = ResourceRepository(
            FakeProvider(
                ResourceCatalogResult.Success(emptyList(), "Kun", "kun", null, ""),
            ),
        ).load("g")
        assertTrue(load is ResourceLoad.Empty)
    }

    @Test
    fun unavailableAndFailureStayDistinct() = runBlocking {
        val unavailable = ResourceRepository(
            FakeProvider(ResourceCatalogResult.Unavailable("no live api")),
        ).load("g")
        assertTrue(unavailable is ResourceLoad.Unavailable)

        val failed = ResourceRepository(
            FakeProvider(ResourceCatalogResult.Failure("bad fixture")),
        ).load("g")
        assertTrue(failed is ResourceLoad.Failed)
    }

    @Test
    fun successfulResultIsCachedPerWork() = runBlocking {
        val provider = FakeProvider(
            ResourceCatalogResult.Success(listOf(record("r1")), "Kun", "kun", null, ""),
        )
        val repository = ResourceRepository(provider)
        repository.load("g")
        repository.load("g")
        assertEquals(1, provider.calls)
    }
}
