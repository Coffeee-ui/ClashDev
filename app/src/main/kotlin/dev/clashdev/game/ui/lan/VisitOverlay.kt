package dev.clashdev.game.ui.lan

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.lan.LanVisitUiState
import dev.clashdev.game.ui.components.SmallActionPill
import dev.clashdev.game.ui.components.StatusBadgePill
import dev.clashdev.game.ui.components.crestDrawableRes
import dev.clashdev.game.ui.components.crestLabelRes
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

/**
 * Read-only Visit camera HUD overlay with 4 preset emotes (SPEC §10.2, §25.4, §30.1, DESIGN.md §5.6).
 */
@Composable
fun VisitOverlay(
    visitState: LanVisitUiState,
    emotes: List<String>,
    onSendEmote: (Int) -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = ClashDevDimens.xl, vertical = ClashDevDimens.sm),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = ClashDevShapes.pill,
                    color = ClashDevColors.surfacePanelTranslucent,
                    border = BorderStroke(ClashDevDimens.strokeThin, ClashDevColors.accentLan),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = ClashDevDimens.md, vertical = ClashDevDimens.xs),
                        horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(crestDrawableRes(visitState.crestId)),
                            contentDescription = stringResource(crestLabelRes(visitState.crestId)),
                            tint = ClashDevColors.accentLan,
                            modifier = Modifier.size(ClashDevDimens.iconMd),
                        )
                        Column {
                            Text(
                                text = visitState.villageName,
                                style = ClashDevTheme.typography.cardTitle,
                                color = ClashDevColors.textPrimary,
                            )
                            Text(
                                text = "${visitState.chiefName} · ${stringResource(R.string.th_level_fmt, visitState.thLevel)} · ${stringResource(R.string.bds_fmt, visitState.bds)}",
                                style = ClashDevTheme.typography.microBadge,
                                color = ClashDevColors.textSecondary,
                            )
                        }
                    }
                }
                StatusBadgePill(
                    text = stringResource(R.string.lan_visit_readonly),
                    borderColor = ClashDevColors.accentLan,
                    textColor = ClashDevColors.accentLan,
                )
            }

            SmallActionPill(
                text = stringResource(R.string.btn_leave),
                enabled = true,
                bg = ClashDevColors.accentDanger,
                border = ClashDevColors.borderGold,
                textColor = ClashDevColors.textPrimary,
                onClick = onLeave,
            )
        }

        val toast = visitState.incomingEmoteToast
        if (!toast.isNullOrEmpty()) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = ClashDevDimens.thumbButtonSize),
                shape = ClashDevShapes.pill,
                color = ClashDevColors.surfacePanel,
                border = BorderStroke(ClashDevDimens.strokeThin, ClashDevColors.accentLan),
            ) {
                Text(
                    text = toast,
                    style = ClashDevTheme.typography.bodyRegular,
                    color = ClashDevColors.accentLan,
                    modifier = Modifier.padding(horizontal = ClashDevDimens.lg, vertical = ClashDevDimens.sm),
                )
            }
        }

        if (emotes.isNotEmpty()) {
            Row(
                modifier = Modifier.align(Alignment.BottomCenter),
                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
            ) {
                emotes.forEachIndexed { idx, label ->
                    SmallActionPill(
                        text = label,
                        enabled = true,
                        bg = ClashDevColors.surfacePanelTranslucent,
                        border = ClashDevColors.accentLan,
                        textColor = ClashDevColors.textPrimary,
                        onClick = { onSendEmote(idx) },
                    )
                }
            }
        }
    }
}
