# Golden Vectors

Verified deterministic test outputs for ClashDev C++17 core (`core/`).

## Config Bundle SHA-256 (`§25.2`, `§29.1`)

* Concatenated `app/src/main/assets/game_config.json` + `app/src/main/assets/campaign_levels.json`:
  `136bb76ce07d78aa076221e92d116db9d688d05c4934d36731bdda652ccb799d`

## Phase A Golden Vectors (`§24.3`, `§17.3`)

Verified via `ctest` (`GoldenVectorTest.*` and `MathCoreTest.*`):

| ID | Setup | Verified Output | SPEC § |
| :-: | :--- | :--- | :-: |
| `G1` | Woodcutter Lv1 beside forest (`144 Wood/h`), start `0`, `dt = 3600 s` | `+144,000` milli Wood (`rem = 0`) | `§24.3` |
| `G2` | Woodcutter Lv1 beside forest (`144 Wood/h`), start `0`, `dt = 46800 s` (13 h) | `+1,764,000` milli Wood (`1,728,000 + 36,000`) | `§24.3` |
| `G3` | Woodcutter Lv1 beside forest (`144 Wood/h`), start `0`, `dt = 100000 s` | `+2,160,000` milli Wood (`1,728,000 + 432,000 + 0`) | `§24.3` |
| `G4` | `600 s` (`600,000 ms`) project, 50 ms ticks, `k = 1..6` builders | Completes on ticks: `12000` (`k=1`), `6798` (`k=2`), `4875` (`k=3`), `3851` (`k=4`), `3207` (`k=5`), `2762` (`k=6`) | `§17.3`, `§24.3` |
| `G5` | Archer Tower Lv2 cost (`mul_bp(150, 16500)`, `mul_bp(180, 16500)`) | `248 Wood, 297 Stone` | `§19.2`, `§24.3` |

## Phase C & D Determinism Golden Battles (`§31.2`)

Verified via `ctest` (`BattleTest.HomeTileOrderAndGoldenDeterminismSeed42` and `CampaignGoldenHashTest.Level10Seed42ProducesIdenticalStateHashAcrossRuns`):

| ID | Setup | Verified Output | SPEC § |
| :-: | :--- | :--- | :-: |
| `B1` | Synthetic Campaign `seed = 42`, Town Hall + Archer Tower + Cannon + Hut + 5 Walls vs. Hero Lv3 + 2 Spartans + 2 Crossbowmen + Garrison | `state_hash = 0x32de43873ba02236` (`3665441394826158646`), `ticks = 455`, `destruction_pct = 100`, `stars = 3` *(updated from `0xc8c130b2a029a446` after fixing same-tick duplicate `XP_kill`)* | `§21`, `§31.2` |
| `B2` | Campaign Level 10 (`BOSS: Ironjaw's Bastion`), `seed = 42`, Hero Lv3 + 4 Spartans + 4 Swordsmen + 4 Crossbowmen + 4 Archers | `state_hash = 0xb1718f7964857f25` (`12786158568621834021`), `ticks = 732`, `destruction_pct = 100`, `stars = 3` | `§21`, `§23`, `§31.2` |
