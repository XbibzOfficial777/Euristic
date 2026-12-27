# Changelog

All notable changes to Euristic are documented here.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/);
versions follow [Semantic Versioning](https://semver.org/).

> Verified on commit f143f70: CI run 52033489789 and KVM run
> 52033489704 (API 35: 285 PASS / 4 WARN / 0 FAIL; API 29: 82 PASS /
> 3 WARN / 0 FAIL). See [docs/QA.md](docs/QA.md) for evidence and the
> honest manual-test limits (real account login, Android Auto head
> unit, lockscreen, physical device).

## [1.1.1] - 2026-12-27

### Fixed
- Streaming still failed on a real phone: every client in the old order
  (ANDROID_VR, IOS, ANDROID_MUSIC, WEB_REMIX) is now PO-token/cipher gated.
  Resolution now starts with VISIONOS direct audio and an IOS_PRODUCER
  muxed fallback, sends a coherent visitorData (body + header), rotates
  the visitor once on a bot wall, and maps playability reasons to specific
  localized errors. See docs/PLAYBACK-AUDIT.md.
- Error banner appeared in English on an Indonesian locale (startup reset
  AppCompat locales); blank language setting now follows the system.
- QR camera kept running after leaving the scanner; fixture deep links
  and widget control broadcasts were reachable by other apps in release;
  backups missed the Room database and DataStore settings.

### Added
- Settings > Diagnostics: last stream attempts per client (outcome,
  playability, HTTP code, itag, format) with copy button; no URLs,
  cookies or tokens.
- Deep KVM checks: diagnostics, rotation, large font, offline/online,
  process-death restore, back gesture, monkey stress.

### Changed
- Optimization audit (docs/AUDIT-OPTIMASI.md): locale resources trimmed to
  en/in/zh-CN, idle polling slowed (crossfade loop, UI tick), downloads
  use the stream persona user-agent.

## [1.1.0] - 2026-12-27

### Changed
- UI parity redesign matching the user's reference video/screenshots:
  near-black blue-gray #0D1114 theme with dynamic artwork tint by
  default (dynamic color off
  for chrome, one-time migration for existing installs), grouped settings
  index (Playback/Lyrics, Appearance/Dynamic Island & widget/Performance,
  General/Data, Music sources, Euristic info), grouped library list,
  compact liquid-glass navbar lens, reference-sized green glass toggles,
  black Dynamic Island pill that no longer covers screen titles, bare
  white Now Playing transport, left-aligned large lyrics by default, and
  no broken chip wrapping. See docs/UI-PARITY.md.

### Fixed
- Playback: every song failed to play. ANDROID_MUSIC answers
  LOGIN_REQUIRED for unauthenticated requests and the resolver broke out
  of the client loop on that verdict, never trying IOS/ANDROID_VR; the
  error was also swallowed (silent --:--, dead play button) and the
  quality badge was hard-coded. Now all clients are tried (VR/IOS
  first, signed-in WEB_REMIX last), head+tail probe with persona
  user-agent, service retries exclude the failing client, Now Playing
  shows an error banner with retry, and the badge/duration come from
  the actually resolved stream.
- Login: Connect opens the provider sign-in page directly (Google
  ServiceLogin for YouTube Music, accounts.spotify.com, Apple login);
  connected rows show the real profile photo and account name.

## [Unreleased]

### Added
- GitHub Actions only build/test/lint/KVM/release pipeline with a
  zero-warning gate, dependency-use audit, APK verification
  (package/ABI/versionCode/signing/16 KB alignment) and SHA256SUMS.
- Documentation: README in English, Bahasa Indonesia and Simplified
  Chinese; library mapping, references, QA checklist and release guide.

## [1.0.0] - 2026-12-27

First public release of Euristic, an original music app written from
scratch (package `com.app.euristic`). Metrolist and other projects in
[docs/REFERENCES.md](docs/REFERENCES.md) were feature/UX references only.

### Added
- Splash screen and a draggable liquid-glass bottom navbar
  (Beranda / Pustaka / Kamu plus a separate circular search button),
  liquid-glass toggle switches, Material 3 Expressive UI.
- Exactly three UI languages: Bahasa Indonesia, English, Simplified Chinese.
- Listening streak on Home; Now Playing with Audio/Video modes, quality
  badge and up-next bar; full queue screen (edit mode, drag reorder,
  swipe like/remove with undo, clear-queue confirmation, estimated start
  times, OLED-black ambient mode).
- Word/line-synced lyrics with provider fallback, complete lyrics
  settings with preview, multi-line selection copy/share, floating
  Dynamic Island-style lyrics pill, widget and lockscreen lyrics.
- Playlist import from Spotify, Apple Music and YouTube Music links with
  in-app login detection; local files and lawful FLAC playback;
  background playback that is not killed; Android Auto.
- Share song card/video/poster with a poster editor (ratios incl. 9:16,
  presets, layouts, tools) and a song-info sheet (stats, codec/bitrate,
  download size, views).
- Output/volume/listen-together/sleep-timer panel, glass song context
  menu (ambient mode, jump to chorus, radio), in-app equalizer with
  AutoEq presets plus the Android system EQ panel, cache management.
- Per-ABI signed APKs (arm64-v8a, armeabi-v7a, x86_64, x86) plus a
  universal APK, R8/minify/shrink-resources, versionCode base 100 with
  ABI offsets (universal 1000, armeabi-v7a 1001, arm64-v8a 1002,
  x86 1003, x86_64 1004).

### Verification
- CI run: TBD
- KVM emulator run (API 35, id-ID/en-US/zh-CN): TBD
- KVM fallback run (API 29): TBD
