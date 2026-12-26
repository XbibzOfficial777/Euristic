# References and credits

Euristic is **original code written from scratch**. The projects below were
feature, UX or data **references** supplied by the user. No code was copied
from them, Euristic is not a fork/rebrand of any of them, and their
licenses do not apply to Euristic's code (MIT, see `LICENSE`). Where data
or a library is actually used, it is listed with its license in
[LIBRARIES.md](LIBRARIES.md).

## Vivi-music credits (as supplied by the user)

The user supplied the credits list of Vivi-music (vivizzz007Z) as
additional references for Euristic:

| Credit | Role as reference for Euristic |
|---|---|
| Metrolist / MetrolistGroup | Base-framework and feature reference only (see below) |
| ArchiveTune / Rukamori | Design inspiration |
| Monochrome / monochrome-music | FLAC stream reference (lawful limits below) |
| AutoEq | Equalizer headphone database (actually used, MIT) |
| InnerTubeX / MetrolistGroup | YouTube stream-extraction reference; Euristic ships its **own** InnerTube client (`data/InnerTube.kt`) |
| Kurl / John Shields | Link-resolver reference for sharing |
| Redomi / acszo | Finding the same song across streaming services (import matching reference) |

## Metrolist: reference only

Metrolist (MetrolistGroup) is the main feature/UX reference: what a modern
YouTube Music client should do. Euristic re-implements those ideas in its
own Kotlin/Compose codebase with its own package (`com.app.euristic`),
design (liquid glass), and architecture. Because no Metrolist code is
included, Euristic does **not** claim Metrolist's GPL license.

## Auvalys reference

The user supplied Auvalys open-source license screenshots (library/model/
font/icon inventory) and feature screenshots as references: liquid-glass
switches, full lyrics settings, settings structure with music-source
accounts, listening streak, Audio/Video now playing, share card/video/
poster, output/listen-together/sleep panel, glass song context menu,
lyrics selection, Dynamic Island-style pill + widget, full queue screen,
song-poster editor, and song-info sheet. The inventory is mapped in
[LIBRARIES.md](LIBRARIES.md); the screens are specified in
[QA.md](QA.md). Auvalys code/assets are not included.

## Monochrome and FLAC: lawful limits

Monochrome/monochrome-music is a reference for FLAC playback quality.
Euristic plays FLAC from **lawful sources only**: the user's local files,
downloads the user is entitled to, and streams the source itself serves.
Euristic does not circumvent DRM, paywalls or access controls, and does
not bundle third-party catalogs. If a lawful FLAC stream is unavailable,
the app says so and falls back to the best lawful quality instead of
pretending.

## AutoEq

AutoEq (Jaakko Pasanen, MIT — see `AUTOEQ_LICENSE.txt`) headphone
correction data powers the in-app equalizer presets
(`eq/EqualizerManager.kt`, trimmed `assets/autoeq_presets.json` bundled,
full database on-demand).

## InnerTube: own client

Euristic talks to YouTube Music through its own InnerTube client written
for this project (`data/InnerTube.kt`), informed by how InnerTubeX/
MetrolistGroup approach stream extraction. Stream URLs are resolved at
runtime for playback; nothing is redistributed.

## Kurl / Redomi style link resolution

Sharing and import resolve Spotify / Apple Music / YouTube Music links in
the spirit of Kurl (link resolver) and Redomi (cross-service song
matching): parse the link, fetch public metadata, match by
title/artist/duration, and report unmatched/duplicates honestly instead
of silently dropping songs.

## Lyrics providers: chain, order, limits

Lyrics are fetched through a fallback chain, best timing first:

1. **Word-timed** — lrc.red style word-timed lyrics; Better Lyrics API /
   Unison Lyrics (Boidushya) word-synced sources.
2. **Line-synced** — LRCLib (tranxuanthang), LyricsPlus (Ibra Al Tabian),
   SimpMusic (maxrave-dev) synced sources.
3. **Plain** — any provider's unsynced text as the last resort.

Rules and limits:

- The UI always shows which source/timing level is active and lets the
  user change source; a plain fallback is never presented as synced.
- Providers are third-party services: availability, catalog coverage and
  rate limits vary; failures move to the next provider, then to an honest
  "lyrics not found" state. Results are cached (cache management can
  clear the lyrics cache).
- Lyrics text belongs to its rights holders/providers; Euristic displays
  it for personal use and does not redistribute a lyrics database.
- Duet/chat/alignment rendering is Euristic's own UI over the timing data;
  when a provider lacks duet markers, lines render as normal lines.

## Trademarks

Spotify, Apple Music, YouTube Music, Android Auto and other names belong
to their owners. Euristic is not affiliated with or endorsed by them.
Brand icons (Simple Icons) are used only to identify import sources.
