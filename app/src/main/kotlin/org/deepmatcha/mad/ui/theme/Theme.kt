
package org.deepmatcha.mad.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val MoaColorScheme = lightColorScheme(
    primary = MoaBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE8EEFA),
    onPrimaryContainer = MoaText,
    inversePrimary = MoaLightBlue,

    secondary = MoaLightBlue,
    onSecondary = MoaText,
    secondaryContainer = Color(0xFFEAF0FA),
    onSecondaryContainer = MoaText,

    tertiary = Color(0xFF26BED8),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE5F7FB),
    onTertiaryContainer = MoaText,

    background = MoaBackground,
    onBackground = MoaText,

    surface = MoaSurface,
    onSurface = MoaText,
    surfaceVariant = Color(0xFFF2F4F8),
    onSurfaceVariant = MoaGray,
    surfaceTint = Color.Transparent,

    inverseSurface = MoaText,
    inverseOnSurface = Color.White,

    error = MoaRed,
    onError = Color.White,
    errorContainer = MoaErrorBackground,
    onErrorContainer = Color(0xFF8F1D2B),

    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE3E8F0),
    scrim = Color.Black,

    surfaceBright = Color.White,
    surfaceDim = Color(0xFFE8EBF1),

    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFBFCFD),
    surfaceContainer = Color(0xFFF8F9FB),
    surfaceContainerHigh = Color(0xFFF5F7FB),
    surfaceContainerHighest = Color(0xFFEFF2F7)
)

@Composable
fun MoaTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = MoaColorScheme,
        content = content
    )
}
