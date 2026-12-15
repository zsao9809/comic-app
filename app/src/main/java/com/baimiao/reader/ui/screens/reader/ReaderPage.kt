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

/** The error overlay always paints a dark scrim, so its text/actions stay light regardless of background. */
internal val ReaderErrorOverlayInk = Color(0xFFF3EFE5)

@Composable
fun ReaderPage(
    page: ComicPage,
    chapterId: String,
    pageIndex: Int,
    pageNumber: Int,
    totalPages: Int,
    showPageNumber: Boolean = true,
    fit: ImageFit,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
    fillScreen: Boolean,
    customAccessibilityActions: List<CustomAccessibilityAction> = emptyList(),
    isRefreshing: Boolean = false,
    refreshVersion: Int = 0,
    onRetryPage: ((chapterId: String, pageIndex: Int) -> Unit)? = null,
) {
    var aspectRatio by remember(chapterId, pageIndex, fillScreen, page.width, page.height) {
        mutableFloatStateOf(pageInitialAspectRatio(page, fillScreen))
    }
    var loadState by remember(page.imageUrl, refreshVersion) {
        mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty)
    }
    var retryNonce by remember(page.imageUrl, refreshVersion) { mutableIntStateOf(0) }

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
        key(page.imageUrl, refreshVersion, retryNonce) {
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
                if (isRefreshing) {
                    PageRefreshing()
                } else {
                    PageLoadError(
                        onRetry = {
                            loadState = AsyncImagePainter.State.Loading(null)
                            retryNonce++
                            onRetryPage?.invoke(chapterId, pageIndex)
                        },
                    )
                }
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
                    color = foreground.copy(alpha = 0.78f),
                )
            }
        }
    }
}

@Composable
private fun PageLoadError(onRetry: () -> Unit) {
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
                color = ReaderErrorOverlayInk,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
            TextButton(onClick = onRetry) {
                Text("重试", color = ReaderErrorOverlayInk)
            }
        }
    }
}

@Composable
private fun PageRefreshing() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                color = ReaderErrorOverlayInk.copy(alpha = 0.92f),
                strokeWidth = 1.5.dp,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.size(10.dp))
            Text(
                text = "正在刷新页面…",
                style = MaterialTheme.typography.labelMedium,
                color = ReaderErrorOverlayInk,
            )
        }
    }
}

internal fun pageContentScale(fit: ImageFit): ContentScale = when (fit) {
    ImageFit.WIDTH -> ContentScale.Fit
    ImageFit.HEIGHT -> ContentScale.FillHeight
    ImageFit.ORIGINAL -> ContentScale.None
}

internal const val PAGED_PLACEHOLDER_ASPECT_RATIO = 0.72f
internal const val VERTICAL_PLACEHOLDER_ASPECT_RATIO = 0.5f

/**
 * Reserves a sensible placeholder height before an image's intrinsic size is known. Long strip
 * pages in vertical mode get a taller default so loading does not jump the scroll position.
 */
internal fun pageInitialAspectRatio(page: ComicPage, fillScreen: Boolean): Float {
    val width = page.width
    val height = page.height
    if (width != null && height != null && width > 0 && height > 0) {
        return (width.toFloat() / height.toFloat()).coerceIn(0.02f, 20f)
    }
    return if (fillScreen) PAGED_PLACEHOLDER_ASPECT_RATIO else VERTICAL_PLACEHOLDER_ASPECT_RATIO
}

internal val Size.isSpecified: Boolean
    get() = this != Size.Unspecified && width.isFinite() && height.isFinite()
