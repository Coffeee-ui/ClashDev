# SRS — Phase E: Automatic Wi-Fi / LAN Multiplayer (Visit & Attack)

## Scope

Implement the C++17 `BaseSnapshot` serializer & strict validator (`snapshot.h/.cpp`), deterministic LAN battle execution & headless verifier (`verifyLanResult`), LAN Victory Chest / 5-per-24h cap / 60-min peer cooldown / 900 s defender shield rules (`BATTLE_BEGIN_LAN`, `LAN_RESULT_APPLIED`, `lan_snapshot_meta`, `buildSnapshot`, `BattleCheckpoint` `"lan_attack"`), Kotlin `NsdManager` `_clashdev._tcp` discovery + TCP framing (`LanProtocol`, `LanDiscovery`, `LanServer`, `LanClient`, `LanService`), and Compose UI (`MainBaseScreen` cyan LAN pill, `LanDrawer`, `CompactSpinnerOverlay`, `VisitOverlay`, and `BattleHudScreen` / `BattleResultModal` LAN mode).

### Explicitly Out of Scope

* GitHub Cloud OTA Ed25519 manifest verification, bundle staging, and APK updater (Phase F)
* SoundPool/MediaPlayer audio assets and full polish pass (Phase G)

## SPEC & DESIGN Sections Implemented

* `SPEC §10` & `§25` (`§25.1–25.8`) — Automatic `_clashdev._tcp` mDNS discovery via `NsdManager` (`TXT` records: `chief_name`, `village_name`, `crest_id`, `th_level`, `bds_score`, `shield_until_epoch`, `player_id`, `proto_ver`, `engine_ver`, `cfg_hash8`), `WifiManager.MulticastLock` held only while `LanDrawer` is open, API `>= 34` `registerServiceInfoCallback` vs. API `< 34` FIFO serial resolver, `ACCESS_LOCAL_NETWORK` runtime permission flow on API `>= 37`, Manual `IPv4:port` fallback, big-endian TCP framing (`u32 N + u8 type + payload`), `5,000 ms` timeouts, size caps (`4,096 B` control / `15,360 B` compressed / `65,536 B` raw GZIP snapshot), `HELLO`/`HELLO_ACK` compatibility (`schema_ver` for visit; `engine_ver + cfg_hash + schema_ver` for attack; `reason = "VERSION"`), `SNAPSHOT_REQ`/`SNAPSHOT`, `EMOTE`, `BATTLE_RESULT`/`RESULT_ACK` deterministic re-simulation verification, Victory Chest (`10 min` prod + `2 * stars` Gold capped at `5 / 24h` and `60 min` peer cooldown), `900 s` defender shield on `stars >= 1`, and max 2 concurrent incoming peers (`reason = "BUSY"` on 3rd)
* `SPEC §21.9`, `§26.5`, `§28.1–28.2`, `§29.1–29.4` — Defender home-tile AI in `LanAttack`, `BattleCheckpoint` mode `"lan_attack"`, `BATTLE_BEGIN_LAN`, `LAN_RESULT_APPLIED`, `ERR_SNAPSHOT_INVALID`, `ERR_COOLDOWN`, `lan_snapshot_meta` query, JNI `buildSnapshot` & `verifyLanResult` & `configHash`
* `SPEC §30.1–30.3`, `§31.1–31.2` & `DESIGN.md §2.1, §4, §5.1, §5.6, §5.7, §6.1` — `LAN: X Nearby` cyan `StatusBadgePill` (`accentLan #1CC6DC`), `LanDrawer` peer cards (Crest/TH/BDS/Shield countdown & `[Manual Connect]`), `CompactSpinnerOverlay` (`5,000 ms` timeout), `VisitOverlay` (read-only camera + 4 preset emotes from `game_config.json` + `[Leave]`), and `BattleHudScreen` / `BattleResultModal` LAN chest UI using `DESIGN.md` tokens and `strings.xml`

## Commands, Queries & JNI Touched

* Commands (`SPEC §28.1`): `BATTLE_BEGIN_LAN`, `LAN_RESULT_APPLIED`, `DEPLOY_UNIT`, `USE_HERO_RALLY`, `RETREAT`, `COMMIT_BATTLE`, `SET_SETTING` (`lan_enabled`)
* Queries (`SPEC §29.3`): `lan_snapshot_meta`, `hud`, `battle_cards`
* JNI (`SPEC §29.3`): `buildSnapshot`, `verifyLanResult`, `configHash`

## Acceptance Criteria

- [ ] Pure C++17 integer-only implementation (no `float`/`double`, `std::pow`, `sqrt`, `<random>`, or unordered iteration inside `core/`, and zero hardcoded balance values)
- [ ] `Snapshot::make` & `Snapshot::validate` reject every invalid case from `SPEC §25.3` with `ERR_SNAPSHOT_INVALID`
- [ ] `verifyLanResult` returns `true` for valid LAN replays and `false` for tampered `stars`, `result_hash`, `destruction_pct`, or `end_tick`
- [ ] `LAN_RESULT_APPLIED` enforces Victory Chest (`10 min` prod + `2 * stars` Gold), `5 / 24h` daily cap, `60 min` per-peer cooldown (`ERR_COOLDOWN`), `900 s` defender shield, and `0` chest / `0` shield when `accepted == false` (preserving survivor XP)
- [ ] `lan_snapshot_and_verify_test.cpp` and all prior C++ suites pass under `ctest` with 0 compiler warnings, and golden hashes `B1` & `B2` remain unchanged
- [ ] `LanProtocol.kt`, `LanDiscovery.kt`, `LanServer.kt`, `LanClient.kt`, and `LanService.kt` implement `SPEC §25` framing, streaming `65,536 B` GZIP bomb cap, `MulticastLock`, API 34/37 branching, 2-peer `BUSY` limit, and TCP timeouts with zero snapshot validation / chest / simulation logic in Kotlin
- [ ] `MainBaseScreen` (`LAN: X Nearby` cyan pill), `LanDrawer`, `CompactSpinnerOverlay`, `VisitOverlay`, `BattleHudScreen`, and `BattleResultModal` use `DESIGN.md §2` tokens and `strings.xml` only
- [ ] `LanProtocolTest.kt` and `BattleCheckpointTest.kt` (JUnit 5) pass
- [ ] `:app:assembleGithubDebug`, `:app:assemblePlayDebug`, `:app:testGithubDebugUnitTest`, and `:app:lintGithubDebug` pass with 0 errors/warnings; `play` manifest lacks `REQUEST_INSTALL_PACKAGES`
- [ ] `CHANGELOG.md`, `docs/OPEN_QUESTIONS.md`, and `ENGINEERING_AUDIT_PROMPT.md` audit report updated

## Test Suites

* C++ (GoogleTest): `core/tests/lan_snapshot_and_verify_test.cpp` (plus all Phase A–D suites)
* Kotlin (JUnit 5): `app/src/test/kotlin/dev/clashdev/game/LanProtocolTest.kt`, `app/src/test/kotlin/dev/clashdev/game/BattleCheckpointTest.kt` (plus all Phase B–C suites)
