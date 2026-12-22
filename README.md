# Kroma

**Kroma** is a local-first, privacy-conscious Android wallpaper studio built with Kotlin and Jetpack Compose. It combines rights-verified open-media discovery, aspect-preserving wallpaper previews, fully independent Home and Lock auto-rotation, an offline darkroom & procedural wallpaper generator, and gyroscope-driven live wallpapers.

No account is required to browse, edit, organize, or auto-rotate wallpapers.

---

## Features

### Open-Media Discovery
- Curated **Home** feed with an editorial hero carousel, mood shelves, color palette discovery, featured picks, NASA Space Archive, and latest discoveries.
- **Explore** search with filters for media type (images/video), orientation, source provider, license allow-list (`CC0`, `Public Domain`, `CC BY`, `CC BY-SA`), dominant color, and sort order.
- Live open sources:
  - **Openverse**, **Wikimedia Commons**, and **NASA Images & Video Library** (no API key required).
  - **Smithsonian** and **Europeana** (optional API keys entered and stored directly on-device via **Settings → Provider API Keys**).
- Clear provider-specific error messages and offline cache fallback instead of silent empty screens.

### Wallpaper Preview & Apply
- **Original / Fit** default preview preserves the complete image and its aspect ratio (cropping/zooming only when requested), matching applied output.
- Material You dominant-color palette preview and Home/Lock framing overlay.
- **Paired Apply** mode for setting a Lock screen image alongside a matching dimmed/blurred Home screen background.

### Independent Home & Lock Auto-Rotation
- Separate playlists, item queues, shuffle/exclusions, intervals, timers, and WorkManager lifecycles for **Home** and **Lock** screens—editing or rotating one never affects the other.
- Smart trigger options (time-based, Dark Mode, Day/Night), optional Wi-Fi + charging pre-fetch, AMOLED-only filtering, rotation history with one-tap undo, and an OEM battery-optimization health card.
- Silent rotation support without unwanted wallpaper-change notifications.

### Studio, Darkroom & Live Wallpapers
- Zero-permission device import via the Android Photo Picker (photos and muted looping videos ≤ 60s).
- Non-destructive image editor with edit recipes persisted in Room and automatic GPS EXIF stripping on export.
- **Procedural Wallpaper Studio**: offline shader art (AGSL `RuntimeShader` on API 33+ with Canvas fallback on API 24–32) exported as PNG.
- **Live Wallpaper Service**:
  - Muted looping local video wallpapers and gyroscope-based parallax depth wallpapers.
  - Configurable parallax sensitivity slider, battery-saving mode (pauses sensors when hidden or in power-saver), and optional double-tap-to-rotate with crossfade.

### Private Library & System Surfaces
- Offline favorites, managed imports, bounded-LRU downloads, private collections, and recently viewed/applied history.
- Metadata-only JSON backup and restore for collections and favorites (media files stay on device).
- Jetpack Glance home screen widget, Quick Settings rotate tile, and launcher shortcuts (`Favorites`, `Random`, `Import`).

### Optional Community Backend
- Disabled by default for keyless, local-first operation.
- Includes a modular Cloudflare Worker (`backend/worker/`) with caching, quota enforcement, and tests for optional community publishing and moderation.

---

## Tech Stack

- **Language & Build:** Kotlin `2.4.21`, AGP `9.1.1`, Gradle Kotlin DSL, KSP `2.3.14`
- **UI:** Jetpack Compose (BOM `2026.06.01`), Material 3, adaptive layout (`NavigationRail` on screens ≥ 600dp, floating pill bar on compact screens)
- **Persistence:** Room `2.7.0` (with exported schemas in `app/schemas/`), DataStore Preferences `1.1.7`
- **Media & Images:** Coil `2.7.0` (hardware-backed RGB565 caching, downsampled thumbnails), Media3 ExoPlayer `1.11.1`, AndroidX ExifInterface `1.4.2`
- **Networking:** Retrofit `2.12.0`, OkHttp `4.10.0`, Moshi `1.15.2`
- **Background & Surfaces:** WorkManager `2.12.0`, Jetpack Glance `1.1.1`, Quick Settings `TileService`, `WallpaperService`
- **Testing:** JUnit 4, Robolectric `4.16.1`, Compose UI Test, Coroutines Test, OkHttp MockWebServer
- **Backend (optional):** Cloudflare Worker (Node.js ≥ 20, ESM)
- **SDK Levels:** `minSdk = 24`, `targetSdk = 37`, `compileSdk = 37`

---

## Project Structure

```text
.
├── app/
│   ├── schemas/                  # Exported Room database schemas
│   └── src/
│       ├── main/java/com/example/
│       │   ├── app/              # Screen-scoped ViewModels, DI container, navigation
│       │   ├── core/             # Room database, entities, DAOs, DataStore settings
│       │   ├── data/             # API providers, local mappers, repositories, key store
│       │   ├── domain/           # Immutable models & discovery/rotation policies
│       │   ├── feature/          # home, explore, studio, library, rotation,
│       │   │                     # detail, settings, community, onboarding
│       │   ├── platform/         # Live wallpaper, wallpaper apply manager, scheduler,
│       │   │                     # Glance widget, Quick Settings tile
│       │   └── ui/               # Theme, shared components, cards, chrome, parallax UI
│       └── test/java/com/example/# Unit, Robolectric & Compose UI tests
├── backend/
│   └── worker/                   # Optional Cloudflare Worker (routes, middleware, services)
├── docs/                         # Master plan & implementation status
├── .github/workflows/            # Android CI (build, tests, lint, schemas, worker tests)
└── .env.example                  # Optional community backend environment template
```

---

## Configuration

Kroma works out of the box with no environment setup or API keys.

### Optional Provider API Keys (Smithsonian & Europeana)
Open **Settings → Provider API Keys** inside the app to add or remove keys. Keys are stored on-device and automatically refresh the corresponding feeds when updated.

### Optional Community Backend
Copy `.env.example` to `.env` if you want to connect a community backend:

```env
SUPABASE_URL=
SUPABASE_ANON_KEY=
COMMUNITY_WORKER_URL=
COMMUNITY_UPLOADS_ENABLED=false
```

---

## Getting Started & Commands

### Android App
```bash
# Build debug APK
./gradlew :app:assembleDebug

# Run unit, Robolectric & Compose UI tests
./gradlew :app:testDebugUnitTest

# Run Android Lint
./gradlew :app:lintDebug

# Compile release Kotlin sources (safety check)
./gradlew :app:compileReleaseKotlin
```

### Optional Cloudflare Worker
```bash
# Syntax check
node --check backend/worker/index.js && node --check backend/worker/quota.js

# Run worker security & quota tests
node --test backend/worker/index.test.mjs

# Local dev / deploy (requires Wrangler)
cd backend/worker && npm run dev
```

---

## CI Workflow

`.github/workflows/android-ci.yml` runs on every push and pull request to `main`:
- Cloudflare Worker syntax check and `node --test` suite
- Debug APK assembly
- Unit, Robolectric, and Compose UI tests
- Android Lint (debug)
- Exported Room schema verification
- Release Kotlin compilation (and signed R8 release APK when keystore secrets are configured)
