package com.baimiao.reader.ui.screens.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.core.model.HomeSection
import com.baimiao.reader.core.model.LibraryItem
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.toUserMessage as resolveUserMessage
import com.baimiao.reader.ui.LocalIsOnline
import com.baimiao.reader.ui.components.BrandHeader
import com.baimiao.reader.ui.components.ContinueReadingCard
import com.baimiao.reader.ui.components.ErrorState
import com.baimiao.reader.ui.components.MangaCover
import com.baimiao.reader.ui.components.TodayPickCard
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenManga: (String, String) -> Unit,
    onContinueReading: (String, String, String) -> Unit,
    onOpenExplore: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isOnline = LocalIsOnline.current
    val showLoadingSkeleton = homeLoadingSkeletonVisible(
        isInitialLoading = state.isLoading,
        hasSections = state.sections.isNotEmpty(),
        hasFeatured = state.featured != null,
    )
    val presentation = homeErrorPresentation(
        isLoading = state.isLoading,
        isOnline = isOnline,
        error = state.error,
        hasCatalogSections = state.sections.isNotEmpty() || state.featured != null,
        hasLocalContent = state.continueReading != null || state.updates.isNotEmpty(),
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag("home_screen"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HomeTopBar(
                canShuffle = state.canShuffleRecommendations,
                onShuffle = viewModel::shuffleRecommendations,
                onSearch = onOpenExplore,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = BaimiaoSpacing.page)
                    .padding(top = 10.dp),
            )
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 40.dp),
                ) {
                    item(key = "editorial-heading") {
                        Text(
                            text = "今天，读点什么",
                            style = MaterialTheme.typography.headlineMedium,
                            color = BaimiaoTheme.colors.ink,
                            modifier = Modifier
                                .padding(horizontal = BaimiaoSpacing.page)
                                .padding(top = 18.dp, bottom = 18.dp)
                                .semantics { heading() },
                        )
                    }

                    if (presentation.showInlineError) {
                        val inlineError = state.error
                        if (inlineError != null) {
                            item(key = "inline-error") {
                                InlineErrorBanner(
                                    error = inlineError,
                                    onRetry = viewModel::refresh,
                                    modifier = Modifier.padding(horizontal = BaimiaoSpacing.page),
                                )
                            }
                        }
                    }

                    item(key = "hero") {
                        val history = state.continueReading
                        val featured = state.featured
                        when {
                            history != null -> {
                                ContinueReadingCard(
                                    history = history,
                                    onClick = {
                                        onContinueReading(
                                            history.manga.sourceId,
                                            history.manga.id,
                                            history.chapter.id,
                                        )
                                    },
                                    modifier = Modifier.padding(horizontal = BaimiaoSpacing.page),
                                )
                            }
                            featured != null -> {
                                TodayPickCard(
                                    manga = featured,
                                    onClick = { onOpenManga(featured.sourceId, featured.id) },
                                    modifier = Modifier.padding(horizontal = BaimiaoSpacing.page),
                                )
                            }
                            state.isLoading -> {
                                HeroSkeleton(
                                    modifier = Modifier.padding(horizontal = BaimiaoSpacing.page),
                                )
                            }
                        }
                    }

                    if (state.updates.isNotEmpty()) {
                        item(key = "updates-header") {
                            HomeSectionHeader(
                                title = "书架更新",
                                actionLabel = "全部",
                                onAction = onOpenLibrary,
                                modifier = Modifier.padding(
                                    start = BaimiaoSpacing.page,
                                    end = BaimiaoSpacing.page,
                                    top = 30.dp,
                                    bottom = 12.dp,
                                ),
                            )
                        }
                        item(key = "updates-rail") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = BaimiaoSpacing.page),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(state.updates, key = { it.manga.key.value }) { item ->
                                    UpdateRailItem(
                                        item = item,
                                        onClick = { onOpenManga(item.manga.sourceId, item.manga.id) },
                                    )
                                }
                            }
                        }
                    }

                    if (showLoadingSkeleton) {
                        item(key = "loading-sections") { HomeLoadingSkeleton() }
                    }

                    state.sections.forEachIndexed { index, section ->
                        item(key = "section-header-${section.id}") {
                            HomeSectionHeader(
                                title = section.title,
                                modifier = Modifier.padding(
                                    start = BaimiaoSpacing.page,
                                    end = BaimiaoSpacing.page,
                                    top = 32.dp,
                                    bottom = 12.dp,
                                ),
                            )
                        }
                        item(key = "section-content-${section.id}") {
                            if (index % 2 == 0) {
                                SectionGrid(section = section, onOpenManga = onOpenManga)
                            } else {
                                SectionRail(section = section, onOpenManga = onOpenManga)
                            }
                        }
                    }

                    if (presentation.showFullPageError) {
                        val fatalError = state.error
                        if (fatalError != null) {
                            item(key = "error-state") {
                                ErrorState(
                                    message = fatalError.resolveUserMessage(),
                                    onRetry = viewModel::refresh,
                                    modifier = Modifier.padding(top = 36.dp),
                                )
                            }
                        }
                    } else if (presentation.showEmptyCatalog) {
                        item(key = "empty-catalog") {
                            com.baimiao.reader.ui.components.EmptyState(
                                title = "今天还没有更新",
                                body = "内容源暂时没有新的中文作品。稍后再来，或去发现页换一组筛选条件。",
                                actionLabel = "去发现",
                                onAction = onOpenExplore,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = BaimiaoTheme.colors.ink,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (actionLabel != null && onAction != null) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = BaimiaoTheme.colors.inkMuted,
                    )
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = BaimiaoTheme.colors.inkMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SmoothShuffleIcon(tint: Color) {
    Canvas(modifier = Modifier.size(24.dp)) {
        val unit = size.width / 24f
        val stroke = Stroke(
            width = 2.1f * unit,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        // Rounded crossing paths with solid arrowheads, aligned with Material/SF Symbols shuffle.
        val curveDown = Path().apply {
            moveTo(2.4f * unit, 7.1f * unit)
            lineTo(6.2f * unit, 7.1f * unit)
            cubicTo(9.9f * unit, 7.1f * unit, 9.6f * unit, 16.9f * unit, 13.2f * unit, 16.9f * unit)
            lineTo(18.8f * unit, 16.9f * unit)
        }
        val curveUp = Path().apply {
            moveTo(2.4f * unit, 16.9f * unit)
            lineTo(6.2f * unit, 16.9f * unit)
            cubicTo(9.9f * unit, 16.9f * unit, 9.6f * unit, 7.1f * unit, 13.2f * unit, 7.1f * unit)
            lineTo(18.8f * unit, 7.1f * unit)
        }
        val arrowDown = Path().apply {
            moveTo(19.9f * unit, 16.9f * unit)
            lineTo(16.5f * unit, 13.8f * unit)
            lineTo(16.5f * unit, 20.0f * unit)
            close()
        }
        val arrowUp = Path().apply {
            moveTo(19.9f * unit, 7.1f * unit)
            lineTo(16.5f * unit, 4.0f * unit)
            lineTo(16.5f * unit, 10.2f * unit)
            close()
        }
        drawPath(curveDown, color = tint, style = stroke)
        drawPath(curveUp, color = tint, style = stroke)
        drawPath(arrowDown, color = tint)
        drawPath(arrowUp, color = tint)
    }
}

@Composable
private fun HomeTopBar(
    canShuffle: Boolean,
    onShuffle: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BrandHeader(
        modifier = modifier,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (canShuffle) {
                    IconButton(
                        onClick = onShuffle,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("home_shuffle")
                            .semantics { contentDescription = "换一批" },
                    ) {
                        SmoothShuffleIcon(tint = BaimiaoTheme.colors.ink)
                    }
                }
                IconButton(
                    onClick = onSearch,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("home_search"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = "搜索漫画",
                        tint = BaimiaoTheme.colors.ink,
                    )
                }
            }
        },
    )
}

@Composable
private fun SectionGrid(
    section: HomeSection,
    onOpenManga: (String, String) -> Unit,
) {
    val rows = section.items.chunked(3)
    Column(
        modifier = Modifier.padding(horizontal = BaimiaoSpacing.page),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { manga ->
                    AccessibleMangaTile(
                        manga = manga,
                        onClick = { onOpenManga(manga.sourceId, manga.id) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(3 - row.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SectionRail(
    section: HomeSection,
    onOpenManga: (String, String) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = BaimiaoSpacing.page),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(section.items, key = { "${section.id}-${it.key.value}" }) { manga ->
            AccessibleMangaTile(
                manga = manga,
                onClick = { onOpenManga(manga.sourceId, manga.id) },
                modifier = Modifier.width(126.dp),
            )
        }
    }
}

@Composable
private fun UpdateRailItem(
    item: LibraryItem,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(92.dp)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f),
        ) {
            MangaCover(
                coverUrl = item.manga.coverUrl,
                title = item.manga.title,
                modifier = Modifier.fillMaxSize(),
                contentDescription = null,
                retryClickable = false,
            )
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = item.manga.title,
            style = MaterialTheme.typography.labelLarge,
            color = BaimiaoTheme.colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = item.manga.latestChapter?.let { "更新至$it" } ?: item.manga.status.labelZh(),
            style = MaterialTheme.typography.labelSmall,
            color = BaimiaoTheme.colors.inkFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.5.dp)
                .background(BaimiaoTheme.colors.rule),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(if (item.lastReadChapterId != null) item.progress else 0f)
                    .height(1.5.dp)
                    .background(BaimiaoTheme.colors.indigo),
            )
        }
    }
}

@Composable
private fun HomeLoadingSkeleton() {
    Column(
        modifier = Modifier.padding(horizontal = BaimiaoSpacing.page, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HomeSkeletonLine(widthFraction = 0.36f, height = 22.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) {
                Column(modifier = Modifier.weight(1f)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3f)
                            .background(
                                BaimiaoTheme.colors.rule.copy(alpha = 0.5f),
                                MaterialTheme.shapes.extraSmall,
                            ),
                    )
                    Spacer(Modifier.height(8.dp))
                    HomeSkeletonLine(widthFraction = 0.8f, height = 12.dp)
                }
            }
        }
    }
}

@Composable
private fun HomeSkeletonLine(widthFraction: Float, height: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier
            .fillMaxWidth(widthFraction)
            .height(height)
            .background(BaimiaoTheme.colors.rule.copy(alpha = 0.45f), MaterialTheme.shapes.extraSmall),
    )
}

@Composable
private fun HeroSkeleton(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 170.dp)
            .background(BaimiaoTheme.colors.indigoSoft, MaterialTheme.shapes.small)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier
                .width(94.dp)
                .aspectRatio(2f / 3f)
                .background(
                    BaimiaoTheme.colors.inkFaint.copy(alpha = 0.2f),
                    MaterialTheme.shapes.extraSmall,
                ),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HomeSkeletonLine(0.3f, 11.dp)
            HomeSkeletonLine(0.72f, 22.dp)
            HomeSkeletonLine(0.5f, 13.dp)
        }
    }
}

@Composable
private fun InlineErrorBanner(
    error: SourceException,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(BaimiaoTheme.colors.sealSoft, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = error.resolveUserMessage(),
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.seal,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onRetry)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "重试",
                style = MaterialTheme.typography.labelLarge,
                color = BaimiaoTheme.colors.seal,
            )
        }
    }
}

internal fun homeLoadingSkeletonVisible(
    isInitialLoading: Boolean,
    hasSections: Boolean,
    hasFeatured: Boolean,
): Boolean = isInitialLoading && !hasSections && !hasFeatured

internal data class HomeErrorPresentation(
    val showOfflineBanner: Boolean,
    val showInlineError: Boolean,
    val showFullPageError: Boolean,
    val showEmptyCatalog: Boolean,
)

internal fun homeErrorPresentation(
    isLoading: Boolean,
    isOnline: Boolean,
    error: SourceException?,
    hasCatalogSections: Boolean,
    hasLocalContent: Boolean,
): HomeErrorPresentation {
    val hasContent = hasCatalogSections || hasLocalContent
    return HomeErrorPresentation(
        showOfflineBanner = !isOnline,
        showInlineError = error != null && hasContent,
        showFullPageError = !isLoading && !hasContent && error != null,
        showEmptyCatalog = !isLoading && !hasContent && error == null,
    )
}

internal fun PublicationStatus.labelZh(): String = when (this) {
    PublicationStatus.ONGOING -> "连载中"
    PublicationStatus.COMPLETED -> "已完结"
    PublicationStatus.HIATUS -> "休刊"
    PublicationStatus.CANCELLED -> "已取消"
    PublicationStatus.UNKNOWN -> "连载"
}
