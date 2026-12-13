package dev.clashdev.game.ui.loading

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

/**
 * Full-screen illustrated boot loader with real milestone progress & rotating tips (SPEC §12.2, DESIGN §6.1).
 */
@Composable
fun SplashLoaderScreen(
    progress: Float,
    stepKey: String,
    modifier: Modifier = Modifier,
) {
    val stepRes = when (stepKey) {
        "config" -> R.string.loading_step_config
        "save" -> R.string.loading_step_save
        "offline" -> R.string.loading_step_offline
        else -> R.string.loading_step_renderer
    }
    val tipRes = remember {
        listOf(R.string.loading_tip_1, R.string.loading_tip_2, R.string.loading_tip_3).random()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ClashDevColors.surfaceCanvas),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.width(ClashDevDimens.splashCardWidth),
            shape = ClashDevShapes.modal,
            color = ClashDevColors.surfacePanel,
            border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.borderGold),
        ) {
            Column(
                modifier = Modifier.padding(ClashDevDimens.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = stringResource(R.string.loading_title),
                    style = ClashDevTheme.typography.displayTitle,
                    color = ClashDevColors.accentGold,
                )
                Spacer(modifier = Modifier.height(ClashDevDimens.lg))
                Box(
                    modifier = Modifier
                        .width(ClashDevDimens.splashProgressWidth)
                        .height(ClashDevDimens.progressHeight)
                        .clip(ClashDevShapes.pill)
                        .background(ClashDevColors.surfaceCardMuted),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .height(ClashDevDimens.progressHeight)
                            .clip(ClashDevShapes.pill)
                            .background(ClashDevColors.accentPrimary),
                    )
                }
                Spacer(modifier = Modifier.height(ClashDevDimens.md))
                Text(
                    text = stringResource(stepRes),
                    style = ClashDevTheme.typography.bodyRegular,
                )
                Spacer(modifier = Modifier.height(ClashDevDimens.sm))
                Text(
                    text = stringResource(tipRes),
                    style = ClashDevTheme.typography.microBadge,
                    color = ClashDevColors.textSecondary,
                )
            }
        }
    }
}
