# Kroma — Implementation Status & Setup Guide

## Brand & Baseline
- **App name**: Kroma
- **Application ID**: `com.aistudio.kroma.vqnzxk` (`namespace = "com.example"`)
- **Theme default**: AMOLED Black (`#000000`) with Material You dynamic color toggle, Dark, Light, and System Follow modes.
- **Typography**: Locally bundled `Space Grotesk` (display) and `Inter` (body).
- **AI Generation**: Explicitly deferred per `Master_Plan.md`. Neutral extension point retained in `domain/model/FutureGenerationProvider.kt` with zero AI SDK dependencies.

## Implemented Features (Mapped to Master Plan)
| Phase | Feature Area | Status | Notes |
|---|---|---|---|
| 0 | Audit & Master Plan copy | Done | Copied verbatim to `docs/Master_Plan.md` |
| 1 | Foundation, Theme, Onboarding, Navigation | Done | Edge-to-edge M3, adaptive `NavigationBar`/`NavigationRail`, skippable 3-slide onboarding |
| 2 | Local Library, Room, DataStore, Photo Picker | Done | Private copies, Favorites, Imports, Downloads, Collections + JSON export, History, safe clear-cache |
| 3 | Multi-Provider Discovery & License Policy | Done | Keyless live adapters for **Openverse**, **Wikimedia Commons**, and **NASA Images & Video Library**; strict `PD`/`CC0`/`CC BY`/`CC BY-SA` allow-list; circuit breaker & backoff; key-gated Smithsonian & Europeana |
| 4 | Download, Apply, Editor & Provenance | Done | Streaming downloads with progress/dedup, bounded decoding, Home/Lock/Both apply + OEM fallback, MediaStore gallery export (GPS EXIF stripped), Sharesheet via `FileProvider`, native Canvas non-destructive editor (crop/zoom/rotate/flip/brightness/contrast/saturation/warmth/blur/filters/overlays/text/undo/redo/before-after) |
| 5 | Video Live Wallpaper & Parallax | Done | Media3 muted looping local video `WallpaperService` with trim window & poster fallback; lightweight scroll/tilt parallax with battery-saver toggle |
| 6 | Auto Changer, Widget, Shortcuts, Notifications | Done | WorkManager periodic scheduler (no exact-alarm permission), reboot/timezone restore receiver, AppWidget with cycle-next action, 3 static app shortcuts, contextual `POST_NOTIFICATIONS` + quiet hours |
| 7 | Optional Community Backend Scaffolding | Scaffolded / Key-Gated | Complete Supabase Postgres RLS migration (`backend/supabase/migrations/001_initial_schema.sql`), Cloudflare Worker API (`backend/worker/index.js`), and in-app Community/Moderation UI (upload wizard, Terms/rights declaration, block list, report log). Live backend stays disabled until configured. |

## Optional Configuration (.env / AI Studio Secrets)
Keyless providers work immediately with no configuration. To enable optional providers or community publishing, configure in your local `.env` or CI/secrets manager (see `.env.example`):
- `SMITHSONIAN_API_KEY` (free `api.data.gov` key)
- `EUROPEANA_API_KEY` (free Europeana key)
- `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `COMMUNITY_WORKER_URL`, `COMMUNITY_UPLOADS_ENABLED=true`

## Build & Test Verification
- **`compile_applet`**: Succeeded cleanly (`:app:compileDebugKotlin`, resources, manifest, KSP/Room, packaging). Note: `google-services.json` is absent and emits a harmless `WARN` per `MissingGoogleServicesStrategy.WARN`.
- **`./gradlew :app:testDebugUnitTest`**: `BUILD SUCCESSFUL` — **14 passed, 0 failed, 0 skipped**:
  - `KromaDomainPolicyTest`: 9 passed
  - `ProviderAdaptersTest` (MockWebServer): 3 passed
  - `ExampleRobolectricTest` (SDK 36): 1 passed
  - `ExampleUnitTest`: 1 passed

## Remaining Manual / External Verification
Because this cloud build environment has no physical Android device or ADB emulator attached, validate the following on hardware before public release:
- OEM-specific Lock screen wallpaper permissions and live-wallpaper system chooser flow.
- Physical video codec decoding benchmarks (1080p MP4/H.264, WebM) and battery drain under Doze.
- WorkManager automatic rotation timing under OEM battery managers and post-reboot restoration.
- Live deployment of Supabase project + Cloudflare R2 bucket + Worker API with production moderation staffing.
- Final legal review of third-party licenses, Privacy Policy, Terms, and takedown contact workflow.
