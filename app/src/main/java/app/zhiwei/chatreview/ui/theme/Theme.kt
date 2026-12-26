package app.zhiwei.chatreview.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ZhiweiLightColorScheme = lightColorScheme(
    primary = ZhiweiPalette.SagePrimary,
    onPrimary = ZhiweiPalette.OnSagePrimary,
    primaryContainer = ZhiweiPalette.CeladonContainer,
    onPrimaryContainer = ZhiweiPalette.OnCeladonContainer,
    secondary = ZhiweiPalette.SlateSecondary,
    onSecondary = ZhiweiPalette.OnSagePrimary,
    secondaryContainer = ZhiweiPalette.SlateContainer,
    onSecondaryContainer = ZhiweiPalette.OnSlateContainer,
    tertiary = ZhiweiPalette.TerracottaRisk,
    onTertiary = ZhiweiPalette.OnSagePrimary,
    tertiaryContainer = ZhiweiPalette.TerracottaContainer,
    onTertiaryContainer = ZhiweiPalette.OnTerracottaContainer,
    error = ZhiweiPalette.CinnabarError,
    onError = ZhiweiPalette.OnSagePrimary,
    errorContainer = ZhiweiPalette.CinnabarContainer,
    onErrorContainer = ZhiweiPalette.OnCinnabarContainer,
    background = ZhiweiPalette.PaperSurface,
    onBackground = ZhiweiPalette.CharcoalInk,
    surface = ZhiweiPalette.PaperSurface,
    onSurface = ZhiweiPalette.CharcoalInk,
    surfaceVariant = ZhiweiPalette.LinenLow,
    onSurfaceVariant = ZhiweiPalette.WarmGraphite,
    surfaceContainerLowest = ZhiweiPalette.IvoryCard,
    surfaceContainerLow = ZhiweiPalette.LinenLow,
    surfaceContainer = ZhiweiPalette.OatContainer,
    surfaceContainerHigh = ZhiweiPalette.OatContainer,
    surfaceContainerHighest = ZhiweiPalette.InkOutline,
    outline = ZhiweiPalette.InkStrongOutline,
    outlineVariant = ZhiweiPalette.InkOutline,
)

val ZhiweiShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

/**
 * Editorial spacing & concentric corner-radius tokens.
 * Enforces group-gap >= 1.5x-2x inner-gap and concentric nested radii across all screens.
 */
object ZhiweiSpacing {
    val ScreenHorizontal = 16.dp
    val SectionGap = 18.dp
    val CardGap = 12.dp
    val InlineGap = 8.dp
    val CardPaddingH = 18.dp
    val CardPaddingV = 16.dp
    val CompactPadding = 12.dp
}

object ZhiweiRadii {
    val Hero = 22.dp
    val Card = 18.dp
    val Control = 14.dp
    val Nested = 12.dp
    val Pill = 999.dp
}

@Composable
fun ZhiweiTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = ZhiweiLightColorScheme,
        typography = ZhiweiTypography,
        shapes = ZhiweiShapes,
        content = content,
    )
}
