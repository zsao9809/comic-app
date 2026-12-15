package com.baimiao.reader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

/**
 * Centers a screen's content and caps its width on tablets and foldables while keeping the
 * surrounding canvas full-bleed.
 */
@Composable
fun BaimiaoPageFrame(
    modifier: Modifier = Modifier,
    maxWidth: Dp = 720.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = maxWidth)
                .fillMaxWidth(),
            content = content,
        )
    }
}

/** Snackbar host with a polite live region so transient confirmations reach TalkBack. */
@Composable
fun BaimiaoSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** A single-choice chip with a full 48dp touch target and radio-button semantics. */
@Composable
fun BaimiaoOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = BaimiaoSpacing.touch)
            .clip(RoundedCornerShape(4.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 1.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) BaimiaoTheme.colors.onIndigo else BaimiaoTheme.colors.inkMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(3.dp))
                .background(if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.paper)
                .border(
                    0.8.dp,
                    if (selected) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.rule,
                    RoundedCornerShape(3.dp),
                )
                .padding(horizontal = 13.dp, vertical = 9.dp),
        )
    }
}

/** Inline text action with a 48dp touch target and button role for TalkBack. */
@Composable
fun BaimiaoInlineAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .heightIn(min = BaimiaoSpacing.touch)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (leadingIcon != null) {
            leadingIcon()
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) BaimiaoTheme.colors.indigo else BaimiaoTheme.colors.inkFaint,
        )
    }
}

/** Switch row with a single merged semantics node and a 48dp touch target. */
@Composable
fun BaimiaoToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = BaimiaoSpacing.touch)
            .toggleable(
                value = checked,
                enabled = enabled,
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
                color = if (enabled) BaimiaoTheme.colors.ink else BaimiaoTheme.colors.inkFaint,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = BaimiaoTheme.colors.inkMuted,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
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
