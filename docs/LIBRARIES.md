# Library, model, font and icon mapping

Rule: **nothing may sit idle.** Every entry below maps to a feature and a
code file, or is explicitly on-demand. CI enforces this with
`scripts/ci/dependency-audit.py`: a catalog entry that is not referenced
by a build file, or referenced but without an import / docs mapping here,
fails the build. `compileOnly`, `annotationProcessor`, `ksp` and `kapt`
entries are exempt from the import check only when the row below states
why (annotation, checker, processor, provided runtime). Plugins are
exempt from imports but must be applied.

Status meanings:

- **Bundled** — in `gradle/libs.versions.toml` and shipped in the APK.
- **Planned bundled** — researched coordinate, to be added with its feature;
  not yet in the catalog, so not claimed shipped.
- **On-demand** — downloaded at runtime (heavy model/font/data) to keep the
  APK light; checksum-pinned before use.
- **Removed (stale)** — deliberately not used; the audit fails if it returns.

Licenses are per-component; Euristic's own code is MIT (see `LICENSE`).
Verify the exact license text of each planned/on-demand component when it
is pinned, and mirror it in Settings → Open-source licenses.

## AndroidX / Compose / Kotlin (bundled)

| Library (catalog alias) | Feature | Code file | License | Status |
|---|---|---|---|---|
| `androidx-core-ktx` | Kotlin extensions, notifications, FileProvider | `playback/PlaybackService.kt`, `EuristicApp.kt` | Apache-2.0 | Bundled |
| `androidx-activity-compose` | Activity + Compose host, back handling | `EuristicApp.kt` (MainActivity) | Apache-2.0 | Bundled |
| `androidx-compose-bom` | Compose version alignment (platform) | `app/build.gradle.kts` | Apache-2.0 | Bundled (platform) |
| `androidx-compose-ui` | Liquid-glass navbar, all screens | `ui/Components.kt`, `ui/Screens.kt` | Apache-2.0 | Bundled |
| `androidx-compose-ui-graphics` | Brushes, glass lens, artwork color | `ui/Components.kt`, `ui/Theme.kt` | Apache-2.0 | Bundled |
| `androidx-compose-ui-tooling-preview` | `@Preview` for navbar/lyrics/poster | `ui/*.kt` previews | Apache-2.0 | Bundled |
| `androidx-compose-foundation` | Gestures (navbar drag, queue reorder/swipe), lists | `ui/Components.kt`, queue screen  | Apache-2.0 | Bundled |
| `androidx-compose-material3` | Material 3 Expressive theme/components | `ui/Theme.kt`, `ui/Screens.kt` | Apache-2.0 | Bundled |
| `androidx-compose-material-icons-extended` | Cupertino-style rounded icons (transitional; see icon packs) | `ui/Components.kt`, `ui/NowPlaying.kt` | Apache-2.0 | Bundled |
| `androidx-lifecycle-viewmodel-compose` | Screen state holders | `ui/AppViewModel.kt` | Apache-2.0 | Bundled |
| `androidx-lifecycle-runtime-compose` | Lifecycle-aware state collection | `ui/Screens.kt` | Apache-2.0 | Bundled |
| `androidx-lifecycle-service` | Playback service lifecycle | `playback/PlaybackService.kt` | Apache-2.0 | Bundled |
| `androidx-splashscreen` | Splash screen | `EuristicApp.kt`, `res/values/themes.xml` | Apache-2.0 | Bundled |
| `androidx-datastore-preferences` | Settings, streak, lyrics/EQ/cache prefs | `data/SettingsStore.kt` | Apache-2.0 | Bundled |
| `kotlinx-coroutines-android` | Async import/lyrics/download/playback | `data/*.kt`, `lyrics/*.kt` | Apache-2.0 | Bundled |
| `junit` | Unit tests | `app/src/test/**` | EPL-1.0 | Bundled (test) |
| `org-json` | JSON parsing in unit tests / InnerTube payloads | `data/InnerTube.kt`, tests | JSON License | Bundled (test) |

## Playback, network, images (bundled / planned)

| Library | Feature | Code file | License | Status |
|---|---|---|---|---|
| `androidx-media3-exoplayer` | Audio/video playback, FLAC, crossfade | `playback/PlayerController.kt` | Apache-2.0 | Bundled |
| `androidx-media3-session` | MediaSession, notification, Android Auto library | `playback/PlaybackService.kt` | Apache-2.0 | Bundled |
| `androidx-media3-datasource-okhttp` | Streaming/cache data source over OkHttp | `playback/PlayerController.kt` | Apache-2.0 | Bundled |
| `androidx-media3-common` | MediaItem/metadata, quality badge data | `data/Models.kt`, `playback/*.kt` | Apache-2.0 | Bundled |
| `coil-compose` (Coil 3) | Artwork loading, poster/share images | `ui/Components.kt` | Apache-2.0 | Bundled |
| `coil-network-okhttp` | Artwork network fetcher + image cache | `EuristicApp.kt` | Apache-2.0 | Bundled |
| `okhttp` | InnerTube/lyrics/import HTTP, data-saver policy | `util/Network.kt` | Apache-2.0 | Bundled |
| Okio (transitive of OkHttp/Coil) | Cache paths, file IO | `EuristicApp.kt` | Apache-2.0 | Bundled (transitive) |
| Guava (`com.google.guava:guava`) | Media3 session futures/lists | `playback/PlaybackService.kt` | Apache-2.0 | Planned bundled (explicit; currently transitive via Media3) |
| Concentus (`org.concentus:Concentus`) | Opus decode fallback for streams | playback decoder  | BSD-style (verify on pin) | Planned bundled |
| AndroidX WebKit (`androidx.webkit:webkit`) | In-app login detection WebView (Spotify/Apple/YT import) | import account screen  | Apache-2.0 | Planned bundled |
| AndroidX Palette | Artwork ambient color for glass/ambient mode | `ui/Theme.kt`  | Apache-2.0 | Planned bundled |
| AndroidX Glance | Home-screen widget + lyrics widget | widget provider  | Apache-2.0 | Planned bundled |
| AndroidX Car App / Media3 session | Android Auto browse tree | `playback/PlaybackService.kt` | Apache-2.0 | Bundled via Media3; Car App planned if needed |

## Data, DI, serialization, toolchain (planned bundled unless noted)

| Library | Feature | Code file | License | Status |
|---|---|---|---|---|
| Room 3 (`androidx.room3:*`, researched Room3 line) | Library/playlists/history/streak/stats DB | `data/LibraryStore.kt` migration  | Apache-2.0 | Planned bundled |
| Room compiler via KSP | Room codegen | build files (processor) | Apache-2.0 | Planned (ksp, no import expected) |
| KSP plugin | Room3 + Dagger processors | root/app build files | Apache-2.0 | Planned plugin |
| Dagger (`com.google.dagger:dagger`) | Dependency injection graph | `di/`  | Apache-2.0 | Planned bundled |
| Dagger compiler via KSP | Dagger codegen | build files (processor) | Apache-2.0 | Planned (ksp) |
| `javax.inject` | `@Inject` annotations for Dagger | `di/`  | Apache-2.0 | Planned bundled |
| `jakarta.inject` | Jakarta `@Inject` interop where required | `di/`  | Apache-2.0 / EPL (verify) | Planned bundled |
| protobuf (`com.google.protobuf:protobuf-javalite` + plugin) | Listen-together / backup / InnerTube binary payloads | `proto/`  | BSD-3-Clause | Planned bundled + plugin |
| Compose Multiplatform shared module (CMP) | Shared models/lyrics logic (`shared/`) | `shared/`  | Apache-2.0 | Planned |
| atomicfu (`kotlinx-atomicfu` + plugin) | Lock-free playback/queue state | `playback/`, queue state  | Apache-2.0 | Planned bundled + plugin |
| Poko (`dev.drewhamilton.poko` + plugin) | `@Poko` data classes for models | `data/Models.kt`  | Apache-2.0 | Planned bundled + plugin |
| kotlinx-serialization | Backup/import/lyrics JSON models | `data/PlaylistImport.kt`  | Apache-2.0 | Planned bundled |
| kotlinx-datetime | Streak day/timezone math, queue time estimates | streak/queue  | Apache-2.0 | Planned bundled |
| kotlinx-collections-immutable | Stable Compose lists (queue/lyrics) | `ui/*.kt`  | Apache-2.0 | Planned bundled |
| AndroidX Annotation (`androidx.annotation`) | `@Keep`, `@StringRes` etc. | throughout | Apache-2.0 | Planned bundled (compileOnly where annotation-only) |
| Error Prone / checker annotations (if adopted) | Compile-time checks | build files only | Apache-2.0 | Planned compileOnly/annotationProcessor, reason: checker, no runtime import |

## Color, icons

| Library | Feature | Code file | License | Status |
|---|---|---|---|---|
| MaterialKolor (`com.materialkolor:material-kolor`) | Dynamic/seed color schemes for glass UI | `ui/Theme.kt`  | MIT | Planned bundled |
| Material Color Utilities 6.1 (MCU) | HCT color science under MaterialKolor/dynamic color | `ui/Theme.kt`  | Apache-2.0 | Planned bundled |
| ColorUtils (AndroidX core graphics / material color utils) | Artwork color extraction helpers | `ui/Theme.kt` | Apache-2.0 | Bundled via core-ktx / planned explicit |
| Colormath (`com.github.ajalt.colormath:colormath`) | Poster/share color math, contrast | poster editor  | Apache-2.0 | Planned bundled |
| Lucide icons (ardasoyturk compose port, 2.0.7) | Cupertino-style line icons | `ui/Components.kt`  | ISC (Lucide) / MIT (port, verify) | Planned bundled |
| Simple Icons (ardasoyturk 2.0.7) | Spotify/Apple/YouTube brand icons in import/accounts | import screen  | CC0-1.0 (icons; trademarks remain owners') | Planned bundled |
| Material Symbols font | Variable icon font, filled/rounded axes | icon component  | Apache-2.0 | On-demand (font download, checksum-pinned) |
| Accompanist Drawable Painter 0.37.3 | Adaptive icon/drawable in About/splash | `ui/SettingsScreens.kt` | Apache-2.0 | Bundled; stale but user-mandated, CI build proves binary compatibility |
| Ionicons 8.0.8 | Library/now-playing outline icons | `ui/Screens.kt`, `ui/NowPlaying.kt` | MIT | Bundled; stale but user-mandated, CI build proves binary compatibility |

## Camera, QR, native, ML models

| Library / model | Feature | Code file | License | Status |
|---|---|---|---|---|
| CameraX (`androidx.camera:*`) | QR scan for share/import | QR screen  | Apache-2.0 | Planned bundled |
| ZXing (`com.google.zxing:core`) | QR encode/decode (share card, import) | QR screen  | Apache-2.0 | Planned bundled |
| libyuv (crow-misia 0.44 line, per-ABI `.so`) | Video frame conversion for share video/poster, ambient | native bridge  | BSD-3-Clause | Planned bundled (native, 16 KB aligned, per-ABI split) |
| ONNX Runtime (`com.microsoft.onnxruntime:onnxruntime-android`) | On-device inference runtime | ML features  | MIT | Planned bundled (native per ABI; universal size guarded in CI) |
| MODNet ONNX model (community export, pinned + SHA-256) | Portrait/artwork matting for poster/share | poster editor  | Apache-2.0 (MODNet; verify export) | On-demand model download |
| Real-ESRGAN ONNX model (community export, pinned + SHA-256) | Artwork upscale for poster/share; honest fallback if absent | poster editor  | BSD-3-Clause (Real-ESRGAN; verify export) | On-demand model download |
| Kuromoji IPADIC (`com.atilika.kuromoji:kuromoji-ipadic`) | Japanese lyrics tokenization/furigana/script help | lyrics  | Apache-2.0 (Kuromoji) + IPADIC license (verify) | On-demand (dictionary is heavy) |

Native policy: libyuv/ONNX `.so` files ship only in their ABI split
(universal contains all), must pass the 16 KB page-alignment check in
`scripts/ci/verify-apks.py`, and the universal APK size is reported on
every CI run.

## Equalizer data

| Data | Feature | Code file | License | Status |
|---|---|---|---|---|
| AutoEq headphone presets (`assets/autoeq_presets.json`, trimmed) | In-app EQ AutoEq presets | `eq/EqualizerManager.kt` | MIT (see `docs/AUTOEQ_LICENSE.txt`) | Bundled (trimmed); full database on-demand |

## Fonts (Auvalys font catalog)

Only Plus Jakarta Sans is bundled today (`res/font/plus_jakarta_sans.ttf`,
UI + lyrics default). The rest of the catalog is **on-demand**:
downloaded when the user picks the font in lyrics/poster settings,
checksum-pinned, cached, and removable from cache management. Each font
must have its license verified (OFL-1.1 unless noted) and shown in
Settings → Open-source licenses before it is offered.

| # | Font | Used for | License | Status |
|---|---|---|---|---|
| 1 | Plus Jakarta Sans | UI/lyrics/poster picker | OFL-1.1 | Bundled |
| 2 | Manrope | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 3 | Onest | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 4 | Hanken Grotesk | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 5 | Atkinson Hyperlegible Next | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 6 | Lexend | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 7 | Outfit | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 8 | Sora | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 9 | Urbanist | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 10 | Quicksand | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 11 | Comfortaa | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 12 | Lora | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 13 | Fraunces | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 14 | Crimson Pro | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 15 | Red Hat Mono | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 16 | Dancing Script | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 17 | Inter | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 18 | Nunito | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 19 | Bricolage Grotesque | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 20 | Caveat | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 21 | Rubik | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 22 | Poppins | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 23 | Montserrat | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 24 | DM Sans | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 25 | Figtree | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 26 | Space Grotesk | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 27 | Work Sans | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 28 | Josefin Sans | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 29 | Playfair Display | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 30 | Bebas Neue | UI/lyrics/poster picker | OFL-1.1 | On-demand |
| 31 | Pacifico | UI/lyrics/poster picker | OFL-1.1 | On-demand |

Font edge case (QA): picking a font that is not downloaded yet must show
a download state and fall back to Plus Jakarta Sans, never crash or block
lyrics/poster rendering.

## Lint policy tied to dependencies

Zero warnings includes Android lint: `GradleDependency`,
`UnusedResources`, `DefaultLocale`, `HardcodedText`, `ImpliedQuantity`
and `NewApi` findings fail CI (`warningsAsErrors` in the app module plus
the warning gate scanning lint XML). New dependencies must not introduce
any of these; unused resources from a library must be shrunk or the
dependency dropped.

## Catalog snapshot (aliases as in gradle/libs.versions.toml)

Snapshot verified against the catalog during coordinator integration.
Accompanist/Ionicons are stale but user-mandated and imported; the audit
allows them only with import evidence and the CI build must prove binary
compatibility. libyuv is crow-misia 0.44.0, Lucide/Simple Icons are
ardasoyturk 2.0.7, Material Symbols Rounded is an on-demand variable font
from google/material-design-icons, and the Kuromoji IPADIC dictionary is
excluded from the APK and downloaded on demand.

| Alias | Feature | License | Status |
|---|---|---|---|
| `androidx-appcompat` | AppCompat delegate, per-app locales, system EQ host activity | Apache-2.0 | Bundled |
| `androidx-datastore` | DataStore core under preferences | Apache-2.0 | Bundled |
| `androidx-camera-core` / `androidx-camera-camera2` / `androidx-camera-lifecycle` / `androidx-camera-view` | QR camera pipeline + preview | Apache-2.0 | Bundled |
| `androidx-room3-runtime` / `androidx-room3-compiler` / `androidx-sqlite-android` | Room3 database + KSP compiler + SQLite driver | Apache-2.0 | Bundled (compiler is ksp) |
| `material-components` | Material Components views (system EQ/panel interop, MCU 6.1 line to verify) | Apache-2.0 | Bundled |
| `kotlinx-serialization-json` / `kotlinx-serialization-protobuf` | Backup/import JSON + protobuf serialization | Apache-2.0 | Bundled |
| `cmp-runtime` / `cmp-foundation` | Compose Multiplatform runtime/foundation in shared KMP (StreakFlame Canvas) | Apache-2.0 | Bundled |
| `atomicfu` | Lock-free playback/queue state (+ atomicfu plugin) | Apache-2.0 | Bundled |
| `jetbrains-annotations` / `jspecify` / `checker-qual` / `error-prone-annotations` / `j2objc-annotations` / `jsr305` | Nullability/checker annotations, compileOnly, no runtime import expected | Apache-2.0 / MIT (jspecify) | Bundled compileOnly |
| `auto-value-annotations` / `auto-value` | `@AutoValue` models; processor is annotationProcessor, no runtime import expected | Apache-2.0 | Bundled |
| `guava` | Media3 session futures/lists | Apache-2.0 | Bundled |
| `dagger` / `dagger-compiler` / `javax-inject` / `jakarta-inject-api` | DI graph; compiler via KSP | Apache-2.0 | Bundled |
| `protobuf-javalite` / `protobuf-kotlin-lite` | Listen-together/backup payloads (+ protobuf plugin) | BSD-3-Clause | Bundled |
| `zxing-core` | QR encode/decode | Apache-2.0 | Bundled |
| `backdrop` / `shapes` | Liquid-glass backdrop blur + squircle shapes (kyant0) | Apache-2.0 (verify) | Bundled |
| `concentus` | Opus decode fallback | BSD-style (verify) | Bundled |
| `material-kolor` | Seed/dynamic color schemes | MIT | Bundled |
| `colormath` | Poster/share color math | Apache-2.0 | Bundled |
| `poko-annotations` | `@Poko` models (+ poko plugin) | Apache-2.0 | Bundled |
| `kuromoji-ipadic` | Japanese lyrics tokenization | Apache-2.0 + IPADIC | Tokenizer bundled; dictionary on-demand |
| `onnxruntime-android` | MODNet/Real-ESRGAN inference (models on-demand, pinned + checksum) | MIT | Bundled native per ABI |
| `icons-lucide` | Lucide line icons | ISC/MIT (verify port) | Bundled |
| `simple-icons` | Brand icons for import sources | CC0-1.0 icons | Bundled |
| Material Symbols Rounded font | Material Symbols glyph fallback | Apache-2.0 | On-demand font |
| `libyuv-android` | libyuv frame conversion, native per ABI, 16 KB aligned | BSD-3-Clause | Bundled native |
| `okio` | Cache/file IO | Apache-2.0 | Bundled |
| `accompanist-drawablepainter` | Drawable painter About/splash | Apache-2.0 | Bundled; stale user-mandated, CI compat proof |
| `ionicons` | Ionicons library/now-playing | MIT | Bundled; stale user-mandated, CI compat proof |
