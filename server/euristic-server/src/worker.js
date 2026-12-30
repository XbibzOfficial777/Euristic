// euristic-server — Titik Temu + Dengar Bersama backend for Euristic.
// Worker (routing, room creation, update passthrough) + one Durable Object
// per room (ListenRoom) using the WebSocket hibernation API.
// Storage is intentionally tiny: room meta, last playback state, and the
// opt-in taste map. No KV / R2 / D1. Host tokens are stored only as
// SHA-256 hashes and are never logged.

import {
  VERSION,
  MAX_PARTICIPANTS,
  MAX_STATE_BYTES,
  MAX_TASTE_BYTES,
  MAX_MESSAGE_BYTES,
  STATE_RATE_PER_SECOND,
  EMPTY_TTL_MS,
  JOIN_DEADLINE_MS,
  joinDeadlineAt,
  isJoinDeadlineExpired,
  generateCode,
  normalizeCode,
  sanitizeName,
  validateState,
  validateTaste,
  computeBlend,
  alarmTarget,
  expiryDecision,
  rateLimited,
  validateFeedback,
  validateFeedbackMessage,
} from "./logic.js";
import { ADMIN_FEEDBACK_HTML } from "./admin-feedback-page.js";

const BASE = "https://euristic.xbibzsubdo.web.id";
const UPDATE_ORIGIN = "https://update.xbibzsubdo.web.id";
const ROOM_CREATE_LIMIT = 10; // per IP per minute, per isolate (see README)
const STATE_PERSIST_THROTTLE_MS = 2000;

// ---------------------------------------------------------------- helpers

const CORS_HEADERS = {
  "access-control-allow-origin": "*",
  "access-control-allow-methods": "GET, POST, OPTIONS",
  "access-control-allow-headers": "content-type",
  "access-control-max-age": "86400",
};

function json(body, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", ...extraHeaders },
  });
}

function html(body, status = 200) {
  return new Response(body, {
    status,
    headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store" },
  });
}

function escapeHtml(s) {
  return String(s).replace(/[&<>"']/g, (c) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;",
  })[c]);
}

function base64Url(bytes) {
  let bin = "";
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

async function sha256Hex(text) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function timingSafeEqual(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

// Coarse per-IP room-creation limiter. In-memory per isolate: isolates are
// per-PoP and ephemeral, so this is a speed bump against casual spam, not a
// hard global quota (documented in README). No IP addresses are stored
// anywhere durable.
const createWindows = new Map();
function roomCreateRateLimited(request) {
  const ip =
    request.headers.get("cf-connecting-ip") ||
    (request.headers.get("x-forwarded-for") || "").split(",")[0].trim() ||
    "unknown";
  const now = Date.now();
  if (createWindows.size > 5000) {
    for (const [key, win] of createWindows) {
      while (win.length && now - win[0] >= 60000) win.shift();
      if (!win.length) createWindows.delete(key);
    }
  }
  let win = createWindows.get(ip);
  if (!win) {
    win = [];
    createWindows.set(ip, win);
  }
  return rateLimited(win, now, ROOM_CREATE_LIMIT, 60000);
}

// ------------------------------------------------------------------- HTML

function pageShell(title, inner) {
  return `<!doctype html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${escapeHtml(title)}</title>
<style>
  :root { color-scheme: dark; }
  body { margin:0; min-height:100svh; display:grid; place-items:center;
    font-family: system-ui, -apple-system, "Segoe UI", sans-serif;
    background: radial-gradient(120% 120% at 20% 0%, #2b1a4d 0%, #12081f 55%, #0a0514 100%);
    color:#f4f0ff; padding:24px; box-sizing:border-box; }
  main { max-width:440px; width:100%; text-align:center;
    background:rgba(255,255,255,.06); border:1px solid rgba(255,255,255,.14);
    border-radius:28px; padding:36px 28px; backdrop-filter: blur(14px); }
  h1 { font-size:28px; margin:0 0 8px; letter-spacing:-.02em; }
  p { color:#cfc6ea; line-height:1.55; margin:8px 0; }
  .code { font-size:40px; font-weight:800; letter-spacing:.18em; margin:20px 0 4px;
    font-variant-numeric: tabular-nums; }
  a.btn { display:block; margin:24px 0 8px; padding:16px 20px; border-radius:999px;
    background:#8b5cf6; color:#fff; font-weight:700; text-decoration:none; font-size:17px; }
  a.btn:active { transform: scale(.98); }
  a { color:#c4b5fd; }
  .small { font-size:13px; color:#a99cc9; }
</style>
</head>
<body><main>${inner}</main></body>
</html>`;
}

function indexPage() {
  return pageShell(
    "Euristic — Titik Temu & Dengar Bersama",
    `<h1>Titik Temu &amp; Dengar Bersama</h1>
     <p>Server sesi Euristic. Buat ruangan Dengar Bersama dari aplikasi,
        lalu bagikan kode atau tautan undangannya ke temanmu.</p>
     <p>Di Titik Temu, selera musik peserta yang ikut berbagi digabungkan
        jadi satu daftar artis bersama.</p>
     <p class="small">Status server: <a href="/health">/health</a></p>`,
  );
}

function joinPage(code) {
  const deepLink = `euristic://join/${code}`;
  return pageShell(
    `Gabung sesi Euristic ${code}`,
    `<h1>Dengar Bersama</h1>
     <p>Kamu diundang gabung sesi Euristic.</p>
     <div class="code">${escapeHtml(code)}</div>
     <p class="small">Kode ruangan</p>
     <a class="btn" href="${deepLink}">Buka di aplikasi Euristic</a>
     <p class="small">Tombol tidak bereaksi? Buka Euristic, masuk ke
        Dengar Bersama, lalu ketik kode <b>${escapeHtml(code)}</b> secara manual.</p>`,
  );
}

function joinExpiredPage() {
  return pageShell(
    "Kode kedaluwarsa — Euristic",
    `<h1>Kode kedaluwarsa</h1>
     <p>Tidak ada peserta di ruangan selama 10 menit, jadi kode ini
        kedaluwarsa dan ruangannya sudah dihapus dari server. Minta host
        membuat kode baru, lalu gabung dengan kode yang baru itu.</p>
     <p class="small"><a href="/">Kembali ke awal</a></p>`,
  );
}

function joinNotFoundPage() {
  return pageShell(
    "Kode tidak ditemukan — Euristic",
    `<h1>Kode tidak ditemukan atau sudah kedaluwarsa</h1>
     <p>Kode ruangan menunggu peserta selama 10 menit; kalau ruangan
        kosong peserta terus, kode kedaluwarsa dan dihapus dari server. Minta
        host membuat kode baru dan bagikan tautannya lagi.</p>
     <p class="small"><a href="/">Kembali ke awal</a></p>`,
  );
}

// ------------------------------------------------------- update passthrough

async function passthroughUpdate(request, env, url) {
  const target = new URL(url.pathname + url.search, UPDATE_ORIGIN);
  const headers = new Headers();
  for (const name of ["range", "if-none-match", "if-modified-since", "accept-encoding"]) {
    const value = request.headers.get(name);
    if (value) headers.set(name, value);
  }
  const upstreamRequest = new Request(target, { method: request.method, headers });
  // Prefer the service binding (same-zone fetch to another Worker's custom
  // domain is unreliable); fall back to a plain fetch when unbound (tests).
  const upstream = env.UPDATE_SERVER
    ? await env.UPDATE_SERVER.fetch(upstreamRequest)
    : await fetch(upstreamRequest, { cf: { cacheEverything: false } });

  const out = new Headers();
  for (const name of [
    "content-type", "content-length", "content-range", "content-disposition",
    "accept-ranges", "etag", "last-modified",
  ]) {
    const value = upstream.headers.get(name);
    if (value) out.set(name, value);
  }
  const isApk = url.pathname.endsWith(".apk");
  // Upstream static assets may be octet-stream, which makes phones
  // download the homepage as a file named "download". Force real types
  // for web/manifest paths; APKs keep attachment disposition.
  if (url.pathname === "/" || url.pathname.endsWith(".html")) {
    out.set("content-type", "text/html; charset=utf-8");
    out.delete("content-disposition");
  } else if (url.pathname.endsWith(".webp")) {
    out.set("content-type", "image/webp");
    out.delete("content-disposition");
  } else if (url.pathname.endsWith(".png")) {
    out.set("content-type", "image/png");
    out.delete("content-disposition");
  } else if (url.pathname.endsWith(".ico")) {
    out.set("content-type", "image/x-icon");
    out.delete("content-disposition");
  } else if (url.pathname.endsWith(".txt")) {
    out.set("content-type", "text/plain; charset=utf-8");
    out.delete("content-disposition");
  } else if (url.pathname.endsWith(".xml")) {
    out.set("content-type", "application/xml; charset=utf-8");
    out.delete("content-disposition");
  } else if (url.pathname.endsWith(".webmanifest")) {
    out.set("content-type", "application/manifest+json; charset=utf-8");
    out.delete("content-disposition");
  } else if (url.pathname.endsWith(".json")) {
    out.set("content-type", "application/json; charset=utf-8");
    out.delete("content-disposition");
  }
  // Never cache APKs in this Worker; manifest keeps a short cache.
  out.set("cache-control", isApk ? "no-store" : "public, max-age=60, must-revalidate");
  return new Response(request.method === "HEAD" ? null : upstream.body, {
    status: upstream.status,
    headers: out,
  });
}



// ------------------------------------------------------------------ Worker

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;

    // Official signing identity: the app matches its own signing
    // certificate against this; a mismatch = modified/unofficial
    // build, blocked with a pointer to the install website.
    if (request.method === "GET" && path === "/api/integrity") {
      return json({
        ok: true,
        packageName: "com.app.euristic",
        certSha256:
          "598f6f8fca8a13b55d56da1bcef376393f882a27fbf2fa582ed9efb41f59ab5c",
        previewPackageName: "com.app.euristic.debug",
        previewCertSha256:
          "29cfa4d4789d961e33308fe3848981255b729a7f8100d5b580b2e80f5508b22d",
        installUrl: "https://euristic.xbibzsubdo.web.id",
      }, 200, CORS_HEADERS);
    }

    if (request.method === "GET" && path === "/health") {
      return json({
        ok: true,
        service: "euristic-server",
        version: VERSION,
        time: new Date().toISOString(),
      });
    }

    // Website resmi Euristic: asetnya di update-server, diteruskan ke sini
    // supaya satu subdomain melayani web + manifest + API.
    if ((request.method === "GET" || request.method === "HEAD") &&
        (path === "/" || path.startsWith("/web/") ||
         ["/favicon.ico","/robots.txt","/sitemap.xml","/llms.txt","/site.webmanifest"].includes(path))) {
      const siteUrl = new URL(url);
      if (path === "/") siteUrl.pathname = "/index.html";
      return passthroughUpdate(request, env, siteUrl);
    }

    // Update passthrough so every Euristic request uses one subdomain.
    if (
      (request.method === "GET" || request.method === "HEAD") &&
      (path === "/euristic/latest.json" || /^\/euristic\/[^/]+\/[^/]+\.apk$/.test(path))
    ) {
      return passthroughUpdate(request, env, url);
    }

    if (path === "/api/rooms" && request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    if (path === "/api/rooms" && request.method === "POST") {
      if (roomCreateRateLimited(request)) {
        return json(
          { ok: false, error: "rate_limited", message: "Terlalu banyak ruangan dibuat. Coba lagi sebentar lagi." },
          429,
          { ...CORS_HEADERS, "retry-after": "60" },
        );
      }
      let body = {};
      const raw = await request.text();
      if (raw.length > 2048) {
        return json({ ok: false, error: "body_too_large" }, 413, CORS_HEADERS);
      }
      if (raw.trim()) {
        try {
          body = JSON.parse(raw);
        } catch {
          return json({ ok: false, error: "bad_json" }, 400, CORS_HEADERS);
        }
      }
      const hostName = sanitizeName(body?.name) || "Tamu";

      for (let attempt = 0; attempt < 5; attempt++) {
        const code = generateCode(crypto.getRandomValues(new Uint8Array(8)));
        const hostToken = base64Url(crypto.getRandomValues(new Uint8Array(32)));
        const hostTokenHash = await sha256Hex(hostToken);
        const stub = env.ROOMS.get(env.ROOMS.idFromName(code));
        // JOIN_DEADLINE_MS env is a deploy/test knob only (never client
        // input); production leaves it unset = hard 10 minutes.
        const ttlOverride = Number(env.ROOM_TTL_MS);
        const ttlMs = Number.isFinite(ttlOverride) && ttlOverride > 0
          ? Math.min(ttlOverride, JOIN_DEADLINE_MS)
          : JOIN_DEADLINE_MS;
        const init = await stub.fetch("https://room.internal/init", {
          method: "POST",
          headers: { "content-type": "application/json" },
          body: JSON.stringify({ code, hostTokenHash, hostName, ttlMs }),
        });
        if (init.status === 409) continue; // code collision, draw again
        if (!init.ok) {
          return json({ ok: false, error: "room_create_failed" }, 500, CORS_HEADERS);
        }
        const created = await init.clone().json().catch(() => ({}));
        return json(
          {
            code,
            hostToken,
            inviteUrl: `${BASE}/join/${code}`,
            wsUrl: `wss://euristic.xbibzsubdo.web.id/api/rooms/${code}/ws`,
            createdAt: created.createdAt ?? null,
            expiresAt: created.expiresAt ?? null,
            ttlMs,
          },
          201,
          CORS_HEADERS,
        );
      }
      return json({ ok: false, error: "room_create_failed" }, 500, CORS_HEADERS);
    }

    const joinMatch = path.match(/^\/join\/([^/]+)\/?$/);
    if (request.method === "GET" && joinMatch) {
      const code = normalizeCode(decodeURIComponent(joinMatch[1]));
      if (!code) return html(joinNotFoundPage(), 404);
      // The link dies with the room: past 10 minutes it is rejected
      // clearly as expired instead of opening a dead invite.
      const stub = env.ROOMS.get(env.ROOMS.idFromName(code));
      const status = await stub.fetch("https://room.internal/status");
      if (status.status === 410) return html(joinExpiredPage(), 410);
      if (!status.ok) return html(joinNotFoundPage(), 404);
      return html(joinPage(code));
    }

    const wsMatch = path.match(/^\/api\/rooms\/([^/]+)\/ws$/);
    if (request.method === "GET" && wsMatch) {
      const code = normalizeCode(decodeURIComponent(wsMatch[1]));
      if (!code) {
        return json({ ok: false, error: "room_not_found" }, 404);
      }
      const stub = env.ROOMS.get(env.ROOMS.idFromName(code));
      // Forward as-is; the DO validates existence, capacity, name, token.
      // The token is only ever read from the query string and hashed.
      return stub.fetch(request);
    }

    // ---- Feedback / Request Feature / Issue (2026-12-30) ----
    if (path.startsWith("/api/feedback") && request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }
    if (path === "/api/feedback" && request.method === "POST") {
      if (roomCreateRateLimited(request)) {
        return json({ ok: false, error: "rate_limited" }, 429, CORS_HEADERS);
      }
      const raw = await request.text();
      if (raw.length > 8192) return json({ ok: false, error: "body_too_large" }, 413, CORS_HEADERS);
      let body;
      try { body = JSON.parse(raw); } catch { return json({ ok: false, error: "bad_json" }, 400, CORS_HEADERS); }
      const checked = validateFeedback(body);
      if (!checked.ok) return json({ ok: false, error: checked.error }, 400, CORS_HEADERS);
      const stub = env.FEEDBACK.get(env.FEEDBACK.idFromName("inbox"));
      return stub.fetch("https://feedback.internal/create", {
        method: "POST", headers: { "content-type": "application/json" },
        body: JSON.stringify(checked.value),
      });
    }
    const fbMatch = path.match(/^\/api\/feedback\/([A-Za-z0-9_-]+)(\/messages)?$/);
    if (fbMatch && (request.method === "GET" || request.method === "POST")) {
      const stub = env.FEEDBACK.get(env.FEEDBACK.idFromName("inbox"));
      const inner = new URL(request.url);
      inner.hostname = "feedback.internal";
      inner.pathname = "/thread/" + fbMatch[1] + (fbMatch[2] || "");
      return stub.fetch(new Request(inner, request));
    }
    if (path === "/admin/feedback" && request.method === "GET") {
      return html(ADMIN_FEEDBACK_HTML);
    }
    if (path.startsWith("/api/admin/feedback")) {
      const key = request.headers.get("x-admin-key") || "";
      const expected = env.FEEDBACK_ADMIN_KEY || "";
      if (!expected || !timingSafeEqual(key, expected)) {
        return json({ ok: false, error: "unauthorized" }, 401);
      }
      const stub = env.FEEDBACK.get(env.FEEDBACK.idFromName("inbox"));
      const inner = new URL(request.url);
      inner.hostname = "feedback.internal";
      inner.pathname = path.replace("/api/admin/feedback", "/admin");
      return stub.fetch(new Request(inner, request));
    }

    return json({ ok: false, error: "not_found" }, 404);
  },
};

// ------------------------------------------------------------ Durable Object

export class ListenRoom {
  constructor(ctx, env) {
    this.ctx = ctx;
    this.env = env;
    this.meta = undefined; // cached room meta (null = no room)
    this.stateCache = undefined; // last playback state (null = none yet)
    this.tastesCache = undefined; // { participantId: taste }
    this.lastStatePersistAt = 0;
    this.cleanedUp = new Set();
    this.expiring = false;
  }

  async loadMeta() {
    if (this.meta === undefined) {
      this.meta = (await this.ctx.storage.get("meta")) ?? null;
    }
    return this.meta;
  }

  async saveMeta() {
    await this.ctx.storage.put("meta", this.meta);
  }

  async loadState() {
    if (this.stateCache === undefined) {
      this.stateCache = (await this.ctx.storage.get("state")) ?? null;
    }
    return this.stateCache;
  }

  async loadTastes() {
    if (this.tastesCache === undefined) {
      this.tastesCache = (await this.ctx.storage.get("tastes")) ?? {};
    }
    return this.tastesCache;
  }

  guestCount(exceptId = null) {
    return this.ctx.getWebSockets().filter((ws) => {
      const att = ws.deserializeAttachment();
      return att && !att.isHost && att.id !== exceptId && !this.cleanedUp.has(att.id);
    }).length;
  }

  participants() {
    return this.ctx
      .getWebSockets()
      .map((ws) => ws.deserializeAttachment())
      .filter(Boolean)
      .sort((a, b) => a.joinedAt - b.joinedAt)
      .map((a) => ({ id: a.id, name: a.name, isHost: a.isHost }));
  }

  blend() {
    const tastes = this.tastesCache ?? {};
    // Only count tastes from participants who are still connected.
    const connected = new Set(this.participants().map((p) => p.id));
    return computeBlend(
      Object.entries(tastes)
        .filter(([id]) => connected.has(id))
        .map(([, taste]) => taste),
    );
  }

  broadcast(message, exceptId = null) {
    const text = JSON.stringify(message);
    for (const ws of this.ctx.getWebSockets()) {
      const att = ws.deserializeAttachment();
      if (!att || att.id === exceptId) continue;
      try {
        ws.send(text);
      } catch {
        try { ws.close(1011, "send_failed"); } catch { /* already gone */ }
      }
    }
  }

  sendError(ws, code, message) {
    try {
      ws.send(JSON.stringify({ type: "error", code, message }));
    } catch { /* socket already gone */ }
  }

  async scheduleAlarm() {
    if (!this.meta) return;
    const target = alarmTarget({
      createdAt: this.meta.createdAt,
      expiresAt: this.meta.expiresAt,
      guestJoinedAt: this.meta.guestJoinedAt,
      guestCount: this.guestCount(),
      lastActivityAt: this.meta.lastActivityAt,
      emptySince: this.meta.emptySince,
      connectionCount: this.ctx.getWebSockets().length,
    });
    if (target === null) return;
    const current = await this.ctx.storage.getAlarm();
    // Avoid an alarm write on every message; only move it when it matters.
    if (current === null || Math.abs(current - target) > 60000 || target < current) {
      await this.ctx.storage.setAlarm(Math.max(target, Date.now() + 1000));
    }
  }

  async touchActivity(persist = false) {
    if (!this.meta) return;
    const now = Date.now();
    const stale = now - (this.meta.lastActivityAt ?? 0) > 60000;
    this.meta.lastActivityAt = now;
    if (persist || stale) await this.saveMeta();
    await this.scheduleAlarm();
  }

  /**
   * Idle-deadline expiry (no participant for 10 minutes): tell the
   * waiting host in Indonesian, disconnect cleanly, then wipe ALL
   * Durable Object storage so the code leaves no trash. Idempotent.
   */
  async expireRoom() {
    if (this.expiring) return;
    this.expiring = true;
    const code = this.meta?.code ?? null;
    this.broadcast({
      type: "room_expired",
      code,
      message: "Tidak ada peserta di ruangan selama 10 menit, jadi kode ini kedaluwarsa dan ruangannya dihapus dari server. Buat kode baru untuk mengundang lagi.",
      serverTime: Date.now(),
    });
    for (const ws of this.ctx.getWebSockets()) {
      try { ws.close(4008, "room_expired"); } catch { /* gone */ }
    }
    this.meta = null;
    this.stateCache = null;
    this.tastesCache = {};
    await this.ctx.storage.deleteAll();
  }

  async fetch(request) {
    const url = new URL(request.url);

    if (url.pathname === "/init" && request.method === "POST") {
      const existing = await this.loadMeta();
      if (existing && isJoinDeadlineExpired(existing, Date.now())) await this.expireRoom();
      else if (existing) return json({ ok: false, error: "room_exists" }, 409);
      // A recycled code reuses this DO: clear the previous life's flags.
      this.expiring = false;
      this.cleanedUp.clear();
      const body = await request.json();
      const now = Date.now();
      const ttlMs = Number.isFinite(body.ttlMs) && body.ttlMs > 0
        ? Math.min(body.ttlMs, JOIN_DEADLINE_MS)
        : JOIN_DEADLINE_MS;
      this.meta = {
        code: body.code,
        hostTokenHash: body.hostTokenHash,
        hostName: sanitizeName(body.hostName) || "Tamu",
        createdAt: now,
        expiresAt: joinDeadlineAt(now, ttlMs),
        guestJoinedAt: null, // first guest join cancels the deadline
        ttlMs,
        lastActivityAt: now,
        emptySince: now,
      };
      await this.saveMeta();
      // Alarm fires at the join deadline if nobody has joined by then.
      await this.ctx.storage.setAlarm(this.meta.expiresAt);
      return json(
        { ok: true, createdAt: now, expiresAt: this.meta.expiresAt, ttlMs },
        201,
      );
    }

    if (url.pathname === "/status" && request.method === "GET") {
      const meta = await this.loadMeta();
      if (!meta) return json({ ok: false, error: "room_not_found" }, 404);
      if (isJoinDeadlineExpired(meta, Date.now(), this.guestCount())) {
        await this.expireRoom();
        return json(
          { ok: false, error: "room_expired", message: "Kode ini sudah kedaluwarsa. Minta host membuat kode baru." },
          410,
        );
      }
      return json({ ok: true, code: meta.code, expiresAt: meta.expiresAt ?? null });
    }

    // WebSocket join (forwarded by the Worker).
    const meta = await this.loadMeta();
    if (!meta) return json({ ok: false, error: "room_not_found" }, 404);
    if (isJoinDeadlineExpired(meta, Date.now(), this.guestCount())) {
      await this.expireRoom();
      return json(
        { ok: false, error: "room_expired", message: "Kode ini sudah kedaluwarsa. Minta host membuat kode baru." },
        410,
      );
    }

    const sockets = this.ctx.getWebSockets();
    if (sockets.length >= MAX_PARTICIPANTS) {
      return json({ ok: false, error: "room_full" }, 429);
    }
    if (request.headers.get("upgrade")?.toLowerCase() !== "websocket") {
      return json({ ok: false, error: "upgrade_required" }, 426);
    }

    const name = sanitizeName(url.searchParams.get("name") ?? "") || "Tamu";
    const token = url.searchParams.get("token");
    let isHost = false;
    if (token) {
      isHost = timingSafeEqual(await sha256Hex(token), meta.hostTokenHash);
    }

    const participantId = crypto.randomUUID();
    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    this.ctx.acceptWebSocket(server);
    server.serializeAttachment({
      id: participantId,
      name,
      isHost,
      joinedAt: Date.now(),
      stateWindow: [],
      tasteWindow: [],
    });

    // Host takeover: a reconnecting host replaces any zombie host socket.
    if (isHost) {
      for (const ws of this.ctx.getWebSockets()) {
        const att = ws.deserializeAttachment();
        if (att && att.isHost && att.id !== participantId) {
          try { ws.close(4001, "host_reconnected"); } catch { /* gone */ }
        }
      }
    }

    if (!isHost) {
      // Participant arrived: idle deadline cancelled, room lives for
      // the session. It restarts when the last guest leaves.
      this.meta.guestJoinedAt = Date.now();
      this.meta.expiresAt = null;
    }
    this.meta.emptySince = null;
    await this.touchActivity(true);
    await this.loadTastes();

    server.send(
      JSON.stringify({
        type: "welcome",
        participantId,
        isHost,
        code: meta.code,
        participants: this.participants(),
        state: await this.loadState(),
        blend: this.blend(),
        createdAt: meta.createdAt,
        // Countdown only while the room has no participant.
        expiresAt: meta.expiresAt ?? null,
        ttlMs: meta.ttlMs ?? JOIN_DEADLINE_MS,
        serverTime: Date.now(),
      }),
    );
    this.broadcast(
      {
        type: "participants",
        participants: this.participants(),
        expiresAt: this.meta.expiresAt ?? null,
        serverTime: Date.now(),
      },
      participantId,
    );
    return new Response(null, { status: 101, webSocket: client });
  }

  async webSocketMessage(ws, message) {
    const att = ws.deserializeAttachment();
    if (!att) return;
    const meta = await this.loadMeta();
    if (meta && isJoinDeadlineExpired(meta, Date.now())) {
      await this.expireRoom();
      return;
    }
    if (typeof message !== "string") {
      this.sendError(ws, "bad_message", "Pesan harus berupa teks JSON.");
      return;
    }
    if (message.length > MAX_MESSAGE_BYTES) {
      this.sendError(ws, "message_too_large", "Pesan terlalu besar.");
      return;
    }
    let msg;
    try {
      msg = JSON.parse(message);
    } catch {
      this.sendError(ws, "bad_json", "Pesan bukan JSON yang valid.");
      return;
    }

    switch (msg?.type) {
      case "ping": {
        ws.send(JSON.stringify({ type: "pong", t: msg.t ?? null, serverTime: Date.now() }));
        return;
      }
      case "leave": {
        try { ws.close(1000, "leave"); } catch { /* gone */ }
        return;
      }
      case "state": {
        if (!att.isHost) {
          this.sendError(ws, "not_host", "Hanya host yang bisa mengubah pemutaran.");
          return;
        }
        const now = Date.now();
        if (rateLimited(att.stateWindow, now, STATE_RATE_PER_SECOND)) {
          ws.serializeAttachment(att);
          this.sendError(ws, "rate_limited", "Terlalu cepat, tunggu sebentar.");
          return;
        }
        ws.serializeAttachment(att);
        if (JSON.stringify(msg.state ?? null).length > MAX_STATE_BYTES) {
          this.sendError(ws, "state_too_large", "State pemutaran terlalu besar.");
          return;
        }
        const validated = validateState(msg.state);
        if (!validated.ok) {
          this.sendError(ws, "invalid_state", validated.error);
          return;
        }
        const state = validated.state;
        const previous = this.stateCache;
        this.stateCache = state;
        this.broadcast({ type: "state", state, serverTime: now }, att.id);
        // Persist the last state, throttled to save storage writes; song or
        // play/pause changes always persist immediately, and host
        // disconnect flushes whatever is in memory.
        const material =
          !previous ||
          previous.songId !== state.songId ||
          previous.playing !== state.playing;
        if (material || now - this.lastStatePersistAt >= STATE_PERSIST_THROTTLE_MS) {
          this.lastStatePersistAt = now;
          await this.ctx.storage.put("state", state);
        }
        await this.touchActivity(false);
        return;
      }
      case "taste": {
        const now = Date.now();
        if (rateLimited(att.tasteWindow, now, 2, 5000)) {
          ws.serializeAttachment(att);
          this.sendError(ws, "rate_limited", "Terlalu cepat, tunggu sebentar.");
          return;
        }
        ws.serializeAttachment(att);
        if (JSON.stringify(msg.taste ?? null).length > MAX_TASTE_BYTES) {
          this.sendError(ws, "taste_too_large", "Data selera terlalu besar.");
          return;
        }
        const validated = validateTaste(msg.taste);
        if (!validated.ok) {
          this.sendError(ws, "invalid_taste", validated.error);
          return;
        }
        const tastes = await this.loadTastes();
        tastes[att.id] = validated.taste;
        await this.ctx.storage.put("tastes", tastes);
        // Everyone (including the sender) gets the fresh blend.
        this.broadcast({ type: "blend", blend: this.blend(), serverTime: now });
        await this.touchActivity(false);
        return;
      }
      default:
        this.sendError(ws, "unknown_type", "Tipe pesan tidak dikenal.");
    }
  }

  async cleanup(ws) {
    if (this.expiring) return; // storage is being wiped; recreate nothing
    const att = ws.deserializeAttachment();
    if (!att || this.cleanedUp.has(att.id)) return;
    this.cleanedUp.add(att.id);
    const meta = await this.loadMeta();
    if (!meta) return;

    // Drop the leaver's taste so the blend only reflects people present.
    const tastes = await this.loadTastes();
    if (tastes[att.id]) {
      delete tastes[att.id];
      if (Object.keys(tastes).length) await this.ctx.storage.put("tastes", tastes);
      else await this.ctx.storage.delete("tastes");
      this.broadcast({ type: "blend", blend: this.blend(), serverTime: Date.now() });
    }

    const remaining = this.participants().filter((p) => p.id !== att.id);
    if (!att.isHost && !remaining.some((p) => !p.isHost)) {
      // Last participant left (host alone again): the 10-minute idle
      // timer restarts from now; rejoining before it ends cancels it.
      this.meta.expiresAt = Date.now() + (this.meta.ttlMs ?? JOIN_DEADLINE_MS);
    }
    this.broadcast({
      type: "participants",
      participants: remaining,
      expiresAt: meta.expiresAt ?? null,
      serverTime: Date.now(),
    });

    if (att.isHost && !remaining.some((p) => p.isHost)) {
      // Room stays alive for the host to reconnect with the same token.
      this.broadcast({ type: "host_left" });
      if (this.stateCache) await this.ctx.storage.put("state", this.stateCache);
    }

    if (remaining.length === 0) {
      this.meta.emptySince = Date.now();
      await this.touchActivity(true);
      await this.scheduleAlarm(); // min(empty TTL, join deadline)
    } else {
      await this.touchActivity(true);
    }
  }

  async webSocketClose(ws) {
    await this.cleanup(ws);
  }

  async webSocketError(ws) {
    await this.cleanup(ws);
  }

  async alarm() {
    const meta = await this.loadMeta();
    if (!meta) return;
    const now = Date.now();
    const connectionCount = this.ctx.getWebSockets().length;
    const decision = expiryDecision({
      now,
      createdAt: meta.createdAt,
      expiresAt: meta.expiresAt,
      guestJoinedAt: meta.guestJoinedAt,
      guestCount: this.guestCount(),
      lastActivityAt: meta.lastActivityAt,
      emptySince: meta.emptySince,
      connectionCount,
    });
    if (decision === "delete") {
      await this.expireRoom();
      return;
    }
    await this.scheduleAlarm();
  }
}

// ------------------------------------------------------ Feedback inbox DO
// One Durable Object holds every feedback thread. The sender gets a
// random token (stored only as SHA-256 hash) that authorizes reading
// the thread and posting follow-ups; the developer replies through
// the admin API (FEEDBACK_ADMIN_KEY secret) and the reply appears in
// the sender's app thread.
export class FeedbackInbox {
  constructor(ctx, env) {
    this.ctx = ctx;
    this.env = env;
  }

  async loadThreads() {
    return (await this.ctx.storage.get("threads")) ?? {};
  }

  async saveThreads(threads) {
    await this.ctx.storage.put("threads", threads);
  }

  publicThread(t) {
    return {
      id: t.id, ticketNo: t.ticketNo ?? null, status: t.status ?? "open",
      type: t.type, title: t.title,
      contact: t.contact, appVersion: t.appVersion, device: t.device,
      createdAt: t.createdAt, updatedAt: t.updatedAt,
      messages: t.messages,
    };
  }

  async fetch(request) {
    const url = new URL(request.url);
    const threads = await this.loadThreads();

    if (url.pathname === "/create" && request.method === "POST") {
      const value = await request.json();
      const id = base64Url(crypto.getRandomValues(new Uint8Array(9)));
      const token = base64Url(crypto.getRandomValues(new Uint8Array(32)));
      const now = Date.now();
      const counter = ((await this.ctx.storage.get("ticketCounter")) ?? 1000) + 1;
      await this.ctx.storage.put("ticketCounter", counter);
      threads[id] = {
        id, ticketNo: counter, status: "open",
        type: value.type, title: value.title,
        contact: value.contact, appVersion: value.appVersion,
        device: value.device, tokenHash: await sha256Hex(token),
        createdAt: now, updatedAt: now,
        messages: [{ from: "user", body: value.body, at: now }],
      };
      // Bound storage: keep the newest 500 threads.
      const ids = Object.keys(threads);
      if (ids.length > 500) {
        ids.sort((a, b) => threads[a].updatedAt - threads[b].updatedAt);
        for (const old of ids.slice(0, ids.length - 500)) delete threads[old];
      }
      await this.saveThreads(threads);
      await mirrorTicketToFirebase(this.env, this.publicThread(threads[id]), threads[id].tokenHash);
      return json({ ok: true, id, token, ticketNo: counter, status: "open" }, 201, CORS_HEADERS);
    }

    const threadMatch = url.pathname.match(/^\/thread\/([A-Za-z0-9_-]+)(\/messages)?$/);
    if (threadMatch) {
      const thread = threads[threadMatch[1]];
      if (!thread) return json({ ok: false, error: "not_found" }, 404, CORS_HEADERS);
      const token = url.searchParams.get("token") ||
        request.headers.get("x-feedback-token") || "";
      if (!timingSafeEqual(await sha256Hex(token), thread.tokenHash)) {
        return json({ ok: false, error: "unauthorized" }, 401, CORS_HEADERS);
      }
      if (request.method === "GET") {
        return json({ ok: true, thread: this.publicThread(thread) }, 200, CORS_HEADERS);
      }
      if (request.method === "POST" && threadMatch[2]) {
        const checked = validateFeedbackMessage(await request.json().catch(() => null));
        if (!checked.ok) return json({ ok: false, error: checked.error }, 400, CORS_HEADERS);
        thread.messages.push({ from: "user", body: checked.value.body, at: Date.now(), ...(checked.value.replyTo ? { replyTo: checked.value.replyTo } : {}) });
        if (thread.status !== "closed") thread.status = "open";
        thread.updatedAt = Date.now();
        await this.saveThreads(threads);
        await mirrorTicketToFirebase(this.env, this.publicThread(thread), thread.tokenHash);
        return json({ ok: true, thread: this.publicThread(thread) }, 200, CORS_HEADERS);
      }
    }

    if (url.pathname === "/admin" && request.method === "GET") {
      const list = Object.values(threads)
        .sort((a, b) => b.updatedAt - a.updatedAt)
        .map((t) => this.publicThread(t));
      return json({ ok: true, threads: list });
    }

    if (url.pathname === "/admin/delete" && request.method === "POST") {
      const body = await request.json().catch(() => null);
      const ids = Array.isArray(body?.ids)
        ? [...new Set(body.ids.filter((x) => typeof x === "string"))].slice(0, 500)
        : [];
      if (!ids.length) return json({ ok: false, error: "no_ids" }, 400);
      let deleted = 0;
      const hashes = [];
      for (const id of ids) {
        if (threads[id]) { hashes.push(threads[id].tokenHash); delete threads[id]; deleted++; }
      }
      await this.saveThreads(threads);
      await Promise.all(hashes.map((h) => deleteTicketFromFirebase(this.env, h)));
      await Promise.all(ids.map((id) => deleteTicketFromFirebase(this.env, id)));
      return json({ ok: true, deleted });
    }

    const replyMatch = url.pathname.match(/^\/admin\/([A-Za-z0-9_-]+)\/reply$/);
    if (replyMatch && request.method === "POST") {
      const thread = threads[replyMatch[1]];
      if (!thread) return json({ ok: false, error: "not_found" }, 404);
      const checked = validateFeedbackMessage(await request.json().catch(() => null));
      if (!checked.ok) return json({ ok: false, error: checked.error }, 400);
      thread.messages.push({ from: "dev", body: checked.value.body, at: Date.now(), ...(checked.value.replyTo ? { replyTo: checked.value.replyTo } : {}) });
      if (thread.status !== "closed") thread.status = "replied";
      thread.updatedAt = Date.now();
      await this.saveThreads(threads);
      await mirrorTicketToFirebase(this.env, this.publicThread(thread), thread.tokenHash);
      return json({ ok: true, thread: this.publicThread(thread) });
    }

    const statusMatch = url.pathname.match(/^\/admin\/([A-Za-z0-9_-]+)\/status$/);
    if (statusMatch && request.method === "POST") {
      const thread = threads[statusMatch[1]];
      if (!thread) return json({ ok: false, error: "not_found" }, 404);
      const body = await request.json().catch(() => null);
      if (!["open", "replied", "closed"].includes(body?.status)) {
        return json({ ok: false, error: "bad_status" }, 400);
      }
      thread.status = body.status;
      thread.updatedAt = Date.now();
      await this.saveThreads(threads);
      await mirrorTicketToFirebase(this.env, this.publicThread(thread), thread.tokenHash);
      return json({ ok: true, thread: this.publicThread(thread) });
    }

    return json({ ok: false, error: "not_found" }, 404);
  }
}

// ------------------------------------------------- Firebase RTDB mirror
// Tickets mirror to Firebase Realtime Database (project xbibz-tools,
// asia-southeast1) at /euristicTickets/{sha256(token)} so the app can stream
// replies in realtime. The Admin SDK service account lives ONLY in
// the FIREBASE_ADMINSDK Worker secret; the app never sees it and
// the mirrored node never contains the sender token hash.
const RTDB_BASE =
  "https://xbibz-tools-default-rtdb.asia-southeast1.firebasedatabase.app";
let firebaseTokenCache = { token: null, expiresAt: 0 };

function base64UrlText(text) {
  return btoa(text).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

async function firebaseAccessToken(env) {
  if (firebaseTokenCache.token && Date.now() < firebaseTokenCache.expiresAt) {
    return firebaseTokenCache.token;
  }
  if (!env.FIREBASE_ADMINSDK) return null;
  const account = JSON.parse(env.FIREBASE_ADMINSDK);
  const now = Math.floor(Date.now() / 1000);
  const unsigned =
    base64UrlText(JSON.stringify({ alg: "RS256", typ: "JWT" })) + "." +
    base64UrlText(JSON.stringify({
      iss: account.client_email, sub: account.client_email,
      aud: "https://oauth2.googleapis.com/token",
      iat: now, exp: now + 3600,
      scope: "https://www.googleapis.com/auth/firebase.database " +
        "https://www.googleapis.com/auth/userinfo.email",
    }));
  const pem = account.private_key
    .replace(/-----BEGIN PRIVATE KEY-----/, "")
    .replace(/-----END PRIVATE KEY-----/, "")
    .replace(/\s/g, "");
  const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey(
    "pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false, ["sign"],
  );
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(unsigned),
  );
  const jwt = unsigned + "." + base64Url(
    new Uint8Array(signature),
  );
  const response = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: jwt,
    }),
  });
  const data = await response.json().catch(() => ({}));
  if (!data.access_token) return null;
  firebaseTokenCache = {
    token: data.access_token,
    expiresAt: Date.now() + 50 * 60 * 1000,
  };
  return data.access_token;
}

/** Best-effort mirror delete; feedback never fails because Firebase did. */
async function deleteTicketFromFirebase(env, nodeKey) {
  try {
    const token = await firebaseAccessToken(env);
    if (!token) return;
    await fetch(`${RTDB_BASE}/euristicTickets/${nodeKey}.json`, {
      method: "DELETE",
      headers: { authorization: `Bearer ${token}` },
    });
  } catch { /* mirror is best-effort */ }
}

/** Best-effort mirror; feedback never fails because Firebase did. */
async function mirrorTicketToFirebase(env, thread, tokenHash) {
  try {
    const token = await firebaseAccessToken(env);
    if (!token || !tokenHash) return;
    // Node key = SHA-256 of the ticket token (unguessable), never the
    // sequential ticket id. Also drop any legacy id-keyed node.
    await fetch(`${RTDB_BASE}/euristicTickets/${thread.id}.json`, {
      method: "DELETE",
      headers: { authorization: `Bearer ${token}` },
    }).catch(() => {});
    await fetch(`${RTDB_BASE}/euristicTickets/${tokenHash}.json`, {
      method: "PUT",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${token}`,
      },
      body: JSON.stringify(thread),
    });
  } catch { /* mirror is best-effort */ }
}
