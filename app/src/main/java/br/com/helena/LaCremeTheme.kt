package br.com.helena

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// Paleta original do laCreme (roxo noturno com lavanda).
internal val Night = Color(0xFF1C1625)
internal val Panel = Color(0xFF292034)
internal val Selected = Color(0xFF3B2D4C)
internal val Lavender = Color(0xFFC7A2F0)
internal val Periwinkle = Color(0xFFB4BFFA)
internal val Ink = Color(0xFFF2EDF6)
internal val Muted = Color(0xFFBFB2CF)
internal val Line = Color(0xFF51435F)
internal val Outline = Color(0xFF8D7E9D)

private val Serif = FontFamily.Serif

private val LaCremeTypography: Typography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = Serif),
        displayMedium = base.displayMedium.copy(fontFamily = Serif),
        displaySmall = base.displaySmall.copy(fontFamily = Serif),
        headlineLarge = base.headlineLarge.copy(fontFamily = Serif),
        headlineMedium = base.headlineMedium.copy(fontFamily = Serif),
        headlineSmall = base.headlineSmall.copy(fontFamily = Serif),
        titleLarge = base.titleLarge.copy(fontFamily = Serif, fontWeight = FontWeight.SemiBold),
        labelSmall = base.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = base.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    )
}

private val LaCremeShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
internal fun LaCremeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Night, surface = Panel, primary = Lavender, onPrimary = Night,
            onBackground = Ink, onSurface = Ink, onSurfaceVariant = Muted,
            secondary = Periwinkle, onSecondary = Night, secondaryContainer = Selected,
            onSecondaryContainer = Ink, primaryContainer = Selected, onPrimaryContainer = Lavender,
            surfaceContainerLow = Night, surfaceContainer = Panel, surfaceContainerHigh = Selected,
            surfaceVariant = Panel, outline = Outline, outlineVariant = Line
        ),
        typography = LaCremeTypography,
        shapes = LaCremeShapes,
        content = content
    )
}
