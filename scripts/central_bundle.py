#!/usr/bin/env python3
"""Pack and check a Maven Central bundle (contract C-506; delivered by pipeline P1).

Usage:
  central_bundle.py pack <repo> --version V [--out FILE]
  central_bundle.py check <repo-or-zip> --version V (--public-key FILE | --allow-unsigned) [--expect GROUP:ARTIFACT ...]

`check` reads a staging repository or a bundle zip and prints one `path: message` line per finding, sorted. It checks the
file set (C-508), the POM rule (C-509), the checksums (C-510), the signatures (C-511) and the cross-checks of POM and
module metadata (C-512). `pack` writes the reproducible bundle zip (C-513). Exit status: 0 clean, 1 findings, 2 usage.
The file-set and checksum rules are in place; the other rules and `pack` print `not implemented: P1` until their
step lands.

Sources read on 2026-12-18:
- https://central.sonatype.org/publish/requirements/ : a jar-packaged component needs the POM, the jar, `-sources.jar`
  and `-javadoc.jar`; a pom-packaged one needs the POM; `.md5` and `.sha1` are required for every deployed file;
  `.sha256` and `.sha512` are optional; `.asc` files need no checksums; a version cannot end in `-SNAPSHOT`. The page
  does not mention `maven-metadata.xml`.
- https://central.sonatype.org/publish/publish-portal-upload/ : the zip follows the Maven repository layout, may hold
  several components, and is at most 1 GB. Its example holds no `maven-metadata.xml` and the page gives no rule for it.
Decision: the Portal does not ask for `maven-metadata.xml`, so `check` reports every `maven-metadata.xml*` file as a
finding and `pack` leaves them out (C-513). The decision stands.
"""
from __future__ import annotations

import argparse
import hashlib
import sys
from pathlib import Path
from xml.etree import ElementTree as ET

NOT_IMPLEMENTED = "not implemented: P1"
DEFAULT_EXPECTED = ["sh.ocx:ocx-sdk", "sh.ocx:ocx-gradle-plugin", "sh.ocx:sh.ocx.gradle.plugin"]
METADATA = "maven-metadata.xml"
JAR_SUFFIXES = (".jar", "-sources.jar", "-javadoc.jar", ".module")
REQUIRED_CHECKSUMS = ("md5", "sha1")
OPTIONAL_CHECKSUMS = ("sha256", "sha512")
POM_NS = "{http://maven.apache.org/POM/4.0.0}"


def _rel(root: Path, path: Path) -> str:
    return path.relative_to(root).as_posix()


def _is_metadata(path: Path) -> bool:
    return path.name == METADATA or path.name.startswith(METADATA + ".")


def _is_checksum(path: Path) -> bool:
    return path.suffix.lstrip(".") in REQUIRED_CHECKSUMS + OPTIONAL_CHECKSUMS


def _packaging(pom: Path) -> str:
    try:
        return ET.parse(pom).getroot().findtext(f"{POM_NS}packaging", default="jar").strip() or "jar"
    except ET.ParseError:
        return "jar"


def iter_coordinates(root: Path, version: str) -> list[tuple[str, str, Path]]:
    """Return (group, artifact, version directory) for every coordinate directory of a repository.

    A coordinate directory is a directory with a file other than `maven-metadata.xml*`. Its name is the version, its
    parent the artifact and the path above that the group. Every version is listed, not only `version`.
    """
    found = []
    for directory in sorted({p.parent for p in root.rglob("*") if p.is_file() and not _is_metadata(p)}):
        parts = directory.relative_to(root).parts
        if len(parts) >= 3:
            found.append((".".join(parts[:-2]), parts[-2], directory))
    return found


def check_file_set(root: Path, version: str, expected: list[str]) -> list[str]:
    """Return the findings of the file-set rule (C-508)."""
    findings = [f"{_rel(root, p)}: {METADATA} is not part of a bundle" for p in sorted(root.rglob("*")) if p.is_file() and _is_metadata(p)]
    present = set()
    for group, artifact, directory in iter_coordinates(root, version):
        where = _rel(root, directory)
        if directory.name.endswith("SNAPSHOT"):
            findings.append(f"{where}: SNAPSHOT version")
            continue
        if directory.name != version:
            findings.append(f"{where}: version {directory.name} is not {version}")
            continue
        present.add(f"{group}:{artifact}")
        prefix = f"{artifact}-{version}"
        for path in sorted(p for p in directory.iterdir() if p.is_file()):
            if not path.name.startswith(prefix) and not _is_metadata(path):
                findings.append(f"{_rel(root, path)}: file of another version or artifact")
        pom = directory / f"{prefix}.pom"
        if not pom.is_file():
            findings.append(f"{_rel(root, pom)}: missing")
        elif _packaging(pom) != "pom":
            findings.extend(f"{_rel(root, directory / (prefix + s))}: missing" for s in JAR_SUFFIXES if not (directory / (prefix + s)).is_file())
    for coordinate in expected:
        if coordinate not in present:
            findings.append(f"{coordinate}: expected coordinate with version {version} is missing")
    return findings


def check_checksums(root: Path) -> list[str]:
    """Return the findings of the checksum rule (C-510).

    Every file that is not a checksum needs `.md5` and `.sha1`, except an `.asc` signature, which needs none. A stored
    digest of any algorithm, `.sha256` and `.sha512` included, must equal the digest of the file.
    """
    findings = []
    for path in sorted(p for p in root.rglob("*") if p.is_file() and not _is_checksum(p)):
        data = path.read_bytes()
        for algorithm in REQUIRED_CHECKSUMS + OPTIONAL_CHECKSUMS:
            stored = path.with_name(f"{path.name}.{algorithm}")
            if not stored.is_file():
                if algorithm in REQUIRED_CHECKSUMS and path.suffix != ".asc":
                    findings.append(f"{_rel(root, stored)}: missing {algorithm} checksum")
                continue
            words = stored.read_text(errors="replace").split()
            if not words or words[0].lower() != hashlib.new(algorithm, data).hexdigest():
                findings.append(f"{_rel(root, path)}: {algorithm} checksum does not match")
    return findings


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
    args = build_parser().parse_args(argv)
    if args.command != "check" or not args.target.is_dir():
        print(NOT_IMPLEMENTED, file=sys.stderr)
        return 1
    expected = args.expect or DEFAULT_EXPECTED
    findings = sorted(check_file_set(args.target, args.version, expected) + check_checksums(args.target))
    for line in findings:
        print(line)
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
