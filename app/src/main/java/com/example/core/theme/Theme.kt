package com.example.core.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

enum class AppThemeMode(val labelAr: String) {
    SYSTEM("تلقائي حسب النظام"),
    DARK("الوضع الداكن الفخم"),
    LIGHT("الوضع الفاتح")
}

private val StudioDarkColorScheme = darkColorScheme(
    primary = CinemaAmberGold,
    onPrimary = Color(0xFF1B1200),
    primaryContainer = CinemaAmberDark,
    onPrimaryContainer = CinemaAmberLight,
    secondary = ElectricCyan,
    onSecondary = Color(0xFF002229),
    secondaryContainer = ElectricCyanDark,
    onSecondaryContainer = ElectricCyanLight,
    tertiary = StudioRoseCoral,
    onTertiary = Color(0xFF3A0010),
    tertiaryContainer = StudioRoseDark,
    onTertiaryContainer = Color(0xFFFFD9E0),
    background = ObsidianBackground,
    onBackground = DarkOnBackground,
    surface = CarbonSurface,
    onSurface = DarkOnBackground,
    surfaceVariant = MidnightSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = Color(0xFF080B11),
    surfaceContainerLow = Color(0xFF0F141F),
    surfaceContainer = CarbonSurface,
    surfaceContainerHigh = MidnightSurfaceVariant,
    surfaceContainerHighest = ElevatedStudioSurface,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = StudioRoseCoral,
    onError = Color(0xFF3A0010)
)

private val StudioLightColorScheme = lightColorScheme(
    primary = BronzeAmberPrimary,
    onPrimary = Color.White,
    primaryContainer = BronzeAmberContainer,
    onPrimaryContainer = BronzeAmberOnContainer,
    secondary = OceanCyanSecondary,
    onSecondary = Color.White,
    secondaryContainer = OceanCyanContainer,
    onSecondaryContainer = OceanCyanOnContainer,
    tertiary = CrimsonTertiary,
    onTertiary = Color.White,
    tertiaryContainer = CrimsonContainer,
    onTertiaryContainer = Color(0xFF400010),
    background = AlabasterBackground,
    onBackground = LightOnBackground,
    surface = PearlSurface,
    onSurface = LightOnBackground,
    surfaceVariant = SoftMistSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF3F5FA),
    surfaceContainer = SoftMistSurfaceVariant,
    surfaceContainerHigh = Color(0xFFE5EAF3),
    surfaceContainerHighest = Color(0xFFDCE3EF),
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = CrimsonTertiary,
    onError = Color.White
)

val VidyohatekShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun VidyohatekTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    useDynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }

    val colorScheme = when {
        useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> StudioDarkColorScheme
        else -> StudioLightColorScheme
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VidyohatekTypography,
            shapes = VidyohatekShapes,
            content = content
        )
    }
}
