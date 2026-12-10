package com.baimiao.reader.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.baimiao.reader.core.model.ThemeMode

val BaimiaoShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun BaimiaoTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = if (dark) DarkBaimiaoColors else LightBaimiaoColors
    val scheme = if (dark) {
        darkColorScheme(
            primary = colors.indigo,
            onPrimary = colors.onIndigo,
            primaryContainer = colors.indigoSoft,
            onPrimaryContainer = colors.ink,
            secondary = colors.seal,
            onSecondary = Color.White,
            secondaryContainer = colors.sealSoft,
            onSecondaryContainer = colors.seal,
            tertiary = colors.success,
            background = colors.paper,
            onBackground = colors.ink,
            surface = colors.paper,
            onSurface = colors.ink,
            surfaceVariant = colors.paperRaised,
            onSurfaceVariant = colors.inkMuted,
            outline = colors.rule,
            outlineVariant = colors.rule,
            error = colors.seal,
            onError = Color.White,
            errorContainer = colors.sealSoft,
            onErrorContainer = colors.seal,
            surfaceContainer = colors.paperRaised,
            surfaceContainerLow = colors.paper,
            surfaceContainerHigh = colors.paperRaised,
            surfaceContainerHighest = colors.paperRaised,
            scrim = colors.scrim,
        )
    } else {
        lightColorScheme(
            primary = colors.indigo,
            onPrimary = colors.onIndigo,
            primaryContainer = colors.indigoSoft,
            onPrimaryContainer = colors.ink,
            secondary = colors.seal,
            onSecondary = Color.White,
            secondaryContainer = colors.sealSoft,
            onSecondaryContainer = colors.seal,
            tertiary = colors.success,
            background = colors.paper,
            onBackground = colors.ink,
            surface = colors.paper,
            onSurface = colors.ink,
            surfaceVariant = colors.paperRaised,
            onSurfaceVariant = colors.inkMuted,
            outline = colors.rule,
            outlineVariant = colors.rule,
            error = colors.seal,
            onError = Color.White,
            errorContainer = colors.sealSoft,
            onErrorContainer = colors.seal,
            surfaceContainer = colors.paperRaised,
            surfaceContainerLow = colors.paper,
            surfaceContainerHigh = colors.paperRaised,
            surfaceContainerHighest = colors.paperRaised,
            scrim = colors.scrim,
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = Color.Transparent.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    CompositionLocalProvider(LocalBaimiaoColors provides colors) {
        MaterialTheme(
            colorScheme = scheme,
            typography = BaimiaoTypography,
            shapes = BaimiaoShapes,
            content = content,
        )
    }
}

object BaimiaoTheme {
    val colors: BaimiaoColors
        @Composable get() = LocalBaimiaoColors.current
}
