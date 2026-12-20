package com.galgame.store.data.translate

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 作品简介的机器翻译缓存条目（需求书第十四节第 5 条）。
 *
 * 关键设计：
 * - 缓存键是**原文 SHA-256**（sourceTextHash），不是作品 ID：简介一变哈希就变，
 *   旧译文自动失效，绝不会把旧简介的译文配到新简介上；
 * - canonicalWorkId / sourceProviderId 只用于追溯与管理，不参与键；
 * - 原文永不写进这个模型——原文始终保存在作品资料里，翻译只追加展示层数据。
 */
@Serializable
data class SynopsisTranslation(
    val sourceTextHash: String = "",
    val canonicalWorkId: String = "",
    val sourceProviderId: String = "",
    val sourceLanguage: String = "",
    val targetLanguage: String = TranslationPolicy.TARGET,
    val translatedText: String = "",
    val translationEngine: String = "",
    val translationVersion: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val translationStatus: String = STATUS_DONE,
) {
    companion object {
        const val STATUS_DONE = "done"
    }
}

@Serializable
data class TranslationCacheState(
    val schemaVersion: Int = 1,
    val translations: List<SynopsisTranslation> = emptyList(),
)

/**
 * 翻译缓存持久化：临时文件 + rename，失败保留旧文件（与 MatcherStore 同样的写入策略）。
 */
class TranslationStore(
    private val file: File,
    private val maxEntries: Int = 300,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        encodeDefaults = true
    }

    fun load(): List<SynopsisTranslation> {
        if (!file.isFile) return emptyList()
        return runCatching {
            json.decodeFromString(TranslationCacheState.serializer(), file.readText())
        }.getOrDefault(TranslationCacheState()).translations
            .filter { it.sourceTextHash.isNotBlank() && it.translatedText.isNotBlank() }
            .take(maxEntries)
    }

    fun save(translations: List<SynopsisTranslation>): Boolean {
        return runCatching {
            file.parentFile?.mkdirs()
            val text = json.encodeToString(
                TranslationCacheState.serializer(),
                TranslationCacheState(translations = translations.take(maxEntries)),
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

/**
 * 翻译仓库：语言判定 → 缓存查找 → 引擎翻译 → 持久化。
 *
 * 调用方（ViewModel）只面对这一个入口；引擎失败向上抛 [TranslationException]，
 * 由界面降级显示原文。缓存命中时完全不触发引擎。
 */
class TranslationRepository(
    private val store: TranslationStore,
    private val engine: SynopsisTranslationEngine,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val entries = LinkedHashMap<String, SynopsisTranslation>()

    init {
        store.load().forEach { entries[it.sourceTextHash] = it }
    }

    /** 源文本的稳定缓存键（SHA-256）。 */
    fun hashOf(source: String): String = TranslationPolicy.keyOf(source)

    /** 缓存命中返回译文条目；不触发网络/模型。 */
    fun cached(source: String): SynopsisTranslation? = entries[hashOf(source)]

    /**
     * 翻译一段简介。缓存命中直接返回；否则调用引擎并落盘。
     * 抛 [TranslationException] 表示本次翻译失败（界面显示原文，可重试）。
     */
    suspend fun translate(
        source: String,
        canonicalWorkId: String = "",
        sourceProviderId: String = "",
        sourceLanguage: String? = null,
    ): SynopsisTranslation {
        val text = source.trim()
        if (text.isEmpty()) throw TranslationException("简介为空，无需翻译。")
        val hash = hashOf(text)
        entries[hash]?.let { return it }
        val result = engine.translate(text, sourceLanguage)
        if (result.text.isBlank()) throw TranslationException("翻译结果为空。")
        val entry = SynopsisTranslation(
            sourceTextHash = hash,
            canonicalWorkId = canonicalWorkId,
            sourceProviderId = sourceProviderId,
            sourceLanguage = sourceLanguage.orEmpty(),
            targetLanguage = TranslationPolicy.TARGET,
            translatedText = result.text.trim(),
            translationEngine = result.engine,
            translationVersion = TRANSLATION_VERSION,
            createdAt = now(),
            updatedAt = now(),
            translationStatus = SynopsisTranslation.STATUS_DONE,
        )
        entries[hash] = entry
        while (entries.size > 300) {
            entries.remove(entries.keys.first())
        }
        store.save(entries.values.toList())
        return entry
    }

    companion object {
        /** 翻译流程版本；流程/引擎策略变化时提升，用于追溯与批量失效。 */
        const val TRANSLATION_VERSION = "r6.4-translate-1"
    }
}
