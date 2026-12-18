#!/usr/bin/env python3
"""Run the functional tests of the Gradle plugin, once per matrix row.

Usage: plugin_run.py --tier basic|deep [--os linux|macos|windows] [--rows floor|current|<gradle version>|all]
                     [--jdk 17|21|25|26|corretto-21] [--tests <filter>]... [--shard i/n] [--no-registry] [--no-fetch]

The rows come from `ocx-gradle-plugin/gradle-matrix.json` for the host OS and the tier. A row is `<gradle> <jdk> [+11]
[tags=<tag>]`. For each row this script fetches the Gradle zip (sha256 checked, also with --no-fetch), then runs
`scripts/gradle_run.py --legs <jdk>[,11] :ocx-gradle-plugin:functionalTest` with the row as `-Pocx.plugin.*` properties.
Rows run one after another, and a failed row does not stop the next one. The exit code is 1 when any row failed.

The tests start with the `ocx` binding that the plan marks `accept` and with a local `registry:2` on Linux when docker answers.
On macOS and Windows no registry starts and the registry tests are skipped with one line. On Linux without docker they
are skipped with one line too, except under `CI`, where a missing docker fails the run.
Every Gradle run empties the same results directory, so the JUnit files of a row are collected right after it into flat
files `target/reports/junit/plugin-<os>-<tier>-<row>-<module>-<task>.xml`, which keep the names of matrix rows apart.
"""
from __future__ import annotations

import argparse
import contextlib
import os
import re
import shutil
import subprocess
import sys
from collections.abc import Callable
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import binding_plan  # noqa: E402
import junit_collect  # noqa: E402
import plugin_fixtures  # noqa: E402
import plugin_matrix  # noqa: E402
import run_bindings  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]
RESULTS = [Path("ocx-gradle-plugin") / "build" / "test-results" / "functionalTest"]
DOCKER_SKIP = "registry tests skipped: docker not found"
OS_SKIP = "registry tests skipped: the local registry runs on Linux only"


class RunError(Exception):
    """A fatal problem, reported as one line on stderr with exit status 1."""


def host_os(system: str | None = None) -> str:
    import platform

    name = (system or platform.system()).lower()
    try:
        return {"linux": "linux", "darwin": "macos", "windows": "windows"}[name]
    except KeyError:
        raise RunError(f"no plugin matrix for the host OS {name!r}") from None


def parse_shard(text: str) -> tuple[int, int]:
    """`i/n` with 1 <= i <= n."""
    match = re.fullmatch(r"(\d+)/(\d+)", text)
    if not match or not 1 <= int(match.group(1)) <= int(match.group(2)):
        raise RunError(f"--shard {text!r} is not 'i/n' with 1 <= i <= n")
    return int(match.group(1)), int(match.group(2))


def shard_rows(rows: list[plugin_matrix.Row], shard: tuple[int, int]) -> list[plugin_matrix.Row]:
    """Round-robin split, so every row lands in exactly one shard."""
    index, count = shard
    return [row for position, row in enumerate(rows) if position % count == index - 1]


def select_rows(matrix: dict, os_name: str, tier: str, which: str, jdk: str | None) -> list[plugin_matrix.Row]:
    """The rows of one OS and tier narrowed by `--rows` and `--jdk`; an empty selection is an error, never a green run."""
    rows = [plugin_matrix.parse_row(text) for text in plugin_matrix.rows_for(matrix, os_name, tier)]
    versions = {entry["version"] for entry in matrix["lines"]}
    if which == "floor":
        rows = [row for row in rows if row.gradle == matrix["floor"]]
    elif which == "current":
        rows = [row for row in rows if row.gradle == matrix["current"]]
    elif which != "all":
        if which not in versions:
            raise RunError(f"--rows {which}: gradle {which} is not in the matrix (floor, current, all or one of {', '.join(sorted(versions))})")
        rows = [row for row in rows if row.gradle == which]
    if jdk is not None:
        rows = [row for row in rows if row.jdk == jdk]
    if not rows:
        raise RunError(f"no {os_name} {tier} row matches --rows {which}" + (f" --jdk {jdk}" if jdk else ""))
    return rows


def row_slug(os_name: str, tier: str, row: plugin_matrix.Row) -> str:
    """A file-name-safe key of a row, unique within the matrix."""
    parts = [os_name, tier, row.gradle, row.jdk]
    if row.with_11:
        parts.append("11")
    if row.tag:
        parts.append(row.tag)
    return "-".join(parts)


def gradle_args(row: plugin_matrix.Row, tier: str, dist: Path, tests: list[str]) -> list[str]:
    """The arguments of `scripts/gradle_run.py` for one row."""
    legs = row.jdk + (",11" if row.with_11 else "")
    args = [
        "--legs", legs, ":ocx-gradle-plugin:functionalTest",
        f"-Pocx.plugin.gradle={row.gradle}",
        f"-Pocx.plugin.dist={dist.resolve().as_uri()}",
        f"-Pocx.plugin.jdk={row.jdk}",
        f"-Pocx.plugin.tier={tier}",
    ]
    if row.tag:
        args.append(f"-Pocx.plugin.tags={row.tag}")
    for filter_ in tests:
        args += ["--tests", filter_]
    return args


def binaries(task: str, root: Path, binary_for: Callable[[str, str], str]) -> tuple[str, str | None]:
    """The binary of the `accept` binding and, when the plan has one, the binary of the `refuse` binding."""
    rows = binding_plan.plan(root)
    accepted = next((name for name, expect in rows if expect == "accept"), None)
    if accepted is None:
        raise RunError("no accept row: no ocx.sh/ocx/cli binding of [group.test.tools] is the tested ocx")
    refused = next((name for name, expect in rows if expect == "refuse"), None)
    return binary_for(task, accepted), (binary_for(task, refused) if refused else None)


def environment(base: dict, binary: str, previous: str | None, store: Path, extra: dict | None = None) -> dict:
    env = {**base, "OCX_SDK_TEST_BINARY": binary, "OCX_SDK_TEST_OCX_HOME": str(store)}
    if previous:
        env["OCX_SDK_TEST_PREVIOUS_BINARY"] = previous
    env.update(extra or {})
    return env


def run_row(root: Path, env: dict, os_name: str, tier: str, row: plugin_matrix.Row, dist: Path, tests: list[str], collect) -> int:
    """Run one row and collect its JUnit files; return 0 or 1."""
    print(f"== plugin_run: {os_name} {tier} row '{row}'", flush=True)
    return run_bindings.run_once(
        root, env, gradle_args(row, tier, dist, tests), RESULTS, collect, f"plugin-{row_slug(os_name, tier, row)}"
    )


def main(
    argv: list[str],
    root: Path = ROOT,
    environ: dict | None = None,
    binary_for: Callable[[str, str], str] = run_bindings.binary_of,
    collect: Callable[[list[str]], int] = junit_collect.main,
    docker_up: Callable[[], bool] = plugin_fixtures.docker_available,
    registry: Callable[[], contextlib.AbstractContextManager] = plugin_fixtures.registry,
    fetch: Callable[[dict, list[str], Path], list[Path]] = plugin_matrix.fetch_versions,
    verify: Callable[[dict, list[str], Path], list[Path]] = plugin_matrix.verify_dists,
    host: Callable[[], str] = host_os,
    warm: Callable[[Path, Path], object] = plugin_fixtures.warm,
) -> int:
    environ = dict(os.environ if environ is None else environ)
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--tier", required=True, choices=plugin_matrix.TIERS)
    parser.add_argument("--os", dest="os_name", choices=plugin_matrix.OSES)
    parser.add_argument("--rows", default="all")
    parser.add_argument("--jdk")
    parser.add_argument("--tests", action="append", default=[])
    parser.add_argument("--shard", default="1/1")
    parser.add_argument("--no-registry", action="store_true")
    parser.add_argument("--no-fetch", action="store_true")
    parser.add_argument("--task", default="task")
    args = parser.parse_args(argv)
    try:
        os_name = args.os_name or host()
        matrix = plugin_matrix.load(root / "ocx-gradle-plugin" / "gradle-matrix.json")
        selected = select_rows(matrix, os_name, args.tier, args.rows, args.jdk)
        rows = shard_rows(selected, parse_shard(args.shard))
        if not rows:
            raise RunError(f"shard {args.shard} holds none of the {len(selected)} selected rows")
        use_registry = not args.no_registry
        if use_registry and os_name != "linux":
            print(OS_SKIP, file=sys.stderr)
            use_registry = False
        if use_registry and not docker_up():
            if environ.get("CI"):
                raise RunError(f"docker is not running or not installed; install it from {plugin_fixtures.DOCKER_PAGE}")
            print(DOCKER_SKIP, file=sys.stderr)
            use_registry = False
        dists = root / "build" / "gradle-dists"
        if args.no_fetch:
            paths = verify(matrix, [row.gradle for row in rows], dists)
        else:
            paths = fetch(matrix, [row.gradle for row in rows], dists)
        by_version = {path.name: path for path in paths}
        binary, previous = binaries(args.task, root, binary_for)
        store = plugin_fixtures.store_dir(root, environ)
        warm(root, store)
    except (RunError, plugin_matrix.MatrixError, plugin_fixtures.FixtureError, OSError, ValueError) as err:
        print(f"plugin_run: {err}", file=sys.stderr)
        return 1
    env = environment(environ, binary, previous, store)
    status = 0
    try:
        with registry() if use_registry else contextlib.nullcontext({}) as extra:
            env.update(extra)
            for row in rows:
                dist = by_version[plugin_matrix.dist_name(row.gradle)]
                status = run_row(root, env, os_name, args.tier, row, dist, args.tests, collect) or status
    except plugin_fixtures.FixtureError as err:
        print(f"plugin_run: {err}", file=sys.stderr)
        return 1
    return status


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
