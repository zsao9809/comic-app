package com.baimiao.reader.ui.screens.settings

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.core.model.ImageFit
import com.baimiao.reader.core.model.ReaderBackground
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.ReadingDirection
import com.baimiao.reader.ui.components.Hairline
import com.baimiao.reader.ui.components.SettingsSection
import com.baimiao.reader.ui.components.SubpageHeader
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

@Composable
fun ReaderSettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val reader = state.settings.reader

    Column(
        modifier = Modifier
            .fillMaxSize(),
    ) {
        SubpageHeader(title = "阅读设置", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            SettingsSection(title = "翻页") {
                Spacer(Modifier.height(12.dp))
                OptionRow(
                    label = "阅读方式",
                    options = listOf(
                        ReaderMode.VERTICAL to "纵向滚动",
                        ReaderMode.PAGED to "左右翻页",
                    ),
                    selected = reader.mode,
                    onSelect = viewModel::setReaderMode,
                )
                if (reader.mode == ReaderMode.PAGED) {
                    Spacer(Modifier.height(18.dp))
                    OptionRow(
                        label = "翻页方向",
                        options = listOf(
                            ReadingDirection.LEFT_TO_RIGHT to "从左到右",
                            ReadingDirection.RIGHT_TO_LEFT to "从右到左",
                        ),
                        selected = reader.direction,
                        onSelect = viewModel::setReadingDirection,
                    )
                    Spacer(Modifier.height(18.dp))
                    OptionRow(
                        label = "预加载页数",
                        options = listOf(
                            0 to "不预加载",
                            1 to "1 页",
                            2 to "2 页",
                            3 to "3 页",
                            4 to "4 页",
                        ),
                        selected = reader.preloadPages,
                        onSelect = viewModel::setPreloadPages,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "左右翻页时提前加载后续页面（含下一话预览），网络较慢时可以调高；流量有限时调低。",
                        style = MaterialTheme.typography.bodySmall,
                        color = BaimiaoTheme.colors.inkFaint,
                    )
                } else {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "纵向滚动会自动预加载下一话，无需单独设置预加载页数。",
                        style = MaterialTheme.typography.bodySmall,
                        color = BaimiaoTheme.colors.inkFaint,
                    )
                }
                Spacer(Modifier.height(14.dp))
            }

            SettingsSection(title = "画面") {
                Spacer(Modifier.height(12.dp))
                OptionRow(
                    label = "阅读背景",
                    options = listOf(
                        ReaderBackground.NIGHT to "夜色",
                        ReaderBackground.PAPER to "纸色",
                        ReaderBackground.BLACK to "纯黑",
                    ),
                    selected = reader.background,
                    onSelect = viewModel::setReaderBackground,
                )
                if (reader.mode == ReaderMode.PAGED) {
                    Spacer(Modifier.height(18.dp))
                    OptionRow(
                        label = "图片显示",
                        options = listOf(
                            ImageFit.WIDTH to "完整页面",
                            ImageFit.HEIGHT to "填满高度",
                        ),
                        selected = reader.imageFit,
                        onSelect = viewModel::setImageFit,
                    )
                }
                if (reader.mode == ReaderMode.VERTICAL) {
                    Spacer(Modifier.height(18.dp))
                    OptionRow(
                        label = "页面间距",
                        options = listOf(
                            0 to "无缝",
                            8 to "窄",
                            16 to "宽",
                        ),
                        selected = reader.pageGap,
                        onSelect = viewModel::setPageGap,
                    )
                }
                Spacer(Modifier.height(14.dp))
            }

            SettingsSection(title = "阅读时") {
                ToggleRow(
                    title = "保持屏幕常亮",
                    checked = reader.keepScreenOn,
                    onCheckedChange = viewModel::setKeepScreenOn,
                )
                Hairline()
                ToggleRow(
                    title = "使用省流图片",
                    subtitle = "仅在使用 MangaDex 内容源时生效；咚漫及其他内容源会忽略此选项。",
                    checked = reader.dataSaver,
                    onCheckedChange = viewModel::setDataSaver,
                )
                Hairline()
                ToggleRow(
                    title = "显示页码",
                    checked = reader.showPageNumber,
                    onCheckedChange = viewModel::setShowPageNumber,
                )
            }

            Spacer(Modifier.height(24.dp))
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

@Composable
private fun <T> OptionRow(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = BaimiaoTheme.colors.ink,
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, text) ->
                OptionChip(
                    label = text,
                    selected = selected == value,
                    onClick = { onSelect(value) },
                )
            }
        }
    }
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) BaimiaoTheme.colors.onIndigo else BaimiaoTheme.colors.inkMuted,
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.paper)
            .border(
                0.8.dp,
                if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.rule,
                RoundedCornerShape(3.dp),
            )
            .minimumInteractiveComponentSize()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    )
}

@Composable
private fun ToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = BaimiaoTheme.colors.ink,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = BaimiaoTheme.colors.inkFaint,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = BaimiaoTheme.colors.onIndigo,
                checkedTrackColor = BaimiaoTheme.colors.indigo,
                uncheckedThumbColor = BaimiaoTheme.colors.inkFaint,
                uncheckedTrackColor = BaimiaoTheme.colors.rule,
                uncheckedBorderColor = BaimiaoTheme.colors.rule,
            ),
        )
    }
}
