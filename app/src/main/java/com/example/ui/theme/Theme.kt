package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val GodmodeDarkColorScheme = darkColorScheme(
    primary = SignalBuyEmerald,
    onPrimary = Color(0xFF002412),
    primaryContainer = SignalBuyContainer,
    onPrimaryContainer = SignalBuyEmerald,
    secondary = AiCyanAccent,
    onSecondary = Color(0xFF00232C),
    secondaryContainer = AiCyanContainer,
    onSecondaryContainer = AiCyanAccent,
    tertiary = SignalWarnAmber,
    onTertiary = Color(0xFF2A1B00),
    tertiaryContainer = SignalWarnContainer,
    onTertiaryContainer = SignalWarnAmber,
    error = SignalSellCrimson,
    onError = Color(0xFFFFFFFF),
    errorContainer = SignalSellContainer,
    onErrorContainer = SignalSellCrimson,
    background = ObsidianVoid,
    onBackground = TextPrimary,
    surface = CharcoalSurface,
    onSurface = TextPrimary,
    surfaceVariant = CharcoalElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = CharcoalSurface,
    surfaceContainer = CharcoalElevated,
    surfaceContainerHigh = CharcoalHigh,
    outline = HairlineBorder,
    outlineVariant = Color(0xFF1C2434)
)

private val GodmodeLightColorScheme = lightColorScheme(
    primary = Color(0xFF00A152),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6F9E6),
    onPrimaryContainer = Color(0xFF00381B),
    secondary = Color(0xFF007EA7),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD2F1FC),
    onSecondaryContainer = Color(0xFF002836),
    tertiary = Color(0xFFD48800),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFEECC),
    onTertiaryContainer = Color(0xFF332000),
    error = Color(0xFFD91E41),
    onError = Color.White,
    errorContainer = Color(0xFFFFDCE2),
    onErrorContainer = Color(0xFF420411),
    background = LightSurface,
    onBackground = LightTextPrimary,
    surface = LightCard,
    onSurface = LightTextPrimary,
    surfaceVariant = Color(0xFFE7ECF4),
    onSurfaceVariant = LightTextSecondary,
    outline = Color(0xFFCBD5E1)
)

val GodmodeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun GodmodeAiTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) GodmodeDarkColorScheme else GodmodeLightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = GodmodeTypography,
        shapes = GodmodeShapes,
        content = content
    )
}
