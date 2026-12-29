<p align="center"><img src="assets/logo.png" alt="Euristic logo" width="160"></p>

# Euristic

[English](README.md) · [Bahasa Indonesia](README.id.md) · **简体中文**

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

Euristic 是一款由 Xbibz Official **从零编写的原创音乐应用**
（包名 `com.app.euristic`），拥有液态玻璃界面、同步歌词、歌单导入、
本地/FLAC 播放、后台播放与 Android Auto。

> **最新版本：1.1.4。** 构建、测试、lint 与调试**仅在 GitHub Actions
> 中运行**；只有同一提交的 CI 与 KVM 模拟器门禁全部通过后才会发布。

## 功能

- **液态玻璃界面** — 启动画面、可拖动的玻璃透镜底部导航栏
  （Beranda / Pustaka / Kamu + 独立圆形搜索按钮）、液态玻璃开关、
  Material 3 Expressive、浅色/深色、API 31+ 的 AGSL 效果与
  API 26–30 的优雅回退。
- **恰好三种语言** — 印尼语、英语、简体中文。
- **首页与连续天数** — 聆听连续天数火焰、最近/收藏/本地行。
- **正在播放** — 音频/视频模式（计量网络下默认关闭视频，除非允许）、
  音质徽章、下一首栏、睡眠定时器。
- **队列** — 来源/循环副标题、随机/循环、可折叠的已播放历史、
  正在播放标记、预计开始时间、保留当前歌曲的清空确认、多选编辑模式
  （拖动排序与批量操作）、滑动喜欢/取消喜欢与删除撤销、OLED 纯黑
  环境模式。
- **歌词** — 逐词 → 逐行 → 纯文本的多来源回退链；完整设置（行/聊天
  样式、对齐、合唱左右、字号/间距、跟随/变暗/停顿点、点按跳转、
  全屏、封面/锁屏歌词、其他语言文字/翻译）带实时预览；多行选择
  复制/分享；灵动岛式悬浮歌词胶囊（悬浮窗权限只请求、不强制）、
  小部件与锁屏歌词。
- **导入与账户** — Spotify、Apple Music 与 YouTube Music 歌单链接，
  应用内登录检测（Android 无法读取其他应用的登录；检测使用 Euristic
  内部会话）、二维码/链接分享。
- **播放** — 本地文件与合法 FLAC、下载、缓存管理、省流量音质策略、
  不会被杀死的后台播放、Android Auto、主屏幕小部件。
- **均衡器** — 内置 EQ（AutoEq 耳机预设）、低音/虚拟环绕/响度，
  以及跳转 Android 系统均衡器面板的按钮；设备没有面板时给出诚实的
  回退提示。
- **分享与海报** — 歌曲卡片/视频/海报分享；海报编辑器支持多种比例
  （含 9:16 竖屏）、现成样式、卡片布局与背景/玻璃/光影/胶片/文字/
  贴纸/歌曲工具；歌曲信息表含个人统计、编码/比特率/采样率、
  下载大小与播放量。
- **歌曲上下文菜单** — 玻璃菜单，含环境模式、跳到副歌、电台、
  队列操作与相似歌曲。
- **输出面板** — 输出/音量、一起听（无服务器时诚实说明限制）与
  睡眠定时器。
- **播客与视频** — 播客搜索与单集播放；音频/视频模式保持同步，
  视频画质默认自适应（自动）。
- **备份** — 导出/导入为单个 `.euristic` 文件（最高压缩）；
  旧版 JSON 备份仍可导入。
- **内置自动更新** — 实时检查新版本，无需重启应用；下载与设备架构
  匹配的 APK 并支持断点续传（退出应用或断网不会从头重下）；安装前
  校验 SHA-256 与签名证书；通知栏显示进度；新版本安装完成后自动
  删除已下载的 APK。

## 安装

从 [GitHub Releases](https://github.com/XbibzOfficial777/Euristic/releases)
下载，并用 `SHA256SUMS` 校验（`sha256sum -c SHA256SUMS`）。

| APK | 适合谁 |
|---|---|
| `Euristic-1.1.4-arm64-v8a.apk` | 大多数现代手机，**包括 Redmi Note 13** |
| `Euristic-1.1.4-armeabi-v7a.apk` | 较旧的 32 位 ARM 手机 |
| `Euristic-1.1.4-x86_64.apk` | 模拟器与 x86_64 平板 |
| `Euristic-1.1.4-x86.apk` | 旧 x86 模拟器/设备 |
| `Euristic-1.1.4-universal.apk` | 任意设备（下载体积更大） |

需要 Android 8.0（API 26）或更高。分 ABI APK 的 versionCode 为
1121–1124（基数 112 × 10 + ABI 偏移）；通用版为 1120，因此通用版
安装始终可以更新到对应的 ABI 分包。首次安装后，内置自动更新会
保持 Euristic 为最新版本——手动下载仅用于全新安装。

## 构建方式

不进行本地构建，全部由 GitHub Actions 运行：

| 工作流 | 内容 |
|---|---|
| [`ci.yml`](.github/workflows/ci.yml) | JDK 21、SDK 平台 37.1 + build-tools 37.0.0、单元测试、lint、R8/minify/shrink 发布分包、**零警告门禁**、依赖使用审计、APK 校验 |
| [`kvm.yml`](.github/workflows/kvm.yml) | KVM 模拟器 API 35（完整、3 种语言、浅色/深色、截图 + logcat 崩溃/ANR 门禁）与 API 29（液态玻璃回退） |
| [`release.yml`](.github/workflows/release.yml) | CI + KVM 必须全绿，然后签名分包、SHA256SUMS、草稿 → 校验资产 → 发布 |

工具链：Gradle wrapper 9.9.4、AGP 9.5.3、Kotlin 2.5、
compileSdk 37.1、targetSdk 37、minSdk 26。

## 库

每个库/模型/字体/图标都映射到功能与代码文件——不允许闲置
（CI 会审计；审计检查的非导入映射行见
[scripts/ci/library-mapping.md](scripts/ci/library-mapping.md)）。重型模型
（ONNX MODNet/Real-ESRGAN、Kuromoji IPADIC）与 30 字体目录的大部分
为**按需下载**，以保持 APK 轻量。

## 架构

单模块 Kotlin + Jetpack Compose（Material 3 Expressive）应用。
播放由前台媒体会话服务中的 Media3 ExoPlayer 承担（后台播放、
Android Auto、小部件）。状态存于 Room 与 DataStore；重型资产
（ONNX 模型、Kuromoji IPADIC、大部分字体）按需下载，不占用 APK
体积。内置更新器检查 GitHub Releases，下载与设备 ABI 匹配的
APK（支持断点续传），校验大小、SHA-256、包名、versionCode 与
签名证书，通过 PackageInstaller 安装，并在新版本安装后自动
删除下载的 APK。发布构建启用 R8 混淆与资源压缩，按 ABI 分包
并提供 universal 包，v2+v3+v4 签名，且仅在同一提交的
zero-warning CI 与 KVM 模拟器门禁全部通过后发布。

## 贡献

欢迎提交 issue 与 pull request。保持改动小而可验证：CI 强制
zero warning（Kotlin、lint 与 warning gate）、单元测试、依赖
使用审计与 KVM 模拟器检查。界面恰好三种语言（印尼语、英语、
简体中文）——新字符串必须同时进入三者。切勿提交 secret、
keystore 或会话 cookie。

## 许可证

Euristic 的原创代码采用 [MIT](LICENSE)。第三方库、模型、字体与数据
保留其各自许可证——见应用内设置 → 开源许可证。
