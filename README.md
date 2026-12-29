# Notary

A fast, private diary and notes app for Android.

- **Diary:** entries by day, with photos, files, links, voice notes and checklists. Day, week, month and quarter views, weekly, monthly and quarterly summaries, starred important entries, and "On this day" (1 week, 1 month and 1 year ago).
- **Notes:** Telegram-style channels with topics, many notes per topic, channels grouped into groups, unlimited pinned channels you can reorder, and a picture for every channel and topic.
- **Everywhere:** edit, pin and delete with undo, #tags across everything, reminders on notes, search that also reads text inside photos and PDFs, a compact mode that fits more text, app lock, sharing from other apps, a home screen widget and shortcuts.

## Your data is safe

- Everything is saved on the phone the moment you type it (SQLite in write-ahead-log mode; every change is one transaction).
- Deleting moves things to **Recently deleted** for 30 days.
- **Backups:** one `.notary` file with the database, every original file and a manifest with SHA-256 checksums. Optional AES-256-GCM password encryption. Automatic backups go to a folder you pick (it can be a Google Drive folder), each one is read back to check it, and old ones are rotated.
- Restoring checks every checksum and the database's integrity before touching current data, and saves the current data first.
- A warning appears if nothing has been backed up for 3 days.
- The app has **no internet permission**.

## Name

The app was first called Vara. Internal names that keep data safe across updates still use it and must not change: the application ID `app.vara`, the database file `vara.db`, the backup format `vara-backup` and the encryption marker `VARAENC1`. Backups made as Vara (`Vara backup ….vara`) still restore and are rotated with new ones.

## Build

Requirements: JDK 21 and the Android SDK (platform `android-37.2`).

```
./gradlew test            # all unit tests
./gradlew assembleDebug   # app/build/outputs/apk/debug/
./gradlew assembleRelease # needs signing, see below
```

`core/` is plain Kotlin (database schema and migrations, the data store, search, date ranges, backups) and is tested on the JVM. `app/` is the Android app (Jetpack Compose, Material 3).

## Releases and updates

- Version: set `VERSION_NAME` in `gradle.properties` (for example `1.1.0`). `versionCode` is derived from it, so it always goes up.
- Signing: Android only installs an update over the old app if it is signed with **the same key**. Keep the release keystore and its passwords safe and never commit them. Locally, put them in `keystore.properties` (ignored by git):

  ```
  storeFile=/path/to/vara-release.jks
  storePassword=...
  keyAlias=vara
  keyPassword=...
  ```

  In GitHub Actions, add the secrets `VARA_KEYSTORE_BASE64`, `VARA_KEYSTORE_PASSWORD`, `VARA_KEY_ALIAS` and `VARA_KEY_PASSWORD`.
- Database changes: bump `Schema.VERSION` and add a migration in `core/src/main/kotlin/app/vara/core/db/Schema.kt`, with a test. Never edit a released statement.
- New Android versions: raise `compileSdk` and `targetSdk` in `app/build.gradle.kts` once a year, run the tests, and check the Android behaviour changes for that version.
