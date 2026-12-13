package dev.clashdev.game.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import dev.clashdev.game.R
import dev.clashdev.game.engine.PopupKind
import dev.clashdev.game.render.ScreenFloatingPopup
import dev.clashdev.game.ui.theme.ClashDevColors
import dev.clashdev.game.ui.theme.ClashDevDimens
import dev.clashdev.game.ui.theme.ClashDevShapes
import dev.clashdev.game.ui.theme.ClashDevTheme
import kotlin.math.roundToInt

enum class TactileButtonTone {
    EMERALD,
    GOLD,
    CRIMSON,
    CYAN,
    STONE,
}

@Composable
fun UiAssetIcon(
    assetKey: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = ClashDevDimens.iconAsset,
) {
    val bmp = rememberUiAssetBitmap(assetKey)
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = contentDescription,
            modifier = modifier.size(size),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
fun StoneCardFrame(
    modifier: Modifier = Modifier,
    goldBorder: Boolean = false,
    shape: Shape = ClashDevShapes.card,
    backgroundColor: Color = ClashDevColors.surfaceStone,
    contentPadding: PaddingValues = PaddingValues(ClashDevDimens.md),
    content: @Composable ColumnScope.() -> Unit,
) {
    val borderCol = if (goldBorder) ClashDevColors.borderGold else ClashDevColors.borderStone
    val highlightCol = if (goldBorder) ClashDevColors.bevelHighlight else ClashDevColors.borderStone
    val stoneTex = rememberUiAssetBitmap("ui/textures/stone_tile")

    Surface(
        modifier = modifier,
        shape = shape,
        color = backgroundColor,
        shadowElevation = ClashDevDimens.shadowElevation,
        border = BorderStroke(ClashDevDimens.strokeCard, borderCol),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (stoneTex != null) {
                Image(
                    bitmap = stoneTex,
                    contentDescription = null,
                    modifier = Modifier
                        .matchParentSize()
                        .alpha(0.28f),
                    contentScale = ContentScale.Crop,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ClashDevDimens.cardHighlight)
                    .background(highlightCol.copy(alpha = 0.55f))
                    .align(Alignment.TopCenter),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                content = content,
            )
        }
    }
}

@Composable
fun ParchmentBannerHeader(
    title: String,
    modifier: Modifier = Modifier,
    leadingAssetKey: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val bannerBmp = rememberUiAssetBitmap("ui/textures/ribbon_banner_9patch")
    val parchmentBmp = rememberUiAssetBitmap("ui/textures/parchment_tile")
    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = ClashDevDimens.bannerHeight)
            .clip(ClashDevShapes.card)
            .background(ClashDevColors.surfaceParchment)
            .border(ClashDevDimens.strokeGold, ClashDevColors.borderGold, ClashDevShapes.card),
    ) {
        if (parchmentBmp != null) {
            Image(
                bitmap = parchmentBmp,
                contentDescription = null,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.35f),
                contentScale = ContentScale.Crop,
            )
        }
        if (bannerBmp != null) {
            Image(
                bitmap = bannerBmp,
                contentDescription = null,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.50f),
                contentScale = ContentScale.FillBounds,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ClashDevDimens.md, vertical = ClashDevDimens.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.sm),
            ) {
                if (leadingAssetKey != null) {
                    UiAssetIcon(
                        assetKey = leadingAssetKey,
                        contentDescription = null,
                        size = ClashDevDimens.iconMd,
                    )
                }
                Text(
                    text = title,
                    style = ClashDevTheme.typography.displayTitle.copy(color = ClashDevColors.textOnGold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (trailing != null) {
                trailing()
            }
        }
    }
}

@Composable
fun TactileBevelButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: TactileButtonTone = TactileButtonTone.EMERALD,
    enabled: Boolean = true,
    iconAssetKey: String? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = ClashDevDimens.md, vertical = ClashDevDimens.sm),
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        label = "bevelScale",
    )

    val (faceColor, lipColor, contentColor, borderColor) = when (tone) {
        TactileButtonTone.EMERALD -> QuadColors(
            ClashDevColors.accentPrimary,
            ClashDevColors.lipEmerald,
            ClashDevColors.textPrimary,
            ClashDevColors.borderDefault,
        )
        TactileButtonTone.GOLD -> QuadColors(
            ClashDevColors.accentGold,
            ClashDevColors.lipGold,
            ClashDevColors.textOnGold,
            ClashDevColors.borderGold,
        )
        TactileButtonTone.CRIMSON -> QuadColors(
            ClashDevColors.accentDanger,
            ClashDevColors.lipCrimson,
            ClashDevColors.textPrimary,
            ClashDevColors.borderDefault,
        )
        TactileButtonTone.CYAN -> QuadColors(
            ClashDevColors.accentLan,
            ClashDevColors.lipCyan,
            ClashDevColors.textOnGold,
            ClashDevColors.borderDefault,
        )
        TactileButtonTone.STONE -> QuadColors(
            ClashDevColors.surfaceCard,
            ClashDevColors.lipStone,
            ClashDevColors.textPrimary,
            ClashDevColors.borderStone,
        )
    }

    val effectiveFace = if (enabled) faceColor else ClashDevColors.surfaceCardMuted
    val effectiveLip = if (enabled) lipColor else ClashDevColors.bevelShadow
    val effectiveText = if (enabled) contentColor else ClashDevColors.textSecondary
    val lipHeight = if (pressed && enabled) ClashDevDimens.bevelLipPressed else ClashDevDimens.bevelLip

    Box(
        modifier = modifier
            .scale(pressScale)
            .defaultMinSize(minWidth = ClashDevDimens.minTouchTarget, minHeight = ClashDevDimens.buttonHeight)
            .clip(ClashDevShapes.card)
            .background(effectiveLip)
            .border(ClashDevDimens.strokeThin, borderColor, ClashDevShapes.card)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(bottom = lipHeight),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = ClashDevDimens.buttonHeight - ClashDevDimens.bevelLip)
                .background(effectiveFace),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ClashDevDimens.cardHighlight)
                    .background(ClashDevColors.textPrimary.copy(alpha = if (enabled) 0.22f else 0.06f))
                    .align(Alignment.TopCenter),
            )
            Row(
                modifier = Modifier.padding(contentPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (iconAssetKey != null) {
                    UiAssetIcon(
                        assetKey = iconAssetKey,
                        contentDescription = null,
                        size = ClashDevDimens.iconAsset,
                    )
                    Spacer(Modifier.width(ClashDevDimens.xs))
                }
                Text(
                    text = text,
                    style = ClashDevTheme.typography.cardTitle.copy(color = effectiveText),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private data class QuadColors(
    val face: Color,
    val lip: Color,
    val content: Color,
    val border: Color,
)

@Composable
fun BeveledProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    fillColor: Color = ClashDevColors.accentPrimary,
    overlayText: String? = null,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val height = if (overlayText != null) ClashDevDimens.barBeveledHeight else ClashDevDimens.progressHeight
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(ClashDevShapes.pill)
            .background(ClashDevColors.surfaceCardMuted)
            .border(ClashDevDimens.strokeThin, ClashDevColors.borderStone, ClashDevShapes.pill),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .fillMaxHeight()
                    .clip(ClashDevShapes.pill)
                    .background(fillColor),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(ClashDevDimens.cardHighlight)
                        .background(ClashDevColors.textPrimary.copy(alpha = 0.28f))
                        .align(Alignment.TopCenter),
                )
            }
        }
        if (overlayText != null) {
            Text(
                text = overlayText,
                style = ClashDevTheme.typography.microBadge,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = ClashDevDimens.sm),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ResourceCostChip(
    iconAssetKey: String,
    amount: String,
    modifier: Modifier = Modifier,
    affordable: Boolean = true,
    contentDescription: String? = null,
) {
    val textCol = if (affordable) ClashDevColors.textPrimary else ClashDevColors.accentDanger
    Row(
        modifier = modifier
            .clip(ClashDevShapes.pill)
            .background(ClashDevColors.surfaceCardMuted)
            .border(ClashDevDimens.strokeThin, ClashDevColors.borderStone, ClashDevShapes.pill)
            .padding(horizontal = ClashDevDimens.sm, vertical = ClashDevDimens.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ClashDevDimens.xs),
    ) {
        UiAssetIcon(
            assetKey = iconAssetKey,
            contentDescription = contentDescription,
            size = ClashDevDimens.iconSm,
        )
        Text(
            text = amount,
            style = ClashDevTheme.typography.hudCounter.copy(color = textCol),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun BoxScope.WorldFloatingPopupsOverlay(popups: List<ScreenFloatingPopup>) {
    if (popups.isEmpty()) return
    val density = LocalDensity.current
    val halfOffPx = with(density) { ClashDevDimens.xl.roundToPx() }
    Box(modifier = Modifier.fillMaxSize()) {
        for (p in popups) {
            val (label, col) = when (p.kind) {
                PopupKind.WOOD -> stringResource(R.string.popup_wood_fmt, p.amount) to ClashDevColors.resWood
                PopupKind.STONE -> stringResource(R.string.popup_stone_fmt, p.amount) to ClashDevColors.resStone
                PopupKind.FOOD -> stringResource(R.string.popup_food_fmt, p.amount) to ClashDevColors.resFood
                PopupKind.GOLD -> stringResource(R.string.popup_gold_fmt, p.amount) to ClashDevColors.resGold
                PopupKind.XP -> stringResource(R.string.popup_xp_fmt, p.amount) to ClashDevColors.accentXp
                PopupKind.LEVEL_UP -> stringResource(R.string.popup_level_up_fmt, p.amount) to ClashDevColors.accentGold
            }
            Text(
                text = label,
                style = ClashDevTheme.typography.popupFloating.copy(color = col),
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = p.screenX.roundToInt() - halfOffPx,
                            y = p.screenY.roundToInt(),
                        )
                    }
                    .alpha(p.alpha),
            )
        }
    }
}
