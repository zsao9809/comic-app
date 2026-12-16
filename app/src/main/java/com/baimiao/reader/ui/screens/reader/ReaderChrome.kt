package com.baimiao.reader.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ImageFit
import com.baimiao.reader.core.model.ReaderBackground
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.ReaderSettings
import com.baimiao.reader.core.model.ReadingDirection
import com.baimiao.reader.ui.theme.BaimiaoSerif

@Composable
fun ReaderChrome(
    state: ReaderUiState,
    background: Color,
    foreground: Color,
    accent: Color,
    atEndPage: Boolean,
    controls: ReaderControls,
    mode: ReaderMode,
    onBack: () -> Unit,
    onOpenChapters: () -> Unit,
    onOpenSettings: () -> Unit,
    showPageNumber: Boolean,
    modifier: Modifier = Modifier,
    onRetryCatalog: () -> Unit = {},
    onInteraction: () -> Unit = {},
    onScrubbingChanged: (Boolean) -> Unit = {},
) {
    val total = controls.totalPages.coerceAtLeast(1)
    val page = if (atEndPage) total else (controls.currentPage + 1).coerceIn(1, total)
    val pageButtonsEnabled = controls.totalPages > 0
    val isVertical = mode == ReaderMode.VERTICAL
    val isRtl = state.readerSettings.direction == ReadingDirection.RIGHT_TO_LEFT
    val previousIcon = when {
        isVertical -> Icons.Outlined.KeyboardArrowUp
        isRtl -> Icons.Outlined.ChevronRight
        else -> Icons.Outlined.ChevronLeft
    }
    val nextIcon = when {
        isVertical -> Icons.Outlined.KeyboardArrowDown
        isRtl -> Icons.Outlined.ChevronLeft
        else -> Icons.Outlined.ChevronRight
    }
    val previousDescription = if (isVertical) "向上翻页" else "上一页"
    val nextDescription = if (isVertical) "向下翻页" else "下一页"
    val catalogNotice = when {
        state.isCatalogLoading ->
            if (state.isLocalOnly) "正在加载完整章节列表…" else "正在加载章节列表…"
        state.isLocalOnly -> "仅显示已下载章节"
        state.catalogFailed -> "后续章节加载失败"
        else -> null
    }
    val showCatalogRetry = !state.isCatalogLoading && (state.catalogFailed || state.isLocalOnly)
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(background.copy(alpha = 0.92f), background.copy(alpha = 0.55f), Color.Transparent),
                    ),
                )
                .pointerInput(Unit) { detectTapGestures(onTap = {}) }
                .displayCutoutPadding()
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        onInteraction()
                        onBack()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("reader_back"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                        tint = foreground,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                ) {
                    Text(
                        text = state.manga?.title.orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        color = foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = state.currentChapter?.displayTitle.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = foreground.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (state.isLocal) {
                    Text(
                        text = "离线",
                        style = MaterialTheme.typography.labelSmall,
                        color = foreground.copy(alpha = 0.86f),
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .border(0.7.dp, foreground.copy(alpha = 0.22f), CircleShape)
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
                IconButton(
                    onClick = {
                        onInteraction()
                        onOpenChapters()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("reader_chapters"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FormatListBulleted,
                        contentDescription = "章节目录",
                        tint = foreground,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = {
                        onInteraction()
                        onOpenSettings()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("reader_settings"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = "阅读设置",
                        tint = foreground,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, background.copy(alpha = 0.88f), background.copy(alpha = 0.98f)),
                    ),
                )
                .pointerInput(Unit) { detectTapGestures(onTap = {}) }
                .displayCutoutPadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(top = 42.dp, bottom = 10.dp),
        ) {
            if (catalogNotice != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = catalogNotice,
                        style = MaterialTheme.typography.labelSmall,
                        color = foreground.copy(alpha = 0.78f),
                        modifier = Modifier.weight(1f),
                    )
                    if (showCatalogRetry) {
                        TextButton(
                            onClick = {
                                onInteraction()
                                onRetryCatalog()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Text(
                                text = "重试",
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                            )
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showPageNumber) {
                    Text(
                        text = if (atEndPage) "本话完" else "第 $page 页 / 共 $total 页",
                        style = MaterialTheme.typography.labelMedium,
                        color = foreground,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Text(
                    text = state.currentChapter?.number?.let { "第 $it 话" }.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = foreground.copy(alpha = 0.86f),
                )
            }
            Spacer(Modifier.height(3.dp))
            if (controls.totalPages > 1) {
                var scrubValue by remember(controls.currentPage, controls.totalPages, atEndPage) {
                    mutableFloatStateOf(
                        if (atEndPage) {
                            (controls.totalPages - 1).coerceAtLeast(0).toFloat()
                        } else {
                            controls.currentPage.coerceAtMost(controls.totalPages - 1).toFloat()
                        },
                    )
                }
                var sliderScrubbing by remember { mutableStateOf(false) }
                val scrubPage = (scrubValue.roundToInt() + 1).coerceIn(1, total)
                Slider(
                    value = scrubValue,
                    onValueChange = { value ->
                        if (!sliderScrubbing) {
                            sliderScrubbing = true
                            onScrubbingChanged(true)
                            onInteraction()
                        }
                        scrubValue = value
                    },
                    onValueChangeFinished = {
                        if (sliderScrubbing) {
                            sliderScrubbing = false
                            onScrubbingChanged(false)
                        }
                        onInteraction()
                        controls.onSeek(scrubValue.roundToInt())
                    },
                    valueRange = 0f..(controls.totalPages - 1).toFloat(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .semantics {
                            contentDescription = "阅读进度"
                            stateDescription = "第 $scrubPage 页，共 $total 页"
                        },
                    colors = SliderDefaults.colors(
                        thumbColor = foreground,
                        activeTrackColor = foreground,
                        inactiveTrackColor = foreground.copy(alpha = 0.24f),
                    ),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.5.dp)
                        .background(foreground.copy(alpha = 0.24f), CircleShape),
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when {
                        mode == ReaderMode.PAGED &&
                            state.readerSettings.direction == ReadingDirection.RIGHT_TO_LEFT ->
                            "左右翻页 · 从右到左"
                        mode == ReaderMode.PAGED -> "左右翻页 · 从左到右"
                        else -> "上下滚动"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = foreground.copy(alpha = 0.78f),
                    modifier = Modifier.weight(1f),
                )
                Row(
                    modifier = Modifier.offset(x = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            onInteraction()
                            controls.onPrevious()
                        },
                        enabled = pageButtonsEnabled && controls.canGoPrevious,
                    ) {
                        Icon(
                            imageVector = previousIcon,
                            contentDescription = previousDescription,
                            tint = foreground.copy(alpha = 0.82f),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    IconButton(
                        onClick = {
                            onInteraction()
                            controls.onNext()
                        },
                        enabled = pageButtonsEnabled && controls.canGoNext,
                    ) {
                        Icon(
                            imageVector = nextIcon,
                            contentDescription = nextDescription,
                            tint = foreground.copy(alpha = 0.82f),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ReaderChapterSheet(
    chapters: List<Chapter>,
    currentChapterId: String?,
    background: Color,
    foreground: Color,
    accent: Color,
    onSelect: (Chapter) -> Unit,
    onDismiss: () -> Unit,
    catalogFailed: Boolean = false,
    isLocalOnly: Boolean = false,
    isCatalogLoading: Boolean = false,
    onRetryCatalog: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val currentIndex = chapters.indexOfFirst { it.id == currentChapterId }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentIndex)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = background,
        contentColor = foreground,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .width(28.dp)
                    .height(2.dp)
                    .background(foreground.copy(alpha = 0.24f), CircleShape),
            )
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "目录",
                style = MaterialTheme.typography.headlineSmall,
                color = foreground,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "共 ${chapters.size} 话",
                style = MaterialTheme.typography.labelSmall,
                color = foreground.copy(alpha = 0.8f),
            )
        }
        if (catalogFailed || isLocalOnly) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when {
                        isCatalogLoading -> "正在加载完整章节列表…"
                        isLocalOnly -> "仅显示已下载章节"
                        else -> "后续章节加载失败"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = foreground.copy(alpha = 0.82f),
                    modifier = Modifier.weight(1f),
                )
                if (onRetryCatalog != null && !isCatalogLoading) {
                    TextButton(onClick = onRetryCatalog) {
                        Text("重试", color = accent)
                    }
                }
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 540.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) {
            itemsIndexed(chapters, key = { _, chapter -> chapter.id }) { index, chapter ->
                val selected = chapter.id == currentChapterId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(chapter) }
                        .padding(horizontal = 10.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .width(2.dp)
                            .height(18.dp)
                            .background(if (selected) accent else Color.Transparent),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = chapter.displayTitle,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (selected) foreground else foreground.copy(alpha = 0.84f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = listOfNotNull(
                                chapter.scanlationGroup,
                                chapter.pageCount.takeIf { it > 0 }?.let { "$it 页" },
                            ).joinToString("  "),
                            style = MaterialTheme.typography.labelSmall,
                            color = foreground.copy(alpha = 0.74f),
                            maxLines = 1,
                        )
                    }
                    if (selected) {
                        Text(
                            text = "在读",
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp)
                        .height(0.6.dp)
                        .background(foreground.copy(alpha = 0.08f)),
                )
            }
            item { Spacer(Modifier.navigationBarsPadding().height(16.dp)) }
        }
    }
}

@Composable
fun ReaderSettingsSheet(
    settings: ReaderSettings,
    background: Color,
    foreground: Color,
    sheetColor: Color,
    onMode: (ReaderMode) -> Unit,
    onDirection: (ReadingDirection) -> Unit,
    onBackground: (ReaderBackground) -> Unit,
    onImageFit: (ImageFit) -> Unit,
    onPreloadPages: (Int) -> Unit,
    onPageGap: (Int) -> Unit,
    onShowPageNumber: (Boolean) -> Unit,
    onKeepScreenOn: (Boolean) -> Unit,
    onDataSaver: (Boolean) -> Unit,
    onBrightness: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetColor,
        contentColor = foreground,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .width(28.dp)
                    .height(2.dp)
                    .background(foreground.copy(alpha = 0.24f), CircleShape),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 22.dp)
                .padding(bottom = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "阅读设置",
                    style = MaterialTheme.typography.headlineSmall,
                    color = foreground,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "关闭",
                        tint = foreground.copy(alpha = 0.82f),
                    )
                }
            }
            Text(
                text = "修改会立即生效，也会成为下次阅读的默认设置。",
                style = MaterialTheme.typography.bodySmall,
                color = foreground.copy(alpha = 0.8f),
            )
            Spacer(Modifier.height(22.dp))
            ReaderSettingLabel("阅读方式", foreground)
            Spacer(Modifier.height(9.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReaderChoice("纵向滚动", settings.mode == ReaderMode.VERTICAL, background, foreground) {
                    onMode(ReaderMode.VERTICAL)
                }
                ReaderChoice("左右翻页", settings.mode == ReaderMode.PAGED, background, foreground) {
                    onMode(ReaderMode.PAGED)
                }
            }
            if (settings.mode == ReaderMode.PAGED) {
                Spacer(Modifier.height(18.dp))
                ReaderSettingLabel("翻页方向", foreground)
                Spacer(Modifier.height(9.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReaderChoice("从左到右", settings.direction == ReadingDirection.LEFT_TO_RIGHT, background, foreground) {
                        onDirection(ReadingDirection.LEFT_TO_RIGHT)
                    }
                    ReaderChoice("从右到左", settings.direction == ReadingDirection.RIGHT_TO_LEFT, background, foreground) {
                        onDirection(ReadingDirection.RIGHT_TO_LEFT)
                    }
                }
                Spacer(Modifier.height(18.dp))
                ReaderSettingLabel("预加载页数", foreground)
                Spacer(Modifier.height(9.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (count in 0..4) {
                        ReaderChoice(
                            label = if (count == 0) "不预加载" else "$count 页",
                            selected = settings.preloadPages == count,
                            background = background,
                            foreground = foreground,
                        ) {
                            onPreloadPages(count)
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "纵向滚动会自动预加载下一话，无需单独设置预加载页数。",
                    style = MaterialTheme.typography.labelSmall,
                    color = foreground.copy(alpha = 0.8f),
                )
            }
            Spacer(Modifier.height(18.dp))
            ReaderSettingLabel("阅读背景", foreground)
            Spacer(Modifier.height(9.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReaderChoice("夜色", settings.background == ReaderBackground.NIGHT, background, foreground) {
                    onBackground(ReaderBackground.NIGHT)
                }
                ReaderChoice("纸色", settings.background == ReaderBackground.PAPER, background, foreground) {
                    onBackground(ReaderBackground.PAPER)
                }
                ReaderChoice("纯黑", settings.background == ReaderBackground.BLACK, background, foreground) {
                    onBackground(ReaderBackground.BLACK)
                }
            }
            if (settings.mode == ReaderMode.PAGED) {
                Spacer(Modifier.height(18.dp))
                ReaderSettingLabel("图片显示", foreground)
                Spacer(Modifier.height(9.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReaderChoice("完整页面", settings.imageFit == ImageFit.WIDTH, background, foreground) {
                        onImageFit(ImageFit.WIDTH)
                    }
                    ReaderChoice("填满高度", settings.imageFit == ImageFit.HEIGHT, background, foreground) {
                        onImageFit(ImageFit.HEIGHT)
                    }
                }
            } else {
                Spacer(Modifier.height(18.dp))
                ReaderSettingLabel("页面间距", foreground)
                Spacer(Modifier.height(9.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReaderChoice("无缝", settings.pageGap == 0, background, foreground) {
                        onPageGap(0)
                    }
                    ReaderChoice("窄", settings.pageGap == 8, background, foreground) {
                        onPageGap(8)
                    }
                    ReaderChoice("宽", settings.pageGap == 16, background, foreground) {
                        onPageGap(16)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            ReaderSettingLabel("屏幕亮度", foreground)
            Spacer(Modifier.height(9.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = readerBrightnessLabel(settings.brightness),
                    style = MaterialTheme.typography.labelSmall,
                    color = foreground.copy(alpha = 0.84f),
                    modifier = Modifier.weight(1f),
                )
                ReaderChoice(
                    label = "跟随系统",
                    selected = settings.brightness < 0f,
                    background = background,
                    foreground = foreground,
                ) {
                    onBrightness(-1f)
                }
            }
            Spacer(Modifier.height(4.dp))
            ReaderBrightnessSlider(
                brightness = settings.brightness,
                thumbColor = foreground,
                activeTrackColor = foreground,
                inactiveTrackColor = foreground.copy(alpha = 0.26f),
                onBrightnessChange = onBrightness,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(18.dp))
            ReaderSettingLabel("阅读时", foreground)
            ReaderToggleRow(
                title = "保持屏幕常亮",
                checked = settings.keepScreenOn,
                background = background,
                foreground = foreground,
                onCheckedChange = onKeepScreenOn,
            )
            ReaderToggleRow(
                title = "使用省流图片",
                subtitle = "仅在使用 MangaDex 内容源时生效；咚漫及其他内容源会忽略此选项。",
                checked = settings.dataSaver,
                background = background,
                foreground = foreground,
                onCheckedChange = onDataSaver,
            )
            ReaderToggleRow(
                title = "显示页码",
                checked = settings.showPageNumber,
                background = background,
                foreground = foreground,
                onCheckedChange = onShowPageNumber,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "提示：双击页面可放大，双指移动查看细节；再次双击还原。",
                style = MaterialTheme.typography.labelSmall,
                color = foreground.copy(alpha = 0.8f),
            )
        }
    }
}

@Composable
private fun ReaderSettingLabel(label: String, foreground: Color) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = foreground.copy(alpha = 0.82f),
    )
}

@Composable
private fun ReaderToggleRow(
    title: String,
    checked: Boolean,
    background: Color,
    foreground: Color,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = foreground,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = foreground.copy(alpha = 0.8f),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = background,
                checkedTrackColor = foreground,
                uncheckedThumbColor = foreground.copy(alpha = 0.86f),
                uncheckedTrackColor = foreground.copy(alpha = 0.2f),
                uncheckedBorderColor = foreground.copy(alpha = 0.4f),
            ),
        )
    }
}

@Composable
private fun ReaderChoice(
    label: String,
    selected: Boolean,
    background: Color,
    foreground: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .background(
                if (selected) foreground else Color.Transparent,
                RoundedCornerShape(3.dp),
            )
            .border(
                0.8.dp,
                if (selected) foreground else foreground.copy(alpha = 0.24f),
                RoundedCornerShape(3.dp),
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) background else foreground.copy(alpha = 0.84f),
            textAlign = TextAlign.Center,
        )
    }
}
