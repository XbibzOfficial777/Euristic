# euristic-server

Backend **Titik Temu** + **Dengar Bersama** untuk Euristic, di
`https://euristic.xbibzsubdo.web.id`.

Satu Cloudflare Worker + satu Durable Object (`ListenRoom`) per ruangan,
WebSocket hibernation API (`ctx.acceptWebSocket`). Tanpa KV/R2/D1; storage
DO hanya berisi meta ruangan, state pemutaran terakhir, dan peta selera
(opt-in) peserta. Token host hanya disimpan sebagai hash SHA-256 dan tidak
pernah dicatat di log. Data pribadi yang disimpan hanya nama tampilan
pilihan user.

## Protokol (dikunci — app mengikuti persis)

Base: `https://euristic.xbibzsubdo.web.id`

| Route | Keterangan |
|---|---|
| `GET /health` | `{ok:true, service:"euristic-server", version, time}` |
| `GET /` | Halaman indeks singkat |
| `POST /api/rooms` body `{name}` | `201 {code, hostToken, inviteUrl, wsUrl}`. Code 8 char Crockford base32 dari crypto random. CORS terbuka (tanpa credentials). Rate limit kasar ±10/menit/IP (in-memory per isolate, lihat Batasan). |
| `GET /join/:code` | Landing Titik Temu: kode + tombol `euristic://join/CODE`. Format kode invalid → 404 HTML. |
| `WS /api/rooms/:code/ws?name=<nama>&token=<hostToken?>` | Ruangan tidak ada → `404 {ok:false,error:"room_not_found"}`. Nama disanitasi maks 40 char, default `Tamu`. Maks 20 peserta (`429 room_full`). Token cocok → host. |
| `GET/HEAD /euristic/latest.json`, `/euristic/<versi>/*.apk` | Passthrough ke `update.xbibzsubdo.web.id` (service binding ke Worker `update-server`, header Range diteruskan, body di-stream, APK tidak di-cache). |

### Pesan server → klien

- `{type:"welcome", participantId, isHost, code, participants:[{id,name,isHost}], state, blend, serverTime}`
- `{type:"participants", participants}`
- `{type:"state", state, serverTime}` — broadcast ke semua kecuali pengirim
- `{type:"blend", blend:{artists:[{name,score,fromBoth}], genres:[...], participants:n}, serverTime}`
- `{type:"pong", t, serverTime}`
- `{type:"error", code, message}` — kode: `not_host`, `rate_limited`,
  `invalid_state`, `state_too_large`, `invalid_taste`, `taste_too_large`,
  `bad_json`, `bad_message`, `message_too_large`, `unknown_type`
- `{type:"host_left"}` — host putus; ruangan tetap hidup, host bisa
  reconnect dengan token yang sama dan kembali jadi host.

### Pesan klien → server

- `{type:"state", state:{songId, title?, artist?, album?, durationMs?,
  artworkUrl?, positionMs?, playing?, sentAtMs?}}` — **hanya host**
  (guest menerima error `not_host`), maks 4/detik per koneksi, state
  maks 4 KB, field tak dikenal dibuang. State terakhir disimpan di DO
  (persist di-throttle maks 1×/2 detik kecuali ganti lagu/play-pause,
  dan di-flush saat host putus) supaya peserta yang reconnect langsung
  dapat state terakhir di `welcome`.
- `{type:"taste", taste:{artists:[{name,weight}], genres:[{name,weight}]}}`
  — Titik Temu, opt-in dari app. Maks 20 artis + 20 genre, nama maks
  80 char, weight (0, 100]. Server menyimpan per peserta di DO dan
  broadcast `blend` gabungan berbobot: skor = jumlah weight ×
  (1 + 0,5 × (jumlah kontributor − 1)), jadi artis yang disukai dua
  peserta naik peringkat dan ditandai `fromBoth:true`. Taste peserta
  yang keluar dihapus dan blend di-broadcast ulang.
- `{type:"ping", t}` → `pong`
- `{type:"leave"}` → koneksi ditutup

### Umur ruangan

Setiap ruangan tanpa peserta (baru dibuat, atau peserta terakhir baru
keluar) menjalankan timer idle **10 menit**. Kalau tidak ada yang
(re)join dalam batas itu, ruangan dihapus beneran (storage DO
`deleteAll`), host yang menunggu menerima pesan `room_expired` berbahasa
Indonesia lalu diputus rapi, dan link/kode lama ditolak kedaluwarsa
(410 / halaman "Kode kedaluwarsa"). Peserta join membatalkan timer dan
ruangan hidup selama sesi; alarm DO sesudahnya hanya menghapus ruangan
setelah **10 menit tanpa koneksi sama sekali** atau **6 jam tanpa
aktivitas**. Countdown di app tampil tiap ruangan kosong peserta. Host yang putus tidak menghapus ruangan selama
peserta lain masih ada.

## Deploy

Auth hanya lewat connector OAuth Muse — tidak ada token mentah di repo
atau script:

```bash
node scripts/deploy.mjs   # bundle esbuild -> multipart PUT script -> custom domain
npm test   # unit logic + tes join-deadline dua klien (expiry dipercepat)
node test/live.mjs        # tes live lengkap, log ke test-live.log
```

`wrangler.jsonc` mencerminkan binding yang ter-deploy (DO `ROOMS` →
`ListenRoom`, migration `new_sqlite_classes`, service binding
`UPDATE_SERVER` → `update-server`, custom domain
`euristic.xbibzsubdo.web.id`). Catatan: sertifikat custom domain baru
butuh beberapa menit `pending_validation` sebelum edge mau melayani
hostname-nya.

## Batasan & kuota (Workers Free)

Angka dari dokumentasi Cloudflare (pricing Durable Objects, dicek
2026-12-29; cek ulang sebelum mengandalkan untuk skala besar):

- Worker: 100 ribu request/hari.
- Durable Objects: 100 ribu request/hari (pesan WebSocket masuk dihitung
  dengan rasio 20:1, alarm dihitung 1 request), duration 13.000 GB-s/hari.
  Koneksi hibernation yang idle tidak menagih duration, jadi ruangan
  yang menunggu host reconnect murah. State 4/detik terus-menerus dari
  satu host = ±720 request DO/jam dari pesan WS saja.
- Storage SQLite DO: 5 juta row read/hari, 100 ribu row write/hari,
  5 GB total. `setAlarm()` = 1 row write. Desain ini hemat: state
  persist di-throttle maks 1×/2 detik, alarm hanya digeser bila berubah
  >60 detik, taste hanya ditulis saat peserta mengirim/menghapusnya,
  dan tiap ruangan menghapus storage-nya sendiri saat kedaluwarsa.
- Rate limit `POST /api/rooms` in-memory per isolate: isolate per-PoP dan
  bisa restart, jadi batas ±10/menit/IP bersifat kasar (peredam spam
  kasual), bukan kuota global yang keras.
- Satu ruangan = satu DO; 20 peserta maks. Tidak ada autentikasi user —
  siapa pun yang punya kode bisa gabung sebagai guest, dan yang punya
  `hostToken` adalah host. Perlakukan token seperti kata sandi ruangan.

## Feedback / tiket (2026-12-30)

- `POST /api/feedback` {type: feature|feedback|issue, title, body,
  contact?, appVersion, device} -> {id, token, ticketNo, status:"open"}.
  Token pengirim disimpan sebagai hash SHA-256.
- `GET /api/feedback/:id` + header `x-feedback-token` -> thread.
- `POST /api/feedback/:id/messages` (token sama) -> balasan pengguna,
  status kembali "open".
- Admin: halaman `/admin/feedback`, API `/api/admin/feedback`
  (header `x-admin-key` = secret `FEEDBACK_ADMIN_KEY`),
  `POST /api/admin/feedback/:id/reply` (status "replied"),
  `POST /api/admin/feedback/:id/status` {status: open|replied|closed}.
- App polling ringan 5 detik saat thread dibuka (realtime sinkron).

### Firebase (Firestore/FCM) — menunggu file user

Integrasi Firebase disiapkan tapi BELUM aktif: butuh
`google-services.json` dari project Firebase user (package
`com.app.euristic`, plus `com.app.euristic.debug` untuk preview)
ditaruh di `app/google-services.json`. Setelah file itu ada:
tambah plugin `com.google.gms.google-services` + Firebase BoM
(firestore, messaging), pindahkan transport tiket ke Firestore
collection `tickets` (dokumen per tiket + subcollection messages)
dan FCM untuk notifikasi balasan developer; server Euristic tetap
jadi fallback. Tanpa file itu build tidak boleh bergantung Firebase.
