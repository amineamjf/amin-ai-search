# APK signing and updates

Every build is signed with the fixed key `signing/amin-release.jks` (certificate SHA-256 in `docs/signing-cert.sha256`),
and `versionCode` is the CI run number, so a newer APK installs over an older one and keeps its data.

* Never replace or delete the key: the installed app could no longer be updated.
* The repository is public, so anyone can read the key (owner's explicit decision, 2026-12-14). Install only APKs built by this repository.
* Builds made before this key used throw-away keys: moving from one of them needs one uninstall (back up first: Tools -> Backup).
