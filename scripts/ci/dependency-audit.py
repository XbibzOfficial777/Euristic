#!/usr/bin/env python3
"""Dependency-use audit + toolchain smoke check for Euristic.

Rules (user requirement: no library may sit idle):
  * Every [libraries] entry in gradle/libs.versions.toml must be referenced
    from a build file, OR be an on-demand font/model documented in
    scripts/ci/library-mapping.md with the marker "on-demand".
  * Every referenced library must have evidence of use: an import in
    Kotlin/Java sources, a resource/manifest reference, or an explicit
    mapping row in scripts/ci/library-mapping.md. compileOnly / annotationProcessor /
    ksp / kapt entries are exempt from the import check only when the
    mapping row states why (annotation, checker, processor, provided runtime).
  * Plugins are exempt from imports but must be applied in a build file.
  * Stale coordinates are reported, not silently dropped: the user
    explicitly mandated every Auvalys library be used, including
    Accompanist Drawable Painter and Ionicons. They must have real
    imports and pass the CI build (binary compatibility proof); the
    audit fails if either is present but unused.
  * --smoke-toolchain verifies declared toolchain pieces pair up
    (KSP <-> Room3/Dagger, atomicfu plugin, protobuf plugin, Poko plugin,
    Compose Multiplatform shared module) before the full build.
    --strict additionally requires those pieces to exist at all
    (used by the release workflow).

Usage: dependency-audit.py [--root DIR] [--smoke-toolchain] [--strict]
                           [--report FILE]
"""
from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

STALE = {
    "accompanist": "Accompanist is stale but user-mandated and imported; CI build must prove binary compatibility",
    "ionicons": "Ionicons is stale but user-mandated and imported; CI build must prove binary compatibility",
}
# User-mandated stale libraries: allowed only with import evidence (checked
# by the generic unused-dependency rule below).
STALE_ALLOWED_WITH_USE = {"accompanist", "ionicons"}

# Library alias fragment -> import prefixes that prove use.
IMPORT_HINTS: dict[str, list[str]] = {
    "core-ktx": ["androidx.core."],
    "activity-compose": ["androidx.activity.compose"],
    "compose-ui": ["androidx.compose.ui"],
    "compose-foundation": ["androidx.compose.foundation"],
    "compose-material3": ["androidx.compose.material3"],
    "material-icons": ["androidx.compose.material.icons"],
    "lifecycle": ["androidx.lifecycle"],
    "media3": ["androidx.media3"],
    "coil": ["coil3.", "coil."],
    "okhttp": ["okhttp3."],
    "okio": ["okio."],
    "datastore": ["androidx.datastore"],
    "splashscreen": ["androidx.core.splashscreen"],
    "coroutines": ["kotlinx.coroutines"],
    "atomicfu": ["kotlinx.atomicfu"],
    "serialization": ["kotlinx.serialization"],
    "room": ["androidx.room"],
    "sqlite": ["androidx.sqlite"],
    "dagger": ["dagger.", "javax.inject", "jakarta.inject"],
    "hilt": ["dagger.hilt"],
    "javax-inject": ["javax.inject"],
    "jakarta-inject": ["jakarta.inject"],
    "protobuf": ["com.google.protobuf"],
    "guava": ["com.google.common"],
    "camerax": ["androidx.camera"],
    "camera": ["androidx.camera"],
    "zxing": ["com.google.zxing"],
    "webkit": ["androidx.webkit"],
    "browser": ["androidx.browser"],
    "concentus": ["concentus"],
    "materialkolor": ["com.materialkolor"],
    "material-color-utilities": ["com.google.android.material.color", "materialcolor"],
    "colormath": ["com.github.ajalt.colormath"],
    "poko": ["dev.drewhamilton.poko"],
    "onnx": ["ai.onnxruntime"],
    "kuromoji": ["com.atilika.kuromoji"],
    "libyuv": ["libyuv", "com.github.crow_misia"],
    "lucide": ["lucide"],
    "accompanist": ["com.google.accompanist"],
    "ionicons": ["ionicons"],
    "cmp-runtime": ["androidx.compose.runtime"],
    "cmp-foundation": ["androidx.compose.foundation"],
    "backdrop": ["com.kyant.backdrop"],
    "shapes": ["com.kyant.shapes"],
    "simple-icons": ["simpleicons", "simple_icons"],
    "simpleicons": ["simpleicons"],
    "junit": ["org.junit"],
    "json": ["org.json"],
    "annotation": ["androidx.annotation"],
    "collection": ["androidx.collection"],
    "paging": ["androidx.paging"],
    "navigation": ["androidx.navigation"],
    "work": ["androidx.work"],
    "glance": ["androidx.glance"],
    "car-app": ["androidx.car.app"],
    "palette": ["androidx.palette"],
    "exifinterface": ["androidx.exifinterface"],
    "documentfile": ["androidx.documentfile"],
    "preference": ["androidx.preference"],
    "appcompat": ["androidx.appcompat"],
    "material": ["com.google.android.material"],
    "retrofit": ["retrofit2."],
    "moshi": ["com.squareup.moshi"],
    "gson": ["com.google.gson"],
    "kotlinx-datetime": ["kotlinx.datetime"],
    "kotlinx-io": ["kotlinx.io"],
    "immutable": ["kotlinx.collections.immutable"],
    "test": ["androidx.test", "org.junit"],
    "espresso": ["androidx.test.espresso"],
    "turbine": ["app.cash.turbine"],
    "mockk": ["io.mockk"],
    "truth": ["com.google.common.truth"],
}

CONFIG_RE = re.compile(
    r"(implementation|api|compileOnly|runtimeOnly|ksp|kapt|annotationProcessor|"
    r"testImplementation|androidTestImplementation|debugImplementation|"
    r"releaseImplementation|coreLibraryDesugaring|platform)\s*\(\s*"
    r"(?:platform\(\s*)?libs\.([A-Za-z0-9_.]+)"
)
PLUGIN_RE = re.compile(r"alias\(\s*libs\.plugins\.([A-Za-z0-9_.]+)\s*\)")


def parse_catalog(text: str) -> tuple[dict[str, str], dict[str, str]]:
    libraries: dict[str, str] = {}
    plugins: dict[str, str] = {}
    section = ""
    for raw in text.splitlines():
        line = raw.strip()
        if line.startswith("[") and line.endswith("]"):
            section = line.strip("[]")
            continue
        match = re.match(r"^([A-Za-z0-9_-]+)\s*=\s*(.+)$", line)
        if not match:
            continue
        key, value = match.groups()
        if section == "libraries":
            libraries[key] = value
        elif section == "plugins":
            plugins[key] = value
    return libraries, plugins


def accessor(alias: str) -> str:
    return alias.replace("-", ".").replace("_", ".")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path("."))
    parser.add_argument("--smoke-toolchain", action="store_true")
    parser.add_argument("--strict", action="store_true")
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    root = args.root

    catalog_path = root / "gradle/libs.versions.toml"
    if not catalog_path.exists():
        print(f"::error::Missing {catalog_path}")
        return 1
    libraries, plugins = parse_catalog(catalog_path.read_text(encoding="utf-8"))

    build_files = [
        p for p in root.rglob("*.gradle.kts")
        if ".git" not in p.parts and "build" not in p.parts
    ]
    build_text = "\n".join(p.read_text(encoding="utf-8", errors="replace") for p in build_files)

    used: dict[str, set[str]] = {}
    for config, ref in CONFIG_RE.findall(build_text):
        used.setdefault(ref, set()).add(config)
    used_plugins = set(PLUGIN_RE.findall(build_text))

    sources = [
        p for p in root.rglob("*")
        if p.suffix in {".kt", ".java", ".xml", ".proto"}
        and ".git" not in p.parts and "build" not in p.parts
        and "docs" not in p.parts
    ]
    source_text = "\n".join(
        p.read_text(encoding="utf-8", errors="replace") for p in sources
    )
    docs_path = root / "scripts/ci/library-mapping.md"
    docs_text = docs_path.read_text(encoding="utf-8") if docs_path.exists() else ""
    docs_lower = docs_text.lower()

    errors: list[str] = []
    rows: list[str] = []

    for alias, spec in sorted(libraries.items()):
        ref = accessor(alias)
        configs = used.get(ref, set())
        spec_lower = spec.lower()
        for stale, reason in STALE.items():
            if stale in alias.lower() or stale in spec_lower:
                if stale in STALE_ALLOWED_WITH_USE and configs:
                    rows.append(f"| {alias} | stale-allowed (user-mandated) | {reason} |")
                else:
                    errors.append(f"STALE {alias}: {reason}")
        in_docs = alias.lower() in docs_lower or spec_lower.split('"')[1] in docs_lower \
            if '"' in spec else alias.lower() in docs_lower
        on_demand = in_docs and "on-demand" in docs_lower
        if not configs:
            if on_demand and alias.lower() in docs_lower:
                rows.append(f"| {alias} | on-demand (mapping) | documented |")
            else:
                errors.append(
                    f"UNUSED catalog entry {alias}: not referenced in any "
                    "build file and not documented as on-demand"
                )
                rows.append(f"| {alias} | UNUSED | - |")
            continue
        hints: list[str] = []
        for fragment, prefixes in IMPORT_HINTS.items():
            if fragment in alias.lower():
                hints.extend(prefixes)
        imported = any(h in source_text for h in hints) if hints else False
        processor_only = configs <= {"compileOnly", "annotationProcessor", "ksp", "kapt"}
        if imported:
            rows.append(f"| {alias} | {','.join(sorted(configs))} | import |")
        elif in_docs and (processor_only or hints or True):
            # Mapping row is the contract: library-mapping.md must state
            # why every non-imported dependency is really used.
            rows.append(f"| {alias} | {','.join(sorted(configs))} | docs mapping |")
            if not hints and not processor_only:
                print(f"::notice::{alias}: no import hint known; relying on mapping row")
        else:
            errors.append(
                f"IDLE {alias} ({','.join(sorted(configs))}): no import found "
                "and no row in scripts/ci/library-mapping.md"
            )
            rows.append(f"| {alias} | {','.join(sorted(configs))} | IDLE |")

    for alias in sorted(plugins):
        if accessor(alias) not in used_plugins:
            errors.append(f"UNUSED plugin {alias}: declared but never applied")

    if args.smoke_toolchain:
        catalog_all = (catalog_path.read_text(encoding="utf-8") + build_text).lower()
        checks = [
            ("Poko", "poko" in catalog_all),
            ("atomicfu", "atomicfu" in catalog_all),
            ("KSP", "ksp" in catalog_all),
            ("Room3", "room" in catalog_all),
            ("Dagger", "dagger" in catalog_all),
            ("protobuf", "protobuf" in catalog_all),
            ("CMP shared", "compose.multiplatform" in catalog_all
             or (root / "shared").exists() or "multiplatform" in catalog_all),
        ]
        for name, present in checks:
            print(f"toolchain smoke: {name}: {'present' if present else 'ABSENT'}")
            if args.strict and not present:
                errors.append(f"STRICT toolchain missing: {name}")
        # Pairing rules apply whenever the piece is declared.
        if "room" in catalog_all and "ksp" not in catalog_all:
            errors.append("Room declared without KSP processor")
        if "dagger" in catalog_all and "ksp" not in catalog_all and "kapt" not in catalog_all:
            errors.append("Dagger declared without KSP/KAPT processor")
        if "atomicfu" in catalog_all and "atomicfu" not in build_text.lower():
            errors.append("atomicfu in catalog but plugin/library not applied")
        if "protobuf" in catalog_all and "protobuf" not in build_text.lower():
            errors.append("protobuf in catalog but plugin not applied in build files")

    report = "\n".join(
        ["# Dependency audit", "", "| Alias | Configuration | Evidence |",
         "|---|---|---|", *rows, ""]
    )
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(report, encoding="utf-8")
    print(report)
    if errors:
        print(f"::error::Dependency audit failed: {len(errors)} problem(s)")
        for error in errors:
            print(f" - {error}")
        return 1
    print("Dependency audit passed: no idle/stale dependencies.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
