#!/usr/bin/env bash
# Smoke test Euristic debug di tinydroid (Android 11/API 30 compat layer).
# Ukur tiap fase; gagal jujur (exit != 0) kalau app tidak hidup.
set -u
OUT=ci-out/tinydroid
mkdir -p "$OUT"
PKG=com.app.euristic.debug
ACT=com.app.euristic.MainActivity
BIN="$(find /tmp/tinydroid -maxdepth 3 -type f -name tinydroid | head -n1)"
[ -n "$BIN" ] || { echo "tinydroid binary not found"; find /tmp/tinydroid | head -50; exit 1; }
APK="$(find app/build/outputs/apk/debug -name '*.apk' | head -n1)"
[ -n "$APK" ] || { echo "debug APK not found"; exit 1; }
ADB="${ANDROID_HOME:-$HOME/Android/Sdk}/platform-tools/adb"
[ -x "$ADB" ] || ADB="$(command -v adb)"
echo "bin=$BIN apk=$APK adb=$ADB" | tee "$OUT/env.txt"

now() { date +%s; }
T0=$(now)
# --serve perlu untuk mode headless Linux; --adb buka port 5555.
( cd "$(dirname "$BIN")" && exec "$BIN" --serve 8080 --net --adb --no-stats \
    --size 1080x2400 --dpi 420 ) > "$OUT/tinydroid.log" 2>&1 &
TD_PID=$!
cleanup() { kill "$TD_PID" 2>/dev/null || true; }
trap cleanup EXIT

# Tunggu adb device siap (maks 120 dtk).
ready=0
for i in $(seq 1 60); do
  "$ADB" connect localhost:5555 >/dev/null 2>&1 || true
  if "$ADB" -s localhost:5555 shell echo ok 2>/dev/null | grep -q ok; then ready=1; break; fi
  sleep 2
done
echo "boot_seconds=$(( $(now) - T0 )) ready=$ready" >> "$OUT/timing.txt"
[ "$ready" = 1 ] || { echo "FAIL: tinydroid adb tidak siap"; tail -50 "$OUT/tinydroid.log"; exit 1; }
"$ADB" -s localhost:5555 shell getprop ro.build.version.sdk > "$OUT/sdk.txt" || true
"$ADB" -s localhost:5555 shell getprop ro.product.cpu.abi >> "$OUT/sdk.txt" || true

T=$(now)
"$ADB" -s localhost:5555 install -r "$APK" 2>&1 | tee "$OUT/install.log"
echo "install_seconds=$(( $(now) - T ))" >> "$OUT/timing.txt"
grep -q Success "$OUT/install.log" || { echo "FAIL: install"; exit 1; }

"$ADB" -s localhost:5555 logcat -c || true
T=$(now)
"$ADB" -s localhost:5555 shell am start -W -n "$PKG/$ACT" 2>&1 | tee "$OUT/launch.log"
echo "launch_seconds=$(( $(now) - T ))" >> "$OUT/timing.txt"
sleep 8
PID="$("$ADB" -s localhost:5555 shell pidof "$PKG" 2>/dev/null | tr -d '\r')"
echo "pid=$PID" | tee "$OUT/pid.txt"
"$ADB" -s localhost:5555 shell screencap -p /sdcard/tinydroid-smoke.png || true
"$ADB" -s localhost:5555 pull /sdcard/tinydroid-smoke.png "$OUT/screenshot.png" || true
"$ADB" -s localhost:5555 logcat -d > "$OUT/logcat.txt" 2>&1 || true
grep -E "FATAL EXCEPTION|AndroidRuntime" "$OUT/logcat.txt" | head -20 > "$OUT/fatals.txt" || true
echo "total_smoke_seconds=$(( $(now) - T0 ))" >> "$OUT/timing.txt"
cat "$OUT/timing.txt"
if [ -z "$PID" ]; then echo "FAIL: app tidak hidup setelah launch"; tail -60 "$OUT/logcat.txt"; exit 1; fi
if [ -s "$OUT/fatals.txt" ]; then echo "FAIL: FATAL di logcat"; cat "$OUT/fatals.txt"; exit 1; fi
echo "PASS: Euristic hidup di tinydroid (pid $PID)"
