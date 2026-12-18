#!/usr/bin/env python3
"""Check the publication metadata of :ocx-sdk (C-168).

Usage: python3 scripts/publish_check.py

Publishes :ocx-sdk to a temporary Maven local repository (`-Dmaven.repo.local`, so `~/.m2` stays untouched),
then reads the POM and the Gradle module metadata under `sh/ocx/ocx-sdk/<version>/`. The check passes when the
POM lists only `org.jspecify:jspecify` in compile scope and the module metadata lists it in `apiElements`
and in no other variant.
"""
from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
JSPECIFY = "org.jspecify:jspecify"
POM_NS = "{http://maven.apache.org/POM/4.0.0}"


def fail(message: str) -> int:
    print(f"publish_check: {message}", file=sys.stderr)
    return 1


def pom_dependencies(path: Path) -> list[tuple[str, str]]:
    """(group:artifact, scope) of every POM dependency; an empty scope is Maven's default, compile."""
    deps = []
    for dep in ET.parse(path).getroot().iter(f"{POM_NS}dependency"):
        name = f"{dep.findtext(f'{POM_NS}groupId')}:{dep.findtext(f'{POM_NS}artifactId')}"
        deps.append((name, dep.findtext(f"{POM_NS}scope") or "compile"))
    return deps


def module_dependencies(path: Path) -> dict[str, set[str]]:
    variants = json.loads(path.read_text()).get("variants", [])
    return {v["name"]: {f"{d['group']}:{d['module']}" for d in v.get("dependencies", [])} for v in variants}


def check_version_dir(directory: Path) -> list[str]:
    pom, module = directory / f"ocx-sdk-{directory.name}.pom", directory / f"ocx-sdk-{directory.name}.module"
    problems = [f"missing {path}" for path in (pom, module) if not path.is_file()]
    if problems:
        return problems
    for name, scope in pom_dependencies(pom):
        if name != JSPECIFY:
            problems.append(f"{pom}: unexpected dependency {name} (scope {scope})")
        elif scope != "compile":
            problems.append(f"{pom}: {name} has scope {scope}, expected compile")
    if JSPECIFY not in {name for name, _ in pom_dependencies(pom)}:
        problems.append(f"{pom}: {JSPECIFY} is not listed")
    variants = module_dependencies(module)
    if JSPECIFY not in variants.get("apiElements", set()):
        problems.append(f"{module}: {JSPECIFY} is missing from apiElements")
    for variant, names in variants.items():
        for name in sorted(names - {JSPECIFY} if variant == "apiElements" else names):
            problems.append(f"{module}: {variant} lists the dependency {name}, expected only {JSPECIFY} in apiElements")
    return problems


def check(repo: Path) -> int:
    directories = sorted(p for p in (repo / "sh" / "ocx" / "ocx-sdk").glob("*") if p.is_dir())
    if not directories:
        return fail(f"nothing published for sh.ocx:ocx-sdk under {repo}")
    problems = [problem for directory in directories for problem in check_version_dir(directory)]
    for problem in problems:
        fail(problem)
    return 1 if problems else 0


def main(argv: list[str], root: Path = ROOT) -> int:
    if argv:
        return fail("usage: publish_check.py")
    with tempfile.TemporaryDirectory(prefix="ocx-publish-check-") as repo:
        cmd = [
            sys.executable, str(root / "scripts" / "gradle_run.py"), "--legs", "25",
            ":ocx-sdk:publishToMavenLocal", f"-Dmaven.repo.local={repo}",
        ]
        env = {"GRADLE_OPTS": "-Dorg.gradle.daemon.idletimeout=120000", **os.environ}
        code = subprocess.run(cmd, cwd=root, env=env).returncode
        if code != 0:
            return fail(f"publishToMavenLocal exited {code}")
        return check(Path(repo))


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
