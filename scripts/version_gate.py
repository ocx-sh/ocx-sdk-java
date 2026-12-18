#!/usr/bin/env python3
"""The version and tag gate of a release (contract C-506; delivered by pipeline P3).

Usage:
  version_gate.py tag --version V [--sha SHA] [--dry-run]
  version_gate.py validate --version V [--dry-run]
  version_gate.py bump --version V

`tag` fails unless V is `X.Y.Z` and `gradle.properties` carries `version=V`; with `--sha` it also compares the commit of
the tag `vV` with the sha (C-515). `validate` checks the CHANGELOG heading and the API baselines (C-515). `bump` rewrites
only the `version=` line of `gradle.properties` (C-516). With `--dry-run` an absent tag and a missing CHANGELOG heading
are notices. Exit status: 0 clean, 1 findings, 2 usage.
"""
from __future__ import annotations

import argparse
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SEMVER = re.compile(r"[0-9]+\.[0-9]+\.[0-9]+")
BASELINES = ("ocx-sdk.api-baseline", "ocx-gradle-plugin.api-baseline")


def _properties(root: Path) -> dict[str, str]:
    text = (root / "gradle.properties").read_text(encoding="utf-8")
    pairs = (line.split("=", 1) for line in text.splitlines() if "=" in line and not line.lstrip().startswith("#"))
    return {k.strip(): v.strip() for k, v in pairs}


def _numbers(version: str) -> tuple[int, ...]:
    return tuple(int(part) for part in version.split("."))


def _check_version(props: dict[str, str], version: str) -> list[str]:
    if not SEMVER.fullmatch(version):
        return [f"version {version} is not of the form X.Y.Z"]
    if props.get("version") != version:
        return [f"gradle.properties: version={props.get('version')} differs from the requested version {version}"]
    return []


def check_tag(root: Path, version: str, sha: str | None, dry_run: bool) -> list[str]:
    """Return the findings of the tag gate; a notice under `dry_run` is not a finding."""
    findings = _check_version(_properties(root), version)
    if findings or sha is None:
        return findings
    tag = f"v{version}"
    found = subprocess.run(["git", "-C", str(root), "rev-parse", "--verify", "--quiet", f"refs/tags/{tag}^{{commit}}"],
                           capture_output=True, text=True)
    if found.returncode != 0:
        if dry_run:
            print(f"notice: tag {tag} does not exist yet; a real run needs it on {sha}")
            return []
        return [f"tag {tag} does not exist; expected it on commit {sha}"]
    if found.stdout.strip() != sha:
        return [f"tag {tag} points at commit {found.stdout.strip()}, expected {sha}"]
    return []


def check_validate(root: Path, version: str, dry_run: bool) -> list[str]:
    """Return the findings of the CHANGELOG and baseline gate."""
    props = _properties(root)
    findings = _check_version(props, version)
    if findings:
        return findings
    heading = f"## [{version}]"
    changelog = (root / "CHANGELOG.md").read_text(encoding="utf-8")
    if not any(line.startswith(heading) for line in changelog.splitlines()):
        if dry_run:
            print(f"notice: CHANGELOG.md has no {heading} heading yet; release:prepare writes it")
        else:
            findings.append(f"CHANGELOG.md: no {heading} heading for version {version}")
    for key in BASELINES:
        value = props.get(key, "")
        if not value:
            continue
        if not SEMVER.fullmatch(value):
            findings.append(f"gradle.properties: {key}={value} is not of the form X.Y.Z (version {version})")
        elif _numbers(value) >= _numbers(version):
            findings.append(f"gradle.properties: {key}={value} is not lower than the version {version}")
    return findings


def bump(root: Path, version: str) -> None:
    """Rewrite the `version=` line of gradle.properties and nothing else; raise ValueError on a bad version or no line."""
    if not SEMVER.fullmatch(version):
        raise ValueError(f"version {version} is not of the form X.Y.Z")
    path = root / "gradle.properties"
    text = path.read_bytes().decode("utf-8")
    text, count = re.subn(r"^version=[^\r\n]*", f"version={version}", text, count=1, flags=re.MULTILINE)
    if count == 0:
        raise ValueError(f"gradle.properties: no version= line to set to {version}")
    path.write_bytes(text.encode("utf-8"))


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
    args = build_parser().parse_args(argv)
    try:
        if args.command == "tag":
            findings = check_tag(ROOT, args.version, args.sha, args.dry_run)
        elif args.command == "validate":
            findings = check_validate(ROOT, args.version, args.dry_run)
        else:
            bump(ROOT, args.version)
            findings = []
    except ValueError as error:
        findings = [str(error)]
    for line in findings:
        print(f"version_gate: {line}", file=sys.stderr)
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
