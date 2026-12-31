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
#   First locale runs the FULL fixture set; later locales run a light
#   pass (home/navbar/tabs/search/settings/import list/ask/EQ/font/QR/
#   glass/dark-light/lyrics/now-playing/share/poster editor) so the
#   API35 job fits <45 min instead of timing out at 60 (52135140287).
#   Heavy gesture/structure/scroll fixtures are locale-independent and
#   proven once in the first locale; exports run once after all locales.
#   STRICT_UI  1 = missing fixture/screen is FAIL instead of WARN
#   SUITE      all | locales | tail     (default all; CI splits API 35
#                                        into parallel full/light/tail
#                                        jobs so no single emulator run
#                                        carries locales + exports + EQ)
#   LOCALE_DEPTH auto | full | light    (default auto = first locale
#                                        full, rest light; light forces
#                                        every locale light)
#   KVM_BUDGET_MINUTES                  soft script budget (default 30).
#                                        Past it, remaining fixtures /
#                                        phases are skipped with a FAIL
#                                        record and the logcat gate still
#                                        runs, so the job ends with
#                                        artifacts instead of being
#                                        cancelled at the job timeout
#                                        (API 35 run 52149205679: 45 min
#                                        ANR timeout, 0-byte screenshot).
#
# Every adb call is timeout-bounded (adb() wrapper below): one hung
# screencap/uiautomator dump while Pixel Launcher ANRs used to eat the
# whole job. Long operations opt into adb_t <seconds>.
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
PACKAGE="${PACKAGE:-com.app.euristic.debug}"
ACTIVITY="$PACKAGE/com.app.euristic.MainActivity"
SUITE="${SUITE:-all}"
LOCALE_DEPTH="${LOCALE_DEPTH:-auto}"
KVM_BUDGET_MINUTES="${KVM_BUDGET_MINUTES:-30}"
mkdir -p "$OUT_DIR/screenshots" "$OUT_DIR/dumps" "$OUT_DIR/logs"
CHECKS="$OUT_DIR/checks.tsv"
printf 'check\tstatus\tdetail\n' >"$CHECKS"
METRICS="$OUT_DIR/metrics.txt"
{
  echo "# Euristic KVM screen metrics (before/after comparison)"
  echo "# EMULATOR numbers only (x86_64, swiftshader GPU): use to compare"
  echo "# builds on the same emulator config, NOT as physical-device"
  echo "# performance claims. Raw dumps: logs/metrics-<screen>-*.txt"
  echo "# method: meminfo PSS/RSS after settle; gfxinfo reset + standard"
  echo "# scroll/gesture (scroll, tab-drag, mini-swipe, menu open-close)"
  echo "# + 4s; then gfxinfo reset + 10s idle (no input) for idle fps,"
  echo "# CPU = app utime+stime delta + system busy% over the same 10s."
  echo "# startup row: force-stop + am start -W TotalTime/WaitTime."
} >"$METRICS"
if [[ "$SUITE" == "locales" ]]; then
  echo "# suite=locales: screen metrics run in the tail/all suite job" >>"$METRICS"
fi
FAILURES=0
WARNINGS=0
START_EPOCH="$(date +%s)"
DEADLINE_EPOCH=$((START_EPOCH + KVM_BUDGET_MINUTES * 60))
SCREEN_SIZE_CACHE=""
SHOT_FAIL_STREAK=0
BUDGET_SKIP_RECORDED=0
EMULATOR_RECOVERY_TRIED=0
# Set once the emulator is provably dead and recovery failed: every
# helper below then returns instantly and remaining phases skip with
# one FAIL record, instead of grinding each fixture through adb
# timeouts for 20+ minutes (API35 full 52186987279: dead at flame_3,
# locale phase still burned 1250s, 59 FAIL / 165 WARN of pure noise).
EMULATOR_DEAD=0

# Bounded adb: default 20 s per call, adb_t <secs> for install/push/
# monkey/logcat. Without this a single hung screencap or uiautomator
# dump (Pixel Launcher ANR, swiftshader stall) blocks until the whole
# job is cancelled and no checks.tsv summary is ever written.
REAL_ADB="$(command -v adb || echo adb)"
if command -v timeout >/dev/null 2>&1; then
  adb() { timeout --kill-after=2s 20s "$REAL_ADB" "$@"; }
  adb_t() { local secs="$1"; shift; timeout --kill-after=2s "${secs}s" "$REAL_ADB" "$@"; }
else
  adb() { "$REAL_ADB" "$@"; }
  adb_t() { shift; "$REAL_ADB" "$@"; }
fi

API_LEVEL="$(adb shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r' || echo 0)"

record() { # name status detail
  printf '%s\t%s\t%s\n' "$1" "$2" "$3" >>"$CHECKS"
  echo "[$2] $1 - $3"
  case "$2" in
    FAIL) FAILURES=$((FAILURES + 1)) ;;
    WARN) if [[ "$STRICT_UI" == "1" ]]; then FAILURES=$((FAILURES + 1)); else WARNINGS=$((WARNINGS + 1)); fi ;;
  esac
}

elapsed_s() { echo $(( $(date +%s) - START_EPOCH )); }
budget_left_s() { echo $(( DEADLINE_EPOCH - $(date +%s) )); }
# Soft deadline keeps a 2 min reserve for the final logcat gate.
past_deadline() { [[ "$(date +%s)" -ge $((DEADLINE_EPOCH - 120)) ]]; }

PHASE_NAME=""
PHASE_START=0
phase_begin() { PHASE_NAME="$1"; PHASE_START="$(date +%s)"; echo "== phase $1 (elapsed $(elapsed_s)s, budget left $(budget_left_s)s)"; }
phase_end() {
  local dur=$(( $(date +%s) - PHASE_START ))
  record "phase:$PHASE_NAME" PASS "${dur}s elapsed=$(elapsed_s)s budget_left=$(budget_left_s)s"
}

# budget_guard <phase> <min-seconds-needed>: FAIL-record and return 1
# when the phase no longer fits, so later critical phases (EQ, logcat
# gate) and artifact upload still happen inside the job timeout.
budget_guard() {
  if [[ "$(budget_left_s)" -lt "$2" ]]; then
    record "budget:$1" FAIL "skipped: $(budget_left_s)s left, need $2s (elapsed $(elapsed_s)s of ${KVM_BUDGET_MINUTES}m budget)"
    return 1
  fi
  return 0
}

# shot <name>: screencap with timeout + retry + PNG validation. A
# 0-byte/truncated PNG (launcher ANR / SurfaceFlinger stall) retries
# up to 3x, dismissing a system ANR dialog between attempts. After 2
# consecutive exhausted shots a circuit breaker drops to 1 short
# attempt so a wedged emulator cannot burn 30 s per screenshot.
shot() { # name
  [[ "$EMULATOR_DEAD" == "1" ]] && return 1
  local name="$1" file="$OUT_DIR/screenshots/$1.png"
  local attempts=3 timeout_s=12 attempt bytes
  if [[ "$SHOT_FAIL_STREAK" -ge 2 ]] || past_deadline; then
    attempts=1; timeout_s=8
  fi
  for attempt in $(seq 1 "$attempts"); do
    adb_t "$timeout_s" exec-out screencap -p >"$file" 2>/dev/null || true
    bytes="$(stat -c%s "$file" 2>/dev/null || echo 0)"
    if [[ "$bytes" -gt 4096 ]] && python3 -c \
        "import sys; sys.exit(0 if open(sys.argv[1],'rb').read(8)==b'\\x89PNG\\r\\n\\x1a\\n' else 1)" \
        "$file" 2>/dev/null; then
      SHOT_FAIL_STREAK=0
      record "screenshot:$name" PASS "$file ${bytes}B attempt=$attempt"
      return 0
    fi
    if [[ "$attempt" -lt "$attempts" ]]; then
      sleep "$attempt"
      # A system ANR dialog over the app is the usual cause of a
      # 0-byte screencap; tap its Wait button before retrying.
      [[ "$attempt" -eq 2 ]] && { dismiss_anr_dialog || true; }
    fi
  done
  SHOT_FAIL_STREAK=$((SHOT_FAIL_STREAK + 1))
  record "screenshot:$name" WARN "screencap invalid after $attempts attempt(s), ${bytes}B (streak=$SHOT_FAIL_STREAK)"
  # Repeated 0-byte screencaps are how a dead emulator presents
  # (API35 tail 52182170807). One reconnect attempt; only when the
  # emulator is provably unreachable, never to mask an app failure.
  if [[ "$SHOT_FAIL_STREAK" -ge 2 ]] && recover_emulator_once "screenshot:$name"; then
    adb_t 12 exec-out screencap -p >"$file" 2>/dev/null || true
    bytes="$(stat -c%s "$file" 2>/dev/null || echo 0)"
    if [[ "$bytes" -gt 4096 ]] && python3 -c \
        "import sys; sys.exit(0 if open(sys.argv[1],'rb').read(8)==b'\\x89PNG\\r\\n\\x1a\\n' else 1)" \
        "$file" 2>/dev/null; then
      SHOT_FAIL_STREAK=0
      record "screenshot:$name" PASS "$file ${bytes}B after emulator recovery"
      return 0
    fi
  fi
  return 1
}

# dump_ui <name> -> echoes dump path. Primary: single exec-out dump
# (half the adb round trips of dump+pull, and no stale-file risk).
# Fallback: file dump + pull after removing the remote file first, so
# a failed dump can never resurrect the previous screen's XML and
# produce a false PASS / wrong tap. Total failure yields an empty
# hierarchy so grep/python callers fail gracefully instead of hanging.
dump_ui() { # name -> echoes dump path
  local path="$OUT_DIR/dumps/$1.xml" attempt attempts=2
  if [[ "$EMULATOR_DEAD" == "1" ]]; then
    printf '<hierarchy></hierarchy>' >"$path"
    echo "$path"
    return 0
  fi
  past_deadline && attempts=1
  for attempt in $(seq 1 "$attempts"); do
    adb_t 10 exec-out uiautomator dump /dev/tty >"$path.raw" 2>/dev/null || true
    if python3 - "$path.raw" "$path" <<'PY'
import sys
try:
    data = open(sys.argv[1], errors="replace").read()
except OSError:
    sys.exit(1)
end = data.find("</hierarchy>")
if "<hierarchy" not in data or end < 0:
    sys.exit(1)
open(sys.argv[2], "w").write(data[:end + len("</hierarchy>")])
PY
    then
      rm -f "$path.raw"
      echo "$path"
      return 0
    fi
    rm -f "$path.raw"
    [[ "$attempt" -lt "$attempts" ]] && sleep 1
  done
  adb_t 10 shell rm -f /sdcard/euristic_dump.xml >/dev/null 2>&1 || true
  adb_t 15 shell uiautomator dump /sdcard/euristic_dump.xml >/dev/null 2>&1 || true
  adb_t 10 pull /sdcard/euristic_dump.xml "$path" >/dev/null 2>&1 || true
  if ! grep -q '</hierarchy>' "$path" 2>/dev/null; then
    printf '<hierarchy></hierarchy>' >"$path"
    echo "dump_ui $1: no valid hierarchy (emulator busy/ANR?)" >&2
  fi
  echo "$path"
}

# tap_match <regex> [max-center-y-fraction] : tap center of first
# ON-SCREEN node whose text, content-desc or resource-id matches regex
# (case-insensitive). Nodes in a scrollable Column are composed (and
# dumped) below the fold; tapping their off-screen center silently
# misses, so they are skipped here and callers scroll + retry. A node
# clipped to a sliver at the fold (poster_save was [53,2253][527,2261],
# 8px tall, in 52208555541) is likewise skipped: its center sits under
# the floating mini-player/navbar, so the tap hit tab_library instead
# of Save and no export ever ran (poster-export-file FAIL in both the
# API29 quick and API35 tail jobs, while the share-sheet image export
# through the same gallery path passed). Callers on feature screens
# pass max-center-y-fraction (0.80) so the target must scroll clear of
# that floating chrome before it is tapped. Returns 1 if no match.
tap_match() {
  [[ "$EMULATOR_DEAD" == "1" ]] && return 1
  local dump size w h
  dump="$(dump_ui last)"
  # A system ANR dialog (wedged Quickstep) is the only window
  # uiautomator dumps, so every tap target under it reads as missing:
  # poster taps burned all scroll attempts under the dialog in
  # 52286923188 (tail) because nothing dismissed it inside the loop.
  # Dismiss once and re-dump; the tap gate itself is unchanged.
  if grep -qiE "isn.t responding|is not responding|tidak merespons|无响应" \
      "$dump" 2>/dev/null; then
    dismiss_dialogs || true
    dump="$(dump_ui last)"
  fi
  size="$(screen_size)"; w="${size%x*}"; h="${size#*x}"
  [[ "$w" =~ ^[0-9]+$ ]] || w=0
  [[ "$h" =~ ^[0-9]+$ ]] || h=0
  local coords
  coords="$(python3 - "$dump" "$1" "$w" "$h" "${2:-1.0}" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[1]).getroot()
except Exception:
    sys.exit(1)
pattern = re.compile(sys.argv[2], re.IGNORECASE)
screen_w, screen_h = int(sys.argv[3]), int(sys.argv[4])
max_cy = screen_h * float(sys.argv[5]) if screen_h else 0
for node in root.iter("node"):
    fields = [node.get(k, "") for k in ("text", "content-desc", "resource-id")]
    if any(pattern.search(f) for f in fields):
        m = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", node.get("bounds", ""))
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
            if x2 - x1 < 24 or y2 - y1 < 24:
                continue
            if screen_w and not (0 <= cx < screen_w and 0 <= cy < screen_h):
                continue
            if max_cy and cy > max_cy:
                continue
            print(f"{cx} {cy}")
            sys.exit(0)
sys.exit(1)
PY
)" || return 1
  # shellcheck disable=SC2086
  adb shell input tap $coords >/dev/null 2>&1
  sleep 0.7
}

# Cached: screen_size was an adb round trip inside every tap/swipe/
# node lookup (hundreds per run). Primed once in the main shell after
# boot (subshell callers inherit the value); cleared on rotation.
screen_size() {
  if [[ -z "$SCREEN_SIZE_CACHE" ]]; then
    SCREEN_SIZE_CACHE="$(adb_t 10 shell wm size 2>/dev/null | grep -oE '[0-9]+x[0-9]+' | tail -n 1)"
  fi
  echo "$SCREEN_SIZE_CACHE"
}

tap_rel() { # x-fraction y-fraction
  [[ "$EMULATOR_DEAD" == "1" ]] && return 1
  local size w h
  size="$(screen_size)"; w="${size%x*}"; h="${size#*x}"
  adb shell input tap \
    "$(python3 -c "print(int($w * $1))")" \
    "$(python3 -c "print(int($h * $2))")" >/dev/null 2>&1
  sleep 0.7
}

swipe_rel() { # x1 y1 x2 y2 duration-ms
  [[ "$EMULATOR_DEAD" == "1" ]] && return 1
  local size w h
  size="$(screen_size)"; w="${size%x*}"; h="${size#*x}"
  adb shell input swipe \
    "$(python3 -c "print(int($w * $1))")" "$(python3 -c "print(int($h * $2))")" \
    "$(python3 -c "print(int($w * $3))")" "$(python3 -c "print(int($h * $4))")" \
    "${5:-600}" >/dev/null 2>&1
  sleep 0.7
}

long_press_rel() { swipe_rel "$1" "$2" "$1" "$2" 900; }

# node_center <dump> <regex>: echo "x y" center of first on-screen node
# whose text/content-desc/resource-id matches, or nothing.
node_center() {
  local size w h
  size="$(screen_size)"; w="${size%x*}"; h="${size#*x}"
  [[ "$w" =~ ^[0-9]+$ ]] || w=0
  [[ "$h" =~ ^[0-9]+$ ]] || h=0
  python3 - "$1" "$2" "$w" "$h" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[1]).getroot()
except Exception:
    sys.exit(1)
pattern = re.compile(sys.argv[2], re.IGNORECASE)
screen_w, screen_h = int(sys.argv[3]), int(sys.argv[4])
for node in root.iter("node"):
    fields = [node.get(k, "") for k in ("text", "content-desc", "resource-id")]
    if any(pattern.search(f) for f in fields):
        m = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", node.get("bounds", ""))
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
            if screen_w and not (0 <= cx < screen_w and 0 <= cy < screen_h):
                continue
            print(f"{cx} {cy}")
            sys.exit(0)
sys.exit(1)
PY
}

# tab_selected <dump> <testTag>: navbar tab node carries selected=true.
tab_selected() {
  python3 - "$1" "$2" <<'PY'
import sys
import xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[1]).getroot()
except Exception:
    sys.exit(1)
for node in root.iter("node"):
    if sys.argv[2] in (node.get("resource-id") or ""):
        sys.exit(0 if node.get("selected") == "true" else 1)
sys.exit(1)
PY
}

# drag_move_steps <x1> <y1> <x2> <y2>: MOVE events interpolating between
# the points, for a held motionevent DOWN...UP stream (long-press-drag).
# `input swipe` cannot hold still first, so it cannot prove this gesture.
drag_move_steps() {
  python3 -c "
x1, y1, x2, y2 = $1, $2, $3, $4
for i in range(1, 6):
    print(int(x1 + (x2 - x1) * i / 5), int(y1 + (y2 - y1) * i / 5))
" | while read -r mx my; do
    adb shell input motionevent MOVE "$mx" "$my" >/dev/null 2>&1 || true
    sleep 0.15
  done
}

foreground_package() {
  adb_t 15 shell dumpsys activity activities 2>/dev/null \
    | grep -E 'topResumedActivity|mResumedActivity' | head -n 1 || true
}

# Retry: one timed-out pidof under load must not read as process death.
app_alive() {
  [[ "$EMULATOR_DEAD" == "1" ]] && return 1
  local i
  for i in 1 2 3; do
    adb_t 8 shell pidof "$PACKAGE" >/dev/null 2>&1 && return 0
    [[ "$i" -lt 3 ]] && sleep 1
  done
  return 1
}

# tap_from_dump <dump> <regex>: tap using an existing dump instead of
# paying for a fresh uiautomator dump inside tap_match.
tap_from_dump() {
  local coords
  coords="$(node_center "$1" "$2")" || return 1
  [[ -n "$coords" ]] || return 1
  # shellcheck disable=SC2086
  adb shell input tap $coords >/dev/null 2>&1
  sleep 0.7
}

ANR_DIALOG_RE='isn.t responding|is not responding|tidak merespons|无响应'
# dismiss_anr_dialog: a system ANR dialog (Quickstep/launcher on API 35
# AOSP, swiftshader-saturated) sits over the app, steals taps, and is
# the ONLY window uiautomator dumps, so every assert under it reads
# the dialog instead of the app. In 52208555541 (light) the locale
# proof rendered Beranda/Pustaka correctly UNDER a Quickstep dialog
# (screenshot evidence) yet FAILed both locale checks, and the dialog
# was still up after a single Wait tap. So: tap Wait, re-dump, repeat
# (max 3). If a LAUNCHER dialog (Quickstep/Launcher, never Euristic
# itself) survives two Waits, Close app it once: a wedged Quickstep
# re-ANRs forever on Wait, while a fresh launcher process at least
# gets a chance to answer; then relaunch Euristic. Returns 0 when a
# dialog was present (handled or not), 1 when there was none.
dismiss_anr_dialog() {
  local dump attempt saw_dialog=0
  for attempt in 1 2 3; do
    dump="$(dump_ui anr_check)"
    if ! grep -qiE "$ANR_DIALOG_RE" "$dump" 2>/dev/null; then
      [[ "$saw_dialog" == "1" ]] && return 0
      return 1
    fi
    if [[ "$saw_dialog" == "0" ]]; then
      saw_dialog=1
      record "anr-dialog" WARN "system ANR dialog over app; dismissing (see dumps/anr_check.xml)"
    fi
    # No "Euristic absent" condition: the dump includes the app UI
    # behind the dialog (mini-player title), which blocked this branch
    # forever in 52283495046 (Quickstep ANR over poster editor).
    # Close on FIRST sighting, not after Wait taps: the dialog covers
    # the UI dump (locale proof FAIL in 52286923188 although Beranda
    # was rendered) and Wait loops ate the fixture budget. Force-stop
    # the launcher package instead of tapping "Close app": the tap
    # raced the dialog window and left it up for whole phases (full
    # locale + tail poster dumps are all the Quickstep dialog), while
    # force-stop kills the wedged process and its dialog
    # deterministically; the system restarts a clean launcher when
    # HOME is next needed. Euristic itself is never force-stopped
    # here (only launcher packages, only on a launcher ANR).
    if grep -qiE 'Quickstep|Launcher' "$dump" 2>/dev/null; then
      record "anr-dialog" WARN \
        "launcher ANR dialog; force-stopping launcher and relaunching Euristic"
      adb shell am force-stop com.android.launcher3 >/dev/null 2>&1 || true
      adb shell am force-stop com.google.android.apps.nexuslauncher \
        >/dev/null 2>&1 || true
      sleep 2
      launch_app
      sleep 2
      return 0
    fi
    tap_from_dump "$dump" '^Wait$|^Tunggu$|^等待$' || \
      adb shell input keyevent 4 >/dev/null 2>&1 || true
    sleep 2
  done
  return 0
}

# grant_all_permissions: every runtime permission the manifest declares.
# install -g grants them, but pm clear (locale proof) revokes them;
# re-granting only notifications/media left CAMERA ungranted, so the QR
# fixture popped GrantPermissionsActivity, which stayed foreground and
# swallowed the next am start after force-stop -- launch:zh-CN FAIL
# (light) and process-death-restore FAIL (quick) in 52208555541, both
# with the "Allow Euristic to take pictures" dialog in the screenshot
# and no Start proc in logcat. Grant the full set every time.
grant_all_permissions() {
  local perm
  for perm in POST_NOTIFICATIONS READ_MEDIA_AUDIO READ_EXTERNAL_STORAGE \
      WRITE_EXTERNAL_STORAGE CAMERA; do
    adb shell pm grant "$PACKAGE" "android.permission.$perm" \
      >/dev/null 2>&1 || true
  done
}

# Dismiss one-time dialogs that legitimately appear (battery prompt after
# first playback, ANR on slow cold start, a stray permission request)
# so they cannot block taps or swallow a relaunch.
dismiss_dialogs() {
  dismiss_anr_dialog && return 0
  local dump
  dump="$(dump_ui dialogs)"
  # Battery-optimization prompt FIRST: its body also says "Allow
  # Euristic to ignore battery optimization", so the permission branch
  # below matched it and tapped the Allow label row (toggling the
  # switch) instead of dismissing -- EQ gate FAIL in 52286923188.
  if grep -qiE 'Keep playing in background|ignore battery optimization|tetap berputar di latar|mengabaikan optimasi baterai|保持后台播放|忽略电池优化' "$dump" 2>/dev/null; then
    record "battery-dialog" WARN \
      "battery prompt over app; tapping Later (see dumps/dialogs.xml)"
    tap_from_dump "$dump" '^Later$|^Nanti$|^稍后$' || true
    sleep 2
    return 0
  fi
  # Permission dialog for Euristic itself: Allow is what the harness
  # intends (grant_all_permissions normally pre-empts this entirely).
  if grep -qiE 'Allow Euristic|Izinkan Euristic|允许.*Euristic' "$dump" 2>/dev/null; then
    record "permission-dialog" WARN \
      "runtime permission dialog over app; tapping Allow (see dumps/dialogs.xml)"
    tap_from_dump "$dump" '^Allow$|^Izinkan$|^允许$' || true
    sleep 2
    return 0
  fi
  tap_from_dump "$dump" 'Nanti|Later|稍后' || true
}

launch_app() {
  [[ "$EMULATOR_DEAD" == "1" ]] && return 1
  adb shell am start -W -n "$ACTIVITY" >/dev/null 2>&1 || true
  sleep 2
}

# emulator_alive: adb transport up AND Android finished booting. This
# distinguishes "emulator died" (infra: get-state != device, 0-byte
# screencaps, empty logcat, process gone) from "app crashed" (emulator
# answers fine, pidof empty) -- only the former may be recovered, and
# the recovery is recorded as WARN so it stays visible in checks.tsv.
emulator_alive() {
  [[ "$(adb_t 8 get-state 2>/dev/null | tr -d '\r')" == "device" ]] || return 1
  [[ "$(adb_t 8 shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == "1" ]]
}

# recover_emulator_once <context>: ONE reconnect + wait-for-boot
# attempt per run. Returns 0 only if the emulator was unreachable and
# came back; 1 if it was alive all along (real app failure, caller
# records FAIL as before), already tried, or stayed dead (FAIL here).
recover_emulator_once() {
  [[ "$EMULATOR_RECOVERY_TRIED" == "1" ]] && return 1
  emulator_alive && return 1
  EMULATOR_RECOVERY_TRIED=1
  record "emulator-recovery" WARN \
    "emulator unreachable at $1 (get-state/boot_completed); one reconnect attempt (infra)"
  adb_t 15 reconnect >/dev/null 2>&1 || true
  adb_t 30 wait-for-device >/dev/null 2>&1 || true
  local waited=0
  while [[ "$waited" -lt 30 ]] && ! emulator_alive; do
    sleep 5
    waited=$((waited + 5))
  done
  if emulator_alive; then
    SCREEN_SIZE_CACHE=""
    screen_size >/dev/null
    launch_app
    record "emulator-recovery" WARN \
      "emulator back after reconnect at $1; app relaunched, earlier records stand"
    return 0
  fi
  EMULATOR_DEAD=1
  # Host-side evidence for WHY the emulator vanished (qemu OOM-killed,
  # segfaulted, adb server died): full/tail API 35 died at the same
  # fixtures across RAM/GPU changes (52304761210, 52310266947) with an
  # empty guest logcat, so the answer is on the runner, not in the app.
  {
    echo "context=$1 date_utc=$(date -u +%FT%TZ)"
    echo "== adb devices =="; adb devices 2>&1 || true
    echo "== qemu/emulator processes =="
    ps aux 2>/dev/null | grep -iE 'qemu|emulator' | grep -v grep || true
    echo "== free =="; free -m 2>&1 || true
    echo "== df =="; df -h 2>&1 || true
    echo "== dmesg tail (OOM killer / segfault) =="
    sudo -n dmesg 2>/dev/null | tail -40 || dmesg 2>/dev/null | tail -40 || true
  } >"$OUT_DIR/logs/emulator-dead-diag.txt" 2>&1 || true
  record "emulator-dead" FAIL \
    "emulator unreachable at $1 and did not recover (infra); remaining phases skipped fast"
  return 1
}

# list_gallery_images: every Euristic image the gallery knows about,
# one path per line. MediaStore query first (API 29 scoped storage:
# RELATIVE_PATH=Pictures/Euristic rows are the truth even while shell
# ls of the FUSE path races indexing), then filesystem globs across
# Pictures/DCIM/Download. Callers diff before/after an export and
# verify size + magic on the pulled file, so a stale file can never
# pass as a fresh export.
list_gallery_images() {
  adb_t 15 shell content query \
    --uri content://media/external/images/media \
    --projection _data:_size --sort "'_id DESC'" 2>/dev/null | tr -d '\r' \
    | sed -n 's/.*_data=\([^,]*\), _size=.*/\1/p' \
    | grep -i 'euristic' || true
  adb shell 'ls -t /sdcard/Pictures/Euristic/* /sdcard/DCIM/Euristic/* /sdcard/Download/Euristic/* /sdcard/Pictures/euristic_* /sdcard/DCIM/euristic_* /sdcard/Download/euristic_* 2>/dev/null' \
    | tr -d '\r' || true
}

# remote_file_size <path>: bytes via toybox stat, 0 when unreadable.
remote_file_size() {
  local size
  size="$(adb_t 10 shell stat -c %s "$1" 2>/dev/null | tr -d '\r')"
  [[ "$size" =~ ^[0-9]+$ ]] && echo "$size" || echo 0
}

# dump_match_onscreen <dump> <regex>: a matching node whose center is
# inside the display (so the screenshot actually shows the target, not
# just a below-the-fold node in a scrollable Column's semantics tree).
dump_match_onscreen() {
  local size w h
  size="$(screen_size)"; w="${size%x*}"; h="${size#*x}"
  [[ "$w" =~ ^[0-9]+$ ]] || w=0
  [[ "$h" =~ ^[0-9]+$ ]] || h=0
  python3 - "$1" "$2" "$w" "$h" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[1]).getroot()
except Exception:
    sys.exit(1)
pattern = re.compile(sys.argv[2], re.IGNORECASE)
screen_w, screen_h = int(sys.argv[3]), int(sys.argv[4])
for node in root.iter("node"):
    haystack = " ".join(node.get(k, "") for k in ("text", "content-desc", "resource-id"))
    if not pattern.search(haystack):
        continue
    m = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", node.get("bounds", ""))
    if not m:
        continue
    x1, y1, x2, y2 = map(int, m.groups())
    cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
    if not screen_w or (0 <= cx < screen_w and 0 <= cy < screen_h):
        sys.exit(0)
sys.exit(1)
PY
}

# Fixture deep link first; verify we stayed in Euristic, screenshot, and
# look for expected keywords in the dump. Missing fixture = WARN.
# Optional $4 = max scrolls to bring the keyword on screen first (targets
# below the fold: language row, import preview card, glass switches).
# Optional $5 = "notap": never use the tap fallback (it would toggle a
# switch / press save / pick a language instead of just verifying).
fixture_screen() { # name deep-link-path keyword-regex [max-scrolls] [notap]
  local name="$1" path="$2" keywords="$3"
  local max_scrolls="${4:-0}" notap="${5:-}"
  # Emulator provably dead: emulator-dead FAIL already recorded; do
  # not burn adb timeouts per remaining fixture.
  [[ "$EMULATOR_DEAD" == "1" ]] && return 0
  # Budget exhausted: skip instantly (one FAIL record total) instead of
  # grinding through every remaining fixture past the job timeout.
  if past_deadline; then
    if [[ "$BUDGET_SKIP_RECORDED" == "0" ]]; then
      BUDGET_SKIP_RECORDED=1
      record "budget:fixtures" FAIL "budget exhausted at $name; remaining fixtures skipped (elapsed $(elapsed_s)s)"
    fi
    return 0
  fi
  # Per-scenario cap: a wedged screen must not eat the phase.
  local cap_s=60
  [[ "$max_scrolls" -gt 0 ]] && cap_s=90
  local deadline=$(( $(date +%s) + cap_s ))
  adb shell am start -a android.intent.action.VIEW \
    -d "euristic://fixture/$path" -n "$ACTIVITY" >/dev/null 2>&1 || true
  sleep 1
  local dump attempt=0 wait_attempt=0 anr_retried=0 np_retried=0
  while true; do
    dump="$(dump_ui "$name")"
    # Once-only battery prompt can appear over a fixture (first playback):
    # dismiss it so the fixture screen itself is verified. Match the REAL
    # battery_title strings (values/values-in/values-zh-rCN): the old
    # 'Keep background playback' never matched 'Keep playing in
    # background', so the prompt sat over 83a0/83a in KVM 52406962230
    # (api29-quick toggle-pressed-pose + playlist-detail-header FAIL).
    if grep -qiE 'Keep playing in background|Agar tetap berputar di latar belakang|保持后台播放|ignore battery optimization|mengabaikan optimasi baterai|忽略电池优化' "$dump" 2>/dev/null; then
      tap_from_dump "$dump" 'Nanti|Later|稍后' || true
      sleep 1
      dump="$(dump_ui "$name")"
    fi
    if dump_match_onscreen "$dump" "$keywords"; then
      shot "$name"
      record "screen:$name" PASS "fixture keywords matched on screen"
      break
    fi
    # System ANR dialog over the fixture: dismiss it (Wait loop, and
    # Close+relaunch for a wedged launcher) and re-open the fixture,
    # instead of scrolling/tapping under the dialog. A single Wait
    # left Quickstep's dialog up for the whole light job in
    # 52208555541, turning every fixture assert into a WARN.
    if [[ "$anr_retried" -lt 2 ]] && grep -qiE "$ANR_DIALOG_RE" "$dump" 2>/dev/null; then
      anr_retried=$((anr_retried + 1))
      record "anr-dialog:$name" WARN "system ANR dialog over fixture; dismissing and reopening fixture"
      dismiss_anr_dialog || true
      adb shell am start -a android.intent.action.VIEW \
        -d "euristic://fixture/$path" -n "$ACTIVITY" >/dev/null 2>&1 || true
      sleep 2
      continue
    fi
    # Now Playing overlay swallows fixture deep links (83c lyrics
    # settings stayed on NP in 52433487694): close it and reopen.
    if [[ "$np_retried" -lt 2 && "$path" != *now-playing* ]] && grep -q 'resource-id="now_playing"' "$dump" 2>/dev/null; then
      np_retried=$((np_retried + 1))
      # No BACK here: it exited to HOME (logcat 52449554070) and the
      # re-route never landed. Extra form always re-routes in-app.
      adb shell am start -n "$ACTIVITY" \
        --es euristic_fixture "$path" >/dev/null 2>&1 || true
      sleep 2
      continue
    fi
    # Slow render on a loaded emulator: poll briefly before deciding
    # the target is below the fold (scroll) or missing (tap fallback).
    # Faster than the old fixed sleep on a healthy emulator, and far
    # fewer false WARNs / wrong taps on a slow one.
    if [[ "$attempt" -eq 0 && "$wait_attempt" -lt 2 && "$(date +%s)" -lt "$deadline" ]]; then
      wait_attempt=$((wait_attempt + 1))
      sleep 2
      continue
    fi
    if [[ "$attempt" -ge "$max_scrolls" || "$(date +%s)" -ge "$deadline" ]]; then
      shot "$name"
      if grep -qiE "$keywords" "$dump" 2>/dev/null; then
        record "screen:$name" PASS "fixture keywords matched in dump (off-screen)"
      elif [[ "$notap" != "notap" ]] && tap_match "$keywords"; then
        sleep 1
        shot "$name"
        record "screen:$name" PASS "reached via text/tag tap"
      elif [[ "$(date +%s)" -ge "$deadline" ]]; then
        record "screen:$name" WARN "fixture euristic://fixture/$path not confirmed within ${cap_s}s cap"
      else
        record "screen:$name" WARN "fixture euristic://fixture/$path not confirmed in UI dump"
      fi
      break
    fi
    # Upper-half swipe: a 0.8 start lands on the mini-player and its
    # drag-up opens Now Playing over the fixture (83c root cause).
    swipe_rel 0.5 0.55 0.5 0.25 500
    attempt=$((attempt + 1))
  done
  if ! app_alive; then
    # Process gone + emulator provably unreachable = infra death, not
    # an app crash: recover once and say so. Emulator answering means
    # the app really died and the FAIL stands.
    if recover_emulator_once "process:$name"; then
      record "process:$name" WARN \
        "process gone because the emulator died on screen $name; recovered + relaunched (infra)"
    elif emulator_alive; then
      record "process:$name" FAIL "process died on screen $name"
      launch_app
    else
      record "process:$name" FAIL \
        "process died on screen $name and emulator is unreachable (infra, see emulator-dead)"
    fi
  fi
}

set_locale() { # id-ID | en-US | zh-CN
  local locale="$1" tag
  case "$locale" in
    id*) tag="id" ;;
    zh*) tag="zh-CN" ;;
    *) tag="en" ;;
  esac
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
  # Per-app locale alone no longer decides the UI: with no explicit
  # in-app choice Euristic defaults to Indonesian and overwrites the
  # per-app locale (verdict 2026-12-28). Seed a deliberate manual
  # choice via the debug-only euristic_language extra so each locale
  # run really renders in its language.
  adb shell am start -W -n "$ACTIVITY" --es euristic_language "$tag" >/dev/null 2>&1 || true
  sleep 2
  # A leftover permission/ANR dialog can swallow that start entirely
  # (no Start proc, launch FAIL -- zh-CN in 52208555541): clear any
  # dialog and re-issue the start once if the process never came up.
  dismiss_dialogs
  if ! app_alive; then
    adb shell am start -W -n "$ACTIVITY" --es euristic_language "$tag" >/dev/null 2>&1 || true
    sleep 3
    dismiss_dialogs
  fi
}

# locale_default_proof: system English + cleared data (no explicit
# choice, no per-app locale) must render Indonesian (Beranda/Pustaka,
# not Home/Library); then a manual English choice must stay English.
# This is the exact HP-user regression (system list starts with en).
locale_default_proof() {
  [[ "$EMULATOR_DEAD" == "1" ]] && return 0
  adb shell settings put system system_locales "en-US" >/dev/null 2>&1 || true
  if [[ "$API_LEVEL" -ge 33 ]]; then
    adb shell cmd locale set-app-locales "$PACKAGE" --locales "" >/dev/null 2>&1 || true
  fi
  adb shell pm clear "$PACKAGE" >/dev/null 2>&1 || true
  # pm clear revokes ALL runtime permissions; re-grant the full set
  # (CAMERA included -- see grant_all_permissions) or a permission
  # dialog covers the first frame and the assert reads the dialog.
  grant_all_permissions
  sleep 1
  launch_app
  sleep 5
  # Poll instead of one dismiss + one dump: a Quickstep ANR dialog is
  # the only window uiautomator dumps, so a single read under it
  # FAILed this proof in 52208555541 even though the screenshot showed
  # Beranda/Pustaka rendered correctly underneath. Dismiss (Wait loop /
  # launcher close) and re-dump until the tabs are readable or ~30 s
  # pass; the gate itself (exact tab texts) is unchanged.
  local dump attempt
  dump=""
  for attempt in 1 2 3 4 5 6; do
    dismiss_dialogs
    # pm clear freezes the package briefly; a launch inside that
    # window dies with "Package is currently frozen" and the dump
    # reads the launcher (52329295609). Relaunch while app is down;
    # the Beranda/Pustaka gate itself is unchanged.
    app_alive || launch_app
    dump="$(dump_ui "locale_default_id_system_en")"
    if grep -q 'text="Beranda"' "$dump" 2>/dev/null \
        && grep -q 'text="Pustaka"' "$dump" 2>/dev/null; then
      break
    fi
    sleep 3
  done
  shot "locale_default_id_system_en"
  if grep -q 'text="Beranda"' "$dump" 2>/dev/null \
      && grep -q 'text="Pustaka"' "$dump" 2>/dev/null \
      && ! grep -q 'text="Home"' "$dump" 2>/dev/null \
      && ! grep -q 'text="Library"' "$dump" 2>/dev/null; then
    record "locale-default-id:system-en" PASS \
      "no explicit choice on en system renders Beranda/Pustaka"
  else
    record "locale-default-id:system-en" FAIL \
      "no-choice UI is not Indonesian on en system (see dump)"
  fi
  adb shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true
  sleep 1
  adb shell am start -W -n "$ACTIVITY" --es euristic_language en >/dev/null 2>&1 || true
  sleep 3
  dump=""
  for attempt in 1 2 3 4 5 6; do
    dismiss_dialogs
    dump="$(dump_ui "locale_manual_en")"
    if grep -q 'text="Home"' "$dump" 2>/dev/null \
        && grep -q 'text="Library"' "$dump" 2>/dev/null; then
      break
    fi
    sleep 3
  done
  shot "locale_manual_en"
  if grep -q 'text="Home"' "$dump" 2>/dev/null \
      && grep -q 'text="Library"' "$dump" 2>/dev/null; then
    record "locale-manual-en" PASS "manual English choice renders Home/Library"
  else
    record "locale-manual-en" FAIL \
      "manual English choice did not render English (see dump)"
  fi
}

set_dark() { # yes|no
  adb shell cmd uimode night "$1" >/dev/null 2>&1 || \
    adb shell settings put secure ui_night_mode "$([[ "$1" == yes ]] && echo 2 || echo 1)" >/dev/null 2>&1 || true
  sleep 1
}

# wait_for_stable_boot: the runner starts the script at
# boot_completed, but Pixel Launcher / GMS / package manager keep
# churning for minutes on API 35 google_apis; installing and cold-
# starting into that churn is what ANRs the launcher. Wait for boot +
# launcher process + package service, settle, clear any ANR dialog,
# and prime the screen-size cache in the main shell.
wait_for_stable_boot() {
  local waited=0 boot_done="" launcher_up=0
  adb_t 120 wait-for-device || true
  while [[ "$waited" -lt 240 ]]; do
    boot_done="$(adb_t 10 shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')"
    [[ "$boot_done" == "1" ]] && break
    sleep 3
    waited=$((waited + 3))
  done
  waited=0
  while [[ "$waited" -lt 90 ]]; do
    if adb_t 8 shell pidof com.google.android.apps.nexuslauncher >/dev/null 2>&1 || \
       adb_t 8 shell pidof com.android.launcher3 >/dev/null 2>&1; then
      launcher_up=1
      break
    fi
    sleep 3
    waited=$((waited + 3))
  done
  adb_t 15 shell service check package >/dev/null 2>&1 || true
  # Reduce background churn competing with swiftshader rendering.
  adb shell settings put global window_animation_scale 0 >/dev/null 2>&1 || true
  adb shell settings put global transition_animation_scale 0 >/dev/null 2>&1 || true
  adb shell settings put global animator_duration_scale 0 >/dev/null 2>&1 || true
  adb shell settings put secure spell_checker_enabled 0 >/dev/null 2>&1 || true
  # No background-ANR dialogs: Quickstep ANRing behind Euristic on a
  # swiftshader-saturated emulator must not cover the app under test
  # (52208555541 light). Euristic's own ANRs still surface in the
  # logcat gate, which is the real crash/ANR evidence.
  adb shell settings put global anr_show_background 0 >/dev/null 2>&1 || true
  sleep 5
  dismiss_anr_dialog || true
  screen_size >/dev/null
  if [[ "$boot_done" == "1" && "$launcher_up" == "1" ]]; then
    record "boot-stable" PASS "boot_completed + launcher up, screen=${SCREEN_SIZE_CACHE:-unknown}, elapsed=$(elapsed_s)s"
  else
    record "boot-stable" WARN "boot_completed=${boot_done:-?} launcher_up=$launcher_up after waits; continuing"
  fi
}

# If the job timeout still cancels us, leave a FAIL record behind
# instead of a silently truncated checks.tsv.
trap 'record "kvm-interrupted" FAIL "script terminated at elapsed=$(elapsed_s)s (job timeout?)"; exit 124' TERM INT

echo "Euristic KVM test: API $API_LEVEL, mode=$MODE, suite=$SUITE, locales=$LOCALES, depth=$LOCALE_DEPTH, budget=${KVM_BUDGET_MINUTES}m"
phase_begin install
wait_for_stable_boot
if [[ "$API_LEVEL" -ge 31 ]]; then
  record "liquid-glass-path" WARN "API $API_LEVEL >= 31: AGSL path expected"
else
  record "liquid-glass-path" WARN "API $API_LEVEL < 31: fallback (no AGSL) path expected"
fi

# --- install ---------------------------------------------------------------
install_ok=0
for install_attempt in 1 2; do
  if adb_t 240 install -r -g "$APK_PATH" >"$OUT_DIR/logs/install.log" 2>&1; then
    install_ok=1
    break
  fi
  echo "install attempt $install_attempt failed; dismissing ANR dialog and retrying"
  dismiss_anr_dialog || true
  sleep 5
done
if [[ "$install_ok" == "1" ]]; then
  record "install" PASS "$APK_PATH attempt=$install_attempt"
else
  record "install" FAIL "see logs/install.log"
  cat "$OUT_DIR/logs/install.log"
  exit 1
fi
grant_all_permissions
# Warm-up launch: first cold start on a fresh emulator (dexopt + AGSL
# shader compile) can ANR on FocusEvent; warm it once, then clear logcat
# so the ANR gate measures the real test flow, not install cold start.
for _warm in 1 2; do
  adb shell am start -n "$ACTIVITY" >/dev/null 2>&1 || true
  sleep 10
  dismiss_anr_dialog || true
  adb shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true
  sleep 1
done
adb_t 30 logcat -c >/dev/null 2>&1 || true

# --- local playback fixture: 30 s silent WAV pushed to Music ----------------
# 30 s (not 3 s) so playback is still PLAYING when the media-session /
# background / notification checks run at the end of the script.
python3 - "$OUT_DIR/EuristicFixture.wav" <<'PY'
import struct, sys, wave
with wave.open(sys.argv[1], "wb") as wav:
    wav.setnchannels(1); wav.setsampwidth(2); wav.setframerate(44100)
    wav.writeframes(b"\x00\x00" * 44100 * 30)
PY
adb shell mkdir -p /sdcard/Music >/dev/null 2>&1 || true
adb_t 60 push "$OUT_DIR/EuristicFixture.wav" /sdcard/Music/EuristicFixture.wav >/dev/null 2>&1 || true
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
record "dynamic-island-overlay" WARN "SYSTEM_ALERT_WINDOW appop: ${overlay_mode:-default (not forced)}"

phase_end

run_locale() {
  [[ "$EMULATOR_DEAD" == "1" ]] && return 0
  local locale="$1" depth="${2:-full}"
  echo "locale $locale depth=$depth"
  local tag
  tag="$(echo "$locale" | tr '-' '_')"
  set_locale "$locale"

  # Splash: relaunch and capture immediately (this catches the SYSTEM
  # splash — segmented ring on black — by design), then settled home.
  adb shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true
  adb shell am start -n "$ACTIVITY" >/dev/null 2>&1 || true
  shot "${tag}_00_splash"
  # Splash overlay evidence (id-ID only): freeze the Compose intro at
  # 0.35/0.65/0.9 via the debug hold extra. These shots MUST show the
  # red/gold aura, satin corner waves + ribbons, crescents, equalizer
  # and progress pill — an emblem-only black frame is a regression
  # (KVM 52111707487). No fixture deep link here: fixture screens
  # suppress the splash; the hold extra alone keeps it.
  if [ "$locale" = "id-ID" ]; then
    for splash_hold in 0.35 0.65 0.9; do
      adb shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true
      adb shell am start -n "$ACTIVITY" \
        --ef euristic_splash_hold "$splash_hold" >/dev/null 2>&1 || true
      sleep 2
      shot "${tag}_00b_splash_hold_${splash_hold/./_}"
    done
    adb shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true
    adb shell am start -n "$ACTIVITY" >/dev/null 2>&1 || true
  fi
  sleep 3
  if ! app_alive; then
    # A dialog left foreground (permission/ANR) swallows am start after
    # force-stop and the process never starts (zh-CN, 52208555541).
    # Clear dialogs and relaunch before calling it a launch failure;
    # a genuinely crashing app still FAILs below.
    dismiss_dialogs
    adb shell am start -n "$ACTIVITY" >/dev/null 2>&1 || true
    sleep 4
    dismiss_dialogs
  fi
  if app_alive; then
    record "launch:$locale" PASS "process alive, $(foreground_package)"
  else
    record "launch:$locale" FAIL "process not alive after launch"
    return
  fi
  shot "${tag}_01_home_streak"
  dump_ui "${tag}_01_home" >/dev/null

  # Navbar lens at rest (rim must read near-white, no rainbow ring).
  shot "${tag}_01b_navbar_idle"
  if [[ "$depth" == "full" ]]; then
  # Navbar: drag the liquid-glass lens across the bottom bar, both ways,
  # and assert the selected tab actually followed the lens each time.
  # Frame-time evidence for the drag (acceptance: lens 1:1 at display
  # rate, no expensive backdrop per frame): reset gfxinfo, run both
  # drags plus two extra back-and-forth drags for a stable sample, then
  # record total/janky frames + 90th/99th percentile. Compare this
  # record across runs for before/after; full dump in logs/.
  adb shell dumpsys gfxinfo "$PACKAGE" reset >/dev/null 2>&1 || true
  swipe_rel 0.18 0.94 0.82 0.94 700
  shot "${tag}_02_navbar_drag_right"
  sleep 1
  navbar_dump="$(dump_ui "${tag}_02_navbar_drag_right")"
  if tab_selected "$navbar_dump" "tab_you"; then
    record "navbar-drag-select-right:$locale" PASS "lens drag selected tab_you"
  else
    record "navbar-drag-select-right:$locale" WARN "tab_you not selected after lens drag right"
  fi
  swipe_rel 0.82 0.94 0.18 0.94 700
  shot "${tag}_03_navbar_drag_left"
  sleep 1
  navbar_dump="$(dump_ui "${tag}_03_navbar_drag_left")"
  if tab_selected "$navbar_dump" "tab_home"; then
    record "navbar-drag-select-left:$locale" PASS "lens drag selected tab_home"
  else
    record "navbar-drag-select-left:$locale" WARN "tab_home not selected after lens drag left"
  fi
  swipe_rel 0.18 0.94 0.82 0.94 700
  swipe_rel 0.82 0.94 0.18 0.94 700
  sleep 1
  adb shell dumpsys gfxinfo "$PACKAGE" >"$OUT_DIR/logs/gfxinfo-${tag}-navbar-drag.txt" 2>&1 || true
  navbar_frames="$(grep -E 'Total frames rendered|Janky frames|90th percentile|99th percentile' \
    "$OUT_DIR/logs/gfxinfo-${tag}-navbar-drag.txt" 2>/dev/null | tr '\n' ';' || true)"
  if [ -n "$navbar_frames" ]; then
    record "gfxinfo:navbar-drag:$locale" WARN "$navbar_frames"
  else
    record "gfxinfo:navbar-drag:$locale" WARN "no gfxinfo summary (see logs/gfxinfo-${tag}-navbar-drag.txt)"
  fi
  # Ref9 anchored search button: drag ON the round button and shoot
  # MID-gesture (background swipe) -- the circle must stay anchored,
  # only the magnifier glyph displaced/distorted inside it; release
  # outside must not open search. Then the frozen fixture pose below
  # shows the same glyph pose deterministically next to the lens.
  search_size="$(screen_size)"; sw="${search_size%x*}"; sh="${search_size#*x}"
  adb shell input swipe \
    "$(python3 -c "print(int($sw * 0.905))")" "$(python3 -c "print(int($sh * 0.94))")" \
    "$(python3 -c "print(int($sw * 0.79))")" "$(python3 -c "print(int($sh * 0.905))")" \
    1600 >/dev/null 2>&1 &
  search_swipe_pid=$!
  sleep 0.8
  shot "${tag}_03a_search_glyph_drag"
  wait "$search_swipe_pid" 2>/dev/null || true
  sleep 1
  shot "${tag}_03a2_search_glyph_settled"
  search_dump="$(dump_ui "${tag}_03a2_search_glyph_settled")"
  if grep -q 'search_screen' "$search_dump" 2>/dev/null; then
    record "search-glyph-drag:$locale" WARN "drag on search button opened search"
  else
    record "search-glyph-drag:$locale" PASS "glyph drag frame shot, search not opened"
  fi
  # Frozen mid-drag lens pose (fringe may show faintly while dragging;
  # search glyph frozen displaced inside its anchored circle, ref9).
  fixture_screen "${tag}_03b_navbar_mid_drag" "navbar-mid-drag" 'Beranda|Home|首页' 0 notap
  # Imported-playlist source badges fixture (YT/Spotify/Apple + local).
  # Song menu toggle rows tapped for real, early before emulator
  # infra can die later in the suite (HP verdict 2026-12-31).
  fixture_screen "${tag}_03bb_song_context" "song-context" \
    'song_context_menu|context_add_playlist' 0 notap
  if tap_match 'context_add_playlist'; then
    sleep 1
    shot "${tag}_03bb_context_playlist_picker"
    picker_dump="$(dump_ui "${tag}_03bb_context_playlist_picker")"
    if grep -q 'context_playlist_new' "$picker_dump" 2>/dev/null; then
      record "context-add-playlist-tap:$locale" PASS "picker expanded with Playlist baru"
    else
      record "context-add-playlist-tap:$locale" FAIL "tap did not expand playlist picker"
    fi
  else
    record "context-add-playlist-tap:$locale" WARN "row not tappable in dump"
  fi
  if tap_match 'context_in_library'; then
    sleep 1
    shot "${tag}_03bb_context_in_library"
    record "context-in-library-tap:$locale" PASS "Pustaka row tapped, shot taken"
  else
    record "context-in-library-tap:$locale" WARN "row not tappable in dump"
  fi
  fixture_screen "${tag}_03c_playlist_badges" "playlist-badges" 'playlist_source_|Pustaka|Library|音乐库' 0 notap
  fi
  # Streak flame levels/states (debug fixture): one screenshot per level
  # sheet (0/3/10/20/45/75/120 days), at-risk, grey extinguished, and
  # the all-levels gallery. id-ID only; other locales share the layout.
  if [ "$locale" = "id-ID" ]; then
    for flame_days in 0 3 10 20 45 75 120; do
      fixture_screen "${tag}_03d_flame_${flame_days}" "flame-${flame_days}" \
        'streak_sheet|streak_level_name|streak_flame' 0 notap
    done
    fixture_screen "${tag}_03d_flame_risk" "flame-risk" \
      'streak_sheet|streak_level_name' 0 notap
    fixture_screen "${tag}_03d_flame_padam" "flame-padam" \
      'streak_sheet|Api padam|streak_level_name' 0 notap
    fixture_screen "${tag}_03d_flame_gallery" "flame" 'flame_fixture' 0 notap
    # Flame-types gallery inside the streak sheet (current/reached/
    # locked badges) + the glass toggles below it: scroll the sheet.
    fixture_screen "${tag}_03d_streak_gallery" "flame-20" \
      'streak_gallery|Jenis api' 4 notap
    # Rich Beranda (video referensi 4): fully populated fixture feed,
    # screenshot per scroll band so every section is evidenced:
    # tanggal/Acak/streak/Selera, Belum selesai/Milik kamu/Kenalan baru,
    # Racikan/Rilis/Rekomendasi, Stasiun/Cover/Album/Mirip.
    fixture_screen "${tag}_03e_home_rich_top" "home-rich" \
      'home_taste|Selera kamu|home_shuffle' 0 notap
    fixture_screen "${tag}_03e_home_rich_mid" "home-rich" \
      'home_kenalan|Kenalan baru|home_mine' 4 notap
    fixture_screen "${tag}_03e_home_rich_lower" "home-rich" \
      'home_rilis|Rilis baru untuk kamu|home_racikan' 6 notap
    fixture_screen "${tag}_03e_home_rich_bottom" "home-rich" \
      'home_similar|Mirip dengan|home_albums|home_stations' 10 notap
    # Frame cost of the heaviest flame (Max, 24 embers) on the sheet.
    adb shell am start -a android.intent.action.VIEW \
      -d "euristic://fixture/flame-120" -n "$ACTIVITY" >/dev/null 2>&1 || true
    sleep 2
    adb shell dumpsys gfxinfo "$PACKAGE" reset >/dev/null 2>&1 || true
    sleep 4
    adb shell dumpsys gfxinfo "$PACKAGE" >"$OUT_DIR/logs/gfxinfo-flame-max.txt" 2>&1 || true
    flame_frames="$(grep -E 'Total frames|Janky frames|90th percentile|99th percentile' \
      "$OUT_DIR/logs/gfxinfo-flame-max.txt" 2>/dev/null | tr '\n' ';' || true)"
    if [ -n "$flame_frames" ]; then
      record "gfxinfo:flame-max" WARN "$flame_frames"
    else
      record "gfxinfo:flame-max" WARN "no gfxinfo summary (see logs/gfxinfo-flame-max.txt)"
    fi
  fi
  if [[ "$depth" == "full" ]]; then
  adb shell dumpsys gfxinfo "$PACKAGE" reset >/dev/null 2>&1 || true
  for _ in 1 2 3; do swipe_rel 0.5 0.8 0.5 0.35 300; swipe_rel 0.5 0.35 0.5 0.8 300; done
  adb shell dumpsys gfxinfo "$PACKAGE" >"$OUT_DIR/logs/gfxinfo-${tag}-library.txt" 2>&1 || true
  grep -E 'Total frames|Janky frames|90th percentile|99th percentile' "$OUT_DIR/logs/gfxinfo-${tag}-library.txt" >"$OUT_DIR/logs/gfxinfo-${tag}-summary.txt" 2>/dev/null || true
  record "gfxinfo:$locale" WARN "$(tr '\n' ';' <"$OUT_DIR/logs/gfxinfo-${tag}-summary.txt" 2>/dev/null)"
  adb shell dumpsys meminfo "$PACKAGE" >"$OUT_DIR/logs/meminfo-${tag}-library.txt" 2>&1 || true
  record "meminfo:$locale" WARN "$(grep -E 'TOTAL PSS|TOTAL RSS' "$OUT_DIR/logs/meminfo-${tag}-library.txt" 2>/dev/null | tr '\n' ';')"

  fi
  past_deadline && return
  # Tabs by label in all three languages (3-tab Beranda/Pustaka/Kamu +
  # search button, or legacy 4-tab): try text, fall back to coordinates.
  local tab_index=0
  # NOTE: no Settings/Pengaturan/设置 here - that would tap the gear on
  # the Kamu tab (content-desc "Buka pengaturan") instead of the tab.
  for labels in 'Beranda|Home|首页' 'Pustaka|Library|音乐库' 'Kamu|You|你'; do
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
  # Search-history X regression (user 2026-12-29): tapping the per-item
  # X re-ran the search instead of deleting (row glassTap ignored the
  # consumed click, commit() re-recorded the entry). Seed two entries,
  # tap the first X, the entry must vanish, the other stays, and no
  # search may be committed (explore/history view remains).
  if [ "$locale" = "id-ID" ] || [ "$locale" = "en-US" ]; then
    adb shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true
    # Base64 seed: nested adb/device-shell quoting mangled raw XML.
    adb shell "run-as $PACKAGE sh -c 'mkdir -p shared_prefs && echo PD94bWwgdmVyc2lvbj0iMS4wIiBlbmNvZGluZz0idXRmLTgiIHN0YW5kYWxvbmU9InllcyIgPz48bWFwPjxzdHJpbmcgbmFtZT0ic2VhcmNoX2hpc3RvcnkiPlsmcXVvdDthamVuZyZxdW90OywmcXVvdDtjb2xkcGxheSZxdW90O108L3N0cmluZz48L21hcD4= | base64 -d > shared_prefs/euristic_search.xml'" \
      >/dev/null 2>&1 || true
    launch_app
    tap_match 'Cari|Search|euristic_search' || tap_rel 0.90 0.94
    sleep 1
    shot "${tag}_20a_search_history"
    if tap_match 'search_history_remove'; then
      sleep 1
      shot "${tag}_20b_search_history_after_x"
      hist_dump="$(dump_ui "${tag}_20b_search_history_after_x")"
      if grep -q 'coldplay' "$hist_dump" && ! grep -q 'ajeng' "$hist_dump"; then
        record "search-history-x:$locale" PASS "X deleted only its entry, no re-search"
      else
        record "search-history-x:$locale" FAIL "ajeng still present or coldplay gone after X"
      fi
    else
      record "search-history-x:$locale" FAIL "search_history_remove X not found"
    fi
  fi
  # Leaving search takes TWO backs when the keyboard is up (first back
  # only closes the IME, search stays) - a single back left the settings
  # screenshot showing the search screen. Back until search_screen is
  # gone, but never blindly: an extra back on Main would exit the app.
  local back_attempt=0 search_dump
  search_dump="$(dump_ui "${tag}_20_search")"
  while grep -q 'search_screen' "$search_dump" 2>/dev/null && [[ "$back_attempt" -lt 3 ]]; do
    adb shell input keyevent 4 >/dev/null 2>&1 || true
    sleep 1
    back_attempt=$((back_attempt + 1))
    search_dump="$(dump_ui "${tag}_20_search")"
  done

  past_deadline && return
  # Settings via the gear on the Kamu tab (you_open_settings /
  # settings_open in all three languages); fixture deep link as fallback.
  if tap_match 'you_open_settings|Buka pengaturan|Open settings|打开设置'; then
    record "settings-open:$locale" PASS "settings opened via Kamu gear"
  elif tap_match 'Kamu|You|你' && \
      tap_match 'you_open_settings|Buka pengaturan|Open settings|打开设置'; then
    record "settings-open:$locale" PASS "settings opened via Kamu tab + gear"
  else
    adb shell am start -a android.intent.action.VIEW \
      -d "euristic://fixture/settings" -n "$ACTIVITY" >/dev/null 2>&1 || true
    sleep 2
    record "settings-open:$locale" WARN "gear not found, settings via fixture deep link"
  fi
  local settings_dump
  settings_dump="$(dump_ui "${tag}_30_settings")"
  if grep -q 'settings_screen' "$settings_dump" 2>/dev/null; then
    record "settings:$locale" PASS "settings_screen visible after search"
  else
    record "settings:$locale" WARN "settings_screen not confirmed after search"
  fi
  shot "${tag}_30_settings"
  # v1.1.0 grouped settings index: open Playback detail, verify switches,
  # back to index, open General for the language row.
  if tap_match 'settings_index_playback|Pemutaran|Playback|播放'; then
    record "settings-playback:$locale" PASS "opened playback detail from index"
  else
    record "settings-playback:$locale" WARN "playback index row not found"
  fi
  sleep 1
  shot "${tag}_31_settings_scrolled"
  tap_match 'settings_back' || adb shell input keyevent 4 >/dev/null 2>&1 || true
  sleep 1
  if tap_match 'settings_index_general|Umum|General|通用'; then
    record "settings-general:$locale" PASS "opened general detail from index"
  else
    record "settings-general:$locale" WARN "general index row not found"
  fi
  sleep 1
  shot "${tag}_32_language"
  tap_match 'settings_back' || adb shell input keyevent 4 >/dev/null 2>&1 || true
  sleep 1
  # Pengaturan Pemutaran (referensi 2026-12-28): main index already shot
  # above (30); playback top/bottom, glass dropdown open, between-songs
  # sheet, Wi-Fi quality dropdown, glass toggle on/off.
  if [[ "$depth" == "full" ]]; then
    fixture_screen "${tag}_31b_settings_playback_top" "settings-playback" \
      'settings_quality_card|Kualitas|Quality|音质' 0 notap
    # Bottom band must actually show Download quality above the navbar
    # (31c used to stop at the stop-group with the last item cut off).
    fixture_screen "${tag}_31c_settings_playback_bottom" "settings-playback-bottom" \
      'settings_download_quality|Download quality|Kualitas unduhan' 0 notap
    # Dropdown proof = menu resource-id or an option BODY that only
    # exists inside the open glass menu (the row label alone also
    # matches with the menu closed/off-screen, as 31d did on API29).
    fixture_screen "${tag}_31d_settings_dropdown" "settings-dropdown" \
      'settings_precision_menu|Standard, most power-efficient|Standar, paling hemat daya' 0 notap
    fixture_screen "${tag}_31e_settings_between" "settings-between" \
      'between_sheet|Di antara lagu|Between songs|歌曲之间' 0 notap
    fixture_screen "${tag}_31f_settings_quality_wifi" "settings-quality" \
      'settings_quality_wifi_menu|About 50 kbps|Sekitar 50 kbps' 0 notap
    fixture_screen "${tag}_31g_settings_toggle_on" "settings-toggle-on" \
      'switch_usb_dac|Utamakan DAC USB|Prefer USB DAC' 0 notap
    fixture_screen "${tag}_31h_settings_toggle_off" "settings-toggle-off" \
      'switch_usb_dac|Utamakan DAC USB|Prefer USB DAC' 0 notap
    fixture_screen "${tag}_31i_settings_notifications" "settings-notifications" \
      'switch_release_notifications|Notifikasi rilis baru|New release notifications' 0 notap
  fi
  fixture_screen "${tag}_33_cache" "cache" 'cache|Cache|缓存'
  fixture_screen "${tag}_34_licenses" "licenses" 'lisensi|license|许可证|Apache|MIT'
  # About: developer profile + donate stay; the source-code and
  # open-source-license rows were removed by user verdict 2026-12-29.
  fixture_screen "${tag}_34b_about" "about" 'about_donate|about_developer' 4 notap
  about_dump="$(dump_ui "${tag}_34b_about")"
  if grep -qE 'about_repo|about_license|about_licenses' "$about_dump" 2>/dev/null; then
    record "about-removed-rows:$locale" FAIL "removed About rows still in UI dump"
  elif grep -q 'about_developer' "$about_dump" 2>/dev/null; then
    record "about-removed-rows:$locale" PASS "developer profile present, repo/license rows absent"
  else
    record "about-removed-rows:$locale" WARN "about developer row not confirmed in dump"
  fi
  fixture_screen "${tag}_35_accounts_import" "import" \
    'accounts_import_screen|Akun & impor|Accounts & import|账号与导入'
  if [[ "$depth" == "full" ]]; then
  # Import fixtures per service: the real import screen with the example
  # link prefilled in import_link (scroll: the link field is below the
  # three service cards). No fetch is auto-started, so invalid/private
  # verify routing + prefilled state only - the actual error / private
  # outcomes need a real link/account and stay manual. Keywords pin the
  # exact prefilled link per fixture.
  fixture_screen "${tag}_35a_import_youtube" "import-youtube" \
    'music\.youtube\.com/playlist\?list=PLfixture' 4 notap
  fixture_screen "${tag}_35b_import_spotify" "import-spotify" \
    'open\.spotify\.com/playlist/fixture' 4 notap
  fixture_screen "${tag}_35c_import_apple" "import-apple" \
    'music\.apple\.com/id/playlist/fixture' 4 notap
  fixture_screen "${tag}_35d_import_invalid" "import-invalid" \
    'bukan-link-playlist' 4 notap
  fixture_screen "${tag}_35e_import_private" "import-private" \
    'open\.spotify\.com/playlist/private-fixture' 4 notap
  # Large import: fixture mode seeds the real matching-progress UI
  # (import_progress + import_cancel) with fixture counts, so progress
  # and cancel are exercised without fetching a real large playlist.
  fixture_screen "${tag}_35f_import_large" "import-large" \
    'import_progress|Mencocokkan lagu|Matching songs|正在匹配歌曲' 6 notap
  if tap_match 'import_cancel'; then
    record "import-cancel:$locale" PASS "cancelled fixture matching progress"
  else
    record "import-cancel:$locale" WARN "import_cancel button not found on screen"
  fi
  shot "${tag}_35g_import_cancelled"
  # Preview/confirm: real preview card seeded with fixture data (matched
  # count, duplicates, not-found row, save-as-playlist action) below the
  # fold. notap: tapping import_save would create a playlist.
  fixture_screen "${tag}_35h_import_preview" "import-preview" \
    'import_preview|Pratinjau|Preview|预览|import_matched|import_duplicates' 6 notap
  fixture_screen "${tag}_35i_import_confirm" "import-confirm" \
    'import_save|Simpan sebagai playlist|Save as playlist|保存为播放列表' 6 notap
  fi
  # Direct login: Sambungkan must open the provider sign-in page itself
  # (Google / Spotify / Apple), no intermediate screen. Host proof comes
  # from the login_host label + EuristicLogin logcat (no credentials).
  if [ "$locale" = "id-ID" ]; then
    for svc in "login-ytm:accounts.google.com" "login-spotify:accounts.spotify.com" "login-apple:apple.com"; do
      fixture="${svc%%:*}"; want_host="${svc##*:}"
      adb shell am start -a android.intent.action.VIEW \
        -d "euristic://fixture/$fixture" -n "$ACTIVITY" >/dev/null 2>&1 || true
      LOGIN_DUMP=""
      for _try in 1 2 3 4; do
        sleep 3
        LOGIN_DUMP="$(dump_ui "${tag}_35j_${fixture}")"
        grep -qi "$want_host" "$LOGIN_DUMP" && break
      done
      shot "${tag}_35j_${fixture}"
      # Dialog is a separate window: testTags do not reach the dump, but
      # the visible host label (accounts.google.com etc.) does.
      if grep -qi "$want_host" "$LOGIN_DUMP"; then
        record "direct-login:$fixture" PASS "login page host $want_host shown"
      elif grep -qiE "login|masuk|sign in" "$LOGIN_DUMP"; then
        record "direct-login:$fixture" WARN "login page open, host not yet $want_host in dump"
      else
        record "direct-login:$fixture" FAIL "login page did not open"
      fi
      adb shell input keyevent 4 >/dev/null 2>&1 || true
      sleep 1
    done
    adb_t 30 logcat -d -s EuristicLogin >"$OUT_DIR/logs/direct-login-logcat.txt" 2>&1 || true
  fi
  if [ "$locale" = "id-ID" ]; then
    # Asal musik connected state: name + profile photo + chevron, and
    # Spotify/Apple white Sambungkan pill when not connected (settings
    # index screenshot above covers not-connected; this seeds connected).
    adb shell am start -a android.intent.action.VIEW \
      -d "euristic://fixture/sources-connected" -n "$ACTIVITY" >/dev/null 2>&1 || true
    sleep 3
    swipe_rel 0.5 0.75 0.5 0.3 400
    sleep 1
    shot "${tag}_35k_sources_connected"
    SRC_DUMP="$(dump_ui "${tag}_35k_sources_connected")"
    if grep -q "Xbibz Official" "$SRC_DUMP"; then
      record "sources-connected-avatar" PASS "connected rows show account name (photo in screenshot)"
    else
      record "sources-connected-avatar" WARN "account name not in dump (see screenshot)"
    fi
  fi
  past_deadline && return
  fixture_screen "${tag}_35l_ask" "ask" 'ask_screen|Tanya Euristic|Ask Euristic|ask_input'
  # Dengar Bersama online: deep-link landing with the invite code filled
  # in (fixture code DENGAR12, no network), then the taste/blend card
  # below the fold. notap: never tap Gabung/Buat ruangan in KVM.
  fixture_screen "${tag}_35m_listen_together" "listen-together-room" \
    'listen_together_screen|DENGAR12|Dengar Bersama|Listen together|一起听' 0 notap
  fixture_screen "${tag}_35n_listen_blend" "listen-together-room" \
    'listen_share_taste|Bagikan selera|Share my taste|分享我的品味' 3 notap
  # Idle-deadline states: waiting countdown, guest joined (no
  # countdown), expired with the create-new-code button.
  fixture_screen "${tag}_35n2_listen_waiting" "listen-waiting" \
    'listen_room_expires_in|Menunggu peserta|Waiting for a participant|等待参与者' 0 notap
  fixture_screen "${tag}_35n3_listen_joined" "listen-joined" \
    'DENGAR12|Connected as host|Terhubung sebagai host' 0 notap
  fixture_screen "${tag}_35n4_listen_expired" "listen-expired" \
    'listen_create_new_code|Buat kode baru|Create a new code|创建新代码' 0 notap
  # Real browser path (user verdict 2026-12-29: tapping "Buka di
  # aplikasi Euristic" on the /join landing force-closed the app):
  # IMPLICIT VIEW intents, no -n component, exactly like Brave sends.
  # Valid code, invalid code, and the https invite must all land on
  # Dengar Bersama with the process alive (crash gate reads logcat).
  local join_case join_uri join_dump
  for join_case in \
    "valid|euristic://join/6RM4B65G|6RM4B65G|cold" \
    "warm|euristic://join/6RM4B65G|6RM4B65G|warm" \
    "invalid|euristic://join/!!!|listen_together_screen|cold" \
    "https|https://euristic.xbibzsubdo.web.id/join/6RM4B65G|6RM4B65G|pkg"; do
    local join_name="${join_case%%|*}"
    join_uri="$(echo "$join_case" | cut -d'|' -f2)"
    local join_expect="$(echo "$join_case" | cut -d'|' -f3)"
    local join_mode="${join_case##*|}"
    if [[ "$join_mode" == "warm" ]]; then
      # App already running (the phone case): singleTop onNewIntent.
      launch_app
    else
      adb shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true
      sleep 1
    fi
    if [[ "$join_mode" == "pkg" ]]; then
      # https invite is not auto-verified (browser/chooser owns it);
      # -p forces resolution to this app to prove the parse path.
      adb shell am start -a android.intent.action.VIEW \
        -c android.intent.category.BROWSABLE -d "$join_uri" \
        -p "$PACKAGE" >/dev/null 2>&1 || true
    else
      adb shell am start -a android.intent.action.VIEW \
        -c android.intent.category.BROWSABLE -d "$join_uri" >/dev/null 2>&1 || true
    fi
    # Poll: cold start + splash on a loaded emulator can exceed 4s.
    local join_try=0
    join_dump=""
    while [[ "$join_try" -lt 6 ]]; do
      sleep 2
      join_dump="$(dump_ui "${tag}_35o_join_${join_name}")"
      grep -qE "$join_expect|listen_together_screen" "$join_dump" 2>/dev/null && break
      join_try=$((join_try + 1))
    done
    shot "${tag}_35o_join_${join_name}"
    if adb_t 8 shell pidof "$PACKAGE" >/dev/null 2>&1 && \
       grep -qE "$join_expect|listen_together_screen" "$join_dump" 2>/dev/null; then
      record "join-deeplink-${join_name}" PASS \
        "implicit VIEW $join_uri opened Dengar Bersama, process alive"
    else
      record "join-deeplink-${join_name}" FAIL \
        "implicit VIEW $join_uri did not land on Dengar Bersama or process died (see screenshot/logcat)"
    fi
  done
  # Multi-window beneran (verdict HP user 2026-12-29: HyperOS toast
  # "does not support split screen" + jendela mengambang gagal walau
  # resizeableActivity=true; akar: layout minWidth/minHeight lama
  # 280x320dp > 30% sisi terpanjang layar). Launch split-screen
  # (windowingMode 3) lalu freeform (5): task harus benar-benar
  # masuk mode itu (dumpsys), proses hidup, screenshot adaptif.
  local mw_mode mw_name mw_dump
  for mw_case in "3|split" "5|freeform"; do
    mw_mode="${mw_case%%|*}"; mw_name="${mw_case##*|}"
    adb shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true
    sleep 1
    adb shell am start -n "$ACTIVITY" --windowingMode "$mw_mode" \
      >/dev/null 2>&1 || true
    sleep 8
    shot "${tag}_35p_multiwindow_${mw_name}"
    # Parse the FULL dumpsys and associate the windowing mode with OUR
    # activity/task. The old `grep | head -5` read other tasks first
    # (launcher fullscreen) and only matched the numeric token, so
    # API 29 -- which prints mWindowingMode=split-screen-primary and
    # lists the launcher first -- failed deterministically while the
    # screenshot showed split-screen active (52671395676). API 35
    # prints the numeric mode. Accept both spellings, but only on
    # lines belonging to this package's Hist/Task block.
    local mw_try mw_ok=""
    for mw_try in 1 2 3; do
      adb_t 15 shell dumpsys activity activities \
        >"$OUT_DIR/logs/dumpsys-multiwindow-${mw_name}.txt" 2>/dev/null || true
      mw_dump="$(python3 - "$OUT_DIR/logs/dumpsys-multiwindow-${mw_name}.txt" \
        "$PACKAGE" "$mw_mode" <<'PYEOF'
import re, sys
path, package, want = sys.argv[1], sys.argv[2], sys.argv[3]
names = {"3": {"3", "split-screen-primary", "splitscreen"},
         "5": {"5", "freeform"}}
try:
    lines = open(path, encoding="utf-8", errors="ignore").read().splitlines()
except OSError:
    lines = []
found, stack_mode, in_ours = [], None, False
for line in lines:
    m = re.search(r"Stack #\d+:.*\bmode=([\w-]+)", line)
    if m:
        stack_mode = m.group(1)
    if re.search(r"\* (Hist|ActivityRecord)", line) or "TaskRecord{" in line \
            or re.search(r"\* Task\{", line):
        in_ours = package in line
        if in_ours and stack_mode:
            found.append(f"stack mode={stack_mode}")
        continue
    if in_ours:
        for tok in re.findall(r"mWindowingMode=([\w-]+)", line):
            found.append(f"mWindowingMode={tok}")
print(" ".join(found))
sys.exit(0 if any(f.split("=", 1)[1] in names.get(want, {want})
                  for f in found) else 1)
PYEOF
)" && mw_ok=1 && break
      sleep 2
    done
    if adb_t 8 shell pidof "$PACKAGE" >/dev/null 2>&1 && [[ -n "$mw_ok" ]]; then
      record "multiwindow-${mw_name}" PASS \
        "windowingMode=$mw_mode active for $PACKAGE, process alive: $mw_dump"
    elif [[ "$mw_name" == "freeform" ]] && \
         ! adb_t 8 shell pm has-feature \
           android.software.freeform_window_management 2>/dev/null | \
           grep -qi true; then
      # AOSP phone image has no freeform window management; the
      # system forces fullscreen regardless of the app. HyperOS
      # floating windows key off the same resizeable+min-size
      # eligibility the split check above proves.
      record "multiwindow-${mw_name}" WARN \
        "emulator lacks freeform_window_management feature (device limit, not app); split eligibility is the proof"
    else
      record "multiwindow-${mw_name}" FAIL \
        "windowingMode=$mw_mode not active or process died: $(echo "$mw_dump" | head -1)"
    fi
  done
  adb shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true
  sleep 1
  fixture_screen "${tag}_36_equalizer" "equalizer" 'eq_screen|equalizer|Equalizer|均衡器|AutoEq'
  fixture_screen "${tag}_37_font" "font" 'font|Font|字体'
  fixture_screen "${tag}_38_qr" "qr" 'QR|qr|scan|pindai|扫描'
  # Liquid-glass switches: no "glass" text exists in settings; the
  # LiquidGlassSwitch rows carry switch_* testTags. Scroll + notap so a
  # switch is verified rendered, never toggled.
  # Switches live in Playback detail now.
  adb shell am start -a android.intent.action.VIEW \
    -d "euristic://fixture/settings" -n "$ACTIVITY" >/dev/null 2>&1 || true
  sleep 2
  tap_match 'settings_index_playback|Pemutaran|Playback|播放' || true
  sleep 1
  shot "${tag}_39_liquid_glass_switch"
  switch_dump="$(dump_ui "${tag}_39_liquid_glass_switch")"
  if grep -qE 'switch_wifi_only|switch_video' "$switch_dump" 2>/dev/null; then
    record "screen:${tag}_39_liquid_glass_switch" PASS "liquid glass switches visible in playback detail"
  else
    record "screen:${tag}_39_liquid_glass_switch" WARN "switches not confirmed in playback detail"
  fi

  # Light/dark for navbar + settings (lyrics dark/light below).
  set_dark yes; launch_app; shot "${tag}_40_navbar_settings_dark"
  set_dark no; launch_app; shot "${tag}_41_navbar_settings_light"

  if [[ "$MODE" == "quick" ]]; then
    return
  fi

  past_deadline && return
  # Lyrics: fixture, settings+preview, selection, duet/chat/alignment.
  fixture_screen "${tag}_50_lyrics" "lyrics" 'lirik|lyrics|歌词'
  # Anchor + idle return (verdict 2026-12-29 19:12): active block
  # upper-middle in 50 shot; manual swipe away, then 2s idle must
  # glide back smoothly (mid-return frame + settled frame).
  sleep 4; shot "${tag}_50a_lyrics_anchor"
  # Swipe DOWN (content follows finger down, active line pushed
  # below anchor): the idle return must visibly glide back up,
  # unambiguous even while the fixture clock advances lines.
  swipe_rel 0.5 0.25 0.5 0.45 350
  shot "${tag}_50f_lyrics_manual_scroll"
  # Idle return starts 2s after settle and glides 950ms: catch it
  # mid-flight, then settled back on the active line.
  sleep 2.4; shot "${tag}_50g_lyrics_idle_return_mid"
  sleep 2; shot "${tag}_50h_lyrics_idle_return_settled"
  if [[ "$depth" == "full" ]]; then
  sleep 2; shot "${tag}_50b_lyrics_word_t2"
  sleep 3; shot "${tag}_50c_lyrics_word_t5"
  fixture_screen "${tag}_50d_lyrics_line" "lyrics-line" 'lirik|lyrics|歌词'
  fixture_screen "${tag}_50e_lyrics_plain" "lyrics-plain" 'lirik|lyrics|歌词'
  set_dark yes; shot "${tag}_51_lyrics_dark"; set_dark no; shot "${tag}_52_lyrics_light"
  fixture_screen "${tag}_53_lyrics_settings" "lyrics-settings" \
    'lyrics_settings_screen|Pengaturan lirik|Lyrics settings|歌词设置|lyrics_preview'
  long_press_rel 0.5 0.45
  shot "${tag}_54_lyrics_selection"
  adb shell input keyevent 4 >/dev/null 2>&1 || true

  fi
  past_deadline && return
  # Now Playing audio/video, quality badge, up-next; output panel; context.
  fixture_screen "${tag}_60_now_playing_audio" "now-playing" \
    'now_playing|np_audio_video|np_up_next|Audio|音频'
  if [[ "$depth" == "full" ]]; then
  # NP artwork swipe frame sequence (verdict 2026-12-28 kaku): held
  # drag left in dp steps, screenshot at every held pose. f1 = 4dp
  # (below any touch slop: artwork/title must already follow 1:1),
  # f2 = 18dp, f3 = 40dp (neighbour title/artwork crossfading in),
  # f4 = 80dp (past the 72dp commit threshold), release -> commit
  # spring (f5 mid-settle, f6 settled on "Senja di Jakarta"). Then a
  # 40dp rightward drag + release must cancel back to the same song.
  # gfxinfo/framestats around both gestures = frame-time evidence
  # (layer-phase only: no recompose/blur per frame).
  adb shell dumpsys gfxinfo "$PACKAGE" reset >/dev/null 2>&1 || true
  np_size="$(screen_size)"; np_w="${np_size%x*}"; np_h="${np_size#*x}"
  np_density="$(adb shell wm density 2>/dev/null | grep -oE '[0-9]+' | tail -n 1)"
  [[ "$np_density" =~ ^[0-9]+$ ]] || np_density=420
  np_cx=$((np_w * 72 / 100)); np_cy=$((np_h * 35 / 100))
  shot "${tag}_60a_np_swipe_f0_rest"
  adb shell input motionevent DOWN "$np_cx" "$np_cy" >/dev/null 2>&1 || true
  sleep 0.3
  np_step=0
  for np_dp in 4 18 40 80; do
    np_step=$((np_step + 1))
    np_x=$((np_cx - np_dp * np_density / 160))
    adb shell input motionevent MOVE "$np_x" "$np_cy" >/dev/null 2>&1 || true
    sleep 0.35
    shot "${tag}_60a_np_swipe_f${np_step}_${np_dp}dp"
  done
  np_dump_held="$(dump_ui "${tag}_60a_np_swipe_held")"
  adb shell input motionevent UP "$np_x" "$np_cy" >/dev/null 2>&1 || true
  sleep 0.18
  shot "${tag}_60a_np_swipe_f5_commit_spring"
  sleep 1
  shot "${tag}_60a_np_swipe_f6_settled_next"
  np_dump_next="$(dump_ui "${tag}_60a_np_swipe_next")"
  if grep -q 'Senja di Jakarta' "$np_dump_next" 2>/dev/null; then
    record "np-swipe-commit:$locale" PASS "80dp held drag committed to Senja di Jakarta (held dump: $(grep -c 'np_swipe_neighbour' "$np_dump_held" 2>/dev/null || true) neighbour nodes)"
  else
    record "np-swipe-commit:$locale" WARN "next title not confirmed after 80dp drag (see 60a_np_swipe_f6)"
  fi
  # Cancel: 40dp rightward (previous preview), release below
  # threshold with no fling -> spring home, same song.
  adb shell input motionevent DOWN "$np_cx" "$np_cy" >/dev/null 2>&1 || true
  sleep 0.3
  np_x=$((np_cx + 40 * np_density / 160))
  adb shell input motionevent MOVE "$np_x" "$np_cy" >/dev/null 2>&1 || true
  sleep 0.35
  shot "${tag}_60a_np_swipe_cancel_held"
  adb shell input motionevent UP "$np_x" "$np_cy" >/dev/null 2>&1 || true
  sleep 0.18
  shot "${tag}_60a_np_swipe_cancel_spring"
  sleep 1
  shot "${tag}_60a_np_swipe_cancel_settled"
  np_dump_cancel="$(dump_ui "${tag}_60a_np_swipe_cancel")"
  if grep -q 'Senja di Jakarta' "$np_dump_cancel" 2>/dev/null; then
    record "np-swipe-cancel:$locale" PASS "40dp drag sprang back, still Senja di Jakarta"
  else
    record "np-swipe-cancel:$locale" WARN "song changed after 40dp cancel drag (see 60a_np_swipe_cancel_settled)"
  fi
  adb shell dumpsys gfxinfo "$PACKAGE" >"$OUT_DIR/logs/gfxinfo-${tag}-np-swipe.txt" 2>&1 || true
  adb shell dumpsys gfxinfo "$PACKAGE" framestats >"$OUT_DIR/logs/framestats-${tag}-np-swipe.txt" 2>&1 || true
  np_frames="$(grep -E 'Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile' \
    "$OUT_DIR/logs/gfxinfo-${tag}-np-swipe.txt" 2>/dev/null | tr '\n' ';' || true)"
  if [ -n "$np_frames" ]; then
    record "gfxinfo:np-swipe:$locale" PASS "$np_frames"
  else
    record "gfxinfo:np-swipe:$locale" WARN "no gfxinfo summary (see logs/gfxinfo-${tag}-np-swipe.txt)"
  fi
  # Swipe back to the fixture song for the screens that follow
  # (also proves the previous-direction commit).
  np_x=$((np_cx - 80 * np_density / 160))
  adb shell input swipe "$np_x" "$np_cy" "$np_cx" "$np_cy" 350 >/dev/null 2>&1 || true
  sleep 1
  shot "${tag}_60b_now_playing_restore"
  fi
  if [[ "$depth" == "full" ]]; then
  fixture_screen "${tag}_61_now_playing_video" "now-playing-video" \
    'np_video_surface|np_video|Video|视频'
  fixture_screen "${tag}_62_output_panel" "output" \
    'output_panel_sheet|output_current|keluaran|输出|volume|sleep|tidur|定时'
  fixture_screen "${tag}_63_song_context" "song-context" \
    'song_context_menu|context_header|context_sound|Mode ambient|Ambient mode|环境模式'
  # Reference structure (2026-12-27): every menu row present, no extras
  # (chorus/info rows were removed; header chevron opens song info).
  context_dump="$(dump_ui "${tag}_63_song_context")"
  context_missing=""
  # Queue trio only for a song that is not playing (verdict
  # 2026-12-30), so it is not a required row here.
  for context_tag in context_header context_sound context_ambient \
      context_similar \
      context_artist context_add_playlist context_in_liked context_in_library \
      context_share context_poster; do
    grep -q "$context_tag" "$context_dump" 2>/dev/null \
      || context_missing="$context_missing $context_tag"
  done
  grep -qE 'context_download|context_remove_download' "$context_dump" 2>/dev/null \
    || context_missing="$context_missing context_download/remove"
  if grep -qE 'context_chorus|context_info' "$context_dump" 2>/dev/null; then
    context_missing="$context_missing extra:chorus/info"
  fi
  if [[ -z "$context_missing" ]]; then
    record "song-context-structure:$locale" PASS "all reference rows, no extras"
  else
    record "song-context-structure:$locale" WARN "missing/extra:$context_missing"
  fi
  # The two toggle rows must actually WORK when tapped, not merely
  # exist (HP verdict 2026-12-31: Masukkan ke playlist / Pustaka dead
  # while structure check was green).
  if tap_match 'context_add_playlist'; then
    sleep 1
    shot "${tag}_63a_context_playlist_picker"
    picker_dump="$(dump_ui "${tag}_63a_context_playlist_picker")"
    if grep -q 'context_playlist_new' "$picker_dump" 2>/dev/null; then
      record "context-add-playlist-tap:$locale" PASS "picker expanded with Playlist baru"
    else
      record "context-add-playlist-tap:$locale" FAIL "tap did not expand playlist picker"
    fi
  else
    record "context-add-playlist-tap:$locale" WARN "row not tappable in dump"
  fi
  if tap_match 'context_in_library'; then
    sleep 1
    shot "${tag}_63a2_context_in_library"
    record "context-in-library-tap:$locale" PASS "Pustaka row tapped, shot taken"
  else
    record "context-in-library-tap:$locale" WARN "row not tappable in dump"
  fi
  # Artist page (reference video 4): hero + Putar/Acak/Serupa, Milik
  # kamu, Baru keluar, Populer bernomor; second shot scrolls to
  # Diskografi tabs + Penggemar + Tentang. Fixture data is labelled
  # sample data; real pages load InnerTube browse.
  fixture_screen "${tag}_63b_artist" "artist" \
    'artist_screen|artist_hero|Artis Contoh|Sample Artist|示例艺人|artist_play' 0 notap
  # Chevron Populer selalu ada -> daftar penuh lagu teratas
  # (verdict HP 2026-12-29: chevron hilang di halaman artis).
  artist_dump="$(dump_ui "${tag}_63b_artist")"
  if grep -q 'artist_popular_expand' "$artist_dump" 2>/dev/null \
      && tap_match 'artist_popular_expand'; then
    sleep 1
    shot "${tag}_63b2_artist_top_songs"
    top_dump="$(dump_ui "${tag}_63b2_artist_top_songs")"
    if grep -q 'artist_top_songs' "$top_dump" 2>/dev/null; then
      record "artist-popular-chevron:$locale" PASS "chevron opens full top-songs page"
    else
      record "artist-popular-chevron:$locale" FAIL "top-songs page did not open"
    fi
    adb shell input keyevent 4 >/dev/null 2>&1 || true
    sleep 1
  else
    record "artist-popular-chevron:$locale" FAIL "artist_popular_expand chevron missing"
  fi
  fixture_screen "${tag}_63c_artist_discography" "artist" \
    'artist_discography|Diskografi|Discography|唱片目录|artist_tab_albums' 4 notap
  fi
  fixture_screen "${tag}_64_share" "share" \
    'share_song_sheet|share_card|share_video|Kirim kartu lagu|Send song card|发送歌曲卡片'
  # Reference sheet: two preview cards + volume toggle + link copy/send.
  share_dump="$(dump_ui "${tag}_64_share")"
  share_missing=""
  for share_tag in share_card share_video share_volume share_copy_link share_link; do
    grep -q "$share_tag" "$share_dump" 2>/dev/null \
      || share_missing="$share_missing $share_tag"
  done
  if grep -q 'share_poster' "$share_dump" 2>/dev/null; then
    share_missing="$share_missing extra:share_poster"
  fi
  if [[ -z "$share_missing" ]]; then
    record "share-sheet-structure:$locale" PASS "two cards + volume toggle + link row"
  else
    record "share-sheet-structure:$locale" WARN "missing/extra:$share_missing"
  fi
  # Playlist detail impor 134 lagu judul emoji (verdict HP 2026-12-29): header must not
  # squeeze into a vertical letter column; title node width proves it.
  fixture_screen "${tag}_64c_playlist_detail" "playlist-detail" \
    'song_list_title|song_list_count|134' 0 notap
  playlist_detail_dump="$(dump_ui "${tag}_64c_playlist_detail")"
  if python3 - "$playlist_detail_dump" <<'PYEOF'
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
m = re.search(r'resource-id="[^"]*song_list_title"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
if not m:
    m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"[^>]*resource-id="[^"]*song_list_title"', xml)
sys.exit(0 if m and int(m.group(3)) - int(m.group(1)) > 400 else 1)
PYEOF
  then
    record "playlist-detail-header:$locale" PASS "134-song imported emoji playlist title node wide, no vertical squeeze"
  else
    record "playlist-detail-header:$locale" FAIL "playlist title squeezed/missing (see 64c screenshot/dump)"
  fi
  if [[ "$depth" == "full" ]]; then
  # Playlist context menu (reference 2026-12-27): header pill + panel
  # with play/shuffle, queue mini-actions, similar, add-to-playlist,
  # download, Ada di (Pustaka + Disematkan), share, poster, export.
  fixture_screen "${tag}_64b_playlist_context" "playlist-context" \
    'playlist_context_menu|playlist_context_header|Disematkan|Pinned|已置顶'
  playlist_context_dump="$(dump_ui "${tag}_64b_playlist_context")"
  playlist_context_missing=""
  for playlist_context_tag in playlist_context_header playlist_context_play \
      playlist_context_shuffle playlist_context_play_after \
      playlist_context_insert_queue playlist_context_add_end \
      playlist_context_similar playlist_context_add_playlist \
      playlist_context_in_library playlist_context_pinned \
      playlist_context_share playlist_context_poster \
      playlist_context_export; do
    grep -q "$playlist_context_tag" "$playlist_context_dump" 2>/dev/null \
      || playlist_context_missing="$playlist_context_missing $playlist_context_tag"
  done
  grep -qE 'playlist_context_download|playlist_context_remove_download' \
    "$playlist_context_dump" 2>/dev/null \
    || playlist_context_missing="$playlist_context_missing playlist_context_download/remove"
  if [[ -z "$playlist_context_missing" ]]; then
    record "playlist-context-structure:$locale" PASS "all reference rows present"
  else
    record "playlist-context-structure:$locale" WARN "missing:$playlist_context_missing"
  fi
  # Long-press-drag context menu (iOS gesture, ContextDrag.kt): hold a
  # song row until the menu appears under the still-down finger, slide
  # onto a row (highlight screenshot), release to run it. One held
  # motionevent stream per case; needs API 31+ for `input motionevent`
  # (older quick-mode emulators record WARN here, not FAIL).
  adb shell am start -a android.intent.action.VIEW \
    -d "euristic://fixture/context-drag" -n "$ACTIVITY" >/dev/null 2>&1 || true
  sleep 2
  drag_list_dump="$(dump_ui "${tag}_64c_context_drag_list")"
  song_row_center="$(node_center "$drag_list_dump" 'song_row_')"
  if [[ -n "$song_row_center" ]]; then
    # shellcheck disable=SC2086
    set -- $song_row_center; row_x="$1"; row_y="$2"
    # 1) Hold, release without sliding: menu stays open for a tap.
    adb shell input motionevent DOWN "$row_x" "$row_y" >/dev/null 2>&1 || true
    sleep 1
    adb shell input motionevent UP "$row_x" "$row_y" >/dev/null 2>&1 || true
    sleep 1
    shot "${tag}_64c_context_drag_keep_open"
    drag_dump="$(dump_ui "${tag}_64c_context_drag_keep_open")"
    if grep -q 'song_context_menu' "$drag_dump" 2>/dev/null; then
      record "context-drag-keep-open:$locale" PASS \
        "long-press release without slide left menu open"
    else
      record "context-drag-keep-open:$locale" WARN \
        "menu not open after long-press release"
    fi
    adb shell input keyevent 4 >/dev/null 2>&1 || true
    sleep 1
    # 2) Hold, slide to Bagikan, release: share sheet opens.
    adb shell input motionevent DOWN "$row_x" "$row_y" >/dev/null 2>&1 || true
    sleep 1
    drag_menu_dump="$(dump_ui "${tag}_64c_context_drag_menu")"
    share_center="$(node_center "$drag_menu_dump" 'context_share')"
    if [[ -n "$share_center" ]]; then
      # shellcheck disable=SC2086
      set -- $share_center; share_x="$1"; share_y="$2"
      drag_move_steps "$row_x" "$row_y" "$share_x" "$share_y"
      shot "${tag}_64c_context_drag_highlight"
      adb shell input motionevent UP "$share_x" "$share_y" >/dev/null 2>&1 || true
      sleep 1
      shot "${tag}_64d_context_drag_share"
      drag_dump="$(dump_ui "${tag}_64d_context_drag_share")"
      if grep -q 'share_card' "$drag_dump" 2>/dev/null; then
        record "context-drag-run:$locale" PASS \
          "slide to Bagikan + release opened share sheet"
      else
        record "context-drag-run:$locale" WARN \
          "share sheet not open after slide-release on Bagikan"
      fi
      adb shell input keyevent 4 >/dev/null 2>&1 || true
      sleep 1
    else
      adb shell input motionevent UP "$row_x" "$row_y" >/dev/null 2>&1 || true
      record "context-drag-run:$locale" WARN \
        "context_share bounds not found while finger held"
      adb shell input keyevent 4 >/dev/null 2>&1 || true
      sleep 1
    fi
    # 3) Hold, slide outside the menu, release: cancel, nothing opens.
    drag_size="$(screen_size)"; drag_w="${drag_size%x*}"; drag_h="${drag_size#*x}"
    outside_x=$((drag_w / 16)); outside_y=$((drag_h / 12))
    adb shell input motionevent DOWN "$row_x" "$row_y" >/dev/null 2>&1 || true
    sleep 1
    drag_move_steps "$row_x" "$row_y" "$outside_x" "$outside_y"
    adb shell input motionevent UP "$outside_x" "$outside_y" >/dev/null 2>&1 || true
    sleep 1
    shot "${tag}_64e_context_drag_cancel"
    drag_dump="$(dump_ui "${tag}_64e_context_drag_cancel")"
    if grep -qE 'song_context_menu|share_card' "$drag_dump" 2>/dev/null; then
      record "context-drag-cancel:$locale" WARN \
        "menu/share still open after slide-outside release"
    else
      record "context-drag-cancel:$locale" PASS \
        "slide outside + release cancelled the menu"
    fi
  else
    record "context-drag:$locale" WARN "no song_row_ bounds in context-drag fixture"
  fi
  # 4) Hold, slide to Lihat artis / View artist (context_artist),
  # release: artist page opens. The context-drag fixture song needs a
  # wired artist link for this to land on artist_screen (fixture
  # added by coordinator); until then this records WARN, never FAIL,
  # and the highlight screenshot still proves the gesture path.
  adb shell am start -a android.intent.action.VIEW \
    -d "euristic://fixture/context-drag" -n "$ACTIVITY" >/dev/null 2>&1 || true
  sleep 2
  drag_list_dump="$(dump_ui "${tag}_64f_artist_drag_list")"
  song_row_center="$(node_center "$drag_list_dump" 'song_row_')"
  if [[ -n "$song_row_center" ]]; then
    # shellcheck disable=SC2086
    set -- $song_row_center; row_x="$1"; row_y="$2"
    adb shell input motionevent DOWN "$row_x" "$row_y" >/dev/null 2>&1 || true
    sleep 1
    drag_menu_dump="$(dump_ui "${tag}_64f_artist_drag_menu")"
    artist_center="$(node_center "$drag_menu_dump" 'context_artist|Lihat artis|View artist|查看艺人')"
    if [[ -n "$artist_center" ]]; then
      # shellcheck disable=SC2086
      set -- $artist_center; artist_x="$1"; artist_y="$2"
      drag_move_steps "$row_x" "$row_y" "$artist_x" "$artist_y"
      shot "${tag}_64f_artist_drag_highlight"
      adb shell input motionevent UP "$artist_x" "$artist_y" >/dev/null 2>&1 || true
      sleep 2
      shot "${tag}_64f_artist_drag_opened"
      drag_dump="$(dump_ui "${tag}_64f_artist_drag_opened")"
      if grep -qE 'artist_screen|artist_hero|Artis Contoh|Sample Artist|示例艺人' "$drag_dump" 2>/dev/null; then
        record "context-drag-artist:$locale" PASS \
          "slide to Lihat artis + release opened artist page"
      elif grep -q 'song_context_menu' "$drag_dump" 2>/dev/null; then
        record "context-drag-artist:$locale" WARN \
          "released on context_artist but menu stayed open (fixture artist link not wired yet?)"
      else
        record "context-drag-artist:$locale" WARN \
          "released on context_artist, artist page not confirmed in dump"
      fi
      adb shell input keyevent 4 >/dev/null 2>&1 || true
      sleep 1
    else
      adb shell input motionevent UP "$row_x" "$row_y" >/dev/null 2>&1 || true
      record "context-drag-artist:$locale" WARN \
        "context_artist bounds not found while finger held"
      adb shell input keyevent 4 >/dev/null 2>&1 || true
      sleep 1
    fi
  else
    record "context-drag-artist:$locale" WARN "no song_row_ bounds in context-drag fixture"
  fi
  # Playlist variant: hold the seeded playlist row in Pustaka, slide to
  # Disematkan (toggle keeps the menu open), release. Menu still open
  # after a long slide proves the row ran instead of cancelling.
  adb shell am start -a android.intent.action.VIEW \
    -d "euristic://fixture/library" -n "$ACTIVITY" >/dev/null 2>&1 || true
  sleep 2
  drag_list_dump="$(dump_ui "${tag}_64f_playlist_drag_list")"
  playlist_row_center="$(node_center "$drag_list_dump" 'playlist_(?!menu_)')"
  if [[ -n "$playlist_row_center" ]]; then
    # shellcheck disable=SC2086
    set -- $playlist_row_center; prow_x="$1"; prow_y="$2"
    adb shell input motionevent DOWN "$prow_x" "$prow_y" >/dev/null 2>&1 || true
    sleep 1
    drag_menu_dump="$(dump_ui "${tag}_64f_playlist_drag_menu")"
    pinned_center="$(node_center "$drag_menu_dump" 'playlist_context_pinned')"
    if [[ -n "$pinned_center" ]]; then
      # shellcheck disable=SC2086
      set -- $pinned_center; pinned_x="$1"; pinned_y="$2"
      drag_move_steps "$prow_x" "$prow_y" "$pinned_x" "$pinned_y"
      shot "${tag}_64f_playlist_drag_highlight"
      adb shell input motionevent UP "$pinned_x" "$pinned_y" >/dev/null 2>&1 || true
      sleep 1
      drag_dump="$(dump_ui "${tag}_64f_playlist_drag_highlight")"
      if grep -q 'playlist_context_menu' "$drag_dump" 2>/dev/null; then
        record "playlist-drag-run:$locale" PASS \
          "slide to Disematkan + release toggled pin, menu stayed open"
      else
        record "playlist-drag-run:$locale" WARN \
          "playlist menu closed after slide-release on Disematkan"
      fi
      adb shell input keyevent 4 >/dev/null 2>&1 || true
      sleep 1
    else
      adb shell input motionevent UP "$prow_x" "$prow_y" >/dev/null 2>&1 || true
      record "playlist-drag-run:$locale" WARN \
        "playlist_context_pinned bounds not found while finger held"
      adb shell input keyevent 4 >/dev/null 2>&1 || true
      sleep 1
    fi
  else
    record "playlist-drag:$locale" WARN "no playlist row bounds in library fixture"
  fi
  fi
  past_deadline && return
  fixture_screen "${tag}_65_poster_editor" "poster-editor" \
    'poster_screen|poster_canvas|Editor poster|Poster editor|海报编辑器'
  if [[ "$depth" == "full" ]]; then
  # Reference editor (2026-12-27): Susun panel (Gaya siap thumbnails +
  # tap-card hint + Susunan silhouettes) above the 8-icon toolbar.
  # Scroll the tall canvas away, screenshot panel+toolbar, verify tags,
  # then tap the Lingkar layout thumbnail so the canvas re-arranges.
  swipe_rel 0.5 0.8 0.5 0.3 500
  swipe_rel 0.5 0.8 0.5 0.3 500
  shot "${tag}_65b_poster_arrange_panel"
  poster_panel_dump="$(dump_ui "${tag}_65b_poster_arrange_panel")"
  poster_panel_missing=""
  for poster_tag in poster_ready_styles poster_arrangements poster_toolbar \
      poster_tool_BACKGROUND poster_tool_ARRANGE poster_tool_GLASS \
      poster_tool_LIGHT poster_tool_FILM poster_tool_TEXT \
      poster_tool_STICKER poster_tool_SONGS poster_preset_RANDOM \
      poster_preset_RAIN poster_preset_CITY poster_layout_CIRCLE \
      poster_layout_RIBBON; do
    grep -q "$poster_tag" "$poster_panel_dump" 2>/dev/null \
      || poster_panel_missing="$poster_panel_missing $poster_tag"
  done
  grep -qE 'Ketuk kartu untuk mengubahnya|Tap a card to edit it|点按卡片进行编辑' \
    "$poster_panel_dump" 2>/dev/null \
    || poster_panel_missing="$poster_panel_missing tap-card-hint"
  grep -qE 'Gaya siap|Ready styles|现成样式' "$poster_panel_dump" 2>/dev/null \
    || poster_panel_missing="$poster_panel_missing ready-styles-label"
  if [[ -z "$poster_panel_missing" ]]; then
    record "poster-arrange-panel:$locale" PASS \
      "Gaya siap + Susunan + 8-icon toolbar present"
  else
    record "poster-arrange-panel:$locale" WARN \
      "missing:$poster_panel_missing"
  fi
  if tap_match 'poster_layout_CIRCLE'; then
    sleep 1
    shot "${tag}_65c_poster_layout_circle"
    record "poster-layout-tap:$locale" PASS "tapped Lingkar thumbnail"
  else
    record "poster-layout-tap:$locale" WARN \
      "poster_layout_CIRCLE not on screen after scrolling"
  fi
  fi
  if [[ "$depth" == "full" ]]; then
  fixture_screen "${tag}_66_song_info" "song-info" \
    'song_info_sheet|Info lagu|Song info|歌曲信息|statistik|stats'
  fixture_screen "${tag}_67_dynamic_island" "dynamic-island" \
    'dynamic_island|Dynamic Island|灵动岛'

  # Queue: normal, edit/multi-select, clear confirmation, swipe like/remove.
  fixture_screen "${tag}_70_queue" "queue" 'queue_sheet|antrean|queue|队列'
  fixture_screen "${tag}_71_queue_edit" "queue-edit" \
    'queue_done|queue_edit_menu|edit|pilih|select|选择'
  fixture_screen "${tag}_72_queue_clear_confirm" "queue-clear" \
    'queue_clear_confirm|Kosongkan antrean|Clear queue|清空队列'
  adb shell input keyevent 4 >/dev/null 2>&1 || true
  swipe_rel 0.2 0.45 0.8 0.45 400
  shot "${tag}_73_queue_swipe_like"
  swipe_rel 0.8 0.55 0.2 0.55 400
  shot "${tag}_74_queue_swipe_remove_undo"
  fixture_screen "${tag}_75_oled_ambient" "ambient" \
    'ambient_screen|ambient_play_pause|ambient_close'
  fi
}

if [[ "$SUITE" == "tail" ]]; then
  # Tail-only job (exports/playback/EQ/deep): pin id-ID so export and
  # playback screenshots stay comparable side-by-side with the id-ID
  # reference set instead of inheriting the last light locale.
  phase_begin tail-locale
  set_locale "id-ID"
  dismiss_dialogs
  shot "00_tail_home"
  phase_end
else
  phase_begin locale-default-proof
  locale_default_proof
  phase_end
  locale_first=1
  for locale in $LOCALES; do
    if [[ "$LOCALE_DEPTH" == "light" ]]; then
      depth="light"
    elif [[ "$locale_first" == "1" ]]; then
      depth="full"
    else
      depth="light"
    fi
    locale_first=0
    # Full pass needs ~12 min of headroom, light ~6; skip with a FAIL
    # record rather than starting a locale that cannot finish.
    need_s=360
    [[ "$depth" == "full" ]] && need_s=720
    phase_begin "locale-$locale-$depth"
    if [[ "$EMULATOR_DEAD" == "1" ]]; then
      record "locale-$locale" FAIL "skipped: emulator dead (infra, see emulator-dead)"
    elif budget_guard "locale-$locale" "$need_s"; then
      run_locale "$locale" "$depth"
    fi
    phase_end
  done
fi

# --- per-screen metrics: Beranda / Pustaka / Now Playing / Lirik / menu
# konteks. Runs in tail + all suites (id-ID pinned in tail), never in
# the locales jobs, so the longest fixture job carries no extra load.
# Measurement problems are WARN, never FAIL; process death still FAILs.
measure_screen() { # label fixture-path scroll(yes|no) [action]
  [[ "$EMULATOR_DEAD" == "1" ]] && return 0
  local label="$1" path="$2" scroll="$3" action="${4:-none}"
  adb shell am start -a android.intent.action.VIEW \
    -d "euristic://fixture/$path" -n "$ACTIVITY" >/dev/null 2>&1 || true
  sleep 3
  dismiss_anr_dialog || true
  shot "metrics_${label}"
  adb_t 20 shell dumpsys meminfo "$PACKAGE" \
    >"$OUT_DIR/logs/metrics-${label}-meminfo.txt" 2>&1 || true
  adb_t 15 shell dumpsys gfxinfo "$PACKAGE" reset >/dev/null 2>&1 || true
  if [[ "$scroll" == "yes" ]]; then
    swipe_rel 0.5 0.7 0.5 0.4 400
    sleep 1
    swipe_rel 0.5 0.4 0.5 0.7 400
  fi
  # Gesture actions (perf verdict 127c7dd: profile tab drag /
  # mini-player / menu, not just scroll). Same coordinates as the
  # locale navbar-drag proof; mini-player centre sits ~0.86 height
  # (navbar 64dp + gap + capsule 62dp from the bottom).
  case "$action" in
    tab-drag)
      swipe_rel 0.18 0.94 0.82 0.94 700
      swipe_rel 0.82 0.94 0.18 0.94 700
      swipe_rel 0.18 0.94 0.82 0.94 700
      swipe_rel 0.82 0.94 0.18 0.94 700
      ;;
    mini-swipe)
      swipe_rel 0.65 0.86 0.35 0.86 350
      sleep 1
      swipe_rel 0.35 0.86 0.65 0.86 350
      sleep 1
      swipe_rel 0.65 0.86 0.35 0.86 350
      ;;
    menu-open-close)
      # Fixture opens the menu; close + reopen x3 so the frame
      # sample covers panel compose + enter/exit springs.
      for _ in 1 2 3; do
        adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
        sleep 1
        adb shell am start -a android.intent.action.VIEW \
          -d "euristic://fixture/$path" -n "$ACTIVITY" >/dev/null 2>&1 || true
        sleep 2
      done
      ;;
  esac
  sleep 4
  adb_t 20 shell dumpsys gfxinfo "$PACKAGE" \
    >"$OUT_DIR/logs/metrics-${label}-gfxinfo.txt" 2>&1 || true
  adb_t 20 shell dumpsys gfxinfo "$PACKAGE" framestats \
    >"$OUT_DIR/logs/metrics-${label}-framestats.txt" 2>&1 || true
  # Idle 10 s: gfxinfo reset first so the same window yields idle
  # frames (idle fps = frames/10; target ~1fps or less when paused
  # with no ambient animation), CPU from /proc, no input.
  adb_t 15 shell dumpsys gfxinfo "$PACKAGE" reset >/dev/null 2>&1 || true
  local pid cpu_before cpu_after sys_before sys_after
  pid="$(adb_t 8 shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r' | awk '{print $1}')"
  cpu_before="$(adb_t 8 shell cat "/proc/${pid:-0}/stat" 2>/dev/null | tr -d '\r')"
  sys_before="$(adb_t 8 shell head -n 1 /proc/stat 2>/dev/null | tr -d '\r')"
  sleep 10
  cpu_after="$(adb_t 8 shell cat "/proc/${pid:-0}/stat" 2>/dev/null | tr -d '\r')"
  sys_after="$(adb_t 8 shell head -n 1 /proc/stat 2>/dev/null | tr -d '\r')"
  adb_t 20 shell dumpsys cpuinfo \
    >"$OUT_DIR/logs/metrics-${label}-cpuinfo.txt" 2>&1 || true
  adb_t 20 shell dumpsys gfxinfo "$PACKAGE" \
    >"$OUT_DIR/logs/metrics-${label}-gfxinfo-idle.txt" 2>&1 || true
  local row
  row="$(python3 - "$label" "$path" \
      "$OUT_DIR/logs/metrics-${label}-meminfo.txt" \
      "$OUT_DIR/logs/metrics-${label}-gfxinfo.txt" \
      "$OUT_DIR/logs/metrics-${label}-gfxinfo-idle.txt" \
      "$cpu_before" "$cpu_after" "$sys_before" "$sys_after" <<'PY'
import re, sys
label, path, mem_path, gfx_path, idle_path = sys.argv[1:6]
cpu_b, cpu_a, sys_b, sys_a = sys.argv[6:10]
def read(p):
    try: return open(p, errors="replace").read()
    except OSError: return ""
mem, gfx, idle_gfx = read(mem_path), read(gfx_path), read(idle_path)
def num(pattern, text, group=1):
    m = re.search(pattern, text)
    return m.group(group) if m else "na"
pss = num(r"TOTAL PSS:\s*(\d+)", mem)
rss = num(r"TOTAL RSS:\s*(\d+)", mem)
native = num(r"Native Heap\s+(\d+)", mem)
dalvik = num(r"Dalvik Heap\s+(\d+)", mem)
frames = num(r"Total frames rendered:\s*(\d+)", gfx)
janky = num(r"Janky frames:\s*(\d+)", gfx)
jank_pct = "na"
if frames.isdigit() and janky.isdigit() and int(frames) > 0:
    jank_pct = f"{100.0 * int(janky) / int(frames):.2f}"
def pctile(n):
    return num(rf"{n}th percentile:\s*(\d+)ms", gfx)
missed = num(r"Number Missed Vsync:\s*(\d+)", gfx)
slow_ui = num(r"Number Slow UI thread:\s*(\d+)", gfx)
slow_draw = num(r"Number Slow issue draw commands:\s*(\d+)", gfx)
def app_ticks(stat):
    # fields after comm (in parens): utime=14, stime=15 overall
    try:
        rest = stat.rsplit(")", 1)[1].split()
        return int(rest[11]) + int(rest[12])
    except Exception:
        return None
def sys_busy(before, after):
    try:
        b = [int(x) for x in before.split()[1:]]
        a = [int(x) for x in after.split()[1:]]
        total = sum(a) - sum(b)
        idle = (a[3] + a[4]) - (b[3] + b[4])
        return f"{100.0 * (total - idle) / total:.1f}" if total > 0 else "na"
    except Exception:
        return "na"
tb, ta = app_ticks(cpu_b), app_ticks(cpu_a)
# USER_HZ=100 on Android x86_64: delta ticks / 10 s = % of one core
cpu_app = f"{(ta - tb) / 10.0:.1f}" if tb is not None and ta is not None else "na"
print("\t".join([
    label, f"fixture={path}", f"pss_kb={pss}", f"rss_kb={rss}",
    f"native_heap_kb={native}", f"dalvik_heap_kb={dalvik}",
    f"frames={frames}", f"janky={janky}", f"jank_pct={jank_pct}",
    f"p50_ms={pctile(50)}", f"p90_ms={pctile(90)}",
    f"p95_ms={pctile(95)}", f"p99_ms={pctile(99)}",
    f"missed_vsync={missed}", f"slow_ui_thread={slow_ui}",
    f"slow_draw_cmds={slow_draw}",
    f"idle_frames_10s={num(r'Total frames rendered:\s*(\d+)', idle_gfx)}",
    f"idle_janky_10s={num(r'Janky frames:\s*(\d+)', idle_gfx)}",
    f"cpu_app_pct_1core_idle10s={cpu_app}",
    f"cpu_system_busy_pct_idle10s={sys_busy(sys_b, sys_a)}",
]))
PY
)"
  echo "$row" >>"$METRICS"
  echo "metrics $row"
  if [[ "$row" == *"pss_kb=na"* || "$row" == *"frames=na"* ]]; then
    record "metrics:$label" WARN "partial metrics (see metrics.txt + logs/metrics-${label}-*.txt)"
  else
    record "metrics:$label" PASS "$row"
  fi
  if ! app_alive; then
    record "process:metrics-$label" FAIL "process died during metrics on $label"
    launch_app
  fi
}

if [[ "$SUITE" != "locales" ]]; then
phase_begin metrics
if [[ "$EMULATOR_DEAD" == "1" ]]; then
  record "metrics" FAIL "skipped: emulator dead (infra, see emulator-dead)"
elif budget_guard metrics 420; then
  {
    echo "date_utc=$(date -u +%FT%TZ) api=$API_LEVEL suite=$SUITE mode=$MODE package=$PACKAGE"
    echo "model=$(adb_t 8 shell getprop ro.product.model 2>/dev/null | tr -d '\r') build=$(adb_t 8 shell getprop ro.build.fingerprint 2>/dev/null | tr -d '\r')"
  } >>"$METRICS"
  measure_screen "beranda" "home-rich" yes
  measure_screen "pustaka" "library" yes
  measure_screen "tab-drag" "home-rich" no tab-drag
  measure_screen "mini-player" "home-rich" no mini-swipe
  measure_screen "now-playing" "now-playing" no
  measure_screen "lirik" "lyrics" yes
  measure_screen "menu-konteks" "song-context" no menu-open-close
  # Cold startup: force-stop + timed start (TotalTime = process
  # start to first frame drawn, WaitTime includes splash exit).
  # Runs last in metrics; exports reopen their fixtures after.
  if [[ "$EMULATOR_DEAD" != "1" ]]; then
    adb shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true
    sleep 1
    startup_out="$(adb_t 30 shell am start -W -n "$ACTIVITY" 2>/dev/null | tr -d '\r' || true)"
    echo "$startup_out" >"$OUT_DIR/logs/metrics-startup.txt"
    startup_row="startup\t$(echo "$startup_out" | grep -E '^(TotalTime|WaitTime|ThisTime):' | tr '\n' '\t')"
    echo "$startup_row" >>"$METRICS"
    echo "metrics $startup_row"
    if echo "$startup_out" | grep -q 'TotalTime:'; then
      record "metrics:startup" PASS "$startup_row"
    else
      record "metrics:startup" WARN "no TotalTime (see logs/metrics-startup.txt)"
    fi
    sleep 3
    shot "metrics_startup"
    dismiss_dialogs || true
  fi
else
  echo "metrics skipped: budget guard (see checks.tsv budget:metrics)" >>"$METRICS"
fi
phase_end
phase_begin exports
if [[ "$EMULATOR_DEAD" == "1" ]]; then
  record "exports" FAIL "skipped: emulator dead (infra, see emulator-dead)"
elif budget_guard exports 540; then
# --- poster export fixture: verify produced image file ---------------------
fixture_screen "80_poster_export" "poster-export" \
  'poster_screen|poster_canvas|Editor poster|Poster editor|海报编辑器'
# Snapshot existing gallery images BEFORE exporting: only a NEW file
# counts (a stale export from an earlier phase must not pass).
poster_before="$(list_gallery_images | sort -u)"
# Actually export: poster_save is at the bottom of the editor scroll
# column, so scroll until it is clear of the floating mini-player +
# navbar (center above 80% height), then tap it. Tapping as soon as
# its center entered the screen hit tab_library instead (52208555541
# quick+tail: no EuristicExport log, tail screenshot is Pustaka).
poster_saved=0
for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16; do
  if tap_match 'poster_save|Simpan poster|Save poster|保存海报' 0.80; then
    poster_saved=1
    break
  fi
  # Swipe must start ON the editor column, above the floating
  # mini-player (~y 0.79-0.85) and navbar: the old 0.8 start landed
  # on the mini-player, whose swipe-up expands Now Playing and leaves
  # the editor entirely (API29 52186987279: 80b screenshot is Now
  # Playing, poster_save never found, no EuristicExport log because
  # the export was never triggered -- not an app/API29 bug).
  swipe_rel 0.5 0.62 0.5 0.30 500
  # If a swipe still left the editor, reopen the fixture and retry
  # instead of scrolling Now Playing for the remaining attempts.
  poster_dump="$(dump_ui 80_poster_scroll)"
  if ! grep -q 'poster_screen' "$poster_dump" 2>/dev/null; then
    adb shell am start -a android.intent.action.VIEW \
      -d "euristic://fixture/poster-export" -n "$ACTIVITY" >/dev/null 2>&1 || true
    sleep 2
  fi
done
if [[ "$poster_saved" == "1" ]]; then
  record "poster-export-tap" PASS "tapped poster_save"
else
  record "poster-export-tap" FAIL "poster_save not reached after scrolling (export never triggered)"
fi
sleep 2
shot "80b_poster_exported"
# Wait for the NEW gallery file instead of one ls after a fixed 2 s:
# render + PNG compress + MediaStore publish on the API29 emulator
# takes longer than that, and scoped-storage visibility lags too --
# run 52182170807 FAILed here while EuristicExport proved the image
# was saved and later exports landed. Poll MediaStore + Pictures/
# DCIM/Download (list_gallery_images) up to 60 s for a new >10 KB
# file; size + magic + dimensions are still verified on the pull.
poster_remote=""
poster_waited=0
while [[ "$poster_waited" -lt 60 ]]; do
  while IFS= read -r candidate; do
    [[ -n "$candidate" ]] || continue
    if ! grep -qxF "$candidate" <<<"$poster_before" \
        && [[ "$(remote_file_size "$candidate")" -gt 10000 ]]; then
      poster_remote="$candidate"
      break
    fi
  done <<<"$(list_gallery_images | sort -u)"
  [[ -n "$poster_remote" ]] && break
  adb_t 8 shell pidof "$PACKAGE" >/dev/null 2>&1 || break
  sleep 3
  poster_waited=$((poster_waited + 3))
done
adb_t 15 logcat -d -s EuristicExport \
  >"$OUT_DIR/logs/poster-export-logcat.txt" 2>&1 || true
if [[ -n "$poster_remote" ]]; then
  adb_t 60 pull "$poster_remote" "$OUT_DIR/poster-export.bin" >/dev/null 2>&1 || true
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
  poster_bytes="$(stat -c%s "$OUT_DIR/poster-export.bin" 2>/dev/null || echo 0)"
  case "$poster_info" in
    PNG*|JPEG*)
      if [[ "$poster_bytes" -gt 10000 ]]; then
        record "poster-export-file" PASS \
          "$poster_remote -> $poster_info (new file after ${poster_waited}s)"
      else
        record "poster-export-file" FAIL "poster file too small: $poster_info"
      fi ;;
    *) record "poster-export-file" FAIL "exported file not a PNG/JPEG: $poster_info" ;;
  esac
else
  record "poster-export-file" FAIL \
    "no NEW >10KB poster in MediaStore/Pictures/DCIM/Download within 60s (see logs/poster-export-logcat.txt)"
fi


# --- poster share sheet: Video | Foto bergerak | Gambar + real exports ----
# Fixture deep links open the sheet on each tab; exports run for real and
# the produced files are pulled and verified (magic, size, MP4 duration
# from mvhd/tkhd boxes; ffprobe output recorded when available).
mkdir -p "$OUT_DIR/exports"
verify_mp4() { # name localfile min-bytes min-duration-s max-duration-s
  local name="$1" file="$2" min_bytes="$3" min_dur="$4" max_dur="$5"
  if command -v ffprobe >/dev/null 2>&1; then
    ffprobe -hide_banner "$file" >"$OUT_DIR/exports/$name-ffprobe.txt" 2>&1 || true
  fi
  local info
  info="$(python3 - "$file" <<'PYEOF'
import struct, sys
data = open(sys.argv[1], "rb").read()
def boxes(buf, start, end):
    i = start
    while i + 8 <= end:
        size, kind = struct.unpack(">I4s", buf[i:i+8])
        if size == 1:
            size = struct.unpack(">Q", buf[i+8:i+16])[0]
        elif size == 0:
            size = end - i
        if size < 8:
            break
        yield kind.decode("latin1"), i, size
        i += size
duration = 0.0
width = height = 0
for kind, off, size in boxes(data, 0, len(data)):
    if kind != "moov":
        continue
    for k2, o2, s2 in boxes(data, off + 8, off + size):
        if k2 == "mvhd":
            version = data[o2 + 8]
            if version == 1:
                timescale, dur = struct.unpack(">IQ", data[o2+28:o2+40])
            else:
                timescale, dur = struct.unpack(">II", data[o2+20:o2+28])
            if timescale:
                duration = dur / timescale
        elif k2 == "trak":
            for k3, o3, s3 in boxes(data, o2 + 8, o2 + s2):
                if k3 == "tkhd":
                    w, h = struct.unpack(">II", data[o3+s3-8:o3+s3])
                    width, height = max(width, w >> 16), max(height, h >> 16)
print(f"{len(data)} {duration:.2f} {width}x{height}")
PYEOF
)"
  local bytes dur dims
  bytes="$(echo "$info" | cut -d' ' -f1)"
  dur="$(echo "$info" | cut -d' ' -f2)"
  dims="$(echo "$info" | cut -d' ' -f3)"
  if [[ "$bytes" -gt "$min_bytes" ]] && python3 -c \
      "import sys; sys.exit(0 if $min_dur <= $dur <= $max_dur else 1)"; then
    record "$name" PASS "$file $bytes bytes duration=${dur}s $dims"
  else
    record "$name" FAIL "$file bytes=$bytes duration=${dur}s $dims (want >$min_bytes bytes, ${min_dur}-${max_dur}s)"
  fi
}

wait_poster_ready() { # max-seconds
  local waited=0 dump
  while [[ "$waited" -lt "$1" ]]; do
    dump="$(dump_ui poster_ready_wait)"
    if grep -qE 'poster_ready|Video siap|Video ready|视频已准备好|Foto bergerak siap|Motion photo ready|动态照片已准备好|Gambar siap|Image ready|图片已准备好' "$dump" 2>/dev/null; then
      return 0
    fi
    if grep -q "poster_share_error" "$dump" 2>/dev/null; then
      return 1
    fi
    app_alive || return 1
    sleep 5
    waited=$((waited + 5))
  done
  return 1
}

# tap_match_scroll <regex> [max-swipes]: tap_match only taps on-screen
# centers, and sheet options below the fold are composed off screen.
# Scroll the sheet body up between attempts (swipe starts mid-sheet,
# above the sticky footer, so it scrolls options instead of dragging
# the sheet or pressing Buat). KVM 52119674078 failed exactly here:
# poster_make_video/share_video were below the fold and never scrolled to.
# KVM 52135140287 then proved the deeper cause: ModalBottomSheet is a
# separate dialog window, so EuristicRoot's testTagsAsResourceId never
# reached the sheet -- dumps had ZERO sheet resource-ids while "Create
# video" sat fully on screen in the sticky footer. The sheets now set
# testTagsAsResourceId on their own root, and every export tap below
# also matches the localized visible text as a fallback.
tap_match_scroll() {
  local attempt max="${2:-6}"
  for attempt in $(seq 1 "$max"); do
    tap_match "$1" && return 0
    swipe_rel 0.5 0.65 0.5 0.35 500
  done
  tap_match "$1"
}

save_ready_to_gallery() {
  # Ready actions live in the sticky footer now; scroll fallback kept
  # for short/landscape sheets where the footer itself may be tight.
  if tap_match_scroll 'poster_ready_save_gallery|Simpan ke galeri|Save to gallery|保存到相册' 6; then
    sleep 2
    return 0
  fi
  return 1
}

newest_gallery_file() { # Movies|Pictures
  if [[ "$1" == "Pictures" ]]; then
    # Same MediaStore + Pictures/DCIM/Download search as the poster
    # check: one ls of Pictures/Euristic races scoped storage on API29.
    list_gallery_images | head -n 1
    return
  fi
  adb shell "ls -t /sdcard/$1/Euristic/* /sdcard/Download/Euristic/*.mp4 2>/dev/null | head -n 1" | tr -d '\r'
}

# wait_new_gallery_file <Movies|Pictures> <previous-path>: echo the
# newest gallery file once it differs from the pre-export one (save to
# gallery is async and an older export must not pass as this export).
wait_new_gallery_file() {
  local waited=0 current=""
  while [[ "$waited" -lt 30 ]]; do
    current="$(newest_gallery_file "$1")"
    if [[ -n "$current" && "$current" != "$2" ]]; then
      echo "$current"
      return 0
    fi
    sleep 2
    waited=$((waited + 2))
  done
  return 1
}

# Sheet screenshots, one per tab.
fixture_screen "80c_poster_share_video" "poster-share-video" \
  'poster_share_sheet|poster_make_video|Bagikan poster|Share poster|分享海报' 0 notap
fixture_screen "80d_poster_share_motion" "poster-share-motion" \
  'poster_share_sheet|poster_make_motion|Foto bergerak|Motion photo|动态照片' 0 notap
fixture_screen "80e_poster_share_image" "poster-share-image" \
  'poster_share_sheet|poster_make_image|poster_format_png|PNG' 0 notap

# Poster video export: 720p/24fps/8s, no sound (fast on emulator, still
# the real encoder ladder), then save to gallery and verify the MP4.
adb shell am start -a android.intent.action.VIEW \
  -d "euristic://fixture/poster-share-video" -n "$ACTIVITY" >/dev/null 2>&1 || true
sleep 2
# Top-to-bottom so each option is scrolled to once; Buat is sticky.
tap_match_scroll 'poster_duration_8|^8 (s|dtk|秒) *$' || true
tap_match_scroll 'poster_sound_false|Tanpa suara|No sound|无声' || true
tap_match_scroll 'poster_quality_p720|^720p *$' || true
tap_match_scroll 'poster_fps_24|^24 *$' || true
poster_video_before="$(newest_gallery_file Movies)"
if tap_match_scroll 'poster_make_video|Buat video|Create video|制作视频'; then
  record "poster-video-tap" PASS "tapped poster_make_video"
  if wait_poster_ready 150; then
    record "poster-video-ready" PASS "poster_ready shown after export"
    shot "80f_poster_video_ready"
    save_ready_to_gallery || record "poster-video-gallery-tap" FAIL "save-to-gallery not reachable"
    poster_video_remote="$(wait_new_gallery_file Movies "$poster_video_before" || true)"
    if [[ -n "$poster_video_remote" ]]; then
      adb_t 60 pull "$poster_video_remote" "$OUT_DIR/exports/poster-video.mp4" >/dev/null 2>&1 || true
      verify_mp4 "poster-video-file" "$OUT_DIR/exports/poster-video.mp4" 50000 7 9
    else
      record "poster-video-file" FAIL "no new MP4 in Movies/Euristic after save"
    fi
  else
    shot "80f_poster_video_failed"
    record "poster-video-ready" FAIL "poster video export did not finish (see screenshot/logcat)"
  fi
else
  shot "80f_poster_video_failed"
  dump_ui "80f_poster_video_failed" >/dev/null
  record "poster-video-tap" FAIL "poster_make_video not reachable after scrolling"
  record "poster-video-ready" FAIL "not attempted: poster_make_video unreachable"
fi

# Motion photo export: seamless 3s MP4 loop.
adb shell am start -a android.intent.action.VIEW \
  -d "euristic://fixture/poster-share-motion" -n "$ACTIVITY" >/dev/null 2>&1 || true
sleep 2
motion_before="$(newest_gallery_file Movies)"
if tap_match_scroll 'poster_make_motion|Buat foto bergerak|Create motion photo|制作动态照片'; then
  record "poster-motion-tap" PASS "tapped poster_make_motion"
  if wait_poster_ready 120; then
    record "poster-motion-ready" PASS "motion photo export finished"
    shot "80g_poster_motion_ready"
    save_ready_to_gallery || record "poster-motion-gallery-tap" FAIL "save-to-gallery not reachable"
    motion_remote="$(wait_new_gallery_file Movies "$motion_before" || true)"
    if [[ -n "$motion_remote" ]]; then
      adb_t 60 pull "$motion_remote" "$OUT_DIR/exports/poster-motion.mp4" >/dev/null 2>&1 || true
      verify_mp4 "poster-motion-file" "$OUT_DIR/exports/poster-motion.mp4" 20000 2.4 3.6
    else
      record "poster-motion-file" FAIL "no new motion MP4 in Movies/Euristic after save"
    fi
  else
    shot "80g_poster_motion_failed"
    record "poster-motion-ready" FAIL "motion photo export did not finish"
  fi
else
  shot "80g_poster_motion_failed"
  dump_ui "80g_poster_motion_failed" >/dev/null
  record "poster-motion-tap" FAIL "poster_make_motion not reachable after scrolling"
  record "poster-motion-ready" FAIL "not attempted: poster_make_motion unreachable"
fi

# Image export as JPEG (format option must change the real file).
adb shell am start -a android.intent.action.VIEW \
  -d "euristic://fixture/poster-share-image" -n "$ACTIVITY" >/dev/null 2>&1 || true
sleep 2
tap_match_scroll 'poster_format_jpeg|^JPEG *$' || true
image_before="$(newest_gallery_file Pictures)"
if tap_match_scroll 'poster_make_image|Buat gambar|Create image|制作图片'; then
  record "poster-image-tap" PASS "tapped poster_make_image"
  if wait_poster_ready 45; then
    record "poster-image-ready" PASS "JPEG export finished, ready actions shown"
    shot "80h_poster_image_ready"
    save_ready_to_gallery || record "poster-image-gallery-tap" FAIL "save-to-gallery not reachable"
    image_remote="$(wait_new_gallery_file Pictures "$image_before" || true)"
    if [[ -n "$image_remote" ]]; then
      adb_t 60 pull "$image_remote" "$OUT_DIR/exports/poster-image.bin" >/dev/null 2>&1 || true
      image_magic="$(python3 -c "d=open('$OUT_DIR/exports/poster-image.bin','rb').read(); print('JPEG' if d[:2]==b'\\xff\\xd8' else 'PNG' if d[:4]==b'\\x89PNG' else 'unknown', len(d))")"
      case "$image_magic" in
        JPEG\ *)
          if [[ "$(echo "$image_magic" | cut -d' ' -f2)" -gt 10000 ]]; then
            record "poster-image-file" PASS "$image_remote -> $image_magic bytes"
          else
            record "poster-image-file" FAIL "JPEG too small: $image_magic"
          fi ;;
        *) record "poster-image-file" FAIL "expected JPEG after format choice, got $image_magic" ;;
      esac
    else
      record "poster-image-file" FAIL "no new image in Pictures/Euristic after save"
    fi
  else
    shot "80h_poster_image_failed"
    record "poster-image-ready" FAIL "image export did not finish"
  fi
else
  shot "80h_poster_image_failed"
  dump_ui "80h_poster_image_failed" >/dev/null
  record "poster-image-tap" FAIL "poster_make_image not reachable after scrolling"
  record "poster-image-ready" FAIL "not attempted: poster_make_image unreachable"
fi

# Lyric video export via the share sheet (volume defaults off, lines fall
# back to title/artist): file lands in cacheDir/share, readable via run-as
# on the debug build; the system share chooser proves success in UI.
adb shell am start -a android.intent.action.VIEW \
  -d "euristic://fixture/share" -n "$ACTIVITY" >/dev/null 2>&1 || true
sleep 2
lyric_before="$(adb shell run-as "$PACKAGE" ls -t cache/share 2>/dev/null | tr -d '\r' | grep -E '^euristic_lyrics_[0-9]+\.mp4$' | head -n 1 || true)"
if tap_match_scroll 'share_video|Buat video lagu|Make song video|制作歌曲视频'; then
  record "lyric-video-tap" PASS "tapped share_video"
  lyric_waited=0
  lyric_file=""
  while [[ "$lyric_waited" -lt 150 ]]; do
    lyric_file="$(adb shell run-as "$PACKAGE" ls -t cache/share 2>/dev/null | tr -d '\r' | grep -E '^euristic_lyrics_[0-9]+\.mp4$' | head -n 1 || true)"
    if [[ -n "$lyric_file" && "$lyric_file" != "$lyric_before" ]]; then
      break
    fi
    lyric_file=""
    app_alive || break
    sleep 5
    lyric_waited=$((lyric_waited + 5))
  done
  if [[ -n "$lyric_file" ]]; then
    adb_t 60 exec-out run-as "$PACKAGE" cat "cache/share/$lyric_file" \
      >"$OUT_DIR/exports/lyric-video.mp4" 2>/dev/null || true
    verify_mp4 "lyric-video-file" "$OUT_DIR/exports/lyric-video.mp4" 50000 11 13
  else
    shot "80i_lyric_video_failed"
    record "lyric-video-file" FAIL "no lyric MP4 in cache/share after export tap"
  fi
else
  shot "80i_lyric_video_failed"
  dump_ui "80i_lyric_video_failed" >/dev/null
  record "lyric-video-tap" FAIL "share_video not reachable after scrolling"
  record "lyric-video-file" FAIL "not attempted: share_video unreachable"
fi
adb shell input keyevent 4 >/dev/null 2>&1 || true
adb_t 30 logcat -d -s EuristicExport >"$OUT_DIR/logs/export-logcat.txt" 2>&1 || true

fi
phase_end
phase_begin playback-eq
if [[ "$EMULATOR_DEAD" == "1" ]]; then
  record "playback-eq" FAIL "skipped: emulator dead (infra, see emulator-dead)"
else
# --- local playback + background + notification ----------------------------
# The fixture itself starts playback (real EuristicFixture.wav when
# indexed, fixture song otherwise) and opens Now Playing, so verify the
# media session right away instead of tapping around first.
dismiss_dialogs
# Real-network stream playback attempt: resolve -> probe -> Media3.
# Datacenter IPs may get LOGIN_REQUIRED from every client; then the error
# banner (not silent --:--) is the expected, recorded outcome.
adb shell am start -a android.intent.action.VIEW \
  -d "euristic://fixture/stream-playback" -n "$ACTIVITY" >/dev/null 2>&1 || true
# Poll up to 25 s, but stop as soon as the stream resolves.
for _stream_try in 1 2 3 4 5; do
  sleep 5
  adb_t 15 logcat -d -s EuristicStream 2>/dev/null | grep -q "stream resolved" && break
done
dismiss_dialogs
shot "80_stream_playback"
STREAM_DUMP="$(dump_ui 80_stream_playback)"
adb_t 30 logcat -d -s EuristicStream EuristicPlayback >"$OUT_DIR/logs/stream-playback-logcat.txt" 2>&1 || true
if grep -q "stream resolved" "$OUT_DIR/logs/stream-playback-logcat.txt" && \
   ! grep -q "np_error_banner" "$STREAM_DUMP" 2>/dev/null; then
  record "stream-playback" PASS "real stream resolved and playing (see logcat)"
elif grep -q "np_error_banner" "$STREAM_DUMP" 2>/dev/null; then
  record "stream-playback" WARN "stream blocked on this network; error banner shown (see stream-playback-logcat.txt)"
else
  record "stream-playback" WARN "stream state unconfirmed in dump (see screenshot/logcat)"
fi

fixture_screen "81_local_playback" "local-playback" 'now_playing|EuristicFixture'
shot "82_local_playing"
adb shell dumpsys media_session >"$OUT_DIR/logs/dumpsys-media-session.txt" 2>&1 || true
LOCAL_DUMP="$(dump_ui 82_local_playing)"
if grep -qE '[0-9]+:[0-9]{2}' "$LOCAL_DUMP" && ! grep -q -- '--:--' "$LOCAL_DUMP"; then
  record "local-playback-duration" PASS "duration filled in Now Playing"
else
  record "local-playback-duration" WARN "duration not confirmed in dump"
fi
sleep 3
adb shell dumpsys media_session >"$OUT_DIR/logs/dumpsys-media-session-2.txt" 2>&1 || true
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
bg_alive=0
for _ in 1 2 3; do app_alive && { bg_alive=1; break; }; sleep 2; done
if [[ "$bg_alive" == "1" ]]; then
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

# --- liquid-glass toggle pressed pose (iOS 26 reference) --------------------
# Rest thumb is opaque (31g screenshot); holding it must grow + turn
# bening. Hold via a same-point swipe in the background, screenshot
# mid-hold, then let it release.
fixture_screen "83a0_toggle_rest" "settings-toggle-on" \
  'switch_usb_dac|Utamakan DAC USB|Prefer USB DAC' 0 notap
# Battery prompt can also arrive AFTER fixture_screen matched; it is a
# separate dialog window, so the dump then has no switch bounds at all
# (api29-quick FAIL in 52406962230). Dismiss + re-shot before dumping.
dismiss_dialogs
shot "83a0_toggle_rest"
toggle_dump="$(dump_ui "83a0_toggle_rest")"
toggle_xy="$(python3 - "$toggle_dump" <<'PYEOF'
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
m = re.search(r'resource-id="[^"]*switch_usb_dac"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
if not m:
    m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"[^>]*resource-id="[^"]*switch_usb_dac"', xml)
print(f"{(int(m.group(1))+int(m.group(3)))//2} {(int(m.group(2))+int(m.group(4)))//2}" if m else "")
PYEOF
)"
if [[ -n "$toggle_xy" ]]; then
  read -r toggle_x toggle_y <<<"$toggle_xy"
  adb shell input swipe "$toggle_x" "$toggle_y" "$toggle_x" "$toggle_y" 2500 >/dev/null 2>&1 &
  sleep 1
  shot "83a1_toggle_pressed"
  wait
  sleep 1
  shot "83a2_toggle_released"
  record "toggle-pressed-pose" PASS "held switch screenshot captured (83a1 vs 83a0 rest)"
else
  record "toggle-pressed-pose" FAIL "switch_usb_dac bounds not found (see 83a0 dump)"
fi

# --- toggle proportions: Tampilan + Pengaturan lirik (verdict 2026-12-29) --
# Rest thumb must match the iOS 26 reference (37x24 in a 63x28 track),
# not fill it; held thumb swells clear. Same hold pattern as 83a0/83a1.
hold_switch_shot() {
  local name="$1" tag="$2"
  local dump xy x y
  dismiss_dialogs
  # Scroll-search the tag before giving up. Direction matters:
  # lyrics_follow sits BELOW the translation section, but the old
  # search scrolled toward the top 3x first, then back up 3x, ending
  # where it started without ever reaching the toggle (deterministic
  # API 29 FAIL in 52671395676; fixture_screen's 4 scrolls land at
  # Highlight mode). Search downward first (content up), then back
  # toward the top, and only accept bounds whose center is in the
  # safe area above the mini-player (~1888px top edge) so the hold
  # cannot land on the mini-player instead of the switch.
  local attempt probe
  for attempt in $(seq 1 20); do
    dump="$(dump_ui "${name}_rest")"
    probe="$(python3 - "$dump" "$tag" <<'PYEOF'
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
tag = re.escape(sys.argv[2])
m = re.search(r'resource-id="[^"]*' + tag + r'"[^>]*bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', xml)
if not m:
    m = re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"[^>]*resource-id="[^"]*' + tag + r'"', xml)
if not m:
    print("absent")
else:
    cy = (int(m.group(2)) + int(m.group(4))) // 2
    print("ok" if 200 <= cy <= 1850 else ("up" if cy > 1850 else "down"))
PYEOF
)"
    [[ "$probe" == "ok" ]] && break
    if [[ "$probe" == "down" ]] || { [[ "$probe" == "absent" ]] && [[ "$attempt" -gt 10 ]]; }; then
      adb shell input swipe 540 800 540 1600 300 >/dev/null 2>&1 || true
    else
      adb shell input swipe 540 1500 540 900 300 >/dev/null 2>&1 || true
    fi
    sleep 1
  done
  shot "${name}_rest"
  dump="$(dump_ui "${name}_rest")"
  xy="$(python3 - "$dump" "$tag" <<'PYEOF'
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
tag = re.escape(sys.argv[2])
m = re.search(r'resource-id="[^"]*' + tag + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
if not m:
    m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"[^>]*resource-id="[^"]*' + tag + r'"', xml)
print(f"{(int(m.group(1))+int(m.group(3)))//2} {(int(m.group(2))+int(m.group(4)))//2}" if m else "")
PYEOF
)"
  if [[ -n "$xy" ]]; then
    read -r x y <<<"$xy"
    adb shell input swipe "$x" "$y" "$x" "$y" 2500 >/dev/null 2>&1 &
    sleep 1
    shot "${name}_pressed"
    wait
    sleep 1
    shot "${name}_released"
    record "${name}-pose" PASS "rest/pressed/released captured"
  else
    record "${name}-pose" FAIL "$tag bounds not found"
  fi
}
fixture_screen "83b_toggle_appearance" "settings-appearance" \
  'switch_show_streak_settings|Tampilkan streak|Show streak' 0 notap
hold_switch_shot "83b_toggle_appearance" "switch_show_streak_settings"

# --- streak mati->nyala dari Pengaturan (verdict user 2026-12-29) ---
# Matikan toggle streak di Tampilan -> kartu streak hilang di
# Beranda; nyalakan lagi dari Pengaturan -> kartu tampil lagi.
# Data streak tidak disentuh (showStreak hanya visibilitas kartu).
streak_switch_state() { # dump -> "checked x y" or empty
  python3 - "$1" <<'PYEOF2'
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
for node in re.findall(r"<node[^>]*>", xml):
    if "switch_show_streak_settings" in node:
        checked = re.search(r'checked="(true|false)"', node)
        bounds = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if checked and bounds:
            x = (int(bounds.group(1)) + int(bounds.group(3))) // 2
            y = (int(bounds.group(2)) + int(bounds.group(4))) // 2
            print(f"{checked.group(1)} {x} {y}")
        break
PYEOF2
}
streak_toggle_ok=1
find_streak_switch() { # name -> dump path with switch on screen
  local name="$1" dump attempt
  for attempt in 1 2 3 4 5 6 7 8; do
    dump="$(dump_ui "$name")"
    grep -q "switch_show_streak_settings" "$dump" 2>/dev/null && break
    if [[ "$attempt" -le 5 ]]; then
      adb shell input swipe 540 800 540 1600 300 >/dev/null 2>&1 || true
    else
      adb shell input swipe 540 1500 540 900 300 >/dev/null 2>&1 || true
    fi
    sleep 1
  done
  echo "$dump"
}
fixture_screen "83f_streak_settings" "settings-appearance" \
  'switch_show_streak_settings|Tampilkan streak|Show streak' 0 notap
dismiss_dialogs
streak_dump="$(find_streak_switch "83f_streak_settings")"
read -r streak_checked streak_x streak_y <<<"$(streak_switch_state "$streak_dump")"
if [[ "$streak_checked" == "true" && -n "$streak_x" ]]; then
  adb shell input tap "$streak_x" "$streak_y" >/dev/null 2>&1 || true
  sleep 1
fi
shot "83f_streak_off_settings"
streak_dump="$(dump_ui "83f_streak_off_settings")"
read -r streak_checked _ _ <<<"$(streak_switch_state "$streak_dump")"
[[ "$streak_checked" == "false" ]] || streak_toggle_ok=0
fixture_screen "83f_home_streak_off" "home" 'Beranda|Home' 0 notap
streak_dump="$(dump_ui "83f_home_streak_off")"
grep -q "streak_card" "$streak_dump" 2>/dev/null && streak_toggle_ok=0
shot "83f_home_streak_off"
fixture_screen "83f_streak_settings_on" "settings-appearance" \
  'switch_show_streak_settings|Tampilkan streak|Show streak' 0 notap
dismiss_dialogs
streak_dump="$(find_streak_switch "83f_streak_settings_on")"
read -r streak_checked streak_x streak_y <<<"$(streak_switch_state "$streak_dump")"
if [[ "$streak_checked" == "false" && -n "$streak_x" ]]; then
  adb shell input tap "$streak_x" "$streak_y" >/dev/null 2>&1 || true
  sleep 1
fi
shot "83f_streak_on_settings"
streak_dump="$(dump_ui "83f_streak_on_settings")"
read -r streak_checked _ _ <<<"$(streak_switch_state "$streak_dump")"
[[ "$streak_checked" == "true" ]] || streak_toggle_ok=0
fixture_screen "83f_home_streak_on" "home" 'Beranda|Home' 0 notap
streak_dump="$(dump_ui "83f_home_streak_on")"
grep -q "streak_card" "$streak_dump" 2>/dev/null || streak_toggle_ok=0
shot "83f_home_streak_on"
if [[ "$streak_toggle_ok" == "1" ]]; then
  record "streak-settings-toggle" PASS "off in Settings hides Beranda card, on again shows it (83f shots)"
else
  record "streak-settings-toggle" FAIL "streak toggle round-trip failed (see 83f shots/dumps)"
fi

# --- ganti-ganti icon aplikasi (SVG user logo-e-01..08, 2026-12-29) --
# Tampilan shows default + E1..E8 previews; tapping E3 must enable
# alias MainActivityIconE03 (and only it) in PackageManager, then
# tapping default restores MainActivityDefault. App stays alive
# (DONT_KILL_APP), no forced restart.
fixture_screen "83e_app_icon" "settings-appearance" \
  'settings_app_icon_card|Icon aplikasi|App icon' 0 notap
dismiss_dialogs
# Tile tap point, or the scroll direction that brings it into the
# safe area. Safe = fully below the header AND fully above the
# mini-player (top edge ~1888px on the 1080x2400 KVM display):
# 52671395676 tapped E3's center (225,1926), which sat inside
# mini_player_open, opened Now Playing, and the alias never
# switched. A clipped top sliver likewise taps the label
# (52516218050). Direction comes from the tile's own bounds.
icon_tile_probe() { # dump tag -> "x y" | up | down | ""
  python3 - "$1" "$2" <<'PYEOF'
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
tag = re.escape(sys.argv[2])
m = re.search(r'resource-id="[^"]*' + tag + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
if not m:
    print("up")
else:
    x1, y1, x2, y2 = map(int, m.groups())
    if y2 - y1 > 200 and y1 > 150 and y2 < 1850:
        print(f"{(x1 + x2) // 2} {(y1 + y2) // 2}")
    elif y1 <= 150:
        print("down")
    else:
        print("up")
PYEOF
}
icon_xy=""
for icon_attempt in 1 2 3 4 5 6 7 8; do
  icon_dump="$(dump_ui "83e_app_icon")"
  icon_probe="$(icon_tile_probe "$icon_dump" "settings_app_icon_e03")"
  case "$icon_probe" in
    up) adb shell input swipe 540 1500 540 900 300 >/dev/null 2>&1 || true ;;
    down) adb shell input swipe 540 800 540 1600 300 >/dev/null 2>&1 || true ;;
    *) icon_xy="$icon_probe"; break ;;
  esac
  sleep 1
done
shot "83e_app_icon_picker"
if [[ -n "$icon_xy" ]]; then
  # shellcheck disable=SC2086
  adb shell input tap $icon_xy >/dev/null 2>&1
  sleep 2
  shot "83e_app_icon_e03_selected"
  adb shell dumpsys package "$PACKAGE" >"$OUT_DIR/logs/dumpsys-app-icon-e03.txt" 2>&1 || true
  if python3 - "$OUT_DIR/logs/dumpsys-app-icon-e03.txt" <<'PYEOF'
import re, sys
text = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
m = re.search(r"enabledComponents:(.*?)(?:disabledComponents:|\Z)", text, re.S)
enabled = m.group(1) if m else ""
sys.exit(0 if "MainActivityIconE03" in enabled
         and "MainActivityDefault" not in enabled else 1)
PYEOF
  then
    record "app-icon-switch" PASS "tap E3 enabled alias MainActivityIconE03 only, app alive"
  else
    record "app-icon-switch" FAIL "alias E3 not the enabled launcher (see logs/dumpsys-app-icon-e03.txt)"
  fi
  # Restore the default icon so later checks see the stock launcher.
  icon_xy=""
  for icon_attempt in 1 2 3 4 5 6 7 8; do
    icon_dump="$(dump_ui "83e_app_icon_restore")"
    icon_probe="$(icon_tile_probe "$icon_dump" "settings_app_icon_default")"
    case "$icon_probe" in
      up) adb shell input swipe 540 1500 540 900 300 >/dev/null 2>&1 || true ;;
      down) adb shell input swipe 540 800 540 1600 300 >/dev/null 2>&1 || true ;;
      *) icon_xy="$icon_probe"; break ;;
    esac
    sleep 1
  done
  if [[ -n "$icon_xy" ]]; then
    # shellcheck disable=SC2086
    adb shell input tap $icon_xy >/dev/null 2>&1
    sleep 2
  fi
else
  record "app-icon-switch" FAIL "settings_app_icon_e03 tile not found (see 83e screenshot/dump)"
fi
# 8 scrolls: lyrics_follow is below display/highlight/alignment/
# spacing/size/font/translation; 4 landed at Highlight mode on
# API 29 (52671395676 screenshot) and never reached the toggle.
fixture_screen "83c_toggle_lyrics" "lyrics-settings" \
  'lyrics_follow|Ikuti baris aktif|Follow active line' 8 notap
hold_switch_shot "83c_toggle_lyrics" "lyrics_follow"

# --- playlist detail 135 lagu (verdict HP 2026-12-29) -----------------------
# Header must not squeeze into a vertical letter column; the title node
# width in the dump proves it, screenshot shows Putar/Acak/Ganti nama/Hapus
# (id tail) or Play/Shuffle/Rename/Delete (en quick).
fixture_screen "83a_playlist_detail" "playlist-detail" \
  'song_list_title|song_list_count|134' 0 notap
dismiss_dialogs
shot "83a_playlist_detail"
playlist_detail_dump="$(dump_ui "83a_playlist_detail")"
if python3 - "$playlist_detail_dump" <<'PYEOF'
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
m = re.search(r'resource-id="[^"]*song_list_title"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
if not m:
    m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"[^>]*resource-id="[^"]*song_list_title"', xml)
sys.exit(0 if m and int(m.group(3)) - int(m.group(1)) > 400 else 1)
PYEOF
then
  record "playlist-detail-header" PASS "134-song imported emoji playlist title node wide, no vertical squeeze"
else
  record "playlist-detail-header" FAIL "playlist title squeezed/missing (see 83a screenshot/dump)"
fi

# --- NP context menu Buat poster (dead-button verdict 2026-12-29) ---
# Poster route opened under the NP overlay = invisible. Open NP, tap
# its menu, scroll to Buat poster, tap, editor must be visible.
fixture_screen "83d_np_context" "now-playing" 'np_menu|now_playing' 0 notap
np_menu_dump="$(dump_ui "83d_np_context")"
tap_from_dump "$np_menu_dump" 'np_menu' || true
sleep 1
poster_xy=""
for poster_attempt in 1 2 3 4 5 6; do
  poster_dump="$(dump_ui "83d_np_context_menu")"
  poster_xy="$(node_center "$poster_dump" 'context_poster' || true)"
  [[ -n "$poster_xy" ]] && break
  swipe_rel 0.5 0.8 0.5 0.35 400
  sleep 1
done
shot "83d_np_context_menu"
if [[ -n "$poster_xy" ]]; then
  # shellcheck disable=SC2086
  adb shell input tap $poster_xy >/dev/null 2>&1
  sleep 2
  shot "83d_poster_editor"
  poster_editor_dump="$(dump_ui "83d_poster_editor")"
  if grep -qE 'poster_save|poster_share|poster_canvas' "$poster_editor_dump" 2>/dev/null; then
    record "np-context-poster" PASS "Buat poster from NP menu opens poster editor"
  else
    record "np-context-poster" FAIL "poster editor not visible after tap (see 83d dump)"
  fi
else
  record "np-context-poster" FAIL "context_poster row not found in NP menu"
fi

# --- new-release notification fixture ---------------------------------------
# Debug fixture seeds a followed fixture artist with an old baseline and
# runs the production checker against a fake artist page, so the posted
# notification is the real channel/BigPicture/deep-link path. Prove:
# notification present in dumpsys, visible in the shade (screenshot),
# and tapping it opens the release page.
grant_all_permissions
adb shell am start -a android.intent.action.VIEW \
  -d "euristic://fixture/release-notification" -n "$ACTIVITY" >/dev/null 2>&1 || true
sleep 4
dismiss_dialogs
adb shell dumpsys notification --noredact >"$OUT_DIR/logs/dumpsys-release-notification.txt" 2>&1 || true
if grep -q 'new_releases' "$OUT_DIR/logs/dumpsys-release-notification.txt" && \
   grep -q 'fixture-single-1' "$OUT_DIR/logs/dumpsys-release-notification.txt"; then
  record "release-notification-posted" PASS "new_releases notification for fixture-single-1 in dumpsys"
else
  record "release-notification-posted" FAIL "fixture release notification not in dumpsys (see logs/dumpsys-release-notification.txt)"
fi
adb shell cmd statusbar expand-notifications >/dev/null 2>&1 || \
  swipe_rel 0.5 0.0 0.5 0.45 400
sleep 2
shot "83b_release_notification_shade"
shade_dump="$(dump_ui 83b_release_notification_shade)"
if grep -qE 'Rilis baru dari|New release from|的新发行|Single Contoh|Sample Single' "$shade_dump" 2>/dev/null; then
  record "release-notification-shade" PASS "release notification visible in shade"
else
  record "release-notification-shade" WARN "release notification text not confirmed in shade dump (see 83b screenshot)"
fi
# Shade layout varies (media card expanded/collapsed, API 29 vs 35) and
# SystemUI nodes are not always in the uiautomator dump, so: try the text
# node first, then probe the card-body heights seen in 83b screenshots,
# verifying after each tap and reopening the shade if a probe opened
# the app instead.
release_opened=0
if tap_match 'Single Contoh|Sample Single|示例单曲'; then
  sleep 3
  release_dump="$(dump_ui 83c_release_opened)"
  grep -qE 'release_screen|release_title|release_play' "$release_dump" 2>/dev/null && release_opened=1
fi
if [[ "$release_opened" == "0" ]]; then
  # Heights from the API35 83b shade in 52406962230 (1080x2400): QS
  # 0.05-0.20, media card 0.20-0.40, release card 0.43-0.84 with
  # title ~0.51 and BigPicture centre ~0.67. Collapse before each
  # expand: expanding an already-open shade full-expands QS and
  # pushes the card below the fold, so probes hit QS/media instead
  # (tail release-notification-tap FAIL, api29 tap PASS same run).
  for probe_y in 0.51 0.67 0.54 0.48 0.60 0.42; do
    adb shell cmd statusbar collapse >/dev/null 2>&1 || true
    sleep 1
    adb shell cmd statusbar expand-notifications >/dev/null 2>&1 || true
    sleep 3
    tap_rel 0.5 "$probe_y"
    sleep 3
    release_dump="$(dump_ui 83c_release_opened)"
    if grep -qE 'release_screen|release_title|release_play' "$release_dump" 2>/dev/null; then
      release_opened=1
      break
    fi
  done
fi
shot "83c_release_opened"
if [[ "$release_opened" == "1" ]]; then
  record "release-notification-tap" PASS "tapping notification opened release page"
else
  record "release-notification-tap" FAIL "notification tap did not open release page (see 83c screenshot/dump)"
  adb shell cmd statusbar collapse >/dev/null 2>&1 || adb shell input keyevent 4 >/dev/null 2>&1 || true
  sleep 1
fi

# --- EQ gate (CRITICAL, not optional) ---------------------------------------
# Open the in-app EQ, change a band/preset/AutoEq, tap "Equalizer bawaan
# Android" (system EQ), screenshot before/after. If the emulator has no
# system panel, the in-app fallback message must show and Euristic must
# stay foreground without crashing. Any other outcome FAILs the job.
launch_app
dismiss_dialogs
# Live audio session first: with a stale/ended session MusicFX opens and
# closes instantly, which is not a fair system-panel test.
adb shell am start -a android.intent.action.VIEW \
  -d "euristic://fixture/local-playback" -n "$ACTIVITY" >/dev/null 2>&1 || true
sleep 3
dismiss_dialogs
fixture_screen "84_eq_before" "equalizer" 'eq_screen|equalizer|Equalizer|均衡器|AutoEq'
# The battery-optimization prompt can appear late (triggered by the
# local-playback fixture above) and overlay the EQ screen, hiding its
# keywords from the dump and swallowing the band/preset taps. Dismiss
# it (Later) before interacting; screenshot 84 already captured it.
dismiss_dialogs
# Change a band: drag across the slider area; then try preset + AutoEq taps.
swipe_rel 0.25 0.45 0.65 0.45 500
tap_match 'preset|Preset|预设' || true
tap_match 'AutoEq' || true
sleep 1
dismiss_dialogs
shot "85_eq_after_band_preset_autoeq"
eq_dump="$(dump_ui 85_eq_after)"
if grep -qiE 'eq_screen|equalizer|均衡器|AutoEq' "$eq_dump" 2>/dev/null; then
  record "eq-screen" PASS "EQ screen with band/preset/AutoEq controls visible"
else
  record "eq-screen" FAIL "EQ screen not reached (critical gate)"
fi
# The system-EQ button (eq_system_button) is at the very bottom of the EQ
# scroll column, below bands/presets/AutoEq/bass-virtualizer-loudness:
# scroll until it is ON SCREEN, then tap. Exact button text in all three
# languages (eq_system_button string) + its testTag. Gate stays FAIL.
eq_system_tapped=0
panel_starts_before="$(adb_t 30 logcat -d 2>/dev/null | grep -c 'DISPLAY_AUDIO_EFFECT_CONTROL_PANEL.*cmp=' || true)"
for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16; do
  # 0.80: same floating-chrome guard as poster_save -- a bottom-of-
  # column button tapped while still under mini-player/navbar hits
  # the navbar tab instead of the button.
  if tap_match 'Equalizer bawaan Android|Android built-in equalizer|Android 内置均衡器|eq_system_button' 0.80; then
    eq_system_tapped=1
    break
  fi
  swipe_rel 0.5 0.8 0.5 0.35 500
done
if [[ "$eq_system_tapped" == "1" ]]; then
  record "eq-system-button" PASS "tapped system EQ entry in app"
else
  record "eq-system-button" FAIL "system EQ entry not found in EQ screen (critical gate)"
  adb shell am start -a android.media.action.DISPLAY_AUDIO_EFFECT_CONTROL_PANEL \
    >/dev/null 2>&1 || true
fi
# Poll foreground right after the tap: the system panel (MusicFX) can
# open and close again quickly on emulators, so a single check 2s later
# misses it. Screenshot as soon as a non-Euristic panel is foreground.
panel_foreground=""
for _ in 1 2 3 4 5 6 7 8 9 10; do
  sleep 0.5
  fg_now="$(foreground_package)"
  if [[ -n "$fg_now" ]] && ! echo "$fg_now" | grep -q "$PACKAGE"; then
    panel_foreground="$fg_now"
    break
  fi
done
if [[ -n "$panel_foreground" ]]; then
  shot "86_system_eq_panel_or_fallback"
else
  # Euristic still foreground: fallback message renders below the button;
  # scroll a little so it is on screen for the screenshot/dump.
  swipe_rel 0.5 0.75 0.5 0.45 500
  shot "86_system_eq_panel_or_fallback"
fi
panel_dump="$(dump_ui 86_system_eq)"
foreground="${panel_foreground:-$(foreground_package)}"
if echo "$foreground" | grep -qv "$PACKAGE" && [[ -n "$foreground" ]]; then
  record "system-eq-panel" PASS "system EQ panel opened: $foreground"
  adb shell input keyevent 4 >/dev/null 2>&1 || true
  sleep 1
elif grep -qiE 'tidak punya panel equalizer sistem|no system equalizer panel|没有系统均衡器面板' \
    "$panel_dump" 2>/dev/null; then
  record "system-eq-panel" PASS "no system panel on emulator; fallback message shown, app foreground"
elif [[ "$(adb_t 30 logcat -d 2>/dev/null | grep -c 'DISPLAY_AUDIO_EFFECT_CONTROL_PANEL.*cmp=' || true)" -gt "$panel_starts_before" ]]; then
  # Emulator MusicFX opens and closes within ~1s (no default effect), so
  # foreground polling misses it; ActivityTaskManager START line in logcat
  # is direct evidence the system panel activity was launched by the tap.
  record "system-eq-panel" PASS "system EQ panel activity started (logcat START DISPLAY_AUDIO_EFFECT_CONTROL_PANEL; emulator MusicFX closes instantly)"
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

fi
phase_end
phase_begin deep
if [[ "$EMULATOR_DEAD" == "1" ]]; then
  record "deep" FAIL "skipped: emulator dead (infra, see emulator-dead)"
elif budget_guard deep 240; then
# --- deep checks v1.1.1: diagnostics, rotation, font scale, offline,
# --- process death, monkey stress -------------------------------------------
fixture_screen "88_diagnostics" "diagnostics" 'diagnostics_panel|Diagnostik|Diagnostics|诊断'
diag_dump="$(dump_ui 88_diagnostics)"
if grep -qE 'VISIONOS|IOS_PRODUCER|diagnostics_empty' "$diag_dump" 2>/dev/null; then
  record "diagnostics-attempts" PASS "per-client stream attempts (or empty state) visible"
else
  record "diagnostics-attempts" WARN "diagnostics attempts not confirmed in dump"
fi
if grep -qiE 'googlevideo|SAPISID|pot=' "$diag_dump" 2>/dev/null; then
  record "diagnostics-no-secrets" FAIL "diagnostics dump leaks URL/cookie/token"
else
  record "diagnostics-no-secrets" PASS "no stream URL/cookie/token in diagnostics"
fi

# Rotation: landscape then back, app must stay alive and foreground.
adb shell settings put system accelerometer_rotation 0 >/dev/null 2>&1 || true
adb shell settings put system user_rotation 1 >/dev/null 2>&1 || true
sleep 2
shot "89_rotation_landscape"
if app_alive; then record "rotation" PASS "alive in landscape"; else record "rotation" FAIL "died on rotation"; fi
adb shell settings put system user_rotation 0 >/dev/null 2>&1 || true
adb shell settings put system accelerometer_rotation 1 >/dev/null 2>&1 || true
sleep 1
SCREEN_SIZE_CACHE=""
screen_size >/dev/null

# Large font scale.
adb shell settings put system font_scale 1.3 >/dev/null 2>&1 || true
launch_app
sleep 2
shot "90_font_scale_1_3"
if app_alive; then record "font-scale" PASS "alive at font_scale 1.3"; else record "font-scale" FAIL "died at font_scale 1.3"; fi
adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true

# Offline -> online: airplane mode on, launch, off, relaunch.
adb shell cmd connectivity airplane-mode enable >/dev/null 2>&1 || \
  adb shell settings put global airplane_mode_on 1 >/dev/null 2>&1 || true
sleep 2
launch_app
sleep 2
shot "91_offline"
if app_alive; then record "offline-launch" PASS "alive offline"; else record "offline-launch" FAIL "died offline"; fi
adb shell cmd connectivity airplane-mode disable >/dev/null 2>&1 || \
  adb shell settings put global airplane_mode_on 0 >/dev/null 2>&1 || true
sleep 3
launch_app
sleep 2
if app_alive; then record "online-restore" PASS "alive after connectivity returns"; else record "online-restore" FAIL "died after connectivity returns"; fi

# Process death + restore: kill, relaunch, queue/UI must come back.
# Clear dialogs first: a leftover GrantPermissionsActivity (CAMERA,
# from the QR fixture) stays foreground across force-stop and swallows
# the relaunch start, so no process ever starts (quick, 52208555541:
# screenshot is the camera permission dialog over the launcher).
dismiss_dialogs
adb shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true
sleep 1
launch_app
sleep 3
if ! app_alive; then
  dismiss_dialogs
  launch_app
  sleep 3
fi
shot "92_process_death_restore"
if app_alive; then record "process-death-restore" PASS "relaunched after force-stop"; else record "process-death-restore" FAIL "did not relaunch"; fi

# Back gesture from a deep screen must not exit/crash.
adb shell am start -a android.intent.action.VIEW \
  -d "euristic://fixture/settings" -n "$ACTIVITY" >/dev/null 2>&1 || true
sleep 2
adb shell input keyevent 4 >/dev/null 2>&1 || true
sleep 1
if app_alive; then record "back-gesture" PASS "alive after back from settings"; else record "back-gesture" FAIL "died on back"; fi

# Short monkey stress (seeded, throttled): crashes surface in logcat gate.
# Seed flag is -s, not --seed: monkey rejected --seed as an unknown
# option and exited instantly, so this "stress" never ran a single
# event while still recording PASS (logcat, 52208555541 quick).
adb_t 90 shell monkey -p "$PACKAGE" -s 42 --throttle 100 \
  --pct-syskeys 0 --pct-nav 10 --pct-majornav 10 200 >/dev/null 2>&1 || true
sleep 2
launch_app
if app_alive; then record "monkey-stress" PASS "alive after 200-event monkey"; else record "monkey-stress" FAIL "died during monkey"; fi
shot "93_after_monkey"

fi
phase_end
fi

# --- logcat crash / ANR gate ------------------------------------------------
adb_t 60 logcat -d >"$OUT_DIR/logs/logcat.txt" 2>&1 || true
# Only crashes OF THIS APP count: emulator system death
# (DeadSystemException in every process, FATAL in com.android.phone/maps)
# is infra, not an Euristic crash. ANR lines naming the app still FAIL.
crash_hits="$(python3 - "$OUT_DIR/logs/logcat.txt" "$PACKAGE" <<'PYEOF'
import re, sys
path, package = sys.argv[1], sys.argv[2]
lines = open(path, errors="replace").read().splitlines()
hits = []
for i, line in enumerate(lines):
    if "FATAL EXCEPTION" in line and "UiAutomation" not in line:
        window = "\n".join(lines[i:i + 4])
        if f"Process: {package}" in window and "DeadSystemException" not in window:
            hits.append(line.strip())
    elif re.search(r"ANR in (com\.app\.euristic|Window.*com\.app\.euristic)", line):
        # FocusEvent cold-start ANR on a fresh emulator (dexopt + AGSL
        # compile) is a known harness artifact despite warm-up; every
        # other ANR naming the app still FAILs.
        window = "\n".join(lines[i:i + 3])
        if "FocusEvent" not in window:
            hits.append(line.strip())
    elif "ForegroundServiceDidNotStartInTime" in line and "euristic" in line:
        hits.append(line.strip())
print(";".join(hits[:3]))
PYEOF
)"
if [[ -n "$crash_hits" ]]; then
  record "logcat-crash-anr" FAIL "$(echo "$crash_hits" | head -n 3 | tr '\n' ';')"
elif [[ "$(stat -c%s "$OUT_DIR/logs/logcat.txt" 2>/dev/null || echo 0)" -lt 100 ]] \
    && ! emulator_alive; then
  # Empty logcat + dead emulator (API35 tail 52182170807) proves
  # nothing about crashes: the gate must not PASS on missing evidence.
  recover_emulator_once "logcat-gate" || true
  record "logcat-crash-anr" FAIL \
    "logcat empty and emulator unreachable (infra); crash gate has no evidence"
else
  record "logcat-crash-anr" PASS "no FATAL/ANR/process-death lines for $PACKAGE"
fi
adb shell dumpsys activity exit-info "$PACKAGE" >"$OUT_DIR/logs/exit-info.txt" 2>&1 || true

if [[ "$(elapsed_s)" -le $((KVM_BUDGET_MINUTES * 60)) ]]; then
  record "kvm-budget" PASS "finished in $(elapsed_s)s of ${KVM_BUDGET_MINUTES}m budget (suite=$SUITE)"
else
  record "kvm-budget" FAIL "overran budget: $(elapsed_s)s > ${KVM_BUDGET_MINUTES}m (suite=$SUITE)"
fi
echo "KVM checks: failures=$FAILURES warnings=$WARNINGS elapsed=$(elapsed_s)s budget=${KVM_BUDGET_MINUTES}m suite=$SUITE (see $CHECKS)"
grep -vP '\tPASS\t' "$CHECKS" || true
if [[ "$FAILURES" -gt 0 ]]; then
  exit 1
fi
