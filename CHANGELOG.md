# Changelog

All notable changes to ClashDev are recorded here. Format: [Keep a Changelog](https://keepachangelog.com), versioning: [SemVer](https://semver.org). Newest first. Every behavior, data, docs or build change gets an entry in the same commit series and cites the SPEC section (for example `§19.8`).

## [Unreleased]

### Added
- Phase B Android Gradle 9 / AGP 9 Kotlin 2.x shell (`:app`), `github` & `play` product flavors (`REQUEST_INSTALL_PACKAGES` restricted to `github`), NDK CMake wiring, and SPEC string resources (`§16.2–16.5`, `§30.3`).
- C++ `NativeEngine` JNI bridge (`jni_bridge.cpp`), 64 KB `CDRB` 32-byte render buffer (`Engine::fillRender`), and `build_menu` / `building_info` / `queue` queries with `render_buffer_test.cpp` (`§28`, `§29.2–29.4`).
- `ConfigRepository`, `AtomicSaveRepository` (`.tmp` + `fd.sync()` + `.bak` recovery + SHA-256), `Clock` (`BOOT_COUNT` + `elapsedRealtime()`), `LifecycleCoordinator`, and single sim-thread `EngineHost` (`§24`, `§26.2`, `§29.2`) with JUnit 5 tests (`§31.2`).
- OpenGL ES 3.0 4-pass isometric `IsoRenderer`, `SpriteBatch`, `PlaceholderSprites`, and `Camera2D` with pan/pinch-zoom (`0.5×–2.0×`) (`§29.2`, `§30.7`, `DESIGN.md §7`, `§9`, `§11`).
- `DESIGN.md` Compose theme (`ClashDevColors`, `ClashDevTypography`, `ClashDevDimens`, `ClashDevShapes`), Two-Tier `SplashLoaderScreen`, `ChiefRegistrationModal`, `MainBaseScreen`, `BuildMenuSheet` + placement/wall-line drag mode, `BuildQueueDrawer`, `BuildingInfoSheet`, `WelcomeBackDialog`, `SettingsDialog`, and `CorruptSaveDialog` (`§12`, `§24.2`, `§30.1–30.6`, `DESIGN.md §1–6`, `§13–14`).
- Phase A C++17 deterministic engine core (`core/`) with integer-only math, SplitMix64 `Rng`, and frozen constant tables (`§16.2`, `§17`).
- Config loader (`GameConfig`) with 40×40 Home Map terrain classification and placement validation (`§18.1–18.2`, `§27.4`).
- Economy milli-unit accumulation, multi-builder collaboration (`k^0.82`), project & upgrade queue state machine, wall batching, Ancient Gold Mine rebuild/slots, worker management, and Gold instant finish (`§17.4`, `§19`).
- Piecewise Offline Resolver with 12 h 100% + 12 h 25% production caps and raid timer ready-hold (`§24`).
- `player_save.json` v1 codec with SHA-256 checksum verification, `save_version` 0 → 1 migration, and `over_cap` config safety (`§26.1–26.4`).
- Engine command/query API for base/economy/builder/worker/save/settings/tutorial commands (`§28`, `§29.1`), GoogleTest suite (`21` tests), and prototype CLI runner (`tools/sim_cli.cpp`).

### Docs
- Added `docs/srs/phase-b-base-ui-renderer.md` (with verified acceptance checklist) and resolved `OQ-004` (`§16.2` Gradle 9.8.2 / AGP 9.5.3 / Kotlin 2.5.0 / JVM 17 with JDK 25 & SDK 37) and `OQ-005` (`§29.4`, `DESIGN.md §9` civilian `kind = 2` `type_id`s `101–105`) in `docs/OPEN_QUESTIONS.md`.
- Resolved `OQ-001` (`§19.8`, `§26.1`), `OQ-002` (`§19.5`, `§26.1`), and `OQ-003` (`§11.2`, `§27.4`, `§28.1`) in `docs/OPEN_QUESTIONS.md`.
- Added repository bootstrap files (`README.md`, `.gitattributes`, `.gitignore`, `docs/OPEN_QUESTIONS.md`, `docs/GOLDEN_VECTORS.md`, `docs/srs/phase-a-engine-core.md`) per `AGENTS.md §4` & `§12` and recorded verified Phase A golden vectors (`§24.3`).
- Repository bootstrap: `AGENTS.md`, `docs/SPEC.md` (ClashDev v1.1 specification), `assets/game_config.json`, `assets/campaign_levels.json`.
- Specification v1.1: corrected formulas and XP table, completed army, battle, raid, campaign, offline, LAN, save and OTA rules (`§16–33`).
