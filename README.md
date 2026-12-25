<div align="center">

<img src="assets/icon.png" alt="uhabits-sync icon" width="84" />

# uhabits-sync

**Loop Habit Tracker with conflict-free Syncthing Markdown sync across all your devices.**

*A fork of [Loop Habit Tracker](https://github.com/iSoron/uhabits) by Álinson Santos Xavier.*

![Platform](https://img.shields.io/badge/Platform-Android-1976D2?style=flat-square)
![Sync](https://img.shields.io/badge/Sync-Syncthing%20%C2%B7%20Markdown-1E293B?style=flat-square)
![Upstream](https://img.shields.io/badge/Based%20on-Loop%20Habit%20Tracker-D81B60?style=flat-square)
![License](https://img.shields.io/badge/License-GPLv3-10B981?style=flat-square)

<br />

<img src="assets/preview.png" alt="uhabits-sync app preview showing light mode, dark mode, and habit calendar" width="760" />

</div>

---

## How It Works

<div align="center">
  <img src="assets/workflow.png" alt="Three-step Syncthing Markdown sync workflow" width="760" />
</div>

<br />

1. **Pick a sync folder** — Open **Settings → Markdown sync folder (Syncthing)** and choose any Syncthing-synced folder on each device.
2. **Track habits offline** — Check off habits, add notes, or update schedules just like usual. Changes save automatically in the background.
3. **Merged everywhere** — Syncthing transfers files between your devices, and the app merges everyone's updates cleanly whenever you resume it.

Each device writes only to its own folder (`devices/<device-id>/habits.md` plus one `entries-<YYYY>.md` per active year), so two devices never overwrite the same file.

<details>
<summary><b>See an example of the generated Markdown files</b></summary>

<br />

```text
Syncthing/uhabits/
└── devices/
    ├── pixel-9/
    │   ├── habits.md
    │   └── entries-2026.md
    └── tablet/
        ├── habits.md
        └── entries-2026.md
```

```markdown
---
format: uhabits-markdown-sync
kind: entries
version: 1
device_id: pixel-9
year: 2026
---

# Habit Entries — 2026 (pixel-9)

| Date | Habit UUID | Habit | Value | Notes | Updated At |
| --- | --- | --- | --- | --- | --- |
| 2026-04-12 | 9a8b7c6d... | Meditate | YES_MANUAL | 15 min morning session | 1775980800000 |
| 2026-04-12 | 3f2e1d0c... | Read books | 50000 | Chapter 4 | 1775981100000 |
```

</details>

---

## Highlights

- **Zero Syncthing conflicts** — Each device writes only to its own folder and merges changes from all devices using latest-change-wins with safe deletion tracking; even external `.sync-conflict-*.md` files merge cleanly.
- **Tiny file footprint** — Keeps just `1 + active years` files per device (`habits.md` and yearly `entries-<YYYY>.md` files), so historical years are never rewritten and sync stays fast.
- **Readable in Obsidian & any editor** — Clean Markdown with frontmatter and tables lets you browse, search, or back up your habit history alongside your personal notes.
- **Full Loop experience intact** — Habit strength scores, flexible schedules, reminders, home-screen widgets, dark mode, SQLite backups, and CSV exports all work exactly as before.
- **Offline-first & private** — No accounts, no cloud servers, and no ads. Your data stays on devices you control.

---

## Install & Setup

### 1. Get the app

Install the APK on your Android device (or build it directly from source below).

<details>
<summary><b>Build from source (Android Studio or command line)</b></summary>

<br />

Requires **JDK 17** and the **Android SDK** (see [docs/BUILD.md](docs/BUILD.md) for full environment details).

```bash
git clone https://github.com/kenmiltonpanedatamog/uhabits-sync.git
cd uhabits-sync
./gradlew :uhabits-android:assembleDebug
```

The built APK will be in `uhabits-android/build/outputs/apk/debug/`.

</details>

### 2. Connect your Syncthing folder

1. Share a folder between your devices in **Syncthing** (for example, `Syncthing/uhabits`).
2. In **uhabits-sync**, open **Settings → Markdown sync folder (Syncthing)** and select that folder.
3. Repeat on your other devices — your habits and checkmarks will merge automatically.

---

## Sync & Data Options

Open **Settings** (top-right menu → **Settings**) to manage sync and backups.

| Option | What it does |
| --- | --- |
| **Markdown sync folder (Syncthing)** | Choose the shared folder on your device where Markdown sync files are stored. |
| **Sync Markdown now** | Immediately merge habit changes with your Syncthing folder on demand. |
| **Import data** | Import an existing Markdown sync file, SQLite backup (`.db`), or CSV archive. |
| **Export full backup / Export CSV** | Save a standard Loop SQLite backup or spreadsheet export anytime. |

<details>
<summary><b>More app screenshots (scores, history & home-screen widgets)</b></summary>

<br />

<p align="center">
  <a href="screenshots/2.png"><img src="screenshots/2.thumb.png" alt="Habit strength score" width="220" /></a>
  <a href="screenshots/3.png"><img src="screenshots/3.thumb.png" alt="Habit history and calendar" width="220" /></a>
  <a href="screenshots/6.png"><img src="screenshots/6.thumb.png" alt="Home screen widgets" width="220" /></a>
</p>

</details>

---

## Credits & License

**uhabits-sync** is built on **[Loop Habit Tracker](https://github.com/iSoron/uhabits)** by **Álinson Santos Xavier**. All credit for the original app, habit scoring algorithm, UI, and architecture goes to Álinson and the [Loop Habit Tracker contributors](https://github.com/iSoron/uhabits/graphs/contributors).

Licensed under the **GNU General Public License v3.0 (GPLv3)** — see [LICENSE.txt](LICENSE.txt) for details.

---

## For Developers: Architecture & Sync Internals

### Overview

Stock Loop Habit Tracker persists all data in a monolithic SQLite database (`uhabits.db`) and exports snapshots as `.db` files or zipped CSVs. Syncing a binary SQLite file over Syncthing causes unmergeable binary conflicts whenever two devices mutate state offline, while storing one file per repetition creates thousands of tiny files.

**uhabits-sync** keeps SQLite as a fast local runtime index (preserving widgets, reminders, scores, and existing queries) and introduces a **per-device sharded Markdown sync layer** as the cross-device source of truth:

```mermaid
flowchart LR
    UI["UI / Commands<br/>(CommandRunner)"] -->|onCommandFinished| CTRL["AndroidMarkdownSyncController"]
    CTRL -->|write local shard| MGR["MarkdownSyncManager"]
    MGR -->|encode/decode| CODEC["MarkdownSyncCodec"]
    MGR -->|read/write SAF| DIR["SyncDirectory<br/>(DocumentFile / UserFile)"]
    DIR <-->|file sync| ST["Syncthing Folder<br/>devices/&lt;device-id&gt;/*.md"]
    MGR -->|LWW CRDT merge| MERGER["MarkdownSyncMerger"]
    MERGER -->|apply remote state| DB["HabitList / SQLite Cache"]
```

### On-Disk Layout & Conflict Avoidance

Each installation generates a persistent `syncDeviceId` (stored in `Preferences`) and **only writes inside `devices/<device-id>/`**:

- `devices/<device-id>/habits.md` — YAML frontmatter + Markdown sections for every habit mutated by that device, including deletion tombstones (`deleted: true`).
- `devices/<device-id>/entries-<YYYY>.md` — Yearly GFM Markdown tables (`Date | Habit UUID | Habit | Value | Notes | Updated At`) for entries authored by that device.

Because no two devices ever write to the same path, Syncthing cannot produce `.sync-conflict` files during normal operation, and total file count stays bounded at `1 + active years` per device (historical year files are never rewritten during daily tracking).

### Merge Semantics (Strong Eventual Consistency)

`MarkdownSyncMerger` reads all `*.md` files across all non-hidden subdirectories of `devices/` (skipping Syncthing metadata like `.stversions/`, while still absorbing any manually induced `.sync-conflict-*.md` files) and performs a commutative, associative, idempotent **Last-Write-Wins (LWW)** merge:

- **Per-habit metadata & tombstones**: Keyed by `habit.uuid`. Higher `updatedAt` wins; exact millisecond ties are broken by a strict total order across `(deviceId, deleted, fields...)`. Deleted habits carry tombstones so stale offline edits never resurrect them.
- **Per-entry state**: Keyed by `(habitUuid, LocalDate)`. Untouched days are omitted; explicit unchecks write `UNKNOWN`/`NO` with a newer `updatedAt` so unchecking propagates across devices.
- **Zero echo-writes**: Applying merged remote changes updates `HabitList` directly without re-writing remote records into the local device's shard, preventing sync ping-pong.
- **Initial seeding**: When a folder is configured on an existing database, local habits and entries not yet present in the merged state (and not remotely tombstoned) are automatically seeded into the local shard.

### Key Files

| Module | File | Responsibility |
| --- | --- | --- |
| `uhabits-core` | `core/sync/MarkdownSyncModels.kt` | `SyncedHabitRecord`, `SyncedEntryRecord`, `DeviceShard`, `MergedSyncState`, `SyncResult` |
| `uhabits-core` | `core/sync/MarkdownSyncCodec.kt` | Zero-dependency KMP Markdown/frontmatter encoder & decoder with pipe/newline/backslash escaping |
| `uhabits-core` | `core/sync/MarkdownSyncMerger.kt` | Deterministic LWW CRDT merge engine with total-order tie-breaking |
| `uhabits-core` | `core/sync/SyncDirectory.kt` | Platform-agnostic directory interface + `UserFileSyncDirectory` |
| `uhabits-core` | `core/sync/MarkdownSyncManager.kt` | Command hooks, yearly shard updates, initial seeding, and bidirectional `sync()` |
| `uhabits-core` | `core/io/MarkdownHabitImporter.kt` | `AbstractImporter` implementation registered in `GenericImporter` |
| `uhabits-android` | `sync/DocumentFileSyncDirectory.kt` | Android SAF `DocumentFile` backend using in-place `"wt"` writes |
| `uhabits-android` | `sync/AndroidMarkdownSyncController.kt` | `CommandRunner.Listener` + mutex-guarded background sync on app resume & Settings |

### Running Tests & Lint Checks

```bash
# Core unit tests (including SQLite multi-device sync simulations) and ktlint
./gradlew :uhabits-core:jvmTest :uhabits-core:ktlintCheck

# Android ktlint check
./gradlew :uhabits-android:ktlintCheck

# Build debug APK (requires Android SDK 36)
./gradlew :uhabits-android:assembleDebug
```
