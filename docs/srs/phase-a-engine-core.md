# SRS — Phase A: C++17 Deterministic Engine Core

## Scope

Implement the pure C++17 integer-only simulation foundation in `core/` (plus a minimal CLI prototype runner in `tools/sim_cli.cpp`), with zero UI, zero OpenGL, zero JNI, and zero floating-point arithmetic inside `core/`.

### Explicitly Out of Scope

* Kotlin Android shell (`:app`), Jetpack Compose UI, OpenGL ES 3.0 renderer, and JNI bridge (Phase B)
* Army training/healing runtime (`army.h/.cpp` beyond save/config data structures), combat simulation, and A* pathfinding (Phase C)
* Raids, Wave Director, and Battle simulation (Phase C)
* Campaign battle rules, layout builder verification, and Veteran XP (Phase D)
* LAN multiplayer snapshot/protocol (Phase E)
* OTA updates and build flavors (Phase F)
* Strings, accessibility, and audio (Phase G)

## SPEC Sections Implemented

* `§16.2`, `§16.5` — C++17 CMake setup, vendored `nlohmann/json` 3.11.x, GoogleTest, repository layout
* `§17` (`§17.1–17.7`) — Integer-only conventions, `mul_bp`, `div_rnd`, `ceil_div`, `isqrt64`, SplitMix64 `Rng`, frozen constant tables, milli-unit accumulation, builder progress carry, decimal JSON loading
* `§18.1–18.2` — 40×40 Home Map terrain rectangles and placement validation rules
* `§19` (`§19.1–19.9`) — Building catalog, TH 1–5 limits, Builder Huts, Wall batching, Ancient Gold Mine rebuild/slots, Workers, Project & Upgrade Queue state machine, Gold instant finish
* `§24` (`§24.1–24.3`) — Piecewise Offline Resolver (12 h 100% + 12 h 25% production caps, discrete event completions, Golden Vectors G1–G5)
* `§26.1–26.4` — `player_save.json` v1 serialization, SHA-256 checksum verification, `save_version` 0 → 1 migration, over-cap config safety
* `§27.4` — Normative `assets/game_config.json` loading (constants, tables, economy, starter, limits, buildings, units, hero, monsters, terrain, enums, emotes, crests)
* `§28` (`§28.1–28.3`) — Engine Command API, closed error codes, and events for the Phase A base/economy/builder/worker/save/settings/tutorial subset
* `§29.1` — C++ module and class inventory (`math.h`, `tables.h/.cpp`, `config.h/.cpp`, `state.h/.cpp`, `save_codec.h/.cpp`, `economy.h/.cpp`, `builder_queue.h/.cpp`, `offline.h/.cpp`, `engine.h/.cpp`)

## Commands & Queries Touched

### Commands (`§28.1`)

* `NEW_GAME`
* `PLACE_BUILDING`
* `PLACE_WALL_LINE`
* `MOVE_BUILDING`
* `UPGRADE_BUILDING`
* `UPGRADE_WALL_BATCH`
* `REBUILD_GOLD_MINE`
* `CANCEL_PROJECT`
* `SET_DESIRED_BUILDERS`
* `ADD_BUILDER`
* `REMOVE_BUILDER`
* `REORDER_QUEUE`
* `FINISH_NOW` (`target: "project"` in Phase A)
* `HIRE_WORKER`
* `ASSIGN_WORKER`
* `UPGRADE_WORKER`
* `SET_SETTING`
* `TUTORIAL_ADVANCE`

### Queries (`§29.3`)

* `hud`
* `buildings`
* `queue`
* `settings`
* `tutorial`
* `welcome_back`

## Acceptance Criteria

- [x] `core/CMakeLists.txt` builds `clashdev_core` (C++17, `-Wall -Wextra -Wconversion -Werror -fno-rtti` under Clang/GCC and `/W4 /WX` under MSVC) and `clashdev_tests` (GoogleTest)
- [x] Zero `float`, `double`, `std::pow`, `std::sqrt`, `<random>`, or unordered-container logic iteration in `core/include/` and `core/src/`
- [x] Zero hardcoded balance literals in `core/src/` (excluding frozen `§17.3` lookup tables in `tables.cpp`); all values loaded from `app/src/main/assets/game_config.json`
- [x] All 5 Golden Vectors in `§24.3` (G1–G5), `§17.3` table checks, and `§19.2` cost/time/HP tables pass
- [x] TH 1–5 placement caps, terrain rules (`§18.1–18.2`), multi-builder join/leave, queue waiting slots, TH dependency chaining, cancel refunds, instant finish, Ancient Gold Mine rebuild/slots, and worker management (`§19`) pass
- [x] Piecewise Offline Resolver matches live 50 ms tick stepping (`§24.2`) and enforces 12 h 100% + 12 h 25% + 0% caps and raid timer ready-hold
- [x] `NEW_GAME` starter village, `toJson`/`fromJson` round-trip, SHA-256 checksum verification, `save_version` 0 → 1 migration, `ERR_SAVE_TOO_NEW`, and `over_cap` safety (`§26.1–26.4`) pass
- [x] Android NDK (`arm64-v8a`, `android-29`) builds `libclashdev_core.so` with zero warnings under `-Wall -Wextra -Wconversion -Werror -fno-rtti`
- [x] `tools/sim_cli.cpp` executes `NEW_GAME`, upgrades starter Farm, advances 2 hours offline, and prints valid JSON summary
- [x] `docs/GOLDEN_VECTORS.md` and `CHANGELOG.md` updated

> Note: Android Gradle wrapper (`:app`) checks in `AGENTS.md §7` begin in Phase B when the Android Kotlin shell module is scaffolded.

## Test Suites

* `core/tests/math_and_offline_test.cpp`
* `core/tests/builder_queue_test.cpp`
* `core/tests/save_and_migration_test.cpp`
