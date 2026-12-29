package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Immutable
data class AriaExtendedColors(
    val riskReadOnly: Color,
    val riskMutating: Color,
    val riskDestructive: Color,
    val statusOk: Color,
    val statusWarn: Color,
    val statusErr: Color,
    val terminalBg: Color,
    val terminalBorder: Color,
    val surfaceElevated: Color
)

private val DarkExtended = AriaExtendedColors(
    riskReadOnly = Color(0xFF7CE0C3),
    riskMutating = Color(0xFFFFC46B),
    riskDestructive = Color(0xFFFF8A80),
    statusOk = Color(0xFF66BB6A),
    statusWarn = Color(0xFFFFC46B),
    statusErr = Color(0xFFEF5350),
    terminalBg = Color(0xFF080A0D),
    terminalBorder = Color(0xFF232C35),
    surfaceElevated = Color(0xFF181E25)
)

private val LightExtended = AriaExtendedColors(
    riskReadOnly = Color(0xFF00796B),
    riskMutating = Color(0xFFCC7A00),
    riskDestructive = Color(0xFFC62828),
    statusOk = Color(0xFF2E7D32),
    statusWarn = Color(0xFFCC7A00),
    statusErr = Color(0xFFC62828),
    terminalBg = Color(0xFF11161B),
    terminalBorder = Color(0xFFD0D8E0),
    surfaceElevated = Color(0xFFF3F6F9)
)

val LocalAriaColors = staticCompositionLocalOf { DarkExtended }

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF7CE0C3),
    onPrimary = Color(0xFF04261E),
    primaryContainer = Color(0xFF143C33),
    onPrimaryContainer = Color(0xFFB5F7E4),
    secondary = Color(0xFF9FCBFF),
    onSecondary = Color(0xFF092844),
    secondaryContainer = Color(0xFF18344E),
    onSecondaryContainer = Color(0xFFD3E8FF),
    tertiary = Color(0xFFFFC46B),
    onTertiary = Color(0xFF3A2400),
    background = Color(0xFF0B0D10),
    onBackground = Color(0xFFE7EDF2),
    surface = Color(0xFF11151A),
    onSurface = Color(0xFFE7EDF2),
    surfaceVariant = Color(0xFF1B222A),
    onSurfaceVariant = Color(0xFF9BA8B5),
    surfaceContainerLowest = Color(0xFF080A0D),
    surfaceContainerLow = Color(0xFF11151A),
    surfaceContainer = Color(0xFF161B22),
    surfaceContainerHigh = Color(0xFF1D242D),
    surfaceContainerHighest = Color(0xFF252E38),
    outline = Color(0xFF36424F),
    outlineVariant = Color(0xFF242D36),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF420A07),
    errorContainer = Color(0xFF471614),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF006B5A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFA6F2DF),
    onPrimaryContainer = Color(0xFF00201A),
    secondary = Color(0xFF1E5EA8),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F8FA),
    onBackground = Color(0xFF11151A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF11151A),
    surfaceVariant = Color(0xFFE9EEF3),
    onSurfaceVariant = Color(0xFF4E5B68),
    outline = Color(0xFFB7C2CC),
    outlineVariant = Color(0xFFDCE3EA),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

private val AriaShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun AriaTheme(
    dark: Boolean = true,
    content: @Composable () -> Unit
) {
    val extended = if (dark) DarkExtended else LightExtended
    val scheme = if (dark) DarkColorScheme else LightColorScheme

    CompositionLocalProvider(
        LocalAriaColors provides extended,
        LocalLayoutDirection provides LayoutDirection.Rtl
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = AriaTypography,
            shapes = AriaShapes,
            content = content
        )
    }
}

object AriaThemeTokens {
    val colors: AriaExtendedColors
        @Composable get() = LocalAriaColors.current
}
