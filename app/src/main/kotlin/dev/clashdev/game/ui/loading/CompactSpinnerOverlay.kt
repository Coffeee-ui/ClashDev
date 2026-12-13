package dev.clashdev.game.ui.loading

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.ui.components.TactilePrimaryButton
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

/**
 * Compact non-blocking spinner modal for LAN Snapshot Sync (DESIGN.md §6.1, SPEC §12.2, §25.2).
 */
@Composable
fun CompactSpinnerOverlay(
    villageName: String,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "lan_spinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lan_spinner_angle",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ClashDevColors.surfaceCanvas.copy(alpha = 0.65f))
            .padding(ClashDevDimens.lg),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = ClashDevDimens.splashCardWidth),
            shape = ClashDevShapes.modal,
            color = ClashDevColors.surfacePanel,
            border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.accentLan),
        ) {
            Column(
                modifier = Modifier.padding(ClashDevDimens.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_crest_shield),
                    contentDescription = stringResource(R.string.lan_connecting_fmt, villageName),
                    tint = ClashDevColors.accentLan,
                    modifier = Modifier
                        .size(ClashDevDimens.minTouchTarget)
                        .rotate(angle),
                )
                Text(
                    text = stringResource(R.string.lan_connecting_fmt, villageName),
                    style = ClashDevTheme.typography.cardTitle,
                    color = ClashDevColors.textPrimary,
                )
                TactilePrimaryButton(
                    text = stringResource(R.string.btn_cancel),
                    containerColor = ClashDevColors.accentDanger,
                    onClick = onCancel,
                )
            }
        }
    }
}
