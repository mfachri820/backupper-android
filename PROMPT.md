# Backupper — Build Brief for Claude

> **For the human:** commit this file to the repo root, open the repo with Claude Code, and say:
> *"Read PROMPT.md and start with Phase 0."*
> Everything below is written to Claude.

---

## 0. Your role and how to work

You are building **Backupper**, a native Android storage manager, from an empty repository. I'm the only user for now and will sideload the APK onto my own phone, but keep the code clean enough to publish later.

How I want you to work:

1. **Before writing any code, ask me:** my phone model and Android version, my SSD model and its filesystem (exFAT is recommended), and whether I already have a TypeSafe (Jev) API key.
2. **Work in the phases in section 11.** At the end of each phase the project must build, all tests must pass, and you must commit. Then update `PROGRESS.md`, give me a short checklist of what to test on my real phone, and stop and wait for me.
3. **These priorities decide every conflict, in this order:**
   1. Never lose my data.
   2. Make selecting and deciding as fast and convenient as possible.
   3. Make backups reliable.
   4. Make it look good.
4. **Check facts before relying on them.** Look up the latest stable versions of every library and the current Android API and background-execution rules. If something in this brief turns out to be wrong or outdated, tell me and propose an alternative instead of silently working around it.
5. Ask me before adding any large dependency or changing the scope.

---

## 1. Product vision

Phone storage fills up, and today's tools make cleaning it tedious:

- **Google Files** suggests cleanups, but the groups are coarse and I can't park a decision for later.
- **Samsung My Files** makes moving files to a USB SSD painful. I have to browse to the destination folder every time, there's no "only copy what's new", there's no check that the copy succeeded, and selecting many files is slow.

Backupper has three pillars:

1. **The best selection experience on Android.** Deciding what to delete should feel like sorting a stack of cards, not operating a file tree. It should take as few taps as possible, always show how much space I'll free, and always be undoable.
2. **AI-assisted importance with "decide later".** The app uses Jev (TypeSafe AI's decision model) plus local rules to label files as *likely junk*, *unsure* or *likely important*. It only ever **suggests**. Anything uncertain goes into a "Decide later" inbox that I clear when I have time.
3. **One-tap backup to my external SSD.** I pair the drive once, and after that there's a single big button. Backups are incremental and verified, can be resumed, and can optionally *move* files off the phone to free space.

**Non-goals:** cloud backup, root features, clearing other apps' caches, wireless transfer, and iOS.

---

## 2. Tech stack and constraints

- **Language and UI:** Kotlin, Jetpack Compose, Material 3 (dynamic color, light and dark themes), single activity, Navigation Compose.
- **Architecture:** MVVM with unidirectional data flow (`StateFlow` UI state, one-off events). Use a repository layer over Room and the filesystem.
- **Libraries:** Hilt, Room, DataStore, WorkManager, Kotlin Coroutines and Flow, kotlinx.serialization, OkHttp (or Ktor client), Coil 3 with video-frame support for thumbnails.
- **SDK:** `minSdk 30` (Android 11, which is when "All files access" exists). `compileSdk` and `targetSdk` should be the latest stable versions.
- **Build:** Gradle Kotlin DSL with a version catalog (`libs.versions.toml`).
- **Package:** `io.github.mfachri820.backupper`
- **Structure:** a single `:app` module with clear packages (`data/`, `domain/`, `ui/`, `backup/`, `importance/`, `storage/`). Only split into modules if build times demand it.
- **Strings:** all UI text goes in `strings.xml` so it can be translated later.
- **Play Store:** keep the app compatible with Play policy. A file manager is an accepted use of All files access.

---

## 3. Permissions and storage access

- **All files access (`MANAGE_EXTERNAL_STORAGE`):**
  - The onboarding screen explains why the app needs it, then deep-links to `Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION` with the `package:` URI.
  - Check `Environment.isExternalStorageManager()` again on every resume.
  - If the permission is missing, show a clear blocking state, not a crash.
- **Notifications:** `POST_NOTIFICATIONS` on API 33 and above, for backup progress.
- **External SSD access:**
  - **Grant:** use the Storage Access Framework (SAF) to get a persistent tree-URI grant on the drive's root, using `StorageVolume.createOpenDocumentTreeIntent()` and `takePersistableUriPermission`.
  - **Remembering the drive:** remember it by volume UUID, and also by a marker file written on the drive (see 7.1).
  - **Fast path:** if `StorageVolume.directory` is readable and writable with All files access, use `java.io`/NIO with `FileChannel`, which is much faster.
  - **Fallback:** otherwise fall back to `DocumentsContract` with explicit projections. Never call `DocumentFile.listFiles()` in hot loops, because it is extremely slow.
  - **Detecting plug/unplug:** use `StorageManager.registerStorageVolumeCallback` while the app is running, and refresh on resume.
- **Always skip** `Android/data`, `Android/obb` and the app's own trash folders.

---

## 4. File index (the foundation)

- **Room table `files`:**
  - **Identity:** `id`, `volumeId`, `relativePath`, `name`, `extension`, `mimeType`, `kind` (image, video, audio, document, archive, apk, other)
  - **Size and dates:** `sizeBytes`, `modifiedAt`
  - **Media info:** `width`, `height`, `durationMs` (from MediaStore when available)
  - **Hashes:** `partialHash`, `fullHash`, `perceptualHash`
  - **Flags:** `isHidden`, `isLocked` (protected by me)
  - **Bookkeeping:** `firstSeenAt`, `lastSeenScanId`
- **Scanning:**
  - Read media from MediaStore first (it's fast).
  - Then walk the filesystem for everything else, on `Dispatchers.IO`, with visible progress.
  - Scans are incremental: skip a file whose path, size and modification time haven't changed, and remove rows for files that have vanished.
  - Rescan incrementally every time the app opens.
  - Use a MediaStore `ContentObserver` to catch live changes.
- **Duplicates:**
  1. Group files by size.
  2. Within each group, compare a partial hash (first 64 KB plus last 64 KB).
  3. Compute the full hash (xxHash64 or SHA-256) only for files that are still candidates.
  4. Cache every hash.
- **Storage overview:** show total, used and free space (from `StorageStatsManager` / `StatFs`), broken down by kind.
- **Performance targets** (mid-range phone):
  - First index of 50,000 files in under 60 seconds.
  - Incremental rescan in under 5 seconds.
  - Smooth 60 fps scrolling through 10,000 thumbnails.
  - Selecting 5,000 items feels instant.

---

## 5. Selection and triage (the heart of the app)

### 5.1 The Tray (staged decisions)

- The Tray is a global selection basket that **persists across screens and app restarts** (it's stored in Room).
- Every item in the Tray carries an intended action:
  - 🗑 **Delete**
  - 💾 **Copy to SSD**
  - 📦 **Move to SSD** (copy, verify, then remove from the phone)
  - ⏳ **Decide later**
- A bottom bar is always visible when the Tray isn't empty, e.g. **"38 items · 4.2 GB to free · Review"**.
- **Review sheet:**
  - Items are grouped by action and shown with thumbnails.
  - I can change an item's action, remove it, or clear a whole group.
  - Totals are shown per action.
- **Nothing destructive happens until I press Apply.** Every flow in the app adds decisions to the Tray, and Apply carries them out in one go.

### 5.2 Fast multi-select in grids and lists

- **Entering selection:**
  - Long-press enters selection mode.
  - Dragging then selects a range, like Google Photos, with auto-scroll near the edges.
- **In selection mode:**
  - Tap toggles an item.
  - Press and hold without moving opens a full-screen **peek** that closes on release, so I can check a file without losing my selection.
- **Group headers:** tapping a date, folder or group header selects or deselects the whole group.
- **Toolbar:** Select all, Invert, and **Select by rule…**
  - **Rules:** larger than X, older than Y, kind or extension, inside folder, already backed up to SSD, or Jev label equals junk.
  - **Duplicate rules:** keep the newest, the oldest, the highest resolution, or the copy in `DCIM/Camera` over messenger folders.
  - Locked items are never selected by a delete rule.
- **Live counter:** "212 selected · 3.8 GB".
- **Viewer** (opened with a normal tap outside selection mode):
  - Swipe between files.
  - A bottom action row (**Keep / Delete / Later / SSD**) lets me triage from the viewer too.

### 5.3 Triage mode (swipe cards)

- **Where it opens:** a full-screen card stack, available from any set of files: a smart group, a folder, search results or the Decide-later inbox.
- **Gestures** (remappable in settings), each with an equivalent on-screen button for one-handed use:
  - **← Delete**
  - **→ Keep**
  - **↑ Send to SSD**
  - **↓ Decide later**
- **Each card shows:**
  - A large preview: image, muted autoplaying video, first page of a PDF, or an icon and name for other files.
  - Name, size, date and folder.
  - The importance label and its **reasons** (section 6).
  - A "Backed up ✓" badge and a duplicate count.
- **Similar or burst photos** appear as one group card. I pick the keeper(s) and the rest are marked Delete.
- **Undo** is unlimited for the whole session.
- **Header:** "23 / 140 · 1.8 GB marked to free".
- **Keep** marks the file as reviewed, so it stops appearing in cleanup suggestions until it changes.
- At the end, a summary screen offers **Apply now** or **Leave in Tray**.

### 5.4 Smart groups (the home screen's "Free up space" section)

These are cards sorted by how much space they would free. Each shows a count and a size, plus two buttons: **Review** (opens a grid) and **Triage** (opens the cards).

- Large files (over 100 MB by default; configurable)
- Exact duplicates
- Similar photos: perceptual hash (dHash or pHash) on thumbnails, compared by Hamming distance, within a short time window
- Screenshots older than 30 days
- Downloads older than 90 days
- APK installers
- Messenger media (WhatsApp, Telegram), with "Sent" folders and forwarded media separated out
- Biggest videos
- Empty folders, zero-byte files and temp files
- **Already backed up to SSD, so safe to free** (uses the backup manifest)
- Likely junk (from the importance engine)
- Decide later inbox (shows a badge with count and size)
- Blurry or dark photos (Laplacian variance and mean luminance; Phase 6)

### 5.5 Deletion safety

- **Apply** shows a confirmation sheet with the item count, the total size, and the items grouped.
- **Default destination is the app's Trash:**
  - Each volume gets a hidden `.backupper-trash/` folder containing a `.nomedia` file.
  - Files are moved there by rename, which is instant on the same volume.
  - The original path is stored in Room so files can be restored.
- **Trash screen:**
  - Restore or empty.
  - Automatic purge after 30 days (configurable), run by a periodic WorkManager job.
  - Show the Trash size prominently ("Trash holds 3.1 GB · Empty now"), because space isn't actually freed until the Trash is emptied.
- **Delete permanently** is available, behind a stronger confirmation.
- **After any move or delete**, call `MediaScannerConnection.scanFile` on both the old and new paths so gallery apps update.
- An **Undo** snackbar appears for about 10 seconds after Apply.
- **Locked** files and folders are never suggested and are excluded from delete rules.

---

## 6. Importance engine: Jev and "Decide later"

### 6.1 What Jev is

Jev is TypeSafe AI's "System One" decision model.

- **What it returns:** typed answers, not prose. Each answer is a `choice`, a `score` or a `noul` (TypeSafe's name for a yes/no probability), with probabilities attached.
- **What it can't do:** explain its answers in words, or process images or file contents. It only reads text and JSON.
- **Known weaknesses:** arithmetic, date comparison, and long or irrelevant context.

**Before you code this, check TypeSafe's official API reference.** Treat the shapes below as a starting point taken from public write-ups, not as ground truth.

- **Endpoint:** `POST https://api.typesafe.ai/v1/systemone` with an `Authorization: Bearer <key>` header.
- **Base URL:** make it configurable, because Jev is also offered through gateways such as Vercel AI Gateway, Cloudflare and AI/ML API.
- **Model:** `jev-latest`
- **Request body:** `{ model, state, questions }`
  - `state` is a string, a JSON object or an array of strings.
  - `questions` maps question names that you choose to `{ type, instructions, criteria }`.
    - **`choice`:** `criteria` maps each option name to a description.
    - **`score`:** `criteria` is an ordered array of 2 to 10 level descriptions, from low to high.
    - **`noul`:** `criteria` is optional and has the form `{ "true": "...", "false": "..." }`.
- **Response body:** `{ model, answers }`, with one answer per question name.
  - **`choice` answers:** `choice`, `confidence`, `probabilities`
  - **`score` answers:** a fractional `score`, plus `confidence`, `legend`, `probabilities`
  - **`noul` answers:** `noul`, a probability from 0 to 1 with no separate confidence field

### 6.2 Design

```kotlin
interface ImportanceClassifier {
    suspend fun classify(file: IndexedFile, ctx: FileContext): ImportanceVerdict
}

data class ImportanceVerdict(
    val label: Label,             // KEEP, UNSURE, JUNK
    val importance: Float,        // 0..1, normalized
    val category: String?,        // e.g. "forwarded_media_or_meme"
    val confidence: Float,        // 0..1
    val reasons: List<String>,    // human-readable, generated by OUR code
    val source: Source,           // RULES, JEV, USER
    val engineVersion: String,    // e.g. "rules-3+jev-1.13.0", used for cache invalidation
)
```

- **`RuleBasedClassifier`:** always on and works offline. It uses folder role, kind, age, size, duplicate status, backup status, favorites (`MediaStore.IS_FAVORITE`), locked status, and a filename keyword list I can edit (for example invoice, contract, passport, certificate, receipt).
- **`JevClassifier`:** opt-in and needs an API key. It sends **one file's features per request**.
- **`CompositeClassifier`:** runs the rules first. It calls Jev only when the rules are uncertain, or when I tap **"Ask Jev"** on a group.
- **Safety overrides always beat Jev:**
  - A locked or favorited file is always KEEP.
  - A personal photo or video that isn't backed up can never be labeled JUNK; the most it can be is UNSURE.
  - For a group of exact duplicates, the **rules decide which copy to keep**, and Jev judges the content once for the whole group.
- **Reasons are written by our code**, from the features and Jev's answers. For example:
  - "Jev: likely forwarded meme (82%)"
  - "Screenshot, older than 6 months"
  - "Not backed up anywhere"

### 6.3 What we send to Jev

Send only what the decision needs: **file metadata, never file contents or thumbnails.** Jev is weak at dates and arithmetic, so **precompute buckets and booleans in Kotlin** instead of sending raw timestamps or byte counts.

```json
{
  "model": "jev-latest",
  "state": {
    "file_name": "IMG-20240311-WA0042.jpg",
    "extension": "jpg",
    "kind": "image",
    "folder_role": "whatsapp_images_received",
    "size_bucket": "under_1_mb",
    "age_bucket": "over_1_year",
    "is_screenshot": false,
    "has_exact_duplicate_elsewhere": true,
    "backed_up_to_ssd": false,
    "user_favorited": false,
    "opened_in_backupper_recently": false
  },
  "questions": {
    "importance": {
      "type": "score",
      "instructions": "How much would the owner of this phone regret losing this file?",
      "criteria": [
        "Worthless: cache, temp or broken files",
        "Low: forwarded media, memes, old installers, stale downloads",
        "Unclear",
        "Probably worth keeping",
        "Irreplaceable: personal photos and videos, IDs, contracts, work or school documents"
      ]
    },
    "category": {
      "type": "choice",
      "instructions": "What kind of file is this most likely to be?",
      "criteria": {
        "personal_photo_or_video": "Taken by the owner with the camera",
        "screenshot": "Screen capture",
        "forwarded_media_or_meme": "Media received through a messenger or saved from social apps",
        "identity_or_legal_document": "ID card, passport, certificate, contract",
        "receipt_or_bill": "Receipt, invoice, bank or payment proof",
        "work_or_study_file": "Document, spreadsheet, slides or project file",
        "installer_or_temp": "APK, archive already extracted, temp or cache file",
        "downloaded_media": "Music, movie or video downloaded from the internet",
        "other": "None of the above"
      }
    },
    "safe_to_delete": {
      "type": "noul",
      "instructions": "Could this file be deleted without the owner ever missing it?",
      "criteria": {
        "true": "Disposable or easy to get again",
        "false": "Personal, unique or likely needed later"
      }
    }
  }
}
```

**Turning answers into a label** (all thresholds editable in Settings):

1. Normalize the `score` to 0..1 using the range in `legend`.
2. **JUNK** if `safe_to_delete ≥ 0.85` **and** importance `≤ 0.30` **and** score `confidence ≥ 0.6`.
3. **KEEP** if importance `≥ 0.70` **and** `safe_to_delete ≤ 0.30`.
4. Anything else is **UNSURE**, which goes to the **Decide later** inbox.
5. Apply the safety overrides from 6.2 last.

**The engine never deletes anything on its own.** Labels only create suggestions and group membership.

### 6.4 Running it

- Classification runs in a WorkManager job over files that haven't been reviewed yet.
  - Optional constraints: only while charging, only on Wi-Fi.
  - Up to 4 requests at a time, with exponential backoff and sensible timeouts.
- **Cache** each verdict in Room, keyed by `(path, size, modifiedAt, engineVersion, jev model version)`, so every file is scored only once.
- **Progress:** "Classified 1,240 / 3,900".
- **Privacy:**
  - Jev is opt-in, with a plain-language explanation.
  - A **"Send file names"** toggle: when it's off, only the extension and computed features are sent.
  - File names are untrusted input. Truncate them to 120 characters and never let model output trigger an action.
- **The API key:**
  - I type it into Settings.
  - Encrypt it with an Android Keystore AES-GCM key and store it in DataStore.
  - Never log it, never put it in `BuildConfig`, and never commit it.

### 6.5 Decide later, and learning from me

- **The inbox** holds every UNSURE file plus anything I swiped down. Its badge on the home screen shows the count and size.
- **Reminder** (optional, weekly): "1.2 GB is waiting for your decision."
- **Logging decisions:** record every decision I make against the engine's suggestion, and use the log for two things:
  - **Local weight adjustments:** if I keep "screenshots in Pictures/Receipts" every time, stop calling them junk. Keep this simple, transparent and resettable.
  - **Stats:** "Suggestions matched your choice 87% of the time."

---

## 7. One-tap SSD backup

### 7.1 Pair the SSD once

- **Detection:** when a new USB volume appears, show: "New drive detected: *T7* · 931 GB · 412 GB free. Use as backup drive?"
- **Pairing:**
  1. Request a SAF grant on the volume root (section 3).
  2. Store the volume UUID, label, tree URI and backup root. The default root is `/Backupper/<device model>/`.
  3. Write `/Backupper/.backupper/drive.json` on the drive with a generated drive ID, so the app still recognizes the drive if its UUID changes.
- Support **multiple paired drives**.

### 7.2 The button

- **The home screen's Backup card** is always present:
  - **No drive connected:** "Plug in your SSD · Last backup 3 days ago"
  - **Drive connected:** one big primary button: **"Back up now · 2,341 new files · 18.4 GB · ~6 min"**
- **When a paired drive connects while the app is in the background**, post a notification with a **Back up now** action. Check the current Android rules for starting background work before relying on any other approach.
- **Backup Plans** (saved profiles):
  - **Sources:** DCIM/Camera, Pictures, Screenshots, Documents, Download, messenger media, and custom folders.
  - **Mode:**
    - **Copy:** only adds files to the SSD and never deletes anything from it.
    - **Move:** copies, verifies with a hash, then removes the files from the phone.
  - **Keep recent:** for example, "Move camera files older than 30 days; keep the last 30 days on the phone."
- **Send to SSD from anywhere:** Tray actions 💾/📦 copy or move files to `<backup root>/<original relative path>`, keeping the folder structure. **I never have to browse to a destination folder.** I can optionally pick another subfolder, and the app remembers it.

### 7.3 Backup engine (reliability rules, all mandatory)

1. **Preflight:**
   - Diff the files against the manifest to find what's new or changed.
   - Show the total size and a time estimate.
   - Check free space, with a safety margin.
   - Sanitize file names for FAT/exFAT (`\ : * ? " < > |`, trailing dots and trailing spaces) and record the name mapping.
   - If the drive rejects a file over 4 GB (a FAT32 drive), report it clearly and skip it.
2. **Copy each file:**
   1. Write to `.<name>.part` with a 1–4 MB buffer, using `FileChannel` on the fast path.
   2. Hash the file as it's read from the source.
   3. Call `fsync` (`FileDescriptor.sync()`) so the data reaches the drive before I unplug it.
   4. Rename the file to its final name.
3. **Verify:**
   - Re-read the destination and compare its hash with the source hash.
   - **Move mode:** a full hash check is mandatory.
   - **Copy mode:** full verification is optional; the default is a size check plus a sample of files.
4. **Name collisions:** if the same path exists with the same hash, skip the file. If it exists with different content, keep both by adding a suffix. **Never overwrite silently.**
5. **Manifest:**
   - Store it at `/Backupper/.backupper/manifest.db` (SQLite) on the drive, and mirror it in Room on the phone.
   - Each record holds: source path, destination path, size, original modification time, hash, `backedUpAt`, device ID and drive ID.
   - The manifest powers incremental backups, "Backed up ✓" badges, the "safe to free" group, search while the drive is unplugged, and restore.
6. **Timestamps:** try `setLastModified` on the fast path. If that isn't possible, the original modification time is kept in the manifest.
7. **Running the backup:**
   - Run it as a WorkManager worker promoted to a foreground service of type `dataSync`.
   - The notification shows progress, MB/s, ETA and the current file, with **Pause** and **Cancel** buttons.
   - **Checkpoint after every file** so a backup can always resume.
   - Handle Android 15+ `dataSync` time limits (`onTimeout`) by checkpointing and rescheduling.
8. **Drive unplugged mid-copy:**
   - Catch the I/O error and mark the run as interrupted.
   - On the next connection, delete any leftover `.part` files.
   - Show "Backup paused · reconnect the drive to resume".
9. **Throughput:** use a pipeline with one reader coroutine and one sequential writer, joined by a bounded channel. Measure the speed and pick buffer sizes based on the measurements.
10. **Move mode cleanup:** remove phone copies only after the hash has been verified. By default, delete them straight away (the verified copy on the SSD is the safety net). A setting can send them to the Trash instead.
11. **Report:** copied, skipped, failed (with reasons), verified, duration and average speed.
12. **Ejecting the drive:**
    - Android doesn't let apps eject drives. After the final `fsync`, show **"Safe to remove? Open storage settings to eject"**, which deep-links to Settings.
    - Never touch files on the SSD outside the backup root, unless I'm explicitly browsing the drive.

### 7.4 Browse and restore

- An **SSD tab** lets me browse the backup like a normal folder and restore files or folders to the phone, using the same engine.
- **Search the manifest while the drive is unplugged**, e.g. "This file is on drive *T7*, backed up 2 Nov 2026."

---

## 8. Screens and UX rules

**Screens:**

1. **Onboarding:** permissions, Jev opt-in, and optional SSD pairing.
2. **Home:** storage bar, Backup card, "Free up space" smart groups, Decide-later badge, and the Tray bar.
3. **Browse:** folders and kinds, a list/grid toggle, sorting (by size in cleanup contexts, by date elsewhere), and search.
4. **Group or folder grid**, with full selection.
5. **Triage cards.**
6. **Viewer**, with action buttons.
7. **Tray review and Apply.**
8. **Backup:** drives, plans, the run screen, history and reports.
9. **Trash.**
10. **Settings:** thresholds, gesture mapping, keyword list, Jev key and privacy, trash retention, and backup defaults.

**Rules:**

- Primary actions sit in the bottom half of the screen, within one-handed reach.
- Haptic feedback on selecting and on committing a swipe.
- Sizes are always human-readable, and "space you'll free" is visible wherever a decision is made.
- Lazy grids use stable keys, Coil uses memory and disk caches, and thumbnails are decoded at display size.
- **Accessibility:** every gesture has a button alternative, and every element has a content description.
- No blocking work on the main thread. Enable StrictMode in debug builds.
- Errors are shown to me in plain language and include what to do next.
- **Logging:**
  - Keep a local rolling log file that I can export.
  - Never log the API key.
  - Log full paths only in debug builds.

---

## 9. Code you must never write

- Code that deletes or overwrites a source file without **an explicit Apply from me**, or (in Move mode) without **a verified copy on the SSD**.
- Code that changes or deletes anything on the SSD outside `/Backupper/`.
- Code that sends file contents or thumbnails off the device.
- Committed secrets of any kind: API keys, keystores, `local.properties`.

---

## 10. Testing

- **Unit tests:**
  - Rules classifier.
  - Jev answer mapping, using MockWebServer with recorded responses.
  - Select-by-rule logic.
  - Duplicate keeper selection.
  - Name sanitization.
  - Collision handling.
  - Manifest diffing.
- **Backup engine tests:**
  - Put a `BackupTarget` abstraction in front of the engine and test against fakes: a local temp directory, a **flaky** target that throws mid-file, a **FAT32-like** target that rejects files over 4 GB, and a **full-disk** target.
  - The tests must prove that **no source file is ever removed without a verified copy**, and that an interrupted run resumes correctly.
- **Instrumented tests** for Trash move and restore, and for MediaStore rescans.
- **Testing on hardware:** the emulator can't mount a USB SSD, so use the local-folder target there. Put a **manual test checklist** in `PROGRESS.md` for my real phone with an OTG SSD.

---

## 11. Phases

Each phase ends with a green build, passing tests, a commit and an updated `PROGRESS.md`. **Then stop and wait for me.**

| Phase | Scope | Done when |
|---|---|---|
| **0 · Setup** | Project skeleton, version catalog, Hilt, Room, Compose theme, navigation shell, `README.md` (build and sideload steps), `CLAUDE.md` (conventions for future sessions), `PROGRESS.md`, `.gitignore`. Add a GitHub Actions workflow that builds, runs unit tests and uploads the debug APK as an artifact. | An empty app with themed placeholder screens installs on my phone, and CI is green. |
| **1 · Index and browse** | Permissions onboarding, the scanner, the Room index, storage overview, folder and kind browsing, search, and thumbnails. | I can browse all my files quickly, and the size numbers match the system's Settings app to within a few percent. |
| **2 · Selection, Tray and Trash** | Multi-select (drag, group headers, rules, invert), peek, the Tray with actions, review sheet, Apply, Trash with restore, auto-purge and undo. | I can select 500 files in a few seconds, delete them to Trash and restore them. |
| **3 · Smart groups and triage** | Duplicates, large files, screenshots, old downloads, APKs, messenger media and empty folders; triage cards, viewer actions, the rule-based classifier and the Decide-later inbox. | I can clear a "Screenshots" group of 300 items by swiping, with undo, and the suggestions are sensible. |
| **4 · SSD backup** | Pairing, `drive.json`, the backup engine with verification, manifest, foreground worker, resume, reports, Send-to-SSD from the Tray, and "Backed up ✓" badges plus the "safe to free" group. | A 20 GB first backup and then an incremental backup both succeed on my real SSD; unplugging mid-copy and resuming works; Move mode frees space. |
| **5 · Jev** | `JevClassifier`, `CompositeClassifier`, settings (key, privacy, thresholds), background classification, reasons, learning from my decisions, and stats. | Suggestions show reasons, uncertain files land in Decide later, and turning Jev off still leaves the rules working. |
| **6 · Polish** | Similar and burst photos, blurry photos, Plans with "keep last N days", restore from SSD, offline manifest search, a home-screen widget and Quick Settings tile for **Back up now**, and a performance pass. | All performance targets in section 4 are met, and I'm happy with it. |

---

## 12. Start now

Ask me the questions from section 0, then begin **Phase 0**.
