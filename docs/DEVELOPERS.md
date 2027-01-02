# Notary for developers

Looking for the app? Go back to the [install guide](../README.md).

A fast, private diary and notes app for Android.

**Version:** 1.0.4. **Runs on:** Android 11 and later; built for Android 16 (minSdk 30, targetSdk 36).

- **Diary:** entries by day, with photos, files, links, voice notes and checklists. Day, week, month and quarter views, weekly, monthly and quarterly summaries, starred important entries, and "On this day" (1 week, 1 month and 1 year ago).
- **Notes:** Telegram-style channels with topics, many notes per topic, channels grouped into groups, unlimited pinned channels you can reorder, and a picture for every channel and topic.
- **Everywhere:** edit, pin and delete with undo, #tags across everything, checklists, reminders on notes, speech to text while writing, search that also reads text inside photos and the first 15 pages of PDFs (Latin-script text, on the phone), a compact mode that fits more text, app lock (fingerprint, face or the phone's PIN), sharing from other apps, a home screen widget and shortcuts.

## Your data is safe

- Everything is saved on the phone the moment you type it (SQLite in write-ahead-log mode; every change is one transaction).
- Deleting moves things to **Recently deleted** for 30 days.
- **Backups:** one `.notary` file with the database, every original file and a manifest with SHA-256 checksums. Optional AES-256-GCM password encryption. Automatic backups go to a folder you pick (it can be a Google Drive folder), each one is read back to check it, and old ones are rotated.
- Restoring checks every checksum and the database's integrity before touching current data, and saves the current data first.
- A warning appears if nothing has been backed up for 3 days.
- The app has **no internet permission**.

## What's changed

- **1.0.4:** new **Export as a web page** in Backup and settings. It saves one .html file that opens in Chrome on a phone or computer, with your diary, weekly, monthly and quarterly summaries, channels, topics and notes, and your photos inside the page. Voice notes, PDFs and other files are listed by name with any text found in them; the files themselves stay in the .notary backup. The page has no password and is for reading only: to bring data back into Notary, use a .notary backup.
- **1.0.3:** fixes found by running the app on an Android 16 emulator. The note box in a topic no longer sits under the navigation bar or behind the keyboard. The keyboard now opens by itself in every editor and form. With the largest text size on a small phone, labels like Week, Month and Quarter, screen titles, "Today" and the picture buttons no longer get squeezed or cut off. Editors no longer show black strips at the top and bottom. If saving ever fails, your writing is kept and the editor opens again instead of losing it, and a failed save from Share no longer closes the app. The New entry button is named for screen readers.
- **1.0.2:** every place you type now opens full screen in one step and stays still when the keyboard opens. Save always keeps its full width, attachments wrap onto new lines, and unsaved writing is kept and comes back if the app closes or the phone turns.
- **1.0.1:** the app is renamed from Vara to Notary. It installs over 1.0.0 and keeps all data. New backup files are named `Notary backup ….notary`.
- **1.0.0:** first version.

## Name

The app was first called Vara. Internal names that keep data safe across updates still use it and must not change: the application ID `app.vara`, the database file `vara.db`, the backup format `vara-backup` and the encryption marker `VARAENC1`. Backups made as Vara (`Vara backup ….vara`) still restore and are rotated with new ones.

## Build

Requirements: JDK 21 and the Android SDK (platform `android-37.2`).

```
./gradlew :core:test :app:testDebugUnitTest   # all tests
./gradlew assembleDebug   # app/build/outputs/apk/debug/
./gradlew assembleRelease # needs signing, see below
```

The APK includes code for arm64-v8a and armeabi-v7a phones and x86_64 emulators.

`core/` is plain Kotlin (database schema and migrations, the data store, search, date ranges, backups) and is tested on the JVM. `app/` is the Android app (Jetpack Compose, Material 3).

## GitHub Actions

Every push runs all tests and builds a debug APK, which you can download from the run's page under Artifacts. The debug build has its own app ID (`app.vara.debug`), so it installs as a separate app next to the real one and can't update it. A signed release APK is built only when the signing secrets below are set.

## Emulator walkthrough

`.github/workflows/qa.yml` runs the real app on an Android 16 emulator: it updates from 1.0.1 with data in it, closes the app in the middle of writing, backs up and restores, and walks through the diary, channels, topics, search, share and settings with the on-screen keyboard, on a normal phone, on a narrow phone with the largest text in dark mode, and in compact mode. It takes a screenshot at each step. Run it from the Actions tab (Emulator walkthrough, Run workflow); the screenshots and logs are under Artifacts. The steps are in `app/src/androidTest/java/app/vara/qa/` and use made-up data only.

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
