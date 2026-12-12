package com.baimiao.reader.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.ImageFit

@Composable
fun ReaderPage(
    page: ComicPage,
    pageNumber: Int,
    totalPages: Int,
    showPageNumber: Boolean = true,
    fit: ImageFit,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
    fillScreen: Boolean,
    customAccessibilityActions: List<CustomAccessibilityAction> = emptyList(),
    onRetryPage: (() -> Unit)? = null,
) {
    var aspectRatio by remember(page.imageUrl) { mutableFloatStateOf(0.72f) }
    var loadState by remember(page.imageUrl) {
        mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty)
    }
    var retryNonce by remember(page.imageUrl) { mutableIntStateOf(0) }

    val layoutModifier = if (fillScreen) {
        Modifier.fillMaxSize()
    } else {
        Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio.coerceIn(0.02f, 20f))
    }

    Box(
        modifier = modifier
            .then(layoutModifier)
            .background(background)
            .clipToBounds()
            .semantics {
                contentDescription = "第 $pageNumber 页，共 $totalPages 页"
                if (customAccessibilityActions.isNotEmpty()) {
                    customActions = customAccessibilityActions
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        key(retryNonce) {
            AsyncImage(
                model = page.imageUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = pageContentScale(fit),
                onState = { state ->
                    loadState = state
                    if (state is AsyncImagePainter.State.Success) {
                        val intrinsic = state.painter.intrinsicSize
                        if (intrinsic.isSpecified && intrinsic.width > 0f && intrinsic.height > 0f) {
                            aspectRatio = intrinsic.width / intrinsic.height
                        }
                    }
                },
            )
        }

        when (val state = loadState) {
            AsyncImagePainter.State.Empty -> {
                PageLoading(foreground = foreground, pageNumber = pageNumber, showPageNumber = showPageNumber)
            }
            is AsyncImagePainter.State.Loading -> {
                PageLoading(foreground = foreground, pageNumber = pageNumber, showPageNumber = showPageNumber)
            }
            is AsyncImagePainter.State.Error -> {
                PageLoadError(
                    foreground = foreground,
                    onRetry = {
                        loadState = AsyncImagePainter.State.Loading(null)
                        retryNonce++
                        onRetryPage?.invoke()
                    },
                )
            }
            is AsyncImagePainter.State.Success -> Unit
        }
    }
}

@Composable
private fun PageLoading(foreground: Color, pageNumber: Int, showPageNumber: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x33000000)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                color = foreground.copy(alpha = 0.8f),
                strokeWidth = 1.5.dp,
            )
            if (showPageNumber) {
                androidx.compose.foundation.layout.Spacer(Modifier.size(10.dp))
                Text(
                    text = "第 $pageNumber 页",
                    style = MaterialTheme.typography.labelSmall,
                    color = foreground.copy(alpha = 0.55f),
                )
            }
        }
    }
}

@Composable
private fun PageLoadError(foreground: Color, onRetry: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "这一页没有加载出来",
                style = MaterialTheme.typography.titleMedium,
                color = Color(0xFFF3EFE5),
            )
            androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
            TextButton(onClick = onRetry) {
                Text("重试", color = foreground)
            }
        }
    }
}

internal fun pageContentScale(fit: ImageFit): ContentScale = when (fit) {
    ImageFit.WIDTH -> ContentScale.Fit
    ImageFit.HEIGHT -> ContentScale.FillHeight
    ImageFit.ORIGINAL -> ContentScale.None
}

internal val Size.isSpecified: Boolean
    get() = this != Size.Unspecified && width.isFinite() && height.isFinite()
