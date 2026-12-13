package dev.clashdev.game.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Typography tokens from DESIGN.md §2.2, scaled by settings.text_scale (100/115/130%).
 */
data class ClashDevTypography(
    val displayTitle: TextStyle,
    val sectionHeader: TextStyle,
    val cardTitle: TextStyle,
    val bodyRegular: TextStyle,
    val hudCounter: TextStyle,
    val microBadge: TextStyle,
    val popupFloating: TextStyle,
) {
    companion object {
        fun scaled(textScalePct: Int): ClashDevTypography {
            val s = textScalePct.coerceIn(100, 130) / 100f
            return ClashDevTypography(
                displayTitle = TextStyle(
                    fontFamily = FontFamily.Serif,
                    fontSize = (22f * s).sp,
                    lineHeight = (22f * 1.15f * s).sp,
                    fontWeight = FontWeight.Bold,
                    color = ClashDevColors.textPrimary,
                ),
                sectionHeader = TextStyle(
                    fontSize = (15f * s).sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp,
                    color = ClashDevColors.textPrimary,
                ),
                cardTitle = TextStyle(
                    fontSize = (14f * s).sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ClashDevColors.textPrimary,
                ),
                bodyRegular = TextStyle(
                    fontSize = (13f * s).sp,
                    fontWeight = FontWeight.Normal,
                    color = ClashDevColors.textPrimary,
                ),
                hudCounter = TextStyle(
                    fontSize = (13f * s).sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                    color = ClashDevColors.textPrimary,
                ),
                microBadge = TextStyle(
                    fontSize = (11f * s).sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                    color = ClashDevColors.textPrimary,
                ),
                popupFloating = TextStyle(
                    fontSize = (14f * s).sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFeatureSettings = "tnum",
                    color = ClashDevColors.textPrimary,
                ),
            )
        }
    }
}
