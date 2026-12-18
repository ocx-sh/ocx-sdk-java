#!/usr/bin/env python3
"""The API data of the docs site: generate it, check it is fresh, and test the doclet against its fixture.

Usage: python3 scripts/api_data.py generate | check | fixture

`generate` runs `:ocx-sdk:apiData` and `:ocx-gradle-plugin:apiData` through `gradle_run.py` and replaces `site/api-data/`
with the two module directories. `check` does the same into a temporary directory and fails on any difference, naming the
first files and the command that fixes them. `fixture` compiles the doclet and runs `javadoc` over `tools/apidoc/fixture`
with the Temurin 25 of `ocx.toml`: the output must equal the golden files byte for byte, a second run must equal the
first, and each source under `fixture/fail/` must end the run with its one error line.
"""
from __future__ import annotations

import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import gradle_run  # noqa: E402
from sdkgen_check import diff_trees  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "site" / "api-data"
FIXTURE = ROOT / "tools" / "apidoc" / "fixture"
FIX = "ocx exec -- task api:generate"
# Module directory of the data -> Gradle project directory that writes it.
MODULES = {"library": "ocx-sdk", "plugin": "ocx-gradle-plugin"}
LISTED = 5

# A failing source under fixture/fail/<case>/ and the line the run must print: the file and the line come first.
FAILURES = {
    "inherit-doc": r"Bad\.java:\d+: \{@inheritDoc\} is not supported",
    "snippet": r"Bad\.java:\d+: \{@snippet\} is not supported",
    "value": r"Bad\.java:\d+: \{@value\} is not supported",
    "duplicate-id": r"Bad\.java:\d+: member id \"size\" is used twice in fx\.Bad",
    "annotation": r"Bad\.java:\d+: an annotation type has no page shape: fx\.Bad",
}


class DataError(Exception):
    pass


def replace_dir(src: Path, dst: Path) -> None:
    """Make `dst` a copy of `src`, dropping whatever `dst` held before."""
    shutil.rmtree(dst, ignore_errors=True)
    shutil.copytree(src, dst)


def message(problems: list[str], where: str) -> str:
    """The failure text of a differing tree: the first files, how many more, and the command that fixes it."""
    shown = [f"  {kind}: {where}/{path}" for kind, _, path in (p.partition(": ") for p in problems[:LISTED])]
    more = [f"  and {len(problems) - LISTED} more"] if len(problems) > LISTED else []
    return "\n".join([f"api-data: {len(problems)} file(s) differ from the sources", *shown, *more, f"api-data: run `{FIX}` and commit the result"])


def build(out: Path, root: Path = ROOT) -> None:
    """Run both `apiData` tasks and collect their module directories under `out`."""
    tasks = [f":{project}:apiData" for project in MODULES.values()]
    if gradle_run.main(tasks, root) != 0:
        raise DataError("Gradle failed: " + " ".join(tasks))
    for module, project in MODULES.items():
        produced = root / project / "build" / "apidoc" / module
        if not (produced / "index.json").is_file():
            raise DataError(f"{produced} holds no index.json")
        replace_dir(produced, out / module)


def generate() -> int:
    with tempfile.TemporaryDirectory() as tmp:
        build(Path(tmp))
        replace_dir(Path(tmp), DATA)
    return 0


def check() -> int:
    with tempfile.TemporaryDirectory() as tmp:
        build(Path(tmp))
        problems = diff_trees(Path(tmp), DATA)
    if problems:
        print(message(problems, DATA.relative_to(ROOT).as_posix()), file=sys.stderr)
    return 1 if problems else 0


def jdk_bin() -> Path:
    refs = gradle_run.jdk_refs(ROOT)
    home = gradle_run.java_home("temurin-25", refs["temurin-25"], gradle_run.run_ocx)
    if home is None:
        raise DataError("temurin-25 has no build for this platform")
    return Path(home) / "bin"


def tool(bin_dir: Path, name: str) -> str:
    return str(bin_dir / (name + (".exe" if os.name == "nt" else "")))


def javadoc(bin_dir: Path, classes: Path, source: Path, package: str, out: Path) -> subprocess.CompletedProcess:
    cmd = [tool(bin_dir, "javadoc"), "-quiet", "-doclet", "apidoc.ApiDoclet", "-docletpath", str(classes), "-d", str(out),
           "--module-label", "fixture", "--ref-prefix", "sh.ocx.", "-sourcepath", str(source), package]
    return subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8")


def fixture() -> int:
    bin_dir = jdk_bin()
    problems: list[str] = []
    with tempfile.TemporaryDirectory() as tmp:
        work = Path(tmp)
        classes = work / "classes"
        sources = sorted(str(p) for p in (ROOT / "tools" / "apidoc").glob("*.java"))
        done = subprocess.run([tool(bin_dir, "javac"), "--release", "25", "-d", str(classes), *sources], capture_output=True, text=True)
        if done.returncode:
            raise DataError("the doclet does not compile:\n" + done.stderr)
        first, second = work / "first", work / "second"
        for out in (first, second):
            done = javadoc(bin_dir, classes, FIXTURE / "src", "fx", out)
            if done.returncode:
                raise DataError("javadoc failed on the fixture:\n" + done.stderr)
        problems += [f"golden {p}" for p in diff_trees(FIXTURE / "golden" / "fixture", first / "fixture")]
        problems += [f"second run {p}" for p in diff_trees(first / "fixture", second / "fixture")]
        for case, expected in FAILURES.items():
            done = javadoc(bin_dir, classes, FIXTURE / "fail" / case, "fx", work / f"fail-{case}")
            errors = [line for line in done.stderr.splitlines() if line.startswith("error: ")]
            if done.returncode == 0 or len(errors) != 1 or not re.search(expected, errors[0]):
                problems.append(f"case {case}: expected the one error /{expected}/, got exit {done.returncode} and {errors}")
            if (work / f"fail-{case}" / "fixture").exists():
                problems.append(f"case {case}: a failing run left data behind")
    for line in problems:
        print(f"api-data: fixture: {line}", file=sys.stderr)
    return 1 if problems else 0


def main(argv: list[str]) -> int:
    commands = {"generate": generate, "check": check, "fixture": fixture}
    if len(argv) != 1 or argv[0] not in commands:
        print(__doc__.splitlines()[2], file=sys.stderr)
        return 2
    try:
        return commands[argv[0]]()
    except (DataError, gradle_run.RunError) as error:
        print(f"api-data: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
