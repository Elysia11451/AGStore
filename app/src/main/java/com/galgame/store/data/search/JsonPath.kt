package com.galgame.store.data.search

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 极小的 JSON 路径读取器，只支持点路径和数组下标。
 * 例：items、data.items、developers.0.name、image.url。
 * 不支持脚本、过滤表达式或任意函数。
 */
object JsonPath {
    fun read(root: JsonElement, path: String?): JsonElement? {
        if (path.isNullOrBlank()) return root
        var current: JsonElement = root
        for (part in path.split('.').filter { it.isNotEmpty() }) {
            current = when (current) {
                is JsonObject -> current[part] ?: return null
                is JsonArray -> {
                    val index = part.toIntOrNull() ?: return null
                    current.getOrNull(index) ?: return null
                }
                else -> return null
            }
        }
        return current
    }

    fun string(root: JsonElement, path: String?): String? {
        val value = read(root, path) ?: return null
        return when (value) {
            is JsonPrimitive -> value.content.takeIf { it.isNotBlank() }
            else -> null
        }
    }

    fun long(root: JsonElement, path: String?): Long? =
        string(root, path)?.toLongOrNull()

    fun stringList(root: JsonElement, path: String?): List<String> {
        val value = read(root, path) ?: return emptyList()
        return when (value) {
            is JsonArray -> value.mapNotNull { item ->
                (item as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            }
            is JsonPrimitive -> listOfNotNull(value.content.takeIf { it.isNotBlank() })
            else -> emptyList()
        }
    }

    fun array(root: JsonElement, path: String?): JsonArray? = read(root, path) as? JsonArray
}
