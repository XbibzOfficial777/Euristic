#!/usr/bin/env node
// Local fixture test for deploy-update-server.mjs. No real server, no
// deploy: a localhost HTTP fixture plays the live update server
// (old Euristic manifest + an MB Account manifest to preserve), and
// dummy APKs play the release assets.
//
//   node server/update-server/test-assemble.mjs
//
// Covers: only-latest assemble (old version folder absent, universal
// validated but not hosted, manifest format + baseVersionCode),
// preserve of the other app (manifest verbatim + APK bytes), coming
// soon app skipped, preserve failure aborts, tampered SHA256SUMS
// aborts, missing Cloudflare secrets abort --deploy, and --verify-only
// against the assembled tree served back over HTTP.

import { spawn } from "node:child_process";
import { createHash } from "node:crypto";
import { createServer } from "node:http";
import { mkdir, mkdtemp, readFile, readdir, rm, stat, writeFile } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const script = path.join(path.dirname(fileURLToPath(import.meta.url)), "deploy-update-server.mjs");
const sha256 = (buf) => createHash("sha256").update(buf).digest("hex");
let failures = 0;
function check(name, cond, extra = "") {
  console.log(`${cond ? "ok" : "FAIL"} - ${name}${extra ? ` (${extra})` : ""}`);
  if (!cond) failures++;
}

// --- fixture live server -------------------------------------------------
const routes = new Map(); // pathname -> { status, body }
const server = createServer((req, res) => {
  const { pathname } = new URL(req.url, "http://fixture");
  const route = routes.get(pathname);
  if (!route) {
    res.writeHead(404, { "content-type": "application/json" });
    res.end(req.method === "HEAD" ? undefined : JSON.stringify({ ok: false, error: "not_found" }));
    return;
  }
  res.writeHead(route.status, { "content-length": route.body.length });
  res.end(req.method === "HEAD" ? undefined : route.body);
});
await new Promise((r) => server.listen(0, "127.0.0.1", r));
const base = `http://127.0.0.1:${server.address().port}`;

function manifestFor(app, packageName, version, baseCode, apkBodies) {
  const assets = {};
  for (const [abi, body] of Object.entries(apkBodies)) {
    const fileName = `${app === "euristic" ? "Euristic" : "MBAccount"}-${version}-${abi}.apk`;
    assets[abi] = { fileName, url: `${base}/${app}/${version}/${fileName}`, size: body.length, sha256: sha256(body) };
    routes.set(`/${app}/${version}/${fileName}`, { status: 200, body });
  }
  const manifest = {
    app, packageName, versionName: version, versionCode: baseCode * 10 + 2,
    baseVersionCode: baseCode, publishedAt: "2026-12-29T06:07:19Z",
    changelog: "fixture", assets,
  };
  routes.set(`/${app}/latest.json`, { status: 200, body: Buffer.from(JSON.stringify(manifest, null, 2) + "\n") });
  return manifest;
}

const tmp = await mkdtemp(path.join(os.tmpdir(), "update-server-test-"));
try {
  // --- fixture release assets: Euristic 1.1.4, 5 dummy APKs --------------
  const assetsDir = path.join(tmp, "release-assets");
  await mkdir(assetsDir, { recursive: true });
  const sums = [];
  for (const abi of ["arm64-v8a", "armeabi-v7a", "x86", "x86_64", "universal"]) {
    const body = Buffer.from(`dummy-apk-1.1.4-${abi}-`.repeat(64));
    const name = `Euristic-1.1.4-${abi}.apk`;
    await writeFile(path.join(assetsDir, name), body);
    sums.push(`${sha256(body)}  ${name}`);
  }
  await writeFile(path.join(assetsDir, "SHA256SUMS"), sums.join("\n") + "\n");
  const gradleFile = path.join(tmp, "build.gradle.kts");
  await writeFile(gradleFile, [
    'val appVersionName = "1.1.4"',
    "val appVersionCode = 114",
    'applicationId = "com.app.euristic"',
    "",
  ].join("\n"));

  // Async spawn: the fixture server lives in this process, so a
  // blocking spawnSync would starve it and hang every fetch.
  const run = (args, env = {}) => new Promise((resolve) => {
    const child = spawn("node", [script, ...args], {
      env: { ...process.env, CLOUDFLARE_API_TOKEN: "", CLOUDFLARE_ACCOUNT_ID: "", UPDATE_BASE: "", PRESERVE_BASE: "", FALLBACK_BASE: "", ...env },
    });
    let stdout = "", stderr = "";
    child.stdout.on("data", (d) => { stdout += d; });
    child.stderr.on("data", (d) => { stderr += d; });
    child.on("close", (status) => resolve({ status, stdout, stderr }));
  });
  const assembleArgs = (outDir) => [
    "--assets-dir", assetsDir, "--version", "1.1.4", "--out-dir", outDir,
    "--base-url", base, "--preserve-base-url", base, "--gradle-file", gradleFile,
    "--changelog", "fixture changelog", "--published-at", "2026-12-29T09:22:55Z",
  ];

  // --- 0. vendored config: euristic subdomain, update.* for MB/index ------
  const here = path.dirname(fileURLToPath(import.meta.url));
  const wrangler = await readFile(path.join(here, "wrangler.jsonc"), "utf8");
  // euristic.* dimiliki euristic-server saja; update-server mengklaimnya
  // merebut domain dan membuat /admin/feedback + /api/* 404 (2027-01-02).
  const euristicWrangler = await readFile(
    path.join(here, "..", "euristic-server", "wrangler.jsonc"), "utf8");
  check("wrangler routes: update.* di sini, euristic.* hanya euristic-server",
    wrangler.includes('"pattern": "update.xbibzsubdo.web.id", "custom_domain": true')
    && !wrangler.includes('"pattern": "euristic.xbibzsubdo.web.id", "custom_domain": true')
    && euristicWrangler.includes('"pattern": "euristic.xbibzsubdo.web.id", "custom_domain": true'));
  const worker = await readFile(path.join(here, "src", "worker.js"), "utf8");
  check("worker registry per-app origins (euristic.* / update.*)",
    worker.includes('origin: "https://euristic.xbibzsubdo.web.id"')
    && worker.includes('origin: "https://update.xbibzsubdo.web.id"'));
  const deploySrc = await readFile(script, "utf8");
  check("script default bases follow registry origins",
    deploySrc.includes('origin: "https://euristic.xbibzsubdo.web.id"')
    && deploySrc.includes("preserveBase || other.origin"));

  // --- 1. assemble with preserve -------------------------------------------
  routes.clear();
  manifestFor("euristic", "com.app.euristic", "1.1.3", 113, {
    "arm64-v8a": Buffer.from("old-euristic-arm64"),
  });
  const mbApks = {
    "arm64-v8a": Buffer.from("mb-account-arm64-".repeat(32)),
    "armeabi-v7a": Buffer.from("mb-account-armv7-".repeat(32)),
  };
  const mbManifest = manifestFor("mb-account", "app.mb.account", "1.6.1", 161, mbApks);

  const out1 = path.join(tmp, "public1");
  let r = await run([...assembleArgs(out1), "--dry-run"]);
  check("assemble+preserve exits 0", r.status === 0, r.stderr.trim().split("\n").pop());
  check("dry-run does not deploy", /dry-run: assembled/.test(r.stdout) && /would run: npx/.test(r.stdout));

  const tree = [];
  async function walk(dir, rel = "") {
    for (const e of await readdir(dir, { withFileTypes: true })) {
      if (e.isDirectory()) await walk(path.join(dir, e.name), `${rel}${e.name}/`);
      else tree.push(`${rel}${e.name}`);
    }
  }
  await walk(out1);
  tree.sort();
  check("only latest euristic version assembled", tree.includes("euristic/1.1.4/Euristic-1.1.4-arm64-v8a.apk")
    && !tree.some((p) => p.startsWith("euristic/1.1.3/")), tree.join(", "));
  check("universal validated but not hosted", !tree.some((p) => p.includes("universal")));
  check("mb-account preserved in tree", tree.includes("mb-account/latest.json")
    && tree.includes("mb-account/1.6.1/MBAccount-1.6.1-arm64-v8a.apk")
    && tree.includes("mb-account/1.6.1/MBAccount-1.6.1-armeabi-v7a.apk"));

  const manifest = JSON.parse(await readFile(path.join(out1, "euristic", "latest.json"), "utf8"));
  check("manifest fields", manifest.app === "euristic" && manifest.packageName === "com.app.euristic"
    && manifest.versionName === "1.1.4" && manifest.versionCode === 1142
    && manifest.baseVersionCode === 114 && manifest.changelog === "fixture changelog");
  check("manifest has exactly 4 ABI assets", JSON.stringify(Object.keys(manifest.assets))
    === JSON.stringify(["arm64-v8a", "armeabi-v7a", "x86", "x86_64"]));
  const arm64Body = await readFile(path.join(out1, "euristic", "1.1.4", "Euristic-1.1.4-arm64-v8a.apk"));
  check("manifest arm64 hash/size/url match file",
    manifest.assets["arm64-v8a"].sha256 === sha256(arm64Body)
    && manifest.assets["arm64-v8a"].size === arm64Body.length
    && manifest.assets["arm64-v8a"].url === `${base}/euristic/1.1.4/Euristic-1.1.4-arm64-v8a.apk`);
  const mbServed = JSON.parse(await readFile(path.join(out1, "mb-account", "latest.json"), "utf8"));
  check("preserved manifest, asset URLs rewritten to app origin",
    mbServed.versionName === mbManifest.versionName
    && mbServed.assets["arm64-v8a"].sha256 === mbManifest.assets["arm64-v8a"].sha256
    && mbServed.assets["arm64-v8a"].url
      === "https://update.xbibzsubdo.web.id/mb-account/1.6.1/MBAccount-1.6.1-arm64-v8a.apk");
  check("website assembled into tree", tree.includes("index.html") && tree.includes("web/abi.js"));
  // Redesign React (server/web-ts, hasil build di-commit ke public-src)
  // + file SEO wajib ikut setiap assemble, termasuk jalur release.
  const siteHtml = await readFile(path.join(out1, "index.html"), "utf8");
  check("website is the React redesign with SEO head",
    siteHtml.includes('id="root"') && siteHtml.includes('rel="canonical"')
    && siteHtml.includes("application/ld+json") && siteHtml.includes("/site.webmanifest"));
  check("website bundle + SEO files assembled",
    tree.some((p) => /^web\/assets\/index-[^/]+\.js$/.test(p))
    && tree.some((p) => /^web\/assets\/index-[^/]+\.css$/.test(p))
    && ["robots.txt", "sitemap.xml", "llms.txt", "site.webmanifest", "favicon.ico", "web/og.png"]
      .every((f) => tree.includes(f)), tree.join(", "));
  const mbBody = await readFile(path.join(out1, "mb-account", "1.6.1", "MBAccount-1.6.1-arm64-v8a.apk"));
  check("preserved APK bytes identical", mbBody.equals(mbApks["arm64-v8a"]));

  // --- 2. verify-only against the assembled tree served back ---------------
  routes.clear();
  for (const rel of tree) {
    routes.set(`/${rel}`, { status: 200, body: await readFile(path.join(out1, rel)) });
  }
  r = await run(["--out-dir", out1, "--base-url", base, "--preserve-base-url", base, "--verify-only",
    "--verify-attempts", "2", "--verify-delay-ms", "0"]);
  check("verify-only exits 0", r.status === 0, r.stderr.trim().split("\n").pop());
  check("verify-only reports live match + old version gone",
    /verified live: .* serves v1\.1\.4/.test(r.stdout)
    && /old version euristic v1\.1\.3 is gone/.test(r.stdout), r.stdout.trim().split("\n").pop());

  // --- 3. coming soon: no live manifests at all ----------------------------
  routes.clear();
  const out3 = path.join(tmp, "public3");
  r = await run([...assembleArgs(out3), "--dry-run"]);
  check("coming-soon preserve skipped, assemble ok", r.status === 0
    && /preserve mb-account: coming soon/.test(r.stdout), r.stderr.trim().split("\n").pop());
  check("no mb-account dir when coming soon",
    await stat(path.join(out3, "mb-account")).catch(() => null) === null);

  // --- 4. preserve failure aborts ------------------------------------------
  routes.clear();
  routes.set("/mb-account/latest.json", { status: 500, body: Buffer.from("boom") });
  r = await run([...assembleArgs(path.join(tmp, "public4")), "--dry-run"]);
  check("preserve HTTP 500 aborts", r.status !== 0 && /manifest mb-account/.test(r.stderr));

  // --- 5. tampered SHA256SUMS aborts ---------------------------------------
  routes.clear();
  const badAssets = path.join(tmp, "bad-assets");
  await mkdir(badAssets, { recursive: true });
  for (const name of await readdir(assetsDir)) {
    await writeFile(path.join(badAssets, name), await readFile(path.join(assetsDir, name)));
  }
  const badSums = (await readFile(path.join(badAssets, "SHA256SUMS"), "utf8"))
    .replace(/^./m, (c) => (c === "0" ? "1" : "0"));
  await writeFile(path.join(badAssets, "SHA256SUMS"), badSums);
  r = await run(["--assets-dir", badAssets, "--version", "1.1.4",
    "--out-dir", path.join(tmp, "public5"), "--base-url", base, "--preserve-base-url", base,
    "--gradle-file", gradleFile, "--changelog", "x", "--dry-run"]);
  check("tampered SHA256SUMS aborts", r.status !== 0 && /sha256 mismatch/.test(r.stderr));

  // --- 6. --deploy without Cloudflare secrets aborts hard ------------------
  r = await run([...assembleArgs(path.join(tmp, "public6")), "--deploy"]);
  check("deploy without secrets aborts naming both secrets", r.status !== 0
    && /CLOUDFLARE_API_TOKEN/.test(r.stderr) && /CLOUDFLARE_ACCOUNT_ID/.test(r.stderr));
  // --- 7. own subdomain not created yet: previous read falls back ----------
  routes.clear();
  manifestFor("euristic", "com.app.euristic", "1.1.3", 113, {
    "arm64-v8a": Buffer.from("old-euristic-arm64"),
  });
  const out7 = path.join(tmp, "public7");
  r = await run(["--assets-dir", assetsDir, "--version", "1.1.4", "--out-dir", out7,
    "--base-url", "http://127.0.0.1:1", "--preserve-base-url", base,
    "--fallback-base-url", base, "--gradle-file", gradleFile,
    "--changelog", "fixture changelog", "--dry-run"]);
  check("assemble ok before own subdomain exists (fallback read)", r.status === 0
    && /falling back to/.test(r.stdout) && /live euristic is v1\.1\.3/.test(r.stdout),
    r.stderr.trim().split("\n").pop());
  const manifest7 = JSON.parse(await readFile(path.join(out7, "euristic", "latest.json"), "utf8"));
  check("manifest URLs use the new own subdomain base",
    manifest7.assets["arm64-v8a"].url
      === "http://127.0.0.1:1/euristic/1.1.4/Euristic-1.1.4-arm64-v8a.apk");
} finally {
  server.close();
  await rm(tmp, { recursive: true, force: true });
}

console.log(failures === 0 ? "\nall fixture checks passed" : `\n${failures} fixture check(s) FAILED`);
process.exit(failures === 0 ? 0 : 1);
