package com.popo.chat.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Palette mirrors web/src/css/style.css
val PopoBg = Color(0xFF0F172A)
val PopoCard = Color(0xFF1E293B)
val PopoBorder = Color(0xFF334155)
val PopoText = Color(0xFFF8FAFC)
val PopoSubText = Color(0xFF94A3B8)
val PopoPrimary = Color(0xFF3B82F6)
val PopoPrimaryDark = Color(0xFF2563EB)
val PopoDanger = Color(0xFFEF4444)
val PopoSuccess = Color(0xFF22C55E)

private val DarkColors = darkColorScheme(
    primary = PopoPrimary,
    onPrimary = Color.White,
    secondary = PopoPrimaryDark,
    background = PopoBg,
    surface = PopoCard,
    surfaceVariant = PopoBorder,
    onSurface = PopoText,
    onSurfaceVariant = PopoSubText,
    outline = PopoBorder,
    error = PopoDanger
)

@Composable
fun PopoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, content = content)
}
