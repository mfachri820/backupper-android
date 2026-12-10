# Backupper — Progress

| Phase | Status |
|---|---|
| 0 · Setup | ✅ CI green |
| 1 · Index and browse | ✅ CI green |
| 2 · Selection, Tray and Trash | ✅ CI green |
| 3 · Smart groups and triage | ✅ CI green |
| 4 · SSD backup | ✅ CI green (engine tests pass) |
| 5 · Jev | ✅ CI green |
| 6 · Polish | ✅ CI green (performance not yet measured on the phone) |

## Target setup

- **Phone:** Samsung, Android 16 (One UI 8). Exact model: _to fill in_.
- **SSD:** exFAT. Model: _to fill in_.
- **Jev:** user has an API key (goes into the app's Settings in Phase 5, never into the repo).
- **Builds:** GitHub Actions only (no Android SDK on the dev PC).

## Decisions and deviations from the brief

| Date | Decision | Why |
|---|---|---|
| 2026-12-02 | AGP 9.5.3 with **built-in Kotlin** (no `kotlin-android` plugin), KSP only | AGP 9 makes built-in Kotlin the default and rejects `kotlin-android`/`kapt`. |
| 2026-12-02 | Kotlin **2.4.21**, not 2.5.0 | 2.5.0 is days old; Hilt 2.60.1 / KSP 2.3.14 compatibility not proven. Re-evaluate later. |
| 2026-12-02 | `compileSdk`/`targetSdk` **37** (Android 17) | Latest stable API level, and the maximum AGP 9.5 supports. |
| 2026-12-02 | Navigation Compose 2.10 with type-safe routes | As the brief asks. Navigation 3 (1.2.x) is stable too; switching isn't worth it now. |
| 2026-12-02 | No Gradle wrapper yet; CI installs Gradle 9.9.3 | Generating the wrapper needs a local Gradle/SDK. Add it when local builds are set up. |
| 2026-12-02 | Shared debug signing key via the `DEBUG_KEYSTORE_BASE64` CI secret | Without it every CI build has a new key, so updates would need an uninstall, which wipes app data. |
| 2026-12-02 | Sizes use SI units (1 GB = 10⁹ bytes) | Matches Android Settings, which Phase 1 must agree with. |
| 2026-12-02 | User asked to build all phases in one go (no stop after each phase) | Overrides PROMPT.md §0.2 / §11 "stop and wait". Each phase still ends with green CI + commit. |
| 2026-12-02 | `compileSdk` 37.2 (minor API level) | Compose 1.13 requires compiling against API 37.1+. |
| 2026-12-02 | CI errors are re-published as annotations | Raw job logs need sign-in; annotations are public, so failures can be read without the user's token. |
| 2026-12-02 | Phase 1 indexes the primary shared storage only | External SSDs are handled by the backup engine (Phase 4); SD cards can be added later. |
| 2026-12-02 | Hashes use SHA-256 (platform MessageDigest) | No extra dependency; hardware-accelerated on ARMv8. xxHash would need a library. |
| 2026-12-02 | Triage "↑ SSD" stages **Move to SSD** | Triage is about freeing space; Move only runs after a hash-verified copy (Phase 4). |
| 2026-12-02 | Decide-later inbox = Tray items marked Later + unreviewed UNSURE files | No separate table; the Tray already persists "Later" decisions. |
| 2026-12-02 | Manifest lives in Room during a run and is exported to `/Backupper/.backupper/manifest.db` after it | SQLite can't open SAF documents; exporting a finished file works for both the fast path and SAF, and the phone copy is the checkpoint. |
| 2026-12-02 | Background drive connection → notification with "Back up now" that opens the app | Android 12+ blocks starting foreground services from the background; a notification tap is allowed. |
| 2026-12-02 | FAT32 detected from /proc/mounts (vfat → 4 GiB limit) | No public API exposes the filesystem type; unknown filesystems get no limit and a write error is reported per file. |
| 2026-12-02 | Plans (keep recent N days, custom folders) and drive browse/restore deferred to Phase 6 | As the brief's phase table says; Phase 4 has one plan: chosen source folders, Copy mode. |
| 2026-12-02 | Jev API checked against docs.typesafe.ai: `instructions` optional, `noul` has no confidence, responses add `usage`; score range is 0…(levels−1) | Score normalised by the `legend` size; everything else matches the brief. |
| 2026-12-02 | Jev file names are **off** by default | Privacy first (brief 6.4); turn on in Settings › Importance engine. |
| 2026-12-02 | Jev runs only in a WorkManager job; rules run during every scan | A scan must never wait for the network; cached Jev answers survive rescans while the file is unchanged. |
| 2026-12-02 | Learning = folder + kind patterns: ≥3 decisions on junk/unsure suggestions with ≥80 % kept | Simple, visible in Settings, resettable (brief 6.5). |
| 2026-12-02 | One editable backup plan (sources + Copy / Move-older-than-N-days) instead of several saved profiles | Covers the brief's example ("move camera files older than 30 days") with less UI; more profiles can be added later. |
| 2026-12-02 | Similar photos: dHash on a 128 px raster, Hamming ≤ 6, within 10 min; blurry = Laplacian variance < 60 or mean luminance < 28 | Thresholds are first guesses; tune them on your photos. |
| 2026-12-02 | Restore runs in the app (not a background worker) | Restores are user-driven and usually small; it uses the same .part + hash + verify rules. |
| 2026-12-02 | Widget/tile open the app, which starts the backup | Android doesn't allow starting a foreground backup service from a widget or tile in the background. |
| 2026-12-02 | Empty folders are still not a cleanup group | Needs a directory pass; left out to keep scans fast. | Empty folders need a directory pass; similar photos are scheduled for Phase 6 in the brief. |

Library versions (checked 2026-12-02): see `gradle/libs.versions.toml`.

## Phase 0 · Setup

**Done**
- Gradle Kotlin DSL + version catalog; Hilt, Room (KSP, schema export), Compose Material 3 with dynamic color (light/dark, teal fallback on Android 11).
- Single activity, edge-to-edge, Navigation Compose shell: bottom bar (Home, Browse, Backup, Settings) and placeholder screens for Onboarding, Triage, Viewer, Tray, Trash.
- Room `files` table with the full schema from brief §4; Home reads the index count/size through a repository and a Hilt ViewModel (proves DI + Room wiring).
- `ByteFormat` (human-readable SI sizes) and `FileKind` (extension/MIME → kind) with unit tests.
- StrictMode in debug builds. All UI text in `strings.xml`. Adaptive launcher icon.
- README (CI APK download, sideloading, signing), CLAUDE.md, `.gitignore`, GitHub Actions workflow.

CI: green (Actions run #3).

### Phone test checklist (Phase 0)

- [ ] Download `backupper-debug-<n>` from the Actions run, install it; the **Backupper** icon (white drive with an arrow on teal) appears.
- [ ] App opens to Home: "0 files indexed · 0 B", a disabled **Back up now** button, "Free up space" placeholder.
- [ ] Colors follow your wallpaper (dynamic color); switching dark mode on/off recolors the app.
- [ ] Bottom bar switches between Home, Browse, Backup, Settings; the selected tab is highlighted.
- [ ] Each "Preview other screens" button opens its screen; the back arrow and the system back gesture both return to Home.
- [ ] Rotate the phone and come back: no crash, the current tab is kept.
- [ ] Install a second CI build over the first (after the keystore secret is set): it updates without "App not installed".

## Phase 1 · Index and browse

**Done:** All files access gate (re-checked on resume), incremental scanner (MediaStore metadata + NIO walk, skips
Android/data, Android/obb and the trash folder, removes vanished files), MediaStore observer, storage overview
(StorageStatsManager, per-kind breakdown, "Apps, system and other"), Browse (folders/kinds tabs, search),
folder and kind screens with list/grid and sorting, Coil thumbnails incl. video frames.

### Phone test checklist (Phase 1)
- [ ] First launch shows "Backupper needs access to your files"; the button opens the system toggle; returning unlocks the app.
- [ ] Turning the permission off in Settings and coming back shows the gate again (no crash).
- [ ] Home: "X used of Y" matches Settings › Battery and device care › Storage within a few percent.
- [ ] Indexing progress appears, then "Index up to date · N files". Note how long the first scan took: ______
- [ ] Re-open the app: the rescan finishes in a few seconds.
- [ ] Browse › Folders: DCIM, Download, … with sizes; open folders; thumbnails for photos and videos.
- [ ] Browse › Kinds: each kind opens; images/videos default to a grid; sort and list/grid toggles work.
- [ ] Search finds files by part of their name.
- [ ] Take a photo, come back: it appears within a few seconds.

## Phase 2 · Selection, Tray and Trash

**Done:** long-press selection with drag range + edge auto-scroll, tap toggle, hold-to-peek, month headers select
groups, select all / invert / select by rule (size, age, kind, extension; locked never selected), Tray in Room with
Delete / Copy / Move / Later, global Tray bar, Tray review (change, remove, clear group), Apply → Trash by rename
with Undo snackbar (10 s), permanent delete behind a second confirmation, Trash screen (restore, delete, empty,
retention), daily purge worker, lock/unlock.

### Phone test checklist (Phase 2)
- [ ] In a big folder, long-press a photo and drag down: a range selects; near the bottom edge the grid auto-scrolls.
- [ ] In selection mode, press and hold a photo without moving: a large peek appears and closes on release.
- [ ] Tap a month header: the whole month toggles. The counter shows "N selected · size".
- [ ] Select by rule "larger than 50 MB": only big files are selected.
- [ ] Select ~500 files in a few seconds → Delete → the Tray bar shows "500 items · X to free".
- [ ] Tray › Apply › Move to Trash: files disappear from Gallery; Undo in the snackbar brings them back.
- [ ] Trash shows the size prominently; Restore puts a file back in its folder; Empty now frees space.
- [ ] Lock a file (details › Lock): it can't be staged for Delete and rules skip it.

## Phase 3 · Smart groups and triage

**Done:** duplicates (size → 64 KB head+tail hash → full SHA-256, cached), rule-based importance classifier with
reasons and safety overrides, Home "Free up space" cards sorted by size (duplicates, large, biggest videos, old
screenshots, old downloads, APKs, messenger received/sent, empty/temp, likely junk) with Review and Triage,
Decide-later inbox, swipe triage (← Delete, → Keep, ↑ SSD, ↓ Later, remappable; buttons; unlimited undo; duplicate
group cards with keeper picking; summary with Apply now / Leave in Tray), viewer with swipe between files and
Keep/Delete/Later/SSD, "Open with", settings for thresholds, keeper rule, keywords and gestures.

### Phone test checklist (Phase 3)
- [ ] After the scan, Home lists cleanup cards sorted by size, each with a sensible count and size.
- [ ] Old screenshots › Triage: swipe left/right/up/down; the header counts "23 / 140 · X marked to free".
- [ ] Undo several times: cards come back in order and the Tray shrinks accordingly.
- [ ] Finish a stack: the summary offers Apply now / Leave in Tray.
- [ ] Exact duplicates › Triage: a group card preselects the camera copy as keeper; tap copies to change.
- [ ] Each card shows a label (Likely important / Unsure / Likely junk) with reasons that make sense.
- [ ] Decide later card on Home shows files you swiped down plus "Unsure" files.
- [ ] Tap a photo outside selection mode: the viewer opens; swipe between photos; Keep/Delete/Later/SSD work.
- [ ] Settings › Triage gestures: swap left/right; triage follows the new mapping.

## Phase 4 · SSD backup

**Done:** `BackupTarget` abstraction with a java.io fast path and a SAF fallback, guarded so nothing outside
`/Backupper/` can be written or deleted; pairing (SAF grant on the volume root, `drive.json` with a drive ID,
volume UUID); multiple drives; incremental engine (manifest diff, `.part` + SHA-256 while reading + fsync +
rename, keep-both collisions, verification, FAT name sanitising, FAT32 size limit, free-space check, resume,
leftover `.part` cleanup, reader/writer pipeline); Move mode removes phone copies only after a full-hash check
(delete, or Trash if chosen); manifest mirrored in Room and exported to the drive; WorkManager dataSync
foreground worker with progress, MB/s, ETA, Pause/Cancel; reports and history; "Back up now" notification
when a paired drive is plugged in; Send-to-SSD from the Tray; "Backed up ✓" badges; "Already backed up"
group; backup status feeds the importance rules.

Engine tests (JVM, against a temp folder): copy + manifest, incremental, keep-both, adopt identical, Move
removes only verified, corrupted copy blocks Move, unplug mid-file → interrupted → resume, FAT32 limit,
full disk, name sanitising, guard outside /Backupper/.

### Phone test checklist (Phase 4) — use test files first!
- [ ] Plug in the SSD: Backup tab shows "New drive detected: … Use as backup drive?". Pair it (choose the drive's top folder).
- [ ] The drive now has `/Backupper/.backupper/drive.json`.
- [ ] "Back up now · N new files · X GB · ~M min" starts a backup; the notification shows progress, MB/s, ETA.
- [ ] A 20 GB first backup completes; the report shows copied/verified/failed and average speed.
- [ ] Run again: "Everything is backed up" (or only the new files).
- [ ] Unplug mid-copy: "Backup paused · reconnect the drive to resume"; reconnect and back up again: it finishes; no `.part` files remain.
- [ ] Photos show the "Backed up ✓" badge; Home shows an "Already backed up" group.
- [ ] Tray: stage a few **test** files as Move to SSD, "Send to …": they appear on the drive and disappear from the phone.
- [ ] Close the app, unplug and replug the drive: a "… connected · Back up now" notification appears; its action starts the backup.
- [ ] After a backup: "Open storage settings to eject" opens Settings.

## Phase 5 · Jev

**Done:** request builder and answer mapping checked against the official API (score normalised by the legend,
JUNK/KEEP/UNSURE thresholds editable, reasons written by our code, safety overrides last); OkHttp client with
configurable base URL and model, Bearer auth, exponential backoff on 429/529/5xx, no retry on 4xx; key stored
only as Android Keystore AES-GCM ciphertext; opt-in with a plain-language explanation; "Send file names" toggle
(names truncated to 120 chars and stripped of control characters); background classification (WorkManager,
Wi-Fi/charging constraints, 4 requests at a time, progress "Classified N / M"); only uncertain files are sent;
"Ask Jev" on any group; turning Jev off drops Jev verdicts and rescans with the rules; decision log with
learned keep-patterns, "Suggestions matched your choice X%" and reset; optional weekly Decide-later reminder.

Tests: request bucketing and privacy, name truncation, score normalisation, label thresholds, safety overrides,
missing answers, MockWebServer (Bearer header, 429 retry, 401 not retried).

### Phone test checklist (Phase 5)
- [ ] Settings › Importance engine › Use Jev: the explanation appears; turn it on and save your API key.
- [ ] "Classify now" shows "Classified N / M"; afterwards some cards show "Jev: likely …" and "Jev: N% safe to delete".
- [ ] Uncertain files land in Decide later.
- [ ] Turn Jev off: Jev reasons disappear after the rescan; rule suggestions still work.
- [ ] Keep 3+ screenshots from the same folder that were suggested as junk: Settings shows the learned pattern; they stop being suggested. "Forget what was learned" undoes it.
- [ ] With "Send file names" off, nothing about the name is sent (verify by reading the request list if you use a proxy — optional).

## Phase 6 · Polish

**Done:** similar/burst photo groups (perceptual hash + time window, best shot preselected in triage group cards),
blurry/dark photo group, backup plan with "move files older than N days" (keep recent on the phone; Move only after
full-hash verification), browse the backup drive and restore files/folders (verified, never overwriting), offline
search of the manifest in Browse ("On your drive: … backed up …"), home-screen widget and Quick Settings tile for
Back up now, local rolling log with export (no Jev key, full paths only in debug builds).

**Also added after Phase 6:** empty-folders cleanup (confirmed, re-checked, standard/Android/hidden folders never
offered), "select extra shots" for similar photos, instrumented tests (incremental rescans, Trash move/restore,
restore never overwrites, locked files never trashed, Room migrations 1→7 with Tray/Trash data), lint in CI,
the instrumented-test APK as a CI artifact, and the Room schemas for versions 1–7 committed in `app/schemas`.

**Performance targets (brief §4): not measured.** They need your phone: first index of 50,000 files < 60 s,
rescan < 5 s, smooth scrolling of 10,000 thumbnails, selecting 5,000 items instantly. Please time them (checklist below)
and I'll profile whatever misses.

### Phone test checklist (Phase 6)
- [ ] After the scan, "Similar photos" groups bursts; triage shows one card per burst with the sharpest preselected.
- [ ] "Blurry or dark photos" contains photos that really are blurry/dark (tell me about false positives).
- [ ] Backup › Plan › "Move older than 30 days": the next backup frees space and keeps the last 30 days on the phone.
- [ ] Backup › Browse drive: open folders, restore a file you deleted; it comes back in its original folder.
- [ ] Unplug the drive, search Browse for a backed-up file name: "On your drive: … backed up …" appears.
- [ ] Add the widget and the Quick Settings tile; each opens the app and starts Back up now with the drive plugged in.
- [ ] Settings › Export log shares a text file.
- [ ] Performance: first scan time ____, rescan time ____, scrolling 10k thumbnails smooth? ____, select-all of 5,000 instant? ____

## Status: all phases built (2026-12-03)

Every phase builds in CI with unit tests and lint green. What remains needs your phone:
1. Add the `DEBUG_KEYSTORE_BASE64` secret (README) so updates install over each other.
2. Work through the phone checklists above (test files first for Move mode and Empty Trash).
3. Optionally run the instrumented tests on the phone (README › Running the on-device tests).
4. Report the performance numbers and anything that misbehaves.

## After release · Triage preview fix and Explore tab (2026-12-10)

**Triage preview fix:** after Keep/SSD/Delete/Later (button or swipe), the card could keep showing the previous
file's preview (a video's player was created once and never switched files). Cards are now keyed by position, so
each file gets its own preview, and the card behind slides forward with its preview already loaded.
`FilePreview` is also keyed by file, so a reused slot elsewhere never shows a stale preview.

**Explore tab** (new bottom tab, for looking back, not cleanup): every photo (and optionally video) from every
folder in one gallery. Sort: newest, oldest, name A–Z / Z–A, largest, by folder; headings per month / letter /
folder. Folder chips filter to one folder. "On this day" row shows photos from today's date in earlier years.
Tapping opens the viewer in the same order, **without** Keep/Delete/SSD buttons. Hidden folders are left out.
Read-only: no Room schema change.

Decision: dates are the file's modified time (what the index stores). A camera "date taken" (EXIF / MediaStore
DATE_TAKEN) would need a Room v8 migration; worth it if copied photos show wrong dates.

Tests: `ExploreTest` (each sort, folder filter, month/letter sections, folder counts, on-this-day, query encoding),
FileSource round-trip for Explore.

### Phone test checklist
- [ ] Triage any group with photos and videos; press Keep, SSD, Later, Delete: the preview changes to the next file every time (no need to go back).
- [ ] Same with swipes; undo shows the right file again.
- [ ] Explore tab: photos from all folders appear, grouped by month, newest first.
- [ ] Sort menu: each order works; "By folder" shows folder headings; "Include videos" off hides videos.
- [ ] Tap a folder chip: only that folder's photos; "All folders" returns.
- [ ] Tap a photo: the viewer opens with no Keep/Delete buttons and swipes in the same order as the grid.
- [ ] Switch tabs and come back: sort, folder and scroll position are kept.
- [ ] If you have photos from this date in earlier years, "On this day" shows them with "N years ago".

## After release · Work on a drive: clean an SSD too (2026-12-10)

**Your decisions:** cleaning on an SSD uses that SSD's own Trash, and `/Backupper/` (the backup copies) is
protected; the drive is picked with a switcher on Home/Browse/Explore; backups are unchanged (always phone → SSD).
CLAUDE.md's non-negotiable is amended accordingly (PROMPT.md §9 left as written, with the amendment noted there).

**Done:**
- "Working on: Phone ▾" switcher (Home, Browse, Explore) listing the phone and every mounted, readable drive; the choice
  is remembered and falls back to the phone while the drive is unplugged.
- Mounted drives register their root under their volume UUID (`Volumes`), so thumbnails, viewer, Trash and restore
  work for their files. The index already had a `volumeId` column: **no Room schema change**.
- The scanner scans one volume at a time (queued per volume). Choosing a drive indexes it (incrementally after
  the first time); resuming the app rescans the phone and the chosen drive. On a drive: no MediaStore pass (kind from
  the extension), and `/Backupper/`, `System Volume Information`, `$RECYCLE.BIN`, `.Trashes`, `LOST.DIR`, etc. are
  never entered.
- Home (storage card shows the drive's space), Browse, Explore, search, kinds, every cleanup group and Decide-later
  follow the chosen volume. Duplicates are found **within one volume only** (a phone file and its SSD copy are not
  duplicates). Importance rules and Jev stay phone-only, so on a drive "Likely junk" and Decide-later are empty.
- Deletes on a drive go to `<drive>/.backupper-trash/` (restorable; purged only while the drive is plugged in).
- Guards: `Volumes.isProtected` refuses anything in a drive's `/Backupper/` in Trash, permanent delete, Apply and
  empty-folder removal; "Send to SSD" is refused for files already on a drive (Tray, triage, viewer, backup engine).
- "Open with" works for drive files (FileProvider `drives` root).

Tests: FolderPaths drive rules (unit); instrumented: drive scan skips `/Backupper/` and system folders, drive files use
the drive's Trash and backup copies are refused, duplicates only within one volume.

### Phone test checklist (use a test SSD or test folders first!)
- [ ] Plug in the SSD: Home shows "Working on: Phone ▾". Choose the SSD: Home shows its space and a note; a scan runs.
- [ ] Browse and Explore show the SSD's folders/photos; the `Backupper` folder does not appear.
- [ ] Duplicates / Large files / Big videos on the SSD list only SSD files.
- [ ] Delete a test file on the SSD, Apply: it disappears; Trash restores it to its folder on the SSD.
- [ ] Triage on the SSD: the "SSD" button is disabled and swiping that way springs back.
- [ ] Unplug the SSD: the app falls back to the phone; plug it back: it returns to the SSD.
- [ ] Back up now still backs up the phone while the SSD is the chosen drive.

## After release · Redesign, bigger Explore, date ranges, zoom, update-safe releases (2026-12-10)

**Done:**
- Redesign ("Clean & bold"): teal + amber palette, rounder shapes, bolder type; new Home (storage ring, tiles,
  group cards) and triage look (position pill, decision stamps, round buttons). Released as v0.2.0.
- Explore: photo size **Small / Medium / Large (default) / Feed** (one photo per row at its natural shape), switch
  with the top-bar button, the options sheet, or by pinching the grid. Options sheet: size, sort, include videos,
  show dates. Choices are remembered (DataStore `explore_prefs`). Bigger "On this day" cards.
- Explore **date range**: "Any date" chip opens a range picker (e.g. 1–6 January); both days inclusive, in local
  time; the chip clears it. Kept across rotation; "On this day" hides while a range is set.
- Viewer: photos **zoom** — pinch (up to 5×) or double-tap (2.5× at the tap point, again to reset); drag pans while
  zoomed; at 1× swiping still changes photo. Viewer photos decode up to 2560 px so zoom stays sharp.
- Releases: versionCode/versionName come from the tag (vX.Y.Z → X·10000+Y·100+Z), and the release workflow
  **fails without `DEBUG_KEYSTORE_BASE64`**, so every release is signed with the same key and installs over the
  previous one (data kept). v0.1.0/v0.2.0 were signed with throwaway keys: one last uninstall is needed.

Tests: Explore prefs encoding, pinch steps, date range 1–6 Jan inclusive, query round-trips.

### Phone test checklist
- [ ] Explore opens in Large; the layout button and pinching cycle Small → Medium → Large → Feed; restart keeps it.
- [ ] Options: sort, videos and dates switches apply immediately.
- [ ] Pick 1–6 January: only photos from those days show (including late on the 6th); clear with the X.
- [ ] Open a photo: pinch and double-tap zoom; drag while zoomed; at 1× swipe to the next photo.
- [ ] Install v0.3.0 over itself later (v0.3.1+): the app updates without losing data.
