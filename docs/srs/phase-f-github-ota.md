# SRS — Phase F: GitHub Cloud OTA Data Bundles & Dual-Flavor App Updater

## Scope

Implement the GitHub Cloud Over-The-Air (OTA) signed manifest verifier (`ManifestVerifier`), atomic cold-start config/asset bundle downloader and zip-slip-safe extractor (`BundleInstaller`), `ConfigRepository` cold-boot fallback cascade (`dlc_cache/current/` -> bundled `assets/`), dual-flavor `ApkInstaller` (`github` `FileProvider` + `REQUEST_INSTALL_PACKAGES` vs. `play` `market://` intent without `REQUEST_INSTALL_PACKAGES`), `UpdateManager` background manifest check & manual trigger, `UpdateDialog` + `SettingsDialog` `"Check for updates now"` UI, `cloud/` reference bundle mirror, and host-side Ed25519 manifest signing tool (`tools/sign_manifest.py`).

### Explicitly Out of Scope

* SoundPool/MediaPlayer audio playback, accessibility refinements, and remaining Settings actions (*Reset village*, *About*) (Phase G)
* Committing any Ed25519 private key or release signing keystore

## SPEC & DESIGN Sections Implemented

* `SPEC §15` (`§15.1–15.2`) & `§27` (`§27.1–27.3`) — `manifest.json` + detached `manifest.json.sig` (Base64 64-byte Ed25519 signature) verified via Google Tink `Ed25519Verify` against compiled-in `BuildConfig.OTA_PUBLIC_KEY_B64`; `3,000 ms` manifest timeout (silent no-op offline/timeout); `15,000 ms` per-file download timeout; strict `schema_version`, `engine_version`, `min_app_version_code`, and `SHA-256` verification; atomic staging (`dlc_cache/staging/<patch>/` -> atomic rename `dlc_cache/current/`) applied strictly on next cold start; safe ZIP extraction rejecting zip-slip (`..`), absolute paths, symlinks, and unpacked size `> 64 MB`.
* `SPEC §16.2–16.4` & `AGENTS.md §7.6` — `HttpsURLConnection` only (no OkHttp or extra HTTP/ZIP libraries); `github` flavor `FileProvider` + `REQUEST_INSTALL_PACKAGES` APK installer in `filesDir/updates/`; `play` flavor strictly omitting `REQUEST_INSTALL_PACKAGES` and opening `market://details?id=dev.clashdev.game` (`https://play.google.com/...` fallback).
* `SPEC §26.4` & `§29.2` — `ConfigRepository` cold-boot cascade (`dlc_cache/current/` -> bundled `assets/`), never mixing files across sources, over-cap safety (`over_cap`), `ota/{UpdateManager, ManifestVerifier, BundleInstaller, ApkInstaller}`, and optional `assets/sprites/<kind>_<type_id>.png` override lookup (`§30.7`).
* `SPEC §30.1`, `§30.3`, `§30.6` & `DESIGN.md §2, §4, §6.1` — `UpdateDialog` (`[Update]` / `[Later]`), Splash/post-boot background check respecting `settings.auto_update_check`, and `SettingsDialog` `"Check for updates now"` hook using `DESIGN.md` tokens and `strings.xml`.

## Classes, Config & Manifest Surface Touched

* Gradle / Manifest: `app/build.gradle.kts` (Tink dependency, `OTA_PUBLIC_KEY_B64`, `OTA_MANIFEST_URL`, `SUPPORTED_SCHEMA_VERSION`, `SUPPORTED_ENGINE_VERSION`), `app/src/github/AndroidManifest.xml`, `app/src/github/res/xml/file_paths.xml`
* Kotlin (`app/src/main/...`): `ota/ManifestVerifier.kt`, `ota/BundleInstaller.kt`, `ota/UpdateManager.kt`, `ota/OtaModels.kt`, `data/ConfigRepository.kt`, `engine/EngineHost.kt`, `ui/ota/UpdateDialog.kt`, `ui/base/BaseDialogs.kt`, `ClashDevApp.kt`, `MainActivity.kt`
* Flavor-split Kotlin: `app/src/github/kotlin/dev/clashdev/game/ota/ApkInstaller.kt`, `app/src/play/kotlin/dev/clashdev/game/ota/ApkInstaller.kt`
* Cloud & Tooling: `cloud/manifest.json`, `cloud/configs/{game_config.json, campaign_levels.json}`, `cloud/README.md`, `tools/sign_manifest.py`

## Acceptance Criteria

- [ ] No Ed25519 private key or keystore committed anywhere (`AGENTS.md §1.7`); only `BuildConfig.OTA_PUBLIC_KEY_B64` is compiled into the app
- [ ] `HttpsURLConnection`, Tink `Ed25519Verify`, `MessageDigest`, and `java.util.zip` used exclusively (no OkHttp or extra HTTP/ZIP deps)
- [ ] `ManifestVerifier` verifies detached 64-byte Base64 Ed25519 signatures and rejects tampered manifests, corrupted signatures, wrong public keys, mismatched `schema_version` / `engine_version`, `min_app_version_code > currentVersionCode`, and unsafe file paths
- [ ] `BundleInstaller` downloads into `dlc_cache/staging/<patch>/`, verifies all SHA-256 digests, rejects zip-slip (`../`, absolute paths, symlinks, `> 64 MB` unpacked size), and atomically swaps to `dlc_cache/current/` without modifying live session state
- [ ] `ConfigRepository` resolves `dlc_cache/current/` only on cold boot when signature, `schema_version`, `min_app_version_code`, all SHA-256s, and `data_patch_version > bundled` pass, falling back completely to `assets/` on corruption or version mismatch
- [ ] `github` flavor downloads & verifies `apk_sha256` before launching `FileProvider` APK installer; `play` flavor opens `market://` / Play Store URL and merged `playDebug` manifest contains **no** `REQUEST_INSTALL_PACKAGES`
- [ ] `UpdateDialog` and `SettingsDialog` `"Check for updates now"` use `DESIGN.md` tokens and `strings.xml`
- [ ] `ManifestVerifierTest.kt` and `BundleInstallerTest.kt` (JUnit 5) plus all existing C++ (47) and Kotlin (18) tests pass
- [ ] `:app:assembleGithubDebug`, `:app:assemblePlayDebug`, `:app:testGithubDebugUnitTest`, `:app:testPlayDebugUnitTest`, `:app:lintGithubDebug`, and `:app:lintPlayDebug` pass cleanly
- [ ] `CHANGELOG.md` updated and `feat/phase-f-github-ota` left unmerged for review

## Test Suites

* Kotlin (JUnit 5): `app/src/test/kotlin/dev/clashdev/game/ota/ManifestVerifierTest.kt`, `app/src/test/kotlin/dev/clashdev/game/ota/BundleInstallerTest.kt` (plus all Phase B–E suites)
* C++ (GoogleTest): all 47 existing Phase A–E tests under `core/tests/`
