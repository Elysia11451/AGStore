package com.galgame.store.data.search

import com.galgame.store.data.matcher.TitleNormalizer
import java.util.TreeMap

/**
 * R6.4 本地作品搜索索引（Local First 的第一层）。
 *
 * 索引哪些字段：主标题、原始标题、aliases、多语言标题（都已在 aliases 里）、英文缩写。
 * 索引键统一走 [TitleNormalizer]：NFKC / 大小写 / 全半角 / 标点归一，但保留
 * 数字、罗马数字、续作/重制/版本标记 —— 不为了让搜索变快而破坏身份。
 *
 * 设计取舍：
 * - **不引入第二套数据库**。作品与匹配关系的唯一真相仍然是 works.json + matcher.json；
 *   这里是派生索引，启动时按目录增量 upsert，不落盘、不会和真相分叉。
 * - 增量维护：只对标题/别名/原名发生变化的作品重建条目；新作品直接插入，删除作品移除。
 * - 查询是纯内存操作，不触发网络、不触发 Matcher，可在 IO/Default 线程安全调用前
 *   由调用方保证单线程写、多线程读（本类读写方法均同步）。
 */
class WorkSearchIndex {

    data class Hit(
        val work: SearchWork,
        val score: Int,
        /** 命中的规范化键或字段，用于调试与性能报告，不展示给用户。 */
        val matchedKey: String = "",
    )

    private data class Entry(
        val work: SearchWork,
        val keys: List<String>,
        val acronyms: List<String>,
        val tokens: List<String>,
    )

    private val entries = LinkedHashMap<String, Entry>()
    private val keys = TreeMap<String, MutableSet<String>>()
    private val acronymIndex = HashMap<String, MutableSet<String>>()
    private val tokenIndex = HashMap<String, MutableSet<String>>()

    val size: Int get() = entries.size

    val keyCount: Int get() = keys.size

    @Synchronized
    fun clear() {
        entries.clear()
        keys.clear()
        acronymIndex.clear()
        tokenIndex.clear()
    }

    /** 全量重建；只在首次加载或索引损坏时使用。 */
    @Synchronized
    fun rebuild(works: Collection<SearchWork>) {
        clear()
        works.forEach(::upsertLocked)
    }

    /**
     * 增量同步：只重建身份字段（标题/原名/别名）发生变化的作品。
     * @return 是否发生变化。
     */
    @Synchronized
    fun sync(works: Collection<SearchWork>): Boolean {
        val incoming = LinkedHashMap<String, SearchWork>(works.size)
        works.forEach { incoming[it.id] = it }
        var changed = false
        val removed = entries.keys.filter { it !in incoming }
        removed.forEach { id ->
            removeLocked(id)
            changed = true
        }
        incoming.values.forEach { work ->
            val old = entries[work.id]
            if (old == null || identityOf(old.work) != identityOf(work)) {
                upsertLocked(work)
                changed = true
            } else if (old.work != work) {
                // 只有资源/简介等非标题字段变化：替换内容即可，不重建索引。
                entries[work.id] = old.copy(work = work)
            }
        }
        return changed
    }

    @Synchronized
    fun upsert(work: SearchWork) {
        upsertLocked(work)
    }

    @Synchronized
    fun remove(workId: String) {
        removeLocked(workId)
    }

    /**
     * 查询本地索引。评分只用于排序：精确 100 / 前缀 90 / 缩写 88 / 词元 84 / 包含 72。
     * 不返回「相似度不足」的作品：本地第一层只展示真正命中的缓存，补全交给网络层。
     */
    @Synchronized
    fun query(raw: String, limit: Int = 40): List<Hit> {
        val query = raw.trim()
        if (query.isEmpty()) return emptyList()
        val key = TitleNormalizer.matchKey(query)
        if (key.isEmpty()) return emptyList()
        val normalizedWords = TitleNormalizer.normalize(query)
            .split(' ')
            .map { it.filter { ch -> ch.isLetterOrDigit() } }
            .filter { it.length >= 2 }
            .distinct()
        val scores = HashMap<String, Int>()
        val matched = HashMap<String, String>()

        fun mark(workId: String, score: Int, keyLabel: String) {
            if (score > (scores[workId] ?: 0)) {
                scores[workId] = score
                matched[workId] = keyLabel
            }
        }

        keys[key]?.forEach { mark(it, 100, key) }
        // 前缀：只扫 key 的连续区间，不遍历整个索引。
        var scanned = 0
        var cursor = keys.ceilingKey(key)
        while (cursor != null && cursor.startsWith(key) && scanned < 400) {
            keys[cursor]?.forEach { mark(it, 90, cursor) }
            cursor = keys.higherKey(cursor)
            scanned += 1
        }
        acronymIndex[key]?.forEach { mark(it, 88, key) }
        if (normalizedWords.isNotEmpty()) {
            var intersection: MutableSet<String>? = null
            for (word in normalizedWords) {
                val owners = tokenIndex[word] ?: continue
                val current = intersection
                intersection = if (current == null) {
                    owners.toMutableSet()
                } else {
                    current.apply { retainAll(owners) }
                }
            }
            val matchedWorks = intersection
            matchedWorks?.forEach { mark(it, 84 + minOf(8, normalizedWords.size * 2), normalizedWords.joinToString(" ")) }
        }
        // 包含匹配兜底：英文中缀（gate → steinsgate）与中文片段；限制扫描量，避免退化成 O(全部键)。
        if (scores.size < 5 && key.length >= 3) {
            var visited = 0
            for ((candidate, owners) in keys) {
                visited += 1
                if (visited > 20_000) break
                if (candidate.length > key.length && candidate.contains(key)) {
                    owners.forEach { mark(it, 72, candidate) }
                }
            }
        }
        if (scores.isEmpty()) return emptyList()
        return scores.entries
            .mapNotNull { (workId, score) ->
                entries[workId]?.let { Hit(it.work, score, matched[workId].orEmpty()) }
            }
            .sortedWith(
                compareByDescending<Hit> { it.score }
                    .thenByDescending { hit -> hit.work.resources.count { it.isUsableDownloadEntry } }
                    .thenBy { it.work.title.lowercase() },
            )
            .take(limit)
    }

    private fun identityOf(work: SearchWork): String = buildString {
        append(work.title).append('\u0001')
        append(work.originalTitle.orEmpty()).append('\u0001')
        append(work.aliases.joinToString("\u0002"))
    }

    private fun upsertLocked(work: SearchWork) {
        removeLocked(work.id)
        val rawTitles = (listOfNotNull(work.title, work.originalTitle) + work.aliases)
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val keySet = LinkedHashSet<String>()
        val acronymSet = LinkedHashSet<String>()
        val tokenSet = LinkedHashSet<String>()
        rawTitles.forEach { title ->
            val matchKey = TitleNormalizer.matchKey(title)
            if (matchKey.isNotBlank()) keySet += matchKey
            runCatching { TitleNormalizer.acronym(title) }
                .getOrNull()
                ?.takeIf { it.length >= 2 }
                ?.let(acronymSet::add)
            TitleNormalizer.normalize(title)
                .split(' ')
                .map { it.filter { ch -> ch.isLetterOrDigit() } }
                .filter { it.length >= 2 }
                .forEach(tokenSet::add)
        }
        if (keySet.isEmpty()) return
        val entry = Entry(work, keySet.toList(), acronymSet.toList(), tokenSet.toList())
        entries[work.id] = entry
        keySet.forEach { keys.getOrPut(it) { LinkedHashSet() }.add(work.id) }
        acronymSet.forEach { acronymIndex.getOrPut(it) { LinkedHashSet() }.add(work.id) }
        tokenSet.forEach { tokenIndex.getOrPut(it) { LinkedHashSet() }.add(work.id) }
    }

    private fun removeLocked(workId: String) {
        val old = entries.remove(workId) ?: return
        old.keys.forEach { key -> keys[key]?.let { owners -> owners.remove(workId); if (owners.isEmpty()) keys.remove(key) } }
        old.acronyms.forEach { key ->
            acronymIndex[key]?.let { owners -> owners.remove(workId); if (owners.isEmpty()) acronymIndex.remove(key) }
        }
        old.tokens.forEach { key ->
            tokenIndex[key]?.let { owners -> owners.remove(workId); if (owners.isEmpty()) tokenIndex.remove(key) }
        }
    }
}
