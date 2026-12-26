#!/usr/bin/env bash
# Rename verified split APKs to release asset names and write SHA256SUMS.
# Usage: package-release.sh <apk-dir> <version> <out-dir>
# Produces: Euristic-<version>-<abi>.apk (x4), Euristic-<version>-universal.apk,
#           matching .apk.idsig v4 sidecars, SHA256SUMS
set -euo pipefail

APK_DIR="${1:?apk dir required}"
VERSION="${2:?version required}"
OUT_DIR="${3:?out dir required}"
mkdir -p "$OUT_DIR"

declare -A FOUND=()
while IFS= read -r -d '' apk; do
  name="$(basename "$apk" | tr '[:upper:]' '[:lower:]')"
  abi=""
  for candidate in armeabi-v7a arm64-v8a x86_64 x86 universal; do
    if [[ "$name" == *"$candidate"* ]]; then
      abi="$candidate"
      break
    fi
  done
  if [[ -z "$abi" ]]; then
    echo "::error::Cannot determine ABI from APK name: $apk" >&2
    exit 1
  fi
  if [[ -n "${FOUND[$abi]:-}" ]]; then
    echo "::error::Duplicate APK for ABI $abi: $apk and ${FOUND[$abi]}" >&2
    exit 1
  fi
  FOUND[$abi]="$apk"
done < <(find "$APK_DIR" -name '*.apk' -print0)

for abi in armeabi-v7a arm64-v8a x86 x86_64 universal; do
  if [[ -z "${FOUND[$abi]:-}" ]]; then
    echo "::error::Missing APK for ABI: $abi" >&2
    exit 1
  fi
  cp "${FOUND[$abi]}" "$OUT_DIR/Euristic-${VERSION}-${abi}.apk"
  if [[ ! -f "${FOUND[$abi]}.idsig" ]]; then
    echo "::error::Missing v4 .idsig sidecar for $abi: ${FOUND[$abi]}.idsig" >&2
    exit 1
  fi
  cp "${FOUND[$abi]}.idsig" "$OUT_DIR/Euristic-${VERSION}-${abi}.apk.idsig"
  echo "packaged Euristic-${VERSION}-${abi}.apk (+ .idsig)"
done

(
  cd "$OUT_DIR"
  sha256sum Euristic-"${VERSION}"-*.apk Euristic-"${VERSION}"-*.apk.idsig >SHA256SUMS
  cat SHA256SUMS
)
