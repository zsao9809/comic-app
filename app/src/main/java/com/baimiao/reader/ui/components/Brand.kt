package com.baimiao.reader.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baimiao.reader.R
import com.baimiao.reader.ui.theme.BaimiaoTheme
import androidx.compose.ui.res.stringResource

@Composable
fun SealMark(
    modifier: Modifier = Modifier,
    sizeDp: Int = 18,
) {
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(1.5.dp))
            .background(BaimiaoTheme.colors.seal)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "白",
            color = BaimiaoTheme.colors.paperRaised,
            fontFamily = com.baimiao.reader.ui.theme.BaimiaoSerif,
            fontSize = (sizeDp * 0.62f).sp,
            lineHeight = (sizeDp * 0.7f).sp,
        )
    }
}

@Composable
fun Wordmark(
    modifier: Modifier = Modifier,
    showSeal: Boolean = true,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            color = BaimiaoTheme.colors.ink,
            fontWeight = FontWeight.Normal,
        )
        if (showSeal) {
            SealMark(sizeDp = 13)
        }
    }
}

/**
 * A single folded line, used sparingly as the brand's non-literal ornament.
 */
@Composable
fun FoldLine(
    modifier: Modifier = Modifier,
    color: androidx.compose.ui.graphics.Color = BaimiaoTheme.colors.inkFaint,
) {
    Canvas(modifier = modifier.height(16.dp)) {
        val mid = size.width / 2
        drawLine(
            color = color,
            start = Offset(0f, size.height * 0.65f),
            end = Offset(mid, size.height * 0.2f),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(mid, size.height * 0.2f),
            end = Offset(size.width, size.height * 0.72f),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun BrandHeader(
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Wordmark()
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
        if (trailing == null) {
            Spacer(Modifier.width(4.dp))
        }
    }
}
