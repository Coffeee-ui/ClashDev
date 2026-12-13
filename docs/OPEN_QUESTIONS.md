# Open Questions

| ID | Date | SPEC § | Question | Proposed Default | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| OQ-001 | 2026-12-13 | §19.8, §26.1 | Whether a resource generator continues producing while `state=="upgrading"`, and whether two upgrades can be queued on the same non-TH building concurrently. | Only `state=="active"` generates resources; submitting a second project on an already-upgrading or queued building returns `ERR_BUSY` (prevents double-queue exploits and keeps offline piecewise rate recalculation deterministic). | Resolved |
| OQ-002 | 2026-12-13 | §19.5, §26.1 | `player_save.json` v1 sample shows single `building_id` on projects/queue entries while §19.5 defines `building_ids` for `construct_batch`/`upgrade_batch`. | Emit `building_ids` only on `construct_batch`/`upgrade_batch` entries while omitting it on single-building entries (preserves exact backwards compatibility with the normative `player_save.json` v1 schema in `§26.1`). | Resolved |
| OQ-003 | 2026-12-13 | §11.2, §27.4, §28.1 | `starter.tutorial_free_archer_tower` exists in `game_config.json`, but §28.1 `PLACE_BUILDING` does not specify waiving cost. | Keep `PLACE_BUILDING` strictly bound to `base_cost` deduction in the C++ core and defer `tutorial_free_archer_tower` to the Phase B/G tutorial flow (avoids polluting `§28.1` with an extra command parameter). | Resolved |
