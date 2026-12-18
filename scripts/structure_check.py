#!/usr/bin/env python3
"""Fail on a repository layout rule that only a file read can prove (C-011, C-015, C-018, C-021, C-033, C-516).

Usage: python3 scripts/structure_check.py [root]

Rules, one line per violation, exit 1 when any line prints:
  C-011  no `org.gradle.*` key outside the root gradle.properties, no allprojects/subprojects block
  C-015  exactly one file under build-logic, the modules or the root build files sets -Werror, and none uses -Xlint:all
  C-018  every junit-platform.properties key starts with junit.jupiter. or junit.platform.
  C-021  every build file of the root or of a module has a buildscript-gradle.lockfile beside it
  C-516  every version pin outside gradle.properties (PIN_SITES of version_gate.py) equals its `version=` and still exists
  C-033  no `python3` or `gradlew` literal in a task file, except the PYTHON variable that owns the interpreter
"""
from __future__ import annotations

import re
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from version_gate import check_sites  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
FIXTURES = "scripts/tests/fixtures/"
WERROR_SCOPE = ("build-logic/", "ocx-sdk/", "ocx-gradle-plugin/")
# The generated lock state and build output never set a flag; reading them would only add noise.
SKIPPED_SUFFIXES = (".lockfile", ".jar", ".class", ".keys")


def tracked(root: Path) -> list[str]:
    out = subprocess.run(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"],
        cwd=root, capture_output=True, text=True, check=True,
    ).stdout
    return [p for p in out.split("\0") if p and (root / p).is_file() and not p.startswith(FIXTURES)]


def lines(root: Path, path: str) -> list[tuple[int, str]]:
    text = (root / path).read_text(encoding="utf-8", errors="replace")
    return [(n, line) for n, line in enumerate(text.splitlines(), 1)]


def code(raw: str) -> str:
    return "" if raw.lstrip().startswith(("#", "//", "*", "/*")) else raw


def c011(root: Path, files: list[str]) -> list[str]:
    found = []
    for path in files:
        name = path.rsplit("/", 1)[-1]
        for n, raw in lines(root, path):
            if name == "gradle.properties" and "/" in path and re.match(r"\s*org\.gradle\.", raw):
                found.append(f"C-011 {path}:{n}: an org.gradle.* key belongs in the root gradle.properties")
            if name.endswith(".kts") and re.search(r"\b(allprojects|subprojects)\s*\{", code(raw)):
                found.append(f"C-011 {path}:{n}: no allprojects or subprojects block; apply a convention plugin")
    return found


def c015(root: Path, files: list[str]) -> list[str]:
    scope = [p for p in files if not p.endswith(SKIPPED_SUFFIXES) and "/build/" not in p
             and (p.startswith(WERROR_SCOPE) or ("/" not in p and p.endswith(".kts")))]
    setters = [p for p in scope if any("-Werror" in code(raw) for _, raw in lines(root, p))]
    found = [] if len(setters) == 1 else [f"C-015 -Werror is set in {len(setters)} files, expected one: {', '.join(setters) or 'none'}"]
    for path in scope:
        found += [f"C-015 {path}:{n}: -Xlint:all is forbidden; list the keys" for n, raw in lines(root, path) if "-Xlint:all" in code(raw)]
    return found


def c018(root: Path, files: list[str]) -> list[str]:
    found = []
    for path in files:
        if path.rsplit("/", 1)[-1] != "junit-platform.properties":
            continue
        for n, raw in lines(root, path):
            key = re.split(r"[=:\s]", raw.strip(), maxsplit=1)[0]
            if key and not key.startswith(("#", "!", "junit.jupiter.", "junit.platform.")):
                found.append(f"C-018 {path}:{n}: key {key!r} does not start with junit.jupiter. or junit.platform.")
    return found


def c021(root: Path, files: list[str]) -> list[str]:
    known = set(files)
    found = []
    for path in files:
        if re.fullmatch(r"([^/]+/)?build\.gradle\.kts", path):
            lock = path[: -len("build.gradle.kts")] + "buildscript-gradle.lockfile"
            if lock not in known:
                found.append(f"C-021 {path}: no {lock}; lock the buildscript classpath and run task gradle:lock")
    return found


def c033(root: Path, files: list[str]) -> list[str]:
    found = []
    for path in files:
        if not (path == "taskfile.yml" or (path.startswith("taskfiles/") and path.endswith(".yml"))):
            continue
        for n, raw in lines(root, path):
            if re.search(r"\bpython3\b|\bgradlew\b", code(raw)) and not (path == "taskfile.yml" and raw.strip().startswith("PYTHON:")):
                found.append(f"C-033 {path}:{n}: use {{{{.PYTHON}}}} and scripts/gradle_run.py, not a literal interpreter or wrapper")
    return found


def c516(root: Path, files: list[str]) -> list[str]:
    return [f"C-516 {line}" for line in check_sites(root)]


def check(root: Path = ROOT) -> list[str]:
    files = tracked(root)
    return [*c011(root, files), *c015(root, files), *c018(root, files), *c021(root, files), *c033(root, files), *c516(root, files)]


def main() -> int:
    problems = check(Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT)
    print("\n".join(problems) if problems else "structure_check: ok")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
