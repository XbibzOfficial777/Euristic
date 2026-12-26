<p align="center"><img src="docs/assets/logo.png" alt="Euristic logo" width="160"></p>

# Euristic

**English** · [Bahasa Indonesia](README.id.md) · [简体中文](README.zh-CN.md)

[![CI](https://github.com/XbibzOfficial777/Euristic/actions/workflows/ci.yml/badge.svg)](https://github.com/XbibzOfficial777/Euristic/actions/workflows/ci.yml)
[![KVM emulator test](https://github.com/XbibzOfficial777/Euristic/actions/workflows/kvm.yml/badge.svg)](https://github.com/XbibzOfficial777/Euristic/actions/workflows/kvm.yml)
[![Release](https://github.com/XbibzOfficial777/Euristic/actions/workflows/release.yml/badge.svg)](https://github.com/XbibzOfficial777/Euristic/actions/workflows/release.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-orange.svg)](LICENSE)
[![Platform: Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-green.svg)](#install)

Euristic is an **original music app written from scratch** (package
`com.app.euristic`) with a liquid-glass interface, synced lyrics, playlist
import, local/FLAC playback, background playback and Android Auto.
Metrolist and the other projects credited in
[docs/REFERENCES.md](docs/REFERENCES.md) were feature and design
**references only — not code**. Euristic is not a fork or rebrand.

> **Status:** 1.0.0 is in preparation. Features below describe the intended
> scope; nothing is claimed tested until green GitHub Actions CI + KVM run
> IDs are recorded in [docs/QA.md](docs/QA.md) (currently **TBD**).
> Builds, tests, lint and debugging run **only in GitHub Actions**.

## Screenshots

Screenshots come from the KVM emulator workflow artifacts
(`euristic-kvm-api35-<run-id>`), in Indonesian, English and Simplified
Chinese, light and dark. They will be embedded here after the first green
KVM run — placeholder, run ID **TBD**:

| Home + streak | Navbar drag | Now Playing | Lyrics |
|---|---|---|---|
| TBD | TBD | TBD | TBD |

| Queue | Poster editor | Settings | Equalizer |
|---|---|---|---|
| TBD | TBD | TBD | TBD |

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

## Install

Download from [GitHub Releases](https://github.com/XbibzOfficial777/Euristic/releases)
and verify with `SHA256SUMS` (`sha256sum -c SHA256SUMS`).

| APK | Who should install it |
|---|---|
| `Euristic-1.0.0-arm64-v8a.apk` | Most modern phones, **including Redmi Note 13** |
| `Euristic-1.0.0-armeabi-v7a.apk` | Older 32-bit ARM phones |
| `Euristic-1.0.0-x86_64.apk` | Emulators and x86_64 tablets |
| `Euristic-1.0.0-x86.apk` | Old x86 emulators/devices |
| `Euristic-1.0.0-universal.apk` | Any device (larger download) |

Requires Android 8.0 (API 26) or newer. Split APKs carry versionCode
1001–1004 (base 100 + ABI offset); universal is 1000, so updating between
split and universal works in the documented direction — see
[docs/RELEASE.md](docs/RELEASE.md).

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

Every library/model/font/icon is mapped to a feature and code file in
[docs/LIBRARIES.md](docs/LIBRARIES.md) — nothing may sit idle (CI audits
this). Heavy models (ONNX MODNet/Real-ESRGAN, Kuromoji IPADIC) and most
of the 30-font catalog are **on-demand downloads** to keep the APK light.
Summary: Compose Material 3, Media3, Coil, OkHttp, DataStore, Room3,
Dagger, protobuf, CameraX + ZXing + libyuv, ONNX Runtime, MaterialKolor,
Lucide/Simple Icons/Material Symbols, AutoEq data.

## Credits & references

Feature/UX references and data credits (Vivi-music, Metrolist,
ArchiveTune, Monochrome, AutoEq, InnerTube-style clients, Kurl/Redomi-style
link resolution, lyrics providers) are listed in
[docs/REFERENCES.md](docs/REFERENCES.md). Reference does not mean copied
code.

## License

Euristic's original code is [MIT](LICENSE). Third-party libraries, models,
fonts and data keep their own licenses — see
[docs/LIBRARIES.md](docs/LIBRARIES.md) and Settings → Open-source licenses
in the app.
