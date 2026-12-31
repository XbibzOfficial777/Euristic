#!/usr/bin/env python3
"""Generator side-by-side REF Auvalys vs Euristic.

Bug lama (2027-01-01): pasangan dibuat dari dua daftar terpisah yang
di-zip urut abjad, jadi ref beranda/pustaka/kamu/pengaturan ter-rotate
dan screenshot Euristic Beranda dipakai ulang untuk tiga layar.
Sekarang pairing EKSPLISIT per nama di PAIRS, dan script GAGAL kalau
ada file ref/Euristic yang dipakai dua kali atau file hilang.
Screenshot referensi panjang (long screenshot, aspek jauh lebih tinggi
dari layar) di-crop bagian atasnya ke aspek layar, bukan di-squeeze.
"""
import argparse
import hashlib
import os
import sys

from PIL import Image, ImageDraw

REF_DIR = os.path.expanduser("~/workspace/user/files")
# nama -> (file referensi Auvalys, file screenshot Euristic di dir tinydroid)
PAIRS = {
    "menu": (
        "Screenshot_2027-01-01-04-37-54-186_com.auvalys.music_0_hl2q.jpg",
        "37_song_context.png",
    ),
    "menu-np": (
        "Screenshot_2027-01-01-04-40-27-549_com.auvalys.music_2_hskw.jpg",
        "37c_song_context_current.png",
    ),
    "lirik": (
        "Screenshot_2027-01-01-04-40-33-651_com.auvalys.music-edit_1_lexl.jpg",
        "33_lyrics.png",
    ),
    "now-playing": (
        "Screenshot_2027-01-01-04-40-22-358_com.auvalys.music_3_mwlh.jpg",
        "35_now_playing.png",
    ),
    "beranda": (
        "Screenshot_2027-01-01-04-38-50-503_com.auvalys.music_9_0777.jpg",
        "02_tab_beranda.png",
    ),
    "pustaka": (
        "Screenshot_2027-01-01-04-39-25-639_com.auvalys.music_8_zlpi.jpg",
        "02_tab_pustaka.png",
    ),
    "kamu": (
        "Screenshot_2027-01-01-04-39-43-516_com.auvalys.music_7_s6j0.jpg",
        "02_tab_kamu.png",
    ),
    "pengaturan": (
        "Screenshot_2027-01-01-04-39-57-381_com.auvalys.music_6_tfsn.jpg",
        "05_settings.png",
    ),
    # navbar: crop bawah ref Kamu (navbar+miniplayer Auvalys) vs drag navbar
    "navbar": (
        "Screenshot_2027-01-01-04-39-43-516_com.auvalys.music_7_s6j0.jpg",
        "03_navbar_drag.png",
    ),
}
# navbar memakai ref yang sama dengan kamu tapi crop berbeda: izinkan
ALLOW_SHARED_REF = {"navbar"}
HEIGHT = 1200
LABEL_H = 28


def digest(path):
    with open(path, "rb") as fh:
        return hashlib.sha256(fh.read()).hexdigest()


def fit(path, crop_bottom=False):
    """Resize ke HEIGHT; long screenshot di-crop atas (atau bawah) dulu."""
    im = Image.open(path).convert("RGB")
    target_aspect = 921 / 2048  # aspek layar HP referensi
    if im.width / im.height < target_aspect * 0.92:
        # long screenshot: ambil potongan setinggi satu layar.
        # Lebar aslinya sudah menyusut saat upload, jadi tinggi layar
        # dalam piksel file = lebar / aspek.
        screen_h = int(im.width / target_aspect)
        if crop_bottom:
            im = im.crop((0, max(0, im.height - screen_h), im.width, im.height))
        else:
            im = im.crop((0, 0, im.width, min(im.height, screen_h)))
    if crop_bottom and im.height > HEIGHT // 2:
        # navbar saja: potong 38% terbawah kedua sisi biar lens kebaca
        im = im.crop((0, int(im.height * 0.62), im.width, im.height))
    w = max(1, round(im.width * HEIGHT / im.height))
    return im.resize((w, HEIGHT), Image.LANCZOS)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--euristic-dir", required=True,
                    help="dir screenshot tinydroid/KVM hasil run")
    ap.add_argument("--out", required=True)
    ap.add_argument("--ref-dir", default=REF_DIR)
    args = ap.parse_args()
    os.makedirs(args.out, exist_ok=True)

    seen_ref, seen_eur = {}, {}
    for name, (ref_name, eur_name) in PAIRS.items():
        ref = os.path.join(args.ref_dir, ref_name)
        eur = os.path.join(args.euristic_dir, eur_name)
        for p in (ref, eur):
            if not os.path.isfile(p):
                sys.exit(f"FAIL {name}: file hilang {p}")
        if name not in ALLOW_SHARED_REF and digest(ref) in seen_ref:
            sys.exit(f"FAIL {name}: ref sama dengan {seen_ref[digest(ref)]}")
        if digest(eur) in seen_eur:
            sys.exit(f"FAIL {name}: screenshot Euristic sama dengan "
                     f"{seen_eur[digest(eur)]} ({eur_name})")
        seen_ref[digest(ref)] = name
        seen_eur[digest(eur)] = name

        bottom = name == "navbar"
        left, right = fit(ref, bottom), fit(eur, bottom)
        canvas = Image.new("RGB", (left.width + right.width + 6,
                                   HEIGHT + LABEL_H), "black")
        canvas.paste(left, (0, LABEL_H))
        canvas.paste(right, (left.width + 6, LABEL_H))
        d = ImageDraw.Draw(canvas)
        d.text((8, 7), f"REF Auvalys {name}", fill="yellow")
        d.text((left.width + 14, 7), f"EURISTIC {name}", fill="yellow")
        out = os.path.join(args.out, f"{name}-ref-vs-euristic.png")
        canvas.save(out)
        print(f"OK {name}: ref={ref_name} euristic={eur_name} -> {out}")


if __name__ == "__main__":
    main()
