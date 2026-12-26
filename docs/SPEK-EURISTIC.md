# Spek Master Euristic

Dicatat 27 Desember 2026 (Asia/Jakarta) dari seluruh instruksi dan screenshot referensi pengguna. Dokumen ini sumber kebenaran implementasi. Setiap butir wajib diimplementasikan dan diuji, atau dilaporkan jujur sebagai batas/blocker. MAKE NO MISTAKES.

## Prinsip inti
- Euristic, package `com.app.euristic`, ikon merah-oranye-kuning dari pengguna, adaptive + monochrome icon, splash beranimasi, ikon notifikasi vector siluet putih.
- Kode original dari nol: Kotlin + Jetpack Compose Material 3 Expressive, Gradle/Kotlin terbaru. Metrolist, ArchiveTune, Auvalys, Vivi-music hanya referensi fitur/UX, bukan fork/copy/rebrand. Klien YouTube Music/InnerTube ditulis sendiri.
- Target lebih powerful dan lebih bagus dari Metrolist, hanya klaim fitur yang benar-benar terimplementasi dan teruji.
- Modern, hidup, beranimasi, bertransisi, tidak kaku, tidak AI slop, responsif, ringan, hemat data/internet, hemat baterai. Ikon gaya Cupertino konsisten.
- Semua library/model/font/ikon dari screenshot lisensi Auvalys wajib terpakai nyata, tidak ada yang nganggur. Yang berat (ONNX, MODNet, Real-ESRGAN, IPADIC, font ekstra) unduhan on-demand opt-in, masuk manajemen cache, bisa dihapus.
- README.md default Inggris + README.id.md + README.zh-CN.md. App i18n tepat 3 bahasa: Indonesia, Inggris, Chinese Simplified; pengaturan bahasa Ikuti sistem/Indonesia/English/中文; tanpa string UI hardcoded.
- Build/debug/test hanya di GitHub Actions. Rilis R8 full mode, minify, shrink resources, APK per-ABI (arm64-v8a, armeabi-v7a, x86_64, x86) + universal, SHA256SUMS, zero warning, audit mendalam, uji KVM semua fitur utama, debugging berulang sampai checklist kritis hijau.

## Pemutaran dan latar belakang
- YouTube Music, file lokal termasuk FLAC, unduhan offline dalam satu pustaka. FLAC/lossless hanya dari sumber sah yang pengguna berhak akses.
- Background playback tidak di-kill: foreground MediaLibrary/MediaSession service, notifikasi MediaStyle, audio focus, noisy/headset, restore setelah process death, prompt baterai tidak mengganggu.
- Antrean, shuffle, repeat, sleep timer fade-out, crossfade/gapless bila aman, speed/pitch, radio lagu serupa, smart playlist, backup/restore playlist+pengaturan, sortir/filter, pencari duplikat, widget, app shortcut.
- Hemat data: batas bitrate di jaringan metered, tanpa prefetch/artwork resolusi tinggi, Wi-Fi-only untuk unduhan, indikator kualitas stream.
- Android Auto: browse baru diputar/playlist/favorit/unduhan, voice search, artwork.
- Now Playing Audio/Video (video mati default di metered), badge kualitas, bar Setelah ini, like, cast/share/menu kaca, visualizer ringan, artwork blur/warna dominan, shared-element mini-player ke now playing.

## Lirik
- Otomatis, rantai: word-timed/karaoke (lrc.red, LyricsPlus, Better Lyrics API, Unison) lalu line-synced (LRCLib, SimpMusic) lalu plain, lalu state tidak ditemukan + retry/ganti provider manual.
- Matching ketat judul/artis/album/durasi, query sekuensial berhenti di hasil terbaik, cache, timeout, hemat data, tanpa secret tertanam.
- Pengaturan Lirik: gaya Baris/Chat, rata kiri/tengah/kanan, duet dua sisi, ukuran font, spasi Rapat/Sedang/Lega, ikuti baris, baris lain samar, titik saat jeda, ketuk baris seek, layar penuh tanpa status bar, kata di sampul, lirik layar kunci, bahasa lain (aksara + terjemahan, furigana/romaji Jepang via Kuromoji/IPADIC), preview hidup.
- Seleksi lirik multi-baris: hitung baris, Semua/Salin/Bagikan jadi kartu, pemilih font.
- Dynamic Island pill lirik melayang + widget; mode ambient OLED black.

## Impor dan berbagi
- Impor playlist YouTube Music, Spotify, Apple Music: link publik tanpa login, akun terhubung in-app untuk playlist pribadi, deteksi login/status/expiry, tampil akun+avatar di Asal musik.
- Masuk via tempel link, share intent, deep link, scan QR (CameraX+ZXing+libyuv).
- Paging playlist besar, progress, cancel, matching ala Redomi (judul/artis/durasi/ISRC), preview cocok/tidak cocok, duplikat dan lagu hilang ditangani, konfirmasi sebelum simpan.
- Batas jujur: tidak bisa membaca login dari app Spotify/Apple terpisah karena sandbox Android; tanpa secret tertanam, tanpa credential scraping.
- Share link lintas layanan ala Kurl; kartu lagu, video lagu, poster, tautan lagu.

## Antarmuka
- Navbar bawah liquid glass: bar kapsul melayang, lensa gelembung kaca lebih besar dari bar dengan refraksi/chromatic edge/magnifikasi, tab Beranda/Pustaka/Kamu, tombol Cari lingkaran kaca terpisah, drag/slide spring squash-stretch, snap, haptic, tap dan swipe konten sinkron, mini-player kaca di atasnya dengan progress tipis.
- Toggle switch liquid glass hijau untuk semua switch.
- Pengaturan: Pemutaran, Lirik, Tampilan, Dynamic Island dan widget, Performa, Umum, Data; Asal musik YouTube Music/Spotify/Apple Music; Info Euristic + versi; layar lisensi Pustaka/Ikon/Font/Model dan data.
- Tema gelap identitas merah-oranye-kuning + dynamic color opsional, Plus Jakarta Sans default + pemilih 30 font, reduce-motion dihormati, loading/empty/error beranimasi.

## Fitur referensi Auvalys (versi original Euristic)
- Streak api: hari beruntun, level Obor ke Api unggun, progress, terpanjang/hari bermusik/pemulihan, toggle tampil dan animasi.
- Panel output: volume besar, ganti perangkat, Dengar Bersama/ajak teman, timer tidur. Dengar Bersama dibangun semaksimal mungkin, batas server dilaporkan jujur.
- Menu konteks lagu kaca: Atur suara, Mode ambient, Ke Reff, Putar setelah ini, Selipkan ke antrean, Tambah di akhir, Putar lagu serupa, Masukkan ke playlist, Hapus unduhan, Ada di Lagu disukai/Pustaka, Bagikan, Buat poster.
- Antrean lengkap: sumber+mode, Acak/Ulangi, Kosongkan/Ubah, N lagu tadi collapsible, penanda Sekarang equalizer animasi, estimasi jam mulai, konfirmasi kosongkan (lagu sekarang tetap), mode pilih multi + drag reorder + aksi massal (Setelah ini/Nanti/Keluarkan/Lainnya, pilih semua/sudah diputar, ke playlist), swipe suka/batal suka dan keluarkan dengan undo.
- Editor Poster lagu: kanvas multi-kartu 3D kaca beranimasi bisa pause, rasio 9:16 Story/1:1/4:5/16:9, Acak, undo, bagikan, Simpan ekspor resolusi penuh, gaya siap (Acak/Konser/Kamar/Hujan/Kota/Senja/Galeri), susunan (Kisi/Rak/Menara/Utama/Lingkar/Korsel/Tumpuk/Tangga/Pita), ketuk kartu edit, toolbar Latar/Susun/Kaca/Cahaya/Film/Teks/Stiker/Lagu.
- Info lagu: artwork/judul/artis/album/durasi, statistik Kamu dan lagu ini (diputar, terakhir, disukai sejak, pustaka sejak), kualitas codec/bitrate/sample rate, unduhan+ukuran, views YouTube Music, salin tautan, deskripsi, ubah metadata lokal.
- Tab Kamu: profil/avatar/nama/handle, Bantuan+Pengaturan kaca, Titik Temu, Dengar Bersama, kartu hari ini (tanggal, streak, menit, terakhir diputar), Tebak Lagu 1 detik (Koleksiku + Tantangan Harian), Pekan ini grafik batang, Pola dengar (paling sering, jam dominan, histogram 24 jam).
- Kilas Balik: Bulan/Kuartal/Tahun/Semua, menit didengar, lagu/artis/hari ada musik, Putar ceritanya, timeline Momen (Pembuka/Temuan/Diulang/Larut Malam/Teman Setia), Genre Teratas, Karakter Kamu, Paling Sering Lagu/Artis dengan bar, putar semua, bagikan. Semua angka dari riwayat lokal nyata.

## Suara, cache, data
- Equalizer in-app: band slider, preset AutoEq, bass boost/virtualizer/loudness bila didukung dengan fallback aman, reset, tersimpan.
- Tombol Equalizer bawaan Android membuka panel sistem dengan audio session ID benar; bila tidak tersedia pesan jelas, tidak crash.
- Manajemen cache: ukuran nyata audio/artwork/lirik/unduhan/lainnya, total+sisa storage, batas bisa diatur, hapus per kategori dan semua cache, unduhan offline tidak terhapus tanpa konfirmasi terpisah, LRU otomatis, Wi-Fi-only/hemat data.
- Keamanan: permission minimal, exported component, cleartext, WebView login aman, backup rules, R8 keep rules, tanpa secret di repo/log, audit dependensi, ukuran APK, cold start.

## Pemetaan library (tidak boleh nganggur)
Compose/Media3/Room/DataStore/Lifecycle inti; CameraX+libyuv+ZXing scan QR; WebKit login in-app; Protocol Buffers DataStore Proto/backup; Compose Multiplatform modul shared KMP; Kotlin/coroutines/serialization/atomicfu; anotasi JetBrains/JSpecify/Checker/Error Prone/J2ObjC/AutoValue/JSR-305 cek compile-time; OkHttp+Okio jaringan/cache; Coil artwork; Guava matcher impor; Dagger+javax.inject+Jakarta DI; Accompanist Drawable Painter ikon; Backdrop+Shapes liquid glass; Concentus decoder Opus; MaterialKolor+Material Color Utilities+Colormath tema dari artwork; Poko model; Kuromoji+IPADIC lirik Jepang; ONNX+MODNet+Real-ESRGAN tingkatkan artwork opt-in; AutoEq preset EQ; Material Icons/Symbols, Lucide, Ionicons area UI masing-masing; Simple Icons logo brand; 30 font pemilih UI/lirik/poster.

## Verifikasi sebelum rilis
- CI: unit test, lint, assemble splits, grep warning Kotlin/Gradle/R8/lint/Actions, fail bila ada warning kode Euristic.
- KVM x86_64: cold start/splash, tab+navbar drag, cari kosong/error/offline, putar lokal/FLAC/stream, antrean/shuffle/repeat, background/notifikasi/layar kunci, audio focus, lirik word/line/plain/hilang, impor 3 layanan valid/invalid/privat/besar/duplikat, login kedaluwarsa, cache penuh, hemat data, EQ+EQ sistem, Android Auto descriptor/browse, rotasi, font besar, dark/light/dynamic, reduce motion, back gesture, deep link/share, process death, upgrade install, tiap ABI, APK release R8, logcat crash/ANR/jank, screenshot tiap layar di id-ID/en-US/zh-CN.
- Rilis hanya bila CI+KVM hijau, siap production, tanpa bug kritis yang diketahui. Verifikasi package, label, ABI/native lib, signature, ukuran tiap APK.
- Signing key Euristic sendiri, skema tanda tangan APK v2 + v3 + v4 semuanya aktif (enableV2Signing, enableV3Signing, enableV4Signing). Verifikasi tiap APK dengan apksigner verify --verbose dan pastikan v2/v3/v4 terverifikasi; sertakan file .idsig pendamping v4 di GitHub Release bersama APK dan SHA256SUMS. Keystore dibackup privat di ~/.local/share/muse-private/euristic/ (izin ketat, kredensial tidak pernah dicetak), secret dipasang di GitHub Actions. Laporan akhir Bahasa Indonesia: tautan repo/rilis, versi, asset+SHA256, run ID, jumlah test, status warning, screenshot KVM, fitur teruji vs batas manual, pemetaan library+ukuran on-demand, rantai lirik, batas login/Dengar Bersama/Android Auto, risiko tersisa. Tanpa mengarang hasil.
