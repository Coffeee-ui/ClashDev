package dev.clashdev.game.ui.lan

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dev.clashdev.game.R
import dev.clashdev.game.engine.LanMetaUiState
import dev.clashdev.game.lan.LanPeer
import dev.clashdev.game.ui.components.SmallActionPill
import dev.clashdev.game.ui.components.TactilePrimaryButton
import dev.clashdev.game.ui.components.crestDrawableRes
import dev.clashdev.game.ui.components.crestLabelRes
import dev.clashdev.game.ui.components.formatDurationSec
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme
import kotlinx.coroutines.delay

/**
 * Right-anchored Wi-Fi / LAN Multiplayer drawer (SPEC §25.1, §25.8, §30.1, DESIGN.md §5.6).
 */
@Composable
fun LanDrawer(
    meta: LanMetaUiState,
    peers: List<LanPeer>,
    permissionDenied: Boolean,
    onToggleLan: (Boolean) -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onVisitPeer: (host: String, port: Int, villageName: String) -> Unit,
    onAttackPeer: (host: String, port: Int, villageName: String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showManualDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            nowEpochMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ClashDevColors.surfaceCanvas.copy(alpha = 0.5f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose,
            ),
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(ClashDevDimens.drawerWidth)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = ClashDevShapes.drawer,
            color = ClashDevColors.surfacePanel,
            border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.accentLan),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(ClashDevDimens.lg),
                verticalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.lan_drawer_title),
                        style = ClashDevTheme.typography.sectionHeader,
                        color = ClashDevColors.accentLan,
                    )
                    SmallActionPill(
                        text = stringResource(R.string.btn_close),
                        enabled = true,
                        bg = ClashDevColors.surfaceCard,
                        border = ClashDevColors.borderDefault,
                        textColor = ClashDevColors.textPrimary,
                        onClick = onClose,
                    )
                }

                Surface(
                    shape = ClashDevShapes.card,
                    color = ClashDevColors.surfaceCard,
                    border = BorderStroke(ClashDevDimens.strokeCard, ClashDevColors.borderDefault),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ClashDevDimens.md, vertical = ClashDevDimens.xs),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.lan_toggle_label),
                            style = ClashDevTheme.typography.cardTitle,
                            color = ClashDevColors.textPrimary,
                        )
                        Switch(
                            checked = meta.lanEnabled,
                            onCheckedChange = onToggleLan,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ClashDevColors.textPrimary,
                                checkedTrackColor = ClashDevColors.accentLan,
                            ),
                        )
                    }
                }

                if (permissionDenied) {
                    Surface(
                        shape = ClashDevShapes.card,
                        color = ClashDevColors.surfaceCardMuted,
                        border = BorderStroke(ClashDevDimens.strokeCard, ClashDevColors.accentDanger),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(ClashDevDimens.md),
                            verticalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
                        ) {
                            Text(
                                text = stringResource(R.string.lan_permission_rationale),
                                style = ClashDevTheme.typography.bodyRegular,
                                color = ClashDevColors.textPrimary,
                            )
                            SmallActionPill(
                                text = stringResource(R.string.lan_open_settings),
                                enabled = true,
                                bg = ClashDevColors.accentDanger,
                                border = ClashDevColors.borderGold,
                                textColor = ClashDevColors.textPrimary,
                                onClick = onOpenPermissionSettings,
                            )
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.lan_chests_fmt, meta.chestsClaimed24h, meta.chestDailyCap),
                    style = ClashDevTheme.typography.microBadge,
                    color = ClashDevColors.textSecondary,
                )

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                ) {
                    if (peers.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.lan_peers_empty),
                                style = ClashDevTheme.typography.bodyRegular,
                                color = ClashDevColors.textSecondary,
                                modifier = Modifier.padding(vertical = ClashDevDimens.md),
                            )
                        }
                    } else {
                        items(peers, key = { it.playerId }) { peer ->
                            LanPeerCard(
                                peer = peer,
                                localMeta = meta,
                                nowEpochMs = nowEpochMs,
                                onVisit = { onVisitPeer(peer.host, peer.port, peer.villageName) },
                                onAttack = { onAttackPeer(peer.host, peer.port, peer.villageName) },
                            )
                        }
                    }
                }

                TactilePrimaryButton(
                    text = stringResource(R.string.btn_manual_connect),
                    containerColor = ClashDevColors.surfaceCard,
                    onClick = { showManualDialog = true },
                )
            }
        }

        if (showManualDialog) {
            ManualConnectDialog(
                onVisit = { host, port ->
                    showManualDialog = false
                    onVisitPeer(host, port, "$host:$port")
                },
                onAttack = { host, port ->
                    showManualDialog = false
                    onAttackPeer(host, port, "$host:$port")
                },
                onDismiss = { showManualDialog = false },
            )
        }
    }
}

@Composable
private fun LanPeerCard(
    peer: LanPeer,
    localMeta: LanMetaUiState,
    nowEpochMs: Long,
    onVisit: () -> Unit,
    onAttack: () -> Unit,
) {
    val shieldRemSec = ((peer.shieldUntilEpochMs - nowEpochMs) / 1000L).toInt().coerceAtLeast(0)
    val cooldownUntil = localMeta.peerCooldowns[peer.playerId] ?: 0L
    val cooldownRemSec = ((cooldownUntil - nowEpochMs) / 1000L).toInt().coerceAtLeast(0)
    val versionOk = peer.protoVer == localMeta.protoVer &&
        peer.engineVer == localMeta.engineVer &&
        peer.cfgHash8 == localMeta.cfgHash8
    val hasTroops = localMeta.deployableCount > 0
    val canAttack = shieldRemSec == 0 && cooldownRemSec == 0 && versionOk && hasTroops

    Surface(
        shape = ClashDevShapes.card,
        color = ClashDevColors.surfaceCard,
        border = BorderStroke(ClashDevDimens.strokeCard, ClashDevColors.borderDefault),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(ClashDevDimens.md),
            verticalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(crestDrawableRes(peer.crestId)),
                    contentDescription = stringResource(crestLabelRes(peer.crestId)),
                    tint = ClashDevColors.accentLan,
                    modifier = Modifier.size(ClashDevDimens.iconThumb),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = peer.villageName,
                        style = ClashDevTheme.typography.cardTitle,
                        color = ClashDevColors.textPrimary,
                    )
                    Text(
                        text = "${peer.chiefName} · ${stringResource(R.string.th_level_fmt, peer.thLevel)} · ${stringResource(R.string.bds_fmt, peer.bdsScore)}",
                        style = ClashDevTheme.typography.microBadge,
                        color = ClashDevColors.textSecondary,
                    )
                }
            }

            if (shieldRemSec > 0) {
                Text(
                    text = stringResource(R.string.lan_shielded_fmt, formatDurationSec(shieldRemSec)),
                    style = ClashDevTheme.typography.microBadge,
                    color = ClashDevColors.accentLan,
                )
            } else if (cooldownRemSec > 0) {
                Text(
                    text = stringResource(R.string.lan_cooldown_fmt, formatDurationSec(cooldownRemSec)),
                    style = ClashDevTheme.typography.microBadge,
                    color = ClashDevColors.accentAmber,
                )
            } else if (!versionOk) {
                Text(
                    text = stringResource(R.string.lan_version_mismatch),
                    style = ClashDevTheme.typography.microBadge,
                    color = ClashDevColors.accentDanger,
                )
            } else if (!hasTroops) {
                Text(
                    text = stringResource(R.string.lan_no_troops),
                    style = ClashDevTheme.typography.microBadge,
                    color = ClashDevColors.accentDanger,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
            ) {
                SmallActionPill(
                    text = stringResource(R.string.btn_visit),
                    enabled = true,
                    bg = ClashDevColors.surfacePanel,
                    border = ClashDevColors.accentLan,
                    textColor = ClashDevColors.accentLan,
                    onClick = onVisit,
                )
                SmallActionPill(
                    text = stringResource(R.string.btn_attack),
                    enabled = canAttack,
                    bg = if (canAttack) ClashDevColors.accentPrimary else ClashDevColors.surfaceCardMuted,
                    border = ClashDevColors.borderDefault,
                    textColor = if (canAttack) ClashDevColors.textPrimary else ClashDevColors.textSecondary,
                    onClick = onAttack,
                )
            }
        }
    }
}

@Composable
private fun ManualConnectDialog(
    onVisit: (host: String, port: Int) -> Unit,
    onAttack: (host: String, port: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var hostText by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }

    fun validate(): Pair<String, Int>? {
        val h = hostText.trim()
        val p = portText.trim().toIntOrNull() ?: return null
        if (p !in 1..65535) return null
        val parts = h.split('.')
        if (parts.size != 4 || parts.any { seg -> seg.toIntOrNull()?.let { it in 0..255 } != true }) {
            return null
        }
        return h to p
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ClashDevColors.surfaceCanvas.copy(alpha = 0.72f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .padding(ClashDevDimens.lg),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = ClashDevDimens.modalMaxWidth)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = ClashDevShapes.modal,
            color = ClashDevColors.surfacePanel,
            border = BorderStroke(ClashDevDimens.strokeGold, ClashDevColors.accentLan),
        ) {
            Column(
                modifier = Modifier.padding(ClashDevDimens.lg),
                verticalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
            ) {
                Text(
                    text = stringResource(R.string.lan_manual_title),
                    style = ClashDevTheme.typography.cardTitle,
                    color = ClashDevColors.accentLan,
                )
                OutlinedTextField(
                    value = hostText,
                    onValueChange = {
                        hostText = it
                        showError = false
                    },
                    label = { Text(stringResource(R.string.lan_manual_host_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = {
                        portText = it
                        showError = false
                    },
                    label = { Text(stringResource(R.string.lan_manual_port_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (showError) {
                    Text(
                        text = stringResource(R.string.lan_manual_invalid),
                        style = ClashDevTheme.typography.microBadge,
                        color = ClashDevColors.accentDanger,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
                ) {
                    SmallActionPill(
                        text = stringResource(R.string.btn_visit),
                        enabled = true,
                        bg = ClashDevColors.surfaceCard,
                        border = ClashDevColors.accentLan,
                        textColor = ClashDevColors.accentLan,
                        onClick = {
                            val parsed = validate()
                            if (parsed == null) showError = true else onVisit(parsed.first, parsed.second)
                        },
                    )
                    SmallActionPill(
                        text = stringResource(R.string.btn_attack),
                        enabled = true,
                        bg = ClashDevColors.accentPrimary,
                        border = ClashDevColors.borderDefault,
                        textColor = ClashDevColors.textPrimary,
                        onClick = {
                            val parsed = validate()
                            if (parsed == null) showError = true else onAttack(parsed.first, parsed.second)
                        },
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    SmallActionPill(
                        text = stringResource(R.string.btn_cancel),
                        enabled = true,
                        bg = ClashDevColors.surfaceCard,
                        border = ClashDevColors.accentDanger,
                        textColor = ClashDevColors.accentDanger,
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}
