# ClashDev Cloud OTA Mirror

Reference structure for the hosted `clashdev-cloud` repository (SPEC §15, §27):

```text
cloud/
├── manifest.json
├── configs/
│   ├── game_config.json
│   └── campaign_levels.json
└── asset_packs/            (optional signed .zip sprite packs)
```

## Release Workflow

1. Generate an Ed25519 keypair **outside** this repository (`~/.clashdev/ota_private.b64` must never be committed per `AGENTS.md §1.7`):
   ```bash
   python tools/sign_manifest.py keygen --out-private ~/.clashdev/ota_private.b64 --out-public ~/.clashdev/ota_public.b64
   ```
2. Update `cloud/configs/game_config.json` / `cloud/configs/campaign_levels.json` with a monotonically increasing `data_patch_version`, then rebuild `cloud/manifest.json`:
   ```bash
   python tools/sign_manifest.py build-manifest --cloud-dir cloud --app-version-code 1 --app-version-name 1.0.0 --data-patch-version 1
   ```
3. Sign the exact `manifest.json` bytes into `manifest.json.sig` and verify:
   ```bash
   python tools/sign_manifest.py sign --manifest cloud/manifest.json --private-key ~/.clashdev/ota_private.b64 --out cloud/manifest.json.sig
   python tools/sign_manifest.py verify --manifest cloud/manifest.json --sig cloud/manifest.json.sig --public-key-b64 "$(cat ~/.clashdev/ota_public.b64)"
   ```
4. Build the Android app with the matching compiled-in public key and manifest URL:
   ```bash
   ./gradlew :app:assembleGithubRelease -POTA_PUBLIC_KEY_B64="$(cat ~/.clashdev/ota_public.b64)" -POTA_MANIFEST_URL="https://raw.githubusercontent.com/<owner>/clashdev-cloud/main/manifest.json"
   ```
