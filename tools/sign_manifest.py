#!/usr/bin/env python3
"""Host-side OTA manifest builder and RFC 8032 Ed25519 signing helper (SPEC §27.2).

Private keys must never be committed to any repository (AGENTS.md §1.7).
"""

import argparse
import base64
import hashlib
import json
import secrets
import sys
from pathlib import Path

# RFC 8032 Ed25519 constants
_Q = 2**255 - 19
_L = 2**252 + 27742317777372353535851937790883648493
_D = (-121665 * pow(121666, _Q - 2, _Q)) % _Q
_I = pow(2, (_Q - 1) // 4, _Q)


def _xrecover(y: int) -> int:
    xx = (y * y - 1) * pow(_D * y * y + 1, _Q - 2, _Q) % _Q
    x = pow(xx, (_Q + 3) // 8, _Q)
    if (x * x - xx) % _Q != 0:
        x = (x * _I) % _Q
    if x % 2 != 0:
        x = _Q - x
    return x


_BY = (4 * pow(5, _Q - 2, _Q)) % _Q
_BX = _xrecover(_BY)
_B = (_BX, _BY, 1, (_BX * _BY) % _Q)
_IDENT = (0, 1, 1, 0)


def _edwards_add(p: tuple[int, int, int, int], q: tuple[int, int, int, int]) -> tuple[int, int, int, int]:
    x1, y1, z1, t1 = p
    x2, y2, z2, t2 = q
    a = ((y1 - x1) * (y2 - x2)) % _Q
    b = ((y1 + x1) * (y2 + x2)) % _Q
    c = (2 * _D * t1 * t2) % _Q
    d = (2 * z1 * z2) % _Q
    e = b - a
    f = d - c
    g = d + c
    h = b + a
    return ((e * f) % _Q, (g * h) % _Q, (f * g) % _Q, (e * h) % _Q)


def _scalarmult(p: tuple[int, int, int, int], e: int) -> tuple[int, int, int, int]:
    r = _IDENT
    while e > 0:
        if e & 1:
            r = _edwards_add(r, p)
        p = _edwards_add(p, p)
        e >>= 1
    return r


def _encodepoint(p: tuple[int, int, int, int]) -> bytes:
    x, y, z, _ = p
    zi = pow(z, _Q - 2, _Q)
    px = (x * zi) % _Q
    py = (y * zi) % _Q
    return (py | ((px & 1) << 255)).to_bytes(32, "little")


def _decodepoint(s: bytes) -> tuple[int, int, int, int] | None:
    if len(s) != 32:
        return None
    y_int = int.from_bytes(s, "little")
    sign = (y_int >> 255) & 1
    y = y_int & ((1 << 255) - 1)
    if y >= _Q:
        return None
    xx = (y * y - 1) * pow(_D * y * y + 1, _Q - 2, _Q) % _Q
    if xx == 0:
        if sign:
            return None
        return (0, y, 1, 0)
    x = pow(xx, (_Q + 3) // 8, _Q)
    if (x * x - xx) % _Q != 0:
        x = (x * _I) % _Q
    if (x * x - xx) % _Q != 0:
        return None
    if (x & 1) != sign:
        x = _Q - x
    return (x, y, 1, (x * y) % _Q)


def _clamp_scalar(h_lower: bytes) -> int:
    a = bytearray(h_lower)
    a[0] &= 248
    a[31] &= 127
    a[31] |= 64
    return int.from_bytes(bytes(a), "little")


def ed25519_public_key(seed: bytes) -> bytes:
    if len(seed) != 32:
        raise ValueError("Ed25519 private seed must be 32 bytes")
    h = hashlib.sha512(seed).digest()
    a = _clamp_scalar(h[:32])
    return _encodepoint(_scalarmult(_B, a))


def ed25519_sign(seed: bytes, message: bytes) -> bytes:
    if len(seed) != 32:
        raise ValueError("Ed25519 private seed must be 32 bytes")
    h = hashlib.sha512(seed).digest()
    a = _clamp_scalar(h[:32])
    prefix = h[32:]
    pub = _encodepoint(_scalarmult(_B, a))
    r = int.from_bytes(hashlib.sha512(prefix + message).digest(), "little") % _L
    r_bytes = _encodepoint(_scalarmult(_B, r))
    k = int.from_bytes(hashlib.sha512(r_bytes + pub + message).digest(), "little") % _L
    s = (r + k * a) % _L
    return r_bytes + s.to_bytes(32, "little")


def ed25519_verify(public_key: bytes, message: bytes, signature: bytes) -> bool:
    if len(public_key) != 32 or len(signature) != 64:
        return False
    a_pt = _decodepoint(public_key)
    r_pt = _decodepoint(signature[:32])
    if a_pt is None or r_pt is None:
        return False
    s = int.from_bytes(signature[32:], "little")
    if s >= _L:
        return False
    k = int.from_bytes(hashlib.sha512(signature[:32] + public_key + message).digest(), "little") % _L
    lhs = _scalarmult(_B, s)
    rhs = _edwards_add(r_pt, _scalarmult(a_pt, k))
    return _encodepoint(lhs) == _encodepoint(rhs)


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while chunk := f.read(8192):
            h.update(chunk)
    return h.hexdigest()


def cmd_keygen(args: argparse.Namespace) -> int:
    seed = secrets.token_bytes(32)
    pub = ed25519_public_key(seed)
    seed_b64 = base64.b64encode(seed).decode("ascii")
    pub_b64 = base64.b64encode(pub).decode("ascii")

    priv_path = Path(args.out_private)
    priv_path.parent.mkdir(parents=True, exist_ok=True)
    priv_path.write_text(seed_b64 + "\n", encoding="utf-8")

    pub_path = Path(args.out_public)
    pub_path.parent.mkdir(parents=True, exist_ok=True)
    pub_path.write_text(pub_b64 + "\n", encoding="utf-8")

    print(f"Wrote private seed to {priv_path} (KEEP SECRET - NEVER COMMIT)")
    print(f"Wrote public key to {pub_path}")
    print(f"Gradle property: -POTA_PUBLIC_KEY_B64={pub_b64}")
    return 0


def cmd_build_manifest(args: argparse.Namespace) -> int:
    cloud_dir = Path(args.cloud_dir)
    configs_dir = cloud_dir / "configs"
    data_files = []
    for name in ("game_config.json", "campaign_levels.json"):
        p = configs_dir / name
        if not p.is_file():
            print(f"Missing required config file: {p}", file=sys.stderr)
            return 1
        data_files.append({"path": f"configs/{name}", "sha256": sha256_file(p)})

    asset_packs = []
    packs_dir = cloud_dir / "asset_packs"
    if packs_dir.is_dir():
        for p in sorted(packs_dir.iterdir()):
            if p.is_file() and p.suffix.lower() == ".zip":
                asset_packs.append({"path": f"asset_packs/{p.name}", "sha256": sha256_file(p)})

    manifest: dict[str, object] = {
        "manifest_version": 1,
        "app_version_code": args.app_version_code,
        "app_version_name": args.app_version_name,
        "min_app_version_code": args.min_app_version_code,
        "schema_version": args.schema_version,
        "data_patch_version": args.data_patch_version,
        "engine_version": args.engine_version,
    }
    if args.apk_url:
        if not args.apk_sha256:
            print("--apk-sha256 is required when --apk-url is specified", file=sys.stderr)
            return 1
        manifest["apk_url"] = args.apk_url
        manifest["apk_sha256"] = args.apk_sha256.lower()
    manifest["data_files"] = data_files
    manifest["asset_packs"] = asset_packs

    out_path = Path(args.out) if args.out else (cloud_dir / "manifest.json")
    out_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {out_path}")
    return 0


def cmd_sign(args: argparse.Namespace) -> int:
    seed_b64 = Path(args.private_key).read_text(encoding="utf-8").strip()
    seed = base64.b64decode(seed_b64)
    manifest_bytes = Path(args.manifest).read_bytes()
    sig_b64 = base64.b64encode(ed25519_sign(seed, manifest_bytes)).decode("ascii")
    out_path = Path(args.out) if args.out else Path(f"{args.manifest}.sig")
    out_path.write_text(sig_b64 + "\n", encoding="utf-8")
    print(f"Wrote {out_path}")
    return 0


def cmd_verify(args: argparse.Namespace) -> int:
    pub = base64.b64decode(args.public_key_b64.strip())
    sig = base64.b64decode(Path(args.sig).read_text(encoding="utf-8").strip())
    msg = Path(args.manifest).read_bytes()
    if ed25519_verify(pub, msg, sig):
        print("Signature valid")
        return 0
    print("Signature INVALID", file=sys.stderr)
    return 1


def main() -> int:
    parser = argparse.ArgumentParser(description="ClashDev OTA manifest & Ed25519 tool")
    sub = parser.add_subparsers(dest="command", required=True)

    p_keygen = sub.add_parser("keygen", help="Generate Ed25519 keypair outside the repo")
    p_keygen.add_argument("--out-private", required=True)
    p_keygen.add_argument("--out-public", required=True)
    p_keygen.set_defaults(func=cmd_keygen)

    p_build = sub.add_parser("build-manifest", help="Hash cloud configs/packs into manifest.json")
    p_build.add_argument("--cloud-dir", default="cloud")
    p_build.add_argument("--out", default="")
    p_build.add_argument("--app-version-code", type=int, default=1)
    p_build.add_argument("--app-version-name", default="1.0.0")
    p_build.add_argument("--min-app-version-code", type=int, default=1)
    p_build.add_argument("--schema-version", type=int, default=1)
    p_build.add_argument("--data-patch-version", type=int, default=0)
    p_build.add_argument("--engine-version", type=int, default=1)
    p_build.add_argument("--apk-url", default="")
    p_build.add_argument("--apk-sha256", default="")
    p_build.set_defaults(func=cmd_build_manifest)

    p_sign = sub.add_parser("sign", help="Sign manifest.json into manifest.json.sig")
    p_sign.add_argument("--manifest", default="cloud/manifest.json")
    p_sign.add_argument("--private-key", required=True)
    p_sign.add_argument("--out", default="")
    p_sign.set_defaults(func=cmd_sign)

    p_verify = sub.add_parser("verify", help="Verify manifest.json against manifest.json.sig")
    p_verify.add_argument("--manifest", default="cloud/manifest.json")
    p_verify.add_argument("--sig", default="cloud/manifest.json.sig")
    p_verify.add_argument("--public-key-b64", required=True)
    p_verify.set_defaults(func=cmd_verify)

    args = parser.parse_args()
    return args.func(args)


if __name__ == "__main__":
    sys.exit(main())
