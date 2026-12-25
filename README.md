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
| 2026-04-12 | 9a8b7c6d... | Meditate | YES | 15 min morning session | 1775980800000 |
| 2026-04-12 | 3f2e1d0c... | Read books | 50 | Chapter 4 | 1775981100000 |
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
