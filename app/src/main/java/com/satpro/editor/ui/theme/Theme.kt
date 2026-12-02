package com.satpro.editor.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Cosmic950 = Color(0xFF0B1020)
val Cosmic900 = Color(0xFF111827)
val Cosmic800 = Color(0xFF1E293B)
val Cloud50 = Color(0xFFF8FAFC)
val VioletPrimary = Color(0xFF7C3AED)
val CyanAccent = Color(0xFF06B6D4)
val EmeraldOk = Color(0xFF10B981)
val RoseError = Color(0xFFF43F5E)
val AmberWarn = Color(0xFFF59E0B)

private val DarkColors = darkColorScheme(
    primary = VioletPrimary,
    onPrimary = Color.White,
    secondary = CyanAccent,
    onSecondary = Cosmic950,
    background = Cosmic950,
    onBackground = Color(0xFFF1F5F9),
    surface = Cosmic900,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Cosmic800,
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155),
    error = RoseError
)

private val LightColors = lightColorScheme(
    primary = VioletPrimary,
    onPrimary = Color.White,
    secondary = Color(0xFF0891B2),
    onSecondary = Color.White,
    background = Cloud50,
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFE2E8F0),
    error = Color(0xFFE11D48)
)

@Composable
fun SatProTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
