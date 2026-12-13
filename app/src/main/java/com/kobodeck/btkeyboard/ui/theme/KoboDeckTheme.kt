package com.kobodeck.btkeyboard.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kobodeck.btkeyboard.R

val SpaceGroteskFontFamily = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Normal),
    Font(R.font.space_grotesk, FontWeight.Medium),
    Font(R.font.space_grotesk, FontWeight.SemiBold),
    Font(R.font.space_grotesk, FontWeight.Bold)
)

val JetBrainsMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.Bold)
)

@Immutable
data class KoboDeckExtendedColors(
    val surfaceCard: Color,
    val surfaceInset: Color,
    val pinnedSurface: Color,
    val pinnedCard: Color,
    val cardBorder: Color,
    val progressTrack: Color,
    val activeContainer: Color,
    val activeBorder: Color,
    val activeBright: Color,
    val activeContent: Color,
    val ctaContainerStart: Color,
    val ctaContainerEnd: Color,
    val ctaBorder: Color,
    val ctaIconContainer: Color,
    val ctaContent: Color,
    val ctaChevron: Color,
    val scrollbarTrack: Color,
    val scrollbarThumb: Color,
    val scrollbarThumbActive: Color,
    val warnContainer: Color,
    val warnBorder: Color,
    val warnContent: Color,
    val dangerContainer: Color,
    val dangerBorder: Color,
    val dangerContent: Color,
    val statusOffline: Color,
    val gateScrim: Color
)

private val OledExtendedColors = KoboDeckExtendedColors(
    surfaceCard = Color(0xFF14161A),
    surfaceInset = Color(0xFF1A1C22),
    pinnedSurface = Color(0xFF171A21),
    pinnedCard = Color(0xFF1F232C),
    cardBorder = Color(0xFF2E323A),
    progressTrack = Color(0xFF262A32),
    activeContainer = Color(0xFF19322A),
    activeBorder = Color(0xFF2E8A66),
    activeBright = Color(0xFF4CC07E),
    activeContent = Color(0xFFB0F2D4),
    ctaContainerStart = Color(0xFF1B4378),
    ctaContainerEnd = Color(0xFF255A9E),
    ctaBorder = Color(0xFF5B9BF0),
    ctaIconContainer = Color(0x29FFFFFF),
    ctaContent = Color(0xFFF4F8FF),
    ctaChevron = Color(0xFFCFE4FF),
    scrollbarTrack = Color(0xFF1E222A),
    scrollbarThumb = Color(0xFF5C6678),
    scrollbarThumbActive = Color(0xFF8C98AD),
    warnContainer = Color(0xFF423016),
    warnBorder = Color(0xFFD49834),
    warnContent = Color(0xFFFFE2A4),
    dangerContainer = Color(0xFF3A1A1C),
    dangerBorder = Color(0xFFB04C50),
    dangerContent = Color(0xFFFFD4D4),
    statusOffline = Color(0xFF787E88),
    gateScrim = Color(0xCC06080C)
)

val LocalKoboDeckColors = staticCompositionLocalOf { OledExtendedColors }

private val KoboDeckDarkColorScheme = darkColorScheme(
    primary = Color(0xFF4CC07E),
    onPrimary = Color(0xFF042214),
    primaryContainer = Color(0xFF19322A),
    onPrimaryContainer = Color(0xFFB0F2D4),
    secondary = Color(0xFF8AA498),
    onSecondary = Color(0xFF14241D),
    secondaryContainer = Color(0xFF1F262C),
    onSecondaryContainer = Color(0xFFD5E2DC),
    tertiary = Color(0xFFD49834),
    onTertiary = Color(0xFF2A1B04),
    tertiaryContainer = Color(0xFF423016),
    onTertiaryContainer = Color(0xFFFFE2A4),
    error = Color(0xFFE26A6C),
    onError = Color(0xFF3A0A0D),
    errorContainer = Color(0xFF3A1A1C),
    onErrorContainer = Color(0xFFFFD4D4),
    background = Color(0xFF000000),
    onBackground = Color(0xFFECEEF2),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFECEEF2),
    surfaceVariant = Color(0xFF1A1C22),
    onSurfaceVariant = Color(0xFF9AA0AA),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF101216),
    surfaceContainer = Color(0xFF14161A),
    surfaceContainerHigh = Color(0xFF1A1C22),
    surfaceContainerHighest = Color(0xFF242830),
    outline = Color(0xFF464C58),
    outlineVariant = Color(0xFF2E323A)
)

private val KoboDeckTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp
    ),
    titleSmall = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

private val KoboDeckShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp)
)

@Composable
fun KoboDeckTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalKoboDeckColors provides OledExtendedColors) {
        MaterialTheme(
            colorScheme = KoboDeckDarkColorScheme,
            typography = KoboDeckTypography,
            shapes = KoboDeckShapes,
            content = content
        )
    }
}

object KoboDeckThemeTokens {
    val colors: KoboDeckExtendedColors
        @Composable get() = LocalKoboDeckColors.current
}
