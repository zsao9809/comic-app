package com.baimiao.reader.ui.screens.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
                SubpageHeader(title = "搜索结果", onBack = onBack)
                SearchResultsSummary(
                    query = state.query,
                    sourceName = state.sourceName,
                    total = state.total,
                )
                Box(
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
                        error != null && state.results.isEmpty() -> ErrorState(
                            message = error.toUserMessage(),
                            onRetry = viewModel::retry,
                        )
                        state.results.isEmpty() -> EmptyState(
                            title = "没有找到相关作品",
                            body = "当前内容源没有匹配结果，可以返回换一个作者或标签。",
                        )
                        else -> SearchResultsGrid(
                            state = state,
                            error = error,
                            onOpenManga = onOpenManga,
                            onRetry = viewModel::retry,
                            onLoadMore = viewModel::loadMore,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultsSummary(
    query: String,
    sourceName: String,
    total: Int?,
) {
    val hasMeta = sourceName.isNotBlank() || total != null
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = BaimiaoSpacing.page)
            .padding(top = 2.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (query.isNotBlank()) {
            Text(
                text = "「$query」",
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hasMeta) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (sourceName.isNotBlank()) {
                    Text(
                        text = sourceName,
                        style = MaterialTheme.typography.bodySmall,
                        color = BaimiaoTheme.colors.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (sourceName.isNotBlank() && total != null) {
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.bodySmall,
                        color = BaimiaoTheme.colors.inkMuted,
                    )
                }
                if (total != null) {
                    Text(
                        text = "共 $total 条",
                        style = MaterialTheme.typography.bodySmall,
                        color = BaimiaoTheme.colors.inkMuted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchResultsGrid(
    state: SearchResultsUiState,
    error: SourceException?,
    onOpenManga: (sourceId: String, mangaId: String) -> Unit,
    onRetry: () -> Unit,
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
            if (error != null && state.results.isNotEmpty()) {
                item(
                    span = { GridItemSpan(maxLineSpan) },
                    key = "load-more-error",
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        BaimiaoTextButton(text = "重试", onClick = onRetry)
                    }
                }
            } else if (state.hasMore) {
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
