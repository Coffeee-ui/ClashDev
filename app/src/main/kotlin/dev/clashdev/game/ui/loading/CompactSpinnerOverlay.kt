package dev.clashdev.game.ui.loading

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.ui.components.StoneCardFrame
import dev.clashdev.game.ui.components.TactileBevelButton
import dev.clashdev.game.ui.components.TactileButtonTone
import dev.clashdev.game.ui.components.UiAssetIcon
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
            .background(ClashDevColors.scrimDark)
            .padding(ClashDevDimens.lg),
        contentAlignment = Alignment.Center,
    ) {
        StoneCardFrame(
            modifier = Modifier.widthIn(max = ClashDevDimens.splashCardWidth),
            goldBorder = false,
            shape = ClashDevShapes.modal,
            contentPadding = PaddingValues(ClashDevDimens.lg),
        ) {
            UiAssetIcon(
                assetKey = "ui/crests/crest_shield_01",
                contentDescription = stringResource(R.string.lan_connecting_fmt, villageName),
                size = ClashDevDimens.minTouchTarget,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .rotate(angle),
            )
            Spacer(modifier = Modifier.height(ClashDevDimens.md))
            Text(
                text = stringResource(R.string.lan_connecting_fmt, villageName),
                style = ClashDevTheme.typography.cardTitle,
                color = ClashDevColors.textPrimary,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(modifier = Modifier.height(ClashDevDimens.md))
            TactileBevelButton(
                text = stringResource(R.string.btn_cancel),
                tone = TactileButtonTone.CRIMSON,
                iconAssetKey = "ui/icons/icon_close",
                onClick = onCancel,
            )
        }
    }
}
