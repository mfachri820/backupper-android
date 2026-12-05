# Backupper

A native Android storage manager: fast selection and triage of what to delete, AI-assisted
"decide later" suggestions, and one-tap verified backups to an external USB SSD.

The full product brief is in [PROMPT.md](PROMPT.md). Progress per phase is in [PROGRESS.md](PROGRESS.md).

- Kotlin, Jetpack Compose (Material 3), Hilt, Room, Navigation Compose
- `minSdk 30` (Android 11), `targetSdk`/`compileSdk 37`
- Package: `io.github.mfachri820.backupper`

## Getting the APK on your phone (Releases)

Open https://github.com/mfachri820/backupper-android/releases on the phone, tap the newest
`backupper-v….apk` under **Assets**, allow your browser to install unknown apps, and install.
No GitHub sign-in is needed. A new release is built whenever a tag like `v0.1.1` is pushed.

## Getting the APK (GitHub Actions)

Every push runs [.github/workflows/android.yml](.github/workflows/android.yml): unit tests, then a debug build.

1. Open the repository on GitHub → **Actions** → the latest **Android CI** run.
2. Under **Artifacts**, download `backupper-debug-<run number>` (a zip containing `app-debug.apk`).
3. Unzip it.

## Sideloading onto the phone

**Option A, with a USB cable and adb** (platform-tools are already on this PC under `E:\Apps\Android ADB`):

1. On the phone: Settings → About phone → Software information → tap **Build number** 7 times,
   then Settings → Developer options → turn on **USB debugging**.
2. Connect the phone and accept the "Allow USB debugging?" prompt.
3. Install (the `-r` keeps app data when updating):

   ```powershell
   & "E:\Apps\Android ADB\platform-tools-latest-windows\platform-tools\adb.exe" install -r app-debug.apk
   ```

**Option B, without a PC:** copy `app-debug.apk` to the phone, open it in My Files, and allow
"Install unknown apps" for My Files when asked.

### Updating without losing data

Updates install over the old version only if both APKs are signed with the same key. CI signs
debug builds with a shared key stored in the `DEBUG_KEYSTORE_BASE64` repository secret.
If that secret is missing, every CI run uses a different throwaway key, and Android will refuse
the update ("App not installed"). **Do not uninstall to work around it once the app holds data**:
uninstalling deletes the Tray and the Trash restore index. Set up the secret instead:

1. Base64-encode the keystore (kept outside the repo):

   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("E:\CodeToolsD\Projek\Backupper-keys\backupper-debug.jks")) | Set-Clipboard
   ```

2. GitHub → repository **Settings → Secrets and variables → Actions → New repository secret**,
   name `DEBUG_KEYSTORE_BASE64`, paste the value.

## Running the on-device tests (optional)

Unit tests run on every CI build. The instrumented tests (Trash move/restore, incremental rescans,
Room migrations) need a phone. Download `backupper-androidTest-<n>` and `backupper-debug-<n>` from the
same Actions run, unzip both, then:

```powershell
& "E:\Apps\Android ADB\platform-tools-latest-windows\platform-tools\adb.exe" install -r app-debug.apk
```

```powershell
& "E:\Apps\Android ADB\platform-tools-latest-windows\platform-tools\adb.exe" install -r app-debug-androidTest.apk
```

```powershell
& "E:\Apps\Android ADB\platform-tools-latest-windows\platform-tools\adb.exe" shell am instrument -w io.github.mfachri820.backupper.test/androidx.test.runner.AndroidJUnitRunner
```

They only touch an app-private test folder, never your real files.

## Building locally (optional)

Local builds need the Android SDK, which this PC doesn't have yet. Install Android Studio
(it bundles the SDK and a JDK), open this folder, and let it sync. The repo has no Gradle
wrapper yet; CI uses Gradle 9.9.3 directly. To sign local debug builds with the shared key,
set `BACKUPPER_DEBUG_KEYSTORE` to the keystore path, or copy it to `keystore/backupper-debug.jks`
(git-ignored).

```powershell
gradle :app:testDebugUnitTest :app:assembleDebug
```
