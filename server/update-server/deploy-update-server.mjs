#!/usr/bin/env node
// Assemble + deploy the Cloudflare update server (Worker + Workers
// Static Assets; Euristic on https://euristic.xbibzsubdo.web.id,
// index + MB Account on https://update.xbibzsubdo.web.id)
// as part of a release, so in-app auto-update keeps working once the
// source repo is private. This replaces the old KV seed flow
// (seed-update-server.mjs / UPLOAD_SECRET): storage is static assets
// now, and publishing means deploying a fresh asset set with wrangler.
//
// Only-latest rule (user 2026-12-29): the assembled public/ tree holds
// ONLY the newest version of the releasing app. A static-assets deploy
// replaces the whole asset set, so the previous version's APKs are
// deleted from the server by omission — old versions never accumulate.
// Other apps on the same server are PRESERVED: their live manifest +
// APKs are downloaded from the server and copied into the tree first,
// so this deploy cannot delete them. An app that is still
// "coming soon" (registry available:false and no live manifest, 404)
// is skipped; any other preserve failure aborts before deploy.
//
// Flow:
//   1. Validate release assets against SHA256SUMS (4 ABI splits +
//      universal). Only the 4 splits are hosted: universal exceeds the
//      25 MiB per-asset limit, and the updater picks the device ABI
//      split first (universal is only a fallback), so it is not needed.
//   2. Build <out>/<app>/latest.json (same format as live, plus
//      baseVersionCode) and copy the 4 split APKs to
//      <out>/<app>/<version>/.
//   3. Preserve every other registered app from the live server
//      (manifest verbatim + APKs verified against its SHA-256/size).
//   4. --deploy: require CLOUDFLARE_API_TOKEN + CLOUDFLARE_ACCOUNT_ID
//      (missing = hard failure, never a warning), then
//      `npx wrangler@<pinned> deploy` with the vendored config in this
//      directory (src/worker.js + wrangler.jsonc, synced from the
//      update-server project) and --assets <out>.
//   5. Verify live (unless --no-verify): GET manifest must serve this
//      version with matching hashes, the arm64-v8a APK is downloaded
//      in full and its SHA-256 must match, preserved apps must still
//      serve their manifest. The previous version's APK path is also
//      probed; still answering is only a warning (immutable edge cache
//      may outlive the asset deletion), never a release blocker.
//
// Modes:
//   (default)      assemble only, print the wrangler command
//   --dry-run      same as default, explicit
//   --deploy       assemble + deploy + verify live
//   --verify-only  verify live against an already-assembled --out-dir
//
// Usage:
//   node server/update-server/deploy-update-server.mjs \
//     --assets-dir release-assets --version 1.1.4 \
//     --out-dir update-server-public --deploy
//   [--app euristic] [--base-version-code 114]
//   [--gradle-file app/build.gradle.kts]
//   [--changelog "..." | --changelog-file CHANGELOG.md]
//   [--base-url https://euristic.xbibzsubdo.web.id]
//   [--preserve-base-url https://update.xbibzsubdo.web.id]
//   [--fallback-base-url https://update.xbibzsubdo.web.id]
//   [--published-at 2026-12-29T06:07:19Z]
//   [--verify-attempts 12] [--verify-delay-ms 10000]
//
// Env: CLOUDFLARE_API_TOKEN, CLOUDFLARE_ACCOUNT_ID (deploy only),
//      UPDATE_BASE (releasing app base override), PRESERVE_BASE
//      (other-apps base override), WRANGLER_VERSION. Defaults are the
//      per-app origins in the registry below: the releasing app's
//      manifest/APK URLs and live verification use its own subdomain,
//      preserved apps are fetched from theirs (update.* for MB).
// No npm dependencies; wrangler runs via npx at the pinned version.

import { spawn } from "node:child_process";
import { createHash } from "node:crypto";
import { createReadStream, createWriteStream } from "node:fs";
import { cp, mkdir, readFile, readdir, rm, stat, writeFile } from "node:fs/promises";
import path from "node:path";
import { Transform } from "node:stream";
import { pipeline } from "node:stream/promises";
import { fileURLToPath } from "node:url";

// Index host; also the read fallback for the releasing app's previous
// manifest before its own subdomain exists (the first deploy creates
// the euristic.* custom domain, so reading it beforehand would fail).
const INDEX_ORIGIN = "https://update.xbibzsubdo.web.id";
const WRANGLER_VERSION = process.env.WRANGLER_VERSION || "4.177.0";
const MAX_ASSET_BYTES = 25 * 1024 * 1024; // Workers Static Assets per-file limit
// Hosted splits, in live-manifest order. Universal is validated but
// never hosted (>25 MiB; updater prefers the device ABI split).
const HOSTED_ABIS = ["arm64-v8a", "armeabi-v7a", "x86", "x86_64"];
const ALL_ABIS = [...HOSTED_ABIS, "universal"];
const ARM64_OFFSET = 2; // app/build.gradle.kts androidComponents abiOffset

// Registry mirror of src/worker.js APPS (checked for sync at startup).
// filePrefix is only needed for the app being released; MB Account
// fills it in when it adopts this pattern (see README.md here).
const APPS = [
  { id: "euristic", name: "Euristic", packageName: "com.app.euristic", available: true, origin: "https://euristic.xbibzsubdo.web.id", filePrefix: "Euristic" },
  { id: "mb-account", name: "MB Account", packageName: "app.mb.account", available: false, origin: "https://update.xbibzsubdo.web.id", filePrefix: null },
];

const here = path.dirname(fileURLToPath(import.meta.url)); // server/update-server
const repoRoot = path.resolve(here, "..", "..");

function parseArgs(argv) {
  const opts = {};
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (["--dry-run", "--deploy", "--no-verify", "--verify-only", "--preserve-all", "--help", "-h"].includes(arg)) {
      opts[arg.replace(/^--/, "")] = true;
    } else if (arg.startsWith("--")) {
      const eq = arg.indexOf("=");
      if (eq !== -1) opts[arg.slice(2, eq)] = arg.slice(eq + 1);
      else if (i + 1 < argv.length && !argv[i + 1].startsWith("--")) opts[arg.slice(2)] = argv[++i];
      else throw new Error(`missing value for ${arg}`);
    } else throw new Error(`unexpected argument: ${arg}`);
  }
  return opts;
}

async function exists(p) {
  try {
    await stat(p);
    return true;
  } catch {
    return false;
  }
}

// Prefer the caller's cwd (CI runs from the repo root), fall back to
// the repo this script lives in so it also works from elsewhere.
async function resolveRepoFile(explicit, rel) {
  if (explicit) return explicit;
  if (await exists(rel)) return rel;
  const fromScript = path.join(repoRoot, rel);
  return (await exists(fromScript)) ? fromScript : rel;
}

async function sha256File(file) {
  const hash = createHash("sha256");
  for await (const chunk of createReadStream(file)) hash.update(chunk);
  return hash.digest("hex");
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// The vendored worker.js is the registry source of truth on the
// server; refuse to run if this script's mirror drifted from it.
async function checkRegistrySync() {
  const worker = await readFile(path.join(here, "src", "worker.js"), "utf8");
  const found = [...worker.matchAll(
    /\{\s*id:\s*"([^"]+)",\s*name:\s*"[^"]+",\s*packageName:\s*"([^"]+)",\s*available:\s*(true|false),\s*origin:\s*"([^"]+)"\s*\}/g,
  )].map((m) => ({ id: m[1], packageName: m[2], available: m[3] === "true", origin: m[4] }));
  const mine = APPS.map(({ id, packageName, available, origin }) => ({ id, packageName, available, origin }));
  if (JSON.stringify(found) !== JSON.stringify(mine)) {
    throw new Error(
      `app registry out of sync: src/worker.js has ${JSON.stringify(found)}, ` +
        `deploy-update-server.mjs has ${JSON.stringify(mine)}; sync both (and the ` +
        `update-server project) before deploying`,
    );
  }
}

async function readGradleTruth(gradleFile) {
  if (!(await exists(gradleFile))) return {};
  const text = await readFile(gradleFile, "utf8");
  const pick = (re) => text.match(re)?.[1];
  const code = pick(/^\s*val\s+appVersionCode\s*=\s*(\d+)\s*$/m);
  return {
    baseVersionCode: code ? Number(code) : undefined,
    versionName: pick(/^\s*val\s+appVersionName\s*=\s*"([^"]+)"\s*$/m),
    packageName: pick(/applicationId\s*=\s*"([^"]+)"/),
  };
}

// Changelog precedence: --changelog > --changelog-file section for this
// version > [Unreleased] section. A plain-text file is used verbatim.
async function resolveChangelog(opts, version) {
  if (opts.changelog?.trim()) return opts.changelog.trim();
  const file = await resolveRepoFile(opts["changelog-file"], "CHANGELOG.md");
  if (!(await exists(file))) {
    throw new Error(`no changelog: pass --changelog or --changelog-file (looked for ${file})`);
  }
  const text = await readFile(file, "utf8");
  const sections = new Map();
  let current = null;
  for (const line of text.split("\n")) {
    const heading = line.match(/^##\s+\[([^\]]+)\]/);
    if (heading) {
      current = heading[1].trim();
      sections.set(current, []);
    } else if (current) sections.get(current).push(line);
  }
  if (sections.size === 0) {
    const plain = text.trim();
    if (plain) return plain;
    throw new Error(`changelog file ${file} is empty`);
  }
  for (const key of [version, "Unreleased"]) {
    const body = sections.get(key)?.join("\n").trim();
    if (body) {
      if (key === "Unreleased" && version) {
        console.log(`changelog: no [${version}] section in ${file}, using [Unreleased]`);
      }
      return body;
    }
  }
  throw new Error(`no [${version}] or [Unreleased] section with content in ${file}`);
}

// Validate the 5 release APKs against SHA256SUMS before anything is
// assembled or deployed. Returns per-ABI { fileName, size, sha256, file }.
async function validateAssets(assetsDir, version, filePrefix) {
  const sumsPath = path.join(assetsDir, "SHA256SUMS");
  if (!(await exists(sumsPath))) throw new Error(`missing ${sumsPath}`);
  const sums = new Map();
  for (const rawLine of (await readFile(sumsPath, "utf8")).split("\n")) {
    const line = rawLine.trim();
    if (!line) continue;
    const m = line.match(/^([0-9a-fA-F]{64})\s+\*?(.+)$/);
    if (!m) throw new Error(`unparseable SHA256SUMS line: ${line}`);
    const name = path.basename(m[2].trim());
    if (sums.has(name)) throw new Error(`duplicate SHA256SUMS entry: ${name}`);
    sums.set(name, m[1].toLowerCase());
  }

  const expected = new Map(ALL_ABIS.map((abi) => [`${filePrefix}-${version}-${abi}.apk`, abi]));
  const onDisk = (await readdir(assetsDir)).filter((n) => n.endsWith(".apk"));
  for (const name of onDisk) {
    if (!expected.has(name)) {
      throw new Error(`unexpected APK in ${assetsDir}: ${name} (expected ${filePrefix}-${version}-<abi>.apk)`);
    }
  }

  const assets = {};
  for (const abi of ALL_ABIS) {
    const fileName = `${filePrefix}-${version}-${abi}.apk`;
    const file = path.join(assetsDir, fileName);
    if (!(await exists(file))) throw new Error(`missing APK: ${file}`);
    const listed = sums.get(fileName);
    if (!listed) throw new Error(`${fileName} is not listed in SHA256SUMS`);
    const { size } = await stat(file);
    if (size === 0) throw new Error(`${fileName} is empty`);
    const actual = await sha256File(file);
    if (actual !== listed) {
      throw new Error(`sha256 mismatch for ${fileName}: SHA256SUMS=${listed} actual=${actual}`);
    }
    if (HOSTED_ABIS.includes(abi) && size > MAX_ASSET_BYTES) {
      throw new Error(
        `${fileName} is ${size} bytes, over the 25 MiB static-assets limit; ` +
          `it cannot be hosted on the update server`,
      );
    }
    assets[abi] = { fileName, size, sha256: actual, file };
    console.log(`validated ${fileName} (${size} bytes, sha256 ${actual.slice(0, 12)}…)`);
  }
  return assets;
}

async function fetchChecked(url, what, timeoutMs = 30000) {
  let res;
  try {
    res = await fetch(url, { headers: { "cache-control": "no-cache" }, signal: AbortSignal.timeout(timeoutMs) });
  } catch (err) {
    throw new Error(`${what}: GET ${url} failed: ${err.message}`);
  }
  return res;
}

// Live manifest for an app: { status, text?, manifest? }. 404 is a
// normal answer (coming soon / first release); anything else that is
// not 200 is fatal, because deploying blind could delete that app.
async function fetchLiveManifest(base, appId) {
  const url = `${base}/${appId}/latest.json?verify=${Date.now()}`;
  const res = await fetchChecked(url, `manifest ${appId}`);
  if (res.status === 404) return { status: 404 };
  if (!res.ok) throw new Error(`manifest ${appId}: GET ${url} -> ${res.status}`);
  const text = await res.text();
  let manifest;
  try {
    manifest = JSON.parse(text);
  } catch {
    throw new Error(`manifest ${appId}: live latest.json is not valid JSON`);
  }
  return { status: 200, text, manifest };
}

// Previous live manifest of the releasing app. Its own subdomain may
// not exist yet (first deploy creates the custom domain), so a failed
// read falls back to the index host, which serves the same tree. Both
// failing is fatal: deploying without knowing live state could delete
// a preserved app.
async function fetchPreviousManifest(base, fallbackBase, appId) {
  try {
    return await fetchLiveManifest(base, appId);
  } catch (err) {
    if (!fallbackBase || fallbackBase === base) throw err;
    console.log(
      `previous manifest read from ${base} failed (${err.message}); ` +
        `falling back to ${fallbackBase} (subdomain may not exist until this deploy)`,
    );
    return fetchLiveManifest(fallbackBase, appId);
  }
}

// Download url to destFile, verifying size + sha256 while streaming.
async function downloadVerified(url, destFile, expected, what) {
  const res = await fetchChecked(url, what, 300000);
  if (!res.ok || !res.body) throw new Error(`${what}: GET ${url} -> ${res.status}`);
  await mkdir(path.dirname(destFile), { recursive: true });
  const hash = createHash("sha256");
  let size = 0;
  const tap = new Transform({
    transform(chunk, _enc, cb) {
      hash.update(chunk);
      size += chunk.length;
      cb(null, chunk);
    },
  });
  await pipeline(res.body, tap, createWriteStream(destFile));
  const sha256 = hash.digest("hex");
  if (expected.size !== undefined && size !== expected.size) {
    throw new Error(`${what}: size mismatch for ${url}: manifest=${expected.size} downloaded=${size}`);
  }
  if (expected.sha256 && sha256 !== expected.sha256.toLowerCase()) {
    throw new Error(`${what}: sha256 mismatch for ${url}: manifest=${expected.sha256} downloaded=${sha256}`);
  }
  return { size, sha256 };
}

// Copy another app's live release into the assembled tree so this
// deploy does not delete it. Returns the preserved manifest or null
// when the app is coming soon (no live manifest yet).
async function preserveApp(base, app, outDir) {
  const live = await fetchLiveManifest(base, app.id);
  if (live.status === 404) {
    if (app.available) {
      throw new Error(
        `preserve ${app.id}: registry says available but ${base}/${app.id}/latest.json is 404; ` +
          `refusing to deploy over a broken/missing live manifest`,
      );
    }
    console.log(`preserve ${app.id}: coming soon (no live manifest), skipped`);
    return null;
  }
  const { text, manifest } = live;
  const version = manifest.versionName;
  if (typeof version !== "string" || !/^[0-9][A-Za-z0-9._-]*$/.test(version)) {
    throw new Error(`preserve ${app.id}: live manifest has invalid versionName ${JSON.stringify(version)}`);
  }
  if (manifest.app !== undefined && manifest.app !== app.id) {
    throw new Error(`preserve ${app.id}: live manifest app=${manifest.app}`);
  }
  const entries = Object.entries(manifest.assets || {});
  if (entries.length === 0) throw new Error(`preserve ${app.id}: live manifest has no assets`);
  const baseOrigin = new URL(base).origin;
  for (const [abi, asset] of entries) {
    const { fileName, url, size, sha256 } = asset || {};
    if (!/^[A-Za-z0-9._-]+\.apk$/.test(fileName || "")) {
      throw new Error(`preserve ${app.id}: invalid asset fileName for ${abi}: ${JSON.stringify(fileName)}`);
    }
    let parsed;
    try {
      parsed = new URL(url);
    } catch {
      throw new Error(`preserve ${app.id}: invalid asset url for ${abi}: ${JSON.stringify(url)}`);
    }
    // Manifest lama boleh menunjuk host indeks (update.*) sebelum
    // subdomain app ada; dua host tepercaya saja, path harus persis.
    const trusted = new Set([baseOrigin, new URL(INDEX_ORIGIN).origin, new URL(app.origin).origin]);
    if (!trusted.has(parsed.origin) || parsed.pathname !== `/${app.id}/${version}/${fileName}`) {
      throw new Error(
        `preserve ${app.id}: asset url for ${abi} is ${url}, expected ` +
          `${base}/${app.id}/${version}/${fileName}; refusing to guess`,
      );
    }
    if (!Number.isInteger(size) || size <= 0 || size > MAX_ASSET_BYTES) {
      throw new Error(`preserve ${app.id}: invalid/oversize asset size for ${abi}: ${size}`);
    }
    if (!/^[0-9a-fA-F]{64}$/.test(sha256 || "")) {
      throw new Error(`preserve ${app.id}: invalid sha256 for ${abi}`);
    }
    const dest = path.join(outDir, app.id, version, fileName);
    const got = await downloadVerified(url, dest, { size, sha256 }, `preserve ${app.id} ${abi}`);
    console.log(`preserved ${app.id}/${version}/${fileName} (${got.size} bytes, sha256 ok)`);
  }
  // Manifest after its APKs: it must never point at files that are
  // not in the tree. Asset URLs are rewritten to the app's own origin
  // (migrates update.* URLs to euristic.*); everything else verbatim.
  for (const [abi, asset] of entries) {
    asset.url = `${app.origin}/${app.id}/${version}/${asset.fileName}`;
  }
  await mkdir(path.join(outDir, app.id), { recursive: true });
  await writeFile(path.join(outDir, app.id, "latest.json"), JSON.stringify(manifest, null, 2) + "\n");
  console.log(`preserved ${app.id} manifest v${version} (${entries.length} assets)`);
  return manifest;
}

function guardOutDir(outDir) {
  const resolved = path.resolve(outDir);
  const forbidden = [path.parse(resolved).root, process.cwd(), repoRoot, here, process.env.HOME].filter(Boolean);
  if (forbidden.includes(resolved) || repoRoot.startsWith(resolved + path.sep)) {
    throw new Error(`refusing to wipe unsafe --out-dir ${resolved}`);
  }
  return resolved;
}

async function assemble(opts, app, base, preserveBase, fallbackBase) {
  const assetsDir = opts["assets-dir"] || "release-assets";
  const outDir = guardOutDir(opts["out-dir"] || "update-server-public");
  const filePrefix = opts["file-prefix"] || app.filePrefix;
  if (!filePrefix) {
    throw new Error(`no file prefix known for app ${app.id}; pass --file-prefix (APKs are <prefix>-<version>-<abi>.apk)`);
  }

  const gradleFile = await resolveRepoFile(opts["gradle-file"], "app/build.gradle.kts");
  const truth = await readGradleTruth(gradleFile);

  const version = (opts.version || truth.versionName || "").replace(/^v/, "");
  if (!/^\d+\.\d+\.\d+$/.test(version)) {
    throw new Error(`version must be X.Y.Z (got "${opts.version || ""}"); pass --version`);
  }
  if (truth.versionName && truth.versionName !== version) {
    throw new Error(`--version ${version} disagrees with appVersionName=${truth.versionName} in ${gradleFile}`);
  }

  let baseVersionCode;
  if (opts["base-version-code"] !== undefined) {
    baseVersionCode = Number(opts["base-version-code"]);
    if (!Number.isInteger(baseVersionCode) || baseVersionCode <= 0) {
      throw new Error(`--base-version-code must be a positive integer (got "${opts["base-version-code"]}")`);
    }
    if (truth.baseVersionCode !== undefined && truth.baseVersionCode !== baseVersionCode) {
      throw new Error(
        `--base-version-code ${baseVersionCode} disagrees with appVersionCode=${truth.baseVersionCode} in ${gradleFile}`,
      );
    }
  } else if (truth.baseVersionCode !== undefined) {
    baseVersionCode = truth.baseVersionCode;
  } else {
    throw new Error(`baseVersionCode unknown: no appVersionCode in ${gradleFile}; pass --base-version-code`);
  }

  const packageName = opts["package-name"] || truth.packageName || app.packageName;
  if (truth.packageName && packageName !== truth.packageName) {
    throw new Error(`--package-name ${packageName} disagrees with applicationId=${truth.packageName} in ${gradleFile}`);
  }
  if (packageName !== app.packageName) {
    throw new Error(`packageName ${packageName} disagrees with registry ${app.packageName} for ${app.id}`);
  }

  const changelog = await resolveChangelog(opts, version);
  const validated = await validateAssets(assetsDir, version, filePrefix);
  const arm64Offset = opts["arm64-offset"] !== undefined ? Number(opts["arm64-offset"]) : ARM64_OFFSET;

  const publishedAt = opts["published-at"] || new Date().toISOString().replace(/\.\d{3}Z$/, "Z");
  if (Number.isNaN(Date.parse(publishedAt))) {
    throw new Error(`--published-at is not a valid date: ${publishedAt}`);
  }

  // Remember what is live now, for the post-deploy old-version probe.
  const previous = await fetchPreviousManifest(base, fallbackBase, app.id);
  const previousVersion = previous.status === 200 ? previous.manifest.versionName : null;
  const previousArm64 = previous.status === 200 ? previous.manifest.assets?.["arm64-v8a"]?.fileName : null;
  console.log(
    previousVersion
      ? `live ${app.id} is v${previousVersion}; deploying v${version} replaces it (old version files are dropped)`
      : `live ${app.id} has no manifest yet; deploying v${version} as the first release`,
  );

  // Clean tree: ONLY the new version of this app + preserved others.
  await rm(outDir, { recursive: true, force: true });
  const versionDir = path.join(outDir, app.id, version);
  await mkdir(versionDir, { recursive: true });

  const assets = {};
  for (const abi of HOSTED_ABIS) {
    const { fileName, size, sha256, file } = validated[abi];
    await cp(file, path.join(versionDir, fileName));
    assets[abi] = { fileName, url: `${base}/${app.id}/${version}/${fileName}`, size, sha256 };
    console.log(`assembled ${app.id}/${version}/${fileName} (${size} bytes)`);
  }
  const universal = validated.universal;
  console.log(
    `not hosting ${universal.fileName} (${universal.size} bytes): universal is never ` +
      `hosted (25 MiB asset limit; updater picks the device ABI split)`,
  );

  const manifest = {
    app: app.id,
    packageName,
    versionName: version,
    versionCode: baseVersionCode * 10 + arm64Offset,
    baseVersionCode,
    publishedAt,
    changelog,
    assets,
  };
  await writeFile(path.join(outDir, app.id, "latest.json"), JSON.stringify(manifest, null, 2) + "\n");
  console.log(
    `manifest assembled: ${app.id}/latest.json v${version}, versionCode ${manifest.versionCode} ` +
      `(base ${baseVersionCode}), ${HOSTED_ABIS.length} hosted assets`,
  );

  await copyWebsite(outDir);
  const preserved = {};
  for (const other of APPS) {
    if (other.id === app.id) continue;
    const kept = await preserveApp(preserveBase || other.origin, other, outDir);
    if (kept) preserved[other.id] = kept;
  }

  return { outDir, manifest, preserved, previousVersion, previousArm64 };
}

// Website resmi (public-src/: index.html + web/*.webp) ikut setiap
// deploy; tanpa ini static-assets deploy menghapus website.
async function copyWebsite(outDir) {
  const src = path.join(here, "public-src");
  if (!(await exists(path.join(src, "index.html")))) {
    throw new Error(`website source missing: ${src}/index.html`);
  }
  await cp(src, outDir, { recursive: true });
  console.log("assembled website (index.html + web/)");
}

// Deploy website/worker saja: preserve SEMUA app dari live (manifest +
// APK terverifikasi hash), tambah website, tanpa rilis versi baru.
async function assemblePreserveAll(opts) {
  const outDir = guardOutDir(opts["out-dir"] || "update-server-public");
  await rm(outDir, { recursive: true, force: true });
  await mkdir(outDir, { recursive: true });
  await copyWebsite(outDir);
  const preserved = {};
  for (const app of APPS) {
    const kept = await preserveApp(app.origin, app, outDir);
    if (kept) preserved[app.id] = kept;
  }
  if (!preserved.euristic) throw new Error("live euristic manifest missing; refusing preserve-all deploy");
  return { outDir, manifest: preserved.euristic, preserved, previousVersion: null, previousArm64: null };
}

function wranglerCommand(outDir) {
  return [
    "npx", "--yes", `wrangler@${WRANGLER_VERSION}`, "deploy",
    "--config", path.join(here, "wrangler.jsonc"),
    "--assets", outDir,
  ];
}

async function deploy(outDir) {
  const missing = ["CLOUDFLARE_API_TOKEN", "CLOUDFLARE_ACCOUNT_ID"].filter((k) => !process.env[k]?.trim());
  if (missing.length > 0) {
    throw new Error(
      `missing Cloudflare secret(s): ${missing.join(", ")}. Set them as GitHub Actions ` +
        `secrets (CLOUDFLARE_API_TOKEN with Workers Scripts edit permission, ` +
        `CLOUDFLARE_ACCOUNT_ID). Refusing to continue: a release that cannot ` +
        `upload to the update server must not publish.`,
    );
  }
  const cmd = wranglerCommand(outDir);
  console.log(`deploying: ${cmd.join(" ")}`);
  const code = await new Promise((resolve, reject) => {
    const child = spawn(cmd[0], cmd.slice(1), { cwd: here, env: process.env, stdio: "inherit" });
    child.on("error", reject);
    child.on("close", resolve);
  });
  if (code !== 0) throw new Error(`wrangler deploy exited with code ${code}`);
  console.log("wrangler deploy succeeded");
}

// Verify what users' apps will actually fetch. Expected state comes
// from the assembled tree in outDir (own manifest + preserved ones).
async function verifyLive(opts, app, base, preserveBase, assembled) {
  const outDir = guardOutDir(opts["out-dir"] || "update-server-public");
  const manifest = assembled?.manifest
    || JSON.parse(await readFile(path.join(outDir, app.id, "latest.json"), "utf8"));
  const preserved = assembled?.preserved || {};
  if (!assembled) {
    // State left by the assemble/deploy step (sibling of outDir, never
    // inside the deployed asset tree) for the old-version probe.
    try {
      const state = JSON.parse(await readFile(`${outDir}.deploy-state.json`, "utf8"));
      assembled = { previousVersion: state.previousVersion, previousArm64: state.previousArm64 };
    } catch { /* probe is best-effort */ }
    for (const other of APPS) {
      if (other.id === app.id) continue;
      const p = path.join(outDir, other.id, "latest.json");
      if (await exists(p)) preserved[other.id] = JSON.parse(await readFile(p, "utf8"));
    }
  }
  const attempts = Number(opts["verify-attempts"] || 12);
  const delayMs = Number(opts["verify-delay-ms"] ?? 10000);
  let lastError;
  for (let attempt = 1; attempt <= attempts; attempt++) {
    try {
      const live = await fetchLiveManifest(base, app.id);
      if (live.status !== 200) throw new Error(`GET /${app.id}/latest.json -> 404`);
      const served = live.manifest;
      const problems = [];
      if (served.versionName !== manifest.versionName) {
        problems.push(`versionName=${served.versionName} expected ${manifest.versionName}`);
      }
      if (served.versionCode !== manifest.versionCode) {
        problems.push(`versionCode=${served.versionCode} expected ${manifest.versionCode}`);
      }
      if (served.baseVersionCode !== manifest.baseVersionCode) {
        problems.push(`baseVersionCode=${served.baseVersionCode} expected ${manifest.baseVersionCode}`);
      }
      for (const abi of HOSTED_ABIS) {
        if (served.assets?.[abi]?.sha256 !== manifest.assets[abi].sha256) {
          problems.push(`assets.${abi}.sha256 mismatch`);
        }
      }
      if (served.assets?.universal) problems.push("manifest unexpectedly hosts universal");
      for (const [id, kept] of Object.entries(preserved)) {
        const otherApp = APPS.find((a) => a.id === id);
        const other = await fetchLiveManifest(preserveBase || otherApp.origin, id);
        if (other.status !== 200 || other.manifest.versionName !== kept.versionName) {
          problems.push(`preserved ${id} manifest v${kept.versionName} not served after deploy`);
        }
      }
      if (problems.length > 0) throw new Error(problems.join("; "));

      // Full arm64 download: the exact bytes a phone would install.
      const arm64 = manifest.assets["arm64-v8a"];
      const tmp = path.join(outDir, ".verify-arm64.apk");
      const got = await downloadVerified(
        `${arm64.url}?verify=${Date.now()}`, tmp,
        { size: arm64.size, sha256: arm64.sha256 }, "verify arm64-v8a",
      );
      await rm(tmp, { force: true });
      console.log(
        `verified live: ${base}/${app.id}/latest.json serves v${manifest.versionName} ` +
          `(versionCode ${manifest.versionCode}), arm64-v8a download ${got.size} bytes sha256 ok` +
          (Object.keys(preserved).length ? `, preserved: ${Object.keys(preserved).join(", ")}` : ""),
      );

      // Old version should be gone (only-latest). Non-fatal: the APK
      // cache-control is immutable for a year, so an edge copy may
      // answer for a while even though the asset was deleted.
      const prev = assembled?.previousVersion;
      const prevFile = assembled?.previousArm64;
      if (prev && prev !== manifest.versionName && prevFile) {
        try {
          const res = await fetch(`${base}/${app.id}/${prev}/${prevFile}`, {
            method: "HEAD", signal: AbortSignal.timeout(30000),
          });
          if (res.status === 404) {
            console.log(`old version ${app.id} v${prev} is gone from the server (404)`);
          } else {
            console.log(
              `::warning::old version ${app.id} v${prev} still answers HEAD ${res.status}; ` +
                `the asset was dropped from the deploy, this is likely immutable edge cache`,
            );
          }
        } catch (err) {
          console.log(`::warning::old-version probe failed: ${err.message}`);
        }
      }
      return;
    } catch (err) {
      lastError = err;
      if (attempt < attempts) {
        console.log(`verify attempt ${attempt}/${attempts} not matching yet (${err.message}); retrying…`);
        await sleep(delayMs);
      }
    }
  }
  throw new Error(`live verification failed after ${attempts} attempts: ${lastError.message}`);
}

async function main() {
  const opts = parseArgs(process.argv.slice(2));
  if (opts.help) {
    console.log("see header comment of this file for usage");
    return 0;
  }
  await checkRegistrySync();
  const appId = opts.app || "euristic";
  const app = APPS.find((a) => a.id === appId);
  if (!app) throw new Error(`unknown --app ${appId} (registry: ${APPS.map((a) => a.id).join(", ")})`);
  const base = (opts["base-url"] || process.env.UPDATE_BASE || app.origin).replace(/\/+$/, "");
  const preserveBase = (opts["preserve-base-url"] || process.env.PRESERVE_BASE || "").replace(/\/+$/, "") || null;
  const fallbackBase = (opts["fallback-base-url"] || process.env.FALLBACK_BASE || INDEX_ORIGIN).replace(/\/+$/, "");

  if (opts["verify-only"]) {
    await verifyLive(opts, app, base, preserveBase, null);
    return 0;
  }

  if (opts.deploy) {
    // Fail fast on missing secrets, before any assembly/network work.
    const missing = ["CLOUDFLARE_API_TOKEN", "CLOUDFLARE_ACCOUNT_ID"].filter((k) => !process.env[k]?.trim());
    if (missing.length > 0) {
      throw new Error(
        `missing Cloudflare secret(s): ${missing.join(", ")}. Set them as GitHub Actions ` +
          `secrets; a release that cannot upload to the update server must not publish.`,
      );
    }
  }

  const assembled = opts["preserve-all"]
    ? await assemblePreserveAll(opts)
    : await assemble(opts, app, base, preserveBase, fallbackBase);
  await writeFile(
    `${assembled.outDir}.deploy-state.json`,
    JSON.stringify({
      app: app.id,
      version: assembled.manifest.versionName,
      previousVersion: assembled.previousVersion,
      previousArm64: assembled.previousArm64,
    }, null, 2) + "\n",
  );

  if (!opts.deploy) {
    console.log(`dry-run: assembled ${assembled.outDir}; nothing deployed.`);
    console.log(`would run: ${wranglerCommand(assembled.outDir).join(" ")}`);
    return 0;
  }

  await deploy(assembled.outDir);
  if (!opts["no-verify"]) await verifyLive(opts, app, base, preserveBase, assembled);
  console.log(`update server now serves ${app.id} v${assembled.manifest.versionName} only (previous version dropped)`);
  return 0;
}

main()
  .then((code) => process.exit(code))
  .catch((err) => {
    console.error(`::error::deploy-update-server: ${err.message}`);
    process.exit(1);
  });
