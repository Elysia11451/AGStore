package com.galgame.store.ui

import android.app.Application
import android.os.Environment
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.galgame.store.BuildConfig
import com.galgame.store.data.FavoritesStore
import com.galgame.store.data.Game
import com.galgame.store.data.GameCatalog
import com.galgame.store.data.GameIndexValidator
import com.galgame.store.data.GameQuery
import com.galgame.store.data.IndexOrigin
import com.galgame.store.data.SourceRecord
import com.galgame.store.data.UrlConnectionTextFetcher
import com.galgame.store.data.appearance.AppearanceSettings
import com.galgame.store.data.appearance.AppearanceStore
import com.galgame.store.data.appearance.ColorPalette
import com.galgame.store.data.appearance.ThemePreference
import com.galgame.store.data.catalog.DiscoveredCatalogStore
import com.galgame.store.data.content.ContentMode
import com.galgame.store.data.content.ContentModeStore
import com.galgame.store.data.download.DownloadManager
import com.galgame.store.data.download.DownloadStart
import com.galgame.store.data.download.DownloadStatus
import com.galgame.store.data.download.DownloadTask
import com.galgame.store.data.download.DownloadTaskIds
import com.galgame.store.data.download.DownloadedFileOpener
import com.galgame.store.data.download.FileOpenResult
import com.galgame.store.data.download.HttpDownloadSource
import com.galgame.store.data.download.SharedPreferencesDownloadTaskStore
import com.galgame.store.data.kun.HttpKunApi
import com.galgame.store.data.kun.KunSourceProvider
import com.galgame.store.data.matcher.MatchRegistry
import com.galgame.store.data.matcher.MatchStatus
import com.galgame.store.data.matcher.MatcherState
import com.galgame.store.data.matcher.MatcherStats
import com.galgame.store.data.matcher.MatcherStore
import com.galgame.store.data.matcher.WorkMatcher
import com.galgame.store.data.matcher.WorkSourceMatch
import com.galgame.store.data.recommend.HomeFeed
import com.galgame.store.data.recommend.HomeFeedBuilder
import com.galgame.store.data.recommend.HomeFeedSettingsStore
import com.galgame.store.data.repository.InstalledPackage
import com.galgame.store.data.repository.PackageInstall
import com.galgame.store.data.repository.RepositoryCheck
import com.galgame.store.data.repository.RepositoryEntry
import com.galgame.store.data.repository.RuleChannel
import com.galgame.store.data.repository.RuleRepositoryManager
import com.galgame.store.data.repository.UrlConnectionRepositoryHttp
import com.galgame.store.data.resources.AndroidApkSources
import com.galgame.store.data.resources.DownloadSourceBuilder
import com.galgame.store.data.resources.DownloadSourceSummary
import com.galgame.store.data.resources.ResourceLoad
import com.galgame.store.data.resources.ResourceRecord
import com.galgame.store.data.resources.ResourceRepository
import com.galgame.store.data.rules.RuleInstallResult
import com.galgame.store.data.rules.SourceRule
import com.galgame.store.data.rules.SourceRuleFile
import com.galgame.store.data.rules.SourceRuleJson
import com.galgame.store.data.rules.SourceRuleStore
import com.galgame.store.data.rules.SourceRuleValidator
import com.galgame.store.data.rules.RuleValidation
import com.galgame.store.data.search.SearchMerge
import com.galgame.store.data.search.SearchUpdate
import com.galgame.store.data.search.SearchWork
import com.galgame.store.data.search.SourceRuleExecutor
import com.galgame.store.data.search.SourceSearchService
import com.galgame.store.data.search.SourceSearchState
import com.galgame.store.data.search.SourceSearchStatus
import com.galgame.store.data.search.SynopsisResolver
import com.galgame.store.data.search.UrlConnectionRuleHttpClient
import com.galgame.store.data.search.WorkSearchIndex
import com.galgame.store.data.sources.DownloadSourceKind
import com.galgame.store.data.sources.ProviderCapability
import com.galgame.store.data.sources.SourceVerification
import com.galgame.store.data.translate.BingEdgeBackend
import com.galgame.store.data.translate.GoogleGtxBackend
import com.galgame.store.data.translate.HybridSynopsisTranslator
import com.galgame.store.data.translate.MlKitModelManager
import com.galgame.store.data.translate.MlKitSynopsisTranslator
import com.galgame.store.data.translate.OnlineSynopsisTranslator
import com.galgame.store.data.translate.SynopsisTranslation
import com.galgame.store.data.translate.TranslationException
import com.galgame.store.data.translate.TranslationPolicy
import com.galgame.store.data.translate.TranslationRepository
import com.galgame.store.data.translate.TranslationSettingsStore
import com.galgame.store.data.translate.TranslationStore
import com.galgame.store.data.translate.UrlConnectionTranslateHttp
import com.galgame.store.data.vndb.FileVndbCache
import com.galgame.store.data.vndb.HttpVndbApi
import com.galgame.store.data.vndb.HttpVndbSearchApi
import com.galgame.store.data.vndb.UrlConnectionJsonPoster
import com.galgame.store.data.vndb.VndbId
import com.galgame.store.data.vndb.VndbLoad
import com.galgame.store.data.vndb.VndbMetadataRepository
import com.galgame.store.data.vndb.VndbProvider
import com.galgame.store.data.vndb.VisualNovelMetadata
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class UiNotice(val id: Long, val message: String)

data class SourceStats(
    val downloadSources: Int = 0,
    val resourceSites: Int = 0,
    val officialSites: Int = 0,
    val metadataSources: Int = 0,
) {
    companion object {
        fun from(rules: List<SourceRule>): SourceStats {
            val usable = rules.filter { it.enabled && it.verification != SourceVerification.SUSPENDED }
            val downloads = usable.filter { ProviderCapability.DOWNLOAD in it.capabilities }
            return SourceStats(
                downloadSources = downloads.size,
                resourceSites = downloads.count { it.sourceKind == DownloadSourceKind.RESOURCE_SITE },
                officialSites = downloads.count { it.sourceKind == DownloadSourceKind.OFFICIAL_SITE },
                metadataSources = usable.count { ProviderCapability.METADATA in it.capabilities },
            )
        }
    }
}

data class SearchPerf(
    val localMillis: Long = 0L,
    val firstSourceMillis: Long? = null,
    val totalMillis: Long = 0L,
    val sourceCount: Int = 0,
    val localHits: Int = 0,
)

data class RepositoryUiState(
    val channel: RuleChannel = RuleChannel.DOWNLOAD,
    val loading: Boolean = false,
    val repositoryName: String = "",
    val fromBuiltIn: Boolean = true,
    val indexUrl: String = "",
    val entries: List<RepositoryEntry> = emptyList(),
    val installed: List<InstalledPackage> = emptyList(),
    val message: String? = null,
)

data class GameListUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val disclaimer: String = "",
    val games: List<Game> = emptyList(),
    val genres: List<String> = listOf(GameCatalog.ALL_GENRES),
    val keyword: String = "",
    val selectedGenre: String = GameCatalog.ALL_GENRES,
    val favorites: Set<String> = emptySet(),
    val origin: IndexOrigin? = null,
    val refreshing: Boolean = false,
    val lastUpdatedAtMillis: Long? = null,
    val indexUpdatedAt: String = "",
    val isDemoData: Boolean = true,
    val lastRefreshMessage: String? = null,
    val lastRefreshIssue: RefreshIssue = RefreshIssue.NONE,
    val remoteConfigured: Boolean = false,
    val remoteConfigProblem: String? = null,
    val notice: UiNotice? = null,
    val sources: List<SourceRecord> = emptyList(),
    val contentMode: ContentMode = ContentMode.SFW,
    val resourcesByGameId: Map<String, ResourceUiState> = emptyMap(),
    val downloads: Map<String, DownloadTask> = emptyMap(),
    val vndbByGameId: Map<String, VndbUiState> = emptyMap(),
    val discovered: DiscoveredSearchUiState = DiscoveredSearchUiState(),
    val rules: List<SourceRule> = emptyList(),
    val rulesLoading: Boolean = true,
    val rulesMessage: String? = null,
    val ruleStatus: Map<String, String> = emptyMap(),
    val discoveredGames: Map<String, Game> = emptyMap(),
    val discoveredResources: Map<String, List<ResourceRecord>> = emptyMap(),
    val discoveredWorks: Map<String, SearchWork> = emptyMap(),
    val catalogLoaded: Boolean = false,
    val resourcesRefreshing: Set<String> = emptySet(),
    val showMetadataOnly: Boolean = false,
    val matcherMatches: List<WorkSourceMatch> = emptyList(),
    val matcherStats: MatcherStats = MatcherStats(),
    val matcherRunning: Boolean = false,
    val matchRegistry: MatchRegistry = MatchRegistry.EMPTY,
    val homeFeed: HomeFeed = HomeFeed(),
    val searchPerf: SearchPerf? = null,
    val translationByGameId: Map<String, TranslationUiState> = emptyMap(),
    val translationEnabled: Boolean = true,
    val translationModelReady: Boolean = false,
    val translationModelBusy: Boolean = false,
    val translationMessage: String? = null,
    val repository: RepositoryUiState = RepositoryUiState(),
    val appearance: AppearanceSettings = AppearanceSettings(),
) {
    fun matchFor(work: SearchWork): WorkSourceMatch? = matchRegistry.forWork(work)

    fun matchForGame(gameId: String): WorkSourceMatch? =
        discoveredWorks[gameId]?.let { matchRegistry.forWork(it) } ?: matchRegistry.forWorkId(gameId)

    val sourceStats: SourceStats get() = SourceStats.from(rules)

    fun downloadSourcesFor(gameId: String): DownloadSourceSummary =
        DownloadSourceBuilder.build(resourcesByGameId[gameId]?.visibleRecords(contentMode).orEmpty())

    val matchedSourceCount: Int
        get() = sources.count { !it.workId.isNullOrBlank() }

    val unmatchedSourceCount: Int
        get() = sources.count { it.workId.isNullOrBlank() }

    val vndbLinkedGameCount: Int
        get() = (games + discoveredGames.values).distinctBy { it.id }
            .count { !it.vndbId.isNullOrBlank() }

    val visibleGames: List<Game>
        get() = GameCatalog.search(
            games = games,
            query = GameQuery(keyword = keyword, genre = selectedGenre),
            favoriteIds = favorites,
        ).filter { contentMode.includes(GameIndexValidator.isAdult(it)) }

    val favoriteGames: List<Game>
        get() = (games + discoveredGames.values)
            .distinctBy { it.id }
            .filter {
                favorites.contains(it.id) && contentMode.includes(GameIndexValidator.isAdult(it))
            }

    fun gameById(gameId: String): Game? =
        games.firstOrNull { it.id == gameId } ?: discoveredGames[gameId]

    fun resourcesFor(gameId: String): List<ResourceRecord> =
        resourcesByGameId[gameId]?.visibleRecords(contentMode).orEmpty()

    fun downloadFor(resource: ResourceRecord): DownloadTask? {
        val url = resource.directDownloadUrl ?: return null
        return downloads[DownloadTaskIds.of(resource.workId, resource.id, url)]
    }

    val originLabel: String
        get() = origin?.displayName ?: "作品目录"

    val homeSubtitle: String
        get() = when {
            loading -> "正在整理书架…"
            discoveredWorks.isEmpty() -> "发现下一部想读的故事"
            homeFeed.recommendations.isNotEmpty() ->
                "为你挑选了 " + homeFeed.recommendations.size + " 部可以获取的作品"
            else -> "已收录 " + discoveredWorks.size + " 部作品"
        }
}

class GalgameViewModel(application: Application) : AndroidViewModel(application) {

    private val favoritesStore = FavoritesStore(application)

    private val catalogStore = DiscoveredCatalogStore(File(application.filesDir, "r6-catalog/works.json"))

    private val matcherStore = MatcherStore(File(application.filesDir, "r6-catalog/matcher.json"))

    private val workMatcher = WorkMatcher(vndb = HttpVndbSearchApi(UrlConnectionJsonPoster()))

    private val homeFeedSettings = HomeFeedSettingsStore(application)

    private var matcherJob: Job? = null

    private val vndbRepository = VndbMetadataRepository(
        provider = VndbProvider(HttpVndbApi(UrlConnectionJsonPoster())),
        cache = FileVndbCache(File(application.filesDir, VNDB_CACHE_DIR)),
    )

    private val contentModeStore = ContentModeStore(application)

    private val resourceRepository = ResourceRepository(AndroidApkSources.providers(UrlConnectionTextFetcher()))

    private val downloadManager = DownloadManager(
        downloadsDir = application.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(application.filesDir, DOWNLOAD_DIR),
        store = SharedPreferencesDownloadTaskStore(application),
        source = HttpDownloadSource(),
    )

    private val fileOpener = DownloadedFileOpener(application)

    private val repositoryManager = RuleRepositoryManager(
        stateFile = File(application.filesDir, "r6-repo/state.json"),
        installedDir = File(application.filesDir, "r6-repo"),
        assetReader = { path ->
            runCatching {
                application.assets.open(path).bufferedReader().use { it.readText() }
            }.getOrNull()
        },
        http = UrlConnectionRepositoryHttp(),
        appVersionCode = BuildConfig.VERSION_CODE,
    )

    private val ruleStore = SourceRuleStore(
        readBuiltIn = {
            application.assets.open(SourceRuleStore.ASSET_NAME).bufferedReader().use { it.readText() }
        },
        prefs = application.getSharedPreferences("r6_source_rules", android.content.Context.MODE_PRIVATE),
        installedRules = { repositoryManager.installedRules() },
    )

    private val ruleHttpClient = UrlConnectionRuleHttpClient()

    private val searchService = SourceSearchService(SourceRuleExecutor(ruleHttpClient))

    private val kunProvider = KunSourceProvider(HttpKunApi(ruleHttpClient))

    private val searchIndex = WorkSearchIndex()

    private val translationSettings = TranslationSettingsStore(application)

    private val appearanceStore = AppearanceStore(application)

    private val translationHttp = UrlConnectionTranslateHttp()

    private val mlKitModels = MlKitModelManager(
        requireWifiProvider = { translationSettings.preferOffline.value },
    )

    private val translationRepository = TranslationRepository(
        store = TranslationStore(File(application.filesDir, "r6-catalog/translations.json")),
        engine = HybridSynopsisTranslator(
            offline = MlKitSynopsisTranslator(mlKitModels),
            online = OnlineSynopsisTranslator(
                listOf(BingEdgeBackend(translationHttp), GoogleGtxBackend(translationHttp)),
            ),
            preferOffline = { translationSettings.preferOffline.value },
        ),
    )

    private var searchJob: Job? = null

    private var rulesLoaded = false

    private val vndbJobs = mutableMapOf<String, Job>()

    private val resourceRefreshJobs = mutableMapOf<String, Job>()

    private val translationJobs = mutableMapOf<String, Job>()

    private var noticeSequence = 0L

    private var catalogRevision = 0L

    private val _state = MutableStateFlow(
        GameListUiState(
            contentMode = contentModeStore.mode.value,
            appearance = appearanceStore.settings.value,
            games = emptyList(),
            genres = listOf(GameCatalog.ALL_GENRES),
            isDemoData = false,
        ),
    )
    val state: StateFlow<GameListUiState> = _state.asStateFlow()

    init {
        bootstrapCatalog()
        loadRules()
        viewModelScope.launch {
            favoritesStore.favorites.collect { ids -> _state.update { it.copy(favorites = ids) } }
        }
        viewModelScope.launch {
            contentModeStore.mode.collect { mode -> _state.update { it.copy(contentMode = mode) } }
        }
        viewModelScope.launch {
            homeFeedSettings.showMetadataOnly.collect { show ->
                _state.update { current ->
                    current.copy(
                        showMetadataOnly = show,
                        homeFeed = HomeFeedBuilder.build(
                            current.discoveredWorks.values.toList(),
                            current.matcherMatches,
                            show,
                        ),
                    )
                }
            }
        }
        viewModelScope.launch {
            downloadManager.tasks.collect { tasks -> _state.update { it.copy(downloads = tasks) } }
        }
        viewModelScope.launch {
            translationSettings.enabled.collect { enabled ->
                _state.update { it.copy(translationEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            appearanceStore.settings.collect { appearance ->
                _state.update { it.copy(appearance = appearance) }
            }
        }
        refreshTranslationModelState()
    }

    fun onThemePreferenceChange(preference: ThemePreference) {
        appearanceStore.setThemePreference(preference)
    }

    fun onDynamicColorChange(enabled: Boolean) {
        appearanceStore.setDynamicColor(enabled)
    }

    /** 选择 2021/2025 调色时自动关闭壁纸动态取色，否则选择不会生效。 */
    fun onPaletteChange(palette: ColorPalette) {
        appearanceStore.setDynamicColor(false)
        appearanceStore.setPalette(palette)
    }

    fun onSpringMotionChange(enabled: Boolean) {
        appearanceStore.setSpringMotion(enabled)
    }

    private fun bootstrapCatalog() {
        viewModelScope.launch {
            val matchesLoaded = withContext(Dispatchers.IO) { matcherStore.load() }
            val worksLoaded = withContext(Dispatchers.IO) { catalogStore.load() }
            val knownIds = knownIdsOf(worksLoaded)
            val offline = withContext(Dispatchers.Default) {
                workMatcher.match(worksLoaded, matchesLoaded, network = false, incremental = true)
            }
            val merged = SearchMerge.merge(offline.works, knownIds)
            val matches = reconcileMatches(merged, offline.state.matches)
            withContext(Dispatchers.IO) {
                catalogStore.save(merged)
                matcherStore.save(offline.state.copy(matches = matches))
            }
            searchIndex.rebuild(merged)
            val games = merged.associate { work -> work.id to work.toGame() }
            val resources = merged.associate { work -> work.id to work.resources }
            catalogRevision += 1
            _state.update { current ->
                current.copy(
                    loading = false,
                    catalogLoaded = true,
                    error = null,
                    games = emptyList(),
                    genres = listOf(GameCatalog.ALL_GENRES),
                    selectedGenre = GameCatalog.ALL_GENRES,
                    isDemoData = false,
                    discoveredWorks = merged.associateBy { it.id },
                    discoveredGames = games,
                    discoveredResources = resources,
                    matcherMatches = matches,
                    matcherStats = offline.stats,
                    matchRegistry = MatchRegistry.of(matches),
                    homeFeed = HomeFeedBuilder.build(merged, matches, current.showMetadataOnly),
                )
            }
            scheduleMatcherNetworkPass()
        }
    }

    fun onRefresh() {
        val query = _state.value.keyword.trim()
        if (query.length >= 2) {
            onRetrySearch()
        } else {
            _state.update {
                it.copy(notice = newNotice("首页只展示身份已确认且有可用资源的作品；输入作品名即可搜索。"))
            }
        }
    }

    private fun newNotice(message: String): UiNotice {
        noticeSequence += 1
        return UiNotice(id = noticeSequence, message = message)
    }

    fun onNoticeShown(noticeId: Long) {
        _state.update { if (it.notice?.id == noticeId) it.copy(notice = null) else it }
    }

    fun onKeywordChange(keyword: String) {
        _state.update { it.copy(keyword = keyword) }
        scheduleSearch(keyword)
    }

    private fun scheduleSearch(keyword: String) {
        searchJob?.cancel()
        matcherJob?.cancel()
        val query = keyword.trim()
        if (query.length < 2) {
            _state.update { it.copy(discovered = DiscoveredSearchUiState()) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(300)
            if (_state.value.keyword.trim() != query) return@launch
            runSearch(query)
        }
    }

    fun onRetrySearch() {
        val query = _state.value.keyword.trim()
        if (query.length >= 2) {
            searchJob?.cancel()
            searchService.invalidate()
            searchJob = viewModelScope.launch { runSearch(query) }
        }
    }

    private suspend fun runSearch(query: String) {
        if (!rulesLoaded) loadRulesInternal()
        val startedAt = SystemClock.elapsedRealtime()
        val localHits = searchIndex.query(query)
        val localWorks = localHits.map { it.work }
        val localMillis = SystemClock.elapsedRealtime() - startedAt
        _state.update {
            it.copy(
                discovered = DiscoveredSearchUiState(
                    query = query,
                    loading = true,
                    works = localWorks,
                    searched = true,
                    localOnly = true,
                ),
            )
        }

        val resultKeys = HashSet<String>()
        localHits.forEach { hit -> SearchMerge.identityKeys(hit.work).forEach(resultKeys::add) }
        localWorks.forEach { work -> resultKeys += work.id }
        val statuses = LinkedHashMap<String, SourceSearchStatus>()
        var firstSourceMillis: Long? = null
        var catalog = _state.value.discoveredWorks.values.toList()

        try {
            searchService.searchStream(query, _state.value.rules).collect { update ->
                when (update) {
                    is SearchUpdate.Source -> {
                        if (firstSourceMillis == null) {
                            firstSourceMillis = SystemClock.elapsedRealtime() - startedAt
                        }
                        statuses[update.execution.status.ruleId] = update.execution.status
                        update.execution.works.forEach { work ->
                            SearchMerge.identityKeys(work).forEach(resultKeys::add)
                            resultKeys += work.id
                        }
                        val prior = catalog
                        val processed = withContext(Dispatchers.Default) {
                            val mergedBeforeMatch = SearchMerge.merge(prior + update.execution.works, knownIdsOf(prior))
                            val matched = workMatcher.match(
                                works = mergedBeforeMatch,
                                existing = currentMatcherState(),
                                network = false,
                                incremental = true,
                                providerVersions = providerVersions(),
                            )
                            val reconciled = reconcileMatches(matched.works, matched.state.matches)
                            val mergedWorks = SearchMerge.merge(matched.works, knownIdsOf(matched.works))
                            Triple(mergedWorks, reconciled, matched.stats)
                        }
                        catalog = processed.first
                        publishCatalog(catalog, processed.second, processed.third)
                        val display = displayResults(query, catalog, resultKeys)
                        val orderedStatuses = statuses.values.sortedBy { it.ruleId }
                        _state.update {
                            it.copy(
                                discovered = it.discovered.copy(
                                    loading = true,
                                    localOnly = false,
                                    works = display,
                                    statuses = orderedStatuses,
                                    partial = orderedStatuses.any { s -> s.state == SourceSearchState.FAILED } &&
                                        orderedStatuses.any { s -> s.state != SourceSearchState.FAILED },
                                ),
                            )
                        }
                    }

                    is SearchUpdate.Completed -> {
                        statuses.clear()
                        update.statuses.forEach { statuses[it.ruleId] = it }
                        _state.update {
                            it.copy(
                                discovered = it.discovered.copy(
                                    statuses = statuses.values.sortedBy { s -> s.ruleId },
                                    fromCache = update.fromCache,
                                ),
                            )
                        }
                    }
                }
            }
        } finally {
            val finalCatalog = catalog
            val finalMatches = _state.value.matcherMatches
            withContext(Dispatchers.IO) {
                catalogStore.save(finalCatalog)
                matcherStore.save(MatcherState(matches = finalMatches))
            }
        }

        val orderedStatuses = statuses.values.sortedBy { it.ruleId }
        val display = displayResults(query, catalog, resultKeys)
        val allFailed = orderedStatuses.isNotEmpty() &&
            orderedStatuses.all { it.state == SourceSearchState.FAILED }
        val message = when {
            allFailed -> "全部来源请求失败；本地索引结果仍然保留，可查看各来源错误后重试。"
            display.isEmpty() -> "本地与在线来源都没有找到匹配作品；可换关键词或检查来源规则。"
            orderedStatuses.any { it.state == SourceSearchState.FAILED } -> "部分来源失败；已返回的结果不受影响。"
            else -> null
        }
        catalogRevision += 1
        _state.update {
            it.copy(
                discovered = it.discovered.copy(
                    loading = false,
                    localOnly = false,
                    works = display,
                    statuses = orderedStatuses,
                    message = message,
                    allFailed = allFailed,
                    partial = orderedStatuses.any { s -> s.state == SourceSearchState.FAILED } &&
                        orderedStatuses.any { s -> s.state != SourceSearchState.FAILED },
                    searched = true,
                ),
                searchPerf = SearchPerf(
                    localMillis = localMillis,
                    firstSourceMillis = firstSourceMillis,
                    totalMillis = SystemClock.elapsedRealtime() - startedAt,
                    sourceCount = orderedStatuses.size,
                    localHits = localHits.size,
                ),
            )
        }
        scheduleMatcherNetworkPass()
    }

    private fun displayResults(
        query: String,
        catalog: List<SearchWork>,
        resultKeys: Set<String>,
    ): List<SearchWork> = displayResultsFor(
        query = query,
        catalog = catalog,
        resultKeys = resultKeys,
        contentMode = _state.value.contentMode,
        matchRegistry = _state.value.matchRegistry,
    )

    private fun displayResultsFor(
        query: String,
        catalog: List<SearchWork>,
        resultKeys: Set<String>,
        contentMode: ContentMode,
        matchRegistry: MatchRegistry,
    ): List<SearchWork> = catalog
        .filter { work -> work.matches(query) || SearchMerge.identityKeys(work).any { it in resultKeys } }
        .filter { contentMode.includes(it.isNsfw) }
        .distinctBy { it.id }
        .sortedWith(
            compareByDescending<SearchWork> { matchRegistry.confirmedFor(it) != null }
                .thenByDescending { work -> work.resources.count { it.isUsableDownloadEntry } }
                .thenBy { work -> work.title.lowercase(Locale.ROOT) },
        )

    private fun providerVersions(): Map<String, Int> =
        _state.value.rules.associate { it.id to it.version }

    private fun currentMatcherState(): MatcherState = MatcherState(
        updatedAtMillis = 0L,
        matches = _state.value.matcherMatches,
    )

    private fun knownIdsOf(works: Collection<SearchWork>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        works.sortedByDescending { it.resources.isNotEmpty() }.forEach { work ->
            SearchMerge.identityKeys(work).forEach { key -> result.putIfAbsent(key, work.id) }
        }
        return result
    }

    private fun reconcileMatches(
        works: List<SearchWork>,
        matches: List<WorkSourceMatch>,
    ): List<WorkSourceMatch> {
        val byVndb = works.filter { !it.vndbId.isNullOrBlank() }
            .associateBy { it.vndbId!!.lowercase(Locale.ROOT) }
        return matches.map { match ->
            val direct = works.firstOrNull { it.id == match.canonicalWorkId }
            val viaVndb = match.vndbId.takeIf { it.isNotBlank() }?.let { byVndb[it.lowercase(Locale.ROOT)] }
            val target = direct ?: viaVndb
            if (target != null) match.copy(canonicalWorkId = target.id) else match
        }
    }

    private fun publishCatalog(
        works: List<SearchWork>,
        matches: List<WorkSourceMatch>,
        stats: MatcherStats? = null,
    ) {
        searchIndex.sync(works)
        val registry = MatchRegistry.of(matches)
        val games = works.associate { work -> work.id to work.toGame() }
        val resources = works.associate { work -> work.id to work.resources }
        catalogRevision += 1
        _state.update { current ->
            current.copy(
                discoveredWorks = works.associateBy { it.id },
                discoveredGames = games,
                discoveredResources = resources,
                matcherMatches = matches,
                matcherStats = stats ?: current.matcherStats,
                matchRegistry = registry,
                homeFeed = HomeFeedBuilder.build(works, matches, current.showMetadataOnly),
                catalogLoaded = true,
            )
        }
    }

    private fun scheduleMatcherNetworkPass(force: Boolean = false) {
        if (matcherJob?.isActive == true) return
        val works = _state.value.discoveredWorks.values.toList()
        if (works.isEmpty()) return
        if (!force && _state.value.matcherStats.unmatched == 0 && _state.value.matcherStats.reviewRequired == 0 &&
            _state.value.matcherStats.providerWorks == 0
        ) return
        val revision = catalogRevision
        _state.update { it.copy(matcherRunning = true) }
        matcherJob = viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                workMatcher.match(
                    works = works,
                    existing = currentMatcherState(),
                    network = true,
                    incremental = true,
                    force = force,
                    providerVersions = providerVersions(),
                )
            }
            if (revision != catalogRevision && !force) {
                _state.update { it.copy(matcherRunning = false) }
                return@launch
            }
            val knownIds = knownIdsOf(works)
            val merged = SearchMerge.merge(result.works, knownIds)
            val matches = reconcileMatches(merged, result.state.matches)
            withContext(Dispatchers.IO) {
                catalogStore.save(merged)
                matcherStore.save(result.state.copy(matches = matches))
            }
            // 合并后 canonical id 可能变化；用合并前的展示键重新过滤当前查询，
            // 否则旧条目找不到新 id，重复结果会一直留在界面上。
            val displayedKeys = HashSet<String>()
            _state.value.discovered.works.forEach { work ->
                displayedKeys += SearchMerge.identityKeys(work)
                displayedKeys += work.id
            }
            publishCatalog(merged, matches, result.stats)
            _state.update { current ->
                current.copy(
                    matcherRunning = false,
                    discovered = current.discovered.copy(
                        works = displayResultsFor(
                            query = current.discovered.query,
                            catalog = merged,
                            resultKeys = displayedKeys,
                            contentMode = current.contentMode,
                            matchRegistry = current.matchRegistry,
                        ),
                    ),
                )
            }
        }
    }

    fun onToggleShowMetadataOnly(show: Boolean) {
        homeFeedSettings.setShowMetadataOnly(show)
        _state.update { current ->
            current.copy(
                showMetadataOnly = show,
                homeFeed = HomeFeedBuilder.build(
                    current.discoveredWorks.values.toList(),
                    current.matcherMatches,
                    show,
                ),
            )
        }
    }

    fun onRematch() {
        if (matcherJob?.isActive == true) {
            _state.update { it.copy(notice = newNotice("匹配器正在运行，请稍后再试。")) }
            return
        }
        _state.update { it.copy(notice = newNotice("正在按指纹增量重算匹配关系；人工确认/拒绝保持不变。")) }
        scheduleMatcherNetworkPass(force = true)
    }

    fun onConfirmMatch(matchId: String) {
        applyManualDecision(workMatcher.confirmMatch(matchId, currentMatcherState()), "已人工确认该匹配关系。")
    }

    fun onRejectMatch(matchId: String) {
        applyManualDecision(workMatcher.rejectMatch(matchId, currentMatcherState()), "已拒绝该候选关系。")
    }

    private fun applyManualDecision(decided: MatcherState, message: String) {
        val confirmed = decided.matches.filter { it.matchStatus.isConfirmed }
        val works = _state.value.discoveredWorks.values.map { work ->
            val match = confirmed.firstOrNull { it.canonicalWorkId == work.id }
            if (match != null && work.vndbId.isNullOrBlank()) work.copy(vndbId = match.vndbId) else work
        }
        val merged = SearchMerge.merge(works, knownIdsOf(works))
        val matches = reconcileMatches(merged, decided.matches)
        val matcherState = decided.copy(matches = matches, updatedAtMillis = System.currentTimeMillis())
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                catalogStore.save(merged)
                matcherStore.save(matcherState)
            }
            publishCatalog(merged, matches, statsOf(matches, _state.value.matcherStats.providerWorks))
            _state.update { it.copy(notice = newNotice(message)) }
        }
    }

    private fun statsOf(matches: List<WorkSourceMatch>, providerWorkCount: Int): MatcherStats = MatcherStats(
        providerWorks = providerWorkCount,
        autoConfirmed = matches.count { it.matchStatus == MatchStatus.AUTO_CONFIRMED },
        manualConfirmed = matches.count { it.matchStatus == MatchStatus.MANUAL_CONFIRMED },
        reviewRequired = matches.count { it.matchStatus == MatchStatus.REVIEW_REQUIRED },
        rejected = matches.count { it.matchStatus == MatchStatus.REJECTED },
        unmatched = matches.count { it.matchStatus == MatchStatus.UNMATCHED },
    )

    private fun loadRules() {
        viewModelScope.launch { loadRulesInternal() }
    }

    private suspend fun loadRulesInternal() {
        _state.update { it.copy(rulesLoading = true) }
        val loaded = ruleStore.load()
        rulesLoaded = true
        val persistedStatuses = loaded.file.rules.mapNotNull { rule ->
            ruleStore.lastStatus(rule.id)?.let { status -> rule.id to status }
        }.toMap()
        _state.update {
            it.copy(
                rules = loaded.file.rules,
                rulesLoading = false,
                ruleStatus = it.ruleStatus + persistedStatuses,
                rulesMessage = loaded.problems.takeIf { list -> list.isNotEmpty() }?.joinToString("；"),
            )
        }
    }

    fun onToggleRule(ruleId: String, enabled: Boolean) {
        ruleStore.setEnabled(ruleId, enabled)
        _state.update { current ->
            current.copy(rules = current.rules.map { rule ->
                if (rule.id == ruleId) rule.copy(enabled = enabled) else rule
            })
        }
        searchService.invalidate()
    }

    fun onImportRules(text: String): String {
        return when (val result = ruleStore.install(text)) {
            is RuleInstallResult.Rejected -> "导入失败：" + result.message
            is RuleInstallResult.Installed -> {
                searchService.invalidate()
                viewModelScope.launch { loadRulesInternal() }
                "已导入 " + result.file.rules.size + " 条规则；无效规则不会覆盖旧规则。"
            }
        }
    }

    fun onExportRules(): String {
        val file = SourceRuleFile(
            schemaVersion = 1,
            updatedAt = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date()),
            note = "AG Store 导出规则",
            rules = _state.value.rules,
        )
        return ruleStore.export(file)
    }

    fun onValidateRules(text: String): String {
        return runCatching { SourceRuleJson.decode(text) }.fold(
            onSuccess = { decoded ->
                when (val validation = SourceRuleValidator.validate(decoded)) {
                    is RuleValidation.Valid -> "规则有效：" + validation.file.rules.size + " 条。"
                    is RuleValidation.Invalid -> "规则无效：" + validation.message
                }
            },
            onFailure = { "规则 JSON 无法解析：" + (it.message ?: "格式错误") },
        )
    }

    fun onRuleMessageShown() {
        _state.update { it.copy(rulesMessage = null) }
    }

    fun onOpenRepository(channel: RuleChannel) {
        _state.update {
            it.copy(
                repository = RepositoryUiState(
                    channel = channel,
                    indexUrl = repositoryManager.repositoryUrl(channel),
                    installed = repositoryManager.installed(channel),
                ),
            )
        }
        onCheckRepository(channel)
    }

    fun onCheckRepository(channel: RuleChannel) {
        viewModelScope.launch {
            _state.update { it.copy(repository = it.repository.copy(channel = channel, loading = true, message = null)) }
            when (val result = repositoryManager.check(channel)) {
                is RepositoryCheck.Ready -> _state.update {
                    it.copy(
                        repository = it.repository.copy(
                            loading = false,
                            repositoryName = result.index.repository,
                            fromBuiltIn = result.fromBuiltIn,
                            indexUrl = repositoryManager.repositoryUrl(channel),
                            entries = result.entries,
                            installed = repositoryManager.installed(channel),
                            message = "已读取 " + result.entries.size + " 条规则（" + result.index.updatedAt + "）。",
                        ),
                    )
                }

                is RepositoryCheck.Failed -> _state.update {
                    it.copy(repository = it.repository.copy(loading = false, message = result.message))
                }
            }
        }
    }

    fun onInstallRepositoryEntry(channel: RuleChannel, id: String) {
        val entry = _state.value.repository.entries.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            _state.update { it.copy(repository = it.repository.copy(loading = true)) }
            when (val result = repositoryManager.install(channel, entry)) {
                is PackageInstall.Installed -> {
                    searchService.invalidate()
                    loadRulesInternal()
                    _state.update {
                        it.copy(
                            repository = it.repository.copy(
                                loading = false,
                                installed = repositoryManager.installed(channel),
                                message = "已安装 " + result.entry.name + " v" + result.entry.version +
                                    "；只应用声明式 JSON，不执行第三方代码。",
                            ),
                        )
                    }
                }

                is PackageInstall.Rejected -> _state.update {
                    it.copy(repository = it.repository.copy(loading = false, message = result.message))
                }
            }
        }
    }

    fun onUninstallRepositoryRule(channel: RuleChannel, id: String) {
        val ok = repositoryManager.uninstall(channel, id)
        if (ok) {
            searchService.invalidate()
            viewModelScope.launch { loadRulesInternal() }
        }
        _state.update {
            it.copy(
                repository = it.repository.copy(
                    installed = repositoryManager.installed(channel),
                    message = if (ok) "已卸载规则 " + id + "。" else "没有找到可卸载的规则包。",
                ),
            )
        }
    }

    fun onSetRepositoryUrl(channel: RuleChannel, url: String) {
        val problem = repositoryManager.setRepositoryUrl(channel, url)
        _state.update {
            it.copy(
                repository = it.repository.copy(
                    indexUrl = repositoryManager.repositoryUrl(channel),
                    message = problem ?: "仓库地址已保存；点「检查更新」读取索引。",
                ),
            )
        }
        if (problem == null) onCheckRepository(channel)
    }

    fun onGenreSelect(genre: String) {
        _state.update { it.copy(selectedGenre = genre) }
    }

    fun onContentModeChange(mode: ContentMode) {
        contentModeStore.set(mode)
        _state.update { it.copy(contentMode = mode) }
    }

    private fun loadResources(gameId: String, force: Boolean = false) {
        val existing = _state.value.resourcesByGameId[gameId]
        if (!force && existing != null && existing !is ResourceUiState.Idle) return
        if (existing is ResourceUiState.Loading) return
        setResourceState(gameId, ResourceUiState.Loading)
        viewModelScope.launch {
            val next = when (val load = resourceRepository.load(gameId)) {
                is ResourceLoad.Ready -> ResourceUiState.Ready(
                    records = load.records,
                    provider = load.provider,
                    providerId = load.providerId,
                    capturedAtMillis = load.capturedAtMillis,
                    note = load.note,
                    providerStatuses = load.providerStatuses,
                )

                is ResourceLoad.Empty -> ResourceUiState.Empty(load.message)
                is ResourceLoad.Unavailable -> ResourceUiState.Unavailable(load.message)
                is ResourceLoad.Failed -> ResourceUiState.Failed(load.message)
            }
            setResourceState(gameId, next)
        }
    }

    fun onRetryResources(gameId: String) {
        val game = gameById(gameId)
        if (game?.discovered == true) {
            val records = _state.value.discoveredResources[gameId].orEmpty()
            setResourceState(
                gameId,
                if (records.isEmpty()) {
                    ResourceUiState.Empty("该来源只提供作品资料，没有公开 Android 获取入口。")
                } else {
                    ResourceUiState.Ready(
                        records = records,
                        provider = "多来源发现",
                        providerId = "r6-discovered",
                        capturedAtMillis = null,
                        note = "来自本次多来源搜索；获取入口按直链 / 网盘 / 官方商店分开。",
                    )
                },
            )
            return
        }
        resourceRepository.invalidate(gameId)
        loadResources(gameId, force = true)
    }

    private fun setResourceState(gameId: String, state: ResourceUiState) {
        _state.update { current ->
            current.copy(resourcesByGameId = current.resourcesByGameId + (gameId to state))
        }
    }

    fun startDownload(resource: ResourceRecord) {
        val message = when (val result = downloadManager.enqueue(resource)) {
            is DownloadStart.Started -> "开始下载：" + result.task.fileName
            is DownloadStart.AlreadyRunning -> "下载已在进行中。"
            is DownloadStart.AlreadyCompleted -> "文件已下载，可直接打开。"
            is DownloadStart.Rejected -> result.message
        }
        _state.update { it.copy(notice = newNotice(message)) }
    }

    fun cancelDownload(taskId: String) {
        val ok = downloadManager.cancel(taskId)
        _state.update { it.copy(notice = newNotice(if (ok) "已取消下载。" else "任务已结束，无法取消。")) }
    }

    fun retryDownload(taskId: String) {
        val ok = downloadManager.retry(taskId)
        _state.update { it.copy(notice = newNotice(if (ok) "已重新开始下载。" else "当前任务无法重试。")) }
    }

    fun openDownloaded(taskId: String) {
        val task = downloadManager.task(taskId)
        if (task == null || task.status != DownloadStatus.COMPLETED) {
            _state.update { it.copy(notice = newNotice("下载尚未完成。")) }
            return
        }
        when (val result = fileOpener.open(task, downloadManager.fileFor(task))) {
            FileOpenResult.Opened -> Unit
            is FileOpenResult.Failed -> _state.update { it.copy(notice = newNotice(result.message)) }
        }
    }

    fun toggleFavorite(gameId: String) = favoritesStore.toggle(gameId)

    fun gameById(gameId: String): Game? = _state.value.gameById(gameId)

    fun onDetailOpened(gameId: String) {
        val game = gameById(gameId) ?: return
        if (game.discovered) {
            val records = _state.value.discoveredResources[gameId].orEmpty()
            setResourceState(
                gameId,
                if (records.isEmpty()) {
                    ResourceUiState.Empty("该来源只提供作品资料，没有公开 Android 获取入口。")
                } else {
                    ResourceUiState.Ready(
                        records = records,
                        provider = "多来源发现",
                        providerId = "r6-discovered",
                        capturedAtMillis = null,
                        note = "来自本次多来源搜索；直链、网盘与官方入口逐条标注。",
                    )
                },
            )
            val remoteVndb = game.vndbId
            if (!remoteVndb.isNullOrBlank() && VndbId.isValid(remoteVndb)) {
                if (_state.value.vndbByGameId[gameId] == null) {
                    loadVndb(gameId, remoteVndb, forceRefresh = false, stale = null, staleAtMillis = null)
                }
            } else {
                setVndbState(gameId, VndbUiState.NotLinked)
            }
            maybeTranslate(gameId)
            return
        }
        loadResources(gameId)
        val vndbId = game.vndbId
        if (vndbId.isNullOrBlank()) {
            setVndbState(gameId, VndbUiState.NotLinked)
            maybeTranslate(gameId)
            return
        }
        if (!VndbId.isValid(vndbId)) {
            setVndbState(gameId, VndbUiState.Invalid("本地目录中的 VNDB ID 格式无效，未发起请求。"))
            maybeTranslate(gameId)
            return
        }
        val existing = _state.value.vndbByGameId[gameId]
        if (existing != null && existing !is VndbUiState.Idle) {
            maybeTranslate(gameId)
            return
        }
        loadVndb(gameId, vndbId, forceRefresh = false, stale = null, staleAtMillis = null)
        maybeTranslate(gameId)
    }

    fun onRetryVndb(gameId: String) {
        val game = gameById(gameId) ?: return
        val vndbId = game.vndbId ?: return
        if (!VndbId.isValid(vndbId)) {
            setVndbState(gameId, VndbUiState.Invalid("本地目录中的 VNDB ID 格式无效，未发起请求。"))
            return
        }
        val current = _state.value.vndbByGameId[gameId]
        loadVndb(gameId, vndbId, forceRefresh = true, stale = current?.metadataOrNull, staleAtMillis = current?.savedAtMillisOrNull)
    }

    private fun loadVndb(
        gameId: String,
        vndbId: String,
        forceRefresh: Boolean,
        stale: VisualNovelMetadata?,
        staleAtMillis: Long?,
    ) {
        if (vndbJobs[gameId]?.isActive == true) return
        setVndbState(gameId, VndbUiState.Loading(stale, staleAtMillis))
        val job = viewModelScope.launch {
            val result = vndbRepository.load(vndbId, forceRefresh)
            val next = when (result) {
                is VndbLoad.Cached -> VndbUiState.Cached(result.metadata, result.savedAtMillis)
                is VndbLoad.Fresh -> VndbUiState.Fresh(result.metadata, result.savedAtMillis)
                is VndbLoad.Invalid -> VndbUiState.Invalid(result.message, result.checkedAtMillis)
                is VndbLoad.Failed -> VndbUiState.Failed(result.message, result.stale, result.staleSavedAtMillis)
            }
            setVndbState(gameId, next)
            val description = when (next) {
                is VndbUiState.Cached -> next.metadata.description
                is VndbUiState.Fresh -> next.metadata.description
                else -> null
            }
            adoptSynopsisFromVndb(gameId, description)
            maybeTranslate(gameId)
        }
        vndbJobs[gameId] = job
    }

    private fun adoptSynopsisFromVndb(gameId: String, description: String?) {
        val text = description?.trim().orEmpty()
        if (text.isEmpty()) return
        val work = _state.value.discoveredWorks[gameId] ?: return
        if (work.summary == text && work.summarySource?.equals(SynopsisResolver.VNDB, true) == true) return
        val updated = work.copy(summary = text, summarySource = SynopsisResolver.VNDB)
        val works = _state.value.discoveredWorks + (gameId to updated)
        searchIndex.sync(works.values)
        _state.update { current ->
            current.copy(
                discoveredWorks = works,
                discoveredGames = works.mapValues { (_, item) -> item.toGame() },
            )
        }
        viewModelScope.launch(Dispatchers.IO) { catalogStore.save(works.values.toList()) }
    }

    private fun setVndbState(gameId: String, state: VndbUiState) {
        _state.update { current ->
            current.copy(vndbByGameId = current.vndbByGameId + (gameId to state))
        }
    }

    private fun synopsisOf(gameId: String): String {
        val game = gameById(gameId) ?: return ""
        val meta = _state.value.vndbByGameId[gameId]?.metadataOrNull
        return SynopsisResolver.resolve(game.summary, game.summarySource, meta?.description).text
    }

    private fun maybeTranslate(gameId: String) {
        if (!translationSettings.enabled.value) {
            setTranslationState(gameId, TranslationUiState.NotNeeded)
            return
        }
        val text = synopsisOf(gameId)
        if (text.isBlank()) {
            setTranslationState(gameId, TranslationUiState.NotNeeded)
            return
        }
        if (!TranslationPolicy.needsTranslation(text)) {
            setTranslationState(gameId, TranslationUiState.NotNeeded)
            return
        }
        val cached = translationRepository.cached(text)
        if (cached != null) {
            setTranslationState(gameId, available(cached, fromCache = true))
            return
        }
        val existing = _state.value.translationByGameId[gameId]
        if (existing is TranslationUiState.Loading || existing is TranslationUiState.Available) return
        translationJobs[gameId]?.cancel()
        setTranslationState(gameId, TranslationUiState.Loading)
        translationJobs[gameId] = viewModelScope.launch {
            try {
                val game = gameById(gameId)
                val entry = translationRepository.translate(
                    source = text,
                    canonicalWorkId = gameId,
                    sourceProviderId = game?.summarySource.orEmpty(),
                    sourceLanguage = game?.languages?.firstOrNull(),
                )
                setTranslationState(gameId, available(entry, fromCache = false))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setTranslationState(
                    gameId,
                    TranslationUiState.Failed(
                        (e as? TranslationException)?.message ?: "翻译失败：" + (e.message ?: "未知错误"),
                    ),
                )
            }
        }
    }

    private fun available(entry: SynopsisTranslation, fromCache: Boolean): TranslationUiState.Available =
        TranslationUiState.Available(
            text = entry.translatedText,
            engine = entry.translationEngine,
            sourceLanguage = entry.sourceLanguage,
            targetLanguage = entry.targetLanguage,
            fromCache = fromCache,
        )

    private fun setTranslationState(gameId: String, state: TranslationUiState) {
        _state.update { current ->
            current.copy(translationByGameId = current.translationByGameId + (gameId to state))
        }
    }

    fun onRetryTranslation(gameId: String) {
        setTranslationState(gameId, TranslationUiState.Idle)
        maybeTranslate(gameId)
    }

    fun onToggleTranslation(enabled: Boolean) {
        translationSettings.setEnabled(enabled)
        _state.update { it.copy(translationEnabled = enabled) }
        if (!enabled) {
            _state.update { current ->
                current.copy(
                    translationByGameId = current.translationByGameId.mapValues { TranslationUiState.NotNeeded },
                )
            }
        }
    }

    fun onDownloadTranslationModel() {
        if (_state.value.translationModelBusy) return
        _state.update { it.copy(translationModelBusy = true, translationMessage = null) }
        viewModelScope.launch {
            val message = try {
                mlKitModels.ensureDownloaded(
                    TranslateLanguage.ENGLISH,
                    TranslateLanguage.JAPANESE,
                    TranslateLanguage.CHINESE,
                )
                "离线翻译模型已就绪；简介翻译优先在端上完成。"
            } catch (e: Exception) {
                "模型下载失败：" + (e.message ?: "未知错误") + "；仍可尝试在线翻译。"
            }
            val ready = runCatching { mlKitModels.isDownloaded(TranslateLanguage.CHINESE) }.getOrDefault(false)
            _state.update {
                it.copy(translationModelBusy = false, translationModelReady = ready, translationMessage = message)
            }
        }
    }

    private fun refreshTranslationModelState() {
        viewModelScope.launch {
            val ready = runCatching { mlKitModels.isDownloaded(TranslateLanguage.CHINESE) }.getOrDefault(false)
            _state.update { it.copy(translationModelReady = ready) }
        }
    }

    fun onDownloadPageOpened(gameId: String) {
        val work = _state.value.discoveredWorks[gameId] ?: return
        val kunWorkId = work.sourceExternalIds["鲲 Galgame"]?.takeIf { it.isNotBlank() } ?: return
        if (resourceRefreshJobs[gameId]?.isActive == true) return
        val rule = _state.value.rules.firstOrNull { it.id == "kun" && it.enabled } ?: return
        _state.update { it.copy(resourcesRefreshing = it.resourcesRefreshing + gameId) }
        resourceRefreshJobs[gameId] = viewModelScope.launch {
            val refreshed = runCatching {
                withContext(Dispatchers.IO) { kunProvider.refresh(rule, kunWorkId, work.resources) }
            }.getOrNull()
            if (refreshed != null) {
                val records = (work.resources.filter { it.effectiveSiteId != "kun" } + refreshed.resources)
                    .distinctBy { it.id }.map { it.copy(workId = gameId) }
                val updated = work.copy(resources = records)
                val works = _state.value.discoveredWorks + (gameId to updated)
                val knownIds = knownIdsOf(works.values)
                val beforeMatch = SearchMerge.merge(works.values.toList(), knownIds)
                val offline = withContext(Dispatchers.Default) {
                    workMatcher.match(beforeMatch, currentMatcherState(), network = false, incremental = true)
                }
                val merged = SearchMerge.merge(offline.works, knownIds)
                val matches = reconcileMatches(merged, offline.state.matches)
                withContext(Dispatchers.IO) {
                    catalogStore.save(merged)
                    matcherStore.save(offline.state.copy(matches = matches))
                }
                publishCatalog(merged, matches, offline.stats)
                val existing = _state.value.resourcesByGameId[gameId]
                val next = if (existing is ResourceUiState.Ready) {
                    existing.copy(records = records)
                } else {
                    ResourceUiState.Ready(
                        records = records,
                        provider = "多来源发现",
                        providerId = "r6-discovered",
                        capturedAtMillis = null,
                        note = "已按需补全鲲 Galgame 的网盘入口。",
                    )
                }
                _state.update {
                    it.copy(
                        resourcesByGameId = it.resourcesByGameId + (gameId to next),
                        resourcesRefreshing = it.resourcesRefreshing - gameId,
                    )
                }
            } else {
                _state.update { it.copy(resourcesRefreshing = it.resourcesRefreshing - gameId) }
            }
        }
    }

    private companion object {
        const val VNDB_CACHE_DIR = "vndb-cache"
        const val DOWNLOAD_DIR = "downloads"
    }
}
