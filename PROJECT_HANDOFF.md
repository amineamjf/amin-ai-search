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

### Recovery check (2026-12-12 ~15:45, new session)
* Verified start point `772df8a` (CI run 48992758598 success, APK versionCode 15, throw-away debug key: signing secrets still not set).
* No local work from earlier sessions was available. `feat/platform-batch-1` was never pushed and is not recoverable from GitHub.

### Stage 3a — Google Maps / geo: links and search radius (core only, no visible UI change)
* `MapLink.kt`: offline position from full Google Maps links and `geo:`; place pin > explicit parameter > route destination > path > view centre. Short links are never resolved or guessed.
* `Gps.parse`: uses `MapLink`, accepts the Arabic comma, and a distance with a unit (`300 متر`, `250m`, `2 km`) sets the radius (5 m–10 km). Tests: `MapLinkTest`.
* NOT tested on a phone. NOT done: share-to-app intent.

### Stage 3b — "Nearby meters" (DONE; verified on a CI emulator, NOT on a real phone)
* Ask tab button → `ui/Nearby.kt`: permission asked on press, `data/LocationFinder.kt` (Android LocationManager, no Play services, 20 s, stops at 15 m accuracy), offline position sketch (no streets), 50/100/300/1000 m, 30 nearest, full record on tap (list or map), "Open in Maps" (`geo:`). The position is never stored.
* `Gps.search` scans every row of the area (the old 5000-row cap could hide the closest meter).
* Bug found by the emulator test and fixed: `Latitude`/`Longitude`/`lat`/`lng` headers were not recognised (only `Coord X`/`Coord Y`). Files imported earlier keep their old mapping: re-import them.
* CI job `emulator` (`tools/emulator_test.sh`, `NearbyFlowTest`, API 34): refusal message, grant, nearest-first distances, record dialog from list and map; small screenshots are printed base64 in the log (synthetic data).
* Not tested: real GPS/indoors, Galaxy A06, approximate-only permission, location switched off, no-fix timeout, "Open in Maps", Arabic/French layout, large real files.
* Observed, not fixed (pre-existing): the header line "N records" counts the header row (3 data rows show as 4).
* The owner asked: do not ask him to uninstall or replace the installed APK; no signing change or data migration until backup/restore is verified on his phone.

### Stage 4 — Map ported from Meter Proof, cards, export, one-field answers (DONE; CI emulator only, NOT a real phone)
* Verified commit `2730760`, CI run 49071732084 (number 47): build and emulator jobs succeeded, `NearbyFlowTest` 5/5.
* Map: MapLibre page from meter-proof `feature/map3d` (`assets/map/map.html`, `ui/MeterMap.kt`, `data/MapTiles.kt`); streets (OpenFreeMap), satellite (Esri, viewed tiles only), 3D, clusters, search, area download. A downloaded area draws streets with the network off (tested). Tiles only after the person allows it; no record data is sent. Map names are Arabic or Latin only.
* Cards (`ui/Components.kt`, `CardImage.kt`, `CardSetup.kt`): meter number on top; copy, share text, share image, maps, call (when a phone exists); chosen fields and order. A question for one field shows only that field.
* Export: columns chosen and ordered by the person; styled XLSX.
* Training: Tools -> copy instructions for Claude/ChatGPT (column titles only), paste the returned pack, or import a file. The owner does NOT want a pack review screen.
* NOT tested: real phone, Arabic/French layout, the Android share sheet, opening the XLSX in Excel, the call button, the two paste/copy training buttons, large real files.
* Open: card buttons wrap to two lines on a narrow screen; an updated version of an already active pack activates without a separate confirmation.

### Stage 5 — independent understanding benchmark + built-in multilingual knowledge (CI result: see eval/understanding/results/)
* `eval/understanding/questions80.json` (dev set) and `heldout60.json` (held-out set, never used to tune): written by separate agents that never saw the code. Scorer: `UnderstandingEval.kt`; test: `UnderstandingEvalTest`. Strict = intent, shown fields, grouping, every condition on the right column, no invented condition. Functional = same, but a text condition on "any column" with the right value counts.
* Baseline (engine at d133e65, local compile of the same sources): dev strict 22.5% / functional 39.4%; held-out strict 16.7% / functional 25.8%.
* After (this stage): dev strict 76.3% / functional 100%; held-out strict 56.7% / functional 85.0%. The dev set was used to tune the vocabulary, so the held-out numbers are the honest ones.
* Added: `Lexicon.kt` (Darija Arabic/Latin, MSA, French, English words, typos, number words, concept columns such as consumption), parser changes (typo correction for Latin words of 5+ letters, duplicate-column nearness, "avec <col> > N", "les 10 plus grands", who/chkoun shows the customer), `BuiltinKnowledge.kt` (synonyms incl. names across Latin/Arabic, ~40-term glossary, meter-type rules, header aliases, ~75 self-tests) applied to every question in `AminRepository.ask` next to the person's active packs. Numbers are never widened.
* Known gaps: a name after "de/ديال/of" is searched on any column, not on the customer column (functional, not strict); places after "f/dans/in" likewise; no sentence-level negation beyond "sans/bla/ما عندهم".
* Local fast loop (no Gradle): the Kotlin compiler jar inside /opt/gradle-*/lib can compile the parser files with a stub Db; used to iterate, CI remains the authority.

### Stage 6 — customer name and district from prepositions (DONE; CI run 49108928479 green, NOT tested on a phone)
* Commit `1ac839d`. "de/of/ديال X" after phone/address/contract/ID → customer column; "f/fi/dans/in/في/à X" → district column.
  The column is `inferred`: if it finds no record, the words are searched in every column (`QuestionAnswerer`). If it finds some records,
  rows that mention the place only elsewhere (for example only in the address) are not listed.
* questions80: strict 76.3% → 98.8%, functional 100%. heldout60: strict 56.7% → 81.7%, functional 85.0% → 86.7% (see the independence note in
  `eval/understanding/README.md`). Reports: `eval/understanding/results/stage6-*.txt`. No question regressed.
* Left: questions80 #64 ("triphasé Sidi Kacem", no preposition).
* Signing: still waiting for the owner to add the four secrets; the CI APK of this run is UNSTABLE-DEBUG-KEY. After adding them, "Re-run all jobs"
  on the latest run and check that the log digest equals `docs/signing-cert.sha256`.

### Stage 7 — side-by-side preview APK (CI run 49110276559, number 53, green; NOT tested on a phone)
* Commit `5552015`. When no fixed key exists, CI also builds `ma.amin.aisearch.preview` ("Amin AI Preview", artifact
  `amin-ai-search-PREVIEW-side-by-side`): installs beside the app, starts with empty data, throw-away debug key (a newer preview needs the
  old preview uninstalled, never the real app). The four signing secrets were still not set.

### Stage 8 — export requests run end to end (branch feat/french-ui, commits 81686bc..b319893, CI green incl. emulator; NOT tested on a phone)
* `ExportInterpreter` is connected to the database: plan (`ExportPlan.kt`) -> run (`ExportRunner.kt`) -> preview card in the chat (`ExportCardView.kt`) -> file.
* Excel is written by `ReportXlsx.kt` in the style-guide look and read back to verify. CSV/PDF/Word reuse the old exporters (first sheet only).
* Follow-ups apply to the message right after an export; "undo" goes back one step. Numbers file matching: `FileMatch.kt` (matched / to verify / not found / duplicates, original order).
* "No phone" checks every phone column. Tests: `ExportRunnerTest` (synthetic data only).
* NOT done yet: formatting commands (header colour, simple mode, colour by category, newest-N, rename/width), several files/zip, merge sheets, date/top-N filters, password lock,
  control sheets, "Remplacement" merging, held-out score re-measurement, step 0 (commit 8712410 rollback safety).

### Stage 9 — photos verified on an emulator; completing and correcting tables (NOT tested on a phone)
* `TableComplete.kt`: an attached Excel/CSV or photographed table keeps every row/column; empty cells filled from the database (blue),
  differences marked (orange) or replaced when asked to correct (old value in Observation). Paperclip button, card buttons, ar/darija/fr requests.
* `ImageTable.kt`: a photographed table is rebuilt from word positions when a header names a contract or meter column. The OCR reads Latin script only.
* `ZImageFlowTest`: photo button -> real ML Kit -> lookup -> preview, table photo, no-number photo, attached file -> saved .xlsx. Only the system
  picker screens are replaced. CI job logs are readable with `curl https://api.github.com/repos/<repo>/actions/jobs/<id>/logs` (screenshots in base64).
* Fixed (older bug, found by that test): on Android the XML parser processes namespaces, so `r:id` was not read: saving Excel from the
  chat card always failed, and imported workbooks got sheet names "Sheet1…". Files imported before keep those names until re-imported.
* Not tested: real camera photos (tilt, shadows, small print), the Galaxy A06, handwriting.

### Stage 10 — review, hand correction, camera (NOT tested on a phone)
* `ReviewDialog.kt`: every row of an attached table's result (first 1000), colours of the file, filter "to check", tap a typed value to
  correct it (re-looked-up; `ExportSpec.keep` stops "correct" from replacing it). Each card keeps its own attached rows.
* Photo button: take a photo (camera app via FileProvider, `cache/photos/`) or choose one.

## Next
* General interface polish (owner: the app looks primitive). Later: richer map/3D, MBTiles/GeoJSON import, field visit tools.

### Direct update audit (2026-12-14, branch fix/no-preview)
* Owner's rule: no separate Preview identity. The preview build and `-PaminPreview` were removed.
* All 54 CI build logs that print a certificate show a different one; none equals `docs/signing-cert.sha256`. No signing key or secrets change was made.
* Open: does the owner hold the `.jks` whose certificate is `docs/signing-cert.sha256`? If not, the installed app cannot be updated in place.

### Fixed signing key (2026-12-14, at the owner's explicit request)
* Key committed at `signing/amin-release.jks`; no GitHub secrets needed. This supersedes the earlier secrets-based notes and the signing items under "Open user actions".
* The owner was told the key is public and accepted it. Never change this key.

## Open user actions
* Create the 4 signing secrets (docs/SIGNING.md); first fixed-key APK needs Tools → Backup, uninstall, install, Restore.
* Enable branch protection on `main` manually (the API refused). `main` was never touched (`04c6133`).
