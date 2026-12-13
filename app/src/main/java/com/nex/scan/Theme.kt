package com.nex.scan

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val NexScheme = lightColorScheme(
    primary = Color(0xFF3B82F6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEAFF),
    onPrimaryContainer = Color(0xFF0B3A82),
    secondary = Color(0xFF2563EB),
    background = Color(0xFFF4F8FF),
    onBackground = Color(0xFF0F1B33),
    surface = Color.White,
    onSurface = Color(0xFF0F1B33),
    surfaceVariant = Color(0xFFE8F0FE),
    onSurfaceVariant = Color(0xFF5B6B88),
    outline = Color(0xFFD3E1F8),
    error = Color(0xFFEF4444),
    surfaceTint = Color.Transparent
)

@Composable
fun NexTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = NexScheme, content = content)
}
