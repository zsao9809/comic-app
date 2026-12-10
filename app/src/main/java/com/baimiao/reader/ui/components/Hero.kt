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
import androidx.compose.ui.text.font.FontWeight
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
        onClick = onClick,
    ) {
        HeroBody(
            coverUrl = history.manga.coverUrl,
            title = history.manga.title,
            kicker = "继续阅读",
            subtitle = history.chapter.displayTitle,
            detail = if (history.pageCount > 0) {
                "第 ${(history.pageIndex + 1).coerceAtMost(history.pageCount)} / ${history.pageCount} 页"
            } else {
                null
            },
            progress = history.progress,
            actionContentDescription = "继续阅读 ${history.manga.title}",
        )
    }
}

@Composable
fun TodayPickCard(
    manga: Manga,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    HeroSurface(modifier = modifier.testTag("today_pick"), onClick = onClick) {
        HeroBody(
            coverUrl = manga.coverUrl,
            title = manga.title,
            kicker = "今日之选",
            subtitle = manga.description?.replace('\n', ' ')
                ?.takeIf { it.isNotBlank() }
                ?: manga.author.orEmpty(),
            detail = listOfNotNull(
                manga.author?.takeIf { it.isNotBlank() },
                manga.status.labelZh(),
            ).joinToString("  "),
            progress = null,
            actionContentDescription = "查看 ${manga.title}",
            actionLabel = "查看作品",
        )
    }
}

@Composable
private fun HeroSurface(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(5.dp))
            .background(BaimiaoTheme.colors.indigo)
            .clickable(role = Role.Button, onClick = onClick),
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
    actionContentDescription: String,
    actionLabel: String? = null,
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
        )
        Spacer(Modifier.width(16.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .height(132.dp),
        ) {
            Text(
                text = kicker,
                style = MaterialTheme.typography.labelSmall,
                color = BaimiaoTheme.colors.onIndigo.copy(alpha = 0.72f),
            )
            Spacer(Modifier.height(7.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = BaimiaoTheme.colors.onIndigo,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.onIndigo.copy(alpha = 0.72f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    if (progress != null) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .clip(CircleShape)
                                .background(BaimiaoTheme.colors.onIndigo.copy(alpha = 0.24f)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                                    .height(2.dp)
                                    .background(BaimiaoTheme.colors.onIndigo),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    if (!detail.isNullOrBlank()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = BaimiaoTheme.colors.onIndigo.copy(alpha = 0.64f),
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
                        .background(BaimiaoTheme.colors.onIndigo),
                    contentAlignment = Alignment.Center,
                ) {
                    if (actionLabel != null) {
                        Text(
                            text = "›",
                            color = BaimiaoTheme.colors.indigo,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = actionContentDescription,
                            tint = BaimiaoTheme.colors.indigo,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun com.baimiao.reader.core.model.PublicationStatus.labelZh(): String = when (this) {
    com.baimiao.reader.core.model.PublicationStatus.ONGOING -> "连载中"
    com.baimiao.reader.core.model.PublicationStatus.COMPLETED -> "已完结"
    com.baimiao.reader.core.model.PublicationStatus.HIATUS -> "休刊"
    com.baimiao.reader.core.model.PublicationStatus.CANCELLED -> "已取消"
    com.baimiao.reader.core.model.PublicationStatus.UNKNOWN -> ""
}
