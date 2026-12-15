package com.baimiao.reader.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.baimiao.reader.ui.theme.BaimiaoSerif
import com.baimiao.reader.ui.theme.BaimiaoTheme
import kotlin.math.absoluteValue

private val placeholderPalette = listOf(
    Color(0xFF263A57),
    Color(0xFF345448),
    Color(0xFF6D3A32),
    Color(0xFF3C4853),
    Color(0xFF5A5140),
    Color(0xFF414556),
)

@Composable
fun MangaCover(
    coverUrl: String?,
    title: String,
    modifier: Modifier = Modifier,
    cornerDp: Int = 3,
    contentScale: ContentScale = ContentScale.Crop,
    contentDescription: String? = "《$title》封面",
    retryClickable: Boolean = true,
) {
    val fallbackDescription = contentDescription
    val color = remember(title) {
        placeholderPalette[title.fold(0) { acc, ch -> acc + ch.code }.absoluteValue % placeholderPalette.size]
    }
    val shape = RoundedCornerShape(cornerDp.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(color)
            .border(0.5.dp, BaimiaoTheme.colors.ink.copy(alpha = 0.14f), shape),
    ) {
        // A quiet geometric fallback also covers the frame while a remote image decodes.
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                color = Color(0xFFF3EFE3).copy(alpha = 0.16f),
                radius = size.minDimension * 0.42f,
                center = Offset(size.width * 0.74f, size.height * 0.25f),
            )
            drawLine(
                color = Color(0xFFF3EFE3).copy(alpha = 0.2f),
                start = Offset(size.width * 0.18f, size.height * 0.8f),
                end = Offset(size.width * 0.82f, size.height * 0.64f),
                strokeWidth = 1.dp.toPx(),
            )
        }
        Text(
            text = title.take(1),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 10.dp, bottom = 8.dp)
                .clearAndSetSemantics {},
            color = BaimiaoTheme.colors.paperRaised.copy(alpha = 0.28f),
            fontFamily = BaimiaoSerif,
            fontSize = 38.sp,
            lineHeight = 42.sp,
        )
        if (!coverUrl.isNullOrBlank()) {
            var failed by remember(coverUrl) { mutableStateOf(false) }
            var retryNonce by remember(coverUrl) { mutableIntStateOf(0) }
            key(retryNonce) {
                AsyncImage(
                    model = coverUrl,
                    contentDescription = if (failed) null else fallbackDescription,
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize(),
                    onState = { state ->
                        failed = state is AsyncImagePainter.State.Error
                    },
                )
            }
            if (failed && retryClickable) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(48.dp)
                        .clickable(role = Role.Button) {
                            failed = false
                            retryNonce++
                        }
                        .semantics { this.contentDescription = "重新加载《$title》封面" },
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(6.dp)
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(BaimiaoTheme.colors.ink.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            tint = BaimiaoTheme.colors.paperRaised,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .clearAndSetSemantics {
                        if (fallbackDescription != null) {
                            this.contentDescription = fallbackDescription
                        }
                    },
            )
        }
    }
}
