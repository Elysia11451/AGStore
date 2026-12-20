package com.galgame.store.data.download

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.json.Json

interface DownloadTaskStore {
    fun load(): List<DownloadTask>
    fun save(tasks: Collection<DownloadTask>)
}

val DownloadTaskJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

class SharedPreferencesDownloadTaskStore(context: Context) : DownloadTaskStore {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): List<DownloadTask> {
        val raw = prefs.getString(KEY_TASKS, null) ?: return emptyList()
        return runCatching {
            DownloadTaskJson.decodeFromString<List<DownloadTask>>(raw)
        }.getOrDefault(emptyList())
    }

    override fun save(tasks: Collection<DownloadTask>) {
        val raw = runCatching {
            DownloadTaskJson.encodeToString(tasks.toList())
        }.getOrNull() ?: return
        prefs.edit().putString(KEY_TASKS, raw).apply()
    }

    private companion object {
        const val PREFS_NAME = "download-tasks"
        const val KEY_TASKS = "tasks-v1"
    }
}

/** 单元测试用内存实现；接口与 Android 实现分开。 */
class MemoryDownloadTaskStore(initial: List<DownloadTask> = emptyList()) : DownloadTaskStore {
    var stored: List<DownloadTask> = initial
        private set

    override fun load(): List<DownloadTask> = stored

    override fun save(tasks: Collection<DownloadTask>) {
        stored = tasks.toList()
    }
}
