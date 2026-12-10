# CLAUDE.md — conventions for Backupper

Read [PROMPT.md](PROMPT.md) (the product brief) and [PROGRESS.md](PROGRESS.md) (where we are) first.

## Non-negotiables (from PROMPT.md §0 and §9)

Priority order for every conflict: **1. never lose data, 2. fast selection/decisions, 3. reliable backups, 4. looks.**

Never write code that:
- deletes or overwrites a source file without an explicit **Apply** by the user, or (Move mode) without a **hash-verified** copy on the SSD;
- changes or deletes anything on an SSD **inside** `/Backupper/` (the backup copies) except through the backup engine,
  or anything else on an SSD except by an explicit **Apply** while the user works on that drive (deletes go to the
  drive's own `.backupper-trash/`). Decided 2026-12-10, amending PROMPT.md §9 and the old rule "never touch the SSD
  outside `/Backupper/`" so drives can be cleaned; `Volumes.isProtected` is the guard;
- sends file contents or thumbnails off the device (Jev gets metadata only);
- commits secrets: API keys, keystores, `local.properties`.

Room schema changes always ship with a migration. Never use `fallbackToDestructiveMigration`.

## Workflow

- Work in the phases of PROMPT.md §11. At the end of a phase: CI green, tests pass, commit,
  update PROGRESS.md (incl. a phone test checklist), then **stop and wait** for the user.
- Ask before adding a large dependency or changing scope.
- Check current library versions and Android rules before relying on them; record decisions in PROGRESS.md.
- **No local Android SDK.** The build is verified only by GitHub Actions (`.github/workflows/android.yml`),
  which uses Gradle 9.9.3 without a wrapper. After pushing, read the run result before claiming green.
- Room schema JSON (`app/schemas/`) must be committed (versions 1–7 are). For a new version N: bump the DB,
  add the migration, add `N:<commit>` to `.github/workflows/schemas.yml` (pushing that file runs it), read the
  `SCHEMA[N][k]…[END]` notice annotations from the run's annotations, and commit `N.json`.
  Also raise `LATEST` in `MigrationInstrumentedTest`.
- Backslashes in inline Bash heredoc scripts get halved by the tool runner — use `chr(92)`/`bytes([92])` in Python.
- GitHub's public API is rate-limited (60/h): read CI status from the Actions HTML pages instead.

## Build setup notes

- AGP 9.x has **built-in Kotlin**: never apply `org.jetbrains.kotlin.android` or `kotlin-kapt`.
  Annotation processing is KSP only. Kotlin version comes from the Compose/serialization plugin
  version in `gradle/libs.versions.toml`.
- All versions live in `gradle/libs.versions.toml`. No hard-coded versions in build files.
- Debug signing uses a shared key (`keystore/backupper-debug.jks`, git-ignored; CI secret `DEBUG_KEYSTORE_BASE64`).

## Code structure

Single `:app` module, package `io.github.mfachri820.backupper`:

| Package | Contents |
|---|---|
| `data/` | Room (`data/db`), repositories, Hilt modules (`data/di`) |
| `domain/` | Pure Kotlin models and logic (no Android imports where possible, so it is unit-testable) |
| `ui/` | Compose screens (one package per screen), `ui/theme`, `ui/navigation` |
| `storage/` | Scanner, MediaStore, SAF / volume access (Phase 1+) |
| `backup/` | Backup engine, `BackupTarget`, manifest (Phase 4) |
| `importance/` | Classifiers: rules, Jev, composite (Phase 3/5) |

## Conventions

- MVVM + UDF: each screen has a `@HiltViewModel` exposing `StateFlow<XUiState>`; one-off events via a
  `Channel`/`SharedFlow`. Screens collect with `collectAsStateWithLifecycle()`.
  Split `XScreen` (gets the ViewModel) from `XContent` (stateless, previewable).
- Navigation: type-safe `@Serializable` routes in `ui/navigation/Routes.kt`.
- Inject dispatchers (`@IoDispatcher`, `@DefaultDispatcher`); never block the main thread. StrictMode is on in debug.
- **All user-visible text in `res/values/strings.xml`** (plurals for counts). Sizes via `ByteFormat` (SI units, like Android Settings).
- Every icon-only control has a `contentDescription`; every gesture has a button alternative.
- Primary actions in the bottom half of the screen.
- Logging: never log the Jev key; full paths only in debug builds.
- Tests: JUnit4 + Truth in `app/src/test`; name tests with backticks describing behaviour.
