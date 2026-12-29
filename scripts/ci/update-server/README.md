# Update server (vendored) — deploy dari CI rilis

Salinan Worker + config Cloudflare update server (Worker + Workers
Static Assets) di dalam repo ini, supaya GitHub Actions bisa deploy
tanpa repo lain. Euristic dilayani subdomain sendiri
**https://euristic.xbibzsubdo.web.id** (manifest final:
`https://euristic.xbibzsubdo.web.id/euristic/latest.json`, APK:
`https://euristic.xbibzsubdo.web.id/euristic/<version>/<file>.apk`);
**https://update.xbibzsubdo.web.id** tetap indeks + MB Account.
Path tetap `/<app>/...` di semua host (satu Worker, satu tree aset),
yang beda hanya host-nya. Deploy pertama dari CI sekaligus membuat
custom domain `euristic.*` (route di `wrangler.jsonc`); sebelum itu,
script membaca manifest lama lewat fallback `update.*`.
Sumber aslinya project `update-server` terpisah; `src/worker.js` dan
`wrangler.jsonc` di sini harus selalu sinkron dengannya (registry app
di `worker.js` dicek otomatis terhadap registry di
`deploy-update-server.mjs` setiap script jalan).

## Aturan: hanya versi terbaru per app

Server tidak menumpuk versi lama. Setiap rilis, CI:

1. Assemble `public/` bersih (default `update-server-public/`) berisi
   **hanya** versi terbaru app yang rilis: `<app>/latest.json` +
   `<app>/<version>/*.apk` (4 ABI split; universal tidak dihosting,
   >25 MiB batas per aset static-assets, dan updater memilih split
   sesuai ABI device).
2. **Preserve app lain**: manifest live + APK app lain diunduh dari
   subdomain app itu sendiri (MB Account dari `update.*`) dan disalin
   ke tree (diverifikasi SHA-256/ukuran), jadi
   deploy app ini tidak menghapus app lain. App "coming soon" tanpa
   manifest live (404) dilewati; kegagalan preserve lain = abort.
3. `wrangler deploy` mengganti seluruh set aset: folder versi lama
   yang tidak ikut tree otomatis terhapus dari server.
4. Verifikasi live di subdomain app yang rilis: manifest harus
   menyajikan versi baru, APK arm64-v8a diunduh penuh dan SHA-256-nya
   harus cocok, app yang di-preserve harus tetap tersaji di
   subdomain-nya.

Di `release.yml` urutannya: draft GitHub Release → deploy Cloudflare
→ verifikasi live → baru publish GitHub Release. GitHub Releases
tetap dipakai (arsip internal; repo nanti private), assets server
untuk auto-update app. Gagal di titik mana pun sebelum publish =
rilis tidak terpublish. Secret Cloudflare kosong = gagal keras,
bukan warning.

## Secret yang harus dipasang (GitHub Actions secrets)

| Secret | Isi |
|---|---|
| `CLOUDFLARE_API_TOKEN` | API token Cloudflare untuk account ini (dashboard Cloudflare → My Profile → API Tokens; template "Edit Cloudflare Workers"). Token harus bisa deploy Worker **dan** memasang custom domain di zone `xbibzsubdo.web.id` (Workers Routes + DNS edit pada zone itu), karena deploy pertama membuat `euristic.xbibzsubdo.web.id` |
| `CLOUDFLARE_ACCOUNT_ID` | Account ID Cloudflare pemilik Worker `update-server` |

Tanpa keduanya, job publish gagal sebelum publish — disengaja, supaya
rilis tidak pernah sukses setengah (GitHub terpublish tapi auto-update
tetap versi lama).

## Script

`deploy-update-server.mjs` (Node, tanpa dependency; wrangler via
`npx wrangler@4.177.0`):

```bash
# assemble + dry-run (tidak deploy)
node scripts/ci/update-server/deploy-update-server.mjs \
  --assets-dir release-assets --version 1.1.4 \
  --out-dir update-server-public --dry-run

# assemble + deploy + verifikasi live (butuh 2 secret di env)
node scripts/ci/update-server/deploy-update-server.mjs \
  --assets-dir release-assets --version 1.1.4 \
  --out-dir update-server-public --deploy

# verifikasi live saja terhadap tree yang sudah di-assemble
node scripts/ci/update-server/deploy-update-server.mjs \
  --out-dir update-server-public --verify-only
```

APK divalidasi terhadap `SHA256SUMS` sebelum assemble; manifest baru
formatnya sama dengan yang live plus `baseVersionCode`
(`versionCode = baseVersionCode * 10 + 2`, kode split arm64-v8a).

**Jangan** menjalankan `wrangler deploy` langsung dari folder ini
tanpa assemble: `public/` di sini tidak di-commit, deploy tree kosong
atau basi akan menghapus isi server. Selalu lewat script di atas.

## Tes lokal

```bash
node scripts/ci/update-server/test-assemble.mjs
```

Fixture dummy (APK kecil + SHA256SUMS + server HTTP lokal yang
menyajikan manifest contoh app lain) menguji assemble only-latest,
preserve app lain, coming-soon dilewati, preserve gagal = abort,
SHA256SUMS rusak = abort, dan verifikasi live. Tidak menyentuh
server sungguhan.

## Pola untuk MB Account

Saat MB Account siap auto-update dari server yang sama:

1. Salin folder ini ke repo MB Account (worker + wrangler config sama
   persis — satu Worker melayani semua app).
2. Di registry `worker.js` **dan** `deploy-update-server.mjs` (kedua
   repo + project update-server), ubah `mb-account` menjadi
   `available: true` dan isi `filePrefix` sesuai nama APK rilisnya
   (atau pass `--file-prefix`). Origin MB Account tetap `update.*`
   (atau tambah subdomain sendiri + route custom domain-nya di
   `wrangler.jsonc` kedua repo). Pastikan `versionCode` manifest
   mengikuti skema split MB Account (`--arm64-offset` bila beda).
3. Pasang secret `CLOUDFLARE_API_TOKEN` + `CLOUDFLARE_ACCOUNT_ID` di
   repo MB Account, lalu tambahkan step yang sama ke workflow
   rilisnya: draft → deploy (`--app mb-account`) → verifikasi live →
   publish.
4. Karena tiap deploy mem-preserve app lain dari server live, rilis
   Euristic dan MB Account tidak saling menghapus, dan masing-masing
   hanya menyisakan versi terbarunya sendiri.
