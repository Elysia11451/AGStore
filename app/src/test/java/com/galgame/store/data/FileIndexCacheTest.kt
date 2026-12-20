package com.galgame.store.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** 文件缓存测试：读写往返、原子替换、损坏内容不被误判。 */
class FileIndexCacheTest {

    private fun tempDir() = Files.createTempDirectory("galgame-index-cache").toFile()

    @Test
    fun writeThenReadRoundTripsWithTimestamp() = runBlocking {
        val dir = tempDir()
        val cache = FileIndexCache(dir)

        assertTrue(cache.write("{\"schemaVersion\":1}", 1_700_000_000_000L))

        val read = cache.read()
        assertEquals("{\"schemaVersion\":1}", read?.rawJson)
        assertEquals(1_700_000_000_000L, read?.savedAtMillis)
        assertNull("临时文件必须已被 rename 掉", dir.listFiles()?.firstOrNull { it.name.endsWith(".tmp") })
    }

    @Test
    fun readReturnsNullWhenNoCache() = runBlocking {
        val cache = FileIndexCache(tempDir())
        assertNull(cache.read())
    }

    @Test
    fun overwriteReplacesPreviousContent() = runBlocking {
        val dir = tempDir()
        val cache = FileIndexCache(dir)

        assertTrue(cache.write("旧内容", 100L))
        assertTrue(cache.write("新内容", 200L))

        val read = cache.read()
        assertEquals("新内容", read?.rawJson)
        assertEquals(200L, read?.savedAtMillis)
        assertEquals("目录里只应有一个缓存文件", 1, dir.listFiles()?.size)
    }

    @Test
    fun clearRemovesCache() = runBlocking {
        val cache = FileIndexCache(tempDir())
        assertTrue(cache.write("内容", 100L))
        cache.clear()
        assertNull(cache.read())
    }

    @Test
    fun corruptJsonIsReturnedRawSoRepositoryCanRejectIt() = runBlocking {
        val cache = FileIndexCache(tempDir())
        assertTrue(cache.write("{ 不是 JSON", 100L))
        // 缓存层不做语义判断：坏内容原样读出，由仓库层校验后丢弃。
        assertEquals("{ 不是 JSON", cache.read()?.rawJson)
    }

    @Test
    fun emptyFileIsTreatedAsNoCache() = runBlocking {
        val dir = tempDir()
        val cache = FileIndexCache(dir)
        dir.resolve("games.json").writeText("   ")
        assertNull(cache.read())
    }
}
