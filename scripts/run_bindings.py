#!/usr/bin/env python3
"""Run `:ocx-sdk:realBinaryTest` once per `ocx.sh/ocx/cli` binding of `[group.test.tools]` (C-167).

Usage: run_bindings.py [--task <task executable>]

Each run resolves the binding's binary with `task test:binary` and starts
`scripts/gradle_run.py --legs 25 :ocx-sdk:realBinaryTest` with:
  OCX_SDK_TEST_BINARY  the binding's binary
  OCX_SDK_TEST_EXPECT  accept or refuse (see binding_plan.py)
  OCX_SDK_TEST_CORE    the tested core version of gradle.properties
For an accepted binding the binary's directory also leads PATH and OCX_BINARY_PIN names the binary:
`ocx exec -- task ...` runs under an outer ocx that pins itself, and the SDK reads the pin before PATH.
No registry is needed. Every run writes the same Gradle results directory, so it is emptied before a run and its
JUnit files are collected right after it, also after a failure, into target/reports/junit/ocx-sdk-realBinaryTest-<binding>.xml (flat: CI reads only target/reports/junit/*.xml);
only the realBinaryTest files are collected.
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
RESULTS = MODULE / "build" / "test-results" / "realBinaryTest"
GRADLE_ARGS = ["--legs", "25", ":ocx-sdk:realBinaryTest"]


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


def collect_run(collect: Callable[[list[str]], int], root: Path, binding: str) -> int:
    """Collect only the results of the run that just ended: a staged copy keeps the other test tasks' files out."""
    with tempfile.TemporaryDirectory() as stage:
        if (root / RESULTS).is_dir():
            # The folder name becomes the task name in junit_collect, so each binding gets its own flat file.
            shutil.copytree(root / RESULTS, Path(stage) / RESULTS.parent / f"{RESULTS.name}-{binding}")
        return collect([stage, str(root / "target" / "reports" / "junit")])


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
    status = 0
    for binding, expect in rows:
        binary = binary_for(args.task, binding)
        print(f"== run_bindings: binding={binding} expect={expect} binary={binary}", flush=True)
        env = environment(os.environ, binary, expect, core)
        shutil.rmtree(root / RESULTS, ignore_errors=True)
        try:
            code = subprocess.run([sys.executable, str(root / "scripts" / "gradle_run.py"), *GRADLE_ARGS], cwd=root, env=env).returncode
        finally:
            collected = collect_run(collect, root, binding)
        status = status or (1 if code or collected else 0)
    return status


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
