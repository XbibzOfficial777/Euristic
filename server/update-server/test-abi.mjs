// Tes deteksi ABI website: node server/update-server/test-abi.mjs
import assert from "node:assert";
import { createRequire } from "node:module";
const { detectAbi } = createRequire(import.meta.url)("./public-src/web/abi.js");

// Client Hints: arm64 / armv7 / x86_64 / x86
assert.deepEqual(detectAbi({ architecture: "arm", bitness: "64", platform: "Android" }, "").abi, "arm64-v8a");
assert.equal(detectAbi({ architecture: "arm", bitness: "32", platform: "Android" }, "").abi, "armeabi-v7a");
assert.equal(detectAbi({ architecture: "x86", bitness: "64", platform: "Android" }, "").abi, "x86_64");
assert.equal(detectAbi({ architecture: "x86", bitness: "32", platform: "Android" }, "").abi, "x86");
assert.equal(detectAbi({ architecture: "arm", bitness: "64", platform: "Android" }, "").detected, true);

// Fallback User-Agent
assert.equal(detectAbi({}, "Mozilla/5.0 (Linux; Android 14; aarch64)").abi, "arm64-v8a");
assert.equal(detectAbi({}, "Mozilla/5.0 (Linux; Android 10; armeabi-v7a)").abi, "armeabi-v7a");
assert.equal(detectAbi({}, "Mozilla/5.0 (Linux; Android 13; x86_64)").abi, "x86_64");
assert.equal(detectAbi({}, "Mozilla/5.0 (Linux; Android 9; i686)").abi, "x86");

// Android tanpa arsitektur: tebakan arm64, jujur tidak terdeteksi
const guess = detectAbi({ platform: "Android" }, "Mozilla/5.0 (Linux; Android 14; Redmi Note 13)");
assert.equal(guess.abi, "arm64-v8a");
assert.equal(guess.detected, false);
assert.match(guess.note, /tebakan/);

// Desktop: bukan Android, tetap arahkan arm64 untuk HP, tidak diklaim terdeteksi
const desktop = detectAbi({ architecture: "", bitness: "" }, "Mozilla/5.0 (Windows NT 10.0; Win64; x64)");
assert.equal(desktop.detected, false); // desktop bukan Android, jangan diklaim cocok
assert.equal(desktop.abi, "x86_64");
const mac = detectAbi({}, "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0)");
assert.equal(mac.detected, false);
assert.match(mac.note, /bukan Android/);

console.log("test-abi: all pass");
