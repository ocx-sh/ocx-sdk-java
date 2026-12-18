#!/usr/bin/env python3
"""The version and tag gate of a release (contract C-506; delivered by pipeline P3).

Usage:
  version_gate.py tag --version V [--sha SHA] [--dry-run]
  version_gate.py validate --version V [--dry-run]
  version_gate.py bump --version V

`tag` fails unless V is `X.Y.Z` and `gradle.properties` carries `version=V`; with `--sha` it also compares the commit of
the tag `vV` with the sha (C-515). `validate` checks the CHANGELOG heading and the API baselines (C-515). `bump` rewrites
only the `version=` line of `gradle.properties` (C-516). With `--dry-run` an absent tag and a missing CHANGELOG heading
are notices. Exit status: 0 clean, 1 findings, 2 usage. Until P3 lands every command prints `not implemented: P3` on
stderr and exits 1.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

NOT_IMPLEMENTED = "not implemented: P3"


def check_tag(root: Path, version: str, sha: str | None, dry_run: bool) -> list[str]:
    """Return the findings of the tag gate; a notice under `dry_run` is not a finding."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def check_validate(root: Path, version: str, dry_run: bool) -> list[str]:
    """Return the findings of the CHANGELOG and baseline gate."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def bump(root: Path, version: str) -> None:
    """Rewrite the `version=` line of gradle.properties and nothing else."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="version_gate.py", description="The version and tag gate of a release.")
    commands = parser.add_subparsers(dest="command", required=True)
    tag = commands.add_parser("tag", help="check the version against gradle.properties and the tag")
    tag.add_argument("--version", required=True)
    tag.add_argument("--sha")
    tag.add_argument("--dry-run", action="store_true")
    validate = commands.add_parser("validate", help="check the CHANGELOG heading and the baselines")
    validate.add_argument("--version", required=True)
    validate.add_argument("--dry-run", action="store_true")
    bump_cmd = commands.add_parser("bump", help="write the version into gradle.properties")
    bump_cmd.add_argument("--version", required=True)
    return parser


def main(argv: list[str] | None = None) -> int:
    build_parser().parse_args(argv)
    print(NOT_IMPLEMENTED, file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
