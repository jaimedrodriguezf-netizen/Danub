package com.danub.v2.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DanubGreen = Color(0xFF00B35E)
private val DanubGreenDark = Color(0xFF00E676)
private val DanubBackground = Color(0xFF0B1220)
private val DanubSurface = Color(0xFF141C2E)
private val DanubOnBackground = Color(0xFFE6EDF7)

private val DarkColors = darkColorScheme(
    primary = DanubGreenDark,
    onPrimary = Color(0xFF00210F),
    primaryContainer = Color(0xFF063B22),
    onPrimaryContainer = Color(0xFFB9F6D3),
    background = DanubBackground,
    onBackground = DanubOnBackground,
    surface = DanubSurface,
    onSurface = DanubOnBackground,
    surfaceVariant = Color(0xFF1E293F),
    onSurfaceVariant = Color(0xFFB8C4D9)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF007A42),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEFD9),
    onPrimaryContainer = Color(0xFF00391C),
    background = Color(0xFFF6F8FB),
    onBackground = Color(0xFF111827),
    surface = Color.White,
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE7ECF4),
    onSurfaceVariant = Color(0xFF44506A)
)

@Composable
fun Danub2Theme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
