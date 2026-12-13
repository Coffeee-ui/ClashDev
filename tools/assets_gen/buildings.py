"""Procedural 4x-supersampled generator for terrain, buildings, props, shared states, and FX."""

from __future__ import annotations

import math
from typing import Dict, Tuple

from PIL import Image, ImageDraw

from .painter import (
    INK,
    apply_organic_grain,
    draw_bevel_poly,
    draw_capsule_limb,
    draw_iso_box,
    draw_iso_pitched_roof,
    draw_shadow_ellipse,
    finish_ss,
    iso_project_px,
    lerp_color,
    new_ss_canvas,
    overlay_scorch_and_cracks,
    rng_for,
    shade,
)

# Material palettes by building tier
WOOD_LIGHT = (176, 126, 74, 255)
WOOD_MID = (146, 98, 54, 255)
WOOD_DARK = (110, 70, 38, 255)
THATCH_LIGHT = (210, 174, 96, 255)
THATCH_DARK = (168, 132, 66, 255)
CEDAR_LIGHT = (168, 92, 58, 255)
CEDAR_DARK = (128, 66, 40, 255)
STONE_LIGHT = (164, 174, 186, 255)
STONE_MID = (126, 138, 152, 255)
STONE_DARK = (92, 102, 116, 255)
SLATE_LIGHT = (98, 114, 138, 255)
SLATE_DARK = (66, 80, 100, 255)
IRON_LIGHT = (96, 106, 120, 255)
IRON_DARK = (54, 62, 74, 255)
GOLD_BRIGHT = (245, 184, 46, 255)
GOLD_MID = (212, 168, 67, 255)
CRIMSON = (196, 54, 54, 255)
WATER_DEEP = (46, 118, 172, 255)
WATER_SHALLOW = (86, 164, 206, 255)
SAND = (218, 194, 140, 255)


def building_origin(w_tiles: int, h_tiles: int, cw: int, ch: int, ss: int = 4) -> Tuple[float, float, int, int]:
    """Returns (ox_ss, oy_ss, pivot_x, pivot_y) where pivot is diamond center in 1x px."""
    # Bottom corner (w, h) sits 4 px above bottom edge; top-down iso spans (w + h) * 16 vertically
    oy_px = float(ch - (w_tiles + h_tiles) * 16 - 5)
    ox_px = float(cw) * 0.5 - (w_tiles - h_tiles) * 16.0
    piv_x = int(round(ox_px + (w_tiles * 0.5 - h_tiles * 0.5) * 32.0))
    piv_y = int(round(oy_px + (w_tiles * 0.5 + h_tiles * 0.5) * 16.0))
    return ox_px * ss, oy_px * ss, piv_x, piv_y


def _tier_colors(lv: int) -> dict:
    if lv <= 2:
        return {
            "wall_top": STONE_LIGHT if lv == 2 else (196, 184, 158, 255),
            "wall_l": WOOD_LIGHT if lv == 1 else (162, 154, 140, 255),
            "wall_r": WOOD_DARK if lv == 1 else (128, 120, 108, 255),
            "roof_l": THATCH_LIGHT if lv == 1 else CEDAR_LIGHT,
            "roof_r": THATCH_DARK if lv == 1 else CEDAR_DARK,
            "ridge": WOOD_MID,
            "trim": WOOD_DARK,
        }
    if lv <= 4:
        return {
            "wall_top": STONE_LIGHT,
            "wall_l": STONE_MID,
            "wall_r": STONE_DARK,
            "roof_l": SLATE_LIGHT if lv == 3 else (124, 96, 140, 255),
            "roof_r": SLATE_DARK if lv == 3 else (88, 66, 104, 255),
            "ridge": IRON_LIGHT,
            "trim": STONE_DARK,
        }
    return {
        "wall_top": (146, 156, 170, 255),
        "wall_l": IRON_LIGHT,
        "wall_r": IRON_DARK,
        "roof_l": (162, 58, 58, 255),
        "roof_r": (112, 36, 38, 255),
        "ridge": GOLD_BRIGHT,
        "trim": GOLD_MID,
    }


def _draw_iso_base_diamond(draw: ImageDraw.ImageDraw, ox: float, oy: float, w: float, d: float, col: Tuple[int, ...], ss: int = 4, outline=INK) -> None:
    pts = [
        iso_project_px(0, 0, ox, oy, ss),
        iso_project_px(w, 0, ox, oy, ss),
        iso_project_px(w, d, ox, oy, ss),
        iso_project_px(0, d, ox, oy, ss),
    ]
    draw.polygon(pts, fill=col, outline=outline, width=4 if outline else 0)


# ---------------------------------------------------------------------------
# Terrain Tiles
# ---------------------------------------------------------------------------

def gen_terrain() -> Dict[str, dict]:
    sprites: Dict[str, dict] = {}
    grass_cols = [
        (114, 168, 72, 255),
        (106, 160, 66, 255),
        (120, 174, 78, 255),
    ]
    for idx in range(1, 4):
        name = f"terrain/grass_0{idx}"
        img, d, ss = new_ss_canvas(64, 32)
        ox, oy = 32.0 * ss, 0.0
        _draw_iso_base_diamond(d, ox, oy, 1.0, 1.0, grass_cols[idx - 1], ss, outline=(88, 134, 54, 160))
        rng = rng_for(name)
        for _ in range(7 + idx * 2):
            fx = rng.uniform(0.18, 0.82)
            fy = rng.uniform(0.18, 0.82)
            gx, gy = iso_project_px(fx, fy, ox, oy, ss)
            blade_h = rng.uniform(3.0, 5.5) * ss
            d.line([(gx, gy), (gx - 2 * ss, gy - blade_h)], fill=(86, 134, 48, 220), width=max(2, ss // 2 + 1))
            d.line([(gx, gy), (gx + 1.5 * ss, gy - blade_h * 0.8)], fill=(144, 198, 92, 220), width=max(2, ss // 2))
        out = apply_organic_grain(finish_ss(img, 64, 32), name, 0.06)
        sprites[name] = {"image": out, "srcW": 64, "srcH": 32, "pivotX": 32, "pivotY": 16, "kind": "variants"}

    for frame in (0, 1):
        name = f"terrain/coastline_water_{frame}"
        img, d, ss = new_ss_canvas(64, 32)
        ox, oy = 32.0 * ss, 0.0
        col = WATER_DEEP if frame == 0 else (52, 126, 180, 255)
        _draw_iso_base_diamond(d, ox, oy, 1.0, 1.0, col, ss, outline=(34, 92, 140, 200))
        rng = rng_for(name)
        for i in range(4):
            u = 0.2 + i * 0.18 + (0.06 if frame == 1 else 0.0)
            p1 = iso_project_px(0.2, min(0.88, u), ox, oy, ss)
            p2 = iso_project_px(0.75, max(0.12, u - 0.08), ox, oy, ss)
            d.line([p1, p2], fill=(146, 210, 240, 175), width=max(3, ss))
        out = apply_organic_grain(finish_ss(img, 64, 32), name, 0.05)
        sprites[name] = {"image": out, "srcW": 64, "srcH": 32, "pivotX": 32, "pivotY": 16, "kind": "animation", "sequence": "terrain/coastline_water", "frameCount": 2}

    # Shore
    img, d, ss = new_ss_canvas(64, 32)
    ox, oy = 32.0 * ss, 0.0
    _draw_iso_base_diamond(d, ox, oy, 1.0, 1.0, SAND, ss, outline=(172, 146, 98, 200))
    for i in range(5):
        p = iso_project_px(0.2 + i * 0.14, 0.35 + (i % 2) * 0.25, ox, oy, ss)
        d.ellipse([p[0] - 2 * ss, p[1] - ss, p[0] + 2 * ss, p[1] + ss], fill=(176, 152, 108, 190))
    sprites["terrain/coastline_shore"] = {"image": apply_organic_grain(finish_ss(img, 64, 32), "shore", 0.07), "srcW": 64, "srcH": 32, "pivotX": 32, "pivotY": 16, "kind": "static"}

    # Forest floor tile
    img, d, ss = new_ss_canvas(64, 32)
    _draw_iso_base_diamond(d, 32.0 * ss, 0.0, 1.0, 1.0, (78, 128, 52, 255), ss, outline=(58, 96, 38, 180))
    sprites["terrain/forest_tile"] = {"image": apply_organic_grain(finish_ss(img, 64, 32), "ftile", 0.08), "srcW": 64, "srcH": 32, "pivotX": 32, "pivotY": 16, "kind": "static"}

    # Forest trees 01, 02 (64x64 extending upward)
    for idx in (1, 2):
        name = f"terrain/forest_tree_0{idx}"
        img, d, ss = new_ss_canvas(64, 64)
        ox, oy = 32.0 * ss, 32.0 * ss
        _draw_iso_base_diamond(d, ox, oy, 1.0, 1.0, (78, 128, 52, 255), ss, outline=(56, 94, 38, 180))
        cx, cy = iso_project_px(0.5, 0.5, ox, oy, ss)
        draw_shadow_ellipse(d, cx + 4 * ss, cy + 2 * ss, 16 * ss, 8 * ss)
        # Trunk
        d.rectangle([cx - 3.5 * ss, cy - 18 * ss, cx + 3.5 * ss, cy + 1 * ss], fill=WOOD_DARK, outline=INK, width=4)
        if idx == 1:
            # Tiered pine tree
            for layer in range(3):
                lw = (20 - layer * 4) * ss
                by = cy - (10 + layer * 10) * ss
                ty = by - (15 - layer * 2) * ss
                col = lerp_color((42, 94, 42, 255), (86, 152, 68, 255), layer * 0.4)
                draw_bevel_poly(d, [(cx, ty), (cx + lw, by), (cx - lw, by)], col, ink_w=5)
        else:
            # Rounded oak canopy cluster
            for dx, dy, rx, col in [
                (-8, -22, 13, (56, 118, 48, 255)),
                (8, -20, 12, (66, 132, 54, 255)),
                (0, -29, 14, (84, 156, 66, 255)),
            ]:
                d.ellipse([cx + (dx - rx) * ss, cy + (dy - rx * 0.8) * ss, cx + (dx + rx) * ss, cy + (dy + rx * 0.8) * ss], fill=col, outline=INK, width=5)
        sprites[name] = {"image": apply_organic_grain(finish_ss(img, 64, 64), name, 0.07), "srcW": 64, "srcH": 64, "pivotX": 32, "pivotY": 48, "kind": "variants"}

    # Quarry rock & gold vein tile
    for name, base_c, fleck_c in [
        ("terrain/quarry_rock", (134, 142, 154, 255), (176, 184, 194, 255)),
        ("terrain/gold_vein_tile", (128, 120, 108, 255), GOLD_BRIGHT),
    ]:
        img, d, ss = new_ss_canvas(64, 48)
        ox, oy = 32.0 * ss, 16.0 * ss
        _draw_iso_base_diamond(d, ox, oy, 1.0, 1.0, (98, 106, 94, 255), ss, outline=INK)
        draw_iso_box(d, ox, oy, 0.16, 0.18, 0.68, 0.64, 9.0, shade(base_c, 1.15), base_c, shade(base_c, 0.78), ss=ss)
        draw_iso_box(d, ox, oy, 0.28, 0.30, 0.36, 0.36, 14.0, shade(base_c, 1.24), shade(base_c, 1.04), shade(base_c, 0.82), ss=ss)
        rng = rng_for(name)
        for _ in range(7):
            gx, gy = iso_project_px(rng.uniform(0.28, 0.72), rng.uniform(0.28, 0.72), ox, oy, ss)
            d.ellipse([gx - 2 * ss, gy - 10 * ss, gx + 2 * ss, gy - 6 * ss], fill=fleck_c)
        sprites[name] = {"image": apply_organic_grain(finish_ss(img, 64, 48), name, 0.08), "srcW": 64, "srcH": 48, "pivotX": 32, "pivotY": 32, "kind": "static"}

    # Overlay tiles (deploy perimeter, placement valid/invalid)
    for name, fill_c, border_c in [
        ("terrain/deploy_perimeter_tile", (217, 67, 67, 68), (217, 67, 67, 235)),
        ("terrain/placement_valid", (46, 158, 91, 95), (46, 158, 91, 240)),
        ("terrain/placement_invalid", (217, 67, 67, 95), (217, 67, 67, 240)),
    ]:
        img, d, ss = new_ss_canvas(64, 32)
        ox, oy = 32.0 * ss, 0.0
        pts = [iso_project_px(0.03, 0.03, ox, oy, ss), iso_project_px(0.97, 0.03, ox, oy, ss), iso_project_px(0.97, 0.97, ox, oy, ss), iso_project_px(0.03, 0.97, ox, oy, ss)]
        d.polygon(pts, fill=fill_c, outline=border_c, width=6)
        sprites[name] = {"image": finish_ss(img, 64, 32), "srcW": 64, "srcH": 32, "pivotX": 32, "pivotY": 16, "kind": "static"}

    return sprites


# ---------------------------------------------------------------------------
# Buildings
# ---------------------------------------------------------------------------

def _paint_town_hall(lv: int) -> Image.Image:
    cw, ch = 256, 224
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(4, 4, cw, ch, ss)
    t = _tier_colors(lv)
    cx, cy = iso_project_px(2.0, 2.0, ox, oy, ss)
    draw_shadow_ellipse(d, cx, cy + 6 * ss, 98 * ss, 48 * ss)

    # Courtyard cobblestone base pad
    draw_iso_box(d, ox, oy, 0.15, 0.15, 3.7, 3.7, 6.0, STONE_LIGHT, STONE_MID, STONE_DARK, ss=ss)
    # Main keep hall body
    hall_h = 30.0 + lv * 3.5
    draw_iso_box(d, ox, oy, 0.55, 0.65, 2.8, 2.5, hall_h, t["wall_top"], t["wall_l"], t["wall_r"], ss=ss)
    # Timber vertical beams (Tudor frame)
    for bx in (0.65, 1.5, 2.35, 3.2):
        p0 = iso_project_px(bx, 3.15, ox, oy, ss)
        d.line([(p0[0], p0[1] - 6 * ss), (p0[0], p0[1] - hall_h * ss)], fill=t["trim"], width=5)

    # Pitched main roof
    draw_iso_pitched_roof(d, ox, oy, 0.55, 0.65, 2.8, 2.5, hall_h, 28.0 + lv * 2.0, t["roof_l"], t["roof_r"], t["ridge"], ss=ss, along_x=True, shingle_rows=5)

    # Front wing / entrance porch with arched iron-bound door
    draw_iso_box(d, ox, oy, 1.25, 2.85, 1.4, 0.85, 20.0, t["wall_top"], shade(t["wall_l"], 1.06), shade(t["wall_r"], 0.96), ss=ss)
    draw_iso_pitched_roof(d, ox, oy, 1.25, 2.85, 1.4, 0.85, 20.0, 14.0, t["roof_l"], t["roof_r"], t["ridge"], ss=ss, along_x=False, shingle_rows=3)

    # Arched wooden door
    dp_l = iso_project_px(1.65, 3.70, ox, oy, ss)
    dp_r = iso_project_px(2.25, 3.70, ox, oy, ss)
    d.polygon([dp_l, dp_r, (dp_r[0], dp_r[1] - 13 * ss), (dp_l[0], dp_l[1] - 13 * ss)], fill=WOOD_DARK, outline=INK, width=4)

    # Stone chimney on roof back
    draw_iso_box(d, ox, oy, 0.9, 0.9, 0.55, 0.55, hall_h + 30.0, STONE_LIGHT, STONE_MID, STONE_DARK, ss=ss)

    # Golden shield plaque on gable at Lv 3+
    if lv >= 3:
        gp = iso_project_px(1.95, 3.72, ox, oy, ss)
        gx, gy = gp[0], gp[1] - 25 * ss
        draw_bevel_poly(d, [(gx - 6 * ss, gy - 6 * ss), (gx + 6 * ss, gy - 6 * ss), (gx + 5 * ss, gy + 3 * ss), (gx, gy + 7 * ss), (gx - 5 * ss, gy + 3 * ss)], GOLD_BRIGHT, ink_w=4)

    return apply_organic_grain(finish_ss(img, cw, ch), f"th_{lv}", 0.07)


def _paint_builder_hut() -> Image.Image:
    cw, ch = 128, 128
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(2, 2, cw, ch, ss)
    cx, cy = iso_project_px(1.0, 1.0, ox, oy, ss)
    draw_shadow_ellipse(d, cx, cy + 3 * ss, 46 * ss, 23 * ss)
    draw_iso_box(d, ox, oy, 0.15, 0.15, 1.7, 1.7, 4.0, (148, 120, 82, 255), WOOD_MID, WOOD_DARK, ss=ss)
    draw_iso_box(d, ox, oy, 0.25, 0.25, 1.4, 1.3, 20.0, WOOD_LIGHT, WOOD_MID, WOOD_DARK, ss=ss)
    draw_iso_pitched_roof(d, ox, oy, 0.25, 0.25, 1.4, 1.3, 20.0, 17.0, CEDAR_LIGHT, CEDAR_DARK, GOLD_MID, ss=ss, along_x=True, shingle_rows=3)
    # Lantern glow
    lp = iso_project_px(1.5, 1.6, ox, oy, ss)
    d.ellipse([lp[0] - 4 * ss, lp[1] - 12 * ss, lp[0] + 4 * ss, lp[1] - 4 * ss], fill=GOLD_BRIGHT, outline=INK, width=3)
    return apply_organic_grain(finish_ss(img, cw, ch), "builder_hut", 0.07)


def _paint_wall_piece(lv: int, mode: str) -> Image.Image:
    """mode in {'post', 'seg_x', 'seg_y'}."""
    cw, ch = 64, 80
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(1, 1, cw, ch, ss)
    t = _tier_colors(lv)
    h = 22.0 + lv * 2.5

    if mode == "post":
        cx, cy = iso_project_px(0.5, 0.5, ox, oy, ss)
        draw_shadow_ellipse(d, cx, cy + 2 * ss, 20 * ss, 10 * ss)
        draw_iso_box(d, ox, oy, 0.18, 0.18, 0.64, 0.64, h, t["wall_top"], t["wall_l"], t["wall_r"], ss=ss)
        if lv <= 2:
            # Pointed palisade stake tips
            tip = iso_project_px(0.5, 0.5, ox, oy, ss)
            d.polygon([(tip[0], tip[1] - (h + 9) * ss), (tip[0] + 9 * ss, tip[1] - h * ss), (tip[0] - 9 * ss, tip[1] - h * ss)], fill=WOOD_LIGHT, outline=INK, width=4)
        else:
            # Crenellations / iron cap
            draw_iso_box(d, ox, oy, 0.14, 0.14, 0.72, 0.72, h + 5.0, t["ridge"] if lv == 5 else STONE_LIGHT, t["wall_l"], t["wall_r"], ss=ss)
    elif mode == "seg_x":
        draw_iso_box(d, ox, oy, 0.60, 0.25, 0.72, 0.50, h - 3.0, t["wall_top"], t["wall_l"], t["wall_r"], ss=ss)
        if lv == 5:
            draw_iso_box(d, ox, oy, 0.62, 0.27, 0.68, 0.46, h - 1.0, GOLD_MID, IRON_LIGHT, IRON_DARK, ss=ss)
    else:  # seg_y
        draw_iso_box(d, ox, oy, 0.25, 0.60, 0.50, 0.72, h - 3.0, t["wall_top"], t["wall_l"], t["wall_r"], ss=ss)
        if lv == 5:
            draw_iso_box(d, ox, oy, 0.27, 0.62, 0.46, 0.68, h - 1.0, GOLD_MID, IRON_LIGHT, IRON_DARK, ss=ss)

    return apply_organic_grain(finish_ss(img, cw, ch), f"wall_{lv}_{mode}", 0.08)


def _paint_barracks(lv: int) -> Image.Image:
    cw, ch = 192, 176
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(3, 3, cw, ch, ss)
    t = _tier_colors(lv)
    cx, cy = iso_project_px(1.5, 1.5, ox, oy, ss)
    draw_shadow_ellipse(d, cx, cy + 4 * ss, 72 * ss, 36 * ss)
    draw_iso_box(d, ox, oy, 0.1, 0.1, 2.8, 2.8, 4.0, (162, 140, 102, 255), STONE_MID, STONE_DARK, ss=ss)
    # Main drill hall on back half
    draw_iso_box(d, ox, oy, 0.25, 0.25, 2.4, 1.35, 22.0 + lv * 2.5, t["wall_top"], t["wall_l"], t["wall_r"], ss=ss)
    draw_iso_pitched_roof(d, ox, oy, 0.25, 0.25, 2.4, 1.35, 22.0 + lv * 2.5, 18.0, t["roof_l"], t["roof_r"], t["ridge"], ss=ss, along_x=True, shingle_rows=4)
    # Training courtyard fence & weapon rack
    draw_iso_box(d, ox, oy, 0.35, 1.85, 0.25, 0.9, 10.0, WOOD_LIGHT, WOOD_MID, WOOD_DARK, ss=ss)
    draw_iso_box(d, ox, oy, 2.4, 1.7, 0.25, 1.05, 10.0, WOOD_LIGHT, WOOD_MID, WOOD_DARK, ss=ss)
    # Crimson pennant
    fp = iso_project_px(2.5, 0.4, ox, oy, ss)
    d.line([fp, (fp[0], fp[1] - 46 * ss)], fill=INK, width=5)
    draw_bevel_poly(d, [(fp[0], fp[1] - 46 * ss), (fp[0] + 14 * ss, fp[1] - 41 * ss), (fp[0], fp[1] - 36 * ss)], CRIMSON, ink_w=4)
    return apply_organic_grain(finish_ss(img, cw, ch), f"barracks_{lv}", 0.07)


def _paint_farm(lv: int) -> Image.Image:
    cw, ch = 192, 176
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(3, 3, cw, ch, ss)
    t = _tier_colors(lv)
    cx, cy = iso_project_px(1.5, 1.5, ox, oy, ss)
    draw_shadow_ellipse(d, cx, cy + 4 * ss, 68 * ss, 34 * ss)
    draw_iso_box(d, ox, oy, 0.1, 0.1, 2.8, 2.8, 4.0, (124, 90, 52, 255), WOOD_MID, WOOD_DARK, ss=ss)
    # Four soil beds
    for bx, by in ((0.3, 1.55), (1.55, 1.55), (1.55, 0.3)):
        draw_iso_box(d, ox, oy, bx, by, 1.05, 1.05, 6.0, (148, 108, 62, 255), WOOD_MID, WOOD_DARK, ss=ss)
    # Barn/granary corner
    draw_iso_box(d, ox, oy, 0.25, 0.25, 1.15, 1.15, 16.0 + lv * 1.8, t["wall_top"], t["wall_l"], t["wall_r"], ss=ss)
    draw_iso_pitched_roof(d, ox, oy, 0.25, 0.25, 1.15, 1.15, 16.0 + lv * 1.8, 13.0, t["roof_l"], t["roof_r"], t["ridge"], ss=ss, along_x=True, shingle_rows=3)
    return apply_organic_grain(finish_ss(img, cw, ch), f"farm_{lv}", 0.07)


def _paint_fishing_port(lv: int) -> Image.Image:
    cw, ch = 192, 176
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(3, 2, cw, ch, ss)
    t = _tier_colors(lv)
    # Coastal water bed + timber pier pilings
    _draw_iso_base_diamond(d, ox, oy, 3.0, 2.0, WATER_SHALLOW, ss, outline=INK)
    for px in (0.3, 1.3, 2.3):
        for py in (0.3, 1.5):
            draw_iso_box(d, ox, oy, px, py, 0.18, 0.18, 8.0, WOOD_LIGHT, WOOD_MID, WOOD_DARK, ss=ss)
    # Wooden pier deck
    draw_iso_box(d, ox, oy, 0.15, 0.25, 2.7, 1.4, 9.0, WOOD_LIGHT, WOOD_MID, WOOD_DARK, ss=ss)
    # Storage shack at shore end
    draw_iso_box(d, ox, oy, 0.25, 0.35, 1.05, 1.15, 19.0 + lv * 1.8, t["wall_top"], t["wall_l"], t["wall_r"], ss=ss)
    draw_iso_pitched_roof(d, ox, oy, 0.25, 0.35, 1.05, 1.15, 19.0 + lv * 1.8, 13.0, t["roof_l"], t["roof_r"], t["ridge"], ss=ss, along_x=False, shingle_rows=3)
    return apply_organic_grain(finish_ss(img, cw, ch), f"fishing_port_{lv}", 0.07)


def _paint_woodcutter(lv: int) -> Image.Image:
    cw, ch = 128, 128
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(2, 2, cw, ch, ss)
    t = _tier_colors(lv)
    cx, cy = iso_project_px(1.0, 1.0, ox, oy, ss)
    draw_shadow_ellipse(d, cx, cy + 3 * ss, 46 * ss, 23 * ss)
    draw_iso_box(d, ox, oy, 0.1, 0.1, 1.8, 1.8, 3.0, (132, 108, 72, 255), WOOD_MID, WOOD_DARK, ss=ss)
    draw_iso_box(d, ox, oy, 0.2, 0.2, 1.15, 1.15, 17.0 + lv * 2.0, t["wall_top"], t["wall_l"], t["wall_r"], ss=ss)
    draw_iso_pitched_roof(d, ox, oy, 0.2, 0.2, 1.15, 1.15, 17.0 + lv * 2.0, 14.0, t["roof_l"], t["roof_r"], t["ridge"], ss=ss, along_x=True, shingle_rows=3)
    # Embedded chopping stump
    draw_iso_box(d, ox, oy, 1.35, 1.35, 0.42, 0.42, 9.0, (214, 178, 118, 255), WOOD_MID, WOOD_DARK, ss=ss)
    return apply_organic_grain(finish_ss(img, cw, ch), f"woodcutter_{lv}", 0.07)


def _paint_miner(lv: int) -> Image.Image:
    cw, ch = 128, 128
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(2, 2, cw, ch, ss)
    t = _tier_colors(lv)
    cx, cy = iso_project_px(1.0, 1.0, ox, oy, ss)
    draw_shadow_ellipse(d, cx, cy + 3 * ss, 46 * ss, 23 * ss)
    draw_iso_box(d, ox, oy, 0.1, 0.1, 1.8, 1.8, 5.0, STONE_MID, STONE_DARK, IRON_DARK, ss=ss)
    # Quarry crane/winch tower
    draw_iso_box(d, ox, oy, 0.25, 0.25, 1.2, 1.2, 18.0 + lv * 2.2, t["wall_top"], t["wall_l"], t["wall_r"], ss=ss)
    draw_iso_pitched_roof(d, ox, oy, 0.25, 0.25, 1.2, 1.2, 18.0 + lv * 2.2, 13.0, t["roof_l"], t["roof_r"], t["ridge"], ss=ss, along_x=False, shingle_rows=3)
    # Boulder cluster front
    draw_iso_box(d, ox, oy, 1.2, 1.3, 0.55, 0.50, 10.0, STONE_LIGHT, STONE_MID, STONE_DARK, ss=ss)
    return apply_organic_grain(finish_ss(img, cw, ch), f"miner_{lv}", 0.08)


def _paint_ancient_gold_mine(lv: int, ruined: bool = False) -> Image.Image:
    cw, ch = 256, 224
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(4, 4, cw, ch, ss)
    cx, cy = iso_project_px(2.0, 2.0, ox, oy, ss)
    draw_shadow_ellipse(d, cx, cy + 5 * ss, 96 * ss, 46 * ss)

    # Rocky hillside mound
    draw_iso_box(d, ox, oy, 0.15, 0.15, 3.7, 3.7, 10.0, STONE_MID, STONE_DARK, IRON_DARK, ss=ss)
    draw_iso_box(d, ox, oy, 0.45, 0.35, 3.0, 2.4, 34.0 if not ruined else 24.0, STONE_LIGHT, STONE_MID, STONE_DARK, ss=ss)
    draw_iso_box(d, ox, oy, 0.9, 0.55, 2.0, 1.6, 48.0 if not ruined else 32.0, shade(STONE_LIGHT, 1.06), STONE_LIGHT, STONE_MID, ss=ss)

    # Dark mine tunnel arch on front-right
    ap = iso_project_px(2.0, 2.8, ox, oy, ss)
    d.polygon([
        (ap[0] - 18 * ss, ap[1] - 2 * ss),
        (ap[0] + 18 * ss, ap[1] - 2 * ss),
        (ap[0] + 16 * ss, ap[1] - 24 * ss),
        (ap[0], ap[1] - 32 * ss),
        (ap[0] - 16 * ss, ap[1] - 24 * ss),
    ], fill=(18, 16, 20, 255), outline=INK, width=5)

    if ruined:
        # Collapsed cross planks & moss
        d.line([(ap[0] - 16 * ss, ap[1] - 22 * ss), (ap[0] + 16 * ss, ap[1] - 5 * ss)], fill=WOOD_DARK, width=6 * ss // 2)
        d.line([(ap[0] + 16 * ss, ap[1] - 22 * ss), (ap[0] - 16 * ss, ap[1] - 5 * ss)], fill=WOOD_MID, width=6 * ss // 2)
        draw_iso_box(d, ox, oy, 0.7, 2.5, 0.8, 0.8, 14.0, (78, 128, 52, 255), STONE_MID, STONE_DARK, ss=ss)
    else:
        t = _tier_colors(lv)
        # Reinforced arch frame + lantern + mine rail tracks + gold ore pile
        draw_iso_box(d, ox, oy, 1.45, 2.75, 1.1, 0.25, 26.0, t["ridge"], t["wall_l"], t["wall_r"], ss=ss)
        # Ore cart rails
        rp0 = iso_project_px(2.0, 2.8, ox, oy, ss)
        rp1 = iso_project_px(2.0, 3.8, ox, oy, ss)
        d.line([rp0, rp1], fill=IRON_LIGHT, width=4 * ss // 2)
        # Glittering gold nuggets
        for dx, dy in ((-8, -5), (4, -4), (10, -8)):
            d.ellipse([ap[0] + dx * ss, ap[1] + dy * ss, ap[0] + (dx + 5) * ss, ap[1] + (dy + 4) * ss], fill=GOLD_BRIGHT, outline=INK, width=3)

    return apply_organic_grain(finish_ss(img, cw, ch), f"agm_{'ruined' if ruined else lv}", 0.08)


def _paint_archer_tower_base(lv: int) -> Image.Image:
    cw, ch = 128, 128
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(2, 2, cw, ch, ss)
    t = _tier_colors(lv)
    cx, cy = iso_project_px(1.0, 1.0, ox, oy, ss)
    draw_shadow_ellipse(d, cx, cy + 3 * ss, 44 * ss, 22 * ss)
    draw_iso_box(d, ox, oy, 0.2, 0.2, 1.6, 1.6, 5.0, STONE_MID, STONE_DARK, IRON_DARK, ss=ss)
    # Slender watchtower shaft + flared parapet deck
    h = 34.0 + lv * 3.0
    draw_iso_box(d, ox, oy, 0.45, 0.45, 1.1, 1.1, h, t["wall_top"], t["wall_l"], t["wall_r"], ss=ss)
    draw_iso_box(d, ox, oy, 0.30, 0.30, 1.4, 1.4, h + 6.0, WOOD_LIGHT if lv <= 2 else t["wall_top"], t["trim"], t["wall_r"], ss=ss)
    # Red banner strip
    if lv >= 2:
        bp = iso_project_px(0.95, 1.72, ox, oy, ss)
        draw_bevel_poly(d, [(bp[0] - 5 * ss, bp[1] - (h + 2) * ss), (bp[0] + 5 * ss, bp[1] - (h + 2) * ss), (bp[0] + 5 * ss, bp[1] - (h - 14) * ss), (bp[0], bp[1] - (h - 18) * ss), (bp[0] - 5 * ss, bp[1] - (h - 14) * ss)], CRIMSON, ink_w=3)
    return apply_organic_grain(finish_ss(img, cw, ch), f"at_base_{lv}", 0.07)


def _paint_cannon_base(lv: int) -> Image.Image:
    cw, ch = 128, 128
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(2, 2, cw, ch, ss)
    t = _tier_colors(lv)
    cx, cy = iso_project_px(1.0, 1.0, ox, oy, ss)
    draw_shadow_ellipse(d, cx, cy + 3 * ss, 44 * ss, 22 * ss)
    draw_iso_box(d, ox, oy, 0.2, 0.2, 1.6, 1.6, 10.0 + lv * 1.5, t["wall_top"], t["wall_l"], t["wall_r"], ss=ss)
    # Swivel ring plate
    tp = iso_project_px(1.0, 1.0, ox, oy, ss)
    ty = tp[1] - (10.0 + lv * 1.5) * ss
    d.ellipse([tp[0] - 20 * ss, ty - 10 * ss, tp[0] + 20 * ss, ty + 10 * ss], fill=IRON_DARK, outline=INK, width=5)
    return apply_organic_grain(finish_ss(img, cw, ch), f"can_base_{lv}", 0.08)


def _paint_cannon_barrel(dir_idx: int) -> Image.Image:
    cw, ch = 96, 96
    img, d, ss = new_ss_canvas(cw, ch)
    cx, cy = 48.0 * ss, 52.0 * ss
    angle = math.radians(dir_idx * 45.0)
    dx = math.cos(angle)
    dy = math.sin(angle) * 0.55  # isometric foreshortening
    # Gun carriage wheels
    px, py = -dy, dx
    for side in (-1.0, 1.0):
        wx = cx + px * 8 * ss * side
        wy = cy + py * 8 * ss * side + 3 * ss
        d.ellipse([wx - 6 * ss, wy - 6 * ss, wx + 6 * ss, wy + 6 * ss], fill=WOOD_DARK, outline=INK, width=4)
    # Thick iron cannon barrel
    p0 = (cx - dx * 12 * ss, cy - dy * 12 * ss - 4 * ss)
    p1 = (cx + dx * 20 * ss, cy + dy * 20 * ss - 6 * ss)
    draw_capsule_limb(d, p0, p1, 12.0 * ss, IRON_LIGHT, ink_w=4)
    # Brass breach & muzzle band
    d.ellipse([p1[0] - 6 * ss, p1[1] - 6 * ss, p1[0] + 6 * ss, p1[1] + 6 * ss], fill=(24, 24, 28, 255), outline=GOLD_MID, width=4)
    return apply_organic_grain(finish_ss(img, cw, ch), f"can_dir_{dir_idx}", 0.06)


def _paint_mortar_base(lv: int) -> Image.Image:
    cw, ch = 192, 176
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(3, 3, cw, ch, ss)
    t = _tier_colors(lv)
    cx, cy = iso_project_px(1.5, 1.5, ox, oy, ss)
    draw_shadow_ellipse(d, cx, cy + 4 * ss, 68 * ss, 34 * ss)
    draw_iso_box(d, ox, oy, 0.25, 0.25, 2.5, 2.5, 14.0 + lv * 2.0, t["wall_top"], t["wall_l"], t["wall_r"], ss=ss)
    tp = iso_project_px(1.5, 1.5, ox, oy, ss)
    ty = tp[1] - (14.0 + lv * 2.0) * ss
    d.ellipse([tp[0] - 28 * ss, ty - 14 * ss, tp[0] + 28 * ss, ty + 14 * ss], fill=IRON_DARK, outline=GOLD_MID if lv >= 4 else INK, width=5)
    return apply_organic_grain(finish_ss(img, cw, ch), f"mor_base_{lv}", 0.08)


def _paint_mortar_tube(frame: int) -> Image.Image:
    cw, ch = 96, 96
    img, d, ss = new_ss_canvas(cw, ch)
    cx, cy = 48.0 * ss, 58.0 * ss
    drop = 5.0 * ss if frame == 1 else 0.0
    p0 = (cx - 4 * ss, cy + drop)
    p1 = (cx + 10 * ss, cy - 26 * ss + drop)
    draw_capsule_limb(d, p0, p1, 18.0 * ss, IRON_DARK, ink_w=5)
    # Brass ring & wide mouth
    d.ellipse([p1[0] - 10 * ss, p1[1] - 6 * ss, p1[0] + 10 * ss, p1[1] + 6 * ss], fill=(22, 22, 24, 255), outline=GOLD_BRIGHT, width=5)
    if frame == 1:
        d.ellipse([p1[0] - 14 * ss, p1[1] - 14 * ss, p1[0] + 14 * ss, p1[1] + 6 * ss], fill=(255, 196, 68, 190))
    return finish_ss(img, cw, ch)


def _paint_archer_turret(frame: int) -> Image.Image:
    cw, ch = 64, 64
    img, d, ss = new_ss_canvas(cw, ch)
    cx, cy = 32.0 * ss, 48.0 * ss
    # Small hooded sentry standing atop watchtower
    draw_capsule_limb(d, (cx - 4 * ss, cy - 14 * ss), (cx - 4 * ss, cy), 5.0 * ss, (74, 88, 62, 255), ink_w=3)
    draw_capsule_limb(d, (cx + 4 * ss, cy - 14 * ss), (cx + 4 * ss, cy), 5.0 * ss, (74, 88, 62, 255), ink_w=3)
    d.rounded_rectangle([cx - 8 * ss, cy - 28 * ss, cx + 8 * ss, cy - 12 * ss], radius=3 * ss, fill=(58, 128, 68, 255), outline=INK, width=4)
    d.ellipse([cx - 7 * ss, cy - 41 * ss, cx + 7 * ss, cy - 27 * ss], fill=(46, 98, 54, 255), outline=INK, width=4)
    # Bow drawn forward in frame 1
    pull = 5.0 * ss if frame == 1 else 1.0 * ss
    d.arc([cx + 4 * ss, cy - 34 * ss, cx + 18 * ss, cy - 12 * ss], -70, 70, fill=WOOD_LIGHT, width=4)
    d.line([(cx + 10 * ss, cy - 32 * ss), (cx + 10 * ss - pull, cy - 23 * ss), (cx + 10 * ss, cy - 14 * ss)], fill=(230, 224, 200, 255), width=2)
    return finish_ss(img, cw, ch)


def _paint_campaign_enemy(kind: str) -> Image.Image:
    if kind == "hut":
        cw, ch = 128, 128
        img, d, ss = new_ss_canvas(cw, ch)
        ox, oy, _, _ = building_origin(2, 2, cw, ch, ss)
        cx, cy = iso_project_px(1.0, 1.0, ox, oy, ss)
        draw_shadow_ellipse(d, cx, cy + 3 * ss, 44 * ss, 22 * ss)
        # Pointed hide goblin hut
        top = (cx, cy - 48 * ss)
        pts = [top, iso_project_px(1.75, 0.35, ox, oy, ss), iso_project_px(1.75, 1.75, ox, oy, ss), iso_project_px(0.35, 1.75, ox, oy, ss)]
        draw_bevel_poly(d, pts, (144, 114, 78, 255), ink_w=5)
        draw_bevel_poly(d, [top, iso_project_px(1.75, 1.75, ox, oy, ss), iso_project_px(0.35, 1.75, ox, oy, ss)], (118, 90, 58, 255), ink_w=5)
        return apply_organic_grain(finish_ss(img, cw, ch), "enemy_hut", 0.08)

    cw, ch = 192, 176
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(3, 3, cw, ch, ss)
    cx, cy = iso_project_px(1.5, 1.5, ox, oy, ss)
    draw_shadow_ellipse(d, cx, cy + 4 * ss, 72 * ss, 36 * ss)
    is_fort = (kind == "fortress_tent")
    wall_c = IRON_DARK if is_fort else (156, 48, 48, 255)
    roof_l = (118, 44, 48, 255) if is_fort else (194, 62, 56, 255)
    roof_r = (76, 28, 34, 255) if is_fort else (142, 40, 38, 255)
    draw_iso_box(d, ox, oy, 0.3, 0.3, 2.4, 2.4, 24.0 if is_fort else 18.0, roof_l, wall_c, shade(wall_c, 0.78), ss=ss)
    draw_iso_pitched_roof(d, ox, oy, 0.3, 0.3, 2.4, 2.4, 24.0 if is_fort else 18.0, 26.0, roof_l, roof_r, GOLD_BRIGHT if is_fort else WOOD_LIGHT, ss=ss, along_x=True, shingle_rows=4)
    return apply_organic_grain(finish_ss(img, cw, ch), kind, 0.08)


def _paint_scaffold(w_tiles: int, h_tiles: int, stage: int) -> Image.Image:
    cw = 64 * max(w_tiles, h_tiles)
    ch = 48 * max(w_tiles, h_tiles) + 32
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(w_tiles, h_tiles, cw, ch, ss)
    # Foundation dirt pad
    draw_iso_box(d, ox, oy, 0.08, 0.08, w_tiles - 0.16, h_tiles - 0.16, 4.0, (148, 114, 72, 230), (118, 88, 52, 230), (96, 70, 42, 230), ss=ss)
    # Corner timber stakes
    pole_h = (10.0 + stage * 11.0) * ss
    for px in (0.14, w_tiles - 0.24):
        for py in (0.14, h_tiles - 0.24):
            bp = iso_project_px(px, py, ox, oy, ss)
            d.line([bp, (bp[0], bp[1] - pole_h)], fill=WOOD_DARK, width=6)
    if stage >= 2:
        # Timber crossbars & plank deck
        draw_iso_box(d, ox, oy, 0.2, 0.2, w_tiles - 0.4, h_tiles - 0.4, 8.0 + stage * 6.0, (188, 148, 92, 160), (156, 116, 68, 150), (124, 90, 52, 150), ss=ss)
    if stage == 3:
        draw_iso_pitched_roof(d, ox, oy, 0.25, 0.25, w_tiles - 0.5, h_tiles - 0.5, 20.0, 12.0, (214, 198, 160, 195), (178, 162, 126, 195), WOOD_MID, ss=ss, along_x=True, shingle_rows=2)
    return finish_ss(img, cw, ch)


def _paint_rubble(w_tiles: int, h_tiles: int) -> Image.Image:
    cw = 64 * max(w_tiles, h_tiles)
    ch = 48 * max(w_tiles, h_tiles) + 32
    img, d, ss = new_ss_canvas(cw, ch)
    ox, oy, _, _ = building_origin(w_tiles, h_tiles, cw, ch, ss)
    _draw_iso_base_diamond(d, ox, oy, float(w_tiles), float(h_tiles), (44, 40, 38, 215), ss, outline=INK)
    rng = rng_for(f"rubble_{w_tiles}x{h_tiles}")
    for _ in range(w_tiles * h_tiles * 3):
        rx = rng.uniform(0.15, w_tiles - 0.35)
        ry = rng.uniform(0.15, h_tiles - 0.35)
        draw_iso_box(d, ox, oy, rx, ry, 0.24, 0.24, rng.uniform(3.0, 7.0), STONE_MID, STONE_DARK, IRON_DARK, ss=ss)
    # Charred broken beams
    pA = iso_project_px(0.25, 0.35, ox, oy, ss)
    pB = iso_project_px(w_tiles - 0.3, h_tiles - 0.4, ox, oy, ss)
    d.line([pA, pB], fill=(56, 40, 28, 240), width=8)
    return apply_organic_grain(finish_ss(img, cw, ch), f"rub_{w_tiles}x{h_tiles}", 0.08)


def _paint_overlay_damage_mask(w: int, h: int, seed_key: str) -> Image.Image:
    img, d, ss = new_ss_canvas(w, h)
    rng = rng_for(seed_key)
    for _ in range(max(4, (w * h) // 3500)):
        cx = rng.uniform(w * 0.25, w * 0.75) * ss
        cy = rng.uniform(h * 0.35, h * 0.85) * ss
        r = rng.uniform(7.0, 14.0) * ss
        d.ellipse([cx - r, cy - r * 0.65, cx + r, cy + r * 0.65], fill=(24, 18, 16, 130))
        pts = [(cx, cy)]
        for _ in range(4):
            pts.append((pts[-1][0] + rng.uniform(-r, r), pts[-1][1] + rng.uniform(-r * 0.7, r * 0.7)))
        d.line(pts, fill=(18, 14, 12, 235), width=max(3, ss))
    return finish_ss(img, w, h)


def gen_buildings_and_fx() -> Dict[str, dict]:
    sprites: Dict[str, dict] = {}

    def add_bld(key: str, pil_img: Image.Image, fp: Tuple[int, int], piv: Tuple[int, int], kind: str = "variants", seq: str | None = None, fcount: int | None = None) -> None:
        entry = {"image": pil_img, "srcW": pil_img.width, "srcH": pil_img.height, "pivotX": piv[0], "pivotY": piv[1], "footprint": list(fp), "kind": kind}
        if seq:
            entry["sequence"] = seq
        if fcount is not None:
            entry["frameCount"] = fcount
        sprites[key] = entry

    # Town Hall (4x4, lv1..5 + damaged_lv1..5 + banner_0..1)
    _, _, th_px, th_py = building_origin(4, 4, 256, 224)
    for lv in range(1, 6):
        im = _paint_town_hall(lv)
        add_bld(f"buildings/town_hall/lv{lv}", im, (4, 4), (th_px, th_py))
        add_bld(f"buildings/town_hall/damaged_lv{lv}", overlay_scorch_and_cracks(im, f"th_dmg_{lv}"), (4, 4), (th_px, th_py))
    for fr in (0, 1):
        img, d, ss = new_ss_canvas(32, 40)
        d.line([(6 * ss, 36 * ss), (6 * ss, 4 * ss)], fill=INK, width=4)
        sway = 3 * ss if fr == 1 else 0
        draw_bevel_poly(d, [(6 * ss, 5 * ss), (26 * ss, (9 + sway // ss) * ss), (22 * ss, (16 + sway // ss) * ss), (6 * ss, 17 * ss)], CRIMSON, ink_w=4)
        add_bld(f"buildings/town_hall/banner_{fr}", finish_ss(img, 32, 40), (1, 1), (16, 36), kind="animation", seq="buildings/town_hall/banner", fcount=2)

    # Builder Hut (2x2, lv1 + damaged_lv1)
    _, _, bh_px, bh_py = building_origin(2, 2, 128, 128)
    bh_im = _paint_builder_hut()
    add_bld("buildings/builder_hut/lv1", bh_im, (2, 2), (bh_px, bh_py))
    add_bld("buildings/builder_hut/damaged_lv1", overlay_scorch_and_cracks(bh_im, "bh_dmg"), (2, 2), (bh_px, bh_py))

    # Wall (1x1 posts + seg_x + seg_y + damaged variants)
    _, _, wl_px, wl_py = building_origin(1, 1, 64, 80)
    for lv in range(1, 6):
        for mode_sfx, key_sfx in (("", ""), ("_seg_x", "_seg_x"), ("_seg_y", "_seg_y")):
            m = "post" if mode_sfx == "" else mode_sfx[1:]
            im = _paint_wall_piece(lv, m)
            add_bld(f"buildings/wall/lv{lv}{key_sfx}", im, (1, 1), (wl_px, wl_py))
            add_bld(f"buildings/wall/damaged_lv{lv}{key_sfx}", overlay_scorch_and_cracks(im, f"w_d_{lv}_{m}"), (1, 1), (wl_px, wl_py))

    # Barracks (3x3)
    _, _, bk_px, bk_py = building_origin(3, 3, 192, 176)
    for lv in range(1, 6):
        im = _paint_barracks(lv)
        add_bld(f"buildings/barracks/lv{lv}", im, (3, 3), (bk_px, bk_py))
        add_bld(f"buildings/barracks/damaged_lv{lv}", overlay_scorch_and_cracks(im, f"bk_d_{lv}"), (3, 3), (bk_px, bk_py))

    # Farm (3x3, lv1..5 + wheat_0..1 + damaged.png overlay)
    for lv in range(1, 6):
        add_bld(f"buildings/farm/lv{lv}", _paint_farm(lv), (3, 3), (bk_px, bk_py))
    for fr in (0, 1):
        img, d, ss = new_ss_canvas(192, 176)
        ox, oy, _, _ = building_origin(3, 3, 192, 176, ss)
        lean = (3.5 if fr == 1 else -1.5) * ss
        for bx, by in ((0.3, 1.55), (1.55, 1.55), (1.55, 0.3)):
            for r in range(3):
                for c in range(3):
                    gx, gy = iso_project_px(bx + 0.2 + r * 0.3, by + 0.2 + c * 0.3, ox, oy, ss)
                    d.line([(gx, gy - 5 * ss), (gx + lean, gy - 17 * ss)], fill=GOLD_BRIGHT, width=max(3, ss))
        add_bld(f"buildings/farm/wheat_{fr}", finish_ss(img, 192, 176), (3, 3), (bk_px, bk_py), kind="animation", seq="buildings/farm/wheat", fcount=2)
    add_bld("buildings/farm/damaged", _paint_overlay_damage_mask(192, 176, "farm_dmg"), (3, 3), (bk_px, bk_py), kind="static")

    # Fishing Port (3x2, lv1..5 + skiff_0..1 + damaged.png)
    _, _, fp_px, fp_py = building_origin(3, 2, 192, 176)
    for lv in range(1, 6):
        add_bld(f"buildings/fishing_port/lv{lv}", _paint_fishing_port(lv), (3, 2), (fp_px, fp_py))
    for fr in (0, 1):
        img, d, ss = new_ss_canvas(96, 64)
        bob = (2.5 if fr == 1 else 0.0) * ss
        d.polygon([(14 * ss, 36 * ss + bob), (72 * ss, 26 * ss + bob), (82 * ss, 36 * ss + bob), (28 * ss, 48 * ss + bob)], fill=WOOD_MID, outline=INK, width=5)
        d.polygon([(22 * ss, 37 * ss + bob), (66 * ss, 29 * ss + bob), (32 * ss, 44 * ss + bob)], fill=WOOD_DARK, outline=INK, width=3)
        add_bld(f"buildings/fishing_port/skiff_{fr}", finish_ss(img, 96, 64), (1, 1), (48, 42), kind="animation", seq="buildings/fishing_port/skiff", fcount=2)
    add_bld("buildings/fishing_port/damaged", _paint_overlay_damage_mask(192, 176, "fp_dmg"), (3, 2), (fp_px, fp_py), kind="static")

    # Woodcutter (2x2, lv1..5 + log_pile + damaged.png)
    for lv in range(1, 6):
        add_bld(f"buildings/woodcutter/lv{lv}", _paint_woodcutter(lv), (2, 2), (bh_px, bh_py))
    img, d, ss = new_ss_canvas(64, 48)
    for row, count in ((0, 3), (1, 2)):
        for i in range(count):
            lx = (16 + i * 11 + row * 5) * ss
            ly = (32 - row * 8) * ss
            d.rounded_rectangle([lx, ly, lx + 12 * ss, ly + 8 * ss], radius=3 * ss, fill=WOOD_LIGHT, outline=INK, width=4)
    add_bld("buildings/woodcutter/log_pile", finish_ss(img, 64, 48), (1, 1), (32, 38), kind="static")
    add_bld("buildings/woodcutter/damaged", _paint_overlay_damage_mask(128, 128, "wc_dmg"), (2, 2), (bh_px, bh_py), kind="static")

    # Miner (2x2, lv1..5 + stone_cart + damaged.png)
    for lv in range(1, 6):
        add_bld(f"buildings/miner/lv{lv}", _paint_miner(lv), (2, 2), (bh_px, bh_py))
    img, d, ss = new_ss_canvas(64, 48)
    draw_iso_box(d, 32 * ss, 16 * ss, 0.15, 0.2, 0.7, 0.55, 8.0, STONE_LIGHT, WOOD_MID, WOOD_DARK, ss=ss)
    d.ellipse([20 * ss, 33 * ss, 30 * ss, 43 * ss], fill=IRON_DARK, outline=INK, width=3)
    d.ellipse([36 * ss, 30 * ss, 46 * ss, 40 * ss], fill=IRON_DARK, outline=INK, width=3)
    add_bld("buildings/miner/stone_cart", finish_ss(img, 64, 48), (1, 1), (32, 38), kind="static")
    add_bld("buildings/miner/damaged", _paint_overlay_damage_mask(128, 128, "mn_dmg"), (2, 2), (bh_px, bh_py), kind="static")

    # Ancient Gold Mine (4x4, ruined + lv1..5 + glint_0..1 + damaged.png)
    add_bld("buildings/ancient_gold_mine/ruined", _paint_ancient_gold_mine(1, ruined=True), (4, 4), (th_px, th_py), kind="static")
    for lv in range(1, 6):
        add_bld(f"buildings/ancient_gold_mine/lv{lv}", _paint_ancient_gold_mine(lv, ruined=False), (4, 4), (th_px, th_py))
    for fr in (0, 1):
        img, d, ss = new_ss_canvas(48, 48)
        cx, cy = 24 * ss, 24 * ss
        arm = (15 if fr == 0 else 19) * ss
        draw_bevel_poly(d, [(cx, cy - arm), (cx + 4 * ss, cy - 4 * ss), (cx + arm, cy), (cx + 4 * ss, cy + 4 * ss), (cx, cy + arm), (cx - 4 * ss, cy + 4 * ss), (cx - arm, cy), (cx - 4 * ss, cy - 4 * ss)], GOLD_BRIGHT, ink_w=3)
        add_bld(f"buildings/ancient_gold_mine/glint_{fr}", finish_ss(img, 48, 48), (1, 1), (24, 24), kind="animation", seq="buildings/ancient_gold_mine/glint", fcount=2)
    add_bld("buildings/ancient_gold_mine/damaged", _paint_overlay_damage_mask(256, 224, "agm_dmg"), (4, 4), (th_px, th_py), kind="static")

    # Archer Tower (2x2 base_lv1..5 + turret_0..1 + damaged.png)
    for lv in range(1, 6):
        add_bld(f"buildings/archer_tower/base_lv{lv}", _paint_archer_tower_base(lv), (2, 2), (bh_px, bh_py))
    for fr in (0, 1):
        add_bld(f"buildings/archer_tower/turret_{fr}", _paint_archer_turret(fr), (1, 1), (32, 48), kind="animation", seq="buildings/archer_tower/turret", fcount=2)
    add_bld("buildings/archer_tower/damaged", _paint_overlay_damage_mask(128, 128, "at_dmg"), (2, 2), (bh_px, bh_py), kind="static")

    # Cannon (2x2 base_lv1..5 + barrel_dir0..7 + barrel_fire_0 + damaged.png)
    for lv in range(1, 6):
        add_bld(f"buildings/cannon/base_lv{lv}", _paint_cannon_base(lv), (2, 2), (bh_px, bh_py))
    for k in range(8):
        add_bld(f"buildings/cannon/barrel_dir{k}", _paint_cannon_barrel(k), (1, 1), (48, 56))
    img, d, ss = new_ss_canvas(48, 48)
    d.ellipse([8 * ss, 8 * ss, 40 * ss, 40 * ss], fill=(255, 168, 46, 220))
    d.ellipse([14 * ss, 14 * ss, 34 * ss, 34 * ss], fill=(255, 242, 168, 255))
    add_bld("buildings/cannon/barrel_fire_0", finish_ss(img, 48, 48), (1, 1), (24, 24), kind="static")
    add_bld("buildings/cannon/damaged", _paint_overlay_damage_mask(128, 128, "can_dmg"), (2, 2), (bh_px, bh_py), kind="static")

    # Mortar (3x3 base_lv1..5 + tube_0..1 + damaged.png)
    for lv in range(1, 6):
        add_bld(f"buildings/mortar/base_lv{lv}", _paint_mortar_base(lv), (3, 3), (bk_px, bk_py))
    for fr in (0, 1):
        add_bld(f"buildings/mortar/tube_{fr}", _paint_mortar_tube(fr), (1, 1), (48, 60), kind="animation", seq="buildings/mortar/tube", fcount=2)
    add_bld("buildings/mortar/damaged", _paint_overlay_damage_mask(192, 176, "mor_dmg"), (3, 3), (bk_px, bk_py), kind="static")

    # Campaign enemy structures
    add_bld("buildings/campaign_enemy/hut", _paint_campaign_enemy("hut"), (2, 2), (bh_px, bh_py), kind="static")
    add_bld("buildings/campaign_enemy/command_tent", _paint_campaign_enemy("command_tent"), (3, 3), (bk_px, bk_py), kind="static")
    add_bld("buildings/campaign_enemy/fortress_tent", _paint_campaign_enemy("fortress_tent"), (3, 3), (bk_px, bk_py), kind="static")
    add_bld("buildings/campaign_enemy/damaged_hut", _paint_overlay_damage_mask(128, 128, "eh_dmg"), (2, 2), (bh_px, bh_py), kind="static")
    add_bld("buildings/campaign_enemy/damaged_tent", _paint_overlay_damage_mask(192, 176, "et_dmg"), (3, 3), (bk_px, bk_py), kind="static")

    # Shared states: 1x1 aliases + 1x1, 2x2, 3x2, 3x3, 4x4 sized scaffolds & rubble
    for stage in (1, 2, 3):
        s1 = _paint_scaffold(1, 1, stage)
        _, _, px1, py1 = building_origin(1, 1, 64, 80)
        add_bld(f"buildings/shared_states/scaffold_stage_{stage}", s1, (1, 1), (px1, py1))
    for fw, fh in ((1, 1), (2, 2), (3, 2), (3, 3), (4, 4)):
        cw = 64 * max(fw, fh)
        ch = 48 * max(fw, fh) + 32
        _, _, px, py = building_origin(fw, fh, cw, ch)
        for stage in (1, 2, 3):
            add_bld(f"buildings/shared_states/scaffold_stage_{stage}_{fw}x{fh}", _paint_scaffold(fw, fh, stage), (fw, fh), (px, py))
        add_bld(f"buildings/shared_states/rubble_{fw}x{fh}", _paint_rubble(fw, fh), (fw, fh), (px, py), kind="static")

    # Projectiles (+X oriented so renderer rotates to travel angle) & FX
    def add_fx(name: str, im: Image.Image, piv: Tuple[int, int], kind: str = "static", seq: str | None = None, fcount: int | None = None, usage: str = "active") -> None:
        e = {"image": im, "srcW": im.width, "srcH": im.height, "pivotX": piv[0], "pivotY": piv[1], "kind": kind, "usage": usage}
        if seq:
            e["sequence"] = seq
        if fcount is not None:
            e["frameCount"] = fcount
        sprites[name] = e

    # Projectiles (pointing right along +X)
    for key, length, col_shaft, head_col in [
        ("projectiles_fx/proj_arrow", 24, WOOD_LIGHT, (220, 228, 238, 255)),
        ("projectiles_fx/proj_bolt", 22, IRON_LIGHT, GOLD_BRIGHT),
    ]:
        img, d, ss = new_ss_canvas(32, 16)
        d.line([(4 * ss, 8 * ss), (22 * ss, 8 * ss)], fill=col_shaft, width=3 * ss // 2)
        draw_bevel_poly(d, [(28 * ss, 8 * ss), (20 * ss, 4 * ss), (20 * ss, 12 * ss)], head_col, ink_w=3)
        d.line([(4 * ss, 8 * ss), (8 * ss, 4 * ss)], fill=CRIMSON, width=2 * ss // 2)
        d.line([(4 * ss, 8 * ss), (8 * ss, 12 * ss)], fill=CRIMSON, width=2 * ss // 2)
        add_fx(key, finish_ss(img, 32, 16), (16, 8))

    for key, r, col, hi in [
        ("projectiles_fx/proj_cannonball", 8, IRON_DARK, (180, 190, 204, 255)),
        ("projectiles_fx/proj_mortar_shell", 11, (48, 42, 46, 255), (255, 132, 46, 255)),
        ("projectiles_fx/proj_sling_stone", 6, STONE_MID, STONE_LIGHT),
    ]:
        img, d, ss = new_ss_canvas(32, 32)
        d.ellipse([(16 - r) * ss, (16 - r) * ss, (16 + r) * ss, (16 + r) * ss], fill=col, outline=INK, width=4)
        d.ellipse([(16 - r * 0.5) * ss, (16 - r * 0.6) * ss, (16 - r * 0.1) * ss, (16 - r * 0.2) * ss], fill=hi)
        add_fx(key, finish_ss(img, 32, 32), (16, 16))

    # fx_shield_block (cyan/gold barrier arc)
    img, d, ss = new_ss_canvas(48, 48)
    d.arc([6 * ss, 6 * ss, 42 * ss, 42 * ss], -70, 70, fill=(28, 198, 220, 240), width=6 * ss // 2)
    d.arc([10 * ss, 10 * ss, 38 * ss, 38 * ss], -60, 60, fill=GOLD_BRIGHT, width=3 * ss // 2)
    add_fx("projectiles_fx/fx_shield_block", finish_ss(img, 48, 48), (24, 24))

    # fx_hit_spark
    img, d, ss = new_ss_canvas(48, 48)
    draw_bevel_poly(d, [(24 * ss, 4 * ss), (29 * ss, 18 * ss), (44 * ss, 24 * ss), (29 * ss, 30 * ss), (24 * ss, 44 * ss), (19 * ss, 30 * ss), (4 * ss, 24 * ss), (19 * ss, 18 * ss)], (255, 214, 92, 245), ink_w=3)
    add_fx("projectiles_fx/fx_hit_spark", finish_ss(img, 48, 48), (24, 24))

    # fx_explosion_0..2 (3f) & fx_smoke_0..2 (3f)
    for fr in (0, 1, 2):
        img, d, ss = new_ss_canvas(64, 64)
        rad = (14 + fr * 7) * ss
        alpha = 240 - fr * 45
        d.ellipse([32 * ss - rad, 32 * ss - rad, 32 * ss + rad, 32 * ss + rad], fill=(238, 118, 36, alpha), outline=INK, width=4)
        inner = rad * 0.6
        d.ellipse([32 * ss - inner, 32 * ss - inner, 32 * ss + inner, 32 * ss + inner], fill=(255, 228, 108, alpha))
        add_fx(f"projectiles_fx/fx_explosion_{fr}", finish_ss(img, 64, 64), (32, 32), kind="animation", seq="projectiles_fx/fx_explosion", fcount=3)

        simg, sd, sss = new_ss_canvas(64, 64)
        srad = (12 + fr * 7) * sss
        sa = 195 - fr * 45
        for dx, dy in ((-8, -4), (6, -6), (0, 4)):
            sd.ellipse([(32 + dx) * sss - srad * 0.7, (32 + dy) * sss - srad * 0.7, (32 + dx) * sss + srad * 0.7, (32 + dy) * sss + srad * 0.7], fill=(156, 162, 170, sa))
        add_fx(f"projectiles_fx/fx_smoke_{fr}", finish_ss(simg, 64, 64), (32, 32), kind="animation", seq="projectiles_fx/fx_smoke", fcount=3)

    # fx_rally_aura (96x64 iso ring), fx_boss_slam (96x64), fx_level_up_chevron, fx_repair_sparkle, fx_alert_bang, fx_campfire (reserved)
    img, d, ss = new_ss_canvas(96, 64)
    d.ellipse([6 * ss, 10 * ss, 90 * ss, 54 * ss], fill=(245, 184, 46, 36), outline=(245, 184, 46, 225), width=6)
    d.ellipse([16 * ss, 16 * ss, 80 * ss, 48 * ss], outline=(255, 232, 128, 190), width=4)
    add_fx("projectiles_fx/fx_rally_aura", finish_ss(img, 96, 64), (48, 32))

    img, d, ss = new_ss_canvas(96, 64)
    d.ellipse([6 * ss, 10 * ss, 90 * ss, 54 * ss], fill=(217, 67, 67, 45), outline=(238, 138, 42, 235), width=7)
    add_fx("projectiles_fx/fx_boss_slam", finish_ss(img, 96, 64), (48, 32))

    img, d, ss = new_ss_canvas(48, 48)
    for dy in (0, 14):
        draw_bevel_poly(d, [(24 * ss, (8 + dy) * ss), (38 * ss, (22 + dy) * ss), (31 * ss, (22 + dy) * ss), (24 * ss, (15 + dy) * ss), (17 * ss, (22 + dy) * ss), (10 * ss, (22 + dy) * ss)], GOLD_BRIGHT, ink_w=3)
    add_fx("projectiles_fx/fx_level_up_chevron", finish_ss(img, 48, 48), (24, 24))

    img, d, ss = new_ss_canvas(64, 64)
    for cx, cy, col, r in ((22, 22, (46, 208, 118, 235), 9), (42, 20, GOLD_BRIGHT, 7), (34, 42, (164, 244, 190, 235), 8)):
        d.polygon([(cx * ss, (cy - r) * ss), ((cx + 3) * ss, (cy - 3) * ss), ((cx + r) * ss, cy * ss), ((cx + 3) * ss, (cy + 3) * ss), (cx * ss, (cy + r) * ss), ((cx - 3) * ss, (cy + 3) * ss), ((cx - r) * ss, cy * ss), ((cx - 3) * ss, (cy - 3) * ss)], fill=col, outline=INK, width=2)
    add_fx("projectiles_fx/fx_repair_sparkle", finish_ss(img, 64, 64), (32, 32))

    img, d, ss = new_ss_canvas(32, 32)
    d.rounded_rectangle([12 * ss, 4 * ss, 20 * ss, 20 * ss], radius=3 * ss, fill=(217, 67, 67, 255), outline=INK, width=4)
    d.ellipse([12 * ss, 23 * ss, 20 * ss, 30 * ss], fill=(245, 184, 46, 255), outline=INK, width=4)
    add_fx("projectiles_fx/fx_alert_bang", finish_ss(img, 32, 32), (16, 28))

    for fr in (0, 1):
        img, d, ss = new_ss_canvas(32, 32)
        d.line([(6 * ss, 26 * ss), (26 * ss, 22 * ss)], fill=WOOD_DARK, width=5)
        d.line([(8 * ss, 22 * ss), (24 * ss, 27 * ss)], fill=WOOD_MID, width=5)
        tip_x = (17 if fr == 0 else 15) * ss
        draw_bevel_poly(d, [(tip_x, 6 * ss), (23 * ss, 22 * ss), (9 * ss, 22 * ss)], (255, 148, 42, 240), ink_w=3)
        add_fx(f"projectiles_fx/fx_campfire_{fr}", finish_ss(img, 32, 32), (16, 26), kind="animation", seq="projectiles_fx/fx_campfire", fcount=2, usage="reserved")

    return sprites
