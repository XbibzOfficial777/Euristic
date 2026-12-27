# UI Parity v1.1.0 — Euristic vs referensi pengguna

Pengguna: "kok ui nya beda sama auvalys?" → "samakan sampai sama persis!"
Branding tetap Euristic (nama/logo sendiri), kode original; yang disamakan
adalah metrik, palet netral, dan pola komponen dari screenshot referensi
pengguna. Tidak ada aset/kode referensi yang disalin.

## Token global

| Token | Referensi | Euristic v1.0.0 (KVM) | v1.1.0 |
|---|---|---|---|
| Background | Hitam, gradasi marun di atas | Krem terang dynamic-color | Default gelap hitam + gradasi marun atas, dynamic color mati untuk chrome (migrasi sekali untuk install lama) |
| Kartu grouped | Abu gelap #181C1F–#24282D | Krem terang | surfaceContainer #1C1C1E, low #141416, hairline inset |
| Teks | Putih / #98989F | Hitam + mauve/mint | Putih / #98989F, mauve-mint dihapus dari chrome |
| Aksen | Hijau toggle #34C759, merah #FF453A | Oranye/mauve/mint | Hijau hanya toggle, merah hati/destruktif, ember hanya logo/progres |
| Radius | Kartu 20–24, artwork 10–14, sheet 28 | Kartu per baris terpisah | Grouped satu kartu + divider, radius dinormalisasi |
| Mini player | Kapsul kaca gelap, ikon putih | Kapsul krem ikon hitam | Kaca gelap selalu, teks/ikon putih, hati merah |
| Navbar | Kapsul kaca gelap, lensa oval menonjol, search lingkaran terpisah | Kaca krem pucat, lensa raksasa | Kaca gelap, bar 62dp, lensa +14dp lebar 1,04× item, label putih/abu |
| Toggle | Track 52×32 hijau, thumb kapsul putih | 62×38 thumb 44×40 menonjol | 56×34, track 32, thumb 44×28, off #3A3A3C |
| Dynamic Island | Pill hitam, eq biru, lirik aktif | Pill abu menimpa judul layar | Pill hitam 88%, digeser di bawah zona header, tidak menimpa judul |

## Per layar

| Layar | Perbedaan v1.0.0 | v1.1.0 |
|---|---|---|
| Beranda/streak | Terang, subjudul ekstra, kartu streak terang | Gelap marun, judul ringkas, kartu streak #1C1C1E |
| Pustaka | 6 kartu besar terpisah terang, ikon mauve | Satu kartu grouped + divider, ikon putih, search pill |
| Kamu | Kartu profil + banner Titik Temu oranye | Profil tanpa kartu, avatar+nama besar, pill Titik Temu/Dengar Bersama gelap |
| Kilas Balik | Tidak ter-capture KVM | Token hero merah/segmented gelap, wajib capture ulang |
| Pengaturan | Langsung isi Pemutaran, chip wrap "Sed/ang" | Indeks grouped Pemutaran/Lirik, Tampilan/Dynamic Island dan widget/Performa, Umum/Data, Asal musik (brand circle + avatar/Sambungkan putih, + Apple Music), Info Euristic versi; detail per grup; chip FlowRow tidak wrap di dalam chip |
| Pengaturan Lirik | Preview gradien oranye, chip mint | Preview kartu gelap, kontrol netral |
| Now Playing | Play lingkaran gradien oranye, seek oranye | Play segitiga telanjang putih, seek putih |
| Lirik | Rata tengah 20sp terang | Default rata kiri 32sp gelap |
| Antrean/menu/output/share/poster/info | Sheet krem | Sheet abu gelap #141416–#1C1C1E dari tema gelap |

## Verifikasi

Screenshot KVM id-ID dark (default) + light tiap layar dibandingkan dengan
referensi; tidak boleh ada overlap/clipping/wrap rusak. Bukti run ID dan
screenshot sebelum/sesudah dicatat di docs/QA.md dan laporan rilis v1.1.0.

## Video reference (2026-12-27, user recording 135s)

Pixel-sampled tokens: background near-black blue-gray `#0D1114`, cards
`#171B1E`–`#1C2023` radius 24–28, search pill `#232428`, white `#F5F5F5`
titles, gray `#9AA0A6` secondary, green toggle, white active chips.
Brown/maroon is only a dynamic artwork tint, never a fixed theme wash.
Transition timings: tab crossfade 200–300ms after lens snap, Kamu
count-up ~500ms, mini-player expand 200–300ms, playlist slide 200–300ms,
context menu fade+scale 100–200ms, ambient ~500ms, toggle spring
250–350ms. Screen structure per the frame analysis (Beranda sections,
Pustaka groups, Cari Jelajahi 2x2 + Tanya Euristic, Kamu, Pengaturan
account card + groups, Pemutaran quality card, playlist collage header,
Now Playing full-bleed, queue, context menu, song info, ambient clock,
lyrics + island pill). KVM screenshots are compared against the
reference frames screen by screen.

## v1.1.0 verification (2026-12-27)

KVM API 35 debug build, id-ID dark default: 299 PASS / 7 WARN / 3 FAIL on
run 52055166247; the 3 FAILs were the direct-login dump check (dialog
testTags do not reach uiautomator dumps) while screenshots proved the
Google/Spotify/Apple login pages open with the correct host label. The
check now asserts the visible host. Local playback PASS (PLAYING +
duration filled); stream playback WARN: every InnerTube client returns
LOGIN_REQUIRED from the GitHub datacenter IP (probe runs 52045938576,
52047313082), error banner shown instead of silent --:--.
