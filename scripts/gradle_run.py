#!/usr/bin/env python3
"""Start Gradle with the JDKs of the `test` group of ocx.toml, handed over by `ocx`.

Usage: python3 scripts/gradle_run.py [--legs 25|all|11|KEY,KEY,...] <gradle args>

`all` is the five test legs; `temurin-11` joins only when named, as `--legs 25,11` or `--legs temurin-11`.

Finding (experiment of step CW.4, `ocx` 0.6.8 on PATH, linux/amd64):

* `ocx --format json env -g test` does NOT work for this group. The five Temurin packages
  share one repository, so composing them fails with exit 65, detail `dependency_conflict`
  ("conflicting versions for ocx.sh/adoptium/temurin: ...17.0.21, ...21.0.13, ...25.0.5,
  ...26.0.2"). `ocx exec -g test -- which ocx java` fails the same way, so no `ocx` or
  `java` "wins" in the composed group: there is no composed result to depend on.
* `ocx --format json package env <ref>` works per package. It installs a missing package
  (only that one), and its `items` hold one `JAVA_HOME` row (kind `constant`) and one
  `PATH` row for exactly that JDK. This is the mechanism: one call per requested leg, the
  home read from the `JAVA_HOME` row, no store path computed here (SDK-WRAP-01).
* `ocx package exec <ref> -- java -version` per package printed the expected feature number
  and vendor: Temurin 17, 21, 25, 26 and Corretto 21 (`Corretto-21.0.13...`).
* A package with no build for the host platform exits 79 with detail `package_not_found`.
  That is the only case printed as SKIPPED; any other failure (a mistyped or unpublished pin
  also exits 79, with detail `not_in_index`), or a report without a `JAVA_HOME` row, is
  fatal and names the ocx.toml key.
* Known gap: the JDK is resolved through the index by tag, not by the digest `ocx.lock` pins,
  so the lock does not control the JDK Gradle runs on. `ocx package env` takes no lock
  entry, and `ocx env -g test` composes the whole group, which conflicts. Reading the digest
  out of `ocx.lock` here would be OCX logic (SDK-WRAP-01). Missing in `ocx`: resolving one
  binding of a group from the lock (an `ocx env` or `ocx exec` selector by binding name).

Because only the requested legs are resolved, `--legs 25` pulls Temurin 25 and nothing else:
verified with a fresh OCX_HOME (one package directory afterwards).
Temurin 25 is always resolved: it is the JDK Gradle itself runs on (`JAVA_HOME`).
"""
from __future__ import annotations

import json
import os
import re
import subprocess
import sys
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
HOST_JDK = "temurin-25"
# Pulled only when asked for by name (`--legs 11`): it runs the Gradle floor's second JDK and is no test leg of the library.
OPT_IN_LEGS = frozenset({"temurin-11"})
JDK_KEY = re.compile(r"^(temurin|corretto)-\d+$")


class RunError(Exception):
    """A fatal problem, reported as one line on stderr with exit status 1."""


def run_ocx(args: list[str]) -> tuple[int, str]:
    proc = subprocess.run([os.environ.get("OCX", "ocx"), *args], capture_output=True, text=True)
    return proc.returncode, proc.stdout


def jdk_refs(root: Path) -> dict[str, str]:
    tools = tomllib.loads((root / "ocx.toml").read_text(encoding="utf-8"))["group"]["test"]["tools"]
    return {k: v for k, v in tools.items() if JDK_KEY.match(k)}


def select_legs(spec: str, refs: dict[str, str]) -> list[str]:
    if spec == "all":
        return [key for key in refs if key not in OPT_IN_LEGS]
    legs = [s if s in refs else f"temurin-{s}" for s in (p.strip() for p in spec.split(",")) if s]
    for leg in legs:
        if leg not in refs:
            raise RunError(f"unknown leg {leg!r}: ocx.toml [group.test.tools] has {', '.join(refs)}")
    return legs


def java_home(key: str, ref: str, ocx) -> str | None:
    """JAVA_HOME of one package, or None when it has no build for this platform."""
    code, out = ocx(["--format", "json", "package", "env", ref])
    try:
        report = json.loads(out)
    except ValueError:
        raise RunError(f"{key}: `ocx package env {ref}` printed no JSON report (exit {code})")
    if (report.get("error") or {}).get("detail") == "package_not_found":
        return None
    if code != 0 or "error" in report:
        raise RunError(f"{key}: `ocx package env {ref}` failed: {(report.get('error') or {}).get('message', code)}")
    for row in report.get("items", []):
        if row.get("key") == "JAVA_HOME":
            return row["value"]
    raise RunError(f"{key}: the report of {ref} has no JAVA_HOME row")


def main(argv: list[str], root: Path = ROOT, ocx=run_ocx) -> int:
    legs_spec, gradle_args = "25", list(argv)
    # Leading --legs may repeat (the task prepends its default); the last one wins.
    while True:
        if gradle_args[:1] == ["--legs"] and len(gradle_args) > 1:
            legs_spec, gradle_args = gradle_args[1], gradle_args[2:]
        elif gradle_args and gradle_args[0].startswith("--legs="):
            legs_spec, gradle_args = gradle_args[0].split("=", 1)[1], gradle_args[1:]
        else:
            break
    try:
        refs = jdk_refs(root)
        legs = select_legs(legs_spec, refs)
        env = dict(os.environ)
        for key in dict.fromkeys([HOST_JDK, *legs]):
            home = java_home(key, refs[key], ocx) if key in refs else None
            if home is None:
                if key == HOST_JDK:
                    raise RunError(f"{key}: no build for this platform, Gradle cannot start")
                print(f"SKIPPED leg {key}: {refs[key]} has no build for this platform", file=sys.stderr)
                continue
            if key == HOST_JDK:
                env["JAVA_HOME"] = home
            if key in legs:
                env["JDK_" + key.upper().replace("-", "_")] = home
    except (RunError, KeyError) as err:
        print(f"gradle_run: {err}", file=sys.stderr)
        return 1
    wrapper = "gradlew.bat" if os.name == "nt" else "gradlew"
    return subprocess.run([str(root / wrapper), *gradle_args], cwd=root, env=env).returncode


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
