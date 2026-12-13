# SRS — ClashDev v1.1.0: UI/UX Visual Overhaul, Categorized Asset Library & 60 FPS Renderer

## 1. Scope & Authority
- **Version Target:** `v1.1.0` (`versionCode = 2`), branch `feat/v1-1-0-ui-ux-and-animation-overhaul`.
- **In Scope:**
  - Deterministic offline Python asset generator (`tools/generate_rich_assets.py`) producing categorized straight-alpha PNGs, packed premultiplied-alpha texture atlases (`atlas_world.png`/`.json`, `atlas_units.png`/`.json`, `<= 2048x2048`, `2 px` extrusion), `ui/ui_manifest.json`, SHA-256 hash manifest (`tools/asset_manifest.sha256`), and review contact sheets (`docs/srs/v1-1-0-ui-ux-and-asset-overhaul/contact_sheets/`).
  - Pure-Kotlin rendering math/state pipeline (`AtlasManifest`, `EntitySpriteMapper`, `SubTickInterpolator`, `AnimStateMachine`, `WalkBounce`, `GhostCache`, `DepthSorter`) + OpenGL ES 3.0 `AssetAtlasLoader`, `SpriteBatch`, and `IsoRenderer` 4-pass Painter's algorithm with `60 FPS` sub-tick interpolation.
  - Tactile Stone & Gilded Parchment Compose overhaul across all screens and dialogs using `DESIGN.md` theme tokens, `ui/ui_manifest.json` lazy LRU bitmaps (`AssetUiBitmapCache`), and `strings.xml`.
  - JUnit 5 verification (`AssetIntegrityTest`, `InterpolationTest`, `AnimStateMachineTest`, `GhostCacheTest`, `DepthSorterTest`, `WalkBounceTest`, `NoHardcodedUiTest`) plus emulator visual acceptance & perf verification on `CubeMastery_API35`.
- **Out of Scope:** Any C++ combat, economy, offline, or `CDRB` 32-byte binary layout changes (`SPEC §29.4`); edits to `game_config.json` or `campaign_levels.json`; merging/tagging/pushing prior to explicit user confirmation.
- **SPEC & DESIGN Sections:** `AGENTS.md §1–12`, `docs/SPEC.md §16.2–16.5, §27.3–27.4, §29.2–29.4, §30.1–30.7, §31.1–31.2`, `DESIGN.md §1–14`, `docs/OPEN_QUESTIONS.md` (`OQ-001`–`OQ-011`).

---

## 2. Preflight Cross-Check & Contracts (§2.4)

### 2.1 Entity Inventory & Canvas Sizes (`game_config.json` vs. Assets)

| Category | Config Key | `type_id` | Footprint / Size | Asset Path / Prefix | Portrait Key |
| :--- | :--- | :---: | :---: | :--- | :--- |
| Building (`kind=1`) | `town_hall` | `1` | `4x4` (`256x224`) | `buildings/town_hall/` (`lv1..5`, `damaged_lv1..5`, `banner_0..1`) | `buildings/town_hall/lv1` |
| Building (`kind=1`) | `builder_hut` | `2` | `2x2` (`128x128`) | `buildings/builder_hut/` (`lv1`, `damaged_lv1`) | `buildings/builder_hut/lv1` |
| Building (`kind=1`) | `wall` | `3` | `1x1` (`64x80`) | `buildings/wall/` (`lv1..5`, `damaged_lv1..5`, `lv1..5_seg_x/y`, `damaged_lv1..5_seg_x/y`) | `buildings/wall/lv1` |
| Building (`kind=1`) | `barracks` | `4` | `3x3` (`192x176`) | `buildings/barracks/` (`lv1..5`, `damaged_lv1..5`) | `buildings/barracks/lv1` |
| Building (`kind=1`) | `farm` | `5` | `3x3` (`192x176`) | `buildings/farm/` (`lv1..5`, `wheat_0..1`, `damaged`) | `buildings/farm/lv1` |
| Building (`kind=1`) | `fishing_port` | `6` | `3x2` (`192x176`) | `buildings/fishing_port/` (`lv1..5`, `skiff_0..1`, `damaged`) | `buildings/fishing_port/lv1` |
| Building (`kind=1`) | `woodcutter` | `7` | `2x2` (`128x128`) | `buildings/woodcutter/` (`lv1..5`, `log_pile`, `damaged`) | `buildings/woodcutter/lv1` |
| Building (`kind=1`) | `miner` | `8` | `2x2` (`128x128`) | `buildings/miner/` (`lv1..5`, `stone_cart`, `damaged`) | `buildings/miner/lv1` |
| Building (`kind=1`) | `ancient_gold_mine` | `9` | `4x4` (`256x224`) | `buildings/ancient_gold_mine/` (`ruined`, `lv1..5`, `glint_0..1`, `damaged`) | `buildings/ancient_gold_mine/lv1` |
| Building (`kind=1`) | `archer_tower` | `10` | `2x2` (`128x128`) | `buildings/archer_tower/` (`base_lv1..5`, `turret_0..1`, `damaged`) | `buildings/archer_tower/base_lv1` |
| Building (`kind=1`) | `cannon` | `11` | `2x2` (`128x128`) | `buildings/cannon/` (`base_lv1..5`, `barrel_dir0..7`, `barrel_fire_0`, `damaged`) | `buildings/cannon/base_lv1` |
| Building (`kind=1`) | `mortar` | `12` | `3x3` (`192x176`) | `buildings/mortar/` (`base_lv1..5`, `tube_0..1`, `damaged`) | `buildings/mortar/base_lv1` |
| Building (`kind=1`) | `hut` | `13` | `2x2` (`128x128`) | `buildings/campaign_enemy/` (`hut`, `damaged_hut`) | `buildings/campaign_enemy/hut` |
| Building (`kind=1`) | `command_tent` | `14` | `3x3` (`192x176`) | `buildings/campaign_enemy/` (`command_tent`, `damaged_tent`) | `buildings/campaign_enemy/command_tent` |
| Building (`kind=1`) | `fortress_tent` | `15` | `3x3` (`192x176`) | `buildings/campaign_enemy/` (`fortress_tent`, `damaged_tent`) | `buildings/campaign_enemy/fortress_tent` |
| Unit (`kind=2`) | `hero` | `1` | `64x64` (`1.25x` render) | `units_player/hero/` (`tier1..3_{walk_0..3,attack_0..2,knockback_0..1}`) | `portrait_hero` |
| Unit (`kind=2`) | `swordsman` | `2` | `64x64` | `units_player/swordsman/` | `portrait_swordsman` |
| Unit (`kind=2`) | `knight` | `3` | `64x64` | `units_player/knight/` | `portrait_knight` |
| Unit (`kind=2`) | `spearman` | `4` | `64x64` | `units_player/spearman/` | `portrait_spearman` |
| Unit (`kind=2`) | `spartan` | `5` | `64x64` | `units_player/spartan/` | `portrait_spartan` |
| Unit (`kind=2`) | `archer` | `6` | `64x64` | `units_player/archer/` | `portrait_archer` |
| Unit (`kind=2`) | `crossbowman` | `7` | `64x64` | `units_player/crossbowman/` | `portrait_crossbowman` |
| Unit (`kind=2`) | `light_cavalry` | `8` | `96x64` | `units_player/light_cavalry/` | `portrait_light_cav` (alias) |
| Unit (`kind=2`) | `heavy_cavalry` | `9` | `96x64` | `units_player/heavy_cavalry/` | `portrait_heavy_cav` (alias) |
| Civilian (`kind=2`) | `chief` | `101` | `48x64` | `units_civilian/chief/` (`{walk_0..3,work_0..2,flee_0..1}`) | `portrait_chief` |
| Civilian (`kind=2`) | `builder` | `102` | `48x64` | `units_civilian/builder/` | `portrait_builder` |
| Civilian (`kind=2`) | `farmer` | `103` | `48x64` | `units_civilian/farmer/` | `portrait_farmer` |
| Civilian (`kind=2`) | `fisherman` | `104` | `48x64` | `units_civilian/fisherman/` | `portrait_fisherman` |
| Civilian (`kind=2`) | `gold_miner` | `105` | `48x64` | `units_civilian/gold_miner/` | `portrait_gold_miner` |
| Monster (`kind=3`) | `goblin_raider` | `1` | `64x64` | `units_monsters/goblin_raider/` (`{walk_0..3,attack_0..2,knockback_0..1}`) | `portrait_goblin_raider` |
| Monster (`kind=3`) | `goblin_slinger` | `2` | `64x64` | `units_monsters/goblin_slinger/` | `portrait_goblin_slinger` |
| Monster (`kind=3`) | `dire_wolf` | `3` | `96x64` | `units_monsters/dire_wolf/` | `portrait_dire_wolf` |
| Monster (`kind=3`) | `orc_brute` | `4` | `80x80` | `units_monsters/orc_brute/` | `portrait_orc_brute` |
| Monster (`kind=3`, Boss) | `siege_troll` | `5` | `128x128` (`1.5x` render) | `units_monsters/siege_troll/` | `portrait_boss_troll` (alias) |
| Monster (`kind=3`, Boss) | `armored_siege_troll` | `6` | `128x128` (`1.5x` render) | `units_monsters/armored_siege_troll/` | `portrait_armored_siege_troll` |
| Monster (`kind=3`, Boss) | `flame_siege_troll` | `7` | `128x128` (`1.5x` render) | `units_monsters/flame_siege_troll/` | `portrait_flame_siege_troll` |
| Monster (`kind=3`, Boss) | `siege_titan` | `8` | `160x160` (`1.5x` render) | `units_monsters/siege_titan/` | `portrait_boss_titan` (alias) |

Notes:
- **Building level limits:** `builder_hut`, `hut`, `command_tent`, `fortress_tent` have `has_levels=false` (Lv.1 only). `ancient_gold_mine` uses `state="ruined"` (`flags & bit2`, `hp_bp=0`) at TH1 before rebuild (`gold_mine_cap == 0`).
- **Unit tiers:** `max_unit_lv = 7` at TH5 (`game_config.json`): `Tier 1 = Lv 1..2`, `Tier 2 = Lv 3..4`, `Tier 3 = Lv 5..7`.
- **Crests (`game_config.json`):** `shield_01`, `axe_01`, `crown_01`, `wolf_01`, `tower_01`, `flame_01` → `ui/crests/crest_<id>.png`.
- **Shared states (`shared_states/`):** `scaffold_stage_{1,2,3}` (1x1 aliases) + `{1x1,2x2,3x2,3x3,4x4}` sized scaffolds & `rubble_{1x1,2x2,3x2,3x3,4x4}.png`.

### 2.2 CDRB `anim` Code, `type_id -> sprite_key`, & Renderer Data Map

| `kind` | Value | `anim = 0` | `anim = 1` | `anim = 2` | Notes |
| :---: | :--- | :--- | :--- | :--- | :--- |
| `1` | Building | `IDLE_ACTIVE` | `ATTACK_FIRE` (turrets) | `CONSTRUCTION_WORK` | Death (`hp_bp == 0` / `flags & bit2`): `ancient_gold_mine` at `lv=0` or `state==ruined` draws `ruined.png`; battle-destroyed draws `rubble_WxH`. |
| `2` | Unit (`1..9`) | `WALK` / `IDLE` | `ATTACK` | `KNOCKBACK` | Death (`hp_bp == 0` or missing from CDRB): `GhostCache` 400 ms `90°` tilt + alpha fade. |
| `2` | Civilian (`101..105`) | `WALK` / `IDLE` | `WORK` | `FLEE` (client-derived on raid) | Evacuates to Town Hall on `BASE -> RAID`/`LAN_ATTACK`. |
| `3` | Monster (`1..8`) | `WALK` / `IDLE` | `ATTACK` | `KNOCKBACK` | Death via `GhostCache` 400 ms fade. Bosses: `type_id 5..8` (`flags & bit4`). |
| `4` | Projectile | Static (`proj_*`) | — | — | `1=proj_arrow`, `2=proj_bolt`, `3=proj_sling_stone`, `4=proj_cannonball`, `5=proj_mortar_shell`. Rotated by `prev->curr` velocity angle. |
| `5` | FX | Static / Anim | — | — | `1=fx_shield_block`, `2=fx_hit_spark`, `3=fx_explosion_0..2` / `fx_smoke_0..2` / `fx_boss_slam`, `4=fx_rally_aura`, `5=fx_level_up_chevron`. |

**Renderer Data Map (per effect, OQ-011 client-side derivations):**
- **Melee lunge vector & turret aim angle (`cannon` `barrel_dir0..7`, `archer_tower` `flipX`):** Computed renderer-side from nearest live opposing entity (`kind` 2 vs 3 or building) within weapon range at `anim == 1` transition; fallback to entity facing/travel vector.
- **Spartan shield block / Hero Rally / `UNIT_LEVEL_UP` / Hit / Cleave / Mortar Blast:** Directly driven by `CDRB` `kind=5` records emitted by `battle.cpp` (`type_id 1..5`).
- **Hit flash (`100 ms`):** Driven by `hp_bp` decrease between consecutive `CDRB` snapshots (`kind 2/3` white tint; `kind 1` crimson tint).
- **Death fade (`400 ms`):** Driven by entity removal from `CDRB` or `hp_bp == 0` via `GhostCache`.
- **Civilian raid flee (`fx_alert_bang` + `flee_0..1` sprint):** Driven client-side on session transition into `RAID` or incoming battle.
- **Post-raid auto-repair (`fx_repair_sparkle`):** Driven client-side for `400 ms` on `RAID -> BASE` transition.
- **Scaffold stage (`1..3`):** Derived from `EngineHost.queue` active project `(1 - remaining/total)`; defaults to stage `2` if project entry unavailable.
- **Game-speed model (`EngineHost.kt:694`):** Both 1x and 2x run on the `50 ms` (`20 Hz`) sim timer; `2x` calls `NativeEngine.battleStep(handle, 2)` per timer tick. Sub-tick interpolator tracks actual `RenderBuffer` swap intervals via EMA clamped `[10 ms, 100 ms]` and freezes `alpha` while `_battlePaused` or backgrounded.

### 2.3 Reserved Assets Registry (`usage: "reserved"`)
- `fx_campfire_0`, `fx_campfire_1`: Campfire prop frames (awaiting static world prop placement table in future spec slice; reserved).
- All entities & UI files listed in §2.1 exist in `app/src/main/assets/` and are validated by `AssetIntegrityTest`.

### 2.4 Screen-to-REF Mapping
- **`REF-01`:** `MainBaseScreen` (`StatusBadgePill`, `ResourcePillBar`, `ThumbActionButton`, `ContextualBuildingBar`)
- **`REF-02`:** `ChiefRegistrationModal` (`ParchmentBannerHeader`, dice inputs, 6 crests, `TactileBevelButton`)
- **`REF-03`:** `BuildQueueDrawer` (`BuilderProgressCard`, upcoming queue cards)
- **`REF-04`:** `CampaignMapScreen` + `PreBattleScoutDrawer` (illustrated 4-act world map, boss crowns, 3-star badges)
- **`REF-05`:** `ArmyScreen` (3 tabs, Hero banner, Veteran cards, radial healing overlays)
- **`REF-06`:** Unit & building level/tier/destruction sprites (`atlas_units`, `atlas_world`)
- **`REF-07`:** Building idle/firing/scaffold/damage/rubble states (`atlas_world`)
- **`REF-08`:** Non-combat civilian sprites & animations (`units_civilian`, `IsoRenderer`)
- **`REF-09`:** `BattleHudScreen` + combat unit strips + deployment perimeter + Hero Rally FX
- **Screens without a `REF-xx` mockup (styled via `TactileComponents` + tokens + `strings.xml`):**
  - `SplashLoaderScreen`, `CompactSpinnerOverlay`, `BuildMenuSheet`, `BuildingInfoSheet`, `LanDrawer`, `VisitOverlay`, `BattleResultModal`, `SettingsScreen`, `BaseDialogs` (`WelcomeBackDialog`, `CorruptSaveDialog`, `PausedBattleDialog`, `ResumeCheckpointDialog`, `RaidOverlay`), `UpdateDialog`, and `WorldFloatingPopupsOverlay`.

---

## 3. Budgets & Target Test Environment
- **APK Size Limit:** `<= 60 MB` (`github` & `play`, debug & release, `SPEC §31.1`).
- **Frame & Draw Budget:** `>= 55 FPS` average and `<= 40` GL draw calls/frame on reference scene; peak texture+bitmap memory `<= 160 MB`.
- **Atlas Budget:** `<= 2048x2048` premultiplied-alpha PNG, `2 px` extrusion, `<= 90%` occupancy.
- **Reference Emulator AVD:** `CubeMastery_API35` (Android 15 AVD installed on host).

---

## 4. Acceptance Criteria Checklist
- [x] §2.4 Preflight tables verified against `SPEC.md`, `DESIGN.md`, `game_config.json`, `campaign_levels.json`, `battle.cpp`, and `engine.cpp` (`OQ-009`–`OQ-011` recorded).
- [x] `tools/generate_rich_assets.py` generates all straight-alpha assets, premultiplied atlases (`<= 2048x2048`, `<= 90%` occupancy), `ui/ui_manifest.json`, SHA-256 manifest, and contact sheets cleanly.
- [x] Pure Kotlin interpolation, animation state machine, ghost cache, depth sorter, walk bounce, and sprite mapper implemented and green in JUnit 5.
- [x] OpenGL ES 3.0 `AssetAtlasLoader`, `SpriteBatch`, and `IsoRenderer` implement OTA atomic atlas overrides, premultiplied alpha blending, 4-pass Painter's order, and floating popup projection without modifying C++ simulation or `CDRB`.
- [x] All Compose screens use `TactileComponents`, `AssetUiBitmapCache`, `DESIGN.md` tokens, and `strings.xml` (`NoHardcodedUiTest` green).
- [x] `versionCode = 2`, `versionName = "1.1.0"`; `playRelease` merged manifest omits `REQUEST_INSTALL_PACKAGES` and sets `android:usesCleartextTraffic="false"`.
- [x] `ctest` (`53/53`), Gradle Debug & Release builds (both flavors), JUnit 5 (`github` & `play`), and Android Lint green; APK `<= 60 MB`.
- [x] Visual acceptance contact sheets, `CubeMastery_API35` screenshots, animation recording, and `ClashDevPerf` FPS/draw-call/RAM numbers recorded below prior to user confirmation.

---

## 5. Verification Results

- **C++17 Core (`build/host`):** `ctest --test-dir build/host --output-on-failure` -> `53/53` passed (`0` failed, `5.67 s`); `core/`, `app/src/main/assets/game_config.json`, and `app/src/main/assets/campaign_levels.json` remain untouched vs `main`.
- **Android Gradle Build, JUnit 5 & Lint (`github` & `play`):**
  - `:app:assembleGithubDebug`, `:app:assemblePlayDebug`, `:app:assembleGithubRelease`, `:app:assemblePlayRelease`, `:app:testGithubDebugUnitTest`, `:app:testPlayDebugUnitTest`, `:app:lintGithubDebug`, `:app:lintPlayDebug` all succeeded cleanly (`0` errors, `0` warnings).
  - `testGithubDebugUnitTest`: `17` suites, `52` tests, `0` failures, `0` skipped.
  - `testPlayDebugUnitTest`: `17` suites, `52` tests, `0` failures, `0` skipped.
- **APK Sizes (`<= 60 MB` limit, `SPEC §31.1`):**
  - `app-github-debug.apk`: `50.22 MB` (`52,663,199` bytes)
  - `app-play-debug.apk`: `50.22 MB` (`52,662,583` bytes)
  - `app-github-release-unsigned.apk`: `35.18 MB` (`36,888,480` bytes)
  - `app-play-release-unsigned.apk`: `35.18 MB` (`36,887,908` bytes)
- **`playRelease` Merged Manifest (`app/build/intermediates/merged_manifests/playRelease/processPlayReleaseManifest/AndroidManifest.xml`):**
  - `android:versionCode="2"`, `android:versionName="1.1.0"`
  - `android:usesCleartextTraffic="false"` present
  - `REQUEST_INSTALL_PACKAGES` completely absent
- **Texture Atlases (`SPEC §31.1` budget `<= 2048x2048`, `<= 90%` occupancy):**
  - `atlas_world`: `2048x2048`, `52.45%` occupancy (`1,135 KB`)
  - `atlas_units`: `2048x1024`, `67.91%` occupancy (`1,192 KB`)
  - Total `app/src/main/assets/` size: `6.37 MB` (`606` straight-alpha PNGs + `ui/ui_manifest.json` + atlases)
- **Emulator Runtime (`CubeMastery_API35`, `1280x720` @ `320 dpi`):**
  - `ClashDevPerf` (Battle): `fps=56..60`, `drawCalls=5`, `missingKeys=0`, `entities=8`
  - `ClashDevPerf` (Base): `fps=55..60`, `drawCalls=9`, `missingKeys=0`
  - `dumpsys meminfo dev.clashdev.game`: `TOTAL PSS: 106,011 KB` (`~103.5 MB`, budget `<= 160 MB`)
- **Contact Sheets:**
  - [buildings_lv1_to_5.png](v1-1-0-ui-ux-and-asset-overhaul/contact_sheets/buildings_lv1_to_5.png)
  - [units_player_tiers.png](v1-1-0-ui-ux-and-asset-overhaul/contact_sheets/units_player_tiers.png)
  - [monsters_and_bosses.png](v1-1-0-ui-ux-and-asset-overhaul/contact_sheets/monsters_and_bosses.png)
  - [civilians_and_props.png](v1-1-0-ui-ux-and-asset-overhaul/contact_sheets/civilians_and_props.png)
  - [ui_icons_crests_portraits.png](v1-1-0-ui-ux-and-asset-overhaul/contact_sheets/ui_icons_crests_portraits.png)
- **Emulator Screenshots & Battle Recording:**
  - [01_onboarding_registration.png](v1-1-0-ui-ux-and-asset-overhaul/screenshots/01_onboarding_registration.png)
  - [02_main_base_hud.png](v1-1-0-ui-ux-and-asset-overhaul/screenshots/02_main_base_hud.png)
  - [03_army_modal.png](v1-1-0-ui-ux-and-asset-overhaul/screenshots/03_army_modal.png)
  - [04_campaign_map.png](v1-1-0-ui-ux-and-asset-overhaul/screenshots/04_campaign_map.png)
  - [05_battle_hud.png](v1-1-0-ui-ux-and-asset-overhaul/screenshots/05_battle_hud.png)
  - [battle_clip.mp4](v1-1-0-ui-ux-and-asset-overhaul/screenshots/battle_clip.mp4)
