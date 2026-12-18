#!/usr/bin/env python3
"""Stage the built site for the offline link check (C-415).

Usage: python3 scripts/docs_links.py stage [--dist DIR] [--out DIR]

Builds a directory whose `integrations/java` entry is `site/dist`, so root-relative links such as
`/integrations/java/start/library/` resolve under `--root-dir <stage>` as they do on ocx.sh. The entry is a link where the
system makes links and a copy where it does not (Windows without the privilege). Prints the stage path. Exit 0, 2 when
the dist directory is missing or empty.
"""
from __future__ import annotations

import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MOUNT = Path("integrations") / "java"


def stage(dist: Path, out: Path) -> Path:
    if not dist.is_dir() or not any(dist.iterdir()):
        raise FileNotFoundError(f"{dist} is missing or empty; run `task docs:build` first")
    if out.is_symlink() or out.exists():
        shutil.rmtree(out) if out.is_dir() and not out.is_symlink() else out.unlink()
    target = out / MOUNT
    target.parent.mkdir(parents=True)
    try:
        target.symlink_to(dist.resolve(), target_is_directory=True)
    except OSError:
        shutil.copytree(dist, target)
    return out


def main(argv: list[str]) -> int:
    dist, out = ROOT / "site" / "dist", ROOT / "target" / "docs-links"
    args = argv[1:]
    if argv[:1] != ["stage"]:
        print("usage: docs_links.py stage [--dist DIR] [--out DIR]", file=sys.stderr)
        return 2
    while args:
        if args[0] in ("--dist", "--out") and len(args) >= 2:
            if args[0] == "--dist":
                dist = Path(args[1])
            else:
                out = Path(args[1])
            args = args[2:]
        else:
            print(f"unknown argument: {args[0]}", file=sys.stderr)
            return 2
    try:
        print(stage(dist, out))
    except FileNotFoundError as e:
        print(f"docs_links: {e}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
