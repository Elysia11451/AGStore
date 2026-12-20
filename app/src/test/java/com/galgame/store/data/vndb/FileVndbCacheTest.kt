package com.galgame.store.data.vndb

import com.galgame.store.data.FileIndexCache
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class FileVndbCacheTest {

    private fun tempDir() = Files.createTempDirectory("galgame-vndb-cache").toFile()

    @Test
    fun writeThenReadRoundTrips() = runBlocking {
        val dir = tempDir()
        val cache = FileVndbCache(dir)
        val entry = testPositiveEntry(savedAtMillis = 123L)

        assertTrue(cache.write(entry))
        assertEquals(entry, cache.read("v10"))
        assertNull("临时文件必须已被 rename 掉", dir.listFiles()?.firstOrNull { it.name.endsWith(".tmp") })
    }

    @Test
    fun negativeEntryRoundTrips() = runBlocking {
        val dir = tempDir()
        val cache = FileVndbCache(dir)
        val entry = testNegativeEntry(savedAtMillis = 456L)
        assertTrue(cache.write(entry))
        assertEquals(entry, cache.read("v999999"))
    }

    @Test
    fun missingEntryReturnsNull() = runBlocking {
        val cache = FileVndbCache(tempDir())
        assertNull(cache.read("v10"))
    }

    @Test
    fun corruptFileIsIgnoredAndRemoved() = runBlocking {
        val dir = tempDir()
        cacheFile(dir, "v10").writeText("{ not json", Charsets.UTF_8)
        val cache = FileVndbCache(dir)
        assertNull(cache.read("v10"))
        assertFalse("损坏缓存应被删除", cacheFile(dir, "v10").exists())
    }

    @Test
    fun overwriteReplacesPreviousContent() = runBlocking {
        val dir = tempDir()
        val cache = FileVndbCache(dir)
        assertTrue(cache.write(testPositiveEntry(metadata = testMetadata(title = "旧标题"))))
        assertTrue(cache.write(testPositiveEntry(metadata = testMetadata(title = "新标题"))))
        assertEquals("新标题", cache.read("v10")?.metadata?.title)
        assertEquals("目录里只应有一条缓存", 1, dir.listFiles()?.count { it.name.endsWith(".json") })
    }

    @Test
    fun vndbCacheUsesItsOwnDirectorySeparateFromIndexCache() = runBlocking {
        val root = tempDir()
        val vndbDir = java.io.File(root, "vndb-cache")
        val indexDir = java.io.File(root, "index-cache")
        val vndbCache = FileVndbCache(vndbDir)
        val indexCache = FileIndexCache(indexDir)

        assertTrue(vndbCache.write(testPositiveEntry()))
        assertTrue(indexCache.write("{\"schemaVersion\":1}", 1L))

        assertTrue(java.io.File(vndbDir, "v10.json").isFile)
        assertTrue(java.io.File(indexDir, "games.json").isFile)
        assertTrue("目录必须分开", vndbDir.absolutePath != indexDir.absolutePath)
    }

    @Test
    fun clearRemovesOneEntry() = runBlocking {
        val cache = FileVndbCache(tempDir())
        assertTrue(cache.write(testPositiveEntry()))
        cache.clear("v10")
        assertNull(cache.read("v10"))
    }

    @Test
    fun oversizedEntryIsRejected() = runBlocking {
        val dir = tempDir()
        val cache = FileVndbCache(dir, maxBytes = 32)
        assertFalse(cache.write(testPositiveEntry()))
        assertNull(cache.read("v10"))
    }

    @Test
    fun maxBytesEvictsOldestEntries() = runBlocking {
        val dir = tempDir()
        var clock = 1_000L
        val cache = FileVndbCache(dir, maxEntries = 10, maxBytes = 1_200, now = { clock })
        val bigTitle = "x".repeat(500)
        cache.write(testPositiveEntry(metadata = testMetadata(id = "v10", title = bigTitle)))
        clock += 1_000
        cache.write(testPositiveEntry(metadata = testMetadata(id = "v11", title = bigTitle)))
        assertEquals("超出字节上限时应淘汰最旧条目", 1, dir.listFiles()?.count { it.name.endsWith(".json") })
    }

    @Test
    fun readTouchesLruSoLeastRecentlyUsedIsEvicted() = runBlocking {
        val dir = tempDir()
        var clock = 1_000L
        val cache = FileVndbCache(dir, maxEntries = 2, now = { clock })

        assertTrue(cache.write(testPositiveEntry(metadata = testMetadata(id = "v10"))))
        clock += 1_000
        assertTrue(cache.write(testPositiveEntry(metadata = testMetadata(id = "v11"))))
        clock += 1_000
        assertEquals("v10", cache.read("v10")?.vndbId)
        clock += 1_000
        assertTrue(cache.write(testPositiveEntry(metadata = testMetadata(id = "v12"))))

        assertEquals("v11 是最久未使用，应被淘汰", null, cache.read("v11"))
        assertEquals("v10 刚被读取过，应保留", "v10", cache.read("v10")?.vndbId)
        assertEquals("v12", cache.read("v12")?.vndbId)
    }

    private fun cacheFile(dir: java.io.File, id: String) = java.io.File(dir, id + ".json")
}
