# Playback Audit — why v1.1.0 still could not stream (2026-12-27)

User device verdict (Redmi Note 13, 13:45 WIB): every stream failed with a
generic banner. This document records the root-cause audit, the reference
research, and what Euristic implements itself. References are concepts only;
no third-party code, assets, or models are copied.

## Root causes found in v1.1.0

1. **Dead client order.** Resolution tried ANDROID_VR → IOS → ANDROID_MUSIC →
   WEB_REMIX → ANDROID. Per Dec 2026 reference research, anonymous
   ANDROID_VR died in Aug 2026 (HTTP 403 after ~1 MiB of media), IOS is
   SABR/PO-token gated (iOSGuard, not mintable on Android), ANDROID_MUSIC
   requires sign-in/PO token, and WEB_REMIX returns `signatureCipher`/SABR
   formats that `pickStream` rightly refused. Every client was gated, so
   every song failed.
2. **Incoherent visitorData.** The web-harvested `visitorData` was placed in
   the body context only. The player gate expects it to agree across
   `context.client.visitorData`, the `X-Goog-Visitor-Id` header, and the
   cookie jar; body-only reads as a bot.
3. **No playbackContext.** No `poToken`/`signatureTimestamp` was sent.
   Research shows this alone is not the main cause for tokenless clients
   (signatureTimestamp only matters for JS clients: web/TV), but it rules
   out the WEB_REMIX path entirely.
4. **No decipher.** `signatureCipher` formats (sig + n-parameter) were
   skipped, so the authenticated WEB_REMIX fallback could never yield a
   stream.
5. **Generic diagnostics.** The banner said nothing about which client
   failed or why, and appeared in English on an id locale (startup called
   `setApplicationLocales(empty)`, resetting some OEMs to default resources).

## Reference state, Dec 2026 (concepts)

- **VISIONOS** (client id 101, version 1.02, RealityDevice17,1): direct
  plain-URL audio (Opus 251 / AAC 140) with only a coherent visitorData —
  no PO token, no signatureTimestamp, no decipher. Default in yt-dlp and
  the proven audio path in Metrolist/InnerTubeX (Nov 2026). Legacy 0.1 is
  rejected. Roughly 1 in 4 visitor IDs always fails on this client, so one
  visitor rotation + retry is part of the protocol.
- **IOS_PRODUCER** (id 92, 0.147.945): only muxed itag 18 (360p + AAC), no
  PO token/login; also serves kids/explicit. Valid last-resort audio.
- **TV_SAMSUNG/TVHTML5**: direct URLs but needs an `n`-parameter solver and
  a 5-digit signatureTimestamp from the same player JS; solver is expensive
  cold (10–16 s in QuickJS) and must be cached. Phase 1.
- **WEB_REMIX + BotGuard PO token + SABR**: the full authenticated path.
  Since Jul 2026 the BotGuard challenge is page-bound (`EVENT_ID` from the
  same page session); unbound tokens are rejected by the media server after
  ~30–60 s. The minter must stay in JS (hidden WebView, ideally a separate
  process so Chromium can be killed when idle). Phase 2.
- PO tokens are platform-bound (BotGuard ≠ DroidGuard ≠ iOSGuard) and
  IP-bound; a web token pasted onto an ANDROID_VR URL still 403s. Server
  sidecars do not work for a phone app.

Sources: yt-dlp PO Token Guide and Dec 2026 default-client notes;
InnerTubeX changelog/README (v0.14.0, 2026-12-09); Metrolist PR #4522
(VISIONOS on a real device); NewPipe Extractor PoTokenProvider docs;
ecosystem inventory 2026-09-28 (newtube docs).

## Implemented in v1.1.1 (original code)

- Client order: **VISIONOS → IOS_PRODUCER → ANDROID_VR → WEB_REMIX
  (authenticated) → ANDROID_MUSIC → IOS → ANDROID**, personas updated
  (ANDROID 21.26.364), client ids 101/92 added.
- `X-Goog-Visitor-Id` header sent alongside body visitorData.
- Muxed progressive format accepted as audio fallback (itag 18).
- Playability reason mapped to specific codes: bot wall
  (`stream_login_required`), age (`stream_age_restricted`), unavailable,
  unplayable, no direct format, probe failure — each with id/en/zh banner
  text.
- Exactly one visitor rotation + tokenless retry on a bot wall; no hammer
  loop.
- Head+tail Range probe kept (PO failures surface on later ranges).
- **Diagnostik** screen (Pengaturan → Diagnostik): last attempts per
  client (outcome, playability, HTTP code, itag, mime, bitrate), locale,
  copy button. No URLs, cookies, or tokens.
- Locale fix: blank language setting no longer touches AppCompat locales.
- Stream probe (GitHub Actions) mirrors the app exactly, including visitor
  bootstrap, and reports per-client status.

## Phases not yet implemented (honest limits)

- Phase 1: TV_SAMSUNG + cached sig/n solver (QuickJS/WebView JS) for
  kids/non-VISIONOS coverage.
- Phase 2: page-bound BotGuard PO token in a hidden WebView + WEB_REMIX
  SABR audio for premium/explicit/kids while signed in.
- Until then, age-restricted/private/paid tracks may still fail; the banner
  and diagnostics now say exactly why instead of failing silently.
