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


// Halaman admin feedback: inbox tiket dua kolom gaya liquid glass
// Euristic (daftar tiket + thread chat), responsif HP.
// Halaman admin feedback: inbox tiket dua kolom gaya liquid glass
// Euristic (daftar tiket + thread chat), responsif HP.
function feedbackAdminPage() {
  return `<!doctype html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="robots" content="noindex, nofollow">
<title>Inbox Feedback — Euristic</title>
<link rel="icon" href="/favicon.ico">
<link rel="preconnect" href="https://fonts.googleapis.com">
<link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link href="https://fonts.googleapis.com/css2?family=Plus+Jakarta+Sans:wght@400;500;600;700;800&display=swap" rel="stylesheet">
<style>
:root{
  color-scheme:dark;
  --bg:#060809; --panel:rgba(255,255,255,.045); --panel-2:rgba(255,255,255,.07);
  --rim:rgba(255,255,255,.10); --rim-soft:rgba(255,255,255,.06);
  --text:#f2f5f7; --muted:#a7b2be; --faint:#7d8896; --placeholder:#93a0ae;
  --teal:#2dd4bf; --teal-deep:#0d9488; --violet:#a78bfa; --sky:#38bdf8;
  --rose:#fb7185; --amber:#fbbf24;
  --ease:cubic-bezier(.22,1,.36,1);
  --shadow:0 30px 80px rgba(0,0,0,.55),0 4px 18px rgba(0,0,0,.4);
}
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
html,body{height:100%}
body{
  margin:0;background:var(--bg);color:var(--text);overflow:hidden;
  font-family:"Plus Jakarta Sans",system-ui,-apple-system,"Segoe UI",sans-serif;
  font-size:15px;line-height:1.45;
}
::selection{background:rgba(45,212,191,.35)}
button{font:inherit;color:inherit;background:none;border:0;cursor:pointer}
input,textarea{font:inherit;color:inherit}
:focus-visible{outline:2px solid rgba(45,212,191,.7);outline-offset:2px;border-radius:8px}

/* ---------- latar aurora ---------- */
.aurora{position:fixed;inset:0;pointer-events:none;overflow:hidden}
.aurora i{position:absolute;border-radius:50%;filter:blur(90px);opacity:.5}
.aurora i:nth-child(1){width:56vmax;height:56vmax;left:-18vmax;top:-24vmax;
  background:radial-gradient(circle at 35% 35%,rgba(13,148,136,.55),transparent 65%);
  animation:drift 26s var(--ease) infinite alternate}
.aurora i:nth-child(2){width:48vmax;height:48vmax;right:-16vmax;bottom:-22vmax;
  background:radial-gradient(circle at 60% 60%,rgba(124,92,255,.42),transparent 65%);
  animation:drift 32s var(--ease) infinite alternate-reverse}
.aurora i:nth-child(3){width:34vmax;height:34vmax;left:38%;top:52%;
  background:radial-gradient(circle,rgba(56,189,248,.20),transparent 65%)}
@keyframes drift{from{transform:translate3d(0,0,0) scale(1)}to{transform:translate3d(4vmax,3vmax,0) scale(1.12)}}
.aurora::after{content:"";position:absolute;inset:0;
  background:radial-gradient(120% 90% at 50% 0%,transparent 40%,rgba(0,0,0,.55) 100%)}

/* ---------- kaca ---------- */
.glass{
  background:linear-gradient(160deg,rgba(255,255,255,.075),rgba(255,255,255,.028) 55%,rgba(255,255,255,.05));
  border:1px solid var(--rim);
  box-shadow:var(--shadow),inset 0 1px 0 rgba(255,255,255,.14),inset 0 -1px 0 rgba(255,255,255,.03);
  backdrop-filter:blur(26px) saturate(150%);-webkit-backdrop-filter:blur(26px) saturate(150%);
}
.logo-mark{display:grid;place-items:center;border-radius:26%;flex:none;
  background:linear-gradient(150deg,#1c2228,#0a0d10 70%);
  border:1px solid rgba(255,255,255,.14);
  box-shadow:inset 0 1px 0 rgba(255,255,255,.22),0 10px 24px rgba(0,0,0,.45)}
.logo-mark svg{width:62%;height:62%;color:#fff}

/* ---------- gerbang login ---------- */
#gate{position:relative;z-index:2;height:100dvh;display:grid;place-items:center;padding:20px}
.gate-card{width:min(400px,100%);border-radius:30px;padding:38px 34px 30px;text-align:center;
  animation:rise .7s var(--ease) both}
@keyframes rise{from{opacity:0;transform:translateY(22px) scale(.98)}to{opacity:1;transform:none}}
.gate-card .logo-mark{width:76px;height:76px;margin:0 auto 20px}
.gate-card h1{margin:0;font-size:25px;font-weight:800;letter-spacing:-.02em}
.gate-card p{margin:8px 0 26px;color:var(--muted);font-size:14px}
.field{position:relative;text-align:left}
.field input{
  width:100%;padding:15px 46px 15px 17px;border-radius:16px;font-size:15px;
  background:rgba(0,0,0,.32);border:1px solid var(--rim-soft);
  box-shadow:inset 0 2px 8px rgba(0,0,0,.35),inset 0 1px 0 rgba(255,255,255,.05);
  transition:border-color .25s,box-shadow .25s}
.field input::placeholder{color:var(--placeholder)}
.field input:focus{outline:none;border-color:rgba(45,212,191,.55);
  box-shadow:inset 0 2px 8px rgba(0,0,0,.35),0 0 0 4px rgba(45,212,191,.14)}
.eye{position:absolute;right:8px;top:50%;transform:translateY(-50%);width:34px;height:34px;
  display:grid;place-items:center;border-radius:10px;color:var(--muted);transition:.2s}
.eye:hover{color:var(--text);background:rgba(255,255,255,.07)}
.eye svg{width:19px;height:19px}
.btn-primary{
  width:100%;margin-top:14px;padding:15px;border-radius:16px;font-weight:700;font-size:15px;color:#04211c;
  background:linear-gradient(160deg,#5eead4,var(--teal) 45%,var(--teal-deep));
  box-shadow:0 12px 28px rgba(13,148,136,.38),inset 0 1px 0 rgba(255,255,255,.55);
  transition:transform .18s var(--ease),box-shadow .25s,filter .25s}
.btn-primary:hover{filter:brightness(1.06);box-shadow:0 16px 34px rgba(13,148,136,.45),inset 0 1px 0 rgba(255,255,255,.55)}
.btn-primary:active{transform:scale(.975)}
.btn-primary[disabled]{opacity:.6;pointer-events:none}
.gate-error{min-height:20px;margin:12px 0 0;color:var(--rose);font-size:13px;font-weight:600}
.gate-card.shake{animation:shake .45s var(--ease)}
@keyframes shake{0%,100%{transform:none}20%{transform:translateX(-9px)}45%{transform:translateX(8px)}70%{transform:translateX(-5px)}90%{transform:translateX(3px)}}

/* ---------- shell aplikasi ---------- */
#app{position:relative;z-index:2;height:100dvh;display:none;padding:18px}
#app.on{display:block}
.shell{height:100%;max-width:1320px;margin:0 auto;border-radius:30px;overflow:hidden;
  display:grid;grid-template-columns:372px 1fr;animation:rise .65s var(--ease) both}

/* ---------- sidebar ---------- */
.sidebar{display:flex;flex-direction:column;min-height:0;min-width:0;
  background:linear-gradient(180deg,rgba(255,255,255,.035),rgba(255,255,255,.012));
  border-right:1px solid var(--rim-soft)}
.side-head{padding:20px 20px 14px}
.brand{display:flex;align-items:center;gap:12px}
.brand .logo-mark{width:44px;height:44px;border-radius:14px}
.brand h1{margin:0;font-size:17px;font-weight:800;letter-spacing:-.01em;line-height:1.2}
.brand small{color:var(--muted);font-size:12.5px;font-weight:500}
.icon-btn{margin-left:auto;width:38px;height:38px;flex:none;display:grid;place-items:center;
  border-radius:12px;color:var(--muted);border:1px solid transparent;transition:.2s}
.icon-btn:hover{color:var(--text);background:rgba(255,255,255,.07);border-color:var(--rim-soft)}
.icon-btn svg{width:18px;height:18px}
.icon-btn.spinning svg{animation:spin .8s linear infinite}
@keyframes spin{to{transform:rotate(360deg)}}
.stats{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin:16px 0 14px}
.stat{position:relative;padding:11px 12px 10px 15px;border-radius:16px;overflow:hidden;
  background:linear-gradient(155deg,rgba(255,255,255,.07),rgba(0,0,0,.28) 70%);
  border:1px solid var(--rim-soft);box-shadow:inset 0 1px 0 rgba(255,255,255,.08)}
.stat::before{content:"";position:absolute;left:0;top:0;bottom:0;width:3px;background:currentColor;opacity:.85}
.stat b{display:block;font-size:20px;font-weight:800;line-height:1.1;font-variant-numeric:tabular-nums}
.stat span{display:flex;align-items:center;gap:5px;margin-top:2px;font-size:11px;color:var(--muted);font-weight:700;letter-spacing:.03em;text-transform:uppercase}
.stat span::before{content:"";width:6px;height:6px;border-radius:50%;background:currentColor;flex:none}
.stat.open{color:var(--amber)} .stat.replied{color:var(--teal)} .stat.closed{color:#8b96a5}
.stat.open b{color:var(--amber)} .stat.replied b{color:var(--teal)} .stat.closed b{color:var(--muted)}
.search{position:relative}
.search svg{position:absolute;left:14px;top:50%;transform:translateY(-50%);width:17px;height:17px;color:var(--faint)}
.search input{width:100%;padding:12px 14px 12px 41px;border-radius:999px;font-size:14px;
  background:rgba(0,0,0,.30);border:1px solid var(--rim-soft);
  box-shadow:inset 0 2px 8px rgba(0,0,0,.3);transition:border-color .25s,box-shadow .25s}
.search input::placeholder{color:var(--placeholder)}
.search input:focus{outline:none;border-color:rgba(45,212,191,.5);box-shadow:inset 0 2px 8px rgba(0,0,0,.3),0 0 0 4px rgba(45,212,191,.12)}
.filters{display:flex;flex-wrap:wrap;gap:7px;padding:14px 20px 12px}
.filter-sep{flex-basis:100%;display:flex;align-items:center;gap:9px;margin-top:3px;
  font-size:10.5px;font-weight:800;letter-spacing:.09em;text-transform:uppercase;color:var(--faint)}
.filter-sep::after{content:"";flex:1;height:1px;background:var(--rim-soft)}
.chip{flex:none;padding:7px 13px;border-radius:999px;font-size:12.5px;font-weight:600;color:var(--muted);
  background:rgba(255,255,255,.05);border:1px solid var(--rim-soft);
  transition:.22s var(--ease)}
.chip:hover{color:var(--text);background:rgba(255,255,255,.09)}
.chip.active{color:#04211c;background:linear-gradient(160deg,#5eead4,var(--teal));
  border-color:transparent;box-shadow:0 6px 16px rgba(13,148,136,.35),inset 0 1px 0 rgba(255,255,255,.5)}
.chip.cat{display:inline-flex;align-items:center;gap:6px;background:transparent;border-style:dashed}
.chip.cat::before{content:"";width:7px;height:7px;border-radius:50%;background:var(--cat,#9aa6b2);flex:none}
.chip.cat[data-filter="feature"]{--cat:var(--violet)}
.chip.cat[data-filter="feedback"]{--cat:var(--sky)}
.chip.cat[data-filter="issue"]{--cat:var(--rose)}
.chip.cat.active{border-style:solid}
.ticket-list{flex:1;overflow-y:auto;padding:4px 12px 16px;min-height:0;
  background:radial-gradient(120% 60% at 50% 0%,rgba(255,255,255,.028),transparent 70%);
  scrollbar-width:thin;scrollbar-color:rgba(255,255,255,.18) transparent}
.ticket-list::-webkit-scrollbar,.messages::-webkit-scrollbar{width:5px}
.ticket-list::-webkit-scrollbar-thumb,.messages::-webkit-scrollbar-thumb{background:rgba(255,255,255,.16);border-radius:99px}
.ticket{position:relative;width:100%;display:flex;gap:12px;text-align:left;padding:13px 12px;
  border-radius:20px;border:1px solid transparent;transition:.22s var(--ease)}
.ticket.fresh{animation:item-in .5s var(--ease) both}
.ticket.unread-card{background:linear-gradient(150deg,rgba(45,212,191,.09),rgba(255,255,255,.03));
  border-color:rgba(45,212,191,.16)}
.ticket.unread-card::before{content:"";position:absolute;left:0;top:16px;bottom:16px;width:3px;
  border-radius:99px;background:var(--teal)}
.ticket.unread-card .ticket-title{color:#fff}
@keyframes item-in{from{opacity:0;transform:translateY(10px)}to{opacity:1;transform:none}}
.ticket:hover{background:rgba(255,255,255,.05)}
.ticket.active{background:linear-gradient(150deg,rgba(45,212,191,.14),rgba(255,255,255,.05));
  border-color:rgba(45,212,191,.28);box-shadow:inset 0 1px 0 rgba(255,255,255,.10)}
.avatar{width:47px;height:47px;flex:none;border-radius:16px;display:grid;place-items:center;
  border:1px solid rgba(255,255,255,.12);box-shadow:inset 0 1px 0 rgba(255,255,255,.22),0 8px 18px rgba(0,0,0,.35)}
.avatar svg{width:21px;height:21px}
.avatar.feature{background:linear-gradient(150deg,rgba(167,139,250,.5),rgba(124,92,255,.22));color:#ddd0ff}
.avatar.feedback{background:linear-gradient(150deg,rgba(56,189,248,.48),rgba(2,132,199,.22));color:#cdeffd}
.avatar.issue{background:linear-gradient(150deg,rgba(251,113,133,.5),rgba(225,29,72,.22));color:#ffd9df}
.ticket-main{flex:1;min-width:0}
.ticket-top{display:flex;align-items:baseline;gap:8px}
.ticket-title{flex:1;min-width:0;font-weight:700;font-size:14.5px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.ticket-time{flex:none;font-size:11.5px;color:var(--faint);font-weight:600}
.ticket-time.hot{color:var(--teal)}
.ticket-snippet{display:block;margin-top:2px;color:var(--muted);font-size:13px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.ticket-snippet b{color:var(--teal);font-weight:600}
.ticket-meta{display:flex;align-items:center;gap:6px;margin-top:8px}
.tag{display:inline-flex;align-items:center;gap:5px;padding:2.5px 9px;border-radius:999px;
  font-size:11px;font-weight:700;letter-spacing:.01em;border:1px solid}
.tag::before{content:"";width:6px;height:6px;border-radius:50%;background:currentColor}
.tag.open{color:var(--amber);background:rgba(251,191,36,.10);border-color:rgba(251,191,36,.30)}
.tag.replied{color:var(--teal);background:rgba(45,212,191,.10);border-color:rgba(45,212,191,.32)}
.tag.closed{color:var(--muted);background:rgba(255,255,255,.05);border-color:var(--rim-soft)}
.tag.plain{color:var(--muted);background:rgba(255,255,255,.04);border-color:var(--rim-soft)}
.tag.plain::before{display:none}
.unread{margin-left:auto;min-width:20px;height:20px;padding:0 6px;border-radius:999px;display:grid;place-items:center;
  font-size:11px;font-weight:800;color:#04211c;background:linear-gradient(160deg,#5eead4,var(--teal));
  box-shadow:0 4px 12px rgba(13,148,136,.45)}
.list-empty{padding:48px 26px;text-align:center;color:var(--muted)}
.list-empty .logo-mark{width:58px;height:58px;margin:0 auto 16px;opacity:.75}
.list-empty b{display:block;color:var(--text);font-size:15px;margin-bottom:5px}
.list-empty p{margin:0;font-size:13.5px}
.side-foot{margin-top:auto;padding:12px 20px calc(12px + env(safe-area-inset-bottom));
  border-top:1px solid var(--rim-soft);
  background:linear-gradient(180deg,rgba(255,255,255,.045),rgba(0,0,0,.22));
  box-shadow:0 -14px 30px rgba(0,0,0,.28),inset 0 1px 0 rgba(255,255,255,.06);
  display:flex;align-items:center;gap:10px;color:var(--muted);font-size:12.5px;font-weight:600}
.live-dot{width:8px;height:8px;border-radius:50%;background:var(--teal);flex:none;
  box-shadow:0 0 0 0 rgba(45,212,191,.5);animation:pulse 2.4s infinite}
@keyframes pulse{0%{box-shadow:0 0 0 0 rgba(45,212,191,.45)}70%{box-shadow:0 0 0 8px rgba(45,212,191,0)}100%{box-shadow:0 0 0 0 rgba(45,212,191,0)}}
.logout{margin-left:auto;display:inline-flex;align-items:center;gap:7px;padding:8px 13px;border-radius:999px;
  color:var(--muted);font-weight:700;font-size:12.5px;border:1px solid var(--rim-soft);
  background:rgba(255,255,255,.04);transition:.2s}
.logout:hover{color:var(--rose);border-color:rgba(251,113,133,.4);background:rgba(251,113,133,.08)}
.logout svg{width:15px;height:15px}
.select-bar{display:none;align-items:center;gap:8px;padding:10px 14px;border-top:1px solid var(--rim-soft);
  background:rgba(0,0,0,.25);font-size:13px;font-weight:700}
.select-bar.on{display:flex}
.select-bar .count{flex:1}
.select-bar button{padding:8px 14px;border-radius:999px;font-weight:800;font-size:12.5px;cursor:pointer;
  border:1px solid var(--rim-soft);background:rgba(255,255,255,.05);color:var(--text)}
.select-bar button.danger{background:linear-gradient(160deg,#fb7185,#e11d48);color:#fff;border:0}
.select-bar button:disabled{opacity:.45;cursor:default}
.ticket .check{display:none;flex:none;width:24px;height:24px;border-radius:8px;place-items:center;
  border:2px solid var(--rim-soft);color:#04211c;font-weight:900;font-size:14px;align-self:center}
body.selecting .ticket .check{display:grid}
.ticket.checked{border-color:rgba(45,212,191,.55);background:rgba(45,212,191,.08)}
.ticket.checked .check{background:var(--teal);border-color:var(--teal)}
.modal-back{display:none;position:fixed;inset:0;z-index:60;background:rgba(0,0,0,.62);
  backdrop-filter:blur(8px);place-items:center;padding:22px}
.modal-back.on{display:grid}
.modal{max-width:400px;width:100%;border-radius:26px;padding:26px;text-align:center}
.modal h3{margin:0 0 8px;font-size:18px}
.modal p{margin:0 0 20px;color:var(--muted);font-size:14px;line-height:1.5}
.modal .row-btns{display:flex;gap:10px}
.modal .row-btns button{flex:1;padding:13px;border-radius:999px;font-weight:800;cursor:pointer;
  border:1px solid var(--rim-soft);background:rgba(255,255,255,.05);color:var(--text)}
.modal .row-btns button.danger{background:linear-gradient(160deg,#fb7185,#e11d48);color:#fff;border:0}

/* ---------- panel thread ---------- */
.threadpane{display:flex;flex-direction:column;min-height:0;min-width:0;position:relative;
  background:linear-gradient(180deg,rgba(255,255,255,.018),rgba(0,0,0,.10))}
.thread-empty{flex:1;display:grid;place-items:center;padding:30px;text-align:center}
.thread-empty .logo-mark{width:88px;height:88px;margin:0 auto 22px;border-radius:28px}
.thread-empty h2{margin:0 0 8px;font-size:21px;font-weight:800;letter-spacing:-.01em}
.thread-empty p{margin:0 auto;max-width:340px;color:var(--muted);font-size:14px}
.thread-head{display:none;align-items:flex-start;gap:12px;padding:16px 22px;
  border-bottom:1px solid var(--rim-soft);
  background:linear-gradient(180deg,rgba(255,255,255,.05),rgba(255,255,255,.015));
  backdrop-filter:blur(18px);-webkit-backdrop-filter:blur(18px)}
.threadpane.has-thread .thread-head{display:flex}
.threadpane.has-thread .thread-empty{display:none}
.back-btn{display:none;width:38px;height:38px;flex:none;place-items:center;border-radius:12px;color:var(--muted);
  border:1px solid var(--rim-soft);background:rgba(255,255,255,.05)}
.back-btn svg{width:19px;height:19px}
.head-main{flex:1;min-width:0}
.head-title{display:flex;align-items:center;gap:9px;min-width:0}
.head-title h2{margin:0;font-size:16.5px;font-weight:800;letter-spacing:-.01em;
  white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.head-meta{margin-top:3px;color:var(--muted);font-size:12.5px;font-weight:500;line-height:1.5;
  overflow-wrap:anywhere}
.segmented{display:flex;flex:none;padding:4px;border-radius:999px;gap:2px;
  background:rgba(0,0,0,.34);border:1px solid var(--rim-soft);
  box-shadow:inset 0 2px 8px rgba(0,0,0,.35)}
.segmented button{padding:7px 14px;border-radius:999px;font-size:12.5px;font-weight:700;color:var(--muted);
  transition:.25s var(--ease)}
.segmented button:hover{color:var(--text)}
.segmented button.active{color:#d7f5ef;background:linear-gradient(160deg,rgba(45,212,191,.30),rgba(13,148,136,.20));
  border:1px solid rgba(45,212,191,.38);padding:6px 13px;
  box-shadow:inset 0 1px 0 rgba(255,255,255,.16)}
.messages{flex:1;overflow-y:auto;min-height:0;padding:24px 26px 14px;display:none;
  scrollbar-width:thin;scrollbar-color:rgba(255,255,255,.18) transparent}
.threadpane.has-thread .messages{display:block}
.day-sep{display:flex;justify-content:center;margin:18px 0 14px}
.day-sep span{padding:5px 13px;border-radius:999px;font-size:11.5px;font-weight:700;color:var(--muted);
  background:rgba(255,255,255,.06);border:1px solid var(--rim-soft);
  box-shadow:inset 0 1px 0 rgba(255,255,255,.08)}
.row{display:flex;margin:3px 0}
.row.fresh{animation:msg-in .45s var(--ease) both}
@keyframes msg-in{from{opacity:0;transform:translateY(12px) scale(.97)}to{opacity:1;transform:none}}
.row.dev{justify-content:flex-end}
.bubble{max-width:min(68%,560px);padding:11px 15px 8px;border-radius:21px;position:relative;
  font-size:14.5px;overflow-wrap:anywhere;white-space:pre-wrap}
.row.user .bubble{border-bottom-left-radius:7px;color:var(--text);
  background:linear-gradient(160deg,rgba(255,255,255,.10),rgba(255,255,255,.055));
  border:1px solid var(--rim);
  box-shadow:0 4px 14px rgba(0,0,0,.22),inset 0 1px 0 rgba(255,255,255,.12)}
.row.dev .bubble{border-bottom-right-radius:7px;color:#eafffa;
  background:linear-gradient(155deg,#14b8a6,#0d9488 55%,#0f766e);
  border:1px solid rgba(94,234,212,.45);
  box-shadow:0 4px 14px rgba(13,148,136,.20),inset 0 1px 0 rgba(255,255,255,.28)}
.bubble .when{display:flex;align-items:center;gap:4px;justify-content:flex-end;margin-top:5px;
  font-size:11px;font-weight:600;opacity:.72}
.bubble .when svg{width:15px;height:15px}
.composer{display:none;padding:12px 20px calc(16px + env(safe-area-inset-bottom))}
.threadpane.has-thread .composer{display:block}
.composer-box{display:flex;align-items:flex-end;gap:10px;padding:8px 8px 8px 20px;border-radius:26px;
  background:linear-gradient(160deg,rgba(255,255,255,.085),rgba(255,255,255,.04));
  border:1px solid var(--rim);
  box-shadow:0 18px 44px rgba(0,0,0,.42),inset 0 1px 0 rgba(255,255,255,.14);
  backdrop-filter:blur(22px) saturate(150%);-webkit-backdrop-filter:blur(22px) saturate(150%);
  transition:border-color .25s,box-shadow .25s}
.composer-box:focus-within{border-color:rgba(45,212,191,.5);
  box-shadow:0 18px 44px rgba(0,0,0,.42),0 0 0 4px rgba(45,212,191,.12),inset 0 1px 0 rgba(255,255,255,.14)}
.composer textarea{flex:1;min-width:0;resize:none;border:0;background:none;padding:9px 0;
  font-size:15px;line-height:1.45;max-height:140px;overflow-y:auto}
.composer textarea:focus{outline:none}
.composer textarea::placeholder{color:var(--placeholder)}
.send-btn{width:46px;height:46px;flex:none;border-radius:50%;display:grid;place-items:center;color:#04211c;
  background:linear-gradient(160deg,#5eead4,var(--teal) 50%,var(--teal-deep));
  box-shadow:0 10px 24px rgba(13,148,136,.42),inset 0 1px 0 rgba(255,255,255,.55);
  transition:transform .2s var(--ease),opacity .2s,filter .2s}
.send-btn svg{width:20px;height:20px;transform:translateX(1px)}
.send-btn:hover{filter:brightness(1.07)}
.send-btn:active{transform:scale(.9)}
.send-btn[disabled]{pointer-events:none;color:var(--faint);filter:none;
  background:rgba(255,255,255,.07);border:1px solid var(--rim-soft);box-shadow:none}
.row{touch-action:pan-y}
.bubble{transition:transform .18s var(--ease);will-change:transform}
.bubble .quote{display:block;border-left:3px solid var(--teal);background:rgba(255,255,255,.07);
  border-radius:8px;padding:6px 9px;margin-bottom:7px;font-size:12.5px;line-height:1.35;opacity:.92}
.bubble .quote b{display:block;font-size:11px;letter-spacing:.02em;color:var(--teal);margin-bottom:2px}
.quote-bar{display:none;align-items:center;gap:10px;margin:0 4px 8px;padding:9px 12px;border-radius:16px;
  border-left:3px solid var(--teal);background:rgba(255,255,255,.06);font-size:13px}
.quote-bar.on{display:flex}
.quote-bar .q-main{flex:1;min-width:0}
.quote-bar .q-main b{display:block;font-size:11px;color:var(--teal)}
.quote-bar .q-main span{display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;opacity:.9}
.quote-bar button{flex:none;width:30px;height:30px;border-radius:50%;border:0;cursor:pointer;
  background:rgba(255,255,255,.09);color:var(--text);font-size:15px;line-height:1}
.composer-hint{margin:9px 6px 0;color:var(--faint);font-size:11.5px;font-weight:600;text-align:center}

/* ---------- toast ---------- */
#toast{position:fixed;left:50%;bottom:calc(24px + env(safe-area-inset-bottom));z-index:50;
  transform:translate(-50%,80px);opacity:0;pointer-events:none;
  padding:12px 20px;border-radius:999px;font-size:13.5px;font-weight:700;
  transition:.45s var(--ease)}
#toast.show{transform:translate(-50%,0);opacity:1}
#toast.err{color:#ffd9df;border-color:rgba(251,113,133,.45)}

/* ---------- responsif HP ---------- */
@media (max-width:860px){
  #app{padding:0}
  .shell{border-radius:0;border:0;grid-template-columns:minmax(0,1fr);box-shadow:none}
  .sidebar{border-right:0}
  .threadpane{position:fixed;inset:0;z-index:10;background:#0a0e11;
    transform:translateX(102%);transition:transform .48s var(--ease);
    box-shadow:-24px 0 60px rgba(0,0,0,.5)}
  .shell.show-thread .threadpane{transform:none}
  .back-btn{display:grid}
  .thread-head{padding:calc(12px + env(safe-area-inset-top)) 14px 12px;flex-wrap:wrap}
  .segmented{order:3;width:100%}
  .segmented button{flex:1}
  .messages{padding:18px 14px 10px}
  .bubble{max-width:84%}
  .composer{padding:10px 12px calc(12px + env(safe-area-inset-bottom))}
  .composer-hint{display:none}
  .filters{padding:12px 16px 10px}
  .side-head{padding-left:16px;padding-right:16px}
  .stats{gap:6px}.stat{padding:9px 10px 8px 12px}.stat b{font-size:17px}
  .head-title{flex-wrap:wrap;row-gap:4px}
  #head-avatar{width:40px;height:40px;border-radius:13px}
  .side-head{padding-top:calc(16px + env(safe-area-inset-top))}
}
@media (prefers-reduced-motion:reduce){
  *,*::before,*::after{animation-duration:.01ms!important;animation-iteration-count:1!important;
    transition-duration:.01ms!important}
}
</style>
</head>
<body>
<div class="aurora" aria-hidden="true"><i></i><i></i><i></i></div>

<section id="gate">
  <form class="gate-card glass" id="gate-card" autocomplete="off">
    <div class="logo-mark" aria-hidden="true">
      <svg viewBox="0 0 120 120" fill="currentColor"><polygon points="31,22 46,22 28,98 13,98"/><polygon points="54,22 103,22 98,40 49,40"/><polygon points="47,51 92,51 87,69 42,69"/><polygon points="40,80 91,80 86,98 35,98"/></svg>
    </div>
    <h1>Inbox Feedback</h1>
    <p>Request fitur, feedback, dan issue dari pengguna Euristic. Masukkan kunci admin untuk membuka inbox.</p>
    <div class="field">
      <input id="key" type="password" placeholder="Kunci admin" autocomplete="current-password" aria-label="Kunci admin">
      <button type="button" class="eye" id="eye" aria-label="Tampilkan kunci">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/></svg>
      </button>
    </div>
    <button class="btn-primary" id="gate-btn" type="submit">Buka inbox</button>
    <p class="gate-error" id="gate-error" role="alert"></p>
  </form>
</section>

<section id="app" aria-label="Inbox feedback Euristic">
  <div class="shell glass" id="shell">
    <aside class="sidebar">
      <div class="side-head">
        <div class="brand">
          <div class="logo-mark" aria-hidden="true">
            <svg viewBox="0 0 120 120" fill="currentColor"><polygon points="31,22 46,22 28,98 13,98"/><polygon points="54,22 103,22 98,40 49,40"/><polygon points="47,51 92,51 87,69 42,69"/><polygon points="40,80 91,80 86,98 35,98"/></svg>
          </div>
          <div>
            <h1>Inbox Feedback</h1>
            <small>Euristic · developer</small>
          </div>
          <button class="icon-btn" id="refresh" aria-label="Muat ulang" title="Muat ulang">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 12a9 9 0 1 1-2.64-6.36"/><path d="M21 3v6h-6"/></svg>
          </button>
        </div>
        <div class="stats">
          <div class="stat open"><b id="stat-open">0</b><span>Terbuka</span></div>
          <div class="stat replied"><b id="stat-replied">0</b><span>Dibalas</span></div>
          <div class="stat closed"><b id="stat-closed">0</b><span>Ditutup</span></div>
        </div>
        <div class="search">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><circle cx="11" cy="11" r="7"/><path d="m21 21-4.3-4.3"/></svg>
          <input id="search" type="search" placeholder="Cari tiket, judul, isi pesan…" aria-label="Cari tiket">
        </div>
      </div>
      <nav class="filters" id="filters" aria-label="Filter tiket">
        <span class="filter-sep" aria-hidden="true">Status</span>
        <button class="chip active" data-filter="all">Semua</button>
        <button class="chip" data-filter="open">Terbuka</button>
        <button class="chip" data-filter="replied">Dibalas</button>
        <button class="chip" data-filter="closed">Ditutup</button>
        <span class="filter-sep" aria-hidden="true">Kategori</span>
        <button class="chip cat" data-filter="feature">Request Fitur</button>
        <button class="chip cat" data-filter="feedback">Feedback</button>
        <button class="chip cat" data-filter="issue">Issue</button>
      </nav>
      <div class="ticket-list" id="ticket-list" role="listbox" aria-label="Daftar tiket"></div>
      <div class="select-bar" id="select-bar">
        <span class="count" id="select-count">0 dipilih</span>
        <button type="button" id="select-all">Semua</button>
        <button type="button" id="select-cancel">Batal</button>
        <button type="button" class="danger" id="select-delete" disabled>Hapus</button>
      </div>
      <div class="side-foot">
        <span class="live-dot" aria-hidden="true"></span>
        <span id="sync-label">Sinkron otomatis</span>
        <button class="logout" id="select-mode" style="margin-left:0">Pilih</button>
        <button class="logout" id="logout">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/><path d="m16 17 5-5-5-5"/><path d="M21 12H9"/></svg>
          Keluar
        </button>
      </div>
    </aside>

    <section class="threadpane" id="threadpane">
      <div class="thread-empty">
        <div>
          <div class="logo-mark" aria-hidden="true">
            <svg viewBox="0 0 120 120" fill="currentColor"><polygon points="31,22 46,22 28,98 13,98"/><polygon points="54,22 103,22 98,40 49,40"/><polygon points="47,51 92,51 87,69 42,69"/><polygon points="40,80 91,80 86,98 35,98"/></svg>
          </div>
          <h2>Pilih tiket untuk membalas</h2>
          <p>Balasanmu tampil realtime di aplikasi pengirim, seperti chat WhatsApp.</p>
        </div>
      </div>
      <header class="thread-head">
        <button class="back-btn" id="back" aria-label="Kembali ke daftar tiket">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="m15 18-6-6 6-6"/></svg>
        </button>
        <div class="avatar" id="head-avatar" aria-hidden="true"></div>
        <div class="head-main">
          <div class="head-title"><h2 id="head-title"></h2><span id="head-status"></span></div>
          <div class="head-meta" id="head-meta"></div>
        </div>
        <div class="segmented" id="segmented" role="group" aria-label="Ubah status tiket">
          <button data-status="open">Terbuka</button>
          <button data-status="replied">Dibalas</button>
          <button data-status="closed">Ditutup</button>
        </div>
      </header>
      <div class="messages" id="messages" aria-live="polite"></div>
      <div class="composer">
        <div class="quote-bar" id="quote-bar">
          <div class="q-main"><b id="quote-who"></b><span id="quote-text"></span></div>
          <button type="button" id="quote-cancel" aria-label="Batalkan kutipan">×</button>
        </div>
        <div class="composer-box">
          <textarea id="composer" rows="1" placeholder="Balas sebagai developer…" aria-label="Balas sebagai developer"></textarea>
          <button class="send-btn" id="send" aria-label="Kirim balasan" disabled>
            <svg viewBox="0 0 24 24" fill="currentColor"><path d="M3.4 20.4 21.8 12 3.4 3.6l-.01 6.53L14 12 3.39 13.87z"/></svg>
          </button>
        </div>
        <p class="composer-hint">Enter untuk kirim · Shift + Enter baris baru · Geser pesan untuk membalas</p>
      </div>
    </section>
  </div>
</section>

<div id="toast" class="glass" role="status"></div>
<div class="modal-back" id="confirm-back" role="alertdialog" aria-modal="true" aria-labelledby="confirm-title">
  <div class="modal glass">
    <h3 id="confirm-title">Hapus tiket?</h3>
    <p id="confirm-text"></p>
    <div class="row-btns">
      <button type="button" id="confirm-cancel">Batal</button>
      <button type="button" class="danger" id="confirm-delete">Hapus</button>
    </div>
  </div>
</div>

<script>
"use strict";
var TYPE_LABEL = { feature: "Request Fitur", feedback: "Feedback", issue: "Issue" };
var STATUS_LABEL = { open: "Terbuka", replied: "Dibalas", closed: "Ditutup" };
var TYPE_ICON = {
  feature: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M9 18h6"/><path d="M10 22h4"/><path d="M12 2a7 7 0 0 0-4 12.7c.6.5 1 1.4 1 2.3h6c0-.9.4-1.8 1-2.3A7 7 0 0 0 12 2Z"/></svg>',
  feedback: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 11.5a8.38 8.38 0 0 1-.9 3.8 8.5 8.5 0 0 1-7.6 4.7 8.38 8.38 0 0 1-3.8-.9L3 21l1.9-5.7a8.38 8.38 0 0 1-.9-3.8 8.5 8.5 0 0 1 4.7-7.6 8.38 8.38 0 0 1 3.8-.9h.5a8.48 8.48 0 0 1 8 8Z"/></svg>',
  issue: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3Z"/><path d="M12 9v4"/><path d="M12 17h.01"/></svg>'
};
var TICKS = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="m2 13 4 4L14 9"/><path d="m9 16 1.5 1.5L20 8"/></svg>';
var state = { key: "", threads: [], selectedId: null, filter: "all", query: "", drafts: {}, poll: null, sending: false, seenTickets: {}, seenMsgs: {}, quote: null, selecting: false, checked: {} };
var $ = function (id) { return document.getElementById(id); };

function esc(s) {
  return String(s == null ? "" : s).replace(/[&<>"]/g, function (c) {
    return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c];
  });
}
function statusOf(t) { return STATUS_LABEL[t.status] ? t.status : "open"; }
function lastMsg(t) { return t.messages && t.messages.length ? t.messages[t.messages.length - 1] : null; }
function isUnread(t) { var m = lastMsg(t); return m && m.from !== "dev" && statusOf(t) !== "closed"; }
function relTime(ts) {
  var d = new Date(ts), now = new Date();
  var time = d.toLocaleTimeString("id-ID", { hour: "2-digit", minute: "2-digit" });
  if (d.toDateString() === now.toDateString()) return "Hari ini · " + time;
  var y = new Date(now); y.setDate(now.getDate() - 1);
  if (d.toDateString() === y.toDateString()) return "Kemarin · " + time;
  return d.toLocaleDateString("id-ID", { day: "numeric", month: "short" }) + " · " + time;
}
function clock(ts) {
  return new Date(ts).toLocaleTimeString("id-ID", { hour: "2-digit", minute: "2-digit" });
}
function dayLabel(ts) {
  var d = new Date(ts), now = new Date();
  if (d.toDateString() === now.toDateString()) return "Hari ini";
  var y = new Date(now); y.setDate(now.getDate() - 1);
  if (d.toDateString() === y.toDateString()) return "Kemarin";
  return d.toLocaleDateString("id-ID", { weekday: "long", day: "numeric", month: "long", year: "numeric" });
}
var toastTimer = null;
function toast(text, isErr) {
  var el = $("toast");
  el.textContent = text;
  el.className = "glass show" + (isErr ? " err" : "");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(function () { el.className = "glass"; }, 3200);
}
function api(path, opts) {
  opts = opts || {};
  opts.headers = Object.assign({ "x-admin-key": state.key }, opts.headers || {});
  return fetch(path, opts).then(function (r) {
    return r.json().catch(function () { return { ok: false, error: "bad_response" }; })
      .then(function (d) { return { status: r.status, data: d }; });
  });
}

/* ---------- daftar tiket ---------- */
function visibleThreads() {
  var q = state.query.trim().toLowerCase();
  return state.threads.filter(function (t) {
    if (state.filter !== "all") {
      if (STATUS_LABEL[state.filter]) { if (statusOf(t) !== state.filter) return false; }
      else if (t.type !== state.filter) return false;
    }
    if (!q) return true;
    var hay = ("#" + (t.ticketNo || "") + " " + (t.title || "") + " " + (t.contact || "") + " " +
      (t.messages || []).map(function (m) { return m.body; }).join(" ")).toLowerCase();
    return hay.indexOf(q) !== -1;
  });
}
function renderStats() {
  var c = { open: 0, replied: 0, closed: 0 };
  state.threads.forEach(function (t) { c[statusOf(t)]++; });
  $("stat-open").textContent = c.open;
  $("stat-replied").textContent = c.replied;
  $("stat-closed").textContent = c.closed;
  document.title = (c.open ? "(" + c.open + ") " : "") + "Inbox Feedback — Euristic";
}
function renderList() {
  renderStats();
  var list = visibleThreads(), el = $("ticket-list");
  if (!list.length) {
    el.innerHTML = '<div class="list-empty"><div class="logo-mark">' +
      '<svg viewBox="0 0 120 120" fill="currentColor"><polygon points="31,22 46,22 28,98 13,98"/><polygon points="54,22 103,22 98,40 49,40"/><polygon points="47,51 92,51 87,69 42,69"/><polygon points="40,80 91,80 86,98 35,98"/></svg></div>' +
      (state.threads.length
        ? "<b>Tidak ada tiket cocok</b><p>Coba kata kunci atau filter lain.</p>"
        : "<b>Inbox masih kosong</b><p>Request fitur, feedback, dan issue dari pengguna akan muncul di sini.</p>") +
      "</div>";
    return;
  }
  el.innerHTML = list.map(function (t, i) {
    var m = lastMsg(t), unread = isUnread(t), st = statusOf(t);
    var snippet = m ? ((m.from === "dev" ? "<b>Kamu:</b> " : "") + esc(m.body)) : "";
    var fresh = !state.seenTickets[t.id]; state.seenTickets[t.id] = true;
    return '<button class="ticket' + (t.id === state.selectedId ? " active" : "") +
      (state.checked[t.id] ? " checked" : "") +
      (unread ? " unread-card" : "") + (fresh ? " fresh" : "") +
      '" role="option" aria-selected="' + (t.id === state.selectedId) +
      '" data-id="' + esc(t.id) + '" style="animation-delay:' + Math.min(i * 45, 360) + 'ms">' +
      '<span class="check" aria-hidden="true">' + (state.checked[t.id] ? "✓" : "") + "</span>" +
      '<span class="avatar ' + esc(t.type) + '">' + (TYPE_ICON[t.type] || TYPE_ICON.feedback) + "</span>" +
      '<span class="ticket-main">' +
        '<span class="ticket-top"><span class="ticket-title">' + esc(t.title) + "</span>" +
        '<span class="ticket-time' + (unread ? " hot" : "") + '">' + relTime(t.updatedAt) + "</span></span>" +
        '<span class="ticket-snippet">' + snippet + "</span>" +
        '<span class="ticket-meta"><span class="tag ' + st + '">' + STATUS_LABEL[st] + "</span>" +
        '<span class="tag plain">#' + esc(t.ticketNo == null ? "-" : t.ticketNo) + " · " +
        esc(TYPE_LABEL[t.type] || t.type) + "</span>" +
        (unread ? '<span class="unread" aria-label="Belum dibalas">1</span>' : "") +
        "</span></span></button>";
  }).join("");
  Array.prototype.forEach.call(el.querySelectorAll(".ticket"), function (btn) {
    var pressTimer = null, longPressed = false;
    btn.addEventListener("pointerdown", function () {
      longPressed = false;
      pressTimer = setTimeout(function () {
        longPressed = true;
        if (!state.selecting) setSelecting(true);
        toggleChecked(btn.getAttribute("data-id"));
      }, 500);
    });
    ["pointerup", "pointerleave", "pointercancel"].forEach(function (ev) {
      btn.addEventListener(ev, function () { clearTimeout(pressTimer); });
    });
    btn.addEventListener("contextmenu", function (e) { e.preventDefault(); });
    btn.addEventListener("click", function () {
      if (longPressed) { longPressed = false; return; }
      if (state.selecting) toggleChecked(btn.getAttribute("data-id"));
      else selectThread(btn.getAttribute("data-id"));
    });
  });
}

/* ---------- thread ---------- */
function selected() {
  for (var i = 0; i < state.threads.length; i++)
    if (state.threads[i].id === state.selectedId) return state.threads[i];
  return null;
}
function renderThread(forceScroll) {
  var t = selected(), pane = $("threadpane");
  if (!t) { pane.className = "threadpane"; return; }
  pane.className = "threadpane has-thread";
  var st = statusOf(t);
  $("head-avatar").className = "avatar " + t.type;
  $("head-avatar").innerHTML = TYPE_ICON[t.type] || TYPE_ICON.feedback;
  $("head-title").textContent = t.title;
  $("head-status").innerHTML = '<span class="tag ' + st + '">' + STATUS_LABEL[st] + "</span>";
  var meta = ["Tiket #" + (t.ticketNo == null ? "-" : t.ticketNo), TYPE_LABEL[t.type] || t.type];
  if (t.device) meta.push(t.device);
  if (t.appVersion) meta.push("Euristic " + t.appVersion);
  if (t.contact) meta.push(t.contact);
  meta.push("dibuat " + new Date(t.createdAt).toLocaleDateString("id-ID",
    { day: "numeric", month: "short", year: "numeric" }));
  $("head-meta").textContent = meta.join("  ·  ");
  Array.prototype.forEach.call($("segmented").querySelectorAll("button"), function (b) {
    b.className = b.getAttribute("data-status") === st ? "active" : "";
  });
  var box = $("messages");
  var nearBottom = box.scrollHeight - box.scrollTop - box.clientHeight < 140;
  var html = "", lastDay = "";
  (t.messages || []).forEach(function (m, i) {
    var day = new Date(m.at).toDateString();
    if (day !== lastDay) { lastDay = day; html += '<div class="day-sep"><span>' + dayLabel(m.at) + "</span></div>"; }
    var dev = m.from === "dev";
    var mkey = t.id + ":" + i + ":" + m.at;
    var mfresh = !state.seenMsgs[mkey]; state.seenMsgs[mkey] = true;
    var quoteHtml = m.replyTo
      ? '<span class="quote"><b>' + (m.replyTo.from === "dev" ? "Developer" : "Pengguna") +
        "</b>" + esc(m.replyTo.body) + "</span>"
      : "";
    html += '<div class="row ' + (dev ? "dev" : "user") + (mfresh ? " fresh" : "") +
      '" style="animation-delay:' + Math.min(i * 40, 320) + 'ms"><div class="bubble" data-idx="' + i + '">' +
      quoteHtml + esc(m.body) +
      '<span class="when">' + clock(m.at) + (dev ? TICKS : "") + "</span></div></div>";
  });
  box.innerHTML = html;
  attachSwipe(box, t);
  if (forceScroll || nearBottom) box.scrollTop = box.scrollHeight;
  var ta = $("composer");
  if (document.activeElement !== ta) ta.value = state.drafts[t.id] || "";
  autoGrow(); syncSend();
}
function setQuote(q) {
  state.quote = q;
  var bar = $("quote-bar");
  if (!q) { bar.className = "quote-bar"; return; }
  $("quote-who").textContent = q.from === "dev" ? "Membalas Developer" : "Membalas Pengguna";
  $("quote-text").textContent = q.body;
  bar.className = "quote-bar on";
  $("composer").focus();
}
/* Geser pesan ke kanan untuk membalas, seperti WhatsApp. */
function attachSwipe(box, t) {
  Array.prototype.forEach.call(box.querySelectorAll(".bubble"), function (bubble) {
    var startX = 0, startY = 0, dx = 0, tracking = false;
    bubble.addEventListener("pointerdown", function (e) {
      startX = e.clientX; startY = e.clientY; dx = 0; tracking = true;
      bubble.style.transition = "none";
    });
    bubble.addEventListener("pointermove", function (e) {
      if (!tracking) return;
      dx = e.clientX - startX;
      var dy = Math.abs(e.clientY - startY);
      if (dy > 24 && dx < 12) { tracking = false; bubble.style.transform = ""; return; }
      if (dx > 0) bubble.style.transform = "translateX(" + Math.min(dx, 84) + "px)";
    });
    function end() {
      if (!tracking) return;
      tracking = false;
      bubble.style.transition = "";
      bubble.style.transform = "";
      if (dx >= 56) {
        var m = (t.messages || [])[Number(bubble.getAttribute("data-idx"))];
        if (m) setQuote({ from: m.from === "dev" ? "dev" : "user",
          body: String(m.body || "").slice(0, 280), at: m.at || 0 });
      }
      dx = 0;
    }
    bubble.addEventListener("pointerup", end);
    bubble.addEventListener("pointercancel", end);
  });
}
function setSelecting(on) {
  state.selecting = on;
  if (!on) state.checked = {};
  document.body.classList.toggle("selecting", on);
  $("select-bar").className = "select-bar" + (on ? " on" : "");
  syncSelectBar();
  renderList();
}
function toggleChecked(id) {
  if (state.checked[id]) delete state.checked[id]; else state.checked[id] = true;
  syncSelectBar();
  renderList();
}
function checkedIds() { return Object.keys(state.checked); }
function syncSelectBar() {
  var n = checkedIds().length;
  $("select-count").textContent = n + " dipilih";
  $("select-delete").disabled = n === 0;
  $("select-delete").textContent = n ? "Hapus (" + n + ")" : "Hapus";
}
function batchDelete() {
  var ids = checkedIds();
  if (!ids.length) return;
  $("confirm-delete").disabled = true;
  api("/api/admin/feedback/delete", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ ids: ids })
  }).then(function (res) {
    $("confirm-delete").disabled = false;
    $("confirm-back").className = "modal-back";
    if (!res.data.ok) { toast("Gagal menghapus tiket.", true); return; }
    state.threads = state.threads.filter(function (t) { return !state.checked[t.id]; });
    if (state.selectedId && state.checked[state.selectedId]) {
      state.selectedId = null;
      $("shell").classList.remove("show-thread");
    }
    setSelecting(false);
    renderList(); renderThread(false);
    toast(res.data.deleted + " tiket dihapus.");
  }).catch(function () {
    $("confirm-delete").disabled = false;
    toast("Jaringan bermasalah, tiket belum terhapus.", true);
  });
}
function selectThread(id) {
  var prev = selected();
  if (prev) state.drafts[prev.id] = $("composer").value;
  state.selectedId = id;
  setQuote(null);
  $("shell").classList.add("show-thread");
  renderList(); renderThread(true);
}
function autoGrow() {
  var ta = $("composer");
  ta.style.height = "auto";
  ta.style.height = Math.min(ta.scrollHeight, 140) + "px";
}
function syncSend() { $("send").disabled = !$("composer").value.trim() || state.sending; }

/* ---------- muat & sinkron ---------- */
function load(silent) {
  if (!silent) $("refresh").classList.add("spinning");
  return api("/api/admin/feedback").then(function (res) {
    $("refresh").classList.remove("spinning");
    if (res.status === 401) { logout(); toast("Kunci admin tidak valid.", true); return false; }
    if (!res.data.ok) { if (!silent) toast("Gagal memuat inbox.", true); return false; }
    state.threads = res.data.threads || [];
    if (state.selectedId && !selected()) state.selectedId = null;
    renderList(); renderThread(false);
    $("sync-label").textContent = "Sinkron " + clock(Date.now());
    return true;
  }).catch(function () {
    $("refresh").classList.remove("spinning");
    if (!silent) toast("Jaringan bermasalah, coba lagi.", true);
    return false;
  });
}
function startPoll() {
  clearInterval(state.poll);
  state.poll = setInterval(function () { if (!document.hidden) load(true); }, 12000);
}
function enterApp() {
  $("gate").style.display = "none";
  $("app").className = "on";
  renderList(); renderThread(true);
  startPoll();
}
function logout() {
  clearInterval(state.poll);
  state.key = ""; state.threads = []; state.selectedId = null; state.drafts = {};
  state.seenTickets = {}; state.seenMsgs = {};
  try { sessionStorage.removeItem("euristic-admin-key"); } catch (e) {}
  $("app").className = "";
  $("gate").style.display = "grid";
  $("key").value = "";
  $("shell").classList.remove("show-thread");
}

/* ---------- aksi ---------- */
function sendReply() {
  var t = selected(), ta = $("composer"), body = ta.value.trim();
  if (!t || !body || state.sending) return;
  state.sending = true; syncSend();
  api("/api/admin/feedback/" + encodeURIComponent(t.id) + "/reply", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify(state.quote ? { body: body, replyTo: state.quote } : { body: body })
  }).then(function (res) {
    state.sending = false;
    if (!res.data.ok) { syncSend(); toast("Balasan gagal terkirim.", true); return; }
    ta.value = ""; setQuote(null); delete state.drafts[t.id]; autoGrow(); syncSend();
    for (var i = 0; i < state.threads.length; i++)
      if (state.threads[i].id === t.id) state.threads[i] = res.data.thread;
    state.threads.sort(function (a, b) { return b.updatedAt - a.updatedAt; });
    renderList(); renderThread(true);
    toast("Balasan terkirim ke pengguna.");
    ta.focus();
  }).catch(function () {
    state.sending = false; syncSend();
    toast("Jaringan bermasalah, balasan belum terkirim.", true);
  });
}
function setStatus(status) {
  var t = selected();
  if (!t || statusOf(t) === status) return;
  api("/api/admin/feedback/" + encodeURIComponent(t.id) + "/status", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ status: status })
  }).then(function (res) {
    if (!res.data.ok) { toast("Status gagal diubah.", true); return; }
    for (var i = 0; i < state.threads.length; i++)
      if (state.threads[i].id === t.id) state.threads[i] = res.data.thread;
    renderList(); renderThread(false);
    toast("Status tiket #" + (t.ticketNo == null ? "-" : t.ticketNo) + ": " + STATUS_LABEL[status] + ".");
  }).catch(function () { toast("Jaringan bermasalah.", true); });
}

/* ---------- peristiwa ---------- */
$("gate-card").addEventListener("submit", function (e) {
  e.preventDefault();
  var key = $("key").value.trim();
  if (!key) { $("gate-error").textContent = "Masukkan kunci admin dulu."; return; }
  state.key = key;
  $("gate-btn").disabled = true;
  $("gate-btn").textContent = "Membuka…";
  $("gate-error").textContent = "";
  api("/api/admin/feedback").then(function (res) {
    $("gate-btn").disabled = false;
    $("gate-btn").textContent = "Buka inbox";
    if (res.status === 401 || !res.data.ok) {
      state.key = "";
      $("gate-error").textContent = "Kunci admin salah. Coba lagi.";
      var card = $("gate-card");
      card.classList.remove("shake"); void card.offsetWidth; card.classList.add("shake");
      $("key").select();
      return;
    }
    try { sessionStorage.setItem("euristic-admin-key", key); } catch (err) {}
    state.threads = res.data.threads || [];
    enterApp();
  }).catch(function () {
    $("gate-btn").disabled = false;
    $("gate-btn").textContent = "Buka inbox";
    $("gate-error").textContent = "Jaringan bermasalah, coba lagi.";
  });
});
$("eye").addEventListener("click", function () {
  var input = $("key");
  input.type = input.type === "password" ? "text" : "password";
  input.focus();
});
$("refresh").addEventListener("click", function () { load(false); });
$("logout").addEventListener("click", logout);
$("back").addEventListener("click", function () { $("shell").classList.remove("show-thread"); });
$("search").addEventListener("input", function (e) { state.query = e.target.value; renderList(); });
Array.prototype.forEach.call($("filters").querySelectorAll(".chip"), function (chip) {
  chip.addEventListener("click", function () {
    state.filter = chip.getAttribute("data-filter");
    Array.prototype.forEach.call($("filters").querySelectorAll(".chip"), function (c) {
      c.classList.toggle("active", c === chip);
    });
    renderList();
  });
});
Array.prototype.forEach.call($("segmented").querySelectorAll("button"), function (b) {
  b.addEventListener("click", function () { setStatus(b.getAttribute("data-status")); });
});
$("composer").addEventListener("input", function () {
  var t = selected();
  if (t) state.drafts[t.id] = $("composer").value;
  autoGrow(); syncSend();
});
$("composer").addEventListener("keydown", function (e) {
  if (e.key === "Enter" && !e.shiftKey) { e.preventDefault(); sendReply(); }
});
$("send").addEventListener("click", sendReply);
$("quote-cancel").addEventListener("click", function () { setQuote(null); });
$("select-mode").addEventListener("click", function () { setSelecting(!state.selecting); });
$("select-cancel").addEventListener("click", function () { setSelecting(false); });
$("select-all").addEventListener("click", function () {
  visibleThreads().forEach(function (t) { state.checked[t.id] = true; });
  syncSelectBar(); renderList();
});
$("select-delete").addEventListener("click", function () {
  var n = checkedIds().length;
  if (!n) return;
  $("confirm-text").textContent = n + " tiket akan dihapus permanen dari inbox dan Firebase. " +
    "Pengguna tidak bisa lagi melihat percakapan ini. Tindakan ini tidak bisa dibatalkan.";
  $("confirm-back").className = "modal-back on";
});
$("confirm-cancel").addEventListener("click", function () { $("confirm-back").className = "modal-back"; });
$("confirm-back").addEventListener("click", function (e) {
  if (e.target === $("confirm-back")) $("confirm-back").className = "modal-back";
});
$("confirm-delete").addEventListener("click", batchDelete);
document.addEventListener("keydown", function (e) {
  if (e.key === "Escape") $("shell").classList.remove("show-thread");
});

/* ---------- mulai: pulihkan sesi tab ini ---------- */
(function init() {
  var saved = "";
  try { saved = sessionStorage.getItem("euristic-admin-key") || ""; } catch (e) {}
  if (saved) {
    state.key = saved;
    api("/api/admin/feedback").then(function (res) {
      if (res.data && res.data.ok) {
        state.threads = res.data.threads || [];
        enterApp();
      } else { state.key = ""; $("key").focus(); }
    }).catch(function () { $("key").focus(); });
  } else {
    $("key").focus();
  }
})();
</script>
</body>
</html>`;
}

// ------------------------------------------------------------------ Worker

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;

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
      return html(feedbackAdminPage());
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
      await mirrorTicketToFirebase(this.env, this.publicThread(threads[id]));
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
        await mirrorTicketToFirebase(this.env, this.publicThread(thread));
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
      for (const id of ids) {
        if (threads[id]) { delete threads[id]; deleted++; }
      }
      await this.saveThreads(threads);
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
      await mirrorTicketToFirebase(this.env, this.publicThread(thread));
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
      await mirrorTicketToFirebase(this.env, this.publicThread(thread));
      return json({ ok: true, thread: this.publicThread(thread) });
    }

    return json({ ok: false, error: "not_found" }, 404);
  }
}

// ------------------------------------------------- Firebase RTDB mirror
// Tickets mirror to Firebase Realtime Database (project xbibz-tools,
// asia-southeast1) at /euristicTickets/{id} so the app can stream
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
async function deleteTicketFromFirebase(env, id) {
  try {
    const token = await firebaseAccessToken(env);
    if (!token) return;
    await fetch(`${RTDB_BASE}/euristicTickets/${id}.json`, {
      method: "DELETE",
      headers: { authorization: `Bearer ${token}` },
    });
  } catch { /* mirror is best-effort */ }
}

/** Best-effort mirror; feedback never fails because Firebase did. */
async function mirrorTicketToFirebase(env, thread) {
  try {
    const token = await firebaseAccessToken(env);
    if (!token) return;
    await fetch(`${RTDB_BASE}/euristicTickets/${thread.id}.json`, {
      method: "PUT",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${token}`,
      },
      body: JSON.stringify(thread),
    });
  } catch { /* mirror is best-effort */ }
}
