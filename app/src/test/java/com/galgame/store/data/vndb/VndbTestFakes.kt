package com.galgame.store.data.vndb

/** 测试用 VNDB 资料：只填本轮真正会展示的字段。 */
fun testMetadata(
    id: String = "v10",
    title: String = "narcissu",
    originalTitle: String? = null,
    aliases: List<String> = listOf("ナルキッソス"),
    developers: List<String> = listOf("Stage-nana"),
    languages: List<String> = listOf("ja", "en"),
    platforms: List<String> = listOf("win", "and"),
    released: String? = "2005-08-02",
): VisualNovelMetadata = VisualNovelMetadata(
    vndbId = id,
    title = title,
    originalTitle = originalTitle,
    aliases = aliases,
    originalLanguage = "ja",
    released = released,
    languages = languages,
    platforms = platforms,
    developers = developers,
)

fun testPositiveEntry(
    metadata: VisualNovelMetadata = testMetadata(),
    savedAtMillis: Long = 1_700_000_000_000L,
): VndbCacheEntry = VndbCacheEntry(
    vndbId = metadata.vndbId,
    status = VndbCacheStatus.OK,
    savedAtMillis = savedAtMillis,
    metadata = metadata,
)

fun testNegativeEntry(
    vndbId: String = "v999999",
    savedAtMillis: Long = 1_700_000_000_000L,
): VndbCacheEntry = VndbCacheEntry(
    vndbId = vndbId,
    status = VndbCacheStatus.INVALID,
    savedAtMillis = savedAtMillis,
    metadata = null,
)

class FakeVndbProvider(
    var handler: suspend (String) -> VisualNovelMetadata = { testMetadata(it) },
) : VisualNovelMetadataProvider {
    override val id: String = "fake-vndb"
    override val displayName: String = "Fake VNDB"

    val calls: MutableList<String> = mutableListOf()

    override suspend fun fetch(vndbId: String): VisualNovelMetadata {
        calls += vndbId
        return handler(vndbId)
    }
}

class FakeVndbCache(entries: List<VndbCacheEntry> = emptyList()) : VndbCache {
    val entries: MutableMap<String, VndbCacheEntry> =
        entries.associateBy { it.vndbId }.toMutableMap()

    var readCount: Int = 0
    var writeCount: Int = 0
    var failWrites: Boolean = false

    override suspend fun read(vndbId: String): VndbCacheEntry? {
        readCount += 1
        return entries[vndbId]
    }

    override suspend fun write(entry: VndbCacheEntry): Boolean {
        writeCount += 1
        if (failWrites) return false
        entries[entry.vndbId] = entry
        return true
    }

    override suspend fun clear(vndbId: String) {
        entries.remove(vndbId)
    }
}

class RecordingJsonPoster(
    private val response: String,
) : HttpJsonPoster {
    var lastUrl: String? = null
    var lastBody: String? = null
    var calls: Int = 0

    override suspend fun postJson(url: String, body: String): String {
        calls += 1
        lastUrl = url
        lastBody = body
        return response
    }
}

const val SAMPLE_VNDB_RESPONSE: String = """
{
  "more": false,
  "results": [
    {
      "id": "v10",
      "title": "narcissu",
      "alttitle": null,
      "aliases": ["ナルキッソス", "ナルキ"],
      "olang": "ja",
      "released": "2005-08-02",
      "languages": ["ja", "en"],
      "platforms": ["win", "and"],
      "developers": [{"id": "p11", "name": "Stage-nana"}, {"id": "p104", "name": "Regista Co.,Ltd."}],
      "description": "ignored for M2"
    }
  ]
}
"""
