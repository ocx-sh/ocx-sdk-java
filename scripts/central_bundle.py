#!/usr/bin/env python3
"""Pack and check a Maven Central bundle (contract C-506; delivered by pipeline P1).

Usage:
  central_bundle.py pack <repo> --version V [--out FILE]
  central_bundle.py check <repo-or-zip> --version V (--public-key FILE | --allow-unsigned) [--expect GROUP:ARTIFACT ...]

`check` reads a staging repository or a bundle zip and prints one `path: message` line per finding, sorted. It checks the
file set (C-508), the POM rule (C-509), the checksums (C-510), the signatures (C-511) and the cross-checks of POM and
module metadata (C-512). `pack` writes the reproducible bundle zip (C-513). Exit status: 0 clean, 1 findings, 2 usage.
A signature is verified with `gpg --verify` in a temporary home that is deleted afterwards. With `--allow-unsigned`
there is no key: a missing `.asc` passes and an `.asc` passes when gpg reads it as a signature (it reports the key as
unknown), so an `.asc` of broken armor is still a finding.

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
import contextlib
import hashlib
import json
import ntpath
import os
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path
from xml.etree import ElementTree as ET

DEFAULT_EXPECTED = ["sh.ocx:ocx-sdk", "sh.ocx:ocx-gradle-plugin", "sh.ocx:sh.ocx.gradle.plugin"]
METADATA = "maven-metadata.xml"
JAR_SUFFIXES = (".jar", "-sources.jar", "-javadoc.jar", ".module")
REQUIRED_CHECKSUMS = ("md5", "sha1")
OPTIONAL_CHECKSUMS = ("sha256", "sha512")
POM_NS = "{http://maven.apache.org/POM/4.0.0}"
GROUP_PATH = "sh/ocx/"
ZIP_STAMP = (2010, 1, 1, 0, 0, 0)
ZIP_MODE = 0o644
VERSION_RE = re.compile(r"[0-9][0-9A-Za-z.+_-]*")


def _rel(root: Path, path: Path) -> str:
    return path.relative_to(root).as_posix()


def _isfile(path: Path) -> bool:
    """True for a regular file; a symbolic link never counts, so nothing reads through one."""
    return path.is_file() and not path.is_symlink()


def _scan(root: Path) -> tuple[list[Path], list[Path], list[Path]]:
    """Return the sorted regular files, directories and symbolic links under `root`; a link is never followed."""
    files, dirs, links = [], [], []
    for here, names, leaves in os.walk(root):
        for name in names:
            path = Path(here, name)
            (links if path.is_symlink() else dirs).append(path)
        for name in leaves:
            path = Path(here, name)
            (links if path.is_symlink() else files).append(path)
    return sorted(files), sorted(dirs), sorted(links)


def _of_version(name: str, artifact: str, version: str) -> bool:
    """True when a file name is `<artifact>-<version>` followed by `.` or `-<classifier>`, so 1.2.30 is not 1.2.3."""
    prefix = f"{artifact}-{version}"
    return name.startswith((prefix + ".", prefix + "-"))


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
    for directory in sorted({p.parent for p in _scan(root)[0] if not _is_metadata(p)}):
        parts = directory.relative_to(root).parts
        if len(parts) >= 3:
            found.append((".".join(parts[:-2]), parts[-2], directory))
    return found


def check_file_set(root: Path, version: str, expected: list[str]) -> list[str]:
    """Return the findings of the file-set rule (C-508).

    A symbolic link, a directory or file outside `sh/ocx/`, a file directly under `sh/ocx/` and a file of another
    version or artifact are findings, as are `maven-metadata.xml*` files, a SNAPSHOT or other version directory and a
    missing required file or expected coordinate.
    """
    files, dirs, links = _scan(root)
    findings = [f"{_rel(root, p)}: symbolic link" for p in links]
    findings += [f"{_rel(root, p)}: {METADATA} is not part of a bundle" for p in files if _is_metadata(p)]
    for path in dirs:
        rel = _rel(root, path) + "/"
        if not rel.startswith(GROUP_PATH) and not GROUP_PATH.startswith(rel):
            findings.append(f"{rel[:-1]}: directory outside {GROUP_PATH}")
    for path in files:
        rel = _rel(root, path)
        if _is_metadata(path):
            continue
        if not rel.startswith(GROUP_PATH):
            findings.append(f"{rel}: outside {GROUP_PATH}")
        elif len(path.parent.relative_to(root).parts) < 3:
            findings.append(f"{rel}: not in a coordinate directory")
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
        for path in sorted(p for p in directory.iterdir() if _isfile(p)):
            if not _of_version(path.name, artifact, version) and not _is_metadata(path):
                findings.append(f"{_rel(root, path)}: file of another version or artifact")
        pom = directory / f"{prefix}.pom"
        if not _isfile(pom):
            findings.append(f"{_rel(root, pom)}: missing")
        elif _packaging(pom) != "pom":
            findings.extend(f"{_rel(root, directory / (prefix + s))}: missing" for s in JAR_SUFFIXES if not _isfile(directory / (prefix + s)))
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
    for path in (p for p in _scan(root)[0] if not _is_checksum(p)):
        data = path.read_bytes()
        for algorithm in REQUIRED_CHECKSUMS + OPTIONAL_CHECKSUMS:
            stored = path.with_name(f"{path.name}.{algorithm}")
            if not _isfile(stored):
                if algorithm in REQUIRED_CHECKSUMS and path.suffix != ".asc":
                    findings.append(f"{_rel(root, stored)}: missing {algorithm} checksum")
                continue
            words = stored.read_text(errors="replace").split()
            if not words or words[0].lower() != hashlib.new(algorithm, data).hexdigest():
                findings.append(f"{_rel(root, path)}: {algorithm} checksum does not match")
    return findings


def check_poms(root: Path, version: str) -> list[str]:
    """Return the findings of the POM rule (C-509) and the cross-checks (C-512).

    Every finding is `<pom path>: <scope>: <message>`. The scope (`project`, `license`, `developer`, `scm`) keeps a
    `url` of one scope from standing in for another. A directory with no POM is left to the file-set rule.
    """
    findings: list[str] = []
    for group, artifact, directory in iter_coordinates(root, version):
        pom = directory / f"{artifact}-{directory.name}.pom"
        if directory.name != version or not _isfile(pom):
            continue
        where = _rel(root, pom)
        try:
            project = ET.parse(pom).getroot()
        except ET.ParseError as error:
            findings.append(f"{where}: POM does not parse: {error}")
            continue
        findings.extend(f"{where}: {m}" for m in _pom_rule(project, group, artifact, version))
        findings.extend(f"{where}: {m}" for m in _cross_checks(project, group, artifact, version, directory))
    return findings


def _text(node: ET.Element | None, name: str) -> str:
    return (node.findtext(POM_NS + name) or "").strip() if node is not None else ""


def _pom_rule(project: ET.Element, group: str, artifact: str, version: str) -> list[str]:
    found = [f"project: missing {n}" for n in ("name", "description", "url") if not _text(project, n)]
    for tag, want in (("groupId", group), ("artifactId", artifact), ("version", version)):
        got = _text(project, tag)
        if got != want:
            found.append(f"project: {tag} {got or '(none)'} is not {want}")
    licenses = project.findall(f"{POM_NS}licenses/{POM_NS}license")
    if not licenses:
        found.append("license: missing licenses")
    for entry in licenses:
        found.extend(f"license: missing {n}" for n in ("name", "url") if not _text(entry, n))
    developers = project.findall(f"{POM_NS}developers/{POM_NS}developer")
    if not developers:
        found.append("developer: missing developers")
    found.extend("developer: missing id or name" for d in developers if not (_text(d, "id") or _text(d, "name")))
    scm = project.find(f"{POM_NS}scm")
    if scm is None:
        found.append("scm: missing scm")
    else:
        found.extend(f"scm: missing {n}" for n in ("connection", "developerConnection", "url") if not _text(scm, n))
    return found


def _pom_dependencies(project: ET.Element) -> set[str]:
    return {
        f"{_text(d, 'groupId')}:{_text(d, 'artifactId')}:{_text(d, 'version')}"
        for d in project.findall(f"{POM_NS}dependencies/{POM_NS}dependency")
    }


def _module_dependencies(module: Path) -> set[str]:
    found: set[str] = set()
    for variant in json.loads(module.read_text()).get("variants", []):
        if variant.get("name") in ("apiElements", "runtimeElements"):
            for d in variant.get("dependencies", []):
                spec = d.get("version") or {}
                found.add(f"{d.get('group')}:{d.get('module')}:{spec.get('requires') or spec.get('strictly') or spec.get('prefers') or ''}")
    return found


def _cross_checks(project: ET.Element, group: str, artifact: str, version: str, directory: Path) -> list[str]:
    found = []
    declared = _pom_dependencies(project)
    plugin, sdk = f"{group}:ocx-gradle-plugin:{version}", f"{group}:ocx-sdk:{version}"
    if _text(project, "packaging") == "pom":
        if declared != {plugin}:
            found.append(f"marker: dependencies must be exactly {plugin}, not {sorted(declared) or 'none'}")
        return found
    if artifact == "ocx-gradle-plugin" and sdk not in declared:
        found.append(f"plugin: missing dependency {sdk}")
    module = directory / f"{artifact}-{version}.module"
    if _isfile(module):
        try:
            listed = _module_dependencies(module)
        except (ValueError, AttributeError, TypeError) as error:
            return [*found, f"module: does not parse: {error}"]
        found.extend(f"module: dependency {d} is in the POM and not in the .module" for d in sorted(declared - listed))
        found.extend(f"module: dependency {d} is in the .module and not in the POM" for d in sorted(listed - declared))
    return found


class KeyFileError(Exception):
    """The public key file is unreadable or holds no key (usage error, exit 2)."""


def _gpg(home: Path, *args: str, stdin: bytes | None = None) -> subprocess.CompletedProcess:
    return subprocess.run(
        ["gpg", "--homedir", str(home), "--no-default-keyring", "--keyring", str(home / "pub.kbx"), "--no-tty", "--batch", *args],
        input=stdin,
        capture_output=True,
        check=False,
    )


def check_signatures(root: Path, public_key: Path | None) -> list[str]:
    """Return the findings of the signature rule (C-511); `None` skips the expectation of an `.asc`.

    With a key, every deployed file needs an `.asc` that verifies against it. Without one, an `.asc` passes when gpg
    reads it as a signature of an unknown key. Raises `KeyFileError` when the key file cannot be used.
    """
    key = None
    if public_key is not None:
        try:
            key = public_key.read_bytes()
        except OSError as error:
            raise KeyFileError(f"cannot read public key {public_key}: {error.strerror or error}") from error
    findings = []
    signatures = []
    for path in (p for p in _scan(root)[0] if not _is_checksum(p) and not _is_metadata(p)):
        if path.suffix == ".asc":
            signatures.append(path)
            if not _isfile(path.with_suffix("")):
                findings.append(f"{_rel(root, path)}: signature of a file that is not deployed")
        elif key is not None and not _isfile(path.with_name(path.name + ".asc")):
            findings.append(f"{_rel(root, path)}: no signature (.asc)")
    if not signatures or not shutil.which("gpg"):
        if signatures:
            raise KeyFileError("gpg is not installed")
        return findings
    home = Path(tempfile.mkdtemp(prefix="central-bundle-gpg-"))
    try:
        home.chmod(0o700)
        if key is not None:
            imported = _gpg(home, "--import", stdin=key)
            if imported.returncode != 0:
                raise KeyFileError(f"public key {public_key} holds no usable key")
        for signature in signatures:
            if not _isfile(signature.with_suffix("")):
                continue
            done = _gpg(home, "--status-fd", "1", "--verify", str(signature), str(signature.with_suffix("")))
            unknown_key = b"NO_PUBKEY" in done.stdout and b"NODATA" not in done.stdout
            if done.returncode != 0 and not (key is None and unknown_key):
                findings.append(f"{_rel(root, signature)}: signature does not verify")
    finally:
        with contextlib.suppress(OSError):  # a missing gpgconf must not skip the rmtree below
            subprocess.run(["gpgconf", "--homedir", str(home), "--kill", "all"], capture_output=True, check=False)
        shutil.rmtree(home, ignore_errors=True)
    return findings


def default_out(version: str) -> Path:
    return Path("build/central-bundle") / f"ocx-sdk-{version}-central-bundle.zip"


def pack(root: Path, version: str, out: Path) -> Path:
    """Write the reproducible bundle zip of one version (C-513) and return its path.

    Raises `ValueError` with one line per problem when the repository is missing or empty, lacks an expected
    coordinate, holds a symbolic link, another version, an unexpected coordinate, a file of another version or artifact
    or a file outside the coordinate directories under `sh/ocx/`; nothing is written then.
    """
    if not root.is_dir():
        raise ValueError(f"no such repository: {root}")
    scanned, _, links = _scan(root)
    files = [p for p in scanned if not _is_metadata(p)]
    if not files and not links:
        raise ValueError(f"empty repository: {root}")
    problems = [f"{_rel(root, p)}: symbolic link" for p in links]
    allowed, refused, present = {}, set(), set()
    for group, artifact, directory in iter_coordinates(root, version):
        if directory.name != version:
            problems.append(f"{_rel(root, directory)}: version {directory.name} is not {version}")
        elif f"{group}:{artifact}" not in DEFAULT_EXPECTED:
            problems.append(f"{_rel(root, directory)}: unexpected coordinate {group}:{artifact}")
        else:
            allowed[directory] = artifact
            present.add(f"{group}:{artifact}")
            continue
        refused.add(directory)
    problems += [f"{c}: expected coordinate with version {version} is missing" for c in DEFAULT_EXPECTED if c not in present]
    for path in files:
        name = _rel(root, path)
        if path.parent in refused:
            continue
        if path.parent not in allowed:
            problems.append(f"{name}: not in a coordinate directory of {version}")
        elif not name.startswith(GROUP_PATH):
            problems.append(f"{name}: outside {GROUP_PATH}")
        elif not _of_version(path.name, allowed[path.parent], version):
            problems.append(f"{name}: file of another version or artifact")
    if problems:
        raise ValueError("\n".join(sorted(problems)))
    out.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
        for path in sorted(files, key=lambda p: _rel(root, p)):
            info = zipfile.ZipInfo(_rel(root, path), date_time=ZIP_STAMP)
            info.compress_type = zipfile.ZIP_DEFLATED
            info.create_system = 3
            info.external_attr = ZIP_MODE << 16
            archive.writestr(info, path.read_bytes())
    return out


def check_zip_members(archive: zipfile.ZipFile) -> tuple[list[str], list[zipfile.ZipInfo]]:
    """Return the findings about member names and the members that are safe to extract.

    `extractall` repairs an absolute or `..` name without a word, so `check` would name a path the zip never held. A
    name that is absolute, holds `..`, `.`, an empty part, a backslash or a drive, or differs from its sanitized form is
    a finding and is not extracted; so is a symbolic link.
    """
    findings, safe = [], []
    for info in archive.infolist():
        name = info.filename
        bare = name.rstrip("/")
        clean = "/".join(part for part in bare.split("/") if part not in ("", ".", ".."))
        if not bare or "\\" in name or ntpath.splitdrive(name)[0] or bare != clean:
            findings.append(f"{name}: unsafe zip member name")
        elif stat.S_ISLNK(info.external_attr >> 16):
            findings.append(f"{name}: symbolic link")
        else:
            safe.append(info)
    return findings, safe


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


def run_check(root: Path, args: argparse.Namespace, extra: list[str] | None = None) -> list[str]:
    findings = check_file_set(root, args.version, args.expect or DEFAULT_EXPECTED) + check_checksums(root) + check_poms(root, args.version)
    return sorted(findings + check_signatures(root, args.public_key) + (extra or []))


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    if not VERSION_RE.fullmatch(args.version) or args.version.endswith("SNAPSHOT"):
        print(f"bad --version {args.version!r}: expected a release version such as 1.2.3", file=sys.stderr)
        return 2
    if args.command == "pack":
        try:
            out = pack(args.repo, args.version, args.out or default_out(args.version))
        except ValueError as error:
            print(error, file=sys.stderr)
            return 1
        print(out)
        return 0
    try:
        if args.target.is_file():
            with tempfile.TemporaryDirectory(prefix="central-bundle-") as tmp, zipfile.ZipFile(args.target) as archive:
                names, safe = check_zip_members(archive)
                archive.extractall(tmp, members=safe)
                findings = run_check(Path(tmp), args, names)
        elif args.target.is_dir():
            findings = run_check(args.target, args)
        else:
            print(f"no such repository or zip: {args.target}", file=sys.stderr)
            return 2
    except (KeyFileError, zipfile.BadZipFile) as error:
        print(str(error) or "not a zip file", file=sys.stderr)
        return 2
    for line in findings:
        print(line)
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
