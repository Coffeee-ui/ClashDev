package dev.clashdev.game.ui.ota

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.ota.AvailableAppUpdate
import dev.clashdev.game.ota.OtaStatus
import dev.clashdev.game.ui.components.ParchmentBannerHeader
import dev.clashdev.game.ui.components.SmallActionPill
import dev.clashdev.game.ui.components.StoneCardFrame
import dev.clashdev.game.ui.components.TactilePrimaryButton
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

/**
 * App update prompt modal supporting GitHub sideload install or Play Store redirect (SPEC §15.2, §30.1).
 */
@Composable
fun UpdateDialog(
    update: AvailableAppUpdate,
    status: OtaStatus,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDownloading = status is OtaStatus.DownloadingApk
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ClashDevColors.scrimDark)
            .padding(ClashDevDimens.lg),
        contentAlignment = Alignment.Center,
    ) {
        StoneCardFrame(
            modifier = Modifier.widthIn(max = ClashDevDimens.modalMaxWidth),
            goldBorder = true,
            shape = ClashDevShapes.modal,
            contentPadding = PaddingValues(ClashDevDimens.lg),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(ClashDevDimens.sm)) {
                ParchmentBannerHeader(
                    title = stringResource(R.string.update_available),
                    leadingAssetKey = "ui/crests/crest_shield_01",
                )
                Text(
                    text = stringResource(R.string.update_version_fmt, update.versionName),
                    style = ClashDevTheme.typography.cardTitle,
                    color = ClashDevColors.textPrimary,
                )
                Text(
                    text = if (update.supportsInAppInstall) {
                        stringResource(R.string.update_github_desc)
                    } else {
                        stringResource(R.string.update_play_desc)
                    },
                    style = ClashDevTheme.typography.bodyRegular,
                    color = ClashDevColors.textSecondary,
                )

                if (isDownloading) {
                    Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = ClashDevColors.accentGold,
                        trackColor = ClashDevColors.surfaceCard,
                    )
                    Text(
                        text = stringResource(R.string.update_downloading),
                        style = ClashDevTheme.typography.microBadge,
                        color = ClashDevColors.accentGold,
                    )
                } else if (status is OtaStatus.InstallError) {
                    Text(
                        text = stringResource(R.string.update_failed),
                        style = ClashDevTheme.typography.bodyRegular,
                        color = ClashDevColors.accentDanger,
                    )
                }

                Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SmallActionPill(
                        text = stringResource(R.string.btn_later),
                        enabled = !isDownloading,
                        bg = ClashDevColors.surfaceCard,
                        border = ClashDevColors.borderDefault,
                        textColor = ClashDevColors.textPrimary,
                        onClick = onLater,
                        modifier = Modifier.weight(1f),
                    )
                    TactilePrimaryButton(
                        text = stringResource(R.string.btn_update),
                        enabled = !isDownloading,
                        onClick = onUpdate,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
