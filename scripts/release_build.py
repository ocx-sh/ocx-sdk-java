#!/usr/bin/env python3
"""The release build drivers: unsigned check, signed bundle and the dry run (contract C-506; delivered by pipeline P4).

Usage:
  release_build.py check
  release_build.py bundle
  release_build.py dry-run

`check` publishes unsigned to the staging repository and runs `central_bundle.py check --allow-unsigned`; it needs no key
and no gpg (C-517). `bundle` reads the three signing properties from the environment, publishes signed and packs the
bundle. `dry-run` runs a throwaway key through `bundle`, verifies the signatures and compares a second build with
`repro_check.py` (C-517, C-518). Exit status: 0 clean, 1 findings, 2 usage. Until P4 lands every command prints
`not implemented: P4` on stderr and exits 1.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

NOT_IMPLEMENTED = "not implemented: P4"


def publish_to_staging(root: Path, env: dict[str, str]) -> int:
    """Run `publishToStaging` through scripts/gradle_run.py and return its exit status."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def throwaway_key(home: Path) -> tuple[str, str]:
    """Create a key in a temporary GNUPGHOME and return (armored secret key, key id)."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="release_build.py", description="The release build drivers.")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("check", help="publish unsigned to staging and check the bundle")
    commands.add_parser("bundle", help="publish signed to staging and pack the bundle")
    commands.add_parser("dry-run", help="sign with a throwaway key, check and compare a second build")
    return parser


def main(argv: list[str] | None = None) -> int:
    build_parser().parse_args(argv)
    print(NOT_IMPLEMENTED, file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
