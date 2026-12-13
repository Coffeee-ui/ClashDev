# SRS — Phase C: Army System, Deterministic Battle Sim & Wave Director

## Scope

Implement the pure C++17 Army & Barracks system (`army.h/.cpp`), 8-direction A* grid pathfinder (`pathfinding.h/.cpp`), 20 Hz fixed-timestep deterministic battle engine (`battle.h/.cpp`), Wave Director & Base-Defense Raids (`wave_director.h/.cpp`), `OfflineResolver` updates for training/healing/Hero recovery, JNI/Engine command & query wiring, `battle_checkpoint.json` crash recovery, `ArmyScreen`, `RaidOverlay`, `BattleHudScreen`, `PausedBattleDialog`, `BattleResultModal`, and combat/projectile/FX placeholder rendering.

### Explicitly Out of Scope

* Campaign map progression, Levels 1–20 replay/fatigue/star-chest rules, and `CampaignLayoutBuilder` (Phase D)
* Wi-Fi LAN multiplayer discovery, TCP protocol, snapshot verification, and Visit/Attack UI (Phase E)
* GitHub Cloud OTA manifest verification, bundle staging, and APK updater (Phase F)
* SoundPool/MediaPlayer audio assets and full polish pass (Phase G)

## SPEC & DESIGN Sections Implemented

* `SPEC §20` (`§20.1–20.6`) — Housing (`12 + 6·(Lv−1)`), parallel Barracks queues, shortest-queue dispatch, unit unlocks (Lv 1–4), Hero Gold training (`20 XP/Gold`), Rally skill, KO recovery (`600 s`), parallel Food healing & Base-Defense KO revival
* `SPEC §21` (`§21.1–21.10`) — 20 Hz fixed-timestep battle tick pipeline (ascending `entity_id`, sequential damage), targeting & aggro/leash rules, 8-dir A* pathfinding (no corner cutting, two-pass `+60` wall breaking), armor/pierce/Spartan `180°` shield block (`6500 bp`), Mortar blind spot/splash/knockback, Boss cleave/burn/slam/Enrage, `HomeTile(i)` defender placement, milli-XP & cumulative level-ups, `BattleCheckpoint` pause/crash recovery
* `SPEC §22` (`§22.1–22.7`) — Base Defense Score (`300 × TH` wall cap, `50%` weight for `away`/`returning`/`<50% HP` units), Wave 1–15 threat budget clamping & midpoint monster counts, Boss selection (`W=5, 10, 15`), `20 min` countdown + `Call Raid Early` (`11500 bp` after `300 s`) + `20 s` post-modal grace, victory chests & defeat plunder cap, post-raid `100%` auto-repair
* `SPEC §24.2` — Offline integration for Barracks training queues, parallel Food healing, and Hero KO recovery
* `SPEC §26.5` — Atomic `battle_checkpoint.json` write/read/delete and deterministic replay resume
* `SPEC §28`, `§29.1–29.4`, `§30.1–30.7`, `§31.2` — Army/Battle/Raid commands, queries, events, `battleStep`, `battleResult`, `stateHash`, `CDRB` unit/monster/projectile/FX records, `seed=42` golden battle hash
* `DESIGN.md §4, §5.4, §5.7, §7–8, §10–12` — `ArmyScreen` (`REF-05`), `BattleHudScreen` & `RaidOverlay` (`REF-09`), `BattleResultModal`, 3-state combat strips (`WALK`/`ATTACK`/`KNOCKBACK`), turret firing, wall destruction/rubble, and projectiles/FX

## Commands, Queries & JNI Surface Touched

* Commands (`SPEC §28.1`): `TRAIN_UNIT`, `CANCEL_TRAIN`, `TRAIN_HERO_GOLD`, `FINISH_NOW` (`training`, `hero_recovery`), `CALL_RAID_EARLY`, `START_RAID`, `DEPLOY_UNIT`, `USE_HERO_RALLY`, `RETREAT`, `COMMIT_BATTLE`
* Queries (`SPEC §29.3`): `army`, `hero`, `barracks`, `battle_cards`, `hud` (enriched with `wave_number`, `bds`, `can_call_raid_early`, `army_housing_used`, `army_housing_max`, `raid_grace_after_modal_sec`)
* JNI (`SPEC §29.3`): `battleStep`, `battleResult`, `stateHash`, `fillRenderBuffer` (combat units, monsters, projectiles, FX, evacuating civilians)

## Acceptance Criteria

- [ ] Pure C++17 integer-only implementation (no `float`/`double`, `std::pow`, `sqrt`, `<random>`, or unordered iteration inside `core/`, and zero hardcoded balance values)
- [ ] `army_test.cpp`, `pathfinding_and_battle_test.cpp`, and `wave_director_test.cpp` pass under `ctest` with 0 compiler warnings
- [ ] Determinism golden battle (`seed=42`) produces identical `stateHash` across repeated runs and is recorded in `docs/GOLDEN_VECTORS.md`
- [ ] `BattleCheckpointTest.kt` (JUnit 5) passes and cold-boot checkpoint prompt replays deterministically to `checkpoint_tick`
- [ ] `ArmyScreen`, `RaidOverlay`, `BattleHudScreen`, `PausedBattleDialog`, and `BattleResultModal` use `DESIGN.md §2` tokens and `strings.xml` only, with zero gameplay logic in Kotlin
- [ ] `:app:assembleGithubDebug`, `:app:assemblePlayDebug`, `:app:testGithubDebugUnitTest`, and `:app:lintGithubDebug` pass with 0 errors/warnings; `play` manifest lacks `REQUEST_INSTALL_PACKAGES`
- [ ] `CHANGELOG.md` updated

## Test Suites

* C++ (GoogleTest): `core/tests/army_test.cpp`, `core/tests/pathfinding_and_battle_test.cpp`, `core/tests/wave_director_test.cpp` (plus all Phase A & B suites)
* Kotlin (JUnit 5): `app/src/test/kotlin/dev/clashdev/game/BattleCheckpointTest.kt` (plus all Phase B suites)
