package com.ddc.wear.translate.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.dynamicColorScheme

/**
 * Brand colours used when the watch does not provide a dynamic scheme: a dark Material 3 palette
 * built around the blue of the Google Translate logo (#3186FF), with the periwinkle its gradient
 * ends in as tertiary.
 */
val TranslateColorScheme = ColorScheme(
    primary = Color(0xFFA8C7FA),
    primaryDim = Color(0xFF7CACF8),
    primaryContainer = Color(0xFF0842A0),
    onPrimary = Color(0xFF062E6F),
    onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFFC7DAF7),
    secondaryDim = Color(0xFF9EBBEA),
    secondaryContainer = Color(0xFF2B4778),
    onSecondary = Color(0xFF0A2A57),
    onSecondaryContainer = Color(0xFFD9E7FF),
    tertiary = Color(0xFFC5C4FF),
    tertiaryDim = Color(0xFFA9A8FF),
    tertiaryContainer = Color(0xFF3F3E8F),
    onTertiary = Color(0xFF1E1D62),
    onTertiaryContainer = Color(0xFFE3E2FF),
    surfaceContainerLow = Color(0xFF22252C),
    surfaceContainer = Color(0xFF2D3139),
    surfaceContainerHigh = Color(0xFF424751),
    onSurface = Color(0xFFEFF2FA),
    onSurfaceVariant = Color(0xFFC3C7D1),
    outline = Color(0xFF8D919B),
    outlineVariant = Color(0xFF5A5E67),
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    error = Color(0xFFF2B8B5),
    errorDim = Color(0xFFEC928E),
    errorContainer = Color(0xFF8C1D18),
    onError = Color(0xFF410E0B),
    onErrorContainer = Color(0xFFF9DEDC),
)

/**
 * Material 3 Expressive theme for Wear OS. Like Google's own watch apps it follows the dynamic
 * colours derived from the watch face (Wear OS 6+), and falls back to the Translate palette.
 */
@Composable
fun TranslateTheme(dynamicColor: Boolean = true, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colorScheme = remember(context, dynamicColor) {
        if (dynamicColor) runCatching { dynamicColorScheme(context) }.getOrNull() else null
    } ?: TranslateColorScheme
    MaterialTheme(colorScheme = colorScheme, content = content)
}
