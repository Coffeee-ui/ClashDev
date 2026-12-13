# Changelog

All notable changes to ClashDev are recorded here. Format: [Keep a Changelog](https://keepachangelog.com), versioning: [SemVer](https://semver.org). Newest first. Every behavior, data, docs or build change gets an entry in the same commit series and cites the SPEC section (for example `§19.8`).

## [Unreleased]

### Added
- Phase E C++17 `BaseSnapshot` serializer & strict validator (`Snapshot::make`, `Snapshot::validate`, bounded GZIP) and deterministic headless LAN replay verification (`verifyLanResult`, `buildSnapshot`, `lanResultHash`) wired via `jni_bridge.cpp` (`§25.3–25.4`, `§29.1`, `§29.3`, `§31.2`).
- Phase E LAN battle commands & rules (`BATTLE_BEGIN_LAN`, `LAN_RESULT_APPLIED`, `lan_snapshot_meta`, Victory Chest `10 min` prod + `2 * stars` Gold capped at `5 / 24h`, `60 min` peer cooldown `ERR_COOLDOWN`, `900 s` defender shield, and `"lan_attack"` `BattleCheckpoint` mode) (`§10`, `§21.6`, `§21.9`, `§25.5–25.6`, `§26.5`, `§28.1–28.2`).
- Phase E Kotlin `_clashdev._tcp` mDNS discovery (`LanDiscovery` with `MulticastLock`, API >= 34 `registerServiceInfoCallback`, API < 34 FIFO resolver, API >= 37 `ACCESS_LOCAL_NETWORK`), TCP framing & streaming 65,536 B GZIP bomb protection (`LanProtocol`, `LanServer` 2-peer cap, `LanClient`, `LanService`) with `LanProtocolTest` & `BattleCheckpointTest` (`§25.1–25.2`, `§25.7–25.8`, `§31.2`).
- Phase E Compose UI (`MainBaseScreen` cyan `LAN: X Nearby` pill, `LanDrawer` + `[Manual Connect]`, `CompactSpinnerOverlay`, `VisitOverlay` + preset emotes, `BattleHudScreen` / `BattleResultModal` LAN mode) and `strings.xml` entries (`§30.1–30.3`, `DESIGN.md §2.1`, `§4`, `§5.1`, `§5.6`, `§6.1`).
- Phase D C++17 Campaign progression (`CampaignRules`) and reference `CampaignLayoutBuilder::build(level)` matching `campaign_levels.json` byte-for-byte across all 20 levels (`§9`, `§23.1–23.4`, `§31.2`).
- `BATTLE_BEGIN_CAMPAIGN`, `campaign_map` / enriched `battle_cards` / `hud` queries, outer 2-tile `DEPLOY_UNIT` validation, `UNIT_LEVEL_UP` events/FX, differential first-clear & replay fatigue loot, Veteran XP accounting (`XP_dmg`, `XP_tank`, `XP_kill`, `XP_survival`, `1.25×` Hero mult, `TH + 2` cap), permanent loss of fallen attackers, and `OfflineResolver` / `Army` `30 s` `returning` survivor transitions (`§18.3`, `§20.4–20.6`, `§21.2`, `§21.6–21.8`, `§24.2`, `§§28–29`).
- Campaign `BattleCheckpoint` (`level_id`, `deployments[]`, `rally_ticks[]`) in `EngineHost` & `BattleCheckpointTest`, Campaign open-grass rendering + pulsing red dashed deploy perimeter + drop feedback + 3 deployment touch gestures (`PlaceholderSprites`, `IsoRenderer`, `GameSurfaceView`), `CampaignMapScreen` (`REF-04`), `PreBattleScoutDrawer`, `BattleTroopCard` dock, and Veteran XP / casualty `BattleResultModal` (`§21.10`, `§26.5`, `§30.1–30.7`, `DESIGN.md §4–5`, `§12`).
- Phase C C++17 Army & Barracks system (`Army`), 8-directional A* pathfinder (`Pathfinding`) with two-pass wall breaking, 20 Hz fixed-timestep `BattleSim`, and Base-Defense `WaveDirector` with 5-level Bosses (`§§20–22`, `§29.1`).
- `OfflineResolver` updates for Barracks training queues, parallel Food healing, and Hero KO recovery (`§20.6`, `§24.2`).
- Phase C JNI / Engine commands (`TRAIN_UNIT`, `CANCEL_TRAIN`, `TRAIN_HERO_GOLD`, `FINISH_NOW`, `CALL_RAID_EARLY`, `START_RAID`, `DEPLOY_UNIT`, `USE_HERO_RALLY`, `RETREAT`, `COMMIT_BATTLE`), queries (`army`, `hero`, `barracks`, `battle_cards`, enriched `hud`), `battleStep`, `battleResult`, `stateHash`, and `CDRB` unit/monster/projectile/FX records (`§28`, `§29.2–29.4`, `DESIGN.md §7–11`).
- Atomic `battle_checkpoint.json` crash/pause recovery (`AtomicSaveRepository`, `EngineHost`, `BattleCheckpointTest`) with deterministic replay resume and 20 s post-modal raid grace timer (`§21.10`, `§22.4`, `§26.5`).
- Compose UI & rendering for `ArmyScreen` (`REF-05`), `RaidOverlay`, `BattleHudScreen` (`REF-09`), `PausedBattleDialog`, `ResumeCheckpointDialog`, `BattleResultModal`, and 3-state combat/projectile/FX `PlaceholderSprites` (`§30.1–30.7`, `DESIGN.md §4–5`, `§7–12`).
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

### Fixed
- Prevented a target killed earlier in the same 20 Hz tick (before `processDeaths`) from awarding duplicate `XP_kill` on a second hit (`§21.1`, `§21.6`), and applied target armor mitigation to Siege Titan `slam` damage (`§21.5`), updating golden vector `B1` (`seed=42`) to `0x32de43873ba02236` per `AGENTS.md §7`.

### Docs
- Added `docs/srs/phase-e-lan-multiplayer.md` (with verified acceptance checklist) and logged `OQ-007` (`§21.7`, `§25.4–25.5` LAN `town_hall` 2-star rule) in `docs/OPEN_QUESTIONS.md`.
- Added `docs/srs/phase-d-campaign-xp.md` (with verified acceptance checklist), recorded Campaign Level 10 `seed=42` golden battle hash (`0xb1718f7964857f25`) and updated `B1` (`0x32de43873ba02236`) in `docs/GOLDEN_VECTORS.md` (`§21`, `§23`, `§31.2`).
- Added `docs/srs/phase-c-army-battle-raids.md` (with verified acceptance checklist), recorded Phase C determinism golden battle `seed=42` (`state_hash = 0xc8c130b2a029a446`) in `docs/GOLDEN_VECTORS.md` (`§21`, `§31.2`), and resolved `OQ-006` (`§21.5`, `§27.4` `goblin_slinger` `proj_speed`) in `docs/OPEN_QUESTIONS.md`.
- Added `docs/srs/phase-b-base-ui-renderer.md` (with verified acceptance checklist) and resolved `OQ-004` (`§16.2` Gradle 9.8.2 / AGP 9.5.3 / Kotlin 2.5.0 / JVM 17 with JDK 25 & SDK 37) and `OQ-005` (`§29.4`, `DESIGN.md §9` civilian `kind = 2` `type_id`s `101–105`) in `docs/OPEN_QUESTIONS.md`.
- Resolved `OQ-001` (`§19.8`, `§26.1`), `OQ-002` (`§19.5`, `§26.1`), and `OQ-003` (`§11.2`, `§27.4`, `§28.1`) in `docs/OPEN_QUESTIONS.md`.
- Added repository bootstrap files (`README.md`, `.gitattributes`, `.gitignore`, `docs/OPEN_QUESTIONS.md`, `docs/GOLDEN_VECTORS.md`, `docs/srs/phase-a-engine-core.md`) per `AGENTS.md §4` & `§12` and recorded verified Phase A golden vectors (`§24.3`).
- Repository bootstrap: `AGENTS.md`, `docs/SPEC.md` (ClashDev v1.1 specification), `assets/game_config.json`, `assets/campaign_levels.json`.
- Specification v1.1: corrected formulas and XP table, completed army, battle, raid, campaign, offline, LAN, save and OTA rules (`§16–33`).
