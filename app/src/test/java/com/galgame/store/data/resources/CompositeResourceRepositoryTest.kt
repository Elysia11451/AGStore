package com.galgame.store.data.resources

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompositeResourceRepositoryTest {

    private class FakeProvider(
        override val id: String,
        private val result: ResourceCatalogResult,
        private val supported: Boolean = true,
    ) : ResourceCatalogProvider {
        override val displayName: String = "Fake " + id
        var calls = 0

        override fun supports(workId: String): Boolean = supported

        override suspend fun load(workId: String): ResourceCatalogResult {
            calls += 1
            return result
        }
    }

    private fun record(
        id: String,
        updatedAt: Long? = null,
        downloadCount: Long? = null,
        verified: Boolean = false,
    ) = ResourceRecord(
        id = id,
        workId = "g",
        provider = "GitHub Releases · test",
        providerId = "github",
        pageTitle = id,
        pageUrl = "https://github.com/a/b/releases/tag/v1",
        access = ResourceAccess.DIRECT,
        downloadUrl = "https://github.com/a/b/releases/download/v1/" + id + ".apk",
        fileName = id + ".apk",
        resourceUpdatedAtMillis = updatedAt,
        downloadCount = downloadCount,
        sourceVerified = verified,
    )

    private fun success(vararg records: ResourceRecord, note: String = "ok") =
        ResourceCatalogResult.Success(
            records = records.toList(),
            provider = "Fake",
            providerId = "fake",
            capturedAtMillis = 123L,
            note = note,
        )

    @Test
    fun oneProviderFailureDoesNotHideAnotherProviderRecords() = runBlocking {
        val ok = FakeProvider("ok", success(record("r1")))
        val bad = FakeProvider("bad", ResourceCatalogResult.Failure("timeout"))
        val load = ResourceRepository(listOf(ok, bad)).load("g")
        assertTrue(load is ResourceLoad.Ready)
        load as ResourceLoad.Ready
        assertEquals(listOf("r1"), load.records.map { it.id })
        assertEquals("多个来源（1/2）", load.provider)
        assertEquals(2, load.providerStatuses.size)
        assertEquals(ResourceProviderState.READY, load.providerStatuses[0].state)
        assertEquals(ResourceProviderState.FAILED, load.providerStatuses[1].state)
    }

    @Test
    fun allFailuresBecomeFailedNotFakeEmpty() = runBlocking {
        val load = ResourceRepository(
            listOf(
                FakeProvider("a", ResourceCatalogResult.Failure("one")),
                FakeProvider("b", ResourceCatalogResult.Unavailable("two")),
            ),
        ).load("g")
        assertTrue(load is ResourceLoad.Failed)
        val failed = load as ResourceLoad.Failed
        assertTrue(failed.message.contains("one"))
        assertTrue(failed.message.contains("two"))
    }

    @Test
    fun emptySourcePlusFailureStaysEmptyButKeepsReason() = runBlocking {
        val load = ResourceRepository(
            listOf(
                FakeProvider("empty", success(note = "no apk")),
                FakeProvider("bad", ResourceCatalogResult.Failure("timeout")),
            ),
        ).load("g")
        assertTrue(load is ResourceLoad.Empty)
        val empty = load as ResourceLoad.Empty
        assertTrue(empty.message.contains("部分来源失败"))
    }

    @Test
    fun unsupportedProviderIsNeverCalled() = runBlocking {
        val unsupported = FakeProvider("other", success(record("x")), supported = false)
        val supported = FakeProvider("mine", success(record("r1")))
        val load = ResourceRepository(listOf(unsupported, supported)).load("g")
        assertTrue(load is ResourceLoad.Ready)
        assertEquals(0, unsupported.calls)
        assertEquals(1, supported.calls)
    }

    @Test
    fun readyResultIsCachedPerWork() = runBlocking {
        val provider = FakeProvider("ok", success(record("r1")))
        val repository = ResourceRepository(provider)
        repository.load("g")
        repository.load("g")
        assertEquals(1, provider.calls)
    }

    @Test
    fun duplicateRecordIdsAreCollapsedAndSortedByRealFields() = runBlocking {
        val old = record("old", updatedAt = 100L)
        val newest = record("new", updatedAt = 300L, downloadCount = 5L)
        val verified = record("verified", updatedAt = 1L, verified = true)
        val duplicate = record("old", updatedAt = 999L)
        val load = ResourceRepository(
            listOf(FakeProvider("a", success(old, newest)), FakeProvider("b", success(verified, duplicate))),
        ).load("g")
        assertTrue(load is ResourceLoad.Ready)
        val ids = (load as ResourceLoad.Ready).records.map { it.id }
        assertEquals(listOf("verified", "new", "old"), ids)
        assertEquals(3, ids.size)
    }

    @Test
    fun singleProviderKeepsItsOwnMetadata() = runBlocking {
        val load = ResourceRepository(
            FakeProvider("only", success(record("r1"), note = "single note")),
        ).load("g")
        assertTrue(load is ResourceLoad.Ready)
        load as ResourceLoad.Ready
        assertEquals("Fake", load.provider)
        assertEquals("fake", load.providerId)
        assertEquals(123L, load.capturedAtMillis)
        assertEquals("single note", load.note)
    }
}
