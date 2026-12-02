# Backupper — Progress

| Phase | Status |
|---|---|
| 0 · Setup | ✅ Code complete; waiting for the first green CI run and an install on the phone |
| 1 · Index and browse | ⏳ Not started |
| 2 · Selection, Tray and Trash | ⏳ |
| 3 · Smart groups and triage | ⏳ |
| 4 · SSD backup | ⏳ |
| 5 · Jev | ⏳ |
| 6 · Polish | ⏳ |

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

Library versions (checked 2026-12-02): see `gradle/libs.versions.toml`.

## Phase 0 · Setup

**Done**
- Gradle Kotlin DSL + version catalog; Hilt, Room (KSP, schema export), Compose Material 3 with dynamic color (light/dark, teal fallback on Android 11).
- Single activity, edge-to-edge, Navigation Compose shell: bottom bar (Home, Browse, Backup, Settings) and placeholder screens for Onboarding, Triage, Viewer, Tray, Trash.
- Room `files` table with the full schema from brief §4; Home reads the index count/size through a repository and a Hilt ViewModel (proves DI + Room wiring).
- `ByteFormat` (human-readable SI sizes) and `FileKind` (extension/MIME → kind) with unit tests.
- StrictMode in debug builds. All UI text in `strings.xml`. Adaptive launcher icon.
- README (CI APK download, sideloading, signing), CLAUDE.md, `.gitignore`, GitHub Actions workflow.

**Not verified yet:** CI has not run (repository not on GitHub yet).

### Phone test checklist (Phase 0)

- [ ] Download `backupper-debug-<n>` from the Actions run, install it; the **Backupper** icon (white drive with an arrow on teal) appears.
- [ ] App opens to Home: "0 files indexed · 0 B", a disabled **Back up now** button, "Free up space" placeholder.
- [ ] Colors follow your wallpaper (dynamic color); switching dark mode on/off recolors the app.
- [ ] Bottom bar switches between Home, Browse, Backup, Settings; the selected tab is highlighted.
- [ ] Each "Preview other screens" button opens its screen; the back arrow and the system back gesture both return to Home.
- [ ] Rotate the phone and come back: no crash, the current tab is kept.
- [ ] Install a second CI build over the first (after the keystore secret is set): it updates without "App not installed".
