# SRS — Phase B: Android Shell, JNI Bridge, OpenGL ES 3.0 Renderer & Base HUD

## Scope

Implement the Android Kotlin 2.x shell (`:app`), C++ JNI bridge (`jni_bridge.cpp`), CDRB 32-byte render buffer (`fillRenderBuffer`), atomic save & lifecycle offline pipeline, OpenGL ES 3.0 isometric placeholder renderer (`IsoRenderer`), `DESIGN.md` Compose theme, Two-Tier Splash Loader, First-Launch Onboarding (`ChiefRegistrationModal`), and interactive Base HUD + Build/Queue/Building Info/Welcome Back/Settings screens.

### Explicitly Out of Scope

* Army training/healing runtime (`army.h/.cpp`), Barracks screen, and Hero gold training (Phase C)
* Combat simulation, A* pathfinding, Wave Director, and periodic Raids (Phase C)
* Campaign map, pre-battle scout, battle simulation, and Veteran XP (Phase D)
* LAN multiplayer NSD discovery, TCP protocol, snapshot verification, and Visit/Attack UI (Phase E)
* GitHub Cloud OTA manifest verification, bundle staging, and APK updater (Phase F)
* SoundPool/MediaPlayer audio assets and full polish pass (Phase G)

## SPEC & DESIGN Sections Implemented

* `SPEC §12` (`§12.1–12.3`) — Two-tier loading UI, landscape HUD layout, queue drawer wireframe
* `SPEC §16.2–16.5` — Gradle Kotlin DSL, `minSdk 29`, `compileSdk 37`, `targetSdk 37`, `github` & `play` build flavors, `externalNativeBuild` CMake NDK, manifest permissions
* `SPEC §24` (`§24.1–24.2`) — Lifecycle `onStart`/`onStop` offline delta (`BOOT_COUNT` + `elapsedRealtime()`), Welcome Back modal
* `SPEC §26.2` — `AtomicSaveRepository` (`.tmp` + `fd.sync()` + `.bak` fallback + SHA-256)
* `SPEC §28` (`§28.1–28.3`) — Phase A/B base/economy/builder/worker/save/settings/tutorial command dispatch
* `SPEC §29.2–29.4` — Kotlin module inventory, closed `NativeEngine` JNI surface, single sim-thread `EngineHost`, 64 KB little-endian `CDRB` render buffer
* `SPEC §30.1–30.7` — Base screens, Back navigation, `strings.xml`, accessibility touch targets & non-color cues, `PlaceholderSprites`
* `DESIGN.md §1–9, §11, §13–14` — Tokens (`ClashDevColors`, `ClashDevTypography`, `ClashDevDimens`, `ClashDevShapes`), `REF-01`..`REF-03`, `REF-07`..`REF-08`, 4-pass Painter's algorithm, non-combat civilian & construction visual states, colorblind mode

## JNI Functions, Commands & Queries Touched

### `NativeEngine` JNI Surface (`SPEC §29.3`)

* `create`, `destroy`, `loadSave`, `serializeSave`, `execute`, `advance`, `resolveOffline`, `query`, `battleStep`, `battleResult`, `buildSnapshot`, `verifyLanResult`, `fillRenderBuffer`, `configHash`, `stateHash`, `engineVersion`

### Commands & Queries (`SPEC §28.1`, `§29.3`)

* Commands: `NEW_GAME`, `PLACE_BUILDING`, `PLACE_WALL_LINE`, `MOVE_BUILDING`, `UPGRADE_BUILDING`, `UPGRADE_WALL_BATCH`, `REBUILD_GOLD_MINE`, `CANCEL_PROJECT`, `SET_DESIRED_BUILDERS`, `ADD_BUILDER`, `REMOVE_BUILDER`, `REORDER_QUEUE`, `FINISH_NOW` (`project`), `HIRE_WORKER`, `ASSIGN_WORKER`, `UPGRADE_WORKER`, `SET_SETTING`, `TUTORIAL_ADVANCE`
* Queries: `hud`, `buildings`, `build_menu`, `building_info`, `queue`, `welcome_back`, `settings`, `tutorial`

## Acceptance Criteria

- [ ] `core/src/jni_bridge.cpp` and `Engine::fillRender` (`CDRB` 16 B header + 32 B records) compile with 0 warnings under MSVC `/W4 /WX` and Android NDK Clang `-Wall -Wextra -Wconversion -Werror -fno-rtti`
- [ ] `render_buffer_test.cpp` passes under `ctest` (CDRB magic, alignment, building/civilian records, `build_menu` & `building_info` queries, truncation safety)
- [ ] Gradle Kotlin DSL (`settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts`) builds `:app:assembleGithubDebug` and `:app:assemblePlayDebug` with Kotlin `-Werror`
- [ ] `play` flavor merged manifest does NOT contain `REQUEST_INSTALL_PACKAGES`; `github` flavor merged manifest does
- [ ] `AtomicSaveRepositoryTest.kt` and `ClockOfflineDeltaTest.kt` (JUnit 5) pass under `./gradlew :app:testGithubDebugUnitTest`
- [ ] `./gradlew :app:lintGithubDebug` passes with no new warnings
- [ ] Zero gameplay logic in Kotlin; zero hardcoded colors/dp/sp/UI strings in composables (`DESIGN.md §2` tokens and `strings.xml` only)
- [ ] `CHANGELOG.md` updated

## Test Suites

* C++ (GoogleTest): `core/tests/render_buffer_test.cpp` (plus all Phase A suites)
* Kotlin (JUnit 5): `app/src/test/kotlin/dev/clashdev/game/AtomicSaveRepositoryTest.kt`, `app/src/test/kotlin/dev/clashdev/game/ClockOfflineDeltaTest.kt`
