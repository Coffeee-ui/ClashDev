# DESIGN.md — ClashDev Master UI/UX & Visual Architecture Specification (v1.3 — Unified Edition with Mockup Cross-References)

> **Authority Order (`AGENTS.md`):** 1. `AGENTS.md` > 2. `docs/SPEC.md` (rules, math, data, protocols) > 3. **`DESIGN.md` (this document — visual tokens, UI/UX components, layouts, animation state machines, battlefield interaction rules, and visual reference mapping)** > 4. `docs/srs/<feature>.md`.
> **Rule:** `DESIGN.md` owns **appearance, layout, animation frames, and touch ergonomics**. Where any visual behavior touches simulation rules, `docs/SPEC.md §17–30` wins. Every Jetpack Compose screen must reference the tokens in §2—hard-coded hex colors, font sizes, or dp literals are prohibited (`AGENTS.md §6`).

---

## Table of Contents
1. [Visual Direction, Theme Identity & Mockup Reference Index](#1-visual-direction-theme-identity--mockup-reference-index)
2. [Design Tokens (Color, Typography, Spacing, Elevation & Shapes)](#2-design-tokens-color-typography-spacing-elevation--shapes)
3. [Android Landscape Layout, Safe Zones & Ergonomics](#3-android-landscape-layout-safe-zones--ergonomics)
4. [Core Compose UI Component Library](#4-core-compose-ui-component-library)
5. [Screen-by-Screen Composition & State Rules (`SPEC §30.1`)](#5-screen-by-screen-composition--state-rules-spec-301)
6. [Two-Tier Loading UI & First-Launch Onboarding](#6-two-tier-loading-ui--first-launch-onboarding)
7. [OpenGL ES 3.0 `CDRB` Render Buffer & 4-Pass `SpriteBatch` Pipeline (`SPEC §29.4`)](#7-opengl-es-30-cdrb-render-buffer--4-pass-spritebatch-pipeline-spec-294)
8. [Streamlined 3-State NPC Animation State Machine & Level Tiers](#8-streamlined-3-state-npc-animation-state-machine--level-tiers)
9. [Non-Combat NPC & Building Interactions (Construction, Harvesting & Raid Evacuation)](#9-non-combat-npc--building-interactions-construction-harvesting--raid-evacuation)
10. [Combat Unit Animations & Building/Wall Attack Interactions](#10-combat-unit-animations--buildingwall-attack-interactions)
11. [Building Animation States, Turret Firing & Destruction Progression](#11-building-animation-states-turret-firing--destruction-progression)
12. [Troop Placement & Deployment Mechanics (Campaign & LAN Attack)](#12-troop-placement--deployment-mechanics-campaign--lan-attack)
13. [Texture Atlas Packing (`2048 × 2048`) & Procedural `PlaceholderSprites` (`SPEC §30.7`)](#13-texture-atlas-packing-2048--2048--procedural-placeholdersprites-spec-307)
14. [Accessibility, Colorblind Mode & Haptic/Audio Cues (`SPEC §30.4–30.5`)](#14-accessibility-colorblind-mode--hapticaudio-cues-spec-304305)

---

## 1. Visual Direction, Theme Identity & Mockup Reference Index

* **Aesthetic Pillar ("Tactile Stone & Gilded Parchment"):** High-contrast dark slate HUD panels framed by warm brushed-gold bevels (`#D4A843`) and crisp parchment headers, floating cleanly over a sunlit, saturated `2.5D` isometric world (`64 × 32 px` diamond tiles).
* **Clarity Over Clutter:** World terrain uses soft, readable low-frequency textures so combat silhouettes, wall gaps, Mortar splash rings, and `Lv.X` veteran badges stand out immediately on 6-inch mobile screens.
* **Zero External Assets Required at Boot (`SPEC §30.7`):** Every UI icon uses crisp vector drawables (`res/drawable/ic_*.xml`), and the OpenGL ES 3.0 renderer ships with procedural `PlaceholderSprites` overridden automatically when PNG atlases exist in `assets/sprites/`.

### 1.1 Visual Reference Index (`ClashDev_UI_and_Asset_Mockups.zip`)
All visual reference boards in `docs/mockups/` (packaged in `ClashDev_UI_and_Asset_Mockups.zip`) serve as the authoritative visual baseline for Compose styling, sprite proportions, and world-space feedback:

| Reference ID | Archive Filename | Primary Design Sections | Visual Scope & Contextual Details |
| :---: | :--- | :--- | :--- |
| **`REF-01`** | `01_Main_Base_HUD_Mockup.png` | `§2`, `§3`, `§4`, `§5.1` | Full-bleed `40×40` isometric base map (grassland, coastline Fishing Port, forest Woodcutter, stone quarry Miner, ruined/active Gold Mine, multi-builder scaffolding), top-left status pills (`TH Lv.2`, `Builders: 2/3`, `Queue: 1/2`, `Raid in: 12:20` + `Call Early!`, cyan `LAN: 1 Nearby`), top-right tabular resource pills, and `56.dp` bottom thumb buttons (`Edit Base`, `Army`, `Build`, `Attack`). |
| **`REF-02`** | `02_First_Launch_Registration_Modal.png` | `§4`, `§6.2` | Centered dark slate modal (`#18202C`) with brushed gold bevels (`#D4A843`) and parchment scroll banner (`WELCOME TO YOUR NEW VILLAGE!`) over blurred starter village; `Chief Name` & `Village Name` inputs with `[Dice]` randomizer buttons, 6 Banner Crest tiles (`shield_01` selected with gold glow), cyan LAN discovery checkbox, and emerald `FOUND VILLAGE` CTA (`#2E9E5B`). |
| **`REF-03`** | `03_Multi_Builder_Upgrade_Queue_Drawer.png` | `§4`, `§5.3` | Right-anchored slide-over `BuildQueueDrawer` (`Slots: 1/2` header, close `X` button), `ACTIVE PROJECTS` card (`Farm Lv.2 -> Lv.3`, `04m 31s` amber progress bar, `Chief` + `B1` avatars, `1.77x SPEED` badge, `+ Add Builder` & `Finish 2 Gold` buttons), and `UPCOMING QUEUE` card (`#1 Archer Tower Lv.1 -> Lv.2`, resource costs, `Target Builders: [-] 2 [+]`, `Move Up`, and `Cancel (100% Refund)`). |
| **`REF-04`** | `04_Campaign_World_Map_1_to_20.png` | `§5.5` | Illustrated 4-Act progression path (**Act I: Goblin Outskirts 1–5**, **Act II: Iron Foothills 6–10**, **Act III: Scorched Badlands 11–15**, **Act IV: Obsidian Throne 16–20**) with 3-star node badges, gold-crowned skull Boss nodes on **Levels 5, 10, 15, 20**, top star counter (`15 / 60`), and right-anchored Pre-Battle Scout Drawer (`STAGE 6: GUNPOWDER RIDGE`, enemy defense/monster cards, 3-star loot chips, emerald `BATTLE!` button). |
| **`REF-05`** | `05_Barracks_and_Veteran_Troop_XP_Modal.png` | `§4`, `§5.4` | Full-screen `ARMY & BARRACKS` modal (`Housing: 18/25`, `Food: 3,100`), 3 category tabs (`Train Troops`, `Veteran Roster & XP`, `Workers`), gold-trimmed `HERO COMMANDER` banner (`Hero Lv.3`, HP/DMG stats, `540 / 613` blue XP bar, `Train w/ Gold` button), and `VETERAN SQUAD ROSTER` cards (`Spartan Lv.3 x4`, `Crossbowman Lv.2 x3` with radial `HEALING (00:42)` pill, `Swordsman Lv.1 x6`, `Light Cavalry Lv.2 x2`). |
| **`REF-06`** | `06_2D_Isometric_Sprite_Sheet_and_Unit_Inspector.png` | `§8.2`, `§13` | Player troop isometric silhouettes (`Swordsman`, `Spartan`, `Crossbowman`, `Knight`, `Light Cavalry`, `Hero Commander`), 3-tier armor/equipment progression (`Tier 1 Recruit` -> `Tier 3 Veteran` -> `Tier 5 Elite` gold filigree), pose keyframes, and building destruction progression (`Intact 100%` -> `Damaged 50%` -> `Destroyed 0%` rubble). |
| **`REF-07`** | `07_Building_Animation_and_Structural_States.png` | `§11`, `§13.2` | 3-stage construction progression (`0% Foundation` -> `50% Scaffolding` -> `100% Complete` gold star pop), `Ruined Gold Mine` collapsed shaft, idle production FX (`Town Hall` brazier/smoke, `Farm & Woodcutter` wheat/logs, `Fishing Port` pier/skiff, `Ancient Gold Mine` gold cart/lantern), defense firing (`Archer Tower` bow, `Cannon` muzzle blast, `Mortar` shell arc), and `Post-Raid Auto-Repair` green/gold sparkle sweep. |
| **`REF-08`** | `08_Non_Combat_NPC_and_Building_Interactions.png` | `§8.1`, `§9` | Civilian 3-state sprite strips (`Walk 4f / Work 4f / Flee 3f`) for `Chief`, `Builder`, `Farmer`, `Fisherman`, and `Gold Miner`; multi-builder assignment & upgrade completion jump celebration; Farm/Mine harvesting routines; and `Raid Alarm Triggered!` (`"!"` panic startle -> sprint into `Town Hall` shelter). |
| **`REF-09`** | `09_Combat_Unit_Animations_and_Building_Attacks.png` | `§8.1`, `§10`, `§12` | Combat 3-state strips (`Walk/Charge 4f`, `Attack/Shoot 4f`, `Mortar Knockback Hop 3f`) for `Swordsman`, `Spartan`, `Crossbowman/Archer`, and `Light Cavalry`; melee wall siege with wood/stone splinters, ranged volley over walls, `Siege Troll Boss` wall smash (`-85`), and `Hero Commander Golden Rally` (`6.0-tile` golden shockwave aura). |

---

## 2. Design Tokens (Color, Typography, Spacing, Elevation & Shapes)

Implement these exact tokens inside `dev.clashdev.game.ui.theme` (`ClashDevColors`, `ClashDevTypography`, `ClashDevDimens`, `ClashDevShapes`) to match `REF-01` through `REF-05`.

### 2.1 Color Palette (`ClashDevColors`)
| Token Name | Hex | Role & Semantic Usage (Visual Reference) |
| :--- | :---: | :--- |
| `surfaceCanvas` | `#0F141C` | App window background, splash backdrop, letterbox fill |
| `surfacePanel` | `#18202C` | Primary modal, drawer, and dialog background (`94%` alpha over world; `REF-02`, `REF-03`, `REF-05`) |
| `surfaceCard` | `#222D3D` | Elevated card background (Build items, Troop squads, LAN peer cards; `REF-03`, `REF-05`) |
| `surfaceCardMuted` | `#161D27` | Disabled/locked card or exhausted squad card (`45%` content alpha; `REF-04` locked nodes) |
| `borderDefault` | `#334155` | Standard `1.5.dp` card and divider stroke |
| `borderGold` | `#D4A843` | Primary panel trim, Hero card border, selected tab border (`2.dp`; `REF-02`, `REF-05`) |
| `textPrimary` | `#F4F6F9` | Primary headings, resource numbers, active button labels |
| `textSecondary` | `#94A3B8` | Subtitles, hourly rates (`+120/hr`), secondary descriptions |
| `textOnGold` | `#1A1408` | Dark ink used on gold/amber badges and buttons for `>= 7:1` contrast (`REF-01` `Call Early!`) |
| `accentPrimary` | `#2E9E5B` | Emerald green: **Confirm**, **Found Village** (`REF-02`), **Battle!** (`REF-04`), valid placement, intact HP |
| `accentPrimaryPressed` | `#237A46` | Pressed state for primary emerald actions |
| `accentGold` | `#F5B82E` | **Gold** resource, Star ratings (`REF-04`), Hero Rally ready (`REF-09`), Boss crown, completion burst (`REF-07`) |
| `accentAmber` | `#E68A1E` | Active upgrade progress bars, multi-builder speedup badges (`1.77x`; `REF-03`) |
| `accentDanger` | `#D94343` | **Cancel/Retreat**, invalid placement, Raid countdown alert (`REF-01`), Boss warning, deploy border |
| `accentLan` | `#1CC6DC` | **Wi-Fi / LAN Multiplayer** active pill (`REF-01`), peer badges, shield indicator |
| `accentXp` | `#3B82F6` | **Veteran Battle XP** progress bars and level-up chevrons (`REF-05`) |
| `resWood` | `#A97142` | Wood resource icon tint & badge accent (`REF-01`) |
| `resStone` | `#94A3B8` | Stone resource icon tint & badge accent (`REF-01`) |
| `resFood` | `#EAB308` | Food resource icon tint & badge accent (`REF-01`) |
| `resGold` | `#F5B82E` | Gold resource icon tint & badge accent (`REF-01`) |

### 2.2 Typography (`ClashDevTypography`)
All text scales dynamically with `settings.text_scale ∈ {100, 115, 130}` (`SPEC §30.4`).
* **`displayTitle` (`22.sp`, Bold, `1.15` line-height):** Modal titles (`REF-02`, `REF-05`), Splash title, Victory/Defeat headers.
* **`sectionHeader` (`15.sp`, SemiBold, uppercase tracking `+0.5.sp`):** Drawer section dividers (`ACTIVE PROJECTS`, `UPCOMING QUEUE`, `VETERAN SQUAD ROSTER`; `REF-03`, `REF-05`).
* **`cardTitle` (`14.sp`, SemiBold):** Building names, troop names, peer village names.
* **`bodyRegular` (`13.sp`, Normal):** Descriptions, disabled reasons, tips, permission rationales.
* **`hudCounter` (`13.sp`, Bold, `fontFeatureSettings = "tnum"`):** Tabular numerals for Wood/Stone/Food/Gold (`REF-01`), timers (`12:20`), destruction `%`, and `Lv.X` badges so numbers never jitter when ticking.
* **`microBadge` (`11.sp`, Bold, `tnum`):** Used/limit pills (`2/3`), star counts, and troop remaining badges (`x4`; `REF-05`).

### 2.3 Spacing, Sizing & Shape Tokens (`ClashDevDimens` & `ClashDevShapes`)
* **Grid Unit:** `4.dp` base (`xs = 4.dp`, `sm = 8.dp`, `md = 12.dp`, `lg = 16.dp`, `xl = 24.dp`).
* **Touch Targets (`SPEC §30.2`):**
  * `thumbButtonSize = 56.dp` (all bottom-left and bottom-right primary HUD buttons & Battle cards; `REF-01`).
  * `minTouchTarget = 48.dp` (all modal buttons, steppers, tabs, close icons).
* **Corner Radii (`ClashDevShapes`):**
  * `pill = RoundedCornerShape(50)` (Top HUD status & resource pills; `REF-01`).
  * `card = RoundedCornerShape(10.dp)` (Drawer cards, troop cards, peer cards; `REF-03`, `REF-05`).
  * `modal = RoundedCornerShape(16.dp)` (Centered dialogs, Registration scroll, Welcome Back modal; `REF-02`, `REF-05`).
  * `drawer = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)` (Right-anchored slide-over drawers; `REF-03`, `REF-04`).

---

## 3. Android Landscape Layout, Safe Zones & Ergonomics

* **Fixed Landscape Orientation (`16:9` to `20:9`):**
  * Wrap all HUD overlays in `Modifier.windowInsetsPadding(WindowInsets.safeDrawing)` plus `24.dp` horizontal edge padding so display cutouts and gesture bars never obscure resource counters or corner buttons (`REF-01`).
* **Thumb-Zone Ergonomic Map (`REF-01`):**
  * **Top Strip (`y = 8.dp..84.dp`):** Strictly non-interactive telemetry or secondary status pills (`TH Lv`, `Builders`, `Queue`, `Raid Timer`, `LAN Pill`, `Resources`, `Settings`).
  * **Bottom-Left Corner:** `Edit Base` (`REF-01`) or `Hero Rally Skill` + `Retreat` (Battle mode).
  * **Bottom-Right Corner:** Primary action dock (`Army`, `Build`, `Attack` in Base mode; `REF-01`) or horizontal `BattleTroopCard` strip (Battle mode).
  * **Center Viewport (`100%` full-bleed):** Unobstructed `GLSurfaceView` (`IsoRenderer`) for single-finger pan, two-finger pinch zoom (`0.5×–2.0×`), and tap selection.

---

## 4. Core Compose UI Component Library

| Component | Visual Spec & States (Mockup Reference) |
| :--- | :--- |
| **`ResourcePillBar`** | 4 horizontal dark pills (`surfacePanel` + `1.dp borderDefault`) with resource icon + `hudCounter` value (`REF-01` top-right). Tapping toggles an inline sub-label showing hourly rate (`+144/hr`) from `economy.ratePerHourMilli`. |
| **`StatusBadgePill`** | Compact `36.dp`-tall pill (`borderGold` for TH/Builders; pulsing `accentDanger` for `Raid Ready!`/`Boss Wave!`; `accentLan` glow for `LAN: 1 Nearby`; `REF-01` top-left). |
| **`ThumbActionButton`** | `56.dp × 56.dp` rounded-square (`12.dp` radius) tactile stone button with `2.dp borderGold`, `28.dp` vector icon, and `microBadge` label anchored at bottom (`REF-01` bottom corners). |
| **`TactilePrimaryButton`** | `48.dp`-tall button (`accentPrimary` fill, `1.5.dp` top inner highlight, `textPrimary` bold label; `REF-02` `FOUND VILLAGE`, `REF-04` `BATTLE!`). Disabled state uses `surfaceCardMuted` + `textSecondary` and displays the exact `SPEC §28.2` reason string below. |
| **`BuilderProgressCard`** | Displays building icon, `Name Lv.X -> Lv.Y`, `accentAmber` progress bar, live countdown (`04m 31s`), assigned builder avatars (`Chief`, `B1` + `1.77x SPEED` badge), `[+ Add Builder]`, `[Finish 2 Gold]`, and `[Cancel]` (`REF-03`). |
| **`BattleTroopCard`** | `64.dp × 76.dp` card (`>= 56.dp` target) showing unit portrait, top-left `Lv.X` badge (`accentXp`), and bottom-right `xN` count (`REF-05` squad cards). **Selected state:** elevates `8.dp` upward with a `2.dp accentPrimary` border. **Depleted (`x0`):** dims to `45%` alpha. |

---

## 5. Screen-by-Screen Composition & State Rules (`SPEC §30.1`)

1. **Main Base HUD (`MainBaseScreen` — `REF-01`):**
   * Top-left: `[TH Lv.X]`, `[Builders: used/total]`, `[Queue: waiting/slots]` (tapping opens `BuildQueueDrawer`), `[Raid in: MM:SS]` + `[Call Early!]` (enabled after `300 s`), and conditional `[LAN: X Nearby]` cyan pill.
   * Top-right: `ResourcePillBar` + `[Settings]` icon button (`48.dp`).
   * Contextual Selection Bar (appears at bottom center when a placed building is tapped): Building Name/Lv, HP bar, `[Info]`, `[Upgrade]`, `[+Add Builder]` (if active), `[Workers]` (Farm/Port/Gold Mine), `[Train]` (Barracks).
2. **Build Menu Bottom Sheet (`BuildMenuSheet`):**
   * 5 category tabs (`Resource`, `Military`, `Defense`, `Walls`, `Other`). Each card shows `used/limit` (`SPEC §3.1`), 4-resource cost chips, build time, and exact lock/limit reason if disabled. Selecting an item enters **Placement Ghost Mode** (`Green ✓` / `Red ✗` footprint + `[Confirm]` / `[Cancel]`, or drag-line mode for Walls).
3. **Multi-Builder & Upgrade Queue Drawer (`BuildQueueDrawer` — `REF-03`):**
   * Right-anchored `360.dp`-wide slide-over panel (`drawer` shape) showing header `Slots: waiting/capacity`, **Active Projects** list (`[+ Add Builder]`, `[Finish X Gold]`, `[Cancel 75%]`), and **Upcoming Queue** list (`Target Builders: [-] N [+]`, `[Move Up]`, `[Cancel 100%]`).
4. **Army & Barracks Screen (`ArmyScreen` — `REF-05`):**
   * Full modal with `Housing: used/max` bar and 3 tabs:
     * **Train Troops:** Unit cards (`+1` / `+5` queue buttons, Barracks unlock badges) + active Barracks queue strip (`[Finish X Gold]`, `[Cancel]`).
     * **Veteran Roster & XP:** Highlighted **Hero Commander** card (`[Train w/ Gold]` at `20 XP/Gold`) + grouped `(type, level)` troop cards with `accentXp` progress bars and radial `HEALING (MM:SS)` overlays (`REF-05`).
     * **Workers:** Hire/assign/upgrade slots for `Farmer`, `Fisherman`, and `Gold Miner` (`1–5` slots gated by Ancient Gold Mine level).
5. **Campaign Map (`CampaignMapScreen` — `REF-04`):**
   * Horizontal scrolling 4-Act illustrated trail (**Levels 1–20**). Nodes show `1–3` gold stars (`accentGold`), lock icons, and oversized crowned skull badges on **Boss Levels 5, 10, 15, and 20**. Tapping a node opens the right-anchored **Pre-Battle Scout Drawer** (enemy defenses, monsters, 3-star loot, `[BATTLE!]`).
6. **LAN Nearby Drawer & Visit View (`LanDrawer` / `VisitOverlay`):**
   * Lists mDNS peers + `[Manual Connect (IP:Port)]` fallback. Each peer card shows Crest, Chief/Village name, TH level, BDS score, active Shield countdown (`🛡 MM:SS`), `[Visit]`, and `[Attack]`. Visit view renders a read-only camera over the peer's base with 4 preset emote buttons (`SPEC §27.4 emotes`) and `[Leave]`.
7. **Battle HUD & Post-Battle Summary (`BattleHudScreen` / `BattleResultModal`):**
   * Top-left: Stage/Peer title, `Destruction: XX%` + 3 live star icons (`★`), `[Retreat]`. Top-right: `03:00` countdown + `[1x / 2x]` speed toggle (`20 Hz` vs `40 Hz`). Bottom: `[Hero Rally Skill]` circular button + `BattleTroopCard` dock.
   * **Post-Battle Modal:** Displays earned stars, loot gained/plundered, troop survival/loss breakdown, Veteran XP bars with `UNIT_LEVEL_UP` highlights, and `[Continue]` (`COMMIT_BATTLE`).

---

## 6. Two-Tier Loading UI & First-Launch Onboarding

### 6.1 Two-Tier Loading UI (`SPEC §12.2`)
1. **Full-Screen Illustrated Splash / Battle Transition Loader (`SplashLoaderScreen`):**
   * Used on **Cold Boot** and **Entering/Exiting Battles**. Driven by real async milestones (`0–25%` JSON/Save load → `25–50%` Offline Tick resolution → `50–85%` Sprite Atlas & Audio load → `85–100%` `40×40` A* grid bake), rotating tactical tips, and a `400 ms` minimum hold + `200 ms` fade to prevent flicker.
2. **Compact Non-Blocking Spinner Overlay (`CompactSpinnerOverlay`):**
   * Used for **LAN Snapshot Sync (`< 15 KB`)** with a rotating cyan shield icon, `"Connecting to [Village]..."`, `[Cancel]`, and a `5,000 ms` timeout (`SPEC §25.2`).

### 6.2 First-Launch Registration & 3-Step Tutorial (`SPEC §11` & `REF-02`)
* When `player_save.json` is absent, displays `ChiefRegistrationModal` (`REF-02`) over the blurred starter village:
  1. **Chief Name (`3–16` chars)** + `[Dice]` randomizer.
  2. **Village Name (`3–20` chars)** + `[Dice]` randomizer.
  3. **6 Banner Crests (`SPEC §27.4` & `REF-02`):** `shield_01`, `axe_01`, `crown_01`, `wolf_01`, `tower_01`, `flame_01`.
  4. **Auto Wi-Fi LAN Toggle:** Checked by default (triggers `ACCESS_LOCAL_NETWORK` on Android 17+ / API 37).
* Followed by a skippable **3-Step Guided Tutorial** (`[Skip Tutorial]` top-right): (1) Assign Farmer → (2) Place free Lv.1 Archer Tower → (3) Repel scripted 3-Goblin scout raid.

---

## 7. OpenGL ES 3.0 `CDRB` Render Buffer & 4-Pass `SpriteBatch` Pipeline (`SPEC §29.4`)

Each frame, `IsoRenderer` reads the `64 KB` little-endian `ByteBuffer` filled by `NativeEngine.fillRenderBuffer(h, buf)` (`32 bytes` per entity):
* **Record Layout:** `u32 id` (`0`), `u16 kind` (`4`: `1=Building, 2=Unit, 3=Monster, 4=Projectile, 5=FX`), `u16 type_id` (`6`), `i32 x_mt` (`8`), `i32 y_mt` (`12`), `u16 w_tiles` (`16`), `u16 h_tiles` (`18`), `u16 hp_bp` (`20`), `u8 level` (`22`), `u8 team` (`23`), `u8 state` (`24`), `u8 anim` (`25`), `u16 flags` (`26`: `bit0=selected, bit1=constructing, bit2=destroyed, bit3=hero, bit4=boss, bit5=burning`), `u32 pad` (`28`).
* **Isometric Projection (`SPEC §30.7`):** `tileX = x_mt / 1000f`, `tileY = y_mt / 1000f`, `worldPxX = (tileX - tileY) * 32f`, `worldPxY = (tileX + tileY) * 16f` (`64 × 32 px` diamond at `1.0×` zoom). Interpolate position between `prevTick` and `currTick` (`50 ms` tick) using `alpha = clamp((nowMs - tickStartMs) / 50f, 0f, 1f)`.

### 4-Pass Painter's Algorithm (`60 FPS` Target, `<= 4 ms` CPU Submit)
1. **Pass 1 — Terrain & Ground Decals (`atlas_world`):** `40 × 40` terrain tiles (`Grass`, `Forest`, `Rock`, `Water`, `Shore`, `Gold Vein`), destroyed building rubble (`flags & bit2`), placement grid (`Green ✓` / `Red ✗`), and the red dashed deploy perimeter.
2. **Pass 2 — Depth-Sorted Entities (`atlas_world` + `atlas_units`):** Sort all non-destroyed buildings, units, and monsters by `depthKey = (x_mt + w_tiles * 500) + (y_mt + h_tiles * 500)` (tie-break by ascending `id`). Render ground drop shadow (`alpha = 0.28`) beneath each sprite.
3. **Pass 3 — Aerial Projectiles & FX (`atlas_units`):** Arrows, crossbow bolts, cannonballs, parabolic Mortar shells (`zOffset = 4 * h * t * (1 - t)`), Hero Rally rings, cleave shockwaves, and burn embers.
4. **Pass 4 — World Micro-HUD Overlays:** Floating HP bars (`28.dp × 4.dp` units, `44.dp × 5.dp` buildings; shown only when `hp_bp < 10000` or `flags & bit0`), `Lv.X` veteran badges, and floating `+XP` / damage numbers.

---

## 8. Streamlined 3-State NPC Animation State Machine & Level Tiers (`REF-06`, `REF-08`, `REF-09`)

All NPCs (Combat Troops, Hero, Monsters, Chief, Builders, and Resource Workers) use **only 3 animation states** (`11 total frames` per NPC) to minimize sprite sheet size while keeping combat and worker feedback crisp:

| `anim` ID | State Name | Frames | Cadence (`50 ms`/tick) | Behavior Across Combat & Non-Combat NPCs (`REF-08`, `REF-09`) |
| :---: | :--- | :---: | :---: | :--- |
| `0` | `WALK` | `4` | `3 ticks / frame` (`150 ms`) | Loops `0..3` during A* movement, patrols, or raid evacuation. When stationary (`speed == 0`), clamps to **Frame `0`** as a standing idle/guard pose (phase-offset by `id % 4`). |
| `1` | `ATTACK` | `4` | Scaled to `atk_spd` (or `150 ms` work) | **Combat & Work:** Frame `2` (`50%` mark) syncs with melee hit, projectile spawn, Hero Rally/Titan Slam cast, or Builder/Worker hammer/harvest impact. |
| `2` | `KNOCKBACK` | `3` | `2 ticks / frame` (`100 ms`) | **Mortar Hit / Raid Panic:** Plays a 3-frame airborne stagger + parabolic hop (`+10 px` peak, `1.0-tile` slide) when hit by Mortar splash (`armor <= 1500 bp`, non-`heavy`/non-`boss`; `REF-09`), or a `300 ms` arms-up startle on civilians when a raid begins (`REF-08`). |

* **Shader & Alpha Effects (Replaces Extra Strips):**
  * **Damage Hit Flash:** Non-Mortar hits apply a `100 ms` (`2-tick`) additive white/crimson tint (`alpha = 0.60`) in the fragment shader.
  * **Death / KO (`hp_bp == 0`):** Freezes on last frame, tilts `90°` onto the ground (`150 ms`), and fades out (`alpha 1.0 -> 0.0`) over `400 ms`.
  * **Horizontal Mirroring (`flipX`):** Sprites face **South-East** by default; set `flipX = true` when `dx < 0` (also aligns **Spartan** `180°` frontal shield block arc).
* **3 Visual Level Tiers (`level` byte — `REF-06`):**
  * **Tier I (`Lv. 1–2`):** Leather & basic iron trim (`#94A3B8` pip).
  * **Tier II (`Lv. 3–4`):** Steel plate/mail, reinforced shields (`#3B82F6` chevron).
  * **Tier III (`Lv. 5–7`):** Gilded gold filigree (`#D4A843`), crimson cloaks (`#F5B82E` star crest).
  * **Hero (`flags & bit3`):** `1.25×` scale + `0.8-tile` golden aura (`REF-09`). **Bosses (`flags & bit4`):** `1.50×` scale + pulsing `#D94343` Enrage tint below `30%` HP.

---

## 9. Non-Combat NPC & Building Interactions (`REF-08`)

* **Chief & Builders (`SPEC §19.4` & `§19.8` — `REF-08` Middle Row):**
  * Idle Chief stands by Town Hall steps; idle Builders rest inside Builder Huts (lanterns dim).
  * On project start, assigned workers walk (`WALK`) to perimeter slots around the scaffolding, face inward, and hammer (`ATTACK/WORK` `anim = 1`). When `k >= 2` builders collaborate, hammer sparks accelerate and a golden `k×` badge (`1.77x..4.35x`) pulses briefly. On completion (`PROJECT_DONE`), builders jump (`+6 px` arc) with a gold star burst (`REF-08` right panel).
* **Resource Workers (`Farmer`, `Fisherman`, `Gold Miner` — `REF-08` Bottom-Left):**
  * **Farmer:** Walks between 3 crop waypoints inside the `3×3` Farm (`WALK`) and hoes wheat (`WORK` with golden chaff particles).
  * **Fisherman:** Stands at the end of the `3×2` Fishing Port pier casting/hauling nets (`WORK` with water splash FX).
  * **Gold Miner (`1–5`):** Up to 5 miners swing pickaxes at the outer rock face (`#F5B82E` gold sparks) and push ore carts into the `4×4` Ancient Gold Mine tunnel.
* **Raid & Attack Evacuation (`SPEC §21.3` — `REF-08` Bottom-Center & Bottom-Right):**
  * Civilians cannot be targeted or killed. When a raid or LAN attack begins, all visible civilians play `anim = 2` (`300 ms` startle with `"!"` icon), sprint at `1.6×` speed inside the **Town Hall** doors, and emerge again during the post-raid auto-repair sparkle sweep.

---

## 10. Combat Unit Animations & Building/Wall Attack Interactions (`REF-09`)

* **Defensive Guard & Pursuit (`SPEC §21.3` & `§21.9`):** Stationed defenders hold `WALK` Frame `0` facing outward at their `HomeTile(i)` around the Town Hall, sprint (`1.2×` cadence) to intercept invaders within `aggro_tiles = 7`, and return when clear.
* **Melee & Two-Row Reach Phalanx (`SPEC §21.4` — `REF-09` Bottom-Left):**
  * **Swordsmen / Knights (`range = 1.0`):** Clamp `0.15 tiles` outside the target wall/building edge.
  * **Spearmen (`range = 1.6`) & Spartans (`range = 1.4`):** Strike over/behind frontline infantry from a second rank without clipping into the structure.
  * **Hit Feedback (`ATTACK` Frame `2`):** Target wall/building flashes (`100 ms`), shakes (`±2 px`), and emits wood splinters (`Lv. 1–2`) or stone chips (`Lv. 3–5`). When a wall reaches `0 HP`, it collapses to walkable rubble and attackers immediately switch to `WALK` (`anim = 0`) to surge through the breach.
* **Ranged & Spartan Frontal Shield Block (`SPEC §21.5` — `REF-09` Bottom-Center-Left):** Archers and Crossbowmen fire arrows and flat steel bolts over walls. When a ranged projectile hits a **Spartan** within their `180°` front arc, spawn a cyan/gold deflection spark (`fx_shield_block`) and a `"BLOCK"` micro-indicator.
* **Boss Siege & Cleave (`REF-09` Bottom-Center-Right & Bottom-Right):** **Siege Trolls** and the **Overlord Siege Titan** target walls directly (`2.5×` damage) and emit a `1.0-tile` (`3.0-tile` on Titan Slam) ground shockwave ring on `ATTACK` Frame `2`, while the **Hero Commander** unleashes the `6.0-tile` golden Rally shockwave aura.

---

## 11. Building Animation States, Turret Firing & Destruction Progression (`REF-07`)

Buildings use `anim` (`0 = IDLE_ACTIVE`, `1 = ATTACK_FIRE`, `2 = CONSTRUCTION_WORK`) plus lightweight procedural overlays (`REF-07`):
* **Idle Production FX (`state == active` — `REF-07` Middle Row):** Town Hall campfire embers, swaying banner crest (`2 Hz`), Farm wheat sway (`1.5 Hz`), Fishing Port bobbing skiff (`1.2 Hz`), Woodcutter woodchips (`+20%` green leaf aura beside Forest), Ancient Gold Mine lantern pulse & gold glints, and Barracks training anvil sparks.
* **Defensive Tower Firing (`anim = 1`, 3-frame weapon mount — `REF-07` Bottom-Left):**
  * **Archer Tower (`0.8 s`):** Top archer flips (`flipX`) toward target and draws/releases bow.
  * **Cannon (`1.8 s`):** Swivels across **8 isometric directions**; barrel recoils `4 px` with muzzle flash and smoke puff.
  * **Mortar (`3.2 s`):** Tube recoils `5 px` into base springs and launches a high-arcing shell (`min_range = 4.0`, `range = 10.0`).
* **Construction & Upgrade Stages (`flags & bit1` — `REF-07` Top Row):**
  * **New Build:** `0–33%` dirt pad & corner stakes (`0% Foundation`) → `34–66%` half-built walls + scaffold (`50% Scaffolding`) → `67–99%` roof framing + dust puffs → `100%` `250 ms` golden scale-pop (`1.0x -> 1.08x -> 1.0x`) + gold stars (`100% Complete`).
  * **Upgrade:** Keeps existing level sprite visible beneath a semi-transparent scaffold wrap (`alpha = 0.85`).
* **Structural Damage & Auto-Repair (`SPEC §7.2` & `§19.6` — `REF-07` Bottom-Right):**
  * **Intact (`> 50%` HP):** Clean `Lv. 1–5` sprite.
  * **Damaged (`1–50%` HP):** Cracked/charred `_dmg` variant + rising grey smoke (`1 / 6 ticks`).
  * **Destroyed (`0%` HP):** Collapse dust cloud + `2 px` micro-shake, then flat ground rubble (`Pass 1`).
  * **Post-Raid Auto-Repair:** Reverse-pops back to `100%` intact with a `400 ms` green/gold sparkle sweep.
  * **Ancient Gold Mine:** Renders collapsed overgrown shaft at TH 1 (`state == ruined`, `REF-07` top-right) with `"Rebuild at TH 2"` plaque; pauses sparks with red warning smoke if damaged (`1 HP` floor) during a raid.

---

## 12. Troop Placement & Deployment Mechanics (Campaign & LAN Attack)

* **Valid Deploy Band (`SPEC §18.3`):** Walkable outer 2-tile border (`min(tx, ty, 39 - tx, 39 - ty) <= 1`), shaded translucent crimson (`#D94343`, `alpha = 0.14`) with a pulsing **Red Dashed Perimeter Line**. The `180 s` timer starts on the first `DEPLOY_UNIT` command (`SPEC §21.2`).
* **Three Touch Gestures (When a `BattleTroopCard` is selected):**
  1. **Single-Tap (`< 160 ms`, `< 8 dp` drag):** Drops **1 unit** at tapped tile center `(tx * 1000 + 500, ty * 1000 + 500)` with a green expanding ring (`#2E9E5B`, `250 ms`), `150 ms` drop-in pop, `sfx_ui_tap`, and `15 ms` haptic tick.
  2. **Press-and-Hold Stream (`> 200 ms` stationary):** Spawns **1 unit every `3 ticks` (`150 ms`)** at the held tile with a pulsing radial progress ring until finger lift or squad depletion.
  3. **Drag-Line Squad Spread:** Dragging along the deploy perimeter spawns **1 unit per newly entered valid tile** (`100 ms` throttle) to spread ranged troops against **Mortar splash (`2.0-tile` radius)**.
* **Camera Disambiguation & Invalid Drops:** Two-finger pinch/drag always controls camera zoom/pan; single-finger drags starting outside the deploy band pan the camera. Tapping inside the restricted inner `36 × 36` area flashes a red `✗` marker (`350 ms`) + bright perimeter pulse + `sfx_error` without spending troops.

---

## 13. Texture Atlas Packing (`2048 × 2048`) & Procedural `PlaceholderSprites` (`SPEC §30.7`)

* **`atlas_units.png` (`2048 × 2048` RGBA8888, `2 px` extrusion padding — `REF-06`, `REF-08`, `REF-09`):**
  * Quadrant 1 (`0,0 → 1024,1024`): Player Troops & Non-Combat Workers (`96 × 96 px`, `11 frames` each: `4 Walk + 4 Attack/Work + 3 Knockback/Flee`).
  * Quadrant 2 (`1024,0 → 2048,1024`): Hero (`11 frames`, `160 × 160 px`) & Boss Monsters (`8 frames`: `4 Walk + 4 Attack`; `heavy`/`boss` immune to Mortar knockback).
  * Quadrant 3 (`0,1024 → 1024,2048`): Standard Monsters (`Goblin Raider`, `Goblin Slinger`, `Dire Wolf` `11 frames`; `Orc Brute` `8 frames`).
  * Quadrant 4 (`1024,1024 → 2048,2048`): Projectiles (`48 × 48 px`: arrow, bolt, stone, cannonball, mortar shell) & FX (`fx_shield_block`, `fx_building_hit`, `fx_cleave_ring`, `fx_rally_aura`).
* **`atlas_world.png` (`2048 × 2048` RGBA8888, `2 px` extrusion padding — `REF-01`, `REF-07`):**
  * Quadrant 1: Core, Economy & Ancient Gold Mine (`Lv. 1–5` + Damaged + Ruined).
  * Quadrant 2: Defenses (`Lv. 1–5` bases + Archer, 8-dir Cannon barrel, Mortar tube), Walls (`Lv. 1–5`), & Enemy Tents/Huts.
  * Quadrant 3: Isometric `64 × 32 px` Terrain Diamonds (`Grass`, `Forest`, `Rock`, `Water`, `Shore`, `Gold Vein`).
  * Quadrant 4: 3-Stage Construction Scaffolds, `1×1..4×4` Rubble Decals, 6 Banner Crests, and Smoke/Dust particles.
* **`PlaceholderSprites` Fallback (`SPEC §30.7`):** Used automatically when PNG atlases are absent—draws color-coded isometric prisms for buildings (with white level pips) and grounded ellipses with class glyphs for units/monsters.

---

## 14. Accessibility, Colorblind Mode & Haptic/Audio Cues (`SPEC §30.4–30.5`)

* **Non-Color Redundancy:** Valid/invalid placement uses `✓` / `✗` icons alongside green/red tiles; stars use distinct filled/outline star shapes; locked cards show a padlock icon + explicit reason string.
* **Colorblind Mode (`settings.colorblind == true`):** Enemy HP bars render with a high-contrast diagonal-striped pattern over `#D94343` while friendly HP bars render solid `#2E9E5B`; deploy perimeter uses thicker `3.dp` high-contrast dashes.
* **Audio & Haptics (`SPEC §30.5`):** Missing `res/raw/sfx_*.ogg` or `music_*.ogg` files fail silently without crashes. Audio ducks on focus loss and pauses immediately in `onPause()`.
