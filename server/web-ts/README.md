# Euristic Web (TypeScript + React)

Website resmi Euristic (https://euristic.xbibzsubdo.web.id/) dengan
**TypeScript + React + Tailwind CSS**. Source-nya di sini
(`server/web-ts/`); hasil build disalin ke
`server/update-server/public-src/` yang dirakit
`deploy-update-server.mjs` ke setiap deploy.

## Fitur utama
- Tema gelap matte (`#08080A`) dengan aksen emas (`#F5B82E`) & merah (`#E53935`) sesuai logo Euristic.
- Animasi halus: scroll progress bar, 3-phone hero deck dengan tilt 3D, tab fitur dengan sliding indicator, bento spotlight cards, accordion FAQ & ABI dengan transisi `grid-template-rows`, serta toast salin SHA-256.
- Deteksi arsitektur Android otomatis (`src/lib/abi.ts`, port TypeScript dari `web/abi.js`): deteksi beneran via Client Hints (architecture/bitness/platform/platformVersion/model), fallback UA berlabel perkiraan; hanya APK cocok yang ditampilkan, device tak didukung/arsitektur tak pasti tampil fallback maaf + unduh manual di balik toggle "Perangkat lain".
- Manifest rilis dibaca live dari same-origin `/euristic/latest.json`.
- Head SEO lengkap di `index.html` (canonical, hreflang, Open Graph, Twitter card, JSON-LD, favicon, manifest) + fallback `<noscript>`.
- Font sistem (tanpa Google Fonts: ringan dan tetap tampil offline).
- Mendukung `prefers-reduced-motion` dan responsif penuh di mobile, tablet, dan desktop.

## Menjalankan lokal
```bash
npm install
npm run dev
```

## Build + sinkron ke public-src
```bash
node server/web-ts/build-web.mjs   # dari root repo
```
Script itu menjalankan `npm ci` + `npm run build`, lalu menyalin `dist/`
ke `server/update-server/public-src/` sambil mempertahankan file SEO
(`robots.txt`, `sitemap.xml`, `llms.txt`, `site.webmanifest`) yang tidak
ada di `dist/`. CI `server-deploy.yml` dan `release.yml` menjalankannya
sebelum deploy; hasil build juga di-commit ke `public-src/` agar jalur
deploy yang tidak membangun web tetap menyajikan redesign yang sama.
Jangan edit `public-src/index.html` / `public-src/web/assets/*` manual —
edit source di sini lalu build ulang.
