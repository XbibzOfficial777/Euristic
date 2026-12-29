#!/usr/bin/env node
// Build website resmi Euristic (server/web-ts, Vite+React+TS) lalu salin
// hasil build ke server/update-server/public-src — tree yang dirakit
// deploy-update-server.mjs (copyWebsite) ke setiap deploy, baik dari
// server-deploy.yml (preserve-all) maupun release.yml (rilis APK).
//
// File SEO di public-src TIDAK ada di dist dan wajib dipertahankan:
// robots.txt, sitemap.xml, llms.txt, site.webmanifest. Script ini hanya
// menimpa index.html + favicon.ico + web/* dari dist, menghapus bundle
// lama ber-hash di web/assets, lalu memverifikasi file SEO masih ada.
// Hasil build juga di-commit ke public-src, jadi jalur deploy yang tidak
// membangun web tetap menyajikan redesign yang sama.
//
// Usage: node server/web-ts/build-web.mjs [--skip-install]
// Env:   SKIP_NPM_CI=1 sama dengan --skip-install (pakai node_modules ada).

import { spawn } from "node:child_process";
import { cp, readdir, rm, stat } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url)); // server/web-ts
const publicSrc = path.resolve(here, "..", "update-server", "public-src");
const dist = path.join(here, "dist");
const SEO_FILES = ["robots.txt", "sitemap.xml", "llms.txt", "site.webmanifest"];

const exists = async (p) => stat(p).then(() => true, () => false);

function run(cmd, args, cwd) {
  return new Promise((resolve, reject) => {
    console.log(`$ ${cmd} ${args.join(" ")}  (cwd ${path.relative(process.cwd(), cwd) || "."})`);
    const child = spawn(cmd, args, { cwd, stdio: "inherit", shell: process.platform === "win32" });
    child.on("error", reject);
    child.on("close", (code) =>
      code === 0 ? resolve() : reject(new Error(`${cmd} ${args.join(" ")} exited with code ${code}`)));
  });
}

async function main() {
  const skipInstall =
    process.argv.includes("--skip-install") || process.env.SKIP_NPM_CI === "1";
  if (!skipInstall) {
    // npm ci butuh package-lock.json (di-commit); tanpa lock, install biasa.
    const hasLock = await exists(path.join(here, "package-lock.json"));
    await run("npm", hasLock ? ["ci", "--no-audit", "--no-fund"] : ["install", "--no-audit", "--no-fund"], here);
  }
  await run("npm", ["run", "build"], here);

  if (!(await exists(path.join(dist, "index.html")))) {
    throw new Error(`build output missing: ${dist}/index.html`);
  }
  for (const f of SEO_FILES) {
    if (!(await exists(path.join(publicSrc, f)))) {
      throw new Error(`SEO file missing before sync: public-src/${f} (refusing to lose it)`);
    }
  }

  // Bundle lama ber-hash harus pergi, kalau tidak public-src menumpuk
  // aset yatim tiap build. Sisanya ditimpa dari dist; file SEO tidak
  // tersentuh karena tidak ada di dist.
  await rm(path.join(publicSrc, "web", "assets"), { recursive: true, force: true });
  await cp(dist, publicSrc, { recursive: true });

  for (const f of [...SEO_FILES, "index.html", "favicon.ico", "web/og.png"]) {
    if (!(await exists(path.join(publicSrc, f)))) {
      throw new Error(`expected file missing after sync: public-src/${f}`);
    }
  }
  const assets = await readdir(path.join(publicSrc, "web", "assets"));
  if (!assets.some((a) => a.endsWith(".js")) || !assets.some((a) => a.endsWith(".css"))) {
    throw new Error(`web/assets incomplete after sync: ${assets.join(", ")}`);
  }
  console.log(`website built -> ${path.relative(process.cwd(), publicSrc)} ` +
    `(index.html + web/assets/{${assets.join(", ")}}; SEO preserved: ${SEO_FILES.join(", ")})`);
}

main().catch((err) => {
  console.error(`::error::build-web: ${err.message}`);
  process.exit(1);
});
