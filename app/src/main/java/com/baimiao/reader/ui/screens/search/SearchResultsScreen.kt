package com.baimiao.reader.ui.screens.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.toUserMessage
import com.baimiao.reader.ui.components.BaimiaoPageFrame
import com.baimiao.reader.ui.components.BaimiaoTextButton
import com.baimiao.reader.ui.components.EmptyState
import com.baimiao.reader.ui.components.ErrorState
import com.baimiao.reader.ui.components.InlineLoading
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.screens.explore.FilterSheet
import com.baimiao.reader.ui.screens.home.AccessibleMangaTile
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun SearchResultsScreen(
    viewModel: SearchResultsViewModel,
    onBack: () -> Unit,
    onOpenManga: (sourceId: String, mangaId: String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showFilters by rememberSaveable { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper)
            .testTag("search_results_screen"),
    ) {
        BaimiaoPageFrame {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
            ) {
                SubpageHeader(
                    title = "搜索结果",
                    onBack = onBack,
                    action = {
                        SearchResultsFilterButton(
                            activeCount = state.activeFilterCount,
                            onClick = {
                                viewModel.ensureTagsLoaded()
                                showFilters = true
                            },
                        )
                    },
                )
                SearchResultsSummary(
                    query = state.query,
                    total = state.total,
                )
                val refreshError = state.refreshError
                if (refreshError != null) {
                    RefreshErrorBanner(
                        message = refreshError.toUserMessage(),
                        onRetry = viewModel::refresh,
                    )
                }
                PullToRefreshBox(
                    isRefreshing = state.isRefreshing,
                    onRefresh = viewModel::refresh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    val error = state.error
                    when {
                        state.isLoading -> Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            InlineLoading(label = "正在搜索")
                        }
                        error != null && state.results.isEmpty() -> PullableStateBody {
                            ErrorState(
                                message = error.toUserMessage(),
                                onRetry = viewModel::retry,
                            )
                        }
                        state.results.isEmpty() -> PullableStateBody {
                            EmptyState(
                                title = "没有找到相关作品",
                                body = "当前内容源没有匹配结果，可以返回调整选中的关键词，或换一个作者或标签。",
                            )
                        }
                        else -> SearchResultsGrid(
                            state = state,
                            error = error,
                            onOpenManga = onOpenManga,
                            onLoadMore = viewModel::loadMore,
                        )
                    }
                }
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
            showStatus = state.supportsStatusFilter && state.supportsStatusWithQuery,
            showTags = state.supportsTagFilter && state.supportsTagWithQuery,
            allowMultiTag = state.supportsMultiTagFilter,
            onDismiss = { showFilters = false },
            onApply = { filters ->
                showFilters = false
                viewModel.applyFilters(filters)
            },
        )
    }
}

@Composable
private fun SearchResultsFilterButton(
    activeCount: Int,
    onClick: () -> Unit,
) {
    val description = if (activeCount > 0) {
        "筛选和排序，已选 $activeCount 项"
    } else {
        "筛选和排序"
    }
    Box(
        modifier = Modifier.size(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(48.dp)
                .testTag("search_filter_button"),
        ) {
            Icon(
                imageVector = Icons.Outlined.Tune,
                contentDescription = description,
                tint = if (activeCount > 0) {
                    BaimiaoTheme.colors.indigo
                } else {
                    BaimiaoTheme.colors.ink
                },
                modifier = Modifier.size(20.dp),
            )
        }
        if (activeCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 2.dp, end = 2.dp)
                    .clip(CircleShape)
                    .background(BaimiaoTheme.colors.indigo)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
                    .clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = activeCount.coerceAtMost(99).toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = BaimiaoTheme.colors.onIndigo,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun RefreshErrorBanner(
    message: String,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = BaimiaoSpacing.page)
            .padding(top = 4.dp, bottom = 4.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(BaimiaoTheme.colors.paperRaised)
            .border(0.6.dp, BaimiaoTheme.colors.rule, RoundedCornerShape(4.dp))
            .testTag("refresh_error_banner")
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.inkMuted,
            modifier = Modifier.weight(1f),
        )
        BaimiaoTextButton(
            text = "重试",
            onClick = onRetry,
        )
    }
}

@Composable
private fun SearchResultsSummary(
    query: String,
    total: Int?,
) {
    val hasQuery = query.isNotBlank()
    if (!hasQuery && total == null) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = BaimiaoSpacing.page)
            .padding(top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (hasQuery) {
            Text(
                text = "「$query」",
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (total != null) {
            Text(
                text = "共 $total 条",
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun PullableStateBody(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        content()
    }
}

@Composable
private fun SearchResultsGrid(
    state: SearchResultsUiState,
    error: SourceException?,
    onOpenManga: (sourceId: String, mangaId: String) -> Unit,
    onLoadMore: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns = if (maxWidth >= 600.dp) 5 else 3
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = BaimiaoSpacing.page,
                end = BaimiaoSpacing.page,
                top = 12.dp,
                bottom = 32.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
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
            if (error != null && state.results.isNotEmpty() && state.refreshError == null) {
                item(
                    span = { GridItemSpan(maxLineSpan) },
                    key = "load-more-error",
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Retry the failed page in place instead of calling retry(), which resets
                        // the result list and reloads from offset 0.
                        BaimiaoTextButton(text = "重试", onClick = onLoadMore)
                    }
                }
            } else if (state.hasMore && !state.isRefreshing && state.refreshError == null) {
                item(
                    span = { GridItemSpan(maxLineSpan) },
                    key = "load-more",
                ) {
                    LaunchedEffect(state.results.size, state.isLoadingMore) {
                        onLoadMore()
                    }
                    InlineLoading(label = "继续加载")
                }
            }
        }
    }
}
