package dev.clashdev.game.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

val LocalClashDevTypography = staticCompositionLocalOf { ClashDevTypography.scaled(100) }

private val DarkScheme = darkColorScheme(
    primary = ClashDevColors.accentPrimary,
    onPrimary = ClashDevColors.textPrimary,
    secondary = ClashDevColors.accentGold,
    onSecondary = ClashDevColors.textOnGold,
    background = ClashDevColors.surfaceCanvas,
    onBackground = ClashDevColors.textPrimary,
    surface = ClashDevColors.surfacePanel,
    onSurface = ClashDevColors.textPrimary,
    surfaceVariant = ClashDevColors.surfaceCard,
    onSurfaceVariant = ClashDevColors.textSecondary,
    error = ClashDevColors.accentDanger,
    onError = ClashDevColors.textPrimary,
    outline = ClashDevColors.borderDefault,
)

@Composable
fun ClashDevTheme(
    textScalePct: Int = 100,
    content: @Composable () -> Unit,
) {
    val typography = ClashDevTypography.scaled(textScalePct)
    CompositionLocalProvider(LocalClashDevTypography provides typography) {
        MaterialTheme(
            colorScheme = DarkScheme,
            content = content,
        )
    }
}

object ClashDevTheme {
    val typography: ClashDevTypography
        @Composable get() = LocalClashDevTypography.current
}
