<p align="center"><img src="assets/logo.png" alt="Euristic logo" width="160"></p>

# Euristic

[English](README.md) · **Bahasa Indonesia** · [简体中文](README.zh-CN.md)

<p align="center">
  <a href="https://github.com/XbibzOfficial777/Euristic/actions/workflows/ci.yml"><img src="https://github.com/XbibzOfficial777/Euristic/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="https://github.com/XbibzOfficial777/Euristic/actions/workflows/kvm.yml"><img src="https://github.com/XbibzOfficial777/Euristic/actions/workflows/kvm.yml/badge.svg" alt="KVM emulator test"></a>
  <a href="https://github.com/XbibzOfficial777/Euristic/actions/workflows/release.yml"><img src="https://github.com/XbibzOfficial777/Euristic/actions/workflows/release.yml/badge.svg" alt="Release"></a>
  <a href="https://github.com/XbibzOfficial777/Euristic/releases"><img src="https://img.shields.io/github/v/release/XbibzOfficial777/Euristic?label=release" alt="Latest release"></a>
  <a href="https://github.com/XbibzOfficial777/Euristic/releases"><img src="https://img.shields.io/github/downloads/XbibzOfficial777/Euristic/total?label=downloads" alt="Downloads"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-orange.svg" alt="License: MIT"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-green.svg" alt="Android 8.0+ (API 26)">
  <img src="https://img.shields.io/badge/Kotlin-2.5-7F52FF.svg" alt="Kotlin 2.5">
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4.svg" alt="Jetpack Compose Material 3">
</p>

Euristic adalah **aplikasi musik original yang ditulis dari nol** (paket
`com.app.euristic`) oleh Xbibz Official, dengan antarmuka kaca cair,
lirik sinkron, impor playlist, pemutaran lokal/FLAC, pemutaran latar,
dan Android Auto.

> **Rilis terbaru: 1.1.4.** Build, tes, lint, dan debugging hanya
> berjalan **di GitHub Actions**; rilis diterbitkan hanya setelah gate
> CI dan emulator KVM lulus pada commit yang sama.

## Fitur

- **UI kaca cair** — splash screen, navbar bawah lensa kaca yang bisa
  digeser (Beranda / Pustaka / Kamu + tombol cari melingkar terpisah),
  sakelar kaca cair, Material 3 Expressive, terang/gelap, efek AGSL di
  API 31+ dengan fallback rapi di API 26–30.
- **Tepat tiga bahasa** — Bahasa Indonesia, Inggris, Mandarin sederhana.
- **Beranda & streak** — api streak dengar, baris terbaru/favorit/lokal.
- **Sedang Diputar** — mode Audio/Video (video mati di jaringan metered
  kecuali diizinkan), lencana kualitas, bar lagu berikutnya, timer tidur.
- **Antrean** — subjudul sumber/repeat, shuffle/repeat, riwayat terputar
  yang bisa dilipat, penanda sedang diputar, estimasi jam mulai,
  konfirmasi kosongkan antrean yang mempertahankan lagu saat ini, mode
  edit multi-pilih dengan geser urutan dan aksi massal, swipe suka/tidak
  suka dan hapus dengan undo, mode ambient hitam OLED.
- **Lirik** — rantai fallback per kata → per baris → polos antarpenyedia;
  pengaturan lengkap (gaya baris/chat, perataan, sisi duet, ukuran/jarak
  font, ikuti/redup/titik jeda, ketuk untuk lompat, layar penuh, lirik
  sampul/layar kunci, aksara/terjemahan bahasa lain) dengan pratinjau
  langsung; seleksi banyak baris untuk salin/bagikan; pill lirik melayang
  ala Dynamic Island (izin overlay diminta, tidak dipaksa), widget, dan
  lirik layar kunci.
- **Impor & akun** — tautan playlist Spotify, Apple Music, dan YouTube
  Music dengan deteksi login di dalam aplikasi (Android tidak bisa
  membaca login aplikasi lain; deteksi memakai sesi di dalam Euristic),
  berbagi QR/tautan.
- **Pemutaran** — file lokal dan FLAC yang sah, unduhan, manajemen cache,
  kebijakan kualitas hemat data, pemutaran latar yang tidak dibunuh,
  Android Auto, widget layar utama.
- **Equalizer** — EQ bawaan dengan preset headphone AutoEq,
  bass/virtualizer/loudness, plus tombol ke panel EQ sistem Android
  dengan pesan fallback jujur bila perangkat tidak memilikinya.
- **Bagikan & poster** — kartu/video/poster lagu; editor poster dengan
  rasio (termasuk story 9:16), gaya siap pakai, tata letak kartu, dan
  alat latar/kaca/cahaya/film/teks/stiker/lagu; lembar info lagu dengan
  statistik pribadi, codec/bitrate/sample-rate, ukuran unduhan, dan views.
- **Menu konteks lagu** — menu kaca dengan mode ambient, lompat ke reff,
  radio, aksi antrean, dan lagu serupa.
- **Panel keluaran** — keluaran/volume, dengar bersama (batasnya
  dinyatakan jujur bila tidak ada server), dan timer tidur.
- **Podcast & video** — pencarian podcast dan pemutaran episode; mode
  Audio/Video tetap sinkron, dengan kualitas video adaptif (Otomatis)
  sebagai bawaan.
- **Cadangan** — ekspor/impor dalam satu berkas `.euristic` (kompresi
  maksimum); cadangan JSON lama tetap bisa diimpor.
- **Pembaruan otomatis bawaan** — memeriksa rilis baru secara realtime
  tanpa perlu menutup aplikasi, mengunduh APK yang sesuai arsitektur
  perangkat dengan dukungan resume (keluar aplikasi atau koneksi putus
  tidak mengulang unduhan dari awal), memverifikasi SHA-256 dan
  sertifikat penandatangan sebelum memasang, menampilkan progres di
  notifikasi, dan menghapus APK hasil unduhan secara otomatis setelah
  versi terbaru terpasang.

## Instal

Unduh dari [GitHub Releases](https://github.com/XbibzOfficial777/Euristic/releases)
dan verifikasi dengan `SHA256SUMS` (`sha256sum -c SHA256SUMS`).

| APK | Untuk siapa |
|---|---|
| `Euristic-1.1.4-arm64-v8a.apk` | Mayoritas ponsel modern, **termasuk Redmi Note 13** |
| `Euristic-1.1.4-armeabi-v7a.apk` | Ponsel ARM 32-bit lama |
| `Euristic-1.1.4-x86_64.apk` | Emulator dan tablet x86_64 |
| `Euristic-1.1.4-x86.apk` | Emulator/perangkat x86 lama |
| `Euristic-1.1.4-universal.apk` | Semua perangkat (unduhan lebih besar) |

Butuh Android 8.0 (API 26) atau lebih baru. APK split memakai versionCode
1121–1124 (basis 112 × 10 + offset ABI); universal 1120, jadi instalasi
universal selalu bisa memperbarui ke split ABI-nya. Setelah instalasi
pertama, pembaruan otomatis bawaan menjaga Euristic tetap terbaru —
unduhan manual hanya perlu untuk instalasi baru.

## Cara build

Tidak ada build lokal. Semua dijalankan GitHub Actions:

| Workflow | Isinya |
|---|---|
| [`ci.yml`](.github/workflows/ci.yml) | JDK 21, SDK platform 37.1 + build-tools 37.0.0, unit test, lint, split rilis R8/minify/shrink, **gate nol peringatan**, audit pemakaian dependensi, verifikasi APK |
| [`kvm.yml`](.github/workflows/kvm.yml) | Emulator KVM API 35 (penuh, 3 bahasa, terang/gelap, tangkapan layar + gate logcat crash/ANR) dan API 29 (fallback kaca cair) |
| [`release.yml`](.github/workflows/release.yml) | CI + KVM harus hijau, lalu split bertanda tangan, SHA256SUMS, draf → validasi aset → terbit |

Toolchain: Gradle wrapper 9.9.4, AGP 9.5.3, Kotlin 2.5,
compileSdk 37.1, targetSdk 37, minSdk 26.

## Pustaka

Setiap pustaka/model/font/ikon dipetakan ke fitur dan berkas kode —
tidak boleh ada yang menganggur (CI mengauditnya; baris mapping
non-impor yang diperiksa audit ada di
[scripts/ci/library-mapping.md](scripts/ci/library-mapping.md)). Model berat (ONNX MODNet/Real-ESRGAN, Kuromoji IPADIC)
dan sebagian besar katalog 30 font adalah **unduhan on-demand** agar APK
tetap ringan.

## Arsitektur

Aplikasi satu modul Kotlin + Jetpack Compose (Material 3 Expressive).
Pemutaran berjalan di Media3 ExoPlayer dalam layanan media-session
foreground (pemutaran latar, Android Auto, widget). State disimpan di
Room dan DataStore; aset berat (model ONNX, Kuromoji IPADIC, sebagian
besar font) diunduh on-demand agar APK tetap ringan. Auto-updater
bawaan memeriksa GitHub Releases, mengunduh APK sesuai ABI perangkat
dengan transfer yang bisa dilanjutkan, memverifikasi ukuran, SHA-256,
paket, versionCode dan sertifikat penandatangan, memasang lewat
PackageInstaller, lalu menghapus APK unduhan setelah versi baru
terpasang. Build rilis di-minify R8, resource di-shrink, di-split
per-ABI plus universal, ditandatangani v2+v3+v4, dan diterbitkan hanya
setelah gate CI zero-warning dan emulator KVM lulus pada commit sama.

## Kontribusi

Issue dan pull request diterima. Jaga perubahan kecil dan terverifikasi:
CI menegakkan zero warning (Kotlin, lint, warning gate), unit test,
audit pemakaian dependensi, dan cek emulator KVM. Tepat tiga bahasa UI
(Indonesia, Inggris, Mandarin sederhana) — string baru masuk ke
ketiganya. Jangan pernah commit secret, keystore, atau cookie sesi.

## Lisensi

Kode original Euristic berlisensi [MIT](LICENSE). Pustaka, model, font,
dan data pihak ketiga mempertahankan lisensinya masing-masing — lihat
Pengaturan → Lisensi sumber terbuka di aplikasi.
