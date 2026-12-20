package com.example.myapplication.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Sampled from the Bluetooth mark. Keep the brightest tones for decorative accents.
private val IceCyan = Color(0xFF98E9FB)
private val SkyBlue = Color(0xFF71CBF7)
private val BloomBlue = Color(0xFF4791EC)
internal val BluetoothGradient = Brush.linearGradient(listOf(IceCyan, SkyBlue, BloomBlue))
internal val ConnectedDeviceGreen = Color(0xFF159968)
internal val DeepBlueButton = Color(0xFF1D4E89)

internal val PearlLight = lightColorScheme(
    primary = Color(0xFF1765C5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEEFF),
    onPrimaryContainer = Color(0xFF10529D),
    secondary = Color(0xFF006890),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9F6FF),
    onSecondaryContainer = Color(0xFF004D6C),
    background = Color(0xFFEEF5FD),
    onBackground = Color(0xFF112D50),
    surface = Color.White,
    onSurface = Color(0xFF112D50),
    surfaceVariant = Color(0xFFE4EFFB),
    onSurfaceVariant = Color(0xFF49637F),
    surfaceTint = BloomBlue,
    outline = Color(0xFF829DB9),
    outlineVariant = Color(0xFFD3E3F6)
)

internal val PearlDark = darkColorScheme(
    primary = Color(0xFF87C8FF),
    onPrimary = Color(0xFF002E5A),
    primaryContainer = Color(0xFF173F6B),
    onPrimaryContainer = Color(0xFFB5DEFF),
    secondary = IceCyan,
    onSecondary = Color(0xFF00364D),
    secondaryContainer = Color(0xFF104158),
    onSecondaryContainer = Color(0xFFC1F2FF),
    background = Color(0xFF091525),
    onBackground = Color(0xFFE4F1FF),
    surface = Color(0xFF12263E),
    onSurface = Color(0xFFE4F1FF),
    surfaceVariant = Color(0xFF203A55),
    onSurfaceVariant = Color(0xFFB2CBE4),
    surfaceTint = SkyBlue,
    outline = Color(0xFF7393B6),
    outlineVariant = Color(0xFF2B4765)
)
