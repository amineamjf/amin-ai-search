# Amin AI Search

An Android app that imports large Excel (.xlsx) and CSV databases, keeps them on the phone, and answers questions about them
(Arabic, French, English), with search by any field, filters, sorting, duplicate detection, file comparison, and export to
Excel / Word / PDF / CSV. Everything runs offline; nothing is uploaded.

- `core/` — engine (Kotlin, runs on JVM and Android): streaming XLSX/CSV import into SQLite, query engine, question parser, exporters.
- `app/` — the Android app (Jetpack Compose).

Started from the meter-database work done on a fork of Trawl (Apache License 2.0); its history is preserved here. See NOTICE.

## Learning memory
In the Ask tab each result can be marked **Correct** or **Not this one**. The next time the same thing is searched (whatever the wording), confirmed
records come first and rejected ones last. Which records match never changes, an order asked for in the question ("sorted by name") is kept, and GPS
results stay nearest first (a remembered choice is only marked). The memory is a separate table in the app's private database: it is not backed up, it
survives importing a file again, it never modifies records or files, and Tools → Learning memory erases it.

## Build
`./gradlew :core:jvmTest` runs the engine tests; `./gradlew :app:assembleRelease` builds the APK (debug-signed unless `-PaminKeystore=...` is given).
The CI workflow does both and attaches the APK to the run.

## Languages
The interface is available in Arabic, French and English. Tools → Language chooses System default, Arabic, French or English; Arabic is right-to-left
and always shows Latin digits (0-9), so meter, contract and phone numbers, dates and coordinates look the same in every language.
`python3 tools/check_strings.py` checks that every language has the same strings and format placeholders.
