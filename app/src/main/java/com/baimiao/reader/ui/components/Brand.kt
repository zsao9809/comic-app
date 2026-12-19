package com.baimiao.reader.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baimiao.reader.R
import com.baimiao.reader.ui.theme.BaimiaoSpacing
import com.baimiao.reader.ui.theme.BaimiaoTheme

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
    contentLabel: String? = null,
) {
    val semanticsModifier = if (contentLabel != null) {
        Modifier.clearAndSetSemantics {
            this.contentDescription = contentLabel
            heading()
        }
    } else {
        Modifier
    }
    Row(
        modifier = modifier.then(semanticsModifier),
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

/**
 * Shared top-level header anatomy: 20dp horizontal page inset, 10dp top inset and a 48dp
 * minimum band so all root tab titles/wordmarks share the same left edge and baseline.
 */
@Composable
private fun TopLevelHeaderRow(
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
    leading: @Composable () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = BaimiaoSpacing.page)
            .padding(top = 10.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
}

/**
 * Root-tab page title header (发现/书架/我的). Uses the same 22sp serif headline style,
 * inset and 48dp band as the Home wordmark, without repeating the brand mark.
 */
@Composable
fun TopLevelHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    TopLevelHeaderRow(modifier = modifier, trailing = trailing) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = BaimiaoTheme.colors.ink,
            fontWeight = FontWeight.Normal,
            modifier = Modifier.semantics { heading() },
        )
    }
}

@Composable
fun BrandHeader(
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    val homeLabel = "${stringResource(R.string.app_name)}，${stringResource(R.string.nav_home)}"
    TopLevelHeaderRow(modifier = modifier, trailing = trailing) {
        Wordmark(contentLabel = homeLabel)
    }
}
