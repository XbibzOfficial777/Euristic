# Euristic Feedback Inbox (React + TypeScript)

Antarmuka admin Feedback Inbox untuk `euristic-server` (`src/worker.js`) dengan tema matte gelap beraksen emas & merah, mode otomatis **Auto / Dark / Light**, **slider status Liquid Glass**, dan **swipe-to-reply**.

## Menjalankan Secara Lokal

```bash
npm install
npm run dev
```

Proxy dev di `vite.config.ts` otomatis meneruskan `/api` ke `https://euristic.xbibzsubdo.web.id`. Ubah `target` jika server berjalan di URL lain.

Untuk mencoba UI tanpa server, klik **Masuk Mode Pratinjau (Demo)** di halaman login.

## Build Produksi

```bash
npm run build
```

Hasil build berada di folder `dist/`.
Kompatibel dengan endpoint admin Worker:
- `GET /api/admin/feedback`
- `POST /api/admin/feedback/:id/reply`
- `POST /api/admin/feedback/:id/status`
- `POST /api/admin/feedback/delete`

Semua endpoint menggunakan header `x-admin-key`.
