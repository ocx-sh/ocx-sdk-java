#!/usr/bin/env python3
"""Advisory grep for OCX logic in the generated tree (C-127, SDK-WRAP-01).

Usage: python3 scripts/wrap_check.py [dir]

Prints each line of `ocx-sdk/src/generated/java` (or `dir`) that names `MessageDigest` or `HexFormat` as
`wrap_check: advisory: <path>:<line>: <text>`. A hit never fails the run: exit 0. Exit 1 only when the directory is missing.
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "ocx-sdk" / "src" / "generated" / "java"
PATTERN = re.compile(r"\b(MessageDigest|HexFormat)\b")


def hits(out: Path) -> list[str]:
    found = []
    for path in sorted(out.rglob("*.java")):
        for number, line in enumerate(path.read_text(encoding="utf-8", errors="replace").splitlines(), 1):
            if PATTERN.search(line):
                found.append(f"{path.relative_to(out).as_posix()}:{number}: {line.strip()}")
    return found


def main(argv: list[str]) -> int:
    out = Path(argv[0]) if argv else OUT
    if not out.is_dir():
        print(f"wrap_check: {out} is missing", file=sys.stderr)
        return 1
    found = hits(out)
    for line in found:
        print(f"wrap_check: advisory: {line}")
    print(f"wrap_check: {len(found)} advisory hit(s), none blocks")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
