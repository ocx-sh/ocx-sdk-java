#!/usr/bin/env python3
"""Compare a scratch build of the tracked tree with a staging directory (contract C-518).

Usage:
  repro_check.py --against DIR

Copies the files of `git ls-files --cached --others --exclude-standard` that exist on disk to a scratch directory with
another name, sets every mtime to another instant, builds `publishToStaging` there with `--no-build-cache
--no-configuration-cache` and no signing key, and compares each deployed file with the one under DIR byte for byte. Signatures,
checksums and `maven-metadata.xml*` (it holds the publish time) are left out. It prints one line per differing file; for a
zip it names the first differing member.
The scratch build inherits the environment of the run, so it reads the dependencies from the same `GRADLE_USER_HOME`.
Exit status: 0 identical, 1 differences or a failed scratch build, 2 usage.
"""
from __future__ import annotations

import argparse
import hashlib
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

try:
    from scripts import release_build as rb
except ImportError:  # run as a script: scripts/ is sys.path[0]
    import release_build as rb  # type: ignore[no-redef]

ROOT = Path(__file__).resolve().parent.parent
# 2001-09-09 01:46:40 UTC: no build writes this instant by itself, so a file that still carries it was not touched by the build.
SCRATCH_INSTANT = 1_000_000_000
SCRATCH_NAME = "ocx-sdk-repro"
IGNORED_SUFFIXES = (".asc", ".md5", ".sha1", ".sha256", ".sha512")
IGNORED_NAMES = ("maven-metadata.xml",)
ARCHIVE_SUFFIXES = (".jar", ".zip")
BUILD_ARGS = ["publishToStaging", "--no-build-cache", "--no-configuration-cache"]


def tracked_files(root: Path) -> list[str]:
    """Return the files of the tracked tree that exist on disk, as paths relative to `root`."""
    out = subprocess.run(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"],
        cwd=root, capture_output=True, text=True, check=True,
    ).stdout
    return [p for p in out.split("\0") if p and (root / p).is_file()]


def copy_tracked(root: Path, dest: Path, instant: int = SCRATCH_INSTANT) -> list[str]:
    """Copy the tracked files of `root` to `dest` and set every mtime in `dest` to `instant`; return the copied paths."""
    files = tracked_files(root)
    for rel in files:
        target = dest / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(root / rel, target)
        shutil.copymode(root / rel, target)
    for path in [*dest.rglob("*"), dest]:
        os.utime(path, (instant, instant))
    return files


def is_compared(name: str) -> bool:
    return not name.endswith(IGNORED_SUFFIXES) and not any(name == n or name.startswith(n + ".") for n in IGNORED_NAMES)


def deployed_files(tree: Path) -> dict[str, Path]:
    """Return every compared file under `tree`, keyed by its POSIX path relative to `tree`."""
    return {p.relative_to(tree).as_posix(): p for p in sorted(tree.rglob("*")) if p.is_file() and is_compared(p.name)}


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def first_member_difference(left: Path, right: Path) -> str | None:
    """Return a description of the first zip member that differs between two archives, or None when no member does."""
    try:
        with zipfile.ZipFile(left) as a, zipfile.ZipFile(right) as b:
            infos_a, infos_b = a.infolist(), b.infolist()
            for one, two in zip(infos_a, infos_b):
                if one.filename != two.filename:
                    return f"member {one.filename!r} against {two.filename!r}"
                if (one.CRC, one.file_size) != (two.CRC, two.file_size):
                    return f"member {one.filename!r} holds other bytes"
                if (one.date_time, one.external_attr, one.compress_type) != (two.date_time, two.external_attr, two.compress_type):
                    return f"member {one.filename!r} has other metadata (time, mode or compression)"
            if len(infos_a) != len(infos_b):
                longer = infos_a if len(infos_a) > len(infos_b) else infos_b
                return f"member {longer[min(len(infos_a), len(infos_b))].filename!r} is on one side only"
    except zipfile.BadZipFile as err:
        return f"not a readable zip ({err})"
    return None


def compare_trees(left: Path, right: Path) -> list[str]:
    """Return one line per file that differs or exists on one side only; signatures, checksums and maven-metadata are excluded."""
    a, b = deployed_files(left), deployed_files(right)
    findings = []
    for rel in sorted(a.keys() | b.keys()):
        if rel not in b:
            findings.append(f"{rel}: only in {left}")
        elif rel not in a:
            findings.append(f"{rel}: only in {right}")
        elif sha256(a[rel]) != sha256(b[rel]):
            detail = first_member_difference(a[rel], b[rel]) if rel.endswith(ARCHIVE_SUFFIXES) else None
            findings.append(f"{rel}: differs" + (f", first {detail}" if detail else ""))
    return findings


def scratch_env(base: dict[str, str]) -> dict[str, str]:
    """Return the environment of the scratch build: the run's own, with no signing property."""
    return {k: v for k, v in base.items() if not k.startswith(rb.SIGNING_PREFIX)}


def check(against: Path, root: Path = ROOT, base: dict[str, str] | None = None) -> int:
    """Build the tracked tree of `root` in a scratch copy and compare its staging directory with `against`."""
    if not against.is_dir():
        print(f"{against}: not a directory", file=sys.stderr)
        return 1
    parent = Path(tempfile.mkdtemp(prefix="repro-"))
    scratch = parent / SCRATCH_NAME
    try:
        scratch.mkdir()
        copied = copy_tracked(root, scratch)
        print(f"repro: built {len(copied)} files in {scratch}", flush=True)
        env = scratch_env(dict(os.environ if base is None else base))
        status = subprocess.run(rb.gradle_command(BUILD_ARGS, scratch), cwd=scratch, env=env).returncode
        if status != 0:
            print(f"repro: scratch build failed, Gradle exit {status}", flush=True)
            return 1
        built = rb.staging_dir(scratch)
        if not built.is_dir():
            print(f"repro: scratch build left no {built.relative_to(scratch)}", flush=True)
            return 1
        findings = compare_trees(against, built)
        total = len(deployed_files(against))
    finally:
        shutil.rmtree(parent, ignore_errors=True)
    for line in findings:
        print(f"repro: {line}", flush=True)
    if findings:
        return 1
    if total == 0:
        print("repro: the staging directory holds no file to compare", flush=True)
        return 1
    print(f"repro: {total} files equal", flush=True)
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="repro_check.py", description="Compare a scratch build with a staging directory.")
    parser.add_argument("--against", type=Path, required=True, metavar="DIR")
    return parser


def main(argv: list[str] | None = None, root: Path = ROOT) -> int:
    args = build_parser().parse_args(argv)
    return check(args.against, root)


if __name__ == "__main__":
    sys.exit(main())
