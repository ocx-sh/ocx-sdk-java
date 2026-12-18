#!/usr/bin/env python3
"""Check and vendor the conformance corpus and the contract documents (C-164).

  corpus_check.py                         check both vendored directories (the default)
  corpus_check.py vendor <dir> --commit <text> --generator <text>
                                          copy <dir> over the corpus and write its PROVENANCE

Vendored directories, each with a PROVENANCE (header lines, then `<sha256>  <path>` per file):
  ocx-sdk/src/test/resources/conformance   the corpus and spawn/cases.json
  ocx-sdk/src/test/resources/contract      cli.json, errors.json, reports.json
Both PROVENANCE files carry the header lines `commit:`, `generator:`, `repo:` and `source:`. The `tables` and `serde`
directories (hand-extracted test data) are guarded the same way, without the header requirement.
Always: each PROVENANCE lists exactly its directory's files with their sha256.
Header compare: when `ocx-sdk.sdkgen` is set, the `generator:` line of both PROVENANCE files equals it. The `commit:`
line is the `ocx` commit the vendored files were taken from, not the build of the generator, so no record names the same
fact and it is never compared. The `repo:` and `source:` lines are fixed text.
Reference compare for the corpus (vendored files byte-equal to the generator's corpus):
  `SDKGEN_CORPUS` when set, else the `SDKGEN_CORPUS` of the package the `ocx-sdk.sdkgen` record names.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from version_records import _properties as properties  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]
RESOURCES = Path("ocx-sdk") / "src" / "test" / "resources"
CORPUS = "conformance"
CONTRACT = "contract"
GUARDED = ("tables", "serde")
HEADER = ("commit", "generator", "repo", "source")
REPO = "https://github.com/ocx-sh/ocx"
SOURCE = "crates/ocx_schema/contract/conformance"
OCI_RE = re.compile(r"([^\s@]+:[^\s@:/]+)@(sha256:[0-9a-f]{64})")
SHA_LINE = re.compile(r"([0-9a-f]{64})  (\S.*)")


class CheckError(Exception):
    pass


def provenance(vendored: Path) -> tuple[dict[str, str], dict[str, str]]:
    """Return (header key -> value, relative path -> sha256)."""
    path = vendored / "PROVENANCE"
    if not path.is_file():
        raise CheckError(f"{path}: missing")
    header: dict[str, str] = {}
    digests: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if m := SHA_LINE.fullmatch(line):
            digests[m[2]] = m[1]
        elif ": " in line:
            key, _, value = line.partition(": ")
            header.setdefault(key, value)
    return header, digests


def vendored_files(vendored: Path) -> dict[str, Path]:
    return {
        p.relative_to(vendored).as_posix(): p
        for p in vendored.rglob("*")
        if p.is_file() and p.name != "PROVENANCE"
    }


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def check_self(vendored: Path, header_keys: tuple[str, ...] = ()) -> dict[str, Path]:
    header, digests = provenance(vendored)
    files = vendored_files(vendored)
    problems = [f"{vendored.name}/PROVENANCE: no {key}: line" for key in header_keys if key not in header]
    problems += [f"{name}: listed in PROVENANCE, not vendored" for name in sorted(digests.keys() - files.keys())]
    problems += [f"{name}: vendored, not listed in PROVENANCE" for name in sorted(files.keys() - digests.keys())]
    problems += [
        f"{name}: sha256 differs from PROVENANCE"
        for name in sorted(digests.keys() & files.keys())
        if sha256(files[name].read_bytes()) != digests[name]
    ]
    if problems:
        raise CheckError("\n".join(problems))
    return files


def reference_from_dir(directory: Path) -> dict[str, bytes]:
    if not directory.is_dir():
        raise CheckError(f"{directory}: not a directory")
    return {p.relative_to(directory).as_posix(): p.read_bytes() for p in directory.rglob("*") if p.is_file()}


def package_corpus(record: str) -> Path:
    """The `SDKGEN_CORPUS` directory in the environment of the package an OCI record names."""
    done = subprocess.run(["ocx", "--format", "json", "package", "env", record], capture_output=True, encoding="utf-8")
    if done.returncode:
        raise CheckError(f"ocx package env {record}: {done.stderr.strip()}")
    for item in json.loads(done.stdout)["items"]:
        if item["key"] == "SDKGEN_CORPUS":
            return Path(item["value"])
    raise CheckError(f"the environment of {record} has no SDKGEN_CORPUS")


def reference(root: Path, env: dict[str, str]) -> tuple[dict[str, bytes], str]:
    """The generator's corpus and a name for it: SDKGEN_CORPUS, else the recorded package's."""
    if corpus := env.get("SDKGEN_CORPUS"):
        return reference_from_dir(Path(corpus)), corpus
    record = properties((root / "gradle.properties").read_text(encoding="utf-8")).get("ocx-sdk.sdkgen", "")
    if not OCI_RE.fullmatch(record):
        raise CheckError("no reference corpus: SDKGEN_CORPUS is not set and ocx-sdk.sdkgen in gradle.properties is empty")
    return reference_from_dir(package_corpus(record)), record


def compare(files: dict[str, Path], reference_files: dict[str, bytes], where: str) -> None:
    ref = {k: v for k, v in reference_files.items() if k != "PROVENANCE"}
    problems = [f"{n}: in {where}, not vendored" for n in sorted(ref.keys() - files.keys())]
    problems += [f"{n}: vendored, not in {where}" for n in sorted(files.keys() - ref.keys())]
    problems += [f"{n}: differs from {where}" for n in sorted(files.keys() & ref.keys()) if files[n].read_bytes() != ref[n]]
    if problems:
        raise CheckError("\n".join(problems))


def check_generator(root: Path, vendored: Path) -> None:
    """Fail when the `generator:` header of `vendored` differs from a set `ocx-sdk.sdkgen` record."""
    record = properties((root / "gradle.properties").read_text(encoding="utf-8")).get("ocx-sdk.sdkgen", "")
    header, _ = provenance(vendored)
    if record and header.get("generator") != record:
        raise CheckError(f"{vendored.name}/PROVENANCE: generator: {header.get('generator')} differs from "
                         f"ocx-sdk.sdkgen={record}; vendor again with the recorded generator")


def check(root: Path = ROOT, env: dict[str, str] | None = None) -> int:
    """Check the vendored directories; return the number of corpus files."""
    env = dict(os.environ) if env is None else env
    check_self(root / RESOURCES / CONTRACT, HEADER)
    check_generator(root, root / RESOURCES / CONTRACT)
    for name in GUARDED:
        check_self(root / RESOURCES / name)
    files = check_self(root / RESOURCES / CORPUS, HEADER)
    check_generator(root, root / RESOURCES / CORPUS)
    ref, where = reference(root, env)
    compare(files, ref, where)
    return len(files)


def vendor(source: Path, commit: str, generator: str, root: Path = ROOT) -> int:
    """Replace the vendored corpus with the files of `source` and write its PROVENANCE; return the file count."""
    ref = {k: v for k, v in reference_from_dir(source).items() if k != "PROVENANCE"}
    dest = root / RESOURCES / CORPUS
    with tempfile.TemporaryDirectory() as tmp:
        staged = Path(tmp) / CORPUS
        for name, data in ref.items():
            (staged / name).parent.mkdir(parents=True, exist_ok=True)
            (staged / name).write_bytes(data)
        lines = [f"commit: {commit}", f"generator: {generator}", f"repo: {REPO}", f"source: {SOURCE}",
                 "format: <sha256>  <path relative to this directory>"]
        lines += [f"{sha256(ref[name])}  {name}" for name in sorted(ref)]
        (staged / "PROVENANCE").write_bytes(("\n".join(lines) + "\n").encode("utf-8"))
        shutil.rmtree(dest, ignore_errors=True)
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copytree(staged, dest)
    return len(ref)


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = parser.add_subparsers(dest="command")
    sub.add_parser("check")
    vend = sub.add_parser("vendor")
    vend.add_argument("source", type=Path)
    vend.add_argument("--commit", required=True)
    vend.add_argument("--generator", required=True)
    args = parser.parse_args(argv)
    try:
        if args.command == "vendor":
            print(f"corpus-check: vendored {vendor(args.source, args.commit, args.generator)} files from {args.source}")
            return 0
        count = check()
    except CheckError as error:
        print(f"corpus-check: {error}", file=sys.stderr)
        return 1
    print(f"corpus-check: {count} vendored files match")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
