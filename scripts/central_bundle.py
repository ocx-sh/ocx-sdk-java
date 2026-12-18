#!/usr/bin/env python3
"""Pack and check a Maven Central bundle (contract C-506; delivered by pipeline P1).

Usage:
  central_bundle.py pack <repo> --version V [--out FILE]
  central_bundle.py check <repo-or-zip> --version V (--public-key FILE | --allow-unsigned) [--expect GROUP:ARTIFACT ...]

`check` reads a staging repository or a bundle zip and prints one `path: message` line per finding, sorted. It checks the
file set (C-508), the POM rule (C-509), the checksums (C-510), the signatures (C-511) and the cross-checks of POM and
module metadata (C-512). `pack` writes the reproducible bundle zip (C-513). Exit status: 0 clean, 1 findings, 2 usage.
Until P1 lands every command prints `not implemented: P1` on stderr and exits 1.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

NOT_IMPLEMENTED = "not implemented: P1"


def iter_coordinates(root: Path, version: str) -> list[tuple[str, str, Path]]:
    """Return (group, artifact, version directory) for every coordinate directory of a repository."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def check_file_set(root: Path, version: str, expected: list[str]) -> list[str]:
    """Return the findings of the file-set rule (C-508)."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def check_checksums(root: Path) -> list[str]:
    """Return the findings of the checksum rule (C-510)."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def check_poms(root: Path, version: str) -> list[str]:
    """Return the findings of the POM rule (C-509) and the cross-checks (C-512)."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def check_signatures(root: Path, public_key: Path | None) -> list[str]:
    """Return the findings of the signature rule (C-511); `None` skips the expectation of an `.asc`."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def pack(root: Path, version: str, out: Path) -> Path:
    """Write the reproducible bundle zip of one version (C-513) and return its path."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="central_bundle.py", description="Pack and check a Maven Central bundle.")
    commands = parser.add_subparsers(dest="command", required=True)
    pack_cmd = commands.add_parser("pack", help="write the bundle zip of one version")
    pack_cmd.add_argument("repo", type=Path)
    pack_cmd.add_argument("--version", required=True)
    pack_cmd.add_argument("--out", type=Path)
    check_cmd = commands.add_parser("check", help="check a repository or a zip")
    check_cmd.add_argument("target", type=Path, metavar="repo-or-zip")
    check_cmd.add_argument("--version", required=True)
    signing = check_cmd.add_mutually_exclusive_group(required=True)
    signing.add_argument("--public-key", type=Path)
    signing.add_argument("--allow-unsigned", action="store_true")
    check_cmd.add_argument("--expect", action="append", default=[], metavar="GROUP:ARTIFACT")
    return parser


def main(argv: list[str] | None = None) -> int:
    build_parser().parse_args(argv)
    print(NOT_IMPLEMENTED, file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
