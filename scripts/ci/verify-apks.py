#!/usr/bin/env python3
"""Verify Euristic release APKs: identity, ABI splits, signing, alignment.

Expected (app/build.gradle.kts): package com.app.euristic, label Euristic,
versionName matches --version; base versionCode = major*100+minor*10+patch
  (1.1.0 -> 110) stored as base*10+ABI offset.
A split must contain native libs only for its own ABI (when it has any);
the universal APK may contain all ABIs. Native .so entries must be
16 KB page aligned (zipalign -P 16). Signed builds must verify with
apksigner v2+v3+v4 (with .idsig sidecar); unsigned fork builds must have no signature block.

Usage:
  verify-apks.py --mode signed|unsigned|auto [--version 1.1.0]
                 [--require-all] [--report FILE] APK_DIR_OR_FILE...
"""
from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
import zipfile
from pathlib import Path

PACKAGE = "com.app.euristic"
LABEL = "Euristic"
ABI_OFFSETS = {
    "universal": 0,
    "armeabi-v7a": 1,
    "arm64-v8a": 2,
    "x86": 3,
    "x86_64": 4,
}
def base_version_code(version: str) -> int:
    parts = [int(p) for p in version.split(".")]
    while len(parts) < 3:
        parts.append(0)
    return parts[0] * 100 + parts[1] * 10 + parts[2]

# Universal APK size guard: warn (not fail) above this; native libs for
# 4 ABIs (ONNX/libyuv) make it legitimately larger than splits.
UNIVERSAL_WARN_BYTES = 120 * 1024 * 1024


def build_tools() -> Path:
    sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME", "")
    candidates = sorted(Path(sdk, "build-tools").glob("*")) if sdk else []
    for candidate in reversed(candidates):
        if (candidate / "aapt2").exists():
            return candidate
    raise SystemExit("::error::build-tools with aapt2 not found; run setup-android-sdk.sh")


def run(cmd: list[str]) -> tuple[int, str]:
    proc = subprocess.run(cmd, capture_output=True, text=True)
    return proc.returncode, proc.stdout + proc.stderr


def abi_of(path: Path, badging: str) -> str:
    name = path.name.lower()
    for abi in ("armeabi-v7a", "arm64-v8a", "x86_64", "x86"):
        if abi in name:
            return abi
    if "universal" in name:
        return "universal"
    match = re.search(r"native-code: '([^']*)'", badging)
    codes = match.group(1).split() if match else []
    if len(codes) == 1:
        return codes[0]
    return "universal"


def verify(path: Path, tools: Path, mode: str, version: str) -> list[str]:
    errors: list[str] = []
    code, badging = run([str(tools / "aapt2"), "dump", "badging", str(path)])
    if code != 0:
        return [f"{path.name}: aapt2 dump badging failed:\n{badging}"]

    def field(pattern: str) -> str:
        match = re.search(pattern, badging)
        return match.group(1) if match else ""

    package = field(r"package: name='([^']+)'")
    version_code = field(r"versionCode='(\d+)'")
    version_name = field(r"versionName='([^']+)'")
    label = field(r"application-label:'([^']+)'")
    min_sdk = field(r"(?:sdkVersion|minSdkVersion):'(\d+)'")
    target_sdk = field(r"targetSdkVersion:'(\d+)'")
    abi = "universal" if mode == "debug" else abi_of(path, badging)
    base = base_version_code(version)
    # Fast debug build is one universal APK: base*10 + universal offset.
    expected_code = base * 10 + ABI_OFFSETS[abi]

    expected_package = PACKAGE + ".debug" if mode == "debug" else PACKAGE
    if package != expected_package:
        errors.append(f"{path.name}: package {package!r} != {expected_package}")
    if label != LABEL:
        errors.append(f"{path.name}: label {label!r} != {LABEL}")
    expected_version = version + "-debug" if mode == "debug" else version
    if version_name != expected_version:
        errors.append(f"{path.name}: versionName {version_name!r} != {expected_version}")
    if version_code != str(expected_code):
        errors.append(
            f"{path.name}: versionCode {version_code} != {expected_code} "
            f"(base {base} + ABI offset {ABI_OFFSETS[abi]} for {abi})"
        )
    if min_sdk != "26":
        errors.append(f"{path.name}: minSdk {min_sdk} != 26")
    if target_sdk != "37":
        errors.append(f"{path.name}: targetSdk {target_sdk} != 37")

    with zipfile.ZipFile(path) as archive:
        native = [n for n in archive.namelist()
                  if n.startswith("lib/") and n.endswith(".so")]
    native_abis = sorted({n.split("/")[1] for n in native})
    if abi != "universal" and native_abis not in ([], [abi]):
        errors.append(f"{path.name}: split {abi} contains native ABIs {native_abis}")
    if abi == "universal" and native and len(native_abis) < 2:
        errors.append(f"{path.name}: universal APK native ABIs {native_abis}, expected several")

    # 16 KB page alignment for native libraries (Android 15+ requirement).
    code, out = run([str(tools / "zipalign"), "-c", "-P", "16", "-v", "4", str(path)])
    if code != 0:
        errors.append(f"{path.name}: zipalign 16 KB check failed:\n{out[-2000:]}")

    # v4 verification requires the .idsig sidecar to be passed explicitly;
    # without it apksigner reports the v4 scheme as not verified.
    idsig = path.with_suffix(".apk.idsig")
    verify_cmd = [str(tools / "apksigner"), "verify", "--verbose"]
    if idsig.exists():
        verify_cmd += ["--v4-signature-file", str(idsig)]
    verify_cmd.append(str(path))
    code, out = run(verify_cmd)
    signed = code == 0
    if mode == "signed" and not signed:
        errors.append(f"{path.name}: expected signed APK, apksigner failed:\n{out[-2000:]}")
    if mode == "unsigned" and signed:
        errors.append(f"{path.name}: expected unsigned fork APK but it is signed")
    if signed and mode != "debug":
        for scheme in ("v2 scheme", "v3 scheme", "v4 scheme"):
            if not re.search(rf"Verified using {scheme}.*: true", out):
                errors.append(f"{path.name}: signature {scheme} not verified true")
        if mode == "signed":
            if not idsig.exists():
                # AGP emits <name>.apk.idsig next to the APK; release
                # packaging renames both together.
                errors.append(f"{path.name}: missing v4 .idsig sidecar {idsig.name}")

    size = path.stat().st_size
    print(
        f"{path.name}: abi={abi} versionCode={version_code} "
        f"versionName={version_name} minSdk={min_sdk} targetSdk={target_sdk} "
        f"native={native_abis or 'none'} signed={signed} size={size} bytes"
    )
    if abi == "universal" and size > UNIVERSAL_WARN_BYTES:
        print(f"::warning::{path.name} universal size {size} exceeds "
              f"{UNIVERSAL_WARN_BYTES} bytes; check on-demand model/font policy")
    return errors


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("paths", nargs="+", type=Path)
    parser.add_argument("--mode", choices=["signed", "unsigned", "auto", "debug"], default="auto")
    parser.add_argument("--version", default=None,
                        help="expected versionName; default: read appVersionName "
                             "from app/build.gradle.kts so bumps never go stale")
    parser.add_argument("--require-all", action="store_true",
                        help="require exactly the 5 expected ABI APKs")
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    if args.version is None:
        gradle = Path("app/build.gradle.kts")
        match = None
        if gradle.exists():
            import re
            match = re.search(r'appVersionName\s*=\s*"([^"]+)"', gradle.read_text())
        if not match:
            print("::error::--version not given and appVersionName not found")
            return 1
        args.version = match.group(1)

    apks: list[Path] = []
    for path in args.paths:
        if path.is_dir():
            apks.extend(sorted(path.rglob("*.apk")))
        elif path.suffix == ".apk":
            apks.append(path)
    # AGP also emits output-metadata.json; only .apk files matter here.
    apks = [a for a in apks if "androidTest" not in a.name]
    if not apks:
        print("::error::No APKs found to verify")
        return 1

    tools = build_tools()
    errors: list[str] = []
    seen_abis: set[str] = set()
    for apk in apks:
        errors.extend(verify(apk, tools, args.mode, args.version))
        _, badging = run([str(tools / "aapt2"), "dump", "badging", str(apk)])
        seen_abis.add(abi_of(apk, badging))

    if args.require_all and seen_abis != set(ABI_OFFSETS):
        errors.append(
            f"Expected 5 APKs {sorted(ABI_OFFSETS)}, found ABIs {sorted(seen_abis)}"
        )

    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(
            "\n".join([f"mode={args.mode} version={args.version}",
                       f"abis={sorted(seen_abis)}",
                       *(errors or ["all checks passed"])]),
            encoding="utf-8",
        )
    if errors:
        print(f"::error::APK verification failed: {len(errors)} problem(s)")
        for error in errors:
            print(f" - {error}")
        return 1
    print(f"APK verification passed for {len(apks)} APK(s), ABIs {sorted(seen_abis)}.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
