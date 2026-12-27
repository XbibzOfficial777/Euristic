#!/usr/bin/env python3
"""Zero-warning gate for Euristic CI.

Scans build logs with anchored patterns (Kotlin, Gradle, R8, lint, AGP,
GitHub Actions annotations) and lint XML reports. Any hit that is not in
scripts/ci/warning-allowlist.txt (which must stay empty) fails the job.

Usage:
  warning-gate.py LOG [LOG...] [--lint-xml GLOB...] [--allowlist FILE]
"""
from __future__ import annotations

import argparse
import glob
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

# Anchored patterns: a warning must start the line (optionally after a
# Gradle task prefix) so prose containing the word "warning" in test names
# or file paths does not false-positive.
PATTERNS: list[tuple[str, re.Pattern[str]]] = [
    ("kotlin", re.compile(r"^w: file://")),
    ("kotlin", re.compile(r"^warning: .*\.kt[:(]")),
    ("gradle", re.compile(r"^(?:> Task \S+ )?WARNING:")),
    ("gradle", re.compile(r"^Deprecated Gradle features were used")),
    ("gradle", re.compile(r"^\S+ warning\(s\) found")),
    ("gradle", re.compile(r"^Configuration cache problems found")),
    ("agp", re.compile(r"^AGPBI: \{.*\"kind\":\"warning\"")),
    ("agp", re.compile(r"^WARNING: .*")),
    ("r8", re.compile(r"^Warning: (?:Missing class|Missing field|Missing method|R8|Proguard)")),
    ("r8", re.compile(r"^WARNING in .*\(missing")),
    ("lint", re.compile(r"^\S+:\d+: Warning: ")),
    ("lint", re.compile(r"^Lint found \d+ warnings")),
    ("actions", re.compile(r"^::warning")),
    ("actions", re.compile(r"^##\[warning\]")),
    ("java", re.compile(r"^Note: .* uses or overrides a deprecated API")),
    ("java", re.compile(r"^\d+ warnings?$")),
]


def load_allowlist(path: Path) -> list[re.Pattern[str]]:
    allowed: list[re.Pattern[str]] = []
    if not path.exists():
        return allowed
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        regex = line.split("  #", 1)[0].strip()
        print(f"::notice::Active warning allowlist entry: {regex}")
        allowed.append(re.compile(regex))
    return allowed


def scan_log(
    path: Path, allowed: list[re.Pattern[str]], allow_missing: bool = False
) -> list[str]:
    hits: list[str] = []
    if not path.exists():
        if allow_missing:
            # The build step never ran (an earlier step already failed
            # the job); a missing log is not a warning. Callers opt in
            # explicitly -- KVM/release keep the strict missing=fail.
            print(f"::notice::Log file not found, gate skipped: {path} "
                  "(build did not run; earlier step already failed)")
            return []
        print(f"::error::Log file not found: {path}")
        return [f"{path}: <missing log>"]
    for number, line in enumerate(
        path.read_text(encoding="utf-8", errors="replace").splitlines(), start=1
    ):
        for kind, pattern in PATTERNS:
            if pattern.search(line):
                if any(a.search(line) for a in allowed):
                    continue
                hits.append(f"{path}:{number}: [{kind}] {line.strip()}")
                break
    return hits


def scan_lint_xml(patterns: list[str]) -> list[str]:
    hits: list[str] = []
    files: list[str] = []
    for pattern in patterns:
        files.extend(sorted(glob.glob(pattern, recursive=True)))
    for name in files:
        try:
            root = ET.parse(name).getroot()
        except ET.ParseError as exc:
            hits.append(f"{name}: unparsable lint XML: {exc}")
            continue
        for issue in root.iter("issue"):
            severity = issue.get("severity", "")
            if severity in {"Warning", "Error", "Fatal"}:
                hits.append(
                    f"{name}: [lint:{severity}] {issue.get('id')} "
                    f"{issue.get('message', '')[:160]}"
                )
    if patterns and not files:
        # lintDebug itself fails the build on errors; a missing XML
        # only means the task was up-to-date/from-cache this run.
        print("::notice::lint XML not generated this run (cached lint)")
    return hits


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("logs", nargs="*", type=Path)
    parser.add_argument("--lint-xml", nargs="*", default=[])
    parser.add_argument(
        "--allow-missing",
        action="store_true",
        help="skip (notice, not fail) logs that do not exist because "
             "the build step never ran after an earlier failure",
    )
    parser.add_argument(
        "--allowlist",
        type=Path,
        default=Path("scripts/ci/warning-allowlist.txt"),
    )
    args = parser.parse_args()

    allowed = load_allowlist(args.allowlist)
    hits: list[str] = []
    for log in args.logs:
        hits.extend(scan_log(log, allowed, args.allow_missing))
    hits.extend(scan_lint_xml(args.lint_xml))

    if hits:
        print(f"::error::Zero-warning gate failed: {len(hits)} warning(s)")
        for hit in hits:
            print(hit)
        return 1
    print("Zero-warning gate passed: no Kotlin/Gradle/R8/lint/Actions warnings.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
