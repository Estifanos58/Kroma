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

### 8. Home Feed, Image Loading & Discovery Resilience
- Split `NetworkClientFactory` into `createApiOkHttpClient` (`Accept: application/json`) and `createMediaOkHttpClient` (`Accept: image/*,video/*,*/*;q=0.8`, redirects enabled, no JSON `Accept` header) so Coil (`KromaApplication`) and `DownloadManagerRepository` no longer trigger HTTP 406 rejections on image CDNs.
- Added `LicensePolicy.normalizeMediaUrl(url)` to upgrade known open-media hosts from `http://` to `https://`, allow loopback for local tests, and drop unknown cleartext HTTP URLs blocked by `usesCleartextTraffic="false"`.
- Refactored `KromaMainViewModel.loadHomeFeeds()` with `Job` deduplication, parallel `async`/`awaitAll` fetching, Room cached fallback on cold start or outage (`isShowingCachedHome`), preservation of non-empty shelves across partial/total failures, per-source `retryHomeFeed(providerId)`, and deferred Explore loading (`ensureExploreLoaded()`) to prevent launch burst 429s.
- Added shared `KromaArtworkImage` (`SubcomposeAsyncImage` with dark studio placeholder and graceful error fallback) and used it across `WallpaperGridCard`, `EditorialHeroCarousel`, `AutoRotationScreen`, and `PlaylistManagerSection`.
- Updated `HomeScreen` and `ExploreScreen` to display per-source `ProviderIssue` banners with individual **Retry** actions, cached-offline banner, and accurate offline vs. cooldown vs. empty copy.

### 9. Dedicated Auto-Rotation Screen & Non-Mutating Manual Triggers
- Added `AutoRotationScreen.kt` (linked from Home top bar and Settings) supporting enable/pause/disable, all intervals (`15 min`, `30 min`, `1 hour`, `3 hours`, `6 hours`, `12 hours`, `Daily`, `Weekly`), playlist CRUD/reordering/exclusions with missing-playlist warning, Sequential vs. Shuffle, AMOLED-only & auto-fetch toggles, avoid-recent stepper (`1..20`), target screen (`Home`/`Lock`/`Both`), active time windows including overnight schedules (`20–7`, `22–7`, custom start/end hours), battery/charging/Wi-Fi constraints, status summary with next approx. run time, and manual **Rotate Now**.
- Added `persistSchedule: Boolean = true` to `RotationExecutor.execute()` so Quick Settings tile, home-screen widget, and manual **Rotate Now** taps never create, enable, unpause, or overwrite saved `RotationSchedule`s.

### 10. Media, DB, Gallery Export & Worker Hardening (Round 2)
- Added `MediaSignatureValidator.kt` enforcing JPEG/PNG/WebP/MP4/WebM magic-byte checks in both `DownloadManagerRepository` and `MediaInspectorAndImporter`; fixed empty (`null`/`0`-byte) download handling so DB rows mark `FAILED` and delete `.part` temp files.
- Wrapped `LocalLibraryRepository.deleteLocalMedia` and `importCollectionsMetadataJson` in Room `withTransaction`; tracked existing collection links so repeated restores only count newly linked items.
- Added `WallpaperApplyManager.exportToGalleryDetailed` with read-back GPS EXIF removal verification and orphaned MediaStore URI cleanup on write failure; UI reports GPS removal only when verified.
- Tightened `NasaRightsEvaluator` to stop granting `pdm` solely from `meta.center`/keyword heuristics and reject non-NASA `secondaryCreator` values.
- Added `backend/supabase/migrations/004_worker_security_atomic.sql` and `backend/worker/quota.js`: strictly require `SUPABASE_SERVICE_ROLE_KEY` (zero anon fallback), enforce `isAccountActive(profile)` across all authenticated endpoints, use advisory-locked `kroma_reserve_upload_session` RPC for concurrency-safe quota/storage admission, and paginate PostgREST storage sums via `Range` headers (`STORAGE_PAGE_SIZE = 500`) when falling back pre-004.

### 11. Independent Home/Lock Wallpaper State, Scheduling & Consolidated Auto-Rotation UI
- Added `.env.example` for optional Secrets Gradle Plugin keys and fixed `SettingsScreen.kt` trailing-lambda compilation errors.
- Added `ScreenWallpaperState`, `ScreenWallpaperStateEntity` (`screen_wallpaper_state` Room table), `ScreenWallpaperStateDao`, and `KromaDatabase` v4 with `MIGRATION_3_4` backfilling Home and Lock state from `rotation_schedule` and `history`.
- Updated `LocalLibraryRepository.recordApplied` (inside `withTransaction`) and `RotationExecutor` so every manual or automatic wallpaper application persists `currentWallpaperId` and `lastSetAt` only for the affected screen(s).
- Added `partialError` reporting on `ApplyWallpaperResult.Success` and `RotationExecutionOutcome.Applied` so when a `BOTH` operation succeeds on Home and fails on Lock, the successful Home state, history, and widget update are preserved without corrupting Lock state.
- Refactored `RotationScheduler` and `RotationExecutor` so Home (`SLOT_HOME` / `UNIQUE_WORK_HOME`) and Lock (`SLOT_LOCK` / `UNIQUE_WORK_LOCK`) run independent WorkManager lifecycles, next-run calculations, and manual **Rotate Now** timer resets (`resetActiveTimerOnManualRun = true`) while `RotationLogic.resolveScheduleForSave` preserves active countdowns when editing unrelated settings.
- Redesigned `AutoRotationScreen.kt` with separate Home and Lock status cards, current wallpaper previews, elapsed time since last set, next rotation ETA, per-screen quick actions, and simplified configuration; removed duplicated inline rotation controls from `SettingsScreen.kt` and removed the legacy Auto Changer tab (`PlaylistManagerSection.kt`) from `LibraryScreen.kt`, routing cleanly to `AutoRotationScreen`.

### 12. Device-Local Encrypted Provider API Keys (AI Studio Build Compatible)
- Added `ProviderApiKeyStore.kt` with `EncryptedProviderApiKeyStore` (Android Keystore AES-256-GCM in `MODE_PRIVATE` `SharedPreferences`, excluded from `backup_rules.xml` and `data_extraction_rules.xml`) and `InMemoryProviderApiKeyStore` for tests.
- Updated `SmithsonianProvider` and `EuropeanaProvider` to read keys dynamically from `ProviderApiKeyStore` at request time instead of `BuildConfig` or `process.env`, keeping both integrations disabled (`isConfigured == false`) whenever keys are absent and enabling/updating/disabling at runtime without app restart.
- Removed `SMITHSONIAN_API_KEY` and `EUROPEANA_API_KEY` from `app/build.gradle.kts` `BuildConfig` fields and `.env.example`.
- Added **Settings > Provider API Keys** in `SettingsScreen.kt` (backed by `KromaMainViewModel` and `MainActivity`) with masked key inputs, visibility toggle, Save/Update, and Remove actions, ensuring keys are never hardcoded, logged, or sent to any cloud backend.

## Optional Configuration (.env / Community Backend)
Keyless providers (Openverse, Wikimedia Commons, NASA) work immediately with no configuration. Optional Smithsonian and Europeana API keys are entered and stored locally on-device under **Settings > Provider API Keys**. Community Backend (Supabase & Cloudflare Worker) remains optional and disabled unless explicitly configured:
- `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `COMMUNITY_WORKER_URL`, `COMMUNITY_UPLOADS_ENABLED=true`

### Community Backend Deployment Steps
1. Apply Supabase migrations in order: `001_initial_schema.sql`, `002_community_complete.sql`, `003_community_hardening.sql`, and `004_worker_security_atomic.sql`.
2. Create a Cloudflare R2 bucket and deploy `backend/worker/index.js` (with `backend/worker/quota.js`) plus `R2_BUCKET`, `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_ANON_KEY`, and `ALLOWED_ORIGINS` bindings/secrets (never place `SUPABASE_SERVICE_ROLE_KEY` in the Android app).
3. Configure `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `COMMUNITY_WORKER_URL`, and `COMMUNITY_UPLOADS_ENABLED=true` in the client build secrets.

## Verified Build, Test, Lint & Syntax Results
All checks executed in this session after the final code edits:
- **`node --check backend/worker/index.js && node --check backend/worker/quota.js`**: Passed (exit code 0).
- **`node --test backend/worker/index.test.mjs`**: **14 tests, 14 passed, 0 failed** (covers fail-closed `/api/status` & quota checks, terms validation, pending-session quota counting, PUT/finalize expiry, streaming byte-limit overflow cleanup, public media access block for `HIDDEN`/`REJECTED`, `APPROVE` rollback on DB failure, idempotent finalize recovery, DB-first `DELETE`, missing `SUPABASE_SERVICE_ROLE_KEY` -> `503`, suspended/banned/missing account -> `403`, atomic `kroma_reserve_upload_session` RPC mapping, and multi-page `Range` storage pagination).
- **`./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --no-daemon`**: `BUILD SUCCESSFUL` (exit code 0).
- **Android Unit, Integration, Robolectric & Compose UI Tests**: **116 tests, 0 failures, 0 errors, 0 skipped**:
  - `AutoRotationScreenUiTest` (Compose UI / Robolectric SDK 36): 1 passed
  - `CollectionRotationAndUiTest` (Room Migrations / Compose UI / Robolectric SDK 36): 12 passed
  - `CommunityRepositoryTest` (MockWebServer / Robolectric SDK 36): 4 passed
  - `DominantColorAndFilterTest` (Robolectric SDK 36): 4 passed
  - `ExampleRobolectricTest` (Robolectric SDK 36): 1 passed
  - `ExampleUnitTest`: 1 passed
  - `HomeFeedAndNetworkTest` (MockWebServer / Robolectric SDK 36): 4 passed
  - `HomeShelvesAndReadabilityUiTest` (Compose UI / Robolectric SDK 36): 2 passed
  - `IndependentRotationRegressionTest` (Room v3→v4 Migration / Executor / WorkManager / Compose UI / Robolectric SDK 36): 8 passed
  - `KromaDomainPolicyTest`: 12 passed
  - `LibraryAndPlaylistUiTest` (Compose UI / Robolectric SDK 36): 2 passed
  - `LocalLibraryBackupIntegrationTest` (In-memory Room `withTransaction` / Robolectric SDK 36): 3 passed
  - `MediaImportLimitsTest` (Robolectric SDK 36): 3 passed
  - `MediaSignatureAndDownloadTest` (MockWebServer / Robolectric SDK 36): 3 passed
  - `NasaRightsValidationTest`: 4 passed
  - `ParallaxMotionAndSliderTest` (Compose UI / Robolectric SDK 36): 5 passed
  - `PlaylistManagementTest`: 5 passed
  - `PreviewVsRenderedImageTest` (Robolectric SDK 36): 6 passed
  - `ProviderAdaptersTest` (MockWebServer): 3 passed
  - `ProviderApiKeysTest` (MockWebServer / Compose UI / Robolectric SDK 36): 3 passed
  - `RotationWorkerTest` (Robolectric SDK 36): 16 passed
  - `WallpaperCropMathTest`: 10 passed
  - `WallpaperFitPreviewUiTest` (Compose UI / Robolectric SDK 36): 4 passed
- **Android Lint (`:app:lintDebug`)**: `BUILD SUCCESSFUL` (0 errors).

## Known Blockers & Physical-Device / Live-Backend Verification
- **Git commit/push & remote CI blocker**: This workspace does not contain a `.git` repository, so changes could not be committed or pushed to `main` and a live remote GitHub Actions run could not be observed from this environment.
- **Physical-device verification required** (no Android Emulator or ADB available in cloud build):
  - Live network loading of Openverse, Wikimedia Commons, and NASA images on device, plus visual comparison of `WallpaperFitPreviewScreen` crop framing vs. actual OEM launcher/lock-screen rendering and scrolling parallax.
  - Real camera/gallery photo imports via Android Photo Picker with EXIF orientations 5–8 and GPS EXIF verification on MediaStore export.
  - Live wallpaper video playback (`1080p MP4/WebM`), trim window, poster fallback, mute enforcement, and battery usage under Doze.
  - Android Keystore AES-256-GCM session persistence and token refresh across cold process restarts on hardware.
  - WorkManager automatic rotation scheduling (including `15 min`–`Weekly` and overnight windows) under OEM battery managers, Quick Settings tile, widget, and post-reboot restoration.
- **Live-backend verification required**:
  - Applying migrations `001`–`004` to Supabase, deploying `backend/worker/index.js` + `quota.js` with R2 bindings/secrets, and running end-to-end live sign-in, streaming upload + video poster upload, atomic reservation under concurrency, moderation promotion/hide/reject, reporting, and deletion tests.
  - Final legal review of third-party licenses, Privacy Policy, Terms, and takedown contact workflow.
