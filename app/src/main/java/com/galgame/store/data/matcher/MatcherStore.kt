package com.galgame.store.data.matcher

import kotlinx.serialization.json.Json
import java.io.File

/**
 * Matcher 状态持久化：WorkSourceMatch + ProviderWork。
 *
 * 与作品目录分开保存，避免资源/作品刷新覆盖人工确认关系。
 * 写入采用临时文件 + rename，失败时保留旧文件。
 */
class MatcherStore(
    private val file: File,
    private val maxMatches: Int = 2000,
    private val maxProviderWorks: Int = MatcherConfig.PROVIDER_WORK_LIMIT,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        encodeDefaults = true
    }

    fun load(): MatcherState {
        if (!file.isFile) return MatcherState()
        return runCatching {
            json.decodeFromString(MatcherState.serializer(), file.readText())
        }.getOrDefault(MatcherState()).let { state ->
            state.copy(
                matches = state.matches.take(maxMatches),
                providerWorks = state.providerWorks.take(maxProviderWorks),
            )
        }
    }

    fun save(state: MatcherState): Boolean {
        return runCatching {
            file.parentFile?.mkdirs()
            val text = json.encodeToString(
                MatcherState.serializer(),
                state.copy(
                    updatedAtMillis = if (state.updatedAtMillis > 0L) state.updatedAtMillis else System.currentTimeMillis(),
                    matches = state.matches.take(maxMatches),
                    providerWorks = state.providerWorks.take(maxProviderWorks),
                ),
            )
            val temp = File(file.path + ".tmp")
            temp.writeText(text)
            if (file.exists()) file.delete()
            if (!temp.renameTo(file)) {
                file.writeText(text)
                temp.delete()
            }
            true
        }.getOrDefault(false)
    }
}
