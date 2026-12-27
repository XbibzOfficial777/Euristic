#!/usr/bin/env python3
"""Generate trilingual (EN/ID/ZH) GitHub release notes for Euristic.

Usage: release-notes.py <version> <ci-run-url> <kvm-run-url> > notes.md
Run URLs may be empty; they are then shown as TBD instead of invented.
"""
from __future__ import annotations

import sys

ABI_ROWS = [
    ("arm64-v8a", "Most modern phones, incl. Redmi Note 13",
     "Mayoritas ponsel modern, termasuk Redmi Note 13",
     "大多数现代手机，包括 Redmi Note 13"),
    ("armeabi-v7a", "Older 32-bit ARM phones", "Ponsel ARM 32-bit lama", "较旧的 32 位 ARM 手机"),
    ("x86_64", "Emulators / x86_64 tablets", "Emulator / tablet x86_64", "模拟器 / x86_64 平板"),
    ("x86", "Old x86 emulators/devices", "Emulator/perangkat x86 lama", "旧 x86 模拟器/设备"),
    ("universal", "Any device (larger download)", "Semua perangkat (unduhan lebih besar)", "任意设备（下载体积更大）"),
]


def main() -> int:
    version = sys.argv[1] if len(sys.argv) > 1 else "1.1.0"
    ci_url = sys.argv[2] if len(sys.argv) > 2 and sys.argv[2] else "TBD"
    kvm_url = sys.argv[3] if len(sys.argv) > 3 and sys.argv[3] else "TBD"
    lines: list[str] = []
    lines.append(f"# Euristic {version}")
    lines.append("")
    lines.append(
        "Euristic is an original music app written from scratch "
        "(package `com.app.euristic`). Metrolist and the other projects in "
        "`docs/REFERENCES.md` were feature/UX references only, not code."
    )
    lines.append("")
    lines.append(f"- CI run: {ci_url}")
    lines.append(f"- KVM emulator run: {kvm_url}")
    lines.append("- Verify downloads with `SHA256SUMS` (`sha256sum -c SHA256SUMS`).")
    lines.append("")
    lines.append("## Which APK? / APK mana? / 下载哪个 APK？")
    lines.append("")
    lines.append("| APK | English | Bahasa Indonesia | 中文 |")
    lines.append("|---|---|---|---|")
    for abi, en, idn, zh in ABI_ROWS:
        lines.append(f"| `Euristic-{version}-{abi}.apk` | {en} | {idn} | {zh} |")
    lines.append("")
    lines.append("## Highlights")
    lines.append("")
    lines.append("- Draggable liquid-glass bottom navbar, splash screen, "
                 "Material 3 Expressive UI in Indonesian, English, and Simplified Chinese.")
    lines.append("- Word/line-synced lyrics with provider fallback, full lyrics settings, "
                 "floating lyrics pill, widget, and lockscreen lyrics.")
    lines.append("- Playlist import from Spotify, Apple Music, and YouTube Music links; "
                 "local files and lawful FLAC playback; background playback and Android Auto.")
    lines.append("- In-app equalizer with AutoEq presets plus the system EQ panel, "
                 "cache management, queue editor, share cards/posters, and listening streaks.")
    lines.append("")
    lines.append("## Sorotan (Bahasa Indonesia)")
    lines.append("")
    lines.append("- Navbar kaca cair yang bisa digeser, splash screen, UI Material 3 "
                 "Expressive dalam Bahasa Indonesia, Inggris, dan Mandarin sederhana.")
    lines.append("- Lirik sinkron per kata/baris dengan fallback penyedia, pengaturan "
                 "lirik lengkap, pill lirik melayang, widget, dan lirik layar kunci.")
    lines.append("- Impor playlist dari tautan Spotify, Apple Music, dan YouTube Music; "
                 "file lokal dan FLAC yang sah; pemutaran latar dan Android Auto.")
    lines.append("- Equalizer bawaan dengan preset AutoEq plus panel EQ sistem, "
                 "manajemen cache, editor antrean, kartu/poster bagikan, dan streak dengar.")
    lines.append("")
    lines.append("## 亮点（简体中文）")
    lines.append("")
    lines.append("- 可拖动的液态玻璃底部导航栏、启动画面、Material 3 Expressive 界面，"
                 "支持印尼语、英语和简体中文。")
    lines.append("- 逐词/逐行同步歌词与多来源回退、完整的歌词设置、悬浮歌词胶囊、"
                 "小部件与锁屏歌词。")
    lines.append("- 从 Spotify、Apple Music 与 YouTube Music 链接导入歌单；"
                 "本地文件与合法 FLAC 播放；后台播放与 Android Auto。")
    lines.append("- 内置均衡器（AutoEq 预设）与系统均衡器面板、缓存管理、"
                 "队列编辑、分享卡片/海报与聆听连续天数。")
    lines.append("")
    print("\n".join(lines))
    return 0


if __name__ == "__main__":
    sys.exit(main())
