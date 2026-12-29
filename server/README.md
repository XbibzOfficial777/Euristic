# Server Euristic

Codebase website + backend Euristic di Cloudflare, satu folder di repo ini.
Semua request Euristic lewat **https://euristic.xbibzsubdo.web.id**;
`update.xbibzsubdo.web.id` tetap indeks + MB Account.

| Folder | Isi |
|---|---|
| `update-server/` | Worker `update-server` (Static Assets): website resmi (`public-src/index.html` + `web/*.webp`), manifest auto-update `/euristic/latest.json`, APK per ABI. Script deploy rilis + preserve-all. |
| `euristic-server/` | Worker `euristic-server`: API Titik Temu + Dengar Bersama (Durable Objects/WebSocket), passthrough website/manifest/APK ke update-server. |

## Deploy

Otomatis dari GitHub Actions (`.github/workflows/server-deploy.yml`)
setiap push yang menyentuh `server/**`, memakai secrets repo
`CLOUDFLARE_API_TOKEN` + `CLOUDFLARE_ACCOUNT_ID` (Wrangler 4.177.0).
Rilis app (`release.yml`) deploy update-server versi terbaru saja
(versi lama terhapus, website + app lain di-preserve).

Manual (butuh token sendiri di env, jangan commit):

```bash
export CLOUDFLARE_API_TOKEN=... CLOUDFLARE_ACCOUNT_ID=...
# website + manifest/APK live di-preserve, tanpa rilis baru:
node server/update-server/deploy-update-server.mjs --preserve-all --deploy
# API Titik Temu/Dengar Bersama:
npx wrangler@4.177.0 deploy --config server/euristic-server/wrangler.jsonc
```

Jangan `wrangler deploy` update-server langsung tanpa script:
static-assets deploy mengganti seluruh aset, tree kosong/basi akan
menghapus website + APK dari server.

Tidak ada secret/token/APK di folder ini; APK hasil rilis dihosting
dari assets server (versi terbaru saja) + GitHub Releases sebagai arsip.
