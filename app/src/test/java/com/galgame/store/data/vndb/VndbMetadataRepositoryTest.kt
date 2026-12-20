package com.galgame.store.data.vndb

import com.galgame.store.data.HttpStatusException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class VndbMetadataRepositoryTest {

    private var now: Long = 1_700_000_000_000L

    private fun repository(
        provider: VisualNovelMetadataProvider,
        cache: VndbCache,
        minInterval: Long = 0L,
        delayMillis: suspend (Long) -> Unit = { },
    ) = VndbMetadataRepository(
        provider = provider,
        cache = cache,
        now = { now },
        minRequestIntervalMillis = minInterval,
        delayMillis = delayMillis,
    )

    @Test
    fun freshFetchWritesCacheAndReportsFresh() = runBlocking {
        val provider = FakeVndbProvider()
        val cache = FakeVndbCache()
        val result = repository(provider, cache).load("v10")

        assertTrue(result is VndbLoad.Fresh)
        assertEquals("narcissu", (result as VndbLoad.Fresh).metadata.title)
        assertTrue(result.cacheWritten)
        assertEquals(VndbCacheStatus.OK, cache.entries["v10"]?.status)
        assertEquals(listOf("v10"), provider.calls)
    }

    @Test
    fun validCacheAvoidsNetworkRequest() = runBlocking {
        val provider = FakeVndbProvider()
        val cache = FakeVndbCache(listOf(testPositiveEntry(savedAtMillis = now)))
        val result = repository(provider, cache).load("v10")

        assertTrue(result is VndbLoad.Cached)
        assertTrue(provider.calls.isEmpty())
        assertEquals(0, cache.writeCount)
    }

    @Test
    fun expiredCacheTriggersOneNetworkRequest() = runBlocking {
        val provider = FakeVndbProvider()
        val cache = FakeVndbCache(
            listOf(testPositiveEntry(savedAtMillis = now - VndbCachePolicy.TTL_MILLIS - 1)),
        )
        val result = repository(provider, cache).load("v10")

        assertTrue(result is VndbLoad.Fresh)
        assertEquals(1, provider.calls.size)
    }

    @Test
    fun invalidIdIsNegativelyCachedFor24Hours() = runBlocking {
        val provider = FakeVndbProvider(handler = { id -> throw VndbInvalidIdException(id) })
        val cache = FakeVndbCache()
        val repository = repository(provider, cache)

        val first = repository.load("v999999")
        assertTrue(first is VndbLoad.Invalid)
        assertFalse((first as VndbLoad.Invalid).fromCache)
        assertEquals(VndbCacheStatus.INVALID, cache.entries["v999999"]?.status)

        now += 60 * 60 * 1000L
        val second = repository.load("v999999")
        assertTrue(second is VndbLoad.Invalid)
        assertTrue((second as VndbLoad.Invalid).fromCache)
        assertEquals("负缓存期内不得重复请求", 1, provider.calls.size)

        now += VndbCachePolicy.NEGATIVE_TTL_MILLIS
        repository.load("v999999")
        assertEquals("负缓存过期后应重新请求", 2, provider.calls.size)
    }

    @Test
    fun forceRefreshBypassesPositiveTtl() = runBlocking {
        val provider = FakeVndbProvider(handler = { id -> testMetadata(id = id, title = "新资料") })
        val cache = FakeVndbCache(listOf(testPositiveEntry(savedAtMillis = now)))
        val result = repository(provider, cache).load("v10", forceRefresh = true)

        assertTrue(result is VndbLoad.Fresh)
        assertEquals("新资料", (result as VndbLoad.Fresh).metadata.title)
        assertEquals(1, provider.calls.size)
    }

    @Test
    fun forceRefreshBypassesNegativeCache() = runBlocking {
        val provider = FakeVndbProvider()
        val cache = FakeVndbCache(listOf(testNegativeEntry(vndbId = "v10", savedAtMillis = now)))
        val result = repository(provider, cache).load("v10", forceRefresh = true)

        assertTrue(result is VndbLoad.Fresh)
        assertEquals(1, provider.calls.size)
    }

    @Test
    fun networkFailureKeepsStaleCache() = runBlocking {
        val provider = FakeVndbProvider(handler = { throw IOException("offline") })
        val stale = testPositiveEntry(savedAtMillis = now - VndbCachePolicy.TTL_MILLIS - 1)
        val cache = FakeVndbCache(listOf(stale))
        val result = repository(provider, cache).load("v10")

        assertTrue(result is VndbLoad.Failed)
        val failed = result as VndbLoad.Failed
        assertEquals("narcissu", failed.stale?.title)
        assertEquals(stale.savedAtMillis, failed.staleSavedAtMillis)
        assertTrue(failed.message.contains("网络错误"))
    }

    @Test
    fun networkFailureWithoutCacheStillFailsCleanly() = runBlocking {
        val provider = FakeVndbProvider(handler = { throw IOException("offline") })
        val result = repository(provider, FakeVndbCache()).load("v10")

        assertTrue(result is VndbLoad.Failed)
        assertNull((result as VndbLoad.Failed).stale)
    }

    @Test
    fun cacheWriteFailureDoesNotHideFreshData() = runBlocking {
        val cache = FakeVndbCache().apply { failWrites = true }
        val result = repository(FakeVndbProvider(), cache).load("v10")

        assertTrue(result is VndbLoad.Fresh)
        assertFalse((result as VndbLoad.Fresh).cacheWritten)
        assertEquals("narcissu", result.metadata.title)
    }

    @Test
    fun invalidIdFormatNeverCallsProvider() = runBlocking {
        val provider = FakeVndbProvider()
        val result = repository(provider, FakeVndbCache()).load("not-an-id")

        assertTrue(result is VndbLoad.Invalid)
        assertTrue(provider.calls.isEmpty())
    }

    @Test
    fun requestsAreThrottled() = runBlocking {
        val sleeps = mutableListOf<Long>()
        var clock = 10_000L
        val provider = FakeVndbProvider()
        val repository = VndbMetadataRepository(
            provider = provider,
            cache = FakeVndbCache(),
            now = { clock },
            minRequestIntervalMillis = 1_000L,
            delayMillis = { wait ->
                sleeps += wait
                clock += wait
            },
        )

        repository.load("v10")
        repository.load("v11")

        assertEquals(listOf(1_000L), sleeps)
        assertEquals(2, provider.calls.size)
    }

    @Test
    fun requestsAreSerialNeverOverlapping() = runBlocking {
        var active = 0
        var maxActive = 0
        val provider = FakeVndbProvider(handler = { id ->
            active += 1
            maxActive = maxOf(maxActive, active)
            delay(20)
            active -= 1
            testMetadata(id = id)
        })
        val repository = repository(provider, FakeVndbCache(), minInterval = 0)

        val first = async { repository.load("v10") }
        val second = async { repository.load("v11") }
        first.await()
        second.await()

        assertEquals("VNDB 请求必须串行", 1, maxActive)
        assertEquals(2, provider.calls.size)
    }

    @Test
    fun http429GetsReadableMessage() = runBlocking {
        val provider = FakeVndbProvider(
            handler = { throw HttpStatusException(429, "https://api.vndb.org/kana/vn") },
        )
        val result = repository(provider, FakeVndbCache()).load("v10")

        assertTrue(result is VndbLoad.Failed)
        val message = (result as VndbLoad.Failed).message
        assertTrue(message.contains("429"))
        assertTrue(message.contains("频繁"))
    }
}
