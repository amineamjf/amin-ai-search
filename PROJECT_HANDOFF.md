# PROJECT_HANDOFF — Amin AI Search

> Written so another Claude account can continue without asking the user to repeat the history. Keep it updated after every stage.

## Rules that never change
* Repository `amineamjf/amin-ai-search`. Work only on `feat/french-ui`. **Never modify or merge into `main`.**
* Offline-first, no paid services, no cloud AI, no real customer data in the repository (tests use synthetic data).
* Never expose signing keys or secrets. Never delete user data. Never tell the user to uninstall/clear the app without a backup first.
* Numeric identifiers (meter, contract, phone, ID) are **never** matched approximately. Approximate matches are always labelled.
* Test environment: this session cannot run Gradle (no network). The only test loop is GitHub Actions on push (`gh run list`, `gh run view --log`).
  Real-phone behaviour (Galaxy A06) is verified only by the user; never claim it.

## Current state
(see "Stage log" below; the top entry is the latest)

## Architecture (verified by reading the code, 2026-12-12)
* `core/` (Kotlin JVM, tests with `:core:jvmTest`): SQLite via `androidx.sqlite` bundled driver. `MeterWorkbookStore` (import XLSX/CSV, schema v2 — bumping
  `SCHEMA_VERSION` DROPS the imported copies, never do it casually), `RecordQueryEngine` (filters, groups, aggregates, duplicates), `QuestionParser`/`QuestionAnswerer`
  (Arabic/Darija/French/English questions → `ParsedQuestion` → `Answer`), `Match`/`NameMatch` (match reasons, approximate names), `SearchMemory` (learning,
  own table), `Gps` (nearest by distance), `Police`, `Diagnostics`, `MeterExport` (xlsx/docx/csv writers).
* `app/` (Compose): `AminRepository` (single connection behind a mutex), `AppViewModel`, `Screens.kt` (tabs Ask / Data / Files / Tools), `PdfExporter`, `AppLanguage`.
* UI languages: ar (RTL, Latin digits), fr, en. `python3 tools/check_strings.py` must pass (also in CI).
* Other repos (the user's own, no LICENSE file in either): `meter-proof` (Kotlin; `Geo.kt`, `MapRenderer.kt`/`TrackMapView.kt` draw GPS tracks offline without tiles; `MapHtml.kt` is online Leaflet/OSM)
  and `smart-remplacement` (PWA; canvas tile map with IndexedDB tile cache, configurable tile URL defaulting to CARTO/OSM, ArcGIS satellite option, bulk tile download, GeoJSON roads import, compass heading).

## Signing and data safety (verified)
* `app/build.gradle.kts` signs release with the debug key unless `-PaminKeystore` is given. CI had no key, so **each CI APK has a different signature** (run 48948952190 SHA-256 `3e2434fd…`, run 48975843114 `4a2d50e0…`): an APK cannot be installed over the previous one.
* Fixed in this stage: CI uses secrets `AMIN_KEYSTORE_BASE64`, `AMIN_KEYSTORE_PASSWORD`, `AMIN_KEY_ALIAS`, `AMIN_KEY_PASSWORD` when present; versionCode = CI run number. See `docs/SIGNING.md`.
* **The user must create the secrets once** (this session cannot). Until then APK artifacts are named `…-UNSTABLE-DEBUG-KEY`.
* `smart-remplacement/signing/smart-remplacement.keystore` is a key committed to a PUBLIC repository: never reuse it for this app.

## Stage log
### Stage 1 — audit, signing, handoff (DONE)

* Commits: CI signing/versionCode/docs (after `74b73cc`); `3e46d05` Tools → Backup/Restore of the whole local DB (VACUUM INTO, validated restore with rollback copy `amin.db.before-restore`). CI run 48991422789: success.
* Map projects audited (see Architecture). Legal/technical decision: no bulk tile download from OSM/CARTO/Esri (policy violation) → offline maps = user-imported MBTiles (SAF) + user-imported GeoJSON boundaries; Google short links (maps.app.goo.gl) can't be resolved offline (parse only full URLs, `@lat,lon`, `q=`, `!3d!4d`, `geo:`). 3D: deferred.

### Stage 2 — Local Skills & Training (DONE in code, CI green; NOT yet tested on the Galaxy A06)
* Branch `feat/french-ui`, commit `71165b1` + fixes; CI run 48992457263: all steps success (strings check, `:core:jvmTest` incl. `SkillsTest`, `assembleRelease`).
* Files: `core/.../data/Skills.kt` (SkillPack, SkillPackCodec JSON/ZIP + validation, MiniJson, SkillSet, SkillTests, SkillStore tables `skill_pack`/`skill_pack_history`), `MeterText.kt` (`MeterField.extraHeaders`), `AminRepository` (skill* functions, `ask` uses active packs), `AppViewModel`, `Screens.kt` (Tools → SkillsSection), strings en/fr/ar, `docs/skills-pack-format.md`, `docs/examples/meter-basics.skills.json`, `SkillsTest`.
* Behaviour: imported packs start inactive; synonyms never applied to words with digits or to numeric identifier fields; partial rules on meter/contract/phone/id/lat/lon are refused; replacing/deleting keeps history; header aliases only affect files imported after activation.
* Known limits: report texts from the validator are English; no per-pack test run with real data yet; the edit dialog is a plain JSON text box.
* To verify on the phone: import docs/examples pack → Test → Activate → ask "mobile de <client>".

## Stage 3–7 — NOT STARTED (exact next steps for another Claude account)
1. GPS/nearby: radius search sorted by distance + result list on a map; Google Maps URL parsing (full URLs only); pick a point on the map. Start from `Gps.kt` (`nearest`, PROBABLE ≤10 m). My abandoned design (swap detection lat/lon, bearing) lives only in local branch `feat/platform-batch-1` (not pushed; don't merge).
2. Offline maps: Compose Canvas tile view reading user-imported MBTiles (SQLite, already available) via SAF; GeoJSON boundary import + point-in-polygon for commune/quartier. Inspiration: meter-proof `MapRenderer.kt`.
3. NL search: more Darija/French vocabulary; add tests proving digit tokens are never approximated (NameMatch).
4. Field manager / configurable result cards / multiple databases compare UI (engine `compare` exists).
5. Integration, regression, release prep. Update this file after each stage.

## Open user actions
* Create the 4 signing secrets (docs/SIGNING.md); first fixed-key APK needs Tools → Backup, uninstall, install, Restore.
* Enable branch protection on `main` manually (the API refused). `main` was never touched (`04c6133`).
