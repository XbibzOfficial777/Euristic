<p align="center"><img src="assets/logo.png" alt="Euristic logo" width="160"></p>

# Euristic

**English** · [Bahasa Indonesia](README.id.md) · [简体中文](README.zh-CN.md)

<p align="center">
  <a href="https://github.com/XbibzOfficial777/Euristic/actions/workflows/ci.yml"><img src="https://github.com/XbibzOfficial777/Euristic/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="https://github.com/XbibzOfficial777/Euristic/actions/workflows/kvm.yml"><img src="https://github.com/XbibzOfficial777/Euristic/actions/workflows/kvm.yml/badge.svg" alt="KVM emulator test"></a>
  <a href="https://github.com/XbibzOfficial777/Euristic/actions/workflows/release.yml"><img src="https://github.com/XbibzOfficial777/Euristic/actions/workflows/release.yml/badge.svg" alt="Release"></a>
  <a href="https://github.com/XbibzOfficial777/Euristic/releases"><img src="https://img.shields.io/github/v/release/XbibzOfficial777/Euristic?label=release" alt="Latest release"></a>
  <a href="https://github.com/XbibzOfficial777/Euristic/releases"><img src="https://img.shields.io/github/downloads/XbibzOfficial777/Euristic/total?label=downloads" alt="Downloads"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-orange.svg" alt="License: MIT"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-green.svg" alt="Android 8.0+ (API 26)">
  <img src="https://img.shields.io/badge/Kotlin-2.5-7F52FF.svg" alt="Kotlin 2.5">
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4.svg" alt="Jetpack Compose Material 3">
</p>

Euristic is an **original music app written from scratch** (package
`com.app.euristic`) by Xbibz Official, with a liquid-glass interface,
synced lyrics, playlist import, local/FLAC playback, background playback
and Android Auto.

> **Latest release: 1.1.2.** Builds, tests, lint and debugging run
> **only in GitHub Actions**; a release is published only after the CI
> and KVM emulator gates pass on the same commit.

## Features

- **Liquid-glass UI** — splash screen, draggable glass-lens bottom navbar
  (Beranda / Pustaka / Kamu + separate circular search button),
  liquid-glass toggle switches, Material 3 Expressive, light/dark,
  AGSL effects on API 31+ with a graceful fallback on API 26–30.
- **Exactly three languages** — Bahasa Indonesia, English, Simplified Chinese.
- **Home & streak** — listening streak flame, recent/favorites/local rows.
- **Now Playing** — Audio/Video modes (video stays off on metered
  networks unless allowed), quality badge, up-next bar, sleep timer.
- **Queue** — source/repeat subtitle, shuffle/repeat, collapsible played
  history, now-playing marker, estimated start times, clear-queue
  confirmation that keeps the current song, multi-select edit mode with
  drag reorder and bulk actions, swipe like/unlike and remove with undo,
  OLED-black ambient mode.
- **Lyrics** — word-timed → line-synced → plain fallback chain across
  providers; full settings (line/chat style, alignment, duet sides, font
  size/spacing, follow/dim/pause-dots, tap-to-seek, fullscreen,
  cover/lockscreen lyrics, other-language script/translation) with live
  preview; multi-line selection copy/share; Dynamic Island-style floating
  lyrics pill (overlay permission is asked, never forced), widget and
  lockscreen lyrics.
- **Import & accounts** — Spotify, Apple Music and YouTube Music playlist
  links with in-app login detection (Android cannot read another app's
  login; detection uses the session inside Euristic), QR/link sharing.
- **Playback** — local files and lawful FLAC, downloads, cache
  management, data-saver quality policy, background playback that is not
  killed, Android Auto, home-screen widget.
- **Equalizer** — in-app EQ with AutoEq headphone presets, bass/virtualizer/
  loudness, plus a button to Android's built-in system EQ panel with an
  honest fallback message when a device has none.
- **Share & poster** — song card/video/poster sharing; poster editor with
  ratios (incl. 9:16 story), ready-made styles, card layouts and
  background/glass/light/film/text/sticker/song tools; song-info sheet
  with personal stats, codec/bitrate/sample-rate, download size and views.
- **Song context menu** — glass menu with ambient mode, jump to chorus,
  radio, queue actions and similar songs.
- **Output panel** — output/volume, listen-together (limits are stated
  honestly when no server is available) and sleep timer.
- **Podcasts & video** — podcast search and episode playback; Audio/Video
  modes stay in sync, with adaptive (Auto) video quality by default.
- **Backup** — export/import as a single `.euristic` file (maximum
  compression); older JSON backups still import.
- **Built-in auto-update** — checks for new releases in real time
  without restarting the app, downloads the APK matching your device
  architecture with resume support (leaving the app or losing connection
  does not restart the download), verifies SHA-256 and the signing
  certificate before installing, shows progress in a notification, and
  deletes the downloaded APK automatically once the new version is
  installed.

## Install

Download from [GitHub Releases](https://github.com/XbibzOfficial777/Euristic/releases)
and verify with `SHA256SUMS` (`sha256sum -c SHA256SUMS`).

| APK | Who should install it |
|---|---|
| `Euristic-1.1.2-arm64-v8a.apk` | Most modern phones, **including Redmi Note 13** |
| `Euristic-1.1.2-armeabi-v7a.apk` | Older 32-bit ARM phones |
| `Euristic-1.1.2-x86_64.apk` | Emulators and x86_64 tablets |
| `Euristic-1.1.2-x86.apk` | Old x86 emulators/devices |
| `Euristic-1.1.2-universal.apk` | Any device (larger download) |

Requires Android 8.0 (API 26) or newer. Split APKs carry versionCode
1121–1124 (base 112 × 10 + ABI offset); universal is 1120, so a universal
install can always update to its ABI split. After the first install, the
built-in auto-update keeps Euristic current on its own — manual downloads
are only needed for a fresh install.

## How it is built

No local builds. GitHub Actions runs everything:

| Workflow | What it does |
|---|---|
| [`ci.yml`](.github/workflows/ci.yml) | JDK 21, SDK platform 37.1 + build-tools 37.0.0, unit tests, lint, R8/minify/shrink release splits, **zero-warning gate**, dependency-use audit, APK verification |
| [`kvm.yml`](.github/workflows/kvm.yml) | KVM emulator API 35 (full, 3 locales, light/dark, screenshots + logcat crash/ANR gate) and API 29 (liquid-glass fallback) |
| [`release.yml`](.github/workflows/release.yml) | CI + KVM must be green, then signed splits, SHA256SUMS, draft → validate assets → publish |

Toolchain: Gradle wrapper 9.9.4, AGP 9.5.3, Kotlin 2.5,
compileSdk 37.1, targetSdk 37, minSdk 26.

## Libraries

Every library/model/font/icon is mapped to a feature and code file —
nothing may sit idle (CI audits this; the non-import mapping rows the
audit checks live in
[scripts/ci/library-mapping.md](scripts/ci/library-mapping.md)).
Heavy models (ONNX MODNet/Real-ESRGAN, Kuromoji IPADIC) and most of
the 30-font catalog are **on-demand downloads** to keep the APK light.
Summary: Compose Material 3, Media3, Coil, OkHttp, DataStore, Room3,
Dagger, protobuf, CameraX + ZXing + libyuv, ONNX Runtime, MaterialKolor,
Lucide/Simple Icons/Material Symbols, AutoEq data.

## Architecture

Single-module Kotlin + Jetpack Compose (Material 3 Expressive) app.
Playback runs on Media3 ExoPlayer in a foreground media-session service
(background playback, Android Auto, widget). State lives in Room and
DataStore; heavy assets (ONNX models, Kuromoji IPADIC, most fonts)
download on demand instead of bloating the APK. The built-in updater
checks GitHub Releases, downloads the APK matching the device ABI with
resumable transfers, verifies size, SHA-256, package, versionCode and
signing certificate, installs via PackageInstaller, and deletes the
downloaded APK once the new version is installed. Release builds are
R8-minified, resource-shrunk and split per ABI plus universal, signed
v2+v3+v4, and published only after zero-warning CI and KVM emulator
gates pass on the same commit.

## Contributing

Issues and pull requests are welcome. Keep changes small and verified:
CI enforces zero warnings (Kotlin, lint and a warning gate), unit tests,
a dependency-use audit and KVM emulator checks. Exactly three UI
languages (Indonesian, English, Simplified Chinese) — new strings land
in all three. Never commit secrets, keystores or session cookies.

## License

Euristic's original code is [MIT](LICENSE). Third-party libraries, models,
fonts and data keep their own licenses — see Settings → Open-source
licenses in the app.
