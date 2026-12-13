package com.purereader.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF2E4A3E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E6DD),
    onPrimaryContainer = Color(0xFF13261D),
    secondary = Color(0xFF8C583A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF3E2D6),
    onSecondaryContainer = Color(0xFF341C0E),
    background = Color(0xFFF7F5EF),
    onBackground = Color(0xFF23221F),
    surface = Color(0xFFFAF8F3),
    onSurface = Color(0xFF23221F),
    surfaceVariant = Color(0xFFECE8DE),
    onSurfaceVariant = Color(0xFF5A5750),
    outline = Color(0xFFC9C3B6),
    error = Color(0xFFB3261E)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8FBFA9),
    onPrimary = Color(0xFF0E261C),
    primaryContainer = Color(0xFF203B2F),
    onPrimaryContainer = Color(0xFFD6E6DD),
    secondary = Color(0xFFD6A488),
    onSecondary = Color(0xFF331B0D),
    secondaryContainer = Color(0xFF4C2E1E),
    onSecondaryContainer = Color(0xFFF3E2D6),
    background = Color(0xFF161719),
    onBackground = Color(0xFFE5E2DA),
    surface = Color(0xFF1D1E21),
    onSurface = Color(0xFFE5E2DA),
    surfaceVariant = Color(0xFF2A2C30),
    onSurfaceVariant = Color(0xFFA7A49B),
    outline = Color(0xFF42454B),
    error = Color(0xFFF2B8B5)
)

@Composable
fun PureReaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
