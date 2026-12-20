package com.galgame.store.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** 一份已写入磁盘的索引缓存。 */
data class CachedIndex(
    val rawJson: String,
    val savedAtMillis: Long,
)

/**
 * 索引缓存的抽象。
 *
 * 抽成接口是为了让仓库层可以在纯 JVM 单元测试里注入内存实现，
 * 不需要 Robolectric，也不需要真实文件系统。
 */
interface IndexCache {
    suspend fun read(): CachedIndex?

    /** 写入成功返回 true；失败返回 false（调用方继续使用内存中的新索引，不影响本次刷新）。 */
    suspend fun write(rawJson: String, savedAtMillis: Long): Boolean

    suspend fun clear()
}

/**
 * 基于文件的缓存，使用「写临时文件 + fsync + 原子 rename」替换。
 *
 * 关键点：任何时刻 [target] 要么是上一份完整内容，要么是新一份完整内容；
 * 进程在写临时文件阶段被杀死，旧缓存不会被破坏。
 */
class FileIndexCache(
    private val dir: File,
    private val fileName: String = "games.json",
) : IndexCache {

    private val target = File(dir, fileName)
    private val temp = File(dir, fileName + ".tmp")

    override suspend fun read(): CachedIndex? = withContext(Dispatchers.IO) {
        if (!target.isFile) return@withContext null
        runCatching {
            CachedIndex(
                rawJson = target.readText(Charsets.UTF_8),
                savedAtMillis = target.lastModified(),
            )
        }.getOrNull()?.takeIf { it.rawJson.isNotBlank() }
    }

    override suspend fun write(rawJson: String, savedAtMillis: Long): Boolean = withContext(Dispatchers.IO) {
        try {
            if (!dir.isDirectory && !dir.mkdirs()) return@withContext false
            FileOutputStream(temp).use { out ->
                out.write(rawJson.toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            if (!temp.renameTo(target)) {
                temp.delete()
                return@withContext false
            }
            // 仅用于「最近一次成功更新时间」的展示，设置失败不影响数据正确性。
            target.setLastModified(savedAtMillis)
            true
        } catch (e: Exception) {
            temp.delete()
            false
        }
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        temp.delete()
        target.delete()
        Unit
    }
}
