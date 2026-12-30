// Pure protocol logic for euristic-server. No Cloudflare APIs here so this
// module can be unit-tested in Node (test/unit.test.mjs) and bundled into
// the Worker by scripts/deploy.mjs / wrangler.

export const VERSION = "1.0.0";
export const MAX_PARTICIPANTS = 20;
export const MAX_STATE_BYTES = 4096;
export const MAX_TASTE_BYTES = 4096;
export const MAX_MESSAGE_BYTES = 8192;
export const STATE_RATE_PER_SECOND = 4;
export const EMPTY_TTL_MS = 10 * 60 * 1000; // room with zero connections
export const IDLE_TTL_MS = 6 * 60 * 60 * 1000; // room with no activity
// Join deadline: whenever the room has no participant (guest) — right
// after creation, or after the last guest leaves — a 10-minute idle
// timer runs. If nobody (re)joins in that window the room is deleted
// for real (Durable Object storage wiped) so codes never become server
// trash. A guest joining cancels the timer; the room lives for the
// whole session (empty/idle cleanup below still applies at the end).
export const JOIN_DEADLINE_MS = 10 * 60 * 1000;

/** Join-deadline timestamp for a room created at [createdAt]. */
export function joinDeadlineAt(createdAt, ttlMs = JOIN_DEADLINE_MS) {
  return typeof createdAt === "number" ? createdAt + ttlMs : null;
}

/**
 * True when the idle deadline passed while the room has no guest.
 * [meta.expiresAt] is the current deadline (null while a guest is in);
 * a connected guest always cancels expiry.
 */
export function isJoinDeadlineExpired(meta, now, guestCount = 0) {
  if (!meta || guestCount > 0) return false;
  const deadline = typeof meta.expiresAt === "number"
    ? meta.expiresAt
    : meta.guestJoinedAt
      ? null // legacy room with a guest history: no creation deadline
      : joinDeadlineAt(meta.createdAt);
  return deadline !== null && now >= deadline;
}

// Crockford base32 (no I, L, O, U).
export const CODE_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
const CODE_RE = /^[0-9A-HJKMNP-TV-Z]{8}$/;

/** Normalize user-typed codes: uppercase + Crockford alias mapping. */
export function normalizeCode(raw) {
  if (typeof raw !== "string") return null;
  const code = raw
    .trim()
    .toUpperCase()
    .replace(/O/g, "0")
    .replace(/[IL]/g, "1")
    .replace(/[\s-]/g, "");
  return CODE_RE.test(code) ? code : null;
}

export function isValidCode(raw) {
  return normalizeCode(raw) !== null;
}

/** 8-char code from crypto random bytes (256 % 32 == 0, so no modulo bias). */
export function generateCode(randomBytes) {
  let out = "";
  for (let i = 0; i < 8; i++) out += CODE_ALPHABET[randomBytes[i] % 32];
  return out;
}

/** Display-name sanitation: strip controls, collapse space, cap length. */
export function sanitizeName(raw, max = 40) {
  if (typeof raw !== "string") return "";
  const cleaned = raw
    .replace(/[\u0000-\u001f\u007f]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  return [...cleaned].slice(0, max).join("").trim();
}

function cleanString(raw, max) {
  if (typeof raw !== "string") return undefined;
  const v = raw.replace(/[\u0000-\u001f\u007f]/g, " ").trim();
  if (!v) return undefined;
  return [...v].slice(0, max).join("");
}

function cleanMs(raw, max) {
  if (typeof raw !== "number" || !Number.isFinite(raw) || raw < 0 || raw > max) {
    return undefined;
  }
  return Math.round(raw);
}

const DAY_MS = 24 * 60 * 60 * 1000;

/**
 * Validate + whitelist a playback state object.
 * Returns { ok:true, state } or { ok:false, error }.
 * Only songId is required; unknown fields are dropped.
 */
export function validateState(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) {
    return { ok: false, error: "state must be an object" };
  }
  const songId = cleanString(input.songId, 128);
  if (!songId) return { ok: false, error: "state.songId is required" };
  const state = { songId };
  for (const field of ["title", "artist", "album"]) {
    const v = cleanString(input[field], 200);
    if (v !== undefined) state[field] = v;
    else if (input[field] !== undefined && typeof input[field] !== "string") {
      return { ok: false, error: `state.${field} must be a string` };
    }
  }
  if (input.artworkUrl !== undefined) {
    const v = cleanString(input.artworkUrl, 1024);
    if (!v || !/^https?:\/\//i.test(v)) {
      return { ok: false, error: "state.artworkUrl must be an http(s) URL" };
    }
    state.artworkUrl = v;
  }
  for (const field of ["durationMs", "positionMs"]) {
    if (input[field] !== undefined) {
      const v = cleanMs(input[field], DAY_MS);
      if (v === undefined) return { ok: false, error: `state.${field} is invalid` };
      state[field] = v;
    }
  }
  if (input.playing !== undefined) {
    if (typeof input.playing !== "boolean") {
      return { ok: false, error: "state.playing must be a boolean" };
    }
    state.playing = input.playing;
  }
  if (input.sentAtMs !== undefined) {
    const v = cleanMs(input.sentAtMs, Number.MAX_SAFE_INTEGER);
    if (v === undefined) return { ok: false, error: "state.sentAtMs is invalid" };
    state.sentAtMs = v;
  }
  return { ok: true, state };
}

function validateWeightedList(input, field, maxItems) {
  if (input === undefined) return { ok: true, list: [] };
  if (!Array.isArray(input) || input.length > maxItems) {
    return { ok: false, error: `taste.${field} must be an array of at most ${maxItems}` };
  }
  const byKey = new Map();
  for (const item of input) {
    if (!item || typeof item !== "object" || Array.isArray(item)) {
      return { ok: false, error: `taste.${field} items must be objects` };
    }
    const name = cleanString(item.name, 80);
    if (!name) return { ok: false, error: `taste.${field} item name is required` };
    let weight = 1;
    if (item.weight !== undefined) {
      if (
        typeof item.weight !== "number" ||
        !Number.isFinite(item.weight) ||
        item.weight <= 0 ||
        item.weight > 100
      ) {
        return { ok: false, error: `taste.${field} weight must be in (0, 100]` };
      }
      weight = item.weight;
    }
    const key = name.toLowerCase();
    const prev = byKey.get(key);
    if (!prev || weight > prev.weight) byKey.set(key, { name, weight });
  }
  return { ok: true, list: [...byKey.values()] };
}

/**
 * Validate a Titik Temu taste payload (opt-in from the app).
 * Max 20 artists + 20 genres, names capped, weights in (0, 100].
 */
export function validateTaste(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) {
    return { ok: false, error: "taste must be an object" };
  }
  const artists = validateWeightedList(input.artists, "artists", 20);
  if (!artists.ok) return artists;
  const genres = validateWeightedList(input.genres, "genres", 20);
  if (!genres.ok) return genres;
  return { ok: true, taste: { artists: artists.list, genres: genres.list } };
}

function blendList(tastes, field) {
  const byKey = new Map();
  tastes.forEach((taste, participantIndex) => {
    for (const item of taste?.[field] ?? []) {
      const key = item.name.toLowerCase();
      let entry = byKey.get(key);
      if (!entry) {
        entry = { name: item.name, sum: 0, contributors: new Set() };
        byKey.set(key, entry);
      }
      entry.sum += item.weight;
      entry.contributors.add(participantIndex);
    }
  });
  return [...byKey.values()]
    .map((e) => {
      const shared = e.contributors.size;
      // Shared taste ranks up: +50% score per extra contributor, so an
      // artist both people like beats a slightly heavier solo favorite.
      const score = Math.round(e.sum * (1 + 0.5 * (shared - 1)) * 1000) / 1000;
      return { name: e.name, score, fromBoth: shared >= 2 };
    })
    .sort((a, b) => b.score - a.score || a.name.localeCompare(b.name))
    .slice(0, 20);
}

/**
 * Combine per-participant tastes into a Titik Temu blend.
 * tastes: array of validated taste objects (one per participant who opted in).
 */
export function computeBlend(tastes) {
  const list = Array.isArray(tastes) ? tastes : [];
  return {
    artists: blendList(list, "artists"),
    genres: blendList(list, "genres"),
    participants: list.length,
  };
}

/**
 * When should the room alarm fire next?
 * - while no guest is in the room: the current idle deadline
 * - zero connections: emptySince + 10 minutes
 * - otherwise: lastActivityAt + 6 hours
 * Returns a timestamp (ms) or null when no alarm is needed.
 */
export function alarmTarget({ createdAt, expiresAt, guestJoinedAt, guestCount = 0, lastActivityAt, emptySince, connectionCount }) {
  const candidates = [];
  if (guestCount === 0) {
    const deadline = typeof expiresAt === "number"
      ? expiresAt
      : guestJoinedAt
        ? null
        : joinDeadlineAt(createdAt);
    if (deadline !== null) candidates.push(deadline);
  }
  if (typeof lastActivityAt === "number") candidates.push(lastActivityAt + IDLE_TTL_MS);
  if (connectionCount === 0 && typeof emptySince === "number") {
    candidates.push(emptySince + EMPTY_TTL_MS);
  }
  return candidates.length ? Math.min(...candidates) : null;
}

/** Decide what the alarm handler should do right now. */
export function expiryDecision({ now, createdAt, expiresAt, guestJoinedAt, guestCount = 0, lastActivityAt, emptySince, connectionCount }) {
  // Idle deadline passed with no participant in the room: delete.
  // A connected guest cancels it; rejoining before it ends does too.
  if (isJoinDeadlineExpired({ createdAt, expiresAt, guestJoinedAt }, now, guestCount)) return "delete";
  if (typeof lastActivityAt === "number" && now - lastActivityAt >= IDLE_TTL_MS) {
    return "delete";
  }
  if (
    connectionCount === 0 &&
    typeof emptySince === "number" &&
    now - emptySince >= EMPTY_TTL_MS
  ) {
    return "delete";
  }
  return "reschedule";
}

/** Sliding-window rate check. Mutates `window` (array of timestamps). */
export function rateLimited(window, now, limit, windowMs = 1000) {
  while (window.length && now - window[0] >= windowMs) window.shift();
  if (window.length >= limit) return true;
  window.push(now);
  return false;
}

// ------------------------------------------------------------ feedback
// Request Feature / Feedback / Issue threads (2026-12-30). Pure
// validation so it is unit-testable; storage lives in the
// FeedbackInbox Durable Object.
export const FEEDBACK_TYPES = ["feature", "feedback", "issue"];
export const FEEDBACK_MAX_TITLE = 120;
export const FEEDBACK_MAX_BODY = 4000;
export const FEEDBACK_MAX_CONTACT = 120;

function cleanText(raw, max) {
  if (typeof raw !== "string") return "";
  return raw.replace(/\u0000/g, "").trim().slice(0, max);
}

/** Returns {ok:true,value} or {ok:false,error}. */
export function validateFeedback(raw) {
  if (!raw || typeof raw !== "object") return { ok: false, error: "bad_body" };
  const type = FEEDBACK_TYPES.includes(raw.type) ? raw.type : null;
  if (!type) return { ok: false, error: "bad_type" };
  const title = cleanText(raw.title, FEEDBACK_MAX_TITLE);
  const body = cleanText(raw.body, FEEDBACK_MAX_BODY);
  if (title.length < 3) return { ok: false, error: "title_too_short" };
  if (body.length < 5) return { ok: false, error: "body_too_short" };
  return {
    ok: true,
    value: {
      type,
      title,
      body,
      contact: cleanText(raw.contact, FEEDBACK_MAX_CONTACT),
      appVersion: cleanText(raw.appVersion, 40),
      device: cleanText(raw.device, 120),
    },
  };
}

export function validateFeedbackMessage(raw) {
  const body = cleanText(raw?.body, FEEDBACK_MAX_BODY);
  if (body.length < 1) return { ok: false, error: "body_too_short" };
  // Swipe-to-reply quote (WhatsApp-style): optional, sanitized excerpt
  // of the quoted message. Never trusted beyond display text.
  let replyTo = null;
  if (raw?.replyTo && typeof raw.replyTo === "object") {
    const quoteBody = cleanText(raw.replyTo.body, 280);
    if (quoteBody) {
      replyTo = {
        from: raw.replyTo.from === "dev" ? "dev" : "user",
        body: quoteBody,
        at: Number.isFinite(raw.replyTo.at) ? raw.replyTo.at : 0,
      };
    }
  }
  return { ok: true, value: { body, replyTo } };
}

// Thread ids are base64url: they may contain "_" and "-". Every route
// regex must accept both or reply/status 404s for those tickets
// (bug 2026-12-30: ticket #1002 id contains "_").
export const FEEDBACK_ID_PATTERN = "[A-Za-z0-9_-]+";
