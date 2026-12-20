package com.galgame.store.data

import java.io.IOException

/** 测试用游戏构造器：只填必备字段，其余走模型默认值。 */
fun testGame(
    id: String,
    title: String = "作品 " + id,
    ageRating: String = "全年龄（12+）",
    genres: List<String> = listOf("治愈"),
    downloads: List<DownloadEntry> = emptyList(),
    aliases: List<String> = emptyList(),
    vndbId: String? = null,
    coverAsset: String? = null,
    isDemo: Boolean = false,
): Game = Game(
    id = id,
    title = title,
    developer = "测试社",
    releaseYear = 2024,
    ageRating = ageRating,
    tagline = "tagline " + id,
    summary = "summary " + id,
    genres = genres,
    languages = listOf("简体中文"),
    downloads = downloads,
    aliases = aliases,
    vndbId = vndbId,
    coverAsset = coverAsset,
    isDemo = isDemo,
)

fun testIndex(
    vararg games: Game,
    sources: List<SourceRecord> = emptyList(),
    isDemoData: Boolean = false,
): GameIndex = GameIndex(
    schemaVersion = 1,
    updatedAt = "2026-10-26T00:00:00+08:00",
    isDemoData = isDemoData,
    disclaimer = "测试索引",
    games = games.toList(),
    sources = sources,
)

/** 测试用来源构造器：默认是「未匹配、未核验、地址用 example.com」的诚实记录。 */
fun testSource(
    id: String,
    workId: String? = null,
    pageTitle: String = "来源 " + id,
    site: SourceSite = SourceSite.TEST,
    siteName: String? = null,
    pageUrl: String = "https://example.com/source/" + id,
    vndbId: String? = null,
    availability: SourceAvailability = SourceAvailability.UNKNOWN,
    verificationBasis: VerificationBasis = VerificationBasis.UNVERIFIED,
    checkedAtMillis: Long? = null,
    matchMethod: MatchMethod = MatchMethod.NONE,
    matchConfidence: MatchConfidence = MatchConfidence.NONE,
    candidateWorkIds: List<String> = emptyList(),
    languages: List<String> = listOf("简体中文"),
    platforms: List<String> = listOf("Android"),
    versionLabel: String? = null,
    note: String? = null,
): SourceRecord = SourceRecord(
    id = id,
    site = site,
    siteName = siteName,
    pageUrl = pageUrl,
    pageTitle = pageTitle,
    workId = workId,
    vndbId = vndbId,
    languages = languages,
    platforms = platforms,
    versionLabel = versionLabel,
    availability = availability,
    verificationBasis = verificationBasis,
    checkedAtMillis = checkedAtMillis,
    note = note,
    matchMethod = matchMethod,
    matchConfidence = matchConfidence,
    candidateWorkIds = candidateWorkIds,
)

/** 内存缓存，用于模拟「有缓存 / 无缓存 / 写失败 / 缓存损坏」。 */
class FakeIndexCache(initial: CachedIndex? = null) : IndexCache {

    var stored: CachedIndex? = initial
    var writeCount: Int = 0
    var failWrites: Boolean = false

    override suspend fun read(): CachedIndex? = stored

    override suspend fun write(rawJson: String, savedAtMillis: Long): Boolean {
        writeCount += 1
        if (failWrites) return false
        stored = CachedIndex(rawJson = rawJson, savedAtMillis = savedAtMillis)
        return true
    }

    override suspend fun clear() {
        stored = null
    }
}

/** 记录请求次数并可控返回/抛错的假 HTTP 实现。 */
class RecordingFetcher(
    private val handler: suspend (String) -> String,
) : HttpTextFetcher {

    val calls = mutableListOf<String>()

    override suspend fun fetch(url: String): String {
        calls += url
        return handler(url)
    }
}

/** 固定返回同一份内置索引的假来源。 */
class StaticIndexSource(
    private val index: GameIndex,
    private val failure: Throwable? = null,
) : GameIndexSource {

    var loadCount: Int = 0

    override suspend fun load(): GameIndex {
        loadCount += 1
        failure?.let { throw it }
        return index
    }
}

fun testRepository(
    bundled: GameIndex = testIndex(testGame("bundled-1")),
    remoteUrl: String? = "https://example.com/index/games.json",
    fetcher: HttpTextFetcher = RecordingFetcher { throw IOException("测试不应发起请求") },
    cache: IndexCache = FakeIndexCache(),
    now: () -> Long = { FIXED_NOW },
): GameIndexRepository = GameIndexRepository(
    bundledSource = StaticIndexSource(bundled),
    remoteUrl = remoteUrl,
    fetcher = fetcher,
    cache = cache,
    now = now,
)

const val FIXED_NOW: Long = 1_700_000_000_000L
