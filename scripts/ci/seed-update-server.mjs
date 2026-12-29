#!/usr/bin/env node
// Seed a Euristic release into the Cloudflare update server
// (https://update.xbibzsubdo.web.id, Worker + Workers KV) so in-app
// auto-update keeps working once the source repo is private.
//
// What it does:
//   1. Validates the release-assets folder: exactly the 5 expected APKs
//      (arm64-v8a, armeabi-v7a, x86, x86_64, universal), each listed in
//      SHA256SUMS and matching its SHA-256 (streamed, .idsig entries are
//      ignored — they are not served by the update server).
//   2. Builds latest.json:
//        { app, packageName, versionName, versionCode, baseVersionCode,
//          publishedAt, changelog,
//          assets: { <abi>: { fileName, url, size, sha256 } } }
//      versionCode is the arm64-v8a split code (baseVersionCode * 10 + 2,
//      matching androidComponents in app/build.gradle.kts).
//      baseVersionCode / versionName / packageName are read from
//      app/build.gradle.kts (appVersionCode / appVersionName /
//      applicationId) unless overridden; an override that disagrees with
//      the Gradle file is an error, never silently used.
//   3. If UPLOAD_SECRET is set (and --dry-run is not given): uploads every
//      APK as 4 MiB chunks + a :meta record through the Worker's
//      secret-gated PUT /__upload route, uploads the manifest LAST (so
//      latest.json never points at half-uploaded files), then verifies
//      GET /euristic/latest.json serves this version.
//      Without a secret: dry-run only — validates everything, writes the
//      manifest file, uploads nothing, exits 0 with a clear message.
//
// The Worker only exposes /__upload while its UPLOAD_SECRET secret binding
// is deployed; the value here must match it. A 404 from /__upload means
// the secret is not deployed on the Worker (route disabled), a 401 means
// the values differ.
//
// Usage:
//   node scripts/ci/seed-update-server.mjs \
//     --assets-dir release-assets --version 1.1.4 \
//     [--base-version-code 114] [--gradle-file app/build.gradle.kts] \
//     [--changelog "..." | --changelog-file CHANGELOG.md] \
//     [--manifest-out release-assets/latest.json] \
//     [--base-url https://update.xbibzsubdo.web.id] \
//     [--published-at 2026-12-29T06:07:19Z] [--dry-run] [--require-upload]
//
// Env: UPLOAD_SECRET (or UPDATE_UPLOAD_SECRET), UPDATE_BASE.
// Exit codes: 0 ok (uploaded+verified, or dry-run), 1 validation/upload
// failure, 2 --require-upload given but no secret available.

import { createHash } from "node:crypto";
import { createReadStream } from "node:fs";
import { mkdir, open, readFile, readdir, stat, writeFile } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

const APP = "euristic";
const DEFAULT_PACKAGE = "com.app.euristic";
const DEFAULT_BASE = "https://update.xbibzsubdo.web.id";
const CHUNK = 4 * 1024 * 1024; // 4 MiB, must match update-server seed/worker
const CONTENT_TYPE = "application/vnd.android.package-archive";
// Manifest asset order matches the existing seeded manifest.
const ABIS = ["arm64-v8a", "armeabi-v7a", "universal", "x86", "x86_64"];
const ARM64_OFFSET = 2; // app/build.gradle.kts androidComponents abiOffset

const repoRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..", "..");

function parseArgs(argv) {
  const opts = {};
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === "--dry-run") opts.dryRun = true;
    else if (arg === "--require-upload") opts.requireUpload = true;
    else if (arg === "--help" || arg === "-h") opts.help = true;
    else if (arg.startsWith("--")) {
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

// Prefer the caller's cwd (CI runs from the repo root), fall back to the
// repo this script lives in so it also works from any other directory.
async function resolveRepoFile(explicit, rel) {
  if (explicit) return explicit;
  if (await exists(rel)) return rel;
  const fromScript = path.join(repoRoot, rel);
  return (await exists(fromScript)) ? fromScript : rel;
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
// version > [Unreleased] section. A file that is a plain text changelog
// (no Keep-a-Changelog headings) is used verbatim.
async function resolveChangelog(opts, version) {
  if (opts.changelog?.trim()) return opts.changelog.trim();
  const file = await resolveRepoFile(opts["changelog-file"], "CHANGELOG.md");
  if (!(await exists(file))) {
    throw new Error(
      `no changelog: pass --changelog or --changelog-file (looked for ${file})`,
    );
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

async function sha256File(file) {
  const hash = createHash("sha256");
  for await (const chunk of createReadStream(file)) hash.update(chunk);
  return hash.digest("hex");
}

async function validateAssets(assetsDir, version) {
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

  const expected = new Map(ABIS.map((abi) => [`Euristic-${version}-${abi}.apk`, abi]));
  const onDisk = (await readdir(assetsDir)).filter((n) => n.endsWith(".apk"));
  for (const name of onDisk) {
    if (!expected.has(name)) {
      throw new Error(`unexpected APK in ${assetsDir}: ${name} (expected Euristic-${version}-<abi>.apk)`);
    }
  }

  const assets = {};
  for (const abi of ABIS) {
    const fileName = `Euristic-${version}-${abi}.apk`;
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
    assets[abi] = { fileName, size, sha256: actual, file };
    console.log(`validated ${fileName} (${size} bytes, sha256 ${actual.slice(0, 12)}…)`);
  }
  return assets;
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function put(base, secret, key, body) {
  const url = `${base}/__upload?key=${encodeURIComponent(key)}`;
  let lastError;
  for (let attempt = 1; attempt <= 3; attempt++) {
    try {
      const res = await fetch(url, {
        method: "PUT",
        headers: { "x-upload-secret": secret },
        body,
      });
      const text = await res.text();
      if (res.ok) {
        console.log(`uploaded ${key} (${body.length} bytes)`);
        return;
      }
      if (res.status === 404) {
        throw new Error(
          `upload ${key} -> 404: /__upload is disabled on the Worker, i.e. its ` +
            `UPLOAD_SECRET secret binding is not deployed. Deploy the Worker with ` +
            `UPLOAD_SECRET set to the same value as this job's secret, then re-run.`,
        );
      }
      if (res.status === 401) {
        throw new Error(`upload ${key} -> 401: secret does not match the Worker's UPLOAD_SECRET`);
      }
      lastError = new Error(`upload ${key} -> ${res.status} ${text}`);
      if (res.status < 500 && res.status !== 429) throw lastError;
    } catch (err) {
      if (/-> (404|401):/.test(err.message)) throw err;
      lastError = err;
    }
    if (attempt < 3) await sleep(attempt * 3000);
  }
  throw lastError;
}

async function uploadRelease(base, secret, version, assets, manifestText) {
  for (const abi of ABIS) {
    const { fileName, size, sha256, file } = assets[abi];
    const chunks = Math.ceil(size / CHUNK);
    const handle = await open(file, "r");
    try {
      for (let i = 0; i < chunks; i++) {
        const length = Math.min(CHUNK, size - i * CHUNK);
        const buf = Buffer.alloc(length);
        const { bytesRead } = await handle.read(buf, 0, length, i * CHUNK);
        if (bytesRead !== length) throw new Error(`short read on ${fileName} chunk ${i}`);
        await put(base, secret, `file:${APP}/${version}/${fileName}:chunk:${i}`, buf);
      }
    } finally {
      await handle.close();
    }
    const meta = { size, sha256, contentType: CONTENT_TYPE, chunkSize: CHUNK, chunks };
    await put(
      base,
      secret,
      `file:${APP}/${version}/${fileName}:meta`,
      Buffer.from(JSON.stringify(meta)),
    );
  }
  // Manifest last: latest.json must never point at incomplete files.
  await put(base, secret, `manifest:${APP}:latest`, Buffer.from(manifestText));
}

async function verifyManifest(base, manifest, attempts, delayMs) {
  let lastError;
  for (let attempt = 1; attempt <= attempts; attempt++) {
    try {
      // Cache-busting query: the manifest is served with max-age=60, and
      // KV is eventually consistent; never accept a stale cached copy.
      const res = await fetch(`${base}/${APP}/latest.json?verify=${Date.now()}`, {
        headers: { "cache-control": "no-cache" },
      });
      if (!res.ok) throw new Error(`GET latest.json -> ${res.status}`);
      const served = await res.json();
      const problems = [];
      if (served.versionName !== manifest.versionName)
        problems.push(`versionName=${served.versionName} expected ${manifest.versionName}`);
      if (served.versionCode !== manifest.versionCode)
        problems.push(`versionCode=${served.versionCode} expected ${manifest.versionCode}`);
      if (served.baseVersionCode !== manifest.baseVersionCode)
        problems.push(
          `baseVersionCode=${served.baseVersionCode} expected ${manifest.baseVersionCode}`,
        );
      for (const abi of ABIS) {
        if (served.assets?.[abi]?.sha256 !== manifest.assets[abi].sha256)
          problems.push(`assets.${abi}.sha256 mismatch`);
      }
      if (problems.length === 0) {
        console.log(
          `verified ${base}/${APP}/latest.json serves ${manifest.versionName} ` +
            `(versionCode ${manifest.versionCode})`,
        );
        return;
      }
      lastError = new Error(problems.join("; "));
    } catch (err) {
      lastError = err;
    }
    if (attempt < attempts) {
      console.log(`verify attempt ${attempt}/${attempts} not matching yet (${lastError.message}); retrying…`);
      await sleep(delayMs);
    }
  }
  throw new Error(`manifest verification failed after ${attempts} attempts: ${lastError.message}`);
}

async function main() {
  const opts = parseArgs(process.argv.slice(2));
  if (opts.help) {
    console.log("see header comment of this file for usage");
    return 0;
  }
  const assetsDir = opts["assets-dir"] || "release-assets";
  const base = (opts["base-url"] || process.env.UPDATE_BASE || DEFAULT_BASE).replace(/\/+$/, "");
  const secret = process.env.UPLOAD_SECRET || process.env.UPDATE_UPLOAD_SECRET || "";

  const gradleFile = await resolveRepoFile(opts["gradle-file"], "app/build.gradle.kts");
  const truth = await readGradleTruth(gradleFile);

  const version = (opts.version || truth.versionName || "").replace(/^v/, "");
  if (!/^\d+\.\d+\.\d+$/.test(version)) {
    throw new Error(`version must be X.Y.Z (got "${opts.version || ""}"); pass --version`);
  }
  if (truth.versionName && truth.versionName !== version) {
    throw new Error(
      `--version ${version} disagrees with appVersionName=${truth.versionName} in ${gradleFile}`,
    );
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
    throw new Error(
      `baseVersionCode unknown: no appVersionCode in ${gradleFile}; pass --base-version-code`,
    );
  }

  const packageName = opts["package-name"] || truth.packageName || DEFAULT_PACKAGE;
  if (truth.packageName && packageName !== truth.packageName) {
    throw new Error(
      `--package-name ${packageName} disagrees with applicationId=${truth.packageName} in ${gradleFile}`,
    );
  }

  const changelog = await resolveChangelog(opts, version);
  const validated = await validateAssets(assetsDir, version);

  const publishedAt = opts["published-at"] || new Date().toISOString().replace(/\.\d{3}Z$/, "Z");
  if (Number.isNaN(Date.parse(publishedAt))) {
    throw new Error(`--published-at is not a valid date: ${publishedAt}`);
  }

  const assets = {};
  for (const abi of ABIS) {
    const { fileName, size, sha256 } = validated[abi];
    assets[abi] = {
      fileName,
      url: `${base}/${APP}/${version}/${fileName}`,
      size,
      sha256,
    };
  }
  const manifest = {
    app: APP,
    packageName,
    versionName: version,
    versionCode: baseVersionCode * 10 + ARM64_OFFSET,
    baseVersionCode,
    publishedAt,
    changelog,
    assets,
  };
  const manifestText = JSON.stringify(manifest, null, 2) + "\n";
  const manifestOut = opts["manifest-out"] || path.join(assetsDir, "latest.json");
  await mkdir(path.dirname(path.resolve(manifestOut)), { recursive: true });
  await writeFile(manifestOut, manifestText);
  console.log(
    `manifest written to ${manifestOut}: Euristic ${version}, ` +
      `versionCode ${manifest.versionCode} (base ${baseVersionCode}), ${ABIS.length} assets`,
  );

  if (opts.dryRun || !secret) {
    console.log("seed-mode=dry-run");
    console.log(
      opts.dryRun
        ? "DRY-RUN (--dry-run): validation passed, manifest written, nothing uploaded."
        : "DRY-RUN (no UPLOAD_SECRET/UPDATE_UPLOAD_SECRET in env): validation passed, " +
            "manifest written, nothing uploaded. The update server still serves the " +
            "previous release until this is run with the secret set.",
    );
    return opts.requireUpload && !secret ? 2 : 0;
  }

  console.log("seed-mode=upload");
  await uploadRelease(base, secret, version, validated, manifestText);
  const attempts = Number(opts["verify-attempts"] || 10);
  const delayMs = Number(opts["verify-delay-ms"] || 10000);
  await verifyManifest(base, manifest, attempts, delayMs);
  console.log(`seeded Euristic ${version} to ${base} and verified latest.json`);
  return 0;
}

main()
  .then((code) => process.exit(code))
  .catch((err) => {
    console.error(`::error::seed-update-server: ${err.message}`);
    process.exit(1);
  });
