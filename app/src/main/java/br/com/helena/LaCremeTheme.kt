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

// Paleta 0.8.1 "Ameixa & Creme": noite de ameixa, lavanda como identidade e um creme quente
// (o "Creme" de laCreme) reservado para sugestões, avisos de custo e realces raros.
// Os nomes dos tokens foram mantidos para todas as telas.
internal val Night = Color(0xFF0F0C13)
internal val Panel = Color(0xFF18141E)
internal val Raised = Color(0xFF211B29)
internal val Selected = Color(0xFF2C2437)
internal val Lavender = Color(0xFFC6A4F2)
internal val Violet = Color(0xFF9B7BE0)
internal val Periwinkle = Color(0xFFB4BFFA)
internal val Creme = Color(0xFFF1D3A8)
internal val Ink = Color(0xFFF3EEF7)
internal val Muted = Color(0xFFBDB1CC)
internal val Line = Color(0xFF342C3F)
internal val Outline = Color(0xFF8C7E9C)
internal val Danger = Color(0xFFFFB4AB)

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
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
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
            tertiary = Creme, onTertiary = Night, tertiaryContainer = Color(0xFF3A2F24), onTertiaryContainer = Creme,
            error = Danger, onError = Night, errorContainer = Color(0xFF4A2026), onErrorContainer = Danger,
            surfaceContainerLowest = Color(0xFF0B090E), surfaceContainerLow = Night, surfaceContainer = Panel,
            surfaceContainerHigh = Raised, surfaceContainerHighest = Selected, surfaceBright = Selected,
            surfaceVariant = Panel, outline = Outline, outlineVariant = Line, inversePrimary = Violet
        ),
        typography = LaCremeTypography,
        shapes = LaCremeShapes,
        content = content
    )
}
