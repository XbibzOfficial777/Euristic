# QA

Source of truth: [SPEK-EURISTIC.md](SPEK-EURISTIC.md). Every spec item must
be checked here with a GitHub Actions run ID/screenshot, or reported as an
honest blocker in the final report. No spec item may silently disappear.
 checklist

Every check needs evidence: a GitHub Actions **run ID** and, for UI
checks, the **screenshot artifact name** from the KVM workflow
(`euristic-kvm-api35-<run-id>` / `euristic-kvm-api29-<run-id>`, files in
`screenshots/`, machine-readable results in `checks.tsv`). Status starts
as **TBD**; a check is only ✅ with a green run ID recorded. Builds,
tests, lint, KVM and debugging run **only in GitHub Actions**.

Fixture contract for the UI code: screens must be reachable in KVM via
`euristic://fixture/<screen>` deep links and/or stable
`testTag`/`contentDescription` values. Screens: `language`, `cache`,
`licenses`, `import`, `import-youtube`, `import-spotify`,
`import-apple`, `import-invalid`, `import-private`, `import-large`,
`import-preview`, `import-confirm`, `equalizer`, `font`, `qr`, `settings`, `lyrics`,
`lyrics-settings`, `now-playing`, `now-playing-video`, `output`,
`song-context`, `share`, `poster-editor`, `poster-export`, `song-info`,
`dynamic-island`, `queue`, `queue-edit`, `queue-clear`, `ambient`,
`local-playback`. Until a fixture exists the KVM script records WARN
(visible, not silent); `STRICT_UI=1` turns WARN into FAIL.

## 1. Build gates (CI)

| ID | Check | Run ID | Screenshot/artifact | Status |
|---|---|---|---|---|
| CI-01 | Unit tests pass (`test`) | TBD | `euristic-ci-reports-<id>` | TBD |
| CI-02 | Lint zero warnings incl. GradleDependency/UnusedResources/DefaultLocale/HardcodedText/ImpliedQuantity/NewApi | TBD | lint XML in reports | TBD |
| CI-03 | Zero-warning gate: Kotlin/Gradle/R8/lint/Actions anchored patterns, allowlist empty | TBD | `ci-out/gradle.log` | TBD |
| CI-04 | Toolchain smoke: Poko/atomicfu/KSP/Room3/Dagger/protobuf/CMP shared pair up (strict on release) | TBD | `dependency-audit.md` | TBD |
| CI-05 | Dependency audit: no idle catalog entry; compileOnly/annotationProcessor/plugin/on-demand distinguished; Accompanist/Ionicons genuinely used (audit-enforced) | TBD | `dependency-audit.md` | TBD |
| CI-06 | 5 APKs verified: package/label/version, ABI native libs, versionCode 1000–1004, v2+v3+v4 signature (explicit .idsig), zipalign + 16 KB `.so` alignment, sizes (universal reported) | TBD | `apk-verify.txt` | TBD |
| CI-07 | Fork PR (no secrets) builds unsigned and still verifies; partial secrets fail fast; release with empty secrets fails fast | TBD | CI log | TBD |
| CI-08 | R8/minify/shrink on; mapping file archived | TBD | reports artifact | TBD |

## 2. KVM core (API 35 full, API 29 fallback)

| ID | Check | Run ID | Screenshot | Status |
|---|---|---|---|---|
| KVM-01 | Install debug APK (fast test build, no R8), launch, process alive, no FATAL/ANR/process-death in logcat | TBD | `*_00_splash`, `*_01_home_streak` | TBD |
| KVM-02 | Splash screen shown then home | TBD | `*_00_splash` | TBD |
| KVM-03 | Navbar 3 tabs (Beranda/Pustaka/Kamu) + separate circular search button; drag lens left/right with magnification/chromatic edge | TBD | `*_02_navbar_drag_right`, `*_03_navbar_drag_left` | TBD |
| KVM-04 | Each tab + search opens | TBD | `*_11_tab`…`*_20_search` | TBD |
| KVM-05 | Liquid-glass switches render/toggle in settings | TBD | `*_39_liquid_glass_switch` | TBD |
| KVM-06 | API 29 (26–30 range): liquid-glass fallback, no AGSL crash | TBD | api29 artifact | TBD |
| KVM-07 | API 31+: AGSL path used | TBD | api35 artifact | TBD |
| KVM-08 | Navbar/settings/lyrics in id-ID, en-US, zh-CN | TBD | per-locale `id_ID_*`, `en_US_*`, `zh_CN_*` | TBD |
| KVM-09 | Navbar/settings/lyrics light + dark | TBD | `*_40_*_dark`, `*_41_*_light`, `*_51/52_lyrics_*` | TBD |

## 3. Home, streak, Now Playing, queue

| ID | Check | Run ID | Screenshot | Status |
|---|---|---|---|---|
| HOME-01 | Listening streak flame + count on Beranda | TBD | `*_01_home_streak` | TBD |
| HOME-02 | Streak across day change and timezone change; restored after backup/restore | TBD | TBD | TBD |
| NP-01 | Now Playing Audio mode + quality badge + up-next bar | TBD | `*_60_now_playing_audio` | TBD |
| NP-02 | Now Playing Video mode; video does not autoplay on metered network | TBD | `*_61_now_playing_video` | TBD |
| NP-03 | Output/volume panel, sleep timer | TBD | `*_62_output_panel` | TBD |
| NP-04 | Listen together: honest limit message when no server; no fake sync claim | TBD | `*_62_output_panel` | TBD |
| NP-05 | Glass song context menu: ambient, jump to chorus (ke reff), radio, queue actions, similar | TBD | `*_63_song_context` | TBD |
| Q-01 | Queue normal: source/repeat subtitle, shuffle/repeat, played history collapsible, now-playing marker | TBD | `*_70_queue` | TBD |
| Q-02 | Estimated start times correct in id-ID/en-US/zh-CN formats; updates with repeat/shuffle/speed change | TBD | `*_70_queue` per locale | TBD |
| Q-03 | Queue edit mode: multi-select, drag reorder (incl. fast drag), bulk actions | TBD | `*_71_queue_edit` | TBD |
| Q-04 | Clear-queue confirmation keeps current song | TBD | `*_72_queue_clear_confirm` | TBD |
| Q-05 | Swipe like/unlike; swipe remove + undo restores position | TBD | `*_73_queue_swipe_like`, `*_74_queue_swipe_remove_undo` | TBD |
| Q-06 | Edge: empty queue, single song, removing current song, reorder while playing | TBD | TBD | TBD |
| Q-07 | OLED-black ambient mode from queue/now playing | TBD | `*_75_oled_ambient` | TBD |

## 4. Lyrics

| ID | Check | Run ID | Screenshot | Status |
|---|---|---|---|---|
| LYR-01 | Word-timed → line-synced → plain fallback chain; source/timing shown, changeable | TBD | `*_50_lyrics` | TBD |
| LYR-02 | Full lyrics settings + live preview: line/chat style, alignment, duet sides, font size/spacing, follow/dim/pause-dots, tap-to-seek, fullscreen, cover/lockscreen, other-language script/translation | TBD | `*_53_lyrics_settings` | TBD |
| LYR-03 | Edge: duet lines, chat style, alignment variants, very large font (no clipping/overlap) | TBD | TBD | TBD |
| LYR-04 | Multi-line selection copy/share | TBD | `*_54_lyrics_selection` | TBD |
| LYR-05 | Dynamic Island floating pill; overlay permission asked, never forced (appop not pre-granted) | TBD | `*_67_dynamic_island`, checks.tsv | TBD |
| LYR-06 | Widget shows playback/lyrics; provider registered | TBD | dumpsys-appwidget | TBD |
| LYR-07 | Lockscreen lyrics: emulator keyguard attempt recorded honestly; real lockscreen needs physical device | TBD | `85_lockscreen_attempt` | TBD |

## 5. Settings, accounts, import, cache, fonts, QR

| ID | Check | Run ID | Screenshot | Status |
|---|---|---|---|---|
| SET-01 | Settings structure incl. music-source accounts section | TBD | `*_30_settings`, `*_31_settings_scrolled` | TBD |
| SET-02 | Language switch id/en/zh applies without restart loop | TBD | `*_32_language` | TBD |
| SET-03 | Cache management: sizes, limits, clear (downloads kept), delete downloads confirm | TBD | `*_33_cache` | TBD |
| SET-04 | Open-source licenses list matches docs/LIBRARIES.md | TBD | `*_34_licenses` | TBD |
| IMP-01 | Import fixture screens per service: YouTube Music, Spotify, Apple Music | TBD | `*_35a_import_youtube`, `*_35b_import_spotify`, `*_35c_import_apple` | TBD |
| IMP-02 | Paste valid link → preview with matched count → confirm saves playlist | TBD | `*_35h_import_preview`, `*_35i_import_confirm` | TBD |
| IMP-03 | Paste invalid/garbage link → clear error, no crash, no empty playlist created | TBD | `*_35d_import_invalid` | TBD |
| IMP-04 | Private playlist link → honest private/login-required message, no fake import | TBD | `*_35e_import_private` | TBD |
| IMP-05 | Large playlist → progress shown (matched x/y), cancel stops cleanly and saves nothing partial | TBD | `*_35f_import_large`, `*_35g_import_cancelled` | TBD |
| IMP-06 | Duplicates counted and missing/unmatched tracks listed in preview, not silently dropped | TBD | `*_35h_import_preview` | TBD |
| IMP-07 | Unit fixture gate in CI: parser+matcher tests for 3 services covering valid/invalid/private/large/duplicate/missing + progress/cancel + preview/confirm (`scripts/ci/import-fixture-gate.py`) | TBD | CI log | TBD |
| IMP-08 | Login detection from in-app session only; honest note that other apps' logins cannot be read | TBD | `*_35_accounts_import` | TBD |
| IMP-09 | **Manual only**: real Spotify/Apple/YouTube login + private playlist import on a physical device with the user's own accounts. CI/emulator cannot and must not fake this; record device, date, result here | manual | manual screenshot | TBD |
| FNT-01 | Font picker (30-font catalog); not-yet-downloaded font downloads or falls back, never crashes | TBD | `*_37_font` | TBD |
| QR-01 | QR fixture: scan/share QR screen opens, camera permission flow sane | TBD | `*_38_qr` | TBD |

## 6. Equalizer — CRITICAL gate (not optional)

| ID | Check | Run ID | Screenshot | Status |
|---|---|---|---|---|
| EQ-01 | EQ screen opens; band sliders, preset, AutoEq visible | TBD | `84_eq_before` | TBD |
| EQ-02 | Change band + preset + AutoEq selection; UI reflects change | TBD | `85_eq_after_band_preset_autoeq` | TBD |
| EQ-03 | Tap **Equalizer bawaan Android** (system EQ): panel opens, screenshot, back returns to Euristic | TBD | `86_system_eq_panel_or_fallback`, `87_eq_returned` | TBD |
| EQ-04 | If emulator/device has no system panel: fallback message verified, app stays foreground, no crash | TBD | `86_system_eq_panel_or_fallback` | TBD |
| EQ-05 | Logcat clean across the whole EQ flow (final crash/ANR gate) | TBD | `logs/logcat.txt` | TBD |

EQ-01…EQ-05 are FAIL (not WARN) in `scripts/ci/kvm-test.sh`.

## 7. Share, poster editor, song info

| ID | Check | Run ID | Screenshot | Status |
|---|---|---|---|---|
| SH-01 | Share sheet: song card / video / poster options | TBD | `*_64_share` | TBD |
| POS-01 | Poster editor: presets, layouts, toolbar (background/glass/light/film/text/sticker/song), ratios incl. 9:16 | TBD | `*_65_poster_editor` | TBD |
| POS-02 | Poster export fixture: exported file exists, is PNG/JPEG, dimensions + size verified by script | TBD | `80_poster_export`, checks.tsv `poster-export-file` | TBD |
| POS-03 | Edge: empty artwork, storage full on export, font not downloaded, Real-ESRGAN model absent → honest fallback, no crash | TBD | TBD | TBD |
| INFO-01 | Song-info sheet: personal play/like/library stats, codec/bitrate/sample-rate, download size, YouTube Music views, copy link, description, edit local metadata | TBD | `*_66_song_info` | TBD |

## 8. Playback, background, Android Auto

| ID | Check | Run ID | Screenshot | Status |
|---|---|---|---|---|
| PB-01 | Local playback fixture (pushed WAV) plays; media session PLAYING | TBD | `81_local_playback`, `82_local_playing` | TBD |
| PB-02 | Background: HOME keeps process + foreground service + notification; playback not killed | TBD | `83_background_home`, dumpsys logs | TBD |
| PB-03 | Android Auto descriptor + media library service in dumpsys package (no head unit in emulator — stated honestly) | TBD | `logs/dumpsys-package.txt` | TBD |
| PB-04 | Lawful FLAC local playback; no DRM/paywall circumvention claims | TBD | TBD | TBD |
| PB-05 | Data-saver/metered policy: quality drops, video off, downloads Wi-Fi only option | TBD | TBD | TBD |

## 9. Release

| ID | Check | Run ID | Screenshot/artifact | Status |
|---|---|---|---|---|
| REL-01 | Release only after CI + KVM green on same commit | TBD | release run | TBD |
| REL-02 | Draft → asset validation (exact 5 APK + 5 .apk.idsig + SHA256SUMS) → publish; only publish job has contents:write | TBD | release run | TBD |
| REL-03 | SHA256SUMS verifies; arm64-v8a noted for Redmi Note 13 in notes (EN/ID/ZH) | TBD | release page | TBD |
| REL-04 | Update split→split and universal→split; split→universal downgrade refusal documented | TBD | docs/RELEASE.md | TBD |

## Debugging rounds

One row per fix round. Debugging happens from GitHub Actions logs and
KVM artifacts only (no local builds).

| Round | Date | Failing run ID | Symptom (log/screenshot) | Root cause | Fix commit | Verifying run ID | Status |
|---|---|---|---|---|---|---|---|
| 1 | 2026-12-27 | CI 52002495769 / KVM 52002495766 | lintVitalRelease 5× FullBackupContent: exclude downloads/secrets "not in an included path" | Exclude elements outside included paths | c293cc9 (exclude-by-omission: only sharedpref + file library/ included) | CI 52010872149 | Fixed; superseded by round 2 |
| 2 | 2026-12-27 | CI 52010872149 | Zero-warning gate: 314 warnings = 157 lint errors ×2 variants (UnsafeOptIn 56, UseKtx 35, PluralsCandidate 26, RestrictedApi 19, …) | Lint debt across playback/UI/resources | c18ac95 (root fixes, 38 files) | CI 52012569283 | Fixed; superseded by round 3 |
| 3 | 2026-12-27 | CI 52012569283 → 52014310924 | Media3 UnstableApi opt-in compile/lint cascade (marker annotation, not RequiresOptIn) | @OptIn no-op; whole-object @UnstableApi propagates to call sites | 1e1a308, 00f0403, 612fdf2 (scoped members + targeted SuppressLint at containment boundaries) | CI 52015392363 | Fixed; superseded by round 4 |
| 4 | 2026-12-27 | CI 52015392363 | APK verify: minSdk parse empty + v4 not verified (10 problems) | apksigner needs explicit --v4-signature-file .idsig; badging key is minSdkVersion | c62d932 | CI 52016257747 ✅ (184 unit tests, 0 failures) | Fixed |
| 5 | 2026-12-27 | KVM 52016257808 | Launch crash both APIs: "MutableState containing Main cannot be saved" (rememberSaveable Route sealed type; Set<Int> queue selection same class) | No Saver for Route/Set | 903804c (RouteSaver String encoding, listSaver) | KVM 52018080543 (launch PASS; new failures round 6) | Fixed |
| 6 | 2026-12-27 | KVM 52018080543 | API35 219 PASS/55 WARN/6 FAIL; API29 64/14/2. EQ gate FAIL; lyrics SIGSEGV RenderThread stack overflow; circular sheets (extraLarge percent=50); lens hides selected tab; battery dialog first launch; fixture alias gaps | NowPlaying glass drew the layerBackdrop recording itself (cyclic RenderNode); theme shape; z-order; prompt timing | a06ed36 | KVM 52021036562 (231 PASS, crash gone) | Fixed |
| 7 | 2026-12-27 | KVM 52021036562 → 52031171104 | EQ system-button/panel gate FAIL rounds; testTag keywords never matched dumps; cold-start ANR; MusicFX panel closes ~1s | testTagsAsResourceId missing; button buried below AutoEq; stale audio session; emulator MusicFX behavior | b740f18, 3a6cfd4, 6eae7d1, 6444ff5, f143f70 | CI 52033489789 ✅ + KVM 52033489704 ✅ (API35 285 PASS/4 WARN/0 FAIL, API29 82/3/0) | Fixed |


## Build rule (2026-12-27)

Test builds are DEBUG and fast: CI runs `testDebugUnitTest lintDebug
assembleDebug`, KVM installs the debug APK — R8/minify/shrink/crunch are
OFF for debug. Only the release workflow builds `assembleRelease` with
R8 full mode + minify + shrinkResources + PNG crunch ON, per-ABI +
universal, signing v2+v3+v4 + .idsig, verified by verify-apks.py.
Release still gates on CI + KVM green first.

## v1.1.0 runs

- CI debug fast build: 52054290136 success (2m20s), 52055166186 success,
  52058106948 success. Release-mode CI before: 52052205379 (8m10s).
- KVM debug: 52055166247 API 29 success, API 35 299 PASS/7 WARN/3 FAIL
  (direct-login dump check, fixed); local playback PASS, stream WARN
  (datacenter LOGIN_REQUIRED, banner shown).
- Stream probe: 52045938576, 52047313082 — all clients bot/login gated
  from GitHub IPs; real-network stream proof needs a residential IP.
