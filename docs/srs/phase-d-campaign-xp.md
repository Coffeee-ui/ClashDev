# SRS — Phase D: 20-Level Campaign Map, Deployment Gestures & Veteran XP

## Scope

Implement the 4-Act 20-level Campaign progression (`campaign.h/.cpp`), `CampaignLayoutBuilder::build(level)` (`campaign_levels.json` parity), offensive troop deployment (`DEPLOY_UNIT` + 3 touch gestures), Veteran Battle XP accounting & post-battle casualty/`returning` march-back rules (`OfflineResolver` + `Army`), Campaign `BattleCheckpoint` crash recovery, `CampaignMapScreen` + `PreBattleScoutDrawer`, `BattleTroopCard` dock, `BattleResultModal` XP/casualty breakdown, and Campaign deploy perimeter/drop/level-up FX rendering.

### Explicitly Out of Scope

* Automatic Wi-Fi LAN multiplayer (`_clashdev._tcp`, snapshot exchange, `VisitOverlay`, `BATTLE_BEGIN_LAN`) (Phase E)
* GitHub Cloud OTA Ed25519 manifest verification, bundle staging, and APK updater (Phase F)
* SoundPool/MediaPlayer audio assets and full polish pass (Phase G)

## SPEC & DESIGN Sections Implemented

* `SPEC §9` & `§23` (`§23.1–23.4`) — 4-Act Campaign Levels 1–20, `campaign_levels.json` loading, sequential unlock on `>= 1★`, `command_tent` / `fortress_tent` `2★` rule, wall exclusion from destruction %, per-star differential first-clear loot (`20% / 50% / 100%` + Gold on first `3★`), replay loot (`35% × StarFraction × FatigueMult` with `3600 s` `replay_epochs_ms_by_level` window), `CampaignLayoutBuilder::build(level)` ring/gate/slot/garrison rules, garrison wake-up (`campaign_wake_tiles = 10`), and Boss modifiers (`armored_siege_troll`, `flame_siege_troll`, `siege_titan`)
* `SPEC §18.3`, `§20.4–20.6`, `§21.2`, `§21.6–21.8`, `§21.10` — Open-grass `40×40` Campaign battle map, outer 2-tile deploy band (`min(x, y, 39-x, 39-y) <= 1`), `180 s` timer starting on first `DEPLOY_UNIT`, milli-XP formulas (`XP_dmg`, `XP_tank`, `XP_kill`, `XP_survival`, `1.25×` Hero bonus), `XPCUM` level-ups capped at `TH + 2`, survivor `30 s` `march_back_sec` (`returning` -> `healing` / `stationed`), permanent loss of fallen attackers (`Hero` enters `600 s` recovery), and `BattleCheckpoint` pause/crash recovery
* `SPEC §24.2` & `§26.5` — Offline advancing of `returning` (`30 s`) timers into `healing` / `stationed`, and Campaign `battle_checkpoint.json` serialization (`level_id`, `deployments`, `rally_ticks`, `deployed_unit_ids`)
* `SPEC §28.1–28.3`, `§29.1–29.4`, `§30.1–30.7`, `§31.2` — `BATTLE_BEGIN_CAMPAIGN`, `DEPLOY_UNIT`, `USE_HERO_RALLY`, `RETREAT`, `COMMIT_BATTLE`; queries `campaign_map`, `battle_cards`, `hud`; events `UNIT_LEVEL_UP`, `STAR_EARNED`, `STRUCTURE_DESTROYED`, `BATTLE_ENDED`; `seed=42` Campaign Level 10 golden battle hash
* `DESIGN.md §4, §5.5, §5.7, §10.2, §12` — `CampaignMapScreen` (`REF-04`), `PreBattleScoutDrawer`, `BattleTroopCard` dock (selected `8.dp` lift + auto-advance on depletion), pulsing red dashed deploy perimeter, Single-Tap / Press-and-Hold `150 ms` Stream / Drag-Line `100 ms` Spread gestures, valid green drop ring / invalid red `✗` feedback, and `UNIT_LEVEL_UP` golden chevron FX

## Commands, Queries & Events Touched

* Commands (`SPEC §28.1`): `BATTLE_BEGIN_CAMPAIGN`, `DEPLOY_UNIT`, `USE_HERO_RALLY`, `RETREAT`, `COMMIT_BATTLE`
* Queries (`SPEC §29.3`): `campaign_map`, `battle_cards`, `hud`
* Events (`SPEC §28.3`): `UNIT_LEVEL_UP`, `STAR_EARNED`, `STRUCTURE_DESTROYED`, `BATTLE_ENDED`

## Acceptance Criteria

- [x] Pure C++17 integer-only implementation (no `float`/`double`, `std::pow`, `sqrt`, `<random>`, or unordered iteration inside `core/`, and zero hardcoded balance values)
- [x] `CampaignLayoutBuilder::build(level)` output matches `app/src/main/assets/campaign_levels.json` byte-for-byte across all 20 levels (`SPEC §23.2`, `§31.2`)
- [x] `campaign_layout_test.cpp`, `campaign_loot_and_stars_test.cpp`, `veteran_xp_and_casualties_test.cpp`, and `campaign_golden_hash_test.cpp` pass under `ctest` with 0 compiler warnings
- [x] Determinism golden battle (`seed=42`, Campaign Level 10) produces identical `stateHash` across repeated runs and is recorded in `docs/GOLDEN_VECTORS.md` (`SPEC §31.2`)
- [x] `OfflineResolver::resolve` advances `returning` (`30 s`) survivors into `healing` / `stationed` cleanly (`SPEC §20.5–20.6`, `§24.2`)
- [x] `CampaignMapScreen`, `PreBattleScoutDrawer`, `BattleTroopCard` dock, 3 deploy gestures, deploy perimeter/drop/level-up FX, and `BattleResultModal` use `DESIGN.md §2` tokens and `strings.xml` only with zero gameplay logic in Kotlin
- [x] `BattleCheckpointTest.kt` (JUnit 5) passes including Campaign checkpoint persistence (`level_id`, `deployments`, `rally_ticks`)
- [x] `:app:assembleGithubDebug`, `:app:assemblePlayDebug`, `:app:testGithubDebugUnitTest`, and `:app:lintGithubDebug` pass with 0 errors/warnings; `play` manifest lacks `REQUEST_INSTALL_PACKAGES`
- [x] `CHANGELOG.md` updated

## Test Suites

* C++ (GoogleTest): `core/tests/campaign_layout_test.cpp`, `core/tests/campaign_loot_and_stars_test.cpp`, `core/tests/veteran_xp_and_casualties_test.cpp`, `core/tests/campaign_golden_hash_test.cpp` (plus all Phase A–C suites)
* Kotlin (JUnit 5): `app/src/test/kotlin/dev/clashdev/game/BattleCheckpointTest.kt` (plus all Phase B–C suites)
