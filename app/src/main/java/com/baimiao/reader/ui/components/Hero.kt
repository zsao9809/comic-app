package com.baimiao.reader.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.baimiao.reader.core.model.HistoryItem
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun ContinueReadingCard(
    history: HistoryItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    HeroSurface(
        modifier = modifier.testTag("continue_reading"),
        onClickLabel = "继续阅读 ${history.manga.title}",
        onClick = onClick,
    ) {
        HeroBody(
            coverUrl = history.manga.coverUrl,
            title = history.manga.title,
            kicker = "继续阅读",
            subtitle = history.chapter.displayTitle,
            detail = if (history.pageCount > 0) {
                "第 ${(history.pageIndex + 1).coerceAtMost(history.pageCount)} 页 / 共 ${history.pageCount} 页"
            } else {
                null
            },
            progress = history.progress,
        )
    }
}

@Composable
fun TodayPickCard(
    manga: Manga,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    HeroSurface(
        modifier = modifier.testTag("today_pick"),
        onClickLabel = "查看 ${manga.title}",
        onClick = onClick,
    ) {
        HeroBody(
            coverUrl = manga.coverUrl,
            title = manga.title,
            kicker = "最近上架",
            subtitle = null,
            detail = manga.author?.takeIf { it.isNotBlank() },
            progress = null,
        )
    }
}

@Composable
private fun HeroSurface(
    modifier: Modifier = Modifier,
    onClickLabel: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(5.dp))
            .background(EditorialIndigo)
            .semantics(mergeDescendants = true) {}
            .clickable(role = Role.Button, onClickLabel = onClickLabel, onClick = onClick),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val dot = 1.2.dp.toPx()
            val gap = 8.dp.toPx()
            var x = size.width - 104.dp.toPx()
            while (x < size.width) {
                var y = 18.dp.toPx()
                while (y < size.height) {
                    drawCircle(
                        color = Color(0xFFF3EFE3).copy(alpha = 0.08f),
                        radius = dot,
                        center = Offset(x, y),
                    )
                    y += gap
                }
                x += gap
            }
            drawCircle(
                color = Color(0xFFF3EFE3).copy(alpha = 0.06f),
                radius = size.minDimension * 0.52f,
                center = Offset(size.width * 0.94f, -size.height * 0.1f),
            )
        }
        content()
    }
}

@Composable
private fun HeroBody(
    coverUrl: String?,
    title: String,
    kicker: String,
    subtitle: String?,
    detail: String?,
    progress: Float?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MangaCover(
            coverUrl = coverUrl,
            title = title,
            modifier = Modifier
                .width(94.dp)
                .aspectRatio(2f / 3f),
            cornerDp = 2,
            contentDescription = null,
            retryClickable = false,
        )
        Spacer(Modifier.width(16.dp))
        Column(
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = kicker,
                style = MaterialTheme.typography.labelSmall,
                color = EditorialCream.copy(alpha = 0.76f),
            )
            Spacer(Modifier.height(7.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = EditorialCream,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = EditorialCream.copy(alpha = 0.76f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(12.dp))
            } else {
                Spacer(Modifier.height(12.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    if (progress != null) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .clip(CircleShape)
                                .background(EditorialCream.copy(alpha = 0.26f)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                                    .height(2.dp)
                                    .background(EditorialCream),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    if (!detail.isNullOrBlank()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = EditorialCream.copy(alpha = 0.66f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(EditorialCream),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = EditorialIndigo,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

private val EditorialIndigo = Color(0xFF263A57)
private val EditorialCream = Color(0xFFF6F2E8)
