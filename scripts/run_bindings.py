#!/usr/bin/env python3
"""Run the binary tiers once per `ocx.sh/ocx/cli` binding of `[group.test.tools]` (C-167, C-257).

Usage: run_bindings.py [--task <task executable>]

Each binding resolves its binary with `task test:binary` and starts
`scripts/gradle_run.py --legs 25 :ocx-sdk:realBinaryTest :ocx-sdk:integrationTest` with:
  OCX_SDK_TEST_BINARY  the binding's binary
  OCX_SDK_TEST_EXPECT  accept or refuse (see binding_plan.py)
  OCX_SDK_TEST_CORE    the tested core version of gradle.properties
The accepted binding also runs `:ocx-sdk:provisionTest :ocx-sdk-consumers:consumerTest` with
  OCX_SDK_TEST_REFUSED_BINARY  the binary of the binding the plan marks refuse
For an accepted binding the binary's directory also leads PATH and OCX_BINARY_PIN names the binary:
`ocx exec -- task ...` runs under an outer ocx that pins itself, and the SDK reads the pin before PATH.
No registry is needed. Every run writes the same Gradle results directory, so it is emptied before a run and its
JUnit files are collected right after it, also after a failure, as flat files target/reports/junit/<binding>-<module>-<task>.xml (CI reads no subdirectory); only the files of the run's own test tasks are collected.
The results directories are removed after the collection, so a later root-wide junit_collect finds none of them again.
Exit 0 when every run passed, 1 otherwise, and 1 when the plan lacks an accept row or a refuse row (SDK-VER-01).
"""
from __future__ import annotations

import argparse
import os
import shutil
import subprocess
import sys
import tempfile
from collections.abc import Callable
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import binding_plan  # noqa: E402
import junit_collect  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]
MODULE = Path("ocx-sdk")
CONSUMERS = Path("ocx-sdk-consumers")
# Each run lists its Gradle tasks and the results directory of each; a directory is emptied before the run.
FIRST_RESULTS = [MODULE / "build" / "test-results" / "realBinaryTest", MODULE / "build" / "test-results" / "integrationTest"]
SECOND_RESULTS = [MODULE / "build" / "test-results" / "provisionTest", CONSUMERS / "build" / "test-results" / "consumerTest"]
FIRST_ARGS = ["--legs", "25", ":ocx-sdk:realBinaryTest", ":ocx-sdk:integrationTest"]
SECOND_ARGS = ["--legs", "25", ":ocx-sdk:provisionTest", ":ocx-sdk-consumers:consumerTest"]


def environment(base: dict, binary: str, expect: str, core: str) -> dict:
    env = {**base, "OCX_SDK_TEST_BINARY": binary, "OCX_SDK_TEST_EXPECT": expect, "OCX_SDK_TEST_CORE": core}
    if expect == "accept":
        env["PATH"] = os.pathsep.join([str(Path(binary).parent), base.get("PATH", "")])
        env["OCX_BINARY_PIN"] = binary
    return env


def binary_of(task: str, binding: str) -> str:
    done = subprocess.run([task, "test:binary", f"BINDING={binding}"], capture_output=True, text=True)
    if done.returncode != 0 or not done.stdout.strip():
        sys.stderr.write(done.stderr)
        raise SystemExit(f"run_bindings: no binary for binding {binding!r}")
    return done.stdout.strip().splitlines()[-1]


def collect_run(collect: Callable[[list[str]], int], root: Path, binding: str, results: list[Path]) -> int:
    """Collect only the results of the run that just ended into flat `<binding>-<module>-<task>.xml` files: CI reads no subdirectory."""
    with tempfile.TemporaryDirectory() as stage, tempfile.TemporaryDirectory() as merged:
        for rel in results:
            if (root / rel).is_dir():
                shutil.copytree(root / rel, Path(stage) / rel)
        code = collect([stage, merged])
        out = root / "target" / "reports" / "junit"
        out.mkdir(parents=True, exist_ok=True)
        for xml in sorted(Path(merged).glob("*.xml")):
            shutil.move(xml, out / f"{binding}-{xml.name}")
        return code


def run_once(root: Path, env: dict, args: list[str], results: list[Path], collect: Callable[[list[str]], int], binding: str) -> int:
    for rel in results:
        shutil.rmtree(root / rel, ignore_errors=True)
    try:
        code = subprocess.run([sys.executable, str(root / "scripts" / "gradle_run.py"), *args], cwd=root, env=env).returncode
    finally:
        collected = collect_run(collect, root, binding, results)
        # Collected once: a later root-wide junit_collect must not find these files again.
        for rel in results:
            shutil.rmtree(root / rel, ignore_errors=True)
    return 1 if code or collected else 0


def main(
    argv: list[str],
    root: Path = ROOT,
    binary_for: Callable[[str, str], str] = binary_of,
    collect: Callable[[list[str]], int] = junit_collect.main,
) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--task", default="task")
    args = parser.parse_args(argv)
    rows = binding_plan.plan(root)
    if not rows:
        print("run_bindings: no ocx.sh/ocx/cli binding in [group.test.tools] of ocx.toml", file=sys.stderr)
        return 1
    if problem := binding_plan.missing_side(rows, root):
        print(f"run_bindings: {problem}", file=sys.stderr)
        return 1
    core = binding_plan.tested_core(root)
    refused_binary = binary_for(args.task, binding_plan.refused(rows))
    status = 0
    for binding, expect in rows:
        binary = binary_for(args.task, binding)
        print(f"== run_bindings: binding={binding} expect={expect} binary={binary}", flush=True)
        env = environment(os.environ, binary, expect, core)
        status = run_once(root, env, FIRST_ARGS, FIRST_RESULTS, collect, binding) or status
        if expect == "accept":
            print(f"== run_bindings: binding={binding} provision and consumers, refused binary={refused_binary}", flush=True)
            second = {**env, "OCX_SDK_TEST_REFUSED_BINARY": refused_binary}
            status = run_once(root, second, SECOND_ARGS, SECOND_RESULTS, collect, binding) or status
    return status


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
