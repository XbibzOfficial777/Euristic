# Audit Kelengkapan Euristic

Diaudit 2026-12-27 malam (Asia/Jakarta) atas perintah user: "yang belum
diimplementasikan harap semuanya diimplementasikan secara nyata!"
Sumber: `TASK.md` (82 item `[x]`, 121 item `[ ]` — mayoritas yang terbuka
adalah parity visual + bukti KVM/HP, bukan fungsi kosong), `docs/SPEK-EURISTIC.md`,
`docs/LIBRARIES.md`, `docs/QA.md`, `docs/UI-PARITY.md`, dan kode di
`app/src/main` (88 file Kotlin) + 39 file unit test (~340 `@Test`).
Audit ini READ-ONLY: tidak ada kode diubah, tidak ada build lokal.
Repo sedang kotor oleh worker paralel (25 file berubah/baru saat audit):
Beranda kaya, halaman artis, menu konteks playlist, gestur konteks —
dicatat sebagai SEDANG DIKERJAKAN, bukan belum nyata.

Definisi:
- **SUDAH NYATA** = ada jalur kode produksi yang benar-benar berpengaruh,
  dengan bukti file/fungsi/test. "Nyata di kode" ≠ "terbukti di HP":
  banyak item TASK.md ditandai `[x]` dengan catatan "belum bukti KVM/HP",
  dan `docs/QA.md` masih 73 sel TBD. Itu dicatat terpisah di bawah.
- **BELUM NYATA** = placeholder, dummy, tombol mati/no-op, dead code,
  fitur setengah, atau aksi yang tidak berpengaruh — bisa dikerjakan sekarang.
- **BLOCKER JUJUR** = tidak bisa nyata tanpa pihak ketiga (server, token
  developer, izin OEM, dsb).

Ringkasan jumlah: **26 sudah nyata, 20 belum nyata, 9 blocker jujur,
4 area sedang dikerjakan worker paralel.**

---

## SUDAH NYATA (dengan bukti)

1. **Streaming YouTube Music + lokal/FLAC satu pustaka** — jalur client
   VISIONOS→IOS_PRODUCER→ANDROID_VR→WEB_REMIX→ANDROID_MUSIC→IOS→ANDROID di
   `data/InnerTube.kt`; terbukti bunyi di HP user (TASK.md H). Lokal via
   MediaStore+SAF termasuk FLAC (`data/LocalLibrary.kt:41,101`).
2. **Background playback + notifikasi/lockscreen** — foreground
   `MediaLibraryService`, audio focus, noisy, restore antrean process death
   (`playback/PlaybackService.kt:197,256,714`); aksi overflow
   repeat→shuffle→heart sinkron dua arah (`PlaybackService.kt:557-599`,
   unit test `MediaButtonPolicy` di `PlaybackLogicTest`).
3. **Bitrate nyata** — tier Hemat 64/Seimbang 128/Jernih 160/Hi-Fi 256 kbps
   streaming + tier unduhan terpisah, cap data-saver 96 kbps di metered,
   ganti tier saat lagu jalan tanpa reset posisi, badge dari format asli
   (`data/SettingsStore.kt` AudioQualityPref, `StreamQuality.pickIndex`,
   test `StreamResolveTest`, `AudioQualityPrefTest`, `DataSaverPolicyTest`).
4. **Autoplay rekomendasi** — radio RDAMVM lagu terakhir, prefetch, ranking
   sinyal sesi, tanda Rekomendasi+alasan, toggle, hormat repeat
   (`playback/Autoplay.kt`, test `AutoplayPolicyTest` 12 tes).
5. **Antrean lengkap** — shuffle/repeat, lagu tadi collapsible, estimasi jam
   mulai, edit multi+drag reorder+aksi massal, swipe suka/keluarkan+undo,
   konfirmasi kosongkan (`ui/NowPlaying.kt` queue, `ui/QueueHelpers.kt`).
6. **Sleep timer fade-out, crossfade, speed** — `CrossfadePolicy`
   (`playback/PlayerController.kt:193,1370`), speed persisten
   (`PlayerController.kt:622-631`), timer di panel output
   (`ui/OutputPanelSheet.kt`). Pitch ada di API controller tapi tanpa UI
   (lihat Belum Nyata #17).
7. **Video Now Playing nyata** — muxed stream + SurfaceView terpasang ke
   player, bukan toggle pura-pura (`ui/NowPlaying.kt:189-382`); mati default
   di metered.
8. **Lirik rantai penuh** — Unison/lrc.red/Better Lyrics/LyricsPlus
   (word-timed) → SimpMusic/LRCLib (line/plain), matching ketat, cache,
   timeout data-saver, label sumber jujur (`lyrics/LyricsProviders.kt:230-415`,
   test `LyricsParserTest`, `LyricsFixtureTest`, `TrackMatchTest`).
   Timing kata sintetis sudah dihapus; mode Per kata/Per kalimat nyata.
9. **Terjemahan lirik** — caption YouTube (manual>ASR) → `tlang=` → embedded
   TTML/dual-LRC → MyMemory, mode Asli/Terjemahan/Keduanya, 12 bahasa,
   cache+negatif (`lyrics/LyricsTranslation*.kt`, `data/Captions.kt`,
   test `LyricsTranslationTest` 15 tes). Batas kuota/caption di Blocker.
10. **Pengaturan lirik berpengaruh** — semua field `EuristicSettings`
    ter-referensi di luar SettingsStore (dicek satu-satu: 41 field, nol
    yatim), termasuk gaya/alignment/duet/font/spasi/follow/dim/dots/
    tap-seek/fullscreen/kata di sampul/lockscreen
    (`ui/LyricsSettingsScreen.kt`, `PlaybackService.kt:665`).
11. **Unduhan lengkap** — antrean konkurensi terbatas, batal per lagu+semua,
    jeda/lanjut Range-resume, coba lagi, %/ukuran/kecepatan, notifikasi
    progres bisa dibatalkan, Wi-Fi-only, hapus per lagu/semua
    (`data/Downloads.kt:127-330`, UI `ui/CacheScreen.kt:173-274`).
    Kecuali: unduh satu playlist sekaligus belum ada (#14).
12. **EQ in-app + AutoEq + EQ sistem** — band slider, 44 preset AutoEq
    terbundel (`assets/autoeq_presets.json`), bass/virtualizer/loudness
    fallback aman, profil per perangkat output, reset, persisten
    (`eq/EqualizerManager.kt:42-135,255-278`, `ui/EqualizerScreen.kt:53-86`);
    tombol sistem membuka `ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL`
    dengan session ID benar (`EqualizerManager.kt:153-158`).
13. **Android Auto** — `MediaLibraryService` browse root/children/search +
    voice search resolve online, descriptor automotive
    (`PlaybackService.kt:743-1135`, `res/xml/automotive_app_desc.xml`).
    Belum terbukti di head unit asli (Blocker/verifikasi).
14. **Widget** — AppWidget nyata: judul/artis/play-pause/next/prev via
    MediaController, state persisten (`widget/EuristicWidgetProvider.kt`).
    Widget lirik terpisah belum ada (#12).
15. **Dynamic Island in-app** — pill lirik melayang di dalam app, toggle
    nyata (`ui/Components.kt:2108`, `ui/RootScreen.kt:975,1235`).
    Bukan overlay di atas app lain (#12).
16. **Backup/restore pustaka** — ekspor/impor JSON via SAF: playlist,
    favorit, unduhan (metadata), riwayat, stats, streak
    (`data/LibraryStore.kt:660-685`, UI `ui/SettingsScreens.kt:311-333`).
    Pengaturan TIDAK ikut (#6).
17. **Impor 3 layanan + preview matching** — link publik YT/Spotify/Apple,
    matching judul/artis/durasi/ISRC (Guava+AutoValue), preview cocok/tidak,
    cari pengganti manual, duplikat dihitung, konfirmasi simpan
    (`data/PlaylistImport.kt`, `ui/AccountsImportScreen.kt`,
    test `PlaylistImportTest`, `ImportMatcherFixtureTest`).
    Batas paging di #4/#5.
18. **Login langsung + profil asli YT & Spotify** — WebView langsung halaman
    provider, profil terisolasi per layanan (WebKit multi-profile), deteksi
    sesi cookie, expiry dari cek live, nama+foto asli YT
    (`InnerTube.account()`) dan Spotify (`auth/SpotifyProfile.kt`),
    auto-sync playlist akun + badge sumber
    (`auth/LoginWebView.kt`, `data/AccountSync.kt`, test `AccountSyncTest`).
    Apple: login jalan, profil+sync tidak (#3, Blocker).
19. **QR scan + QR buat** — CameraX + libyuv (NV21→I420→ABGR) + ZXing,
    izin kamera ditangani, dipakai impor & Dengar Bersama & Titik Temu
    (`qr/QrScanner.kt:88-137`, `ui/QrScannerScreen.kt`, test `QrDecoderTest`).
    Deep link + share intent SEND/VIEW juga terdaftar di manifest.
20. **Poster/share ekspor** — editor multi-kartu 3D, 4 rasio, 8 toolbar
    (Latar/Susun/Kaca/Cahaya/Film/Teks/Stiker/Lagu), Acak/undo/pause,
    ekspor PNG/JPEG + video 720/1080p 24/30/60 + foto bergerak MP4,
    Status WhatsApp, fallback encoder ladder, error locale jelas
    (`ui/PosterEditorScreen.kt`, `ui/PosterShareSheet.kt`,
    `share/ShareRender.kt`, `share/ExportPolicy.kt`,
    test `ExportPolicyTest`, `ShareExportTest`, `PosterStateTest`).
    Pernah GAGAL di HP user; perbaikan kode ada, bukti HP belum (verifikasi).
21. **Streak api 7 level** — hari beruntun, level Obor→Api unggun, terpanjang,
    hari bermusik, token pemulihan (maks 3, jembatan 1 hari), toggle
    tampil/animasi (`shared/.../Streak.kt:12-101`, `ui/StreakFlame.kt`,
    test `StreakFlameTest`, `ListeningStatsTest`).
22. **Tebak Lagu** — snippet 1 detik dari pool nyata
    (favorit+riwayat+playlist+lokal), Koleksiku endless + Tantangan Harian
    5 ronde deterministik per tanggal, skor/streak persisten
    (`ui/GuessSongScreen.kt:81-330`). Pool kosong/kecil = tidak bisa main
    sampai user punya lagu (jujur, bukan dummy).
23. **Kilas Balik** — Bulan/Kuartal/Tahun/Semua dari riwayat lokal nyata:
    menit, lagu/artis/hari, story "Putar ceritanya", timeline Momen,
    Karakter, Paling Sering + bar, putar semua, bagikan kartu
    (`ui/RecapScreen.kt`, `data/ListeningStats.kt`).
    Genre Teratas belum genre asli (#7).
24. **Tanya Euristic + model kecil on-demand** — rule layer id/en/zh
    (20 intent: putar/jeda/next/suka/unduh/lirik/EQ/cache/pengaturan/
    statistik/volume/shuffle/repeat/sapaan/siapa/bantuan) selalu jalan;
    model intent statistik 9.414 byte diunduh opt-in dari repo sendiri,
    SHA-256 pinned, progres+ukuran tampil, bisa dihapus
    (`ask/AskIntent.kt`, `ui/AskScreen.kt:82-390`,
    `assets-host/euristic-intent-v1.eim`, test `AskEngineTest`).
    Bukan LLM; parafrase di luar dataset terbatas (#15).
25. **On-demand font/model/IPADIC** — 30 font OFL + Material Symbols
    (1 terbundel, sisanya unduh google/fonts, magic-check, cache-managed,
    `fonts/FontCatalog.kt`); MODNet q8/fp32 + Real-ESRGAN general/x4plus
    ONNX nyata untuk tingkatkan artwork (`artwork/ArtworkEnhancer.kt:44-193`);
    IPADIC 13,3 MB unduh Maven, .bin diekstrak, Kuromoji dibangun via
    refleksi resolver, .bin dikecualikan dari APK
    (`data/OnDemandAssets.kt`, `japanese/JapaneseLyrics.kt:40-90`,
    `app/build.gradle.kts:116`). Semua SHA-256 pinned kecuali font (#10).
26. **Cache/storage nyata** — ukuran per kategori (audio/artwork/lirik/
    unduhan/model/font/lainnya), total+sisa, batas audio+artwork ditegakkan
    LRU, hapus per kategori, unduhan konfirmasi terpisah
    (`data/CacheManager.kt:234-278`, `ui/CacheScreen.kt`,
    test `CacheLruTest`). Penegakan hanya saat layar Cache dibuka/diubah
    (#11). i18n: 919 string en, 918 id + 918 zh (selisih hanya `app_name`),
    7 plurals tiap bahasa, nyaris nol hardcoded.

Library mapping: hampir semua terpakai nyata dan diaudit CI
(`scripts/ci/dependency-audit.py`): Compose/Media3/Room3/DataStore,
CameraX+libyuv+ZXing, WebKit, protobuf+serialization (backup/streak),
shared KMP, atomicfu, anotasi compile-time, OkHttp+Okio, Coil, Guava,
Dagger+javax+jakarta (shared), Accompanist DrawablePainter
(`SettingsScreens.kt:1124`), Backdrop+Shapes, MaterialKolor+Colormath,
Poko, Kuromoji, ONNX, Lucide/Ionicons/Simple Icons. Pengecualian nyata
di #8/#9/#10.

---

## BELUM NYATA (terurut dampak — bisa dikerjakan sekarang)

1. **Dengar Bersama belum sinkron realtime** — yang ada payload manual:
   kode ruang + QR/link berisi lagu+posisi+timestamp, teman menerapkan
   manual; toggle "auto-sync 10s" hanya menyegarkan teks link lokal,
   tidak mengirim apa-apa ke siapa pun
   (`ui/ListenTogetherScreen.kt:41-96`). Usaha: transport LAN nyata
   (NSD/mDNS + socket, atau Nearby) untuk satu Wi-Fi = sedang-besar;
   internet realtime butuh server (Blocker #1). Minimal jujur: label UI
   jangan mengklaim sinkron otomatis.
2. **Titik Temu belum menemukan teman** — blend manual: kode EUR1./link
   berisi ≤500 ID lagu disukai, ditempel/QR, dihitung irisan+persen
   (`data/ListeningStats.kt:528-640`). Tidak ada discovery/pertukaran
   otomatis. Usaha: gabung transport LAN yang sama dengan #1 (kecil
   setelah #1 ada); tanpa itu tetap manual.
3. **Apple Music: profil + sync playlist akun tidak nyata** — login WebView
   jalan dan sesi terdeteksi, tapi verify Apple hanya cek cookie
   (`ui/AccountsImportScreen.kt:386-395`): tidak ada nama/foto profil,
   dan sync amp-api dicoba tanpa developer token sehingga hampir pasti
   401/403 → pesan jujur `apple_needs_developer_token`
   (`data/AccountSync.kt:440-460`). Usaha profil: scrape nama dari halaman
   akun web (rapuh, sedang); sync penuh = Blocker #2.
4. **Impor publik Spotify mentok 100 lagu, tanpa paging** — embed page
   publik, `MAX_SPOTIFY_EMBED_TRACKS=100`, tanpa ISRC/durasi album lengkap
   (`data/PlaylistImport.kt:243-277,454`). Playlist besar terpotong diam-
   diam (cap disebut di komentar, tidak di UI). Usaha: bila user connect
   Spotify, pakai jalur API akun (sudah ada di AccountSync) untuk link
   publik juga + tampilkan peringatan cap di preview (kecil-sedang).
5. **Impor publik Apple rapuh + tanpa durasi** — scrape JSON-LD/regex
   `name/artistName` dari HTML, durasi kosong sehingga matching lebih
   lemah (`data/PlaylistImport.kt:279-330`). Usaha: parse serialized state
   lebih dalam + ambil durasi bila tersedia (sedang, rapuh terhadap
   perubahan halaman Apple).
6. **Backup tidak mencakup pengaturan** — spek: "backup/restore
   playlist+pengaturan"; ekspor JSON hanya pustaka+riwayat+streak
   (`LibraryStore.exportJson`), `EuristicSettings` tidak ikut. Jalur
   protobuf (`exportProtoBytes`) dan serialization JSON ada tapi mati:
   tidak ada pemanggil UI. Usaha: tambahkan settings ke JSON backup +
   restore (kecil); putuskan satu format resmi, hapus/sambungkan dua
   jalur mati itu.
7. **Genre Teratas Kilas Balik bukan genre** — `Song` tidak punya metadata
   genre; `genreBySongId` tidak pernah diisi pemanggil mana pun, jadi kartu
   menampilkan campuran sumber (YouTube/Lokal/Unduhan) berlabel kategori
   (`data/ListeningStats.kt:42-43,395-427`, `ui/RecapScreen.kt:318`).
   Jujur secara label, tapi spek minta genre. Usaha: ambil genre dari
   metadata lokal (MediaStore/ID3) + kategori browse YT saat lagu diputar,
   simpan di stats (sedang).
8. **Concentus/Opus nganggur** — `audio/OpusFallback.kt` decoder lengkap
   tapi NOL pemanggil di seluruh app (grep: hanya definisinya).
   Library user-mandated jadi "terpakai" hanya di atas kertas. Usaha:
   sambungkan sebagai probe/validasi file .opus lokal di LocalLibrary
   atau info lagu (kecil), atau renderer ExoPlayer (besar).
9. **Material Symbols Rounded dobel + setengah mati** — terdaftar dua kali:
   `OnDemandAssets.materialSymbolsRounded` (nol pemanggil di luar definisi)
   dan entri FontCatalog. Sebagai font teks bisa dipilih/diunduh, tapi
   tidak pernah dipakai sebagai font ikon/glyph fallback seperti klaim
   LIBRARIES.md. Usaha: hapus duplikat OnDemandAssets, atau pakai glyph
   nyata di satu area UI (kecil).
10. **Font on-demand tanpa checksum** — klaim LIBRARIES.md "checksum-pinned"
    tidak berlaku untuk 30 font: `FontCatalog.download` hanya magic-check
    sfnt + batas ukuran longgar (`fonts/FontCatalog.kt:96-120`), URL
    mengikuti branch `main` google/fonts (tidak pinned). Usaha: pin commit
    + SHA-256 per font seperti aset lain (kecil, mekanis).
11. **Batas cache hanya ditegakkan saat layar Cache dibuka** —
    `enforceLimits` hanya dipanggil dari `CacheScreen.kt:75,318,340`;
    streaming lama bisa menembus batas tanpa user membuka Data.
    Usaha: panggil saat app start + sesudah unduhan/stream selesai
    (kecil). Terkait TASK K2: "batas cache dari Settings benar-benar
    bekerja" masih terbuka.
12. **Widget lirik + island overlay belum ada** — spek: "Dynamic Island pill
    lirik melayang + widget"; yang ada island di dalam app saja dan satu
    widget transport tanpa lirik. Tidak ada `SYSTEM_ALERT_WINDOW`/overlay
    di manifest/kode. Usaha: widget lirik RemoteViews (sedang); overlay
    island butuh izin khusus user (Blocker #6 untuk yang di atas app lain).
13. **Cast/Chromecast tidak ada** — ikon cast di Now Playing membuka panel
    output; "Ganti perangkat" melempar ke `MEDIA_OUTPUT_SETTINGS` sistem
    (`ui/OutputPanelSheet.kt:190-205`). Tidak ada MediaRouter cast session.
    Usaha: Cast SDK + receiver (besar) atau ganti ikon/label jadi output
    saja agar tidak mengklaim cast (kecil, jujur).
14. **Unduh playlist sekaligus belum ada** — unduhan per lagu lengkap,
    tapi tidak ada "unduh semua" di playlist/menu konteks playlist
    (grep `downloadAll/downloadPlaylist` kosong); hapus unduhan per
    playlist juga tidak. Usaha: antrekan semua lagu playlist ke
    DownloadManager + aksi hapus (kecil-sedang).
15. **Tanya Euristic terbatas dataset** — model 9,4 KB centroid n-gram:
    intent di luar 20 kelas + frasa dataset jatuh ke "tidak paham"/cari
    lagu. Tidak ada pemahaman bebas, tidak ada konteks percakapan.
    Nyata sebagai intent engine, bukan asisten AI umum; label UI jangan
    berlebihan. Usaha: perluas dataset+kelas (kecil, berulang) — LLM
    on-device = Blocker #7.
16. **Share lintas layanan = link pencarian, bukan lagu yang sama** —
    `ShareLinks.spotify/apple/deezer/tidal` membangun URL search
    judul+artis (`data/PlaylistImport.kt:423-440`), dan bahkan tidak
    diekspos di sheet Bagikan (hanya extractLink yang dipakai).
    Spek ala Kurl belum nyata. Usaha: tampilkan di sheet + resolve via
    API publik bila ada (sedang); exact-match tanpa API key terbatas.
17. **Pitch tanpa UI, visualizer tidak ada, pencari duplikat tidak ada,
    riwayat pencarian tidak ada** — spek menyebut speed/pitch, visualizer
    ringan NP, pencari duplikat, Cari+riwayat. `setPitch` ada di
    controller tanpa pemanggil UI; visualizer nol kode; duplikat hanya
    dihitung saat impor; tile Jelajahi = query kalengan
    ("mood"/"top charts"/dst, `ui/Screens.kt:464-497`) dan tidak ada
    search history. Usaha masing-masing kecil-sedang.
18. **Prefetch lirik lagu berikutnya mati** — `LyricsProviders.prefetch()`
    (`lyrics/LyricsProviders.kt:226`) nol pemanggil; spek C minta prefetch.
    Usaha: panggil dari PlayerController saat lagu berganti (kecil).
19. **Info lagu: views/deskripsi hampir selalu kosong** — field ada dan
    ditampilkan bila terisi (`ui/SongInfoSheet.kt:248-256`), tapi jalur
    search/stream tidak mengisinya dari InnerTube; user malah bisa
    mengedit manual. Usaha: isi dari respons player/browse saat tersedia
    (kecil-sedang).
20. **Smart playlist sangat tipis** — satu daftar otomatis
    "paling sering + terbaru" (`ui/RootScreen.kt:1148-1150`), bukan
    aturan smart playlist yang bisa dibuat user. Usaha: beberapa daftar
    otomatis bernama (sering/belum lama/baru ditambah) (kecil);
    rule-builder penuh (sedang-besar).

Catatan tombol mati: grep `onClick = {}` hanya menemukan header menu
non-aktif (label mode/bahasa terjemahan, `NowPlaying.kt:1191,1217`) dan
baris "Sekarang" di antrean (`NowPlaying.kt:1800`) — semuanya disengaja,
bukan tombol mati. Tidak ada TODO/FIXME/NotImplemented di kode produksi.
Dummy data hanya di fixture KVM berlabel (home-rich, artist, playlist
badges, import-preview) dan tidak menulis pustaka user.

---

## BLOCKER JUJUR (tidak bisa nyata tanpa pihak ketiga)

1. **Dengar Bersama realtime lewat internet** — butuh server relay/
   signaling (WebSocket/WebRTC) yang dioperasikan seseorang; tanpa itu
   hanya LAN (#1 Belum Nyata) atau payload manual. Jangan klaim realtime.
2. **Sync playlist akun Apple Music penuh** — amp-api mewajibkan MusicKit
   developer token (Apple Developer Program berbayar + kunci .p8);
   media-user-token saja ditolak 401/403. Tanpa token developer resmi,
   hanya impor link publik.
3. **Membaca login dari app Spotify/Apple terpisah** — sandbox Android;
   hanya login in-app yang sah. Sudah dinyatakan di spek.
4. **Konten premium/age-restricted/eksplisit YT + SABR** — butuh
   BotGuard/PO token dan/atau akun premium; jalur client sekarang
   (VISIONOS dst) bisa di-wall server kapan saja. TV_SAMSUNG + solver
   sig/n belum dikerjakan (TASK H).
5. **Terjemahan lirik selalu tersedia** — mayoritas official-audio YT
   Music tidak punya track caption; kuota anonim MyMemory ±5.000
   karakter/hari/IP. Rantai sudah maksimal tanpa API key berbayar.
6. **Island melayang di atas app lain + lockscreen persis referensi** —
   overlay butuh izin `SYSTEM_ALERT_WINDOW` dari user dan sering dibunuh
   OEM (HyperOS); jumlah/urutan tombol media lockscreen ditentukan
   SystemUI/OEM (maks 5 di A13+), bukan app.
7. **LLM on-device untuk Tanya** — model bahasa nyata (ratusan MB–GB,
   RAM besar) bertabrakan dengan syarat ringan/APK kecil/hemat baterai;
   intent model kecil adalah batas jujurnya.
8. **Android Auto terbukti** — browse/voice terimplementasi, tapi
   verifikasi butuh head unit/DHU dan distribusi resmi butuh persetujuan
   Google; KVM hanya bisa cek descriptor+browse tree.
9. **FLAC/lossless dari YouTube** — sumbernya memang lossy (opus/AAC);
   lossless hanya dari file lokal sah milik user. Badge kualitas harus
   tetap jujur soal ini.

---

## SEDANG DIKERJAKAN (worker paralel, jangan diduplikasi)

- **Beranda kaya** (`data/HomeFeed.kt`, `ui/HomeFeed.kt`,
  `data/HomeFeedFixture.kt`, test `HomeFeedTest`): seksi Selera/Kenalan
  baru/Racikan/Rilis/Cover/Stasiun/Album/Mirip dari riwayat+akun+InnerTube.
  Belum terbukti respons InnerTube asli + screenshot KVM 03e.
- **Halaman artis** (`ui/ArtistScreen.kt`, parser di `InnerTube.kt`,
  test `ArtistParserTest`): hero, Populer, diskografi, Mirip, radio.
  Bentuk renderer diasumsikan; belum terbukti jaringan asli. Halaman
  album khusus belum ada — tap album langsung memutar lagunya
  (`AppViewModel.kt:519`, `HomeFeed.kt:225`).
- **Menu konteks playlist** (`ui/PlaylistContextMenu.kt`,
  `data/PlaylistExport.kt` ekspor M3U8, test `PlaylistExportTest`):
  aksi antrean/similar/pin/ekspor. Belum bukti KVM/HP.
- **Gestur konteks** (`ui/ContextDrag.kt`, test `ContextDragTest`):
  drag menu konteks. Belum bukti frame/HP.

## Kesenjangan verifikasi (nyata di kode, belum terbukti)

Ini bukan fitur kosong, tapi klaim "selesai" belum boleh dibuat:
poster/video ekspor sesudah perbaikan, bitrate switch, autoplay,
aksi lockscreen, terjemahan lirik, auto-sync akun, locale, transisi,
liquid-stretch, rim navbar, splash, flame — semuanya `[x]` kode di
TASK.md dengan bukti KVM/HP masih terbuka; `docs/QA.md` 73 TBD;
gate user: preview screenshot berdampingan sebelum rilis berikutnya.
Parity visual semua layar (TASK A–F2) juga masih terbuka sebagai
pekerjaan tampilan/gerak, bukan fungsi.

## 10 belum-nyata teratas yang bisa dikerjakan sekarang

1. Dengar Bersama LAN (NSD+socket) — atau label jujur manual (#1)
2. Titik Temu lewat transport LAN yang sama (#2)
3. Backup mencakup pengaturan + matikan jalur backup mati (#6)
4. Impor Spotify >100 via jalur akun + peringatan cap (#4)
5. Genre asli untuk Kilas Balik (#7)
6. Sambungkan Concentus ke probe .opus lokal (#8)
7. Pin+checksum font on-demand, hapus duplikat Material Symbols (#9,#10)
8. Tegakkan batas cache di luar layar Cache (#11)
9. Unduh/hapus unduhan satu playlist (#14)
10. Prefetch lirik + pitch UI + riwayat pencarian (#17,#18)
