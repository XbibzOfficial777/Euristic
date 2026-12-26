#!/usr/bin/env python3
"""Import fixture gate: unit tests must cover playlist import parsing and
matching for YouTube Music, Spotify and Apple Music before CI passes.

Checks test sources (not app code) for evidence of each case. This is a
coverage-presence gate; the tests themselves run in the Gradle step.
Real-account login cannot be tested in CI/emulator: that limit is
documented in docs/QA.md as a manual check, never faked here.
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

REQUIRED: dict[str, str] = {
    "spotify link parsing": r"open\.spotify\.com|spotify\.link|spotify:playlist",
    "apple music link parsing": r"music\.apple\.com",
    "youtube music link parsing": r"music\.youtube\.com|youtube\.com/playlist|youtu\.be",
    "invalid/unknown link": r"UNKNOWN|invalid|bukan link",
    "private playlist": r"private|privat|403|401",
    "large playlist": r"large|besar|1000|500|pagination|page",
    "duplicates": r"duplicate|duplikat|countDuplicates",
    "missing/unmatched tracks": r"unmatched|not.?found|hilang|missing",
    "matcher": r"match|Match|score|similar",
    "progress/cancel": r"progress|cancel|batal",
    "preview/confirm": r"preview|confirm|konfirmasi",
}


def main() -> int:
    root = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(".")
    test_files = [
        p for p in root.rglob("*Test*.kt")
        if "src/test" in str(p) or "src/androidTest" in str(p)
    ]
    if not test_files:
        print("::error::No unit test sources found for import fixture gate")
        return 1
    text = "\n".join(p.read_text(encoding="utf-8", errors="replace") for p in test_files)
    missing = []
    for name, pattern in REQUIRED.items():
        if re.search(pattern, text, re.IGNORECASE):
            print(f"import fixture coverage: {name}: present")
        else:
            print(f"import fixture coverage: {name}: MISSING")
            missing.append(name)
    if missing:
        print(f"::error::Import fixture gate failed, missing unit coverage: {missing}")
        print("Add parser/matcher fixture tests for YTM/Spotify/Apple covering "
              "valid/invalid/private/large/duplicate/missing + progress/cancel + preview/confirm.")
        return 1
    print("Import fixture gate passed (3 services, parser + matcher).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
