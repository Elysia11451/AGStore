package com.galgame.store.data.catalog

import com.galgame.store.data.content.migrateLegacyAgeSuitability
import com.galgame.store.data.search.SearchWork
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 发现作品缓存：保存 canonical SearchWork（含所有来源和 Resource 记录），
 * 让搜索后跳转、进程重启和收藏详情都不依赖临时 UI 列表。
 *
 * 只保存真实来源返回的作品；不读取旧 M2 的 assets/games.json。
 */
class DiscoveredCatalogStore(
    private val file: File,
    private val maxEntries: Int = 300,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        encodeDefaults = true
    }

    fun load(): List<SearchWork> {
        if (!file.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<List<SearchWork>>(file.readText())
        }.getOrDefault(emptyList())
            .take(maxEntries)
            .map { it.migrateLegacyAgeSuitability() }
    }

    fun save(works: List<SearchWork>): Boolean {
        return runCatching {
            file.parentFile?.mkdirs()
            val compact = works.take(maxEntries)
            val text = json.encodeToString(ListSerializer, compact)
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

    private companion object {
        val ListSerializer = kotlinx.serialization.builtins.ListSerializer(SearchWork.serializer())
    }
}
