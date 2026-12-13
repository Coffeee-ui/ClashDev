# SRS — Phase G: Audio, Accessibility, Settings & Release Polish

## Scope

Implement the final release polish systems: `AudioManager` (`SoundPool` SFX across all 19 SPEC events + 3 looped `MediaPlayer` music tracks with `res/raw/` missing-resource silent fallback, audio-focus ducking, `onPause()` pause handling, and optional `VIBRATE` haptics), Accessibility & Colorblind renderer pass (45° diagonal-striped enemy HP bars over `#D94343`, `3.dp` high-contrast deploy perimeter dashes, `100 / 115 / 130%` typography scaling, `contentDescription` & `48 dp` / `56 dp` touch target audit), complete `SettingsScreen` (editable Chief Name, Village Name, and Banner Crest per `§11.1`, all `§30.6` controls, *Check for updates now*, 2-step *Reset village* deleting main + `.bak` saves, and *About* dialog), full `strings.xml` localization audit, and the `SPEC §31.2` end-to-end instrumented test (`ColdStartAndOfflineFlowTest`).

### Explicitly Out of Scope

* Bundling copyrighted/proprietary audio files in `res/raw/` (missing audio resources remain silent no-ops per `SPEC §30.5`)
* Any gameplay logic in Kotlin (`AGENTS.md §1.2`)
* Analytics, tracking, or external network calls outside OTA (`§27`) and LAN (`§25`)

## SPEC & DESIGN Sections Implemented

* `SPEC §11.1` & `§28.1` — Chief Name (`3–16` chars), Village Name (`3–20` chars), and Banner Crest (`shield_01..flame_01`) editable in Settings via C++ `SET_SETTING` validation (`OQ-008`).
* `SPEC §30.2–30.7` & `DESIGN.md §2.2, §4, §14` — Back behavior, complete `strings.xml` UI text coverage, Colorblind Mode (diagonal-striped enemy HP bars vs. solid friendly `#2E9E5B`, `3.dp` high-contrast deploy perimeter), `100/115/130%` text scaling, `contentDescription` on all icon buttons, `48 dp` / `56 dp` minimum touch bounds, `AudioManager` (19 `sfx_*` + 3 `music_*` events, audio-focus ducking, `onPause()` pause, silent missing-resource fallback), optional haptics, complete `SettingsScreen` (`sfx_volume`, `music_volume`, `haptics`, `colorblind`, `text_scale`, `lan_enabled`, `auto_update_check`, *Check for updates now*, *Reset village*, *About*), and C++ `SET_SETTING` range validation (`ERR_BAD_PARAMS`).
* `SPEC §31.1–31.4` & `AGENTS.md §7` — Debug & release builds (`github` and `play` flavors), `play` merged manifest audit (zero `REQUEST_INSTALL_PACKAGES`), debug APK size `<= 60 MB`, host C++ `ctest`, Kotlin JUnit 5 tests, Android lint, and `ColdStartAndOfflineFlowTest` instrumented test.

## Classes & Files Touched

* C++ (`core/`): `core/src/engine.cpp` (`cmdSetSetting` identity keys), `core/tests/save_and_migration_test.cpp`
* Kotlin (`app/src/main/...`): `audio/AudioManager.kt`, `render/PlaceholderSprites.kt`, `render/IsoRenderer.kt`, `ui/components/ClashDevComponents.kt`, `ui/settings/SettingsScreen.kt`, `ui/base/BaseDialogs.kt`, `engine/EngineHost.kt`, `session/LifecycleCoordinator.kt`, `lan/LanService.kt`, `ClashDevApp.kt`, `MainActivity.kt`, `res/values/strings.xml`, `app/build.gradle.kts`
* Docs & Tests: `docs/OPEN_QUESTIONS.md` (`OQ-008`), `app/src/test/kotlin/dev/clashdev/game/SettingsAndAudioTest.kt`, `app/src/androidTest/kotlin/dev/clashdev/game/ColdStartAndOfflineFlowTest.kt`

## Acceptance Criteria

- [ ] `SET_SETTING` validates `sfx_volume` (`0–100`), `music_volume` (`0–100`), `text_scale` (`100|115|130`), booleans, and `chief_name` / `village_name` / `crest_id` in C++, returning `ERR_BAD_PARAMS` on out-of-range/invalid inputs (`OQ-008`)
- [ ] `AudioManager` maps all 19 SFX events and 3 music tracks to `res/raw/`, fails silently when resources are absent (`resId == 0`), handles audio-focus ducking (`AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK`), pauses in `onPause()`, and respects `settings.haptics`
- [ ] Colorblind Mode renders 45° diagonal-striped enemy HP bars over `#D94343`, solid friendly `#2E9E5B` bars, and `3.dp` high-contrast deploy perimeter dashes
- [ ] All Compose icon buttons have `contentDescription` from `strings.xml`, clickable controls meet `48 dp` (`56 dp` thumb-zone) touch bounds, and `100/115/130%` text scaling renders without overlap
- [ ] `SettingsScreen` supports editable Chief/Village/Crest identity, all `§30.6` sliders/toggles, *Check for updates now*, double-confirm *Reset village* (deleting `player_save.json` + `.bak` + checkpoints), and *About* dialog
- [ ] Audit across `app/src/main/kotlin/.../ui/` confirms zero hardcoded user-facing English strings outside `res/values/strings.xml`
- [ ] `SettingsAndAudioTest.kt` (JUnit 5), C++ `save_and_migration_test.cpp` (`ctest`), and `ColdStartAndOfflineFlowTest.kt` (`assembleGithubDebugAndroidTest`) pass/compile cleanly
- [ ] `assembleGithubDebug`, `assemblePlayDebug`, `assembleGithubRelease`, `assemblePlayRelease`, `testGithubDebugUnitTest`, `testPlayDebugUnitTest`, `lintGithubDebug`, `lintPlayDebug` pass; `play` manifests contain zero `REQUEST_INSTALL_PACKAGES`; debug APKs `<= 60 MB`
- [ ] `CHANGELOG.md` updated for v1.0.0 readiness and `feat/phase-g-polish-accessibility-audio` left unmerged for final review

## Test Suites

* C++ (GoogleTest): `core/tests/save_and_migration_test.cpp` (extended with `SET_SETTING` checks) + all prior Phase A–E tests
* Kotlin (JUnit 5): `app/src/test/kotlin/dev/clashdev/game/SettingsAndAudioTest.kt` + all prior Phase B–F suites
* Instrumented (`androidTest`): `app/src/androidTest/kotlin/dev/clashdev/game/ColdStartAndOfflineFlowTest.kt`
