package com.avitohunter.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.avitohunter.app.domain.model.ThemeMode

@Immutable
data class AvitoExtendedColors(
    val liveGreen: Color,
    val liveGreenContainer: Color,
    val onLiveGreen: Color,
    val nightBlue: Color,
    val nightBlueContainer: Color,
    val warningAmber: Color,
    val warningAmberContainer: Color,
    val freshPurple: Color,
    val freshPurpleContainer: Color,
    val starGold: Color,
    val blacklistedSurface: Color,
    val viewedSurface: Color,
    val disabledSurface: Color,
    val disabledBorder: Color,
    val cardBorder: Color,
    val accentBorder: Color,
    val headerTint: Color,
    val mutedInactive: Color,
    val mutedInactiveContainer: Color,
    val capsuleSurface: Color
)

val LocalAvitoColors = staticCompositionLocalOf {
    AvitoExtendedColors(
        liveGreen = Color(0xFF16A34A),
        liveGreenContainer = Color(0xFFDCFCE7),
        onLiveGreen = Color(0xFFFFFFFF),
        nightBlue = Color(0xFF3F51B5),
        nightBlueContainer = Color(0xFFE8EDFF),
        warningAmber = Color(0xFFD97706),
        warningAmberContainer = Color(0xFFFEF3C7),
        freshPurple = Color(0xFF7C3AED),
        freshPurpleContainer = Color(0xFFF3E8FF),
        starGold = Color(0xFFF59E0B),
        blacklistedSurface = Color(0xFFFDECEC),
        viewedSurface = Color(0xFFECEFF4),
        disabledSurface = Color(0xFFEDEFF3),
        disabledBorder = Color(0xFFC5CBD6),
        cardBorder = Color(0xFFD6E0F5),
        accentBorder = Color(0xFF4F67E8),
        headerTint = Color(0xFFEBF0FF),
        mutedInactive = Color(0xFF64748B),
        mutedInactiveContainer = Color(0xFFE8EDF5),
        capsuleSurface = Color(0xFFF5F8FF)
    )
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF1D4ED8),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDBEAFE),
    onSecondaryContainer = Color(0xFF1E3A8A),
    tertiary = Color(0xFF4F46E5),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE8EDFF),
    onTertiaryContainer = Color(0xFF312E81),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    background = Color(0xFFF4F6FB),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFEBF0F8),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFF93B4F8),
    outlineVariant = Color(0xFFD6E0F5)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = Color(0xFF0B2545),
    primaryContainer = Color(0xFF1E3A5F),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF60A5FA),
    onSecondary = Color(0xFF0B2545),
    secondaryContainer = Color(0xFF1E3A5F),
    onSecondaryContainer = Color(0xFFDBEAFE),
    tertiary = Color(0xFFA5B4FC),
    onTertiary = Color(0xFF1E1B4B),
    tertiaryContainer = Color(0xFF2B3566),
    onTertiaryContainer = Color(0xFFE0E7FF),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2),
    background = Color(0xFF0F141B),
    onBackground = Color(0xFFE5EAF0),
    surface = Color(0xFF161E28),
    onSurface = Color(0xFFE5EAF0),
    surfaceVariant = Color(0xFF1F2B3A),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF4B6FA5),
    outlineVariant = Color(0xFF28374D)
)

private val AshColors = darkColorScheme(
    primary = Color(0xFF7DD3FC),
    onPrimary = Color(0xFF0C2D48),
    primaryContainer = Color(0xFF2A3D52),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF7DD3FC),
    onSecondary = Color(0xFF0C2D48),
    secondaryContainer = Color(0xFF2A3D52),
    onSecondaryContainer = Color(0xFFE0F2FE),
    tertiary = Color(0xFFC4B5FD),
    onTertiary = Color(0xFF2E2252),
    tertiaryContainer = Color(0xFF393E60),
    onTertiaryContainer = Color(0xFFEDE9FE),
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF4C1111),
    errorContainer = Color(0xFF6B2323),
    onErrorContainer = Color(0xFFFEE2E2),
    background = Color(0xFF22252B),
    onBackground = Color(0xFFE4E6EB),
    surface = Color(0xFF2B3038),
    onSurface = Color(0xFFE4E6EB),
    surfaceVariant = Color(0xFF353C47),
    onSurfaceVariant = Color(0xFFB0B7C3),
    outline = Color(0xFF6384B8),
    outlineVariant = Color(0xFF3E4858)
)

private val LightExtended = AvitoExtendedColors(
    liveGreen = Color(0xFF16A34A),
    liveGreenContainer = Color(0xFFDCFCE7),
    onLiveGreen = Color(0xFFFFFFFF),
    nightBlue = Color(0xFF3F51B5),
    nightBlueContainer = Color(0xFFE8EDFF),
    warningAmber = Color(0xFFD97706),
    warningAmberContainer = Color(0xFFFEF3C7),
    freshPurple = Color(0xFF7C3AED),
    freshPurpleContainer = Color(0xFFF3E8FF),
    starGold = Color(0xFFF59E0B),
    blacklistedSurface = Color(0xFFFDECEC),
    viewedSurface = Color(0xFFECEFF4),
    disabledSurface = Color(0xFFEDEFF3),
    disabledBorder = Color(0xFFC5CBD6),
    cardBorder = Color(0xFFD6E0F5),
    accentBorder = Color(0xFF4F67E8),
    headerTint = Color(0xFFEBF0FF),
    mutedInactive = Color(0xFF52627A),
    mutedInactiveContainer = Color(0xFFEBF0FA),
    capsuleSurface = Color(0xFFF5F8FF)
)

private val DarkExtended = AvitoExtendedColors(
    liveGreen = Color(0xFF22C55E),
    liveGreenContainer = Color(0xFF14532D),
    onLiveGreen = Color(0xFF052E16),
    nightBlue = Color(0xFF93A8FF),
    nightBlueContainer = Color(0xFF232F52),
    warningAmber = Color(0xFFFBBF24),
    warningAmberContainer = Color(0xFF78350F),
    freshPurple = Color(0xFFA78BFA),
    freshPurpleContainer = Color(0xFF2E1F4E),
    starGold = Color(0xFFFBBF24),
    blacklistedSurface = Color(0xFF331B1F),
    viewedSurface = Color(0xFF1B212A),
    disabledSurface = Color(0xFF1A2029),
    disabledBorder = Color(0xFF333D4B),
    cardBorder = Color(0xFF28374D),
    accentBorder = Color(0xFF6088E8),
    headerTint = Color(0xFF1D293D),
    mutedInactive = Color(0xFF94A3B8),
    mutedInactiveContainer = Color(0xFF1E293B),
    capsuleSurface = Color(0xFF192230)
)

private val AshExtended = AvitoExtendedColors(
    liveGreen = Color(0xFF22C55E),
    liveGreenContainer = Color(0xFF1F473A),
    onLiveGreen = Color(0xFF062E22),
    nightBlue = Color(0xFFA5B4FC),
    nightBlueContainer = Color(0xFF333C5C),
    warningAmber = Color(0xFFFCD34D),
    warningAmberContainer = Color(0xFF5A4520),
    freshPurple = Color(0xFFC4B5FD),
    freshPurpleContainer = Color(0xFF3B2D59),
    starGold = Color(0xFFFCD34D),
    blacklistedSurface = Color(0xFF3D272B),
    viewedSurface = Color(0xFF262A31),
    disabledSurface = Color(0xFF282C33),
    disabledBorder = Color(0xFF454C57),
    cardBorder = Color(0xFF3E4858),
    accentBorder = Color(0xFF6E92D8),
    headerTint = Color(0xFF313B4D),
    mutedInactive = Color(0xFFA8B0BC),
    mutedInactiveContainer = Color(0xFF343C4A),
    capsuleSurface = Color(0xFF303642)
)

@Composable
fun AvitoHunterTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val (colorScheme, extendedColors) = when (themeMode) {
        ThemeMode.SYSTEM -> if (systemDark) DarkColors to DarkExtended else LightColors to LightExtended
        ThemeMode.LIGHT -> LightColors to LightExtended
        ThemeMode.DARK -> DarkColors to DarkExtended
        ThemeMode.ASH -> AshColors to AshExtended
    }

    CompositionLocalProvider(LocalAvitoColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography(),
            content = content
        )
    }
}
