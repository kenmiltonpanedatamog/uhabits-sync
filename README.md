<img src="assets/icon.png" alt="uhabits-sync logo" width="64" />

# uhabits-sync

Android fork of Loop Habit Tracker that adds conflict-free, per-device sharded Markdown sync via Syncthing.

![uhabits-sync app screens showing light mode, dark mode, and habit calendar](assets/preview.png)

## Features

- **Per-device sharded Markdown sync** — Each device writes only to `devices/<device-id>/habits.md` and yearly `devices/<device-id>/entries-<YYYY>.md` (`1 + active years` files per device), so devices never overwrite each other's files.
- **Conflict-free LWW CRDT merge** — Commutative, associative, idempotent Last-Write-Wins merging with total-order tie-breaking, deletion tombstones, explicit uncheck propagation, zero echo-writes, and absorption of `.sync-conflict-*.md` files.
- **Automatic & manual sync** — Writes in the background after habit/entry/category commands via Android SAF (`DocumentFileSyncDirectory`), merges on app resume, offers a manual **Sync Markdown now** action, and refreshes home-screen widgets on remote changes.
- **Readable Markdown format** — Clean `uhabits-markdown-sync` v1 YAML frontmatter and GFM tables, plus `MarkdownHabitImporter` registered in **Import data**.
- **Full Loop Habit Tracker experience** — Preserves SQLite runtime storage (`uhabits.db`), habit strength scores, yes/no and numerical habits, habit categories and search, reminders, widgets, dark/pure-black mode, SQLite backups, and CSV export.

## Prerequisites

- **JDK 17** (Gradle includes the Foojay toolchain resolver if not preinstalled)
- **Android SDK** with API 36 (`minSdk 28`, `compileSdk 36`, `targetSdk 36`)
- **Syncthing** (or another folder-sync tool) installed across devices

## Installation

```bash
git clone https://github.com/kenmiltonpanedatamog/uhabits-sync.git
cd uhabits-sync
./gradlew :uhabits-android:assembleDebug
```

The debug APK is generated at `uhabits-android/build/outputs/apk/debug/uhabits-android-debug.apk`. Prebuilt APKs are also published on [GitHub Releases](https://github.com/kenmiltonpanedatamog/uhabits-sync/releases/latest).

To run core tests and lint checks:

```bash
./gradlew :uhabits-core:jvmTest :uhabits-core:ktlintCheck
./gradlew :uhabits-android:ktlintCheck
```

## Configuration

1. Share a folder between devices in Syncthing (for example, `Syncthing/uhabits`).
2. In **Settings → Markdown sync folder (Syncthing)**, pick that folder on each device.
3. Use **Settings → Sync Markdown now** anytime to trigger an immediate merge.

Optional environment variables for signed release builds:

| Variable | Description |
| --- | --- |
| `LOOP_KEY_ALIAS` | Key alias inside the release keystore |
| `LOOP_KEY_PASSWORD` | Password for the signing key |
| `LOOP_KEY_STORE` | Path to the release keystore file |
| `LOOP_STORE_PASSWORD` | Password for the release keystore |

## Tech Stack

- Kotlin 2.3 (Multiplatform `uhabits-core` JVM/JS, Android `uhabits-android`), Gradle 8.11, AGP 8.9
- `kotlin-inject`, `kotlinx.coroutines`, AndroidX (`appcompat`, `material`, `documentfile`), SQLite

## License

GNU General Public License v3.0 (GPLv3) — based on [Loop Habit Tracker](https://github.com/iSoron/uhabits) by Álinson Santos Xavier; see [LICENSE.txt](LICENSE.txt).
