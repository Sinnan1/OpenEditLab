package com.yourorg.appname.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val StudioBackground = Color(0xFF0A0A0C)
val StudioSurface = Color(0xFF151519)
val StudioSurfaceVariant = Color(0xFF1D1D23)
val StudioOutline = Color(0xFF23232A)
val StudioAccent = Color(0xFF00D1FF)
val StudioOnAccent = Color(0xFF061318)
val StudioOnBackground = Color(0xFFF4F4F7)
val StudioOnSurface = Color(0xFFE8E8EE)
val StudioOnSurfaceVariant = Color(0xFF9A9AA8)

private val StudioDarkColorScheme = darkColorScheme(
    primary = StudioAccent,
    onPrimary = StudioOnAccent,
    background = StudioBackground,
    onBackground = StudioOnBackground,
    surface = StudioSurface,
    onSurface = StudioOnSurface,
    surfaceVariant = StudioSurfaceVariant,
    onSurfaceVariant = StudioOnSurfaceVariant,
    outline = StudioOutline,
)

@Composable
fun AppNameTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StudioDarkColorScheme,
        content = content,
    )
}
