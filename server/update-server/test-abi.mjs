// Tes deteksi ABI website: node server/update-server/test-abi.mjs
// Deteksi beneran: Client Hints sumber utama (pasti), fallback UA
// berlabel perkiraan, arsitektur tak pasti -> supported=false (fallback
// maaf + unduh manual), tidak ada tebakan arm64.
import assert from "node:assert";
import { createRequire } from "node:module";
const { detectAbi } = createRequire(import.meta.url)("./public-src/web/abi.js");

// Client Hints Android: arm64 / armv7 / x86_64 / x86 -> pasti + supported
for (const [arch, bitness, abi] of [
  ["arm", "64", "arm64-v8a"],
  ["arm", "32", "armeabi-v7a"],
  ["x86", "64", "x86_64"],
  ["x86", "32", "x86"],
]) {
  const r = detectAbi(
    { architecture: arch, bitness, platform: "Android", model: "Redmi Note 13" },
    "",
  );
  assert.equal(r.abi, abi);
  assert.equal(r.supported, true);
  assert.equal(r.confidence, "pasti");
  assert.match(r.summary, new RegExp(`Android.*${arch}.*${bitness}-bit.*${abi}`));
}

// Client Hints non-Android -> tidak didukung, alasan jelas
const win = detectAbi(
  { architecture: "x86", bitness: "64", platform: "Windows" },
  "Mozilla/5.0 (Windows NT 10.0; Win64; x64)",
);
assert.equal(win.supported, false);
assert.equal(win.abi, null);
assert.match(win.reason, /Windows, bukan Android/);

// Client Hints Android tapi arsitektur kosong/tak dikenal -> fallback maaf
for (const hints of [
  { platform: "Android" },
  { platform: "Android", architecture: "riscv64", bitness: "64" },
  { platform: "Android", architecture: "arm", bitness: "" },
]) {
  const r = detectAbi(hints, "Mozilla/5.0 (Linux; Android 14; Redmi Note 13)");
  assert.equal(r.supported, false);
  assert.equal(r.abi, null);
  assert.equal(r.confidence, "tidak-diketahui");
  assert.match(r.reason, /tidak bisa dipastikan/);
}

// Fallback UA (tanpa Client Hints): Android+arsitektur -> perkiraan
for (const [ua, abi] of [
  ["Mozilla/5.0 (Linux; Android 14; aarch64)", "arm64-v8a"],
  ["Mozilla/5.0 (Linux; Android 10; armeabi-v7a)", "armeabi-v7a"],
  ["Mozilla/5.0 (Linux; Android 13; x86_64)", "x86_64"],
  ["Mozilla/5.0 (Linux; Android 9; i686)", "x86"],
]) {
  const r = detectAbi({}, ua);
  assert.equal(r.abi, abi);
  assert.equal(r.supported, true);
  assert.equal(r.confidence, "perkiraan");
  assert.match(r.note, /Perkiraan dari User-Agent/);
}

// Android UA tanpa arsitektur + tanpa sinyal lain -> fallback maaf
const unknown = detectAbi({}, "Mozilla/5.0 (Linux; Android 14; Redmi Note 13)");
assert.equal(unknown.supported, false);
assert.equal(unknown.abi, null);

// Brave-like: hints Android tanpa architecture/bitness + GPU Mali-G57
// (Redmi Note 13) -> arm64-v8a perkiraan-kuat, BUKAN fallback maaf
const brave = detectAbi(
  { platform: "Android", platformVersion: "14" },
  "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36",
  { webglRenderer: "ANGLE (Mali-G57 MC2, OpenGL ES 3.2)", maxTouchPoints: 5 },
);
assert.equal(brave.abi, "arm64-v8a");
assert.equal(brave.supported, true);
assert.equal(brave.confidence, "perkiraan-kuat");
assert.match(brave.summary, /Mali-G57.*arm64-v8a/);

// Brave tanpa GPU terbaca: Android modern layar sentuh -> arm64
const braveNoGpu = detectAbi(
  { platform: "Android" },
  "Mozilla/5.0 (Linux; Android 10; K) Mobile Safari/537.36",
  { webglRenderer: "", maxTouchPoints: 5 },
);
assert.equal(braveNoGpu.abi, "arm64-v8a");
assert.equal(braveNoGpu.supported, true);

// GPU Adreno -> arm64; GPU Intel di Android -> x86_64
assert.equal(detectAbi({platform:"Android"}, "Android 13", {webglRenderer:"Adreno (TM) 619", maxTouchPoints:5}).abi, "arm64-v8a");
assert.equal(detectAbi({platform:"Android"}, "Android 13", {webglRenderer:"Intel(R) UHD Graphics", maxTouchPoints:5}).abi, "x86_64");

// Sinyal bertentangan hints vs UA -> fallback
const conflict = detectAbi(
  { platform: "Android", architecture: "x86", bitness: "64" },
  "Mozilla/5.0 (Linux; Android 14; aarch64)",
  { maxTouchPoints: 5 },
);
assert.equal(conflict.supported, false);

// iOS / desktop / tak dikenal -> tidak didukung
const ios = detectAbi({}, "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X)");
assert.equal(ios.supported, false);
assert.match(ios.reason, /iOS, bukan Android/);
const desktop = detectAbi({}, "Mozilla/5.0 (Windows NT 10.0; Win64; x64)");
assert.equal(desktop.supported, false);
assert.equal(desktop.abi, null);
const mac = detectAbi({}, "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0)");
assert.equal(mac.supported, false);
const alien = detectAbi({}, "SomeRandomBot/1.0");
assert.equal(alien.supported, false);
assert.equal(alien.confidence, "tidak-diketahui");

console.log("test-abi: all pass");
