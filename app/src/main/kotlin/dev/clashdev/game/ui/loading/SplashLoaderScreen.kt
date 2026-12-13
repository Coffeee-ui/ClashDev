package dev.clashdev.game.ui.loading

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.ui.components.BeveledProgressBar
import dev.clashdev.game.ui.components.ParchmentBannerHeader
import dev.clashdev.game.ui.components.StoneCardFrame
import dev.clashdev.game.ui.components.rememberUiBackgroundBitmap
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

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(ClashDevColors.surfaceCanvas),
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val maxW = with(density) { maxWidth.roundToPx() }
        val maxH = with(density) { maxHeight.roundToPx() }
        val bgBmp = rememberUiBackgroundBitmap("ui/backgrounds/splash_siege_bg", maxW, maxH)
        if (bgBmp != null) {
            Image(
                bitmap = bgBmp,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ClashDevColors.scrimDark),
            )
        }

        StoneCardFrame(
            modifier = Modifier.width(ClashDevDimens.splashCardWidth),
            goldBorder = true,
            shape = ClashDevShapes.modal,
            contentPadding = PaddingValues(ClashDevDimens.xl),
        ) {
            ParchmentBannerHeader(
                title = stringResource(R.string.loading_title),
                leadingAssetKey = "ui/crests/crest_crown_01",
            )
            Spacer(modifier = Modifier.height(ClashDevDimens.lg))
            BeveledProgressBar(
                progress = progress.coerceIn(0f, 1f),
                modifier = Modifier.width(ClashDevDimens.splashProgressWidth).align(Alignment.CenterHorizontally),
                fillColor = ClashDevColors.accentPrimary,
            )
            Spacer(modifier = Modifier.height(ClashDevDimens.md))
            Text(
                text = stringResource(stepRes),
                style = ClashDevTheme.typography.bodyRegular,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(modifier = Modifier.height(ClashDevDimens.sm))
            Text(
                text = stringResource(tipRes),
                style = ClashDevTheme.typography.microBadge,
                color = ClashDevColors.textSecondary,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}
