# Audit + Optimasi Euristic v1.1.1 (2026-12-27)

Audit menyeluruh atas permintaan user ("testing secara mendalam, audit +
optimize"). Angka sebelum dari artefak v1.1.0; sesudah diukur dari run CI/KVM
v1.1.1 dan asset rilis (lihat laporan rilis). Yang belum diperbaiki ditulis
alasannya, bukan disembunyikan.

## Ukuran APK

- v1.1.0 arm64-v8a 42.118.824 B, universal 158.467.396 B. Di APK debug
  x86_64 (49 MiB), `libonnxruntime.so` = 42,89 MiB (86%), dex 3,36 MiB,
  libyuv 0,93 MiB, resources.arsc 0,68 MiB, 96 konfigurasi resource.
- **Diperbaiki:** `localeFilters = en, in, zh-rCN` — ~80 locale library
  (AppCompat/Material/CameraX) yang tidak pernah dipakai dibuang dari
  resources.arsc. App tetap tepat 3 bahasa.
- **Belum:** ONNX native di split 32-bit (armeabi-v7a/x86) padahal inferensi
  hanya 64-bit. Mengeluarkannya per-split butuh flavor per-ABI (mengubah
  seluruh pipeline rilis); trade-off-nya dicatat, bukan diam-diam membuang
  fitur. Universal tetap membawa 4 ABI sesuai permintaan; arm64 adalah
  unduhan yang dipakai user. ONNX on-demand seperti modelnya adalah opsi
  jangka panjang (perlu verifikasi tanda tangan .so).

## Baterai / polling

- **Diperbaiki:** loop crossfade tidur 2 dtk saat idle (sebelumnya bangun
  10×/dtk selamanya); tick UI 500 ms hanya saat playing, 5 dtk saat pause
  (sebelumnya 2 Hz permanen + tulis file antrean berkala).
- **Belum:** loop lirik lockscreen 1 dtk di service dan tick sleep-timer
  ganda (ViewModel + service). Perlu cache lirik terparse per lagu dan satu
  sleep timer di service; dijadwalkan, belum diklaim beres.

## Keamanan / privasi

- **Diperbaiki:** fixture KVM (`euristic://fixture/...`, extra
  `euristic_fixture`) hanya aktif di build debug; di release deep-link itu
  jatuh ke Beranda. Sebelumnya app lain bisa membuka layar fixture dan
  menulis nama/avatar palsu ke SecureStore.
- **Diperbaiki:** receiver widget diekspor hanya untuk `APPWIDGET_UPDATE`;
  aksi PLAY_PAUSE/NEXT/PREVIOUS/UPDATE pindah ke receiver non-exported
  (PendingIntent eksplisit), jadi app lain tidak bisa broadcast kontrol
  atau memalsukan judul widget.
- **Diperbaiki:** kamera QR di-unbind saat keluar layar (sebelumnya
  terikat lifecycle Activity: kamera + analyzer ZXing jalan terus).
- Sudah baik sebelumnya: cleartext mati, FileProvider non-exported,
  WebView login tanpa JS bridge, secret AES-GCM Keystore, tidak ikut backup.

## Integritas data

- **Diperbaiki:** backup/extraction rules kini mencakup Room
  (`databases/`) dan DataStore (`files/datastore/`) selain library JSON;
  sebelumnya restore perangkat baru kehilangan library + settings.
  Secrets/downloads/models tetap ter-exclude by omission.
- **Belum:** LibraryStore menulis ulang seluruh snapshot tiap mutasi tanpa
  transaksi. Fix benarnya DAO per-operasi + `@Transaction`; risiko regresi
  data lebih besar daripada manfaatnya untuk rilis patch ini, jadi
  didokumentasikan sebagai pekerjaan berikutnya dengan ukurannya (seed
  5.000 lagu, waktu/byte per recordPlay).

## Jaringan / playback

- Lihat `docs/PLAYBACK-AUDIT.md`. Tambahan optimasi: unduhan memakai
  user-agent persona stream (sebelumnya UA generik, risiko 403).
- **Belum:** prefetch stream/lirik/artwork lagu berikutnya, HTTP disk
  cache, batas cache audio/artwork dari Settings yang benar-benar
  diterapkan (sekarang default 1024 MB / 256 MB), probe 1 range. Semua
  terukur dampaknya (tap→bunyi, gap antar lagu) dan masuk antrean.

## UI / jank

- **Belum (terbesar):** Now Playing recompose tiap frame saat playing
  (posisi dibaca di level layar, scan lirik linear, LazyColumn lirik ikut
  recompose 60–120×/dtk) dan RootScreen collect playerState 2×/dtk dengan
  5 permukaan liquid-glass blur di atas layer full-screen. Fix-nya
  memisah flow posisi dari PlayerState dan membaca posisi hanya di leaf;
  ini refactor UI berisiko yang tidak dicampur ke rilis perbaikan playback.
  Diukur nanti dengan framestats sebelum/sesudah.

## Aksesibilitas / i18n

- Banner error stream kini spesifik dan berbahasa sesuai locale
  (id/en/zh); bug reset locale saat startup diperbaiki.
- Paritas string: 538 base vs 537 id/zh (selisih `app_name`), format
  specifier cocok. **Belum:** label kategori Licenses hardcoded Inggris,
  `LiquidGlassSwitch` tanpa aksi semantik TalkBack + target <48dp,
  contentDescription kosong tombol search navbar.

## Testing mendalam (KVM)

Ditambah ke matriks yang sudah ada: layar Diagnostik (attempt per client +
gate tidak ada URL/cookie/token), rotasi landscape, font_scale 1.3,
offline→online (airplane mode), process death + restore, back gesture,
monkey stress 300 event seeded. Gate logcat FATAL/ANR tetap FAIL.
CI/KVM tetap build debug cepat; R8/minify/shrink/crunch hanya di rilis.
