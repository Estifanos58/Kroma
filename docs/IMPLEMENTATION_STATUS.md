# Kroma — Implementation Status & Setup Guide

## Brand & Baseline
- **App name**: Kroma
- **Application ID**: `com.aistudio.kroma.vqnzxk` (`namespace = "com.example"`)
- **Theme default**: AMOLED Black (`#000000`) with Material You dynamic color toggle, Dark, Light, and System Follow modes.
- **Typography**: Locally bundled `Space Grotesk` (display) and `Inter` (body).
- **SDK compatibility**: `minSdk = 24`, `compileSdk = 37`, `targetSdk = 37`. All `java.time.*` usages have been replaced with API 24-safe `Calendar`/`TimeZone`/`SimpleDateFormat` (zero desugaring dependency required).
- **AI Generation**: Explicitly deferred per `docs/Master_Plan.md`. Neutral extension point retained in `domain/model/FutureGenerationProvider.kt` with zero AI SDK dependencies.

## Implemented Improvements (Priorities 1–4)

### Priority 1 — Wallpaper Correctness
- **Single canonical EXIF-normalized local source**: `KromaMainViewModel.openFitPreview` resolves provider details and downloads the canonical full-resolution `downloadUri` before enabling Confirm in `WallpaperFitPreviewScreen`, guaranteeing preview, crop, render, and apply use the exact same upright local file.
- **Target dimensions & high-res handling**: `WallpaperApplyManager.getRealScreenSizePx()` uses `maximumWindowMetrics` (API 30+) / `Display.getRealMetrics`, and `WallpaperCropMath.computeSafeMaxDimension` scales up to `4096px` for QHD+/4K phones instead of hard-capping at `2560px`.
- **EXIF normalization**: `MediaInspectorAndImporter` and `DownloadManagerRepository` inspect EXIF orientation (and video rotation metadata), normalize image pixels in place via `normalizeImageOrientationInPlace`, and persist upright dimensions and extracted dominant color.
- **Zero silent crop/render fallbacks**: `decodeBoundedBitmapWithExifResult`, `renderExactCropBitmap`, and `normalizeImageOrientationInPlace` return explicit `Result.failure(...)` errors instead of silently falling back to uncropped/misoriented images. `LOCK` updates never silently overwrite `HOME`; `BOTH` reports the exact target(s) applied.
- **Shared crop math**: `WallpaperFitPreviewScreen` and `WallpaperApplyManager.renderExactCropBitmap` share `WallpaperCropMath.computeSourceCropRect` and `WallpaperCropSpec`.

### Priority 2 — Incomplete Functionality
- **Complete community backend & client**:
  - Supabase migration: `backend/supabase/migrations/002_community_complete.sql` adds `handle_new_user()`, `is_moderator_or_admin()`, full RLS policies (no self role escalation), moderation audit tables, and indexes.
  - Cloudflare Worker API: `backend/worker/index.js` implements JWT & role checks, strict CORS/security headers, URL-encoded PostgREST params, `GET /api/status`, `GET /api/me`, `GET /api/community/approved`, `GET /api/community/my-uploads`, `DELETE /api/community/wallpapers/:id`, `POST /api/community/wallpapers/:id/like`, 3-step R2 upload (`POST /api/upload-sessions`, `PUT /api/uploads/:sessionId`, `POST /api/upload-sessions/:sessionId/finalize`), `GET /api/media/:key+` (owner/mod guard on `staging/`), `POST/GET /api/reports`, `GET/POST/DELETE /api/blocks`, `GET /api/moderation/queue`, and `POST /api/moderation/actions` (promotes `staging/` → `public/` or deletes rejected media from R2).
  - Client: `CommunityRepository.kt` (in-memory tokens only, streaming R2 upload progress, error propagation) + `CommunityController.kt` + `CommunityScreen.kt` / `CommunitySections.kt` (Feed, Publish, My Uploads, Safety, and role-gated Mod Queue).
- **Item-level NASA rights validation**: `NasaRightsEvaluator` in `NasaProvider.kt` excludes third-party copyright, wire-service, NC/ND, APOD, and NASA logo/insignia entries, and marks partner-agency items (ESA, JAXA, CSA, STScI, etc.) as `"by"` Partner Attribution Required instead of unconditional public domain.
- **Video poster generation & fallbacks**: `MediaInspectorAndImporter.extractVideoPoster` tries 1s, 500ms, 0ms, and default sync frames with atomic writes; `KromaLiveWallpaperService` never passes video files to `BitmapFactory`, lazily extracts missing posters on IO, keeps audio muted (`0f`), and renders a stylized obsidian gradient fallback instead of a black screen.
- **Collection backup export & restoration**: `LocalLibraryRepository` supports `kroma-library-metadata-v2` JSON export (including collection member `itemIds`, metadata, and favorites) and non-destructive idempotent restore for both v1 and v2 formats via Android SAF (`CreateDocument`/`OpenDocument`) in `LibraryScreen.kt`.

### Priority 3 — UI, Features & Accessibility
- **Crop presets & upscale warning**: `FitPreviewControls.kt` adds `CropPreset` (`Exact`, `9:20`, `9:16`, `1:1`), zoom presets, reset, Clean/Home/Lock overlays, Home/Lock/Both targets, upscale warning banner (`>1.5×`), and disabled Confirm while downloading the canonical file.
- **Dominant-color discovery**: `DominantColorHelper`, `DominantColorExtractor`, and Explore swatch chips enable filtering local/cached wallpapers by color family (`Black / OLED`, `Silver / Light`, `Emerald / Teal`, `Ocean Blue`, `Violet`, `Crimson`, `Amber / Gold`).
- **Multiple playlists & ordering**: `PlaylistManagerSection.kt` supports multiple playlists (create/rename/delete), manual up/down reordering, item inclusion/exclusion, Sequential vs. Shuffle playback modes, active-window presets, and narrow-screen-safe `FlowRow` wrapping for mode chips.
- **Accessibility**: `≥48.dp` touch targets enforced via `androidx.compose.material3.minimumInteractiveComponentSize` and `48.dp` minimum heights on interactive chips, tabs, and icon buttons.

### Priority 4 — Engineering Quality & CI
- **Modularized components**:
  - Extracted `CommunityController.kt` from `KromaMainViewModel.kt`.
  - Split `KromaComponents.kt` into `KromaChrome.kt`, `KromaCards.kt`, and `HomeLockFrameOverlay.kt`.
  - Split `FitPreviewControls.kt`, `DetailComponents.kt`, `CommunitySections.kt`, and `PlaylistManagerSection.kt`.
- **GitHub Actions CI**: Added `.github/workflows/android-ci.yml` running `node --check backend/worker/index.js`, `./gradlew :app:assembleDebug`, `./gradlew :app:testDebugUnitTest`, and `./gradlew :app:lintDebug`, uploading test and lint reports.

## Optional Configuration (.env / AI Studio Secrets)
Keyless providers work immediately with no configuration. To enable optional providers or live community publishing, configure in your `.env` / AI Studio Secrets panel (see `.env.example`):
- `SMITHSONIAN_API_KEY` (free `api.data.gov` key)
- `EUROPEANA_API_KEY` (free Europeana key)
- `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `COMMUNITY_WORKER_URL`, `COMMUNITY_UPLOADS_ENABLED=true`

### Community Backend Deployment Steps
1. Apply `backend/supabase/migrations/001_initial_schema.sql` and `002_community_complete.sql` to your Supabase Postgres project.
2. Create a Cloudflare R2 bucket and deploy `backend/worker/index.js` with `R2_BUCKET`, `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_ANON_KEY`, and `ALLOWED_ORIGINS` bindings/secrets (never place `SUPABASE_SERVICE_ROLE_KEY` in the Android app).
3. Configure `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `COMMUNITY_WORKER_URL`, and `COMMUNITY_UPLOADS_ENABLED=true` in the client build secrets.

## Verified Build, Test, Lint & Syntax Results
All checks executed in this session after the final code edit:
- **`node --check backend/worker/index.js`**: Passed (`WORKER_SYNTAX_OK`, exit code 0).
- **`./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --no-daemon`**: `BUILD SUCCESSFUL` (exit code 0, `CI_ALL_GREEN`).
- **Unit, Integration, Robolectric & Compose UI Tests**: **59 tests, 0 failed, 0 errors, 0 skipped**:
  - `CommunityRepositoryTest` (MockWebServer): 3 passed
  - `DominantColorAndFilterTest` (Robolectric SDK 36): 4 passed
  - `ExampleRobolectricTest` (Robolectric SDK 36): 1 passed
  - `ExampleUnitTest`: 1 passed
  - `KromaDomainPolicyTest`: 12 passed
  - `LibraryAndPlaylistUiTest` (Compose UI / Robolectric SDK 36): 2 passed
  - `LocalLibraryBackupIntegrationTest` (In-memory Room / Robolectric SDK 36): 2 passed
  - `NasaRightsValidationTest`: 3 passed
  - `PlaylistManagementTest`: 5 passed
  - `PreviewVsRenderedImageTest` (Robolectric SDK 36): 4 passed
  - `ProviderAdaptersTest` (MockWebServer): 3 passed
  - `RotationWorkerTest` (Robolectric SDK 36): 6 passed
  - `WallpaperCropMathTest`: 10 passed
  - `WallpaperFitPreviewUiTest` (Compose UI / Robolectric SDK 36): 3 passed
- **Android Lint (`:app:lintDebug`)**: **0 errors, 79 warnings, 1 hint** (fixed 1 `MissingPermission` error in `KromaNotificationHelper.kt` and 35 `NewApi` errors from `java.time.*` on `minSdk = 24`).

## Known Blockers & Physical-Device Verification
- **Git commit/push blocker**: This workspace does not contain a `.git` repository (`fatal: not a git repository`), so changes could not be committed or pushed to `main` from this environment.
- **Physical-device / emulator verification required** (no Android Emulator or ADB available in cloud build):
  - Visual comparison of `WallpaperFitPreviewScreen` crop framing vs. actual OEM launcher/lock-screen rendering and scrolling parallax.
  - Real camera/gallery photo imports with EXIF orientations 5–8 and GPS stripping on MediaStore export.
  - Live wallpaper video playback (`1080p MP4/WebM`), trim window, poster fallback, mute enforcement, and battery usage under Doze.
  - WorkManager automatic rotation scheduling under OEM battery managers and post-reboot restoration.
  - Live end-to-end verification against a deployed Supabase + Cloudflare Worker + R2 instance (auth, R2 streaming upload, staging-to-public moderation promotion, rejection cleanup, and reporting).
  - Final legal review of third-party licenses, Privacy Policy, Terms, and takedown contact workflow.
