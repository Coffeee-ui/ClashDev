# AGENTS.md — ClashDev

Operating rules for every coding agent working in this repository. Read this file **first**, every session, before touching anything.

**Project:** ClashDev, an offline-first Android strategy game (Kotlin shell + C++17 deterministic engine).
**Platform:** Android 10 (API 29) and up. `compileSdk 37`, `targetSdk 37`.
**Authority order (highest wins):**

1. `AGENTS.md` (how you work)
2. `docs/SPEC.md` (what the game does: rules, numbers, data, protocols). Part II beats Part I.
3. `DESIGN.md` (how it looks and feels: UI/UX guidelines, tokens, components)
4. `docs/srs/<feature>.md` (per-feature scope slice, derived from SPEC, never contradicting it)
5. `assets/game_config.json`, `assets/campaign_levels.json` (the only home of balance numbers)

If two documents conflict, stop and record it in `docs/OPEN_QUESTIONS.md`; do not pick a winner silently, except by the order above.

---

## 1. Non-negotiables

1. **Do not invent.** No function, feature, screen, command, field, setting, number, string, asset or dependency that is not in the SPEC, DESIGN.md or the feature SRS. If something is missing, write an entry in `docs/OPEN_QUESTIONS.md` (what is missing, which section, your proposed minimal default) and **ship without it**. Never fill the gap yourself.
2. **No gameplay logic in Kotlin.** Economy, queues, combat, waves, XP, offline, validation live **only** in C++ (`core/`). Kotlin renders, collects input, calls JNI, and does Android I/O.
3. **No hard-coded balance.** Every cost, time, stat, threshold or multiplier is read from the config JSON or the frozen tables in SPEC §17.3. A literal like `1.65` or `120` in code is a defect.
4. **Integers only in the engine.** No `float`/`double`, `std::pow`, `sqrt`, `<random>`, or unordered-container iteration in `core/`. Use `mul_bp`, `div_rnd`, `isqrt64` and `Rng` exactly as SPEC §17.
5. **Exact public surface.** The JNI functions (SPEC §29.3), commands and error codes (§28) are closed lists. Adding one is a spec change, not a code change.
6. **No dependencies beyond SPEC §16.2.** Anything else needs an `OPEN_QUESTIONS` entry and explicit approval.
7. **Never commit secrets**: signing keystores, the OTA **private** key, `local.properties`, tokens. The public key lives in `BuildConfig`; the private key is never in any repo.
8. **No AI slop** (see §6).

---

## 2. Session start checklist

1. Read this file, then `DESIGN.md` if the task touches UI, then the SPEC sections the task names.
2. `git status` and `git log --oneline -15`; confirm you are on the right branch and the tree is clean.
3. Read `CHANGELOG.md` (top entries) and `docs/OPEN_QUESTIONS.md`.
4. State, in your first message, the one feature/phase you will do, the SPEC sections you will implement, and what is explicitly out of scope.

Work on **one feature at a time**. Features are built one by one; do not scaffold future ones.

---

## 3. Feature workflow (flexible, repeat per feature)

| Step | Action |
| :-: | :--- |
| 1 | Pick the next item from the phase order (SPEC §31.3): **A** engine core, **B** base UI + renderer + save/lifecycle, **C** army + battle + raids, **D** campaign + results + XP, **E** LAN, **F** OTA, **G** polish. |
| 2 | Create/confirm `docs/srs/<feature>.md` (create `docs/srs/` if missing). It lists: scope, SPEC sections it implements (by number), commands/queries touched, acceptance criteria, tests. **Quote section numbers; do not restate or alter rules.** |
| 3 | Branch from `main`: `feat/<feature>`. |
| 4 | Write the C++ tests first for engine work (use SPEC golden vectors §17.3, §24.3). |
| 5 | Implement in the modules named in SPEC §29, nothing else. |
| 6 | Run the checks in §7. All green or no commit. |
| 7 | Update `CHANGELOG.md`, docs, and tick the SRS acceptance list. |
| 8 | Commit in logical units (§5). Open the work for review; **do not merge your own branch to `main`.** |

Phase → SPEC map (read these before starting):

| Phase | Main SPEC sections |
| :-: | :--- |
| A | §17 math, §18 map, §19 buildings/queue/workers, §20 army data, §24 offline, §26 save, §27.4 config, §28 commands |
| B | §12, §13, §29.2–29.4 renderer & JNI, §30 UI, DESIGN.md |
| C | §20, §21 battle rules, §22 raids/waves |
| D | §9, §23 campaign, §21.6–21.8 XP/stars |
| E | §10, §25 LAN protocol, §26.5 checkpoints |
| F | §15, §27 OTA, §16.3 flavors |
| G | §30.3–30.7 strings, accessibility, audio |

---

## 4. Repository conventions

```text
clashdev/
├── AGENTS.md  DESIGN.md  CHANGELOG.md  README.md
├── docs/  SPEC.md  OPEN_QUESTIONS.md  GOLDEN_VECTORS.md  srs/<feature>.md
├── app/   (Kotlin, package dev.clashdev.game)   assets/game_config.json  assets/campaign_levels.json
├── core/  (C++17, libclashdev_core.so)           include/clashdev  src  tests  third_party
├── tools/ cloud/
```

* Markdown links are **repo-relative** (`docs/SPEC.md`), never `file:///` or absolute Windows paths.
* Windows + Git Bash is the primary dev shell: forward slashes, LF line endings (`.gitattributes`: `* text=auto eol=lf`), no tooling that assumes `/bin/bash` paths outside Git Bash.
* All UI text lives in `res/values/strings.xml` (SPEC §30.3). English only in v1.
* Data files are edited by hand only when the SPEC changes; regenerate nothing silently.

---

## 5. Git workflow (Git Bash)

* **Every change is committed.** One logical change per commit; never a "misc fixes" commit.
* **Conventional Commits:** `type(scope): imperative subject` (≤ 72 chars), body explains *why*, references SPEC sections.
  * types: `feat`, `fix`, `refactor`, `test`, `docs`, `chore`, `build`, `perf`.
  * scopes: `core`, `app`, `jni`, `render`, `ui`, `lan`, `ota`, `save`, `config`, `docs`, `build`.
  * example: `feat(core): add builder queue dispatch per SPEC 19.8`
* **Branches:** `feat/<name>`, `fix/<name>`, `chore/<name>`, `docs/<name>`. Docs-only bootstrap may go to `main`; **all code goes through a branch awaiting review.**
* Before each commit: `git diff --staged` and read it. No stray files, no debug prints, no commented-out code.
* Never `git push --force`, never rewrite published history, never `git add -A` blindly (stage by path).
* Each commit builds and its tests pass.

### CHANGELOG.md
[Keep a Changelog](https://keepachangelog.com) format, newest first, sections `Added / Changed / Fixed / Removed / Docs`. **Every change that alters behavior, data, docs or build gets an entry in the same commit series.** Entries cite the SPEC section (`§19.8`). Version bumps follow SemVer and match `versionName`.

---

## 6. Code quality — what "no AI slop" means here

* No filler comments (`// loop through items`), no banner comments, no TODO without an `OPEN_QUESTIONS` id, no commented-out code, no unused parameters, imports, classes or flags "for later".
* Names say what the thing is in the game's vocabulary (`BuilderQueue`, `WaveDirector`, `UpgradeProject`), not `Manager`/`Helper`/`Util` dumping grounds.
* No speculative abstraction: no interface with one implementation, no generic framework, no configurable-everything. Smallest design that satisfies the SPEC.
* Comments only for **why**, or to cite a SPEC section for a non-obvious rule.
* No emojis in code, logs or commits. No marketing tone in docs.
* Public APIs documented (KDoc / Doxygen one-liners) only where behavior is non-obvious.
* Error handling is explicit: engine returns the closed error codes (SPEC §28.2); Kotlin never swallows exceptions silently.

### Kotlin
Kotlin 2.x, `-Werror` for warnings in CI, immutable `data class` UI state, `StateFlow` from `EngineHost`, coroutines only (no RxJava, no extra DI framework; manual wiring in `ClashDevApp`). One thread owns the engine handle. Compose screens are stateless; state hoisted to `ViewModel`s. UI follows `DESIGN.md` tokens: no hard-coded colors, sizes, fonts or spacing in composables.

### C++
C++17, `-Wall -Wextra -Wconversion -Werror`, no exceptions across JNI, no RTTI, no global mutable state, RAII only, `const` by default, fixed-width integer types, sorted containers or index-ordered vectors for anything iterated in simulation. Deterministic iteration order is mandatory (ascending `entity_id`).

---

## 7. Required checks before every commit

1. `./gradlew :app:assembleGithubDebug :app:assemblePlayDebug` builds both flavors.
2. `ctest` / the CMake test target: all GoogleTest suites green (determinism, offline equivalence, golden vectors).
3. `./gradlew :app:testGithubDebugUnitTest`: JUnit green.
4. `./gradlew :app:lintGithubDebug` has no new warnings.
5. No numeric literal for balance in the diff (grep your diff for the cost/stat numbers you touched).
6. `play` flavor manifest does **not** contain `REQUEST_INSTALL_PACKAGES`.
7. `docs/` and `CHANGELOG.md` updated.

Determinism rule: if you change anything under `core/src/battle*`, `core/src/economy*`, `core/src/offline*`, rerun the golden battle hash test; a changed hash needs an explicit CHANGELOG line and `docs/GOLDEN_VECTORS.md` update, never a silent edit.

---

## 8. Documentation rules

* `docs/SPEC.md` is changed **only** by an explicit spec task, with a CHANGELOG `Docs` entry and a matching update to the JSON data if numbers moved. Agents implementing a feature do not edit it.
* Every feature has its SRS in `docs/srs/`. Every deviation, ambiguity or missing rule is an `OPEN_QUESTIONS.md` entry: `ID | date | SPEC § | question | proposed default | status`.
* README stays short: what it is, how to build, where docs live.
* Keep docs and code in the same commit when behavior changes.

---

## 9. UI work

1. Read `DESIGN.md` fully; screens, components, tokens and states come from it. Behavior and data come from SPEC §30 and §28/29.
2. If `DESIGN.md` is silent on a state (empty, error, loading, disabled), implement the SPEC's rule (e.g. disabled reason string) and log an `OPEN_QUESTIONS` entry for the visual.
3. If `DESIGN.md` conflicts with SPEC behavior, SPEC wins for behavior, `DESIGN.md` wins for appearance.
4. Accessibility is required, not polish: min touch targets 48 dp (56 dp for thumb-zone buttons), non-color cues, content descriptions, text scale 100/115/130 % (SPEC §30.4).
5. Until `DESIGN.md` exists, use the placeholder renderer in SPEC §30.7 and plain Material 3 defaults. Do not invent a visual style.

---

## 10. Security & robustness rules

* Treat every LAN frame, OTA file, save file and config as hostile input: enforce size caps first, validate against schema, ignore unknown keys.
* OTA: verify the Ed25519 signature before trusting any hash; apply bundles atomically and only at cold start; reject zip-slip paths (SPEC §27).
* Saves: atomic write + `.bak`; never leave a half-written file.
* No analytics, no tracking, no network calls other than OTA (SPEC §27) and LAN (SPEC §25).

---

## 11. When you are stuck or the task is large

* Smaller is better: split into the next smallest vertical slice that builds, tests and commits.
* If a requirement can be read two ways, take the reading that adds **less** surface, record the other in `OPEN_QUESTIONS.md`.
* Report at the end of every task: what was done (with commit hashes), tests run and results, SPEC sections covered, open questions added, anything intentionally not done.

---

## 12. Definition of Done (per feature)

- [ ] Implemented only what the SRS and SPEC state; no extra public surface
- [ ] Code lives in the module/class named in SPEC §29
- [ ] Commands/errors match SPEC §28 exactly
- [ ] Tests added and green (C++, Kotlin, and golden vectors where relevant)
- [ ] Strings in `strings.xml`; visuals from `DESIGN.md`
- [ ] No hard-coded balance numbers
- [ ] `CHANGELOG.md`, `docs/srs/<feature>.md`, `OPEN_QUESTIONS.md` updated
- [ ] Commits are small, conventional, and each one builds
- [ ] Branch left for review, not merged
