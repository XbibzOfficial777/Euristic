#!/usr/bin/env bash
# Decode the release keystore from GitHub secrets and export the env vars
# app/build.gradle.kts reads: KEYSTORE_PATH / KEYSTORE_PASSWORD /
# KEY_ALIAS / KEY_PASSWORD.
#
# Secrets (repo settings, never committed):
#   EURISTIC_KEYSTORE_BASE64, EURISTIC_KEYSTORE_PASSWORD,
#   EURISTIC_KEY_ALIAS, EURISTIC_KEY_PASSWORD
#
# Usage: decode-keystore.sh [--require]
#   default    : no secrets at all -> unsigned build (fork PRs), exit 0.
#                partial secrets   -> fail fast (misconfiguration).
#   --require  : any missing secret -> fail fast (release builds).
# Secret values are never printed.
set -euo pipefail

REQUIRE=0
for arg in "$@"; do
  case "$arg" in
    --require) REQUIRE=1 ;;
    *) echo "::error::Unknown argument: $arg" >&2; exit 2 ;;
  esac
done

missing=()
[[ -z "${EURISTIC_KEYSTORE_BASE64:-}" ]] && missing+=("EURISTIC_KEYSTORE_BASE64")
[[ -z "${EURISTIC_KEYSTORE_PASSWORD:-}" ]] && missing+=("EURISTIC_KEYSTORE_PASSWORD")
[[ -z "${EURISTIC_KEY_ALIAS:-}" ]] && missing+=("EURISTIC_KEY_ALIAS")
[[ -z "${EURISTIC_KEY_PASSWORD:-}" ]] && missing+=("EURISTIC_KEY_PASSWORD")

if [[ "${#missing[@]}" -eq 4 && "$REQUIRE" -eq 0 ]]; then
  echo "No signing secrets present: building UNSIGNED release APKs (fork PR mode)."
  if [[ -n "${GITHUB_ENV:-}" ]]; then
    echo "EURISTIC_SIGNED=false" >>"$GITHUB_ENV"
  fi
  if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
    echo "signed=false" >>"$GITHUB_OUTPUT"
  fi
  exit 0
fi

if [[ "${#missing[@]}" -gt 0 ]]; then
  echo "::error::Signing secrets missing: ${missing[*]}" >&2
  echo "Set all four EURISTIC_* secrets, or none for an unsigned fork build." >&2
  exit 1
fi

DEST_DIR="${RUNNER_TEMP:-$(mktemp -d)}"
KEYSTORE_FILE="$DEST_DIR/euristic-release.keystore"
umask 077
# Strip whitespace/newlines some secret stores add when pasting base64.
printf '%s' "$EURISTIC_KEYSTORE_BASE64" | tr -d '[:space:]' | base64 --decode >"$KEYSTORE_FILE"
if [[ ! -s "$KEYSTORE_FILE" ]]; then
  echo "::error::Decoded keystore is empty; check EURISTIC_KEYSTORE_BASE64" >&2
  exit 1
fi
chmod 600 "$KEYSTORE_FILE"

if [[ -n "${GITHUB_ENV:-}" ]]; then
  {
    echo "KEYSTORE_PATH=$KEYSTORE_FILE"
    echo "KEYSTORE_PASSWORD=$EURISTIC_KEYSTORE_PASSWORD"
    echo "KEY_ALIAS=$EURISTIC_KEY_ALIAS"
    echo "KEY_PASSWORD=$EURISTIC_KEY_PASSWORD"
    echo "EURISTIC_SIGNED=true"
  } >>"$GITHUB_ENV"
fi
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
  echo "signed=true" >>"$GITHUB_OUTPUT"
fi
echo "Release signing configured (keystore decoded to runner temp, not printed)."

# Preview signing (stable cert for the integrity gate allowlist):
# debug/preview builds must be signed with the dedicated preview
# keystore, never the ephemeral AGP debug key.
if [[ -n "${EURISTIC_PREVIEW_KEYSTORE_BASE64:-}" ]]; then
  PREVIEW_FILE="${RUNNER_TEMP:-$(mktemp -d)}/euristic-preview.keystore"
  printf '%s' "$EURISTIC_PREVIEW_KEYSTORE_BASE64" | tr -d '[:space:]' | base64 --decode >"$PREVIEW_FILE"
  chmod 600 "$PREVIEW_FILE"
  if [[ -n "${GITHUB_ENV:-}" ]]; then
    {
      echo "PREVIEW_KEYSTORE_PATH=$PREVIEW_FILE"
      echo "PREVIEW_KEYSTORE_PASSWORD=${EURISTIC_PREVIEW_KEYSTORE_PASSWORD:-}"
      echo "PREVIEW_KEY_ALIAS=${EURISTIC_PREVIEW_KEY_ALIAS:-}"
      echo "PREVIEW_KEY_PASSWORD=${EURISTIC_PREVIEW_KEY_PASSWORD:-}"
    } >>"$GITHUB_ENV"
  fi
  echo "Preview signing configured (keystore decoded to runner temp, not printed)."
fi
