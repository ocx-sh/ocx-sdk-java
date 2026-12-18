#!/usr/bin/env python3
"""Message-read gate (C-254, SDK-ERR-01).

Usage: python3 scripts/err_check.py [--root DIR]

Scans `ocx-sdk/src/main/java` (or DIR) for a `getMessage(` or `getLocalizedMessage(` call or a `::getMessage` or
`::getLocalizedMessage` method reference, skipping any path segment
`generated`, with comments and string, char and text-block literals blanked first. Prints `<path>:<line>` per hit and
exits 1; exits 0 when clean; exits 2 when the root is missing.
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "ocx-sdk" / "src" / "main" / "java"
# A call, or a method reference such as `Throwable::getMessage`; `::getMessageId` and `getMessages(` are no hit.
CALL = re.compile(r"\b(?:getMessage|getLocalizedMessage)\s*\(|::\s*(?:getMessage|getLocalizedMessage)\b")
# One pass, longest-first alternatives: a text block, a string, a char, a line comment, a block comment.
TOKEN = re.compile(r'"""(?:\\.|[^\\])*?"""|"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])*\'|//[^\n]*|/\*.*?\*/', re.S)


def strip(text: str) -> str:
    """Blank comments and literals, keeping every newline so line numbers hold."""
    return TOKEN.sub(lambda m: re.sub(r"[^\n]", " ", m.group(0)), text)


def hits(root: Path) -> list[str]:
    found = []
    for path in sorted(root.rglob("*.java")):
        rel = path.relative_to(root)
        if "generated" in rel.parts[:-1]:
            continue
        text = strip(path.read_text(encoding="utf-8", errors="replace"))
        for match in CALL.finditer(text):
            found.append(f"{rel.as_posix()}:{text.count(chr(10), 0, match.start()) + 1}")
    return found


def main(argv: list[str]) -> int:
    root = MAIN
    if argv[:1] == ["--root"] and len(argv) == 2:
        root = Path(argv[1])
    elif argv:
        print("usage: err_check.py [--root DIR]", file=sys.stderr)
        return 2
    if not root.is_dir():
        print(f"err_check: {root} is missing", file=sys.stderr)
        return 2
    found = hits(root)
    for line in found:
        print(line)
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
