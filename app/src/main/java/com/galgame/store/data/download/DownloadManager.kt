package com.galgame.store.data.download

import com.galgame.store.data.resources.ResourceAccess
import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.resources.ResourceUrl
import com.galgame.store.data.resources.UrlKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * 轻量下载任务管理器。
 *
 * - 任务状态持久化在 SharedPreferences；
 * - 应用重建后，未完成任务标记为失败并明确说明未支持断点续传；
 * - 已完成文件按稳定 taskId 保存，重复进入详情页不会再次下载；
 * - 只接受已确认的 HTTPS 文件直链。
 */
class DownloadManager(
    private val downloadsDir: File,
    private val store: DownloadTaskStore,
    private val source: DownloadSource,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val jobs = ConcurrentHashMap<String, Job>()
    private val lastPersist = mutableMapOf<String, Long>()

    private val _tasks = MutableStateFlow<Map<String, DownloadTask>>(emptyMap())
    val tasks: StateFlow<Map<String, DownloadTask>> = _tasks.asStateFlow()

    init {
        restore()
    }

    fun fileFor(task: DownloadTask): File = File(File(downloadsDir, task.id), task.fileName)

    fun task(taskId: String): DownloadTask? = _tasks.value[taskId]

    fun enqueue(resource: ResourceRecord): DownloadStart {
        if (resource.access != ResourceAccess.DIRECT) {
            return DownloadStart.Rejected("网盘分享不会进入应用内下载队列。")
        }
        val url = resource.directDownloadUrl
            ?: return DownloadStart.Rejected("这条资源没有直链地址。")
        when (ResourceUrl.classify(url)) {
            UrlKind.DIRECT_FILE -> Unit
            UrlKind.CLOUD_SHARE -> return DownloadStart.Rejected("这是网盘分享页面，不能保存成文件。")
            UrlKind.WEB_PAGE -> return DownloadStart.Rejected("这是普通网页，不是可下载文件。")
            UrlKind.NON_HTTPS -> return DownloadStart.Rejected("只支持 HTTPS 直链下载。")
            UrlKind.INVALID -> return DownloadStart.Rejected("直链地址无效。")
            UrlKind.UNKNOWN -> return DownloadStart.Rejected("无法确认这是文件直链，已拒绝下载。")
        }

        val id = DownloadTaskIds.of(resource.workId, resource.id, url)
        val existing = _tasks.value[id]
        if (existing != null) {
            if (existing.status == DownloadStatus.RUNNING || existing.status == DownloadStatus.QUEUED) {
                return DownloadStart.AlreadyRunning(existing)
            }
            if (existing.status == DownloadStatus.COMPLETED && fileFor(existing).isFile) {
                return DownloadStart.AlreadyCompleted(existing)
            }
        }

        if (!downloadsDir.exists() && !downloadsDir.mkdirs()) {
            return DownloadStart.Rejected("无法创建下载目录。")
        }
        val fileName = ResourceUrl.safeFileName(url, resource.fileName)
        val task = DownloadTask(
            id = id,
            resourceId = resource.id,
            workId = resource.workId,
            url = url,
            fileName = fileName,
            expectedSha256 = resource.checksumSha256,
            status = DownloadStatus.QUEUED,
            totalBytes = resource.fileSizeBytes,
            updatedAtMillis = now(),
        )
        _tasks.update { it + (id to task) }
        persist(force = true)
        launch(task)
        return DownloadStart.Started(task)
    }

    fun cancel(taskId: String): Boolean {
        val task = _tasks.value[taskId] ?: return false
        if (task.status != DownloadStatus.RUNNING && task.status != DownloadStatus.QUEUED) return false
        jobs[taskId]?.cancel()
        updateTask(taskId, force = true) {
            it.copy(status = DownloadStatus.CANCELLED, error = "已取消", updatedAtMillis = now())
        }
        return true
    }

    fun retry(taskId: String): Boolean {
        val task = _tasks.value[taskId] ?: return false
        if (task.status == DownloadStatus.RUNNING || task.status == DownloadStatus.QUEUED) return false
        fileFor(task).delete()
        File(fileFor(task).path + ".part").delete()
        val reset = task.copy(
            status = DownloadStatus.QUEUED,
            bytesReceived = 0L,
            error = null,
            startedAtMillis = 0L,
            updatedAtMillis = now(),
            completedAtMillis = null,
        )
        _tasks.update { it + (taskId to reset) }
        persist(force = true)
        launch(reset)
        return true
    }

    private fun launch(task: DownloadTask) {
        val job = scope.launch {
            updateTask(task.id, force = true) {
                it.copy(
                    status = DownloadStatus.RUNNING,
                    bytesReceived = 0L,
                    error = null,
                    startedAtMillis = now(),
                    updatedAtMillis = now(),
                )
            }

            try {
                val result = source.download(task.url, fileFor(task)) { received, total ->
                    _tasks.update { current ->
                        val existing = current[task.id] ?: return@update current
                        if (existing.status == DownloadStatus.CANCELLED) {
                            current
                        } else {
                            current + (task.id to existing.copy(
                                bytesReceived = received,
                                totalBytes = total ?: existing.totalBytes,
                                updatedAtMillis = now(),
                            ))
                        }
                    }
                    persist()
                }
                when (result) {
                    is DownloadSourceResult.Success -> {
                        val expected = task.expectedSha256
                        val actual = if (expected != null) sha256Of(fileFor(task)) else null
                        if (expected != null && !expected.equals(actual, ignoreCase = true)) {
                            fileFor(task).delete()
                            File(fileFor(task).path + ".part").delete()
                            updateTask(task.id, force = true) {
                                it.copy(
                                    status = DownloadStatus.FAILED,
                                    error = "APK 的 SHA-256 校验失败；已删除文件，请重新下载。",
                                    updatedAtMillis = now(),
                                )
                            }
                        } else {
                            updateTask(task.id, force = true) {
                                it.copy(
                                    status = DownloadStatus.COMPLETED,
                                    bytesReceived = result.bytes,
                                    totalBytes = result.totalBytes ?: it.totalBytes,
                                    error = null,
                                    updatedAtMillis = now(),
                                    completedAtMillis = now(),
                                )
                            }
                        }
                    }

                    is DownloadSourceResult.Failure -> updateTask(task.id, force = true) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            error = result.message,
                            updatedAtMillis = now(),
                        )
                    }
                }
            } catch (e: CancellationException) {
                updateTask(task.id, force = true) {
                    it.copy(
                        status = DownloadStatus.CANCELLED,
                        error = "已取消",
                        updatedAtMillis = now(),
                    )
                }
            } catch (e: Exception) {
                updateTask(task.id, force = true) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        error = "下载失败：" + (e.message ?: e.javaClass.simpleName),
                        updatedAtMillis = now(),
                    )
                }
            } finally {
                jobs.remove(task.id)
            }
        }
        jobs[task.id] = job
    }

    private fun sha256Of(file: File): String? = runCatching {
        if (!file.isFile) return@runCatching null
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private fun restore() {
        val loaded = store.load()
        if (loaded.isEmpty()) return
        val normalized = loaded.associate { task ->
            val file = fileFor(task)
            when {
                task.status == DownloadStatus.COMPLETED && file.isFile -> task.id to task

                task.status == DownloadStatus.COMPLETED -> task.id to task.copy(
                    status = DownloadStatus.FAILED,
                    error = "下载文件已不存在，请重新下载。",
                    updatedAtMillis = now(),
                )

                task.status == DownloadStatus.RUNNING || task.status == DownloadStatus.QUEUED -> {
                    File(file.path + ".part").delete()
                    if (task.totalBytes != null && file.isFile && file.length() == task.totalBytes) {
                        task.id to task.copy(
                            status = DownloadStatus.COMPLETED,
                            bytesReceived = file.length(),
                            completedAtMillis = task.completedAtMillis ?: now(),
                        )
                    } else {
                        task.id to task.copy(
                            status = DownloadStatus.FAILED,
                            error = "应用重启后下载已中断；未支持断点续传，请重新下载。",
                            updatedAtMillis = now(),
                        )
                    }
                }

                else -> task.id to task
            }
        }
        _tasks.value = normalized
        store.save(normalized.values)
    }

    private fun updateTask(taskId: String, force: Boolean = false, transform: (DownloadTask) -> DownloadTask) {
        var changed: DownloadTask? = null
        _tasks.update { current ->
            val existing = current[taskId] ?: return@update current
            val next = transform(existing)
            changed = next
            current + (taskId to next)
        }
        if (changed != null) persist(force)
    }

    private fun persist(force: Boolean = false) {
        val current = _tasks.value
        if (current.isEmpty()) return
        val last = lastPersist.values.maxOrNull() ?: 0L
        if (force || now() - last >= 750L) {
            store.save(current.values)
            val stamp = now()
            current.keys.forEach { lastPersist[it] = stamp }
        }
    }
}
