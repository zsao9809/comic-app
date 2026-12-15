package com.baimiao.reader.ui.screens.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.ui.components.MangaCover
import com.baimiao.reader.ui.theme.BaimiaoTheme

/**
 * Screen-layer manga card with the same look as [com.baimiao.reader.ui.components.MangaTile], but
 * the decorative cover is hidden from the accessibility tree so TalkBack announces the title once.
 */
@Composable
internal fun AccessibleMangaTile(
    manga: Manga,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showChapter: Boolean = true,
    coverWidthFraction: Float = 1f,
) {
    Column(
        modifier = modifier
            .testTag("manga_${manga.id}")
            .semantics(mergeDescendants = true) {}
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(coverWidthFraction)
                .aspectRatio(2f / 3f),
        ) {
            MangaCover(
                coverUrl = manga.coverUrl,
                title = manga.title,
                modifier = Modifier.fillMaxSize(),
                contentDescription = null,
                retryClickable = false,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = manga.title,
            style = MaterialTheme.typography.titleSmall,
            color = BaimiaoTheme.colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (showChapter) {
            val subtitle = manga.latestChapter?.takeIf { it.isNotBlank() }
                ?: manga.author?.takeIf { it.isNotBlank() }
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = BaimiaoTheme.colors.inkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
