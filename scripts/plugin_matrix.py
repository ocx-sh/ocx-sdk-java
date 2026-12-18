#!/usr/bin/env python3
"""The Gradle matrix of the plugin tests: check it, print its rows, fetch its distributions, refresh it.

Usage:
  plugin_matrix.py check
  plugin_matrix.py rows  --os linux|macos|windows --tier basic|deep
  plugin_matrix.py fetch --os linux|macos|windows --tier basic|deep [--dest DIR]
  plugin_matrix.py refresh

`ocx-gradle-plugin/gradle-matrix.json` pins the floor, the current Gradle and the newest patch of every line between,
each with the sha256 of its distribution zip and the highest JDK it runs on, and lists the rows of each OS and tier.
A row is `<gradle> <jdk>` with the optional markers `+11` (the run also resolves Temurin 11) and `tags=<tag>` (only
the JUnit tests of that tag run). `check` reads no network. `fetch` downloads the zips the rows name into
`build/gradle-dists`, verifies each sha256 and writes a zip through a temporary file and an atomic move, so two runs
that fetch the same version never see half a file. `refresh` is the one command that needs the network: it reads the
version service of Gradle and the compatibility page of each line, keeps no pre-release (GRADLE-DEP-18) and rewrites the file.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
import urllib.error
import urllib.request
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MATRIX = ROOT / "ocx-gradle-plugin" / "gradle-matrix.json"
WRAPPER = ROOT / "gradle" / "wrapper" / "gradle-wrapper.properties"
DISTS = ROOT / "build" / "gradle-dists"
OSES = ("linux", "macos", "windows")
TIERS = ("basic", "deep")
VERSIONS_URL = "https://services.gradle.org/versions/all"
COMPAT_URL = "https://docs.gradle.org/{version}/userguide/compatibility.html"
DIST_URL = "https://services.gradle.org/distributions/gradle-{version}-bin.zip"
FLOOR_LINE = "8.14"
VERSION = re.compile(r"^\d+\.\d+(\.\d+)?$")
SHA256 = re.compile(r"^[0-9a-f]{64}$")
JDK = re.compile(r"^(\d+|corretto-\d+)$")
RUNS_ON = re.compile(r"JVM version between (\d+) and (\d+) is required to execute Gradle")


class MatrixError(Exception):
    """A fatal problem, reported as one line on stderr with exit status 1."""


@dataclass(frozen=True)
class Row:
    gradle: str
    jdk: str
    with_11: bool = False
    tag: str | None = None

    def __str__(self) -> str:
        parts = [self.gradle, self.jdk]
        if self.with_11:
            parts.append("+11")
        if self.tag:
            parts.append(f"tags={self.tag}")
        return " ".join(parts)

    @property
    def jdk_feature(self) -> int:
        return int(self.jdk.rsplit("-", 1)[-1])


def parse_row(text: str) -> Row:
    """Parse `<gradle> <jdk> [+11] [tags=<tag>]`; any other shape is an error naming the row."""
    parts = text.split()
    if len(parts) < 2 or not VERSION.match(parts[0]) or not JDK.match(parts[1]):
        raise MatrixError(f"row {text!r} is not '<gradle> <jdk> [+11] [tags=<tag>]'")
    with_11, tag = False, None
    for marker in parts[2:]:
        if marker == "+11" and not with_11:
            with_11 = True
        elif marker.startswith("tags=") and len(marker) > 5 and tag is None:
            tag = marker[5:]
        else:
            raise MatrixError(f"row {text!r} has the unknown marker {marker!r}")
    return Row(parts[0], parts[1], with_11, tag)


def load(path: Path = MATRIX) -> dict:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as err:
        raise MatrixError(f"cannot read {path}: {err}")


def wrapper_version(text: str) -> str | None:
    match = re.search(r"gradle-(\d+\.\d+(?:\.\d+)?)-bin\.zip", text)
    return match.group(1) if match else None


def version_key(version: str) -> tuple[int, ...]:
    return tuple(int(p) for p in version.split("."))


def line_of(version: str) -> str:
    return ".".join(version.split(".")[:2])


def check(matrix: dict, wrapper_text: str) -> list[str]:
    """Return the problems of a matrix, one line each; an empty list means it is sound. Reads no network."""
    problems: list[str] = []
    lines = matrix.get("lines")
    floor, current = matrix.get("floor"), matrix.get("current")
    if not isinstance(lines, list) or not lines:
        return ["the matrix has no 'lines'"]
    by_version: dict[str, dict] = {}
    for entry in lines:
        version = entry.get("version", "")
        if not VERSION.match(version):
            problems.append(f"line {version!r} is not a version")
            continue
        if version in by_version:
            problems.append(f"gradle {version} is listed twice")
        by_version[version] = entry
        if not SHA256.match(str(entry.get("sha256", ""))):
            problems.append(f"gradle {version} has no sha256 of 64 lowercase hex digits")
        if not isinstance(entry.get("maxJdk"), int) or entry["maxJdk"] < 8:
            problems.append(f"gradle {version} has no highest JDK")
    if floor not in by_version:
        problems.append(f"the floor {floor!r} is not one of the lines")
    if current not in by_version:
        problems.append(f"the current {current!r} is not one of the lines")
    for version in by_version:
        if version.startswith("8.") and floor in by_version and version_key(version) > version_key(floor):
            problems.append(f"the 8.x line {version} is above the floor {floor}")
    pinned = wrapper_version(wrapper_text)
    if pinned is None:
        problems.append("the wrapper properties name no gradle distribution")
    elif pinned != current:
        problems.append(f"the current {current} is not the wrapper's {pinned}")
    if current in by_version:
        minors = sorted(version_key(v)[1] for v in by_version if v.startswith("9."))
        wanted = list(range(0, version_key(current)[1] + 1))
        if minors != wanted:
            missing = sorted(set(wanted) - set(minors))
            problems.append(f"the 9.x minors are {minors}, expected 0 to {wanted[-1]}; missing {missing}")
    rows = matrix.get("rows", {})
    for os_name in OSES:
        for tier in TIERS:
            texts = rows.get(os_name, {}).get(tier)
            if not isinstance(texts, list):
                problems.append(f"the matrix has no rows for {os_name} {tier}")
                continue
            for text in texts:
                try:
                    row = parse_row(text)
                except MatrixError as err:
                    problems.append(str(err))
                    continue
                entry = by_version.get(row.gradle)
                if entry is None:
                    problems.append(f"row {text!r} ({os_name} {tier}) names gradle {row.gradle}, which is not a line")
                elif isinstance(entry.get("maxJdk"), int) and row.jdk_feature > entry["maxJdk"]:
                    problems.append(
                        f"row {text!r} ({os_name} {tier}) pairs gradle {row.gradle} with JDK {row.jdk_feature}, "
                        f"above its highest JDK {entry['maxJdk']}"
                    )
    deep = [parse_row(t) for t in rows.get("linux", {}).get("deep", []) if _parses(t)]
    for version in by_version:
        if not any(r.gradle == version for r in deep):
            problems.append(f"gradle {version} has no row in the linux deep tier")
    basic = [parse_row(t) for t in rows.get("linux", {}).get("basic", []) if _parses(t)]
    for needed, label in ((floor, "the floor"), (current, "the current")):
        if needed and not any(r.gradle == needed and r.tag is None for r in basic):
            problems.append(f"the linux basic rows have no whole-suite row for {label} {needed}")
    return problems


def _parses(text: str) -> bool:
    try:
        parse_row(text)
        return True
    except MatrixError:
        return False


def rows_for(matrix: dict, os_name: str, tier: str) -> list[str]:
    if os_name not in OSES:
        raise MatrixError(f"unknown os {os_name!r}; expected one of {', '.join(OSES)}")
    if tier not in TIERS:
        raise MatrixError(f"unknown tier {tier!r}; expected one of {', '.join(TIERS)}")
    texts = matrix.get("rows", {}).get(os_name, {}).get(tier)
    if texts is None:
        raise MatrixError(f"the matrix has no rows for {os_name} {tier}")
    return [str(parse_row(t)) for t in texts]


def build_rows(floor: str, middle: list[str], current: str) -> dict:
    """The rows of design section 11, per OS and tier."""
    cache = "configuration-cache"
    linux_deep = [f"{floor} 17", f"{floor} 21", *[f"{v} 17" for v in middle]]
    linux_deep += [f"{current} 17", f"{current} 21", f"{current} 25", f"{current} 26", f"{current} corretto-21"]
    linux_deep.append(f"{floor} 17 +11 tags=floor")
    return {
        "linux": {
            "basic": [f"{floor} 17", f"{current} 17", f"{floor} 21 tags={cache}", f"{current} 21 tags={cache}"],
            "deep": linux_deep,
        },
        "macos": {"basic": [], "deep": [f"{floor} 17", f"{current} 21"]},
        "windows": {"basic": [], "deep": [f"{floor} 17", f"{current} 21", f"{floor} 21 tags={cache}"]},
    }


# ---- fetch ---------------------------------------------------------------------------------------------------

Opener = Callable[[str], "object"]
NETWORK_TIMEOUT = 60


def urlopen_bounded(url: str) -> "object":
    """`urlopen` with a socket timeout, so a stalled connection ends in an error and not in a hang."""
    return urllib.request.urlopen(url, timeout=NETWORK_TIMEOUT)


def dist_name(version: str) -> str:
    return f"gradle-{version}-bin.zip"


def sha256_of(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for block in iter(lambda: handle.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def fetch_versions(matrix: dict, versions: list[str], dest: Path, opener: Opener = urlopen_bounded) -> list[Path]:
    """Make sure each version's zip is in `dest` with the pinned sha256; return the paths."""
    by_version = {entry["version"]: entry for entry in matrix["lines"]}
    dest.mkdir(parents=True, exist_ok=True)
    paths = []
    for version in dict.fromkeys(versions):
        entry = by_version.get(version)
        if entry is None:
            raise MatrixError(f"gradle {version} is not in the matrix")
        target = dest / dist_name(version)
        if target.is_file() and sha256_of(target) == entry["sha256"]:
            print(f"have gradle {version}")
        else:
            _download(entry.get("url") or DIST_URL.format(version=version), entry["sha256"], version, target, opener)
            print(f"fetched gradle {version}")
        paths.append(target)
    return paths


def verify_dists(matrix: dict, versions: list[str], dest: Path) -> list[Path]:
    """The zips of `versions` that are already in `dest`; each must exist and match its pinned sha256. Downloads nothing."""
    by_version = {entry["version"]: entry for entry in matrix["lines"]}
    paths = []
    for version in dict.fromkeys(versions):
        entry = by_version.get(version)
        if entry is None:
            raise MatrixError(f"gradle {version} is not in the matrix")
        target = dest / dist_name(version)
        if not target.is_file():
            raise MatrixError(f"{target} is missing; run without --no-fetch to download gradle {version}")
        actual = sha256_of(target)
        if actual != entry["sha256"]:
            raise MatrixError(f"sha256 of {target} is {actual}, expected {entry['sha256']}")
        paths.append(target)
    return paths


def _download(url: str, expected: str, version: str, target: Path, opener: Opener) -> None:
    temp = target.with_name(f".{target.name}.{os.getpid()}.part")
    digest = hashlib.sha256()
    try:
        with opener(url) as response, temp.open("wb") as out:  # type: ignore[attr-defined]
            for block in iter(lambda: response.read(1 << 20), b""):
                digest.update(block)
                out.write(block)
        if digest.hexdigest() != expected:
            raise MatrixError(f"sha256 of gradle {version} is {digest.hexdigest()}, expected {expected}; nothing was kept")
        os.replace(temp, target)
    except OSError as err:
        if isinstance(err, urllib.error.HTTPError):
            err.close()
        raise MatrixError(f"cannot download gradle {version} from {url}: {err}")
    finally:
        temp.unlink(missing_ok=True)


# ---- refresh -------------------------------------------------------------------------------------------------


def final_releases(versions: list[dict]) -> dict[str, dict]:
    """The released, final, non-broken entries of the version service by version; no snapshot, nightly, rc or milestone."""
    kept = {}
    for entry in versions:
        version = entry.get("version", "")
        if not VERSION.match(version) or entry.get("snapshot") or entry.get("nightly") or entry.get("broken"):
            continue
        if entry.get("rcFor") or entry.get("milestoneFor") or entry.get("activeRc"):
            continue
        kept[version] = entry
    return kept


def newest_patch(releases: dict[str, dict], line: str) -> str:
    candidates = [v for v in releases if line_of(v) == line and v.count(".") == 2]
    if not candidates:
        raise MatrixError(f"the version service lists no release of the {line} line")
    return max(candidates, key=version_key)


def highest_jdk(page: str, version: str) -> int:
    match = RUNS_ON.search(page)
    if match is None:
        raise MatrixError(f"the compatibility page of gradle {version} names no JVM range")
    return int(match.group(2))


def read_text(url: str, opener: Opener) -> str:
    try:
        with opener(url) as response:  # type: ignore[attr-defined]
            return response.read().decode("utf-8")
    except OSError as err:
        if isinstance(err, urllib.error.HTTPError):
            err.close()
        raise MatrixError(f"cannot read {url}: {err}")


def refresh(
    matrix_path: Path = MATRIX,
    wrapper_path: Path = WRAPPER,
    versions_url: str = VERSIONS_URL,
    compat_url: str = COMPAT_URL,
    opener: Opener = urlopen_bounded,
) -> dict:
    """Rewrite the matrix from the version service and the compatibility pages. The current is the wrapper's version."""
    current = wrapper_version(wrapper_path.read_text(encoding="utf-8"))
    if current is None:
        raise MatrixError(f"{wrapper_path} names no gradle distribution")
    releases = final_releases(json.loads(read_text(versions_url, opener)))
    if current not in releases:
        raise MatrixError(f"the wrapper's gradle {current} is not a final release of the version service")
    floor_line = line_of(load(matrix_path)["floor"]) if matrix_path.is_file() else FLOOR_LINE
    floor = newest_patch(releases, floor_line)
    current_minor = version_key(current)[1]
    middle = [newest_patch(releases, f"9.{minor}") for minor in range(0, current_minor)]
    lines = []
    for version in [floor, *middle, current]:
        entry = releases[version]
        lines.append(
            {
                "version": version,
                "maxJdk": highest_jdk(read_text(compat_url.format(version=version), opener), version),
                "sha256": entry["checksum"],
                "url": entry["downloadUrl"],
            }
        )
    matrix = {"schema": 1, "floor": floor, "current": current, "lines": lines, "rows": build_rows(floor, middle, current)}
    matrix_path.write_text(json.dumps(matrix, indent=2) + "\n", encoding="utf-8")
    return matrix


# ---- command line --------------------------------------------------------------------------------------------


def main(argv: list[str], matrix_path: Path = MATRIX, wrapper_path: Path = WRAPPER, dists: Path = DISTS) -> int:
    parser = argparse.ArgumentParser(prog="plugin_matrix.py")
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("check")
    sub.add_parser("refresh")
    for name in ("rows", "fetch"):
        p = sub.add_parser(name)
        p.add_argument("--os", dest="os_name", required=True)
        p.add_argument("--tier", required=True)
        if name == "fetch":
            p.add_argument("--dest", type=Path, default=dists)
    args = parser.parse_args(argv)
    try:
        if args.command == "refresh":
            matrix = refresh(matrix_path, wrapper_path)
            print(f"refreshed {matrix_path.name}: floor {matrix['floor']}, current {matrix['current']}, {len(matrix['lines'])} lines")
            return 0
        matrix = load(matrix_path)
        if args.command == "check":
            problems = check(matrix, wrapper_path.read_text(encoding="utf-8"))
            for problem in problems:
                print(f"plugin_matrix: {problem}", file=sys.stderr)
            if not problems:
                print("plugin matrix OK")
            return 1 if problems else 0
        rows = rows_for(matrix, args.os_name, args.tier)
        if args.command == "rows":
            for row in rows:
                print(row)
            return 0
        fetch_versions(matrix, [parse_row(r).gradle for r in rows], args.dest)
        return 0
    except MatrixError as err:
        print(f"plugin_matrix: {err}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
