#!/usr/bin/env python3
"""Check the committed Gradle wrapper against a table of known jar hashes (C-034).

Usage: python3 scripts/wrapper_check.py [--refresh VERSION]

Stands in for the `wrapper-validation` action, which the template-owned workflows cannot run.
The check passes when `gradle-wrapper.properties` has a `-bin` `distributionUrl` and a
`distributionSha256Sum`, and the sha256 of `gradle-wrapper.jar` equals the table entry for
that Gradle version. `--refresh VERSION` prints the table line from the Gradle version list.
"""
from __future__ import annotations

import hashlib
import json
import re
import sys
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
VERSIONS_URL = "https://services.gradle.org/versions/all"

# Known sha256 values of gradle-wrapper.jar, by Gradle version. Add a line with `--refresh`.
WRAPPER_JAR_SHA256 = {
    "9.9.4": "621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8",
}

URL_VERSION = re.compile(r"gradle-(\d[^/]*?)-(bin|all)\.zip$")


def read_props(path: Path) -> dict[str, str]:
    out = {}
    for line in path.read_text().splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            key, _, value = line.partition("=")
            out[key.strip()] = value.strip()
    return out


def check(root: Path, table: dict[str, str] = WRAPPER_JAR_SHA256) -> int:
    wrapper = root / "gradle" / "wrapper"
    props_path, jar_path = wrapper / "gradle-wrapper.properties", wrapper / "gradle-wrapper.jar"
    for path in (props_path, jar_path):
        if not path.is_file():
            return fail(f"missing {path}")
    props = read_props(props_path)
    if not props.get("distributionSha256Sum"):
        return fail(f"{props_path}: distributionSha256Sum is missing")
    url = props.get("distributionUrl", "").replace("\\", "")
    match = URL_VERSION.search(url)
    if not match or match.group(2) != "bin":
        return fail(f"{props_path}: distributionUrl must be a -bin distribution, got {url!r}")
    version = match.group(1)
    if version not in table:
        return fail(
            f"no known wrapper jar hash for Gradle {version}; run "
            f"`python3 scripts/wrapper_check.py --refresh {version}` and add the line to WRAPPER_JAR_SHA256"
        )
    actual = hashlib.sha256(jar_path.read_bytes()).hexdigest()
    if actual != table[version]:
        return fail(f"{jar_path}: sha256 {actual} differs from the expected {table[version]} for Gradle {version}")
    return 0


def fail(message: str) -> int:
    print(f"wrapper_check: {message}", file=sys.stderr)
    return 1


def refresh_line(version: str, versions: list[dict]) -> str:
    for entry in versions:
        if entry.get("version") == version and entry.get("wrapperChecksum"):
            return f'    "{version}": "{entry["wrapperChecksum"]}",'
    raise SystemExit(f"wrapper_check: no wrapperChecksum for Gradle {version} in {VERSIONS_URL}")


def main(argv: list[str]) -> int:
    if argv[:1] == ["--refresh"] and len(argv) == 2:
        with urllib.request.urlopen(VERSIONS_URL, timeout=30) as response:
            print(refresh_line(argv[1], json.load(response)))
        return 0
    if argv:
        return fail("usage: wrapper_check.py [--refresh VERSION]")
    return check(ROOT)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
