package com.baimiao.reader.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.ImageFit
import com.baimiao.reader.ui.theme.BaimiaoSerif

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
    onTap: ((Offset) -> Unit)? = null,
    onZoomChanged: (Boolean) -> Unit = {},
    onRetryPage: (() -> Unit)? = null,
) {
    var scale by remember(page.imageUrl) { mutableFloatStateOf(1f) }
    var offset by remember(page.imageUrl) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var aspectRatio by remember(page.imageUrl) { mutableFloatStateOf(0.72f) }
    var loadState by remember(page.imageUrl) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
    var retryNonce by remember(page.imageUrl) { mutableIntStateOf(0) }
    val currentOnTap by rememberUpdatedState(onTap)

    fun clampOffset(candidate: Offset, newScale: Float): Offset {
        if (newScale <= 1.01f) return Offset.Zero
        val maxX = (containerSize.width * (newScale - 1f) / 2f).coerceAtLeast(0f)
        val maxY = (containerSize.height * (newScale - 1f) / 2f).coerceAtLeast(0f)
        return Offset(
            x = candidate.x.coerceIn(-maxX, maxX),
            y = candidate.y.coerceIn(-maxY, maxY),
        )
    }

    LaunchedEffect(scale) { onZoomChanged(scale > 1.01f) }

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
            .onSizeChanged { containerSize = it }
            .semantics {
                contentDescription = "第 $pageNumber 页，共 $totalPages 页"
                if (customAccessibilityActions.isNotEmpty()) {
                    customActions = customAccessibilityActions
                }
            }
            .pointerInput(page.imageUrl) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val shouldHandleTransform = pressedCount > 1 || scale > 1.01f
                        if (shouldHandleTransform) {
                            val zoomChange = event.calculateZoom()
                            val pan = event.calculatePan()
                            val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                            if (newScale != scale || (scale > 1.01f && pan != Offset.Zero)) {
                                scale = newScale
                                offset = clampOffset(offset + pan, newScale)
                                event.changes.forEach { change ->
                                    if (change.pressed || change.positionChanged()) change.consume()
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(page.imageUrl) {
                detectTapGestures(
                    onTap = { position -> currentOnTap?.invoke(position) },
                    onDoubleTap = { position ->
                        if (scale > 1.01f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                            val focus = Offset(
                                x = (containerSize.width / 2f - position.x) * (scale - 1f),
                                y = (containerSize.height / 2f - position.y) * (scale - 1f),
                            )
                            offset = clampOffset(focus, scale)
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .then(if (fillScreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(aspectRatio.coerceIn(0.02f, 20f)))
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y,
                    transformOrigin = TransformOrigin.Center,
                ),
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

        if (scale > 1.01f) {
            Text(
                text = "双指移动画面",
                style = MaterialTheme.typography.labelSmall,
                color = foreground.copy(alpha = 0.72f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 76.dp)
                    .background(Color.Black.copy(alpha = 0.36f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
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
            androidx.compose.foundation.layout.Spacer(Modifier.size(10.dp))
            TextButton(onClick = onRetry) {
                Text("重新加载", color = Color(0xFFF3EFE5))
            }
        }
    }
}

@Composable
fun ChapterEndPage(
    nextChapterTitle: String?,
    hasNext: Boolean,
    background: Color,
    foreground: Color,
    onNextChapter: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 42.dp),
        ) {
            Box(
                Modifier
                    .width(1.dp)
                    .size(width = 1.dp, height = 44.dp)
                    .background(foreground.copy(alpha = 0.25f)),
            )
            androidx.compose.foundation.layout.Spacer(Modifier.size(20.dp))
            Text(
                text = "本话完",
                color = foreground,
                fontFamily = BaimiaoSerif,
                fontSize = 38.sp,
                lineHeight = 48.sp,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
            Text(
                text = if (hasNext) "下一页，故事继续。" else "已经追上最新一话。",
                style = MaterialTheme.typography.bodyMedium,
                color = foreground.copy(alpha = 0.62f),
            )
            androidx.compose.foundation.layout.Spacer(Modifier.size(28.dp))
            if (hasNext) {
                Text(
                    text = nextChapterTitle ?: "下一话",
                    style = MaterialTheme.typography.titleMedium,
                    color = foreground.copy(alpha = 0.8f),
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .background(foreground, CircleShape)
                        .clickable(onClick = onNextChapter)
                        .padding(horizontal = 30.dp, vertical = 13.dp),
                ) {
                    Text(
                        text = "继续阅读",
                        style = MaterialTheme.typography.labelLarge,
                        color = background,
                    )
                }
            }
            androidx.compose.foundation.layout.Spacer(Modifier.size(12.dp))
            TextButton(onClick = onBack) {
                Text(
                    text = "返回",
                    color = foreground.copy(alpha = 0.66f),
                )
            }
        }
    }
}

private fun pageContentScale(fit: ImageFit): ContentScale = when (fit) {
    ImageFit.WIDTH -> ContentScale.Fit
    ImageFit.HEIGHT -> ContentScale.FillHeight
    ImageFit.ORIGINAL -> ContentScale.None
}

private val Size.isSpecified: Boolean
    get() = this != Size.Unspecified && width.isFinite() && height.isFinite()
