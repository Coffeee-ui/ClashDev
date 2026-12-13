package dev.clashdev.game.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * Shape tokens from DESIGN.md §2.3 & §4.
 */
object ClashDevShapes {
    val pill = RoundedCornerShape(50)
    val card = RoundedCornerShape(10.dp)
    val thumbButton = RoundedCornerShape(12.dp)
    val modal = RoundedCornerShape(16.dp)
    val drawer = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
    val bottomSheet = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
}
