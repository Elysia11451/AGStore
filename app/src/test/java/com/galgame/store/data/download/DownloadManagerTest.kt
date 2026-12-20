package com.galgame.store.data.download

import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.resources.ResourceRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DownloadManagerTest {

    private fun resource(
        id: String = "r1",
        url: String = "https://example.com/file.zip",
        access: ResourceAccess = ResourceAccess.DIRECT,
        checksum: String? = null,
    ) = ResourceRecord(
        id = id,
        workId = "g1",
        provider = "test",
        pageTitle = "test",
        pageUrl = "https://example.com/resource",
        access = access,
        downloadUrl = if (access == ResourceAccess.DIRECT) url else null,
        shareUrl = if (access == ResourceAccess.CLOUD) "https://pan.quark.cn/s/x" else null,
        fileSizeBytes = 4L,
        checksumSha256 = checksum,
    )

    private fun manager(
        dir: File,
        store: DownloadTaskStore = MemoryDownloadTaskStore(),
        source: DownloadSource,
    ) = DownloadManager(
        downloadsDir = dir,
        store = store,
        source = source,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    @Test
    fun directDownloadCompletesAndSecondEnqueueDoesNotRepeat() = runBlocking {
        val dir = Files.createTempDirectory("ag-download").toFile()
        var calls = 0
        val source = object : DownloadSource {
            override suspend fun download(
                url: String,
                destination: File,
                onProgress: (Long, Long?) -> Unit,
            ): DownloadSourceResult {
                calls += 1
                destination.parentFile?.mkdirs()
                destination.writeBytes(byteArrayOf(1, 2, 3, 4))
                onProgress(2, 4)
                onProgress(4, 4)
                return DownloadSourceResult.Success(4, 4, "application/zip")
            }
        }
        val manager = manager(dir, source = source)
        val start = manager.enqueue(resource())
        assertTrue(start is DownloadStart.Started)

        val completed = withTimeout(5_000) {
            manager.tasks.first { it.values.any { task -> task.status == DownloadStatus.COMPLETED } }
        }.values.single()
        assertEquals(DownloadStatus.COMPLETED, completed.status)
        assertEquals(4L, completed.bytesReceived)
        assertEquals(4L, manager.fileFor(completed).length())

        val second = manager.enqueue(resource())
        assertTrue(second is DownloadStart.AlreadyCompleted)
        assertEquals(1, calls)
    }

    @Test
    fun failedSourceProducesFailedTask() = runBlocking {
        val dir = Files.createTempDirectory("ag-download").toFile()
        val source = object : DownloadSource {
            override suspend fun download(
                url: String,
                destination: File,
                onProgress: (Long, Long?) -> Unit,
            ): DownloadSourceResult = DownloadSourceResult.Failure("网络中断")
        }
        val manager = manager(dir, source = source)
        manager.enqueue(resource())
        val task = withTimeout(5_000) {
            manager.tasks.first { it.values.any { t -> t.status == DownloadStatus.FAILED } }
        }.values.single()
        assertEquals("网络中断", task.error)
    }

    @Test
    fun cancelMarksTaskCancelled() = runBlocking {
        val dir = Files.createTempDirectory("ag-download").toFile()
        val source = object : DownloadSource {
            override suspend fun download(
                url: String,
                destination: File,
                onProgress: (Long, Long?) -> Unit,
            ): DownloadSourceResult {
                delay(30_000)
                return DownloadSourceResult.Success(0, null, null)
            }
        }
        val manager = manager(dir, source = source)
        val started = manager.enqueue(resource()) as DownloadStart.Started
        assertTrue(manager.cancel(started.task.id))
        val task = withTimeout(5_000) {
            manager.tasks.first { it.values.any { t -> t.status == DownloadStatus.CANCELLED } }
        }.values.single()
        assertEquals(DownloadStatus.CANCELLED, task.status)
    }

    @Test
    fun cloudOrPageUrlIsRejectedBeforeTaskCreation() {
        val dir = Files.createTempDirectory("ag-download").toFile()
        val manager = manager(dir, source = object : DownloadSource {
            override suspend fun download(
                url: String,
                destination: File,
                onProgress: (Long, Long?) -> Unit,
            ) = DownloadSourceResult.Failure("should not run")
        })
        assertTrue(manager.enqueue(resource(access = ResourceAccess.CLOUD)) is DownloadStart.Rejected)
        assertTrue(
            manager.enqueue(resource(url = "https://example.com/page.html")) is DownloadStart.Rejected,
        )
        assertTrue(manager.tasks.value.isEmpty())
    }

    @Test
    fun restoredRunningTaskBecomesFailedWithNoResumeClaim() {
        val dir = Files.createTempDirectory("ag-download").toFile()
        val task = DownloadTask(
            id = "dl-restored",
            resourceId = "r1",
            workId = "g1",
            url = "https://example.com/file.zip",
            fileName = "file.zip",
            status = DownloadStatus.RUNNING,
            totalBytes = 4L,
        )
        val manager = manager(
            dir = dir,
            store = MemoryDownloadTaskStore(listOf(task)),
            source = object : DownloadSource {
                override suspend fun download(
                    url: String,
                    destination: File,
                    onProgress: (Long, Long?) -> Unit,
                ) = DownloadSourceResult.Failure("should not run")
            },
        )
        val restored = manager.tasks.value.getValue("dl-restored")
        assertEquals(DownloadStatus.FAILED, restored.status)
        assertTrue(restored.error!!.contains("未支持断点续传"))
    }

    @Test
    fun completedFileWithMissingTaskFileIsNotReused() {
        val dir = Files.createTempDirectory("ag-download").toFile()
        val res = resource()
        val id = DownloadTaskIds.of(res.workId, res.id, res.downloadUrl!!)
        val task = DownloadTask(
            id = id,
            resourceId = res.id,
            workId = res.workId,
            url = res.downloadUrl,
            fileName = "file.zip",
            status = DownloadStatus.COMPLETED,
            bytesReceived = 4L,
            totalBytes = 4L,
        )
        val manager = manager(
            dir = dir,
            store = MemoryDownloadTaskStore(listOf(task)),
            source = object : DownloadSource {
                override suspend fun download(
                    url: String,
                    destination: File,
                    onProgress: (Long, Long?) -> Unit,
                ) = DownloadSourceResult.Failure("no")
            },
        )
        // 文件不存在时，Completed 任务不应伪装成可打开；enqueue 应重新开始而不是 AlreadyCompleted。
        assertFalse(manager.fileFor(task).exists())
        val start = manager.enqueue(res)
        assertTrue(start is DownloadStart.Started)
    }

    @Test
    fun checksumMismatchFailsAndDeletesApk() = runBlocking {
        val dir = Files.createTempDirectory("ag-download").toFile()
        val source = object : DownloadSource {
            override suspend fun download(
                url: String,
                destination: File,
                onProgress: (Long, Long?) -> Unit,
            ): DownloadSourceResult {
                destination.parentFile?.mkdirs()
                destination.writeBytes(byteArrayOf(1, 2, 3, 4))
                return DownloadSourceResult.Success(4, 4, "application/vnd.android.package-archive")
            }
        }
        val manager = manager(dir, source = source)
        val start = manager.enqueue(
            resource(
                id = "bad-apk",
                url = "https://example.com/game.apk",
                checksum = "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff",
            ),
        )
        assertTrue(start is DownloadStart.Started)
        val task = withTimeout(5_000) {
            manager.tasks.first { it.values.any { t -> t.status == DownloadStatus.FAILED } }
        }.values.single()
        assertEquals(DownloadStatus.FAILED, task.status)
        assertTrue(task.error!!.contains("SHA-256"))
        assertFalse(manager.fileFor(task).exists())
    }

    @Test
    fun matchingChecksumCompletes() = runBlocking {
        val dir = Files.createTempDirectory("ag-download").toFile()
        val source = object : DownloadSource {
            override suspend fun download(
                url: String,
                destination: File,
                onProgress: (Long, Long?) -> Unit,
            ): DownloadSourceResult {
                destination.parentFile?.mkdirs()
                destination.writeBytes(byteArrayOf(1, 2, 3, 4))
                return DownloadSourceResult.Success(4, 4, "application/vnd.android.package-archive")
            }
        }
        val manager = manager(dir, source = source)
        val start = manager.enqueue(
            resource(
                id = "good-apk",
                url = "https://example.com/game.apk",
                checksum = "9f64a747e1b97f131fabb6b447296c9b6f0201e79fb3c5356e6c77e89b6a806a",
            ),
        )
        assertTrue(start is DownloadStart.Started)
        val task = withTimeout(5_000) {
            manager.tasks.first { it.values.any { t -> t.status == DownloadStatus.COMPLETED } }
        }.values.single()
        assertEquals(DownloadStatus.COMPLETED, task.status)
        assertTrue(manager.fileFor(task).isFile)
    }
}
