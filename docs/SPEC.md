# ClashDev — Master Game Design Document & Technical Specification (v1.1 — Complete Implementation Edition)

> *Formerly titled "Offline Clash-Style Strategy Game — MVP v1.0". **Part I (§1–15) is the original specification, preserved in full**, with corrections marked `v1.1`. **Part II (§16–33) is the normative addendum** that completes every missing system. Where they disagree, **Part II wins.***

**Target Platform:** Android 10+ Only (Offline-First + Automatic Local Wi-Fi/LAN Multiplayer + GitHub Cloud OTA Updates)  
**Orientation:** Landscape (`16:9` to `20:9` responsive safe areas)  

**Technology Stack:** **Kotlin 2.x** (Android shell, Compose UI, OpenGL ES 3.0 renderer, NSD/LAN, OTA) + **C++17 / NDK** (deterministic integer-only simulation engine) — see §16.  
**Package:** `dev.clashdev.game` · **Config:** `assets/game_config.json` + `assets/campaign_levels.json` (embedded in §27.4 and §23.4).  
**Document Purpose:** Complete, deterministic, and implementation-ready specification covering Core Gameplay, Economy & Offline Math, Multi-Builder Queue, Combat & Veteran XP, Dynamic Wave Director, Campaign Levels 1–20, Wi-Fi LAN Multiplayer, UI/UX Wireframes, First-Launch Onboarding, Layered Software Architecture, JSON Schemas, and GitHub Over-The-Air (OTA) Updates.

---

## Table of Contents
1. [Executive Overview & Core Game Pillars](#1-executive-overview--core-game-pillars)
2. [Economy, Resources & Production Formulas](#2-economy-resources--production-formulas)
3. [Buildings, Limits & Special Map Landmarks](#3-buildings-limits--special-map-landmarks)
4. [Builders, Collaboration Math & Upgrade Queue System](#4-builders-collaboration-math--upgrade-queue-system)
5. [Offline Tick & Resume Simulation Logic](#5-offline-tick--resume-simulation-logic)
6. [NPCs, Troops, Defenses & Combat Stat Tables](#6-npcs-troops-defenses--combat-stat-tables)
7. [Combat Mitigation, Post-Battle Recovery & Veteran XP Math](#7-combat-mitigation-post-battle-recovery--veteran-xp-math)
8. [Dynamic Base-Check Wave Director & 5-Level Bosses](#8-dynamic-base-check-wave-director--5-level-bosses)
9. [Campaign Mode Progression (Levels 1–20)](#9-campaign-mode-progression-levels-120)
10. [Automatic Local Wi-Fi / LAN Multiplayer (Visit & Attack)](#10-automatic-local-wi-fi--lan-multiplayer-visit--attack)
11. [First-Launch Onboarding & Starter Village Seed](#11-first-launch-onboarding--starter-village-seed)
12. [UI/UX Design System, Workflows, Loading UI & Wireframes](#12-uiux-design-system-workflows-loading-ui--wireframes)
13. [Scalable Android System Architecture](#13-scalable-android-system-architecture)
14. [Data Schemas (`game_config.json` & `player_save.json`)](#14-data-schemas-game_configjson--player_savejson)
15. [GitHub Cloud OTA Data & In-App APK Update Pipeline](#15-github-cloud-ota-data--in-app-apk-update-pipeline)


**Part II — v1.1 Normative Addendum**
16. [Product Identity, Technology Stack & Build Configuration](#16-product-identity-technology-stack--build-configuration)
17. [Normative Conventions & Deterministic Math Core](#17-normative-conventions--deterministic-math-core)
18. [World Map, Terrain, Coordinates & Placement](#18-world-map-terrain-coordinates--placement)
19. [Complete Building Catalog, Construction & Workers](#19-complete-building-catalog-construction--workers)
20. [Complete Army System](#20-complete-army-system)
21. [Battle Simulation Rules](#21-battle-simulation-rules-all-modes-base-defense-campaign-lan-attack)
22. [Raids & Wave Director — Completed Rules](#22-raids--wave-director--completed-rules)
23. [Campaign — Completed Rules & Explicit Level Data](#23-campaign--completed-rules--explicit-level-data)
24. [Offline Resolver — Corrected Algorithm](#24-offline-resolver--corrected-algorithm-supersedes-53-step-3)
25. [LAN Multiplayer — Complete Protocol](#25-lan-multiplayer--complete-protocol)
26. [Persistence — Save Schema, Atomic I/O, Migration, Checkpoints](#26-persistence--normative-save-schema-atomic-io-migration-checkpoints)
27. [Config Bundle, OTA & Update Security](#27-config-bundle-ota--update-security-completes-15)
28. [Engine Command API & Error Codes](#28-engine-command-api--error-codes-the-complete-gameplay-surface)
29. [Module & Class Inventory, JNI Surface, Render Buffer](#29-module--class-inventory-jni-surface-render-buffer)
30. [UI/UX Completion](#30-uiux-completion-every-screen-string-setting)
31. [Quality, Performance & Phased Delivery](#31-quality-performance--phased-delivery)
32. [Errata & Resolution Log](#32-errata--resolution-log-audit-findings--where-fixed)
33. [Decision Register](#33-decision-register-choices-made-where-v10-was-silent--change-only-via-changelog)


---

## 1. Executive Overview & Core Game Pillars

This project is an **offline-first 2D isometric base-building and tactical strategy game** for Android inspired by *Clash of Clans*, engineered for deterministic single-player progression, seamless local Wi-Fi multiplayer, and long-term modular expansion via GitHub.

### Core Gameplay Pillars
* **Uncapped Resources, Gated Progression:** Players gather **Wood**, **Stone**, **Food**, and **Gold (Special)** with **no storage caps**. Progression is balanced strictly through **Town Hall (TH) levels**, **building/entity placement limits**, and **Town Hall–capped unit/building levels**.
* **Collaborative Multi-Builder & Upgrade Queue:** Players start with **1 Chief** and can construct up to **5 Builder Huts** (unlocking up to **5 Builders**, for **6 total workers**). Multiple builders can team up on a single construction/upgrade project to reduce build time via a diminishing-returns curve, and future upgrades can be stacked in an **Upgrade Queue**.
* **Universal Leveling with Explicit Exceptions:** All functional buildings, the Hero, combat troops, and resource workers gain levels. **Chief**, **Builders**, and **Builder Huts** never level up.
* **Adaptive Base Defense & 5-Level Bosses:** A background **Base-Check Wave Director** evaluates base strength before spawning periodic monster raids, unleashing a **High-Level Boss every 5th wave**. Buildings and defending troops auto-repair and auto-heal after raids.
* **20-Level Campaign & Veteran XP:** A 4-Act Campaign (Levels 1–20) with major Boss encounters on Levels **5, 10, 15, and 20**. Surviving Campaign troops march back to base, auto-heal, and retain **Veteran Battle XP**.
* **Zero-Config Wi-Fi / LAN Multiplayer:** When two Android devices share the same Wi-Fi router or hotspot, the game automatically discovers peers so players can **Visit** or **Attack** each other's bases.
* **GitHub Cloud OTA Updates:** Supports offline-safe, SHA-256 verified hot-patching of balance configs, new Campaign levels, and asset packs, plus in-app APK updates via GitHub Releases.

---

## 2. Economy, Resources & Production Formulas

### 2.1 Resource Types
| Resource | Primary Sources | Primary Uses | Storage Cap |
| :--- | :--- | :--- | :--- |
| **Wood** | Woodcutter Huts, Campaign Loot, Raid Chests | Basic buildings, Walls, early troops, Ancient Gold Mine rebuild | **None (Unlimited)** |
| **Stone** | Stone Miners, Campaign Loot, Raid Chests | Fortifications, Walls, Defensive Towers, Town Hall upgrades | **None (Unlimited)** |
| **Food** | Farms, Fishing Ports, Campaign Loot | Training troops, post-battle troop healing, worker upgrades | **None (Unlimited)** |
| **Gold (Special)** | Rebuildable Ancient Gold Mine, Campaign First-Clears, Every 5th Boss Wave, LAN Victory Chests | Hero upgrades/XP training, elite troops (Knights, Heavy Cavalry), Town Hall milestones, instant build finishes | **None (Unlimited)** |

### 2.2 Standard Resource Production Formula
Every resource generator computes its continuous per-second/per-hour output deterministically:

$$\text{Rate}_{\text{building}} = \text{BaseRate} \times \left(1 + 0.25 \times (\text{BldgLv} - 1)\right) \times \text{WorkerMult} \times \text{TerrainBonus}$$

* **Worker Multiplier (`WorkerMult`):**
  * **Farm & Fishing Port:** Requires an assigned **Farmer** or **Fisherman** to operate (`0.0` if unassigned; `1.0 + 0.15 * (WorkerLv - 1)` when assigned).
  * **Woodcutter & Stone Miner:** Includes built-in crew (`1.0` base multiplier).
* **Terrain & Placement Rules (`TerrainBonus`):**
  * **Grassland (Center):** Standard buildable zone for Town Hall, Barracks, Walls, Farms, and Defenses.
  * **Coastline/River (Map Edge):** Required placement zone for **Fishing Ports** (`1.0` valid).
  * **Forest Edge:** **Woodcutters** gain a `1.20x` speed bonus when placed adjacent to forest tiles (`1.0` otherwise).
  * **Quarry Nodes:** **Stone Miners** must be placed adjacent to quarry rock nodes (`1.0` valid).

### 2.3 Ancient Gold Mine Production Formula
$$\text{Rate}_{\text{gold}} = \sum_{i=1}^{N} \left( \text{BaseGoldRate} \times (1 + 0.20 \times (\text{MinerLv}_i - 1)) \right) \times \left(1 + 0.10 \times (\text{MineLv} - 1)\right)$$

* $N$ = Active **Gold Miners** assigned (`1` to `5`, capped by Ancient Gold Mine level).

### 2.4 Base Resource Yield Reference (Level 1 Building + Level 1 Worker)
| Resource | Building | Base Output / Hour | Base Output / Second |
| :--- | :--- | :--- | :--- |
| **Wood** | Woodcutter | `120 / hr` | `0.0333 / sec` |
| **Stone** | Miner (Stone) | `100 / hr` | `0.0278 / sec` |
| **Food** | Farm | `150 / hr` | `0.0417 / sec` |
| **Food** | Fishing Port | `180 / hr` | `0.0500 / sec` |
| **Gold** | Ancient Gold Mine | `12 / hr` (per Gold Miner) | `0.0033 / sec` |

---

## 3. Buildings, Limits & Special Map Landmarks

### 3.1 Town Hall (TH 1–5) Placement & Cap Progression
All buildings have strict placement caps gated by **Town Hall Level**. Functional buildings can be upgraded up to the current Town Hall level (`MaxBldgLv = TH_Level`), except **Builder Huts** which have no levels.

| Building / Entity | TH 1 | TH 2 | TH 3 | TH 4 | TH 5 | Has Levels? |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Town Hall** | 1 | 1 | 1 | 1 | 1 | **Yes (1–5)** |
| **Builder Hut (Unlocks Builders)** | 1 (1) | 2 (2) | 3 (3) | 4 (4) | 5 (5) | **No** |
| **Chief (Starting Builder)** | 1 | 1 | 1 | 1 | 1 | **No** |
| **Wall (1×1 Segment)** | 15 | 30 | 50 | 75 | 100 | **Yes** |
| **Barracks** | 1 | 1 | 2 | 2 | 2 | **Yes** |
| **Farm** | 1 | 2 | 3 | 4 | 5 | **Yes** |
| **Fishing Port** | 1 | 1 | 2 | 2 | 3 | **Yes** |
| **Woodcutter** | 1 | 2 | 3 | 3 | 4 | **Yes** |
| **Miner (Stone)** | 1 | 2 | 2 | 3 | 4 | **Yes** |
| **Ancient Gold Mine** | Ruined | 1 (Cap: 2) | 1 (Cap: 3) | 1 (Cap: 4) | 1 (Cap: 5) | **Yes (Raises Miner Cap)** |
| **Archer Tower** | 1 | 2 | 2 | 3 | 4 | **Yes** |
| **Cannon** | 0 | 1 | 2 | 2 | 3 | **Yes** |
| **Mortar** | 0 | 0 | 1 | 1 | 2 | **Yes** |
| **Upgrade Queue Slots** | 1 | 2 | 3 | 4 | 5 | **Scaled by TH** |
| **Max Unit Veterancy Level** | Lv. 3 | Lv. 4 | Lv. 5 | Lv. 6 | Lv. 7 | **Scaled by TH** |

> **v1.1 FIX:** `(Cap: n)` for the Ancient Gold Mine = **maximum mine level** at that TH (= TH level); miner slots equal the **current mine level** (§19.6). The Town Hall is **exempt** from `MaxBldgLv = TH_Level` and upgrades itself to Lv 5 (§19.3). "Upgrade Queue Slots" counts **waiting** entries only (§19.8). Footprints, costs, build times and HP are in §19.1–19.2.

### 3.2 Special Map Landmark: Rebuildable Ancient Gold Mine
* **Location & Initial State:** Positioned on a fixed outer rock vein on the 40×40 map. Starts in a **Ruined** state at Town Hall 1.
* **Unlock & Rebuild:** Becomes rebuildable at **Town Hall 2** using a substantial sum of **Wood, Stone, and Food** plus builder labor.
* **Gold Miners (Limit: 5, With Levels):** Upgrading the Ancient Gold Mine (`Lv. 1` to `Lv. 5`) raises the active worker slot cap from `1` up to `5` **Gold Miners**. Each Gold Miner can also be leveled up to boost hourly Gold output.

> **v1.1 FIX:** slot cap = current mine level; see §19.6.
* **Raid Behavior:** Monsters cannot permanently destroy the Ancient Gold Mine; if damaged during a raid, Gold generation pauses until the raid concludes and auto-repairs the structure.

---

## 4. Builders, Collaboration Math & Upgrade Queue System

### 4.1 Multi-Builder Collaboration Formula
Players control **1 Chief** + up to **5 Builders** (`1 <= k <= 6` workers). Assigning multiple builders to the **same** project accelerates construction via a diminishing-returns power curve:

$$\text{EffectiveSpeed}(k) = k^{0.82}$$

| Assigned Builders ($k$) | Effective Speed Multiplier | Time Reduction | Example: 10m (`600s`) Build |
| :---: | :---: | :---: | :---: |
| **1 Builder** | `1.00x` | `0.0%` | `10m 00s` |
| **2 Builders** | `1.77x` | `43.5%` | `5m 39s` |
| **3 Builders** | `2.46x` | `59.3%` | `4m 04s` |
| **4 Builders** | `3.12x` | `67.9%` | `3m 12s` |
| **5 Builders** | `3.74x` | `73.3%` | `2m 40s` |
| **6 (5 Builders + Chief)** | `4.35x` | `77.0%` | `2m 18s` |

### 4.2 Dynamic Join/Leave Work Unit Tracking
To prevent timer desyncs when helpers join or leave mid-build, projects store **Remaining Work Units ($\text{Work}_{\text{rem}}$)** rather than fixed completion timestamps:
1. On project start with base duration $T_{\text{base}}$ seconds, initialize $\text{Work}_{\text{rem}} = T_{\text{base}}$.
2. Every simulation tick ($\Delta t$ seconds), decrement:
   $$\text{Work}_{\text{rem}} \leftarrow \text{Work}_{\text{rem}} - (\Delta t \times k^{0.82})$$
3. UI displays estimated remaining time as:
   $$T_{\text{display}} = \frac{\text{Work}_{\text{rem}}}{k^{0.82}}$$

### 4.3 Upgrade Cost & Build Time Scaling
$$\text{Cost}(\text{Lv}) = \text{Round}\left(\text{BaseCost} \times 1.65^{(\text{Lv} - 1)}\right)$$

$$\text{BuildTime}(\text{Lv}) = \text{BaseTime} \times \text{Lv}^{1.8}$$

### 4.4 Building Upgrade & Construction Queue Rules
* **Queue Capacity:** Scales directly with Town Hall level (`1` slot at TH 1 up to `5` slots at TH 5).
* **Upfront Resource Deduction:** Wood, Stone, Food, and Gold are deducted immediately when a job is queued.
* **Refund Policy:** Canceling a **queued** (unstarted) job refunds **100%** of resources; canceling an **active** in-progress build refunds **75%**.
* **Dependency Validation:** Players can only queue upgrades allowed by their current Town Hall cap (or queued behind a Town Hall upgrade already placed earlier in the queue).
* **Auto-Dispatch & Team Priority:** Each queued entry specifies `desired_builders` (`1` to `6`). When builders finish an active task, they pop `index 0` from the queue, walk to the site, and begin work—dynamically scaling speed via $k^{0.82}$ as additional builders free up and join.

> **v1.1 FIX:** Queue capacity counts only **waiting** jobs (active jobs are limited by builders). Freed builders first join active projects below their `desired_builders`, then take the first runnable queue entry. Full state machine: §19.8.

---

## 5. Offline Tick & Resume Simulation Logic

Because resources have **no storage cap**, offline production uses a **12-hour full-efficiency window** followed by a **12-hour overflow taper** when the Android app resumes (`onResume()`):

### 5.1 Elapsed Time & Anti-Tamper Calculation
1. Save both `System.currentTimeMillis()` (wall clock) and `SystemClock.elapsedRealtime()` (monotonic uptime since boot) on `onPause()`.
2. On `onResume()`, compute $\Delta t_{\text{raw}}$ using monotonic uptime if no reboot occurred, or clamped wall-clock delta (`max(0, delta)`) if rebooted.

> **v1.1 FIX:** Reboot detection uses `Settings.Global.BOOT_COUNT` saved in `meta.boot_count` (§24.1).

### 5.2 12-Hour Full + 12-Hour Overflow Cap
* **Full Efficiency Window (`0` to `12 hours` = `43,200s`):**
  $$\Delta t_{\text{full}} = \min(\Delta t_{\text{raw}}, 43200) \quad (100\% \text{ production rate})$$
* **Overflow Window (`12` to `24 hours` = next `43,200s`):**
  $$\Delta t_{\text{over}} = \min(\max(0, \Delta t_{\text{raw}} - 43200), 43200) \quad (25\% \text{ production rate})$$
* **Effective Resource Seconds:**
  $$\Delta t_{\text{eff}} = \Delta t_{\text{full}} + (0.25 \times \Delta t_{\text{over}})$$

### 5.3 Discrete Event Chronological Resolution
When resolving offline progress, execute steps in strict chronological order:
1. **Step 1 (Active & Queued Constructions):** Step forward to the earliest builder completion timestamp $t_{\text{next}}$ within $\Delta t_{\text{raw}}$, finish the building, update resource rates (if a generator completed), pop the next queued build for freed builders, and repeat until $\Delta t_{\text{raw}}$ is exhausted.
2. **Step 2 (Troop Training & Auto-Healing):** Advance Barracks queues and unit recovery timers by $\Delta t_{\text{raw}}$.
3. **Step 3 (Resource Grant & Summary Modal):** Credit $\text{Rate} \times \Delta t_{\text{eff}}$ to Wood, Stone, Food, and Gold. If $\Delta t_{\text{raw}} \ge 60\text{s}$, display the **"Welcome Back, Chief!"** modal.
4. **Step 4 (Raid Timer Pause Rule):** Offline elapsed time **never** auto-triggers or auto-loses a raid while the app is closed. If the countdown hits `00:00` offline, it holds at **"Raid Ready!"** and begins shortly after the player loads into the base.

> **v1.1 FIX:** **Step 3 above is superseded by §24.2** (production is integrated piecewise between completion events, with the 12 h / 12 h windows applied by offline time) because generator completions change rates mid-absence. The raid never auto-starts offline; "shortly after load" = 20 s after the Welcome-Back modal is dismissed (§22.5).

---

## 6. NPCs, Troops, Defenses & Combat Stat Tables

*Spatial Reference:* `1.0 Range = 1.0 Grid Tile` | *Move Speed:* `Tiles / Second` | *Attack Speed:* `Seconds / Attack`

### 6.1 Player Combat Roster (Base Level 1 Stats)
| Unit | Role / Tier | HP | Damage | Atk Spd | DPS | Range | Move Spd | Armor | Special Trait / Cost |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :--- |
| **Hero** | Commander | `850` | `55` | `1.1s` | `50.0` | `1.2` (Melee) | `2.4` | `30%` | Active Rally Skill; Gold upgrades |
| **Swordsman** | Basic Infantry | `220` | `22` | `1.0s` | `22.0` | `1.0` (Melee) | `2.2` | `15%` | Balanced frontline (`Food + Wood`) |
| **Knight** | Elite Infantry | `520` | `44` | `1.1s` | `40.0` | `1.0` (Melee) | `2.0` | `40%` | Heavy armor tank (`Food + Gold`) |
| **Spearman** | Anti-Cav (No Shield) | `180` | `20` | `1.1s` | `18.2` | `1.6` (Reach) | `2.3` | `10%` | `1.5x` vs Cavalry; pokes behind front row |
| **Spartan** | Heavy Anti-Cav (Shield) | `380` | `28` | `1.2s` | `23.3` | `1.4` (Reach) | `1.9` | `30%` | **35% Ranged Shield Block** + `1.5x` vs Cav |
| **Archer** | Basic Ranged | `110` | `18` | `0.9s` | `20.0` | `5.5` (Ranged) | `2.4` | `0%` | Fast fire rate; low HP |
| **Crossbowman** | Heavy Ranged | `150` | `36` | `1.6s` | `22.5` | `6.0` (Ranged) | `2.0` | `10%` | **25% Armor Pierce**; counters Knights/Brutes |
| **Light Cavalry** | Fast Flanker | `260` | `26` | `1.0s` | `26.0` | `1.2` (Melee) | `3.6` | `15%` | Targets enemy Ranged; `1.35x` vs Ranged |
| **Heavy Cavalry** | Shock Cavalry | `580` | `52` | `1.3s` | `40.0` | `1.2` (Melee) | `3.0` | `35%` | High-HP shock unit (`Food + Gold`) |

### 6.2 Defensive Buildings & Walls (Base Level 1 Stats)
| Structure | HP | Damage | Atk Spd | DPS | Range | Target Type | Special Mechanics |
| :--- | :---: | :---: | :---: | :---: | :---: | :--- | :--- |
| **Wall (1×1 Tile)** | `400` | `0` | — | — | — | Passive | Blocks movement; funnels enemy A* pathing |
| **Archer Tower** | `450` | `24` | `0.8s` | `30.0` | `7.5` | Single (All) | Fast fire; prioritizes light/fast raiders |
| **Cannon** | `550` | `58` | `1.8s` | `32.2` | `6.5` | Single (Ground) | **20% Armor Pierce**; strong vs Orc Brutes |
| **Mortar** | `420` | `65` | `3.2s` | `20.3` | `4.0–10.0` | Splash (`2.0` radius) | **4.0-tile inner blind spot**; knocks back light units |

### 6.3 Enemy Monster Archetypes (Base Level 1 Stats)
| Monster | Archetype | HP | Damage | Atk Spd | Range | Move Spd | Armor | AI Target Priority |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: | :---: | :--- |
| **Goblin Raider** | Swarm | `95` | `14` | `0.8s` | `1.0` | `3.0` | `0%` | Resource buildings & nearest troops |
| **Goblin Slinger** | Ranged Swarm | `85` | `16` | `1.1s` | `5.0` | `2.5` | `0%` | Nearest troops & defenses |
| **Dire Wolf** | Fast Beast (Cav) | `210` | `25` | `1.0s` | `1.1` | `3.8` | `5%` | Enemy Ranged units (countered by Spears) |
| **Orc Brute** | Heavy Tank | `480` | `38` | `1.4s` | `1.2` | `1.7` | `35%` | Nearest defenses & frontline infantry |
| **Siege Troll (Boss)** | 5-Level Boss | `1,850` | `95` | `2.0s` | `1.5` | `1.4` | `40%` | Walls & Defenses (**2.5x Wall Damage** + Cleave) |

---

## 7. Combat Mitigation, Post-Battle Recovery & Veteran XP Math

### 7.1 Damage, Armor & Shield Block Formulas
$$\text{EffectiveArmor} = \max\left(0, \text{TargetArmor} - \text{ArmorPierce}\right)$$

$$\text{FinalDamage} = \text{BaseDamage} \times \text{ClassMultiplier} \times \left(1 - \text{EffectiveArmor}\right)$$

* **Spartan Frontal Shield Block:** When hit by a ranged projectile within their front `180°` arc, **Spartans** block **35%** of post-armor damage ($\text{Damage}_{\text{spartan}} = \text{FinalDamage} \times 0.65$). Does not apply to melee or Mortar splash.
* **Class Counter Multipliers:**
  * **Spearman & Spartan vs. Cavalry / Dire Wolves:** `1.50x`
  * **Light & Heavy Cavalry vs. Ranged Units:** `1.35x`
  * **Siege Troll (Boss) vs. Walls & Defenses:** `2.50x`
* **Pathfinding & Wall-Breaking Rule:** Standard units path around Walls if an open route exists and only attack Walls when completely blocked. **Siege Trolls** target Walls directly.

### 7.2 Post-Battle Recovery Rules (Raids vs. Campaign/LAN)
* **Base Defense (Monster Raids):**
  * **Buildings Auto-Repair:** All damaged or destroyed buildings automatically restore to **100% HP** immediately after the raid finishes.
  * **Defenders Auto-Heal:** All stationed troops and the Hero automatically regenerate to **100% HP** over a short recovery timer using Food (even if knocked out during defense).
* **Campaign & LAN Attacks:**
  * **Survivors Return:** Surviving attacking troops march back to the player's base, retain all earned **Veteran XP**, and **auto-heal to 100% HP** over time.
  * **Fallen Troops:** Attacking troops killed in Campaign or LAN raids are permanently lost and must be re-trained at the Barracks. The **Hero** is never permanently lost and enters a recovery timer if knocked out.

### 7.3 Veteran Battle XP & Level-Up Math
Units gain XP during combat and level up dynamically up to `MaxUnitLv = TH_Level + 2`:
* **Damage Dealt XP:** $\text{XP}_{\text{dmg}} = \text{ActualDamageDealt} \times 0.15$
* **Damage Mitigated XP (Tanks):** $\text{XP}_{\text{tank}} = \text{DamageMitigated} \times 0.10$
* **Killing Blow Bonus:** $\text{XP}_{\text{kill}} = 15 \times \text{EnemyLevel} \times \text{EnemyTierMult}$ (`1.0x` Swarm, `1.5x` Dire Wolf, `2.5x` Orc Brute, `10.0x` Boss).
* **Survival & Victory Bonus:** $\text{XP}_{\text{survival}} = 40 \times \text{DifficultyTier} \times \text{VictoryMult}$ (`1.0` Win, `0.25` Retreat/Loss; awarded only to surviving units).
* **Hero XP Passive:** The **Hero** earns **1.25x XP** from all sources and can also receive instant XP bursts via **Gold Training**.

#### XP Thresholds & Stat Scaling ($1.18^{\text{Lv}-1}$ HP / $1.16^{\text{Lv}-1}$ Damage)
$$\text{XP}_{\text{next}}(\text{Lv}) = \text{Round}\left(100 \times \text{Lv}^{1.65}\right)$$

| Level Transition | XP Required | Cumulative XP | HP Multiplier | Damage Multiplier |
| :--- | :---: | :---: | :---: | :---: |
| **Lv. 1 → Lv. 2** | `100 XP` | `100 XP` | `1.18x` (`+18%`) | `1.16x` (`+16%`) |
| **Lv. 2 → Lv. 3** | `314 XP` | `414 XP` | `1.39x` (`+39%`) | `1.35x` (`+35%`) |
| **Lv. 3 → Lv. 4** | `613 XP` | `1,027 XP` | `1.64x` (`+64%`) | `1.56x` (`+56%`) |
| **Lv. 4 → Lv. 5** | `985 XP` | `2,012 XP` | `1.94x` (`+94%`) | `1.81x` (`+81%`) |
| **Lv. 5 → Lv. 6** | `1,423 XP` | `3,435 XP` | `2.29x` (`+129%`) | `2.10x` (`+110%`) |
| **Lv. 6 → Lv. 7** | `1,923 XP` | `5,358 XP` | `2.70x` (`+170%`) | `2.44x` (`+144%`) |

> **v1.1 FIX:** XP rows corrected (612→613, 1,424→1,423, 1,924→1,923, 5,359→5,358; cumulative totals recomputed). XP above is **cumulative total XP** in saves. Definitions of `DifficultyTier`, tank units and overflow XP: §21.6.

---

## 8. Dynamic Base-Check Wave Director & 5-Level Bosses

### 8.1 Base Defense Score (BDS) Evaluation
Before every periodic monster raid (`20-minute` active timer, or manual **"Call Raid Early +15% Loot"** after `5 minutes`), the Wave Director evaluates the player's current base strength:

$$\text{BDS} = \text{Score}_{\text{TH}} + \sum \text{Score}_{\text{Defenses}} + \sum \text{Score}_{\text{Walls}} + \sum \text{Score}_{\text{Defenders}}$$

* **Town Hall:** `150 * TH_Level`
* **Archer Tower:** `80 * 1.20^(Lv - 1)` | **Cannon:** `95 * 1.20^(Lv - 1)` | **Mortar:** `120 * 1.20^(Lv - 1)`
* **Walls:** `8 * 1.15^(Lv - 1)` per placed tile
* **Stationed Defenders:** `UnitThreatValue * 1.18^(Lv - 1)` (`25` pts basic, `55` pts Spartan/Knight, `75` pts Heavy Cav) + **Hero:** `180 * 1.22^(Lv - 1)`. *(Units currently away on Campaign or below 50% HP count at 50% value).*

> **v1.1 FIX:** Wall score total is capped at `300 × TH_Level`; Crossbowman/Light Cavalry threat = `40`; integer forms and tables in §22.1.

### 8.2 Threat Budget & Monster Wave Allocation
$$\text{WaveBudget} = \text{BDS} \times \left(0.65 + 0.02 \times \min(W, 15)\right) \times \text{WaveTypeMult}$$

* **Standard Wave ($W \pmod 5 \neq 0$):** `WaveTypeMult = 1.00`
* **5-Level Boss Wave ($W = 5, 10, 15, 20\dots$):** `WaveTypeMult = 1.30`
* **Monster Level:** $\text{MonsterLv} = \min\left(\text{TH\_Level} + 1, \max\left(1, \text{Round}(W / 3)\right)\right)$

> **v1.1 FIX:** Boss level is `min(MonsterLv + 2, TH_Level + 2)`; budget is clamped between a floor and a ceiling; allocation uses midpoint shares with no redistribution (§22.2); monsters scale with the same HP/damage tables as units.

| Monster Type | Threat Cost | Earliest Wave | Budget Share |
| :--- | :---: | :---: | :--- |
| **Goblin Raider** | `15 pts` | Wave 1 | `30%–40%` (Frontline swarm) |
| **Goblin Slinger** | `20 pts` | Wave 2 | `15%–25%` (Backline ranged) |
| **Dire Wolf** | `35 pts` | Wave 3 | `15%–25%` (Flanks player Archers) |
| **Orc Brute** | `65 pts` | Wave 4 | `20%–30%` (Heavy tank) |
| **Siege Troll (Boss)** | `220 pts` | **Every 5th Wave** | **1 Guaranteed Spawn** (`2` on Wave 15+) |

### 8.3 Every 5th Wave Boss Rules
* **Level & Enrage:** Spawns at `MonsterLv + 2`. Below **30% HP**, gains **+25% Move Speed** and **+20% Attack Speed**.
* **Guaranteed Boss Loot:** Awards $\text{GoldReward} = 25 \times (W / 5) + (10 \times \text{TH\_Level})$ plus a resource cache equal to `30 minutes` of current hourly base production.

---

## 9. Campaign Mode Progression (Levels 1–20)

* **Battle Timer:** `3 minutes (180s)` | **Stars:** `1★` = 50% destruction, `2★` = Command Tent + 50%, `3★` = 100% destruction.

> **v1.1 FIX:** Walls are **excluded** from destruction %; every level has exactly one tent (Command Tent, or Fortress Tent on levels 5/10/15/20); unlock rule, per-star first-clear loot, replay formula & fatigue are in §23.1; explicit coordinates of every structure/monster are in §23.3–23.4.
* **Loot Policy:** First-time 3-star clears award full **Wood, Stone, Food, and Gold**. Replaying cleared levels awards **35% Wood/Stone/Food**, **0 Gold**, and full **Veteran Battle XP**.

### Act I: The Goblin Outskirts (TH 1)
| Lv | Stage Name | Enemy Defenses & Layout | Stationed Monsters | 3★ First-Clear Loot |
| :---: | :--- | :--- | :--- | :--- |
| **1** | Broken Palisade | Command Tent, 2 Huts, 1 Lv.1 Archer Tower | 4 Goblin Raiders (Lv.1) | `150W, 100S, 150F, 15 Gold` |
| **2** | Forest Ambush | Command Tent, 6 Lv.1 Walls, 1 Lv.1 Archer Tower | 4 Raiders, 2 Slingers (Lv.1) | `200W, 150S, 200F, 20 Gold` |
| **3** | Stone Quarry Camp | 2 Lv.1 Archer Towers, 10 Lv.1 Walls (U-choke) | 6 Raiders, 3 Slingers (Lv.1) | `250W, 250S, 250F, 25 Gold` |
| **4** | Wolf Den Hollow | 2 Lv.1 Archer Towers, 12 Lv.1 Walls | 4 Dire Wolves, 4 Slingers (Lv.2) | `300W, 300S, 350F, 30 Gold` |
| **5** | **BOSS: Skullcrusher's Gate** | Fortress Tent, 2 Lv.2 Archer Towers, 16 Lv.1 Walls | **Siege Troll Boss (Lv.3)** + 6 Raiders, 3 Slingers | `500W, 500S, 500F, 75 Gold` |

### Act II: The Iron Foothills (TH 2)
| Lv | Stage Name | Enemy Defenses & Layout | Stationed Monsters | 3★ First-Clear Loot |
| :---: | :--- | :--- | :--- | :--- |
| **6** | Gunpowder Ridge | 1 Lv.1 Cannon, 1 Lv.2 Archer Tower, 18 Lv.2 Walls | 5 Raiders, 4 Dire Wolves (Lv.2) | `450W, 400S, 450F, 35 Gold` |
| **7** | Brute Barricade | 20 Lv.2 Wall box, 1 Lv.1 Cannon, 2 Lv.2 Archer Towers | 2 Orc Brutes, 4 Slingers (Lv.2) | `550W, 500S, 550F, 40 Gold` |
| **8** | Twin Cannon Pass | 2 compartments, 2 Lv.2 Cannons, 22 Lv.2 Walls | 2 Orc Brutes, 4 Dire Wolves (Lv.3) | `650W, 650S, 650F, 45 Gold` |
| **9** | Slinger's Perch | 25 Lv.2 Walls, 2 Archer Towers, 1 Cannon | 3 Orc Brutes, 6 Slingers (Lv.3) | `750W, 750S, 800F, 50 Gold` |
| **10** | **BOSS: Ironjaw's Bastion** | Double-walled keep (28 Lv.2 Walls), 2 Cannons, 2 Archer Towers | **Armored Siege Troll Boss (Lv.5, 50% Armor)** + 2 Brutes, 4 Wolves | `1,100W, 1,100S, 1,100F, 120 Gold` |

### Act III: The Scorched Badlands (TH 3)
| Lv | Stage Name | Enemy Defenses & Layout | Stationed Monsters | 3★ First-Clear Loot |
| :---: | :--- | :--- | :--- | :--- |
| **11** | Crater Valley | 1 Lv.1 Mortar (center), 2 Lv.2 Archer Towers, 30 Lv.3 Walls | 6 Dire Wolves, 4 Slingers (Lv.3) | `950W, 950S, 1,000F, 55 Gold` |
| **12** | Crossfire Canyon | 1 Lv.1 Mortar, 2 Lv.2 Cannons, 34 Lv.3 Walls | 3 Orc Brutes, 5 Raiders (Lv.4) | `1,150W, 1,150S, 1,200F, 60 Gold` |
| **13** | Warg Pack Stronghold | 1 Lv.2 Mortar, 2 Lv.3 Archer Towers, 1 Cannon, 38 Lv.3 Walls | 8 Dire Wolves, 3 Orc Brutes (Lv.4) | `1,350W, 1,350S, 1,400F, 65 Gold` |
| **14** | Artillery Fortress | 2 Lv.2 Mortars, 2 Lv.3 Cannons, 42 Lv.3 Walls | 4 Orc Brutes, 6 Slingers (Lv.4) | `1,550W, 1,550S, 1,600F, 70 Gold` |
| **15** | **BOSS: Magma Chieftain** | 2 Lv.2 Mortars, 2 Archer Towers, 2 Cannons, 48 Lv.3 Walls | **Flame Siege Troll Boss (Lv.7, AoE Burn)** + 3 Brutes, 6 Wolves | `2,200W, 2,200S, 2,200F, 180 Gold` |

### Act IV: The Obsidian Throne (TH 4–5)
| Lv | Stage Name | Enemy Defenses & Layout | Stationed Monsters | 3★ First-Clear Loot |
| :---: | :--- | :--- | :--- | :--- |
| **16** | Obsidian Gatehouse | 2 Lv.3 Mortars, 3 Archer Towers, 2 Cannons, 55 Lv.4 Walls | 5 Brutes, 6 Wolves, 6 Slingers (Lv.5) | `1,900W, 1,900S, 2,000F, 80 Gold` |
| **17** | The Gauntlet | Spiral maze (65 Lv.4 Walls), 3 Lv.4 Cannons, 2 Mortars | 6 Orc Brutes, 8 Raiders (Lv.5) | `2,250W, 2,250S, 2,400F, 90 Gold` |
| **18** | Dreadspire Keep | 3 Lv.4 Archer Towers, 3 Cannons, 2 Mortars, 75 Lv.4 Walls | 6 Brutes, 8 Wolves, 6 Slingers (Lv.6) | `2,650W, 2,650S, 2,800F, 100 Gold` |
| **19** | Royal Guard Sanctum | Triple-ring fortress (85 Lv.5 Walls), 4 Archer, 3 Cannon, 2 Mortar | 8 Brutes, 8 Wolves, 8 Slingers (Lv.6) | `3,100W, 3,100S, 3,300F, 115 Gold` |
| **20** | **FINAL BOSS: Obsidian Overlord** | Grand Citadel (100 Lv.5 Walls), 4 Archer, 3 Cannon, 2 Mortar | **Overlord Siege Titan (Lv.9, 2.5x HP)** + **Siege Troll (Lv.7)** + 6 Brutes, 8 Wolves | `5,000W, 5,000S, 5,000F, 300 Gold` |

---

## 10. Automatic Local Wi-Fi / LAN Multiplayer (Visit & Attack)

### 10.1 Zero-Config Peer Discovery (`NsdManager` / mDNS)

> **v1.1 FIX:** Android 17+ needs the `ACCESS_LOCAL_NETWORK` runtime permission (§25.8). Full protocol: §25.
* When Wi-Fi or mobile hotspot connectivity is active, `LanDiscoveryManager` registers service type `_clashdev._tcp` on a dynamic local TCP port (`ServerSocket(0)`), advertising `chief_name`, `village_name`, `crest_id`, `th_level`, `bds_score`, and `shield_until_epoch`.
* When at least one peer is detected on the local network, a cyan **`[LAN: 1 Nearby]`** pill automatically appears on the Main Base HUD.

### 10.2 Visit & Snapshot PvP Attack Rules
1. **Base Visiting (Read-Only):** Tapping **[Visit]** downloads the peer's `BaseSnapshotPacket` (`< 15 KB`) and opens a read-only camera view of their 40×40 village with quick preset emotes (*"Nice defense!"*, *"Ready for a rematch?"*).
2. **LAN PvP Snapshot Attack:**
   * Tapping **[Attack]** downloads the peer's current base layout and stationed defenders into a local `3-minute` battle instance.
   * **Consequences:** Surviving attacking troops return home, auto-heal, and retain **Veteran Battle XP**; fallen attackers are lost. The defender's buildings and troops **auto-repair/auto-heal** and never suffer permanent loss.
   * **Post-Battle Sync & Shield:** The attacker sends a signed `BattleResultPacket` (stars, destruction %, and deterministic replay seed + deployment timestamps) back over local TCP. Winning awards a **PvP Victory Chest** and grants the defender a **15-minute LAN Raid Shield**.

> **v1.1 FIX:** "signed" is replaced by **deterministic re-simulation verification** by the defender (§25.4); chests are capped (§25.5).
* **Required Android Permissions:** `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, and `CHANGE_WIFI_MULTICAST_STATE` (with `WifiManager.MulticastLock` acquired during active LAN discovery).

---

## 11. First-Launch Onboarding & Starter Village Seed

### 11.1 Chief & Village Registration Modal (< 30 Seconds)
On first launch (`player_save.json` absent), display a single **Chief Registration Card** over the blurred starter village:
1. **Chief Name (`3–16` chars):** Text field + **[Dice]** randomizer button (e.g., *Chief_Ragnar*, *Chief_Valen*).
2. **Village Name (`3–20` chars):** Auto-fills as `"[Chief Name]'s Village"` or customizable + **[Dice]** randomizer.
3. **Banner Crest:** 6 selectable emblems (`Shield`, `Axe`, `Crown`, `Wolf`, `Tower`, `Flame` → ids `shield_01, axe_01, crown_01, wolf_01, tower_01, flame_01`).
4. **Auto Wi-Fi LAN Toggle (Checked by default):** Requests local network permission cleanly upfront. *(All fields remain editable in Settings).*

### 11.2 Initial Starter Village State
* **Resources:** `500 Wood`, `400 Stone`, `500 Food`, `50 Gold`
* **Buildings:** `1x Town Hall (Lv.1)`, `1x Builder Hut` (Chief + 1 Builder), `1x Farm (Lv.1)`, `1x Woodcutter (Lv.1)`, `1x Barracks (Lv.1)`, and `1x Ruined Ancient Gold Mine` on the outer rock vein.
* **Roster:** `1x Hero (Lv.1)`, `3x Swordsmen (Lv.1)`, `2x Archers (Lv.1)`, `1x Farmer (Lv.1)`.
* **Optional 60-Second Guided Tutorial (Skippable):** (1) Assign Farmer to Farm → (2) Place free Lv.1 Archer Tower → (3) Repel a scripted 3-Goblin scout raid.

---

## 12. UI/UX Design System, Workflows, Loading UI & Wireframes

### 12.1 UX Ergonomics & Color Language
* **Safe Zones:** `24dp` horizontal safe-area padding for camera notches/gesture bars; minimum `56dp × 56dp` touch targets in bottom thumb corners.
* **Semantic Color Coding:** **Green** = Valid / Ready / Victory; **Amber/Gold** = Special Resource / Active Upgrade / Boss Alert; **Red** = Invalid / Raid Warning / Spawn Border; **Cyan** = Wi-Fi LAN Active.

### 12.2 Two-Tier Loading UI System
1. **Full-Screen Illustrated Splash / Battle Transition Loader:**
   * Used on **App Boot** and **Entering/Exiting Battles**.
   * Driven by real async progress milestones (`0–25%` JSON/Save load → `25–50%` Offline Tick & Queue resolution → `50–85%` Sprite Atlas & Audio caching → `85–100%` 40×40 A* grid baking) with rotating tactical tips and a `400ms` minimum display hold to avoid visual flicker.
2. **Compact Non-Blocking Modal Spinner:**
   * Used during **LAN Snapshot Sync (`< 15 KB`)** with a rotating shield icon, **"Connecting to [Village]..."** status, a **[Cancel]** button, and a **5-second connection timeout**.

### 12.3 Key Screen Wireframes

#### Main Base HUD (Landscape)
```text
+---------------------------------------------------------------------------------------------------+
| [TH Lv.2] [Builders: 2/3] [Queue: 1/2]      [Wood: 2,450] [Stone: 1,820] [Food: 3,100] [Gold: 145]|
| [Raid in: 12:20] [Call Early!] [LAN: 1 Nearby]                                       [Settings]   |
|                                                                                                   |
|                                     (40x40 Isometric Base Grid)                                   |
|                          - Pinch to Zoom / Single-Finger Drag to Pan                              |
|                          - Tap Building -> Contextual Action Ring (Info / Upgrade / Add Builder)  |
|                                                                                                   |
| [Edit Base]                                                       [Army/Barracks] [Build] [Attack]|
+---------------------------------------------------------------------------------------------------+
```

#### Multi-Builder & Upgrade Queue Drawer
```text
+-------------------------------------------------------+
| ACTIVE CONSTRUCTIONS & QUEUE (Slots: 1/2)         [X] |
+-------------------------------------------------------+
| ACTIVE PROJECTS                                       |
| 1. [Farm Lv.2 -> Lv.3]           Time Left: 04m 31s   |
|    Builders: [Chief] [B1]  (1.77x)   [+Add] [Finish]  |
| 2. [Wall Segment Lv.1 -> Lv.2]   Time Left: 01m 15s   |
|    Builders: [B2]          (1.00x)   [+Add] [Finish]  |
+-------------------------------------------------------+
| UPCOMING QUEUE (Auto-starts when builders free up)    |
| #1 [Archer Tower Lv.1 -> Lv.2]   Cost: 250W 300S      |
|    Target Builders: [ 2 ]        [Move Up] [Cancel]   |
+-------------------------------------------------------+
```

#### Battle HUD (Campaign, Base Defense & LAN PvP)
```text
+---------------------------------------------------------------------------------------------------+
| [Stage 5: Skullcrusher's Gate]   Destruction: 64% [★][★][☆]               Time: 01:48   [1x / 2x] |
| [Retreat]                                                                                         |
|                                                                                                   |
|                                   (Active Combat Battlefield)                                     |
|                        - Red Dashed Border = Valid Spawn Perimeter                                |
|                        - Floating Health Bars + "Lv.3" Veteran Badges on Units                    |
|                                                                                                   |
| [Hero Rally Skill (Ready!)] | [Hero x1] [Spartan Lv3 x4] [Crossbow Lv2 x3] [Swordsman Lv1 x6]     |
+---------------------------------------------------------------------------------------------------+
```

---

## 13. Scalable Android System Architecture

### 13.1 Four-Layer Clean MVVM + Deterministic Simulation Engine

> **v1.1 FIX:** Stack fixed to **Kotlin + C++**: the Domain/Simulation layer (layer 3) is C++17 (`libclashdev_core.so`, integer-only, §17) behind the JNI surface in §29.3; layers 1, 2 and 4 are Kotlin.
```text
+-----------------------------------------------------------------------------------+
| 1. PRESENTATION & RENDER LAYER (Android UI / Game Canvas)                         |
|    • Main Base HUD, Build/Queue Drawer, Barracks XP View, Campaign Map, Battle HUD|
|    • 40x40 Isometric Map Renderer, Camera Pan/Zoom, Floating Damage/Resource FX   |
+-----------------------------------------+-----------------------------------------+
                                          │ Observes StateFlow / Renders Snapshots
                                          ▼
+-----------------------------------------------------------------------------------+
| 2. APPLICATION & SESSION CONTROLLER LAYER                                         |
|    • GameSessionManager (Base Mode vs. Raid vs. Campaign vs. LAN)                 |
|    • AsyncAssetLoader (Stage-based loading progress + sprite/audio caching)       |
|    • LifecycleObserver (Hooks Android onResume/onPause for Offline Tick & Save)   |
+-----------------------------------------+-----------------------------------------+
                                          │ Executes Commands / Queries
                                          ▼
+-----------------------------------------------------------------------------------+
| 3. DETERMINISTIC DOMAIN & SIMULATION ENGINE (Pure C++17 (NDK) Logic - Zero UI)    |
|    • Economy & OfflineTickEngine (12h full + 12h 25% cap, Discrete Event Queue)   |
|    • BuilderQueueManager (Multi-builder k^0.82 speedup & auto-dispatch)           |
|    • Combat & PathfindingEngine (Fixed 20Hz Tick, A* Grid, Armor/Shield, XP)      |
|    • WaveDirector (Base Defense Score evaluator + 5-level Boss spawner)           |
+-----------------------------------------+-----------------------------------------+
                                          │ Reads Configs / Persists State
                                          ▼
+-----------------------------------------------------------------------------------+
| 4. DATA, LOCAL NETWORK & CLOUD OTA INFRASTRUCTURE LAYER                           |
|    • ConfigRepository (Fallback Cascade: filesDir/dlc_cache/ -> assets/)          |
|    • AtomicSaveRepository (filesDir/player_save.json.tmp -> rename + SHA-256)     |
|    • LanMultiplayerService (Android NsdManager mDNS + Local TCP Snapshot Socket)  |
|    • GitHubUpdateManager (3s timeout manifest check, SHA-256 verify, APK install) |
+-----------------------------------------------------------------------------------+
```

### 13.2 Scalability & Maintainability Safeguards
1. **Data-Driven Entity Registry:** Units, buildings, and monsters use modular JSON capability tags (`"tags": ["melee", "anti_cavalry", "frontal_shield"]`) rather than hardcoded `switch/when` blocks so adding TH 6–10 or new troops requires zero core engine rewrites.
2. **Fixed-Timestep Combat (`20 Hz` / `50ms`):** Decouples simulation logic from screen refresh rates (`60fps`/`120fps`) so combat, Veteran XP, and LAN replays are 100% deterministic across all Android devices.
3. **Atomic Save & Schema Migration (`SaveMigrator`):** Writes saves via `.tmp` + `fd.sync()` + atomic rename with SHA-256 checksum verification, plus sequential version migrators (`migrateV1ToV2`) so future updates never break existing player saves.

---

## 14. Data Schemas (`game_config.json` & `player_save.json`)

### 14.1 Static Balance Config (`assets/game_config.json`)

> **v1.1 FIX:** This block is an **excerpt** (float form). The complete, normative file is §27.4 (same keys plus all units, buildings, monsters, tables). Spartan `stone` cost corrected to `0` (Stone is not a troop resource, §2.1). `gold_mine_cap` = max mine **level**.
```json
{
  "version": "1.0.0",
  "economy": {
    "offline_full_cap_sec": 43200,
    "offline_overflow_cap_sec": 43200,
    "offline_overflow_rate": 0.25,
    "builder_speed_exponent": 0.82,
    "base_rates_per_hour": {
      "woodcutter": 120,
      "miner": 100,
      "farm": 150,
      "fishing_port": 180,
      "ancient_gold_mine_per_miner": 12
    }
  },
  "town_hall_limits": {
    "1": { "builder_hut": 1, "wall": 15, "barracks": 1, "farm": 1, "fishing_port": 1, "woodcutter": 1, "miner": 1, "archer_tower": 1, "cannon": 0, "mortar": 0, "gold_mine_cap": 0, "queue_slots": 1, "max_unit_lv": 3 },
    "2": { "builder_hut": 2, "wall": 30, "barracks": 1, "farm": 2, "fishing_port": 1, "woodcutter": 2, "miner": 2, "archer_tower": 2, "cannon": 1, "mortar": 0, "gold_mine_cap": 2, "queue_slots": 2, "max_unit_lv": 4 },
    "3": { "builder_hut": 3, "wall": 50, "barracks": 2, "farm": 3, "fishing_port": 2, "woodcutter": 3, "miner": 2, "archer_tower": 2, "cannon": 2, "mortar": 1, "gold_mine_cap": 3, "queue_slots": 3, "max_unit_lv": 5 },
    "4": { "builder_hut": 4, "wall": 75, "barracks": 2, "farm": 4, "fishing_port": 2, "woodcutter": 3, "miner": 3, "archer_tower": 3, "cannon": 2, "mortar": 1, "gold_mine_cap": 4, "queue_slots": 4, "max_unit_lv": 6 },
    "5": { "builder_hut": 5, "wall": 100, "barracks": 2, "farm": 5, "fishing_port": 3, "woodcutter": 4, "miner": 4, "archer_tower": 4, "cannon": 3, "mortar": 2, "gold_mine_cap": 5, "queue_slots": 5, "max_unit_lv": 7 }
  },
  "units": {
    "spartan": {
      "category": "combat",
      "has_levels": true,
      "tags": ["melee", "anti_cavalry", "frontal_shield"],
      "base_hp": 380,
      "base_dmg": 28,
      "atk_spd": 1.2,
      "range": 1.4,
      "move_spd": 1.9,
      "armor": 0.30,
      "ranged_shield_block": 0.35,
      "bonus_vs_cavalry": 1.50,
      "threat_score": 55,
      "train_cost": { "food": 80, "wood": 30, "stone": 0, "gold": 0 },
      "train_time_sec": 45
    }
  }
}
```

### 14.2 Player Offline Save File (`filesDir/player_save.json`)

> **v1.1 FIX:** Sample corrected: the Town Hall is Lv.3 (a Farm upgrading to Lv.3 needs TH ≥ 3) and the Gold Mine is Lv.2 with 2 miners (slots = mine level). This sample is **illustrative / legacy (`save_version 0` float resources)**; the normative schema is §26.1.
```json
{
  "meta": {
    "save_version": 1,
    "chief_name": "Chief_Alex",
    "village_name": "Ironwood Keep",
    "crest_id": "shield_01",
    "lan_enabled": true,
    "last_saved_epoch_ms": 1797100140000,
    "last_elapsed_realtime_ms": 48291044,
    "checksum": "a9f4e81b2c..."
  },
  "resources": {
    "wood": 2450.5,
    "stone": 1820.0,
    "food": 3100.75,
    "gold": 145.0
  },
  "builders": [
    { "id": "chief", "type": "chief", "assigned_project_id": "proj_01" },
    { "id": "b_1", "type": "builder", "assigned_project_id": "proj_01" },
    { "id": "b_2", "type": "builder", "assigned_project_id": null }
  ],
  "buildings": [
    { "id": "bld_th_01", "type": "town_hall", "level": 3, "grid_x": 18, "grid_y": 18, "state": "active", "assigned_worker_ids": [] },
    { "id": "bld_gold_mine", "type": "ancient_gold_mine", "level": 2, "grid_x": 4, "grid_y": 32, "state": "active", "assigned_worker_ids": ["w_gold_01", "w_gold_02"] },
    { "id": "bld_farm_01", "type": "farm", "level": 2, "grid_x": 12, "grid_y": 22, "state": "upgrading", "assigned_worker_ids": ["w_farm_01"] }
  ],
  "active_projects": [
    {
      "project_id": "proj_01",
      "building_id": "bld_farm_01",
      "action": "upgrade",
      "target_level": 3,
      "work_remaining_sec": 420.5,
      "desired_builders": 2,
      "assigned_builder_ids": ["chief", "b_1"]
    }
  ],
  "upgrade_queue": [
    {
      "queue_id": "q_01",
      "building_id": "bld_twr_01",
      "building_type": "archer_tower",
      "action": "upgrade",
      "target_level": 2,
      "grid_x": 15,
      "grid_y": 14,
      "desired_builders": 1,
      "reserved_cost": { "wood": 250, "stone": 300, "food": 0, "gold": 0 }
    }
  ],
  "workers": [
    { "id": "w_farm_01", "type": "farmer", "level": 2, "assigned_building_id": "bld_farm_01" },
    { "id": "w_gold_01", "type": "gold_miner", "level": 1, "assigned_building_id": "bld_gold_mine" },
    { "id": "w_gold_02", "type": "gold_miner", "level": 2, "assigned_building_id": "bld_gold_mine" }
  ],
  "army": {
    "hero": { "id": "hero_01", "level": 3, "xp": 540, "current_hp": 1180, "state": "stationed" },
    "troops": [
      { "id": "u_101", "type": "spartan", "level": 3, "xp": 480, "current_hp": 529, "state": "stationed" },
      { "id": "u_102", "type": "crossbowman", "level": 2, "xp": 195, "current_hp": 177, "state": "healing" },
      { "id": "u_103", "type": "swordsman", "level": 1, "xp": 45, "current_hp": 220, "state": "stationed" }
    ]
  },
  "raid_state": {
    "wave_number": 5,
    "seconds_until_next_raid": 740,
    "is_boss_wave_next": true
  },
  "campaign_progress": {
    "highest_unlocked_level": 6,
    "stars_by_level": { "1": 3, "2": 3, "3": 2, "4": 3, "5": 2 }
  }
}
```

---

## 15. GitHub Cloud OTA Data & In-App APK Update Pipeline

### 15.1 Repository Layout & `manifest.json`

> **v1.1 FIX:** Add `manifest.json.sig` (Ed25519), `min_app_version_code`, `schema_version`, `engine_version`; `asset_packs/` must also be listed in the manifest. See §27.2.
Host a lightweight index (`manifest.json`, `< 2 KB`) on GitHub (`raw.githubusercontent.com`) alongside hot-patchable JSON configs, sprite packs, and GitHub Release APKs:

```text
clashdev-cloud/
├── manifest.json                 # Master version index checked during Splash Loader
├── configs/
│   ├── game_config.json          # Balance updates, TH 6–10 expansions, new units
│   └── campaign_levels.json      # New campaign acts & boss encounters
└── asset_packs/
    └── pack_v1_1.zip             # Optional new sprites/audio downloaded on demand
```

```json
{
  "latest_app_version_code": 2,
  "latest_app_version_name": "1.1.0",
  "force_app_update": false,
  "apk_download_url": "https://github.com/<owner>/<repo>/releases/download/v1.1.0/app-release.apk",
  "apk_sha256": "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
  "data_patch_version": 4,
  "data_files": [
    {
      "name": "game_config.json",
      "url": "https://raw.githubusercontent.com/<owner>/<repo>/main/configs/game_config.json",
      "sha256": "8f434346648f6b96df89dda901c5176b10a6d83961dd3c1ac88b59b2dc327aa4"
    },
    {
      "name": "campaign_levels.json",
      "url": "https://raw.githubusercontent.com/<owner>/<repo>/main/configs/campaign_levels.json",
      "sha256": "2c26b46b68ffc68ff99b453c1d30413413422d706483bfa0f98a5e886266e7ae"
    }
  ]
}
```

### 15.2 Offline-Safe Update Execution Rules
1. **Strict 3-Second Network Timeout:** During the Splash Loader, attempt to fetch `manifest.json` with a `3,000ms` connect/read timeout. If offline or timed out, immediately proceed using cached or bundled local files with zero error popups.
2. **Hot-Patch Fallback Cascade:** Download newer `data_files` to `.tmp`, verify `SHA-256`, and move into `filesDir/dlc_cache/`. `ConfigRepository` always resolves `filesDir/dlc_cache/` first and falls back to `assets/` if missing or corrupted.
3. **In-App APK Installer:** If `latest_app_version_code > BuildConfig.VERSION_CODE`, prompt the user with **[Update Now]** / **[Later]**. On confirmation, download the APK, verify `apk_sha256`, and launch Android's package installer via `FileProvider` (`android.permission.REQUEST_INSTALL_PACKAGES`).

> **v1.1 FIX:** Only in the `github` build flavor; the `play` flavor never declares `REQUEST_INSTALL_PACKAGES` and opens the Play listing instead (§16.3). The manifest is verified with an Ed25519 signature before any hash is trusted (§27.2).


---

# PART II — ClashDev v1.1 Normative Implementation Addendum

> **How to read this Part.** Sections 1–15 above are the original design and are kept in full (with corrections marked `v1.1`). Sections 16–33 below **complete** every system the original left open, so an implementing agent never has to invent a function, number, rule, file, class or screen. **Rules:** (1) If Part I and Part II disagree, **Part II wins**. (2) If a rule is not in this document, the agent must **not invent it** — it implements the nearest stated rule or raises `OPEN_QUESTION` in `docs/OPEN_QUESTIONS.md` and ships without the feature. (3) **Document authority:** `AGENTS.md` (how agents work) > this SPEC (rules, numbers, data, protocols) > `DESIGN.md` (visual design and UI/UX guidelines: tokens, typography, components, layout, motion) > per-feature `docs/srs/*.md`. `DESIGN.md` owns **appearance only**; where it conflicts with SPEC **behavior** (§28–30), the SPEC wins. (4) All numeric data lives in `assets/game_config.json` and `assets/campaign_levels.json` (embedded in §27 and §23); code must read them, never hard-code them.

---

## 16. Product Identity, Technology Stack & Build Configuration

### 16.1 Identity
| Item | Value |
| :--- | :--- |
| Product name | **ClashDev** (formerly "Offline Clash-Style Strategy Game") |
| Application ID / root package | `dev.clashdev.game` |
| Launcher label | `ClashDev` |
| `versionName` / `versionCode` (first release) | `1.0.0` / `1` |
| `engine_version`, `schema_version`, `protocol_version` | `1`, `1`, `1` |
| mDNS service type | `_clashdev._tcp` (was `_cocoffline._tcp`) |
| Cloud repo name | `clashdev-cloud` (was `offline-coc-cloud`) |
| IP note | The game is *inspired by* the genre. Do **not** use Supercell names, art, sounds, or the string "Clash of Clans" anywhere in the shipped app, store listing, package names or service names. |

### 16.2 Stack (fixed — do not substitute)
| Layer | Choice |
| :--- | :--- |
| Languages | **Kotlin 2.x (JVM target 17)** for the Android shell; **C++17** (NDK) for the deterministic engine |
| Build | Gradle (Kotlin DSL), Android Gradle Plugin 8.x, CMake ≥ 3.22, NDK r27 or newer, `externalNativeBuild` |
| SDK levels | **`minSdk 29` (Android 10 and up)**, `compileSdk 37`, `targetSdk 37` |
| ABIs | `arm64-v8a`, `armeabi-v7a` (release); `x86_64` (debug/emulator only) |
| UI | Jetpack Compose + Material 3 for HUD/menus; world drawn by `GLSurfaceView` (OpenGL ES 3.0) |
| Concurrency | Kotlin Coroutines; **one dedicated sim thread** owns the native engine handle (no other thread may call the engine) |
| JSON | C++: `nlohmann/json` 3.11.x (vendored, header-only). Kotlin: `kotlinx.serialization-json` |
| Crypto/IO | `java.security.MessageDigest` (SHA-256), Google **Tink** `Ed25519Verify` (manifest signature), `java.util.zip.GZIPInputStream/OutputStream`, `HttpsURLConnection` (no OkHttp) |
| Tests | JUnit 5 (Kotlin), GoogleTest (C++) |
| Third-party code allowed | Exactly the list above. Anything else needs an `OPEN_QUESTION`. |

**Golden rule of the boundary:** *every gameplay rule (economy, queues, combat, waves, XP, offline, validation) is implemented only in C++.* Kotlin may only: render, collect input, call JNI, do Android I/O (files, NSD, sockets, HTTP, lifecycle), and display state returned by the engine.

### 16.3 Build flavors (resolves the Play-policy conflict)
| Flavor | Distribution | `REQUEST_INSTALL_PACKAGES` | In-app APK installer (§15.2 rule 3) | Data/asset OTA (§27) |
| :--- | :--- | :---: | :---: | :---: |
| `github` | GitHub Releases (sideload) | **Yes** | **Yes** | Yes |
| `play` | Google Play | **No** (must not be declared) | **No** — "Update available" opens the Play listing with a `market://details?id=dev.clashdev.game` intent | Yes (data only; never executable code) |

### 16.4 Permissions (manifest)
`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `ACCESS_LOCAL_NETWORK` (runtime on Android 17+ / API 37, see §25.8), `VIBRATE`; `github` flavor only: `REQUEST_INSTALL_PACKAGES`. No location, storage, camera, microphone or contacts permission is ever requested.

### 16.5 Repository layout
```text
clashdev/
├── AGENTS.md  DESIGN.md  CHANGELOG.md  README.md      (AGENTS.md = agent rules; DESIGN.md = UI/UX authority)
├── docs/            SPEC.md (this file)  OPEN_QUESTIONS.md  GOLDEN_VECTORS.md  srs/<feature>.md
├── app/             (Kotlin, Gradle module :app)
│   └── src/main/{kotlin/dev/clashdev/game, res, assets, jniLibs-none}
│        assets/game_config.json  assets/campaign_levels.json
├── core/            (C++17 CMake project -> libclashdev_core.so)
│   ├── include/clashdev/*.h   src/*.cpp   third_party/nlohmann/json.hpp
│   └── tests/ (GoogleTest)    CMakeLists.txt
├── tools/           (optional Kotlin/JVM or Python helpers; none required at runtime)
└── cloud/           (mirror of the clashdev-cloud GitHub repo: manifest.json, configs/, asset_packs/)
```

---

## 17. Normative Conventions & Deterministic Math Core

> Resolves "100% deterministic on all devices". **The C++ engine uses integers only.** No `float`/`double`, no `std::pow`, `sqrt`, `sin`, no `<random>`, no unordered containers iterated for logic.

### 17.1 Units & integer types
| Quantity | Representation |
| :--- | :--- |
| Resources | `int64` **milli-units** (1 Wood = 1000). UI shows `floor(milli/1000)`. Fractional remainder carried in `int64 rem` per resource (see §17.4). |
| Time (sim) | `int64` milliseconds; one tick = **50 ms** (`20 Hz`); wall-clock deltas in whole seconds. |
| Position | `int32` **milli-tiles** (`1000` = one tile). A tile `(tx,ty)` has center `(tx*1000+500, ty*1000+500)`. Origin top-left, `x → right`, `y → down`. |
| Percent / multiplier | **basis points (bp)**: `10000` = 1.00×; armor `0.35` = `3500 bp`. |
| HP, damage, XP | `int32` / `int64` whole numbers (XP in milli-XP during a battle). |
| Speed | milli-tiles per second; per tick = `move_spd_milli / 20` (all config speeds are multiples of 0.1 so this is exact). |
| Attack interval | ticks = `atk_spd_ms / 50` (all config values are multiples of 50 ms). |

### 17.2 Rounding & helpers (copy exactly)
```cpp
inline int64_t mul_bp(int64_t a, int64_t bp)  { return (a * bp + 5000) / 10000; }      // round half up, a >= 0
inline int64_t div_rnd(int64_t a, int64_t b)  { return (2 * a + b) / (2 * b); }          // round half up, a >= 0, b > 0
inline int64_t ceil_div(int64_t a, int64_t b) { return (a + b - 1) / b; }
inline int64_t sqr(int64_t v) { return v * v; }
uint32_t isqrt64(uint64_t n) { uint64_t r = 0, bit = 1ULL << 62; while (bit > n) bit >>= 2;
  while (bit) { if (n >= r + bit) { n -= r + bit; r = (r >> 1) + bit; } else r >>= 1; bit >>= 2; } return (uint32_t)r; }
```
`Round()` in Part I formulas means `div_rnd` / `mul_bp` as appropriate. Levels are 1-based; table index = `Lv-1`.

### 17.3 Frozen constant tables (also in `game_config.json → tables`)
All power/exponent formulas of Part I are evaluated **only** through these tables. Tables are indexed by `n = Lv − 1` unless stated.

| n (=Lv-1) | HP ×1.18^n (bp) | DMG ×1.16^n (bp) | Wall HP ×1.25^n (bp) | BDS def ×1.20^n | BDS wall ×1.15^n | BDS hero ×1.22^n | Cost ×1.65^n (bp) |
|:-:|--:|--:|--:|--:|--:|--:|--:|
| 0 | 10000 | 10000 | 10000 | 10000 | 10000 | 10000 | 10000 |
| 1 | 11800 | 11600 | 12500 | 12000 | 11500 | 12200 | 16500 |
| 2 | 13924 | 13456 | 15625 | 14400 | 13225 | 14884 | 27225 |
| 3 | 16430 | 15609 | 19531 | 17280 | 15209 | 18158 | 44921 |
| 4 | 19388 | 18106 | 24414 | 20736 | 17490 | 22153 | 74120 |
| 5 | 22878 | 21003 | 30518 | 24883 | 20114 | 27027 | 122298 |
| 6 | 26996 | 24364 | 38147 | 29860 | 23131 | 32973 | 201792 |
| 7 | 31855 | 28262 | 47684 | 35832 | 26600 | 40227 | 332957 |
| 8 | 37589 | 32784 | 59605 | 42998 | 30590 | 49077 | 549378 |
| 9 | 44355 | 38030 | 74506 | 51598 | 35179 | 59874 | 906474 |
| 10 | 52338 | 44114 | 93132 | 61917 | 40456 | 73046 | — |
| 11 | 61759 | 51173 | 116415 | 74301 | 46524 | 89117 | — |

**Build-time scale** `time_scale_milli[Lv-1] = round(Lv^1.8 × 1000)` and **XP** table:

| Lv→Lv+1 | XP needed | Cumulative XP to reach Lv+1 | Lv^1.8 time scale (milli) |
|:-:|--:|--:|--:|
| 1→2 | 100 | 100 | 1000 |
| 2→3 | 314 | 414 | 3482 |
| 3→4 | 613 | 1027 | 7225 |
| 4→5 | 985 | 2012 | 12126 |
| 5→6 | 1423 | 3435 | 18119 |
| 6→7 | 1923 | 5358 | 25158 |
| 7→8 | 2480 | 7838 | 33203 |
| 8→9 | 3091 | 10929 | 42224 |
| 9→10 | 3754 | 14683 | 52196 |
| 10→11 | 4467 | 19150 | 63096 |

**Builder speed** `k^0.82` (replaces `Math.pow`; `k` = number of builders on a project, 1…6):

| k | k^0.82 (bp) | Ticks to finish a 600 s project (work 600000 ms) |
|:-:|--:|--:|
| 1 | 10000 | 12000 |
| 2 | 17654 | 6798 |
| 3 | 24617 | 4875 |
| 4 | 31167 | 3851 |
| 5 | 37424 | 3207 |
| 6 | 43459 | 2762 |

### 17.4 Integer forms of every Part-I formula
* **Scaled stat** `scaled(base, tableId, Lv) = mul_bp(base, table[Lv-1])`. Units/monsters/defenses: HP with `hp_scale_bp`, damage with `dmg_scale_bp`. Walls: HP with `wall_hp_scale_bp`. **Valid Lv range 1…12.**
* **Upgrade cost** `Cost(Lv) = mul_bp(BaseCost, cost_scale_bp[Lv-1])` per resource. **Build time (s)** `Time(Lv) = div_rnd(BaseTimeSec * time_scale_milli[Lv-1], 1000)`.
* **Production rate (milli per hour)**, evaluated in this order with `mul_bp` after each multiplication:
  `r = base_milli_per_hour (=rate_per_hour*1000)` → `r = mul_bp(r, 10000 + 2500*(BldgLv-1))` → `r = mul_bp(r, WorkerMultBp)` → `r = mul_bp(r, TerrainBp)`.
  `WorkerMultBp = 10000 + 1500*(WorkerLv-1)` (Farm/Port; `0` if no worker), `10000` for Woodcutter/Miner; `TerrainBp = 12000` for a Woodcutter whose footprint is 8-adjacent to a FOREST tile, else `10000`.
  **Ancient Gold Mine:** `r = Σ_i mul_bp(12000, 10000 + 2000*(MinerLv_i-1))`, then `r = mul_bp(r, 10000 + 1000*(MineLv-1))`.
* **Accumulation (exact, no drift).** For each resource keep `int64 milli` and `int64 rem` (`0 ≤ rem < 360000`). For a time slice of `s` seconds at efficiency `pct` (100 or 25):
  `N = r * s * pct + rem; milli += N / 360000; rem = N % 360000;`
* **Builder progress.** Project stores `work_remaining_ms` and `work_carry` (`0…9999`). Per tick with `k` builders: `acc = dt_ms * builder_speed_bp[k-1] + work_carry; work_remaining_ms -= acc / 10000; work_carry = acc % 10000;` Done when `work_remaining_ms ≤ 0`. Display time = `ceil_div(work_remaining_ms * 10000, builder_speed_bp[k-1]) / 1000` seconds.
* **Gold instant finish** (§19.9) and **healing cost** (§20.6) are integer formulas in their sections.

### 17.5 Deterministic RNG (the only RNG allowed)
```cpp
struct Rng { uint64_t s;
  uint64_t next() { uint64_t z = (s += 0x9E3779B97F4A7C15ULL);
                    z = (z ^ (z >> 30)) * 0xBF58476D1CE4E5B9ULL; z = (z ^ (z >> 27)) * 0x94D049BB133111EBULL; return z ^ (z >> 31); }
  uint32_t range(uint32_t n) { return (uint32_t)(((next() >> 32) * (uint64_t)n) >> 32); } };  // [0, n)
```
Seeds: raid battle seed = `hash64(player_id_low64 XOR wave_number)` where `hash64(x)` is one `next()` of `Rng{x}`; campaign battle seed = `Rng{level_id * 0x1000193 + replay_counter}.next()`; LAN battle seed = chosen by attacker (`u64`) and sent in the result packet. RNG is used **only** for: raid spawn edge & spawn jitter, Mortar/Cannon tie-breaks, and chest rolls (none in v1). All other decisions are tie-broken by entity id.

### 17.6 Identifiers
`entity_id` = monotonic `uint32` from `next_entity_id` (persisted). String ids in saves (`bld_farm_01`, `proj_01`, `q_01`, `u_101`, `w_farm_01`) are `prefix + counter` strings generated from the same counter (`bld_`, `proj_`, `q_`, `u_`, `w_`). `player_id` = random UUIDv4 created at first launch.

### 17.7 JSON number rule
Config floats are decimals with ≤ 4 fractional digits and are converted **once at load** with `llround(x * scale)` (`scale` = 1000 for seconds/tiles/speeds, 10000 for armor/bonus fractions). After loading, no floating point exists in the engine.

---

## 18. World Map, Terrain, Coordinates & Placement

### 18.1 Home map (40×40)
Terrain rectangles are `[x0,y0,x1,y1]` inclusive and live in `game_config.json → terrain`.
| Terrain | Rectangles | Walk | Build |
| :--- | :--- | :---: | :--- |
| FOREST | `[0,0,39,3]`, `[36,4,39,19]` | yes | no |
| ROCK (quarry nodes) | `[0,10,3,25]` | **no** | no |
| WATER | `[0,38,39,39]`, `[38,20,39,37]` | **no** | no |
| SHORE | `[4,36,35,37]` | yes | **Fishing Port only** |
| GRASS (buildable) | `[4,4,35,35]` minus the gold vein | yes | all other buildings |
| GOLD VEIN (reserved) | `[4,32,7,35]` | yes | Ancient Gold Mine only (fixed at `(4,32)`) |
| Everything else | open ground | yes | no |

### 18.2 Placement validation (all must pass; error code in brackets)
1. Entire footprint inside the allowed build rectangle for that type `[ERR_BAD_TERRAIN]`.
2. Footprint tiles unoccupied by any building/construction site `[ERR_OVERLAP]`.
3. Count of that type `<` `town_hall_limits[TH].<type>` `[ERR_LIMIT]` (Builder Hut uses `builder_hut`; Walls use `wall`).
4. **Stone Miner:** footprint 8-adjacent to ≥ 1 ROCK tile `[ERR_NEEDS_QUARRY]`.
5. **Fishing Port:** footprint inside SHORE and 8-adjacent to ≥ 1 WATER tile `[ERR_NEEDS_COAST]`.
6. **Woodcutter:** no requirement; gets `+20%` only when 8-adjacent to FOREST (§17.4).
7. `enemy_only` types (`hut`, `command_tent`, `fortress_tent`) can never be placed by the player `[ERR_NOT_PLACEABLE]`.
8. A building under construction/upgrade cannot be moved `[ERR_BUSY]`. Moving is free and instant otherwise (Edit Base mode).

Footprints (w×h tiles) are in §19.1. A building's `(grid_x, grid_y)` is its **top-left tile**.

### 18.3 Battle maps
* **Campaign:** full 40×40 open grass (all walkable, no terrain bonuses).
* **LAN attack:** the defender's real home map **including terrain** (ROCK/WATER impassable).
* **Raid defense:** the player's home map.
* **Deploy band** (where attacking troops may be dropped; drawn as the red dashed border): any walkable tile with `min(x, y, 39-x, 39-y) ≤ 1`.
* **Raid spawn windows** (`constants.wave.spawn_edges`): `N: x14–25,y0`; `E: x39,y6–17`; `W: x0,y27–34`. South is sea (never used).

---

## 19. Complete Building Catalog, Construction & Workers

### 19.1 Catalog (all values also in `game_config.json → buildings`)
| `type_id` | Building | Footprint | Base HP (Lv1) | Levels? | Placeable by player | Tags |
| :-: | :--- | :-: | --: | :-: | :-: | :--- |
| 1 | town_hall | 4×4 | 1500 | yes (1–5) | no (starts built) | core |
| 2 | builder_hut | 2×2 | 250 | no | yes | support |
| 3 | wall | 1×1 | 400 | yes | yes | wall |
| 4 | barracks | 3×3 | 600 | yes | yes | military |
| 5 | farm | 3×3 | 300 | yes | yes | resource |
| 6 | fishing_port | 3×2 | 300 | yes | yes | resource |
| 7 | woodcutter | 2×2 | 280 | yes | yes | resource |
| 8 | miner (Stone Miner) | 2×2 | 280 | yes | yes | resource |
| 9 | ancient_gold_mine | 4×4 | 900 | yes | rebuild only | resource, landmark |
| 10 | archer_tower | 2×2 | 450 | yes | yes | defense |
| 11 | cannon | 2×2 | 550 | yes | yes | defense |
| 12 | mortar | 3×3 | 420 | yes | yes | defense |
| 13 | hut | 2×2 | 200 | no | no (campaign only) | enemy_only |
| 14 | command_tent | 3×3 | 800 | no | no | enemy_only, tent |
| 15 | fortress_tent | 3×3 | 1600 | no | no | enemy_only, tent |

Structure HP at level `Lv` = `mul_bp(BaseHP, hp_scale_bp[Lv-1])` (walls use `wall_hp_scale_bp`). Structure armor = 0. Defensive weapon stats are in §6.2 (Lv1) and scale with `dmg_scale_bp`.

### 19.2 Cost and build-time tables (generated from `BaseCost`/`BaseTime` and §17.4; `Lv` = target level)
Level 1 of a new building uses the Lv1 row. Cost is paid **upfront in all four resources** (§4.4).

| Building | Lv | Wood | Stone | Food | Gold | Build time (s) | HP |
|:--|:-:|--:|--:|--:|--:|--:|--:|
| town_hall | 2 | 825 | 660 | 495 | 33 | 2089 | 1770 |
| town_hall | 3 | 1361 | 1089 | 817 | 54 | 4335 | 2089 |
| town_hall | 4 | 2246 | 1797 | 1348 | 90 | 7276 | 2465 |
| town_hall | 5 | 3706 | 2965 | 2224 | 148 | 10871 | 2908 |
| barracks | 1 | 250 | 150 | 200 | 0 | 240 | 600 |
| barracks | 2 | 413 | 248 | 330 | 0 | 836 | 708 |
| barracks | 3 | 681 | 408 | 545 | 0 | 1734 | 835 |
| barracks | 4 | 1123 | 674 | 898 | 0 | 2910 | 986 |
| barracks | 5 | 1853 | 1112 | 1482 | 0 | 4349 | 1163 |
| farm | 1 | 120 | 40 | 0 | 0 | 120 | 300 |
| farm | 2 | 198 | 66 | 0 | 0 | 418 | 354 |
| farm | 3 | 327 | 109 | 0 | 0 | 867 | 418 |
| farm | 4 | 539 | 180 | 0 | 0 | 1455 | 493 |
| farm | 5 | 889 | 296 | 0 | 0 | 2174 | 582 |
| fishing_port | 1 | 180 | 60 | 0 | 0 | 150 | 300 |
| fishing_port | 2 | 297 | 99 | 0 | 0 | 522 | 354 |
| fishing_port | 3 | 490 | 163 | 0 | 0 | 1084 | 418 |
| fishing_port | 4 | 809 | 270 | 0 | 0 | 1819 | 493 |
| fishing_port | 5 | 1334 | 445 | 0 | 0 | 2718 | 582 |
| woodcutter | 1 | 80 | 30 | 0 | 0 | 90 | 280 |
| woodcutter | 2 | 132 | 50 | 0 | 0 | 313 | 330 |
| woodcutter | 3 | 218 | 82 | 0 | 0 | 650 | 390 |
| woodcutter | 4 | 359 | 135 | 0 | 0 | 1091 | 460 |
| woodcutter | 5 | 593 | 222 | 0 | 0 | 1631 | 543 |
| miner | 1 | 110 | 0 | 30 | 0 | 100 | 280 |
| miner | 2 | 182 | 0 | 50 | 0 | 348 | 330 |
| miner | 3 | 299 | 0 | 82 | 0 | 723 | 390 |
| miner | 4 | 494 | 0 | 135 | 0 | 1213 | 460 |
| miner | 5 | 815 | 0 | 222 | 0 | 1812 | 543 |
| ancient_gold_mine (rebuild) | 1 | 1200 | 900 | 800 | 0 | 1500 | 900 |
| ancient_gold_mine | 2 | 990 | 743 | 660 | 0 | 3134 | 1062 |
| ancient_gold_mine | 3 | 1634 | 1225 | 1089 | 0 | 6503 | 1253 |
| ancient_gold_mine | 4 | 2695 | 2021 | 1797 | 0 | 10913 | 1479 |
| ancient_gold_mine | 5 | 4447 | 3335 | 2965 | 0 | 16307 | 1745 |
| archer_tower | 1 | 150 | 180 | 0 | 0 | 90 | 450 |
| archer_tower | 2 | 248 | 297 | 0 | 0 | 313 | 531 |
| archer_tower | 3 | 408 | 490 | 0 | 0 | 650 | 627 |
| archer_tower | 4 | 674 | 809 | 0 | 0 | 1091 | 739 |
| archer_tower | 5 | 1112 | 1334 | 0 | 0 | 1631 | 872 |
| cannon | 1 | 250 | 300 | 0 | 0 | 150 | 550 |
| cannon | 2 | 413 | 495 | 0 | 0 | 522 | 649 |
| cannon | 3 | 681 | 817 | 0 | 0 | 1084 | 766 |
| cannon | 4 | 1123 | 1348 | 0 | 0 | 1819 | 904 |
| cannon | 5 | 1853 | 2224 | 0 | 0 | 2718 | 1066 |
| mortar | 1 | 400 | 450 | 0 | 0 | 240 | 420 |
| mortar | 2 | 660 | 743 | 0 | 0 | 836 | 496 |
| mortar | 3 | 1089 | 1225 | 0 | 0 | 1734 | 585 |
| mortar | 4 | 1797 | 2021 | 0 | 0 | 2910 | 690 |
| mortar | 5 | 2965 | 3335 | 0 | 0 | 4349 | 814 |
| wall | 1 | 20 | 10 | 0 | 0 | 10 | 400 |
| wall | 2 | 33 | 17 | 0 | 0 | 35 | 500 |
| wall | 3 | 54 | 27 | 0 | 0 | 72 | 625 |
| wall | 4 | 90 | 45 | 0 | 0 | 121 | 781 |
| wall | 5 | 148 | 74 | 0 | 0 | 181 | 977 |

### 19.3 Town Hall upgrade rules (resolves the circular `MaxBldgLv = TH_Level`)
* The Town Hall is **exempt** from `MaxBldgLv`: it may be upgraded `Lv → Lv+1` up to **Lv 5**.
* Cost/time: the `town_hall` rows above. It is one project (`action: "upgrade"`, `building_type: town_hall`). Only **one** Town Hall upgrade may be queued/active at a time `[ERR_TH_BUSY]`.
* On completion: all `town_hall_limits` for the new level apply immediately; `queue_slots`, `max_unit_lv` rise; the Ancient Gold Mine becomes rebuildable at **TH 2**.
* Queue entries needing the new TH level may be queued **behind** the TH upgrade (field `requires_project_id`).

### 19.4 Builder Huts
Hut number `n` (2…5) costs `Round(200·1.65^(n−1))` Wood + `Round(100·1.65^(n−1))` Stone and takes `300·n^1.8` s:

| Hut # | Wood | Stone | Build time (s) | Workers after |
|:-:|--:|--:|--:|:-:|
| 1 | free (starter) | free | built | Chief + 1 |
| 2 | 330 | 165 | 1045 | Chief + 2 |
| 3 | 545 | 272 | 2168 | Chief + 3 |
| 4 | 898 | 449 | 3638 | Chief + 4 |
| 5 | 1482 | 741 | 5436 | Chief + 5 |
When a hut completes, one new **Builder** (`b_<n-1>`) is created idle. Huts and the Chief never level and are never damaged by raids' permanent rules (§22). Builder walking is **cosmetic only**: a builder is dispatched to a project after a flat `builder_dispatch_delay_sec = 2` s (no pathing in the simulation).

### 19.5 Walls
* 1×1, one wall = one building entity. Player draws a line (≤ the remaining wall count) in Build mode; each wall is a separate construction project **but all walls placed in one drag are grouped into one queue entry** `action: "construct_batch"` whose work = Σ individual times and cost = Σ individual costs.
* **Batch upgrade:** `action: "upgrade_batch"` with `building_ids` (1…25 walls, all the same current level, target `level+1 ≤ MaxBldgLv`). Work and cost are sums; one entry consumes one queue slot / one builder-set.

### 19.6 Ancient Gold Mine (corrected)
* Ruined at TH 1, rebuildable at TH ≥ 2 via `action: "rebuild"` (cost/time in §19.2 row "rebuild"), producing a **Lv 1** mine.
* **Gold Miner slots = current mine level** (Lv1 = 1 miner … Lv5 = 5 miners). The `(Cap: n)` in the §3.1 table and the `gold_mine_cap` JSON key mean **the maximum mine level allowed at that TH** (= TH level). A gold mine can never have more miners than its level.
* If damaged to HP 0 in a raid it becomes `state: "damaged"` (HP floor 1, production paused) and is restored to `active` at raid end (§7.2). It is never destroyed or removed.

### 19.7 Workers (Farmer, Fisherman, Gold Miner)
| Worker | Works at | Slots | Hire cost (instant) | Level cap |
| :--- | :--- | :--- | :--- | :-: |
| Farmer | Farm | 1 per Farm | 50 Food | TH level |
| Fisherman | Fishing Port | 1 per Port | 50 Food | TH level |
| Gold Miner | Ancient Gold Mine | = mine level | 120 Food + 5 Gold | TH level |
* Woodcutters and Stone Miners have a built-in crew; no worker object exists for them.
* **Upgrade** (`UPGRADE_WORKER`): target level `L ≤ TH`; cost `Food = mul_bp(90, cost_scale_bp[L-1])`; time `div_rnd(45·time_scale_milli[L-1], 1000)` s. It uses **no builder**; at most **2** worker upgrades run at once; extra ones wait FIFO (paid upfront). Workers can be reassigned (`ASSIGN_WORKER`) instantly between buildings of the same type.
* Starter: 1 Farmer Lv1 assigned to the starter Farm.

### 19.8 Project & queue state machine (resolves §4.4 ambiguities)
1. **Active projects** are limited only by the number of builders. **Queue slots** (`queue_slots`) count only **waiting** entries (HUD `Queue: 1/2` = 1 waiting of 2 slots). The drawer header therefore reads `Slots: waiting/capacity`.
2. **Submit:** if ≥ 1 builder is idle → project becomes active immediately (no slot used). Else if `waiting < queue_slots` → appended to the queue. Else `ERR_QUEUE_FULL`. Cost is deducted at submit; failure to pay → `ERR_INSUFFICIENT_RESOURCES` (nothing changes).
3. **Dependency:** an entry may carry `requires_project_id`; it is skipped (not blocking later entries) until that project completes. An entry is rejected at submit if it needs a level above the current TH cap and has no valid `requires_project_id` `[ERR_TH_REQUIRED]`.
4. **desired_builders** `1…6` (clamped to the number of builders that exist). A new active project takes `min(desired, idle)` builders.
5. **Auto-dispatch** whenever a builder becomes idle, in this priority: (a) the active project with the lowest `project_id` whose `assigned < desired`; (b) the first runnable queue entry (index order). Builder must wait the 2 s dispatch delay before contributing (during which `k` excludes it).
6. **Manual** `ADD_BUILDER(project, builder)` takes an **idle** builder only. `REMOVE_BUILDER` returns the builder to idle and sets `desired_builders = remaining`; a project with 0 builders is `paused` (0 progress) and resumes when one is added.
7. **Cancel:** queued → refund 100 %; active → refund `floor(75 %)` of each resource; builders return to idle. Cancelling a Town Hall upgrade that other entries depend on cancels (with 100 % refund) those dependents.
8. **Completion** (at the tick `work_remaining_ms ≤ 0`): building level/state updated, rates recomputed, builders freed → auto-dispatch (same tick, lowest id first).

### 19.9 Instant finish (Gold)
`FINISH_NOW` on a project: `gold = max(1, ceil_div(remaining_display_seconds, 300))`. Training: `ceil_div(remaining_sec, 240)`. Hero recovery: `ceil_div(remaining_sec, 120)`. Fails with `ERR_INSUFFICIENT_RESOURCES` if Gold is short. The UI shows the exact Gold cost on the **[Finish]** button.

---

## 20. Complete Army System

### 20.1 Housing, Barracks levels & queue
| Rule | Value |
| :--- | :--- |
| Housing per Barracks | `12 + 6·(BarracksLv − 1)` (TH5 with two Barracks Lv5 = 72) |
| Total housing | sum over completed Barracks. Units in the training queue **count** toward housing. The Hero uses a separate slot (no housing). |
| Training queue per Barracks | `4 + BarracksLv` slots, FIFO, one unit trains at a time per Barracks, Barracks train in parallel |
| Train time | `train_time_sec × (10000 − 500·(BarracksLv−1)) / 10000` rounded half up; the **Barracks that has the shortest queue** receives a newly queued unit (ties → lowest building id) |
| Training cost | paid at queue time (upfront). Cancel refunds 100 % (if not started) / 50 % floor (if started) |
| Unit unlocks | by **Barracks level**: Lv1 Swordsman, Spearman, Archer · Lv2 Spartan, Crossbowman, Light Cavalry · Lv3 Knight · Lv4 Heavy Cavalry |
| Trained unit level | always Lv 1, XP 0 |

### 20.2 Roster, costs, housing & threat (generated from config)

| Unit | Housing | Barracks Lv | Food | Wood | Stone | Gold | Train (s) | Threat | Tags |
|:--|:-:|:-:|--:|--:|--:|--:|--:|--:|:--|
| swordsman | 1 | 1 | 40 | 20 | 0 | 0 | 20 | 25 | melee, infantry |
| spearman | 1 | 1 | 45 | 25 | 0 | 0 | 22 | 25 | melee, infantry, reach |
| archer | 1 | 1 | 50 | 30 | 0 | 0 | 24 | 25 | ranged |
| spartan | 2 | 2 | 80 | 30 | 0 | 0 | 45 | 55 | melee, infantry, reach, anti_cavalry, frontal_shield, tank |
| crossbowman | 2 | 2 | 70 | 40 | 0 | 0 | 40 | 40 | ranged, armor_pierce |
| light_cavalry | 3 | 2 | 90 | 40 | 0 | 0 | 50 | 40 | melee, cavalry |
| knight | 3 | 3 | 100 | 0 | 0 | 8 | 60 | 55 | melee, infantry, tank |
| heavy_cavalry | 4 | 4 | 140 | 0 | 0 | 12 | 80 | 75 | melee, cavalry, tank |
Hero base stats, rally and recovery are in `game_config.json → hero` (§6.1 row + §20.4).

### 20.3 Scaled stats by level (HP/DMG, from §17.3 tables)

| Entity | Lv1 HP/DMG | Lv2 HP/DMG | Lv3 HP/DMG | Lv4 HP/DMG | Lv5 HP/DMG | Lv6 HP/DMG | Lv7 HP/DMG |
|:--|--:|--:|--:|--:|--:|--:|--:|
| hero | 850/55 | 1003/64 | 1184/74 | 1397/86 | 1648/100 | 1945/116 | 2295/134 |
| swordsman | 220/22 | 260/26 | 306/30 | 361/34 | 427/40 | 503/46 | 594/54 |
| spearman | 180/20 | 212/23 | 251/27 | 296/31 | 349/36 | 412/42 | 486/49 |
| archer | 110/18 | 130/21 | 153/24 | 181/28 | 213/33 | 252/38 | 297/44 |
| spartan | 380/28 | 448/32 | 529/38 | 624/44 | 737/51 | 869/59 | 1026/68 |
| crossbowman | 150/36 | 177/42 | 209/48 | 246/56 | 291/65 | 343/76 | 405/88 |
| light_cavalry | 260/26 | 307/30 | 362/35 | 427/41 | 504/47 | 595/55 | 702/63 |
| knight | 520/44 | 614/51 | 724/59 | 854/69 | 1008/80 | 1190/92 | 1404/107 |
| heavy_cavalry | 580/52 | 684/60 | 808/70 | 953/81 | 1125/94 | 1327/109 | 1566/127 |
| goblin_raider | 95/14 | 112/16 | 132/19 | 156/22 | 184/25 | 217/29 | 256/34 |
| goblin_slinger | 85/16 | 100/19 | 118/22 | 140/25 | 165/29 | 194/34 | 229/39 |
| dire_wolf | 210/25 | 248/29 | 292/34 | 345/39 | 407/45 | 480/53 | 567/61 |
| orc_brute | 480/38 | 566/44 | 668/51 | 789/59 | 931/69 | 1098/80 | 1296/93 |
| siege_troll | 1850/95 | 2183/110 | 2576/128 | 3040/148 | 3587/172 | 4232/200 | 4994/231 |
| armored_siege_troll | 1850/95 | 2183/110 | 2576/128 | 3040/148 | 3587/172 | 4232/200 | 4994/231 |
| flame_siege_troll | 1850/95 | 2183/110 | 2576/128 | 3040/148 | 3587/172 | 4232/200 | 4994/231 |
| siege_titan | 4625/110 | 5458/128 | 6440/148 | 7599/172 | 8967/199 | 10581/231 | 12486/268 |

### 20.4 Hero
* One Hero (Lv1 at start). HP/damage scale with the unit tables; XP ×1.25 (`12500 bp`); max level `TH+2`.
* **Rally Skill** (active, `[Hero Rally Skill]` button): for **8 s** all friendly units within **6 tiles** of the Hero get **+30 % move speed** and **+20 % attack speed**; **cooldown 45 s**; ready at battle start. AI-controlled (LAN defense) uses it when ≥ 3 allies and ≥ 1 enemy are within 6 tiles.
* **Gold Training** (the "Hero upgrade"): `TRAIN_HERO_GOLD(gold)` converts Gold to XP at **20 XP per Gold**, instantly, never exceeding the XP needed for the current cap level (`MaxUnitLv`).
* **Recovery:** KO'd in battle → `recovering` for **600 s** (instant-finish via Gold, §19.9); a surviving hurt Hero heals for `180 s × missing_hp_fraction`. Never lost permanently.

### 20.5 Unit states
`stationed` (at home, counts fully in BDS) · `away` (deployed in Campaign/LAN battle) · `returning` (survivor, 30 s `march_back_sec`) · `healing` · `recovering` (Hero KO). `away`, `returning` and units with HP < 50 % count **50 %** in BDS (§22.1).

### 20.6 Healing (resolves "short recovery timer using Food")
After any battle each surviving unit with `hp < max_hp` becomes `healing` after `returning`: duration `ceil(full_heal_sec(120) × missing_hp / max_hp)` s, **in parallel for all units**; cost at heal start `Food = ceil_div(train_food × 20 × missing_hp, 100 × max_hp)` (0 for Knight/Heavy Cav's food part uses their Food cost too). If Food is insufficient the unit waits in `healing` with `heal_blocked: true` and resumes the moment Food suffices (processed by ascending unit id). Troops KO'd during **Base Defense** are revived at 100 % after the same healing rule applied to `max_hp` missing.

---

## 21. Battle Simulation Rules (all modes: Base Defense, Campaign, LAN Attack)

### 21.1 Tick pipeline (fixed 20 Hz, strictly in this order, entities iterated by ascending `entity_id`)
1. Apply **scheduled commands** for this tick (deploy unit, Hero Rally, Retreat).
2. **Raid spawns** (Base Defense only, §22.3).
3. Update **timers/statuses** (cooldowns, Burn, Rally, Enrage check, Slam timer).
4. **Retarget** (every `retarget_ticks = 10` ticks per entity, or immediately if target dead).
5. **Move** (§21.4).
6. **Attack** (cooldown ready and target in range → apply melee damage immediately, or spawn projectile).
7. **Resolve projectiles** (ascending id).
8. **Deaths**: remove entities with `hp ≤ 0`; credit kill XP; structures set `destroyed`.
9. **End checks** (§21.8). 10. `tick++`.
Damage is applied **sequentially** within a tick (no simultaneous-damage buffering).

### 21.2 Deployment (Campaign / LAN)
Before and during the 180 s timer the player taps a card then a tile in the **deploy band** (§18.3); one tap = one unit of that card (cards show `Type Lv × remaining`). The unit appears at the tile center. `DEPLOY_UNIT` is a scheduled command stored in the battle command log (needed for replay/checkpoint). Hero is deployed like a unit. Max deployed = army housing (all available units), no extra cap. The timer starts at the **first deploy**.

### 21.3 Targeting (deterministic; ties → shortest squared distance, then lowest `entity_id`)
* **Distance** = squared Euclid in milli-tiles from the actor's center to the nearest point of the target footprint (units: to the target center). **In range** = `dist² ≤ range²`.
* **Attackers (player units) in Campaign/LAN:** default target = nearest *defensive building or monster unit* within `aggro_tiles = 7`; else the nearest non-wall structure. `light_cavalry` first prefers the nearest `ranged` monster; `spearman`/`spartan` first prefer the nearest `cavalry` monster within 7 tiles. Walls are targeted only when no route exists (§21.4).
* **Defenders (player units in Base Defense / LAN defense AI):** stand at their **home tile** (§21.9), engage the nearest enemy within `aggro_tiles = 7` of themselves, return when no enemy within `leash_tiles = 12` of home.
* **Monsters** (priority list, first non-empty set, nearest member; fallback Town Hall, else nearest structure):
  `goblin_raider`: resource buildings ∪ player combat units · `goblin_slinger`: player combat units ∪ defenses · `dire_wolf`: player `ranged` units, else player combat units · `orc_brute`: defenses, else player `infantry` · all `boss` types: **walls, then defenses**, then Town Hall.
* **Campaign garrison wake-up:** garrisoned monsters idle until a player unit is within `campaign_wake_tiles = 10` of the monster **or** any structure within 10 tiles of it is damaged; then they behave as monsters above (and never return).
* **Defensive buildings:** `archer_tower` targets enemies in range, preferring `move_spd ≥ 3.0` units, then nearest; `cannon` nearest ground; `mortar` the enemy with the most enemies within `2.0` tiles of it (ties: nearest) and **ignores targets closer than 4.0 tiles**.

### 21.4 Movement & pathfinding
* Grid A* on 40×40, 8 directions, neighbor order `N,NE,E,SE,S,SW,W,NW`, step cost `10` orthogonal / `14` diagonal, octile heuristic, **no corner cutting** (a diagonal step needs both orthogonal neighbors passable). Open-set tie-break: lower `f`, lower `h`, lower `y*40+x`.
* **Pass 1** blocks: non-passable terrain, all non-wall structures, walls. **Pass 2** (only if pass 1 finds no path to a tile within range of the target): walls cost `+60` and are passable; the unit stops at the first wall tile on the path and **attacks that wall** until it falls (this is the "completely blocked" rule; bosses with `wall` priority skip pass 1).
* Repath every `repath_ticks = 20` ticks or when the next tile becomes blocked. **No unit–unit collision** in v1.
* Movement: per tick move toward the next waypoint center by `step = move_milli/20 (× rally/enrage bp)`; with `dx,dy` to the waypoint and `d = isqrt64(dx²+dy²)`: if `d ≤ step` snap to waypoint else `x += dx*step/d`, `y += dy*step/d` (C++ integer division truncating toward zero).

### 21.5 Attack & damage pipeline
```text
base      = scaled(base_dmg, dmg_scale_bp, level)
class_mult_bp (default 10000): spearman/spartan vs cavalry-tagged target 15000; light/heavy cavalry vs ranged-tagged target 13500;
            boss vs wall/defense-tagged structure 25000
eff_armor = max(0, target_armor_bp - armor_pierce_bp)         // pierce: crossbow 2500, cannon 2000 (additive, defender-side stat)
dmg       = mul_bp( mul_bp(base, class_mult_bp), 10000 - eff_armor );  dmg = max(1, dmg)
spartan frontal block: if target is a spartan AND attack is a ranged projectile AND the shooter lies within the spartan's front 180° arc
            (dot(facing, shooter - spartan) >= 0, facing = last movement/attack direction, default toward nearest enemy) -> dmg = mul_bp(dmg, 6500)
```
Melee: instant when `dist² ≤ range²`. Ranged/defenses: spawn a projectile with `proj_speed`; flight ticks = `max(1, ceil(dist_mt / (speed_tiles*1000/20)))`. If the target died before arrival the projectile is discarded, **except Mortar shells**, which land at the stored position. **Splash** (Mortar `2.0` tiles): full damage within `1.0` tile, `50 %` between `1.0` and `2.0`; applies to enemy **units** only (never to structures); **knockback** `1.0` tile directly away for units with armor ≤ `1500 bp` and not `boss`/`heavy`. **Boss cleave:** every boss melee hit also deals `50 %` of its damage to every enemy (unit or structure) within `1.0` tile of the target. **Flame Troll burn:** units within `1.5` tiles of the target take `6` dmg/s (scaled by `dmg_scale_bp`) for `4 s` (refreshes, never stacks). **Siege Titan slam:** every `15 s` all enemy units within `3.0` tiles take `80 %` of its damage. **Enrage:** first time HP < 30 % → `+25 %` move, `+20 %` attack speed (attack interval `= div_rnd(base_ticks*10000, 10000+bonus)`).
Level of attacker/target = the entity's level (campaign monsters/structures: from data; player units: unit level; raid monsters: §22.2).

### 21.6 XP accounting (milli-XP, per unit)
`XP_dmg = dmg_dealt × 1500 bp` · `XP_tank = dmg_mitigated × 1000 bp` (only units with tag `tank`: spartan, knight, heavy_cavalry, hero; `mitigated = pre_armor_dmg − dmg`) · `XP_kill = 15 × enemy_level × xp_tier_mult` · `XP_survival = 40 × DifficultyTier × VictoryMult` (survivors only). **DifficultyTier:** Campaign = Act (1–4); Base-Defense raid = `1` normal wave, `2` boss wave; LAN attack = `2`. **VictoryMult:** `1.0` when the battle ends in ≥ 1 star (Campaign/LAN) or raid victory; `0.25` otherwise. Hero × `12500 bp`. At battle end each unit: `xp += div_rnd(milli_xp, 1000)`, then level-ups while `xp ≥ XPCUM[Lv-1]` and `Lv < MaxUnitLv`; XP beyond the cap level's threshold is discarded. (Unit `xp` in saves is **cumulative** total XP.)

### 21.7 Destruction %, stars
* **Countable structures** = every enemy structure **except Walls**. `destruction_pct = floor(100 × destroyed_countable / total_countable)`.
* `1★` ≥ 50 % · `2★` = Command/Fortress Tent destroyed **and** ≥ 50 % · `3★` = 100 %. (Every campaign level has exactly one tent: §23.1.) Monsters need not be killed.

### 21.8 End conditions
* **Campaign/LAN:** 100 % destroyed · 180 s elapsed · all deployed units dead (and none left to deploy) · player `Retreat`.
* **Base Defense:** victory = all monsters dead; defeat = Town Hall HP 0 **or** `raid_duration_cap_sec = 240` s elapsed.

### 21.9 Defender home tiles
`HomeTile(i)` for the i-th stationed unit (ascending `unit_id`, Hero first): scan tiles by increasing Chebyshev distance 3…6 from the Town Hall footprint, then `y` asc, `x` asc; take the i-th walkable, unoccupied tile.

### 21.10 Pause, background & crash safety
* `onPause` during any battle ⇒ the sim **pauses** (no ticks) and the **Paused** dialog shows on resume `[Resume] [Retreat]`; Android Back during a battle = open that dialog.
* A **BattleCheckpoint** (§26.5) is written every 5 s of battle time and on `onPause`. After process death, the next launch offers **[Resume battle]**: the engine re-simulates headlessly from `(seed, command log)` to the checkpoint tick and continues. Declining counts as `Retreat`.


---

## 22. Raids & Wave Director — Completed Rules

### 22.1 BDS evaluation details (extends §8.1)
All scores use the §17.3 tables: `Score(defense) = mul_bp(base, bds_defense_bp[Lv-1])` with bases `80 / 95 / 120` (Archer / Cannon / Mortar); `Score(wall) = mul_bp(8, bds_wall_bp[Lv-1])` per wall; `Score(unit) = mul_bp(threat_score, bds_unit_bp[Lv-1])`; `Score(hero) = mul_bp(180, bds_hero_bp[Lv-1])`; `Score(TH) = 150 × TH_Level`. Units in state `away`/`returning` or with HP < 50 % count `div_rnd(score, 2)`.
**v1.1 anti-exploit caps:** `Σ Score_Walls` is capped at `300 × TH_Level` (so 100 walls can no longer dominate BDS). Unit threat values: Swordsman/Spearman/Archer `25`, Crossbowman/Light Cavalry `40`, Spartan/Knight `55`, Heavy Cavalry `75`.

### 22.2 Wave budget, level & allocation (integer form of §8.2)
```text
f           = 6500 + 200 * min(W, 15)                      // bp   (== 0.65 + 0.02*min(W,15))
raw         = mul_bp(BDS, f)
type_mult   = (W % 5 == 0) ? 13000 : 10000
floor_b     = mul_bp(250 * TH, f);   ceil_b = mul_bp(900 * TH, f)          // v1.1 rubber-band limits
budget      = mul_bp(clamp(raw, floor_b, ceil_b), type_mult)
MonsterLv   = min(TH + 1, max(1, div_rnd(W, 3)))
BossLv      = min(MonsterLv + 2, TH + 2)                    // v1.1: never above the player's own unit cap (+2)
```
**Allocation (no renormalization, no redistribution — early waves are intentionally small):**
1. If boss wave: spawn the boss(es) first and `budget = max(0, budget − Σ boss threat_cost)`.
2. For each type in order `goblin_raider, goblin_slinger, dire_wolf, orc_brute` with `W ≥ earliest_wave`: `count = floor( budget × mid_share_pct / 100 / threat_cost )` using `mid_share_pct = 35, 20, 20, 25` (midpoints of the Part-I ranges, which sum to 100). Unspent budget is **discarded**.
Worked example (fresh TH1 base, BDS 535): W1 → `raw = 358`, floor 168, ceil 603 ⇒ budget 358 ⇒ `floor(358×0.35/15) = 8` Goblin Raiders. W2 adds Slingers, W3 Wolves, W4 Brutes (natural ramp).

### 22.3 Spawning
Spawn edge = `{N,E,W}[Rng(seed).range(3)]`. Monsters spawn **one per `spawn_interval_ticks = 4` ticks** in order `boss(es), orc_brute, dire_wolf, goblin_raider, goblin_slinger`; spawn tile = window tile index `(i + Rng.range(3)) mod window_len` for the `i`-th monster (windows in §18.3). Raid seed per §17.5.

### 22.4 Boss selection (`b = W/5`)
`b mod 3 == 1 → siege_troll`, `== 2 → armored_siege_troll`, `== 0 → flame_siege_troll`; from **W ≥ 15** a second `siege_troll` also spawns (cost 220 each deducted). `siege_titan` is campaign-only.

### 22.5 Timer & raid state machine
`raid_state.state ∈ {countdown, ready, active}`.
* `countdown`: `seconds_until_next_raid` decrements 1/s in the foreground and by real elapsed `Δt_raw` while offline (§24), clamped at 0; it **pauses** during Campaign/LAN battles. At 0 → `ready`.
* `ready`: shows the **Raid Ready!** banner. The raid does **not** start while the Welcome-Back modal is open; `raid_grace_after_modal_sec = 20` s after the modal is dismissed (or after load if no modal) a visible countdown runs, then the raid auto-starts (`[Defend Now]` starts it immediately).
* **Call Raid Early** is enabled only when `seconds_until_next_raid ≤ 900` (i.e. 5 min elapsed of 20); the resulting loot × `11500 bp`.
* `active` → after the battle: `countdown` with `1200 s`, `wave_number += 1` (also on defeat). `wave_number` always names the **next** wave to spawn; `is_boss_wave_next == (wave_number % 5 == 0)`.

### 22.6 Player agency in raids
Raids are **real-time but hands-off**: stationed units/Hero/defenses fight by AI (§21.3). The player may drag the camera, tap the Hero to **[Rally]**, or tap **[Fast ×2]** (sim at 40 Hz tick rate, deterministic same ticks). No deployment.

### 22.7 Outcomes
| Outcome | Rewards | Penalty |
| :--- | :--- | :--- |
| **Victory** (all monsters dead) | **Raid Chest** = `rate_milli_per_hour × 10/60` of each of Wood/Stone/Food (`× 30/60` on boss waves) `× call_early_bp`; boss wave also Gold `25×(W/5) + 10×TH`; XP per §21.6 | none |
| **Defeat** (Town Hall HP 0 or 240 s cap) | none; survivors still get `0.25×` survival XP | **Plunder:** `min(10 % of current stock, 2 hours of current production)` of Wood, Stone, Food (never Gold) is removed. Nothing is destroyed permanently. |
After **either** outcome: all structures auto-repair to 100 % (state `active`), KO'd defenders revive per §20.6, the Ancient Gold Mine leaves `damaged` (§19.6).

---

## 23. Campaign — Completed Rules & Explicit Level Data

### 23.1 Universal campaign rules
* **Tent rule (fixes undefined 2★):** every level has exactly one tent at `(18,18)`: `command_tent` (HP 800) normally, `fortress_tent` (HP 1600) on boss levels 5, 10, 15, 20. Huts and tents are countable structures; **walls are not** (§21.7).
* **Unlock:** Level `n+1` unlocks when Level `n` has ≥ 1★. Act "TH" labels are *recommended* TH only — never a hard gate.
* **First-clear loot by star tier:** `loot_claimed_pct ∈ {0,20,50,100}` per level. Reaching 1★ pays `20 %` of the listed Wood/Stone/Food, 2★ pays up to `50 %`, 3★ up to `100 %` (you receive the **difference** from what you already claimed; a first-try 3★ pays 100 %). **Gold is paid only when 100 % is first reached.**
* **Replay loot** (any already-claimed level): `Wood/Stone/Food = listed × 35 % × StarFraction × FatigueMult`; `StarFraction`: 0★=0, 1★=40 %, 2★=70 %, 3★=100 %; **Gold = 0**; XP in full. **Replay fatigue (anti-farming):** counting replays of the same level in the last 3600 s (wall-clock, `replay_epochs_ms`): 1st 100 %, 2nd 60 %, 3rd 35 %, 4th+ 15 %.
* **Monster level scaling** in the data below is final: stats use §17.3 tables at the listed level (monsters: `hp_scale_bp`/`dmg_scale_bp`). Boss modifiers: Armored boss `armor 5000 bp`; Siege Titan `hp_mult_bp 25000` (already in `monsters.siege_titan`).
* Levels whose original text left a level unspecified (†) use the Act's default: Act I = 1, II = 2, III = 3, IV = 4 (L19–20 = 5). Layout names like "U-choke"/"spiral" are flavor; **geometry is exactly the data below.**

### 23.2 Layout generator (reference algorithm; its output is frozen in `campaign_levels.json`)
* **Rings** (inclusive rectangles): `R0 (15,15)-(23,23)`, `R1 (11,11)-(27,27)`, `R2 (7,7)-(31,31)`, `R3 (3,3)-(35,35)`. Each ring has one **gate** tile at the middle of side `S` `(19,y1)` / `N` `(19,y0)` / `E` `(x1,19)` / `W` `(x0,19)` that is never walled.
* **Wall tile order** for a ring: list the perimeter clockwise from the top-left corner, remove the gate, rotate so the list starts just after the gate (`C[0..L-1]`), then take `C[0], C[L-1], C[1], C[L-2], …` (alternating outward from the gate); a level uses the first `count` tiles of each allocation. Allocations per level:

| Lv | Wall ring allocation (ring, gate side, tile count) |
|:-:|:--|
| 1 | — |
| 2 | R0/S/6 |
| 3 | R0/S/10 |
| 4 | R0/S/12 |
| 5 | R0/S/16 |
| 6 | R0/S/18 |
| 7 | R0/S/20 |
| 8 | R0/S/12, R1/S/10 |
| 9 | R0/S/25 |
| 10 | R0/S/14, R1/S/14 |
| 11 | R0/S/30 |
| 12 | R0/S/31, R1/S/3 |
| 13 | R0/S/31, R1/S/7 |
| 14 | R0/S/31, R1/S/11 |
| 15 | R0/S/31, R1/S/17 |
| 16 | R0/S/31, R1/S/24 |
| 17 | R0/S/31, R1/N/34 |
| 18 | R0/S/31, R1/N/44 |
| 19 | R0/S/31, R1/N/30, R2/S/24 |
| 20 | R0/S/31, R1/N/34, R2/S/35 |
* **Defense slots** (top-left tile): 2×2 slots `S1(16,16) S2(21,16) S3(16,21) S4(21,21) S5(12,18) S6(25,18) S7(16,12) S8(21,12) S9(16,25) S10(21,25) S11(8,18) S12(29,18) S13(18,8) S14(18,29)`; 3×3 slots `M1(12,12) M2(24,12) M3(12,24) M4(24,24)`. Fill order — Cannons: `S1,S2,S3,S4,S10,S9,S12,S11`; Archer Towers: `S5,S6,S7,S8,S9,S10,S11,S12,S13,S14`; Mortars: `M1…M4`; each type takes its next slot not yet used by this level. Huts (2×2) in order `(4,4),(34,34),(34,4),(4,34)`.
* **Garrison placement:** scan tiles `x,y ∈ [8,30]` row-major (`y` asc, `x` asc), skipping occupied tiles and the keep `x,y ∈ [15,23]`; take every 3rd free tile (indices 0,3,6,…; append the skipped ones afterwards if more are needed); assign to monsters sorted `orc_brute, dire_wolf, goblin_raider, goblin_slinger` (stable by data order). Bosses are fixed: first boss `(19,24)`, second boss `(19,13)`.

### 23.3 Resolved level table (generated from the data; defenses show `type:Lv@x,y`)

| Lv | Tent | Huts | Defenses (type:Lv@slot-origin) | Walls (count, Lv) | Monsters (type×count Lv) |
|:-:|:--|:-:|:--|:--|:--|
| 1 | command_tent | 2 | archer_tower:1@12,18 | 0 (Lv0) | goblin_raider×4 Lv1 |
| 2 | command_tent | 0 | archer_tower:1@12,18 | 6 (Lv1) | goblin_raider×4 Lv1, goblin_slinger×2 Lv1 |
| 3 | command_tent | 0 | archer_tower:1@12,18, archer_tower:1@25,18 | 10 (Lv1) | goblin_raider×6 Lv1, goblin_slinger×3 Lv1 |
| 4 | command_tent | 0 | archer_tower:1@12,18, archer_tower:1@25,18 | 12 (Lv1) | dire_wolf×4 Lv2, goblin_slinger×4 Lv2 |
| 5 | fortress_tent | 0 | archer_tower:2@12,18, archer_tower:2@25,18 | 16 (Lv1) | siege_troll×1 Lv3, goblin_raider×6 Lv2, goblin_slinger×3 Lv2 |
| 6 | command_tent | 0 | cannon:1@16,16, archer_tower:2@12,18 | 18 (Lv2) | dire_wolf×4 Lv2, goblin_raider×5 Lv2 |
| 7 | command_tent | 0 | cannon:1@16,16, archer_tower:2@12,18, archer_tower:2@25,18 | 20 (Lv2) | orc_brute×2 Lv2, goblin_slinger×4 Lv2 |
| 8 | command_tent | 0 | cannon:2@16,16, cannon:2@21,16 | 22 (Lv2) | orc_brute×2 Lv3, dire_wolf×4 Lv3 |
| 9 | command_tent | 0 | cannon:2@16,16, archer_tower:2@12,18, archer_tower:2@25,18 | 25 (Lv2) | orc_brute×3 Lv3, goblin_slinger×6 Lv3 |
| 10 | fortress_tent | 0 | cannon:2@16,16, cannon:2@21,16, archer_tower:2@12,18, archer_tower:2@25,18 | 28 (Lv2) | armored_siege_troll×1 Lv5, orc_brute×2 Lv3, dire_wolf×4 Lv3 |
| 11 | command_tent | 0 | archer_tower:2@12,18, archer_tower:2@25,18, mortar:1@12,12 | 30 (Lv3) | dire_wolf×6 Lv3, goblin_slinger×4 Lv3 |
| 12 | command_tent | 0 | cannon:2@16,16, cannon:2@21,16, mortar:1@12,12 | 34 (Lv3) | orc_brute×3 Lv4, goblin_raider×5 Lv4 |
| 13 | command_tent | 0 | cannon:2@16,16, archer_tower:3@12,18, archer_tower:3@25,18, mortar:2@12,12 | 38 (Lv3) | orc_brute×3 Lv4, dire_wolf×8 Lv4 |
| 14 | command_tent | 0 | cannon:3@16,16, cannon:3@21,16, mortar:2@12,12, mortar:2@24,12 | 42 (Lv3) | orc_brute×4 Lv4, goblin_slinger×6 Lv4 |
| 15 | fortress_tent | 0 | cannon:3@16,16, cannon:3@21,16, archer_tower:3@12,18, archer_tower:3@25,18, mortar:2@12,12, mortar:2@24,12 | 48 (Lv3) | flame_siege_troll×1 Lv7, orc_brute×3 Lv4, dire_wolf×6 Lv4 |
| 16 | command_tent | 0 | cannon:4@16,16, cannon:4@21,16, archer_tower:4@12,18, archer_tower:4@25,18, archer_tower:4@16,12, mortar:3@12,12, mortar:3@24,12 | 55 (Lv4) | orc_brute×5 Lv5, dire_wolf×6 Lv5, goblin_slinger×6 Lv5 |
| 17 | command_tent | 0 | cannon:4@16,16, cannon:4@21,16, cannon:4@16,21, mortar:3@12,12, mortar:3@24,12 | 65 (Lv4) | orc_brute×6 Lv5, goblin_raider×8 Lv5 |
| 18 | command_tent | 0 | cannon:4@16,16, cannon:4@21,16, cannon:4@16,21, archer_tower:4@12,18, archer_tower:4@25,18, archer_tower:4@16,12, mortar:4@12,12, mortar:4@24,12 | 75 (Lv4) | orc_brute×6 Lv6, dire_wolf×8 Lv6, goblin_slinger×6 Lv6 |
| 19 | command_tent | 0 | cannon:5@16,16, cannon:5@21,16, cannon:5@16,21, archer_tower:5@12,18, archer_tower:5@25,18, archer_tower:5@16,12, archer_tower:5@21,12, mortar:5@12,12, mortar:5@24,12 | 85 (Lv5) | orc_brute×8 Lv6, dire_wolf×8 Lv6, goblin_slinger×8 Lv6 |
| 20 | fortress_tent | 0 | cannon:5@16,16, cannon:5@21,16, cannon:5@16,21, archer_tower:5@12,18, archer_tower:5@25,18, archer_tower:5@16,12, archer_tower:5@21,12, mortar:5@12,12, mortar:5@24,12 | 100 (Lv5) | siege_titan×1 Lv9, siege_troll×1 Lv7, orc_brute×6 Lv6, dire_wolf×8 Lv6 |

### 23.4 Machine-readable data (`assets/campaign_levels.json`, also shipped as a separate file)
Per level: `id, act, name, recommended_th, difficulty_tier, is_boss, tent, structures[{type,level,x,y}], walls{level,tiles[[x,y]…]}, monsters[{type,level,x,y}], first_clear_loot{wood,stone,food,gold}`.
```json
{"schema_version":1,"data_patch_version":0,"levels":[{"id":1,"act":1,"name":"Broken Palisade","recommended_th":1,"difficulty_tier":1,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"hut","level":1,"x":4,"y":4},{"type":"hut","level":1,"x":34,"y":34},{"type":"archer_tower","level":1,"x":12,"y":18}],"walls":{"level":0,"tiles":[]},"monsters":[{"type":"goblin_raider","level":1,"x":8,"y":8},{"type":"goblin_raider","level":1,"x":11,"y":8},{"type":"goblin_raider","level":1,"x":14,"y":8},{"type":"goblin_raider","level":1,"x":17,"y":8}],"first_clear_loot":{"wood":150,"stone":100,"food":150,"gold":15}},{"id":2,"act":1,"name":"Forest Ambush","recommended_th":1,"difficulty_tier":1,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"archer_tower","level":1,"x":12,"y":18}],"walls":{"level":1,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23]]},"monsters":[{"type":"goblin_raider","level":1,"x":8,"y":8},{"type":"goblin_raider","level":1,"x":11,"y":8},{"type":"goblin_raider","level":1,"x":14,"y":8},{"type":"goblin_raider","level":1,"x":17,"y":8},{"type":"goblin_slinger","level":1,"x":20,"y":8},{"type":"goblin_slinger","level":1,"x":23,"y":8}],"first_clear_loot":{"wood":200,"stone":150,"food":200,"gold":20}},{"id":3,"act":1,"name":"Stone Quarry Camp","recommended_th":1,"difficulty_tier":1,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"archer_tower","level":1,"x":12,"y":18},{"type":"archer_tower","level":1,"x":25,"y":18}],"walls":{"level":1,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22]]},"monsters":[{"type":"goblin_raider","level":1,"x":8,"y":8},{"type":"goblin_raider","level":1,"x":11,"y":8},{"type":"goblin_raider","level":1,"x":14,"y":8},{"type":"goblin_raider","level":1,"x":17,"y":8},{"type":"goblin_raider","level":1,"x":20,"y":8},{"type":"goblin_raider","level":1,"x":23,"y":8},{"type":"goblin_slinger","level":1,"x":26,"y":8},{"type":"goblin_slinger","level":1,"x":29,"y":8},{"type":"goblin_slinger","level":1,"x":9,"y":9}],"first_clear_loot":{"wood":250,"stone":250,"food":250,"gold":25}},{"id":4,"act":1,"name":"Wolf Den Hollow","recommended_th":1,"difficulty_tier":1,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"archer_tower","level":1,"x":12,"y":18},{"type":"archer_tower","level":1,"x":25,"y":18}],"walls":{"level":1,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21]]},"monsters":[{"type":"dire_wolf","level":2,"x":8,"y":8},{"type":"dire_wolf","level":2,"x":11,"y":8},{"type":"dire_wolf","level":2,"x":14,"y":8},{"type":"dire_wolf","level":2,"x":17,"y":8},{"type":"goblin_slinger","level":2,"x":20,"y":8},{"type":"goblin_slinger","level":2,"x":23,"y":8},{"type":"goblin_slinger","level":2,"x":26,"y":8},{"type":"goblin_slinger","level":2,"x":29,"y":8}],"first_clear_loot":{"wood":300,"stone":300,"food":350,"gold":30}},{"id":5,"act":1,"name":"BOSS: Skullcrusher's Gate","recommended_th":1,"difficulty_tier":1,"is_boss":true,"tent":"fortress_tent","structures":[{"type":"fortress_tent","level":1,"x":18,"y":18},{"type":"archer_tower","level":2,"x":12,"y":18},{"type":"archer_tower","level":2,"x":25,"y":18}],"walls":{"level":1,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19]]},"monsters":[{"type":"siege_troll","level":3,"x":19,"y":24},{"type":"goblin_raider","level":2,"x":8,"y":8},{"type":"goblin_raider","level":2,"x":11,"y":8},{"type":"goblin_raider","level":2,"x":14,"y":8},{"type":"goblin_raider","level":2,"x":17,"y":8},{"type":"goblin_raider","level":2,"x":20,"y":8},{"type":"goblin_raider","level":2,"x":23,"y":8},{"type":"goblin_slinger","level":2,"x":26,"y":8},{"type":"goblin_slinger","level":2,"x":29,"y":8},{"type":"goblin_slinger","level":2,"x":9,"y":9}],"first_clear_loot":{"wood":500,"stone":500,"food":500,"gold":75}},{"id":6,"act":2,"name":"Gunpowder Ridge","recommended_th":2,"difficulty_tier":2,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"cannon","level":1,"x":16,"y":16},{"type":"archer_tower","level":2,"x":12,"y":18}],"walls":{"level":2,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19],[15,18],[23,18]]},"monsters":[{"type":"dire_wolf","level":2,"x":8,"y":8},{"type":"dire_wolf","level":2,"x":11,"y":8},{"type":"dire_wolf","level":2,"x":14,"y":8},{"type":"dire_wolf","level":2,"x":17,"y":8},{"type":"goblin_raider","level":2,"x":20,"y":8},{"type":"goblin_raider","level":2,"x":23,"y":8},{"type":"goblin_raider","level":2,"x":26,"y":8},{"type":"goblin_raider","level":2,"x":29,"y":8},{"type":"goblin_raider","level":2,"x":9,"y":9}],"first_clear_loot":{"wood":450,"stone":400,"food":450,"gold":35}},{"id":7,"act":2,"name":"Brute Barricade","recommended_th":2,"difficulty_tier":2,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"cannon","level":1,"x":16,"y":16},{"type":"archer_tower","level":2,"x":12,"y":18},{"type":"archer_tower","level":2,"x":25,"y":18}],"walls":{"level":2,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19],[15,18],[23,18],[15,17],[23,17]]},"monsters":[{"type":"orc_brute","level":2,"x":8,"y":8},{"type":"orc_brute","level":2,"x":11,"y":8},{"type":"goblin_slinger","level":2,"x":14,"y":8},{"type":"goblin_slinger","level":2,"x":17,"y":8},{"type":"goblin_slinger","level":2,"x":20,"y":8},{"type":"goblin_slinger","level":2,"x":23,"y":8}],"first_clear_loot":{"wood":550,"stone":500,"food":550,"gold":40}},{"id":8,"act":2,"name":"Twin Cannon Pass","recommended_th":2,"difficulty_tier":2,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"cannon","level":2,"x":16,"y":16},{"type":"cannon","level":2,"x":21,"y":16}],"walls":{"level":2,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[18,27],[20,27],[17,27],[21,27],[16,27],[22,27],[15,27],[23,27],[14,27],[24,27]]},"monsters":[{"type":"orc_brute","level":3,"x":8,"y":8},{"type":"orc_brute","level":3,"x":11,"y":8},{"type":"dire_wolf","level":3,"x":14,"y":8},{"type":"dire_wolf","level":3,"x":17,"y":8},{"type":"dire_wolf","level":3,"x":20,"y":8},{"type":"dire_wolf","level":3,"x":23,"y":8}],"first_clear_loot":{"wood":650,"stone":650,"food":650,"gold":45}},{"id":9,"act":2,"name":"Slinger's Perch","recommended_th":2,"difficulty_tier":2,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"cannon","level":2,"x":16,"y":16},{"type":"archer_tower","level":2,"x":12,"y":18},{"type":"archer_tower","level":2,"x":25,"y":18}],"walls":{"level":2,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19],[15,18],[23,18],[15,17],[23,17],[15,16],[23,16],[15,15],[23,15],[16,15]]},"monsters":[{"type":"orc_brute","level":3,"x":8,"y":8},{"type":"orc_brute","level":3,"x":11,"y":8},{"type":"orc_brute","level":3,"x":14,"y":8},{"type":"goblin_slinger","level":3,"x":17,"y":8},{"type":"goblin_slinger","level":3,"x":20,"y":8},{"type":"goblin_slinger","level":3,"x":23,"y":8},{"type":"goblin_slinger","level":3,"x":26,"y":8},{"type":"goblin_slinger","level":3,"x":29,"y":8},{"type":"goblin_slinger","level":3,"x":9,"y":9}],"first_clear_loot":{"wood":750,"stone":750,"food":800,"gold":50}},{"id":10,"act":2,"name":"BOSS: Ironjaw's Bastion","recommended_th":2,"difficulty_tier":2,"is_boss":true,"tent":"fortress_tent","structures":[{"type":"fortress_tent","level":1,"x":18,"y":18},{"type":"cannon","level":2,"x":16,"y":16},{"type":"cannon","level":2,"x":21,"y":16},{"type":"archer_tower","level":2,"x":12,"y":18},{"type":"archer_tower","level":2,"x":25,"y":18}],"walls":{"level":2,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[18,27],[20,27],[17,27],[21,27],[16,27],[22,27],[15,27],[23,27],[14,27],[24,27],[13,27],[25,27],[12,27],[26,27]]},"monsters":[{"type":"armored_siege_troll","level":5,"x":19,"y":24},{"type":"orc_brute","level":3,"x":8,"y":8},{"type":"orc_brute","level":3,"x":11,"y":8},{"type":"dire_wolf","level":3,"x":14,"y":8},{"type":"dire_wolf","level":3,"x":17,"y":8},{"type":"dire_wolf","level":3,"x":20,"y":8},{"type":"dire_wolf","level":3,"x":23,"y":8}],"first_clear_loot":{"wood":1100,"stone":1100,"food":1100,"gold":120}},{"id":11,"act":3,"name":"Crater Valley","recommended_th":3,"difficulty_tier":3,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"archer_tower","level":2,"x":12,"y":18},{"type":"archer_tower","level":2,"x":25,"y":18},{"type":"mortar","level":1,"x":12,"y":12}],"walls":{"level":3,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19],[15,18],[23,18],[15,17],[23,17],[15,16],[23,16],[15,15],[23,15],[16,15],[22,15],[17,15],[21,15],[18,15],[20,15]]},"monsters":[{"type":"dire_wolf","level":3,"x":8,"y":8},{"type":"dire_wolf","level":3,"x":11,"y":8},{"type":"dire_wolf","level":3,"x":14,"y":8},{"type":"dire_wolf","level":3,"x":17,"y":8},{"type":"dire_wolf","level":3,"x":20,"y":8},{"type":"dire_wolf","level":3,"x":23,"y":8},{"type":"goblin_slinger","level":3,"x":26,"y":8},{"type":"goblin_slinger","level":3,"x":29,"y":8},{"type":"goblin_slinger","level":3,"x":9,"y":9},{"type":"goblin_slinger","level":3,"x":12,"y":9}],"first_clear_loot":{"wood":950,"stone":950,"food":1000,"gold":55}},{"id":12,"act":3,"name":"Crossfire Canyon","recommended_th":3,"difficulty_tier":3,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"cannon","level":2,"x":16,"y":16},{"type":"cannon","level":2,"x":21,"y":16},{"type":"mortar","level":1,"x":12,"y":12}],"walls":{"level":3,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19],[15,18],[23,18],[15,17],[23,17],[15,16],[23,16],[15,15],[23,15],[16,15],[22,15],[17,15],[21,15],[18,15],[20,15],[19,15],[18,27],[20,27],[17,27]]},"monsters":[{"type":"orc_brute","level":4,"x":8,"y":8},{"type":"orc_brute","level":4,"x":11,"y":8},{"type":"orc_brute","level":4,"x":14,"y":8},{"type":"goblin_raider","level":4,"x":17,"y":8},{"type":"goblin_raider","level":4,"x":20,"y":8},{"type":"goblin_raider","level":4,"x":23,"y":8},{"type":"goblin_raider","level":4,"x":26,"y":8},{"type":"goblin_raider","level":4,"x":29,"y":8}],"first_clear_loot":{"wood":1150,"stone":1150,"food":1200,"gold":60}},{"id":13,"act":3,"name":"Warg Pack Stronghold","recommended_th":3,"difficulty_tier":3,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"cannon","level":2,"x":16,"y":16},{"type":"archer_tower","level":3,"x":12,"y":18},{"type":"archer_tower","level":3,"x":25,"y":18},{"type":"mortar","level":2,"x":12,"y":12}],"walls":{"level":3,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19],[15,18],[23,18],[15,17],[23,17],[15,16],[23,16],[15,15],[23,15],[16,15],[22,15],[17,15],[21,15],[18,15],[20,15],[19,15],[18,27],[20,27],[17,27],[21,27],[16,27],[22,27],[15,27]]},"monsters":[{"type":"orc_brute","level":4,"x":8,"y":8},{"type":"orc_brute","level":4,"x":11,"y":8},{"type":"orc_brute","level":4,"x":14,"y":8},{"type":"dire_wolf","level":4,"x":17,"y":8},{"type":"dire_wolf","level":4,"x":20,"y":8},{"type":"dire_wolf","level":4,"x":23,"y":8},{"type":"dire_wolf","level":4,"x":26,"y":8},{"type":"dire_wolf","level":4,"x":29,"y":8},{"type":"dire_wolf","level":4,"x":9,"y":9},{"type":"dire_wolf","level":4,"x":12,"y":9},{"type":"dire_wolf","level":4,"x":15,"y":9}],"first_clear_loot":{"wood":1350,"stone":1350,"food":1400,"gold":65}},{"id":14,"act":3,"name":"Artillery Fortress","recommended_th":3,"difficulty_tier":3,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"cannon","level":3,"x":16,"y":16},{"type":"cannon","level":3,"x":21,"y":16},{"type":"mortar","level":2,"x":12,"y":12},{"type":"mortar","level":2,"x":24,"y":12}],"walls":{"level":3,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19],[15,18],[23,18],[15,17],[23,17],[15,16],[23,16],[15,15],[23,15],[16,15],[22,15],[17,15],[21,15],[18,15],[20,15],[19,15],[18,27],[20,27],[17,27],[21,27],[16,27],[22,27],[15,27],[23,27],[14,27],[24,27],[13,27]]},"monsters":[{"type":"orc_brute","level":4,"x":8,"y":8},{"type":"orc_brute","level":4,"x":11,"y":8},{"type":"orc_brute","level":4,"x":14,"y":8},{"type":"orc_brute","level":4,"x":17,"y":8},{"type":"goblin_slinger","level":4,"x":20,"y":8},{"type":"goblin_slinger","level":4,"x":23,"y":8},{"type":"goblin_slinger","level":4,"x":26,"y":8},{"type":"goblin_slinger","level":4,"x":29,"y":8},{"type":"goblin_slinger","level":4,"x":9,"y":9},{"type":"goblin_slinger","level":4,"x":12,"y":9}],"first_clear_loot":{"wood":1550,"stone":1550,"food":1600,"gold":70}},{"id":15,"act":3,"name":"BOSS: Magma Chieftain","recommended_th":3,"difficulty_tier":3,"is_boss":true,"tent":"fortress_tent","structures":[{"type":"fortress_tent","level":1,"x":18,"y":18},{"type":"cannon","level":3,"x":16,"y":16},{"type":"cannon","level":3,"x":21,"y":16},{"type":"archer_tower","level":3,"x":12,"y":18},{"type":"archer_tower","level":3,"x":25,"y":18},{"type":"mortar","level":2,"x":12,"y":12},{"type":"mortar","level":2,"x":24,"y":12}],"walls":{"level":3,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19],[15,18],[23,18],[15,17],[23,17],[15,16],[23,16],[15,15],[23,15],[16,15],[22,15],[17,15],[21,15],[18,15],[20,15],[19,15],[18,27],[20,27],[17,27],[21,27],[16,27],[22,27],[15,27],[23,27],[14,27],[24,27],[13,27],[25,27],[12,27],[26,27],[11,27],[27,27],[11,26]]},"monsters":[{"type":"flame_siege_troll","level":7,"x":19,"y":24},{"type":"orc_brute","level":4,"x":8,"y":8},{"type":"orc_brute","level":4,"x":11,"y":8},{"type":"orc_brute","level":4,"x":14,"y":8},{"type":"dire_wolf","level":4,"x":17,"y":8},{"type":"dire_wolf","level":4,"x":20,"y":8},{"type":"dire_wolf","level":4,"x":23,"y":8},{"type":"dire_wolf","level":4,"x":26,"y":8},{"type":"dire_wolf","level":4,"x":29,"y":8},{"type":"dire_wolf","level":4,"x":9,"y":9}],"first_clear_loot":{"wood":2200,"stone":2200,"food":2200,"gold":180}},{"id":16,"act":4,"name":"Obsidian Gatehouse","recommended_th":4,"difficulty_tier":4,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"cannon","level":4,"x":16,"y":16},{"type":"cannon","level":4,"x":21,"y":16},{"type":"archer_tower","level":4,"x":12,"y":18},{"type":"archer_tower","level":4,"x":25,"y":18},{"type":"archer_tower","level":4,"x":16,"y":12},{"type":"mortar","level":3,"x":12,"y":12},{"type":"mortar","level":3,"x":24,"y":12}],"walls":{"level":4,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19],[15,18],[23,18],[15,17],[23,17],[15,16],[23,16],[15,15],[23,15],[16,15],[22,15],[17,15],[21,15],[18,15],[20,15],[19,15],[18,27],[20,27],[17,27],[21,27],[16,27],[22,27],[15,27],[23,27],[14,27],[24,27],[13,27],[25,27],[12,27],[26,27],[11,27],[27,27],[11,26],[27,26],[11,25],[27,25],[11,24],[27,24],[11,23],[27,23]]},"monsters":[{"type":"orc_brute","level":5,"x":8,"y":8},{"type":"orc_brute","level":5,"x":11,"y":8},{"type":"orc_brute","level":5,"x":14,"y":8},{"type":"orc_brute","level":5,"x":17,"y":8},{"type":"orc_brute","level":5,"x":20,"y":8},{"type":"dire_wolf","level":5,"x":23,"y":8},{"type":"dire_wolf","level":5,"x":26,"y":8},{"type":"dire_wolf","level":5,"x":29,"y":8},{"type":"dire_wolf","level":5,"x":9,"y":9},{"type":"dire_wolf","level":5,"x":12,"y":9},{"type":"dire_wolf","level":5,"x":15,"y":9},{"type":"goblin_slinger","level":5,"x":18,"y":9},{"type":"goblin_slinger","level":5,"x":21,"y":9},{"type":"goblin_slinger","level":5,"x":24,"y":9},{"type":"goblin_slinger","level":5,"x":27,"y":9},{"type":"goblin_slinger","level":5,"x":30,"y":9},{"type":"goblin_slinger","level":5,"x":10,"y":10}],"first_clear_loot":{"wood":1900,"stone":1900,"food":2000,"gold":80}},{"id":17,"act":4,"name":"The Gauntlet","recommended_th":4,"difficulty_tier":4,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"cannon","level":4,"x":16,"y":16},{"type":"cannon","level":4,"x":21,"y":16},{"type":"cannon","level":4,"x":16,"y":21},{"type":"mortar","level":3,"x":12,"y":12},{"type":"mortar","level":3,"x":24,"y":12}],"walls":{"level":4,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19],[15,18],[23,18],[15,17],[23,17],[15,16],[23,16],[15,15],[23,15],[16,15],[22,15],[17,15],[21,15],[18,15],[20,15],[19,15],[20,11],[18,11],[21,11],[17,11],[22,11],[16,11],[23,11],[15,11],[24,11],[14,11],[25,11],[13,11],[26,11],[12,11],[27,11],[11,11],[27,12],[11,12],[27,13],[11,13],[27,14],[11,14],[27,15],[11,15],[27,16],[11,16],[27,17],[11,17],[27,18],[11,18],[27,19],[11,19],[27,20],[11,20]]},"monsters":[{"type":"orc_brute","level":5,"x":8,"y":8},{"type":"orc_brute","level":5,"x":11,"y":8},{"type":"orc_brute","level":5,"x":14,"y":8},{"type":"orc_brute","level":5,"x":17,"y":8},{"type":"orc_brute","level":5,"x":20,"y":8},{"type":"orc_brute","level":5,"x":23,"y":8},{"type":"goblin_raider","level":5,"x":26,"y":8},{"type":"goblin_raider","level":5,"x":29,"y":8},{"type":"goblin_raider","level":5,"x":9,"y":9},{"type":"goblin_raider","level":5,"x":12,"y":9},{"type":"goblin_raider","level":5,"x":15,"y":9},{"type":"goblin_raider","level":5,"x":18,"y":9},{"type":"goblin_raider","level":5,"x":21,"y":9},{"type":"goblin_raider","level":5,"x":24,"y":9}],"first_clear_loot":{"wood":2250,"stone":2250,"food":2400,"gold":90}},{"id":18,"act":4,"name":"Dreadspire Keep","recommended_th":4,"difficulty_tier":4,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"cannon","level":4,"x":16,"y":16},{"type":"cannon","level":4,"x":21,"y":16},{"type":"cannon","level":4,"x":16,"y":21},{"type":"archer_tower","level":4,"x":12,"y":18},{"type":"archer_tower","level":4,"x":25,"y":18},{"type":"archer_tower","level":4,"x":16,"y":12},{"type":"mortar","level":4,"x":12,"y":12},{"type":"mortar","level":4,"x":24,"y":12}],"walls":{"level":4,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19],[15,18],[23,18],[15,17],[23,17],[15,16],[23,16],[15,15],[23,15],[16,15],[22,15],[17,15],[21,15],[18,15],[20,15],[19,15],[20,11],[18,11],[21,11],[17,11],[22,11],[16,11],[23,11],[15,11],[24,11],[14,11],[25,11],[13,11],[26,11],[12,11],[27,11],[11,11],[27,12],[11,12],[27,13],[11,13],[27,14],[11,14],[27,15],[11,15],[27,16],[11,16],[27,17],[11,17],[27,18],[11,18],[27,19],[11,19],[27,20],[11,20],[27,21],[11,21],[27,22],[11,22],[27,23],[11,23],[27,24],[11,24],[27,25],[11,25]]},"monsters":[{"type":"orc_brute","level":6,"x":8,"y":8},{"type":"orc_brute","level":6,"x":11,"y":8},{"type":"orc_brute","level":6,"x":14,"y":8},{"type":"orc_brute","level":6,"x":17,"y":8},{"type":"orc_brute","level":6,"x":20,"y":8},{"type":"orc_brute","level":6,"x":23,"y":8},{"type":"dire_wolf","level":6,"x":26,"y":8},{"type":"dire_wolf","level":6,"x":29,"y":8},{"type":"dire_wolf","level":6,"x":9,"y":9},{"type":"dire_wolf","level":6,"x":12,"y":9},{"type":"dire_wolf","level":6,"x":15,"y":9},{"type":"dire_wolf","level":6,"x":18,"y":9},{"type":"dire_wolf","level":6,"x":21,"y":9},{"type":"dire_wolf","level":6,"x":24,"y":9},{"type":"goblin_slinger","level":6,"x":27,"y":9},{"type":"goblin_slinger","level":6,"x":30,"y":9},{"type":"goblin_slinger","level":6,"x":10,"y":10},{"type":"goblin_slinger","level":6,"x":13,"y":10},{"type":"goblin_slinger","level":6,"x":16,"y":10},{"type":"goblin_slinger","level":6,"x":19,"y":10}],"first_clear_loot":{"wood":2650,"stone":2650,"food":2800,"gold":100}},{"id":19,"act":4,"name":"Royal Guard Sanctum","recommended_th":5,"difficulty_tier":4,"is_boss":false,"tent":"command_tent","structures":[{"type":"command_tent","level":1,"x":18,"y":18},{"type":"cannon","level":5,"x":16,"y":16},{"type":"cannon","level":5,"x":21,"y":16},{"type":"cannon","level":5,"x":16,"y":21},{"type":"archer_tower","level":5,"x":12,"y":18},{"type":"archer_tower","level":5,"x":25,"y":18},{"type":"archer_tower","level":5,"x":16,"y":12},{"type":"archer_tower","level":5,"x":21,"y":12},{"type":"mortar","level":5,"x":12,"y":12},{"type":"mortar","level":5,"x":24,"y":12}],"walls":{"level":5,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19],[15,18],[23,18],[15,17],[23,17],[15,16],[23,16],[15,15],[23,15],[16,15],[22,15],[17,15],[21,15],[18,15],[20,15],[19,15],[20,11],[18,11],[21,11],[17,11],[22,11],[16,11],[23,11],[15,11],[24,11],[14,11],[25,11],[13,11],[26,11],[12,11],[27,11],[11,11],[27,12],[11,12],[27,13],[11,13],[27,14],[11,14],[27,15],[11,15],[27,16],[11,16],[27,17],[11,17],[27,18],[11,18],[18,31],[20,31],[17,31],[21,31],[16,31],[22,31],[15,31],[23,31],[14,31],[24,31],[13,31],[25,31],[12,31],[26,31],[11,31],[27,31],[10,31],[28,31],[9,31],[29,31],[8,31],[30,31],[7,31],[31,31]]},"monsters":[{"type":"orc_brute","level":6,"x":8,"y":8},{"type":"orc_brute","level":6,"x":11,"y":8},{"type":"orc_brute","level":6,"x":14,"y":8},{"type":"orc_brute","level":6,"x":17,"y":8},{"type":"orc_brute","level":6,"x":20,"y":8},{"type":"orc_brute","level":6,"x":23,"y":8},{"type":"orc_brute","level":6,"x":26,"y":8},{"type":"orc_brute","level":6,"x":29,"y":8},{"type":"dire_wolf","level":6,"x":9,"y":9},{"type":"dire_wolf","level":6,"x":12,"y":9},{"type":"dire_wolf","level":6,"x":15,"y":9},{"type":"dire_wolf","level":6,"x":18,"y":9},{"type":"dire_wolf","level":6,"x":21,"y":9},{"type":"dire_wolf","level":6,"x":24,"y":9},{"type":"dire_wolf","level":6,"x":27,"y":9},{"type":"dire_wolf","level":6,"x":30,"y":9},{"type":"goblin_slinger","level":6,"x":10,"y":10},{"type":"goblin_slinger","level":6,"x":13,"y":10},{"type":"goblin_slinger","level":6,"x":16,"y":10},{"type":"goblin_slinger","level":6,"x":19,"y":10},{"type":"goblin_slinger","level":6,"x":22,"y":10},{"type":"goblin_slinger","level":6,"x":25,"y":10},{"type":"goblin_slinger","level":6,"x":28,"y":10},{"type":"goblin_slinger","level":6,"x":8,"y":11}],"first_clear_loot":{"wood":3100,"stone":3100,"food":3300,"gold":115}},{"id":20,"act":4,"name":"FINAL BOSS: Obsidian Overlord","recommended_th":5,"difficulty_tier":4,"is_boss":true,"tent":"fortress_tent","structures":[{"type":"fortress_tent","level":1,"x":18,"y":18},{"type":"cannon","level":5,"x":16,"y":16},{"type":"cannon","level":5,"x":21,"y":16},{"type":"cannon","level":5,"x":16,"y":21},{"type":"archer_tower","level":5,"x":12,"y":18},{"type":"archer_tower","level":5,"x":25,"y":18},{"type":"archer_tower","level":5,"x":16,"y":12},{"type":"archer_tower","level":5,"x":21,"y":12},{"type":"mortar","level":5,"x":12,"y":12},{"type":"mortar","level":5,"x":24,"y":12}],"walls":{"level":5,"tiles":[[18,23],[20,23],[17,23],[21,23],[16,23],[22,23],[15,23],[23,23],[15,22],[23,22],[15,21],[23,21],[15,20],[23,20],[15,19],[23,19],[15,18],[23,18],[15,17],[23,17],[15,16],[23,16],[15,15],[23,15],[16,15],[22,15],[17,15],[21,15],[18,15],[20,15],[19,15],[20,11],[18,11],[21,11],[17,11],[22,11],[16,11],[23,11],[15,11],[24,11],[14,11],[25,11],[13,11],[26,11],[12,11],[27,11],[11,11],[27,12],[11,12],[27,13],[11,13],[27,14],[11,14],[27,15],[11,15],[27,16],[11,16],[27,17],[11,17],[27,18],[11,18],[27,19],[11,19],[27,20],[11,20],[18,31],[20,31],[17,31],[21,31],[16,31],[22,31],[15,31],[23,31],[14,31],[24,31],[13,31],[25,31],[12,31],[26,31],[11,31],[27,31],[10,31],[28,31],[9,31],[29,31],[8,31],[30,31],[7,31],[31,31],[7,30],[31,30],[7,29],[31,29],[7,28],[31,28],[7,27],[31,27],[7,26],[31,26],[7,25]]},"monsters":[{"type":"siege_titan","level":9,"x":19,"y":24},{"type":"siege_troll","level":7,"x":19,"y":13},{"type":"orc_brute","level":6,"x":8,"y":8},{"type":"orc_brute","level":6,"x":11,"y":8},{"type":"orc_brute","level":6,"x":14,"y":8},{"type":"orc_brute","level":6,"x":17,"y":8},{"type":"orc_brute","level":6,"x":20,"y":8},{"type":"orc_brute","level":6,"x":23,"y":8},{"type":"dire_wolf","level":6,"x":26,"y":8},{"type":"dire_wolf","level":6,"x":29,"y":8},{"type":"dire_wolf","level":6,"x":9,"y":9},{"type":"dire_wolf","level":6,"x":12,"y":9},{"type":"dire_wolf","level":6,"x":15,"y":9},{"type":"dire_wolf","level":6,"x":18,"y":9},{"type":"dire_wolf","level":6,"x":21,"y":9},{"type":"dire_wolf","level":6,"x":24,"y":9}],"first_clear_loot":{"wood":5000,"stone":5000,"food":5000,"gold":300}}]}
```

---

## 24. Offline Resolver — Corrected Algorithm (supersedes §5.3 Step 3)

### 24.1 Elapsed time & reboot detection (§5.1 completed)
On every `onPause/onStop` store `last_saved_epoch_ms`, `last_elapsed_realtime_ms`, `boot_count = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)`. On resume: if current `boot_count == saved boot_count` (and `≠ -1`) **and** `elapsedRealtime ≥ saved` → `Δt_raw = (elapsedRealtime_now − saved)/1000` (monotonic, includes deep sleep). Otherwise (reboot, unknown boot count, or monotonic clock went backwards) → `Δt_raw = max(0, wall_now − last_saved_epoch)/1000`. `Δt_raw` is clamped to `offline_max_process_sec = 2,592,000` (30 days). *Accepted risk:* reboot + clock-forward can be abused once per reboot; production is capped at 24 h of effect per resume, which is acceptable for a single-player offline game.

### 24.2 Algorithm (C++ `OfflineResolver::resolve(state, dt_raw_s)`)
```text
t = 0                                              # seconds since pause
while t < dt_raw:
    next = dt_raw
    for each event source: active project (given current k builders), troop training head per Barracks,
        unit healing timers, hero recovery, worker upgrade timers, Gold-mine/others none:
        next = min(next, t + ceil(remaining_time_at_current_speed_seconds))
    seg_end = next
    # 1) production for [t, seg_end] with CURRENT rates, split at offline-time boundaries 43200 and 86400:
    for each slice (a,b) of [t,seg_end] cut at 43200 and 86400:
        pct = 100 if b <= 43200 ; 25 if a >= 43200 and b <= 86400 ; 0 otherwise
        accumulate(resource, rate_milli_per_hour, b-a, pct)          # exact formula in §17.4
    # 2) advance all timers by (seg_end - t) seconds (projects via builder progress formula, queues, healing, worker upgrades)
    # 3) apply completions that reach 0 at seg_end, in ascending entity id order:
    #       building done -> recompute rates; free builders -> auto-dispatch (§19.8); training done -> unit added; heal done -> unit stationed
    t = seg_end
raid timer:  seconds_until_next_raid = max(0, seconds_until_next_raid - dt_raw); if 0 -> state "ready"   (never auto-starts offline)
```
Construction, training, healing and the raid timer use the **full** `Δt_raw`; only **resource production** is windowed (12 h @ 100 %, next 12 h @ 25 %, then 0 %). Completion order inside a tick segment: lower entity id first. If `dt_raw ≥ 60` show **Welcome Back** with: resources gained per type, buildings/upgrades finished, troops trained/healed, `Raid Ready!` if applicable.

### 24.3 Golden vectors (must pass in `core/tests/offline_test.cpp`)
| Case | Setup | Expected |
| :--- | :--- | :--- |
| G1 | Woodcutter Lv1 beside forest (`144 Wood/h`), start 0, `Δt = 3600 s` | `+144000` milli Wood |
| G2 | same, `Δt = 46800 s` (13 h) | `1728000 + 36000 = 1,764,000` milli |
| G3 | same, `Δt = 100000 s` | `1,728,000 + 432,000 + 0 = 2,160,000` milli |
| G4 | 600 s project, 1 builder | completes after **12000** ticks; 2 builders **6798**; 6 builders **2762** |
| G5 | Archer Tower Lv2 cost | `248 W, 297 S` (`mul_bp(150,16500)=248`, `mul_bp(180,16500)=297`) |

---

## 25. LAN Multiplayer — Complete Protocol

### 25.1 Discovery (`NsdManager`)
* Service type `_clashdev._tcp`, name `ClashDev-<first 8 hex of player_id>`, port = the `ServerSocket(0)` port. **TXT records** (≤ 255 bytes each): `chief_name`, `village_name`, `crest_id`, `th_level`, `bds_score`, `shield_until_epoch` (ms, 0 = none) **plus** `player_id`, `proto_ver`, `engine_ver`, `cfg_hash8` (first 8 hex of the config hash).
* Hold a `WifiManager.MulticastLock` only while the LAN panel is open. API ≥ 34: use `registerServiceInfoCallback`; API < 34: resolve **one service at a time** with a FIFO queue. Peers list refreshes on service add/remove; hide your own `player_id`.
* **Manual Connect** dialog (`IPv4:port`) is the fallback when AP isolation blocks mDNS.

### 25.2 Framing
TCP, `connect/read timeout 5000 ms`. Frame = `u32 big-endian N` + `u8 type` + `N−1` bytes payload. Max `N`: 4096 for control messages; snapshot frames: compressed payload ≤ **15,360 B** and decompressed ≤ **65,536 B**. Violations → close with `ERROR`.
| Type | Name | Payload (UTF-8 JSON unless noted) |
| :-: | :--- | :--- |
| `0x01` | HELLO | `{proto_ver, player_id, chief_name, app_ver_code, engine_ver, schema_ver, cfg_hash, role:"visit"\|"attack"}` |
| `0x02` | HELLO_ACK | `{accept:bool, reason:null\|"VERSION"\|"SHIELD"\|"COOLDOWN"\|"BUSY"\|"DISABLED"}` |
| `0x10` | SNAPSHOT_REQ | `{mode:"visit"\|"attack"}` |
| `0x11` | SNAPSHOT | **GZIP** of the BaseSnapshot JSON (§25.3) |
| `0x20` | EMOTE | `{id:0-3}` index into `emotes` (visit only) |
| `0x30` | BATTLE_RESULT | `{battle_id, attacker_id, defender_id, seed:"u64 string", end_tick, stars, destruction_pct, deployments:[{tick,type_id,level,x_mt,y_mt}], rally_ticks:[], result_hash:"hex"}` |
| `0x31` | RESULT_ACK | `{accepted:bool, shield_until_epoch_ms}` |
| `0x7F` | ERROR | `{code, message}` |
**Compatibility:** `visit` needs equal `schema_ver`. `attack` needs equal `engine_ver` **and** `cfg_hash` **and** `schema_ver`; otherwise HELLO_ACK `reason:"VERSION"` and the UI says *"Both players need the same game data version."* `cfg_hash` = SHA-256 (hex) over the concatenated bytes of the loaded `game_config.json` then `campaign_levels.json`.

### 25.3 BaseSnapshot (compact arrays)
```jsonc
{"player_id":"…","chief_name":"…","village_name":"…","crest_id":"wolf_01","th_level":2,"bds":1480,
 "buildings":[[1,2,18,18],[10,2,15,14]],      // [type_id, level, grid_x, grid_y]
 "defenders":[[2,1,10000],[5,3,10000]],       // [unit type_id, level, hp_bp]  (stationed only)
 "hero":[3,10000]}                            // [level, hp_bp] or null
```
**Receiver validation (reject with `ERR_SNAPSHOT_INVALID` before building any world):** `th_level 1–5`; every building count ≤ `town_hall_limits[th_level]`; building level ≤ `th_level` (TH ≤ 5); all footprints inside the grass/shore rules of §18 with **no overlap**; `defenders` count ≤ housing implied by a maximum-level layout and each level ≤ `th_level+2`; total entries ≤ 400. Unknown `type_id` ⇒ reject.

### 25.4 Visit / Attack flow
Visit: HELLO→ACK→SNAPSHOT_REQ(visit)→SNAPSHOT→read-only view, emotes allowed, no state change. Attack: …→SNAPSHOT_REQ(attack)→SNAPSHOT→**local** battle on the snapshot map using the common engine (defenders by home-tile AI, §21.9) →`BATTLE_RESULT`→defender **re-simulates headlessly** from `(snapshot, seed, deployments)` and compares `stars` + `result_hash` (replaces the unverifiable "signed packet") →`RESULT_ACK`.
* **ACK accepted:** attacker receives XP/survivors **and** the Victory Chest; defender gets `shield_sec = 900` s if `stars ≥ 1`.
* **No ACK within 5 s / rejected:** attacker keeps XP and survivors but **no chest, no shield**; message *"Result couldn't be confirmed."*
* While `shield_until_epoch` is in the future, attacks on that peer are refused (visits allowed).

### 25.5 Chests & anti-farming
**Victory Chest** (win = `stars ≥ 1`): Wood/Stone/Food each = `rate_milli_per_hour × 10/60` of the attacker's own production, Gold = `2 × stars`. Limits: **5 chests per rolling 24 h**, **60 min cooldown per defender `player_id`** (attack or win), tracked in `lan.attack_log`.

### 25.6 Defender-side duties
The server runs only while LAN is enabled and the LAN panel/foreground is active. It serves ≤ 2 simultaneous peers (3rd gets `reason:"BUSY"`), never mutates local state except `shield_until_epoch_ms` on an accepted result.

### 25.7 Security
Treat every frame as hostile: enforce size caps before allocating, parse with strict schema, ignore unknown JSON keys, never `eval` or load code. A signature is **not** claimed anywhere in v1.

### 25.8 Android 17 local-network permission
For `targetSdk ≥ 37` running on API ≥ 37, mDNS discovery and sockets to LAN hosts need the **`ACCESS_LOCAL_NETWORK`** runtime permission (Nearby-devices group). Flow: user turns **LAN** on → system permission dialog → denied ⇒ toggle reverts to Off with explanatory text and a *Settings* shortcut. On API < 37 the permission is implicit. (Implementers must re-check `developer.android.com/privacy-and-security/local-network-permission` at build time.)

---

## 26. Persistence — Normative Save Schema, Atomic I/O, Migration, Checkpoints

### 26.1 `player_save.json` v1 (normative; §14.2 is the original illustrative sample)
All numbers are JSON integers (resources in **milli-units**). Keys not shown never exist.
```json
{
 "meta": {
  "save_version": 1,
  "schema_version": 1,
  "engine_version": 1,
  "player_id": "3f2b8c1e-5d4a-4b7e-9a10-2c6d8e0f1a23",
  "chief_name": "Chief_Alex",
  "village_name": "Ironwood Keep",
  "crest_id": "shield_01",
  "lan_enabled": true,
  "created_epoch_ms": 1796900000000,
  "last_saved_epoch_ms": 1797100140000,
  "last_elapsed_realtime_ms": 48291044,
  "boot_count": 7,
  "checksum": "0000000000000000000000000000000000000000000000000000000000000000"
 },
 "settings": {
  "sfx_volume": 80,
  "music_volume": 60,
  "haptics": true,
  "colorblind": false,
  "text_scale": 100,
  "auto_update_check": true
 },
 "tutorial": {
  "completed": true,
  "step": 3
 },
 "rng": {
  "next_entity_id": 130,
  "state": "9876543210"
 },
 "town_hall_level": 3,
 "resources": {
  "wood_milli": 2450500,
  "stone_milli": 1820000,
  "food_milli": 3100750,
  "gold_milli": 145000,
  "wood_rem": 0,
  "stone_rem": 0,
  "food_rem": 0,
  "gold_rem": 0
 },
 "builders": [
  {
   "id": "chief",
   "type": "chief",
   "assigned_project_id": "proj_01"
  },
  {
   "id": "b_1",
   "type": "builder",
   "assigned_project_id": "proj_01"
  },
  {
   "id": "b_2",
   "type": "builder",
   "assigned_project_id": null
  }
 ],
 "buildings": [
  {
   "id": "bld_th_01",
   "type": "town_hall",
   "level": 3,
   "grid_x": 18,
   "grid_y": 18,
   "state": "active",
   "assigned_worker_ids": []
  },
  {
   "id": "bld_hut_01",
   "type": "builder_hut",
   "level": 1,
   "grid_x": 22,
   "grid_y": 14,
   "state": "active",
   "assigned_worker_ids": []
  },
  {
   "id": "bld_gold_mine",
   "type": "ancient_gold_mine",
   "level": 2,
   "grid_x": 4,
   "grid_y": 32,
   "state": "active",
   "assigned_worker_ids": [
    "w_gold_01",
    "w_gold_02"
   ]
  },
  {
   "id": "bld_farm_01",
   "type": "farm",
   "level": 2,
   "grid_x": 12,
   "grid_y": 22,
   "state": "upgrading",
   "assigned_worker_ids": [
    "w_farm_01"
   ]
  },
  {
   "id": "bld_wood_01",
   "type": "woodcutter",
   "level": 1,
   "grid_x": 14,
   "grid_y": 4,
   "state": "active",
   "assigned_worker_ids": []
  },
  {
   "id": "bld_barr_01",
   "type": "barracks",
   "level": 2,
   "grid_x": 24,
   "grid_y": 22,
   "state": "active",
   "assigned_worker_ids": []
  },
  {
   "id": "bld_twr_01",
   "type": "archer_tower",
   "level": 1,
   "grid_x": 15,
   "grid_y": 14,
   "state": "active",
   "assigned_worker_ids": []
  }
 ],
 "active_projects": [
  {
   "project_id": "proj_01",
   "building_id": "bld_farm_01",
   "action": "upgrade",
   "target_level": 3,
   "work_remaining_ms": 420500,
   "work_carry": 0,
   "desired_builders": 2,
   "assigned_builder_ids": [
    "chief",
    "b_1"
   ],
   "dispatch_wait_ms": 0,
   "paused": false,
   "paid_cost": {
    "wood": 327,
    "stone": 109,
    "food": 0,
    "gold": 0
   }
  }
 ],
 "upgrade_queue": [
  {
   "queue_id": "q_01",
   "building_id": "bld_twr_01",
   "building_type": "archer_tower",
   "action": "upgrade",
   "target_level": 2,
   "grid_x": 15,
   "grid_y": 14,
   "desired_builders": 1,
   "requires_project_id": null,
   "reserved_cost": {
    "wood": 248,
    "stone": 297,
    "food": 0,
    "gold": 0
   },
   "work_total_ms": 148500
  }
 ],
 "workers": [
  {
   "id": "w_farm_01",
   "type": "farmer",
   "level": 2,
   "assigned_building_id": "bld_farm_01",
   "upgrade_remaining_ms": 0
  },
  {
   "id": "w_gold_01",
   "type": "gold_miner",
   "level": 1,
   "assigned_building_id": "bld_gold_mine",
   "upgrade_remaining_ms": 0
  },
  {
   "id": "w_gold_02",
   "type": "gold_miner",
   "level": 2,
   "assigned_building_id": "bld_gold_mine",
   "upgrade_remaining_ms": 0
  }
 ],
 "barracks_queues": {
  "bld_barr_01": [
   {
    "queue_id": "q_02",
    "unit_type": "spartan",
    "remaining_ms": 40500,
    "paid_cost": {
     "wood": 30,
     "stone": 0,
     "food": 80,
     "gold": 0
    }
   }
  ]
 },
 "army": {
  "hero": {
   "id": "hero_01",
   "level": 3,
   "xp": 540,
   "current_hp": 1180,
   "state": "stationed",
   "recovery_remaining_ms": 0
  },
  "troops": [
   {
    "id": "u_101",
    "type": "spartan",
    "level": 3,
    "xp": 480,
    "current_hp": 529,
    "state": "stationed",
    "heal_remaining_ms": 0,
    "heal_blocked": false
   },
   {
    "id": "u_102",
    "type": "crossbowman",
    "level": 2,
    "xp": 195,
    "current_hp": 120,
    "state": "healing",
    "heal_remaining_ms": 38000,
    "heal_blocked": false
   },
   {
    "id": "u_103",
    "type": "swordsman",
    "level": 1,
    "xp": 45,
    "current_hp": 220,
    "state": "stationed",
    "heal_remaining_ms": 0,
    "heal_blocked": false
   }
  ]
 },
 "raid_state": {
  "state": "countdown",
  "wave_number": 5,
  "seconds_until_next_raid": 740,
  "is_boss_wave_next": true
 },
 "campaign_progress": {
  "highest_unlocked_level": 6,
  "stars_by_level": {
   "1": 3,
   "2": 3,
   "3": 2,
   "4": 3,
   "5": 2
  },
  "loot_claimed_pct_by_level": {
   "1": 100,
   "2": 100,
   "3": 50,
   "4": 100,
   "5": 50
  },
  "replay_epochs_ms_by_level": {
   "1": [],
   "2": [],
   "3": [],
   "4": [],
   "5": []
  }
 },
 "lan": {
  "shield_until_epoch_ms": 0,
  "attack_log": [
   {
    "player_id": "a1b2c3d4-0000-4000-8000-00000000abcd",
    "epoch_ms": 1797000000000
   }
  ]
 },
 "pending_offline_summary": null
}
```
Field rules: `meta.checksum` = SHA-256 (lowercase hex) of the **entire file text with the checksum value replaced by 64 `0` characters** (corruption detection only, not anti-cheat). `unit.xp` is **cumulative**. Builder↔project link is stored **only** on the project (`assigned_builder_ids`); `builders[].assigned_project_id` is derived at load. Resources never decrease below 0.

### 26.2 Atomic write
Write `player_save.json.tmp` → `fsync` → rename over `player_save.json` (keep previous as `player_save.json.bak`). On load: if main file is missing/invalid JSON/checksum mismatch → try `.bak` → else offer **New Village**. Save triggers: `onPause`, `onStop`, every 30 s foreground, after every successful state-changing command (debounced 2 s).

### 26.3 Migration
`save_version` is an int; C++ `SaveMigrator::migrate(json) → json` applies `vN → vN+1` steps in order. The **legacy §14.2 float-resource layout** (`"resources": {"wood": 2450.5}`) is treated as `save_version 0` and converted: `milli = llround(value*1000)`, `rem = 0`, missing keys filled with defaults from this schema. Unknown future versions are refused with `ERR_SAVE_TOO_NEW`.

### 26.4 Config-change safety
After loading a new config bundle: if a saved count exceeds the new `town_hall_limits` (e.g., 12 walls placed, new cap 10), keep everything and set `over_cap: true` for display; **placing more** of that type is blocked until under the cap.

### 26.5 `battle_checkpoint.json`
```json
{"battle_id":"uuid","mode":"campaign|lan_attack|raid","seed":"1234567890123","level_id":7,"snapshot":null,
 "deployments":[{"tick":0,"entity":"u_101","x_mt":1500,"y_mt":19500}],"rally_ticks":[310],"checkpoint_tick":900,"started_epoch_ms":1797100000000,"deployed_unit_ids":["u_101","u_102"]}
```
Deleted on battle end. While it exists, `player_save.json` marks deployed units `state:"away"`.

---

## 27. Config Bundle, OTA & Update Security (completes §15)

### 27.1 Versioning (resolves two competing schemes)
`schema_version` (int, structural compatibility) and `data_patch_version` (int, monotonically increasing content number, **authoritative**) exist in `game_config.json`, `campaign_levels.json` and `manifest.json`. `game_config.version` (string) is a human label only.

### 27.2 `manifest.json` (extended sample)
```json
{"manifest_version":1,"app_version_code":2,"app_version_name":"1.1.0","min_app_version_code":1,
 "schema_version":1,"data_patch_version":4,"engine_version":1,
 "apk_url":"https://github.com/<owner>/clashdev-cloud/releases/download/v1.1.0/clashdev-github-release.apk","apk_sha256":"<hex>",
 "data_files":[{"path":"configs/game_config.json","sha256":"<hex>"},{"path":"configs/campaign_levels.json","sha256":"<hex>"}],
 "asset_packs":[{"path":"asset_packs/pack_v1_1.zip","sha256":"<hex>"}]}
```
A detached **Ed25519** signature file `manifest.json.sig` (raw 64 bytes, Base64 text) signs the exact manifest bytes. The matching 32-byte **public key is compiled into the app** (`BuildConfig.OTA_PUBLIC_KEY_B64`); the private key never enters any repo. If the signature, any `sha256`, `schema_version` (must equal the app's supported value) or `min_app_version_code` check fails → ignore the whole update silently.

### 27.3 Bundle rules
* The data update is an **atomic bundle** (all `data_files` + `asset_packs`, never a subset). Download in the background after the Splash (per-file timeout 15 s, manifest timeout 3 s) into `dlc_cache/staging/<patch>/`, verify everything, then **rename the directory** to `dlc_cache/current/`. A bundle is **applied only on the next cold start** — never during a running session, never during a battle.
* Load order at boot: `dlc_cache/current` if its stored manifest copy verifies and `data_patch_version > bundled assets` **and** schema/min-app checks pass; otherwise the bundled `assets/` (patch 0). Files are never mixed across sources.
* ZIP extraction must reject entries whose canonical path leaves the target directory (**zip-slip**), absolute paths, `..`, symlinks, and total unpacked size > 64 MB.
* `github` flavor only: APK is downloaded to `filesDir/updates/`, hash-checked, then `ACTION_VIEW`/`PackageInstaller` via a `FileProvider` URI (§15.2 rule 3). Android itself rejects an APK signed with a different key.

### 27.4 Complete `assets/game_config.json` (normative data)
```json
{
 "schema_version": 1,
 "data_patch_version": 0,
 "version": "1.1.0",
 "engine_min_version": 1,
 "constants": {
  "tick_hz": 20,
  "tick_ms": 50,
  "map_w": 40,
  "map_h": 40,
  "raid_interval_sec": 1200,
  "call_early_after_sec": 300,
  "call_early_loot_bp": 11500,
  "raid_grace_after_modal_sec": 20,
  "raid_duration_cap_sec": 240,
  "battle_duration_sec": 180,
  "welcome_back_min_sec": 60,
  "offline_max_process_sec": 2592000,
  "march_back_sec": 30,
  "builder_dispatch_delay_sec": 2,
  "cancel_refund_queued_pct": 100,
  "cancel_refund_active_pct": 75,
  "instant_finish": {
   "build_sec_per_gold": 300,
   "train_sec_per_gold": 240,
   "hero_sec_per_gold": 120,
   "min_gold": 1
  },
  "heal": {
   "full_heal_sec": 120,
   "food_pct_of_train_food": 20
  },
  "plunder": {
   "stock_pct": 10,
   "max_hours_of_production": 2,
   "applies_to": [
    "wood",
    "stone",
    "food"
   ]
  },
  "raid_loot_minutes_of_production": {
   "normal": 10,
   "boss": 30
  },
  "wave": {
   "mid_share_pct": {
    "goblin_raider": 35,
    "goblin_slinger": 20,
    "dire_wolf": 20,
    "orc_brute": 25
   },
   "floor_per_th": 250,
   "ceil_per_th": 900,
   "wall_score_cap_per_th": 300,
   "spawn_interval_ticks": 4,
   "spawn_edges": {
    "N": {
     "x": [
      14,
      25
     ],
     "y": [
      0,
      0
     ]
    },
    "E": {
     "x": [
      39,
      39
     ],
     "y": [
      6,
      17
     ]
    },
    "W": {
     "x": [
      0,
      0
     ],
     "y": [
      27,
      34
     ]
    }
   }
  },
  "ai": {
   "aggro_tiles": 7,
   "leash_tiles": 12,
   "retarget_ticks": 10,
   "repath_ticks": 20,
   "campaign_wake_tiles": 10
  },
  "xp": {
   "dmg_bp": 1500,
   "tank_bp": 1000,
   "kill_base": 15,
   "survival_base": 40,
   "retreat_mult_bp": 2500,
   "win_mult_bp": 10000
  },
  "campaign": {
   "star1_pct_loot": 20,
   "star2_pct_loot": 50,
   "star3_pct_loot": 100,
   "replay_loot_bp": 3500,
   "replay_star_fraction_bp": {
    "0": 0,
    "1": 4000,
    "2": 7000,
    "3": 10000
   },
   "replay_fatigue_bp": [
    10000,
    6000,
    3500,
    1500
   ],
   "replay_window_sec": 3600
  },
  "lan": {
   "snapshot_max_compressed_bytes": 15360,
   "snapshot_max_raw_bytes": 65536,
   "shield_sec": 900,
   "peer_cooldown_sec": 3600,
   "chest_daily_cap": 5,
   "chest_minutes_of_production": 10,
   "chest_gold_per_star": 2,
   "connect_timeout_ms": 5000,
   "read_timeout_ms": 5000,
   "result_ack_timeout_ms": 5000
  },
  "worker": {
   "hire_cost": {
    "farmer": {
     "food": 50
    },
    "fisherman": {
     "food": 50
    },
    "gold_miner": {
     "food": 120,
     "gold": 5
    }
   },
   "upgrade_food_base": 90,
   "upgrade_time_base_sec": 45,
   "max_concurrent_upgrades": 2
  },
  "barracks": {
   "housing_base": 12,
   "housing_per_level": 6,
   "queue_base": 4,
   "train_speedup_bp_per_level": 500
  },
  "builder_hut_cost_n_scaling_bp": 16500
 },
 "tables": {
  "hp_scale_bp": [
   10000,
   11800,
   13924,
   16430,
   19388,
   22878,
   26996,
   31855,
   37589,
   44355,
   52338,
   61759
  ],
  "dmg_scale_bp": [
   10000,
   11600,
   13456,
   15609,
   18106,
   21003,
   24364,
   28262,
   32784,
   38030,
   44114,
   51173
  ],
  "wall_hp_scale_bp": [
   10000,
   12500,
   15625,
   19531,
   24414,
   30518,
   38147,
   47684,
   59605,
   74506,
   93132,
   116415
  ],
  "bds_defense_bp": [
   10000,
   12000,
   14400,
   17280,
   20736,
   24883,
   29860,
   35832,
   42998,
   51598,
   61917,
   74301
  ],
  "bds_wall_bp": [
   10000,
   11500,
   13225,
   15209,
   17490,
   20114,
   23131,
   26600,
   30590,
   35179,
   40456,
   46524
  ],
  "bds_unit_bp": [
   10000,
   11800,
   13924,
   16430,
   19388,
   22878,
   26996,
   31855,
   37589,
   44355,
   52338,
   61759
  ],
  "bds_hero_bp": [
   10000,
   12200,
   14884,
   18158,
   22153,
   27027,
   32973,
   40227,
   49077,
   59874,
   73046,
   89117
  ],
  "cost_scale_bp": [
   10000,
   16500,
   27225,
   44921,
   74120,
   122298,
   201792,
   332957,
   549378,
   906474
  ],
  "time_scale_milli": [
   1000,
   3482,
   7225,
   12126,
   18119,
   25158,
   33203,
   42224,
   52196,
   63096
  ],
  "xp_next": [
   100,
   314,
   613,
   985,
   1423,
   1923,
   2480,
   3091,
   3754,
   4467,
   5228
  ],
  "builder_speed_bp": [
   10000,
   17654,
   24617,
   31167,
   37424,
   43459
  ]
 },
 "economy": {
  "offline_full_cap_sec": 43200,
  "offline_overflow_cap_sec": 43200,
  "offline_overflow_rate": 0.25,
  "builder_speed_exponent": 0.82,
  "base_rates_per_hour": {
   "woodcutter": 120,
   "miner": 100,
   "farm": 150,
   "fishing_port": 180,
   "ancient_gold_mine_per_miner": 12
  },
  "level_bonus_bp_per_level": {
   "building": 2500,
   "worker": 1500,
   "gold_miner": 2000,
   "gold_mine": 1000
  },
  "forest_edge_bonus_bp": 12000
 },
 "starter": {
  "resources": {
   "wood": 500,
   "stone": 400,
   "food": 500,
   "gold": 50
  },
  "buildings": [
   [
    "town_hall",
    18,
    18
   ],
   [
    "builder_hut",
    22,
    14
   ],
   [
    "farm",
    12,
    22
   ],
   [
    "woodcutter",
    14,
    4
   ],
   [
    "barracks",
    24,
    22
   ]
  ],
  "ancient_gold_mine": {
   "x": 4,
   "y": 32,
   "state": "ruined"
  },
  "army": {
   "swordsman": 3,
   "archer": 2
  },
  "workers": [
   [
    "farmer",
    1,
    "farm"
   ]
  ],
  "tutorial_free_archer_tower": true
 },
 "town_hall_limits": {
  "1": {
   "builder_hut": 1,
   "wall": 15,
   "barracks": 1,
   "farm": 1,
   "fishing_port": 1,
   "woodcutter": 1,
   "miner": 1,
   "archer_tower": 1,
   "cannon": 0,
   "mortar": 0,
   "gold_mine_cap": 0,
   "queue_slots": 1,
   "max_unit_lv": 3
  },
  "2": {
   "builder_hut": 2,
   "wall": 30,
   "barracks": 1,
   "farm": 2,
   "fishing_port": 1,
   "woodcutter": 2,
   "miner": 2,
   "archer_tower": 2,
   "cannon": 1,
   "mortar": 0,
   "gold_mine_cap": 2,
   "queue_slots": 2,
   "max_unit_lv": 4
  },
  "3": {
   "builder_hut": 3,
   "wall": 50,
   "barracks": 2,
   "farm": 3,
   "fishing_port": 2,
   "woodcutter": 3,
   "miner": 2,
   "archer_tower": 2,
   "cannon": 2,
   "mortar": 1,
   "gold_mine_cap": 3,
   "queue_slots": 3,
   "max_unit_lv": 5
  },
  "4": {
   "builder_hut": 4,
   "wall": 75,
   "barracks": 2,
   "farm": 4,
   "fishing_port": 2,
   "woodcutter": 3,
   "miner": 3,
   "archer_tower": 3,
   "cannon": 2,
   "mortar": 1,
   "gold_mine_cap": 4,
   "queue_slots": 4,
   "max_unit_lv": 6
  },
  "5": {
   "builder_hut": 5,
   "wall": 100,
   "barracks": 2,
   "farm": 5,
   "fishing_port": 3,
   "woodcutter": 4,
   "miner": 4,
   "archer_tower": 4,
   "cannon": 3,
   "mortar": 2,
   "gold_mine_cap": 5,
   "queue_slots": 5,
   "max_unit_lv": 7
  }
 },
 "buildings": {
  "town_hall": {
   "type_id": 1,
   "footprint": [
    4,
    4
   ],
   "base_hp": 1500,
   "has_levels": true,
   "tags": [
    "core"
   ],
   "base_cost": {
    "wood": 500,
    "stone": 400,
    "food": 300,
    "gold": 20
   },
   "base_time_sec": 600,
   "hp_scale": "hp_scale_bp"
  },
  "builder_hut": {
   "type_id": 2,
   "footprint": [
    2,
    2
   ],
   "base_hp": 250,
   "has_levels": false,
   "tags": [
    "support"
   ],
   "base_cost": {
    "wood": 200,
    "stone": 100,
    "food": 0,
    "gold": 0
   },
   "base_time_sec": 300,
   "hp_scale": "hp_scale_bp",
   "cost_by_hut_number": "Round(base_cost * 1.65^(n-1)); n=1 is free (starter); time = base_time_sec * n^1.8"
  },
  "wall": {
   "type_id": 3,
   "footprint": [
    1,
    1
   ],
   "base_hp": 400,
   "has_levels": true,
   "tags": [
    "wall"
   ],
   "base_cost": {
    "wood": 20,
    "stone": 10,
    "food": 0,
    "gold": 0
   },
   "base_time_sec": 10,
   "hp_scale": "wall_hp_scale_bp"
  },
  "barracks": {
   "type_id": 4,
   "footprint": [
    3,
    3
   ],
   "base_hp": 600,
   "has_levels": true,
   "tags": [
    "military"
   ],
   "base_cost": {
    "wood": 250,
    "stone": 150,
    "food": 200,
    "gold": 0
   },
   "base_time_sec": 240,
   "hp_scale": "hp_scale_bp"
  },
  "farm": {
   "type_id": 5,
   "footprint": [
    3,
    3
   ],
   "base_hp": 300,
   "has_levels": true,
   "tags": [
    "resource"
   ],
   "base_cost": {
    "wood": 120,
    "stone": 40,
    "food": 0,
    "gold": 0
   },
   "base_time_sec": 120,
   "hp_scale": "hp_scale_bp"
  },
  "fishing_port": {
   "type_id": 6,
   "footprint": [
    3,
    2
   ],
   "base_hp": 300,
   "has_levels": true,
   "tags": [
    "resource"
   ],
   "base_cost": {
    "wood": 180,
    "stone": 60,
    "food": 0,
    "gold": 0
   },
   "base_time_sec": 150,
   "hp_scale": "hp_scale_bp"
  },
  "woodcutter": {
   "type_id": 7,
   "footprint": [
    2,
    2
   ],
   "base_hp": 280,
   "has_levels": true,
   "tags": [
    "resource"
   ],
   "base_cost": {
    "wood": 80,
    "stone": 30,
    "food": 0,
    "gold": 0
   },
   "base_time_sec": 90,
   "hp_scale": "hp_scale_bp"
  },
  "miner": {
   "type_id": 8,
   "footprint": [
    2,
    2
   ],
   "base_hp": 280,
   "has_levels": true,
   "tags": [
    "resource"
   ],
   "base_cost": {
    "wood": 110,
    "stone": 0,
    "food": 30,
    "gold": 0
   },
   "base_time_sec": 100,
   "hp_scale": "hp_scale_bp"
  },
  "ancient_gold_mine": {
   "type_id": 9,
   "footprint": [
    4,
    4
   ],
   "base_hp": 900,
   "has_levels": true,
   "tags": [
    "resource",
    "landmark"
   ],
   "base_cost": {
    "wood": 600,
    "stone": 450,
    "food": 400,
    "gold": 0
   },
   "base_time_sec": 900,
   "hp_scale": "hp_scale_bp",
   "rebuild": {
    "cost": {
     "wood": 1200,
     "stone": 900,
     "food": 800,
     "gold": 0
    },
    "time_sec": 1500
   },
   "invulnerable_floor_hp": 1
  },
  "archer_tower": {
   "type_id": 10,
   "footprint": [
    2,
    2
   ],
   "base_hp": 450,
   "has_levels": true,
   "tags": [
    "defense"
   ],
   "base_cost": {
    "wood": 150,
    "stone": 180,
    "food": 0,
    "gold": 0
   },
   "base_time_sec": 90,
   "hp_scale": "hp_scale_bp",
   "weapon": {
    "damage": 24,
    "atk_spd": 0.8,
    "range": 7.5,
    "min_range": 0,
    "splash_radius": 0,
    "armor_pierce": 0.0,
    "targets": "all",
    "proj_speed": 14,
    "dmg_scale": "dmg_scale_bp"
   }
  },
  "cannon": {
   "type_id": 11,
   "footprint": [
    2,
    2
   ],
   "base_hp": 550,
   "has_levels": true,
   "tags": [
    "defense"
   ],
   "base_cost": {
    "wood": 250,
    "stone": 300,
    "food": 0,
    "gold": 0
   },
   "base_time_sec": 150,
   "hp_scale": "hp_scale_bp",
   "weapon": {
    "damage": 58,
    "atk_spd": 1.8,
    "range": 6.5,
    "min_range": 0,
    "splash_radius": 0,
    "armor_pierce": 0.2,
    "targets": "ground",
    "proj_speed": 12,
    "dmg_scale": "dmg_scale_bp"
   }
  },
  "mortar": {
   "type_id": 12,
   "footprint": [
    3,
    3
   ],
   "base_hp": 420,
   "has_levels": true,
   "tags": [
    "defense"
   ],
   "base_cost": {
    "wood": 400,
    "stone": 450,
    "food": 0,
    "gold": 0
   },
   "base_time_sec": 240,
   "hp_scale": "hp_scale_bp",
   "weapon": {
    "damage": 65,
    "atk_spd": 3.2,
    "range": 10.0,
    "min_range": 4.0,
    "splash_radius": 2.0,
    "armor_pierce": 0.0,
    "targets": "ground",
    "proj_speed": 8,
    "dmg_scale": "dmg_scale_bp"
   }
  },
  "hut": {
   "type_id": 13,
   "footprint": [
    2,
    2
   ],
   "base_hp": 200,
   "has_levels": false,
   "tags": [
    "enemy_only"
   ],
   "base_cost": {
    "wood": 0,
    "stone": 0,
    "food": 0,
    "gold": 0
   },
   "base_time_sec": 0,
   "hp_scale": "hp_scale_bp"
  },
  "command_tent": {
   "type_id": 14,
   "footprint": [
    3,
    3
   ],
   "base_hp": 800,
   "has_levels": false,
   "tags": [
    "enemy_only",
    "tent"
   ],
   "base_cost": {
    "wood": 0,
    "stone": 0,
    "food": 0,
    "gold": 0
   },
   "base_time_sec": 0,
   "hp_scale": "hp_scale_bp"
  },
  "fortress_tent": {
   "type_id": 15,
   "footprint": [
    3,
    3
   ],
   "base_hp": 1600,
   "has_levels": false,
   "tags": [
    "enemy_only",
    "tent"
   ],
   "base_cost": {
    "wood": 0,
    "stone": 0,
    "food": 0,
    "gold": 0
   },
   "base_time_sec": 0,
   "hp_scale": "hp_scale_bp"
  }
 },
 "units": {
  "swordsman": {
   "type_id": 2,
   "category": "combat",
   "has_levels": true,
   "tags": [
    "melee",
    "infantry"
   ],
   "base_hp": 220,
   "base_dmg": 22,
   "atk_spd": 1.0,
   "range": 1.0,
   "move_spd": 2.2,
   "armor": 0.15,
   "threat_score": 25,
   "housing": 1,
   "unlock_barracks_lv": 1,
   "train_cost": {
    "wood": 20,
    "stone": 0,
    "food": 40,
    "gold": 0
   },
   "train_time_sec": 20,
   "proj_speed": 0
  },
  "spearman": {
   "type_id": 4,
   "category": "combat",
   "has_levels": true,
   "tags": [
    "melee",
    "infantry",
    "reach"
   ],
   "base_hp": 180,
   "base_dmg": 20,
   "atk_spd": 1.1,
   "range": 1.6,
   "move_spd": 2.3,
   "armor": 0.1,
   "threat_score": 25,
   "housing": 1,
   "unlock_barracks_lv": 1,
   "train_cost": {
    "wood": 25,
    "stone": 0,
    "food": 45,
    "gold": 0
   },
   "train_time_sec": 22,
   "proj_speed": 0,
   "bonus_vs_cavalry": 1.5
  },
  "archer": {
   "type_id": 6,
   "category": "combat",
   "has_levels": true,
   "tags": [
    "ranged"
   ],
   "base_hp": 110,
   "base_dmg": 18,
   "atk_spd": 0.9,
   "range": 5.5,
   "move_spd": 2.4,
   "armor": 0.0,
   "threat_score": 25,
   "housing": 1,
   "unlock_barracks_lv": 1,
   "train_cost": {
    "wood": 30,
    "stone": 0,
    "food": 50,
    "gold": 0
   },
   "train_time_sec": 24,
   "proj_speed": 14
  },
  "spartan": {
   "type_id": 5,
   "category": "combat",
   "has_levels": true,
   "tags": [
    "melee",
    "infantry",
    "reach",
    "anti_cavalry",
    "frontal_shield",
    "tank"
   ],
   "base_hp": 380,
   "base_dmg": 28,
   "atk_spd": 1.2,
   "range": 1.4,
   "move_spd": 1.9,
   "armor": 0.3,
   "threat_score": 55,
   "housing": 2,
   "unlock_barracks_lv": 2,
   "train_cost": {
    "wood": 30,
    "stone": 0,
    "food": 80,
    "gold": 0
   },
   "train_time_sec": 45,
   "proj_speed": 0,
   "ranged_shield_block": 0.35,
   "bonus_vs_cavalry": 1.5,
   "shield_arc_deg": 180
  },
  "crossbowman": {
   "type_id": 7,
   "category": "combat",
   "has_levels": true,
   "tags": [
    "ranged",
    "armor_pierce"
   ],
   "base_hp": 150,
   "base_dmg": 36,
   "atk_spd": 1.6,
   "range": 6.0,
   "move_spd": 2.0,
   "armor": 0.1,
   "threat_score": 40,
   "housing": 2,
   "unlock_barracks_lv": 2,
   "train_cost": {
    "wood": 40,
    "stone": 0,
    "food": 70,
    "gold": 0
   },
   "train_time_sec": 40,
   "proj_speed": 16,
   "armor_pierce": 0.25
  },
  "light_cavalry": {
   "type_id": 8,
   "category": "combat",
   "has_levels": true,
   "tags": [
    "melee",
    "cavalry"
   ],
   "base_hp": 260,
   "base_dmg": 26,
   "atk_spd": 1.0,
   "range": 1.2,
   "move_spd": 3.6,
   "armor": 0.15,
   "threat_score": 40,
   "housing": 3,
   "unlock_barracks_lv": 2,
   "train_cost": {
    "wood": 40,
    "stone": 0,
    "food": 90,
    "gold": 0
   },
   "train_time_sec": 50,
   "proj_speed": 0,
   "bonus_vs_ranged": 1.35,
   "target_pref": "ranged"
  },
  "knight": {
   "type_id": 3,
   "category": "combat",
   "has_levels": true,
   "tags": [
    "melee",
    "infantry",
    "tank"
   ],
   "base_hp": 520,
   "base_dmg": 44,
   "atk_spd": 1.1,
   "range": 1.0,
   "move_spd": 2.0,
   "armor": 0.4,
   "threat_score": 55,
   "housing": 3,
   "unlock_barracks_lv": 3,
   "train_cost": {
    "wood": 0,
    "stone": 0,
    "food": 100,
    "gold": 8
   },
   "train_time_sec": 60,
   "proj_speed": 0
  },
  "heavy_cavalry": {
   "type_id": 9,
   "category": "combat",
   "has_levels": true,
   "tags": [
    "melee",
    "cavalry",
    "tank"
   ],
   "base_hp": 580,
   "base_dmg": 52,
   "atk_spd": 1.3,
   "range": 1.2,
   "move_spd": 3.0,
   "armor": 0.35,
   "threat_score": 75,
   "housing": 4,
   "unlock_barracks_lv": 4,
   "train_cost": {
    "wood": 0,
    "stone": 0,
    "food": 140,
    "gold": 12
   },
   "train_time_sec": 80,
   "proj_speed": 0,
   "bonus_vs_ranged": 1.35
  }
 },
 "hero": {
  "type_id": 1,
  "base_hp": 850,
  "base_dmg": 55,
  "atk_spd": 1.1,
  "range": 1.2,
  "move_spd": 2.4,
  "armor": 0.3,
  "xp_mult_bp": 12500,
  "threat_base": 180,
  "tags": [
   "melee",
   "tank",
   "hero"
  ],
  "rally": {
   "duration_ms": 8000,
   "radius": 6.0,
   "move_bonus_bp": 3000,
   "atk_speed_bonus_bp": 2000,
   "cooldown_ms": 45000
  },
  "recovery_ko_sec": 600,
  "recovery_full_heal_sec": 180,
  "gold_to_xp": 20
 },
 "monsters": {
  "goblin_raider": {
   "type_id": 1,
   "base_hp": 95,
   "base_dmg": 14,
   "atk_spd": 0.8,
   "range": 1.0,
   "move_spd": 3.0,
   "armor": 0.0,
   "threat_cost": 15,
   "earliest_wave": 1,
   "budget_share_pct": [
    30,
    40
   ],
   "xp_tier_mult_bp": 10000,
   "tags": [
    "melee",
    "swarm"
   ]
  },
  "goblin_slinger": {
   "type_id": 2,
   "base_hp": 85,
   "base_dmg": 16,
   "atk_spd": 1.1,
   "range": 5.0,
   "move_spd": 2.5,
   "armor": 0.0,
   "threat_cost": 20,
   "earliest_wave": 2,
   "budget_share_pct": [
    15,
    25
   ],
   "xp_tier_mult_bp": 10000,
   "tags": [
    "ranged",
    "swarm"
   ]
  },
  "dire_wolf": {
   "type_id": 3,
   "base_hp": 210,
   "base_dmg": 25,
   "atk_spd": 1.0,
   "range": 1.1,
   "move_spd": 3.8,
   "armor": 0.05,
   "threat_cost": 35,
   "earliest_wave": 3,
   "budget_share_pct": [
    15,
    25
   ],
   "xp_tier_mult_bp": 15000,
   "tags": [
    "melee",
    "cavalry"
   ]
  },
  "orc_brute": {
   "type_id": 4,
   "base_hp": 480,
   "base_dmg": 38,
   "atk_spd": 1.4,
   "range": 1.2,
   "move_spd": 1.7,
   "armor": 0.35,
   "threat_cost": 65,
   "earliest_wave": 4,
   "budget_share_pct": [
    20,
    30
   ],
   "xp_tier_mult_bp": 25000,
   "tags": [
    "melee",
    "heavy",
    "tank"
   ]
  },
  "siege_troll": {
   "type_id": 5,
   "base_hp": 1850,
   "base_dmg": 95,
   "atk_spd": 2.0,
   "range": 1.5,
   "move_spd": 1.4,
   "armor": 0.4,
   "threat_cost": 220,
   "earliest_wave": 5,
   "budget_share_pct": [
    0,
    0
   ],
   "xp_tier_mult_bp": 100000,
   "tags": [
    "melee",
    "boss",
    "heavy"
   ],
   "wall_defense_mult": 2.5,
   "cleave_radius": 1.0,
   "cleave_pct": 50,
   "enrage": {
    "below_hp_pct": 30,
    "move_bonus_bp": 2500,
    "atk_speed_bonus_bp": 2000
   }
  },
  "armored_siege_troll": {
   "type_id": 6,
   "base_hp": 1850,
   "base_dmg": 95,
   "atk_spd": 2.0,
   "range": 1.5,
   "move_spd": 1.4,
   "armor": 0.5,
   "threat_cost": 220,
   "earliest_wave": 10,
   "budget_share_pct": [
    0,
    0
   ],
   "xp_tier_mult_bp": 100000,
   "tags": [
    "melee",
    "boss",
    "heavy"
   ],
   "wall_defense_mult": 2.5,
   "cleave_radius": 1.0,
   "cleave_pct": 50,
   "enrage": {
    "below_hp_pct": 30,
    "move_bonus_bp": 2500,
    "atk_speed_bonus_bp": 2000
   }
  },
  "flame_siege_troll": {
   "type_id": 7,
   "base_hp": 1850,
   "base_dmg": 95,
   "atk_spd": 2.0,
   "range": 1.5,
   "move_spd": 1.4,
   "armor": 0.4,
   "threat_cost": 220,
   "earliest_wave": 15,
   "budget_share_pct": [
    0,
    0
   ],
   "xp_tier_mult_bp": 100000,
   "tags": [
    "melee",
    "boss",
    "heavy",
    "burn"
   ],
   "wall_defense_mult": 2.5,
   "cleave_radius": 1.0,
   "cleave_pct": 50,
   "enrage": {
    "below_hp_pct": 30,
    "move_bonus_bp": 2500,
    "atk_speed_bonus_bp": 2000
   },
   "burn": {
    "radius": 1.5,
    "dps": 6,
    "duration_ms": 4000
   }
  },
  "siege_titan": {
   "type_id": 8,
   "base_hp": 1850,
   "base_dmg": 110,
   "atk_spd": 2.2,
   "range": 1.6,
   "move_spd": 1.3,
   "armor": 0.45,
   "threat_cost": 600,
   "earliest_wave": 20,
   "budget_share_pct": [
    0,
    0
   ],
   "xp_tier_mult_bp": 100000,
   "tags": [
    "melee",
    "boss",
    "heavy",
    "slam"
   ],
   "wall_defense_mult": 2.5,
   "cleave_radius": 1.0,
   "cleave_pct": 50,
   "enrage": {
    "below_hp_pct": 30,
    "move_bonus_bp": 2500,
    "atk_speed_bonus_bp": 2000
   },
   "hp_mult_bp": 25000,
   "slam": {
    "every_ms": 15000,
    "radius": 3.0,
    "damage_pct_of_dmg": 80
   }
  }
 },
 "terrain": {
  "forest": [
   [
    0,
    0,
    39,
    3
   ],
   [
    36,
    4,
    39,
    19
   ]
  ],
  "rock": [
   [
    0,
    10,
    3,
    25
   ]
  ],
  "water": [
   [
    0,
    38,
    39,
    39
   ],
   [
    38,
    20,
    39,
    37
   ]
  ],
  "shore": [
   [
    4,
    36,
    35,
    37
   ]
  ],
  "grass_buildable": [
   4,
   4,
   35,
   35
  ],
  "gold_vein_reserved": [
   4,
   32,
   7,
   35
  ],
  "notes": "rectangles are [x0,y0,x1,y1] inclusive; later rect types never override earlier ones except water over shore"
 },
 "enums": {
  "unit_state": [
   "stationed",
   "away",
   "returning",
   "healing",
   "recovering"
  ],
  "building_state": [
   "active",
   "constructing",
   "upgrading",
   "ruined",
   "damaged"
  ]
 },
 "emotes": [
  "Nice defense!",
  "Ready for a rematch?",
  "Good game!",
  "Well played!"
 ],
 "crests": [
  "shield_01",
  "axe_01",
  "crown_01",
  "wolf_01",
  "tower_01",
  "flame_01"
 ]
}
```


---

## 28. Engine Command API & Error Codes (the complete gameplay surface)

Kotlin sends **one JSON command** to `nativeExecute`; the engine replies `{"ok":bool,"code":"OK|ERR_…","data":{…}}`. **No other mutation path exists.** All commands run on the sim thread.

### 28.1 Commands
| `cmd` | Params | Preconditions | Effect |
| :--- | :--- | :--- | :--- |
| `NEW_GAME` | `chief_name(3–16 chars), village_name(3–20 chars), crest_id` | no save loaded | builds starter village (§11.2/§27.4 `starter`), RNG seed from `player_id` |
| `PLACE_BUILDING` | `type, x, y` | §18.2 rules, resources, builder/queue (§19.8) | creates `constructing` building + project |
| `PLACE_WALL_LINE` | `tiles:[[x,y]…]` | all tiles valid, count ≤ remaining wall cap | one `construct_batch` project (§19.5) |
| `MOVE_BUILDING` | `id, x, y` | §18.2, not busy | instant move |
| `UPGRADE_BUILDING` | `id, desired_builders?(1–6), requires_project_id?` | level < cap (§19.3), resources, slots | creates project |
| `UPGRADE_WALL_BATCH` | `ids:[1–25]` | same level, valid target | `upgrade_batch` project |
| `REBUILD_GOLD_MINE` | — | TH ≥ 2, mine `ruined` | `rebuild` project |
| `CANCEL_PROJECT` | `project_id` | exists | refunds per §19.8-7 |
| `SET_DESIRED_BUILDERS` | `project_id, n` | `1 ≤ n ≤ builders` | updates target; may dispatch idle builders |
| `ADD_BUILDER` / `REMOVE_BUILDER` | `project_id, builder_id` | §19.8-6 | assign / unassign |
| `REORDER_QUEUE` | `queue_id, new_index` | queued entry | moves entry (respects `requires_project_id`) |
| `FINISH_NOW` | `target:"project"\|"training"\|"hero_recovery", id` | Gold ≥ §19.9 cost | completes instantly |
| `HIRE_WORKER` | `kind, building_id` | free slot, cost §19.7 | creates worker |
| `ASSIGN_WORKER` | `worker_id, building_id` | same kind, free slot | moves worker |
| `UPGRADE_WORKER` | `worker_id` | level < TH, Food | timer (no builder) |
| `TRAIN_UNIT` | `type, count(1–20)` | Barracks unlock, housing, resources | enqueues `count` entries |
| `CANCEL_TRAIN` | `queue_id` | exists | refund §20.1 |
| `TRAIN_HERO_GOLD` | `gold` | Gold ≥ gold, below cap | adds XP (§20.4) |
| `CALL_RAID_EARLY` / `START_RAID` | — | §22.5 | starts raid battle |
| `BATTLE_BEGIN_CAMPAIGN` | `level_id` | unlocked | creates battle (§21), writes checkpoint |
| `BATTLE_BEGIN_LAN` | `snapshot, seed` | snapshot valid (§25.3) | creates battle |
| `DEPLOY_UNIT` | `unit_id, x_mt, y_mt` | battle running, tile in deploy band, unit available | scheduled at current tick |
| `USE_HERO_RALLY` | — | Hero alive, cooldown ready | scheduled |
| `RETREAT` | — | battle running | ends battle (§21.8) |
| `COMMIT_BATTLE` | — | battle ended | applies loot/XP/unit fates/raid timer; deletes checkpoint |
| `LAN_RESULT_APPLIED` | `accepted, shield_until_epoch_ms?, battle_id` | after `RESULT_ACK`/timeout | grants/forbids chest, logs attack, updates shield |
| `SET_SETTING` | `key, value` | key in §30.6 | persisted in `settings` |
| `TUTORIAL_ADVANCE` | `step` | — | updates `tutorial` |

### 28.2 Error codes (exhaustive)
`OK, ERR_BAD_PARAMS, ERR_UNKNOWN_CMD, ERR_NOT_FOUND, ERR_BAD_TERRAIN, ERR_OVERLAP, ERR_LIMIT, ERR_NEEDS_QUARRY, ERR_NEEDS_COAST, ERR_NOT_PLACEABLE, ERR_BUSY, ERR_INSUFFICIENT_RESOURCES, ERR_QUEUE_FULL, ERR_TH_REQUIRED, ERR_TH_BUSY, ERR_MAX_LEVEL, ERR_NO_FREE_BUILDER, ERR_NO_SLOT, ERR_HOUSING_FULL, ERR_LOCKED, ERR_WRONG_STATE, ERR_COOLDOWN, ERR_SNAPSHOT_INVALID, ERR_SAVE_TOO_NEW, ERR_SAVE_CORRUPT, ERR_INTERNAL`.

### 28.3 Events (returned by `nativeAdvance`/`nativeBattleStep` as a JSON array)
`PROJECT_STARTED, PROJECT_DONE, TRAIN_DONE, HEAL_DONE, WORKER_UPGRADE_DONE, RAID_READY, RAID_STARTED, BATTLE_ENDED{outcome,stars,destruction_pct}, UNIT_LEVEL_UP{unit_id,level}, STRUCTURE_DESTROYED{id}, STAR_EARNED{n}, HERO_RALLY_READY, RESOURCE_MILESTONE (none), SAVE_DIRTY`.

---

## 29. Module & Class Inventory, JNI Surface, Render Buffer

> Implementers create **exactly these** units. Additional private helpers are allowed; additional public features are not.

### 29.1 C++ (`namespace clashdev`, `core/`)
| File | Public types / functions |
| :--- | :--- |
| `math.h` | `mul_bp, div_rnd, ceil_div, isqrt64, struct Rng` (§17) |
| `tables.h/.cpp` | `extern const int32_t HP_SCALE[12], DMG_SCALE[12], …` generated from §17.3 |
| `config.h/.cpp` | `class GameConfig { static GameConfig load(const std::string& configJson, const std::string& campaignJson); const BuildingDef& building(TypeId); … ; std::string sha256Hex() const; }` |
| `state.h/.cpp` | `struct GameState` (resources, buildings, workers, builders, projects, queue, barracks queues, army, hero, raid, campaign, lan, settings, rng) |
| `save_codec.h/.cpp` | `GameState fromJson(const json&)`, `json toJson(const GameState&)`, `SaveMigrator::migrate` |
| `economy.h/.cpp` | `int64 ratePerHourMilli(const GameState&, Resource)`, `void accumulate(GameState&, int64 seconds, int pct)` |
| `builder_queue.h/.cpp` | `BuilderQueue::submit/cancel/dispatch/tick/finishNow` |
| `army.h/.cpp` | `Army::train/cancelTrain/tickTraining/startHealing/tickHealing/housingUsed/housingMax` |
| `offline.h/.cpp` | `OfflineSummary OfflineResolver::resolve(GameState&, int64 dtRawSec)` |
| `pathfinding.h/.cpp` | `class GridPathfinder { Path find(Tile from, TargetSpec to, const Occupancy&, bool allowWalls); }` |
| `battle.h/.cpp` | `class BattleSim { static BattleSim create(const GameConfig&, BattleSetup); void command(const BattleCommand&); void step(); BattleOutcome outcome() const; uint64 stateHash() const; }` |
| `wave_director.h/.cpp` | `int bds(const GameState&); WaveSpec makeWave(const GameState&, int wave)` |
| `campaign.h/.cpp` | `CampaignRules::unlocks/lootFor/replayMult`; `CampaignLayoutBuilder::build(level)` (verifies against JSON in tests) |
| `snapshot.h/.cpp` | `BaseSnapshot make(const GameState&)`, `bool validate(const BaseSnapshot&, const GameConfig&, std::string* err)` |
| `engine.h/.cpp` | `class Engine { Engine(GameConfig); Result execute(const std::string& cmdJson); std::string advance(int64 dtMs); std::string resolveOffline(int64 sec); std::string query(const std::string& name, const std::string& argsJson); std::string serializeSave(); int loadSave(const std::string&); void fillRender(RenderBuffer&); }` |
| `jni_bridge.cpp` | the functions in §29.3 |

### 29.2 Kotlin (`dev.clashdev.game`, `app/`)
| Package / class | Responsibility |
| :--- | :--- |
| `ClashDevApp : Application` | creates `EngineHost`, `ConfigRepository`, `AtomicSaveRepository` singletons |
| `MainActivity : ComponentActivity` | single activity; hosts Compose `NavHost` + `GameSurface` (`GLSurfaceView`); Back handling (§30.2) |
| `engine/NativeEngine` | `object` holding the `external fun`s of §29.3 |
| `engine/EngineHost` | owns native handle on the sim `HandlerThread`; `suspend fun execute(cmd: EngineCommand): EngineResult`; `val hud: StateFlow<HudState>`; drives `advance` at 20 Hz in base mode |
| `engine/EngineCommand` / `EngineResult` | `sealed class` 1:1 with §28.1; `data class(ok, code, dataJson)` |
| `session/GameSession` | `enum Mode{BASE, RAID, CAMPAIGN, LAN_ATTACK, LAN_VISIT}` and transitions |
| `session/LifecycleCoordinator` | `ProcessLifecycleOwner` observer: `onStart → resolveOffline`, `onStop → save` |
| `data/ConfigRepository` | resolves bundle (`dlc_cache/current` vs `assets`), returns two JSON strings + patch version |
| `data/AtomicSaveRepository` | §26.2 read/write/backup; `read(): String?`, `write(json)` |
| `lan/LanDiscovery`, `LanServer`, `LanClient`, `LanProtocol`, `LanService` | §25 |
| `ota/UpdateManager`, `ManifestVerifier`, `BundleInstaller`, `ApkInstaller` (`github` flavor only) | §27 |
| `render/IsoRenderer : GLSurfaceView.Renderer`, `SpriteBatch`, `PlaceholderSprites`, `Camera2D`, `RenderBuffer` | §29.4, §30.7 |
| `audio/AudioManager` | `SoundPool` SFX + `MediaPlayer` music; **missing files = silent no-op** |
| `ui/*` | Compose screens of §30.1 |
| `util/Clock` | `elapsedRealtimeMs()`, `wallMs()`, `bootCount()` |

### 29.3 JNI surface (`NativeEngine`, complete)
```kotlin
object NativeEngine {
  external fun create(configJson: String, campaignJson: String): Long
  external fun destroy(h: Long)
  external fun loadSave(h: Long, saveJson: String): Int          // 0 ok else ERR code index
  external fun serializeSave(h: Long): String
  external fun execute(h: Long, commandJson: String): String      // §28
  external fun advance(h: Long, dtMs: Long): String               // base-mode time, returns events JSON
  external fun resolveOffline(h: Long, rawDeltaSec: Long): String // OfflineSummary JSON
  external fun query(h: Long, name: String, argsJson: String): String
  external fun battleStep(h: Long, ticks: Int): String            // events JSON; 1 tick = 50 ms
  external fun battleResult(h: Long): String
  external fun buildSnapshot(h: Long): ByteArray                  // gzip(BaseSnapshot JSON)
  external fun verifyLanResult(h: Long, snapshotJson: String, resultJson: String): Boolean
  external fun fillRenderBuffer(h: Long, buf: java.nio.ByteBuffer): Int   // returns entity count
  external fun configHash(h: Long): String
  external fun stateHash(h: Long): Long
  external fun engineVersion(): Int
}
```
**Query names:** `hud, buildings, build_menu, building_info, queue, army, hero, barracks, campaign_map, battle_cards, lan_snapshot_meta, welcome_back, settings, tutorial`. Each returns documented-by-field JSON built only from engine state (no UI strings; strings come from `strings.xml`).

### 29.4 Render buffer (direct `ByteBuffer`, little-endian, capacity 64 KB)
Header 16 B: `u32 magic=0x43445242 ('CDRB')`, `u32 version=1`, `u32 entity_count`, `u32 tick`. Then `entity_count` records of **32 B**: `u32 id; u16 kind(1 building,2 unit,3 monster,4 projectile,5 fx); u16 type_id; i32 x_mt; i32 y_mt; u16 w_tiles; u16 h_tiles; u16 hp_bp; u8 level; u8 team(0 player,1 enemy); u8 state; u8 anim; u16 flags(bit0 selected, bit1 constructing, bit2 destroyed, bit3 hero, bit4 boss, bit5 burning); u32 pad`. `type_id` values are the ids in §19.1 / `units` / `monsters` / `hero` (Hero = unit id 1).

---

## 30. UI/UX Completion (every screen, string, setting)

> **Visual authority:** colors, typography, spacing, iconography, component styling, motion and screen composition come from **`DESIGN.md`** (repo root). This section defines the **screens, behavior, strings, settings and accessibility floor**; it never defines the visual style. Until `DESIGN.md` exists, use §30.7 (placeholder renderer) and default Material 3 — do not invent a style. Composables must reference `DESIGN.md` tokens (no hard-coded colors/sizes/fonts).

### 30.1 Screens & navigation
| Screen | Contents | Leaves to |
| :--- | :--- | :--- |
| Splash/Loader | §12.2 two-tier loader; OTA manifest check runs in background | Registration (no save) / Base HUD |
| Registration modal | §11.1; crest picker `shield_01, axe_01, crown_01, wolf_01, tower_01, flame_01` | Tutorial / Base |
| **Base HUD** | §12.3 layout; buttons: Build, Army, Campaign, LAN, Settings, Edit Base, Queue drawer | all below |
| Build Menu (bottom sheet) | tabs Resource / Military / Defense / Walls / Other; each card: icon, name, `used/limit`, cost, time, disabled reason | Base (placement mode) |
| Placement mode | ghost footprint green/red (+ icon ✓/✗), `[Confirm] [Cancel]`, wall line drag | Base |
| Building Info panel | name, level, HP, production/hr (resource), `[Upgrade]` (cost/time), `[Add Builder]`, `[Hire/Assign worker]`, `[Train]` (Barracks), `[Move]` (Edit Base) | Base |
| Queue drawer | §12.3 wireframe; header `Slots: waiting/capacity`; per project `[+Add][Finish X Gold][Cancel]` | Base |
| Army screen | housing bar, unit cards (train +1/+5, cancel), Barracks queues, unit levels/XP bars, Hero card with `[Train with Gold]` | Base |
| Campaign Map | 4 Acts × 5 levels, stars, lock icons, loot preview, `[Battle]` | Battle |
| Battle HUD | §12.3: timer, destruction %, 3 stars, cards, `[Hero Rally]`, `[Retreat]`, Pause | Battle Result |
| Battle Result | stars, destruction %, loot/XP, level-ups, `[Continue]` (sends `COMMIT_BATTLE`) | Base / Campaign Map |
| Raid overlay | wave banner, `Boss Wave!` flag, `[Rally]`, `[×2]` | Raid Result (same dialog) |
| Welcome Back dialog | §24.2 summary | Base |
| LAN panel | toggle, peers list (crest, names, TH, BDS, 🛡 timer), `[Visit] [Attack]`, Manual Connect, permission rationale | Visit view / Battle |
| Visit view | read-only base, emote buttons (4), `[Leave]` | LAN panel |
| Settings | §30.6 | Base |
| Update dialog | version, `[Update]` (github: install; play: open store) / `[Later]` | — |
| Error dialogs | corrupted save (`[Restore backup] [New Village]`), no space, version mismatch | — |

### 30.2 Input & Back behavior
Tap = select; drag on empty = pan; pinch = zoom `0.5×–2.0×`; double-tap Town Hall icon = focus. Back: closes top sheet/dialog → exits placement/Edit mode → in battle opens Paused dialog → on Base shows "Press back again to exit" (2 s) → exit. Min touch target **56 dp** for thumb-zone buttons, **48 dp** everywhere else.

### 30.3 Required strings (`res/values/strings.xml`, English only in v1; no UI text hard-coded)
`app_name=ClashDev`, `err_insufficient=Not enough resources`, `err_queue_full=Build queue is full`, `err_limit=Limit reached for this Town Hall level`, `err_terrain=Can't build here`, `err_overlap=Space is occupied`, `err_housing=Not enough army housing`, `err_locked=Locked`, `raid_ready=Raid Ready!`, `boss_wave=Boss Wave!`, `welcome_back=Welcome Back, %1$s!`, `battle_victory=Victory!`, `battle_defeat=Defeat`, `battle_retreat=Retreat`, `lan_version_mismatch=Both players need the same game data version.`, `lan_unconfirmed=Result couldn't be confirmed.`, `lan_permission_rationale=ClashDev needs local network access to find nearby players.`, `update_available=Update available`, `save_corrupt_title=Save file problem`, `paused=Paused`, `resume=Resume`, `finish_x_gold=Finish (%1$d Gold)`, `slots_fmt=Slots: %1$d/%2$d`, `builders_fmt=Builders: %1$d/%2$d`, plus one `name_<id>` / `desc_<id>` string per building, unit, monster and campaign level.

### 30.4 Accessibility
Color is never the only signal: valid/invalid placement uses ✓/✗ icons; HP bars use pattern fill under **Colorblind mode**; stars use shape + count; text scale 100/115/130 %; `contentDescription` on all icon buttons; haptics optional.

### 30.5 Audio (events → file, all optional)
SFX `res/raw/sfx_<event>.ogg` for: `ui_tap, build_start, build_complete, upgrade_complete, train_complete, battle_start, arrow, cannon, mortar, hit, unit_die, building_destroyed, boss_roar, star, victory, defeat, raid_warning, lan_found, error`. Music `music_base.ogg, music_battle.ogg, music_menu.ogg` (looped). Missing resource ⇒ no sound, no crash. Audio ducks on audio-focus loss; pauses in `onPause`.

### 30.6 Settings keys (`SET_SETTING`)
`sfx_volume 0–100 (default 80)`, `music_volume 0–100 (60)`, `haptics bool (true)`, `colorblind bool (false)`, `text_scale 100|115|130 (100)`, `lan_enabled bool (false)`, `auto_update_check bool (true)`, plus non-engine actions: *Check for updates now*, *Reset village* (double confirm → deletes save + backup), *About* (version, patch, engine version, licenses).

### 30.7 Rendering without art assets
Isometric tile `64×32 px` at zoom 1: `screen_x = (x−y)·32`, `screen_y = (x+y)·16` (tile units, from milli-tiles ÷ 1000). `PlaceholderSprites` draws every entity procedurally (no image files required): buildings = colored iso prism (`height = 12·footprint_max px`, color by tag: resource green, military blue, defense red, wall grey, core gold, enemy dark purple) with level pips; units/monsters = circle + class glyph (sword/bow/horse/skull); projectiles = small dots; HP bar above damaged entities. If `assets/sprites/<kind>_<type_id>.png` exists it overrides the placeholder (optional future art).

---

## 31. Quality, Performance & Phased Delivery

### 31.1 Targets
Supported OS: **Android 10 (API 29) and newer**; no code path may require a higher API without a runtime check (`Build.VERSION.SDK_INT`), e.g. `registerServiceInfoCallback` (API 34) and `ACCESS_LOCAL_NETWORK` (API 37). Min device: 2 GB RAM / Cortex-A53 class. 60 FPS render; sim step ≤ 4 ms for 150 entities; RAM ≤ 250 MB; debug APK ≤ 60 MB. Max live entities: 400 structures (incl. ≤ 100 walls) + 80 player units + 60 monsters + 120 projectiles.

### 31.2 Required tests
* **C++ (GoogleTest):** every vector in §17.3/§24.3; builder tick counts (§17.3 speed table); cost/time table equality vs. `game_config.json`; `CampaignLayoutBuilder` output equals `campaign_levels.json` byte-for-byte for all 20 levels; offline resolver ≡ stepping the live sim for random scenarios (property test, 200 seeds); **determinism golden:** a fixed battle (`seed=42`, campaign L10, scripted deployments) must end with the same `stateHash` on x86_64 and arm64 (hash recorded in `docs/GOLDEN_VECTORS.md` after first green run); snapshot validator rejects every rule in §25.3.
* **Kotlin (JUnit 5):** manifest signature accept/reject, zip-slip rejection, frame-size caps, atomic save recovery (corrupt main → `.bak`), reboot detection branches.
* **Instrumented:** cold start → register → place building → background 1 min → resume (Welcome Back) on API 29 (Android 10, the minimum) and API 37 emulators.

### 31.3 Delivery phases (each ends with all prior tests green)
**A** Engine core (math, config, state, economy, queue, offline, save) · **B** Base UI + renderer + save/load + lifecycle · **C** Army + battle sim + raids · **D** Campaign + results + XP · **E** LAN (permissions, protocol, verification) · **F** OTA (signed manifest, bundle, installer flavors) · **G** polish (audio, accessibility, settings). All phases are in scope for v1.0; this order is the build order.

### 31.4 Definition of Done (per feature)
Code in the module named in §29 · command/error codes per §28 · test per §31.2 · strings in `strings.xml` · no hard-coded balance numbers · CHANGELOG entry · no new public API outside §29.

---

## 32. Errata & Resolution Log (audit findings → where fixed)
| # | Finding in v1.0 | Resolution (v1.1) |
| :-: | :--- | :--- |
| 1 | LaTeX escapes corrupted (`\text`, `\times`, `\neq`, `\right`, `\\Delta`) | Repaired in place (§2, 4, 5, 7, 8) |
| 2 | XP table off-by-one (612/1,424/1,924) | Corrected to **613 / 1,423 / 1,923** and cumulative totals (§7.3, §17.3) |
| 3 | No army housing, costs, unlocks, Barracks effects | §20 |
| 4 | Offline Step 3 contradicted Step 1 (rates change mid-absence) | §24 piecewise integration |
| 5 | In-app APK installer vs Google Play policy | §16.3 flavors, §27.3 |
| 6 | LAN permissions outdated | §16.4, §25.8 |
| 7 | Gold mine slots vs sample (Lv1 mine with 2 miners) | §19.6; sample fixed to Lv2 (§14.2) |
| 8 | Queue slot semantics, HUD "1/2" vs drawer "2/3" | §19.8; drawer wireframe corrected |
| 9 | Town Hall could not upgrade itself | §19.3 |
| 10 | 3★ needed 100 % incl. walls; tents missing; unlock/partial loot undefined | §21.7, §23.1 |
| 11 | Undefined: DifficultyTier, "Tank", chests, Hero Rally, tents, boss abilities, monster scaling, hero recovery | §20.4, §21.5–21.6, §22, §23, config |
| 12 | No BaseCost/BaseTime tables; Spartan Stone cost contradicted §2.1; no instant-finish formula | §19.2, §19.9; Spartan Stone cost set to 0 (§14.1) |
| 13 | Wave leftovers, raid loot, raids without stakes, wall-spam BDS, boss level above player cap | §22 |
| 14 | Campaign replay farming; LAN chest farming | §23.1, §25.5 |
| 15 | Determinism claim with floating point | §17 (integers, tables, RNG) |
| 16 | LAN version/config desync; snapshot validation; "signed" packet claim | §25.2–25.4, §25.7 |
| 17 | OTA unsigned; no schema/min-app; mixed-source files; zip-slip; two version schemes | §27 |
| 18 | Save schema incomplete (queues, healing, timers, ids, boot count), circular checksum | §26 |
| 19 | Stack undecided ("Kotlin / C#"), no SDK/perf/lifecycle/back/accessibility/audio/IP | §16, §21.10, §30, §31 |
| 20 | Map/terrain/footprints/spawn undefined | §18 |
| 21 | Raid timer offline behavior / immediate raid on launch | §22.5 |
| 22 | MVP scope risk | kept in full; staged in §31.3 |

## 33. Decision Register (choices made where v1.0 was silent — change only via CHANGELOG)
Plunder-on-defeat exists (§22.7) · Raids are hands-off with Rally and ×2 · No unit–unit collision · Builders walk cosmetically (flat 2 s dispatch) · Workers are hired with Food (Gold Miner also Gold) · Hero "upgrade" = Gold→XP at 20:1 · Housing from Barracks only · Raid shares use midpoint values · Wall cap in BDS · `ACCESS_LOCAL_NETWORK` flow assumes current Android 17 docs · Minimum OS is Android 10 / API 29 · `DESIGN.md` is the visual authority, `AGENTS.md` the working rules · Two build flavors · Ed25519 manifest signing · Atomic bundle applied only at cold start · Campaign data frozen explicitly (no runtime generator in production, generator is a test oracle).
