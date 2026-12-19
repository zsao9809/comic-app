package com.baimiao.reader.ui.screens.explore

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.R
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.core.model.toUserMessage
import com.baimiao.reader.ui.components.EmptyState
import com.baimiao.reader.ui.components.ErrorState
import com.baimiao.reader.ui.components.InlineLoading
import com.baimiao.reader.ui.components.MangaCover
import com.baimiao.reader.ui.components.SectionHeader
import com.baimiao.reader.ui.components.TopLevelHeader
import com.baimiao.reader.ui.screens.home.AccessibleMangaTile
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme
import java.util.Locale
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.roundToInt

@Composable
fun ExploreScreen(
    viewModel: ExploreViewModel,
    onOpenManga: (String, String) -> Unit,
    reselectSignal: Int = 0,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }
    var rootBounds by remember { mutableStateOf(Rect.Zero) }
    var searchFieldBounds by remember { mutableStateOf(Rect.Zero) }
    var searchRowBounds by remember { mutableStateOf(Rect.Zero) }
    var gridViewportBounds by remember { mutableStateOf(Rect.Zero) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val searchFocusRequester = remember { FocusRequester() }
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = viewModel.initialGridFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = viewModel.initialGridFirstVisibleItemScrollOffset,
    )
    val clearSearchFocus: () -> Unit = {
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    var handledGridReset by remember { mutableStateOf(viewModel.gridResetVersion) }
    var gridResetSettled by remember { mutableStateOf(true) }
    LaunchedEffect(viewModel.gridResetVersion) {
        if (viewModel.gridResetVersion > handledGridReset) {
            handledGridReset = viewModel.gridResetVersion
            gridResetSettled = false
            try {
                gridState.scrollToItem(0)
            } finally {
                gridResetSettled = true
            }
        }
    }
    var handledReselectSignal by remember { mutableStateOf(reselectSignal) }
    LaunchedEffect(reselectSignal) {
        if (reselectSignal > handledReselectSignal) {
            handledReselectSignal = reselectSignal
            clearSearchFocus()
            if (state.hasSearched || state.query.isNotBlank() || state.activeFilterCount > 0) {
                viewModel.clearQuery()
            }
            gridState.scrollToItem(0)
        }
    }
    LaunchedEffect(gridState, viewModel) {
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) ->
                if (gridResetSettled && viewModel.gridResetVersion == handledGridReset) {
                    viewModel.onGridScrollChanged(index, offset)
                }
            }
    }
    DisposableEffect(gridState, viewModel) {
        onDispose {
            if (gridResetSettled && viewModel.gridResetVersion == handledGridReset) {
                viewModel.onGridScrollChanged(
                    gridState.firstVisibleItemIndex,
                    gridState.firstVisibleItemScrollOffset,
                )
            }
        }
    }
    // Start from the shared session's current counter so a fresh Explore entry returning to a
    // ViewModel with a previous focus request does not spuriously auto-focus; new requests bump it.
    var handledFocusRequest by remember { mutableStateOf(state.focusSearchRequest) }

    BackHandler(
        enabled = !showFilters &&
            (searchFocused || state.query.isNotBlank() || state.hasSearched || state.activeFilterCount > 0),
    ) {
        clearSearchFocus()
        viewModel.clearQuery()
    }

    LaunchedEffect(state.focusSearchRequest) {
        if (state.focusSearchRequest > handledFocusRequest) {
            handledFocusRequest = state.focusSearchRequest
            gridState.scrollToItem(0)
            if (runCatching { searchFocusRequester.requestFocus() }.isSuccess) {
                keyboardController?.show()
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        val columns = if (maxWidth >= 600.dp) 5 else 3
        Column(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coordinates ->
                    rootBounds = coordinates.boundsInRoot()
                },
        ) {
            ExploreHeader(
                modifier = Modifier.fillMaxWidth(),
            )
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .onGloballyPositioned { coordinates ->
                        gridViewportBounds = coordinates.boundsInRoot()
                    },
            ) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("explore_screen"),
                    contentPadding = PaddingValues(
                        start = BaimiaoSpacing.page,
                        end = BaimiaoSpacing.page,
                        top = 8.dp,
                        bottom = 32.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(
                        if (state.hasSearched) 18.dp else 12.dp,
                    ),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "search-bar") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (state.hasSearched) {
                                        Modifier
                                    } else {
                                        Modifier.padding(bottom = 6.dp)
                                    },
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onGloballyPositioned { coordinates ->
                                        searchRowBounds = coordinates.boundsInRoot()
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .onGloballyPositioned { coordinates ->
                                            searchFieldBounds = coordinates.boundsInRoot()
                                        },
                                ) {
                                    SearchField(
                                        value = state.query,
                                        onValueChange = viewModel::onQueryChange,
                                        focusRequester = searchFocusRequester,
                                        onSearch = {
                                            clearSearchFocus()
                                            viewModel.submitQuery()
                                        },
                                        onClear = {
                                            viewModel.clearQuery()
                                            clearSearchFocus()
                                        },
                                        onFocusChanged = { searchFocused = it },
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                DiscoverFilterButton(
                                    activeCount = state.activeFilterCount,
                                    onClick = {
                                        clearSearchFocus()
                                        showFilters = true
                                    },
                                )
                            }
                        }
                    }

                    if (state.hasSearched) {
                        val searchError = state.error
                        item(span = { GridItemSpan(maxLineSpan) }, key = "results-toolbar") {
                            ResultsToolbar(
                                query = state.activeQuery,
                                total = state.totalResults,
                                filterCount = state.activeFilterCount,
                                filters = state.filters,
                                tags = state.tags,
                                supportedSorts = state.supportedSorts,
                                supportsSortFilter = state.supportsSortFilter,
                                supportsStatusFilter = state.supportsStatusFilter,
                                supportsTagFilter = state.supportsTagFilter,
                                onClearFilters = viewModel::clearFilters,
                            )
                        }

                        when {
                            state.isSearching -> {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "search-loading") {
                                    InlineLoading(label = "正在寻找故事")
                                }
                            }
                            searchError != null && state.results.isEmpty() -> {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "search-error") {
                                    ErrorState(
                                        message = searchError.toUserMessage(),
                                        onRetry = viewModel::retrySearch,
                                    )
                                }
                            }
                            state.results.isEmpty() -> {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "search-empty") {
                                    EmptyState(
                                        title = "没有找到这部作品",
                                        body = if (state.activeQuery.isBlank()) {
                                            "换一组筛选条件再试试。"
                                        } else {
                                            "试试作品的原名、作者名，或换一个关键词。也可以清空筛选条件。"
                                        },
                                        actionLabel = when {
                                            state.activeFilterCount > 0 -> "清空筛选"
                                            state.activeQuery.isNotBlank() -> "清除关键词"
                                            else -> null
                                        },
                                        onAction = when {
                                            state.activeFilterCount > 0 -> viewModel::clearFilters
                                            state.activeQuery.isNotBlank() -> viewModel::clearQuery
                                            else -> null
                                        },
                                    )
                                }
                            }
                            else -> {
                                items(
                                    items = state.results,
                                    key = { it.key.value },
                                    contentType = { "search-result" },
                                ) { manga ->
                                    AccessibleMangaTile(
                                        manga = manga,
                                        onClick = { onOpenManga(manga.sourceId, manga.id) },
                                        showChapter = true,
                                    )
                                }
                                if (searchError != null) {
                                    item(span = { GridItemSpan(maxLineSpan) }, key = "load-more-error") {
                                        LoadMoreError(
                                            message = searchError.toUserMessage(),
                                            onRetry = viewModel::loadMore,
                                        )
                                    }
                                } else if (state.hasMore) {
                                    item(span = { GridItemSpan(maxLineSpan) }, key = "load-more") {
                                        LaunchedEffect(
                                            state.results.size,
                                            state.isRefreshing,
                                            state.hasMore,
                                        ) { viewModel.loadMore() }
                                        InlineLoading(label = "继续翻阅")
                                    }
                                }
                            }
                        }
                    } else {
                        val recommendedTags = recommendedCategories(
                            supportsTagFilter = state.supportsTagFilter,
                            tags = state.tags,
                            popular = state.popular,
                        )
                        if (recommendedTags.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "recommended-categories") {
                                RecommendedCategoriesSection(
                                    tags = recommendedTags,
                                    selectedIds = state.filters.tagIds,
                                    onTagClick = { tag ->
                                        if (
                                            state.supportsTagFilter &&
                                            state.tags.any { it.id == tag.id }
                                        ) {
                                            if (state.query.isNotBlank()) {
                                                viewModel.onQueryChange("")
                                            }
                                            viewModel.toggleQuickTag(tag)
                                        } else {
                                            viewModel.searchExact(tag.name)
                                        }
                                    },
                                )
                            }
                        } else if (state.isInitialLoading) {
                            item(
                                span = { GridItemSpan(maxLineSpan) },
                                key = "recommended-categories-loading",
                            ) {
                                RecommendedCategoriesSkeleton()
                            }
                        }

                        item(span = { GridItemSpan(maxLineSpan) }, key = "ranking-header") {
                            SectionHeader(
                                title = "热门作品",
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }

                        if (state.isInitialLoading) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "ranking-loading") {
                                RankingSkeleton()
                            }
                        } else if (state.error != null && state.popular.isEmpty()) {
                            val rankingError = state.error
                            item(span = { GridItemSpan(maxLineSpan) }, key = "ranking-error") {
                                ErrorState(
                                    message = rankingError!!.toUserMessage(),
                                    onRetry = viewModel::retryRanking,
                                )
                            }
                        } else if (state.popular.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "ranking-empty") {
                                EmptyState(
                                    title = "内容源正在休息",
                                    body = "稍后回来，或换一个内容源。",
                                )
                            }
                        } else {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "ranking") {
                                val rows = state.popular.take(3)
                                Column {
                                    rows.forEachIndexed { index, manga ->
                                        RankingRow(
                                            index = index + 1,
                                            manga = manga,
                                            onClick = { onOpenManga(manga.sourceId, manga.id) },
                                            topPadding = if (index == 0) 0.dp else 10.dp,
                                            bottomPadding = if (index == rows.lastIndex) 0.dp else 10.dp,
                                        )
                                        if (index < rows.lastIndex) {
                                            HorizontalDivider(
                                                thickness = 0.6.dp,
                                                color = BaimiaoTheme.colors.rule,
                                            )
                                        }
                                    }
                                }
                            }

                            if (state.popular.size > 3) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "more-header") {
                                    SectionHeader(
                                        title = "继续发现",
                                        modifier = Modifier.padding(top = 12.dp),
                                    )
                                }
                                items(
                                    items = state.popular.drop(3),
                                    key = { "popular-${it.key.value}" },
                                    contentType = { "popular" },
                                ) { manga ->
                                    Box(modifier = Modifier.padding(bottom = 6.dp)) {
                                        AccessibleMangaTile(
                                            manga = manga,
                                            onClick = { onOpenManga(manga.sourceId, manga.id) },
                                            showChapter = true,
                                        )
                                    }
                                }
                            }

                            if (state.popularHasMore && state.error == null) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "popular-load-more") {
                                    LaunchedEffect(
                                        state.popular.size,
                                        state.isRefreshing,
                                        state.popularHasMore,
                                    ) { viewModel.loadMorePopular() }
                                    InlineLoading(label = "继续发现")
                                }
                            }
                            val rankingError = state.error
                            if (rankingError != null && !state.isInitialLoading && !state.isRefreshing) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "ranking-inline-error") {
                                    LoadMoreError(
                                        message = rankingError.toUserMessage(),
                                        onRetry = viewModel::retryRanking,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val showHistoryOverlay = shouldShowSearchHistoryOverlay(
            isFocused = searchFocused,
            searchHistory = state.searchHistory,
            searchFieldBounds = searchFieldBounds,
            gridViewportBounds = gridViewportBounds,
            rootBounds = rootBounds,
            firstVisibleItemIndex = gridState.firstVisibleItemIndex,
        )
        if (showHistoryOverlay) {
            val rowBounds = searchRowBounds.takeIf { it.width > 0f } ?: searchFieldBounds
            val relativeLeft = (rowBounds.left - rootBounds.left).roundToInt()
            val relativeBottom = (rowBounds.bottom - rootBounds.top).roundToInt()
            val relativeTop = (searchFieldBounds.top - rootBounds.top).roundToInt().coerceAtLeast(0)
            val rowWidthDp = with(density) { rowBounds.width.toDp() }
            val overlayGapPx = with(density) { 4.dp.roundToPx() }
            val bottomMarginPx = with(density) { 12.dp.roundToPx() }
            val scrimTop = relativeBottom.coerceAtLeast(0)
            val scrimHeightPx = (rootBounds.height.roundToInt() - scrimTop).coerceAtLeast(0)
            val maxOverlayHeightPx = (
                rootBounds.height.roundToInt() -
                    relativeBottom -
                    overlayGapPx -
                    bottomMarginPx
                ).coerceAtLeast(0)
            val overlayMaxHeightDp = with(density) {
                minOf(maxOverlayHeightPx.toDp(), 360.dp)
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(10f),
            ) {
                if (relativeTop > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(with(density) { relativeTop.toDp() })
                            .background(Color.Transparent)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = clearSearchFocus,
                            ),
                    )
                }
                Box(
                    modifier = Modifier
                        .offset { IntOffset(0, scrimTop) }
                        .fillMaxWidth()
                        .height(with(density) { scrimHeightPx.toDp() })
                        .background(Color.Transparent)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = clearSearchFocus,
                        ),
                )
                SearchHistorySection(
                    history = state.searchHistory,
                    onSelect = {
                        clearSearchFocus()
                        viewModel.selectHistory(it)
                    },
                    onRemove = viewModel::removeHistory,
                    onClearAll = viewModel::clearHistory,
                    maxHeight = overlayMaxHeightDp,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = relativeLeft,
                                y = relativeBottom + overlayGapPx,
                            )
                        }
                        .width(rowWidthDp)
                        .zIndex(1f)
                        .testTag("search_history_overlay"),
                )
            }
        }
    }

    if (showFilters) {
        FilterSheet(
            initialFilters = state.filters,
            query = state.query,
            tags = if (state.supportsTagFilter) state.tags else emptyList(),
            showSort = state.supportsSortFilter,
            supportedSorts = state.supportedSorts,
            showStatus = state.supportsStatusFilter &&
                (state.query.isBlank() || state.supportsStatusWithQuery),
            showTags = state.supportsTagFilter &&
                (state.query.isBlank() || state.supportsTagWithQuery),
            allowMultiTag = state.supportsMultiTagFilter,
            onDismiss = { showFilters = false },
            onApply = {
                showFilters = false
                viewModel.applyFilters(it)
            },
        )
    }
}

internal fun recommendedCategories(
    supportsTagFilter: Boolean,
    tags: List<SourceTag>,
    popular: List<Manga>,
): List<SourceTag> {
    if (supportsTagFilter && tags.isNotEmpty()) {
        return tags.filter { it.group == "题材" }.ifEmpty { tags }.take(8)
    }
    return popular
        .asSequence()
        .flatMap { it.tags.asSequence() }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(8)
        .map { name -> SourceTag(id = "recommended:$name", name = name, group = "推荐") }
        .toList()
}

internal fun shouldShowSearchHistory(
    isFocused: Boolean,
    searchHistory: List<String>,
): Boolean = isFocused && searchHistory.isNotEmpty()

internal fun shouldShowSearchHistoryOverlay(
    isFocused: Boolean,
    searchHistory: List<String>,
    searchFieldBounds: Rect,
    gridViewportBounds: Rect,
    rootBounds: Rect,
    firstVisibleItemIndex: Int,
): Boolean {
    if (!shouldShowSearchHistory(isFocused, searchHistory)) return false
    if (firstVisibleItemIndex != 0) return false
    if (rootBounds.width <= 0f || rootBounds.height <= 0f) return false
    if (gridViewportBounds.width <= 0f || gridViewportBounds.height <= 0f) return false
    if (searchFieldBounds.width <= 0f || searchFieldBounds.height <= 0f) return false
    if (searchFieldBounds.top < 0f || searchFieldBounds.bottom <= 0f) return false
    if (searchFieldBounds.top < gridViewportBounds.top - 0.5f) return false
    if (searchFieldBounds.bottom > gridViewportBounds.bottom + 0.5f) return false
    if (searchFieldBounds.bottom > rootBounds.bottom + 0.5f) return false
    return true
}

@Composable
private fun ExploreHeader(
    modifier: Modifier = Modifier,
) {
    TopLevelHeader(
        title = stringResource(R.string.nav_explore),
        modifier = modifier,
    )
}

@Composable
internal fun DiscoverFilterButton(
    activeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "filter_button",
) {
    val description = if (activeCount > 0) "筛选，已选 $activeCount 项" else "筛选"
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(BaimiaoTheme.colors.paperRaised)
            .border(0.8.dp, BaimiaoTheme.colors.rule, RoundedCornerShape(4.dp))
            .testTag(testTag)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Tune,
            contentDescription = null,
            tint = if (activeCount > 0) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.inkMuted,
            modifier = Modifier.size(18.dp),
        )
        if (activeCount > 0) {
            Text(
                text = activeCount.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = BaimiaoTheme.colors.indigo,
            )
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    focusRequester: FocusRequester,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(BaimiaoTheme.colors.paperRaised)
            .border(0.8.dp, BaimiaoTheme.colors.ink.copy(alpha = 0.32f), RoundedCornerShape(4.dp))
            .focusRequester(focusRequester)
            .onFocusChanged { state -> onFocusChanged(state.isFocused) }
            .testTag("search_field")
            .semantics { contentDescription = "搜索作品、作者或题材" },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = BaimiaoTheme.colors.ink),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        cursorBrush = SolidColor(BaimiaoTheme.colors.seal),
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = BaimiaoTheme.colors.inkFaint,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(
                            text = "搜索作品、作者或题材",
                            style = MaterialTheme.typography.bodyLarge,
                            color = BaimiaoTheme.colors.inkFaint,
                        )
                    }
                    innerTextField()
                }
                if (value.isNotEmpty()) {
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Clear,
                            contentDescription = "清除搜索",
                            tint = BaimiaoTheme.colors.inkFaint,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                if (value.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .clickable(role = Role.Button, onClick = onSearch)
                            .testTag("search_submit"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(BaimiaoTheme.colors.indigo),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                contentDescription = "开始搜索",
                                tint = BaimiaoTheme.colors.onIndigo,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun SearchHistorySection(
    history: List<String>,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 360.dp,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                shape = RoundedCornerShape(4.dp),
                clip = false,
            )
            .clip(RoundedCornerShape(4.dp))
            .background(BaimiaoTheme.colors.paperRaised, RoundedCornerShape(4.dp))
            .border(0.6.dp, BaimiaoTheme.colors.rule, RoundedCornerShape(4.dp))
            .heightIn(max = maxHeight)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(horizontal = 14.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "最近搜索",
                style = MaterialTheme.typography.labelLarge,
                color = BaimiaoTheme.colors.inkMuted,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = onClearAll)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "清空",
                    style = MaterialTheme.typography.labelMedium,
                    color = BaimiaoTheme.colors.inkFaint,
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            history.forEach { query ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { onSelect(query) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = null,
                        tint = BaimiaoTheme.colors.inkFaint,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = query,
                        style = MaterialTheme.typography.bodyMedium,
                        color = BaimiaoTheme.colors.ink,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = { onRemove(query) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "删除搜索记录：$query",
                            tint = BaimiaoTheme.colors.inkFaint,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultsToolbar(
    query: String,
    total: Int?,
    filterCount: Int,
    filters: SearchFilters,
    tags: List<SourceTag>,
    supportedSorts: Set<MangaSort>,
    supportsSortFilter: Boolean,
    supportsStatusFilter: Boolean,
    supportsTagFilter: Boolean,
    onClearFilters: () -> Unit,
) {
    val summary = activeFilterSummary(
        activeQuery = query,
        filters = filters,
        tags = tags,
        supportedSorts = supportedSorts,
        supportsSortFilter = supportsSortFilter,
        supportsStatusFilter = supportsStatusFilter,
        supportsTagFilter = supportsTagFilter,
    )
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (query.isBlank()) "筛选结果" else "「$query」",
                    style = MaterialTheme.typography.headlineSmall,
                    color = BaimiaoTheme.colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                if (total != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${String.format(Locale.CHINA, "%,d", total)} 部相关作品",
                        style = MaterialTheme.typography.bodySmall,
                        color = BaimiaoTheme.colors.inkMuted,
                    )
                }
            }
            if (filterCount > 0) {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button, onClick = onClearFilters)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "清除全部筛选",
                        style = MaterialTheme.typography.labelMedium,
                        color = BaimiaoTheme.colors.indigo,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        if (summary.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                summary.forEach { item ->
                    Text(
                        text = item,
                        style = MaterialTheme.typography.labelMedium,
                        color = BaimiaoTheme.colors.indigo,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(BaimiaoTheme.colors.indigoSoft)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

internal fun activeFilterSummary(
    activeQuery: String,
    filters: SearchFilters,
    tags: List<SourceTag>,
    supportedSorts: Set<MangaSort>,
    supportsSortFilter: Boolean,
    supportsStatusFilter: Boolean,
    supportsTagFilter: Boolean,
): List<String> = buildList {
    if (supportsSortFilter) {
        val defaultSort = defaultSortFor(activeQuery, supportedSorts)
        if (filters.sort != defaultSort) {
            add("排序：${sortLabel(filters.sort)}")
        }
    }
    if (supportsStatusFilter && filters.statuses.isNotEmpty()) {
        val names = PublicationStatus.entries
            .filter { it in filters.statuses }
            .joinToString("、") { statusLabel(it) }
        if (names.isNotEmpty()) add("状态：$names")
    }
    if (supportsTagFilter && filters.tagIds.isNotEmpty()) {
        val names = filters.tagIds.joinToString("、") { id ->
            tags.firstOrNull { it.id == id }?.name ?: id
        }
        add("题材：$names")
    }
}

@Composable
private fun RecommendedCategoriesSection(
    tags: List<SourceTag>,
    selectedIds: Set<String>,
    onTagClick: (SourceTag) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("recommended_categories"),
    ) {
        QuickTagRow(
            tags = tags,
            selectedIds = selectedIds,
            onTagClick = onTagClick,
        )
    }
}

@Composable
private fun RecommendedCategoriesSkeleton() {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("recommended_categories_skeleton"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        listOf(64.dp, 86.dp, 58.dp, 74.dp).forEach { width ->
            Box(
                modifier = Modifier
                    .width(width)
                    .height(30.dp)
                    .background(
                        BaimiaoTheme.colors.rule.copy(alpha = 0.45f),
                        RoundedCornerShape(3.dp),
                    ),
            )
        }
    }
}

@Composable
private fun QuickTagRow(
    tags: List<SourceTag>,
    selectedIds: Set<String>,
    onTagClick: (SourceTag) -> Unit,
) {
    if (tags.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tags.forEach { tag ->
            val selected = tag.id in selectedIds
            Box(
                modifier = Modifier
                    .testTag("tag_${tag.id}")
                    .heightIn(min = 30.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.paperRaised,
                    )
                    .border(
                        0.6.dp,
                        if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.rule,
                        RoundedCornerShape(3.dp),
                    )
                    .selectable(
                        selected = selected,
                        role = Role.Button,
                        onClick = { onTagClick(tag) },
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tag.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) BaimiaoTheme.colors.onIndigo else BaimiaoTheme.colors.inkMuted,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun RankingRow(
    index: Int,
    manga: Manga,
    onClick: () -> Unit,
    topPadding: Dp = 10.dp,
    bottomPadding: Dp = 10.dp,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(top = topPadding, bottom = bottomPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = index.toString().padStart(2, '0'),
            style = MaterialTheme.typography.headlineMedium,
            color = if (index == 1) BaimiaoTheme.colors.seal else BaimiaoTheme.colors.inkFaint,
            modifier = Modifier.widthIn(min = 44.dp),
        )
        Box(
            modifier = Modifier
                .width(52.dp)
                .height(78.dp),
        ) {
            MangaCover(
                coverUrl = manga.coverUrl,
                title = manga.title,
                modifier = Modifier.fillMaxSize(),
                contentDescription = null,
                retryClickable = false,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = manga.title,
                style = MaterialTheme.typography.titleLarge,
                color = BaimiaoTheme.colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = listOfNotNull(
                    manga.author?.takeIf { it.isNotBlank() },
                    manga.latestChapter?.let { "更新至$it" },
                ).joinToString("  "),
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = manga.tags.take(3).joinToString(" / "),
                style = MaterialTheme.typography.labelSmall,
                color = BaimiaoTheme.colors.inkFaint,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RankingSkeleton(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("explore_ranking_skeleton"),
    ) {
        repeat(3) { index ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        top = if (index == 0) 0.dp else 10.dp,
                        bottom = if (index == 2) 0.dp else 10.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.width(44.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .width(24.dp)
                            .height(22.dp)
                            .background(
                                BaimiaoTheme.colors.rule.copy(alpha = 0.45f),
                                MaterialTheme.shapes.extraSmall,
                            ),
                    )
                }
                Box(
                    modifier = Modifier
                        .width(52.dp)
                        .height(78.dp)
                        .background(
                            BaimiaoTheme.colors.rule.copy(alpha = 0.5f),
                            MaterialTheme.shapes.extraSmall,
                        ),
                )
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    ExploreSkeletonLine(widthFraction = 0.78f, height = 15.dp)
                    ExploreSkeletonLine(widthFraction = 0.46f, height = 11.dp)
                    ExploreSkeletonLine(widthFraction = 0.34f, height = 10.dp)
                }
            }
            if (index < 2) {
                HorizontalDivider(
                    thickness = 0.6.dp,
                    color = BaimiaoTheme.colors.rule,
                )
            }
        }
    }
}

@Composable
private fun ExploreSkeletonLine(
    widthFraction: Float,
    height: Dp,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth(widthFraction)
            .height(height)
            .background(
                BaimiaoTheme.colors.rule.copy(alpha = 0.45f),
                MaterialTheme.shapes.extraSmall,
            ),
    )
}

@Composable
private fun LoadMoreError(message: String, onRetry: () -> Unit) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.inkMuted,
        )
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onRetry)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "重试",
                style = MaterialTheme.typography.labelLarge,
                color = BaimiaoTheme.colors.indigo,
            )
        }
    }
}

@Composable
private fun ChoicePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.paper)
            .border(
                0.6.dp,
                if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.rule,
                RoundedCornerShape(3.dp),
            )
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) BaimiaoTheme.colors.onIndigo else BaimiaoTheme.colors.inkMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun FilterSheet(
    initialFilters: SearchFilters,
    query: String = initialFilters.query,
    tags: List<SourceTag>,
    onDismiss: () -> Unit,
    onApply: (SearchFilters) -> Unit,
    showSort: Boolean = true,
    supportedSorts: Set<MangaSort> = MangaSort.entries.toSet(),
    showStatus: Boolean = true,
    showTags: Boolean = true,
    allowMultiTag: Boolean = true,
) {
    var draft by rememberSaveable(initialFilters, stateSaver = SearchFiltersSaver) {
        mutableStateOf(initialFilters)
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val grouped = tags.groupBy { it.group }
    val availableSorts = sortOptions.filter { sort ->
        sort.first in supportedSorts &&
            (query.isNotBlank() || sort.first != MangaSort.RELEVANCE)
    }
    val hasSortSection = showSort && availableSorts.isNotEmpty()
    val hasStatusSection = showStatus
    val hasTagSection = showTags && grouped.isNotEmpty()
    val hasAnyOption = hasSortSection || hasStatusSection || hasTagSection

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BaimiaoTheme.colors.paperRaised,
        contentColor = BaimiaoTheme.colors.ink,
        scrimColor = BaimiaoTheme.colors.scrim.copy(alpha = 0.42f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = BaimiaoSpacing.page),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "筛选",
                    style = MaterialTheme.typography.headlineSmall,
                    color = BaimiaoTheme.colors.ink,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 48.dp)
                        .testTag("filter_reset")
                        .clickable(role = Role.Button) {
                            val resetSort = if (hasSortSection) {
                                defaultSortFor(query, supportedSorts)
                            } else {
                                draft.sort
                            }
                            draft = SearchFilters(
                                query = query,
                                sort = resetSort,
                            )
                        }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "重置",
                        style = MaterialTheme.typography.labelMedium,
                        color = BaimiaoTheme.colors.inkMuted,
                    )
                }
            }
            LazyColumn(
                // Escape hatch for short windows/large fonts: the unweighted header and footer
                // are measured first, and this list takes only the remaining height (wrapping
                // short content because fill = false) while still capping at 460dp on tall screens.
                modifier = Modifier
                    .weight(1f, fill = false)
                    .heightIn(max = 460.dp),
                contentPadding = PaddingValues(horizontal = BaimiaoSpacing.page, vertical = 8.dp),
            ) {
                if (!hasAnyOption) {
                    item(key = "unsupported") {
                        Text(
                            text = "当前内容源仅支持关键词搜索，暂无可用的筛选条件。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BaimiaoTheme.colors.inkMuted,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                }
                if (hasSortSection) {
                    item(key = "sort") {
                        FilterSectionTitle("排序")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            availableSorts.forEach { (sort, label) ->
                                ChoicePill(
                                    label = label,
                                    selected = draft.sort == sort,
                                    onClick = { draft = draft.copy(sort = sort) },
                                )
                            }
                        }
                    }
                }
                if (hasStatusSection) {
                    item(key = "status") {
                        if (hasSortSection) Spacer(Modifier.height(22.dp))
                        FilterSectionTitle("连载状态")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            statusOptions.forEach { (status, label) ->
                                ChoicePill(
                                    label = label,
                                    selected = status in draft.statuses,
                                    onClick = {
                                        val next = if (status in draft.statuses) {
                                            draft.statuses - status
                                        } else {
                                            draft.statuses + status
                                        }
                                        draft = draft.copy(statuses = next)
                                    },
                                )
                            }
                        }
                    }
                }
                if (hasTagSection) {
                    grouped.forEach { (group, groupTags) ->
                        if (groupTags.isNotEmpty()) {
                            item(key = "group-$group") {
                                if (hasSortSection || hasStatusSection) {
                                    Spacer(Modifier.height(22.dp))
                                }
                                FilterSectionTitle(group)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    groupTags.forEach { tag ->
                                        ChoicePill(
                                            label = tag.name,
                                            selected = tag.id in draft.tagIds,
                                            onClick = {
                                                val next = if (tag.id in draft.tagIds) {
                                                    draft.tagIds - tag.id
                                                } else if (allowMultiTag) {
                                                    draft.tagIds + tag.id
                                                } else {
                                                    setOf(tag.id)
                                                }
                                                draft = draft.copy(tagIds = next)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "spacer") { Spacer(Modifier.height(24.dp)) }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = BaimiaoSpacing.page, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .minimumInteractiveComponentSize()
                        .border(0.8.dp, BaimiaoTheme.colors.rule, RoundedCornerShape(4.dp))
                        .testTag("filter_cancel")
                        .clickable(role = Role.Button) { onDismiss() }
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "取消",
                        style = MaterialTheme.typography.labelLarge,
                        color = BaimiaoTheme.colors.inkMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(2f)
                        .heightIn(min = 50.dp)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(4.dp))
                        .background(BaimiaoTheme.colors.indigo)
                        .testTag("filter_apply")
                        .clickable(role = Role.Button) { onApply(draft) }
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "应用筛选",
                        style = MaterialTheme.typography.labelLarge,
                        color = BaimiaoTheme.colors.onIndigo,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = BaimiaoTheme.colors.ink,
    )
    Spacer(Modifier.height(10.dp))
}

private val sortOptions = listOf(
    MangaSort.RELEVANCE to "相关度",
    MangaSort.POPULAR to "热门",
    MangaSort.LATEST to "最新",
    MangaSort.TITLE to "标题",
    MangaSort.YEAR to "年份",
)

private val statusOptions = listOf(
    PublicationStatus.ONGOING to "连载中",
    PublicationStatus.COMPLETED to "已完结",
    PublicationStatus.HIATUS to "休刊",
    PublicationStatus.CANCELLED to "已取消",
)

private fun sortLabel(sort: MangaSort): String =
    sortOptions.firstOrNull { it.first == sort }?.second ?: sort.name

private fun statusLabel(status: PublicationStatus): String =
    statusOptions.firstOrNull { it.first == status }?.second ?: status.name

private const val FILTER_SAVE_DELIMITER = "\u001F"

internal fun encodeSearchFilters(filters: SearchFilters): List<Any> = listOf(
    filters.query,
    filters.tagIds.joinToString(FILTER_SAVE_DELIMITER),
    filters.statuses.joinToString(FILTER_SAVE_DELIMITER) { it.name },
    filters.sort.name,
    filters.translatedLanguage,
)

internal fun decodeSearchFilters(values: List<Any?>): SearchFilters {
    val query = values.getOrNull(0) as? String ?: ""
    val tagIds = (values.getOrNull(1) as? String)
        ?.takeIf { it.isNotEmpty() }
        ?.split(FILTER_SAVE_DELIMITER)
        ?.filter { it.isNotEmpty() }
        ?.toSet()
        .orEmpty()
    val statuses = (values.getOrNull(2) as? String)
        ?.takeIf { it.isNotEmpty() }
        ?.split(FILTER_SAVE_DELIMITER)
        ?.mapNotNull { name -> PublicationStatus.entries.firstOrNull { it.name == name } }
        ?.toSet()
        .orEmpty()
    val sort = (values.getOrNull(3) as? String)
        ?.let { name -> MangaSort.entries.firstOrNull { it.name == name } }
        ?: MangaSort.POPULAR
    val translatedLanguage = values.getOrNull(4) as? String ?: "zh"
    return SearchFilters(
        query = query,
        tagIds = tagIds,
        statuses = statuses,
        sort = sort,
        translatedLanguage = translatedLanguage,
    )
}

private val SearchFiltersSaver: Saver<SearchFilters, Any> = listSaver<SearchFilters, Any>(
    save = { encodeSearchFilters(it) },
    restore = { decodeSearchFilters(it) },
)
