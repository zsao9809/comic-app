package com.baimiao.reader.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class BaimiaoColors(
    val isDark: Boolean,
    val paper: Color,
    val paperRaised: Color,
    val ink: Color,
    val inkMuted: Color,
    val inkFaint: Color,
    val rule: Color,
    val indigo: Color,
    val indigoSoft: Color,
    val onIndigo: Color,
    val seal: Color,
    val sealSoft: Color,
    val night: Color,
    val onNight: Color,
    val scrim: Color,
    val success: Color,
)

val LightBaimiaoColors = BaimiaoColors(
    isDark = false,
    paper = Color(0xFFF2F1EA),
    paperRaised = Color(0xFFFBFAF5),
    ink = Color(0xFF171816),
    inkMuted = Color(0xFF6B6D67),
    inkFaint = Color(0xFF96988F),
    rule = Color(0xFFDAD9D0),
    indigo = Color(0xFF263A57),
    indigoSoft = Color(0xFFDCE3EA),
    onIndigo = Color(0xFFF6F2E8),
    seal = Color(0xFFA8342A),
    sealSoft = Color(0xFFF0DDD8),
    night = Color(0xFF0D0E0D),
    onNight = Color(0xFFEAE7DD),
    scrim = Color(0xFF11120F),
    success = Color(0xFF3C6B57),
)

val DarkBaimiaoColors = BaimiaoColors(
    isDark = true,
    paper = Color(0xFF0F1110),
    paperRaised = Color(0xFF181B18),
    ink = Color(0xFFEFEBE2),
    inkMuted = Color(0xFFB0ADA4),
    inkFaint = Color(0xFF7D7F78),
    rule = Color(0xFF2C2F2B),
    indigo = Color(0xFFAFC2D8),
    indigoSoft = Color(0xFF1E2B3A),
    onIndigo = Color(0xFF101822),
    seal = Color(0xFFE4765D),
    sealSoft = Color(0xFF3A201C),
    night = Color(0xFF090A09),
    onNight = Color(0xFFEDE9DF),
    scrim = Color(0xFF000000),
    success = Color(0xFF8BB8A1),
)

val LocalBaimiaoColors = staticCompositionLocalOf { LightBaimiaoColors }
