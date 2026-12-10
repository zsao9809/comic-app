package com.baimiao.reader.ui.screens.home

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.core.model.HomeSection
import com.baimiao.reader.core.model.LibraryItem
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.ui.components.BrandHeader
import com.baimiao.reader.ui.components.ContinueReadingCard
import com.baimiao.reader.ui.components.ErrorState
import com.baimiao.reader.ui.components.MangaCover
import com.baimiao.reader.ui.components.MangaTile
import com.baimiao.reader.ui.components.OfflineBanner
import com.baimiao.reader.ui.LocalIsOnline
import com.baimiao.reader.ui.components.SectionHeader
import com.baimiao.reader.ui.components.TodayPickCard
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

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

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = viewModel::refresh,
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_screen"),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            item(key = "header") {
                HomeHeader(
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(
                            start = BaimiaoSpacing.page,
                            end = BaimiaoSpacing.page,
                            top = 10.dp,
                            bottom = 18.dp,
                        ),
                    onSearch = onOpenExplore,
                )
            }

            val inlineError = state.error
            if (inlineError != null && (state.sections.isNotEmpty() || state.continueReading != null)) {
                item(key = "inline-error") {
                    InlineErrorBanner(
                        error = inlineError,
                        onRetry = viewModel::refresh,
                        modifier = Modifier.padding(horizontal = BaimiaoSpacing.page),
                    )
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
                        HeroSkeleton(modifier = Modifier.padding(horizontal = BaimiaoSpacing.page))
                    }
                }
            }

            if (state.isLoading && state.sections.isEmpty()) {
                item(key = "loading-sections") { HomeLoadingSkeleton() }
            }

            if (state.updates.isNotEmpty()) {
                item(key = "updates-header") {
                    SectionHeader(
                        title = "书架",
                        subtitle = "${state.updates.size} 本收藏，接着上次读",
                        actionLabel = "书架",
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

            state.sections.forEachIndexed { index, section ->
                item(key = "section-header-${section.id}") {
                    SectionHeader(
                        title = section.title,
                        subtitle = section.subtitle,
                        actionLabel = if (index == state.sections.lastIndex) "更多" else null,
                        onAction = if (index == state.sections.lastIndex) onOpenExplore else null,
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

            val fatalError = state.error
            if (!state.isLoading && state.sections.isEmpty() && fatalError != null) {
                item(key = "error-state") {
                    ErrorState(
                        message = fatalError.toUserMessage(),
                        onRetry = viewModel::refresh,
                        modifier = Modifier.padding(top = 36.dp),
                    )
                }
            } else if (!state.isLoading && state.sections.isEmpty()) {
                item(key = "empty-catalog") {
                    com.baimiao.reader.ui.components.EmptyState(
                        title = "今天还没有更新",
                        body = "内容源暂时没有新的中文作品。稍后再来，或去发现页换一组筛选条件。",
                        actionLabel = "去发现",
                        onAction = onOpenExplore,
                    )
                }
            }

            item(key = "footer") {
                HomeFooter(
                    isDemo = state.isDemo,
                    modifier = Modifier.padding(
                        start = BaimiaoSpacing.page,
                        end = BaimiaoSpacing.page,
                        top = 36.dp,
                    ),
                )
            }
        }
    }
}

@Composable
private fun HomeHeader(
    modifier: Modifier = Modifier,
    onSearch: () -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        BrandHeader(
            trailing = {
                IconButton(
                    onClick = onSearch,
                    modifier = Modifier.testTag("home_search"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = "搜索漫画",
                        tint = BaimiaoTheme.colors.ink,
                    )
                }
            },
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = LocalDate.now().format(
                DateTimeFormatter.ofPattern("M月d日 EEE", Locale.SIMPLIFIED_CHINESE),
            ),
            style = MaterialTheme.typography.labelSmall,
            color = BaimiaoTheme.colors.inkFaint,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "今天，读点什么",
            style = MaterialTheme.typography.headlineMedium,
            color = BaimiaoTheme.colors.ink,
        )
    }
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
                    MangaTile(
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
            MangaTile(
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
        MangaCover(
            coverUrl = item.manga.coverUrl,
            title = item.manga.title,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f),
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = item.manga.title,
            style = MaterialTheme.typography.labelLarge,
            color = BaimiaoTheme.colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = item.manga.latestChapter?.let { "更新至 $it" } ?: item.manga.status.labelZh(),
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
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = error.toUserMessage(),
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.seal,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "重试",
            style = MaterialTheme.typography.labelLarge,
            color = BaimiaoTheme.colors.seal,
            modifier = Modifier
                .padding(start = 12.dp)
                .clickable(onClick = onRetry)
                .padding(4.dp),
        )
    }
}

@Composable
private fun HomeFooter(
    isDemo: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.6.dp)
                .background(BaimiaoTheme.colors.rule),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = if (isDemo) {
                "演示书库 · 原创示例内容"
            } else {
                "内容来自 MangaDex 公共 API · 支持创作者与正版平台"
            },
            style = MaterialTheme.typography.labelSmall,
            color = BaimiaoTheme.colors.inkFaint,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "白描不托管漫画，也不内置第三方盗版站点。",
            style = MaterialTheme.typography.labelSmall,
            color = BaimiaoTheme.colors.inkFaint,
        )
    }
}

internal fun PublicationStatus.labelZh(): String = when (this) {
    PublicationStatus.ONGOING -> "连载中"
    PublicationStatus.COMPLETED -> "已完结"
    PublicationStatus.HIATUS -> "休刊"
    PublicationStatus.CANCELLED -> "已取消"
    PublicationStatus.UNKNOWN -> "连载"
}

internal fun SourceException.toUserMessage(): String = when (this) {
    is SourceException.Network -> "网络连接失败，请检查网络后再试。"
    is SourceException.Timeout -> "这次加载有点慢，请稍后重试。"
    is SourceException.RateLimited -> "请求太频繁了，休息一会儿再试。"
    is SourceException.Http -> when (code) {
        404 -> "这本漫画不存在或已经下架。"
        in 500..599 -> "漫画源暂时不可用，请稍后重试。"
        else -> "加载失败（错误码 $code）。"
    }
    is SourceException.NotFound -> "没有找到这本漫画。"
    is SourceException.Parse -> "数据格式异常，请稍后重试。"
    is SourceException.Cancelled -> "请求已取消。"
    is SourceException.Unknown -> "出现了意外问题，请稍后重试。"
}
