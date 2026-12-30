package dev.unikey.ui.keyboard

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import dev.unikey.converter.model.KeyboardMode

@Immutable
data class KeyboardPalette(
    val background: Color,
    val headerSurface: Color,
    val keySurface: Color,
    val keyPressed: Color,
    val controlKeySurface: Color,
    val controlKeyPressed: Color,
    val keyText: Color,
    val keySubText: Color,
    val divider: Color,
    val popupSurface: Color,
    val popupText: Color,
    val isDark: Boolean,
)

@Composable
fun rememberKeyboardPalette(): KeyboardPalette {
    val dark = isSystemInDarkTheme()
    return if (dark) {
        KeyboardPalette(
            background = Color(0xFF111318),
            headerSurface = Color(0xFF181B22),
            keySurface = Color(0xFF252A34),
            keyPressed = Color(0xFF394152),
            controlKeySurface = Color(0xFF1B1F27),
            controlKeyPressed = Color(0xFF2F3645),
            keyText = Color(0xFFF3F4F6),
            keySubText = Color(0xFF9CA3AF),
            divider = Color(0xFF2B303B),
            popupSurface = Color(0xFF333B4D),
            popupText = Color(0xFFFFFFFF),
            isDark = true,
        )
    } else {
        KeyboardPalette(
            background = Color(0xFFE5E9F0),
            headerSurface = Color(0xFFEDF0F5),
            keySurface = Color(0xFFFFFFFF),
            keyPressed = Color(0xFFD8E1EE),
            controlKeySurface = Color(0xFFD5DCE6),
            controlKeyPressed = Color(0xFFC0CAD8),
            keyText = Color(0xFF111827),
            keySubText = Color(0xFF4B5563),
            divider = Color(0xFFCBD5E1),
            popupSurface = Color(0xFF1F2937),
            popupText = Color(0xFFFFFFFF),
            isDark = false,
        )
    }
}

fun KeyboardMode.accentColor(isDark: Boolean): Color = when (this) {
    KeyboardMode.KANA -> if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    KeyboardMode.ALPHA -> if (isDark) Color(0xFF34D399) else Color(0xFF059669)
    KeyboardMode.NUMBER -> if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
    KeyboardMode.SYMBOL -> if (isDark) Color(0xFFA78BFA) else Color(0xFF7C3AED)
    KeyboardMode.EMOJI -> if (isDark) Color(0xFFF472B6) else Color(0xFFDB2777)
}

fun KeyboardMode.accentContainerColor(isDark: Boolean): Color = when (this) {
    KeyboardMode.KANA -> if (isDark) Color(0xFF1D3557) else Color(0xFFDBEAFE)
    KeyboardMode.ALPHA -> if (isDark) Color(0xFF134E4A) else Color(0xFFD1FAE5)
    KeyboardMode.NUMBER -> if (isDark) Color(0xFF451A03) else Color(0xFFFEF3C7)
    KeyboardMode.SYMBOL -> if (isDark) Color(0xFF3B1D60) else Color(0xFFEDE9FE)
    KeyboardMode.EMOJI -> if (isDark) Color(0xFF501835) else Color(0xFFFCE7F3)
}
