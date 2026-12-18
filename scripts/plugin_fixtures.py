#!/usr/bin/env python3
"""The tool packages and the local registry of the plugin tests.

Usage:
  plugin_fixtures.py warm [--ocx PATH] [--store DIR]
  plugin_fixtures.py check
  plugin_fixtures.py registry-run [--port N] -- <command> [args...]

`warm` pulls the two small tools of the fixtures, `jq` and `task`, into the plugin store. It reads the digest for the
host platform from the repository `ocx.lock`, never from `ocx.toml`, and pulls by the reference `<repository>@<digest>`
and not by group: the five JDK packages of the `test` group cannot compose. `check` fails when a fixture lock names a
digest that the repository lock does not list for `jq` or `task`. `registry-run` starts the pinned `registry:2`, waits
for it, exports `OCX_SDK_TEST_REGISTRY` and `OCX_INSECURE_REGISTRIES`, runs the command and removes the container.
"""
from __future__ import annotations

import argparse
import contextlib
import os
import platform
import shutil
import socket
import subprocess
import sys
import time
import tomllib
import urllib.request
from collections.abc import Callable
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FIXTURES = Path("ocx-gradle-plugin") / "src" / "functionalTest" / "fixtures"
TOOLS = ("jq", "task")
# registry:2 is a tag; the index digest pins it. The Rust and Python SDKs pin the same one.
REGISTRY_IMAGE = "registry@sha256:a3d8aaa63ed8681a604f1dea0aa03f100d5895b6a58ace528858a7b332415373"
DOCKER_PAGE = "https://docs.docker.com/get-docker/"


class FixtureError(Exception):
    """A fatal problem, reported as one line on stderr with exit status 1."""


def store_dir(root: Path = ROOT, environ: dict | None = None) -> Path:
    env = os.environ if environ is None else environ
    return Path(env["OCX_PLUGIN_HOME"]) if env.get("OCX_PLUGIN_HOME") else root / "build" / "plugin-ocx-home"


def host_platform(system: str | None = None, machine: str | None = None) -> str:
    """The `os/arch` of this host in the names of ocx.lock."""
    system = (system or platform.system()).lower()
    machine = (machine or platform.machine()).lower()
    os_name = {"linux": "linux", "darwin": "darwin", "windows": "windows"}.get(system)
    arch = {"x86_64": "amd64", "amd64": "amd64", "arm64": "arm64", "aarch64": "arm64"}.get(machine)
    if os_name is None or arch is None:
        raise FixtureError(f"no ocx platform for {system}/{machine}")
    return f"{os_name}/{arch}"


def read_lock(path: Path) -> list[dict]:
    try:
        return tomllib.loads(path.read_text(encoding="utf-8")).get("tool", [])
    except (OSError, ValueError) as err:
        raise FixtureError(f"cannot read {path}: {err}")


def platform_digest(tools: list[dict], name: str, wanted: str) -> tuple[str, str]:
    """The repository and the digest of one tool for a platform; a `+feature` suffix of the lock key is accepted."""
    entry = next((t for t in tools if t.get("name") == name), None)
    if entry is None:
        raise FixtureError(f"ocx.lock has no tool {name!r}")
    platforms = entry.get("platforms", {})
    key = wanted if wanted in platforms else next((k for k in sorted(platforms) if k.startswith(wanted + "+")), None)
    if key is None:
        raise FixtureError(f"ocx.lock lists no {wanted} digest for {name!r}")
    return entry["repository"], platforms[key]


def warm(
    root: Path = ROOT, store: Path | None = None, ocx: str | None = None, host: str | None = None, run=subprocess.run
) -> list[str]:
    """Pull `jq` and `task` into the store unless the marker of their digest says they are there. Returns the pulled refs."""
    store = store or store_dir(root)
    host = host or host_platform()
    ocx = ocx or os.environ.get("OCX", "ocx")
    tools = read_lock(root / "ocx.lock")
    pulled = []
    for name in TOOLS:
        repository, digest = platform_digest(tools, name, host)
        marker = store / ".warm" / digest.replace(":", "-")
        if marker.is_file():
            continue
        reference = f"{repository}@{digest}"
        store.mkdir(parents=True, exist_ok=True)
        env = {**os.environ, "OCX_HOME": str(store)}
        done = run([ocx, "package", "pull", "-p", host, reference], capture_output=True, text=True, env=env)
        if done.returncode != 0:
            last = (done.stderr.strip().splitlines() or ["no output"])[-1]
            raise FixtureError(f"`ocx package pull -p {host} {reference}` exited {done.returncode}: {last}")
        marker.parent.mkdir(parents=True, exist_ok=True)
        marker.write_text(reference + "\n", encoding="utf-8")
        pulled.append(reference)
    return pulled


def check(root: Path = ROOT, fixtures: Path | None = None) -> list[str]:
    """Return one problem per digest of a fixture lock that the repository lock does not list for `jq` or `task`."""
    fixtures = fixtures or root / FIXTURES
    known: set[str] = set()
    for tool in read_lock(root / "ocx.lock"):
        if tool.get("name") in TOOLS:
            known.update(tool.get("platforms", {}).values())
    locks = sorted(fixtures.rglob("ocx.lock"))
    problems = [] if locks else [f"no fixture lock found under {fixtures}"]
    for lock in locks:
        for tool in read_lock(lock):
            for key, digest in tool.get("platforms", {}).items():
                if digest not in known:
                    problems.append(f"fixture {lock.parent.relative_to(fixtures).as_posix()}: {tool.get('name')} {key} digest {digest} is not in ocx.lock")
    return problems


# ---- the registry -------------------------------------------------------------------------------------------


def docker_available(which: Callable[[str], str | None] = shutil.which, run=subprocess.run) -> bool:
    """True when a docker client is on PATH and its daemon answers."""
    docker = which("docker")
    if docker is None:
        return False
    return run([docker, "info"], capture_output=True).returncode == 0


def free_port() -> int:
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        return probe.getsockname()[1]


def wait_for_registry(port: int, seconds: float = 30.0) -> None:
    """Bounded wait for `/v2/`; the container answers a moment after `docker run` returns."""
    url = f"http://127.0.0.1:{port}/v2/"
    deadline = time.monotonic() + seconds
    while True:
        try:
            urllib.request.urlopen(url, timeout=2).close()
            return
        except OSError as err:
            if time.monotonic() > deadline:
                raise FixtureError(f"the registry did not answer {url} within {seconds:g} s ({err})")
            time.sleep(0.25)


@contextlib.contextmanager
def registry(
    port: int | None = None,
    wait: Callable[[int], None] = wait_for_registry,
    which: Callable[[str], str | None] = shutil.which,
    run=subprocess.run,
):
    """Start the pinned registry and yield the two variables that point at it. The container is removed on every way out."""
    docker = which("docker")
    if docker is None or run([docker, "info"], capture_output=True).returncode != 0:
        raise FixtureError(f"docker is not running or not installed; install it from {DOCKER_PAGE}")
    port = port or free_port()
    name = f"ocx-plugin-registry-{os.getpid()}"
    started = run([docker, "run", "-d", "--name", name, "-p", f"127.0.0.1:{port}:5000", REGISTRY_IMAGE], capture_output=True, text=True)
    try:
        if started.returncode != 0:
            last = (started.stderr.strip().splitlines() or ["no output"])[-1]
            raise FixtureError(f"`docker run` of the registry exited {started.returncode}: {last}")
        wait(port)
        yield {"OCX_SDK_TEST_REGISTRY": f"localhost:{port}", "OCX_INSECURE_REGISTRIES": f"localhost:{port}"}
    finally:
        run([docker, "rm", "-f", name], capture_output=True)


def registry_run(command: list[str], port: int | None = None, wait=wait_for_registry, which=shutil.which, run=subprocess.run) -> int:
    """Run `command` with a local registry and return its exit code."""
    with registry(port, wait, which, run) as env:
        return run(command, env={**os.environ, **env}).returncode


def main(argv: list[str], root: Path = ROOT) -> int:
    parser = argparse.ArgumentParser(prog="plugin_fixtures.py")
    sub = parser.add_subparsers(dest="command", required=True)
    w = sub.add_parser("warm")
    w.add_argument("--ocx")
    w.add_argument("--store", type=Path)
    sub.add_parser("check")
    r = sub.add_parser("registry-run")
    r.add_argument("--port", type=int)
    r.add_argument("rest", nargs=argparse.REMAINDER)
    args = parser.parse_args(argv)
    try:
        if args.command == "warm":
            pulled = warm(root, args.store, args.ocx)
            print("pulled " + ", ".join(pulled) if pulled else "plugin store is warm")
            return 0
        if args.command == "check":
            problems = check(root)
            for problem in problems:
                print(f"plugin_fixtures: {problem}", file=sys.stderr)
            if not problems:
                print("plugin fixtures OK")
            return 1 if problems else 0
        command = args.rest[1:] if args.rest[:1] == ["--"] else args.rest
        if not command:
            raise FixtureError("registry-run needs a command after `--`")
        return registry_run(command, args.port)
    except FixtureError as err:
        print(f"plugin_fixtures: {err}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
