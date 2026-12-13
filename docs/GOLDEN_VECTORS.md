# Golden Vectors

Verified deterministic test outputs for ClashDev C++17 core (`core/`).

## Config Bundle SHA-256 (`§25.2`, `§29.1`)

* Concatenated `app/src/main/assets/game_config.json` + `app/src/main/assets/campaign_levels.json`:
  `966b923a372da46cb94736b303cb1ef6635296774f19040fc41830a496d588c5`

## Phase A Golden Vectors (`§24.3`, `§17.3`)

Verified via `ctest` (`GoldenVectorTest.*` and `MathCoreTest.*`):

| ID | Setup | Verified Output | SPEC § |
| :-: | :--- | :--- | :-: |
| `G1` | Woodcutter Lv1 beside forest (`144 Wood/h`), start `0`, `dt = 3600 s` | `+144,000` milli Wood (`rem = 0`) | `§24.3` |
| `G2` | Woodcutter Lv1 beside forest (`144 Wood/h`), start `0`, `dt = 46800 s` (13 h) | `+1,764,000` milli Wood (`1,728,000 + 36,000`) | `§24.3` |
| `G3` | Woodcutter Lv1 beside forest (`144 Wood/h`), start `0`, `dt = 100000 s` | `+2,160,000` milli Wood (`1,728,000 + 432,000 + 0`) | `§24.3` |
| `G4` | `600 s` (`600,000 ms`) project, 50 ms ticks, `k = 1..6` builders | Completes on ticks: `12000` (`k=1`), `6798` (`k=2`), `4875` (`k=3`), `3851` (`k=4`), `3207` (`k=5`), `2762` (`k=6`) | `§17.3`, `§24.3` |
| `G5` | Archer Tower Lv2 cost (`mul_bp(150, 16500)`, `mul_bp(180, 16500)`) | `248 Wood, 297 Stone` | `§19.2`, `§24.3` |

## Phase C Determinism Golden Battle (`§31.2`)

Verified via `ctest` (`BattleTest.HomeTileOrderAndGoldenDeterminismSeed42`):

| ID | Setup | Verified Output | SPEC § |
| :-: | :--- | :--- | :-: |
| `B1` | Base Defense `wave = 1`, `seed = 42`, starter Town Hall + 1 Archer Tower + 2 Swordsmen + Hero + Raiders | `state_hash = 0xc8c130b2a029a446` (`14465897021840139334`), `ticks = 455`, `destruction_pct = 100`, `stars = 3` | `§21`, `§31.2` |
