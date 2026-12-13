"""Procedural 4x-supersampled generator for player troops, civilians, and monsters/bosses."""

from __future__ import annotations

import math
from typing import Dict, Tuple

from PIL import Image, ImageDraw

from .painter import (
    INK,
    apply_organic_grain,
    draw_bevel_poly,
    draw_capsule_limb,
    draw_shadow_ellipse,
    finish_ss,
    new_ss_canvas,
    shade,
)

SKIN = (232, 190, 152, 255)
SKIN_DARK = (196, 152, 114, 255)
LEATHER = (140, 88, 48, 255)
LEATHER_DARK = (98, 60, 32, 255)
WOOD = (164, 112, 62, 255)
CLOTH_BLUE = (58, 108, 168, 255)
STEEL_LIGHT = (188, 198, 212, 255)
STEEL_DARK = (124, 136, 152, 255)
BRONZE = (196, 138, 68, 255)
GOLD_LIGHT = (246, 196, 72, 255)
GOLD_MID = (212, 162, 52, 255)
CRIMSON = (192, 46, 52, 255)
EMERALD = (46, 158, 91, 255)
HORSE_BROWN = (138, 86, 52, 255)
HORSE_WHITE = (218, 216, 210, 255)
HORSE_DARK = (72, 68, 74, 255)
GOBLIN_GREEN = (98, 156, 76, 255)
ORC_GREEN = (74, 128, 64, 255)
WOLF_FUR = (112, 120, 134, 255)
TROLL_GREY = (118, 126, 118, 255)
TITAN_OBS = (64, 58, 76, 255)
FLAME_ORANGE = (242, 118, 36, 255)
FLAME_YELLOW = (252, 214, 72, 255)


def _tier_palette(tier: int) -> dict:
    if tier == 1:
        return {
            "armor": LEATHER,
            "armor_hi": shade(LEATHER, 1.25),
            "trim": WOOD,
            "helm": STEEL_DARK,
            "blade": STEEL_LIGHT,
            "shield": WOOD,
            "shield_rim": STEEL_DARK,
            "cape": None,
        }
    if tier == 2:
        return {
            "armor": STEEL_LIGHT,
            "armor_hi": (222, 230, 240, 255),
            "trim": BRONZE,
            "helm": STEEL_LIGHT,
            "blade": (224, 232, 242, 255),
            "shield": CLOTH_BLUE,
            "shield_rim": BRONZE,
            "cape": CLOTH_BLUE,
        }
    return {
        "armor": GOLD_MID,
        "armor_hi": GOLD_LIGHT,
        "trim": GOLD_LIGHT,
        "helm": GOLD_LIGHT,
        "blade": (252, 236, 168, 255),
        "shield": CRIMSON,
        "shield_rim": GOLD_LIGHT,
        "cape": CRIMSON,
    }


def _pose_params(anim: str, frame: int) -> dict:
    if anim == "walk":
        if frame == 0:
            return {"leg_l": 0.0, "leg_r": 0.0, "arm_f": 0.1, "arm_b": -0.1, "bob": 0.0, "lean": 0.0, "atk": 0.0}
        if frame == 1:
            return {"leg_l": -7.5, "leg_r": 7.5, "arm_f": -0.4, "arm_b": 0.5, "bob": -3.2, "lean": 0.08, "atk": 0.0}
        if frame == 2:
            return {"leg_l": 2.0, "leg_r": -2.0, "arm_f": 0.15, "arm_b": -0.15, "bob": 1.2, "lean": 0.04, "atk": 0.0}
        return {"leg_l": 7.5, "leg_r": -7.5, "arm_f": 0.45, "arm_b": -0.4, "bob": -3.2, "lean": 0.08, "atk": 0.0}
    if anim in ("attack", "work"):
        if frame == 0:
            return {"leg_l": -4.0, "leg_r": 5.0, "arm_f": -1.3, "arm_b": -0.5, "bob": -1.5, "lean": -0.16, "atk": -0.9}
        if frame == 1:
            return {"leg_l": 6.5, "leg_r": -6.0, "arm_f": 1.15, "arm_b": 0.6, "bob": 1.0, "lean": 0.24, "atk": 1.0}
        return {"leg_l": 2.5, "leg_r": -2.5, "arm_f": 0.35, "arm_b": 0.1, "bob": 0.0, "lean": 0.06, "atk": 0.25}
    # knockback / flee
    if anim == "flee":
        if frame == 0:
            return {"leg_l": -6.0, "leg_r": 6.0, "arm_f": -1.1, "arm_b": -1.1, "bob": -5.0, "lean": -0.14, "atk": 0.0}
        return {"leg_l": 9.0, "leg_r": -9.0, "arm_f": -0.9, "arm_b": 0.8, "bob": -2.5, "lean": 0.26, "atk": 0.0}
    if frame == 0:
        return {"leg_l": -5.0, "leg_r": 3.0, "arm_f": -1.2, "arm_b": 0.9, "bob": -4.5, "lean": -0.32, "atk": -0.3}
    return {"leg_l": -9.0, "leg_r": -3.0, "arm_f": -1.4, "arm_b": 1.1, "bob": 3.0, "lean": -0.52, "atk": -0.4}


def _draw_weapon_and_shield(
    draw: ImageDraw.ImageDraw,
    role: str,
    pal: dict,
    hx: float,
    hy: float,
    ohx: float,
    ohy: float,
    atk: float,
    ss: int,
    scale: float = 1.0,
) -> None:
    ink = max(3, int(round(4 * scale)))
    sc = ss * scale
    if role == "hero":
        # Royal greatsword + ornate shield
        ang = -0.75 + atk * 1.15
        tip = (hx + math.cos(ang) * 26 * sc, hy + math.sin(ang) * 26 * sc)
        draw.line([(hx, hy), tip], fill=INK, width=int(5.5 * sc))
        draw.line([(hx, hy), tip], fill=pal["blade"], width=int(3.2 * sc))
        perp = (-math.sin(ang) * 5 * sc, math.cos(ang) * 5 * sc)
        draw.line([(hx - perp[0], hy - perp[1]), (hx + perp[0], hy + perp[1])], fill=GOLD_LIGHT, width=int(2.6 * sc))
        # Shield on off-hand
        draw.ellipse([ohx - 6.5 * sc, ohy - 7.5 * sc, ohx + 6.5 * sc, ohy + 7.5 * sc], fill=pal["shield"], outline=INK, width=ink)
        draw.ellipse([ohx - 4 * sc, ohy - 5 * sc, ohx + 4 * sc, ohy + 5 * sc], outline=pal["shield_rim"], width=max(2, ink - 1))
    elif role == "swordsman":
        ang = -0.65 + atk * 1.1
        tip = (hx + math.cos(ang) * 19 * sc, hy + math.sin(ang) * 19 * sc)
        draw.line([(hx, hy), tip], fill=INK, width=int(4.5 * sc))
        draw.line([(hx, hy), tip], fill=pal["blade"], width=int(2.4 * sc))
        draw.ellipse([ohx - 5 * sc, ohy - 5.5 * sc, ohx + 5 * sc, ohy + 5.5 * sc], fill=pal["shield"], outline=INK, width=ink)
    elif role == "knight":
        ang = -0.7 + atk * 1.15
        tip = (hx + math.cos(ang) * 21 * sc, hy + math.sin(ang) * 21 * sc)
        draw.line([(hx, hy), tip], fill=INK, width=int(5.0 * sc))
        draw.line([(hx, hy), tip], fill=pal["blade"], width=int(2.8 * sc))
        # Kite shield
        pts = [(ohx - 5 * sc, ohy - 6 * sc), (ohx + 6 * sc, ohy - 6 * sc), (ohx + 5 * sc, ohy + 3 * sc), (ohx, ohy + 9 * sc), (ohx - 5 * sc, ohy + 3 * sc)]
        draw_bevel_poly(draw, pts, pal["shield"], ink_w=ink)
    elif role == "spearman":
        ang = -0.22 + atk * 0.45
        butt = (hx - math.cos(ang) * 10 * sc, hy - math.sin(ang) * 10 * sc)
        tip = (hx + math.cos(ang) * 26 * sc, hy + math.sin(ang) * 26 * sc)
        draw.line([butt, tip], fill=INK, width=int(3.8 * sc))
        draw.line([butt, tip], fill=WOOD, width=int(2.0 * sc))
        head = (tip[0] + math.cos(ang) * 6 * sc, tip[1] + math.sin(ang) * 6 * sc)
        draw.line([tip, head], fill=pal["blade"], width=int(3.2 * sc))
    elif role == "spartan":
        ang = -0.25 + atk * 0.45
        butt = (hx - math.cos(ang) * 8 * sc, hy - math.sin(ang) * 8 * sc)
        tip = (hx + math.cos(ang) * 24 * sc, hy + math.sin(ang) * 24 * sc)
        draw.line([butt, tip], fill=INK, width=int(4.0 * sc))
        draw.line([butt, tip], fill=BRONZE, width=int(2.1 * sc))
        # Large bronze hoplon shield
        draw.ellipse([ohx - 8.5 * sc, ohy - 9 * sc, ohx + 8.5 * sc, ohy + 9 * sc], fill=pal["shield"], outline=INK, width=ink)
        draw.ellipse([ohx - 5.5 * sc, ohy - 6 * sc, ohx + 5.5 * sc, ohy + 6 * sc], outline=GOLD_LIGHT, width=max(2, ink))
    elif role == "archer":
        pull = -4.0 * sc if atk < -0.2 else (2.0 * sc if atk > 0.3 else 0.0)
        bx, by = hx + 3 * sc, hy - 2 * sc
        draw.arc([bx - 6 * sc, by - 11 * sc, bx + 6 * sc, by + 11 * sc], start=-90, end=90, fill=INK, width=int(3.8 * sc))
        draw.arc([bx - 5 * sc, by - 10 * sc, bx + 5 * sc, by + 10 * sc], start=-90, end=90, fill=WOOD, width=int(2.2 * sc))
        draw.line([(bx + 1 * sc, by - 10 * sc), (bx - 2 * sc + pull, by), (bx + 1 * sc, by + 10 * sc)], fill=(230, 224, 210, 255), width=max(2, int(1.5 * sc)))
        if atk <= 0.35:
            draw.line([(bx - 2 * sc + pull, by), (bx + 11 * sc, by)], fill=pal["blade"], width=max(2, int(1.8 * sc)))
    elif role == "crossbowman":
        cx, cy = hx + 4 * sc, hy - 1 * sc
        draw.line([(cx - 4 * sc, cy), (cx + 12 * sc, cy)], fill=INK, width=int(4.2 * sc))
        draw.line([(cx - 4 * sc, cy), (cx + 12 * sc, cy)], fill=WOOD, width=int(2.4 * sc))
        draw.line([(cx + 9 * sc, cy - 6 * sc), (cx + 9 * sc, cy + 6 * sc)], fill=STEEL_LIGHT, width=int(2.4 * sc))


def _render_infantry(role: str, tier: int, anim: str, frame: int) -> dict:
    w, h = 64, 64
    scale = 1.12 if role == "hero" else 1.0
    img, draw, ss = new_ss_canvas(w, h, 4)
    pal = _tier_palette(tier)
    p = _pose_params(anim, frame)
    sc = ss * scale
    cx = w * ss * 0.5
    gy = 57 * ss

    draw_shadow_ellipse(draw, cx, gy + 2 * ss, 13 * sc, 5 * sc)
    bob = p["bob"] * sc
    lean = p["lean"]

    # Cape behind hero / tier3
    if pal["cape"] or role == "hero":
        cape_col = CRIMSON if role == "hero" else pal["cape"]
        if cape_col:
            c_pts = [
                (cx - 5 * sc, gy - 26 * sc + bob),
                (cx + 3 * sc, gy - 26 * sc + bob),
                (cx - 8 * sc - lean * 12 * sc, gy - 5 * sc),
                (cx - 14 * sc - lean * 14 * sc, gy - 8 * sc),
            ]
            draw_bevel_poly(draw, c_pts, cape_col, ink_w=3)

    # Legs
    hip_y = gy - 14 * sc + bob * 0.6
    draw_capsule_limb(draw, (cx - 4 * sc, hip_y), (cx - 4 * sc + p["leg_l"] * sc, gy), 4.6 * sc, STEEL_DARK if tier >= 2 else LEATHER_DARK, 3)
    draw_capsule_limb(draw, (cx + 4 * sc, hip_y), (cx + 4 * sc + p["leg_r"] * sc, gy), 4.6 * sc, STEEL_DARK if tier >= 2 else LEATHER_DARK, 3)

    # Torso
    tx = cx + lean * 8 * sc
    ty = gy - 23 * sc + bob
    torso_pts = [
        (tx - 8 * sc, ty - 7 * sc),
        (tx + 8 * sc, ty - 7 * sc),
        (tx + 7 * sc, ty + 9 * sc),
        (tx - 7 * sc, ty + 9 * sc),
    ]
    draw_bevel_poly(draw, torso_pts, pal["armor"], ink_w=4)
    # Chest trim / pauldrons
    if tier >= 2 or role in ("hero", "knight", "spartan"):
        draw.ellipse([tx - 10 * sc, ty - 8 * sc, tx - 4 * sc, ty - 2 * sc], fill=pal["armor_hi"], outline=INK, width=3)
        draw.ellipse([tx + 4 * sc, ty - 8 * sc, tx + 10 * sc, ty - 2 * sc], fill=pal["armor_hi"], outline=INK, width=3)

    # Back arm + shield hand
    sh_b = (tx - 7 * sc, ty - 3 * sc)
    ohx = sh_b[0] - 4 * sc + p["arm_b"] * 6 * sc
    ohy = sh_b[1] + 6 * sc
    draw_capsule_limb(draw, sh_b, (ohx, ohy), 3.8 * sc, pal["armor_hi"], 3)

    # Head & Helmet
    hx = tx + lean * 4 * sc
    hy = ty - 13 * sc
    draw.ellipse([hx - 6.5 * sc, hy - 6.5 * sc, hx + 6.5 * sc, hy + 6.5 * sc], fill=SKIN, outline=INK, width=4)
    if role == "hero":
        # Golden crown / wing helm
        crown = [(hx - 6.5 * sc, hy - 2 * sc), (hx - 6 * sc, hy - 9 * sc), (hx - 2 * sc, hy - 5.5 * sc), (hx, hy - 10.5 * sc), (hx + 2 * sc, hy - 5.5 * sc), (hx + 6 * sc, hy - 9 * sc), (hx + 6.5 * sc, hy - 2 * sc)]
        draw_bevel_poly(draw, crown, GOLD_LIGHT, ink_w=3)
    elif role == "spartan":
        draw.chord([hx - 7 * sc, hy - 8 * sc, hx + 7 * sc, hy + 4 * sc], 180, 360, fill=BRONZE, outline=INK, width=3)
        # Crimson plume crest
        draw.chord([hx - 9 * sc, hy - 15 * sc, hx + 8 * sc, hy - 4 * sc], 180, 355, fill=CRIMSON, outline=INK, width=3)
    elif role == "archer":
        draw.chord([hx - 7 * sc, hy - 8 * sc, hx + 7 * sc, hy + 3 * sc], 175, 365, fill=EMERALD, outline=INK, width=3)
    else:
        draw.chord([hx - 7 * sc, hy - 8 * sc, hx + 7 * sc, hy + 3 * sc], 175, 365, fill=pal["helm"], outline=INK, width=3)
        if tier >= 2:
            draw.polygon([(hx - 2 * sc, hy - 8 * sc), (hx, hy - 13 * sc), (hx + 3 * sc, hy - 8 * sc)], fill=CRIMSON, outline=INK, width=2)

    # Eyes
    draw.ellipse([hx + 1.5 * sc, hy - 1.5 * sc, hx + 3.5 * sc, hy + 0.8 * sc], fill=INK)

    # Front arm + weapon
    sh_f = (tx + 7 * sc, ty - 3 * sc)
    whx = sh_f[0] + 6 * sc + p["atk"] * 6 * sc
    why = sh_f[1] + 5 * sc - abs(p["atk"]) * 3 * sc
    draw_capsule_limb(draw, sh_f, (whx, why), 4.0 * sc, pal["armor_hi"], 3)
    _draw_weapon_and_shield(draw, role, pal, whx, why, ohx, ohy, p["atk"], ss, scale)

    out = finish_ss(img, w, h)
    out = apply_organic_grain(out, f"{role}_{tier}_{anim}_{frame}", 0.06)
    return {
        "image": out,
        "srcW": w,
        "srcH": h,
        "pivotX": w // 2,
        "pivotY": 57,
        "kind": "animation",
        "sequence": f"units_player/{role}/tier{tier}_{anim}",
        "frameCount": 4 if anim == "walk" else (3 if anim == "attack" else 2),
        "usage": "active",
    }


def _render_cavalry(role: str, tier: int, anim: str, frame: int) -> dict:
    w, h = 96, 64
    img, draw, ss = new_ss_canvas(w, h, 4)
    pal = _tier_palette(tier)
    p = _pose_params(anim, frame)
    heavy = role == "heavy_cavalry"
    cx = w * ss * 0.48
    gy = 57 * ss
    bob = p["bob"] * ss

    draw_shadow_ellipse(draw, cx, gy + 2 * ss, 26 * ss, 7 * ss)
    horse_col = HORSE_WHITE if (heavy and tier == 3) else (HORSE_DARK if heavy else HORSE_BROWN)

    # Horse 4 legs
    stride = p["leg_l"] * ss * 1.1
    draw_capsule_limb(draw, (cx - 14 * ss, gy - 16 * ss + bob), (cx - 16 * ss - stride, gy), 4.5 * ss, shade(horse_col, 0.8), 3)
    draw_capsule_limb(draw, (cx + 12 * ss, gy - 16 * ss + bob), (cx + 14 * ss + stride, gy), 4.5 * ss, shade(horse_col, 0.8), 3)
    draw_capsule_limb(draw, (cx - 10 * ss, gy - 15 * ss + bob), (cx - 10 * ss + stride * 0.8, gy), 4.8 * ss, horse_col, 3)
    draw_capsule_limb(draw, (cx + 15 * ss, gy - 15 * ss + bob), (cx + 16 * ss - stride * 0.8, gy), 4.8 * ss, horse_col, 3)

    # Horse barrel & barding
    draw.rounded_rectangle([cx - 20 * ss, gy - 27 * ss + bob, cx + 20 * ss, gy - 13 * ss + bob], radius=7 * ss, fill=horse_col, outline=INK, width=4)
    if heavy or tier >= 2:
        # Armored caparison cloth
        cap_pts = [(cx - 18 * ss, gy - 26 * ss + bob), (cx + 18 * ss, gy - 26 * ss + bob), (cx + 16 * ss, gy - 14 * ss + bob), (cx - 16 * ss, gy - 14 * ss + bob)]
        draw_bevel_poly(draw, cap_pts, CRIMSON if tier == 3 else (CLOTH_BLUE if heavy else pal["armor"]), ink_w=3)
    # Horse neck & head
    neck_pts = [(cx + 14 * ss, gy - 23 * ss + bob), (cx + 22 * ss, gy - 37 * ss + bob), (cx + 30 * ss, gy - 33 * ss + bob), (cx + 24 * ss, gy - 26 * ss + bob), (cx + 18 * ss, gy - 18 * ss + bob)]
    draw_bevel_poly(draw, neck_pts, horse_col, ink_w=4)
    if heavy:
        draw_bevel_poly(draw, [(cx + 22 * ss, gy - 37 * ss + bob), (cx + 31 * ss, gy - 33 * ss + bob), (cx + 25 * ss, gy - 30 * ss + bob)], pal["helm"], ink_w=3)

    # Rider on saddle
    rx = cx - 2 * ss + p["lean"] * 6 * ss
    ry = gy - 32 * ss + bob
    draw_bevel_poly(draw, [(rx - 7 * ss, ry - 8 * ss), (rx + 7 * ss, ry - 8 * ss), (rx + 6 * ss, ry + 7 * ss), (rx - 6 * ss, ry + 7 * ss)], pal["armor"], ink_w=4)
    draw_capsule_limb(draw, (rx, ry + 5 * ss), (rx - 2 * ss, ry + 14 * ss), 4.5 * ss, STEEL_DARK, 3)
    # Rider head & plumed helm
    draw.ellipse([rx - 5.5 * ss, ry - 19 * ss, rx + 5.5 * ss, ry - 8 * ss], fill=SKIN, outline=INK, width=3)
    draw.chord([rx - 6 * ss, ry - 20 * ss, rx + 6 * ss, ry - 10 * ss], 175, 365, fill=pal["helm"], outline=INK, width=3)
    if heavy or tier >= 2:
        draw.polygon([(rx - 2 * ss, ry - 20 * ss), (rx, ry - 26 * ss), (rx + 4 * ss, ry - 20 * ss)], fill=CRIMSON, outline=INK, width=2)
    # Lance / Sabre
    hx = rx + 8 * ss + p["atk"] * 7 * ss
    hy = ry - 2 * ss
    draw_capsule_limb(draw, (rx + 5 * ss, ry - 4 * ss), (hx, hy), 3.8 * ss, pal["armor_hi"], 3)
    if heavy:
        ang = -0.15 + p["atk"] * 0.35
        tip = (hx + math.cos(ang) * 32 * ss, hy + math.sin(ang) * 32 * ss)
        draw.line([(hx - 12 * ss, hy + 2 * ss), tip], fill=INK, width=int(4.2 * ss))
        draw.line([(hx - 12 * ss, hy + 2 * ss), tip], fill=pal["trim"], width=int(2.4 * ss))
    else:
        ang = -0.75 + p["atk"] * 1.15
        tip = (hx + math.cos(ang) * 20 * ss, hy + math.sin(ang) * 20 * ss)
        draw.line([(hx, hy), tip], fill=INK, width=int(4.0 * ss))
        draw.line([(hx, hy), tip], fill=pal["blade"], width=int(2.2 * ss))

    out = finish_ss(img, w, h)
    out = apply_organic_grain(out, f"{role}_{tier}_{anim}_{frame}", 0.06)
    return {
        "image": out,
        "srcW": w,
        "srcH": h,
        "pivotX": w // 2,
        "pivotY": 57,
        "kind": "animation",
        "sequence": f"units_player/{role}/tier{tier}_{anim}",
        "frameCount": 4 if anim == "walk" else (3 if anim == "attack" else 2),
        "usage": "active",
    }


def _render_civilian(role: str, anim: str, frame: int) -> dict:
    w, h = 48, 64
    img, draw, ss = new_ss_canvas(w, h, 4)
    p = _pose_params(anim, frame)
    cx = w * ss * 0.5
    gy = 57 * ss
    bob = p["bob"] * ss

    tunic_map = {
        "chief": (152, 54, 152, 255),
        "builder": (176, 122, 68, 255),
        "farmer": (96, 148, 72, 255),
        "fisherman": (66, 132, 176, 255),
        "gold_miner": (196, 152, 54, 255),
    }
    tunic = tunic_map[role]
    draw_shadow_ellipse(draw, cx, gy + 2 * ss, 11 * ss, 4.5 * ss)

    # Legs
    draw_capsule_limb(draw, (cx - 3.5 * ss, gy - 14 * ss + bob * 0.5), (cx - 3.5 * ss + p["leg_l"] * ss, gy), 4 * ss, LEATHER_DARK, 3)
    draw_capsule_limb(draw, (cx + 3.5 * ss, gy - 14 * ss + bob * 0.5), (cx + 3.5 * ss + p["leg_r"] * ss, gy), 4 * ss, LEATHER_DARK, 3)

    # Torso
    tx = cx + p["lean"] * 7 * ss
    ty = gy - 23 * sc_mul(ss) + bob
    draw_bevel_poly(draw, [(tx - 7 * ss, ty - 7 * ss), (tx + 7 * ss, ty - 7 * ss), (tx + 6 * ss, ty + 9 * ss), (tx - 6 * ss, ty + 9 * ss)], tunic, ink_w=4)

    # Head & role hat
    hx, hy = tx, ty - 13 * ss
    draw.ellipse([hx - 6 * ss, hy - 6 * ss, hx + 6 * ss, hy + 6 * ss], fill=SKIN, outline=INK, width=4)
    if role == "chief":
        draw_bevel_poly(draw, [(hx - 6 * ss, hy - 3 * ss), (hx - 5 * ss, hy - 9 * ss), (hx, hy - 11 * ss), (hx + 5 * ss, hy - 9 * ss), (hx + 6 * ss, hy - 3 * ss)], GOLD_LIGHT, ink_w=3)
    elif role == "builder":
        draw_bevel_poly(draw, [(hx - 7 * ss, hy - 3 * ss), (hx + 7 * ss, hy - 3 * ss), (hx + 5 * ss, hy - 8 * ss), (hx - 5 * ss, hy - 8 * ss)], LEATHER, ink_w=3)
    elif role == "farmer":
        # Straw hat
        draw.ellipse([hx - 9 * ss, hy - 6 * ss, hx + 9 * ss, hy - 2 * ss], fill=(224, 192, 108, 255), outline=INK, width=3)
        draw.chord([hx - 5 * ss, hy - 10 * ss, hx + 5 * ss, hy - 3 * ss], 180, 360, fill=(214, 180, 96, 255), outline=INK, width=3)
    elif role == "fisherman":
        draw.chord([hx - 7 * ss, hy - 8 * ss, hx + 7 * ss, hy - 1 * ss], 180, 360, fill=CLOTH_BLUE, outline=INK, width=3)
    else:
        # Miner helmet + lantern gem
        draw.chord([hx - 6.5 * ss, hy - 8.5 * ss, hx + 6.5 * ss, hy - 1 * ss], 180, 360, fill=STEEL_DARK, outline=INK, width=3)
        draw.ellipse([hx + 1 * ss, hy - 7 * ss, hx + 4.5 * ss, hy - 3.5 * ss], fill=GOLD_LIGHT, outline=INK, width=2)

    draw.ellipse([hx + 1.5 * ss, hy - 1 * ss, hx + 3.2 * ss, hy + 1 * ss], fill=INK)

    # Tool hand
    wx = tx + 7 * ss + p["atk"] * 5 * ss
    wy = ty + 3 * ss - abs(p["atk"]) * 3 * ss
    draw_capsule_limb(draw, (tx + 6 * ss, ty - 3 * ss), (wx, wy), 3.6 * ss, shade(tunic, 1.15), 3)
    ang = -0.6 + p["atk"] * 1.1
    if role == "builder":
        head_x, head_y = wx + math.cos(ang) * 11 * ss, wy + math.sin(ang) * 11 * ss
        draw.line([(wx, wy), (head_x, head_y)], fill=WOOD, width=int(2.6 * ss))
        draw.rectangle([head_x - 3.5 * ss, head_y - 2 * ss, head_x + 3.5 * ss, head_y + 2 * ss], fill=STEEL_LIGHT, outline=INK, width=2)
    elif role == "farmer":
        head_x, head_y = wx + math.cos(ang) * 13 * ss, wy + math.sin(ang) * 13 * ss
        draw.line([(wx, wy), (head_x, head_y)], fill=WOOD, width=int(2.4 * ss))
        draw.arc([head_x - 3 * ss, head_y - 5 * ss, head_x + 6 * ss, head_y + 3 * ss], 210, 30, fill=STEEL_LIGHT, width=int(2.5 * ss))
    elif role == "fisherman":
        tip_x, tip_y = wx + math.cos(ang) * 16 * ss, wy + math.sin(ang) * 16 * ss
        draw.line([(wx, wy), (tip_x, tip_y)], fill=WOOD, width=int(2.0 * ss))
    elif role == "gold_miner":
        head_x, head_y = wx + math.cos(ang) * 12 * ss, wy + math.sin(ang) * 12 * ss
        draw.line([(wx, wy), (head_x, head_y)], fill=WOOD, width=int(2.5 * ss))
        draw.line([(head_x - 4 * ss, head_y - 2 * ss), (head_x + 4 * ss, head_y + 2 * ss)], fill=STEEL_LIGHT, width=int(3.0 * ss))
    else:
        # Chief scroll / scepter
        draw.line([(wx, wy), (wx + 3 * ss, wy - 10 * ss)], fill=GOLD_LIGHT, width=int(2.8 * ss))

    out = finish_ss(img, w, h)
    out = apply_organic_grain(out, f"civ_{role}_{anim}_{frame}", 0.06)
    return {
        "image": out,
        "srcW": w,
        "srcH": h,
        "pivotX": w // 2,
        "pivotY": 57,
        "kind": "animation",
        "sequence": f"units_civilian/{role}/{anim}",
        "frameCount": 4 if anim == "walk" else (3 if anim == "work" else 2),
        "usage": "active",
    }


def sc_mul(ss: int) -> int:
    return ss


def _render_monster(role: str, anim: str, frame: int) -> dict:
    size_map = {
        "goblin_raider": (64, 64, 0.85, GOBLIN_GREEN),
        "goblin_slinger": (64, 64, 0.82, (112, 168, 86, 255)),
        "dire_wolf": (96, 64, 1.0, WOLF_FUR),
        "orc_brute": (80, 80, 1.18, ORC_GREEN),
        "siege_troll": (128, 128, 1.75, TROLL_GREY),
        "armored_siege_troll": (128, 128, 1.80, (108, 118, 134, 255)),
        "flame_siege_troll": (128, 128, 1.80, (134, 72, 58, 255)),
        "siege_titan": (160, 160, 2.25, TITAN_OBS),
    }
    w, h, scale, skin = size_map[role]
    img, draw, ss = new_ss_canvas(w, h, 4)
    p = _pose_params(anim, frame)
    cx = w * ss * 0.5
    gy = (h - 7) * ss
    sc = ss * scale
    bob = p["bob"] * sc

    draw_shadow_ellipse(draw, cx, gy + 2 * ss, 15 * sc, 6 * sc)

    if role == "dire_wolf":
        stride = p["leg_l"] * ss * 1.1
        draw_capsule_limb(draw, (cx - 12 * ss, gy - 12 * ss + bob), (cx - 14 * ss - stride, gy), 3.8 * ss, shade(skin, 0.78), 3)
        draw_capsule_limb(draw, (cx + 12 * ss, gy - 12 * ss + bob), (cx + 14 * ss + stride, gy), 3.8 * ss, shade(skin, 0.78), 3)
        draw_capsule_limb(draw, (cx - 8 * ss, gy - 12 * ss + bob), (cx - 8 * ss + stride * 0.8, gy), 4.0 * ss, skin, 3)
        draw_capsule_limb(draw, (cx + 15 * ss, gy - 12 * ss + bob), (cx + 16 * ss - stride * 0.8, gy), 4.0 * ss, skin, 3)
        # Body + bristled ruff + snout
        draw.rounded_rectangle([cx - 18 * ss, gy - 22 * ss + bob, cx + 16 * ss, gy - 11 * ss + bob], radius=6 * ss, fill=skin, outline=INK, width=4)
        draw_bevel_poly(draw, [(cx - 18 * ss, gy - 18 * ss + bob), (cx - 28 * ss, gy - 24 * ss + bob), (cx - 22 * ss, gy - 14 * ss + bob)], shade(skin, 0.85), ink_w=3)
        head_x = cx + 17 * ss + p["atk"] * 6 * ss
        head_y = gy - 22 * ss + bob
        draw_bevel_poly(draw, [(head_x - 5 * ss, head_y - 7 * ss), (head_x + 9 * ss, head_y - 3 * ss), (head_x + 12 * ss, head_y + 3 * ss), (head_x - 3 * ss, head_y + 5 * ss)], shade(skin, 1.12), ink_w=4)
        # Ears + glowing amber eye
        draw.polygon([(head_x - 3 * ss, head_y - 6 * ss), (head_x - 1 * ss, head_y - 13 * ss), (head_x + 2 * ss, head_y - 6 * ss)], fill=skin, outline=INK, width=3)
        draw.ellipse([head_x + 2 * ss, head_y - 2 * ss, head_x + 5 * ss, head_y + 1 * ss], fill=(246, 178, 42, 255))
    else:
        # Bipedal monster/boss
        lean = p["lean"]
        hip_y = gy - 14 * sc + bob * 0.5
        draw_capsule_limb(draw, (cx - 4.5 * sc, hip_y), (cx - 4.5 * sc + p["leg_l"] * sc, gy), 5.0 * sc, shade(skin, 0.8), 3)
        draw_capsule_limb(draw, (cx + 4.5 * sc, hip_y), (cx + 4.5 * sc + p["leg_r"] * sc, gy), 5.0 * sc, shade(skin, 0.8), 3)
        tx = cx + lean * 7 * sc
        ty = gy - 23 * sc + bob
        chest_w = 10.5 if "troll" in role or "titan" in role or role == "orc_brute" else 7.5
        draw_bevel_poly(draw, [(tx - chest_w * sc, ty - 9 * sc), (tx + chest_w * sc, ty - 9 * sc), (tx + 8 * sc, ty + 9 * sc), (tx - 8 * sc, ty + 9 * sc)], skin, ink_w=4)
        # Armor plates for bosses / brute
        if role == "armored_siege_troll":
            draw_bevel_poly(draw, [(tx - 11 * sc, ty - 10 * sc), (tx + 11 * sc, ty - 10 * sc), (tx + 9 * sc, ty + 2 * sc), (tx - 9 * sc, ty + 2 * sc)], STEEL_LIGHT, ink_w=4)
        elif role == "flame_siege_troll":
            # Glowing molten shoulder fissures
            draw.ellipse([tx - 12 * sc, ty - 11 * sc, tx - 5 * sc, ty - 4 * sc], fill=FLAME_ORANGE, outline=INK, width=3)
            draw.ellipse([tx + 5 * sc, ty - 11 * sc, tx + 12 * sc, ty - 4 * sc], fill=FLAME_ORANGE, outline=INK, width=3)
            draw.ellipse([tx - 3 * sc, ty - 4 * sc, tx + 3 * sc, ty + 2 * sc], fill=FLAME_YELLOW)
        elif role == "siege_titan":
            draw_bevel_poly(draw, [(tx - 12 * sc, ty - 11 * sc), (tx + 12 * sc, ty - 11 * sc), (tx + 9 * sc, ty + 4 * sc), (tx - 9 * sc, ty + 4 * sc)], GOLD_MID, ink_w=4)
            # Shoulder runes
            draw.ellipse([tx - 13 * sc, ty - 11 * sc, tx - 6 * sc, ty - 4 * sc], fill=CRIMSON, outline=GOLD_LIGHT, width=3)
            draw.ellipse([tx + 6 * sc, ty - 11 * sc, tx + 13 * sc, ty - 4 * sc], fill=CRIMSON, outline=GOLD_LIGHT, width=3)

        # Head + tusks / horns
        hx, hy = tx + lean * 4 * sc, ty - 14 * sc
        draw.ellipse([hx - 6.5 * sc, hy - 6.5 * sc, hx + 6.5 * sc, hy + 6.5 * sc], fill=skin, outline=INK, width=4)
        if "goblin" in role:
            # Pointed goblin ears
            draw.polygon([(hx - 5 * sc, hy - 1 * sc), (hx - 12 * sc, hy - 6 * sc), (hx - 5 * sc, hy + 2 * sc)], fill=skin, outline=INK, width=3)
            draw.polygon([(hx + 5 * sc, hy - 1 * sc), (hx + 12 * sc, hy - 6 * sc), (hx + 5 * sc, hy + 2 * sc)], fill=skin, outline=INK, width=3)
        elif "troll" in role or role == "siege_titan":
            # Horns + jaw tusks
            horn_col = GOLD_LIGHT if role == "siege_titan" else (232, 224, 198, 255)
            draw.polygon([(hx - 4 * sc, hy - 5 * sc), (hx - 9 * sc, hy - 13 * sc), (hx - 1 * sc, hy - 6 * sc)], fill=horn_col, outline=INK, width=3)
            draw.polygon([(hx + 4 * sc, hy - 5 * sc), (hx + 9 * sc, hy - 13 * sc), (hx + 1 * sc, hy - 6 * sc)], fill=horn_col, outline=INK, width=3)
            draw.polygon([(hx + 1 * sc, hy + 5 * sc), (hx + 3 * sc, hy + 1 * sc), (hx + 4.5 * sc, hy + 5 * sc)], fill=(240, 234, 214, 255), outline=INK, width=2)
        eye_col = FLAME_YELLOW if "flame" in role or role == "siege_titan" else CRIMSON
        draw.ellipse([hx + 1.5 * sc, hy - 2 * sc, hx + 4 * sc, hy + 0.5 * sc], fill=eye_col)

        # Weapon arm (club/cleaver/sling)
        wx = tx + 8 * sc + p["atk"] * 6 * sc
        wy = ty + 4 * sc - abs(p["atk"]) * 3 * sc
        draw_capsule_limb(draw, (tx + 7 * sc, ty - 4 * sc), (wx, wy), 4.5 * sc, skin, 3)
        ang = -0.6 + p["atk"] * 1.15
        tip_x, tip_y = wx + math.cos(ang) * 18 * sc, wy + math.sin(ang) * 18 * sc
        if role == "goblin_slinger":
            draw.line([(wx, wy), (tip_x, tip_y)], fill=LEATHER, width=int(2.4 * sc))
            draw.ellipse([tip_x - 3 * sc, tip_y - 3 * sc, tip_x + 3 * sc, tip_y + 3 * sc], fill=STEEL_DARK, outline=INK, width=2)
        else:
            # Heavy club / hammer / magma mace
            wcol = FLAME_ORANGE if role == "flame_siege_troll" else (GOLD_MID if role == "siege_titan" else WOOD)
            draw.line([(wx, wy), (tip_x, tip_y)], fill=INK, width=int(5.2 * sc))
            draw.line([(wx, wy), (tip_x, tip_y)], fill=wcol, width=int(3.2 * sc))
            draw.ellipse([tip_x - 4.5 * sc, tip_y - 4.5 * sc, tip_x + 4.5 * sc, tip_y + 4.5 * sc], fill=STEEL_DARK if "troll" in role else wcol, outline=INK, width=3)

    out = finish_ss(img, w, h)
    out = apply_organic_grain(out, f"mon_{role}_{anim}_{frame}", 0.07)
    return {
        "image": out,
        "srcW": w,
        "srcH": h,
        "pivotX": w // 2,
        "pivotY": h - 7,
        "kind": "animation",
        "sequence": f"units_monsters/{role}/{anim}",
        "frameCount": 4 if anim == "walk" else (3 if anim == "attack" else 2),
        "usage": "active",
    }


def gen_characters() -> Dict[str, dict]:
    out: Dict[str, dict] = {}
    infantry = ["hero", "swordsman", "knight", "spearman", "spartan", "archer", "crossbowman"]
    cavalry = ["light_cavalry", "heavy_cavalry"]

    for role in infantry + cavalry:
        fn = _render_cavalry if role in cavalry else _render_infantry
        for tier in (1, 2, 3):
            for anim, count in (("walk", 4), ("attack", 3), ("knockback", 2)):
                for frame in range(count):
                    key = f"units_player/{role}/tier{tier}_{anim}_{frame}"
                    out[key] = fn(role, tier, anim, frame)

    civilians = ["chief", "builder", "farmer", "fisherman", "gold_miner"]
    for role in civilians:
        for anim, count in (("walk", 4), ("work", 3), ("flee", 2)):
            for frame in range(count):
                key = f"units_civilian/{role}/{anim}_{frame}"
                out[key] = _render_civilian(role, anim, frame)

    monsters = [
        "goblin_raider",
        "goblin_slinger",
        "dire_wolf",
        "orc_brute",
        "siege_troll",
        "armored_siege_troll",
        "flame_siege_troll",
        "siege_titan",
    ]
    for role in monsters:
        for anim, count in (("walk", 4), ("attack", 3), ("knockback", 2)):
            for frame in range(count):
                key = f"units_monsters/{role}/{anim}_{frame}"
                out[key] = _render_monster(role, anim, frame)

    return out
