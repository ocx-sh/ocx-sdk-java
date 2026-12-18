#!/usr/bin/env python3
"""Regenerate ocx-sdk/src/generated/java from the generator the record names and diff it against the committed tree (C-163).

The record is the `ocx-sdk.sdkgen` line of gradle.properties, form `<ref>:<tag>@sha256:<64 hex>`: it runs as
`ocx package exec <ref>@<digest> -- ocx-sdkgen --lang java --out <dir>`, and the digest names the image index, whose
platform digests must equal those of the ocx.lock entry.
`SDKGEN_SOURCE=<path of a built ocx-sdkgen>` overrides the record. An empty record with no SDKGEN_SOURCE is an error.
"""
from __future__ import annotations

import argparse
import filecmp
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import tomllib
from collections.abc import Callable, Mapping
from dataclasses import dataclass
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from version_records import _properties as properties  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "ocx-sdk" / "src" / "generated" / "java"
RECORD_KEY = "ocx-sdk.sdkgen"
OCI_RE = re.compile(r"([^\s@]+:[^\s@:/]+)@(sha256:[0-9a-f]{64})")

Runner = Callable[..., None]


class CheckError(Exception):
    pass


@dataclass(frozen=True)
class OciRecord:
    ref: str
    digest: str


def parse_record(text: str) -> OciRecord:
    if m := OCI_RE.fullmatch(text):
        return OciRecord(m[1], m[2])
    raise CheckError(f"sdkgen record {text!r}: expected `<ref>:<tag>@sha256:<64 hex>`")


def index_digests(record: OciRecord) -> set[str]:
    """The platform manifest digests of the image index the record pins."""
    cmd = ["ocx", "--format", "json", "package", "inspect", f"{record.ref}@{record.digest}"]
    done = subprocess.run(cmd, capture_output=True, encoding="utf-8")
    if done.returncode:
        raise CheckError(f"ocx package inspect {record.ref}: {done.stderr.strip()}")
    return {c["digest"] for c in json.loads(done.stdout)["packages"][0].get("candidates") or []}


def check_lock(record: OciRecord, lock_text: str, published: set[str]) -> None:
    """The index the record pins must hold exactly the platform digests ocx.lock has for the same declared ref."""
    for tool in tomllib.loads(lock_text).get("tool", []):
        if tool.get("declared") == record.ref:
            if published and published == set(tool.get("platforms", {}).values()):
                return
            raise CheckError(f"the platforms of sdkgen index {record.digest} are not the ocx.lock entry for {record.ref}")
    raise CheckError(f"ocx.lock has no entry for {record.ref}")


def run(cmd: list[str], cwd: Path | None = None) -> None:
    try:
        subprocess.run(cmd, cwd=cwd, check=True)
    except (OSError, subprocess.CalledProcessError) as error:
        raise CheckError(f"{' '.join(cmd[:3])} failed: {error}") from error


def generate(record_text: str, out: Path, env: Mapping[str, str], runner: Runner, lock_text: str) -> None:
    """Write the generator output into `out` from the source SDKGEN_SOURCE (a binary path) or the record names."""
    out_args = ["--lang", "java", "--out", str(out)]
    if source := env.get("SDKGEN_SOURCE"):
        runner([source, *out_args])
        return
    if not record_text:
        raise CheckError(f"{RECORD_KEY} in gradle.properties is empty and SDKGEN_SOURCE is not set: set one of them")
    record = parse_record(record_text)
    check_lock(record, lock_text, index_digests(record))
    runner(["ocx", "package", "exec", f"{record.ref}@{record.digest}", "--", "ocx-sdkgen", *out_args])


def diff_trees(expected: Path, committed: Path) -> list[str]:
    """One line per file that differs, is missing from `committed`, or is extra in it."""
    def files(base: Path) -> set[str]:
        return {p.relative_to(base).as_posix() for p in base.rglob("*") if p.is_file()} if base.is_dir() else set()

    want, have = files(expected), files(committed)
    problems = [f"missing: {f}" for f in sorted(want - have)] + [f"extra: {f}" for f in sorted(have - want)]
    problems += [f"differs: {f}" for f in sorted(want & have) if not filecmp.cmp(expected / f, committed / f, shallow=False)]
    return sorted(problems, key=lambda line: line.split(": ", 1)[1])


def read_inputs(root: Path = ROOT) -> tuple[str, str]:
    record = properties((root / "gradle.properties").read_text(encoding="utf-8")).get(RECORD_KEY)
    if record is None:
        raise CheckError(f"gradle.properties has no {RECORD_KEY} record")
    lock = root / "ocx.lock"
    return record, lock.read_text(encoding="utf-8") if lock.exists() else ""


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("command", choices=["generate", "check"])
    command = parser.parse_args(argv).command
    try:
        record, lock_text = read_inputs()
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / "generated"
            generate(record, out, os.environ, run, lock_text)
            if command == "generate":
                shutil.rmtree(OUT, ignore_errors=True)
                shutil.copytree(out, OUT)
                return 0
            problems = diff_trees(out, OUT)
    except CheckError as error:
        print(f"sdkgen: {error}", file=sys.stderr)
        return 1
    where = OUT.relative_to(ROOT).as_posix()
    for line in problems:
        kind, _, path = line.partition(": ")
        print(f"sdkgen: {kind}: {where}/{path}", file=sys.stderr)
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
