package com.galgame.store.data.vndb

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** 缓存策略常量；关于页直接引用，避免把 TTL 写成两份不同的事实。 */
object VndbCachePolicy {
    const val TTL_DAYS: Int = 30
    const val NEGATIVE_TTL_HOURS: Int = 24
    const val MAX_ENTRIES: Int = 200
    const val MAX_BYTES: Long = 5L * 1024 * 1024
    /** 2 秒/次，约 150 次/5 分钟，低于 VNDB 的 200 次/5 分钟上限，留出余量。 */
    const val MIN_REQUEST_INTERVAL_MILLIS: Long = 2_000

    const val TTL_MILLIS: Long = 30L * 24 * 60 * 60 * 1000
    const val NEGATIVE_TTL_MILLIS: Long = 24L * 60 * 60 * 1000
}

@Serializable
enum class VndbCacheStatus {
    @SerialName("ok")
    OK,

    @SerialName("invalid")
    INVALID,
}

/**
 * 单个 VNDB ID 的缓存条目。
 *
 * 正缓存与负缓存使用同一个文件结构，[status] 区分；
 * 界面上的「缓存资料」和「ID 不存在」因此都来自真实写入时间，而不是猜测。
 */
@Serializable
data class VndbCacheEntry(
    val schemaVersion: Int = 1,
    val vndbId: String,
    val status: VndbCacheStatus,
    val savedAtMillis: Long,
    val metadata: VisualNovelMetadata? = null,
) {
    fun isValidFor(expectedId: String): Boolean {
        if (schemaVersion != 1) return false
        if (VndbId.normalize(vndbId) != expectedId) return false
        return when (status) {
            VndbCacheStatus.OK -> metadata != null && VndbId.normalize(metadata.vndbId) == expectedId
            VndbCacheStatus.INVALID -> metadata == null
        }
    }
}

/** 缓存抽象；测试注入内存实现，不需要 Robolectric。 */
interface VndbCache {
    suspend fun read(vndbId: String): VndbCacheEntry?

    suspend fun write(entry: VndbCacheEntry): Boolean

    suspend fun clear(vndbId: String)
}

object VndbCacheJson {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        prettyPrint = false
    }

    fun decode(text: String): VndbCacheEntry =
        json.decodeFromString(VndbCacheEntry.serializer(), text)

    fun encode(entry: VndbCacheEntry): String =
        json.encodeToString(VndbCacheEntry.serializer(), entry)
}

/**
 * 独立目录（filesDir/vndb-cache）下的按作品缓存。
 *
 * - 写入：临时文件 + fsync + 原子 rename，避免半截 JSON；
 * - 损坏：解码失败即删除该文件并当作没有缓存，绝不让坏缓存崩掉详情页；
 * - 容量：超过条目数或字节数上限时，按文件最后访问时间淘汰；
 * - 访问：成功读取时 touch 文件时间，作为 LRU 依据。
 */
class FileVndbCache(
    private val dir: File,
    private val maxEntries: Int = VndbCachePolicy.MAX_ENTRIES,
    private val maxBytes: Long = VndbCachePolicy.MAX_BYTES,
    private val now: () -> Long = { System.currentTimeMillis() },
) : VndbCache {

    init {
        require(maxEntries > 0) { "maxEntries 必须大于 0" }
        require(maxBytes > 0) { "maxBytes 必须大于 0" }
    }

    override suspend fun read(vndbId: String): VndbCacheEntry? = withContext(Dispatchers.IO) {
        val id = VndbId.normalize(vndbId) ?: return@withContext null
        val file = fileFor(id)
        if (!file.isFile) return@withContext null
        if (file.length() > maxBytes) {
            file.delete()
            return@withContext null
        }
        val entry = try {
            VndbCacheJson.decode(file.readText(Charsets.UTF_8))
        } catch (e: SerializationException) {
            file.delete()
            return@withContext null
        } catch (e: IOException) {
            return@withContext null
        } catch (e: IllegalArgumentException) {
            file.delete()
            return@withContext null
        }
        if (!entry.isValidFor(id)) {
            file.delete()
            return@withContext null
        }
        file.setLastModified(now())
        entry
    }

    override suspend fun write(entry: VndbCacheEntry): Boolean = withContext(Dispatchers.IO) {
        val id = VndbId.normalize(entry.vndbId) ?: return@withContext false
        if (!entry.isValidFor(id)) return@withContext false
        val bytes = try {
            VndbCacheJson.encode(entry).toByteArray(Charsets.UTF_8)
        } catch (e: Exception) {
            return@withContext false
        }
        if (bytes.size.toLong() > maxBytes) return@withContext false

        val target = fileFor(id)
        val temp = File(dir, id + ".json.tmp")
        try {
            if (!dir.isDirectory && !dir.mkdirs()) return@withContext false
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            if (!temp.renameTo(target)) {
                temp.delete()
                return@withContext false
            }
            target.setLastModified(now())
            prune()
            true
        } catch (e: Exception) {
            temp.delete()
            false
        }
    }

    override suspend fun clear(vndbId: String) = withContext(Dispatchers.IO) {
        VndbId.normalize(vndbId)?.let { id ->
            File(dir, id + ".json.tmp").delete()
            fileFor(id).delete()
        }
        Unit
    }

    private fun fileFor(id: String): File = File(dir, id + ".json")

    /** 按最后访问时间淘汰；不删临时文件，避免打断正在进行的写入。 */
    private fun prune() {
        val files = dir.listFiles { file -> file.isFile && file.name.endsWith(".json") }
            ?.toMutableList()
            ?: return
        var totalBytes = files.sumOf { it.length() }
        while (files.size > maxEntries || totalBytes > maxBytes) {
            val oldest = files.minByOrNull { it.lastModified() } ?: break
            val length = oldest.length()
            if (!oldest.delete()) break
            files.remove(oldest)
            totalBytes -= length
        }
    }
}
