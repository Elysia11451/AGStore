package com.galgame.store.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 远程索引仓库的行为测试。
 *
 * 所有网络与磁盘交互都通过可注入的假实现完成，不访问任何真实站点。
 */
class GameIndexRepositoryTest {

    private val remoteIndex = testIndex(
        testGame("remote-1", title = "远程作品一", genres = listOf("悬疑")),
        testGame("remote-2", title = "远程作品二", genres = listOf("科幻")),
    )

    // ---------- 正常路径 ----------

    @Test
    fun validRemoteIndexIsAppliedAndCached() = runBlocking {
        val cache = FakeIndexCache()
        val fetcher = RecordingFetcher { GameIndexJson.encode(remoteIndex) }
        val repository = testRepository(fetcher = fetcher, cache = cache)

        val initial = repository.load()
        assertTrue(initial is IndexLoad.Loaded)
        assertEquals(IndexOrigin.BUNDLED, (initial as IndexLoad.Loaded).origin)

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Success)
        val success = refresh as IndexRefresh.Success
        assertEquals(listOf("remote-1", "remote-2"), success.index.games.map { it.id })
        assertTrue("校验通过后必须写入缓存", success.cached)
        assertEquals(1, cache.writeCount)
        assertEquals(FIXED_NOW, success.savedAtMillis)
        assertEquals(listOf("https://example.com/index/games.json"), fetcher.calls)

        val afterRefresh = repository.load() as IndexLoad.Loaded
        assertEquals(IndexOrigin.CACHE, afterRefresh.origin)
        assertEquals(listOf("remote-1", "remote-2"), afterRefresh.index.games.map { it.id })
        assertEquals(FIXED_NOW, afterRefresh.savedAtMillis)
    }

    @Test
    fun cacheWriteFailureStillReportsSuccess() = runBlocking {
        val cache = FakeIndexCache().apply { failWrites = true }
        val repository = testRepository(
            fetcher = RecordingFetcher { GameIndexJson.encode(remoteIndex) },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Success)
        assertFalse("缓存写失败时明确告知未持久化", (refresh as IndexRefresh.Success).cached)
    }

    // ---------- 失败回退 ----------

    @Test
    fun networkFailureKeepsLastValidCache() = runBlocking {
        val cachedIndex = testIndex(testGame("cached-1", title = "上一份缓存"))
        val cache = FakeIndexCache(
            CachedIndex(rawJson = GameIndexJson.encode(cachedIndex), savedAtMillis = 1234L),
        )
        val repository = testRepository(
            fetcher = RecordingFetcher { throw SocketTimeoutException("timeout") },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Failure)
        assertTrue((refresh as IndexRefresh.Failure).message.contains("超时"))

        val load = repository.load() as IndexLoad.Loaded
        assertEquals(IndexOrigin.CACHE, load.origin)
        assertEquals(listOf("cached-1"), load.index.games.map { it.id })
        assertEquals("失败刷新不能覆盖旧缓存", 0, cache.writeCount)
    }

    @Test
    fun firstLaunchOfflineFallsBackToBundledIndex() = runBlocking {
        val bundled = testIndex(
            testGame("demo-1"),
            testGame("demo-2"),
            testGame("demo-3"),
        )
        val repository = testRepository(
            bundled = bundled,
            cache = FakeIndexCache(),
            fetcher = RecordingFetcher { throw UnknownHostException("offline") },
        )

        val load = repository.load() as IndexLoad.Loaded
        assertEquals(IndexOrigin.BUNDLED, load.origin)
        assertEquals(listOf("demo-1", "demo-2", "demo-3"), load.index.games.map { it.id })

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Failure)
        assertTrue((refresh as IndexRefresh.Failure).message.contains("无法连接"))
        assertNull("首次启动且缓存为空时不应有缓存写入尝试", repository.remoteConfigProblem)
    }

    @Test
    fun httpErrorIsReportedAndCacheUntouched() = runBlocking {
        val cache = FakeIndexCache(
            CachedIndex(GameIndexJson.encode(testIndex(testGame("cached-1"))), 10L),
        )
        val repository = testRepository(
            fetcher = RecordingFetcher { throw HttpStatusException(404, "https://example.com/x.json") },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Failure)
        assertTrue((refresh as IndexRefresh.Failure).message.contains("HTTP 404"))
        assertEquals(0, cache.writeCount)
    }

    @Test
    fun invalidJsonDoesNotOverwriteCache() = runBlocking {
        val cache = FakeIndexCache(
            CachedIndex(GameIndexJson.encode(testIndex(testGame("cached-1"))), 10L),
        )
        val repository = testRepository(
            fetcher = RecordingFetcher { "{ \"games\": [ 这不是合法 JSON" },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Failure)
        assertTrue((refresh as IndexRefresh.Failure).message.contains("JSON"))
        assertEquals(0, cache.writeCount)

        val load = repository.load() as IndexLoad.Loaded
        assertEquals("cached-1", load.index.games.single().id)
    }

    @Test
    fun duplicateIdsAreRejectedAndCacheKept() = runBlocking {
        val duplicateIds = testIndex(
            testGame("dup"),
            testGame("dup"),
        )
        val cache = FakeIndexCache(
            CachedIndex(GameIndexJson.encode(testIndex(testGame("cached-1"))), 10L),
        )
        val repository = testRepository(
            fetcher = RecordingFetcher { GameIndexJson.encode(duplicateIds) },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Failure)
        assertTrue((refresh as IndexRefresh.Failure).message.contains("id 重复"))
        assertEquals(0, cache.writeCount)
        assertEquals("cached-1", (repository.load() as IndexLoad.Loaded).index.games.single().id)
    }

    @Test
    fun missingIdIsRejected() = runBlocking {
        val missingId = testIndex(testGame(""))
        val cache = FakeIndexCache()
        val repository = testRepository(
            fetcher = RecordingFetcher { GameIndexJson.encode(missingId) },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Failure)
        assertTrue((refresh as IndexRefresh.Failure).message.contains("缺少 id"))
        assertEquals(0, cache.writeCount)
    }

    @Test
    fun unsupportedSchemaVersionIsRejected() = runBlocking {
        val futureIndex = testIndex(testGame("future-1")).copy(schemaVersion = 2)
        val cache = FakeIndexCache()
        val repository = testRepository(
            fetcher = RecordingFetcher { GameIndexJson.encode(futureIndex) },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Failure)
        assertTrue((refresh as IndexRefresh.Failure).message.contains("schemaVersion"))
        assertEquals(0, cache.writeCount)
    }

    @Test
    fun emptyGameListIsRejected() = runBlocking {
        val repository = testRepository(
            fetcher = RecordingFetcher { GameIndexJson.encode(GameIndex(games = emptyList())) },
            cache = FakeIndexCache(),
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Failure)
        assertTrue((refresh as IndexRefresh.Failure).message.contains("games 为空"))
    }

    @Test
    fun corruptCacheIsIgnoredAndBundledIsUsed() = runBlocking {
        val cache = FakeIndexCache(CachedIndex(rawJson = "{ 行将就木", savedAtMillis = 1L))
        val repository = testRepository(
            bundled = testIndex(testGame("bundled-1")),
            cache = cache,
        )

        val load = repository.load() as IndexLoad.Loaded
        assertEquals(IndexOrigin.BUNDLED, load.origin)
        assertEquals("bundled-1", load.index.games.single().id)
    }

    @Test
    fun cacheWithInvalidContentIsIgnored() = runBlocking {
        val invalid = testIndex(testGame("dup"), testGame("dup"))
        val cache = FakeIndexCache(CachedIndex(GameIndexJson.encode(invalid), 1L))
        val repository = testRepository(
            bundled = testIndex(testGame("bundled-1")),
            cache = cache,
        )

        val load = repository.load() as IndexLoad.Loaded
        assertEquals(IndexOrigin.BUNDLED, load.origin)
    }

    @Test
    fun bundledSourceFailureIsReportedNotCrashed() = runBlocking {
        val repository = GameIndexRepository(
            bundledSource = StaticIndexSource(testIndex(testGame("x")), IOException("asset 损坏")),
            remoteUrl = null,
            fetcher = RecordingFetcher { error("不应调用") },
            cache = FakeIndexCache(),
        )

        val load = repository.load()
        assertTrue(load is IndexLoad.Unavailable)
        assertTrue((load as IndexLoad.Unavailable).message.contains("内置索引读取失败"))
    }

    // ---------- 未配置 / 危险配置 ----------

    @Test
    fun unconfiguredUrlNeverIssuesRequest() = runBlocking {
        val fetcher = RecordingFetcher { error("未配置时不允许发起请求") }
        val repository = testRepository(remoteUrl = null, fetcher = fetcher)

        assertFalse(repository.remoteConfigured)
        val result = repository.refresh()
        assertTrue(result is IndexRefresh.NotConfigured)
        assertTrue(fetcher.calls.isEmpty())
        assertNull(repository.remoteConfigProblem)
    }

    @Test
    fun blankUrlIsTreatedAsUnconfigured() = runBlocking {
        val fetcher = RecordingFetcher { error("空白地址不允许发起请求") }
        val repository = testRepository(remoteUrl = "   ", fetcher = fetcher)

        assertFalse(repository.remoteConfigured)
        assertTrue(repository.refresh() is IndexRefresh.NotConfigured)
        assertTrue(fetcher.calls.isEmpty())
    }

    @Test
    fun cleartextHttpUrlIsRejectedWithoutFetching() = runBlocking {
        val fetcher = RecordingFetcher { error("http 地址不允许发起请求") }
        val repository = testRepository(remoteUrl = "http://example.com/games.json", fetcher = fetcher)

        assertFalse(repository.remoteConfigured)
        assertNotNull(repository.remoteConfigProblem)
        assertTrue(repository.remoteConfigProblem!!.contains("HTTPS"))
        assertTrue(repository.refresh() is IndexRefresh.NotConfigured)
        assertTrue(fetcher.calls.isEmpty())
    }

    @Test
    fun malformedHttpsUrlIsRejected() = runBlocking {
        val fetcher = RecordingFetcher { error("非法地址不允许发起请求") }
        val repository = testRepository(remoteUrl = "https://", fetcher = fetcher)

        assertFalse(repository.remoteConfigured)
        assertTrue(repository.refresh() is IndexRefresh.NotConfigured)
        assertTrue(fetcher.calls.isEmpty())
    }

    // ---------- 内容模式 ----------

    @Test
    fun adultEntriesArePreservedForNsfwMode() = runBlocking {
        val mixed = testIndex(
            testGame("safe-1", ageRating = "全年龄（12+）"),
            testGame("adult-1", ageRating = "R18"),
        )
        val cache = FakeIndexCache()
        val repository = testRepository(
            fetcher = RecordingFetcher { GameIndexJson.encode(mixed) },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Success)
        assertEquals(
            listOf("safe-1", "adult-1"),
            (refresh as IndexRefresh.Success).index.games.map { it.id },
        )
        val cached = GameIndexJson.decode(cache.stored!!.rawJson)
        assertEquals("数据层不再剔除成人向条目，由界面 SFW/NSFW 过滤", listOf("safe-1", "adult-1"), cached.games.map { it.id })
    }

    @Test
    fun allAdultIndexIsAcceptedAndCachedForNsfwMode() = runBlocking {
        val cache = FakeIndexCache(
            CachedIndex(GameIndexJson.encode(testIndex(testGame("cached-1"))), 10L),
        )
        val repository = testRepository(
            fetcher = RecordingFetcher {
                GameIndexJson.encode(testIndex(testGame("adult-1", ageRating = "R18")))
            },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Success)
        assertEquals(listOf("adult-1"), (refresh as IndexRefresh.Success).index.games.map { it.id })
        assertEquals(1, cache.writeCount)
        assertEquals("adult-1", (repository.load() as IndexLoad.Loaded).index.games.single().id)
    }

    // ---------- 来源记录 ----------

    @Test
    fun sourcesAreResolvedAndCachedWithoutDerivedMatchState() = runBlocking {
        val remote = testIndex(
            testGame("g1", title = "星屑信箱", vndbId = "v17"),
            sources = listOf(testSource("s1", vndbId = "v17", versionLabel = "1.0")),
        )
        val cache = FakeIndexCache()
        val repository = testRepository(
            fetcher = RecordingFetcher { GameIndexJson.encode(remote) },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Success)
        val applied = (refresh as IndexRefresh.Success).index.sources.single()
        assertEquals("g1", applied.workId)
        assertEquals(MatchConfidence.CONFIRMED, applied.matchConfidence)
        assertEquals("1.0", applied.versionLabel)

        val cached = GameIndexJson.decode(cache.stored!!.rawJson).sources.single()
        assertNull("匹配结果只在加载时计算，不写回缓存", cached.workId)
        assertEquals(MatchMethod.NONE, cached.matchMethod)

        val reloaded = (repository.load() as IndexLoad.Loaded).index.sources.single()
        assertEquals("g1", reloaded.workId)
    }

    @Test
    fun invalidSourceRejectsIndexAndKeepsCache() = runBlocking {
        val cache = FakeIndexCache(
            CachedIndex(GameIndexJson.encode(testIndex(testGame("cached-1"))), 10L),
        )
        val remote = testIndex(
            testGame("g1"),
            sources = listOf(testSource("s1", pageUrl = "http://example.com/source")),
        )
        val repository = testRepository(
            fetcher = RecordingFetcher { GameIndexJson.encode(remote) },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Failure)
        assertTrue((refresh as IndexRefresh.Failure).message.contains("HTTPS"))
        assertEquals(0, cache.writeCount)
        assertEquals("cached-1", (repository.load() as IndexLoad.Loaded).index.games.single().id)
    }

    @Test
    fun adultWorksAndTheirSourcesArePreservedForNsfwMode() = runBlocking {
        val remote = testIndex(
            testGame("safe"),
            testGame("adult", ageRating = "R18"),
            sources = listOf(
                testSource("s-safe", workId = "safe"),
                testSource("s-adult", workId = "adult"),
            ),
        )
        val cache = FakeIndexCache()
        val repository = testRepository(
            fetcher = RecordingFetcher { GameIndexJson.encode(remote) },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Success)
        val applied = (refresh as IndexRefresh.Success).index
        assertEquals(listOf("safe", "adult"), applied.games.map { it.id })
        assertEquals(listOf("s-safe", "s-adult"), applied.sources.map { it.id })

        val cached = GameIndexJson.decode(cache.stored!!.rawJson)
        assertEquals("数据层保留成人向作品与来源", listOf("s-safe", "s-adult"), cached.sources.map { it.id })
    }

    @Test
    fun unmatchedSourceSurvivesRefreshAndCache() = runBlocking {
        val remote = testIndex(
            testGame("g1", title = "星屑信箱"),
            sources = listOf(testSource("s1", pageTitle = "完全无关的页面标题")),
        )
        val cache = FakeIndexCache()
        val repository = testRepository(
            fetcher = RecordingFetcher { GameIndexJson.encode(remote) },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Success)
        val source = (refresh as IndexRefresh.Success).index.sources.single()
        assertNull(source.workId)
        assertEquals(MatchConfidence.NONE, source.matchConfidence)
        assertEquals(1, GameIndexJson.decode(cache.stored!!.rawJson).sources.size)
    }

    @Test
    fun unavailableSourceIsRetainedAndDoesNotRemoveWork() = runBlocking {
        val remote = testIndex(
            testGame("g1", title = "星屑信箱"),
            sources = listOf(
                testSource(
                    "s1",
                    workId = "g1",
                    availability = SourceAvailability.UNAVAILABLE,
                    verificationBasis = VerificationBasis.MANUAL,
                ),
            ),
        )
        val cache = FakeIndexCache()
        val repository = testRepository(
            fetcher = RecordingFetcher { GameIndexJson.encode(remote) },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Success)
        val index = (refresh as IndexRefresh.Success).index
        assertEquals("来源失效不能删除作品", listOf("g1"), index.games.map { it.id })
        val source = index.sources.single()
        assertEquals("失效来源本身也要保留", SourceAvailability.UNAVAILABLE, source.availability)
        assertEquals(MatchConfidence.CONFIRMED, source.matchConfidence)
    }

    @Test
    fun bundledIndexSourcesAreResolvedOnLoad() = runBlocking {
        val bundled = testIndex(
            testGame("g1", vndbId = "v17"),
            sources = listOf(testSource("s1", vndbId = "v17")),
        )
        val repository = testRepository(
            bundled = bundled,
            cache = FakeIndexCache(),
            remoteUrl = null,
        )

        val load = repository.load() as IndexLoad.Loaded
        assertEquals(IndexOrigin.BUNDLED, load.origin)
        assertEquals("g1", load.index.sources.single().workId)
    }

    // ---------- M2：真实目录与演示远程索引的隔离 ----------

    @Test
    fun realRemoteIndexWithSourcesReplacesBundledAndShowsSources() = runBlocking {
        val bundled = testIndex(testGame("old"))
        val remote = testIndex(
            testGame("g1", vndbId = "v10"),
            sources = listOf(testSource("s1", workId = "g1", pageTitle = "作品 g1 来源")),
        )
        val cache = FakeIndexCache()
        val repository = testRepository(
            bundled = bundled,
            fetcher = RecordingFetcher { GameIndexJson.encode(remote) },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue(refresh is IndexRefresh.Success)
        val index = (refresh as IndexRefresh.Success).index
        assertEquals(listOf("g1"), index.games.map { it.id })
        assertEquals(1, index.sources.size)
        assertEquals("g1", index.sources.single().workId)
        assertEquals("s1", GameIndexJson.decode(cache.stored!!.rawJson).sources.single().id)
    }

    @Test
    fun demoRemoteDoesNotReplaceRealBundledIndex() = runBlocking {
        val bundled = testIndex(testGame("real"))
        val remoteDemo = testIndex(testGame("demo"), isDemoData = true)
        val cache = FakeIndexCache()
        val repository = testRepository(
            bundled = bundled,
            fetcher = RecordingFetcher { GameIndexJson.encode(remoteDemo) },
            cache = cache,
        )

        val refresh = repository.refresh()
        assertTrue("保护性拒绝必须是独立结果，不能伪装成网络失败", refresh is IndexRefresh.DemoRejected)
        assertFalse(refresh is IndexRefresh.Failure)
        assertTrue(
            (refresh as IndexRefresh.DemoRejected).message.contains("演示数据"),
        )
        assertEquals("不得写入演示索引", 0, cache.writeCount)
        assertNull(cache.stored)
    }

    @Test
    fun cachedDemoIndexIsIgnoredWhenBundledIsReal() = runBlocking {
        val demo = testIndex(testGame("demo"), isDemoData = true)
        val cache = FakeIndexCache(
            CachedIndex(GameIndexJson.encode(demo), 123L),
        )
        val repository = testRepository(
            bundled = testIndex(testGame("real")),
            cache = cache,
            remoteUrl = null,
        )

        val load = repository.load() as IndexLoad.Loaded
        assertEquals(IndexOrigin.BUNDLED, load.origin)
        assertEquals(listOf("real"), load.index.games.map { it.id })
    }

    @Test
    fun cachedRealIndexIsStillUsed() = runBlocking {
        val real = testIndex(
            testGame("cached", vndbId = "v10"),
            sources = listOf(testSource("s1", workId = "cached")),
        )
        val cache = FakeIndexCache(
            CachedIndex(GameIndexJson.encode(real), 456L),
        )
        val repository = testRepository(
            bundled = testIndex(testGame("real")),
            cache = cache,
            remoteUrl = null,
        )

        val load = repository.load() as IndexLoad.Loaded
        assertEquals(IndexOrigin.CACHE, load.origin)
        assertEquals(456L, load.savedAtMillis)
        assertEquals("cached", load.index.games.single().id)
        assertEquals(1, load.index.sources.size)
    }
}
