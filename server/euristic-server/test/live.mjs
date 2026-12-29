#!/usr/bin/env node
// Live end-to-end test against https://euristic.xbibzsubdo.web.id
// Covers: health/index, room create, join landing (valid+invalid),
// two clients joining via invite link and via raw code, host
// play/pause/seek/song-change with latency + drift measurement,
// guest/host rate limits, ping/pong, Titik Temu blend, guest reconnect,
// host_left + host reconnect, room_not_found, room_full, name sanitation,
// update passthrough (manifest + APK HEAD + Range), POST rate limit,
// and empty-room expiry via the real 10-minute DO alarm (no backdoor).
// Writes a transcript to ../test-live.log. Exit code 1 on any failure.
//
// Usage: node test/live.mjs [--skip-expiry-wait]

import { writeFileSync, appendFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import path from "node:path";

const BASE = "https://euristic.xbibzsubdo.web.id";
const SKIP_EXPIRY = process.argv.includes("--skip-expiry-wait");
const logPath = path.join(path.dirname(path.dirname(fileURLToPath(import.meta.url))), "test-live.log");

let failures = 0;
let checks = 0;
function log(line = "") {
  const stamped = `[${new Date().toISOString()}] ${line}`;
  console.log(stamped);
  appendFileSync(logPath, stamped + "\n");
}
function check(name, condition, detail = "") {
  checks++;
  if (condition) log(`PASS ${name}${detail ? " — " + detail : ""}`);
  else {
    failures++;
    log(`FAIL ${name}${detail ? " — " + detail : ""}`);
  }
  return condition;
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// ------------------------------------------------------------- WS client
class Client {
  constructor(label) {
    this.label = label;
    this.messages = []; // {at, msg}
    this.waiters = [];
  }
  connect(url) {
    return new Promise((resolve, reject) => {
      this.ws = new WebSocket(url);
      const timer = setTimeout(() => reject(new Error(`${this.label}: connect timeout`)), 15000);
      this.ws.addEventListener("open", () => { clearTimeout(timer); resolve(); });
      this.ws.addEventListener("error", (e) => { clearTimeout(timer); reject(new Error(`${this.label}: ws error`)); });
      this.ws.addEventListener("message", (e) => {
        const entry = { at: Date.now(), msg: JSON.parse(e.data) };
        this.messages.push(entry);
        this.waiters = this.waiters.filter((w) => !w(entry));
      });
      this.ws.addEventListener("close", (e) => {
        this.closed = { code: e.code, reason: e.reason };
      });
    });
  }
  send(obj) { this.ws.send(JSON.stringify(obj)); }
  close() { try { this.ws.close(); } catch { /* gone */ } }
  /** Wait for a message matching pred that arrives after `sinceIndex`. */
  waitFor(pred, timeoutMs = 5000, sinceIndex = 0) {
    const existing = this.messages.slice(sinceIndex).find((e) => pred(e.msg));
    if (existing) return Promise.resolve(existing);
    return new Promise((resolve, reject) => {
      const timer = setTimeout(
        () => reject(new Error(`${this.label}: timeout waiting for message`)), timeoutMs);
      this.waiters.push((entry) => {
        if (pred(entry.msg)) { clearTimeout(timer); resolve(entry); return true; }
        return false;
      });
    });
  }
  mark() { return this.messages.length; }
}

async function createRoom(name) {
  const res = await fetch(`${BASE}/api/rooms`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ name }),
  });
  return { status: res.status, body: await res.json().catch(() => null), headers: res.headers };
}

writeFileSync(logPath, "");
log(`euristic-server live test against ${BASE}`);

// Expiry room first: its 10-minute empty-room alarm clock starts now and
// is verified at the end of the run (real alarm, no test backdoor).
const expiryRoom = await createRoom("ExpiryProbe");
check("expiry room created", expiryRoom.status === 201, `code=${expiryRoom.body?.code}`);
const expiryCreatedAt = Date.now();

// ---------------------------------------------------------------- health
{
  const res = await fetch(`${BASE}/health`);
  const body = await res.json();
  check("GET /health 200", res.status === 200 && body.ok === true &&
    body.service === "euristic-server" && !!body.version && !!body.time,
    JSON.stringify(body));
  const index = await fetch(`${BASE}/`);
  const text = await index.text();
  check("GET / index HTML", index.status === 200 && text.includes("Titik Temu") &&
    text.includes("Dengar Bersama") && text.includes("/health"));
  const pre = await fetch(`${BASE}/api/rooms`, { method: "OPTIONS" });
  check("CORS preflight POST /api/rooms", pre.status === 204 &&
    pre.headers.get("access-control-allow-origin") === "*");
}

// ------------------------------------------------------------ room create
const room = await createRoom("HostBudi");
check("POST /api/rooms 201", room.status === 201, `status=${room.status}`);
const { code, hostToken, inviteUrl, wsUrl } = room.body ?? {};
check("room code format", /^[0-9A-HJKMNP-TV-Z]{8}$/.test(code ?? ""), `code=${code}`);
check("hostToken present (32 bytes)", typeof hostToken === "string" && hostToken.length >= 43,
  `len=${hostToken?.length}`);
check("inviteUrl shape", inviteUrl === `${BASE}/join/${code}`, inviteUrl);
check("wsUrl shape", wsUrl === `wss://euristic.xbibzsubdo.web.id/api/rooms/${code}/ws`, wsUrl);

// ------------------------------------------------------------- join page
let inviteCode = null;
{
  const res = await fetch(inviteUrl);
  const text = await res.text();
  const deep = text.match(/euristic:\/\/join\/([0-9A-HJKMNP-TV-Z]{8})/);
  inviteCode = deep?.[1] ?? null;
  check("GET /join/CODE 200 + deep link", res.status === 200 && inviteCode === code &&
    text.includes(code), `deepLinkCode=${inviteCode}`);
  const bad = await fetch(`${BASE}/join/ABC`);
  check("GET /join/<invalid> 404 HTML", bad.status === 404 &&
    (await bad.text()).includes("tidak valid"));
  const bad2 = await fetch(`${BASE}/join/UUUUUUUU`);
  check("GET /join/UUUUUUUU 404 (U not Crockford)", bad2.status === 404);
}

// ------------------------------------------------- join: invite + code
let host = new Client("host");
await host.connect(`${wsUrl}?name=${encodeURIComponent("HostBudi")}&token=${encodeURIComponent(hostToken)}`);
const hostWelcome = await host.waitFor((m) => m.type === "welcome");
check("host welcome isHost", hostWelcome.msg.isHost === true &&
  hostWelcome.msg.code === code && Array.isArray(hostWelcome.msg.participants),
  `participants=${hostWelcome.msg.participants.length}`);

// Guest A joins the way the invite link intends: code parsed from /join page.
let guestA = new Client("guestA-invite");
await guestA.connect(`wss://euristic.xbibzsubdo.web.id/api/rooms/${inviteCode}/ws?name=${encodeURIComponent("Sari")}`);
const guestAWelcome = await guestA.waitFor((m) => m.type === "welcome");
check("guest via invite link joins", guestAWelcome.msg.isHost === false &&
  guestAWelcome.msg.participants.length === 2,
  `participants=${guestAWelcome.msg.participants.map((p) => p.name).join(",")}`);

// Guest B joins with the raw code typed manually (+ messy name to sanitize).
const guestB = new Client("guestB-code");
await guestB.connect(`wss://euristic.xbibzsubdo.web.id/api/rooms/${code.toLowerCase()}/ws?name=${encodeURIComponent("  Dedi\n  Pratama  " + "x".repeat(50))}`);
const guestBWelcome = await guestB.waitFor((m) => m.type === "welcome");
const dedi = guestBWelcome.msg.participants.find((p) => p.name.startsWith("Dedi"));
check("guest via raw code joins, name sanitized <=40",
  guestBWelcome.msg.participants.length === 3 && !!dedi && dedi.name.length <= 40 &&
  !dedi.name.includes("\n"), `name="${dedi?.name}" len=${dedi?.name.length}`);
const hostSawParticipants = await host.waitFor(
  (m) => m.type === "participants" && m.participants.length === 3);
check("host notified of participants", !!hostSawParticipants);
guestB.send({ type: "leave" });
await sleep(400);
guestB.close();

// ------------------------------------------- state sync: latency + drift
async function hostStateAndMeasure(label, state) {
  const mark = guestA.mark();
  const sentAt = Date.now();
  host.send({ type: "state", state: { ...state, sentAtMs: sentAt } });
  const entry = await guestA.waitFor(
    (m) => m.type === "state" && m.state.songId === state.songId &&
      m.state.positionMs === state.positionMs && m.state.playing === state.playing,
    5000, mark);
  const latency = entry.at - sentAt;
  // Guest-side drift compensation: extrapolate position by elapsed time.
  const guestPosition = state.playing
    ? entry.msg.state.positionMs + (entry.at - entry.msg.state.sentAtMs)
    : entry.msg.state.positionMs;
  const hostPositionAtReceipt = state.playing
    ? state.positionMs + (entry.at - sentAt)
    : state.positionMs;
  const drift = Math.abs(guestPosition - hostPositionAtReceipt);
  check(`state ${label}: guest received <1s`, latency < 1000,
    `latency=${latency}ms drift(compensated)=${drift}ms uncompensatedWouldBe=${state.playing ? latency : 0}ms`);
  return latency;
}
await hostStateAndMeasure("play lagu-1 @0", {
  songId: "lagu-1", title: "Lagu Satu", artist: "Artis A", album: "Album",
  durationMs: 210000, positionMs: 0, playing: true,
});
await sleep(350);
await hostStateAndMeasure("seek lagu-1 @60000", {
  songId: "lagu-1", title: "Lagu Satu", artist: "Artis A",
  durationMs: 210000, positionMs: 60000, playing: true,
});
await sleep(350);
await hostStateAndMeasure("pause lagu-1 @61500", {
  songId: "lagu-1", title: "Lagu Satu", artist: "Artis A",
  durationMs: 210000, positionMs: 61500, playing: false,
});
await sleep(350);
await hostStateAndMeasure("ganti lagu-2 play @0", {
  songId: "lagu-2", title: "Lagu Dua", artist: "Artis B",
  durationMs: 180000, positionMs: 0, playing: true,
});

// ------------------------------------------------------------- ping/pong
{
  const mark = guestA.mark();
  const t = Date.now();
  guestA.send({ type: "ping", t });
  const pong = await guestA.waitFor((m) => m.type === "pong" && m.t === t, 5000, mark);
  check("ping/pong", pong.msg.serverTime > 0, `rtt=${pong.at - t}ms`);
}

// ---------------------------------------------- guest state + spam denied
{
  const mark = guestA.mark();
  for (let i = 0; i < 6; i++) {
    guestA.send({ type: "state", state: { songId: "bajakan", positionMs: i, playing: true } });
  }
  await sleep(800);
  const errors = guestA.messages.slice(mark).filter(
    (e) => e.msg.type === "error" && e.msg.code === "not_host");
  check("guest state rejected (not_host) x6 spam", errors.length === 6,
    `not_host errors=${errors.length}/6`);
}

// ------------------------------------------------ host spam rate limited
{
  await sleep(1100); // clear the 4/s window
  const guestMark = guestA.mark();
  const hostMark = host.mark();
  for (let i = 0; i < 10; i++) {
    host.send({ type: "state", state: { songId: "spam", positionMs: i * 1000, playing: true, sentAtMs: Date.now() } });
  }
  await sleep(900);
  const received = guestA.messages.slice(guestMark).filter(
    (e) => e.msg.type === "state" && e.msg.state.songId === "spam");
  const limited = host.messages.slice(hostMark).filter(
    (e) => e.msg.type === "error" && e.msg.code === "rate_limited");
  check("host spam >4/s rate limited", received.length <= 4 && limited.length >= 5,
    `guest received=${received.length}/10 host rate_limited=${limited.length}`);
  // Restore a clean final state for reconnect checks.
  await sleep(1100);
  host.send({ type: "state", state: { songId: "lagu-final", title: "Final", artist: "Artis B", durationMs: 180000, positionMs: 42000, playing: true, sentAtMs: Date.now() } });
  await guestA.waitFor((m) => m.type === "state" && m.state.songId === "lagu-final", 5000, guestA.mark() - 20);
}

// -------------------------------------------------------- Titik Temu blend
{
  const hostMark = host.mark();
  const guestMark = guestA.mark();
  host.send({ type: "taste", taste: {
    artists: [{ name: "SoloHost", weight: 10 }, { name: "Bersama", weight: 6 }],
    genres: [{ name: "Pop", weight: 4 }],
  }});
  guestA.send({ type: "taste", taste: {
    artists: [{ name: "SoloGuest", weight: 10 }, { name: "bersama", weight: 6 }],
    genres: [{ name: "Rock", weight: 4 }, { name: "pop", weight: 2 }],
  }});
  const blendEntry = await guestA.waitFor(
    (m) => m.type === "blend" && m.blend.participants === 2, 5000, guestMark);
  const blend = blendEntry.msg.blend;
  log(`blend=${JSON.stringify(blend)}`);
  check("blend: shared artist ranks first, fromBoth",
    blend.artists[0].name.toLowerCase() === "bersama" &&
    blend.artists[0].fromBoth === true && blend.artists[0].score === 18 &&
    blend.artists[1].score === 10 && blend.participants === 2,
    `order=${blend.artists.map((a) => `${a.name}:${a.score}`).join(" > ")}`);
  const hostBlend = await host.waitFor(
    (m) => m.type === "blend" && m.blend.participants === 2, 5000, hostMark);
  check("blend broadcast to host too", hostBlend.msg.blend.artists[0].fromBoth === true);

  const mark = guestA.mark();
  guestA.send({ type: "taste", taste: {
    artists: Array.from({ length: 21 }, (_, i) => ({ name: `Artis${i}`, weight: 1 })),
  }});
  const err = await guestA.waitFor(
    (m) => m.type === "error" && m.code === "invalid_taste", 5000, mark);
  check("oversized taste rejected", !!err);
}

// ------------------------------------------------------- guest reconnect
{
  guestA.close();
  await sleep(600);
  const guestA2 = new Client("guestA-reconnect");
  await guestA2.connect(`wss://euristic.xbibzsubdo.web.id/api/rooms/${code}/ws?name=Sari`);
  const welcome = await guestA2.waitFor((m) => m.type === "welcome");
  check("guest reconnect gets last state in welcome",
    welcome.msg.state?.songId === "lagu-final" && welcome.msg.state?.positionMs === 42000,
    `state=${JSON.stringify(welcome.msg.state)}`);
  guestA = guestA2; // keep using this socket as guestA from here on
}

// ------------------------------------------- host_left + host reconnect
{
  const mark = guestA.mark();
  host.close();
  const left = await guestA.waitFor((m) => m.type === "host_left", 5000, mark);
  check("host disconnect -> host_left to guests", !!left);
  await sleep(500);
  const host2 = new Client("host-reconnect");
  await host2.connect(`${wsUrl}?name=HostBudi&token=${encodeURIComponent(hostToken)}`);
  const welcome = await host2.waitFor((m) => m.type === "welcome");
  check("host reconnect with same token is host again",
    welcome.msg.isHost === true && welcome.msg.state?.songId === "lagu-final");
  host = host2;
  const parts = await guestA.waitFor(
    (m) => m.type === "participants" && m.participants.some((p) => p.isHost), 5000, mark);
  check("guests see host back in participants", !!parts);
}

// ---------------------------------------------------------- room_not_found
{
  const res = await fetch(`${BASE}/api/rooms/ZZZZZZZZ/ws?name=Probe`);
  const body = await res.json().catch(() => null);
  check("WS path unknown room -> 404 room_not_found",
    res.status === 404 && body?.error === "room_not_found",
    `status=${res.status} body=${JSON.stringify(body)}`);
  let wsFailed = false;
  try {
    const probe = new Client("probe");
    await probe.connect("wss://euristic.xbibzsubdo.web.id/api/rooms/ZZZZZZZZ/ws?name=Probe");
    probe.close();
  } catch { wsFailed = true; }
  check("WS connect unknown room fails", wsFailed);
}

// --------------------------------------------------------------- room_full
{
  const full = await createRoom("FullHost");
  const clients = [];
  const first = new Client("full-0");
  await first.connect(`${full.body.wsUrl}?name=P0&token=${encodeURIComponent(full.body.hostToken)}`);
  clients.push(first);
  for (let i = 1; i < 20; i++) {
    const c = new Client(`full-${i}`);
    await c.connect(`wss://euristic.xbibzsubdo.web.id/api/rooms/${full.body.code}/ws?name=P${i}`);
    clients.push(c);
  }
  const res = await fetch(`${BASE}/api/rooms/${full.body.code}/ws?name=Extra`);
  const body = await res.json().catch(() => null);
  check("21st participant rejected room_full", res.status === 429 && body?.error === "room_full",
    `status=${res.status}`);
  for (const c of clients) c.close();
  await sleep(500);
}

// ------------------------------------------------------- update passthrough
{
  const res = await fetch(`${BASE}/euristic/latest.json`);
  const manifest = await res.json().catch(() => null);
  check("manifest passthrough 200", res.status === 200 && !!manifest?.versionName,
    `version=${manifest?.versionName} cache-control=${res.headers.get("cache-control")}`);
  const asset = Object.values(manifest?.assets ?? {})[0];
  const apkPath = asset ? new URL(asset.url).pathname : null;
  if (check("manifest has APK asset path", !!apkPath, apkPath ?? "")) {
    const head = await fetch(`${BASE}${apkPath}`, { method: "HEAD" });
    check("APK HEAD passthrough 200", head.status === 200 &&
      Number(head.headers.get("content-length")) > 0,
      `content-length=${head.headers.get("content-length")} cache-control=${head.headers.get("cache-control")}`);
    const ranged = await fetch(`${BASE}${apkPath}`, { headers: { range: "bytes=0-1023" } });
    const buf = await ranged.arrayBuffer();
    check("APK Range passthrough 206", ranged.status === 206 && buf.byteLength === 1024,
      `status=${ranged.status} bytes=${buf.byteLength} content-range=${ranged.headers.get("content-range")}`);
  }
}

host.close();
guestA.close();
await sleep(500);

// ------------------------------------------------ POST /api/rooms rate limit
{
  let created = 0, limited = 0, other = 0;
  for (let i = 0; i < 25; i++) {
    const r = await createRoom("SpamProbe");
    if (r.status === 201) created++;
    else if (r.status === 429) limited++;
    else other++;
  }
  check("POST /api/rooms burst hits 429", limited >= 1,
    `burst25: created=${created} rate_limited=${limited} other=${other} (plus earlier creates in same minute/isolate)`);
}

// ------------------------------------------------------------- expiry alarm
if (SKIP_EXPIRY) {
  log("SKIP expiry wait (--skip-expiry-wait); alarm logic covered by unit tests");
} else {
  const code2 = expiryRoom.body.code;
  const deadline = expiryCreatedAt + 10 * 60 * 1000 + 120 * 1000;
  log(`waiting for empty-room expiry of ${code2} (created ${new Date(expiryCreatedAt).toISOString()}, 10m alarm + grace)`);
  let gone = false;
  while (Date.now() < deadline) {
    const wait = Math.min(30000, Math.max(1000, expiryCreatedAt + 10 * 60 * 1000 - Date.now()));
    await sleep(wait);
    // Non-upgrade probe: 426 while room exists, 404 once alarm deleted it.
    // This probe does not touch room activity.
    const res = await fetch(`${BASE}/api/rooms/${code2}/ws?name=Probe`);
    const ageS = Math.round((Date.now() - expiryCreatedAt) / 1000);
    log(`expiry probe age=${ageS}s status=${res.status}`);
    if (res.status === 404) { gone = true; break; }
  }
  check("empty room deleted by DO alarm after ~10m", gone,
    `age=${Math.round((Date.now() - expiryCreatedAt) / 1000)}s`);
}

log(`SUMMARY checks=${checks} failures=${failures}`);
process.exit(failures ? 1 : 0);
