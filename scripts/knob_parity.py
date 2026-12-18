#!/usr/bin/env python3
"""Compare the vendored knob rows with the installer sources of `www-setup` (C-253).

Reads `ocx-sdk/src/test/resources/knobs/`: checks each file against `PROVENANCE`, then compares the row
names with the knob names in `$WWW_SETUP_DIR/src/install.sh` and `install.ps1` (default `../www-setup`):
  - every installer knob name has a row in some vendored file;
  - every row with origin `www-setup` appears in the installer.
The `PROVENANCE` check always runs. Absent installer directory: only the comparison is skipped; prints
`knob parity SKIPPED: <dir> not found`, exit 0 (exit 1 with --require).
Every failure line names the knob (or file). Exit 1 on any failure.
"""
from __future__ import annotations

import argparse
import hashlib
import os
import re
import sys
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
VENDORED = ROOT / "ocx-sdk" / "src" / "test" / "resources" / "knobs"
INSTALLERS = ("install.sh", "install.ps1")
NAME = re.compile(r"OCX_[A-Z0-9_]+|GITHUB_PATH")
# Names the contract covers; everything else the installer mentions is not a knob.
CHECKED = re.compile(r"OCX_INSTALL_[A-Z0-9_]*[A-Z0-9]|OCX_NO_MODIFY_PATH|OCX_HOME|OCX_MANAGED_CONFIG|OCX_EXTRA_CA_CERTS|GITHUB_PATH")
# Test-only hooks of the installer: no row, on purpose (they are not part of the user-facing knob set).
TEST_ONLY = frozenset({"OCX_TESTING_INSTALL_BINARY", "OCX_BIN_SUBPATH"})


def installer_names(src: Path) -> set[str]:
    found: set[str] = set()
    for name in INSTALLERS:
        found.update(NAME.findall((src / name).read_text(encoding="utf-8")))
    return {n for n in found if n not in TEST_ONLY and CHECKED.fullmatch(n)}


def provenance_problems(vendored: Path) -> list[str]:
    text = (vendored / "PROVENANCE").read_text(encoding="utf-8")
    listed = {}
    for line in text.partition("sha256:")[2].splitlines():
        parts = line.split()
        if len(parts) == 2:
            listed[parts[1]] = parts[0]
    problems = []
    for path in sorted(vendored.iterdir()):
        if path.name == "PROVENANCE":
            continue
        digest = hashlib.sha256(path.read_bytes()).hexdigest()
        if path.name not in listed:
            problems.append(f"PROVENANCE: {path.name} is not listed")
        elif listed[path.name] != digest:
            problems.append(f"PROVENANCE: {path.name} sha256 {digest} differs from the listed {listed[path.name]}")
    problems += [f"PROVENANCE: {n} is listed but absent" for n in sorted(listed) if not (vendored / n).is_file()]
    return problems


def check(vendored: Path, src: Path) -> list[str]:
    problems = provenance_problems(vendored)
    rows = []
    for path in sorted(vendored.glob("*.toml")):
        rows += tomllib.loads(path.read_text(encoding="utf-8")).get("knob", [])
    names = {r["name"] for r in rows}
    in_installer = installer_names(src)
    problems += [f"{n}: in the installer, no row in the vendored knob files" for n in sorted(in_installer - names)]
    ws_rows = {r["name"] for r in rows if r.get("origin") == "www-setup"}
    problems += [f"{n}: row with origin www-setup, absent from the installer" for n in sorted(ws_rows - in_installer)]
    return problems


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--require", action="store_true", help="exit 1 when the installer directory is absent")
    ap.add_argument("--vendored", type=Path, default=VENDORED)
    ap.add_argument("--installer", type=Path, default=None, help="www-setup directory (default $WWW_SETUP_DIR or ../www-setup)")
    args = ap.parse_args(argv)
    setup = args.installer or Path(os.environ.get("WWW_SETUP_DIR") or ROOT / ".." / "www-setup")
    setup = setup if setup.is_absolute() else ROOT / setup
    absent = False
    if (setup / "src").is_dir():
        problems = check(args.vendored, setup / "src")
    else:
        problems = provenance_problems(args.vendored)
        line = f"knob parity SKIPPED: {setup} not found"
        print(line, file=sys.stderr if args.require else sys.stdout)
        absent = args.require
    for p in problems:
        print(f"knob_parity: {p}", file=sys.stderr)
    return 1 if problems or absent else 0


if __name__ == "__main__":
    sys.exit(main())
