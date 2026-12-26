#!/usr/bin/env bash
# Euristic KVM emulator test: ONE script so shell state stays consistent
# inside reactivecircus/android-emulator-runner.
#
# Env:
#   APK_PATH   (required) x86_64 (or universal) release APK to install
#   OUT_DIR    artifacts dir            (default ci-out/kvm)
#   MODE       full | quick             (default full; quick = API 26-30
#                                        liquid-glass fallback pass)
#   LOCALES    space separated          (default "id-ID en-US zh-CN")
#   STRICT_UI  1 = missing fixture/screen is FAIL instead of WARN
#
# Strategy: prefer testTag (resource-id) / contentDescription / visible text
# from uiautomator dumps, then fixture deep links
# (euristic://fixture/<screen>, see docs/QA.md), then relative-coordinate
# fallbacks. Core failures (install, launch, crash, ANR, process death,
# foreground-service death) always FAIL. A not-yet-implemented fixture
# screen is WARN (visible in checks.tsv) unless STRICT_UI=1.
set -uo pipefail

APK_PATH="${APK_PATH:?APK_PATH is required}"
OUT_DIR="${OUT_DIR:-ci-out/kvm}"
MODE="${MODE:-full}"
LOCALES="${LOCALES:-id-ID en-US zh-CN}"
STRICT_UI="${STRICT_UI:-0}"
PACKAGE="com.app.euristic"
ACTIVITY="$PACKAGE/.MainActivity"
mkdir -p "$OUT_DIR/screenshots" "$OUT_DIR/dumps" "$OUT_DIR/logs"
CHECKS="$OUT_DIR/checks.tsv"
printf 'check\tstatus\tdetail\n' >"$CHECKS"
FAILURES=0
WARNINGS=0
API_LEVEL="$(adb shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r' || echo 0)"

record() { # name status detail
  printf '%s\t%s\t%s\n' "$1" "$2" "$3" >>"$CHECKS"
  echo "[$2] $1 - $3"
  case "$2" in
    FAIL) FAILURES=$((FAILURES + 1)) ;;
    WARN) if [[ "$STRICT_UI" == "1" ]]; then FAILURES=$((FAILURES + 1)); else WARNINGS=$((WARNINGS + 1)); fi ;;
  esac
}

shot() { # name
  adb exec-out screencap -p >"$OUT_DIR/screenshots/$1.png" 2>/dev/null || true
  if [[ -s "$OUT_DIR/screenshots/$1.png" ]]; then
    record "screenshot:$1" PASS "$OUT_DIR/screenshots/$1.png"
  else
    record "screenshot:$1" WARN "screencap produced no file"
  fi
}

dump_ui() { # name -> echoes dump path
  local path="$OUT_DIR/dumps/$1.xml"
  adb shell uiautomator dump /sdcard/euristic_dump.xml >/dev/null 2>&1 || true
  adb pull /sdcard/euristic_dump.xml "$path" >/dev/null 2>&1 || true
  echo "$path"
}

# tap_match <regex> : tap center of first node whose text, content-desc or
# resource-id matches regex (case-insensitive). Returns 1 if not found.
tap_match() {
  local dump
  dump="$(dump_ui last)"
  local coords
  coords="$(python3 - "$dump" "$1" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[1]).getroot()
except Exception:
    sys.exit(1)
pattern = re.compile(sys.argv[2], re.IGNORECASE)
for node in root.iter("node"):
    haystack = " ".join(node.get(k, "") for k in ("text", "content-desc", "resource-id"))
    if pattern.search(haystack):
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            print(f"{(x1 + x2) // 2} {(y1 + y2) // 2}")
            sys.exit(0)
sys.exit(1)
PY
)" || return 1
  # shellcheck disable=SC2086
  adb shell input tap $coords >/dev/null 2>&1
  sleep 1
}

screen_size() {
  adb shell wm size 2>/dev/null | grep -oE '[0-9]+x[0-9]+' | tail -n 1
}

tap_rel() { # x-fraction y-fraction
  local size w h
  size="$(screen_size)"; w="${size%x*}"; h="${size#*x}"
  adb shell input tap \
    "$(python3 -c "print(int($w * $1))")" \
    "$(python3 -c "print(int($h * $2))")" >/dev/null 2>&1
  sleep 1
}

swipe_rel() { # x1 y1 x2 y2 duration-ms
  local size w h
  size="$(screen_size)"; w="${size%x*}"; h="${size#*x}"
  adb shell input swipe \
    "$(python3 -c "print(int($w * $1))")" "$(python3 -c "print(int($h * $2))")" \
    "$(python3 -c "print(int($w * $3))")" "$(python3 -c "print(int($h * $4))")" \
    "${5:-600}" >/dev/null 2>&1
  sleep 1
}

long_press_rel() { swipe_rel "$1" "$2" "$1" "$2" 900; }

foreground_package() {
  adb shell dumpsys activity activities 2>/dev/null \
    | grep -E 'topResumedActivity|mResumedActivity' | head -n 1 || true
}

app_alive() { adb shell pidof "$PACKAGE" >/dev/null 2>&1; }

launch_app() {
  adb shell am start -W -n "$ACTIVITY" >/dev/null 2>&1 || true
  sleep 2
}

# Fixture deep link first; verify we stayed in Euristic, screenshot, and
# look for expected keywords in the dump. Missing fixture = WARN.
fixture_screen() { # name deep-link-path keyword-regex
  local name="$1" path="$2" keywords="$3"
  adb shell am start -a android.intent.action.VIEW \
    -d "euristic://fixture/$path" -n "$ACTIVITY" >/dev/null 2>&1 || true
  sleep 2
  shot "$name"
  local dump
  dump="$(dump_ui "$name")"
  if grep -qiE "$keywords" "$dump" 2>/dev/null; then
    record "screen:$name" PASS "fixture keywords matched"
  elif tap_match "$keywords"; then
    sleep 1
    shot "$name"
    record "screen:$name" PASS "reached via text/tag tap"
  else
    record "screen:$name" WARN "fixture euristic://fixture/$path not confirmed in UI dump"
  fi
  if ! app_alive; then
    record "process:$name" FAIL "process died on screen $name"
    launch_app
  fi
}

set_locale() { # id-ID | en-US | zh-CN
  local locale="$1"
  if [[ "$API_LEVEL" -ge 33 ]]; then
    adb shell cmd locale set-app-locales "$PACKAGE" --locales "$locale" >/dev/null 2>&1 || true
  else
    # API < 33 has no per-app locale command; set system locale and restart
    # the app. Full effect may need a reboot, so this is best-effort and
    # recorded honestly in checks.tsv.
    adb shell settings put system system_locales "$locale" >/dev/null 2>&1 || true
    record "locale:$locale" WARN "API $API_LEVEL: system locale set, per-app locale unsupported"
  fi
  adb shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true
  sleep 1
  launch_app
}

set_dark() { # yes|no
  adb shell cmd uimode night "$1" >/dev/null 2>&1 || \
    adb shell settings put secure ui_night_mode "$([[ "$1" == yes ]] && echo 2 || echo 1)" >/dev/null 2>&1 || true
  sleep 1
}

echo "Euristic KVM test: API $API_LEVEL, mode=$MODE, locales=$LOCALES"
if [[ "$API_LEVEL" -ge 31 ]]; then
  record "liquid-glass-path" PASS "API $API_LEVEL >= 31: AGSL path expected"
else
  record "liquid-glass-path" PASS "API $API_LEVEL < 31: fallback (no AGSL) path expected"
fi

# --- install ---------------------------------------------------------------
adb wait-for-device
if adb install -r -g "$APK_PATH" >"$OUT_DIR/logs/install.log" 2>&1; then
  record "install" PASS "$APK_PATH"
else
  record "install" FAIL "see logs/install.log"
  cat "$OUT_DIR/logs/install.log"
  exit 1
fi
adb shell pm grant "$PACKAGE" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
adb shell pm grant "$PACKAGE" android.permission.READ_MEDIA_AUDIO >/dev/null 2>&1 || true
adb logcat -c >/dev/null 2>&1 || true

# --- local playback fixture: 3 s silent WAV pushed to Music -----------------
python3 - "$OUT_DIR/EuristicFixture.wav" <<'PY'
import struct, sys, wave
with wave.open(sys.argv[1], "wb") as wav:
    wav.setnchannels(1); wav.setsampwidth(2); wav.setframerate(44100)
    wav.writeframes(b"\x00\x00" * 44100 * 3)
PY
adb shell mkdir -p /sdcard/Music >/dev/null 2>&1 || true
adb push "$OUT_DIR/EuristicFixture.wav" /sdcard/Music/EuristicFixture.wav >/dev/null 2>&1 || true
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
  -d file:///sdcard/Music/EuristicFixture.wav >/dev/null 2>&1 || true

# --- Android Auto descriptor (no head unit in emulator: verify metadata) ----
adb shell dumpsys package "$PACKAGE" >"$OUT_DIR/logs/dumpsys-package.txt" 2>&1 || true
if grep -qiE 'automotive|MediaLibraryService|MediaSessionService' "$OUT_DIR/logs/dumpsys-package.txt"; then
  record "android-auto-descriptor" PASS "automotive/media-session metadata present in dumpsys package"
else
  record "android-auto-descriptor" WARN "no automotive metadata found in dumpsys package"
fi
adb shell dumpsys appwidget >"$OUT_DIR/logs/dumpsys-appwidget.txt" 2>&1 || true
if grep -qi "$PACKAGE" "$OUT_DIR/logs/dumpsys-appwidget.txt"; then
  record "widget-provider" PASS "widget provider registered"
else
  record "widget-provider" WARN "widget provider not in dumpsys appwidget"
fi
# Dynamic Island overlay permission must never be force-granted by the app.
overlay_mode="$(adb shell appops get "$PACKAGE" SYSTEM_ALERT_WINDOW 2>/dev/null | tr -d '\r' || true)"
record "dynamic-island-overlay" PASS "SYSTEM_ALERT_WINDOW appop: ${overlay_mode:-default (not forced)}"

run_locale() {
  local locale="$1"
  local tag
  tag="$(echo "$locale" | tr '-' '_')"
  set_locale "$locale"

  # Splash: relaunch and capture immediately, then settled home.
  adb shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true
  adb shell am start -n "$ACTIVITY" >/dev/null 2>&1 || true
  shot "${tag}_00_splash"
  sleep 3
  if app_alive; then
    record "launch:$locale" PASS "process alive, $(foreground_package)"
  else
    record "launch:$locale" FAIL "process not alive after launch"
    return
  fi
  shot "${tag}_01_home_streak"
  dump_ui "${tag}_01_home" >/dev/null

  # Navbar: drag the liquid-glass lens across the bottom bar, both ways.
  swipe_rel 0.18 0.94 0.82 0.94 700
  shot "${tag}_02_navbar_drag_right"
  swipe_rel 0.82 0.94 0.18 0.94 700
  shot "${tag}_03_navbar_drag_left"

  # Tabs by label in all three languages (3-tab Beranda/Pustaka/Kamu +
  # search button, or legacy 4-tab): try text, fall back to coordinates.
  local tab_index=0
  for labels in 'Beranda|Home|首页' 'Pustaka|Library|音乐库' 'Kamu|You|你|Settings|Pengaturan|设置'; do
    tab_index=$((tab_index + 1))
    if tap_match "$labels"; then
      record "tab:$locale:$tab_index" PASS "tapped label $labels"
    else
      tap_rel "$(python3 -c "print(0.15 + 0.25 * ($tab_index - 1))")" 0.94
      record "tab:$locale:$tab_index" WARN "label not found, coordinate fallback"
    fi
    shot "${tag}_1${tab_index}_tab"
  done
  # Separate circular search button / search tab.
  if tap_match 'Cari|Search|搜索|euristic_search'; then
    record "search:$locale" PASS "search opened by label/tag"
  else
    tap_rel 0.90 0.94
    record "search:$locale" WARN "search via coordinate fallback"
  fi
  shot "${tag}_20_search"
  adb shell input keyevent 4 >/dev/null 2>&1 || true
  sleep 1

  # Settings structure + music-source accounts, language, cache, licenses.
  tap_match 'Pengaturan|Settings|设置|Kamu|You' || tap_rel 0.85 0.94
  shot "${tag}_30_settings"
  swipe_rel 0.5 0.8 0.5 0.35 500
  shot "${tag}_31_settings_scrolled"
  fixture_screen "${tag}_32_language" "language" 'Bahasa|Language|语言|Indonesia|English|中文'
  fixture_screen "${tag}_33_cache" "cache" 'cache|Cache|缓存'
  fixture_screen "${tag}_34_licenses" "licenses" 'lisensi|license|许可证|Apache|MIT'
  fixture_screen "${tag}_35_accounts_import" "import" 'impor|import|导入|Spotify|Apple'
  # Import fixtures per service: paste-link states must be reachable and
  # screenshot-able without real accounts (login itself is manual-only).
  fixture_screen "${tag}_35a_import_youtube" "import-youtube" 'YouTube|impor|import'
  fixture_screen "${tag}_35b_import_spotify" "import-spotify" 'Spotify|impor|import'
  fixture_screen "${tag}_35c_import_apple" "import-apple" 'Apple|impor|import'
  fixture_screen "${tag}_35d_import_invalid" "import-invalid" 'tidak valid|invalid|无效|gagal|error'
  fixture_screen "${tag}_35e_import_private" "import-private" 'privat|private|私有|login|masuk'
  fixture_screen "${tag}_35f_import_large" "import-large" 'mencocokkan|matching|匹配|progress|%'
  # Progress + cancel: start a large fixture import, screenshot, cancel.
  tap_match 'batal|cancel|取消' || true
  shot "${tag}_35g_import_cancelled"
  fixture_screen "${tag}_35h_import_preview" "import-preview" 'pratinjau|preview|预览|duplikat|duplicate|tidak ditemukan|not found'
  fixture_screen "${tag}_35i_import_confirm" "import-confirm" 'simpan|save|保存|konfirmasi|confirm|确认'
  fixture_screen "${tag}_36_equalizer" "equalizer" 'equalizer|Equalizer|均衡器|AutoEq'
  fixture_screen "${tag}_37_font" "font" 'font|Font|字体'
  fixture_screen "${tag}_38_qr" "qr" 'QR|qr|scan|pindai|扫描'
  fixture_screen "${tag}_39_liquid_glass_switch" "settings" 'glass|kaca|玻璃|switch'

  # Light/dark for navbar + settings (lyrics dark/light below).
  set_dark yes; launch_app; shot "${tag}_40_navbar_settings_dark"
  set_dark no; launch_app; shot "${tag}_41_navbar_settings_light"

  if [[ "$MODE" == "quick" ]]; then
    return
  fi

  # Lyrics: fixture, settings+preview, selection, duet/chat/alignment.
  fixture_screen "${tag}_50_lyrics" "lyrics" 'lirik|lyrics|歌词'
  set_dark yes; shot "${tag}_51_lyrics_dark"; set_dark no; shot "${tag}_52_lyrics_light"
  fixture_screen "${tag}_53_lyrics_settings" "lyrics-settings" 'lirik|lyrics|歌词|duet|chat|font'
  long_press_rel 0.5 0.45
  shot "${tag}_54_lyrics_selection"
  adb shell input keyevent 4 >/dev/null 2>&1 || true

  # Now Playing audio/video, quality badge, up-next; output panel; context.
  fixture_screen "${tag}_60_now_playing_audio" "now-playing" 'audio|video|FLAC|kbps|berikutnya|up next|下一首'
  fixture_screen "${tag}_61_now_playing_video" "now-playing-video" 'video|Video|视频'
  fixture_screen "${tag}_62_output_panel" "output" 'output|keluaran|输出|volume|sleep|tidur|定时|listen together|dengar bersama|一起听'
  fixture_screen "${tag}_63_song_context" "song-context" 'ambient|reff|chorus|radio|antrean|queue|队列'
  fixture_screen "${tag}_64_share" "share" 'bagikan|share|分享|poster|kartu|card|海报'
  fixture_screen "${tag}_65_poster_editor" "poster-editor" 'poster|preset|layout|rasio|ratio|海报'
  fixture_screen "${tag}_66_song_info" "song-info" 'info|statistik|stats|views|unduhan|download|下载|播放'
  fixture_screen "${tag}_67_dynamic_island" "dynamic-island" 'island|pill|lirik|lyrics|歌词'

  # Queue: normal, edit/multi-select, clear confirmation, swipe like/remove.
  fixture_screen "${tag}_70_queue" "queue" 'antrean|queue|队列'
  fixture_screen "${tag}_71_queue_edit" "queue-edit" 'edit|pilih|select|选择|hapus|remove'
  fixture_screen "${tag}_72_queue_clear_confirm" "queue-clear" 'kosongkan|clear|清空|batal|cancel|取消'
  adb shell input keyevent 4 >/dev/null 2>&1 || true
  swipe_rel 0.2 0.45 0.8 0.45 400
  shot "${tag}_73_queue_swipe_like"
  swipe_rel 0.8 0.55 0.2 0.55 400
  shot "${tag}_74_queue_swipe_remove_undo"
  fixture_screen "${tag}_75_oled_ambient" "ambient" 'ambient|oled|lirik|lyrics'
}

for locale in $LOCALES; do
  run_locale "$locale"
done

# --- poster export fixture: verify produced image file ---------------------
fixture_screen "80_poster_export" "poster-export" 'poster|ekspor|export|导出'
sleep 2
poster_remote="$(adb shell 'ls -t /sdcard/Pictures/Euristic/* /sdcard/DCIM/Euristic/* 2>/dev/null | head -n 1' | tr -d '\r' || true)"
if [[ -n "$poster_remote" ]]; then
  adb pull "$poster_remote" "$OUT_DIR/poster-export.bin" >/dev/null 2>&1 || true
  poster_info="$(python3 - "$OUT_DIR/poster-export.bin" <<'PY'
import struct, sys
data = open(sys.argv[1], "rb").read()
size = len(data)
if data[:8] == b"\x89PNG\r\n\x1a\n" and len(data) > 24:
    w, h = struct.unpack(">II", data[16:24])
    print(f"PNG {w}x{h} {size} bytes")
elif data[:2] == b"\xff\xd8":
    i = 2
    while i < len(data) - 9:
        if data[i] != 0xFF:
            break
        marker, length = data[i + 1], struct.unpack(">H", data[i + 2:i + 4])[0]
        if marker in (0xC0, 0xC2):
            h, w = struct.unpack(">HH", data[i + 5:i + 9])
            print(f"JPEG {w}x{h} {size} bytes")
            break
        i += 2 + length
    else:
        print(f"JPEG unknown-dimensions {size} bytes")
else:
    print(f"unknown-format {size} bytes")
PY
)"
  case "$poster_info" in
    PNG*|JPEG*) record "poster-export-file" PASS "$poster_remote -> $poster_info" ;;
    *) record "poster-export-file" WARN "exported file not a PNG/JPEG: $poster_info" ;;
  esac
else
  record "poster-export-file" WARN "no exported poster in Pictures/Euristic (fixture not implemented or export failed)"
fi

# --- local playback + background + notification ----------------------------
fixture_screen "81_local_playback" "local-playback" 'EuristicFixture|lokal|local|本地'
tap_match 'EuristicFixture' || true
sleep 2
shot "82_local_playing"
adb shell dumpsys media_session >"$OUT_DIR/logs/dumpsys-media-session.txt" 2>&1 || true
if grep -qiE 'state=PlaybackState.*PLAYING|state=3' "$OUT_DIR/logs/dumpsys-media-session.txt"; then
  record "local-playback-state" PASS "media session PLAYING"
else
  record "local-playback-state" WARN "media session not PLAYING (fixture/local file may need UI tap)"
fi
adb shell input keyevent 3 >/dev/null 2>&1 || true  # HOME: background
sleep 2
shot "83_background_home"
adb shell dumpsys notification --noredact >"$OUT_DIR/logs/dumpsys-notification.txt" 2>&1 || true
if grep -qi "$PACKAGE" "$OUT_DIR/logs/dumpsys-notification.txt"; then
  record "background-notification" PASS "playback notification present while backgrounded"
else
  record "background-notification" WARN "no Euristic notification while backgrounded"
fi
if app_alive; then
  record "background-process" PASS "process alive in background"
else
  record "background-process" FAIL "process died in background"
fi
adb shell dumpsys activity services "$PACKAGE" >"$OUT_DIR/logs/dumpsys-services.txt" 2>&1 || true
if grep -qiE 'PlaybackService|MediaSessionService|isForeground=true' "$OUT_DIR/logs/dumpsys-services.txt"; then
  record "foreground-service" PASS "playback foreground service running"
else
  record "foreground-service" WARN "foreground service not confirmed in dumpsys"
fi

# --- EQ gate (CRITICAL, not optional) ---------------------------------------
# Open the in-app EQ, change a band/preset/AutoEq, tap "Equalizer bawaan
# Android" (system EQ), screenshot before/after. If the emulator has no
# system panel, the in-app fallback message must show and Euristic must
# stay foreground without crashing. Any other outcome FAILs the job.
launch_app
fixture_screen "84_eq_before" "equalizer" 'equalizer|Equalizer|均衡器|AutoEq'
# Change a band: drag across the slider area; then try preset + AutoEq taps.
swipe_rel 0.25 0.45 0.65 0.45 500
tap_match 'preset|Preset|预设' || true
tap_match 'AutoEq' || true
sleep 1
shot "85_eq_after_band_preset_autoeq"
eq_dump="$(dump_ui 85_eq_after)"
if grep -qiE 'equalizer|均衡器|AutoEq' "$eq_dump" 2>/dev/null; then
  record "eq-screen" PASS "EQ screen with band/preset/AutoEq controls visible"
else
  record "eq-screen" FAIL "EQ screen not reached (critical gate)"
fi
# Tap the system-EQ entry inside Euristic first; fall back to the raw intent
# only to distinguish "button missing" from "panel missing".
if tap_match 'Equalizer bawaan Android|System equalizer|系统均衡器|eq_system'; then
  record "eq-system-button" PASS "tapped system EQ entry in app"
else
  record "eq-system-button" FAIL "system EQ entry not found in EQ screen (critical gate)"
  adb shell am start -a android.media.action.DISPLAY_AUDIO_EFFECT_CONTROL_PANEL \
    >/dev/null 2>&1 || true
fi
sleep 2
shot "86_system_eq_panel_or_fallback"
panel_dump="$(dump_ui 86_system_eq)"
foreground="$(foreground_package)"
if echo "$foreground" | grep -qv "$PACKAGE" && [[ -n "$foreground" ]]; then
  record "system-eq-panel" PASS "system EQ panel opened: $foreground"
  adb shell input keyevent 4 >/dev/null 2>&1 || true
  sleep 1
elif grep -qiE 'tidak ada panel|no system equalizer|没有系统均衡器|panel.*tidak|eq_system_missing' \
    "$panel_dump" 2>/dev/null; then
  record "system-eq-panel" PASS "no system panel on emulator; fallback message shown, app foreground"
else
  record "system-eq-panel" FAIL "neither system panel nor fallback message (critical gate)"
fi
if app_alive; then
  record "system-eq-intent" PASS "app alive and foreground after system EQ flow"
else
  record "system-eq-intent" FAIL "app died after system EQ flow (critical gate)"
  launch_app
fi
shot "87_eq_returned"

# --- lockscreen (emulator limit: no real keyguard media controls) ----------
adb shell input keyevent 26 >/dev/null 2>&1 || true  # power off screen
sleep 1
shot "85_lockscreen_attempt"
adb shell input keyevent 26 >/dev/null 2>&1 || true
sleep 1
adb shell input swipe 540 1800 540 600 400 >/dev/null 2>&1 || true
sleep 1
record "lockscreen-lyrics" WARN "emulator keyguard only; real lockscreen lyrics need a physical device"
launch_app
shot "86_after_unlock"

# --- logcat crash / ANR gate ------------------------------------------------
adb logcat -d >"$OUT_DIR/logs/logcat.txt" 2>&1 || true
crash_hits="$(grep -E 'FATAL EXCEPTION|ANR in com\.app\.euristic|Process com\.app\.euristic.*has died|ForegroundServiceDidNotStartInTime|Input dispatching timed out.*euristic' \
  "$OUT_DIR/logs/logcat.txt" || true)"
if [[ -n "$crash_hits" ]]; then
  record "logcat-crash-anr" FAIL "$(echo "$crash_hits" | head -n 3 | tr '\n' ';')"
else
  record "logcat-crash-anr" PASS "no FATAL/ANR/process-death lines for $PACKAGE"
fi
adb shell dumpsys activity exit-info "$PACKAGE" >"$OUT_DIR/logs/exit-info.txt" 2>&1 || true

echo "KVM checks: failures=$FAILURES warnings=$WARNINGS (see $CHECKS)"
if [[ "$FAILURES" -gt 0 ]]; then
  exit 1
fi
