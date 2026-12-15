package com.baimiao.reader.ui.screens.explore

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.ui.components.BrandHeader
import com.baimiao.reader.ui.components.EmptyState
import com.baimiao.reader.ui.components.ErrorState
import com.baimiao.reader.ui.components.InlineLoading
import com.baimiao.reader.ui.components.MangaCover
import com.baimiao.reader.ui.components.MangaTile
import com.baimiao.reader.ui.components.OfflineBanner
import com.baimiao.reader.ui.LocalIsOnline
import com.baimiao.reader.ui.components.SectionHeader
import com.baimiao.reader.ui.screens.home.toUserMessage
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme
import java.util.Locale

@Composable
fun ExploreScreen(
    viewModel: ExploreViewModel,
    onOpenManga: (String, String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isOnline = LocalIsOnline.current
    var searchFocused by rememberSaveable { mutableStateOf(false) }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchFocusRequester = remember { FocusRequester() }
    val gridState = rememberLazyGridState()
    var handledFocusRequest by rememberSaveable { mutableStateOf(0) }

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
            .fillMaxWidth()
            .statusBarsPadding(),
    ) {
        val columns = if (maxWidth >= 600.dp) 5 else 3
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(columns),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("explore_screen"),
            contentPadding = PaddingValues(
                start = BaimiaoSpacing.page,
                end = BaimiaoSpacing.page,
                top = 10.dp,
                bottom = 32.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
                Column {
                    BrandHeader()
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = "发现",
                        style = MaterialTheme.typography.displaySmall,
                        color = BaimiaoTheme.colors.ink,
                    )
                    Spacer(Modifier.height(18.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.weight(1f)) {
                            SearchField(
                                value = state.query,
                                onValueChange = viewModel::onQueryChange,
                                focusRequester = searchFocusRequester,
                                onFocusChanged = { searchFocused = it },
                                onSearch = {
                                    focusManager.clearFocus()
                                    viewModel.submitQuery()
                                },
                                onClear = {
                                    viewModel.clearQuery()
                                    focusManager.clearFocus()
                                },
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        DiscoverFilterButton(
                            activeCount = state.activeFilterCount,
                            onClick = { showFilters = true },
                        )
                    }
                }
            }

            if (!isOnline) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "offline") {
                    OfflineBanner(message = "当前离线，搜索与发现需要网络；已下载内容仍可阅读")
                }
            }

            val showHistory = searchFocused && state.query.isBlank() && state.searchHistory.isNotEmpty()
            if (showHistory) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "history") {
                    SearchHistorySection(
                        history = state.searchHistory,
                        onSelect = {
                            searchFocused = false
                            focusManager.clearFocus()
                            viewModel.selectHistory(it)
                        },
                        onRemove = viewModel::removeHistory,
                        onClearAll = viewModel::clearHistory,
                    )
                }
            }

            if (state.hasSearched) {
                val searchError = state.error
                item(span = { GridItemSpan(maxLineSpan) }, key = "results-toolbar") {
                    ResultsToolbar(
                        query = state.activeQuery,
                        total = state.totalResults,
                        filterCount = state.activeFilterCount,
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
                                message = searchError.toExploreUserMessage(ExploreErrorContext.SEARCH),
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
                            MangaTile(
                                manga = manga,
                                onClick = { onOpenManga(manga.sourceId, manga.id) },
                                showChapter = true,
                            )
                        }
                        if (searchError != null) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "load-more-error") {
                                LoadMoreError(
                                    message = searchError.toExploreUserMessage(ExploreErrorContext.LOAD_MORE),
                                    onRetry = viewModel::loadMore,
                                )
                            }
                        } else if (state.hasMore) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "load-more") {
                                LaunchedEffect(state.results.size) { viewModel.loadMore() }
                                InlineLoading(label = "继续翻阅")
                            }
                        }
                    }
                }
            } else {
                item(span = { GridItemSpan(maxLineSpan) }, key = "quick-tags") {
                    QuickTagRow(
                        tags = state.tags.filter { it.group == "题材" }.ifEmpty { state.tags }.take(8),
                        selectedIds = state.filters.tagIds,
                        onTagClick = viewModel::toggleQuickTag,
                    )
                }

                item(span = { GridItemSpan(maxLineSpan) }, key = "ranking-header") {
                    SectionHeader(
                        title = "热门作品",
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }

                if (state.isInitialLoading) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "ranking-loading") {
                        InlineLoading(label = "正在翻开榜单")
                    }
                } else if (state.error != null && state.popular.isEmpty()) {
                    val rankingError = state.error
                    item(span = { GridItemSpan(maxLineSpan) }, key = "ranking-error") {
                        ErrorState(
                            message = rankingError!!.toExploreUserMessage(ExploreErrorContext.RANKING),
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
                        Column {
                            state.popular.take(3).forEachIndexed { index, manga ->
                                RankingRow(
                                    index = index + 1,
                                    manga = manga,
                                    onClick = { onOpenManga(manga.sourceId, manga.id) },
                                )
                                if (index < 2 && index < state.popular.take(3).lastIndex) {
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
                                modifier = Modifier.padding(top = 10.dp),
                            )
                        }
                        items(
                            items = state.popular.drop(3),
                            key = { "popular-${it.key.value}" },
                            contentType = { "popular" },
                        ) { manga ->
                            MangaTile(
                                manga = manga,
                                onClick = { onOpenManga(manga.sourceId, manga.id) },
                                showChapter = true,
                            )
                        }
                    }

                    if (state.popularHasMore) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "popular-load-more") {
                            val loadMoreError = state.error
                            if (loadMoreError != null) {
                                LoadMoreError(
                                    message = loadMoreError.toExploreUserMessage(ExploreErrorContext.LOAD_MORE),
                                    onRetry = viewModel::loadMorePopular,
                                )
                            } else {
                                LaunchedEffect(state.popular.size) { viewModel.loadMorePopular() }
                                InlineLoading(label = "继续发现")
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (showFilters) {
        FilterSheet(
            initialFilters = state.filters,
            tags = state.tags,
            showStatus = state.supportsStatusFilter,
            onDismiss = { showFilters = false },
            onApply = {
                showFilters = false
                viewModel.applyFilters(it)
            },
        )
    }
}

@Composable
private fun DiscoverFilterButton(
    activeCount: Int,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .height(50.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(BaimiaoTheme.colors.paperRaised)
            .border(0.8.dp, BaimiaoTheme.colors.rule, RoundedCornerShape(4.dp))
            .testTag("filter_button")
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Tune,
            contentDescription = "筛选",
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
    onFocusChanged: (Boolean) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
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
            .onFocusChanged { onFocusChanged(it.isFocused) }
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
                        modifier = Modifier.size(34.dp),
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
                            .minimumInteractiveComponentSize()
                            .size(36.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(BaimiaoTheme.colors.indigo)
                            .clickable(role = Role.Button, onClick = onSearch)
                            .testTag("search_submit"),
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
        },
    )
}

@Composable
private fun SearchHistorySection(
    history: List<String>,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(BaimiaoTheme.colors.paperRaised, RoundedCornerShape(4.dp))
            .border(0.6.dp, BaimiaoTheme.colors.rule, RoundedCornerShape(4.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "最近搜索",
                style = MaterialTheme.typography.labelLarge,
                color = BaimiaoTheme.colors.inkMuted,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "清空",
                style = MaterialTheme.typography.labelMedium,
                color = BaimiaoTheme.colors.inkFaint,
                modifier = Modifier
                    .clickable(onClick = onClearAll)
                    .padding(6.dp),
            )
        }
        history.take(5).forEach { query ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onSelect(query) }
                    .padding(vertical = 7.dp),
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
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "删除搜索记录",
                        tint = BaimiaoTheme.colors.inkFaint,
                        modifier = Modifier.size(15.dp),
                    )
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
    onClearFilters: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (query.isBlank()) "筛选结果" else "「$query」",
                    style = MaterialTheme.typography.headlineSmall,
                    color = BaimiaoTheme.colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
        }
        if (filterCount > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "清除全部筛选",
                style = MaterialTheme.typography.labelMedium,
                color = BaimiaoTheme.colors.indigo,
                modifier = Modifier
                    .clickable(onClick = onClearFilters)
                    .padding(vertical = 4.dp),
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
    Column {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tags.forEach { tag ->
                val selected = tag.id in selectedIds
                Text(
                    text = tag.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) BaimiaoTheme.colors.onIndigo else BaimiaoTheme.colors.inkMuted,
                    modifier = Modifier
                        .testTag("tag_${tag.id}")
                        .minimumInteractiveComponentSize()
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
                        .padding(horizontal = 12.dp, vertical = 7.dp),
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
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = index.toString().padStart(2, '0'),
            style = MaterialTheme.typography.headlineMedium,
            color = if (index == 1) BaimiaoTheme.colors.seal else BaimiaoTheme.colors.inkFaint,
            modifier = Modifier.width(44.dp),
        )
        MangaCover(
            coverUrl = manga.coverUrl,
            title = manga.title,
            modifier = Modifier
                .width(52.dp)
                .height(78.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = manga.title,
                style = MaterialTheme.typography.titleLarge,
                color = BaimiaoTheme.colors.ink,
                maxLines = 1,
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = manga.tags.take(3).joinToString(" / "),
                style = MaterialTheme.typography.labelSmall,
                color = BaimiaoTheme.colors.inkFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LoadMoreError(message: String, onRetry: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.inkMuted,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "重试",
            style = MaterialTheme.typography.labelLarge,
            color = BaimiaoTheme.colors.indigo,
            modifier = Modifier
                .clickable(onClick = onRetry)
                .padding(6.dp),
        )
    }
}

@Composable
private fun ChoicePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) BaimiaoTheme.colors.onIndigo else BaimiaoTheme.colors.inkMuted,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(3.dp))
            .background(if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.paper)
            .border(
                0.6.dp,
                if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.rule,
                RoundedCornerShape(3.dp),
            )
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSheet(
    initialFilters: SearchFilters,
    tags: List<SourceTag>,
    onDismiss: () -> Unit,
    onApply: (SearchFilters) -> Unit,
    showStatus: Boolean = true,
) {
    var draft by remember(initialFilters) { mutableStateOf(initialFilters) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val grouped = tags.groupBy { it.group }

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
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "重置",
                    style = MaterialTheme.typography.labelMedium,
                    color = BaimiaoTheme.colors.inkMuted,
                    modifier = Modifier
                        .clickable {
                            draft = SearchFilters(
                                query = initialFilters.query,
                                sort = if (initialFilters.query.isBlank()) MangaSort.POPULAR else MangaSort.RELEVANCE,
                            )
                        }
                        .padding(8.dp),
                )
            }
            LazyColumn(
                modifier = Modifier.heightIn(max = 460.dp),
                contentPadding = PaddingValues(horizontal = BaimiaoSpacing.page, vertical = 8.dp),
            ) {
                item(key = "sort") {
                    FilterSectionTitle("排序")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        sortOptions.forEach { (sort, label) ->
                            ChoicePill(
                                label = label,
                                selected = draft.sort == sort,
                                onClick = { draft = draft.copy(sort = sort) },
                            )
                        }
                    }
                }
                if (showStatus) {
                    item(key = "status") {
                        Spacer(Modifier.height(22.dp))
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
                grouped.forEach { (group, groupTags) ->
                    if (groupTags.isNotEmpty()) {
                        item(key = "group-$group") {
                            Spacer(Modifier.height(22.dp))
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
                                            } else {
                                                draft.tagIds + tag.id
                                            }
                                            draft = draft.copy(tagIds = next)
                                        },
                                    )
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
                        .height(50.dp)
                        .border(0.8.dp, BaimiaoTheme.colors.rule, RoundedCornerShape(4.dp))
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "取消",
                        style = MaterialTheme.typography.labelLarge,
                        color = BaimiaoTheme.colors.inkMuted,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(2f)
                        .height(50.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(BaimiaoTheme.colors.indigo)
                        .clickable { onApply(draft) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "应用筛选",
                        style = MaterialTheme.typography.labelLarge,
                        color = BaimiaoTheme.colors.onIndigo,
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

internal enum class ExploreErrorContext {
    RANKING,
    SEARCH,
    LOAD_MORE,
}

internal fun SourceException.toExploreUserMessage(context: ExploreErrorContext): String = when (this) {
    is SourceException.Timeout -> when (context) {
        ExploreErrorContext.RANKING -> "热门作品加载超时，请稍后重试。"
        ExploreErrorContext.SEARCH -> "搜索响应超时，请稍后重试。"
        ExploreErrorContext.LOAD_MORE -> "加载更多超时，请稍后重试。"
    }
    is SourceException.Http -> when (code) {
        404 -> toUserMessage()
        429 -> "请求太频繁了，休息一会儿再试。"
        in 500..599 -> toUserMessage()
        else -> "加载失败，请稍后重试。"
    }
    is SourceException.Parse -> "内容暂时无法读取，请稍后重试。"
    else -> toUserMessage()
}
