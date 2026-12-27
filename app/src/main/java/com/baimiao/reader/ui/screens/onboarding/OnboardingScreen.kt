package com.baimiao.reader.ui.screens.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.core.view.WindowCompat
import androidx.compose.ui.unit.dp
import com.baimiao.reader.BuildConfig
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.ReadingDirection
import com.baimiao.reader.core.model.ThemeMode
import com.baimiao.reader.ui.components.BaimiaoOptionChip
import com.baimiao.reader.ui.components.BaimiaoPageFrame
import com.baimiao.reader.ui.components.BaimiaoPrimaryButton
import com.baimiao.reader.ui.components.SealMark
import com.baimiao.reader.ui.theme.BaimiaoSerif
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme
import android.app.Activity

@Composable
fun OnboardingScreen(
    initialThemeMode: ThemeMode,
    initialReaderMode: ReaderMode,
    initialDirection: ReadingDirection,
    onThemeSelected: (ThemeMode) -> Unit,
    onReaderModeSelected: (ReaderMode) -> Unit,
    onDirectionSelected: (ReadingDirection) -> Unit,
    onFinish: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var themeMode by rememberSaveable { mutableStateOf(initialThemeMode) }
    var readerMode by rememberSaveable { mutableStateOf(initialReaderMode) }
    var direction by rememberSaveable { mutableStateOf(initialDirection) }
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    val isDarkTheme = BaimiaoTheme.colors.isDark

    // The welcome artwork is a dark surface regardless of app theme.
    SideEffect {
        val activity = view.context as? Activity
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = step == 1 && !isDarkTheme
        controller?.isAppearanceLightNavigationBars = !isDarkTheme
    }
    DisposableEffect(Unit) {
        onDispose {
            val activity = view.context as? Activity
            val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
            controller?.isAppearanceLightStatusBars = !isDarkTheme
            controller?.isAppearanceLightNavigationBars = !isDarkTheme
        }
    }

    BackHandler(enabled = step == 1) { step = 0 }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper),
    ) {
        BaimiaoPageFrame(modifier = Modifier.testTag("onboarding_screen")) {
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    if (targetState > initialState) {
                        (slideInHorizontally(tween(320)) { it / 4 } + fadeIn(tween(260)))
                            .togetherWith(
                                slideOutHorizontally(tween(240)) { -it / 5 } + fadeOut(tween(160)),
                            )
                    } else {
                        (slideInHorizontally(tween(300)) { -it / 4 } + fadeIn(tween(240)))
                            .togetherWith(
                                slideOutHorizontally(tween(220)) { it / 5 } + fadeOut(tween(160)),
                            )
                    }
                },
                label = "onboarding-step",
                modifier = Modifier.fillMaxSize(),
            ) { currentStep ->
                if (currentStep == 0) {
                    WelcomeStep(
                        onNext = { step = 1 },
                        onSkip = onFinish,
                    )
                } else {
                    SetupStep(
                        themeMode = themeMode,
                        readerMode = readerMode,
                        direction = direction,
                        onThemeSelected = {
                            themeMode = it
                            onThemeSelected(it)
                        },
                        onReaderModeSelected = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            readerMode = it
                            onReaderModeSelected(it)
                        },
                        onDirectionSelected = {
                            direction = it
                            onDirectionSelected(it)
                        },
                        onFinish = onFinish,
                        onBack = { step = 0 },
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeStep(
    onNext: () -> Unit,
    onSkip: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding(),
    ) {
        OnboardingArtwork(
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp),
            onSkip = onSkip,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(BaimiaoTheme.colors.paper)
                .padding(horizontal = 28.dp)
                .padding(top = 26.dp, bottom = 24.dp),
        ) {
            Text(
                text = "故事，\n从一条线开始。",
                style = MaterialTheme.typography.displayMedium,
                color = BaimiaoTheme.colors.ink,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "白描把发现、追更和离线阅读收进一本安静的书里。\n没有广告，没有账号，只有你正在读的故事。",
                style = MaterialTheme.typography.bodyMedium,
                color = BaimiaoTheme.colors.inkMuted,
            )
            Spacer(Modifier.height(26.dp))
            BaimiaoPrimaryButton(
                text = "翻到下一页",
                onClick = onNext,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepRail(active = 0)
                Spacer(Modifier.weight(1f))
                Text(
                    text = "无账号 · 无广告 · 本地优先",
                    style = MaterialTheme.typography.labelSmall,
                    color = BaimiaoTheme.colors.inkMuted,
                )
            }
        }
    }
}

@Composable
private fun SetupStep(
    themeMode: ThemeMode,
    readerMode: ReaderMode,
    direction: ReadingDirection,
    onThemeSelected: (ThemeMode) -> Unit,
    onReaderModeSelected: (ReaderMode) -> Unit,
    onDirectionSelected: (ReadingDirection) -> Unit,
    onFinish: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(BaimiaoSpacing.touch),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回上一步",
                    tint = BaimiaoTheme.colors.ink,
                )
            }
            Row(
                modifier = Modifier
                    .heightIn(min = BaimiaoSpacing.touch)
                    .clickable(role = Role.Button, onClick = onBack)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "白描",
                    style = MaterialTheme.typography.titleLarge,
                    color = BaimiaoTheme.colors.ink,
                )
                Spacer(Modifier.width(5.dp))
                SealMark(sizeDp = 10)
            }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = onFinish,
                modifier = Modifier.heightIn(min = BaimiaoSpacing.touch),
            ) {
                Text(
                    text = "先逛逛",
                    style = MaterialTheme.typography.labelMedium,
                    color = BaimiaoTheme.colors.inkMuted,
                )
            }
        }
        Spacer(Modifier.height(26.dp))
        Text(
            text = "把阅读\n调成你的样子。",
            style = MaterialTheme.typography.displaySmall,
            color = BaimiaoTheme.colors.ink,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "之后可以在「我的 → 设置」里随时修改。",
            style = MaterialTheme.typography.bodyMedium,
            color = BaimiaoTheme.colors.inkMuted,
        )

        Spacer(Modifier.height(30.dp))
        Text(
            text = "你习惯怎样翻页",
            style = MaterialTheme.typography.titleMedium,
            color = BaimiaoTheme.colors.ink,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ReaderModeOption(
                modifier = Modifier.weight(1f),
                title = "纵向滚动",
                subtitle = "一口气读下去",
                selected = readerMode == ReaderMode.VERTICAL,
                vertical = true,
                onClick = { onReaderModeSelected(ReaderMode.VERTICAL) },
            )
            ReaderModeOption(
                modifier = Modifier.weight(1f),
                title = "左右翻页",
                subtitle = "一页一页翻",
                selected = readerMode == ReaderMode.PAGED,
                vertical = false,
                onClick = { onReaderModeSelected(ReaderMode.PAGED) },
            )
        }

        if (readerMode == ReaderMode.PAGED) {
            Spacer(Modifier.height(18.dp))
            Text(
                text = "翻页方向",
                style = MaterialTheme.typography.titleMedium,
                color = BaimiaoTheme.colors.ink,
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BaimiaoOptionChip(
                    label = "从左到右",
                    selected = direction == ReadingDirection.LEFT_TO_RIGHT,
                    onClick = { onDirectionSelected(ReadingDirection.LEFT_TO_RIGHT) },
                )
                BaimiaoOptionChip(
                    label = "从右到左（日漫常见）",
                    selected = direction == ReadingDirection.RIGHT_TO_LEFT,
                    onClick = { onDirectionSelected(ReadingDirection.RIGHT_TO_LEFT) },
                )
            }
        }

        Spacer(Modifier.height(28.dp))
        Text(
            text = "界面主题",
            style = MaterialTheme.typography.titleMedium,
            color = BaimiaoTheme.colors.ink,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ThemeModeOption(
                modifier = Modifier.weight(1f),
                title = "跟随系统",
                selected = themeMode == ThemeMode.SYSTEM,
                onClick = { onThemeSelected(ThemeMode.SYSTEM) },
                paint = { drawSplitTheme(this) },
            )
            ThemeModeOption(
                modifier = Modifier.weight(1f),
                title = "浅色",
                selected = themeMode == ThemeMode.LIGHT,
                onClick = { onThemeSelected(ThemeMode.LIGHT) },
                paint = { drawLightTheme(this) },
            )
            ThemeModeOption(
                modifier = Modifier.weight(1f),
                title = "深色",
                selected = themeMode == ThemeMode.DARK,
                onClick = { onThemeSelected(ThemeMode.DARK) },
                paint = { drawDarkTheme(this) },
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "跟随系统会随设备的浅色 / 深色设置自动切换。",
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.inkMuted,
        )

        Spacer(Modifier.height(30.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.6.dp)
                .background(BaimiaoTheme.colors.rule),
        )
        Spacer(Modifier.height(16.dp))
        val contentNotice = if (BuildConfig.DEBUG) {
            "默认内容源为咚漫官网公开的免费章节，可选 MangaDex 公共 API。当前为 Debug 个人预览，另含仅作者个人调试使用的非官方聚合源与成人源（JMComic、E站/E-Hentai），release 构建不注册。\n白描不托管漫画；阅读记录只保存在这台设备上，可随时清除。"
        } else {
            "默认内容源为咚漫官网公开的免费章节，可选 MangaDex 公共 API。白描不托管漫画，也不内置非官方聚合站点。\n阅读记录只保存在这台设备上，可随时清除。"
        }
        Text(
            text = contentNotice,
            style = MaterialTheme.typography.bodySmall,
            color = BaimiaoTheme.colors.inkMuted,
        )
        Spacer(Modifier.height(24.dp))
        BaimiaoPrimaryButton(
            text = "进入白描",
            onClick = onFinish,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StepRail(active = 1)
            Spacer(Modifier.weight(1f))
            Text(
                text = "第 2 步，共 2 步",
                style = MaterialTheme.typography.labelSmall,
                color = BaimiaoTheme.colors.inkMuted,
            )
        }
        Spacer(Modifier.height(26.dp))
    }
}

@Composable
private fun ReaderModeOption(
    title: String,
    subtitle: String,
    selected: Boolean,
    vertical: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .border(
                1.dp,
                if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.rule,
                RoundedCornerShape(4.dp),
            )
            .padding(12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
                .background(
                    if (selected) BaimiaoTheme.colors.indigoSoft else BaimiaoTheme.colors.paperRaised,
                    RoundedCornerShape(3.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(width = 56.dp, height = 62.dp)) {
                if (vertical) {
                    repeat(3) { index ->
                        drawRoundRect(
                            color = Color(0xFF263A57).copy(alpha = 0.45f - index * 0.08f),
                            topLeft = Offset(0f, index * 22.dp.toPx()),
                            size = Size(size.width, 18.dp.toPx()),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
                        )
                    }
                } else {
                    drawRoundRect(
                        color = Color(0xFF263A57).copy(alpha = 0.35f),
                        topLeft = Offset(0f, 4.dp.toPx()),
                        size = Size(size.width * 0.43f, size.height - 8.dp.toPx()),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
                    )
                    drawRoundRect(
                        color = Color(0xFF263A57).copy(alpha = 0.55f),
                        topLeft = Offset(size.width * 0.57f, 4.dp.toPx()),
                        size = Size(size.width * 0.43f, size.height - 8.dp.toPx()),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
                    )
                    drawLine(
                        color = Color(0xFFA8342A),
                        start = Offset(size.width * 0.48f, size.height / 2),
                        end = Offset(size.width * 0.52f, size.height / 2),
                        strokeWidth = 2.dp.toPx(),
                    )
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = BaimiaoTheme.colors.ink,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = BaimiaoTheme.colors.inkMuted,
        )
    }
}

@Composable
private fun ThemeModeOption(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    paint: DrawScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .border(
                    if (selected) 1.5.dp else 0.8.dp,
                    if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.rule,
                    RoundedCornerShape(3.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize().padding(7.dp)) { paint() }
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(6.dp)
                        .background(BaimiaoTheme.colors.seal, androidx.compose.foundation.shape.CircleShape),
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) BaimiaoTheme.colors.ink else BaimiaoTheme.colors.inkMuted,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

@Composable
private fun StepRail(active: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(2) { index ->
            Box(
                Modifier
                    .width(if (index == active) 22.dp else 8.dp)
                    .height(2.dp)
                    .background(
                        if (index <= active) BaimiaoTheme.colors.seal else BaimiaoTheme.colors.rule,
                        RoundedCornerShape(1.dp),
                    ),
            )
        }
    }
}

@Composable
private fun OnboardingArtwork(
    modifier: Modifier = Modifier,
    onSkip: () -> Unit,
) {
    Box(
        modifier = modifier.background(BaimiaoTheme.colors.indigo),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                color = Color(0xFFF0EBDD),
                radius = size.width * 0.34f,
                center = Offset(size.width * 0.79f, size.height * 0.24f),
            )
            val mountain1 = Path().apply {
                moveTo(0f, size.height * 0.64f)
                cubicTo(
                    size.width * 0.18f, size.height * 0.52f,
                    size.width * 0.32f, size.height * 0.63f,
                    size.width * 0.48f, size.height * 0.54f,
                )
                lineTo(size.width * 0.58f, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(mountain1, Color(0xFF1C2D45))
            val mountain2 = Path().apply {
                moveTo(size.width * 0.24f, size.height)
                lineTo(size.width * 0.56f, size.height * 0.54f)
                lineTo(size.width * 0.72f, size.height * 0.66f)
                lineTo(size.width * 0.88f, size.height * 0.58f)
                lineTo(size.width, size.height * 0.72f)
                lineTo(size.width, size.height)
                close()
            }
            drawPath(mountain2, Color(0xFF152438))
            drawLine(
                color = Color(0xFFF0EBDD).copy(alpha = 0.35f),
                start = Offset(size.width * 0.12f, size.height * 0.8f),
                end = Offset(size.width * 0.44f, size.height * 0.68f),
                strokeWidth = 1.dp.toPx(),
            )
            drawLine(
                color = Color(0xFFF0EBDD).copy(alpha = 0.35f),
                start = Offset(size.width * 0.44f, size.height * 0.68f),
                end = Offset(size.width * 0.68f, size.height * 0.82f),
                strokeWidth = 1.dp.toPx(),
            )
            drawRect(
                color = Color(0xFFA8342A),
                topLeft = Offset(size.width * 0.1f, size.height * 0.86f),
                size = Size(22.dp.toPx(), 22.dp.toPx()),
            )
            drawLine(
                color = Color(0xFFF0EBDD).copy(alpha = 0.8f),
                start = Offset(size.width * 0.1f, size.height * 0.86f + 9.dp.toPx()),
                end = Offset(size.width * 0.1f + 14.dp.toPx(), size.height * 0.86f + 9.dp.toPx()),
                strokeWidth = 1.5.dp.toPx(),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(180.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(Color(0x731E2C40), Color.Transparent),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .statusBarsPadding()
                .padding(start = 28.dp, top = 18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "白描",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color(0xFFF0EBDD),
                )
                Spacer(Modifier.width(7.dp))
                SealMark(sizeDp = 12)
            }
            Spacer(Modifier.height(6.dp))
                    }
        Text(
            text = "读书，也读画。",
            style = MaterialTheme.typography.titleMedium,
            color = Color(0xFFF0EBDD).copy(alpha = 0.72f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 28.dp, bottom = 26.dp),
            textAlign = TextAlign.End,
        )
        TextButton(
            onClick = onSkip,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 66.dp)
                .heightIn(min = BaimiaoSpacing.touch),
        ) {
            Text(
                text = "先逛逛  →",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFF0EBDD).copy(alpha = 0.92f),
            )
        }
    }
}

private fun drawSplitTheme(scope: DrawScope) {
    with(scope) {
        drawRect(Color(0xFFF2F1EA), Offset.Zero, Size(size.width / 2, size.height))
        drawRect(Color(0xFF121412), Offset(size.width / 2, 0f), Size(size.width / 2, size.height))
        drawRect(Color(0xFF263A57), Offset(size.width * 0.16f, size.height * 0.28f), Size(size.width * 0.24f, 2.dp.toPx()))
        drawRect(Color(0xFFB9C7D6), Offset(size.width * 0.6f, size.height * 0.28f), Size(size.width * 0.24f, 2.dp.toPx()))
    }
}

private fun drawLightTheme(scope: DrawScope) {
    with(scope) {
        drawRect(Color(0xFFF2F1EA))
        drawRect(Color(0xFF263A57), Offset(size.width * 0.2f, size.height * 0.3f), Size(size.width * 0.6f, 2.dp.toPx()))
        drawRect(Color(0xFFC2BFB4), Offset(size.width * 0.2f, size.height * 0.5f), Size(size.width * 0.4f, 2.dp.toPx()))
    }
}

private fun drawDarkTheme(scope: DrawScope) {
    with(scope) {
        drawRect(Color(0xFF121412))
        drawRect(Color(0xFFB8C9D9), Offset(size.width * 0.2f, size.height * 0.3f), Size(size.width * 0.6f, 2.dp.toPx()))
        drawRect(Color(0xFF55584F), Offset(size.width * 0.2f, size.height * 0.5f), Size(size.width * 0.4f, 2.dp.toPx()))
    }
}
