# Wallpaper App — Master Development Plan

> **Document status:** Product and engineering baseline  
> **Version:** 1.0  
> **Last researched:** 2026-12-21  
> **Platform:** Android-first  
> **Working title:** Wallpaper App (final product name is not decided)  
> **Primary implementation assistant:** Google AI Studio or another coding agent, operating under the rules in this document

---

## 0. Purpose and authority of this document

This document is the primary product, architecture, scope, and delivery reference for the Wallpaper App. Future development agents must read it before changing the project. It is intended to be actionable: it defines what must be built, how major systems should fit together, what must not be built in the current release, and what evidence is required before work can be considered complete.

The first public product release combines the previously proposed Release 1 and Release 2. The AI wallpaper-generation feature is explicitly deferred to a future release. All current development must use free/open-source software, free APIs, and free service tiers only. The app must not depend on a paid API, paid SDK, paid subscription, or recurring infrastructure charge to deliver its current-release functionality.

This is a plan, not evidence that any code has already been implemented. A development agent must inspect the actual repository, report the existing state, and reconcile implementation with this plan rather than assuming that files, services, accounts, credentials, or infrastructure already exist.

### 0.1 How to interpret requirements

- **MUST / SHALL:** required for current-release acceptance.
- **SHOULD:** expected unless the agent documents a concrete reason and obtains an owner decision.
- **MAY:** optional enhancement that must not block core release work.
- **FUTURE:** intentionally out of current-release scope.
- **BLOCKED:** requires an external account, credential, user decision, policy check, or platform capability that is not yet available.

### 0.2 Product decisions already established

| Decision | Baseline |
|---|---|
| Product direction | A complete Android wallpaper app, not merely an image gallery |
| Current-release scope | Static wallpapers, video/live wallpapers, editing, automatic changing, local library, personalization, widgets, and uploads |
| AI wallpaper generation | Future addition only; do not implement or depend on it in this release |
| Cost model | Free to users; no subscriptions, forced ads, paid essential features, or artificial download limits |
| Infrastructure | Free/open-source services and published free tiers only, with explicit quota controls |
| Local use | Core local features must work without registration or internet after media is available on-device |
| Personal uploads | Required; work without an account and store locally on the device |
| Community uploads | Included as an optional online capability; sign-in is required to publish publicly, not to use the app or import personal media |
| Source strategy | Multiple compliant open-media sources plus user-provided content |
| Platform | Android first; do not add iOS or web clients to the current scope |

### 0.3 Important distinction: free software versus free hosting

Open-source libraries may be used without a service subscription, subject to their licenses. Hosted services described as free have quotas, limits, eligibility rules, and terms that may change. The project must not describe those services as unlimited or guaranteed to remain free. Usage must be monitored, uploads must be capped, and functionality must degrade safely when a quota is reached. The app must remain useful even if all optional cloud services are unavailable.

---

# 1. Product vision and principles

## 1.1 Vision

Build a polished, reliable, privacy-conscious Android application where users can discover, preview, customize, download, organize, upload, and apply high-quality wallpapers. The app should support both still images and video-based live wallpapers, while remaining useful as a private offline wallpaper manager.

The product should provide the core experience people expect from premium wallpaper applications without subscriptions, locked collections, intrusive advertising, or forced account creation.

## 1.2 Product principles

1. **Local-first:** local imports, favorites, collections, downloads, history, editor output, and wallpaper application must not require an account.
2. **Free-first:** use only open-source software and free service allowances in the current release. Never silently add a paid dependency.
3. **Rights-aware:** every remotely sourced media item must retain source and license provenance. Unknown or unsuitable rights means do not publish or distribute it.
4. **Provider-independent:** external APIs must be isolated behind adapters so that one provider can be disabled or replaced without rewriting the app.
5. **Offline-resilient:** downloaded and user-imported media must remain accessible offline.
6. **Battery-conscious:** video/live wallpaper and automatic rotation must minimize background work, decoding, network activity, and battery use.
7. **Privacy-conscious:** request access only to media the user selects; do not collect unnecessary device or personal information.
8. **Accessible:** support screen readers, adequate contrast, scalable text, touch targets, and system accessibility settings.
9. **Honest UX:** clearly communicate source attribution, quality, file size, video compatibility, scheduling limitations, and upload visibility.
10. **Maintainable:** separate UI, domain logic, data providers, Android system integrations, and backend functions.

## 1.3 Non-goals for the current release

- AI image generation, AI video generation, AI upscaling, AI object removal, or AI image editing.
- Paid subscriptions, pay-per-download, premium tiers, forced ads, or ad-based gating.
- iOS, desktop, or web applications.
- A proprietary image/video hosting network with unlimited capacity.
- Scraping Google Images, Pinterest, Instagram, TikTok, or other sites.
- Rehosting third-party media unless the provider's license and terms explicitly permit it.
- Guaranteeing exact-minute automatic wallpaper changes on every Android device.
- Requiring sign-in for browsing, local imports, favorites, local collections, downloads, or setting wallpapers.

---

# 2. Current-release feature scope

All items in this section belong to one combined first release. Delivery may be phased, but the final current-release acceptance criteria require all MUST features or a documented, approved platform limitation.

## 2.1 Discovery and browsing

### Required

- Home feed with curated sections: Featured, Popular/Trending (where reliable usage data exists), Latest, Wallpaper of the Day, Categories, and Collections.
- Category browsing. Initial suggested categories:
  - Nature and landscapes
  - Mountains and oceans
  - Animals and wildlife
  - Architecture and cities
  - Cars and motorcycles
  - Space and astronomy
  - Technology and sci-fi
  - Minimalist and geometric
  - Abstract and gradients
  - Art and illustration
  - Anime and gaming (only properly licensed/original contributions)
  - Dark and AMOLED
  - Photography and travel
- Search by title, description, creator, tags, and source where metadata supports it.
- Filters for media type, category, orientation, resolution, aspect ratio, dominant color, and license eligibility where useful.
- Sorting by relevance, newest, and popularity (popularity only where real usage data is available).
- Paginated or incremental loading; no unbounded list download.
- Recently viewed media.
- Similar wallpapers based on shared tags/category/color; simple metadata matching is sufficient in the current release.
- Random wallpaper discovery.
- Empty, loading, offline, rate-limited, and error states.

### Requirements

- Search and filters must operate on normalized app metadata, not provider-specific response structures.
- The app must not label an item “Trending” unless it has a defensible metric. Provider popularity may be shown as provider-supplied data with clear labeling.
- Daily wallpaper selection must be deterministic for a date/time zone and must not unexpectedly consume mobile data.
- Recommendations in the current release are rule/metadata based. AI recommendations are future work.

## 2.2 Wallpaper details and static wallpaper application

### Required

- Full-screen detail/preview screen.
- Display title, author/creator, source, license, original source-page link, dimensions, orientation, file type, and file size when known.
- Image zoom and pan.
- Crop and reposition before applying.
- Preview using a simple home-screen/lock-screen frame. Clearly state that the preview is an approximation; OEM launchers differ.
- Download original or best available image, with explicit quality/file-size information where available.
- Save to device gallery using supported Android media APIs.
- Share media or its original source link through Android sharesheet.
- Apply as Home Screen, Lock Screen, or Both where Android supports it.
- Apply completion, failure, and fallback states.
- Keep source/license attribution accessible after download and in the detail screen.

### Android behavior

- Use Android `WallpaperManager` for static wallpaper application.
- Use `FLAG_SYSTEM` for the system/home wallpaper and `FLAG_LOCK` for the lock-screen wallpaper where supported. Provide a clear fallback when the system/OEM does not permit the requested target.
- Do not claim a wallpaper was applied until the Android API/system flow reports success.
- Handle large images with downsampling and streaming; do not decode arbitrary full-resolution files into memory without bounds.

## 2.3 Personal library and local media

### Required

- Local personal library available without login.
- Import one or multiple photos and videos using Android Photo Picker.
- Private local albums/collections created, renamed, reordered, and deleted by the user.
- Favorites and unfavorites.
- Downloaded media list.
- Imported media list.
- Recently viewed media.
- Recently applied wallpaper history.
- Remove app-managed copies and clear cache separately; warn before deleting user-managed originals.
- Batch selection for delete, add to collection, and export where practical.
- Offline access to media downloaded/imported into app-managed storage.
- Backup/export of local collection metadata in a documented format where practical; do not upload private media automatically.

### Personal upload/import flow

1. User taps **Import from device** or **Add wallpaper**.
2. Android Photo Picker opens for images, videos, or both.
3. User selects one or multiple files.
4. App obtains temporary/persisted URI access only as supported and necessary.
5. App inspects MIME type, size, dimensions, duration, and orientation.
6. User previews the selected media and may crop/trim or add it to a collection.
7. The app either keeps a URI reference with robust permission handling or copies the item into app-managed private storage. The decision must be explicit and documented; private storage is preferred for reliable offline operation.
8. User can apply, edit, organize, or optionally publish it.

Personal imports must never become public automatically.

## 2.4 Video wallpapers and live wallpapers

### Required

- Discover and preview supported video media.
- Import a video from the device.
- Download a supported provider-hosted video only when its source and license permit this use.
- Show duration, dimensions, frame rate if available, format, and file size.
- Provide a basic trim/start-end selection before applying when practical.
- Mute by default. The wallpaper must not unexpectedly play audio.
- Loop playback smoothly where the media and decoder support it.
- Offer live-wallpaper preview through the Android system's live-wallpaper flow.
- Support a static poster/thumbnail fallback if the device cannot decode the file.
- Provide clear compatibility information and user-controlled quality settings.
- Stop/release playback resources when the engine is not visible or is destroyed.
- Support user-selected local videos as private live wallpapers.

### Technical approach

- Implement video live wallpaper via an Android `WallpaperService` and its `Engine` lifecycle.
- Evaluate AndroidX Media3 ExoPlayer as the playback engine. Do not assume that an ordinary Activity video player can directly be reused as a live wallpaper without lifecycle, surface, and resource changes.
- For the first implementation, prefer a simple, muted, looping local video engine. Streaming video directly from an external provider while acting as a live wallpaper is out of scope unless a specific device-tested reason justifies it.
- Download the selected video before application. Do not continuously stream or fetch videos in the background.
- Set conservative limits configurable from one central policy, initially suggested as: maximum 60 seconds, maximum 1080p source, maximum 100 MB per video upload/download. These are product defaults, not universal Android limits; test on real devices and adjust before release.
- Provide graceful behavior for unsupported codecs, variable frame rate, corrupt files, high bitrate, and insufficient storage.
- Avoid 4K by default. Do not assume every Android device has sufficient decoder performance for every video.

### Important distinction

A video wallpaper is implemented as a live wallpaper service, not as a static wallpaper bitmap. The Android system may display a system preview/confirmation screen. The app must follow that system flow and must not pretend a video can be applied using the static `WallpaperManager.setBitmap()` method.

## 2.5 Live, parallax, and dynamic effects

### Required within current release

- Video-based live wallpapers.
- Simple parallax/depth effect for selected still images where feasible, with intensity control and a battery-saving toggle.
- Optional subtle motion/particle effects may be added only if they are deterministic, lightweight, and do not require a paid service.
- Provide a preview and a way to disable motion effects.

### Optional after core live-video engine

- Touch-reactive effects.
- Multiple parallax layers.
- Time-of-day-based wallpaper playlists.

Do not add a complex 3D engine or GPU-heavy effect framework unless profiling demonstrates acceptable battery and performance behavior.

## 2.6 Wallpaper editor

### Required basic editor

- Crop, rotate, flip, zoom, and reposition.
- Brightness, contrast, saturation, warmth, and blur adjustments.
- Basic filters/presets.
- Gradient overlays and color overlays.
- Add text with font size, alignment, color, and position controls.
- Undo/redo.
- Before/after preview.
- Save edited output as a new local file; never overwrite original user media without confirmation.
- Export to gallery or set as wallpaper.
- Preserve source and attribution metadata when editing a third-party image; any public redistribution must respect the original license, including ShareAlike/NoDerivatives conditions.

### Implementation constraints

- Use native Android graphics APIs/Canvas or a small, actively maintained, permissively licensed library.
- Prefer non-destructive edit parameters until export.
- Do not add a paid SDK or closed-source editor dependency.
- Do not imply an edit is lossless. Preserve original quality where possible and show export dimensions/quality.

## 2.7 Automatic wallpaper changer

### Required

- Wallpaper playlists made from downloaded/imported wallpapers.
- Sequential and shuffled rotation.
- User-configurable interval presets: 30 minutes, 1 hour, 6 hours, 12 hours, daily, and weekly. Shorter intervals may be offered only if device/battery behavior is acceptable.
- Custom schedule windows where technically feasible.
- Separate Home, Lock, or Both target selection where supported.
- Pause, resume, stop, and manually advance.
- Exclude items from rotation.
- Avoid recently repeated items when enough content exists.
- Optional Wi-Fi-only downloads; rotation itself should use already downloaded local media.
- Battery-saving and charging-only options.
- Restore scheduling after reboot where Android permits.
- Show last successful change and next approximate scheduled change.

### Scheduling constraints

- WorkManager periodic work has a minimum interval of 15 minutes and execution can be delayed by Doze and battery optimizations. Use it for inexact/background work.
- Exact alarms require special handling and may require a user-granted permission. Do not request exact-alarm permission merely to improve a convenience feature. Use exact alarms only if a legitimate, user-visible exact-time requirement is established and current Play policy permits it.
- Clearly describe schedules as approximate on devices where the OS may defer work.
- Handle reboot, app update, timezone changes, clock changes, permission revocation, force-stop, and OEM battery managers. Explain that a force-stopped app may not run background jobs until the user launches it again.

## 2.8 Personalization and settings

### Required

- Light, dark, and AMOLED-black themes.
- System theme follow mode.
- Material 3 design language and dynamic color where supported.
- Compact and comfortable gallery layouts.
- Configurable grid columns or adaptive grid behavior.
- Default media download quality.
- Preferred categories and tags.
- Preferred media type (images/videos/both).
- Download location/management choice.
- Wi-Fi-only media downloads.
- Cache size display and clear-cache action.
- Notification preferences and quiet hours.
- Preferred wallpaper target.
- Accessibility-friendly text scaling and contrast.
- Privacy, storage, and about/licensing screens.

## 2.9 Widgets and Android integrations

### Required

- At least one home-screen widget that displays a selected/random local wallpaper and offers a tap action to open the app or change wallpaper.
- App shortcuts for Favorites, Random Wallpaper, and Add/Import Wallpaper where supported.
- Android Sharesheet support.
- Quick Settings tile MAY be implemented if it adds meaningful value and is compatible with supported Android versions.
- Use native system preview/set flows for live wallpaper.

## 2.10 Notifications

- Download complete/failed notifications when useful.
- Optional Daily Wallpaper reminder.
- Optional automatic-change notification.
- Notification preferences per category and quiet hours.
- Request notification permission contextually on Android versions that require it.
- Do not send promotional notifications by default.

## 2.11 Community publishing and uploads

Personal upload is a local feature. Community publishing is an optional online feature and must be separate from personal imports.

### Required community capabilities

- Optional user account (Google sign-in and/or email sign-in through the selected free backend).
- User accepts Terms of Use and Upload Policy before first public upload.
- Public/private choice; only approved public items enter the shared discovery feed.
- Upload photos and videos from the Photo Picker.
- Title, description, category, and tags.
- Creator/uploader attribution.
- Rights declaration: uploader confirms that they created the work or have the necessary permissions and may grant the app the required hosting/display rights.
- Upload progress, cancellation, retry, and failure state.
- File validation and configurable per-user/per-day quotas.
- Report wallpaper and report user actions.
- Block user action and hide blocked users' public content.
- Admin moderation workflow: pending, approved, rejected, hidden, removed.
- Takedown/copyright complaint handling and an appeal/contact path.
- Delete own upload where legally and technically possible; explain whether deletion removes cached copies immediately or within a stated cleanup window.

### Required moderation principles

- No public upload should appear in the global catalog before approval in the initial implementation.
- A report must create a traceable moderation record.
- Admin actions must be auditable.
- The app must publish clear rules prohibiting illegal, abusive, hateful, sexually exploitative, violent extremist, infringing, or otherwise disallowed content.
- Provide reporting and blocking in the app, not only through an external website.
- The community feature must not launch publicly until Terms, privacy disclosures, reporting, blocking, moderation, and takedown procedures exist.

---

# 3. Media source research and integration policy

## 3.1 Primary source candidates

The app should use a provider-agnostic source layer. Providers below are candidates selected for free API access and potentially reusable media. Their availability, quotas, and terms must be rechecked by the agent at implementation time and before each public release.

| Provider | Intended media | API / access | Key requirement | Current plan |
|---|---|---|---|---|
| Openverse | Still images | `https://api.openverse.org/v1/` | Anonymous access possible; registered access may provide higher rate limits | Primary image search candidate |
| Wikimedia Commons | Images and video files | `https://commons.wikimedia.org/w/api.php` | No conventional API key for public read API; identify client properly and respect API etiquette | Primary open-media candidate |
| NASA Images and Video Library | Images and video | `https://images-api.nasa.gov/search` | Images API does not require the ordinary NASA API key; validate current service rules | Space/science source |
| Smithsonian Open Access | Still images and collection media | Smithsonian Open Access API via `api.si.edu` | Free `api.data.gov` key | Supplementary public-domain image source |
| Europeana | Images, artworks, cultural media, some video records | Europeana APIs | Free API key via Europeana account | Supplementary image/video metadata source |

### Openverse

- Official API: <https://api.openverse.org/v1/>
- Documentation: <https://docs.openverse.org/>
- Use the image search API for still-image discovery.
- Anonymous and registered access are supported; all requests are rate-limited.
- Do not crawl all pages, bulk-download the index, or treat Openverse as an unlimited media CDN.
- Store the returned title, creator, license identifier, license URL, source page URL, thumbnail/preview URL, provider ID, and attribution data.
- Openverse aggregates media from other platforms. Its metadata must not be treated as an absolute legal guarantee. The app must retain source/license information and provide a route to inspect the original item.
- Do not assume Openverse has a production-ready generic video API. Video discovery must use a provider whose video endpoint and terms are verified.

### Wikimedia Commons

- API endpoint: <https://commons.wikimedia.org/w/api.php>
- API help: <https://commons.wikimedia.org/wiki/Commons:API>
- Reuse policy: <https://commons.wikimedia.org/wiki/Commons:Reusing_content_outside_Wikimedia>
- Retrieve file metadata with the MediaWiki Action API and `imageinfo`; request `extmetadata` where available to capture author, credit, license name, license URL, and attribution requirements.
- Keep the Commons file-description page URL. Do not rely only on a raw file URL.
- Exclude or manually review files flagged as unsuitable for re-use/indexing, with unclear license data, or with potentially misleading metadata.
- A Commons file may use CC BY, CC BY-SA, public-domain, or another license with distinct conditions. The app must not treat the entire Commons repository as a single license.
- Follow the current Wikimedia API etiquette and provide an identifiable User-Agent/contact identity through the backend adapter where appropriate.

### NASA Images and Video Library

- API root: <https://images-api.nasa.gov>
- Documentation: <https://images.nasa.gov/docs/images.nasa.gov_api_docs.pdf>
- Search endpoint: `GET /search?q={query}&media_type=image,video`
- Asset manifest endpoint: `GET /asset/{nasa_id}`
- Use the asset manifest to locate compatible files. Do not construct guessed media URLs.
- NASA content is not automatically unrestricted in every case. Review item metadata, third-party credits, logos, insignia, privacy/publicity rights, and NASA endorsement restrictions. Preserve creator/center/credit fields when supplied.
- Keep NASA source links and media attribution information.
- Use NASA primarily for space, Earth, science, and mission-related categories; do not expect it to supply general anime, cars, interiors, or lifestyle wallpaper content.

### Smithsonian Open Access

- Developer tools: <https://www.si.edu/openaccess/devtools>
- FAQ: <https://www.si.edu/openaccess/faq>
- API key registration: <https://api.data.gov/signup/>
- Use only assets explicitly identified as public-domain/Open Access when retrieving media. Smithsonian metadata may be CC0 while an actual media file is unavailable due to rights restrictions; metadata rights do not automatically grant media reuse.
- Keep object ID, object page, title, creator, credit, and rights metadata.

### Europeana

- API portal: <https://www.europeana.eu/en/apis>
- API key registration: <https://pro.europeana.eu/page/get-api>
- API FAQ: <https://europeana.atlassian.net/wiki/spaces/EF/pages/2360508417/Europeana+API+FAQ>
- The public read APIs are free but require an API key for most API methods. Be courteous with requests and cache metadata where permitted.
- Filter by the record's own media rights/`edm:rights` statement. Do not infer that a media asset is free merely because its metadata is open or because it appears in Europeana.
- Use only rights categories approved by the project allow-list. Exclude unknown, restricted, non-commercial-only, and no-derivatives licenses from public redistribution unless the product owner explicitly approves a separate, compliant use case.

## 3.2 Sources not approved as primary wallpaper APIs

Do not integrate these sources as wallpaper feeds unless a future agent provides current written/API-policy evidence that the intended use is permitted:

- **Pexels API:** its current API policy excludes wallpaper applications / wallpaper-gallery use cases. Do not use it as a wallpaper source.
- **Unsplash API:** its current API guidelines exclude wallpaper applications. Do not use it as a wallpaper source.
- **Pixabay API:** its content license contains restrictions on distributing unmodified content as standalone files/wallpapers. Do not build the app around it.
- **Coverr:** its production API access is not a confirmed no-cost foundation and requires a separate terms review for a downloadable video-wallpaper use case. Do not make it a required dependency.
- Google Images, Pinterest, Instagram, TikTok, and similar websites are not APIs for this project. Do not scrape them.

A free-to-access API is not necessarily a free-to-use content license. API availability and media rights are separate checks.

## 3.3 License policy and media eligibility

The media ingestion layer must enforce a configurable license allow-list. Suggested initial public-catalog allow-list:

- Public Domain / Public Domain Mark.
- CC0.
- CC BY (with creator and license attribution).
- CC BY-SA (only if the app can meet attribution and ShareAlike obligations for any redistributed/modified output).

Default exclude from public distribution unless separately reviewed:

- CC BY-NC and any other non-commercial-only licenses.
- CC BY-ND and other no-derivatives licenses where crop, editor, modification, or derivative distribution may create a compliance issue.
- Unknown, missing, inconsistent, or ambiguous licenses.
- Content with third-party rights, privacy, trademark, publicity, or other restrictions not cleared for the intended use.

This is a conservative implementation policy, not legal advice. The owner should obtain legal review before a large public release or commercial use.

### Required provenance fields

Every external media item must preserve, where available:

- Provider name and provider record/file ID.
- Original source page URL.
- Direct media URL or provider-approved asset URL.
- Title.
- Creator/author.
- Attribution text / credit line.
- License short name and canonical license URL.
- Rights statement.
- Date retrieved and last rights verification date.
- Provider terms URL/version or review note.
- Whether the item may be downloaded, transformed, cached, or redistributed by this app.

If a provider does not supply enough data to assess an item's rights, show it only as a link-out or exclude it. Do not quietly convert it into a downloadable app-hosted asset.

## 3.4 Provider adapter contract

Each provider must implement a common interface, conceptually:

```kotlin
interface WallpaperProvider {
    val providerId: String
    suspend fun search(query: WallpaperQuery): ProviderPage<RemoteWallpaper>
    suspend fun getDetails(providerItemId: String): RemoteWallpaperDetails?
}
```

The normalized `RemoteWallpaper` model must not expose provider-specific JSON to UI code. It should contain:

- Stable app ID and provider ID.
- Media type: IMAGE or VIDEO.
- Title, description, creator, tags, categories.
- Preview URL and original/approved download URL.
- Dimensions, aspect ratio, duration, MIME type, and file size if available.
- Source page URL.
- License and attribution object.
- Provider-specific terms/usage flags.
- Date retrieved and stale/availability state.

A provider must declare capabilities and restrictions. The app must not show a Download, Edit, Share, or Apply action when the provider/rights/device does not support that action.

---

# 4. Free technology and service strategy

## 4.1 Android application stack

Use a native Android application. Recommended baseline:

| Area | Preferred technology | Notes |
|---|---|---|
| Language | Kotlin | Primary app language |
| UI | Jetpack Compose + Material 3 | Accessible, adaptive UI |
| Architecture | MVVM / layered architecture + unidirectional data flow | Keep UI state observable and business logic out of composables |
| Async | Kotlin Coroutines + Flow | Structured concurrency |
| Local database | Room | Favorites, collections, metadata, history, playlist, local state |
| Preferences | DataStore | Theme, settings, schedule preferences |
| Navigation | Navigation Compose | Use typed routes if supported by the stable version selected |
| Images | Coil | Thumbnail and still-image loading/caching |
| Video | AndroidX Media3 ExoPlayer | Previews and live-wallpaper playback evaluation |
| Background tasks | WorkManager | Download queue, metadata refresh, inexact schedule tasks |
| Exact schedule | AlarmManager only if justified | Avoid unnecessary exact-alarm permission |
| HTTP | Retrofit/OkHttp or Ktor Client | Select one approach and use consistently |
| Serialization | kotlinx.serialization or Moshi | Select one and keep provider DTOs isolated |
| Dependency injection | Hilt or another maintained free OSS option | Avoid needless DI complexity in a very small module |
| Image editing | Native Android graphics/Canvas APIs initially | Prefer fewer dependencies |
| Tests | JUnit, Kotlin test, MockWebServer, Compose UI testing | Use current stable versions |
| Build | Gradle Kotlin DSL + version catalog | Pin compatible stable versions |

Use current stable Android Studio, Android Gradle Plugin, Kotlin, Compose BOM, and library versions at implementation time. Do not hardcode outdated version examples from this document. Check compatibility and official release notes before upgrades.

### Android version policy

- Proposed minimum SDK: API 26 (Android 8.0) unless a tested compatibility decision supports a lower version without disproportionate complexity.
- Target SDK must meet the current Google Play target API requirement at the time of publishing. Re-check the requirement before release; do not rely on a fixed target API written in this plan.
- Test on emulator and at least one physical Android device. Test a range of Android API levels and OEM behaviors before claiming compatibility.

## 4.2 Local-first storage

The app must work without an online backend for personal media:

- Room stores local metadata, favorites, playlists, collection membership, history, and app state.
- App-private storage stores copied user imports, downloaded media, and editor exports when the user chooses app-managed storage.
- Cache directory stores disposable thumbnails/previews only.
- MediaStore is used when exporting a file to the user's shared gallery.
- Android Photo Picker and Storage Access Framework are preferred over broad storage permissions.
- Store content URIs only with correct persisted permission handling. If permission can be lost, show a recover/relink flow.

The app must distinguish original user media, app-managed copies, downloads, exports, and disposable cache. Clear-cache must never remove originals or user-managed imports.

## 4.3 Suggested free backend for optional community features

The current design may use:

- **Supabase Free:** Postgres metadata, optional authentication, and Row Level Security.
- **Cloudflare R2 Free allowance:** image/video object storage.
- **Cloudflare Workers Free:** a small API layer for upload authorization, safe object access, metadata checks, and rate limiting.

The backend is optional for local use. If the cloud backend is down, paused, or over quota, local features must continue working.

### Published free allowances researched on 2026-12-21

These figures are snapshots and must be rechecked before deployment:

- Supabase Free currently lists 500 MB database size per project, 1 GB file storage, 5 GB egress, 50,000 monthly active users, and free projects may pause after a week of inactivity. The app should use R2 for community media files rather than consume the small Supabase Storage allowance. Keep database use modest and expect a development project to pause.
- Cloudflare R2 currently lists a monthly free allowance of 10 GB-month Standard storage, 1 million Class A operations, 10 million Class B operations, and free egress. Usage beyond free allowances can incur charges under the provider's pricing model.
- Cloudflare Workers Free currently lists 100,000 requests per day and a 10 ms CPU-time limit per invocation. This is suitable only for lightweight API operations, not video transcoding or expensive image processing.
- Supabase Edge Functions currently list 500,000 free invocations, but the architecture should choose either Supabase Edge Functions or Cloudflare Workers for a given backend responsibility rather than needlessly duplicating both.

Official references:
- [Supabase pricing](https://supabase.com/pricing)
- [Supabase Edge Functions pricing](https://supabase.com/docs/guides/functions/pricing)
- [Cloudflare R2 pricing](https://developers.cloudflare.com/r2/pricing/)
- [Cloudflare Workers pricing](https://developers.cloudflare.com/workers/platform/pricing/)
- [Cloudflare Workers limits](https://developers.cloudflare.com/workers/platform/limits/)

### Recommended backend layout

- Supabase Auth: optional account for public uploads, likes, reports, and cross-device cloud metadata.
- Supabase Postgres: public catalog metadata, user profiles, upload states, reports, and moderation records.
- Supabase Row Level Security: enforce user ownership and role boundaries.
- Cloudflare R2: public approved media objects and thumbnails only; use private staging objects for pending uploads where possible.
- Cloudflare Worker: validate Supabase access tokens, issue short-lived upload authorization or stream uploads, validate object path/size/type, and serve approved media. Do not expose R2 secrets or Supabase service-role secrets in the Android APK.
- Use provider-hosted URLs for external source media when their terms permit hotlink/display. Do not copy external media into R2 by default.

### Free-tier protection requirements

- Configure provider spend controls or alerts where available; avoid adding a paid plan automatically.
- Implement hard upload caps and reject new community uploads before the free storage allowance is exhausted.
- Initial suggested caps: 20 MB per image, 100 MB per video, 5 public uploads per account per day, and a total project storage safety threshold of 8 GB (leaving headroom below the 10 GB R2 free allowance). These values are configurable and must be tested; do not treat them as provider guarantees.
- Enforce maximum dimensions, duration, MIME types, and file sizes before accepting an upload.
- Never perform server-side video transcoding on Workers Free; process/validate locally or omit transcoding.
- Keep operational counters for storage, request count, database usage, egress, and failed uploads.
- Add a remotely configurable `communityUploadsEnabled` kill switch. The local wallpaper app remains functional when uploads are paused.
- If a quota is reached, explain that public uploads are temporarily unavailable; do not silently charge, discard content, or prevent local use.
- Do not require a paid custom domain. A `workers.dev` endpoint can be used for a prototype, but verify URL stability and deployment behavior. R2's `r2.dev` public endpoint is documented as a development endpoint and must not be treated as a production CDN. If a production custom domain would cost money, record that as a future owner decision rather than assuming it is free.

## 4.4 Free development and project tools

Preferred zero-cost development tools:

- Android Studio and Android SDK tools.
- JDK distribution with a license suitable for development and app distribution.
- Kotlin, Gradle, Jetpack libraries, AndroidX, and Android platform APIs.
- Git and GitHub Free for version control and issue tracking; public repository is optional, not mandatory.
- GitHub Actions only within the currently available free allowance; do not make CI reliability depend on a paid runner.
- Postman/Bruno/curl for API testing; prefer open-source or free options.
- Figma free tier or Penpot open-source for UI planning; not required at runtime.
- Local Android emulators and physical device testing.

All third-party libraries must be reviewed for maintenance status, license, transitive dependencies, and compatibility. Record dependencies and licenses in a dependency inventory.

---

# 5. Proposed application architecture

## 5.1 High-level architecture

```text
Android Application
│
├── Presentation (Jetpack Compose / Material 3)
│   ├── Home and Discovery
│   ├── Search and Categories
│   ├── Wallpaper Details and Preview
│   ├── Editor
│   ├── Personal Library and Collections
│   ├── Downloads and Uploads
│   ├── Automatic Changer
│   ├── Settings
│   └── Community / Profile / Reports
│
├── Domain
│   ├── Wallpaper and Media Models
│   ├── Search / Filter / Recommendation Use Cases
│   ├── Download and Import Use Cases
│   ├── Apply Wallpaper Use Cases
│   ├── Playlist / Schedule Use Cases
│   ├── Editor Use Cases
│   └── Upload / Moderation Use Cases
│
├── Data
│   ├── Room Local Data Sources
│   ├── Remote API Data Sources
│   ├── Provider Adapters
│   ├── Repository Implementations
│   ├── Download Manager
│   ├── Upload Client
│   └── Cache / File Management
│
├── Android Platform Integrations
│   ├── WallpaperManager Adapter
│   ├── WallpaperService / Engine
│   ├── Photo Picker / MediaStore
│   ├── WorkManager / AlarmManager
│   ├── App Widget
│   └── Notifications
│
└── Backend (optional for local use)
    ├── Supabase Auth / Postgres / RLS
    ├── Cloudflare Worker API
    └── Cloudflare R2 object storage
```

## 5.2 Architecture rules

- UI composables render state and forward user actions. They must not contain database or API business logic.
- ViewModels expose immutable UI state using `StateFlow` or an equivalent observable state type.
- Repositories abstract local and remote data sources.
- Local data is the source of truth for user-owned content.
- Remote provider data must be normalized before it reaches the domain/UI layer.
- Network calls must be cancellable and must not run on the main thread.
- Every external provider call must have timeout, retry/backoff, cancellation, and error mapping.
- Do not retry non-retryable authorization, license, or validation errors indefinitely.
- Use dependency injection consistently; avoid global mutable singletons for app state.
- Use a single source of truth for settings and wallpaper scheduling.
- Keep Android platform services behind interfaces/adapters so core business logic can be unit tested.

## 5.3 Suggested package/module structure

Start with a maintainable modular package structure. Use Gradle multi-module separation when it improves build boundaries; do not create modules solely to appear sophisticated.

```text
app/
  src/main/
    java/<package>/
      app/
      core/
        common/
        designsystem/
        database/
        datastore/
        network/
        media/
        files/
      data/
        local/
        remote/
        provider/
        repository/
      domain/
        model/
        repository/
        usecase/
      feature/
        home/
        search/
        categories/
        wallpaperdetail/
        editor/
        library/
        downloads/
        uploader/
        playlist/
        settings/
        community/
        profile/
        moderation/
      platform/
        wallpaper/
        livewallpaper/
        picker/
        scheduling/
        widget/
        notification/
    res/
backend/
  worker/
  supabase/
    migrations/
    functions/   # only if Supabase Edge Functions are selected
    seed/
docs/
  Master_Plan.md
  architecture/
  api-providers/
  operations/
```

The actual package name and repository layout must be discovered before implementation.

---

# 6. Data model and persistence requirements

## 6.1 Core domain models

### Wallpaper

Recommended fields:

- `id`: stable app-generated ID.
- `providerId`: `openverse`, `wikimedia`, `nasa`, `smithsonian`, `europeana`, `community`, `local`, or `editor`.
- `providerItemId`: original provider identifier where applicable.
- `mediaType`: IMAGE or VIDEO.
- `title`, `description`, `creator`, `tags`, `categoryIds`.
- `previewUri`, `thumbnailUri`, `downloadUri` (nullable if not permitted).
- `sourcePageUri`.
- `licenseId`, `licenseName`, `licenseUri`, `rightsStatement`, `attributionText`.
- `width`, `height`, `aspectRatio`, `durationMs`, `mimeType`, `fileSizeBytes`, `frameRate` if available.
- `orientation` and `dominantColor` if known.
- `isDownloadAllowed`, `isEditableAllowed`, `isRedistributionAllowed`, `isAttributionRequired`, `isShareAlike`, `isNoDerivatives`.
- `retrievedAt`, `rightsVerifiedAt`, `lastCheckedAt`.
- `availabilityState`: AVAILABLE, STALE, REMOVED, BLOCKED, UNKNOWN.

### LocalMedia

- `id`, `sourceUri`, `managedFilePath`, `mediaType`, `title`, `mimeType`, `width`, `height`, `durationMs`, `sizeBytes`, `importedAt`, `lastModifiedAt`, `isManagedCopy`, `isFavorite`, `availabilityState`.
- Optional link to a local `Wallpaper` record.
- Do not upload private local media unless the user explicitly chooses Publish.

### Collection

- `id`, `name`, `description`, `createdAt`, `updatedAt`, `sortOrder`, `isSystemCollection`.
- Join table for collection media with order and added timestamp.

### Favorite

- Stable wallpaper/local-media ID, source type, saved timestamp.
- Local favorites must work without authentication.

### Download

- `id`, `mediaId`, destination, state, progress, totalBytes, downloadedBytes, startedAt, completedAt, errorCode.
- Support PAUSED, QUEUED, DOWNLOADING, COMPLETED, FAILED, CANCELLED.

### Playlist / RotationSchedule

- Playlist: ID, title, ordered or shuffle mode, selected media IDs.
- Schedule: enabled, target (HOME/LOCK/BOTH), interval or local-time rule, Wi-Fi/battery constraints, last applied ID/time, next approximate run, exclusions, repeat-avoidance window.

## 6.2 Suggested remote database entities

Only implement the tables needed by current features. Use migrations committed to version control.

- `profiles`: Supabase auth user ID, display name, avatar URL, created timestamp, account state.
- `community_wallpapers`: ID, owner user ID, title, description, media type, object key, preview key, dimensions, duration, size, tags, category, visibility, moderation status, created/updated timestamps.
- `wallpaper_rights`: wallpaper ID, uploader rights declaration version, accepted timestamp, source/creator/attribution/license fields if the upload is not original.
- `wallpaper_likes`: user ID, wallpaper ID, created timestamp; unique pair.
- `wallpaper_reports`: reporter ID or permitted anonymous report token, wallpaper/user target, reason, details, status, created timestamp.
- `user_blocks`: blocking user ID, blocked user ID, created timestamp.
- `moderation_actions`: moderator ID, target, action, reason, previous/new status, timestamp.
- `upload_sessions`: owner, object key, expected MIME/size, expiry, upload status, validation result.
- `public_categories`: category metadata controlled by the app, if not entirely local/static.

Apply Row Level Security to all user-owned rows. Public read access must be limited to approved/public content. Pending and rejected content must never be discoverable via ordinary client queries.

## 6.3 Local and remote synchronization

- Local favorites and collections must remain available without sign-in.
- If optional account sync is implemented, define a deterministic conflict policy (e.g. last-write-wins for simple preference fields; merge set membership by IDs).
- Do not overwrite local data silently after sign-in.
- Provide a preview or clear explanation before syncing local collections to an account.
- Do not sync personal media binaries automatically. A user must explicitly publish/share each item.

---

# 7. Upload pipeline, file safety, and moderation

## 7.1 Personal import validation

- Use Photo Picker for selected images and videos.
- Validate real MIME/codec and file signature where possible; do not trust file extension alone.
- Reject or clearly report unsupported/corrupt formats.
- Bound memory use: read streams, use metadata extractors, and downsample for preview.
- Strip GPS/location EXIF metadata from exported derivative files by default, with user-facing explanation. Do not modify the user's original file.
- Never request `MANAGE_EXTERNAL_STORAGE` for routine import.

## 7.2 Community upload flow

1. User signs in voluntarily.
2. User accepts current terms and upload policy.
3. User chooses media through Photo Picker.
4. Client checks type, size, dimensions, duration, and upload limits.
5. Client requests an upload session from the backend.
6. Backend verifies auth, quota, file type, size, visibility, and policy version; creates a random object key and short-lived upload authorization.
7. Client uploads the file directly/streamed to R2; secrets are never embedded in the APK.
8. Backend verifies object existence and expected metadata, marks it PENDING_REVIEW, and writes metadata to Supabase.
9. Admin reviews the item; only approved items become public.
10. User sees the moderation state and can delete their submission or appeal within the defined policy.

## 7.3 File safety controls

- Allow-list supported image formats (e.g. JPEG, PNG, WebP, AVIF only after decoder/device tests) and supported video formats/codecs (MP4/H.264 baseline first; expand only after tests).
- Reject HTML, SVG, executable, archive, and unknown file types for public uploads unless separately designed and secured.
- Generate opaque UUID object names; never trust user-supplied paths.
- Limit image pixel dimensions and total file bytes to prevent decompression bombs and resource exhaustion.
- Limit video duration, resolution, size, and bitrate where metadata is available.
- Do not execute or render arbitrary SVG/script content.
- Restrict CORS and object access to required endpoints.
- Use short-lived upload URLs/tokens. Treat presigned URLs as bearer credentials.
- Do not expose service-role keys, R2 access keys, or private backend secrets in the Android application.
- Rate-limit sign-in, upload-session creation, reporting, and public API calls.
- Use audit logs for admin/moderation actions.
- Provide object deletion and orphan cleanup for failed/pending/rejected uploads.

## 7.4 Moderation, reporting, and copyright handling

Before public community publishing is enabled, ship:

- Terms of Use and Community/Upload Policy acceptance.
- An in-app report-content flow.
- An in-app report-user flow.
- An in-app block-user flow.
- Admin review queues and hide/remove actions.
- A copyright/takedown contact route and documented response workflow.
- Clear definitions of prohibited content.
- Basic spam/rate-limit protections.
- Privacy Policy and data retention/deletion explanation.

The app must comply with current Google Play User-Generated Content requirements. Verify policy again before release. Do not launch a public upload flow with only a database table and no moderation controls.

---

# 8. UI/UX information architecture

## 8.1 Main navigation

Recommended bottom navigation:

1. **Home** — featured, categories, daily, trending/curated rows.
2. **Explore** — search, filters, categories, media type.
3. **Create/Edit** — import, editor, upload entry point. AI generator is not present in current release.
4. **Library** — favorites, downloads, imports, collections, history, playlists.
5. **Settings** — appearance, download behavior, scheduling, notifications, privacy, about.

Community/profile may be accessed from the home toolbar, library, or settings. Do not force a visible account tab if users can use the product without an account.

## 8.2 Required screens

- Onboarding (brief, skippable, no forced sign-in).
- Home feed.
- Category list and category detail.
- Search and filter sheet.
- Wallpaper details.
- Static preview/crop screen.
- Live video wallpaper preview/system handoff.
- Editor.
- Import picker entry and import review.
- Library overview.
- Favorites.
- Downloads.
- Local imports.
- Collections list/detail/edit.
- Playlist and automatic changer setup.
- Upload/publish wizard.
- Upload history/status.
- Community profile (optional login).
- Report/block dialogs.
- Notification settings.
- App settings.
- Storage/cache management.
- Attribution/license detail.
- Offline/error/empty states.

## 8.3 UX quality requirements

- Design loading skeletons and empty states for each major section.
- Keep image grids stable while pagination loads.
- Avoid auto-playing video previews in grids. Use static thumbnails; play only after user opens a preview or enables an explicit preference.
- Show download size before downloading large videos.
- Ask before using mobile data for large files.
- Indicate local versus cloud versus externally hosted media.
- Show lock/home/both target choices before applying.
- Do not hide attribution behind several unrelated menus.
- Respect system back navigation and screen rotation.
- Support landscape and larger screens where reasonable.
- Ensure accessibility semantics for image-only actions.

---

# 9. Privacy, security, and permissions

## 9.1 Permission minimization

- Use Photo Picker; do not request broad photo/video storage permissions for user import.
- Request notifications only when the user enables a feature that needs them and explain why.
- Request exact-alarm special access only if genuinely required and policy-compliant.
- `SET_WALLPAPER` is needed for static wallpaper application.
- Any service/foreground-service permissions must be justified by a feature and current Android policy.
- Do not request contacts, location, microphone, camera, or phone permissions unless a separately approved feature requires them. None are required by the baseline plan.

## 9.2 Security baseline

- TLS for all network communication.
- No secrets in APK, source control, logs, crash reports, or public documentation.
- Use Supabase RLS for ownership/security boundaries.
- Backend validates every client-supplied field; the client is not trusted.
- Validate authorization on every private upload/read/delete request.
- Use short-lived signed URLs/tokens and minimal object permissions.
- Do not log authentication tokens, private signed URLs, personal file paths, or image content.
- Protect account deletion and community content deletion workflows.
- Pin or verify package dependencies through standard Gradle dependency management; scan for known vulnerabilities before release.
- Keep developer/test keys separate from release keys.

## 9.3 Privacy disclosures

The Privacy Policy must explain:

- What data is stored locally.
- What metadata is sent to external wallpaper providers.
- What is stored when the user signs in.
- What happens to public uploads and their metadata.
- Whether analytics/crash reporting is used (prefer no third-party tracking in the initial release).
- How to delete account and public uploads.
- How content reports/takedown requests are handled.
- Which provider APIs may receive search terms.

Search queries can reveal user interests. Send only the query and fields necessary to search. Do not send account identity to public providers unless required.

---

# 10. Performance, reliability, and offline behavior

## 10.1 Performance requirements

- Use thumbnail URLs for grids and load original media only in detail/download flows.
- Lazy-load and paginate.
- Cache thumbnails with a bounded cache policy.
- Avoid decoding full-resolution images in grid cells.
- Cancel image/video/network work when items leave the screen or the user navigates away.
- Use streaming downloads with progress and cancellation.
- Avoid duplicate downloads and concurrent requests for the same media.
- Use a bounded download queue and network constraints.
- Do not transcode full videos on a free backend.
- Release all player, surface, bitmap, and service resources at correct lifecycle points.
- Ensure a live wallpaper stops decoding when not visible.

## 10.2 Reliability requirements

- Provider failures must not crash the entire feed.
- Add per-provider circuit-breaker/backoff behavior for repeated failures.
- A missing remote asset must show unavailable state and preserve the item's attribution/source link.
- Local library access must not depend on remote API availability.
- Downloads must handle interrupted connectivity and retry safely.
- Backend unavailability must disable online publishing gracefully, not corrupt local media.
- Cache and database migrations must be tested before app upgrades.

## 10.3 Offline matrix

| Feature | Offline behavior |
|---|---|
| Browse downloaded/imported wallpapers | Works |
| Favorites and local collections | Works |
| Apply local static wallpaper | Works |
| Apply downloaded video live wallpaper | Works |
| Edit local images | Works |
| Playlists from local media | Works |
| Automatic changer using local media | Works subject to Android scheduling limits |
| Search remote provider catalog | Unavailable; show offline state |
| Download new remote media | Unavailable; preserve queue/retry state |
| Public upload and community feed | Unavailable; preserve local drafts |
| Local account-independent use | Works |

---

# 11. Testing and quality assurance

## 11.1 Test levels

### Unit tests

- License eligibility logic and attribution rendering.
- Provider response normalization.
- Search/filter/sort logic.
- Local repository operations.
- Download state machine.
- Playlist shuffle and repeat avoidance.
- Scheduling calculations across timezone/daylight/clock changes.
- Upload validation and quota logic.
- Access-control and moderation state transitions.

### Integration tests

- Room database and migrations.
- DataStore settings.
- Provider API adapters using mocked HTTP fixtures.
- Supabase auth/database policies in an isolated test project or local stack where possible.
- Worker authorization and signed upload flow.
- R2 upload/read/delete using test bucket.
- Photo Picker import and URI persistence.
- `WallpaperManager` integration.
- `WallpaperService` lifecycle and video playback.
- WorkManager scheduling and constraints.

### UI tests

- First launch with no account.
- Browse/search/filter and open details.
- Save favorite and collection.
- Import an image/video.
- Edit and export image.
- Download, apply, and verify UI status.
- Create playlist and enable schedule.
- Sign-in optional flow and public upload.
- Report and block flows.
- Dark/AMOLED theme and accessibility labels.

### Manual device testing

At minimum test:

- One physical Android device (not emulator-only).
- One low-memory or older device if available.
- At least two Android API levels (minimum supported and current target).
- Battery saver and Doze.
- Wi-Fi and mobile data.
- No network / intermittent network.
- Rotation and app background/foreground.
- Reboot and app update.
- Large photos, high-resolution images, common video codecs, corrupt files, and low storage.
- OEM differences in lock-screen wallpaper, live-wallpaper chooser, and background restrictions.

## 11.2 Quality gates

A phase is not complete merely because code was written. It is complete only when:

- The relevant build succeeds.
- Relevant unit/integration/UI tests pass.
- No known crash or data-loss issue remains in that phase.
- Manual steps are recorded where automation is not possible.
- Screenshots/logs or concise test evidence are attached to the agent report.
- Documentation is updated.
- No placeholder, fake button, stub success response, or hardcoded demo data remains in a production path.

## 11.3 Release acceptance criteria

The current release is acceptable only when all the following are true:

1. The user can use the app without creating an account.
2. The user can browse compliant external wallpaper sources and view attribution.
3. The user can import personal photos and videos locally.
4. The user can favorite, categorize, organize, and access local media offline.
5. The user can download allowed media with progress, retry, and cancellation.
6. The user can crop and apply static wallpapers to supported screen targets.
7. The user can preview and apply supported local video wallpapers through Android's live wallpaper flow.
8. The user can edit and export a still image without destroying the original.
9. The user can create playlists and use automatic wallpaper changing with honest OS scheduling limitations.
10. The user can enable themes, settings, and notifications.
11. At least one useful widget is delivered.
12. Community publishing is either fully implemented with policy/moderation controls or explicitly disabled behind a feature flag until those controls are complete. A partial unsafe upload feature does not pass acceptance.
13. No AI generation feature is required or represented as completed.
14. No paid API or service is required for the current release.
15. The app builds reproducibly and has a documented setup path.

---

# 12. Phased implementation roadmap

Phases are a delivery sequence, not separate product releases. A development agent should work phase by phase, run tests, fix issues, and maintain a verified completion report. Do not skip ahead while foundational work is broken.

## Phase 0 — Repository and implementation audit

**Goal:** Understand the repository and establish a safe baseline.

Tasks:
- Inspect all files, Gradle configuration, package IDs, Android manifest, build variants, existing screens, dependencies, tests, and documentation.
- Identify implemented, partial, broken, and missing features.
- Run the existing build and tests before editing.
- Record environment requirements and any missing credentials.
- Compare actual code with this Master Plan.
- Create a concise implementation matrix with status and file references.
- Do not delete working code or replace project configuration without evidence.

Exit gate:
- Baseline build/test report exists.
- Existing architecture and gaps are documented.
- No speculative large rewrite has been started.

## Phase 1 — Android foundation and design system

**Goal:** Establish a clean, testable Android application foundation.

Tasks:
- Configure Kotlin, Compose, Material 3, navigation, dependency injection, Room, DataStore, networking, and test dependencies.
- Create app theme, typography, colors, reusable components, loading/error/empty states.
- Establish domain/data/UI boundaries and repository pattern.
- Add crash-safe error handling and logging that excludes secrets/personal media.
- Set up CI/build verification where the free allowance permits.
- Implement onboarding with no mandatory sign-in.

Exit gate:
- Debug build installs and starts on emulator/device.
- Core dependencies are compatible and documented.
- Navigation and design system tests pass.

## Phase 2 — Local library and Photo Picker imports

**Goal:** Deliver useful account-free local functionality first.

Tasks:
- Implement Room entities/DAOs/migrations for local media, favorites, collections, and history.
- Implement DataStore preferences.
- Integrate Android Photo Picker for multi-image and video import.
- Implement file validation, metadata extraction, private copy/URI strategy, and recovery after permission loss.
- Build Library, Favorites, Imports, Collections, and History screens.
- Implement offline access and clear-cache behavior.

Exit gate:
- Import, organize, favorite, delete, and reopen local media without internet.
- Original user files are not accidentally overwritten or deleted.
- Database migration tests pass.

## Phase 3 — External source adapters and discovery

**Goal:** Build normalized multi-provider discovery.

Tasks:
- Implement the shared provider interface and normalized media/license models.
- Start with Openverse and Wikimedia Commons; then add NASA, Smithsonian, and Europeana only after verifying their current API access and terms.
- Keep API keys in backend secrets where possible; never embed privileged keys in the APK.
- Implement category mapping, search, filters, pagination, attribution detail, and provider-specific action eligibility.
- Add rate-limit handling, retry/backoff, stale content behavior, and per-provider feature flags.
- Build Home, Explore, Search, Category, and Wallpaper Details screens.

Exit gate:
- Each enabled provider has successful real API tests and fixtures.
- The UI uses normalized data only.
- Rights and attribution are present and verifiable for every displayed downloadable source item.
- Disabled/unavailable providers do not crash the feed.

## Phase 4 — Static download, editor, and wallpaper application

**Goal:** Make still wallpaper browsing operational end to end.

Tasks:
- Implement bounded thumbnail caching and streaming downloads.
- Implement download queue/progress/cancel/retry/deduplication.
- Build detail preview, crop/reposition, and home/lock/both apply flows.
- Implement image editing: crop, rotate, flip, basic adjustments, blur, simple filters, overlays, and text.
- Save edits as new files and export to MediaStore.
- Display attribution and license information consistently.

Exit gate:
- Static wallpaper is successfully applied on a physical device.
- Downloads resume/fail gracefully.
- Editing preserves the original.
- Large images do not cause OOM during tested scenarios.

## Phase 5 — Video and live wallpaper engine

**Goal:** Support video wallpapers safely and efficiently.

Tasks:
- Add Media3 playback for in-app previews.
- Implement `WallpaperService` and `Engine` with a muted local video player.
- Add live wallpaper system preview/confirmation flow.
- Implement looping, trimming/selection, fallback thumbnail, decoder error handling, and engine lifecycle cleanup.
- Test common formats and the configured file/duration limits on physical devices.
- Add simple parallax only after the video engine is stable.

Exit gate:
- A local supported video can be previewed and applied as a live wallpaper through Android system UI.
- No audio plays unexpectedly.
- Playback stops when not visible and releases resources.
- Unsupported media produces a clear error and never crashes the app.

## Phase 6 — Automatic changer, widgets, and notifications

**Goal:** Deliver personalization and automated use.

Tasks:
- Implement local playlists, order/shuffle, exclusions, repeat avoidance, target selection, and schedule configuration.
- Use WorkManager for inexact periodic/background jobs.
- Use exact alarm only after permission and policy review.
- Restore schedules on boot/time changes where supported.
- Implement wallpaper widget and app shortcuts.
- Implement user-controlled notifications and quiet hours.

Exit gate:
- Schedule changes are tested with real device battery restrictions.
- UI describes approximate timing honestly.
- Widget and notification behavior work without requiring sign-in.

## Phase 7 — Optional community backend and publishing

**Goal:** Let users publish approved media without compromising local-first use or exceeding free-tier limits.

Tasks:
- Create Supabase schema, migrations, Auth, and RLS policies.
- Create Cloudflare R2 bucket and Worker API; keep secrets in provider-managed secrets.
- Implement upload sessions, signed/authorized transfer, file-size/type limits, quotas, pending review, and media delivery.
- Implement account sign-in only for community functions.
- Add Terms/Upload Policy acceptance, profile, community feed, likes, reports, blocks, admin moderation, takedown, and deletion workflows.
- Add quota monitoring and a kill switch for public uploads.
- Test authorization failures and cross-user data isolation.

Exit gate:
- A user cannot read, modify, or delete another user's private/pending upload.
- Pending media is not publicly discoverable.
- All public UGC controls required by policy are available.
- Free-tier limits and disable behavior are tested.
- Community publishing can be disabled without breaking local features.

## Phase 8 — Hardening, release preparation, and final validation

**Goal:** Produce a releasable app.

Tasks:
- Run all unit, integration, UI, and manual tests.
- Profile memory, startup, scroll performance, network use, storage, and battery.
- Review all permissions and Play policy declarations.
- Validate provider licenses and attribution for sample/featured content.
- Add Privacy Policy, Terms, Upload Policy, copyright contact, and support route.
- Review accessibility, localization readiness, app icon, screenshots, store description, and release build signing.
- Verify current Google Play target SDK and policy requirements.
- Run dependency/license/security scans.
- Confirm all free-tier quotas, secrets, and alerts are configured.
- Produce final release report and known-limitations list.

Exit gate:
- Release build installs and passes smoke tests.
- No critical/high-severity known security/privacy/data-loss issue remains.
- Every MUST acceptance criterion has evidence or an explicit owner-approved limitation.
- AI generation remains outside the current release.

---

# 13. Future addition: AI-powered wallpaper tools

AI is intentionally deferred. Do not implement, prototype, or add paid AI SDK/API dependencies during current-release work. Do not create a fake generator screen that appears functional.

Possible future AI capabilities:

- Text-to-wallpaper generation.
- Reference-image-to-wallpaper generation.
- Style selection (anime, realistic, abstract, cyberpunk, watercolor, minimal, 3D, etc.).
- Portrait phone aspect-ratio generation.
- AI upscaling and image restoration.
- Background/object removal.
- Smart subject-aware cropping.
- Matching home-screen and lock-screen sets.
- AI-assisted mood/style recommendations.

When this feature is approved in a future plan, evaluate only free/open model weights and free execution options first. Confirm model license, hardware/runtime constraints, commercial-use rules, and model hosting costs. A free trial, temporary credit, or promotional quota is not a sustainable free dependency.

The current architecture may leave a neutral extension point such as `WallpaperGenerationProvider`, but it must not ship a nonfunctional implementation or introduce generation-related dependencies. The future addition must include safety controls, user reporting/flagging, rights checks, privacy disclosures, and cost/quota controls.

---

# 14. Configuration, secrets, environments, and operations

## 14.1 Environments

- `local`: app-only functionality, mocked provider responses or developer API configuration.
- `development`: test Supabase project, test R2 bucket, test Worker, development API keys.
- `production`: separate project/bucket/Worker secrets and least-privilege credentials.

Never use production secrets in a public sample file or commit them to Git.

## 14.2 Configuration files

- `local.properties` or an ignored environment file for local developer configuration.
- A committed `.env.example` with names and placeholders only.
- Backend secrets stored in Supabase/Cloudflare dashboard secret stores.
- Gradle BuildConfig must not contain privileged server-side API keys.

## 14.3 Observability

Prefer lightweight, privacy-safe diagnostics:

- Provider request status and latency without logging user content unnecessarily.
- Download/upload success/failure counts.
- Local crash/error logs with redaction.
- Backend quota and storage counters.
- Moderation queue state.
- No behavioral advertising SDK or invasive analytics in the baseline release.

## 14.4 Backup and deletion

- Local app data may be backed up using Android backup behavior only after considering user expectations and media size.
- Do not back up large cached or remotely downloadable files.
- Account deletion must remove or anonymize the user's profile and data according to the documented retention policy.
- Public media removal must delete the object, database entry, and derivative thumbnail where possible.
- Retain only moderation/takedown records necessary for legitimate operational or legal reasons, as described in the policy.

---

# 15. Risks, assumptions, and unresolved owner decisions

A development agent must not silently decide these matters if they materially affect cost, privacy, licensing, or product behavior.

| ID | Decision / risk | Baseline recommendation | When to revisit |
|---|---|---|---|
| D-01 | Final app name and package ID | Keep as project placeholder until owner confirms | Before release identity setup |
| D-02 | Minimum Android version | API 26 initially | After device/feature matrix |
| D-03 | Community upload launch | Optional feature; feature-flag until moderation ready | Before public sharing launch |
| D-04 | User account providers | Google and/or email through Supabase Auth | Before community phase |
| D-05 | Public upload moderation staffing | Manual approval initially; owner/admin role required | Before public UGC launch |
| D-06 | R2 production public URL | Worker `workers.dev` prototype; no paid domain assumption | Before production scale |
| D-07 | Upload limits | Start at 20 MB images / 100 MB videos; tune via device tests | Before community launch |
| D-08 | Local media management | Prefer app-private copies for robust offline use, but make space/copy behavior clear | During import implementation |
| D-09 | Provider allow-list | Start with PD/CC0/CC BY/CC BY-SA subject to compliance | Before external catalog release |
| D-10 | ShareAlike derivative handling | Avoid redistributing altered copies unless compliant | Before editor public-export feature |
| D-11 | Video format baseline | MP4/H.264 first | After physical device compatibility tests |
| D-12 | Video file limits | 60 seconds, 1080p, 100 MB provisional | After device/bandwidth tests |
| D-13 | Exact scheduling | Inexact WorkManager default | Only if owner insists on exact time and policy permits |
| D-14 | Analytics | No third-party tracking initially | If product metrics are later required |
| D-15 | Cloud quota exhaustion behavior | Disable community uploads; preserve local app | Before backend deployment |
| D-16 | Translation/locales | English first; design for localization | Before wider release |
| D-17 | Tablet/foldable optimization | Responsive layouts, no separate tablet product | During UI hardening |
| D-18 | Licensing legal review | Conservative allow-list; legal advice not assumed | Before public/commercial release |

The agent may add decisions discovered from repository inspection, but must identify each as a proposal and not silently treat it as approved.

---

# 16. Development-agent operating instructions

These instructions apply to every future coding agent working on this project.

## 16.1 Before editing

1. Read this entire `Master_Plan.md`.
2. Inspect the repository's current branch, status, latest commits, and project structure.
3. Read existing README, architecture documents, issue list, and relevant implementation files.
4. Run the current build and relevant tests before making changes.
5. Identify which requirements are already implemented, partially implemented, missing, or broken.
6. Do not assume the default branch is the most current if the user identifies another branch or commit.
7. Do not replace existing code or architecture wholesale without proving why the change is needed.

## 16.2 While implementing

- Work in small, reviewable phases aligned with Section 12.
- Preserve existing working behavior unless a change is required by this plan.
- Implement actual functionality; do not substitute mock data, TODOs, disabled buttons, fake success responses, or screenshots for working features.
- Do not add AI generation to the current release.
- Do not add paid APIs, paid SDKs, paid hosting, or mandatory subscriptions.
- Before adding a dependency, check whether AndroidX/platform APIs or an existing project dependency already solve the need.
- Check license, maintenance activity, security advisories, Android compatibility, and transitive dependencies for every new library.
- Never put service secrets in app code, repository files, screenshots, logs, or generated prompts.
- Never bypass rights checks or fabricate attribution to make an external media item appear eligible.
- Do not scrape prohibited sites or mirror media without permission.
- Keep local functionality independent of authentication and remote services.
- Add/update tests alongside code, not after all implementation is finished.
- Keep migrations backward-compatible and tested.
- Add comments for non-obvious Android lifecycle and platform limitations, not for obvious code.
- Avoid unnecessary overengineering and premature abstractions, but preserve provider and storage boundaries.

## 16.3 Verification before declaring completion

The agent must:

1. Run the relevant unit tests.
2. Run integration/UI tests where practical.
3. Run the Android debug build and, at release stage, the release build.
4. Install and smoke-test on an emulator or physical device.
5. Test failure states, offline mode, permission denial, and unsupported media.
6. Run static analysis/lint and fix actionable issues.
7. Review changed files and `git diff` for secrets, generated files, accidental deletions, and unrelated edits.
8. Update this plan or related docs when approved decisions or implementation details change.
9. Report exact commands and actual results. Never claim a test passed if it was not run.
10. List remaining blockers, limitations, and owner decisions clearly.

Do not use artificial timers, long idle waits, or claim background work is continuing. Execute the available work in the current session and report honestly if an external credential, device, approval, or quota prevents completion.

## 16.4 Required agent report format

At the end of each meaningful task, provide:

- **Scope completed:** requirement IDs and concise outcomes.
- **Files changed:** important paths and purpose.
- **Verification:** commands run and exact pass/fail results.
- **Runtime check:** emulator/device and scenarios tested.
- **Free-tier/API check:** provider terms, quota, and secrets considerations changed or confirmed.
- **Known issues:** concrete bugs or limitations.
- **Blocked decisions:** owner input required, if any.
- **Next phase:** the next logical task; do not claim it has started unless it has.

---

# 17. Definition of Done

A current-release feature is **Done** only when all applicable conditions are satisfied:

- Its user flow is implemented end to end.
- Loading, empty, error, permission-denied, offline, and retry states are handled.
- Data persistence works across app restarts.
- Security, permission, privacy, and licensing requirements are satisfied.
- Accessibility labels and touch interactions are adequate.
- Automated tests cover core business logic.
- Device testing covers relevant Android/OEM behavior.
- No placeholder or fake behavior remains in the production path.
- Documentation and configuration examples are updated.
- The agent supplies truthful verification evidence.

The project is **Release Ready** only when all current-release MUST items in Section 11.3 are implemented or explicitly owner-approved as deferred, the release build passes, policies and legal pages are available, and the free-only operating model has been validated.

---

# 18. Official references and research links

The URLs below are the primary sources used to shape this plan. Service terms and platform requirements change; future agents must recheck them before implementation and release. Research snapshot: **2026-12-21**.

## Media APIs and rights

- [Openverse API](https://api.openverse.org/v1/)
- [Openverse documentation](https://docs.openverse.org/)
- [Wikimedia Commons API](https://commons.wikimedia.org/wiki/Commons:API)
- [Wikimedia Commons machine-readable metadata](https://commons.wikimedia.org/wiki/Commons:Machine-readable_data)
- [Wikimedia Commons reuse outside Wikimedia](https://commons.wikimedia.org/wiki/Commons:Reusing_content_outside_Wikimedia)
- [NASA Images and Video Library API documentation](https://images.nasa.gov/docs/images.nasa.gov_api_docs.pdf)
- [NASA Open APIs](https://api.nasa.gov/)
- [Smithsonian Open Access developer tools](https://www.si.edu/openaccess/devtools)
- [Smithsonian Open Access FAQ](https://www.si.edu/openaccess/faq)
- [Data.gov API key registration](https://api.data.gov/signup/)
- [Europeana APIs](https://www.europeana.eu/en/apis)
- [Europeana API key registration](https://pro.europeana.eu/page/get-api)
- [Europeana API FAQ](https://europeana.atlassian.net/wiki/spaces/EF/pages/2360508417/Europeana+API+FAQ)

## Android platform

- [Android Photo Picker](https://developer.android.com/training/data-storage/shared/photo-picker)
- [Android Photo Picker media filters and constraints](https://developer.android.com/training/data-storage/shared/photo-picker/filter-media)
- [WallpaperManager API](https://developer.android.com/reference/android/app/WallpaperManager)
- [WallpaperService API](https://developer.android.com/reference/android/service/wallpaper/WallpaperService)
- [Media3 ExoPlayer](https://developer.android.com/media/media3/exoplayer)
- [WorkManager periodic work](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)
- [Android exact alarm guidance](https://developer.android.com/develop/background-work/services/alarms)
- [Android exact alarm permission changes](https://developer.android.com/about/versions/14/changes/schedule-exact-alarms)
- [Android architecture recommendations](https://developer.android.com/topic/architecture/recommendations)
- [Compose architecture and unidirectional data flow](https://developer.android.com/develop/ui/compose/architecture)
- [DataStore guidance](https://developer.android.com/topic/libraries/architecture/datastore)

## Backend and free-tier limits

- [Supabase pricing](https://supabase.com/pricing)
- [Supabase Edge Functions pricing](https://supabase.com/docs/guides/functions/pricing)
- [Cloudflare R2 pricing and free allowance](https://developers.cloudflare.com/r2/pricing/)
- [Cloudflare R2 presigned URLs](https://developers.cloudflare.com/r2/api/s3/presigned-urls/)
- [Cloudflare R2 public buckets](https://developers.cloudflare.com/r2/buckets/public-buckets/)
- [Cloudflare R2 limits](https://developers.cloudflare.com/r2/platform/limits/)
- [Cloudflare Workers pricing](https://developers.cloudflare.com/workers/platform/pricing/)
- [Cloudflare Workers limits](https://developers.cloudflare.com/workers/platform/limits/)

## Store and user-generated content policy

- [Google Play Developer Program Policy — User-Generated Content and Intellectual Property](https://support.google.com/googleplay/android-developer/answer/18977446)
- [Google Play AI-generated content policy](https://support.google.com/googleplay/android-developer/answer/13985936) — relevant only when AI is added in a future release.

---

## Final product statement

The current release is a **free, Android-first, local-first wallpaper application** that supports still images, video/live wallpapers, basic editing, discovery across compliant free media sources, local photo/video imports, optional community publishing with moderation, favorites and collections, downloads, automatic wallpaper rotation, themes, notifications, and widgets.

AI wallpaper generation is a planned future addition and is not part of the current implementation scope. The application must remain useful without an account, internet connection, paid API, subscription, or paid backend service.


---

## Implementation Progress Checklist (Updated by Agent — Kroma v1.0.0)

- [x] **Phase 0:** Repository inspected; full Master Plan copied verbatim into `docs/Master_Plan.md`.
- [x] **Phase 1:** Brand identity set to **Kroma** (`metadata.json`, `strings.xml`, `settings.gradle.kts`, custom adaptive icon, bundled `Space Grotesk` & `Inter` fonts); AMOLED-first theme with Dark, Light, System Follow & Dynamic Color; adaptive `NavigationBar`/`NavigationRail`; 3-slide skippable onboarding (no mandatory sign-in); manual DI (`KromaContainer`).
- [x] **Phase 2:** Room database (`KromaDatabase`, 11 entities + reactive DAOs), DataStore `SettingsRepository`, Photo Picker multi-import into app-private storage with MIME/size/dimension validation, Library tabs (Favorites, Imports, Downloads, Collections + JSON export, History), safe cache clearing.
- [x] **Phase 3:** Provider-agnostic `WallpaperProvider` contract; live keyless adapters for **Openverse**, **Wikimedia Commons**, and **NASA Images & Video Library** (lazy asset manifest resolution); key-gated **Smithsonian** & **Europeana** adapters; conservative `LicensePolicy` (`PD`/`CC0`/`CC BY`/`CC BY-SA`); per-provider circuit breaker & backoff; Home, Explore, Filter Sheet, and Wallpaper Detail screens.
- [x] **Phase 4:** Streaming `DownloadManagerRepository` with progress/dedup/cancel; bounded bitmap decoding; `WallpaperApplyManager` (`FLAG_SYSTEM`, `FLAG_LOCK`, OEM fallback, MediaStore export with GPS EXIF stripped, `FileProvider` Sharesheet); native Canvas non-destructive `WallpaperEditorScreen` (crop/zoom, rotate, flip, brightness, contrast, saturation, warmth, blur, preset filters, overlays, text, undo/redo, before/after).
- [x] **Phase 5:** Media3 muted video preview with trim range slider; `KromaLiveWallpaperService` supporting muted looping local video with poster fallback AND lightweight scroll/tilt parallax with battery-saver toggle.
- [x] **Phase 6:** WorkManager `WallpaperRotationWorker` + `RotationScheduler` (no `SCHEDULE_EXACT_ALARM`) + `ScheduleRestoreReceiver` (reboot/time/timezone/update); `KromaWallpaperWidgetProvider` home-screen widget; 3 static app shortcuts; `KromaNotificationHelper` with contextual `POST_NOTIFICATIONS` & quiet hours.
- [x] **Phase 7 (Scaffolded / Key-Gated):** Supabase Postgres schema + RLS SQL (`backend/supabase/migrations/001_initial_schema.sql`); Cloudflare Worker API (`backend/worker/index.js`); in-app Community & Moderation screen (upload wizard, quota caps, Terms/rights declaration, block list, report log). *Live cloud deployment pending external Supabase/Cloudflare credentials.*
- [x] **Phase 8 (Automated Verification):** `compile_applet` succeeded; `./gradlew :app:testDebugUnitTest` passed (14/14 tests: `KromaDomainPolicyTest`, `ProviderAdaptersTest`, `ExampleRobolectricTest`, `ExampleUnitTest`). Physical-device checks and external cloud deployment remain listed in `docs/IMPLEMENTATION_STATUS.md`.
- [ ] **Future (Deferred):** AI wallpaper generation (neutral `WallpaperGenerationProvider` interface retained; zero AI dependencies added).
