package com.baimiao.reader.ui.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.baimiao.reader.ui.LocalIsOnline
import com.baimiao.reader.ui.components.OfflineBanner
import com.baimiao.reader.ui.screens.details.DetailsScreen
import com.baimiao.reader.ui.screens.details.DetailsViewModel
import com.baimiao.reader.ui.screens.downloads.DownloadsScreen
import com.baimiao.reader.ui.screens.downloads.DownloadsViewModel
import com.baimiao.reader.ui.screens.explore.ExploreScreen
import com.baimiao.reader.ui.screens.explore.ExploreViewModel
import com.baimiao.reader.ui.screens.history.HistoryScreen
import com.baimiao.reader.ui.screens.history.HistoryViewModel
import com.baimiao.reader.ui.screens.home.HomeScreen
import com.baimiao.reader.ui.screens.home.HomeViewModel
import com.baimiao.reader.ui.screens.library.LibraryScreen
import com.baimiao.reader.ui.screens.library.LibraryViewModel
import com.baimiao.reader.ui.screens.profile.ProfileScreen
import com.baimiao.reader.ui.screens.profile.ProfileViewModel
import com.baimiao.reader.ui.screens.reader.ReaderScreen
import com.baimiao.reader.ui.screens.reader.ReaderViewModel
import com.baimiao.reader.ui.screens.search.SearchResultsScreen
import com.baimiao.reader.ui.screens.search.SearchResultsViewModel
import com.baimiao.reader.ui.screens.settings.AboutScreen
import com.baimiao.reader.ui.screens.settings.PrivacyScreen
import com.baimiao.reader.ui.screens.settings.ReaderSettingsScreen
import com.baimiao.reader.ui.screens.settings.SettingsScreen
import com.baimiao.reader.ui.screens.settings.SettingsViewModel
import com.baimiao.reader.ui.screens.settings.SourceSpeedTestScreen
import com.baimiao.reader.ui.screens.settings.SourceSpeedTestViewModel
import com.baimiao.reader.ui.screens.settings.SourceViewModel
import com.baimiao.reader.ui.screens.settings.SourceInfoScreen
import com.baimiao.reader.ui.screens.settings.SyncConfigScreen
import com.baimiao.reader.ui.screens.settings.SyncConfigViewModel
import com.baimiao.reader.ui.screens.settings.SyncScreen
import com.baimiao.reader.ui.screens.settings.SyncViewModel
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme
import kotlin.math.roundToInt

@Composable
fun MainNavigation(
    viewModelFactory: BaimiaoViewModelFactory,
) {
    val navController = rememberNavController()
    // One in-memory session per top-level tab for the lifetime of this Activity: tab switches
    // reuse the same ViewModel instead of reloading. Content/scroll state is not persisted, so
    // process death/recreation starts from fresh ViewModels (only Activity-restorable requests
    // such as the Explore focus counter may be restored from Activity saved state).
    val sessionOwner = checkNotNull(LocalViewModelStoreOwner.current)
    val backStackEntry by navController.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route
    // NavHost resolves its destination after the first composition (including restoring a
    // non-top-level route after recreation/process restore). Treat null as unresolved, not HOME:
    // the bar starts hidden/offscreen (progress 0) and the first resolved route snaps to its
    // target without animating, so restore never flashes or animates the bar out.
    val showBottomBar = route in Destinations.topLevel
    var homeReselect by rememberSaveable { mutableStateOf(0) }
    var exploreReselect by rememberSaveable { mutableStateOf(0) }
    var libraryReselect by rememberSaveable { mutableStateOf(0) }
    var profileReselect by rememberSaveable { mutableStateOf(0) }
    val isOnline = LocalIsOnline.current
    // Every top-level page shares the same global banner/inset so their brand headers stay
    // aligned offline as well as online.
    val showGlobalOfflineBanner = !isOnline && route in Destinations.topLevel

    // A single progress value drives both the bar translation and the content viewport inset.
    // It is only read inside layout/graphicsLayer, so the NavHost is not recomposed per frame.
    val bottomBarProgress = remember { Animatable(0f) }
    var hasResolvedRoute by remember { mutableStateOf(false) }
    LaunchedEffect(route) {
        val resolvedRoute = route ?: return@LaunchedEffect
        val target = if (resolvedRoute in Destinations.topLevel) 1f else 0f
        if (!hasResolvedRoute) {
            hasResolvedRoute = true
            // First resolved destination (fresh HOME launch or restored deep route): snap to
            // target without running an entrance/exit animation.
            bottomBarProgress.snapTo(target)
        } else if (bottomBarProgress.value != target) {
            // Subsequent route changes animate from the current progress; a new route cancels
            // an in-flight animation and continues from wherever the bar currently is.
            bottomBarProgress.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = if (target == 1f) 180 else 160),
            )
        }
    }
    val density = LocalDensity.current
    val navigationBarBottom = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
    // Matches BaimiaoBottomBar: hairline + tab row + navigation bar bottom inset.
    val bottomBarHeightPx = with(density) {
        BaimiaoSpacing.bottomBar.roundToPx() +
            BaimiaoSpacing.hairline.roundToPx() +
            navigationBarBottom.roundToPx()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    val insetPx = (bottomBarHeightPx * bottomBarProgress.value)
                        .roundToInt()
                        .coerceIn(0, minOf(bottomBarHeightPx, constraints.maxHeight))
                    val viewportHeight = (constraints.maxHeight - insetPx).coerceAtLeast(0)
                    val placeable = measurable.measure(
                        constraints.copy(
                            minHeight = viewportHeight,
                            maxHeight = viewportHeight,
                        ),
                    )
                    layout(placeable.width, constraints.maxHeight) {
                        placeable.placeRelative(0, 0)
                    }
                },
        ) {
            if (showGlobalOfflineBanner) {
                OfflineBanner(
                    message = "当前离线，正在显示已保存的内容",
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(horizontal = BaimiaoSpacing.page, vertical = 6.dp)
                        .testTag("global_offline_banner"),
                )
            }
            NavHost(
                navController = navController,
                startDestination = Destinations.HOME,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .then(
                        if (showGlobalOfflineBanner) {
                            Modifier.consumeWindowInsets(WindowInsets.statusBars)
                        } else {
                            Modifier
                        },
                    ),
                enterTransition = { fadeIn(tween(180)) },
                exitTransition = { fadeOut(tween(140)) },
                popEnterTransition = { fadeIn(tween(160)) },
                popExitTransition = { fadeOut(tween(140)) },
            ) {
                composable(Destinations.HOME) {
                    val vm: HomeViewModel = viewModel(
                        viewModelStoreOwner = sessionOwner,
                        key = "home_session",
                        factory = viewModelFactory,
                    )
                    ResponsiveTopLevel {
                        HomeScreen(
                            viewModel = vm,
                            onOpenManga = { sourceId, mangaId ->
                                navController.navigate(Destinations.details(sourceId, mangaId))
                            },
                            onContinueReading = { sourceId, mangaId, chapterId ->
                                navController.navigate(Destinations.reader(sourceId, mangaId, chapterId))
                            },
                            onOpenSearch = { navController.openExplore(focusSearch = true) },
                            onOpenExplore = { navController.switchTopLevel(Destinations.EXPLORE) },
                            onOpenLibrary = { navController.switchTopLevel(Destinations.LIBRARY) },
                            reselectSignal = homeReselect,
                        )
                    }
                }
                composable(Destinations.EXPLORE) { entry ->
                    val vm: ExploreViewModel = viewModel(
                        viewModelStoreOwner = sessionOwner,
                        key = "explore_session",
                        factory = viewModelFactory,
                    )
                    LaunchedEffect(entry) {
                        val handle = entry.savedStateHandle
                        val focusSearch = handle.remove<Boolean>(Destinations.ARG_FOCUS_SEARCH) == true
                        val authorQuery = handle.remove<String>(Destinations.ARG_AUTHOR_QUERY)
                        val query = handle.remove<String>(Destinations.ARG_SEARCH_QUERY) ?: authorQuery
                        val searchSourceId = handle.remove<String>(Destinations.ARG_SEARCH_SOURCE_ID)
                        val authorSourceId = handle.remove<String>(Destinations.ARG_AUTHOR_SOURCE_ID)
                        if (focusSearch) {
                            vm.requestFocusSearch()
                        }
                        val cleanQuery = query?.trim().orEmpty()
                        if (cleanQuery.isNotEmpty()) {
                            val sourceId = searchSourceId ?: authorSourceId
                            vm.searchExact(cleanQuery, sourceId)
                        }
                    }
                    ResponsiveTopLevel {
                        ExploreScreen(
                            viewModel = vm,
                            onOpenManga = { sourceId, mangaId ->
                                navController.navigate(Destinations.details(sourceId, mangaId))
                            },
                            reselectSignal = exploreReselect,
                        )
                    }
                }
                composable(Destinations.LIBRARY) {
                    val vm: LibraryViewModel = viewModel(
                        viewModelStoreOwner = sessionOwner,
                        key = "library_session",
                        factory = viewModelFactory,
                    )
                    ResponsiveTopLevel {
                        LibraryScreen(
                            viewModel = vm,
                            onOpenManga = { sourceId, mangaId ->
                                navController.navigate(Destinations.details(sourceId, mangaId))
                            },
                            onContinue = { sourceId, mangaId, chapterId ->
                                navController.navigate(Destinations.reader(sourceId, mangaId, chapterId))
                            },
                            onDiscover = { navController.switchTopLevel(Destinations.EXPLORE) },
                            reselectSignal = libraryReselect,
                        )
                    }
                }
                composable(Destinations.PROFILE) {
                    val vm: ProfileViewModel = viewModel(
                        viewModelStoreOwner = sessionOwner,
                        key = "profile_session",
                        factory = viewModelFactory,
                    )
                    val syncVm: SyncViewModel = viewModel(
                        viewModelStoreOwner = sessionOwner,
                        key = "sync_session",
                        factory = viewModelFactory,
                    )
                    ResponsiveTopLevel {
                        ProfileScreen(
                            viewModel = vm,
                            syncViewModel = syncVm,
                            onDownloads = { navController.navigate(Destinations.DOWNLOADS) },
                            onHistory = { navController.navigate(Destinations.HISTORY) },
                            onSync = { navController.navigate(Destinations.SYNC) },
                            onSettings = { navController.navigate(Destinations.SETTINGS) },
                            onSource = { navController.navigate(Destinations.SOURCE_INFO) },
                            onAbout = { navController.navigate(Destinations.ABOUT) },
                            reselectSignal = profileReselect,
                        )
                    }
                }
                composable(
                    route = Destinations.DETAILS,
                    arguments = listOf(
                        navArgument(Destinations.ARG_SOURCE_ID) { type = NavType.StringType },
                        navArgument(Destinations.ARG_MANGA_ID) { type = NavType.StringType },
                    ),
                ) { entry ->
                    val vm: DetailsViewModel = viewModel(factory = viewModelFactory)
                    val sourceId = entry.arguments
                        ?.getString(Destinations.ARG_SOURCE_ID)
                        ?.takeIf { it.isNotBlank() }
                        .orEmpty()
                    ResponsivePage {
                        DetailsScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onReadChapter = { sourceId, mangaId, chapterId ->
                                navController.navigate(Destinations.reader(sourceId, mangaId, chapterId))
                            },
                            onDownloads = { navController.navigate(Destinations.DOWNLOADS) },
                            onSearchAuthor = { query ->
                                navController.navigate(
                                    Destinations.searchResults(query = query, sourceId = sourceId),
                                )
                            },
                            onSearchTag = { query ->
                                navController.navigate(
                                    Destinations.searchResults(query = query, sourceId = sourceId),
                                )
                            },
                            onSearchText = { query ->
                                navController.navigate(
                                    Destinations.searchResults(query = query, sourceId = sourceId),
                                )
                            },
                        )
                    }
                }
                composable(
                    route = Destinations.SEARCH_RESULTS,
                    arguments = listOf(
                        navArgument(Destinations.ARG_QUERY) { type = NavType.StringType },
                        navArgument(Destinations.ARG_SOURCE_ID) { type = NavType.StringType },
                    ),
                ) {
                    val vm: SearchResultsViewModel = viewModel(factory = viewModelFactory)
                    ResponsivePage {
                        SearchResultsScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onOpenManga = { sourceId, mangaId ->
                                navController.navigate(Destinations.details(sourceId, mangaId))
                            },
                        )
                    }
                }
                composable(
                    route = Destinations.READER,
                    arguments = listOf(
                        navArgument(Destinations.ARG_SOURCE_ID) { type = NavType.StringType },
                        navArgument(Destinations.ARG_MANGA_ID) { type = NavType.StringType },
                        navArgument(Destinations.ARG_CHAPTER_ID) { type = NavType.StringType },
                    ),
                ) {
                    val vm: ReaderViewModel = viewModel(factory = viewModelFactory)
                    ReaderScreen(
                        viewModel = vm,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(Destinations.DOWNLOADS) {
                    val vm: DownloadsViewModel = viewModel(factory = viewModelFactory)
                    ResponsivePage {
                        DownloadsScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onOpenChapter = { sourceId, mangaId, chapterId ->
                                navController.navigate(Destinations.reader(sourceId, mangaId, chapterId))
                            },
                            onOpenManga = { sourceId, mangaId ->
                                navController.navigate(Destinations.details(sourceId, mangaId))
                            },
                            onDiscover = { navController.switchTopLevel(Destinations.EXPLORE) },
                        )
                    }
                }
                composable(Destinations.HISTORY) {
                    val vm: HistoryViewModel = viewModel(factory = viewModelFactory)
                    ResponsivePage {
                        HistoryScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onOpenManga = { sourceId, mangaId ->
                                navController.navigate(Destinations.details(sourceId, mangaId))
                            },
                            onContinue = { sourceId, mangaId, chapterId ->
                                navController.navigate(Destinations.reader(sourceId, mangaId, chapterId))
                            },
                            onDiscover = { navController.switchTopLevel(Destinations.EXPLORE) },
                        )
                    }
                }
                composable(Destinations.SETTINGS) {
                    val vm: SettingsViewModel = viewModel(factory = viewModelFactory)
                    ResponsivePage {
                        SettingsScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onReaderSettings = { navController.navigate(Destinations.READER_SETTINGS) },
                        )
                    }
                }
                composable(Destinations.SYNC) {
                    val syncVm: SyncViewModel = viewModel(
                        viewModelStoreOwner = sessionOwner,
                        key = "sync_session",
                        factory = viewModelFactory,
                    )
                    ResponsivePage {
                        SyncScreen(
                            viewModel = syncVm,
                            onBack = { navController.popBackStack() },
                            onOpenConfig = { navController.navigate(Destinations.SYNC_CONFIG) },
                        )
                    }
                }
                composable(Destinations.SYNC_CONFIG) {
                    val syncVm: SyncViewModel = viewModel(
                        viewModelStoreOwner = sessionOwner,
                        key = "sync_session",
                        factory = viewModelFactory,
                    )
                    val configVm: SyncConfigViewModel = viewModel(factory = viewModelFactory)
                    ResponsivePage {
                        SyncConfigScreen(
                            viewModel = configVm,
                            onBack = { navController.popBackStack() },
                            onSaved = {
                                syncVm.refreshConfig(showSavedMessage = true)
                                navController.popBackStack()
                            },
                        )
                    }
                }
                composable(Destinations.READER_SETTINGS) {
                    val vm: SettingsViewModel = viewModel(factory = viewModelFactory)
                    ResponsivePage {
                        ReaderSettingsScreen(viewModel = vm, onBack = { navController.popBackStack() })
                    }
                }
                composable(Destinations.SOURCE_INFO) {
                    val vm: SourceViewModel = viewModel(factory = viewModelFactory)
                    ResponsivePage {
                        SourceInfoScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onSpeedTest = { sourceId ->
                                navController.navigate(Destinations.sourceSpeedTest(sourceId))
                            },
                        )
                    }
                }
                composable(
                    route = Destinations.SOURCE_SPEED_TEST,
                    arguments = listOf(
                        navArgument(Destinations.ARG_SOURCE_ID) { type = NavType.StringType },
                    ),
                ) {
                    val vm: SourceSpeedTestViewModel = viewModel(factory = viewModelFactory)
                    ResponsivePage {
                        SourceSpeedTestScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
                composable(Destinations.ABOUT) {
                    ResponsivePage {
                        AboutScreen(
                            onBack = { navController.popBackStack() },
                            onPrivacy = { navController.navigate(Destinations.PRIVACY) },
                        )
                    }
                }
                composable(Destinations.PRIVACY) {
                    ResponsivePage {
                        PrivacyScreen(onBack = { navController.popBackStack() })
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .graphicsLayer {
                    val insetPx = (bottomBarHeightPx * bottomBarProgress.value)
                        .roundToInt()
                        .coerceIn(0, bottomBarHeightPx)
                    translationY = (bottomBarHeightPx - insetPx).toFloat()
                }
                .background(BaimiaoTheme.colors.paper),
            contentAlignment = Alignment.Center,
        ) {
            BaimiaoBottomBar(
                currentRoute = route ?: Destinations.HOME,
                onTabSelected = { tab ->
                    // Route has already changed during the exit animation, so don't navigate.
                    if (showBottomBar && route != null) {
                        if (route == tab.route) {
                            when (tab.route) {
                                Destinations.HOME -> homeReselect++
                                Destinations.EXPLORE -> exploreReselect++
                                Destinations.LIBRARY -> libraryReselect++
                                Destinations.PROFILE -> profileReselect++
                            }
                        } else {
                            navController.switchTopLevel(tab.route)
                        }
                    }
                },
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .then(if (showBottomBar) Modifier else Modifier.clearAndSetSemantics {}),
            )
        }
    }
}

private val savedStateRoutes = listOf(
    Destinations.HOME,
    Destinations.EXPLORE,
    Destinations.LIBRARY,
    Destinations.PROFILE,
    Destinations.DETAILS,
    Destinations.SEARCH_RESULTS,
    Destinations.READER,
    Destinations.DOWNLOADS,
    Destinations.HISTORY,
    Destinations.SETTINGS,
    Destinations.SYNC,
    Destinations.SYNC_CONFIG,
    Destinations.READER_SETTINGS,
    Destinations.SOURCE_INFO,
    Destinations.SOURCE_SPEED_TEST,
    Destinations.ABOUT,
    Destinations.PRIVACY,
)

private fun NavHostController.clearStaleSavedState() {
    // Old tab switches popped with saveState = true and could restore Details/Explore stacks.
    // Drop all such saved stacks so top-level navigation always starts clean.
    savedStateRoutes.forEach { route -> clearBackStack(route) }
}

private fun NavHostController.switchTopLevel(route: String) {
    clearStaleSavedState()
    if (currentDestination?.route == route) return
    if (route == Destinations.HOME) {
        navigate(Destinations.HOME) {
            popUpTo(Destinations.HOME) {
                inclusive = true
                saveState = false
            }
            launchSingleTop = true
            restoreState = false
        }
        return
    }
    navigate(route) {
        popUpTo(Destinations.HOME) {
            inclusive = false
            saveState = false
        }
        launchSingleTop = true
        restoreState = false
    }
}

private fun NavHostController.openExplore(focusSearch: Boolean) {
    switchTopLevel(Destinations.EXPLORE)
    if (focusSearch) {
        getBackStackEntry(Destinations.EXPLORE)
            .savedStateHandle[Destinations.ARG_FOCUS_SEARCH] = true
    }
}

@Composable
private fun ResponsiveTopLevel(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 760.dp)
                .fillMaxSize(),
        ) {
            content()
        }
    }
}

@Composable
private fun ResponsivePage(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 720.dp)
                .fillMaxSize(),
        ) {
            content()
        }
    }
}
