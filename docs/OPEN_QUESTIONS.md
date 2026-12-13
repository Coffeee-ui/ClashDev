# Open Questions

| ID | Date | SPEC § | Question | Proposed Default | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| OQ-001 | 2026-12-13 | §19.8, §26.1 | Whether a resource generator continues producing while `state=="upgrading"`, and whether two upgrades can be queued on the same non-TH building concurrently. | Only `state=="active"` generates resources; submitting a second project on an already-upgrading/queued building returns `ERR_BUSY`. | Open |
| OQ-002 | 2026-12-13 | §19.5, §26.1 | `player_save.json` v1 sample shows single `building_id` on projects/queue entries while §19.5 defines `building_ids` for `construct_batch`/`upgrade_batch`. | Include optional `building_ids` array on batch projects/queue entries (omitted on single-building entries so §26.1 single-building schema is unchanged). | Open |
| OQ-003 | 2026-12-13 | §11.2, §27.4, §28.1 | `starter.tutorial_free_archer_tower` exists in `game_config.json`, but §28.1 `PLACE_BUILDING` does not specify waiving cost. | `PLACE_BUILDING` always deducts configured `base_cost`; wire tutorial free-placement behavior in Phase B/G once confirmed. | Open |
