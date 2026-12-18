#!/usr/bin/env python3
"""Self-expiring check of the /integrations/java/ claim bridge (C-402).

Usage: python3 scripts/docs_bridge.py check [--site DIR]
       python3 scripts/docs_bridge.py explain

`check` reads the installed, patched `node_modules/@ocx-sh/theme/src/nav.json` (so run it after `docs:install`), the patch
text, `pnpm-workspace.yaml` and `pnpm-lock.yaml`. Exit 0 while the claim appears exactly once, the patch changes only
`src/nav.json` in one hunk that adds exactly the claim line, and the locked theme version equals the version in the key of
`patchedDependencies`. Exit 1 with one line that names what to remove otherwise: a theme release that carries the claim
trips it as a patch failure, a duplicate claim or a version mismatch. Exit 2 on a missing input.
"""
from __future__ import annotations

import json
import re
import sys
from pathlib import Path

SITE = Path(__file__).resolve().parents[1] / "site"
CLAIM_PATH = "/integrations/java/"
CLAIM_LINE = '{ "path": "/integrations/java/", "repo": "ocx-sh/ocx-sdk-java", "search": false }'
REMOVAL = (
    "the theme now carries the /integrations/java/ claim: remove site/patches/@ocx-sh__theme.patch, "
    "the patchedDependencies entry of site/pnpm-workspace.yaml and the version-pin note, then run pnpm install"
)


def explain() -> str:
    return f"docs_bridge: {REMOVAL}"


def claim_count(nav: Path) -> int:
    return sum(1 for c in json.loads(nav.read_text(encoding="utf-8"))["claims"] if c.get("path") == CLAIM_PATH)


def patch_problems(patch: str) -> list[str]:
    files = re.findall(r"^diff --git a/(\S+) b/\S+$", patch, re.M)
    hunks = len(re.findall(r"^@@ ", patch, re.M))
    added = [line[1:].strip().rstrip(",") for line in patch.splitlines() if line.startswith("+") and not line.startswith("+++")]
    out = []
    if files != ["src/nav.json"]:
        out.append(f"the patch touches {files}, not only src/nav.json")
    if hunks != 1:
        out.append(f"the patch has {hunks} hunks, not one")
    if added != [CLAIM_LINE]:
        out.append("the patch does not add exactly the claim line")
    return out


def check(site: Path) -> tuple[int, str]:
    nav = site / "node_modules" / "@ocx-sh" / "theme" / "src" / "nav.json"
    patch = site / "patches" / "@ocx-sh__theme.patch"
    work, lock = site / "pnpm-workspace.yaml", site / "pnpm-lock.yaml"
    for p in (patch, work, lock):
        if not p.is_file():
            return 2, f"docs_bridge: {p} is missing"
    if not nav.is_file():
        return 2, f"docs_bridge: {nav} is missing; run `task docs:install` first"
    why = []
    n = claim_count(nav)
    if n != 1:
        why.append(f"the claim appears {n} times in the installed nav.json, not once")
    why += patch_problems(patch.read_text(encoding="utf-8"))
    key = re.search(r"^\s+'?@ocx-sh/theme@([\w.\-]+)'?\s*:", work.read_text(encoding="utf-8"), re.M)
    locked = re.search(r"'@ocx-sh/theme':\s*\n\s*specifier:[^\n]*\n\s*version: ([\w.\-]+)", lock.read_text(encoding="utf-8"))
    if not key or not locked:
        why.append("the patch key or the locked theme version cannot be read")
    elif key.group(1) != locked.group(1):
        why.append(f"the locked theme version {locked.group(1)} differs from the patch key {key.group(1)}")
    return (1, f"docs_bridge: {'; '.join(why)}; {REMOVAL}") if why else (0, "")


def main(argv: list[str]) -> int:
    site = SITE
    if "--site" in argv and argv.index("--site") + 1 < len(argv):
        i = argv.index("--site")
        site = Path(argv[i + 1])
        argv = argv[:i] + argv[i + 2:]
    if argv == ["explain"]:
        print(explain())
        return 0
    if argv != ["check"]:
        print("usage: docs_bridge.py check [--site DIR] | explain", file=sys.stderr)
        return 2
    code, line = check(site)
    if line:
        print(line, file=sys.stderr if code == 2 else sys.stdout)
    return code


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
