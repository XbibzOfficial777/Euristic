#!/usr/bin/env bash
# Install exactly the Android SDK packages Euristic compiles against.
#
# compileSdk is release(37) { minorApiLevel = 1 } in app/build.gradle.kts.
# Since API 37, Google publishes platforms with a minor version, so the
# sdkmanager package is "platforms;android-37.1" (there is no plain
# "platforms;android-37"). buildToolsVersion is 37.0.0.
#
# Usage: setup-android-sdk.sh [--with-emulator]
set -euo pipefail

WITH_EMULATOR=0
for arg in "$@"; do
  case "$arg" in
    --with-emulator) WITH_EMULATOR=1 ;;
    *) echo "::error::Unknown argument: $arg" >&2; exit 2 ;;
  esac
done

SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [[ -z "$SDK_ROOT" ]]; then
  echo "::error::ANDROID_SDK_ROOT/ANDROID_HOME is not set" >&2
  exit 1
fi

SDKMANAGER=""
for candidate in \
  "$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager" \
  "$SDK_ROOT/cmdline-tools/bin/sdkmanager" \
  "$(command -v sdkmanager || true)"; do
  if [[ -n "$candidate" && -x "$candidate" ]]; then
    SDKMANAGER="$candidate"
    break
  fi
done
if [[ -z "$SDKMANAGER" ]]; then
  SDKMANAGER="$(find "$SDK_ROOT/cmdline-tools" -name sdkmanager -type f 2>/dev/null | sort | tail -n 1 || true)"
fi
if [[ -z "$SDKMANAGER" || ! -x "$SDKMANAGER" ]]; then
  echo "::error::sdkmanager not found under $SDK_ROOT" >&2
  exit 1
fi
echo "sdkmanager: $SDKMANAGER"
echo "SDK root:   $SDK_ROOT"

# Accept licenses non-interactively; sdkmanager prints license text, keep log.
yes | "$SDKMANAGER" --sdk_root="$SDK_ROOT" --licenses >/dev/null 2>&1 || true

PACKAGES=(
  "platform-tools"
  "platforms;android-37.1"
  "build-tools;37.0.0"
)
if [[ "$WITH_EMULATOR" == "1" ]]; then
  PACKAGES+=("emulator")
fi

if ! "$SDKMANAGER" --sdk_root="$SDK_ROOT" "${PACKAGES[@]}"; then
  echo "::error::sdkmanager failed. Available android-37.x platforms:" >&2
  "$SDKMANAGER" --sdk_root="$SDK_ROOT" --list 2>/dev/null \
    | grep -E 'platforms;android-37' >&2 || true
  exit 1
fi

# Fail fast with a clear message instead of a cryptic AGP error later.
for required in \
  "platforms/android-37.1/android.jar" \
  "build-tools/37.0.0/aapt2" \
  "build-tools/37.0.0/apksigner" \
  "build-tools/37.0.0/zipalign" \
  "platform-tools/adb"; do
  if [[ ! -e "$SDK_ROOT/$required" ]]; then
    echo "::error::Expected SDK component missing: $SDK_ROOT/$required" >&2
    exit 1
  fi
done

if [[ -n "${GITHUB_ENV:-}" ]]; then
  {
    echo "ANDROID_SDK_ROOT=$SDK_ROOT"
    echo "ANDROID_HOME=$SDK_ROOT"
  } >>"$GITHUB_ENV"
fi
if [[ -n "${GITHUB_PATH:-}" ]]; then
  echo "$SDK_ROOT/platform-tools" >>"$GITHUB_PATH"
  echo "$SDK_ROOT/build-tools/37.0.0" >>"$GITHUB_PATH"
fi
echo "Android SDK ready: platform 37.1, build-tools 37.0.0"
