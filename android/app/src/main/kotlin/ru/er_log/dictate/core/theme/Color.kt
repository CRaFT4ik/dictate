package ru.er_log.dictate.core.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

internal val Mint = Color(0xFF81F1C5)
internal val Ink = Color(0xFF142E2A)
internal val Coral = Color(0xFFFF917F)
private val Green = Color(0xFF066B58)
private val Mist = Color(0xFFF7F8F5)
private val Night = Color(0xFF0B1918)

internal val LightColorScheme = lightColorScheme(
    primary = Green, onPrimary = Color.White,
    secondary = Color(0xFF326658), tertiary = Color(0xFF176575),
    primaryContainer = Color(0xFFD8F6E8), onPrimaryContainer = Ink,
    secondaryContainer = Color(0xFFE2F2EB), onSecondaryContainer = Green,
    background = Mist, onBackground = Ink, surface = Mist, onSurface = Ink,
    surfaceVariant = Color(0xFFE4ECE7), onSurfaceVariant = Color(0xFF526C64),
    surfaceContainer = Color.White, surfaceContainerLow = Color.White,
    surfaceContainerHigh = Color(0xFFEDF4EF), surfaceContainerHighest = Color(0xFFE1EBE5),
    outline = Color(0xFF657D74), outlineVariant = Color(0xFFDCE4DF),
)

internal val DarkColorScheme = darkColorScheme(
    primary = Mint, onPrimary = Ink, secondary = Color(0xFF9CCFC1),
    primaryContainer = Color(0xFF104D40), onPrimaryContainer = Mint,
    secondaryContainer = Color(0xFF254942), onSecondaryContainer = Color(0xFFB2F4DB),
    background = Night, onBackground = Color(0xFFECF7F1),
    surface = Night, onSurface = Color(0xFFECF7F1),
    surfaceVariant = Color(0xFF253E38), onSurfaceVariant = Color(0xFFA8BEB7),
    surfaceContainer = Color(0xFF142825), surfaceContainerLow = Color(0xFF10221F),
    surfaceContainerHigh = Color(0xFF1C3530), surfaceContainerHighest = Color(0xFF294640),
    outline = Color(0xFF7F9990), outlineVariant = Color(0xFF2C4942),
)
