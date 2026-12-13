"""Procedural 4x-supersampled generator for UI icons, textures, crests, portraits, and illustrated backgrounds."""

from __future__ import annotations

import math
from typing import Dict

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

from .characters import (
    BRONZE,
    CLOTH_BLUE,
    CRIMSON,
    EMERALD,
    FLAME_ORANGE,
    FLAME_YELLOW,
    GOBLIN_GREEN,
    GOLD_LIGHT,
    GOLD_MID,
    HORSE_BROWN,
    LEATHER,
    ORC_GREEN,
    SKIN,
    STEEL_DARK,
    STEEL_LIGHT,
    TITAN_OBS,
    TROLL_GREY,
    WOLF_FUR,
    WOOD,
)
from .painter import (
    INK,
    apply_organic_grain,
    clamp_u8,
    draw_bevel_poly,
    finish_ss,
    lerp_color,
    new_ss_canvas,
    rng_for,
    shade,
)


def _make_entry(img: Image.Image, w: int, h: int, pivot_x: int | None = None, pivot_y: int | None = None, kind: str = "static") -> dict:
    return {
        "image": img,
        "srcW": w,
        "srcH": h,
        "pivotX": pivot_x if pivot_x is not None else w // 2,
        "pivotY": pivot_y if pivot_y is not None else h // 2,
        "kind": kind,
        "usage": "active",
    }


def _gen_icon(name: str) -> dict:
    w = h = 48
    img, draw, ss = new_ss_canvas(w, h, 4)
    cx, cy = 24 * ss, 24 * ss

    if name == "res_wood":
        # Bundled timber log end + bark
        draw.rounded_rectangle([8 * ss, 16 * ss, 40 * ss, 34 * ss], radius=7 * ss, fill=WOOD, outline=INK, width=5)
        draw.ellipse([30 * ss, 16 * ss, 41 * ss, 34 * ss], fill=(224, 184, 126, 255), outline=INK, width=4)
        draw.ellipse([33 * ss, 20 * ss, 38 * ss, 30 * ss], outline=shade(WOOD, 0.75), width=3)
        draw.line([13 * ss, 23 * ss, 27 * ss, 23 * ss], fill=shade(WOOD, 0.7), width=4)
    elif name == "res_stone":
        pts = [(10 * ss, 31 * ss), (14 * ss, 14 * ss), (26 * ss, 10 * ss), (38 * ss, 18 * ss), (36 * ss, 35 * ss), (18 * ss, 38 * ss)]
        draw_bevel_poly(draw, pts, STEEL_LIGHT, ink_w=5)
        draw.line([(16 * ss, 20 * ss), (27 * ss, 26 * ss), (32 * ss, 19 * ss)], fill=STEEL_DARK, width=4)
    elif name == "res_food":
        # Golden wheat sheaf & loaf
        for dx in (-7, 0, 7):
            draw.line([(cx + dx * ss, 37 * ss), (cx + dx * 1.4 * ss, 12 * ss)], fill=GOLD_MID, width=int(3.2 * ss))
            draw.ellipse([cx + (dx * 1.4 - 3) * ss, 9 * ss, cx + (dx * 1.4 + 3) * ss, 17 * ss], fill=GOLD_LIGHT, outline=INK, width=3)
        draw.rectangle([16 * ss, 25 * ss, 32 * ss, 30 * ss], fill=CRIMSON, outline=INK, width=3)
    elif name == "res_gold":
        # Stamped gold coin
        draw.ellipse([9 * ss, 9 * ss, 39 * ss, 39 * ss], fill=GOLD_MID, outline=INK, width=5)
        draw.ellipse([13 * ss, 13 * ss, 35 * ss, 35 * ss], fill=GOLD_LIGHT, outline=shade(GOLD_MID, 0.75), width=3)
        draw_bevel_poly(draw, [(cx, 16 * ss), (29 * ss, cy), (cx, 32 * ss), (19 * ss, cy)], (255, 238, 150, 255), ink_w=3)
    elif name == "icon_builder":
        # Heavy hammer
        draw.line([(13 * ss, 36 * ss), (30 * ss, 19 * ss)], fill=INK, width=int(5.5 * ss))
        draw.line([(13 * ss, 36 * ss), (30 * ss, 19 * ss)], fill=WOOD, width=int(3.5 * ss))
        draw_bevel_poly(draw, [(22 * ss, 13 * ss), (34 * ss, 25 * ss), (39 * ss, 20 * ss), (27 * ss, 8 * ss)], STEEL_LIGHT, ink_w=4)
    elif name == "icon_queue":
        # Stacked parchment scroll bars
        for i, y in enumerate((12, 22, 32)):
            draw.rounded_rectangle([10 * ss, y * ss, 38 * ss, (y + 6) * ss], radius=2 * ss, fill=GOLD_LIGHT if i == 0 else STEEL_LIGHT, outline=INK, width=4)
    elif name == "icon_raid":
        # Warning horn / crimson skull shield
        draw_bevel_poly(draw, [(10 * ss, 10 * ss), (38 * ss, 10 * ss), (36 * ss, 28 * ss), (cx, 40 * ss), (12 * ss, 28 * ss)], CRIMSON, ink_w=5)
        draw.line([(18 * ss, 18 * ss), (30 * ss, 30 * ss)], fill=GOLD_LIGHT, width=int(3.5 * ss))
        draw.line([(30 * ss, 18 * ss), (18 * ss, 30 * ss)], fill=GOLD_LIGHT, width=int(3.5 * ss))
    elif name == "icon_lan":
        # Cyan Wi-Fi / LAN signal arcs + node
        cyan = (28, 198, 220, 255)
        for rad in (16, 11):
            draw.arc([cx - rad * ss, cy + 4 * ss - rad * ss, cx + rad * ss, cy + 4 * ss + rad * ss], 220, 320, fill=cyan, width=int(3.8 * ss))
        draw.ellipse([cx - 4 * ss, 30 * ss, cx + 4 * ss, 38 * ss], fill=cyan, outline=INK, width=3)
    elif name == "icon_army":
        # Helmet plume & crest
        draw.chord([13 * ss, 13 * ss, 35 * ss, 37 * ss], 180, 360, fill=STEEL_LIGHT, outline=INK, width=4)
        draw.chord([14 * ss, 7 * ss, 34 * ss, 20 * ss], 180, 360, fill=CRIMSON, outline=INK, width=4)
        draw.rectangle([16 * ss, 25 * ss, 32 * ss, 35 * ss], fill=STEEL_DARK, outline=INK, width=4)
    elif name == "icon_build":
        # Crossed hammer & wrench / brick
        draw.rounded_rectangle([10 * ss, 22 * ss, 28 * ss, 34 * ss], radius=2 * ss, fill=CRIMSON, outline=INK, width=4)
        draw.rounded_rectangle([20 * ss, 13 * ss, 38 * ss, 25 * ss], radius=2 * ss, fill=WOOD, outline=INK, width=4)
    elif name == "icon_attack":
        # Crossed swords
        for sgn in (-1, 1):
            p0 = (cx - sgn * 13 * ss, 35 * ss)
            p1 = (cx + sgn * 13 * ss, 11 * ss)
            draw.line([p0, p1], fill=INK, width=int(5.5 * ss))
            draw.line([p0, p1], fill=STEEL_LIGHT, width=int(3.2 * ss))
            gx, gy = cx - sgn * 7 * ss, 29 * ss
            draw.line([(gx - 4 * ss, gy - sgn * 4 * ss), (gx + 4 * ss, gy + sgn * 4 * ss)], fill=GOLD_LIGHT, width=int(3.2 * ss))
    elif name == "icon_edit":
        draw_bevel_poly(draw, [(12 * ss, 32 * ss), (31 * ss, 13 * ss), (36 * ss, 18 * ss), (17 * ss, 37 * ss), (11 * ss, 37 * ss)], GOLD_LIGHT, ink_w=4)
    elif name == "icon_settings":
        draw.ellipse([11 * ss, 11 * ss, 37 * ss, 37 * ss], fill=STEEL_LIGHT, outline=INK, width=5)
        for k in range(8):
            ang = k * math.pi / 4.0
            tx, ty = cx + math.cos(ang) * 16 * ss, cy + math.sin(ang) * 16 * ss
            draw.ellipse([tx - 3.5 * ss, ty - 3.5 * ss, tx + 3.5 * ss, ty + 3.5 * ss], fill=STEEL_LIGHT, outline=INK, width=3)
        draw.ellipse([18 * ss, 18 * ss, 30 * ss, 30 * ss], fill=(30, 40, 54, 255), outline=INK, width=4)
    elif name in ("icon_star_on", "icon_star_off"):
        col = GOLD_LIGHT if name == "icon_star_on" else (74, 86, 102, 255)
        pts = []
        for i in range(10):
            ang = -math.pi / 2 + i * math.pi / 5
            r = (16 if i % 2 == 0 else 7) * ss
            pts.append((cx + math.cos(ang) * r, cy + math.sin(ang) * r))
        draw_bevel_poly(draw, pts, col, ink_w=4)
    elif name == "icon_shield_on":
        draw_bevel_poly(draw, [(12 * ss, 10 * ss), (36 * ss, 10 * ss), (35 * ss, 27 * ss), (cx, 40 * ss), (13 * ss, 27 * ss)], (56, 152, 214, 255), ink_w=5)
        draw_bevel_poly(draw, [(16 * ss, 14 * ss), (32 * ss, 14 * ss), (31 * ss, 25 * ss), (cx, 35 * ss), (17 * ss, 25 * ss)], (126, 206, 246, 255), ink_w=2)
    elif name == "icon_rally":
        # Golden horn / war banner
        draw_bevel_poly(draw, [(11 * ss, 26 * ss), (34 * ss, 12 * ss), (34 * ss, 36 * ss)], GOLD_LIGHT, ink_w=4)
        draw.ellipse([32 * ss, 12 * ss, 38 * ss, 36 * ss], fill=GOLD_MID, outline=INK, width=4)
    elif name == "icon_dice":
        draw.rounded_rectangle([11 * ss, 11 * ss, 37 * ss, 37 * ss], radius=6 * ss, fill=(242, 234, 212, 255), outline=INK, width=5)
        for dx, dy in ((-6, -6), (6, -6), (0, 0), (-6, 6), (6, 6)):
            draw.ellipse([cx + (dx - 2.2) * ss, cy + (dy - 2.2) * ss, cx + (dx + 2.2) * ss, cy + (dy + 2.2) * ss], fill=INK)
    elif name == "icon_boss_crown":
        draw_bevel_poly(draw, [(9 * ss, 33 * ss), (11 * ss, 15 * ss), (18 * ss, 24 * ss), (cx, 11 * ss), (30 * ss, 24 * ss), (37 * ss, 15 * ss), (39 * ss, 33 * ss)], GOLD_LIGHT, ink_w=4)
        draw.ellipse([cx - 2.5 * ss, 24 * ss, cx + 2.5 * ss, 29 * ss], fill=CRIMSON, outline=INK, width=2)
    elif name in ("icon_speed_1x", "icon_speed_2x"):
        col = GOLD_LIGHT if name == "icon_speed_2x" else STEEL_LIGHT
        draw.polygon([(11 * ss, 13 * ss), (24 * ss, cy), (11 * ss, 35 * ss)], fill=col, outline=INK, width=4)
        if name == "icon_speed_2x":
            draw.polygon([(23 * ss, 13 * ss), (37 * ss, cy), (23 * ss, 35 * ss)], fill=col, outline=INK, width=4)
    elif name == "icon_healing":
        # Emerald cross / potion
        draw.rounded_rectangle([19 * ss, 10 * ss, 29 * ss, 38 * ss], radius=2 * ss, fill=EMERALD, outline=INK, width=4)
        draw.rounded_rectangle([10 * ss, 19 * ss, 38 * ss, 29 * ss], radius=2 * ss, fill=EMERALD, outline=INK, width=4)
        draw.rectangle([20 * ss, 13 * ss, 28 * ss, 35 * ss], fill=EMERALD)
    elif name == "icon_close":
        draw.line([(14 * ss, 14 * ss), (34 * ss, 34 * ss)], fill=INK, width=int(6 * ss))
        draw.line([(34 * ss, 14 * ss), (14 * ss, 34 * ss)], fill=INK, width=int(6 * ss))
        draw.line([(14 * ss, 14 * ss), (34 * ss, 34 * ss)], fill=CRIMSON, width=int(3.5 * ss))
        draw.line([(34 * ss, 14 * ss), (14 * ss, 34 * ss)], fill=CRIMSON, width=int(3.5 * ss))
    elif name == "icon_lock":
        draw.arc([16 * ss, 9 * ss, 32 * ss, 25 * ss], 180, 360, fill=STEEL_LIGHT, width=int(4 * ss))
        draw.rounded_rectangle([13 * ss, 21 * ss, 35 * ss, 37 * ss], radius=4 * ss, fill=GOLD_MID, outline=INK, width=4)
        draw.ellipse([cx - 2.5 * ss, 26 * ss, cx + 2.5 * ss, 32 * ss], fill=INK)
    elif name == "icon_timer":
        draw.ellipse([11 * ss, 12 * ss, 37 * ss, 38 * ss], fill=(238, 226, 196, 255), outline=INK, width=5)
        draw.line([(cx, cy + 1 * ss), (cx, 17 * ss)], fill=INK, width=int(3 * ss))
        draw.line([(cx, cy + 1 * ss), (31 * ss, cy + 1 * ss)], fill=CRIMSON, width=int(3 * ss))
    elif name == "icon_check":
        pts = [(12 * ss, 25 * ss), (21 * ss, 34 * ss), (36 * ss, 15 * ss)]
        draw.line(pts, fill=INK, width=int(6.5 * ss), joint="curve")
        draw.line(pts, fill=EMERALD, width=int(4.0 * ss), joint="curve")

    out = finish_ss(img, w, h)
    out = apply_organic_grain(out, f"icon_{name}", 0.05)
    return _make_entry(out, w, h)


def _gen_textures() -> Dict[str, dict]:
    out: Dict[str, dict] = {}
    # stone_tile 128x128 seamless dark slate masonry
    rng = rng_for("stone_tile")
    st = Image.new("RGBA", (128, 128), (30, 40, 54, 255))
    d = ImageDraw.Draw(st, "RGBA")
    for row in range(4):
        y0 = row * 32
        off = 16 if row % 2 == 1 else 0
        for col in range(-1, 5):
            x0 = col * 32 + off
            tone = rng.randint(-6, 8)
            fill = (clamp_u8(34 + tone), clamp_u8(45 + tone), clamp_u8(60 + tone), 255)
            d.rectangle([x0 + 1, y0 + 1, x0 + 31, y0 + 31], fill=fill, outline=(20, 26, 36, 255))
            d.line([(x0 + 2, y0 + 2), (x0 + 30, y0 + 2)], fill=(52, 66, 84, 140), width=1)
    st = apply_organic_grain(st, "stone_tile_grain", 0.07)
    out["ui/textures/stone_tile"] = _make_entry(st, 128, 128)

    # parchment_tile 128x128 warm parchment texture
    pt = Image.new("RGBA", (128, 128), (242, 229, 198, 255))
    dp = ImageDraw.Draw(pt, "RGBA")
    rng_p = rng_for("parchment_tile")
    for _ in range(90):
        x, y = rng_p.randint(0, 127), rng_p.randint(0, 127)
        dx = rng_p.randint(-10, 10)
        dp.line([(x, y), (x + dx, y + rng_p.randint(-2, 2))], fill=(214, 194, 152, 70), width=1)
    pt = apply_organic_grain(pt, "parchment_tile_grain", 0.06)
    out["ui/textures/parchment_tile"] = _make_entry(pt, 128, 128)

    # gold_trim_9patch 64x64 beveled golden frame
    gt_ss, dg, ss = new_ss_canvas(64, 64, 4)
    dg.rounded_rectangle([2 * ss, 2 * ss, 62 * ss, 62 * ss], radius=8 * ss, fill=(0, 0, 0, 0), outline=INK, width=int(6 * ss))
    dg.rounded_rectangle([3 * ss, 3 * ss, 61 * ss, 61 * ss], radius=7 * ss, fill=(0, 0, 0, 0), outline=GOLD_MID, width=int(4 * ss))
    dg.rounded_rectangle([5 * ss, 5 * ss, 59 * ss, 59 * ss], radius=6 * ss, fill=(0, 0, 0, 0), outline=GOLD_LIGHT, width=int(1.8 * ss))
    gt = apply_organic_grain(finish_ss(gt_ss, 64, 64), "gold_trim", 0.05)
    out["ui/textures/gold_trim_9patch"] = _make_entry(gt, 64, 64)

    # ribbon_banner_9patch 128x48 heraldic scroll header
    rb_ss, dr, ss = new_ss_canvas(128, 48, 4)
    draw_bevel_poly(dr, [(2 * ss, 12 * ss), (16 * ss, 12 * ss), (16 * ss, 40 * ss), (2 * ss, 40 * ss), (8 * ss, 26 * ss)], (152, 34, 40, 255), ink_w=4)
    draw_bevel_poly(dr, [(126 * ss, 12 * ss), (112 * ss, 12 * ss), (112 * ss, 40 * ss), (126 * ss, 40 * ss), (120 * ss, 26 * ss)], (152, 34, 40, 255), ink_w=4)
    dr.rounded_rectangle([12 * ss, 6 * ss, 116 * ss, 38 * ss], radius=6 * ss, fill=(238, 222, 184, 255), outline=INK, width=5)
    dr.rounded_rectangle([14 * ss, 8 * ss, 114 * ss, 36 * ss], radius=5 * ss, fill=(0, 0, 0, 0), outline=GOLD_MID, width=3)
    rb = apply_organic_grain(finish_ss(rb_ss, 128, 48), "ribbon_banner", 0.05)
    out["ui/textures/ribbon_banner_9patch"] = _make_entry(rb, 128, 48)
    return out


def _gen_crest(crest_id: str) -> dict:
    w = h = 128
    img, draw, ss = new_ss_canvas(w, h, 4)
    cx, cy = 64 * ss, 62 * ss
    bg_map = {
        "shield_01": (44, 98, 168, 255),
        "axe_01": (166, 48, 48, 255),
        "crown_01": (118, 64, 162, 255),
        "wolf_01": (54, 116, 86, 255),
        "tower_01": (74, 96, 122, 255),
        "flame_01": (178, 72, 36, 255),
    }
    bg = bg_map[crest_id]
    shield = [(24 * ss, 16 * ss), (104 * ss, 16 * ss), (100 * ss, 72 * ss), (cx, 114 * ss), (28 * ss, 72 * ss)]
    draw_bevel_poly(draw, shield, GOLD_MID, ink_w=8)
    inner = [(31 * ss, 23 * ss), (97 * ss, 23 * ss), (93 * ss, 68 * ss), (cx, 104 * ss), (35 * ss, 68 * ss)]
    draw_bevel_poly(draw, inner, bg, ink_w=5)

    if crest_id == "shield_01":
        draw_bevel_poly(draw, [(cx, 32 * ss), (82 * ss, 60 * ss), (cx, 88 * ss), (46 * ss, 60 * ss)], GOLD_LIGHT, ink_w=5)
    elif crest_id == "axe_01":
        draw.line([(42 * ss, 82 * ss), (86 * ss, 36 * ss)], fill=WOOD, width=int(6 * ss))
        draw.line([(86 * ss, 82 * ss), (42 * ss, 36 * ss)], fill=WOOD, width=int(6 * ss))
        draw_bevel_poly(draw, [(72 * ss, 30 * ss), (92 * ss, 34 * ss), (86 * ss, 52 * ss)], STEEL_LIGHT, ink_w=4)
        draw_bevel_poly(draw, [(56 * ss, 30 * ss), (36 * ss, 34 * ss), (42 * ss, 52 * ss)], STEEL_LIGHT, ink_w=4)
    elif crest_id == "crown_01":
        draw_bevel_poly(draw, [(38 * ss, 74 * ss), (42 * ss, 42 * ss), (54 * ss, 56 * ss), (cx, 36 * ss), (74 * ss, 56 * ss), (86 * ss, 42 * ss), (90 * ss, 74 * ss)], GOLD_LIGHT, ink_w=5)
    elif crest_id == "wolf_01":
        draw_bevel_poly(draw, [(44 * ss, 72 * ss), (42 * ss, 38 * ss), (54 * ss, 48 * ss), (74 * ss, 48 * ss), (86 * ss, 38 * ss), (84 * ss, 72 * ss), (cx, 88 * ss)], STEEL_LIGHT, ink_w=5)
        draw.ellipse([52 * ss, 58 * ss, 58 * ss, 63 * ss], fill=GOLD_LIGHT)
        draw.ellipse([70 * ss, 58 * ss, 76 * ss, 63 * ss], fill=GOLD_LIGHT)
    elif crest_id == "tower_01":
        draw_bevel_poly(draw, [(48 * ss, 38 * ss), (80 * ss, 38 * ss), (84 * ss, 84 * ss), (44 * ss, 84 * ss)], STEEL_LIGHT, ink_w=5)
        for bx in (46, 59, 72):
            draw.rectangle([bx * ss, 30 * ss, (bx + 9) * ss, 40 * ss], fill=GOLD_LIGHT, outline=INK, width=4)
    elif crest_id == "flame_01":
        draw_bevel_poly(draw, [(cx, 28 * ss), (84 * ss, 62 * ss), (74 * ss, 86 * ss), (54 * ss, 86 * ss), (44 * ss, 62 * ss)], FLAME_ORANGE, ink_w=5)
        draw_bevel_poly(draw, [(cx, 44 * ss), (74 * ss, 66 * ss), (68 * ss, 82 * ss), (60 * ss, 82 * ss), (54 * ss, 66 * ss)], FLAME_YELLOW, ink_w=3)

    out = apply_organic_grain(finish_ss(img, w, h), f"crest_{crest_id}", 0.06)
    return _make_entry(out, w, h)


def _gen_portrait(key: str, cfg: dict) -> dict:
    w = h = 128
    img, draw, ss = new_ss_canvas(w, h, 4)
    cx, cy = 64 * ss, 64 * ss

    # Framed medallion
    draw.rounded_rectangle([8 * ss, 8 * ss, 120 * ss, 120 * ss], radius=18 * ss, fill=cfg["bg"], outline=INK, width=8)
    draw.rounded_rectangle([12 * ss, 12 * ss, 116 * ss, 116 * ss], radius=15 * ss, fill=(0, 0, 0, 0), outline=GOLD_MID, width=5)

    # Shoulders / cloak
    draw_bevel_poly(draw, [(26 * ss, 112 * ss), (34 * ss, 80 * ss), (94 * ss, 80 * ss), (102 * ss, 112 * ss)], cfg["armor"], ink_w=6)
    # Head
    hx, hy = cx, 56 * ss
    draw.ellipse([hx - 23 * ss, hy - 23 * ss, hx + 23 * ss, hy + 23 * ss], fill=cfg["skin"], outline=INK, width=6)

    # Headgear / features
    hat = cfg.get("hat")
    if hat == "crown":
        draw_bevel_poly(draw, [(38 * ss, 42 * ss), (42 * ss, 20 * ss), (54 * ss, 32 * ss), (cx, 16 * ss), (74 * ss, 32 * ss), (86 * ss, 20 * ss), (90 * ss, 42 * ss)], GOLD_LIGHT, ink_w=5)
    elif hat == "plume_helm":
        draw.chord([hx - 25 * ss, hy - 26 * ss, hx + 25 * ss, hy + 10 * ss], 180, 360, fill=STEEL_LIGHT, outline=INK, width=5)
        draw.chord([hx - 20 * ss, hy - 40 * ss, hx + 20 * ss, hy - 14 * ss], 180, 360, fill=CRIMSON, outline=INK, width=5)
    elif hat == "hood":
        draw.chord([hx - 26 * ss, hy - 28 * ss, hx + 26 * ss, hy + 12 * ss], 170, 370, fill=cfg["armor"], outline=INK, width=5)
    elif hat == "straw":
        draw.ellipse([hx - 36 * ss, hy - 22 * ss, hx + 36 * ss, hy - 8 * ss], fill=(226, 192, 108, 255), outline=INK, width=5)
        draw.chord([hx - 20 * ss, hy - 34 * ss, hx + 20 * ss, hy - 14 * ss], 180, 360, fill=(214, 178, 94, 255), outline=INK, width=4)
    elif hat == "horns":
        draw.polygon([(hx - 14 * ss, hy - 16 * ss), (hx - 32 * ss, hy - 38 * ss), (hx - 4 * ss, hy - 20 * ss)], fill=(232, 224, 198, 255), outline=INK, width=4)
        draw.polygon([(hx + 14 * ss, hy - 16 * ss), (hx + 32 * ss, hy - 38 * ss), (hx + 4 * ss, hy - 20 * ss)], fill=(232, 224, 198, 255), outline=INK, width=4)
    elif hat == "ears":
        draw.polygon([(hx - 20 * ss, hy - 2 * ss), (hx - 42 * ss, hy - 18 * ss), (hx - 20 * ss, hy + 8 * ss)], fill=cfg["skin"], outline=INK, width=4)
        draw.polygon([(hx + 20 * ss, hy - 2 * ss), (hx + 42 * ss, hy - 18 * ss), (hx + 20 * ss, hy + 8 * ss)], fill=cfg["skin"], outline=INK, width=4)
    elif hat == "helm":
        draw.chord([hx - 25 * ss, hy - 26 * ss, hx + 25 * ss, hy + 8 * ss], 180, 360, fill=cfg.get("helm_col", STEEL_LIGHT), outline=INK, width=5)

    # Eyes
    eye_col = cfg.get("eye", INK)
    draw.ellipse([hx - 12 * ss, hy - 2 * ss, hx - 5 * ss, hy + 5 * ss], fill=eye_col)
    draw.ellipse([hx + 5 * ss, hy - 2 * ss, hx + 12 * ss, hy + 5 * ss], fill=eye_col)
    # Weapon / crest accent in corner
    if cfg.get("accent"):
        draw.ellipse([86 * ss, 86 * ss, 110 * ss, 110 * ss], fill=cfg["accent"], outline=INK, width=4)

    out = apply_organic_grain(finish_ss(img, w, h), f"port_{key}", 0.06)
    return _make_entry(out, w, h)


def _gen_backgrounds() -> Dict[str, dict]:
    out: Dict[str, dict] = {}
    # 1. splash_siege_bg.png (1280x720 atmospheric fortress at dusk)
    w, h = 1280, 720
    arr = np.zeros((h, w, 4), dtype=np.uint8)
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    yn = yy / h
    xn = (xx - w * 0.5) / (w * 0.5)
    glow = np.exp(-((xn / 0.58) ** 2 + ((yn - 0.62) / 0.25) ** 2))
    r = np.clip(18 + 64 * (yn ** 1.6) + 148 * glow, 0, 255)
    g = np.clip(24 + 38 * (yn ** 1.5) + 88 * glow, 0, 255)
    b = np.clip(52 + 28 * (1.0 - yn) + 24 * glow, 0, 255)
    arr[:, :, 0] = r.astype(np.uint8)
    arr[:, :, 1] = g.astype(np.uint8)
    arr[:, :, 2] = b.astype(np.uint8)
    arr[:, :, 3] = 255
    sp = Image.fromarray(arr, mode="RGBA")

    # Distant misty mountain layer
    ov1 = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d1 = ImageDraw.Draw(ov1, "RGBA")
    d1.polygon([(0, h), (0, 445), (170, 345), (340, 410), (540, 295), (730, 385), (930, 280), (1120, 390), (1280, 330), (1280, h)], fill=(28, 35, 52, 235))
    sp = Image.alpha_composite(sp, ov1)

    # Foreground fortress & ramparts
    ov2 = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d2 = ImageDraw.Draw(ov2, "RGBA")
    d2.rectangle([0, 485, w, h], fill=(16, 21, 31, 255))
    d2.line([(0, 485), (w, 485)], fill=(48, 58, 76, 255), width=3)
    for bx in range(36, w - 50, 96):
        d2.rectangle([bx, 452, bx + 52, 488], fill=(18, 24, 35, 255), outline=(10, 14, 22, 255), width=2)
    # Central keep silhouette + twin flank towers
    d2.rectangle([520, 325, 760, 505], fill=(20, 27, 39, 255), outline=(10, 14, 22, 255), width=3)
    d2.polygon([(505, 325), (640, 225), (775, 325)], fill=(116, 34, 38, 255), outline=(10, 14, 22, 255), width=3)
    for tx in (250, 920):
        d2.rectangle([tx, 255, tx + 110, 515], fill=(22, 29, 42, 255), outline=(10, 14, 22, 255), width=3)
        d2.polygon([(tx - 16, 255), (tx + 55, 168), (tx + 126, 255)], fill=(128, 38, 42, 255), outline=(10, 14, 22, 255), width=3)
        # Hanging crimson & gold banner
        d2.polygon([(tx + 38, 285), (tx + 72, 285), (tx + 72, 365), (tx + 55, 348), (tx + 38, 365)], fill=(156, 36, 40, 255), outline=(212, 168, 67, 255), width=2)
    sp = Image.alpha_composite(sp, ov2)

    # Additive warm torch halos
    ov3 = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d3 = ImageDraw.Draw(ov3, "RGBA")
    for lx, ly in ((305, 415), (975, 415), (565, 420), (715, 420)):
        d3.ellipse([lx - 36, ly - 36, lx + 36, ly + 36], fill=(242, 148, 46, 130))
        d3.ellipse([lx - 14, ly - 14, lx + 14, ly + 14], fill=(252, 204, 88, 220))
    ov3 = ov3.filter(ImageFilter.GaussianBlur(14))
    sp = Image.alpha_composite(sp, ov3)
    sp = apply_organic_grain(sp, "splash_siege_bg", 0.05)
    out["ui/backgrounds/splash_siege_bg"] = _make_entry(sp, w, h)

    # 2. campaign_world_map_bg.png (1280x720 4-Act parchment chart)
    base_arr = np.zeros((h, w, 4), dtype=np.uint8)
    xp = xx / float(w)
    # Smooth horizontal blend across 4 Act parchment tints:
    # Meadows -> Highlands -> Ashlands -> Imperial Citadel
    act_rgb = np.array([
        [208, 214, 172],
        [196, 196, 184],
        [196, 168, 152],
        [216, 190, 148],
    ], dtype=np.float32)
    pos = np.clip(xp * 3.0, 0.0, 2.999)
    idx = pos.astype(np.int32)
    frac = (pos - idx)[:, :, None]
    blended = act_rgb[idx] * (1.0 - frac) + act_rgb[idx + 1] * frac
    # Subtle vignette toward borders
    vig = 1.0 - 0.14 * (((xx - w * 0.5) / (w * 0.5)) ** 2 + ((yy - h * 0.5) / (h * 0.5)) ** 2)
    base_arr[:, :, 0:3] = np.clip(blended * vig[:, :, None], 0, 255).astype(np.uint8)
    base_arr[:, :, 3] = 255
    cm = Image.fromarray(base_arr, mode="RGBA")

    ov = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    dc = ImageDraw.Draw(ov, "RGBA")
    # Curved coastal waters top & bottom
    dc.polygon([(0, 615), (210, 588), (440, 628), (690, 594), (960, 634), (1160, 590), (w, 618), (w, h), (0, h)], fill=(116, 158, 178, 195))
    dc.polygon([(0, 0), (w, 0), (w, 82), (1020, 108), (740, 74), (430, 106), (180, 72), (0, 90)], fill=(116, 158, 178, 180))
    # Coastline foam rim
    dc.line([(0, 615), (210, 588), (440, 628), (690, 594), (960, 634), (1160, 590), (w, 618)], fill=(238, 232, 210, 190), width=3)
    dc.line([(0, 90), (180, 72), (430, 106), (740, 74), (1020, 108), (w, 82)], fill=(238, 232, 210, 180), width=3)

    # Winding campaign road & river
    dc.line([(90, 420), (260, 320), (450, 405), (650, 290), (850, 380), (1040, 275), (1190, 355)], fill=(154, 122, 82, 165), width=6)

    # Hand-drawn mountain ridges & forests
    rng_m = rng_for("campaign_map")
    for _ in range(26):
        mx = rng_m.randint(70, w - 70)
        my = rng_m.randint(130, 555)
        mh = rng_m.randint(16, 26)
        mw = rng_m.randint(20, 32)
        dc.polygon([(mx - mw, my + mh // 2), (mx, my - mh), (mx + mw, my + mh // 2)], fill=(138, 122, 98, 175), outline=(88, 74, 54, 195))
        dc.polygon([(mx, my - mh), (mx + mw // 3, my - mh // 4), (mx - mw // 4, my - mh // 5)], fill=(236, 228, 208, 140))

    # Compass rose bottom-left
    cx, cy = 96, 615
    dc.ellipse([cx - 34, cy - 34, cx + 34, cy + 34], fill=(236, 222, 184, 140), outline=(104, 78, 44, 215), width=3)
    dc.polygon([(cx, cy - 38), (cx + 9, cy), (cx, cy + 38), (cx - 9, cy)], fill=(168, 122, 54, 225))
    dc.polygon([(cx - 38, cy), (cx, cy - 9), (cx + 38, cy), (cx, cy + 9)], fill=(168, 122, 54, 225))
    # Gilded frame border
    dc.rectangle([10, 10, w - 10, h - 10], outline=(116, 84, 42, 230), width=4)
    dc.rectangle([16, 16, w - 16, h - 16], outline=(212, 168, 67, 170), width=2)
    cm = Image.alpha_composite(cm, ov)
    cm = apply_organic_grain(cm, "campaign_world_map_bg", 0.06)
    out["ui/backgrounds/campaign_world_map_bg"] = _make_entry(cm, w, h)
    return out


def gen_ui_art() -> Tuple[Dict[str, dict], Dict[str, str]]:
    out: Dict[str, dict] = {}
    aliases: Dict[str, str] = {}

    icons = [
        "res_wood", "res_stone", "res_food", "res_gold",
        "icon_builder", "icon_queue", "icon_raid", "icon_lan",
        "icon_army", "icon_build", "icon_attack", "icon_edit", "icon_settings",
        "icon_star_on", "icon_star_off", "icon_shield_on", "icon_rally",
        "icon_dice", "icon_boss_crown", "icon_speed_1x", "icon_speed_2x",
        "icon_healing", "icon_close", "icon_lock", "icon_timer", "icon_check",
    ]
    for name in icons:
        out[f"ui/icons/{name}"] = _gen_icon(name)

    out.update(_gen_textures())

    crests = ["shield_01", "axe_01", "crown_01", "wolf_01", "tower_01", "flame_01"]
    for cid in crests:
        out[f"ui/crests/crest_{cid}"] = _gen_crest(cid)
    # Optional numbered aliases
    aliases["crest_axe_02"] = "ui/crests/crest_axe_01"
    aliases["crest_crown_03"] = "ui/crests/crest_crown_01"
    aliases["crest_wolf_04"] = "ui/crests/crest_wolf_01"
    aliases["crest_tower_05"] = "ui/crests/crest_tower_01"
    aliases["crest_flame_06"] = "ui/crests/crest_flame_01"

    portraits = {
        "portrait_hero": {"bg": (56, 38, 72, 255), "armor": GOLD_MID, "skin": SKIN, "hat": "crown", "accent": CRIMSON},
        "portrait_swordsman": {"bg": (44, 66, 92, 255), "armor": LEATHER, "skin": SKIN, "hat": "helm", "helm_col": STEEL_LIGHT},
        "portrait_knight": {"bg": (38, 56, 86, 255), "armor": STEEL_LIGHT, "skin": SKIN, "hat": "plume_helm"},
        "portrait_spearman": {"bg": (46, 74, 68, 255), "armor": STEEL_DARK, "skin": SKIN, "hat": "helm", "helm_col": STEEL_DARK},
        "portrait_spartan": {"bg": (84, 38, 36, 255), "armor": BRONZE, "skin": SKIN, "hat": "plume_helm"},
        "portrait_archer": {"bg": (36, 74, 52, 255), "armor": EMERALD, "skin": SKIN, "hat": "hood"},
        "portrait_crossbowman": {"bg": (44, 64, 78, 255), "armor": CLOTH_BLUE, "skin": SKIN, "hat": "helm", "helm_col": BRONZE},
        "portrait_light_cav": {"bg": (64, 54, 44, 255), "armor": HORSE_BROWN, "skin": SKIN, "hat": "helm", "helm_col": STEEL_LIGHT},
        "portrait_heavy_cav": {"bg": (58, 42, 68, 255), "armor": GOLD_MID, "skin": SKIN, "hat": "plume_helm"},
        "portrait_chief": {"bg": (78, 44, 86, 255), "armor": (152, 54, 152, 255), "skin": SKIN, "hat": "crown"},
        "portrait_builder": {"bg": (74, 56, 40, 255), "armor": LEATHER, "skin": SKIN, "hat": "helm", "helm_col": LEATHER},
        "portrait_farmer": {"bg": (54, 78, 44, 255), "armor": (96, 148, 72, 255), "skin": SKIN, "hat": "straw"},
        "portrait_fisherman": {"bg": (38, 68, 92, 255), "armor": CLOTH_BLUE, "skin": SKIN, "hat": "helm", "helm_col": CLOTH_BLUE},
        "portrait_gold_miner": {"bg": (82, 66, 36, 255), "armor": GOLD_MID, "skin": SKIN, "hat": "helm", "helm_col": STEEL_DARK, "accent": GOLD_LIGHT},
        "portrait_goblin_raider": {"bg": (48, 62, 40, 255), "armor": LEATHER, "skin": GOBLIN_GREEN, "hat": "ears", "eye": CRIMSON},
        "portrait_goblin_slinger": {"bg": (52, 66, 44, 255), "armor": WOOD, "skin": (112, 168, 86, 255), "hat": "ears", "eye": CRIMSON},
        "portrait_dire_wolf": {"bg": (46, 52, 64, 255), "armor": WOLF_FUR, "skin": WOLF_FUR, "hat": "ears", "eye": FLAME_YELLOW},
        "portrait_orc_brute": {"bg": (44, 56, 42, 255), "armor": STEEL_DARK, "skin": ORC_GREEN, "hat": "horns", "eye": CRIMSON},
        "portrait_boss_troll": {"bg": (58, 56, 52, 255), "armor": WOOD, "skin": TROLL_GREY, "hat": "horns", "eye": CRIMSON},
        "portrait_armored_siege_troll": {"bg": (48, 56, 68, 255), "armor": STEEL_LIGHT, "skin": TROLL_GREY, "hat": "horns", "eye": CRIMSON},
        "portrait_flame_siege_troll": {"bg": (82, 36, 28, 255), "armor": FLAME_ORANGE, "skin": (134, 72, 58, 255), "hat": "horns", "eye": FLAME_YELLOW},
        "portrait_boss_titan": {"bg": (46, 32, 54, 255), "armor": GOLD_MID, "skin": TITAN_OBS, "hat": "horns", "eye": FLAME_YELLOW, "accent": CRIMSON},
    }
    for pkey, pcfg in portraits.items():
        out[f"ui/portraits/{pkey}"] = _gen_portrait(pkey, pcfg)

    aliases.update({
        "portrait_light_cav": "ui/portraits/portrait_light_cav",
        "light_cavalry": "ui/portraits/portrait_light_cav",
        "portrait_heavy_cav": "ui/portraits/portrait_heavy_cav",
        "heavy_cavalry": "ui/portraits/portrait_heavy_cav",
        "portrait_boss_troll": "ui/portraits/portrait_boss_troll",
        "siege_troll": "ui/portraits/portrait_boss_troll",
        "portrait_boss_titan": "ui/portraits/portrait_boss_titan",
        "siege_titan": "ui/portraits/portrait_boss_titan",
        "portrait_armored_siege_troll": "ui/portraits/portrait_armored_siege_troll",
        "armored_siege_troll": "ui/portraits/portrait_armored_siege_troll",
        "portrait_flame_siege_troll": "ui/portraits/portrait_flame_siege_troll",
        "flame_siege_troll": "ui/portraits/portrait_flame_siege_troll",
    })
    # Also alias every bare unit/civilian/monster id to its portrait path
    for pkey in portraits:
        short = pkey.replace("portrait_", "")
        aliases.setdefault(pkey, f"ui/portraits/{pkey}")
        aliases.setdefault(short, f"ui/portraits/{pkey}")

    out.update(_gen_backgrounds())
    return out, aliases
