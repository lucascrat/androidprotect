package com.androidprotect.gravador.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Red = Color(0xFFCC0000)
val RedDark = Color(0xFF990000)
val RedContainer = Color(0xFFFFDAD6)
val Surface = Color(0xFFFAFAFA)
val OnSurface = Color(0xFF1C1B1F)
val SurfaceVariant = Color(0xFFEEEEEE)
val Gray = Color(0xFF8A8A8A)

private val LightColors = lightColorScheme(
    primary         = Red,
    onPrimary       = Color.White,
    primaryContainer = RedContainer,
    secondary       = Red,
    onSecondary     = Color.White,
    surface         = Surface,
    onSurface       = OnSurface,
    background      = Surface,
    onBackground    = OnSurface,
    surfaceVariant  = SurfaceVariant,
)

@Composable
fun GravadorTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        content = content
    )
}
