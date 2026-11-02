package org.fossify.messages.scheduled.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF2457C5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6FB),
    onPrimaryContainer = Color(0xFF1A3F94),
    secondaryContainer = Color(0xFFDCE6FB),
    onSecondaryContainer = Color(0xFF1A3F94),
    tertiaryContainer = Color(0xFFFCEBDD),
    onTertiaryContainer = Color(0xFF6E2C06),
    background = Color(0xFFF6F7F9),
    onBackground = Color(0xFF15181D),
    surface = Color(0xFFF6F7F9),
    onSurface = Color(0xFF15181D),
    onSurfaceVariant = Color(0xFF5B6270),
    surfaceContainerLowest = Color.White,
    outline = Color(0xFFC4CAD3),
    outlineVariant = Color(0xFFE3E6EB),
    inverseSurface = Color(0xFF15181D),
    inverseOnSurface = Color.White,
    error = Color(0xFFB42318),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB3C7F5),
    onPrimary = Color(0xFF0E2A66),
    primaryContainer = Color(0xFF1A3F94),
    onPrimaryContainer = Color(0xFFDCE6FB),
    secondaryContainer = Color(0xFF26324A),
    onSecondaryContainer = Color(0xFFDCE6FB),
    tertiaryContainer = Color(0xFF5A2A0C),
    onTertiaryContainer = Color(0xFFFCEBDD),
    surfaceContainerLowest = Color(0xFF1B1E23),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
