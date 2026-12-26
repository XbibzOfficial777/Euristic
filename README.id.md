<p align="center"><img src="docs/assets/logo.png" alt="Euristic logo" width="160"></p>

# Euristic

[English](README.md) · **Bahasa Indonesia** · [简体中文](README.zh-CN.md)

[![CI](https://github.com/XbibzOfficial777/Euristic/actions/workflows/ci.yml/badge.svg)](https://github.com/XbibzOfficial777/Euristic/actions/workflows/ci.yml)
[![Tes emulator KVM](https://github.com/XbibzOfficial777/Euristic/actions/workflows/kvm.yml/badge.svg)](https://github.com/XbibzOfficial777/Euristic/actions/workflows/kvm.yml)
[![Rilis](https://github.com/XbibzOfficial777/Euristic/actions/workflows/release.yml/badge.svg)](https://github.com/XbibzOfficial777/Euristic/actions/workflows/release.yml)
[![Lisensi: MIT](https://img.shields.io/badge/license-MIT-orange.svg)](LICENSE)
[![Platform: Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-green.svg)](#instal)

Euristic adalah **aplikasi musik original yang ditulis dari nol** (paket
`com.app.euristic`) dengan antarmuka kaca cair, lirik sinkron, impor
playlist, pemutaran lokal/FLAC, pemutaran latar, dan Android Auto.
Metrolist dan proyek lain di [docs/REFERENCES.md](docs/REFERENCES.md)
hanyalah **referensi fitur dan desain — bukan kode**. Euristic bukan fork
atau rebrand.

> **Status:** 1.0.0 sedang disiapkan. Fitur di bawah adalah cakupan yang
> dituju; belum ada klaim teruji sebelum run ID CI + KVM GitHub Actions
> yang hijau dicatat di [docs/QA.md](docs/QA.md) (saat ini **TBD**).
> Build, tes, lint, dan debugging hanya berjalan **di GitHub Actions**.

## Tangkapan layar

Tangkapan layar berasal dari artefak workflow emulator KVM
(`euristic-kvm-api35-<run-id>`), dalam Bahasa Indonesia, Inggris, dan
Mandarin sederhana, terang dan gelap. Akan dipasang di sini setelah run
KVM hijau pertama — placeholder, run ID **TBD**:

| Beranda + streak | Geser navbar | Sedang Diputar | Lirik |
|---|---|---|---|
| TBD | TBD | TBD | TBD |

| Antrean | Editor poster | Pengaturan | Equalizer |
|---|---|---|---|
| TBD | TBD | TBD | TBD |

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

## Instal

Unduh dari [GitHub Releases](https://github.com/XbibzOfficial777/Euristic/releases)
dan verifikasi dengan `SHA256SUMS` (`sha256sum -c SHA256SUMS`).

| APK | Untuk siapa |
|---|---|
| `Euristic-1.0.0-arm64-v8a.apk` | Mayoritas ponsel modern, **termasuk Redmi Note 13** |
| `Euristic-1.0.0-armeabi-v7a.apk` | Ponsel ARM 32-bit lama |
| `Euristic-1.0.0-x86_64.apk` | Emulator dan tablet x86_64 |
| `Euristic-1.0.0-x86.apk` | Emulator/perangkat x86 lama |
| `Euristic-1.0.0-universal.apk` | Semua perangkat (unduhan lebih besar) |

Butuh Android 8.0 (API 26) atau lebih baru. APK split memakai versionCode
1001–1004 (basis 100 + offset ABI); universal 1000 — lihat
[docs/RELEASE.md](docs/RELEASE.md).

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

Setiap pustaka/model/font/ikon dipetakan ke fitur dan berkas kode di
[docs/LIBRARIES.md](docs/LIBRARIES.md) — tidak boleh ada yang menganggur
(CI mengauditnya). Model berat (ONNX MODNet/Real-ESRGAN, Kuromoji IPADIC)
dan sebagian besar katalog 30 font adalah **unduhan on-demand** agar APK
tetap ringan.

## Kredit & referensi

Referensi fitur/UX dan kredit data (Vivi-music, Metrolist, ArchiveTune,
Monochrome, AutoEq, klien gaya InnerTube, resolusi tautan gaya
Kurl/Redomi, penyedia lirik) ada di
[docs/REFERENCES.md](docs/REFERENCES.md). Referensi bukan berarti kode
disalin.

## Lisensi

Kode original Euristic berlisensi [MIT](LICENSE). Pustaka, model, font,
dan data pihak ketiga mempertahankan lisensinya masing-masing — lihat
[docs/LIBRARIES.md](docs/LIBRARIES.md) dan Pengaturan → Lisensi sumber
terbuka di aplikasi.
