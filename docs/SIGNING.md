# APK signing and updates (read before installing a new APK)

## The problem
Android only installs an APK over an installed app if both are signed with the **same key**. Until a fixed key is configured, every CI build
is signed with a brand-new throw-away *debug* key (verified: two CI runs on 2026-12-12 had different certificate SHA-256 digests,
`3e2434fd…` and `4a2d50e0…`). Installing such an APK over the installed app fails, and the only way out is to uninstall, which
**deletes the app's data** (imported copies, learning memory, skills). Never uninstall before making a backup (Tools → Backup).

## What the build does now
* `versionCode` = the CI run number (always increasing).
* If the repository secrets below exist, the APK is signed with that key and the artifact is called `amin-ai-search-apk`.
* If they do not exist, the artifact is called `amin-ai-search-apk-UNSTABLE-DEBUG-KEY` and the run shows a warning. Do not use those for updates.

## One-time setup (the owner does this; nobody else needs to see the key)
1. Create a key **once** on any computer or in Termux on the phone (`pkg install openjdk-17`), and keep the `.jks` file and its passwords safe:
   `keytool -genkeypair -v -keystore amin-release.jks -alias amin -keyalg RSA -keysize 2048 -validity 10000`
2. Convert it to one line: `base64 -w0 amin-release.jks`
3. GitHub → repository **Settings → Secrets and variables → Actions → New repository secret**, add:
   `AMIN_KEYSTORE_BASE64` (the line from step 2), `AMIN_KEYSTORE_PASSWORD`, `AMIN_KEY_ALIAS` (`amin`), `AMIN_KEY_PASSWORD`.
4. Never commit the `.jks` file or the passwords (the repository is public). Keep a second copy of the `.jks`: if it is lost, no update can ever be signed.

## Moving from the current installed app to the fixed key (one time)
The installed app was signed with a throw-away key, so the first fixed-key APK cannot be installed over it:
1. In the installed app: **Tools → Backup** and save the backup file somewhere safe (Downloads, cloud drive).
2. Uninstall the old app, install the fixed-key APK, then **Tools → Restore** and choose the backup file.
3. From then on every update installs over the previous one and keeps all data.
