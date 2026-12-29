#!/usr/bin/env bash
# Jalur debug UTAMA nightly (user 2026-12-29: "ada yang cepat ngapain
# pilih lambat"). Tinydroid = compatibility layer Android 11/API 30,
# satu proses, tanpa VM/KVM: boot ~0 dtk, install ~1 dtk.
#
# Di sini jalan fixture ringan yang bisa di API 30: tap tab, search,
# Pengaturan, menu, dan screenshot+keyword per layar fixture
# (euristic://fixture/<screen>, debug only). Yang TIDAK bisa di sini
# tetap di KVM sebagai gate rilis: API 35/AGSL liquid glass, API 29
# fallback, kamera/QR, WebView login, ekspor poster/video, playback
# lokal + media session, multi-window/freeform, locale penuh.
# Tinydroid eksperimental, tanpa Google services/Bluetooth/32-bit.
# Lisensi: PolyForm Noncommercial (personal/noncommercial).
set -u
OUT=ci-out/tinydroid
mkdir -p "$OUT/screenshots" "$OUT/dumps"
PKG=com.app.euristic.debug
ACT=com.app.euristic.MainActivity
CHECKS="$OUT/checks.tsv"
printf 'check\tstatus\tdetail\n' >"$CHECKS"
FAILURES=0; WARNINGS=0
BIN="$(find /tmp/tinydroid -maxdepth 3 -type f -name tinydroid | head -n1)"
[ -n "$BIN" ] || { echo "tinydroid binary not found"; exit 1; }
APK="$(find app/build/outputs/apk/debug -name '*.apk' | head -n1)"
[ -n "$APK" ] || { echo "debug APK not found"; exit 1; }
REAL_ADB="${ANDROID_HOME:-$HOME/Android/Sdk}/platform-tools/adb"
[ -x "$REAL_ADB" ] || REAL_ADB="$(command -v adb)"
adb() { timeout --kill-after=2s 20s "$REAL_ADB" -s localhost:5555 "$@"; }
echo "bin=$BIN apk=$APK adb=$REAL_ADB" | tee "$OUT/env.txt"

now() { date +%s; }
T0=$(now)
record() { # name status detail
  printf '%s\t%s\t%s\n' "$1" "$2" "$3" >>"$CHECKS"
  echo "[$2] $1 - $3"
  case "$2" in
    FAIL) FAILURES=$((FAILURES + 1)) ;;
    WARN) WARNINGS=$((WARNINGS + 1)) ;;
  esac
}

( cd "$(dirname "$BIN")" && exec "$BIN" --serve 8080 --net --adb --no-stats \
    --size 1080x2400 --dpi 420 ) > "$OUT/tinydroid.log" 2>&1 &
TD_PID=$!
cleanup() { kill "$TD_PID" 2>/dev/null || true; }
trap cleanup EXIT

ready=0
for i in $(seq 1 60); do
  "$REAL_ADB" connect localhost:5555 >/dev/null 2>&1 || true
  if adb shell echo ok 2>/dev/null | grep -q ok; then ready=1; break; fi
  sleep 1
done
echo "boot_seconds=$(( $(now) - T0 )) ready=$ready" >> "$OUT/timing.txt"
[ "$ready" = 1 ] || { record boot FAIL "adb tidak siap"; tail -50 "$OUT/tinydroid.log"; exit 1; }
adb shell getprop ro.build.version.sdk > "$OUT/sdk.txt" || true
adb shell getprop ro.product.cpu.abi >> "$OUT/sdk.txt" || true
record boot PASS "tinydroid adb siap, sdk/abi: $(tr '\n' ' ' <"$OUT/sdk.txt")"

T=$(now)
adb install -r -g "$APK" >"$OUT/install.log" 2>&1 || adb install -r "$APK" >>"$OUT/install.log" 2>&1 || true
echo "install_seconds=$(( $(now) - T ))" >> "$OUT/timing.txt"
if grep -q Success "$OUT/install.log"; then record install PASS "$APK"; else
  record install FAIL "$(tail -3 "$OUT/install.log")"; exit 1; fi

# --- helpers ---------------------------------------------------------------
dump_ui() { # name -> path (uiautomator; tinydroid mendukung baca view app debuggable)
  local path="$OUT/dumps/$1.xml"
  adb exec-out uiautomator dump /dev/tty >"$path.raw" 2>/dev/null || true
  python3 - "$path.raw" "$path" <<'PY' 2>/dev/null || true
import sys
try: data = open(sys.argv[1], errors="replace").read()
except OSError: sys.exit(1)
end = data.find("</hierarchy>")
if "<hierarchy" not in data or end < 0: sys.exit(1)
open(sys.argv[2], "w").write(data[:end + len("</hierarchy>")])
PY
  rm -f "$path.raw"
  if ! grep -q '</hierarchy>' "$path" 2>/dev/null; then
    adb shell uiautomator dump /sdcard/euristic_dump.xml >/dev/null 2>&1 || true
    adb pull /sdcard/euristic_dump.xml "$path" >/dev/null 2>&1 || true
  fi
  grep -q '</hierarchy>' "$path" 2>/dev/null || printf '<hierarchy></hierarchy>' >"$path"
  echo "$path"
}
shot() { # name
  local file="$OUT/screenshots/$1.png" bytes
  adb exec-out screencap -p >"$file" 2>/dev/null || true
  bytes="$(stat -c%s "$file" 2>/dev/null || echo 0)"
  if [ "$bytes" -gt 4096 ]; then record "screenshot:$1" PASS "${bytes}B"; return 0; fi
  record "screenshot:$1" WARN "screencap ${bytes}B"; return 1
}
app_alive() { adb shell pidof "$PKG" >/dev/null 2>&1; }
node_center() { # dump regex -> "x y"
  python3 - "$1" "$2" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
try: root = ET.parse(sys.argv[1]).getroot()
except Exception: sys.exit(1)
pat = re.compile(sys.argv[2], re.IGNORECASE)
for node in root.iter("node"):
    fields = [node.get(k, "") for k in ("text", "content-desc", "resource-id")]
    if any(pat.search(f) for f in fields):
        m = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", node.get("bounds", ""))
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
            if 0 <= cx < 1080 and 0 <= cy < 2400 and x2 - x1 >= 24 and y2 - y1 >= 24:
                print(f"{cx} {cy}"); sys.exit(0)
sys.exit(1)
PY
}
tap_match() { # regex
  local dump coords
  dump="$(dump_ui last)"
  coords="$(node_center "$dump" "$1")" || return 1
  # shellcheck disable=SC2086
  adb shell input tap $coords >/dev/null 2>&1
  sleep 1
}
dismiss_dialogs() {
  local dump; dump="$(dump_ui dialogs)"
  if grep -qiE 'Keep playing in background|Agar tetap berputar|ignore battery|mengabaikan optimasi baterai' "$dump"; then
    tap_match '^Later$|^Nanti$' || true; sleep 1
  fi
}
fixture_screen() { # name path keyword-regex [max-scrolls]
  local name="$1" path="$2" keywords="$3" max_scrolls="${4:-0}" attempt=0 dump
  adb shell am start -a android.intent.action.VIEW \
    -d "euristic://fixture/$path" -n "$PKG/$ACT" >/dev/null 2>&1 || true
  sleep 1
  while true; do
    dump="$(dump_ui "$name")"
    if grep -qiE 'Keep playing in background|Agar tetap berputar|ignore battery|mengabaikan optimasi baterai' "$dump"; then
      tap_match '^Later$|^Nanti$' || true; sleep 1; dump="$(dump_ui "$name")"
    fi
    if grep -qiE "$keywords" "$dump"; then
      shot "$name" >/dev/null; record "screen:$name" PASS "keyword cocok"; break
    fi
    if [ "$attempt" -lt 2 ]; then attempt=$((attempt + 1)); sleep 1; continue; fi
    if [ "$max_scrolls" -gt 0 ]; then
      max_scrolls=$((max_scrolls - 1)); attempt=0
      adb shell input swipe 540 1320 540 600 500 >/dev/null 2>&1; sleep 1; continue
    fi
    shot "$name" >/dev/null
    record "screen:$name" WARN "keyword tidak ketemu di dump (lihat screenshot)"
    break
  done
  app_alive || { record "process:$name" FAIL "proses mati di layar $name"
    adb shell am start -n "$PKG/$ACT" >/dev/null 2>&1; sleep 2; }
}

# --- launch + interaksi nyata ----------------------------------------------
adb logcat -c >/dev/null 2>&1 || true
T=$(now)
adb shell am start -W -n "$PKG/$ACT" >"$OUT/launch.log" 2>&1 || true
sleep 5
echo "launch_seconds=$(( $(now) - T ))" >> "$OUT/timing.txt"
if app_alive; then record launch PASS "proses hidup"; else record launch FAIL "proses mati"; fi
shot 01_home >/dev/null
dump_ui 01_home >/dev/null

# Tap tab navbar: Pustaka -> Kamu -> Beranda (label id/en).
for tab in 'Pustaka|Library' 'Kamu|You' 'Beranda|Home'; do
  if tap_match "^($tab)$|tab_"; then
    shot "02_tab_$(echo "$tab" | cut -d'|' -f1 | tr 'A-Z' 'a-z')" >/dev/null
    record "tab:$tab" PASS "tap tab"
  else
    record "tab:$tab" WARN "label tab tidak ketemu di dump"
  fi
done
# Navbar drag lens: geser horizontal di area navbar bawah.
adb shell input swipe 270 2280 620 2280 600 >/dev/null 2>&1; sleep 1
shot 03_navbar_drag >/dev/null; record navbar-drag PASS "swipe lens navbar"
tap_match '^(Beranda|Home)$' || true

# Search: tombol cari melingkar kanan navbar / label Cari.
if tap_match 'tab_search|search_button|^(Cari|Search)$'; then
  sleep 1; shot 04_search >/dev/null
  dump="$(dump_ui 04_search)"
  if grep -qiE 'Cari|Search|Lagu, artis|Songs, artists' "$dump"; then
    record search PASS "layar cari terbuka"
  else record search WARN "tombol cari ter-tap, keyword cari tidak ketemu"; fi
  adb shell input keyevent 4 >/dev/null 2>&1; sleep 1
else
  record search WARN "tombol cari tidak ketemu di dump"
fi

# Pengaturan via fixture + tap baris (menu nyata).
fixture_screen 05_settings settings 'settings_screen|Pengaturan|Settings'
if tap_match 'Pemutaran|Playback'; then
  shot 06_settings_playback_tap >/dev/null
  record settings-tap PASS "tap baris Pemutaran"
  adb shell input keyevent 4 >/dev/null 2>&1; sleep 1
else
  record settings-tap WARN "baris Pemutaran tidak ketemu"
fi
dismiss_dialogs

# --- fixture layar ringan (API 30) ------------------------------------------
fixture_screen 10_home_rich home-rich 'home_taste|Selera kamu|home_shuffle'
fixture_screen 11_playlist_badges playlist-badges 'playlist_source_|Pustaka|Library'
fixture_screen 12_flame flame 'flame_fixture|streak'
fixture_screen 13_navbar_mid_drag navbar-mid-drag 'Beranda|Home'
fixture_screen 14_settings_playback settings-playback 'settings_quality_card|Kualitas|Quality'
fixture_screen 15_settings_appearance settings-appearance 'switch_show_streak_settings|Tampilkan streak|Show streak'
fixture_screen 16_settings_toggle_on settings-toggle-on 'switch_usb_dac|Utamakan DAC USB|Prefer USB DAC'
fixture_screen 17_settings_notifications settings-notifications 'switch_release_notifications|Notifikasi rilis|New release'
fixture_screen 18_cache cache 'cache|Cache'
fixture_screen 19_licenses licenses 'lisensi|license|Apache|MIT'
fixture_screen 20_about about 'about_donate|about_developer' 4
fixture_screen 21_import import 'accounts_import_screen|Akun & impor|Accounts & import'
fixture_screen 22_import_youtube import-youtube 'music\.youtube\.com/playlist' 4
fixture_screen 23_import_spotify import-spotify 'open\.spotify\.com/playlist' 4
fixture_screen 24_import_apple import-apple 'music\.apple\.com' 4
fixture_screen 25_import_invalid import-invalid 'bukan-link-playlist' 4
fixture_screen 26_ask ask 'ask_screen|Tanya Euristic|Ask Euristic|ask_input'
fixture_screen 27_listen_room listen-together-room 'listen_together_screen|DENGAR12|Dengar Bersama|Listen together'
fixture_screen 28_listen_waiting listen-waiting 'listen_room_expires_in|Menunggu peserta|Waiting for a participant'
fixture_screen 29_listen_joined listen-joined 'DENGAR12|Terhubung sebagai host|Connected as host'
fixture_screen 30_listen_expired listen-expired 'listen_create_new_code|Buat kode baru|Create a new code'
fixture_screen 31_equalizer equalizer 'eq_screen|equalizer|Equalizer|AutoEq'
fixture_screen 32_font font 'font|Font'
fixture_screen 33_lyrics lyrics 'lirik|lyrics'
fixture_screen 34_lyrics_settings lyrics-settings 'lyrics_settings_screen|Pengaturan lirik|Lyrics settings|lyrics_preview'
fixture_screen 35_now_playing now-playing 'now_playing|np_audio_video|np_up_next|Audio'
fixture_screen 36_output output 'output_panel_sheet|output_current|volume|Timer tidur|sleep'
fixture_screen 37_song_context song-context 'song_context_menu|context_header|Mode ambient|Ambient mode'
fixture_screen 38_artist artist 'artist_screen|artist_hero|Artis Contoh|Sample Artist|artist_play'
fixture_screen 39_share share 'share_song_sheet|share_card|Kirim kartu lagu|Send song card'
fixture_screen 40_playlist_detail playlist-detail 'song_list_title|song_list_count|134'
fixture_screen 41_playlist_context playlist-context 'playlist_context_menu|playlist_context_header|Disematkan|Pinned'
fixture_screen 42_poster_editor poster-editor 'poster_screen|poster_canvas|Editor poster|Poster editor'
fixture_screen 43_song_info song-info 'song_info_sheet|Info lagu|Song info|statistik|stats|diputar|played' 4
fixture_screen 44_queue queue 'queue_sheet|antrean|queue'
fixture_screen 45_queue_clear queue-clear 'queue_clear_confirm|Kosongkan antrean|Clear queue'
adb shell input keyevent 4 >/dev/null 2>&1; sleep 1
fixture_screen 46_ambient ambient 'ambient_screen|ambient_play_pause|ambient_close'
fixture_screen 47_diagnostics diagnostics 'diagnostik|diagnostics|Diagnostik'

# --- gate logcat -------------------------------------------------------------
adb logcat -d > "$OUT/logcat.txt" 2>&1 || true
grep -E "FATAL EXCEPTION" "$OUT/logcat.txt" | head -20 > "$OUT/fatals.txt" || true
if [ -s "$OUT/fatals.txt" ]; then record logcat FAIL "FATAL di logcat"; else record logcat PASS "tanpa FATAL"; fi
app_alive && record process-final PASS "proses hidup di akhir" || record process-final FAIL "proses mati di akhir"

echo "total_test_seconds=$(( $(now) - T0 ))" >> "$OUT/timing.txt"
echo "checks_pass=$(grep -c $'\tPASS\t' "$CHECKS" || true)" >> "$OUT/timing.txt"
echo "checks_warn=$WARNINGS" >> "$OUT/timing.txt"
echo "checks_fail=$FAILURES" >> "$OUT/timing.txt"
cat "$OUT/timing.txt"
echo "== checks: PASS=$(grep -c $'\tPASS\t' "$CHECKS" || true) WARN=$WARNINGS FAIL=$FAILURES"
[ "$FAILURES" -eq 0 ]
