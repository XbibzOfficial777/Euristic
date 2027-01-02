# Changelog

All notable changes to Euristic are documented here.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/);
versions follow [Semantic Versioning](https://semver.org/).


## [1.1.9] - 2027-01-02

### Added
- Seasonal themes inside the app, eight of them: Natal (18–26 Dec),
  Tahun Baru (27 Dec–6 Jan), Imlek (H−3..H+7), Ramadan (Hijri
  month 9), Idul Fitri (1–3 Syawal), Valentine (12–14 Feb),
  Kemerdekaan RI (10–17 Aug, Indonesia only), and Halloween
  (28–31 Oct). Ramadan/Idul Fitri follow the Hijri calendar, not a
  hard-coded year.
- Seasonal timing syncs to your timezone plus network/server time
  (offset from the Euristic server's own clock, device clock as
  fallback); country comes from timezone/locale — no GPS
  permission. Themes switch by themselves at midnight and on
  resume. Settings → Tampilan has Otomatis/Mati plus a manual
  preview chip for every theme.
- New Year fireworks at website quality: rockets rise with a spark
  tail and burst into ring/willow/ball sparks with trails, drag,
  gravity, fade and end-of-life twinkle, in copper/gold/red over
  the Nocturnal Vinyl Copper base. The other seasons were raised
  to the same level (layered Natal snow and string lights, Imlek
  lanterns, Ramadan/Idul Fitri meteors, Valentine hearts,
  Kemerdekaan confetti, Halloween fog and bats).
- Seasonal decoration lives in the background layer only — behind
  content, artwork and video, never on top of them. It stops
  entirely during fullscreen video, fully-open Now Playing, poster
  editor, ambient mode and QR routes, freezes during the Now
  Playing morph, honors reduce-motion, and idles in the
  background to save resources.

### Fixed
- Now Playing flicker on open/close/drag: the first frame is no
  longer empty, mini-player/navbar no longer double-fade or pop
  over the sheet, the Beranda header no longer shows through, the
  title no longer doubles, and predictive back drives the same
  single morph. The seekbar and seasonal canvas no longer
  re-record the whole screen every frame, artwork is prewarmed at
  Now Playing size, and Beranda animations freeze behind the open
  sheet.
- Feedback admin is alive again: the v1.1.8 deploy had let the
  update server claim the euristic domain, so /admin/feedback and
  the feedback/integrity APIs returned 404. The euristic server is
  the sole owner again, and CI now checks the admin page and API
  on every deploy and release so this cannot regress silently.

## [1.1.8] - 2027-01-01

### Added
- Nocturnal Vinyl Copper design: warm espresso/copper palette, serif
  display type, solid tonal surfaces and hairlines. Liquid glass is
  removed entirely; the navbar slider stays draggable as a solid
  copper pill. Beranda/Pustaka/Kamu/Pencarian keep plain dark
  backgrounds with no blur.
- Landscape layouts: left rail navigation, full-width mini-player
  bar with a dock that never overlaps content, two-panel Now Playing
  (artwork/lyrics/video left, controls right), centered queue sheet,
  right-side song menu, aligned "Selera kamu" cards.
- Lyrics settings panel (Aa): Lirik sheet plus Atur lirik tabs —
  Bahasa (translation toggle, target language, romanization), Waktu
  (per-song timing offset ruler, tap-when-line-starts correction,
  per-line timing repair), Versi (real version count across all
  providers, pick a version, search with other words, write your own
  lyrics, reconnect), Tampilan (Baris/Chat style, left/center/right
  alignment, duet on two sides, per-word/per-line, font size).
  Everything is real, no simulated options.
- More lyrics sources, per-word first with automatic per-line/plain
  fallback: Paxsenix NetEase word karaoke and a Deezer ISRC resolver
  that unlocks lrc.red word-timed TTML for songs whose YouTube
  metadata has no ISRC (e.g. Menari-nari now gets per-word lyrics).
- Fullscreen video controls: double-tap left/right seeks -/+5
  seconds with an indicator, tap shows/hides controls (auto-hide
  after 3 seconds, exit button included), big center play/pause,
  video settings (quality) top-right.
- Import cancel confirmation with wavy Material 3 Expressive
  progress; QR scan preview no longer covers its subtitle.
- Kilas Balik recap hero and story viewer in the copper palette.
- Followed-artist release notifications now sync from the connected
  Apple Music / YouTube Music accounts; the same artist on both
  providers is followed once (dedupe by id and normalized name), and
  syncing never notifies for old releases.

### Changed
- Spotify login removed; importing a playlist from a Spotify URL
  still works without login.
- Lyrics animation rebuilt around one animated focus value (Mochi
  Music concept, original implementation): every line brightens,
  dims and glides together in a single spring motion — no
  stretch-then-catch-up, no stiff slide. Active line sits near the
  top.
- Toggle thumb stretches again when pressed and held, without the
  shadow/ghosting behind it.
- Now Playing minimize/predictive-back slides down as a sheet
  following the finger instead of squashing flat over the navbar.

### Fixed
- Video actually shows inline (artwork/background no longer cover
  the picture), follows track changes instead of keeping the
  previous song's video, and fullscreen truly fills the screen
  after rotation with the correct aspect ratio — no squashed
  (gepeng) picture, anamorphic pixel ratio honored.
- Lyrics sync is realtime: position drift correction tightened
  (250ms to 16ms), no snap-back to stale ticks, 150ms output lead;
  per-line and per-word timing verified across multiple songs and
  providers (consistent within 200ms).
- Lag reduced: image pipeline bounded (fetch/decode caps, no
  crossfade, smaller card/seed decoding, pager neighbours not
  composed), per-row render layers and pointer trackers removed,
  overdraw trimmed, chrome no longer samples a full-screen backdrop
  on MEDIUM/LOW tiers.
- Search: cancelling a search (chip switch/retype) no longer shows
  a failure snackbar; all search categories verified live including
  podcasts.
- Anti-mod warning screen redesigned in solid tonal copper.
- Dead code and dead naming swept (liquid-glass/Atelier leftovers);
  only genuinely used libraries remain.

## [1.1.7] - 2026-12-31

### Added
- Drag the "Setelah ini" bar up to open the queue and down to close
  it, following your finger.
- iPhone-style liquid-glass confirmation dialogs.

### Fixed
- Spotify login no longer stalls on a black screen on real devices.
- Navbar lens protrudes like the reference with chromatic rim
  refraction; predictive back reveals the previous page instead of a
  stiff square; quick taps on song-menu rows (Masukkan ke playlist,
  Pustaka) register even with slight finger drift.
- Lighter and smoother: fewer glass shader passes, duplicate
  animations removed, baseline/startup profiles, 60Hz frame budget.
- Feedback ticket realtime now runs on the Euristic server itself
  (token-validated WebSocket); the Firebase mirror is retired.

## [1.1.6] - 2026-12-30

### Added
- Request Feature, Feedback and Issue inside the app as tickets with
  realtime two-way chat; replies from the developer appear in the
  ticket, swipe a message to quote-reply, and tickets deleted on the
  server disappear from the app automatically.
- Anti-mod integrity check: the signing certificate is matched
  against the official one published by the server; unofficial or
  re-signed builds are blocked with a warning and directed to the
  official installation website.

### Fixed
- The currently playing song's menu no longer offers queue actions.
- Home loading shows cached sections instantly and fills the rest
  progressively; video fullscreen fills the screen and the quality
  chip is no longer duplicated; Spotify login opens the real login
  page; deeper liquid glass without extra rendering cost.

## [1.1.5] - 2026-12-30

### Added
- Real song and podcast video playback: quality choices from the
  resolutions actually at the source (checked first, manually
  selectable) plus Otomatis adapting to the network; Audio/Video
  switching is seamless at the same position; the Video button hides
  when a song or episode has no video.
- Alternate app icons E1-E8 in Settings, default E3; the in-app logo
  follows the chosen icon. Distinct app-shortcut icons with
  Indonesian labels.
- Double-tap the player artwork: a heart pops and flies into the
  like button; smoother like/unlike burst animation.

### Fixed
- Liquid glass everywhere with cheaper menu blur (no stutter),
  per-button transport animation, landscape header stacking,
  top-songs full list with real artwork, native splash animation
  (no library), faster first open, lyrics anchor, poster/lyrics
  export, Dengar Bersama idle-room expiry, split-screen support,
  and the duplicated view count in the player header.

## [1.1.4] - 2026-12-29

### Added
- Titik Temu + Dengar Bersama online via euristic.xbibzsubdo.web.id:
  create/join a listening room by code, invite link or QR, host
  play/pause/seek/track sync, taste blend from real listening history
  (opt-in, off by default) with Play blend.
- Auto-update now checks the Euristic server manifest
  (euristic.xbibzsubdo.web.id) with SHA-256 verification; releases
  upload to the server (latest version only) and GitHub Releases.
- Official website at euristic.xbibzsubdo.web.id with ABI detection.

### Fixed
- Search history X button deletes its entry instead of re-searching.
- Video mode Coming Soon banner no longer flickers or clips; poster
  export fetches song audio automatically; photo/video background
  picker; search suggestions and strict category filtering; artist
  page hero/stats/top songs; split-screen/floating window support.

### Added
- Follow artists from the artist page and get a notification when they
  release something new (single/album/EP, with cover art and a Play
  action). Tapping the notification opens the release page. Followed
  artists appear in Library under "Saved by you"; the check runs about
  twice a day and can be turned off in Settings → Notifications.

### Fixed
- Playlist detail header no longer squeezes the title/count/source into
  a vertical letter column; artwork, full title, song count and source
  badge sit above a Play/Shuffle/Rename/Delete action row.
- Language returns to the Indonesian default once for installs whose
  stored explicit-language flag predates the fix (UI could stay
  English); picking a language again in Settings sticks.
- Diagnostics now records the chosen video itag/height/codec alongside
  the stream client, so video playback reports are verifiable.

## [1.1.2] - 2026-12-28

### Added
- Built-in auto-update: real-time release checks without restarting the
  app, APK matched to the device architecture, resumable downloads that
  survive leaving the app or losing connection, SHA-256 and signing
  certificate verification before install, progress notification, and
  automatic deletion of the downloaded APK once the new version is
  installed.
- Podcasts: search, podcast pages and episode playback, with
  Audio/Video position kept in sync.
- Video: adaptive quality (Auto by default) with an MP4 quality ladder,
  and the quality chip shown only in Video mode.
- Backup export/import as a single `.euristic` file with maximum
  compression; older JSON backups still import.
- Landscape layout with an icon rail and bottom-right player capsule;
  the highest display refresh rate the device offers (up to 120 Hz) is
  requested.
- About screen: developer banner and profile, donation and source
  links, and the open-source licenses list.
- Lyrics translation and display modes, home header collapse, and
  artwork swipe to change tracks in Now Playing.

### Fixed
- Playback crash from network/audio callbacks running off the main
  thread.
- Spotify login showing a blank black page; login form, session and
  profile handling audited end to end.
- Music no longer autoplays when the app is opened (default: wait).
- Clear liquid-glass toggles with refraction and spring snap; navbar
  lens ghosting, mini-player slide and morph transitions, glass
  seekbar, and the floating lyrics island (off by default) polished.
- Performance: device-tier glass reduction for weaker GPUs, lighter
  idle polling, faster startup with a baseline profile.

## [1.1.1] - 2026-12-27

### Fixed
- Streaming still failed on a real phone: every client in the old order
  (ANDROID_VR, IOS, ANDROID_MUSIC, WEB_REMIX) is now PO-token/cipher gated.
  Resolution now starts with VISIONOS direct audio and an IOS_PRODUCER
  muxed fallback, sends a coherent visitorData (body + header), rotates
  the visitor once on a bot wall, and maps playability reasons to specific
  localized errors.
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
- Optimization audit: locale resources trimmed to
  en/in/zh-CN, idle polling slowed (crossfade loop, UI tick), downloads
  use the stream persona user-agent.

## [1.1.0] - 2026-12-27

### Changed
- UI redesign:
  near-black blue-gray #0D1114 theme with dynamic artwork tint by
  default (dynamic color off
  for chrome, one-time migration for existing installs), grouped settings
  index (Playback/Lyrics, Appearance/Dynamic Island & widget/Performance,
  General/Data, Music sources, Euristic info), grouped library list,
  compact liquid-glass navbar lens, green glass toggles,
  black Dynamic Island pill that no longer covers screen titles, bare
  white Now Playing transport, left-aligned large lyrics by default, and
  no broken chip wrapping.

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

## [1.0.0] - 2026-12-27

First public release of Euristic, an original music app written from
scratch (package `com.app.euristic`) by Xbibz Official.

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
