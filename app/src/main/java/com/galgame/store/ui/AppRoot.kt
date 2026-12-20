package com.galgame.store.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.galgame.store.data.AndroidSourceLinkLauncher
import com.galgame.store.data.SourceLinkResult
import com.galgame.store.data.appearance.ThemePreference
import com.galgame.store.data.cloud.AndroidCloudShareLauncher
import com.galgame.store.data.cloud.CloudActionResult
import com.galgame.store.data.cloud.YunXMissingReason
import com.galgame.store.data.cloud.YunXLinks
import com.galgame.store.data.repository.RuleChannel
import com.galgame.store.ui.screens.AboutScreen
import com.galgame.store.ui.screens.AppearanceScreen
import com.galgame.store.ui.screens.DetailScreen
import com.galgame.store.ui.screens.DownloadsScreen
import com.galgame.store.ui.screens.ExpressiveShowcaseScreen
import com.galgame.store.ui.screens.FavoritesScreen
import com.galgame.store.ui.screens.HomeScreen
import com.galgame.store.ui.screens.MatcherScreen
import com.galgame.store.ui.screens.RepositoryScreen
import com.galgame.store.ui.screens.RulesScreen
import com.galgame.store.ui.screens.SettingsScreen
import com.galgame.store.ui.theme.GalgameStoreTheme
import kotlinx.coroutines.launch

/** 路由常量。 */
object Routes {
    const val Home = "home"
    const val Favorites = "favorites"
    const val Downloads = "downloads"
    const val Settings = "settings"
    const val About = "about"
    const val Rules = "rules"
    const val Matcher = "matcher"
    const val Appearance = "appearance"
    const val Expressive = "expressive"
    const val RepositoryPattern = "repository/{channel}"
    const val DetailPattern = "detail/{gameId}"

    fun detail(gameId: String): String = "detail/" + gameId
    fun repository(channel: RuleChannel): String = "repository/" + channel.directoryName
}

private data class TabItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val tabs = listOf(
    TabItem(Routes.Home, "发现", Icons.Filled.Home),
    TabItem(Routes.Favorites, "收藏", Icons.Filled.Favorite),
    TabItem(Routes.Downloads, "下载", Icons.Filled.KeyboardArrowDown),
    TabItem(Routes.Settings, "设置", Icons.Filled.Settings),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GalgameStoreApp() {
    val viewModel: GalgameViewModel = viewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val appearance = state.appearance
    val darkTheme = when (appearance.themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }

    GalgameStoreTheme(
        darkTheme = darkTheme,
        dynamicColor = appearance.dynamicColor,
        palette = appearance.palette,
        springMotion = appearance.springMotion,
    ) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val sourceLinkLauncher = remember(context) { AndroidSourceLinkLauncher(context) }
    val cloudLauncher = remember(context) { AndroidCloudShareLauncher(context) }
    var yunxInstallPrompt by remember { mutableStateOf<CloudActionResult.MissingYunX?>(null) }
    /** MissingYunX 时暂存的「链接 + 提取码」文本，供用户在云析里手动粘贴。 */
    var pendingCloudCopy by remember { mutableStateOf<String?>(null) }
    val showBottomBar = tabs.any { it.route == currentRoute }

    fun showMessage(message: String) {
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    fun openPage(url: String, label: String) {
        when (val result = sourceLinkLauncher.open(url)) {
            SourceLinkResult.Opened -> showMessage(label)
            is SourceLinkResult.Rejected -> showMessage(result.message)
            is SourceLinkResult.Failed -> showMessage(result.message)
        }
    }

    fun handleCloudResult(result: CloudActionResult) {
        when (result) {
            is CloudActionResult.Launched -> showMessage(result.message)
            is CloudActionResult.ChooserOpened -> showMessage(result.message)
            is CloudActionResult.MissingYunX -> yunxInstallPrompt = result
            is CloudActionResult.Failed -> showMessage(result.message)
        }
    }

    fun openWithYunX(url: String, code: String?) {
        val result = cloudLauncher.openWithYunX(url, code)
        if (result is CloudActionResult.MissingYunX) {
            pendingCloudCopy = YunXLinks.shareText(url, code)
        }
        handleCloudResult(result)
    }

    val notice = state.notice
    LaunchedEffect(notice?.id) {
        if (notice != null) {
            snackbarHostState.showSnackbar(notice.message)
            viewModel.onNoticeShown(notice.id)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            AnimatedVisibility(
                visible = showBottomBar,
                enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = 400f)) { it / 2 } +
                    fadeIn(spring(dampingRatio = 1f, stiffness = 400f)),
                exit = slideOutVertically(spring(dampingRatio = 0.9f, stiffness = 400f)) { it / 2 } +
                    fadeOut(spring(dampingRatio = 1f, stiffness = 400f)),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 0.dp,
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    ShortNavigationBar(
                        containerColor = Color.Transparent,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    ) {
                        tabs.forEach { tab ->
                            ShortNavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    if (currentRoute != tab.route) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        navController.navigate(tab.route) {
                                            popUpTo(Routes.Home) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.Home,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            enterTransition = {
                fadeIn(spring(dampingRatio = 1f, stiffness = 400f)) +
                    slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = 400f)) { it / 12 }
            },
            exitTransition = {
                fadeOut(spring(dampingRatio = 1f, stiffness = 400f)) +
                    slideOutHorizontally(spring(dampingRatio = 0.9f, stiffness = 400f)) { -it / 16 }
            },
            popEnterTransition = {
                fadeIn(spring(dampingRatio = 1f, stiffness = 400f)) +
                    slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = 400f)) { -it / 12 }
            },
            popExitTransition = {
                fadeOut(spring(dampingRatio = 1f, stiffness = 400f)) +
                    slideOutHorizontally(spring(dampingRatio = 0.9f, stiffness = 400f)) { it / 16 }
            },
        ) {
            composable(Routes.Home) {
                HomeScreen(
                    state = state,
                    onKeywordChange = viewModel::onKeywordChange,
                    onGameClick = { gameId -> navController.navigate(Routes.detail(gameId)) },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onRetrySearch = viewModel::onRetrySearch,
                    onOpenMatcher = { navController.navigate(Routes.Matcher) },
                )
            }
            composable(Routes.Favorites) {
                FavoritesScreen(
                    state = state,
                    onGameClick = { gameId -> navController.navigate(Routes.detail(gameId)) },
                    onToggleFavorite = viewModel::toggleFavorite,
                )
            }
            composable(Routes.Downloads) {
                DownloadsScreen(
                    downloads = state.downloads,
                    onCancel = viewModel::cancelDownload,
                    onRetry = viewModel::retryDownload,
                    onOpen = viewModel::openDownloaded,
                )
            }
            composable(Routes.Settings) {
                SettingsScreen(
                    state = state,
                    onOpenAppearance = { navController.navigate(Routes.Appearance) },
                    onOpenRules = { navController.navigate(Routes.Rules) },
                    onOpenAbout = { navController.navigate(Routes.About) },
                    onOpenMatcher = { navController.navigate(Routes.Matcher) },
                    onContentModeChange = viewModel::onContentModeChange,
                    onToggleShowMetadataOnly = viewModel::onToggleShowMetadataOnly,
                    onToggleTranslation = viewModel::onToggleTranslation,
                    onDownloadTranslationModel = viewModel::onDownloadTranslationModel,
                )
            }
            composable(Routes.Appearance) {
                AppearanceScreen(
                    appearance = state.appearance,
                    darkTheme = darkTheme,
                    onBack = { navController.popBackStack() },
                    onThemePreferenceChange = viewModel::onThemePreferenceChange,
                    onPaletteChange = viewModel::onPaletteChange,
                    onDynamicColorChange = viewModel::onDynamicColorChange,
                    onSpringMotionChange = viewModel::onSpringMotionChange,
                    onOpenExpressive = { navController.navigate(Routes.Expressive) },
                )
            }
            composable(Routes.Expressive) {
                ExpressiveShowcaseScreen(
                    appearance = state.appearance,
                    darkTheme = darkTheme,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(Routes.Matcher) {
                MatcherScreen(
                    matches = state.matcherMatches,
                    stats = state.matcherStats,
                    running = state.matcherRunning,
                    onBack = { navController.popBackStack() },
                    onConfirm = viewModel::onConfirmMatch,
                    onReject = viewModel::onRejectMatch,
                    onRematch = viewModel::onRematch,
                )
            }
            composable(Routes.About) {
                AboutScreen(state = state, onBack = { navController.popBackStack() })
            }
            composable(Routes.Rules) {
                RulesScreen(
                    rules = state.rules,
                    loading = state.rulesLoading,
                    statuses = state.ruleStatus,
                    onBack = { navController.popBackStack() },
                    onToggle = viewModel::onToggleRule,
                    onImport = viewModel::onImportRules,
                    onExport = viewModel::onExportRules,
                    onValidate = viewModel::onValidateRules,
                    onOpenRepository = { channel -> navController.navigate(Routes.repository(channel)) },
                )
            }
            composable(
                route = Routes.RepositoryPattern,
                arguments = listOf(navArgument("channel") { type = NavType.StringType }),
            ) { entry ->
                val channel = RuleChannel.entries.firstOrNull {
                    it.directoryName == entry.arguments?.getString("channel")
                } ?: RuleChannel.DOWNLOAD
                LaunchedEffect(channel) { viewModel.onOpenRepository(channel) }
                RepositoryScreen(
                    state = state.repository,
                    onBack = { navController.popBackStack() },
                    onCheck = viewModel::onCheckRepository,
                    onInstall = viewModel::onInstallRepositoryEntry,
                    onUninstall = viewModel::onUninstallRepositoryRule,
                    onSetUrl = viewModel::onSetRepositoryUrl,
                )
            }
            composable(
                route = Routes.DetailPattern,
                arguments = listOf(navArgument("gameId") { type = NavType.StringType }),
            ) { entry ->
                val gameId = entry.arguments?.getString("gameId").orEmpty()
                val game = state.gameById(gameId)
                LaunchedEffect(gameId, game?.vndbId) {
                    viewModel.onDetailOpened(gameId)
                }
                DetailScreen(
                    game = game,
                    isFavorite = state.favorites.contains(gameId),
                    downloadSummary = state.downloadSourcesFor(gameId),
                    downloads = state.downloads,
                    refreshing = state.resourcesRefreshing.contains(gameId),
                    vndb = state.vndbByGameId[gameId] ?: VndbUiState.Idle,
                    translation = state.translationByGameId[gameId] ?: TranslationUiState.Idle,
                    onBack = { navController.popBackStack() },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onOpenSourcePage = { url -> openPage(url, "已打开来源页") },
                    onOpenCloud = { url -> handleCloudResult(cloudLauncher.open(url)) },
                    onOpenWithYunX = { url, code -> openWithYunX(url, code) },
                    onCopy = { text -> handleCloudResult(cloudLauncher.copy(text)) },
                    onStartDownload = viewModel::startDownload,
                    onCancelDownload = viewModel::cancelDownload,
                    onRetryDownload = viewModel::retryDownload,
                    onOpenDownloaded = viewModel::openDownloaded,
                    onRetry = viewModel::onRetrySearch,
                    onRefreshSynopsis = { viewModel.onRetryVndb(gameId) },
                    onRetryTranslation = { viewModel.onRetryTranslation(gameId) },
                )
            }
        }
    }

    yunxInstallPrompt?.let { missing ->
        val installed = missing.installed
        val noEntry = missing.reason == YunXMissingReason.NO_EXTERNAL_ENTRY
        AlertDialog(
            onDismissRequest = { yunxInstallPrompt = null },
            title = { Text(if (noEntry) "云析无法接收" else "未安装云析") },
            text = {
                Text(
                    if (noEntry) {
                        "当前云析版本没有对外接收入口，请更新云析，或复制链接手动粘贴。"
                    } else {
                        "网盘链接需要云析解析，安装后重试即可。"
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    yunxInstallPrompt = null
                    pendingCloudCopy = null
                    openPage(missing.installUrl, "已打开云析发布页")
                }) { Text(if (installed) "前往更新" else "前往安装") }
            },
            dismissButton = {
                if (installed) {
                    TextButton(onClick = {
                        val text = pendingCloudCopy
                        yunxInstallPrompt = null
                        pendingCloudCopy = null
                        if (text != null) handleCloudResult(cloudLauncher.copy(text))
                    }) { Text("复制链接") }
                } else {
                    TextButton(onClick = {
                        yunxInstallPrompt = null
                        pendingCloudCopy = null
                    }) { Text("取消") }
                }
            },
        )
    }
    }
}
