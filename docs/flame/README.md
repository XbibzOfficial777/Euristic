# Referensi animasi api streak

Salinan SVG dari user (`animasi_api_0_jgtd.zip`, 2026-12-27), dipakai
sebagai spesifikasi visual untuk implementasi native Compose/Canvas di
`app/src/main/java/com/app/euristic/ui/StreakFlame.kt` (bukan WebView,
SVG tidak dibundel ke APK).

| File | Level | Hari | Nama |
|---|---|---|---|
| — (turunan) | 0 | 0 / belum aktif | Cold · Abu-abu redup |
| `flame-klasik.svg` | 1 | 1–7 | Torch · Oranye klasik |
| `flame-kuning.svg` | 2 | 8–14 | Warm Vibe · Kuning |
| `flame-hijau.svg` | 3 | 15–29 | Fresh Beat · Hijau |
| `flame-biru.svg` | 4 | 30–59 | Blue Heat · Biru |
| — (turunan) | 5 | 60–99 | Mythic Vibe · Ungu |
| `flame-pelangi.svg` | 6 | 100+ | Prism Legend · Pelangi |

Kelima SVG berbagi geometri dan timing yang sama (viewBox 120×120):
halo radial pulse 2,60 dtk, body sway 2,40 dtk, core breathe 1,45 dtk,
lidah samping (wisp) 1,75/1,95 dtk, morph path luar/dalam
1,90/2,18 dtk, 4 bara belah ketupat naik 1,7–2,3 dtk, gradasi vertikal
3 lapis (outer/mid/core). Pelangi menambah gradasi tile bergeser
(2,80/2,20 dtk) dan halo kedua.

Level abu (0) dan ungu (5) tidak ada di zip: dibuat konsisten dari pola
stop gradasi yang sama (0/32/72/100% outer, 0/52/100% mid). Ungu memakai
keluarga `#2E1065 → #6D28D9 → #A855F7 → #E879F9` + aura halo kedua;
abu memakai `#3A3F44 → #565D63 → #7A8288 → #9AA3AB` dengan halo sangat
tipis, tanpa bara, diam.

Aturan state (koreksi user): abu-abu juga muncul saat api **padam** —
sehari penuh tidak memutar musik. Warna level mengikuti streak aktif;
kemarin dengar tapi hari ini belum = api level tetap menyala tapi redup
(peringatan); lewat sehari = abu redup + label "Api padam", streak
reset/pemulihan mengikuti aturan streak yang ada.
