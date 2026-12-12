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
### Stage 1 — audit, signing, handoff (in progress)
