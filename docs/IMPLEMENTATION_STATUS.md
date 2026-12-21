# Kroma — Implementation Status & Setup Guide

## Brand & Baseline
- **App name**: Kroma
- **Application ID**: `com.aistudio.kroma.vqnzxk` (`namespace = "com.example"`)
- **Theme default**: AMOLED Black (`#000000`) with Material You dynamic color toggle, Dark, Light, and System Follow modes.
- **Typography**: Locally bundled `Space Grotesk` (display) and `Inter` (body).
- **SDK compatibility**: `minSdk = 24`, `compileSdk = 37`, `targetSdk = 37`. All `java.time.*` usages use API 24-safe `Calendar`/`TimeZone`/`SimpleDateFormat` (zero desugaring dependency required).
- **AI Generation**: Explicitly deferred per `docs/Master_Plan.md`. Neutral extension point retained in `domain/model/FutureGenerationProvider.kt` with zero AI SDK dependencies.

## Implemented Improvements

### 1. CI & Signing Configuration
- Updated `.github/workflows/android-ci.yml` to run `node --check backend/worker/index.js` and `node --test backend/worker/index.test.mjs`.
- Added a conditional `Generate ephemeral debug keystore for CI` step (`if: ${{ hashFiles('debug.keystore') == '' }}`) that runs `keytool -genkeypair` matching `app/build.gradle.kts` `debugConfig` without committing secrets or modifying AI Studio signing configs.
- Note: The ephemeral keystore command was smoke-tested locally in `/tmp`; the remote GitHub Actions run itself could not be executed or observed because this workspace has no `.git` repository.

### 2. Wallpaper Preview & Canonical File Enforcement
- `WallpaperFitPreviewScreen.kt` and `FitPreviewControls.kt` never enable **Confirm** unless the canonical EXIF-normalized full-resolution local file exists on disk.
- Removed remote/thumbnail fallback rendering from the crop canvas; gestures are disabled when the canonical file is missing.
- When the download fails, the screen collapses the framing dock, hides mock Home/Lock overlays, shows the error state (`fit_preview_error_state`) with clear bottom clearance, and provides a **Retry Download** button (`fit_preview_retry_button`).
- `KromaMainViewModel.applySelectedStatic` refuses to apply without an existing canonical local file.

### 3. Conservative NASA Item-Level Rights Validation
- Updated `NasaRightsEvaluator` in `NasaProvider.kt` to stop treating partner-agency credits as automatic CC BY permission.
- Uses word-boundary regex checks (avoiding false substring matches like `nebula` matching `ula`) and phrase matching to conservatively exclude external agencies and commercial partners (ESA, JAXA, CSA, STScI, ESO, CNES, DLR, Roscosmos, ISRO, SpaceX, Boeing, Lockheed, Northrop, Blue Origin, ULA, Maxar, Planet Labs, universities, etc.), unknown/undetermined rights wording, NC/ND, wire services, APOD, and NASA logos/insignia.
- Rejects explicit `Credit:`/`Image Credit:`/`Photo Credit:` lines that do not start with `NASA` or `JPL-Caltech`, and requires verified NASA origin.

### 4. Community Backend Security, Streaming & Recovery
- Added `backend/supabase/migrations/003_community_hardening.sql` (adds `terms_version`/`terms_accepted_at` on `profiles` and `wallpaper_rights`, poster metadata columns on `upload_sessions` and `community_wallpapers`, unique `session_id` on `community_wallpapers`, `FINALIZED` session status, expiry/public-key indexes, and revokes direct client `UPDATE`/`DELETE` on `upload_sessions`).
- Hardened `backend/worker/index.js`:
  - **Fail-closed quotas & storage**: `countUploadsLast24h` and `estimateStoredBytes` throw on backend errors; active non-expired `upload_sessions` count against daily limits and storage estimates. `/api/status` disables uploads on storage-check failure and `/api/me` returns HTTP `503` if quota lookup fails.
  - **Expiry & terms enforcement**: `isSessionExpired` marks sessions `EXPIRED` and returns HTTP `410` on `PUT /api/uploads/:id`, `PUT /api/uploads/:id/poster`, and `POST /api/upload-sessions/:id/finalize`. `TERMS_VERSION = "1.0"` is enforced on both session creation and finalization and recorded server-side.
  - **Streaming byte-limited uploads**: Uses `TransformStream` counting chunk-by-chunk (`streamBodyToR2WithLimit`) instead of buffering uploads into memory; rejects invalid `Content-Length` upfront and deletes partial R2 objects on overflow.
  - **Recoverable finalization & moderation**: Finalization looks up existing rows by `session_id` and marks `FINALIZED` only after DB + rights writes succeed. Moderation `APPROVE` copies `staging/` → `public/` (main + poster), updates DB first, rolls back `public/` copies on DB failure, and deletes `staging/` only after DB success. `HIDE` sets `HIDDEN`/`private` and moves media back to `staging/`. `REJECT`/`REMOVE` and user `DELETE` update/delete the DB row before deleting R2 objects.
  - **Public access guard**: `GET /api/media/public/...` verifies `APPROVED` + `visibility=public` via `isPublicKeyApproved` so hidden/rejected media cannot remain publicly accessible.

### 5. Image Quality, Original Preservation & Streamed Import Limits
- `WallpaperApplyManager.kt` preserves byte-for-byte originals at `<name>_orig.<ext>` whenever EXIF orientation requires rotation (`ensureUprightKeepingOriginal` / `createNormalizedOrientationCopy`), skips recompression for normal/undefined orientation, and saves rotated copies at high quality (`WEBP_LOSSLESS` 100 / `PNG` 100 / `JPEG` 98).
- `MediaInspectorAndImporter.copyStreamWithByteLimit` and `DownloadManagerRepository` enforce streamed byte limits during import/download (deleting partial files on overflow or empty streams) rather than trusting cursor/header size metadata.

### 6. Library Integrity & Backup Validation
- `LocalLibraryRepository.deleteLocalMedia` removes the managed media file, `_orig` sibling, video poster file, `local_media`, `favorites`, `collection_items`, `history`, `downloads`, and local/editor `wallpapers` rows (or clears `localFilePath` for non-local catalog items).
- `importCollectionsMetadataJson` validates referenced media IDs in chunks, skips dangling missing references, and reports `missingMediaIds` and `missingFavoritesCount`.
- `LibraryScreen.kt` clearly communicates that export/restore covers metadata only (not media binaries).

### 7. Secure Authentication & Video Poster Uploads
- Added `SessionTokenStore.kt` with `EncryptedSessionTokenStore` (Android Keystore AES-256-GCM in `MODE_PRIVATE` `SharedPreferences`, no plaintext tokens on disk) and `InMemorySessionTokenStore` for tests.
- `CommunityRepository.kt` removes raw `accessToken`/`refreshToken` fields from `CommunityAuthState`, keeps tokens private with `Mutex`-guarded single-flight `refreshAccessToken()`, supports `restoreSession()`, retries once on HTTP `401`, and replaces raw `Thread` sign-out with `suspend fun signOut()`.
- `PublishRequest`, `CommunityRepository`, and `CommunityController` stream video poster images via `PUT /api/uploads/:id/poster`, send `terms_accepted`/`terms_version`, and clean up temporary local/original/poster files in `try/finally`.

### 8. Existing Features Retained
- Single-source-of-truth crop math (`WallpaperCropMath`), crop presets (`Exact`, `9:20`, `9:16`, `1:1`), upscale warning, dominant-color discovery, multiple playlists with manual reordering and sequential/shuffle modes, live wallpaper muted video engine with poster extraction/fallback, automatic rotation worker, and `≥48.dp` touch targets.

## Optional Configuration (.env / AI Studio Secrets)
Keyless providers work immediately with no configuration. Configure optional secrets via `.env` / AI Studio Secrets panel (see `.env.example`):
- `SMITHSONIAN_API_KEY` (free `api.data.gov` key)
- `EUROPEANA_API_KEY` (free Europeana key)
- `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `COMMUNITY_WORKER_URL`, `COMMUNITY_UPLOADS_ENABLED=true`

### Community Backend Deployment Steps
1. Apply Supabase migrations in order: `001_initial_schema.sql`, `002_community_complete.sql`, and `003_community_hardening.sql`.
2. Create a Cloudflare R2 bucket and deploy `backend/worker/index.js` with `R2_BUCKET`, `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_ANON_KEY`, and `ALLOWED_ORIGINS` bindings/secrets (never place `SUPABASE_SERVICE_ROLE_KEY` in the Android app).
3. Configure `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `COMMUNITY_WORKER_URL`, and `COMMUNITY_UPLOADS_ENABLED=true` in the client build secrets.

## Verified Build, Test, Lint & Syntax Results
All checks executed in this session after the final code edits:
- **`node --check backend/worker/index.js`**: Passed (exit code 0).
- **`node --test backend/worker/index.test.mjs`**: **10 tests, 10 passed, 0 failed** (covers fail-closed `/api/status` & quota checks, terms validation, pending-session quota counting, PUT/finalize expiry, streaming byte-limit overflow cleanup, public media access block for `HIDDEN`/`REJECTED`, `APPROVE` rollback on DB failure, idempotent finalize recovery, and DB-first `DELETE`).
- **Ephemeral CI `keytool` command**: Verified in `/tmp/ci_test_debug.keystore` (generated and deleted; workspace `debug.keystore` untouched).
- **`./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --no-daemon`**: `BUILD SUCCESSFUL` (exit code 0).
- **Android Unit, Integration, Robolectric & Compose UI Tests**: **66 tests, 0 failures, 0 errors, 0 skipped**:
  - `CommunityRepositoryTest` (MockWebServer / Robolectric SDK 36): 4 passed
  - `DominantColorAndFilterTest` (Robolectric SDK 36): 4 passed
  - `ExampleRobolectricTest` (Robolectric SDK 36): 1 passed
  - `ExampleUnitTest`: 1 passed
  - `KromaDomainPolicyTest`: 12 passed
  - `LibraryAndPlaylistUiTest` (Compose UI / Robolectric SDK 36): 2 passed
  - `LocalLibraryBackupIntegrationTest` (In-memory Room / Robolectric SDK 36): 3 passed
  - `MediaImportLimitsTest` (Robolectric SDK 36): 3 passed
  - `NasaRightsValidationTest`: 3 passed
  - `PlaylistManagementTest`: 5 passed
  - `PreviewVsRenderedImageTest` (Robolectric SDK 36): 5 passed
  - `ProviderAdaptersTest` (MockWebServer): 3 passed
  - `RotationWorkerTest` (Robolectric SDK 36): 6 passed
  - `WallpaperCropMathTest`: 10 passed
  - `WallpaperFitPreviewUiTest` (Compose UI / Robolectric SDK 36): 4 passed
- **Android Lint (`:app:lintDebug`)**: **0 errors, 82 warnings, 1 hint**.

## Known Blockers & Physical-Device / Live-Backend Verification
- **Git commit/push & remote CI blocker**: This workspace does not contain a `.git` repository (`GIT_EXISTS: False`), so changes could not be committed or pushed to `main` and a live remote GitHub Actions run could not be observed from this environment.
- **Physical-device verification required** (no Android Emulator or ADB available in cloud build):
  - Visual comparison of `WallpaperFitPreviewScreen` crop framing vs. actual OEM launcher/lock-screen rendering and scrolling parallax.
  - Real camera/gallery photo imports via Android Photo Picker with EXIF orientations 5–8 and GPS stripping on MediaStore export.
  - Live wallpaper video playback (`1080p MP4/WebM`), trim window, poster fallback, mute enforcement, and battery usage under Doze.
  - Android Keystore AES-256-GCM session persistence and token refresh across cold process restarts on hardware.
  - WorkManager automatic rotation scheduling under OEM battery managers and post-reboot restoration.
- **Live-backend verification required**:
  - Applying migrations `001`–`003` to Supabase, deploying `backend/worker/index.js` with R2 bindings/secrets, and running end-to-end live sign-in, streaming upload + video poster upload, moderation promotion/hide/reject, reporting, and deletion tests.
  - Final legal review of third-party licenses, Privacy Policy, Terms, and takedown contact workflow.
