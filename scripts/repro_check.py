#!/usr/bin/env python3
"""Compare a scratch build of the tracked tree with a staging directory (contract C-506; delivered by pipeline P4).

Usage:
  repro_check.py --against DIR

Copies the files of `git ls-files --cached --others --exclude-standard` that exist on disk to a scratch directory with
another name, sets every mtime to another instant, builds `publishToStaging` there and compares each deployed file with
the one under DIR byte for byte, signatures excluded (C-518). It prints one line per differing archive.
Exit status: 0 identical, 1 differences, 2 usage. Until P4 lands it prints `not implemented: P4` on stderr and exits 1.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

NOT_IMPLEMENTED = "not implemented: P4"


def tracked_files(root: Path) -> list[Path]:
    """Return the files of the tracked tree that exist on disk."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def compare_trees(left: Path, right: Path) -> list[str]:
    """Return one line per file that differs or exists on one side only, signatures excluded."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="repro_check.py", description="Compare a scratch build with a staging directory.")
    parser.add_argument("--against", type=Path, required=True, metavar="DIR")
    return parser


def main(argv: list[str] | None = None) -> int:
    build_parser().parse_args(argv)
    print(NOT_IMPLEMENTED, file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
