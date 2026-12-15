package com.baimiao.reader.ui.screens.reader

import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlin.math.roundToInt

@Composable
internal fun ReaderBrightnessSlider(
    brightness: Float,
    thumbColor: Color,
    activeTrackColor: Color,
    inactiveTrackColor: Color,
    onBrightnessChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var sliderValue by remember(brightness) {
        mutableFloatStateOf(if (brightness < 0f) 0.5f else brightness.coerceIn(0f, 1f))
    }
    var dragging by remember { mutableStateOf(false) }
    val percent = (sliderValue.coerceIn(0f, 1f) * 100f).roundToInt()
    val stateLabel = if (!dragging && brightness < 0f) "跟随系统" else "$percent%"
    Slider(
        value = sliderValue,
        onValueChange = { value ->
            dragging = true
            sliderValue = value.coerceIn(0f, 1f)
        },
        onValueChangeFinished = {
            dragging = false
            onBrightnessChange(sliderValue)
        },
        valueRange = 0f..1f,
        modifier = modifier.semantics {
            contentDescription = "屏幕亮度"
            stateDescription = stateLabel
        },
        colors = SliderDefaults.colors(
            thumbColor = thumbColor,
            activeTrackColor = activeTrackColor,
            inactiveTrackColor = inactiveTrackColor,
        ),
    )
}

internal fun readerBrightnessLabel(brightness: Float): String =
    if (brightness < 0f) {
        "跟随系统"
    } else {
        "自定义 ${(brightness.coerceIn(0f, 1f) * 100f).roundToInt()}%"
    }
