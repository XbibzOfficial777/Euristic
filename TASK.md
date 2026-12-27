# TASK — Revisi & Improve Euristic

Dicatat 2026-12-27 atas perintah user: "semua buatkan di task md, apa yang perlu direvisi dan apa yang perlu di improve, itu catat semuanya, biar lu ga lupa."
Sumber: verdict HP user (Redmi Note 13) v1.0.0–v1.1.1, video referensi Auvalys 2m15s, video referensi lirik+editor 62,7s, screenshot-screenshot user, APK Auvalys 5.0.5 (referensi spesifikasi saja).
Aturan tetap: kode original dari nol (Metrolist/Auvalys/Vivi hanya referensi), branding Euristic, build/test hanya GitHub Actions, test = debug cepat (minify/R8/shrink/kompresi OFF), rilis = semua ON per-ABI+universal signing v2+v3+v4+.idsig, zero warning, jangan sentuh login gh XbibzOfficial777.
Gate baru: TIDAK rilis sebelum paket screenshot berdampingan (referensi | Euristic) layar utama dikirim ke user sebagai preview dan user bilang lanjut.

Status saat dicatat: v1.1.1 rilis, stream TERBUKTI bunyi di HP user (jalur VISIONOS). UI dinilai user jelek + kaku secara keseluruhan. Target berikutnya v1.1.2 = parity visual + gerak.

## A. Navbar + mini-player (verdict: "navbar nya kok jelek banget")
- [ ] Bar kaca tebal translusen (Backdrop liquid glass beneran: blur+refraksi konten belakang), bukan pill flat outline tipis.
- [ ] Lensa oval MENONJOL di atas/bawah bar, tepi refraksi kromatik tebal, specular highlight, magnifikasi ikon+label di bawah lensa.
- [ ] Proporsi diukur dari frame referensi (tinggi bar, lensa+tonjolan, ikon, label, margin, lingkaran cari, gap mini-player), ditulis di docs/UI-PARITY.md.
- [ ] Ikon OUTLINE Cupertino: home, not musik, orang, cari. Bukan filled chunky.
- [ ] Label tab bahasa Indonesia: Beranda/Pustaka/Kamu (sekarang bocor Home/Library/You). en/zh setara.
- [ ] Drag lensa 1:1 ikut jari + squash/stretch spring, snap, haptic, tap pindah, crossfade konten 200–300ms setelah snap.
- [ ] Lensa diam tidak menutupi tab tetangga/tombol cari.
- [ ] Mini-player kapsul kaca rapat di atas navbar: artwork bulat kecil, judul/artis, heart merah, play, next, progress TIPIS (bukan oranye tebal).
- [ ] 60fps di Redmi Note 13, fallback reduce-motion/perangkat lemah, tidak drain baterai idle.
- [ ] Screenshot sebelum (crop HP user 16:54) / sesudah berdampingan referensi.

## B. Toggle switch (verdict: "button toggle nya kok gini sih?" + HP 18:23 toggle Dynamic Island thumb lingkaran hijau pucat raksasa, beda dari toggle lain, judul dobel eyebrow)
- [x] Audit semua switch (2026-12-27): 21 ToggleRow + 7 SettingsSwitchRow + streak sheet 2 + dialog baterai 1 semuanya sudah LiquidGlassSwitch; SATU penyimpang = Switch Material bawaan di editor bagikan lirik (toggle Volume, LyricsSelectionScreen) → diganti LiquidGlassSwitch, import Material Switch dibuang. Tidak ada Checkbox/SegmentedButton; RadioButton editor = pilihan gaya (bukan toggle) tetap.
- [x] Akar masalah thumb raksasa: thumb lama 38×36dp nyaris lingkaran + alpha putih 0,82 di atas track hijau = lingkaran hijau pucat. Ditulis ulang di Components.kt LiquidGlassSwitch: track 54×30 ON hijau terang #34C759/OFF abu #3A3A3C (warna lerp mengikuti posisi), thumb kapsul kaca 42×34 (jelas lebih lebar dari tinggi) MENONJOL 3dp keluar ujung track + 2dp atas/bawah, alpha kaca rendah 0,34→0,10→0,22 supaya warna track tembus, rim refraksi putih 0,55 + specular highlight + shadow.
- [x] Drag + tap, spring settle ~300ms (damping 0,72/stiffness 420) + squash tekan/drag, haptic SegmentTick/Confirm, hormati reduce-motion, mirror RTL.
- [x] Target sentuh 66×48dp (sebelumnya 62×40); TalkBack Role.Switch + toggleableState On/Off + aksi onClick semantik + disabled (sebelumnya cuma stateDescription "on"/"off" Inggris hardcoded, tidak bisa diaktifkan TalkBack).
- [x] Judul dobel eyebrow: header section sudah menampilkan judul, eyebrow SettingsSectionTitle di bawahnya mengulang string sama → dibuang di 7 sub-layar (Pemutaran/Lirik/Tampilan/Dynamic Island dan widget/Performa/Umum/Diagnostik); Data dipertahankan (header "Data" vs eyebrow "Data & cache" beda). Layar Inggris = ranah worker locale (AppLocale), bukan toggle.
- [ ] Screenshot sebelum/sesudah (streak sheet + pengaturan + Dynamic Island) di KVM, verdict HP user.

## C. Lirik (verdict: "lyric nya kok kaku banget, jelek bgt" + video referensi lirik)
- [ ] Background tint artwork SANGAT GELAP + gradient; lirik terbaca di artwork terang/merah (kasus Bleachers). Bukan artwork blur terang full.
- [ ] Rata KIRI, font besar bold, margin sesuai referensi; baris aktif putih, tetangga abu+blur bertingkat menurut jarak.
- [ ] Auto-scroll spring halus + crossfade/blur antar baris (bukan lompat). Garis vertikal tipis di kiri.
- [ ] Word-timed: fill karaoke menyapu per kata mengikuti timing + kata aktif sedikit membesar. Bukan ganti warna oranye kasar.
- [ ] Sumber lirik OTOMATIS penuh: word-timed → line-synced → plain, cocok judul/artis/durasi, cache per lagu, prefetch lagu berikutnya, provider gagal lanjut sendiri tanpa aksi user.
- [ ] Label sumber kecil saja ("LrcLib · per kata"); tombol Change source mencolok dibuang (opsi lanjutan di menu/Aa bila perlu).
- [ ] Bahasa: Lirik/Ganti sumber/Sumber/Setelah ini (sekarang bocor Lyrics/Change source/Source/Up next). en/zh setara.
- [ ] Transport persis referensi: ikon lirik lingkaran putih aktif, prev, pause besar, next, Aa; badge kualitas tengah; bar Setelah ini + shuffle + repeat putih aktif. Buang baris timer/1x/EQ/download.
- [ ] Tap baris = seek; scroll manual tidak dilawan (pill baris aktif untuk kembali); dots instrumental.
- [ ] Semua setting lirik berpengaruh nyata: gaya baris/chat, alignment, duet, ukuran font, spasi, follow, dim, dots, fullscreen, kata di sampul, lockscreen, furigana/romaji, preview langsung.
- [ ] Pilih multi-baris: kartu abu per baris terpilih, pill "× N baris | Semua | Salin | Bagikan".
- [ ] Sheet Kirim lirik kaca: Buat gambar / Buat video / Kirim sebagai teks + Batal terpisah.
- [ ] Editor bagikan lirik berfungsi nyata: Batal | Kembalikan | Kirim; gaya Sorot/Kutipan/Selotip/Pemutar; toolbar Tampilan/Bentuk/Teks/Warna/Baris (+Potongan, toggle Volume di mode video); rasio Status 9:16/Postingan 4:5/Kotak 1:1/Mendatar 16:9; latar Kabut/Sampul/Bening/Warna; Baris disorot + Isi kata; pratinjau video lirik bergerak; watermark Euristic; ekspor gambar/video beneran.
- [ ] Buat video MASIH GAGAL di HP user (verdict 2026-12-27 17:12 "pas buat video nya juga masih gabisa"): diagnosis pipeline ekspor video (MediaCodec/MediaMuxer, audio potongan lagu, frame lirik bergerak, izin/galeri), error harus tampil jelas berbahasa locale bukan diam/gagal senyap, KVM bukti file video hasil ekspor ada + bisa diputar (durasi/resolusi/audio), uji rasio + toggle volume.
- [ ] KVM fixture word/line/plain, screenshot beberapa posisi waktu + 3 frame transisi, berdampingan frame video lirik.
- [ ] Baris lirik berjalan di bawah judul Now Playing (verdict 16:58: "lyric nya yang ada dibawah kok ga jalan"): harus hidup mengikuti lagu — ganti baris dengan transisi halus, fill karaoke per kata bila word-timed, bukan teks merah statis. Jangan dobel dengan pill island di tengah layar; island lirik posisinya di atas sesuai referensi, bukan melayang di tengah artwork.
- [ ] Background Now Playing: artwork full-bleed crop benar + gradient gelap bawah (referensi t075), bukan blur merah raksasa memenuhi layar.

## D. Menu konteks (verdict: "nah ini kok jelek gini?")
- [ ] Panel KACA melayang di kanan, background artwork blur terlihat. Bukan sheet hitam flat full-screen.
- [ ] Header lagu/artis/album + chevron; Atur suara/Mode ambient/Ke Reff; tiga mini-action sejajar (Putar setelah ini/Selipkan ke antrean/Tambah di akhir); Putar lagu serupa/Masukkan ke playlist/Unduh+subtitle; eyebrow Ada di (Lagu disukai, ✓ Pustaka); Bagikan/Buat poster; ikon di KANAN baris.
- [ ] Bahasa Indonesia tuntas (sekarang Inggris semua). en/zh setara.
- [ ] Animasi fade+scale 100–200ms dari titik menu.
- [ ] Menu artis/playlist sekeluarga sama; buru pola "daftar flat bahasa Inggris" di SEMUA sheet/menu/dialog.

## E. Parity visual semua layar (verdict: "app nya juga jelek", "padahal udh gw kasih referensi nya")
Proses wajib tiap layar: gambar berdampingan frame referensi | screenshot KVM skala sama → daftar selisih → perbaiki → iterasi. Tidak ada klaim parity tanpa gambar itu. Tabel di docs/UI-PARITY.md.
- [ ] Beranda (tanggal, Acak, streak, Selera kamu, dst)
- [ ] Pustaka (search pill, Disematkan, grup, Yang kamu simpan)
- [ ] Cari (Jelajahi 2×2 warna, Tanya Euristic, riwayat)
- [ ] Kamu (profil, Titik Temu/Dengar Bersama, hari ini, Tebak Lagu, Pekan ini, Kilas Balik, Pola dengar)
- [ ] Streak sheet (Obor→Api unggun, statistik, toggle kaca)
- [ ] Tanya Euristic (on-device, aksi nyata). Verdict 17:06: layar Inggris semua (Ask Euristic/Hi! What can I help with?/chip/input), island menutupi judul, intent salah ("kamu siapa" malah "Searching and playing: kamu siapa" — harusnya WHO_ARE_YOU), input menimpa mini-player. Bahasa id/en/zh, intent sapaan/siapa/bantuan/statistik tidak boleh jadi perintah putar lagu, island tidak menutupi judul, layout input di atas mini-player rapi seperti referensi t042 ("Selamat pagi, <nama> / Ada yang bisa aku bantu?", chip Lagu apa ini?/Suka lagu ini/Lagu teratas bulan ini, input "Tanya atau suruh sesuatu").
- [ ] Pengaturan (grup rapi, Akun Euristic, Asal musik) + semua sub-layar (Pemutaran, Lirik, Tampilan, Island/widget, Performa, Umum, Data/cache, Diagnostik, Info/lisensi)
- [ ] Playlist (header kolase, Putar/Acak, segmented, statistik Hangat/dingin/lama, daftar lagu)
- [ ] Now Playing (full-bleed, Audio/Video, badge, Setelah ini) + output panel + ambient + antrean + info lagu + poster editor. Verdict poster 17:11: judul "Poster editor" TERLALU TINGGI menimpa status bar/jam (inset atas salah di semua layar editor/fullscreen — audit safe-area), bahasa Inggris (Poster editor/Pause/Aspect ratio), kanvas oranye kosong satu kartu (referensi: multi-kartu kaca 3D melayang, gaya/layout/toolbar Latar/Susun/Kaca/Cahaya/Film/Teks/Stiker/Lagu terlihat, rasio, Acak/undo/bagikan/Simpan).
- [ ] Antrean (Acak/Ulangi, lagu tadi, estimasi jam mulai, edit mode, swipe, dialog kosongkan kaca). Verdict preview 2026-12-27 18:00 "nah ini jelek": subtitle melilit dobel "Lagu kamu · / Lagu kamu", Kosongkan merah sejajar judul, ikon EQ ekstra, kartu Sekarang border dobel + titik oranye, ruang kosong besar, sheet datar tanpa tint artwork. Samakan frame t079: sheet tint artwork, subtitle sumber·mode satu baris, Kosongkan/Ubah, Acak/Ulangi aktif putih, lagu tadi, Sekarang + estimasi jam mulai; fixture antrean terisi beberapa lagu.
- [ ] Panel output sesuai referensi screenshot user 2026-12-27 17:14 (Auvalys): sheet kaca gelap, tile volume BESAR di kiri (isi putih dari bawah mengikuti level, ikon speaker), kartu "Speaker ponsel / Ganti perangkat", kartu "Dengar Bersama / Ajak teman", kartu lebar "Timer tidur / Mati" di bawah; header Now Playing "Lagu sekarang / <sumber>" + pill kaca output/bagikan/.... Catatan user: indikator biru melayang di screenshot itu UI volume sistem karena user menekan tombol volume sebelum screenshot — TIDAK usah dibuat/dihitung. Semua berfungsi nyata (volume sistem, ganti perangkat output, timer tidur fade-out).
- [ ] Asal musik: logo provider asli, connect = foto profil asli + nama + chevron, belum = pill putih Sambungkan, tap langsung login Google/Spotify/Apple.
- [ ] Komponen kaca konsisten: toggle, chip, sheet, dialog, menu, island (tidak menutupi judul), mini-player, navbar.
- [ ] Ikon outline Cupertino konsisten seluruh app; tipografi/radius/spacing/token warna #0d1114 + kartu #171b1e–#1c2023 + tint artwork.
- [ ] Audit i18n total: tidak ada teks Inggris bocor di locale id; id/en/zh lengkap, plurals/format benar, screenshot KVM 3 bahasa.
- Verdict HP user 2026-12-27 18:22: UI Inggris semua di locale Indonesia. Diagnosis: follow-system membaca `Locale.getDefault()` yang sudah tercemar per-app locale Inggris lama (self-perpetuating), EuristicApp melewati setting blank, MainActivity menerapkan sekali dari nilai awal DataStore (blank) lalu tidak pernah lagi, dan MainActivity ComponentActivity bukan AppCompatActivity.
- [x] Perbaikan locale (kode, belum bukti KVM/HP): `util/AppLocale` — bahasa sistem dari `Resources.getSystem().configuration.locales`, blank = ikuti sistem beneran + stale per-app locale ditimpa, pilihan manual id/en/zh tetap menang, `attachBaseContext` wrap resources, recreate bila efektif berubah, apply menunggu DataStore termuat. Unit test AppLocaleTest (keputusan murni).
- [ ] Bukti KVM locale: install dengan per-app locale Inggris basi + sistem id + setting blank → UI Indonesia; manual en/zh tetap; screenshot 3 bahasa.

## F. Gerak / anti-kaku (verdict: "app nya masih kaku banget")
Timing acuan terukur video: tab 200–300ms, mini-player expand 200–300ms, playlist slide 200–300ms, menu kaca 100–200ms, ambient ~500ms, toggle 250–350ms, count-up Kamu ~500ms.
- [ ] Semua transisi layar spring physics (bukan tween linear), shared-element mini-player→Now Playing, header collapse saat scroll.
- [ ] Press feedback kartu/baris/tombol/chip + haptic snap/toggle/long-press.
- [ ] List item masuk/keluar/reorder, swipe antrean berfisika, fling natural.
- [ ] Navbar drag, toggle, lirik, island, flame streak, chart count-up hidup tapi hemat baterai; hormati reduce-motion/animator scale.
- [ ] Tidak ada lompatan layout; animasi tidak memblokir sentuhan; jank check KVM.
- [ ] Bukti screenshot berurutan transisi utama + daftar timing vs video.
- [ ] Video referensi gerak user 2026-12-27 17:17 (analisis: hidden_files/video-ref3/ANALISIS-GERAK.md): drag lensa navbar magnifikasi, tombol + morph, Cari+keyboard, Now Playing crossfade artwork antar lagu + warna background mengikuti, double-tap seek "+5 detik", like burst partikel, play/pause morph, pill Audio/Video berikon, transport lirik/prev/play/next/slider. Banner notifikasi putih di video itu notifikasi HP user, abaikan.

## G. Playlist impor bertanda sumber (permintaan 2026-12-27 16:49)
- [ ] Playlist YouTube Music/Spotify/Apple Music masuk daftar playlist Euristic di Pustaka sejajar lokal.
- [ ] Badge logo provider + label sumber di kartu/baris + header detail; lokal tanpa badge provider.
- [ ] Database simpan source + sourcePlaylistId + lastSynced (migrasi Room aman); impor ulang memperbarui, tidak duplikat.
- [ ] KVM fixture 3 impor + 1 lokal screenshot badge; unit test mapping+dedupe; label id/en/zh.
- Verdict HP user 2026-12-27 18:22: YouTube Music TERHUBUNG (nama+foto profil tampil) tapi Favorit 0 lagu, playlist akun tidak diambil otomatis; Spotify/Apple belum connect; UI Inggris semua di locale Indonesia (lihat E).
- [x] AUTO-SYNC playlist akun (kode, belum bukti KVM/HP): setelah connect + app start bila terhubung + berkala cek tiap jam dengan gerbang basi >6 jam + tombol Sinkronkan sekarang di Asal musik & Pustaka. YouTube: `InnerTube.libraryPlaylists()` (sebelumnya nol pemanggil) → `playlistSongs(id)` per playlist → `LibraryStore.upsertImportedPlaylist(name,songs,"YOUTUBE",sourcePlaylistId)` badge Pustaka; liked LM/VLLM → playlist Favorit badge YT + merge ke Favorit (tidak menghapus favorit lokal). Spotify: token sesi sp_dc → `/v1/me/playlists` + tracks + `/v1/me/tracks` (liked), matching matcher impor existing. Apple: token media-user-token dicoba ke amp-api; tanpa token developer MusicKit jujur tampil alasan + saran impor link. Error sync tampil id/en/zh + Coba lagi; Pustaka kosong menjelaskan + tombol sync/impor. Fixture `euristic://fixture/playlist-badges` kini juga seed state sync terhubung/tersinkron (debug-only). Unit test: AccountSyncTest (trigger basi, mapping id YT, merge favorit, parse Spotify/Apple, kode error).
- [ ] Bukti KVM auto-sync: fixture playlist-badges screenshot kartu sync Pustaka + badge; akun asli YT/Spotify sync di HP user (Favorit terisi, playlist akun tampil) = ground truth berikutnya.

## H. Playback (sudah bunyi di HP user — jangan regresi)
- [ ] Jalur client VISIONOS → IOS_PRODUCER → ANDROID_VR → WEB_REMIX auth → ANDROID_MUSIC → IOS → ANDROID + visitor koheren + rotasi sekali saat bot-wall tetap.
- [ ] Lokal + streaming PLAYING, durasi terisi, background tidak di-kill, notifikasi MediaStyle ikon vektor, audio focus/noisy, restore process death.
- [ ] Error spesifik berbahasa locale + banner + Coba lagi; Diagnostik per-client tanpa secret tetap.
- [ ] Fase berikutnya bila perlu: TV_SAMSUNG + solver sig/n ter-cache (kids), BotGuard WebView + WEB_REMIX SABR (premium/age-restricted/eksplisit).
- [ ] Data saver: cap bitrate metered, artwork, Wi-Fi-only download; kualitas badge dari stream asli.

## I. Fitur yang harus tetap utuh (jangan hilang saat redesign)
- [ ] Semua library/model/font/ikon Auvalys terpakai nyata, tidak ada nganggur; berat on-demand + cache-managed (ONNX, MODNet, Real-ESRGAN, IPADIC, 30 font).
- [ ] Impor playlist 3 layanan (link publik + akun connect + QR + share intent), matching, preview sebelum simpan.
- [ ] Login langsung halaman provider + deteksi sesi + foto profil asli.
- [ ] Equalizer in-app + AutoEq + tombol equalizer bawaan Android.
- [ ] Cache management ukuran nyata per kategori + batas + hapus per kategori.
- [ ] Unduhan lengkap (permintaan 2026-12-27 17:13): ada tombol BATAL unduhan (per lagu + semua), jeda/lanjut/coba lagi, progres % + ukuran + kecepatan, antrean unduhan, notifikasi progres yang bisa dibatalkan, Wi-Fi saja opsional, hapus unduhan per lagu/playlist/semua dengan konfirmasi, lagu terunduh bertanda dan bisa diputar offline.
- [ ] Manajemen memori/storage: layar Data menampilkan ukuran nyata unduhan, cache stream, artwork, lirik, model AI/font on-demand, cache lain, total + sisa storage HP; batas cache bisa diatur dan benar-benar ditegakkan (LRU), bersihkan per kategori + semua cache, unduhan tidak ikut terhapus tanpa konfirmasi terpisah, peringatan storage hampir penuh.
- [ ] Android Auto, widget, Dynamic Island, lockscreen lirik, Dengar Bersama/Titik Temu (batas server jujur), Tebak Lagu, Kilas Balik, streak, poster editor, share kartu/video/poster/link, backup/restore, Tanya Euristic aksi nyata.
- [ ] README en default + id + zh-CN, logo di atas, cross-link.

## J. Model AI kecil + optimasi UI/UX (permintaan 2026-12-27 17:08: "unduh model ai yang kecil aja, dan pastikan optimasi ui ux nya, ini ui ux nya masih berat")
- [ ] Tanya Euristic pakai model AI KECIL yang diunduh on-demand (bukan model besar dibundel): target sekelas intent model beberapa MB, unduh sekali saat pertama dipakai/dari Pengaturan, tampil ukuran + progres, tersimpan di cache management dan bisa dihapus, jalan offline setelah unduh, fallback rule-based ringan sebelum model ada. Intent Indonesia akurat (halo/kamu siapa/lagu apa ini/putar lagu/statistik/dll), tidak memblokir UI, inferensi di background thread.
- [ ] Model berat lain (MODNet/Real-ESRGAN/IPADIC/font) tetap on-demand kecil-kecil, tidak membebani APK/startup.
- [ ] Optimasi UI/UX berat: ukur jank/frame time scroll+tab+now playing+lirik di KVM, kurangi permukaan liquid-glass/blur yang dirender bersamaan, cache backdrop, hindari recompose per frame (posisi lagu/lirik pakai flow terpisah), artwork ukuran tepat + cache, list lazy dengan key stabil, animasi hemat GPU.
- [ ] Startup dingin + ukuran APK + memori: angka sebelum/sesudah.
- [ ] Rasa ringan: respons sentuh instan, tidak ada freeze saat buka layar/putar lagu/buka lirik.

## K2. Audit + optimasi lanjutan (dari docs/AUDIT-OPTIMASI.md, belum dikerjakan)
- [ ] ONNX native split 32-bit (flavor per-ABI) — evaluasi ukuran APK.
- [ ] Recompose Now Playing tiap frame + 5 permukaan liquid-glass (refactor flow posisi).
- [ ] LibraryStore transaksi (bukan tulis-ulang snapshot).
- [ ] Prefetch lagu berikutnya; batas cache dari Settings benar-benar bekerja.
- [ ] TalkBack switch + aksesibilitas (contentDescription, target sentuh, font besar).
- [ ] Startup dingin, memori, baterai, jaringan: angka sebelum/sesudah tiap perubahan.

## K3. Audit mendalam + pematangan (perintah user 2026-12-27 18:00: "lanjut audit lagi, dan matangkan app nya!!")
- [ ] Fungsional satu-satu: playback lokal/stream/background, antrean, lirik otomatis, impor 3 layanan, login+profil, unduhan cancel, cache/storage, EQ+sistem, poster, share gambar/video, Tanya model kecil, streak/Kamu/Kilas Balik/Tebak Lagu, Android Auto, widget/island, backup/restore — rusak/setengah jadi diperbaiki atau dicatat jujur.
- [ ] Edge case: offline, jaringan putus tengah stream/impor, login kedaluwarsa, storage penuh, izin ditolak, file korup, playlist kosong/raksasa, rotasi, font besar, process death, upgrade install.
- [ ] Kode: dead code, duplikasi, error senyap, race, bocor memori/listener, recompose berat, APK/startup/baterai/data.
- [ ] Keamanan: exported component, WebView login, backup rules, secret log/repo, izin minimal.
- [ ] i18n id/en/zh tuntas + aksesibilitas dasar.
- [ ] Tiap temuan: perbaiki + regression test + bukti KVM; dokumen audit diperbarui dengan angka.

## K. Testing mendalam + rilis
- [ ] KVM matriks penuh: 3 bahasa, light/dark, rotasi, font besar, process death, offline→online, cache penuh, izin ditolak, back gesture, deep link/share, monkey stress, logcat FATAL/ANR = FAIL.
- [ ] Unit test regresi tiap bug verdict user.
- [ ] Zero warning (perbaiki, jangan suppress/skip).
- [ ] Preview screenshot berdampingan ke user SEBELUM rilis; rilis hanya setelah user bilang lanjut.
- [ ] Rilis per-ABI+universal, R8/minify/shrink/kompresi ON, signing v2+v3+v4+.idsig, SHA256SUMS, verifikasi asset + apksigner.
- [ ] Laporan jujur: yang terbukti, yang belum (login asli, Android Auto head unit, lockscreen), screenshot HP user = ground truth.
