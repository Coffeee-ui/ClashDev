"""Shared 4x-supersampled drawing, shading, noise texture, and iso-projection primitives."""

from __future__ import annotations

import hashlib
import random
from typing import Iterable, Sequence, Tuple

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter

INK = (26, 22, 18, 255)
SHADOW_RGBA = (15, 20, 28, 86)


def rng_for(key: str) -> random.Random:
    digest = hashlib.sha256(key.encode("utf-8")).digest()
    return random.Random(int.from_bytes(digest[:8], "little"))


def clamp_u8(val: float) -> int:
    return max(0, min(255, int(round(val))))


def shade(color: Tuple[int, ...], factor: float, alpha: int | None = None) -> Tuple[int, int, int, int]:
    r = clamp_u8(color[0] * factor)
    g = clamp_u8(color[1] * factor)
    b = clamp_u8(color[2] * factor)
    a = alpha if alpha is not None else (color[3] if len(color) > 3 else 255)
    return (r, g, b, a)


def lerp_color(c1: Tuple[int, ...], c2: Tuple[int, ...], t: float) -> Tuple[int, int, int, int]:
    t = max(0.0, min(1.0, t))
    a1 = c1[3] if len(c1) > 3 else 255
    a2 = c2[3] if len(c2) > 3 else 255
    return (
        clamp_u8(c1[0] + (c2[0] - c1[0]) * t),
        clamp_u8(c1[1] + (c2[1] - c1[1]) * t),
        clamp_u8(c1[2] + (c2[2] - c1[2]) * t),
        clamp_u8(a1 + (a2 - a1) * t),
    )


def new_ss_canvas(w: int, h: int, ss: int = 4) -> Tuple[Image.Image, ImageDraw.ImageDraw, int]:
    img = Image.new("RGBA", (w * ss, h * ss), (0, 0, 0, 0))
    return img, ImageDraw.Draw(img, "RGBA"), ss


def finish_ss(img: Image.Image, target_w: int, target_h: int) -> Image.Image:
    out = img.resize((target_w, target_h), Image.Resampling.LANCZOS)
    return out


def apply_organic_grain(img: Image.Image, seed_key: str, amplitude: float = 0.08) -> Image.Image:
    """Applies subtle value noise grain only to non-transparent pixels."""
    arr = np.array(img, dtype=np.float32)
    alpha = arr[:, :, 3]
    mask = alpha > 8
    if not np.any(mask):
        return img
    h, w = alpha.shape
    rng = np.random.default_rng(int.from_bytes(hashlib.sha256(seed_key.encode()).digest()[:8], "little"))
    small = rng.normal(0.0, amplitude, size=(max(4, h // 4), max(4, w // 4))).astype(np.float32)
    noise_img = Image.fromarray(((small + 0.5).clip(0.0, 1.0) * 255).astype(np.uint8), mode="L")
    noise_full = np.asarray(noise_img.resize((w, h), Image.Resampling.BILINEAR), dtype=np.float32) / 255.0 - 0.5
    # Directional top-left highlight bias
    yy, xx = np.mgrid[0:h, 0:w]
    grad = ((0.5 - xx / max(1, w)) + (0.5 - yy / max(1, h))) * (amplitude * 0.55)
    mod = 1.0 + noise_full * (amplitude * 1.4) + grad
    for ch in range(3):
        arr[:, :, ch] = np.where(mask, np.clip(arr[:, :, ch] * mod, 0.0, 255.0), arr[:, :, ch])
    return Image.fromarray(arr.astype(np.uint8), mode="RGBA")


def iso_project_px(tx: float, ty: float, origin_x: float, origin_y: float, ss: int = 4) -> Tuple[float, float]:
    """Maps fractional tile offsets (tx, ty) to 64x32 isometric pixels scaled by ss."""
    x = origin_x + (tx - ty) * 32.0 * ss
    y = origin_y + (tx + ty) * 16.0 * ss
    return (x, y)


def draw_iso_box(
    draw: ImageDraw.ImageDraw,
    ox: float,
    oy: float,
    x0: float,
    y0: float,
    w: float,
    d: float,
    h_px: float,
    top_col: Tuple[int, ...],
    left_col: Tuple[int, ...],
    right_col: Tuple[int, ...],
    ss: int = 4,
    outline: Tuple[int, ...] = INK,
    ink_w: int = 5,
    bevel: bool = True,
) -> None:
    """Draws a crisp 2.5D extruded isometric prism with directional bevels."""
    # Base diamond corners (tile coords)
    p_top = iso_project_px(x0, y0, ox, oy, ss)
    p_right = iso_project_px(x0 + w, y0, ox, oy, ss)
    p_bot = iso_project_px(x0 + w, y0 + d, ox, oy, ss)
    p_left = iso_project_px(x0, y0 + d, ox, oy, ss)

    hz = h_px * ss
    t_top = (p_top[0], p_top[1] - hz)
    t_right = (p_right[0], p_right[1] - hz)
    t_bot = (p_bot[0], p_bot[1] - hz)
    t_left = (p_left[0], p_left[1] - hz)

    # Left-facing face (SW) & Right-facing face (SE)
    if h_px > 0:
        draw.polygon([t_left, t_bot, p_bot, p_left], fill=left_col, outline=outline, width=ink_w)
        draw.polygon([t_bot, t_right, p_right, p_bot], fill=right_col, outline=outline, width=ink_w)
        if bevel:
            draw.line([t_left, t_bot], fill=shade(left_col, 1.25), width=max(2, ink_w // 2))
            draw.line([t_bot, p_bot], fill=shade(right_col, 0.72), width=max(2, ink_w // 2))

    # Top face
    draw.polygon([t_top, t_right, t_bot, t_left], fill=top_col, outline=outline, width=ink_w)
    if bevel:
        draw.line([t_left, t_top, t_right], fill=shade(top_col, 1.22), width=max(2, ink_w // 2))


def draw_iso_pitched_roof(
    draw: ImageDraw.ImageDraw,
    ox: float,
    oy: float,
    x0: float,
    y0: float,
    w: float,
    d: float,
    base_h_px: float,
    ridge_h_px: float,
    slope_light: Tuple[int, ...],
    slope_dark: Tuple[int, ...],
    ridge_col: Tuple[int, ...],
    ss: int = 4,
    along_x: bool = True,
    ink_w: int = 5,
    shingle_rows: int = 4,
) -> None:
    """Draws a pitched medieval roof with shingle courses and trimmed eaves."""
    over = 0.08
    xa, ya = x0 - over, y0 - over
    xb, yb = x0 + w + over, y0 + d + over
    bz = base_h_px * ss
    rz = (base_h_px + ridge_h_px) * ss

    c00 = iso_project_px(xa, ya, ox, oy, ss)
    c10 = iso_project_px(xb, ya, ox, oy, ss)
    c11 = iso_project_px(xb, yb, ox, oy, ss)
    c01 = iso_project_px(xa, yb, ox, oy, ss)

    b00 = (c00[0], c00[1] - bz)
    b10 = (c10[0], c10[1] - bz)
    b11 = (c11[0], c11[1] - bz)
    b01 = (c01[0], c01[1] - bz)

    if along_x:
        ym = 0.5 * (ya + yb)
        rm0 = iso_project_px(xa, ym, ox, oy, ss)
        rm1 = iso_project_px(xb, ym, ox, oy, ss)
        r0 = (rm0[0], rm0[1] - rz)
        r1 = (rm1[0], rm1[1] - rz)
        # Back slope (NE) & front slope (SW) + gable end (SE)
        draw.polygon([b00, b10, r1, r0], fill=slope_light, outline=INK, width=ink_w)
        draw.polygon([b10, b11, r1], fill=shade(slope_dark, 0.85), outline=INK, width=ink_w)
        draw.polygon([b01, b11, r1, r0], fill=slope_dark, outline=INK, width=ink_w)
        # Shingle course lines on front slope
        for i in range(1, shingle_rows):
            t = i / shingle_rows
            pA = (b01[0] + (r0[0] - b01[0]) * t, b01[1] + (r0[1] - b01[1]) * t)
            pB = (b11[0] + (r1[0] - b11[0]) * t, b11[1] + (r1[1] - b11[1]) * t)
            draw.line([pA, pB], fill=shade(slope_dark, 0.72), width=max(2, ss - 1))
        draw.line([r0, r1], fill=ridge_col, width=ink_w + ss)
    else:
        xm = 0.5 * (xa + xb)
        rm0 = iso_project_px(xm, ya, ox, oy, ss)
        rm1 = iso_project_px(xm, yb, ox, oy, ss)
        r0 = (rm0[0], rm0[1] - rz)
        r1 = (rm1[0], rm1[1] - rz)
        draw.polygon([b00, b01, r1, r0], fill=slope_light, outline=INK, width=ink_w)
        draw.polygon([b01, b11, r1], fill=shade(slope_dark, 0.86), outline=INK, width=ink_w)
        draw.polygon([b10, b11, r1, r0], fill=slope_dark, outline=INK, width=ink_w)
        for i in range(1, shingle_rows):
            t = i / shingle_rows
            pA = (b10[0] + (r0[0] - b10[0]) * t, b10[1] + (r0[1] - b10[1]) * t)
            pB = (b11[0] + (r1[0] - b11[0]) * t, b11[1] + (r1[1] - b11[1]) * t)
            draw.line([pA, pB], fill=shade(slope_dark, 0.72), width=max(2, ss - 1))
        draw.line([r0, r1], fill=ridge_col, width=ink_w + ss)


def draw_shadow_ellipse(draw: ImageDraw.ImageDraw, cx: float, cy: float, rx: float, ry: float) -> None:
    draw.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], fill=SHADOW_RGBA)


def draw_capsule_limb(
    draw: ImageDraw.ImageDraw,
    p0: Tuple[float, float],
    p1: Tuple[float, float],
    width: float,
    fill: Tuple[int, ...],
    ink_w: int = 4,
) -> None:
    w = max(4, int(round(width)))
    draw.line([p0, p1], fill=INK, width=w + ink_w * 2)
    r_ink = (w + ink_w * 2) * 0.5
    draw.ellipse([p0[0] - r_ink, p0[1] - r_ink, p0[0] + r_ink, p0[1] + r_ink], fill=INK)
    draw.ellipse([p1[0] - r_ink, p1[1] - r_ink, p1[0] + r_ink, p1[1] + r_ink], fill=INK)

    draw.line([p0, p1], fill=fill, width=w)
    r = w * 0.5
    draw.ellipse([p0[0] - r, p0[1] - r, p0[0] + r, p0[1] + r], fill=shade(fill, 1.12))
    draw.ellipse([p1[0] - r, p1[1] - r, p1[0] + r, p1[1] + r], fill=shade(fill, 0.92))


def draw_bevel_poly(
    draw: ImageDraw.ImageDraw,
    pts: Sequence[Tuple[float, float]],
    fill: Tuple[int, ...],
    ink_w: int = 5,
    highlight_edge: bool = True,
) -> None:
    draw.polygon(list(pts), fill=fill, outline=INK, width=ink_w)
    if highlight_edge and len(pts) >= 2:
        draw.line([pts[0], pts[1]], fill=shade(fill, 1.24), width=max(2, ink_w // 2))


def trim_and_pivot(img: Image.Image, default_pivot_x: int, default_pivot_y: int) -> dict:
    """Trims transparent borders and adjusts pivot coordinates into trimmed frame."""
    bbox = img.getbbox()
    src_w, src_h = img.size
    if bbox is None:
        cropped = img.crop((0, 0, 1, 1))
        return {
            "image": cropped,
            "srcW": src_w,
            "srcH": src_h,
            "trimX": 0,
            "trimY": 0,
            "w": 1,
            "h": 1,
            "pivotX": default_pivot_x,
            "pivotY": default_pivot_y,
        }
    cropped = img.crop(bbox)
    return {
        "image": cropped,
        "srcW": src_w,
        "srcH": src_h,
        "trimX": bbox[0],
        "trimY": bbox[1],
        "w": cropped.width,
        "h": cropped.height,
        "pivotX": default_pivot_x,
        "pivotY": default_pivot_y,
    }


def premultiply_alpha(img: Image.Image) -> Image.Image:
    arr = np.array(img, dtype=np.float32)
    a = arr[:, :, 3:4] / 255.0
    arr[:, :, 0:3] = np.clip(arr[:, :, 0:3] * a, 0.0, 255.0)
    return Image.fromarray(arr.astype(np.uint8), mode="RGBA")


def overlay_scorch_and_cracks(img: Image.Image, seed_key: str, intensity: float = 1.0) -> Image.Image:
    """Adds cracks and soot marks onto an existing sprite (for damaged_lvN replacements)."""
    out = img.copy()
    arr = np.array(out, dtype=np.float32)
    alpha = arr[:, :, 3]
    rng = rng_for(seed_key)
    h, w = alpha.shape
    draw = ImageDraw.Draw(out, "RGBA")
    for _ in range(max(3, (w * h) // 1800)):
        cx = rng.randint(int(w * 0.2), int(w * 0.8))
        cy = rng.randint(int(h * 0.2), int(h * 0.85))
        if alpha[cy, cx] < 40:
            continue
        r = rng.randint(max(4, w // 14), max(8, w // 8))
        draw.ellipse([cx - r, cy - r * 0.7, cx + r, cy + r * 0.7], fill=(22, 18, 16, clamp_u8(105 * intensity)))
        pts = [(cx, cy)]
        px, py = cx, cy
        for _seg in range(4):
            px += rng.randint(-r, r)
            py += rng.randint(-r, r)
            pts.append((px, py))
        draw.line(pts, fill=(18, 14, 12, 220), width=max(1, w // 70))
    # Mask overlay to original alpha silhouette
    out_arr = np.array(out)
    out_arr[:, :, 3] = np.minimum(out_arr[:, :, 3], alpha.astype(np.uint8))
    return Image.fromarray(out_arr, mode="RGBA")
