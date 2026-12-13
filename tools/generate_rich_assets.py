"""Deterministic offline 2D isometric asset, atlas, manifest, and contact-sheet generator for ClashDev v1.1.0."""

from __future__ import annotations

import hashlib
import json
import math
import sys
from pathlib import Path
from typing import Dict, List, Tuple

import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from tools.assets_gen.buildings import gen_buildings_and_fx, gen_terrain
from tools.assets_gen.characters import gen_characters
from tools.assets_gen.painter import premultiply_alpha, trim_and_pivot
from tools.assets_gen.ui_art import gen_ui_art

ASSETS_DIR = ROOT / "app" / "src" / "main" / "assets"
CONTACT_DIR = ROOT / "docs" / "srs" / "v1-1-0-ui-ux-and-asset-overhaul" / "contact_sheets"
SHA_FILE = ROOT / "tools" / "asset_manifest.sha256"

PADDING = 2
MAX_ATLAS_DIM = 2048
MAX_OCCUPANCY = 0.90


def _blit_extruded(sheet: Image.Image, tile: Image.Image, x: int, y: int, pad: int) -> None:
    """Pastes tile at (x, y) and extrudes its 1px border outward by pad pixels."""
    arr = np.array(tile, dtype=np.uint8)
    h, w, _ = arr.shape
    padded = np.zeros((h + 2 * pad, w + 2 * pad, 4), dtype=np.uint8)
    padded[pad : pad + h, pad : pad + w] = arr
    # Top/bottom extrusion
    padded[:pad, pad : pad + w] = arr[0:1, :]
    padded[pad + h :, pad : pad + w] = arr[h - 1 : h, :]
    # Left/right + corner extrusion
    padded[:, :pad] = padded[:, pad : pad + 1]
    padded[:, pad + w :] = padded[:, pad + w - 1 : pad + w]
    tile_pad = Image.fromarray(padded, mode="RGBA")
    sheet.paste(tile_pad, (x - pad, y - pad))


def _try_pack(trimmed: Dict[str, dict], atlas_w: int, atlas_h: int, pad: int) -> dict | None:
    items = sorted(trimmed.items(), key=lambda kv: (-kv[1]["h"], -kv[1]["w"], kv[0]))
    placements: Dict[str, Tuple[int, int]] = {}
    cur_x = pad
    cur_y = pad
    shelf_h = 0

    for key, meta in items:
        w = meta["w"]
        h = meta["h"]
        step_x = w + 2 * pad
        step_y = h + 2 * pad
        if cur_x + w + pad > atlas_w:
            cur_x = pad
            cur_y += shelf_h + pad
            shelf_h = 0
        if cur_y + h + pad > atlas_h or cur_x + w + pad > atlas_w:
            return None
        placements[key] = (cur_x, cur_y)
        cur_x += step_x
        shelf_h = max(shelf_h, h + pad)
        _ = step_y
    return placements


def pack_atlas(
    name: str,
    entries: Dict[str, dict],
    out_dir: Path,
    aliases: Dict[str, str] | None = None,
) -> Tuple[Path, Path, float, Tuple[int, int]]:
    trimmed: Dict[str, dict] = {}
    for key, entry in entries.items():
        t = trim_and_pivot(entry["image"], entry["pivotX"], entry["pivotY"])
        t["kind"] = entry.get("kind", "static")
        t["usage"] = entry.get("usage", "active")
        if "footprint" in entry:
            t["footprint"] = entry["footprint"]
        if "sequence" in entry:
            t["sequence"] = entry["sequence"]
        if "frameCount" in entry:
            t["frameCount"] = entry["frameCount"]
        trimmed[key] = t

    candidates = [
        (512, 512),
        (1024, 512),
        (1024, 1024),
        (2048, 1024),
        (2048, 2048),
    ]
    chosen_size = None
    chosen_placements = None
    chosen_occ = 0.0

    used_area = sum((m["w"] + 2 * PADDING) * (m["h"] + 2 * PADDING) for m in trimmed.values())
    for cw, ch in candidates:
        occ = used_area / float(cw * ch)
        if occ > MAX_OCCUPANCY:
            continue
        pl = _try_pack(trimmed, cw, ch, PADDING)
        if pl is not None:
            chosen_size = (cw, ch)
            chosen_placements = pl
            chosen_occ = occ
            break

    if chosen_size is None or chosen_placements is None:
        raise RuntimeError(f"Atlas {name} exceeds {MAX_ATLAS_DIM}x{MAX_ATLAS_DIM} at <= {int(MAX_OCCUPANCY*100)}% occupancy")

    aw, ah = chosen_size
    sheet = Image.new("RGBA", (aw, ah), (0, 0, 0, 0))
    sprites_json: Dict[str, dict] = {}
    for key in sorted(trimmed.keys()):
        meta = trimmed[key]
        px, py = chosen_placements[key]
        _blit_extruded(sheet, meta["image"], px, py, PADDING)
        rec = {
            "x": px,
            "y": py,
            "w": meta["w"],
            "h": meta["h"],
            "srcW": meta["srcW"],
            "srcH": meta["srcH"],
            "trimX": meta["trimX"],
            "trimY": meta["trimY"],
            "pivotX": meta["pivotX"],
            "pivotY": meta["pivotY"],
            "kind": meta["kind"],
            "usage": meta["usage"],
        }
        if "footprint" in meta:
            rec["footprint"] = meta["footprint"]
        if "sequence" in meta:
            rec["sequence"] = meta["sequence"]
        if "frameCount" in meta:
            rec["frameCount"] = meta["frameCount"]
        sprites_json[key] = rec

    premul = premultiply_alpha(sheet)
    png_path = out_dir / f"{name}.png"
    json_path = out_dir / f"{name}.json"
    out_dir.mkdir(parents=True, exist_ok=True)
    premul.save(png_path, format="PNG", optimize=True)

    manifest = {
        "version": 1,
        "atlas": {
            "file": f"{name}.png",
            "width": aw,
            "height": ah,
            "padding": PADDING,
            "premultiplied": True,
        },
        "sprites": sprites_json,
        "aliases": aliases or {},
    }
    json_path.write_text(json.dumps(manifest, indent=2, sort_keys=False) + "\n", encoding="utf-8", newline="\n")
    return png_path, json_path, chosen_occ, chosen_size


def _save_individual_pngs(entries: Dict[str, dict], base_dir: Path) -> List[Path]:
    written: List[Path] = []
    for key in sorted(entries.keys()):
        target = base_dir / f"{key}.png"
        target.parent.mkdir(parents=True, exist_ok=True)
        entries[key]["image"].save(target, format="PNG", optimize=True)
        written.append(target)
    return written


def _save_ui_manifest(ui_entries: Dict[str, dict], ui_aliases: Dict[str, str], out_path: Path) -> Path:
    sprites = {}
    for key in sorted(ui_entries.keys()):
        e = ui_entries[key]
        img = e["image"]
        sprites[key] = {
            "file": f"{key}.png",
            "x": 0,
            "y": 0,
            "w": img.width,
            "h": img.height,
            "srcW": e["srcW"],
            "srcH": e["srcH"],
            "trimX": 0,
            "trimY": 0,
            "pivotX": e["pivotX"],
            "pivotY": e["pivotY"],
            "kind": e.get("kind", "static"),
            "usage": e.get("usage", "active"),
        }
    data = {
        "version": 1,
        "sprites": sprites,
        "aliases": {k: ui_aliases[k] for k in sorted(ui_aliases.keys())},
    }
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8", newline="\n")
    return out_path


def _build_contact_sheet(title: str, items: List[Tuple[str, Image.Image]], cols: int, cell_w: int, cell_h: int, out_path: Path) -> None:
    rows = max(1, math.ceil(len(items) / cols))
    header_h = 36
    sheet = Image.new("RGBA", (cols * cell_w + 20, rows * cell_h + header_h + 20), (24, 32, 44, 255))
    draw = ImageDraw.Draw(sheet, "RGBA")
    draw.text((14, 10), title, fill=(243, 208, 120, 255))
    for idx, (label, img) in enumerate(items):
        r = idx // cols
        c = idx % cols
        x0 = 10 + c * cell_w
        y0 = header_h + 10 + r * cell_h
        draw.rectangle([x0 + 2, y0 + 2, x0 + cell_w - 4, y0 + cell_h - 4], fill=(38, 49, 66, 255), outline=(66, 82, 106, 255))
        scale = min((cell_w - 16) / max(1, img.width), (cell_h - 28) / max(1, img.height), 1.5)
        nw, nh = max(1, int(img.width * scale)), max(1, int(img.height * scale))
        thumb = img.resize((nw, nh), Image.Resampling.LANCZOS)
        px = x0 + (cell_w - nw) // 2
        py = y0 + (cell_h - 18 - nh) // 2 + 2
        sheet.paste(thumb, (px, py), thumb)
        short = label.split("/")[-1][:18]
        draw.text((x0 + 6, y0 + cell_h - 18), short, fill=(235, 224, 198, 255))
    out_path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out_path, format="PNG", optimize=True)


def main() -> None:
    terrain = gen_terrain()
    buildings_fx = gen_buildings_and_fx()
    characters = gen_characters()
    ui_entries, ui_aliases = gen_ui_art()

    world_entries: Dict[str, dict] = {}
    world_entries.update(terrain)
    world_entries.update(buildings_fx)

    all_straight: Dict[str, dict] = {}
    all_straight.update(world_entries)
    all_straight.update(characters)
    all_straight.update(ui_entries)

    written_paths = _save_individual_pngs(all_straight, ASSETS_DIR)
    ui_manifest_path = _save_ui_manifest(ui_entries, ui_aliases, ASSETS_DIR / "ui" / "ui_manifest.json")
    written_paths.append(ui_manifest_path)

    atlases_dir = ASSETS_DIR / "atlases"
    w_png, w_json, w_occ, w_sz = pack_atlas("atlas_world", world_entries, atlases_dir)
    u_png, u_json, u_occ, u_sz = pack_atlas("atlas_units", characters, atlases_dir)
    written_paths.extend([w_png, w_json, u_png, u_json])

    # SHA-256 manifest
    sha_lines: List[str] = []
    for p in sorted(set(written_paths), key=lambda x: x.relative_to(ROOT).as_posix()):
        rel = p.relative_to(ROOT).as_posix()
        digest = hashlib.sha256(p.read_bytes()).hexdigest()
        sha_lines.append(f"{digest}  {rel}")
    SHA_FILE.write_text("\n".join(sha_lines) + "\n", encoding="utf-8", newline="\n")

    # Contact sheets for §6.3 visual audit
    b_items = [
        (k, world_entries[k]["image"])
        for k in sorted(world_entries.keys())
        if k.startswith("buildings/") and ("/lv" in k or "_lv" in k or "hut" in k or "tent" in k or "ruined" in k) and "damaged" not in k and "seg" not in k
    ]
    _build_contact_sheet("Buildings Lv1-5 & Enemy Structures", b_items, 10, 128, 128, CONTACT_DIR / "buildings_lv1_to_5.png")

    u_items = [
        (k, characters[k]["image"])
        for k in sorted(characters.keys())
        if k.startswith("units_player/") and ("walk_1" in k or "attack_1" in k or "knockback_0" in k)
    ]
    _build_contact_sheet("Player Units (Tier 1-3 Walk/Attack/Knockback)", u_items, 9, 96, 86, CONTACT_DIR / "units_player_tiers.png")

    m_items = [
        (k, characters[k]["image"])
        for k in sorted(characters.keys())
        if k.startswith("units_monsters/") and ("walk_1" in k or "attack_1" in k or "knockback_0" in k)
    ]
    _build_contact_sheet("Monsters & Bosses (Walk/Attack/Knockback)", m_items, 6, 130, 130, CONTACT_DIR / "monsters_and_bosses.png")

    cp_items = [
        (k, characters[k]["image"])
        for k in sorted(characters.keys())
        if k.startswith("units_civilian/") and ("walk_1" in k or "work_1" in k or "flee_0" in k)
    ] + [
        (k, world_entries[k]["image"])
        for k in sorted(world_entries.keys())
        if k.startswith("terrain/") or k.startswith("projectiles_fx/") or k.startswith("shared_states/")
    ]
    _build_contact_sheet("Civilians, Terrain, Shared States & Projectiles/FX", cp_items, 8, 100, 96, CONTACT_DIR / "civilians_and_props.png")

    ui_items = [
        (k, ui_entries[k]["image"])
        for k in sorted(ui_entries.keys())
        if not k.startswith("ui/backgrounds/")
    ]
    _build_contact_sheet("UI Icons, Textures, Crests & Portraits", ui_items, 8, 110, 110, CONTACT_DIR / "ui_icons_crests_portraits.png")

    total_bytes = sum(p.stat().st_size for p in ASSETS_DIR.rglob("*") if p.is_file())
    print(f"Generated {len(all_straight)} straight PNGs + ui_manifest.json + 2 atlases")
    print(f"atlas_world: {w_sz[0]}x{w_sz[1]}, occupancy={w_occ:.2%}, png={w_png.stat().st_size // 1024} KB")
    print(f"atlas_units: {u_sz[0]}x{u_sz[1]}, occupancy={u_occ:.2%}, png={u_png.stat().st_size // 1024} KB")
    print(f"Total assets/ size: {total_bytes / (1024 * 1024):.2f} MB")


if __name__ == "__main__":
    main()
