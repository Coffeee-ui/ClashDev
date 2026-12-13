package dev.clashdev.game.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.ui.components.TactilePrimaryButton
import dev.clashdev.game.ui.components.crestDrawableRes
import dev.clashdev.game.ui.components.crestLabelRes
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme

private val CREST_IDS = listOf("shield_01", "axe_01", "crown_01", "wolf_01", "tower_01", "flame_01")
private val SAMPLE_CHIEFS = listOf("Chief_Ragnar", "Chief_Valen", "Chief_Astra", "Chief_Kael", "Chief_Bryn")
private val SAMPLE_VILLAGES = listOf("Ironwood Keep", "Stonehelm", "Oakridge Bastion", "Frostvale", "Sunspire")

/**
 * First-launch Chief & Village Registration Card (SPEC §11.1, DESIGN §6.2, REF-02).
 */
@Composable
fun ChiefRegistrationModal(
    errorMessage: String?,
    onFoundVillage: (chiefName: String, villageName: String, crestId: String, lanEnabled: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var chiefName by remember { mutableStateOf(SAMPLE_CHIEFS.first()) }
    var villageName by remember { mutableStateOf(SAMPLE_VILLAGES.first()) }
    var selectedCrest by remember { mutableStateOf(CREST_IDS.first()) }
    var lanEnabled by remember { mutableStateOf(true) }

    val valid = chiefName.trim().length in 3..16 && villageName.trim().length in 3..20

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ClashDevColors.surfaceCanvas.copy(alpha = 0.85f))
            .padding(ClashDevDimens.lg),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = ClashDevDimens.modalMaxWidth),
            shape = ClashDevShapes.modal,
            color = ClashDevColors.surfacePanel,
            border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.borderGold),
        ) {
            Column(
                modifier = Modifier
                    .padding(ClashDevDimens.lg)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ClashDevDimens.md),
            ) {
                Text(
                    text = stringResource(R.string.onboarding_title),
                    style = ClashDevTheme.typography.displayTitle,
                    color = ClashDevColors.accentGold,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                ) {
                    OutlinedTextField(
                        value = chiefName,
                        onValueChange = { if (it.length <= 16) chiefName = it },
                        label = { Text(stringResource(R.string.onboarding_chief_label), style = ClashDevTheme.typography.microBadge) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ClashDevColors.borderGold,
                            unfocusedBorderColor = ClashDevColors.borderDefault,
                            focusedTextColor = ClashDevColors.textPrimary,
                            unfocusedTextColor = ClashDevColors.textPrimary,
                        ),
                    )
                    IconButton(
                        onClick = { chiefName = SAMPLE_CHIEFS.random() },
                        modifier = Modifier.size(ClashDevDimens.minTouchTarget),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_dice),
                            contentDescription = stringResource(R.string.btn_dice),
                            tint = ClashDevColors.accentGold,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                ) {
                    OutlinedTextField(
                        value = villageName,
                        onValueChange = { if (it.length <= 20) villageName = it },
                        label = { Text(stringResource(R.string.onboarding_village_label), style = ClashDevTheme.typography.microBadge) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ClashDevColors.borderGold,
                            unfocusedBorderColor = ClashDevColors.borderDefault,
                            focusedTextColor = ClashDevColors.textPrimary,
                            unfocusedTextColor = ClashDevColors.textPrimary,
                        ),
                    )
                    IconButton(
                        onClick = { villageName = SAMPLE_VILLAGES.random() },
                        modifier = Modifier.size(ClashDevDimens.minTouchTarget),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_dice),
                            contentDescription = stringResource(R.string.btn_dice),
                            tint = ClashDevColors.accentGold,
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.onboarding_crest_label),
                    style = ClashDevTheme.typography.sectionHeader,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                ) {
                    for (crest in CREST_IDS) {
                        val selected = crest == selectedCrest
                        Box(
                            modifier = Modifier
                                .size(ClashDevDimens.crestTileSize)
                                .clip(ClashDevShapes.card)
                                .background(if (selected) ClashDevColors.surfaceCard else ClashDevColors.surfaceCardMuted)
                                .border(
                                    width = if (selected) ClashDevDimens.strokeGold else ClashDevDimens.strokeThin,
                                    color = if (selected) ClashDevColors.borderGold else ClashDevColors.borderDefault,
                                    shape = ClashDevShapes.card,
                                )
                                .clickable { selectedCrest = crest },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(crestDrawableRes(crest)),
                                contentDescription = stringResource(crestLabelRes(crest)),
                                tint = if (selected) ClashDevColors.accentGold else ClashDevColors.textSecondary,
                                modifier = Modifier.size(ClashDevDimens.iconMd),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { lanEnabled = !lanEnabled },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = lanEnabled,
                        onCheckedChange = { lanEnabled = it },
                        colors = CheckboxDefaults.colors(checkedColor = ClashDevColors.accentLan),
                    )
                    Text(
                        text = stringResource(R.string.onboarding_lan_toggle),
                        style = ClashDevTheme.typography.bodyRegular,
                    )
                }

                TactilePrimaryButton(
                    text = stringResource(R.string.btn_found_village),
                    enabled = valid,
                    disabledReason = when {
                        !valid -> stringResource(R.string.onboarding_name_invalid)
                        else -> errorMessage
                    },
                    onClick = { onFoundVillage(chiefName.trim(), villageName.trim(), selectedCrest, lanEnabled) },
                )
                if (valid && !errorMessage.isNullOrEmpty()) {
                    Spacer(modifier = Modifier.height(ClashDevDimens.xs))
                    Text(
                        text = errorMessage,
                        style = ClashDevTheme.typography.microBadge,
                        color = ClashDevColors.accentDanger,
                    )
                }
            }
        }
    }
}
