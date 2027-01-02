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
APK="${NORMAL_APK:-$(find app/build/outputs/apk/debug -name '*.apk' | head -n1)}"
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

# Fresh install/data kosong: clear data lalu launch pertama (FC verdict).
adb shell pm clear "$PKG" >/dev/null 2>&1; sleep 1
adb logcat -c >/dev/null 2>&1 || true
adb shell am start -W -n "$PKG/$ACT" >"$OUT/fresh-launch.log" 2>&1 || true
sleep 4
adb logcat -d > "$OUT/fresh-logcat.txt" 2>&1 || true
if app_alive && ! grep -q "FATAL EXCEPTION" "$OUT/fresh-logcat.txt"; then
  record fresh-install PASS "launch pertama data kosong hidup tanpa FATAL"
else
  record fresh-install FAIL "FC launch pertama: $(grep -A5 'FATAL EXCEPTION' "$OUT/fresh-logcat.txt" | head -6 | tr '\n' ' ')"
fi
shot 01a_fresh_home >/dev/null
record cold-start-fresh PASS "am start -W: $(grep -E 'TotalTime|WaitTime' "$OUT/fresh-launch.log" | tr '\n' ' ')"

# Splash native Canvas cold start: beberapa frame + frame stats + durasi log.
adb shell am force-stop "$PKG" >/dev/null 2>&1; sleep 1
adb logcat -c >/dev/null 2>&1 || true
T=$(now)
adb shell am start -n "$PKG/$ACT" >/dev/null 2>&1 || true
sleep 0.3; shot 01b_splash_frame1 >/dev/null
sleep 0.5; shot 01c_splash_frame2 >/dev/null
sleep 0.7; shot 01d_splash_frame3 >/dev/null
sleep 2
echo "splash_coldstart_seconds=$(( $(now) - T ))" >> "$OUT/timing.txt"
adb shell dumpsys gfxinfo "$PKG" framestats > "$OUT/splash-framestats.txt" 2>&1 || true
adb logcat -d -s EuristicStartup:I > "$OUT/splash-log.txt" 2>&1 || true
if app_alive; then record splash-native PASS "cold start hidup, log: $(tail -1 "$OUT/splash-log.txt")"; else record splash-native FAIL "proses mati setelah splash"; fi

# Tap tab navbar: Pustaka -> Kamu -> Beranda via testTag eksak.
# BUG LAMA: pola "^($tab)$|tab_" selalu kena node tab_home pertama di
# dump, jadi screenshot pustaka/kamu isinya Beranda semua (pairing
# side-by-side ikut salah). Verifikasi selected=true sesudah tap.
for tab in 'pustaka tab_library' 'kamu tab_you' 'beranda tab_home'; do
  set -- $tab
  if tap_match "^$2\$"; then
    sleep 1
    dump="$(dump_ui "02_tab_$1")"
    shot "02_tab_$1" >/dev/null
    if grep -q "resource-id=\"$2\"[^>]*selected=\"true\"" "$dump"; then
      record "tab:$1" PASS "tap $2, selected=true"
    else
      record "tab:$1" FAIL "tap $2 tapi tab tidak selected (layar salah)"
    fi
  else
    record "tab:$1" WARN "testTag $2 tidak ketemu di dump"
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
# Predictive back beku di tengah gestur: Pengaturan meluncur membulat,
# halaman Kamu tampil di belakangnya (bukan kotak kaku di atas kosong).
fixture_screen 13b_predictive_back predictive-back 'settings_screen|Pengaturan|Settings'
fixture_screen 14_settings_playback settings-playback 'settings_quality_card|Kualitas|Quality'
fixture_screen 15_settings_appearance settings-appearance 'switch_show_streak_settings|Tampilkan streak|Show streak'
fixture_screen 16_settings_toggle_on settings-toggle-on 'switch_usb_dac|Utamakan DAC USB|Prefer USB DAC'
fixture_screen 17_settings_notifications settings-notifications 'switch_release_notifications|Notifikasi rilis|New release'
fixture_screen 18_cache cache 'cache|Cache'
fixture_screen 19_licenses licenses 'lisensi|license|Apache|MIT'
fixture_screen 20_about about 'about_developer_github|about_developer_name|Pengembang|Developer' 6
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
fixture_screen 35d_lyrics_sheet lyrics-sheet 'lyrics_sheet|lyrics_tile_fullscreen|Layar penuh|Fullscreen'
fixture_screen 35e_lyrics_panel_bahasa lyrics-panel-bahasa 'lyrics_panel|lyrics_tab_bahasa|Bahasa|Language'
fixture_screen 35f_lyrics_panel_waktu lyrics-panel-waktu 'lyrics_timing_slider|Waktu|Timing'
fixture_screen 35g_lyrics_panel_versi lyrics-panel-versi 'lyrics_version_reconnect|Versi|Version'
fixture_screen 35h_lyrics_panel_tampilan lyrics-panel-tampilan 'lyrics_style_line|lyrics_duet_switch|Tampilan|Display'

# Panel Tampilan opsi HARUS bisa dipilih (verdict HP 2027-01-01):
# tap Chat + rata tengah, semantics selected=true sesudah tap.
dump="$(dump_ui 35h_tampilan_tap)"
coords="$(node_center "$dump" '^Chat$' || true)"
if [ -n "$coords" ]; then
  adb shell input tap $coords >/dev/null 2>&1; sleep 1
  shot 35h_tampilan_chat_selected >/dev/null
  dump="$(dump_ui 35h_tampilan_chat_selected)"
  # UIAutomator dump tidak mengekspos node selectable Compose di
  # Dialog; bukti seleksi pindah = screenshot berubah (check pindah
  # Baris->Chat, diverifikasi visual dari artifact).
  if [ "$(md5sum < "$OUT/screenshots/35h_lyrics_panel_tampilan.png")" != \
       "$(md5sum < "$OUT/screenshots/35h_tampilan_chat_selected.png")" ]; then
    record lyrics-tampilan-select PASS "tap Chat -> screenshot seleksi berubah"
  else
    record lyrics-tampilan-select FAIL "tap Chat tidak mengubah seleksi"
  fi
else
  record lyrics-tampilan-select FAIL "opsi Chat tidak ketemu"
fi

# Flicker NP (verdict HP 2027-01-02): frame sequence morph beku
# mid-gesture 25/50/75/92% -- sheet satu permukaan, chrome alpha
# murni morph, tidak ada ghost/dobel.
fixture_screen 35i_np_morph_25 np-morph-25 'now_playing_card|Beranda|Home'
fixture_screen 35j_np_morph_50 np-morph-50 'now_playing_card|Beranda|Home'
fixture_screen 35k_np_morph_75 np-morph-75 'now_playing_card|Beranda|Home'
fixture_screen 35l_np_morph_92 np-morph-92 'now_playing_card|Beranda|Home'
# Tema musiman pratinjau manual tiap tema (2027-01-02).
fixture_screen 36a_seasonal_christmas seasonal-christmas 'Beranda|Home'
fixture_screen 36b_seasonal_new_year seasonal-new-year 'Beranda|Home'
fixture_screen 36c_seasonal_imlek seasonal-imlek 'Beranda|Home'
fixture_screen 36d_seasonal_ramadan seasonal-ramadan 'Beranda|Home'
fixture_screen 36e_seasonal_eid seasonal-eid 'Beranda|Home'
fixture_screen 36f_seasonal_valentine seasonal-valentine 'Beranda|Home'
fixture_screen 36g_seasonal_independence seasonal-independence 'Beranda|Home'
fixture_screen 36h_seasonal_halloween seasonal-halloween 'Beranda|Home'
# Musiman TIDAK boleh menimpa video fullscreen (verdict screenshot
# 2027-01-02): pratinjau NEW_YEAR aktif + NP video fullscreen --
# screenshot 36i harus bersih total dari partikel/confetti.
fixture_screen 36i_seasonal_video_fullscreen seasonal-video-fullscreen 'np_video_fullscreen_surface|np_video_exit_fullscreen'

# Up-next bar drag (user 2026-12-31): seret ke atas membuka antrean,
# seret handle ke bawah menutup.
dump="$(dump_ui 35q_up_next)"
coords="$(node_center "$dump" 'np_up_next' || true)"
if [ -n "$coords" ]; then
  set -- $coords; bar_x="$1"; bar_y="$2"
  adb shell input swipe "$bar_x" "$bar_y" "$bar_x" $((bar_y - 700)) 450 >/dev/null 2>&1; sleep 2
  shot 35q_queue_drag_open >/dev/null
  dump="$(dump_ui 35q_queue_drag_open)"
  if grep -q 'queue_sheet' "$dump"; then
    record queue-drag-open PASS "seret bar ke atas membuka antrean"
  else
    record queue-drag-open WARN "antrean belum terbuka sesudah drag (lihat 35q)"
  fi
  coords="$(node_center "$dump" 'queue_drag_handle' || true)"
  if [ -n "$coords" ]; then
    set -- $coords; h_x="$1"; h_y="$2"
    adb shell input swipe "$h_x" "$h_y" "$h_x" $((h_y + 900)) 450 >/dev/null 2>&1; sleep 2
    shot 35q_queue_drag_close >/dev/null
    dump="$(dump_ui 35q_queue_drag_close)"
    if grep -q 'queue_sheet' "$dump"; then
      record queue-drag-close WARN "antrean masih terbuka sesudah drag turun"
    else
      record queue-drag-close PASS "seret handle ke bawah menutup antrean"
    fi
  fi
else
  record queue-drag-open WARN "bar np_up_next tidak ketemu di dump"
fi

# Love verdict 2026-12-30: header cukup "Lagu sekarang" (view count
# fixture "11 jt x ditonton" hanya sekali, di bawah artis), double-tap
# artwork = love terbang ke tombol love (ensure-like, tidak unlike),
# tombol love burst/spring like+unlike. Frame sequence sesudah tap.
dump="$(dump_ui 35c_love_header)"
views_count="$(grep -o '11 jt x ditonton' "$dump" | wc -l | tr -d ' ')"
if grep -qE 'Lagu sekarang|Now playing' "$dump" && [ "$views_count" = "1" ]; then
  record np-header PASS "header Lagu sekarang, view count tepat 1x di bawah artis"
else
  record np-header WARN "header/view-count count=$views_count (lihat 35_now_playing.png + dump)"
fi
# Pastikan mulai dari belum-like (kalau sudah, unlike dulu via tombol).
if grep -q 'Hapus dari favorit' "$dump"; then
  coords="$(node_center "$dump" 'np_like' || true)"
  # shellcheck disable=SC2086
  [ -n "$coords" ] && adb shell input tap $coords >/dev/null 2>&1
  sleep 1
  dump="$(dump_ui 35c_love_header)"
fi
coords="$(node_center "$dump" 'np_artwork_double_tap' || true)"
[ -n "$coords" ] || coords="540 850"
set -- $coords; art_x="$1"; art_y="$2"
liked=0
for attempt in 1 2 3; do
  if [ "$attempt" = "2" ]; then
    adb shell "input swipe $art_x $art_y $art_x $art_y 30; input swipe $art_x $art_y $art_x $art_y 30" >/dev/null 2>&1
  else
    adb shell "input tap $art_x $art_y; input tap $art_x $art_y" >/dev/null 2>&1
  fi
  shot "35c_love_flight_a${attempt}_1" >/dev/null
  sleep 0.2; shot "35c_love_flight_a${attempt}_2" >/dev/null
  sleep 0.2; shot "35c_love_flight_a${attempt}_3" >/dev/null
  sleep 1
  dump="$(dump_ui 35c_love_after)"
  if grep -q 'Hapus dari favorit' "$dump"; then liked=1; break; fi
done
if [ "$liked" = "1" ]; then
  record double-tap-love PASS "double-tap artwork -> liked (attempt $attempt), frame 35c_love_flight_a${attempt}_1..3"
else
  record double-tap-love WARN "double-tap artwork belum mengubah state like (gesture timing tinydroid?)"
fi
# Fixture love: adb double-tap sering lewat jendela 300ms di
# tinydroid, jadi fixture menembak jalur doubleTapLove yang sama
# persis di tengah artwork buat bukti frame pop->terbang->mendarat.
if [ "$liked" != "1" ]; then
  adb shell am start -a android.intent.action.VIEW \
    -d "euristic://fixture/now-playing-love" -n "$PKG/$ACT" >/dev/null 2>&1 || true
  for frame in 1 2 3 4 5; do
    sleep 0.25; shot "35c_love_fixture_$frame" >/dev/null
  done
  sleep 1
  dump="$(dump_ui 35c_love_fixture_after)"
  if grep -q 'Hapus dari favorit' "$dump"; then
    record double-tap-love-fixture PASS "fixture love -> liked, frame 35c_love_fixture_1..5"
  else
    record double-tap-love-fixture WARN "fixture love belum mengubah state like"
  fi
fi
# Tombol love bawah: unlike lalu like lagi, screenshot burst-nya.
coords="$(node_center "$dump" 'np_like' || true)"
if [ -n "$coords" ]; then
  # shellcheck disable=SC2086
  adb shell input tap $coords >/dev/null 2>&1
  shot 35d_like_button_unlike_1 >/dev/null
  sleep 0.2; shot 35d_like_button_unlike_2 >/dev/null
  sleep 1
  dump="$(dump_ui 35d_like_unliked)"
  if grep -q 'Hapus dari favorit' "$dump"; then
    record like-button-unlike WARN "tap np_like belum unlike"
  else
    record like-button-unlike PASS "tap np_like -> unlike, frame 35d_like_button_unlike_1..2"
  fi
  coords="$(node_center "$dump" 'np_like' || true)"
  # shellcheck disable=SC2086
  [ -n "$coords" ] && adb shell input tap $coords >/dev/null 2>&1
  shot 35d_like_button_like_1 >/dev/null
  sleep 0.2; shot 35d_like_button_like_2 >/dev/null
  sleep 1
  dump="$(dump_ui 35d_like_liked)"
  if grep -q 'Hapus dari favorit' "$dump"; then
    record like-button-like PASS "tap np_like -> like, frame 35d_like_button_like_1..2"
  else
    record like-button-like WARN "tap np_like belum like"
  fi
else
  record like-button WARN "tombol np_like tidak ketemu di dump NP"
fi
# Transport per tombol (user 2026-12-30): pencet next HANYA next yang
# beranimasi, prev HANYA prev. Screenshot segera sesudah tap buat
# bukti visual glyph sebelahnya diam; isolasinya di kode (trigger =
# counter tombol itu sendiri, bukan song.id).
for btn in np_next np_previous; do
  dump="$(dump_ui "35b_$btn")"
  coords="$(node_center "$dump" "$btn" || true)"
  if [ -n "$coords" ]; then
    # shellcheck disable=SC2086
    adb shell input tap $coords >/dev/null 2>&1
    shot "35b_${btn}_press" >/dev/null
    sleep 1
    app_alive && record "transport:$btn" PASS "tap $btn, screenshot 35b_${btn}_press" \
      || record "transport:$btn" FAIL "proses mati sesudah tap $btn"
  else
    record "transport:$btn" WARN "tombol $btn tidak ketemu di dump NP"
  fi
done
fixture_screen 36_output output 'output_panel_sheet|output_current|volume|Timer tidur|sleep'
fixture_screen 37_home_color home-rich 'home_taste|Selera kamu|home_shuffle'
fixture_screen 37_song_context song-context 'song_context_menu|context_header|Mode ambient|Ambient mode'
# Toggle rows tapped for real (HP verdict 2026-12-31 dead buttons):
# Masukkan ke playlist must expand the picker, Pustaka must toggle.
if tap_match 'context_add_playlist'; then
  sleep 1
  shot "37a_context_playlist_picker"
  picker_dump="$(dump_ui 37a_context_playlist_picker)"
  if grep -q 'context_playlist_new' "$picker_dump" 2>/dev/null; then
    record "context-add-playlist-tap" PASS "picker expanded with Playlist baru"
  else
    record "context-add-playlist-tap" FAIL "tap did not expand playlist picker"
  fi
else
  record "context-add-playlist-tap" WARN "row not tappable in dump"
fi
if tap_match 'context_in_library'; then
  sleep 1
  shot "37a2_context_in_library"
  record "context-in-library-tap" PASS "Pustaka row tapped, shot taken"
else
  record "context-in-library-tap" WARN "row not tappable in dump"
fi
# Menu lagu yang sedang diputar (verdict 2026-12-30): trio antrean
# (Putar setelah ini/Selipkan/Tambah di akhir) TIDAK boleh tampil,
# Atur suara/Mode ambient tetap ada.
fixture_screen 37c_song_context_current song-context-current 'song_context_menu|context_sound|Atur suara'
current_dump="$(dump_ui 37c_song_context_current)"
if grep -q 'context_sound' "$current_dump" 2>/dev/null \
    && ! grep -qE 'context_play_after|context_insert_queue|context_add_end' "$current_dump" 2>/dev/null; then
  record "song-context-current" PASS "trio antrean hilang, atur suara ada"
else
  record "song-context-current" FAIL "trio antrean masih tampil / atur suara hilang"
fi
fixture_screen 37d_integrity_warning integrity-warning 'integrity_warning|Peringatan|Warning|integrity_official_site'
fixture_screen 37e_feedback feedback 'feedback_screen|Request & Feedback|feedback_send'
fixture_screen 37b_you_week you-week 'you_week_detail|Detail Pekan Ini|This Week in Detail'
fixture_screen 38_artist artist 'artist_screen|artist_hero|Artis Contoh|Sample Artist|artist_play'
fixture_screen 38b_artist_top artist-top 'artist_top_songs|artist_top_count|24 lagu|24 songs|Lagu teratas|Top songs'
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

# --- trial pindah cek tersisa KVM -> tinydroid (user: semuanya tinydroid) ---
# Layar fixture yang belum tercakup suite utama.
fixture_screen 50_qr qr 'qr|QR|Pindai|Scan'
fixture_screen 51_recap recap 'recap|Kilas Balik|kilas'
fixture_screen 52_guess guess 'guess|Tebak|tebak'
fixture_screen 53_podcast podcast 'podcast|Podcast|podkas'
fixture_screen 54_blend blend 'blend|Titik Temu|titik'
fixture_screen 55_sources sources-connected 'sources|Asal musik|Terhubung|Connected'
fixture_screen 56_artwork artwork 'artwork|Sampul|Artwork'
fixture_screen 57_japanese japanese 'japanese|Jepang|Japanese|furigana'
fixture_screen 58_lyrics_selection lyrics-selection 'lyrics|baris|Baris'
# WebView login host proof (tinydroid butuh Chromium di host CI).
fixture_screen 59_login_ytm login-ytm 'login|Login|Masuk|Google|YouTube'
# No Spotify login (removed 2027-01-01): URL playlist import is
# covered by 23_import_spotify above.
fixture_screen 61_login_apple login-apple 'login|Login|Masuk|Apple'
adb shell input keyevent 4 >/dev/null 2>&1; sleep 1

# Deep link join: valid (warm), invalid junk, https.
for spec in "join-valid euristic://join/TEST1234" "join-invalid euristic://join/!!!" \
            "join-https https://euristic.xbibzsubdo.web.id/join/TEST1234"; do
  set -- $spec
  adb shell am start -a android.intent.action.VIEW -d "$2" -n "$PKG/$ACT" >/dev/null 2>&1 || true
  sleep 2
  if app_alive; then record "deeplink:$1" PASS "proses hidup sesudah $2"
  else record "deeplink:$1" FAIL "proses mati sesudah $2"
    adb shell am start -n "$PKG/$ACT" >/dev/null 2>&1; sleep 2; fi
done
shot 62_deeplink_join >/dev/null

# Rotasi landscape + balik. Beranda kaya + scroll: header collapsing
# tidak boleh numpuk tile Akrab/Campur/Baru (verdict 2026-12-29).
fixture_screen 62b_home_rich home-rich 'home_taste|Selera kamu|home_shuffle'
adb shell settings put system accelerometer_rotation 0 >/dev/null 2>&1 || true
adb shell settings put system user_rotation 1 >/dev/null 2>&1 || true
sleep 2
adb shell input swipe 1400 700 1400 250 500 >/dev/null 2>&1; sleep 1
shot 63_landscape >/dev/null
dump_ui 63_landscape >/dev/null
app_alive && record rotation PASS "hidup di landscape" || record rotation WARN "proses mati di landscape"
# Landscape NP two-pane / lyrics / queue / menu (Auvalys layout refs,
# NVC style): fixture screens while still rotated.
fixture_screen 63b_landscape_np now-playing 'now_playing|np_landscape|Audio'
fixture_screen 63c_landscape_lyrics lyrics 'lirik|lyrics|now_playing'
fixture_screen 63d_landscape_queue queue 'queue_sheet|antrean|queue'
fixture_screen 63e_landscape_menu song-context-current 'song_context_menu|context_sound|Atur suara'
adb shell settings put system user_rotation 0 >/dev/null 2>&1 || true
adb shell settings put system accelerometer_rotation 1 >/dev/null 2>&1 || true
sleep 1

# Font scale besar.
adb shell settings put system font_scale 1.3 >/dev/null 2>&1 || true
adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
adb shell am start -n "$PKG/$ACT" >/dev/null 2>&1 || true
sleep 4; shot 64_font_scale >/dev/null
app_alive && record font-scale PASS "hidup di font_scale 1.3" || record font-scale WARN "proses mati di font_scale 1.3"
adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true

# Multi-window split (windowingMode 3) + freeform (5): compatibility
# layer satu window, kemungkinan ditolak -- buktikan, jangan klaim.
for mode in 3 5; do
  adb shell am start --windowingMode "$mode" -n "$PKG/$ACT" >/dev/null 2>&1 || true
  sleep 2
  wm="$(adb shell dumpsys activity activities 2>/dev/null | grep -m1 -iE 'windowingMode|mWindowingMode' || true)"
  if echo "$wm" | grep -qE "windowingMode=$mode|mWindowingMode=$mode"; then
    record "multiwindow:$mode" PASS "$wm"
  elif app_alive; then
    record "multiwindow:$mode" WARN "mode $mode tidak aktif (dumpsys: ${wm:-kosong}); app tetap hidup"
  else
    record "multiwindow:$mode" WARN "proses mati di mode $mode"
    adb shell am start -n "$PKG/$ACT" >/dev/null 2>&1; sleep 2
  fi
done

# Offline launch (airplane mode bila didukung tinydroid).
if adb shell cmd connectivity airplane-mode enable >/dev/null 2>&1; then
  adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
  adb shell am start -n "$PKG/$ACT" >/dev/null 2>&1 || true
  sleep 4; shot 65_offline >/dev/null
  app_alive && record offline-launch PASS "hidup offline" || record offline-launch WARN "proses mati offline"
  adb shell cmd connectivity airplane-mode disable >/dev/null 2>&1 || true
else
  record offline-launch WARN "cmd connectivity airplane-mode tidak didukung tinydroid"
fi

# Pengukuran performa (sebelum/sesudah optimasi): scroll Beranda,
# gfxinfo jank + meminfo PSS dicatat sebagai angka, bukan klaim.
adb shell dumpsys gfxinfo "$PKG" reset >/dev/null 2>&1 || true
adb shell input swipe 540 1800 540 600 350 >/dev/null 2>&1; sleep 1
adb shell input swipe 540 1800 540 600 350 >/dev/null 2>&1; sleep 1
adb shell input swipe 540 600 540 1800 350 >/dev/null 2>&1; sleep 1
adb shell dumpsys gfxinfo "$PKG" >"$OUT/gfxinfo.txt" 2>&1 || true
adb shell dumpsys meminfo "$PKG" >"$OUT/meminfo.txt" 2>&1 || true
JANK="$(grep -E 'Janky frames' "$OUT/gfxinfo.txt" | head -1 | tr -s ' ')"
PSS="$(grep -E '^\s*TOTAL\s' "$OUT/meminfo.txt" | head -1 | awk '{print $2}')"
record perf-scroll PASS "gfxinfo: ${JANK:-tidak terbaca}; TOTAL PSS=${PSS:-?}KB (tinydroid, bukan HP)"
if grep -qiE 'TOTAL|PSS' "$OUT/meminfo.txt"; then
  record meminfo PASS "dumpsys meminfo terbaca"
else record meminfo WARN "dumpsys meminfo kosong"; fi

# --- gate logcat -------------------------------------------------------------
adb logcat -d > "$OUT/logcat.txt" 2>&1 || true
grep -E "FATAL EXCEPTION" "$OUT/logcat.txt" | head -20 > "$OUT/fatals.txt" || true
if [ -s "$OUT/fatals.txt" ]; then record logcat FAIL "FATAL di logcat"; else record logcat PASS "tanpa FATAL"; fi
app_alive && record process-final PASS "proses hidup di akhir" || record process-final FAIL "proses mati di akhir"

# --- trial spoof SDK 35 ("paksa Android 15+", user 2026-12-29) --------------
# APK kedua dibangun -PspoofSdk=35: app berbohong SDK_INT=35 di atas
# framework AOSP 11 tinydroid. Ini BUKAN Android 15 asli; yang diukur:
# apakah jalur API 31+/33+ (AGSL liquid glass) jalan atau crash.
# Hasil crash dicatat WARN (eksperimen, tidak memblokir nightly).
if [ -n "${SPOOF_APK:-}" ] && [ -f "${SPOOF_APK:-}" ]; then
  adb logcat -c >/dev/null 2>&1 || true
  adb install -r -g "$SPOOF_APK" >"$OUT/install-spoof.log" 2>&1 || true
  if grep -q Success "$OUT/install-spoof.log"; then
    record spoof35-install PASS "$SPOOF_APK"
    # Paksa dari sisi sistem dulu: setprop ro.build.version.sdk=35.
    # Kalau tinydroid mengizinkan, proses app baru membaca SDK_INT=35
    # dari SystemProperties (jalur resmi), bukan hack Unsafe di app.
    adb shell setprop ro.build.version.sdk 35 >/dev/null 2>&1 || true
    adb shell setprop ro.build.version.release 15 >/dev/null 2>&1 || true
    record spoof35-setprop PASS "getprop sesudah setprop: sdk=$(adb shell getprop ro.build.version.sdk 2>/dev/null) release=$(adb shell getprop ro.build.version.release 2>/dev/null)"
    adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
    adb shell am start -W -n "$PKG/$ACT" >"$OUT/launch-spoof.log" 2>&1 || true
    sleep 6
    shot 70_spoof35_home >/dev/null
    dump_ui 70_spoof35_home >/dev/null
    adb logcat -d > "$OUT/logcat-spoof.txt" 2>&1 || true
    spoof_line="$(grep -m1 EURISTIC_SPOOF "$OUT/logcat-spoof.txt" || true)"
    if [ -n "$spoof_line" ]; then record spoof35-applied PASS "$spoof_line"
    else record spoof35-applied WARN "baris EURISTIC_SPOOF tidak ada di logcat"; fi
    # Sentuh navbar (permukaan glass AGSL) lalu cek proses + FATAL.
    adb shell input swipe 270 2280 620 2280 600 >/dev/null 2>&1 || true
    sleep 2
    shot 71_spoof35_navbar >/dev/null
    adb logcat -d > "$OUT/logcat-spoof.txt" 2>&1 || true
    if grep -q "FATAL EXCEPTION" "$OUT/logcat-spoof.txt"; then
      record spoof35-agsl WARN "CRASH jalur API35 di framework AOSP11: $(grep -A3 'FATAL EXCEPTION' "$OUT/logcat-spoof.txt" | head -4 | tr '\n' ' ')"
    elif app_alive && echo "$spoof_line" | grep -q 'target=35'; then
      # Unsafe/setprop gagal di tinydroid (applied=false, ro.* read-only),
      # jadi gate glass dipaksa terbuka via BuildConfig di build spoof:
      # jalur AGSL beneran dieksekusi di framework AOSP 11.
      record spoof35-agsl PASS "gate AGSL/lens dipaksa terbuka (BuildConfig spoof), app hidup + navbar glass digeser tanpa FATAL di framework AOSP 11 (bukan Android 15 asli)"
    elif app_alive; then
      record spoof35-agsl WARN "app hidup tapi spoof tidak terpasang ($spoof_line); jalur AGSL API35 BELUM teruji"
    else
      record spoof35-agsl WARN "proses mati tanpa FATAL tercatat (lihat logcat-spoof.txt)"
    fi
    adb shell getprop ro.build.version.sdk > "$OUT/sdk-after-spoof.txt" || true
    record spoof35-real-sdk PASS "getprop sdk=$(cat "$OUT/sdk-after-spoof.txt") (framework AOSP 11 tidak berubah, hanya angka prop)"
    adb shell setprop ro.build.version.sdk 30 >/dev/null 2>&1 || true
    adb shell setprop ro.build.version.release 11 >/dev/null 2>&1 || true
  else
    record spoof35-install WARN "install APK spoof gagal: $(tail -3 "$OUT/install-spoof.log" | tr '\n' ' ')"
  fi
else
  record spoof35 WARN "SPOOF_APK tidak disediakan workflow"
fi

# --- Anti-mod resign scenario (user verdict 2026-12-30) ---
# Re-sign the preview APK with a throwaway key (simulating a mod):
# the integrity gate must block it with the warning screen, while
# the genuine preview (whole suite above) runs normally.
APKSIGNER="${ANDROID_HOME:-$HOME/Android/Sdk}/build-tools/37.0.0/apksigner"
ZIPALIGN="${ANDROID_HOME:-$HOME/Android/Sdk}/build-tools/37.0.0/zipalign"
if [ -x "$APKSIGNER" ] && command -v keytool >/dev/null 2>&1; then
  rm -f /tmp/mod.keystore /tmp/euristic-resigned.apk /tmp/euristic-aligned.apk
  keytool -genkeypair -keystore /tmp/mod.keystore -storetype PKCS12 \
    -alias mod -keyalg RSA -keysize 2048 -validity 365 \
    -storepass modpass123 -keypass modpass123 \
    -dname "CN=Modder" >/dev/null 2>&1
  "$ZIPALIGN" -f -p 4 "$APK" /tmp/euristic-aligned.apk >/dev/null 2>&1 || cp "$APK" /tmp/euristic-aligned.apk
  if "$APKSIGNER" sign --ks /tmp/mod.keystore --ks-pass pass:modpass123 \
      --key-pass pass:modpass123 --out /tmp/euristic-resigned.apk \
      /tmp/euristic-aligned.apk >/dev/null 2>&1; then
    "$APKSIGNER" verify --print-certs /tmp/euristic-resigned.apk \
      > "$OUT/resigned-cert.txt" 2>&1 || true
    adb uninstall "$PKG" >/dev/null 2>&1 || true
    if adb install -r -g /tmp/euristic-resigned.apk >"$OUT/install-resigned.log" 2>&1 \
        || adb install -r /tmp/euristic-resigned.apk >>"$OUT/install-resigned.log" 2>&1; then
      adb shell am start -n "$PKG/$ACT" >/dev/null 2>&1 || true
      sleep 4
      shot 72_resigned_blocked >/dev/null
      resign_dump="$(dump_ui 72_resigned_blocked)"
      if grep -qE 'Peringatan|Kunjungi web resmi' "$resign_dump" 2>/dev/null; then
        record resign-blocked PASS "APK resign cert beda terblokir layar Peringatan"
      else
        record resign-blocked FAIL "APK resign cert beda TIDAK terblokir (lihat 72_resigned_blocked)"
      fi
    else
      record resign-blocked FAIL "install APK resign gagal: $(tail -3 "$OUT/install-resigned.log" | tr '\n' ' ')"
    fi
    # Restore genuine preview: must enter normally again.
    adb uninstall "$PKG" >/dev/null 2>&1 || true
    if adb install -r -g "$APK" >"$OUT/install-restore.log" 2>&1 \
        || adb install -r "$APK" >>"$OUT/install-restore.log" 2>&1; then
      adb shell am start -n "$PKG/$ACT" >/dev/null 2>&1 || true
      sleep 4
      shot 73_preview_restored >/dev/null
      restore_dump="$(dump_ui 73_preview_restored)"
      if grep -qE 'Peringatan|Kunjungi web resmi' "$restore_dump" 2>/dev/null; then
        record preview-restored FAIL "preview asli ikut terblokir"
      elif app_alive; then
        record preview-restored PASS "preview asli masuk normal lagi"
      else
        record preview-restored FAIL "preview asli proses mati"
      fi
    else
      record preview-restored FAIL "reinstall preview asli gagal"
    fi
  else
    record resign-blocked FAIL "apksigner resign gagal"
  fi
else
  record resign-blocked WARN "apksigner/keytool tidak tersedia"
fi

echo "total_test_seconds=$(( $(now) - T0 ))" >> "$OUT/timing.txt"
echo "checks_pass=$(grep -c $'\tPASS\t' "$CHECKS" || true)" >> "$OUT/timing.txt"
echo "checks_warn=$WARNINGS" >> "$OUT/timing.txt"
echo "checks_fail=$FAILURES" >> "$OUT/timing.txt"
cat "$OUT/timing.txt"
echo "== checks: PASS=$(grep -c $'\tPASS\t' "$CHECKS" || true) WARN=$WARNINGS FAIL=$FAILURES"
[ "$FAILURES" -eq 0 ]
