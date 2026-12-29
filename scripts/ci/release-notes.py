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
        "(package `com.app.euristic`)."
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
    lines.append("- New-release notifications for followed artists (artwork, "
                 "Single/Album/EP label, tap to open and play, no spam).")
    lines.append("- Fixes: playlist detail header and Indonesian default language, "
                 "navbar slider lens, iOS 26 liquid-glass toggle proportions "
                 "(solid at rest, enlarges clear when pressed), lyrics centred "
                 "on the active line, MP4/AVC video ladder.")
    lines.append("- Release build fully compressed: R8 full mode, minify, "
                 "resource shrinking, PNG crunch, and native-library compression.")
    lines.append("- Built-in auto-update: realtime checks without restarting the app, "
                 "the APK matching your device architecture, resumable downloads that "
                 "survive leaving the app or a dropped connection, SHA-256 and signing-"
                 "certificate verification before install, progress notification, and "
                 "automatic deletion of the old APK after the new version is installed. "
                 "The full changelog is shown inside the app.")
    lines.append("- Podcasts and music videos with adaptive (Otomatis) quality and "
                 "position-synced Audio/Video switching; ultra-compressed `.euristic` backup.")
    lines.append("- Fixes: playback crash, blank Spotify login, autoplay on open, "
                 "clear-glass toggle, navbar lens ghost, mini-player morph and glass seekbar, "
                 "Dynamic Island off by default, smoother performance up to 120 Hz.")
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
    lines.append("- Notifikasi rilis baru artis yang diikuti (artwork, label "
                 "Single/Album/EP, tap untuk membuka dan memutar, tanpa spam).")
    lines.append("- Perbaikan: header detail playlist dan bahasa Indonesia "
                 "default, slider navbar, proporsi toggle liquid glass iOS 26 "
                 "(padat saat diam, membesar bening saat ditekan), lirik di "
                 "tengah baris aktif, ladder video MP4/AVC.")
    lines.append("- Build rilis terkompresi penuh: R8 full mode, minify, "
                 "shrink resource, crunch PNG, dan kompresi native library.")
    lines.append("- Auto-update bawaan: cek realtime tanpa restart app, APK sesuai arsitektur "
                 "perangkat, download bisa lanjut setelah keluar app atau koneksi putus, "
                 "verifikasi SHA-256 dan sertifikat penandatangan sebelum pasang, notifikasi "
                 "progres, dan file APK lama otomatis terhapus setelah versi baru terpasang. "
                 "Changelog lengkap tampil di dalam app.")
    lines.append("- Podcast dan video musik dengan kualitas adaptif (Otomatis) dan "
                 "perpindahan Audio/Video sinkron posisi; backup `.euristic` ultra-terkompresi.")
    lines.append("- Perbaikan: crash playback, login Spotify kosong, autoplay saat dibuka, "
                 "toggle kaca bening, ghost lensa navbar, morph mini-player dan seekbar kaca, "
                 "Dynamic Island mati secara default, performa lebih mulus sampai 120 Hz.")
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
    lines.append("- 关注艺人的新发行通知（封面、Single/Album/EP 标签、点按打开播放、无垃圾通知）。")
    lines.append("- 修复：歌单详情页眉与印尼语默认语言、导航栏滑块、iOS 26 液态玻璃开关比例"
                 "（静止时实心、按下时放大变透明）、歌词居中于当前行、MP4/AVC 视频阶梯。")
    lines.append("- 发布构建全面压缩：R8 完整模式、混淆压缩、资源收缩、PNG 压缩与原生库压缩。")
    lines.append("- 内置自动更新：无需重启应用即可实时检查、自动选择与设备架构匹配的 APK、"
                 "离开应用或断网后可断点续传、安装前校验 SHA-256 与签名证书、进度通知，"
                 "新版本安装后自动删除旧 APK。完整更新日志直接在应用内显示。")
    lines.append("- 播客与音乐视频支持自适应（Otomatis）画质，音频/视频切换位置同步；"
                 "超高压缩 `.euristic` 备份。")
    lines.append("- 修复：播放崩溃、Spotify 登录空白、打开即自动播放、透明玻璃开关、"
                 "导航栏透镜重影、迷你播放器变形与玻璃进度条、灵动岛默认关闭、"
                 "最高 120 Hz 更流畅。")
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
