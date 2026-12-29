import { test } from "node:test";
import assert from "node:assert/strict";
import {
  normalizeCode,
  generateCode,
  sanitizeName,
  validateState,
  validateTaste,
  computeBlend,
  alarmTarget,
  expiryDecision,
  rateLimited,
  EMPTY_TTL_MS,
  IDLE_TTL_MS,
  JOIN_DEADLINE_MS,
  joinDeadlineAt,
  isJoinDeadlineExpired,
} from "../src/logic.js";

test("code normalization: case, aliases, rejects junk", () => {
  assert.equal(normalizeCode("abcd2345"), "ABCD2345");
  assert.equal(normalizeCode("OIL23456"), "01123456"); // Crockford aliases
  assert.equal(normalizeCode("ABC"), null);
  assert.equal(normalizeCode("ABCD234U"), null); // U not in Crockford
  assert.equal(normalizeCode("ABCD 2345"), "ABCD2345");
  assert.equal(normalizeCode(12345678), null);
});

test("generateCode uses Crockford alphabet, 8 chars", () => {
  const code = generateCode(new Uint8Array([0, 31, 32, 255, 10, 20, 30, 40]));
  assert.equal(code.length, 8);
  assert.match(code, /^[0-9A-HJKMNP-TV-Z]{8}$/);
  assert.equal(code[0], "0");
  assert.equal(code[1], "Z");
});

test("sanitizeName strips controls and caps at 40", () => {
  assert.equal(sanitizeName("  Budi\n\tSantoso  "), "Budi Santoso");
  assert.equal(sanitizeName("x".repeat(60)).length, 40);
  assert.equal(sanitizeName(undefined), "");
  assert.equal(sanitizeName("\u0000\u0001"), "");
});

test("validateState whitelists fields and requires songId", () => {
  const ok = validateState({
    songId: "abc", title: "Lagu", positionMs: 1234.6, playing: true,
    sentAtMs: 999, evil: "drop me",
  });
  assert.equal(ok.ok, true);
  assert.equal(ok.state.positionMs, 1235);
  assert.equal("evil" in ok.state, false);
  assert.equal(validateState({ title: "x" }).ok, false);
  assert.equal(validateState({ songId: "a", positionMs: -5 }).ok, false);
  assert.equal(validateState({ songId: "a", playing: "yes" }).ok, false);
  assert.equal(validateState({ songId: "a", artworkUrl: "javascript:alert(1)" }).ok, false);
  assert.equal(validateState(null).ok, false);
});

test("validateTaste caps lists, weights, dedupes", () => {
  const ok = validateTaste({
    artists: [{ name: "A", weight: 5 }, { name: "a", weight: 9 }, { name: "B" }],
    genres: [{ name: "Pop", weight: 3 }],
  });
  assert.equal(ok.ok, true);
  assert.equal(ok.taste.artists.length, 2);
  assert.equal(ok.taste.artists.find((a) => a.name.toLowerCase() === "a").weight, 9);
  assert.equal(
    validateTaste({ artists: Array.from({ length: 21 }, (_, i) => ({ name: `A${i}` })) }).ok,
    false,
  );
  assert.equal(validateTaste({ artists: [{ name: "A", weight: 0 }] }).ok, false);
  assert.equal(validateTaste({ artists: [{ name: "A", weight: 101 }] }).ok, false);
  assert.equal(validateTaste({ artists: [{ name: "" }] }).ok, false);
  assert.equal(validateTaste({}).ok, true); // empty opt-in is fine
});

test("blend: shared artist outranks heavier solo favorites", () => {
  const blend = computeBlend([
    { artists: [{ name: "SoloHost", weight: 10 }, { name: "Bersama", weight: 6 }], genres: [{ name: "Pop", weight: 4 }] },
    { artists: [{ name: "SoloGuest", weight: 10 }, { name: "bersama", weight: 6 }], genres: [{ name: "Rock", weight: 4 }] },
  ]);
  assert.equal(blend.participants, 2);
  assert.equal(blend.artists[0].name, "Bersama");
  assert.equal(blend.artists[0].fromBoth, true);
  assert.equal(blend.artists[0].score, 18); // (6+6) * 1.5 shared bonus
  assert.equal(blend.artists[1].fromBoth, false);
  assert.equal(blend.genres.length, 2);
});

test("blend of nobody is empty", () => {
  assert.deepEqual(computeBlend([]), { artists: [], genres: [], participants: 0 });
});

test("alarm target: empty room 10m, occupied room 6h idle", () => {
  const t0 = 1_000_000;
  assert.equal(
    alarmTarget({ lastActivityAt: t0, emptySince: t0, connectionCount: 0 }),
    t0 + EMPTY_TTL_MS,
  );
  assert.equal(
    alarmTarget({ lastActivityAt: t0, emptySince: null, connectionCount: 3 }),
    t0 + IDLE_TTL_MS,
  );
});

test("expiry decision: delete after empty TTL / idle TTL, else reschedule", () => {
  const t0 = 1_000_000;
  assert.equal(
    expiryDecision({ now: t0 + EMPTY_TTL_MS, lastActivityAt: t0, emptySince: t0, connectionCount: 0 }),
    "delete",
  );
  assert.equal(
    expiryDecision({ now: t0 + EMPTY_TTL_MS - 1, lastActivityAt: t0, emptySince: t0, connectionCount: 0 }),
    "reschedule",
  );
  // Guests still present: empty TTL does not apply, host may return.
  assert.equal(
    expiryDecision({ now: t0 + EMPTY_TTL_MS + 1, lastActivityAt: t0, emptySince: null, connectionCount: 2 }),
    "reschedule",
  );
  assert.equal(
    expiryDecision({ now: t0 + IDLE_TTL_MS, lastActivityAt: t0, emptySince: null, connectionCount: 2 }),
    "delete",
  );
});

test("rateLimited sliding window", () => {
  const win = [];
  assert.equal(rateLimited(win, 0, 4), false);
  assert.equal(rateLimited(win, 100, 4), false);
  assert.equal(rateLimited(win, 200, 4), false);
  assert.equal(rateLimited(win, 300, 4), false);
  assert.equal(rateLimited(win, 400, 4), true); // 5th within 1s
  assert.equal(rateLimited(win, 1001, 4), false); // window slid
});

test("join deadline: 10m waiting for first guest, join cancels it", () => {
  const t0 = 1_000_000;
  assert.equal(JOIN_DEADLINE_MS, 10 * 60 * 1000);
  assert.equal(joinDeadlineAt(t0), t0 + JOIN_DEADLINE_MS);
  assert.equal(isJoinDeadlineExpired({ createdAt: t0 }, t0 + JOIN_DEADLINE_MS - 1), false);
  assert.equal(isJoinDeadlineExpired({ createdAt: t0 }, t0 + JOIN_DEADLINE_MS), true);
  // A guest joined in time: deadline cancelled forever.
  const joined = { createdAt: t0, guestJoinedAt: t0 + 60_000 };
  assert.equal(isJoinDeadlineExpired(joined, t0 + JOIN_DEADLINE_MS + 999_999), false);
  assert.equal(
    expiryDecision({
      now: t0 + JOIN_DEADLINE_MS, createdAt: t0,
      lastActivityAt: t0, emptySince: null, connectionCount: 1,
    }),
    "delete", // host alone, nobody joined
  );
  assert.equal(
    expiryDecision({
      now: t0 + JOIN_DEADLINE_MS + 60_000, createdAt: t0,
      guestJoinedAt: t0 + 60_000,
      lastActivityAt: t0 + JOIN_DEADLINE_MS, emptySince: null, connectionCount: 2,
    }),
    "reschedule", // session lives past the deadline
  );
  assert.equal(
    alarmTarget({
      createdAt: t0, lastActivityAt: t0, emptySince: null, connectionCount: 1,
    }),
    t0 + JOIN_DEADLINE_MS,
  );
  // After a guest joined, alarm falls back to idle cleanup, not deadline.
  assert.equal(
    alarmTarget({
      createdAt: t0, guestJoinedAt: t0 + 1000, lastActivityAt: t0,
      emptySince: null, connectionCount: 2,
    }),
    t0 + IDLE_TTL_MS,
  );
});
