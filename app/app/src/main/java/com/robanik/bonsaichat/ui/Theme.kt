package com.robanik.bonsaichat.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Indigo = Color(0xFF818CF8)
private val IndigoDeep = Color(0xFF4F46E5)
private val IndigoSoft = Color(0xFFC7D2FE)

private val DarkColors = darkColorScheme(
    primary = Indigo,
    onPrimary = Color(0xFF10121A),
    primaryContainer = Color(0xFF312E81),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFFA5B4FC),
    onSecondary = Color(0xFF141726),
    secondaryContainer = Color(0xFF272B3D),
    onSecondaryContainer = Color(0xFFDDE1FF),
    tertiary = Color(0xFF5EEAD4),
    background = Color(0xFF0F1115),
    onBackground = Color(0xFFE7E9F0),
    surface = Color(0xFF14171F),
    onSurface = Color(0xFFE7E9F0),
    surfaceVariant = Color(0xFF1C202B),
    onSurfaceVariant = Color(0xFFB4BACB),
    outline = Color(0xFF3A4054),
    outlineVariant = Color(0xFF2A2F3E),
    error = Color(0xFFF87171),
)

private val LightColors = lightColorScheme(
    primary = IndigoDeep,
    onPrimary = Color.White,
    primaryContainer = IndigoSoft,
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF4F46E5),
    background = Color(0xFFF7F8FC),
    onBackground = Color(0xFF171922),
    surface = Color.White,
    onSurface = Color(0xFF171922),
    surfaceVariant = Color(0xFFECEEF6),
    onSurfaceVariant = Color(0xFF4B5163),
    outline = Color(0xFFB9BFD2),
    error = Color(0xFFB91C1C),
)

@Composable
fun BonsaiChatTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
