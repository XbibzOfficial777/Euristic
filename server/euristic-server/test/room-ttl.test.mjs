// Join-deadline tests (accelerated): the code waits ttlMs for its
// first participant.
//  1. Nobody joins -> alarm wipes ALL Durable Object storage, the
//     waiting host gets an Indonesian room_expired message and is
//     disconnected, joining the old code afterwards is rejected.
//  2. A guest joins in time -> deadline cancelled, room lives past it.
//  3. Join attempt after the deadline (alarm not yet run) -> 410.
import { test } from "node:test";
import assert from "node:assert/strict";

// --- Minimal Cloudflare runtime mocks (Node has no WebSocketPair / 101) ---
class FakeSocket {
  constructor() {
    this.sent = [];
    this.closed = null;
    this.attachment = null;
  }
  send(text) { this.sent.push(JSON.parse(text)); }
  close(code, reason) { this.closed = { code, reason }; }
  serializeAttachment(value) { this.attachment = value; }
  deserializeAttachment() { return this.attachment; }
}
globalThis.WebSocketPair = class {
  constructor() {
    this[0] = new FakeSocket();
    this[1] = new FakeSocket();
  }
};
const RealResponse = globalThis.Response;
globalThis.Response = class extends RealResponse {
  constructor(body, init = {}) {
    if (init.status === 101) {
      super(null, { status: 200 });
      this.status101 = true;
      this.webSocket = init.webSocket;
    } else {
      super(body, init);
    }
  }
};

const { ListenRoom } = await import("../src/worker.js");
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function makeRoom() {
  const store = new Map();
  const sockets = [];
  const ctx = {
    storage: {
      async get(key) { return store.get(key); },
      async put(key, value) { store.set(key, value); },
      async delete(key) { store.delete(key); },
      async deleteAll() { store.clear(); },
      async getAlarm() { return store.get("__alarm") ?? null; },
      async setAlarm(t) { store.set("__alarm", t); },
    },
    acceptWebSocket(ws) { sockets.push(ws); },
    getWebSockets() { return sockets.filter((ws) => !ws.closed); },
  };
  return { room: new ListenRoom(ctx, {}), store, sockets };
}

const HOST_TOKEN = "host-token-test";
async function sha256Hex(text) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

async function createRoom(room, code, ttlMs) {
  const init = await room.fetch(new Request("https://room.internal/init", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({
      code, hostTokenHash: await sha256Hex(HOST_TOKEN), hostName: "Host", ttlMs,
    }),
  }));
  assert.equal(init.status, 201);
  return init.json();
}

async function join(room, code, name, asHost = false) {
  const token = asHost ? `&token=${HOST_TOKEN}` : "";
  return room.fetch(new Request(
    `https://room.internal/api/rooms/${code}/ws?name=${name}${token}`,
    { headers: { upgrade: "websocket" } },
  ));
}

test("nobody joins in time: storage wiped, host told, old code rejected", async () => {
  const { room, store, sockets } = makeRoom();
  const ttlMs = 120;
  const created = await createRoom(room, "ABCD2345", ttlMs);
  assert.equal(created.expiresAt - created.createdAt, ttlMs);

  // Host connects and waits; no guest ever joins.
  const hostJoin = await join(room, "ABCD2345", "Host", true);
  assert.equal(hostJoin.status101, true);
  const welcome = sockets[0].sent.find((m) => m.type === "welcome");
  assert.equal(welcome.expiresAt, created.expiresAt); // countdown shown
  assert.ok(store.has("meta"));

  await sleep(ttlMs + 30);
  await room.alarm();

  assert.equal(store.size, 0); // meta/state/tastes/alarm all gone
  const msg = sockets[0].sent.find((m) => m.type === "room_expired");
  assert.ok(msg, "room_expired message sent");
  assert.match(msg.message, /Tidak ada peserta di ruangan selama 10 menit/);
  assert.equal(sockets[0].closed?.reason, "room_expired");

  const late = await join(room, "ABCD2345", "Telat");
  assert.equal(late.status, 404); // wiped: old code no longer exists
  const status = await room.fetch(new Request("https://room.internal/status"));
  assert.equal(status.status, 404);
});

test("guest joins in time: deadline cancelled, room lives past it", async () => {
  const { room, store, sockets } = makeRoom();
  const ttlMs = 120;
  await createRoom(room, "EFGH3456", ttlMs);
  await join(room, "EFGH3456", "Host", true);
  const guestJoin = await join(room, "EFGH3456", "Tamu");
  assert.equal(guestJoin.status101, true);

  // Guest welcome carries no countdown; host is told via participants.
  const guestWelcome = sockets[1].sent.find((m) => m.type === "welcome");
  assert.equal(guestWelcome.expiresAt, null);
  const hostUpdate = sockets[0].sent.filter((m) => m.type === "participants").at(-1);
  assert.equal(hostUpdate.expiresAt, null);

  await sleep(ttlMs + 60); // well past the original deadline
  await room.alarm();

  assert.ok(store.has("meta"), "room storage survives the deadline");
  assert.equal(sockets[0].closed, null);
  assert.equal(sockets[1].closed, null);
  assert.ok(!sockets[0].sent.some((m) => m.type === "room_expired"));

  // Session still works: a third participant can join after deadline.
  const third = await join(room, "EFGH3456", "Ketiga");
  assert.equal(third.status101, true);
});

test("join after deadline before alarm: 410 kedaluwarsa, storage wiped", async () => {
  const { room, store } = makeRoom();
  await createRoom(room, "WXYZ6789", 60);
  await sleep(90);
  const late = await join(room, "WXYZ6789", "Telat");
  assert.equal(late.status, 410);
  const body = await late.json();
  assert.equal(body.error, "room_expired");
  assert.match(body.message, /kedaluwarsa/);
  assert.equal(store.size, 0);
});

test("last guest leaves: timer restarts, rejoin cancels, empty again expires", async () => {
  const { room, store, sockets } = makeRoom();
  const ttlMs = 150;
  await createRoom(room, "GHJK4567", ttlMs);
  await join(room, "GHJK4567", "Host", true);
  await join(room, "GHJK4567", "Tamu");
  const guest = sockets[1];

  // Guest leaves: host alone -> countdown returns with a fresh deadline.
  guest.close(1000, "leave");
  await room.webSocketClose(guest);
  const hostUpdate = sockets[0].sent.filter((m) => m.type === "participants").at(-1);
  assert.ok(hostUpdate.expiresAt > Date.now(), "countdown restarted for host");
  assert.ok(hostUpdate.expiresAt <= Date.now() + ttlMs);

  // Rejoin before the restarted deadline ends: cancelled again.
  await sleep(60);
  const rejoin = await join(room, "GHJK4567", "TamuLagi");
  assert.equal(rejoin.status101, true);
  await sleep(ttlMs + 40);
  await room.alarm();
  assert.ok(store.has("meta"), "rejoin cancelled the restarted timer");
  assert.equal(sockets[0].closed, null);

  // That guest leaves too and nobody returns: expired + deleted.
  const guest2 = sockets[2];
  guest2.close(1000, "leave");
  await room.webSocketClose(guest2);
  await sleep(ttlMs + 40);
  await room.alarm();
  assert.equal(store.size, 0);
  const msg = sockets[0].sent.find((m) => m.type === "room_expired");
  assert.ok(msg, "host told room expired after empty idle window");
  assert.equal(sockets[0].closed?.reason, "room_expired");
  const late = await join(room, "GHJK4567", "Telat");
  assert.equal(late.status, 404);
});
