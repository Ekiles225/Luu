package com.aura.music.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Background = Color(0xFF0B0B0F)
val Surface = Color(0xFF16161D)
val DefaultAccent = Color(0xFFB69CFF)

private val AuraTypography = Typography(
    headlineLarge = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 14.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
)

/**
 * Tema oscuro cuyo color de acento sigue a la portada que suena (extraído con Palette).
 * La transición entre colores es animada para que cambiar de canción se sienta fluido.
 */
@Composable
fun AuraTheme(accent: Color = DefaultAccent, content: @Composable () -> Unit) {
    val animatedAccent by animateColorAsState(accent, tween(700), label = "accent")
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = animatedAccent,
            onPrimary = Color.Black,
            secondary = animatedAccent.copy(alpha = 0.7f),
            background = Background,
            onBackground = Color.White,
            surface = Surface,
            onSurface = Color.White,
            surfaceVariant = Color(0xFF22222B),
            onSurfaceVariant = Color(0xFFA8A8B3),
        ),
        typography = AuraTypography,
    ) {
        // Sin esto, Text e Icon fuera de un Surface usan negro por defecto (invisible en fondo oscuro).
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}
