#!/usr/bin/env python3
"""The release build drivers: unsigned check, signed bundle and the dry run (contract C-506; delivered by pipeline P4).

Usage:
  release_build.py check
  release_build.py bundle
  release_build.py dry-run

`check` publishes unsigned to the staging repository and runs `central_bundle.py check --allow-unsigned`; it needs no key
and no gpg (C-517). `bundle` reads the three signing properties from the environment, publishes signed, packs the bundle and
checks it against the public half of the key. `dry-run` runs a throwaway key through `bundle`, verifies the signatures and compares a second build with
`repro_check.py` (C-517, C-518). Exit status: 0 clean, 1 findings, 2 usage. `check` and `bundle` are
implemented; `dry-run` prints `not implemented: P4` on stderr and exit 1 until its step lands.
"""
from __future__ import annotations

import argparse
import os
import re
import shutil
import subprocess
import sys
import tempfile
from collections.abc import Mapping
from pathlib import Path

NOT_IMPLEMENTED = "not implemented: P4"
SCRIPTS = Path(__file__).resolve().parent
ROOT = SCRIPTS.parent
DRY_RUN_MARKER = "OCX_RELEASE_DRY_RUN"
SIGNING_PREFIX = "ORG_GRADLE_PROJECT_signing"
# The names Gradle reads for the three signing properties; the key text is never printed.
SIGNING_KEY, SIGNING_KEY_ID, SIGNING_KEY_PASSWORD = (f"{SIGNING_PREFIX}InMemoryKey{part}" for part in ("", "Id", "Password"))
VERSION_LINE = re.compile(r"^version=(\S+)\s*$", re.MULTILINE)


def child_env(base: Mapping[str, str], dry_run: bool) -> dict[str, str]:
    """Return the environment of a child: the dry-run marker is set in `dry-run` and absent everywhere else."""
    env = {k: v for k, v in base.items() if k != DRY_RUN_MARKER}
    if dry_run:
        env[DRY_RUN_MARKER] = "1"
    return env


def gradle_command(args: list[str], root: Path = ROOT) -> list[str]:
    """Return the command line that runs Gradle; `OCX_RELEASE_GRADLE` names a stub and is used by the tests only."""
    stub = os.environ.get("OCX_RELEASE_GRADLE")
    if stub:
        return [stub, *args]
    return [sys.executable, str(root / "scripts" / "gradle_run.py"), "--legs", "25", *args]


def run_gradle(args: list[str], env: Mapping[str, str], root: Path = ROOT) -> int:
    """Run Gradle through scripts/gradle_run.py on JDK 25 from `root` and return its exit status."""
    return subprocess.run(gradle_command(args, root), cwd=root, env=dict(env)).returncode


def stage(name: str, cmd: list[str], env: Mapping[str, str] | None = None, cwd: Path | None = None) -> int:
    """Run one stage, print its `ok` or `FAILED` line and return its exit status."""
    # The child output is relayed line by line through sys.stdout, so a caller can capture it.
    with subprocess.Popen(cmd, env=None if env is None else dict(env), cwd=cwd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True) as child:
        for line in child.stdout:
            print(line, end="", flush=True)
    status = child.returncode
    print(f"release dry run: {name} ok" if status == 0 else f"release dry run FAILED at {name}", flush=True)
    return status


def read_version(root: Path) -> str | None:
    """Return the `version=` value of gradle.properties, or None when the line is absent."""
    match = VERSION_LINE.search((root / "gradle.properties").read_text())
    return match.group(1) if match else None


def staging_dir(root: Path) -> Path:
    return root / "build" / "central-staging"


def publish_to_staging(root: Path, env: Mapping[str, str]) -> int:
    """Run `publishToStaging` through scripts/gradle_run.py and return its exit status."""
    return run_gradle(["publishToStaging"], env, root)


def check(root: Path) -> int:
    """Publish unsigned to staging and validate the bundle without a key; needs no gpg."""
    version = read_version(root)
    if version is None:
        print("gradle.properties has no version= line", file=sys.stderr)
        return 1
    # An inherited key would sign the build; `check` promises an unsigned one.
    env = {k: v for k, v in child_env(os.environ, dry_run=False).items() if not k.startswith(SIGNING_PREFIX)}
    status = stage("publish", gradle_command(["publishToStaging"], root), env, root)
    if status == 0:
        validate = [sys.executable, str(SCRIPTS / "central_bundle.py"), "check", str(staging_dir(root)), "--version", version, "--allow-unsigned"]
        status = stage("check", validate, env, root)
    return 0 if status == 0 else 1


def import_public_key(home: Path, env: Mapping[str, str]) -> Path | None:
    """Import the signing key into `home`, write its public half to `home/public.asc` and return that path.

    Returns None after printing the gpg message when gpg refuses the key. The key text goes to gpg on stdin only.
    """
    passphrase = home / "passphrase"
    passphrase.write_text(env[SIGNING_KEY_PASSWORD])
    passphrase.chmod(0o600)
    base = ["gpg", "--homedir", str(home), "--no-tty", "--batch", "--pinentry-mode", "loopback", "--passphrase-file", str(passphrase)]
    imported = subprocess.run([*base, "--import"], input=env[SIGNING_KEY].encode(), capture_output=True, check=False)
    exported = subprocess.run([*base, "--armor", "--export"], capture_output=True, check=False) if imported.returncode == 0 else imported
    if exported.returncode != 0 or not exported.stdout.strip():
        print(exported.stderr.decode(errors="replace").strip() or "gpg exported no public key", flush=True)
        return None
    key = home / "public.asc"
    key.write_bytes(exported.stdout)
    return key


def bundle(root: Path, base: Mapping[str, str] = os.environ, dry_run: bool = False) -> int:
    """Publish signed to staging, pack the bundle zip and check it against the public half of the signing key.

    `base` is the environment of the run; a signing variable counts as missing when it is unset, an empty one is a value.
    """
    for name in (SIGNING_KEY, SIGNING_KEY_ID, SIGNING_KEY_PASSWORD):
        if name not in base:
            print(f"release bundle needs {name} in the environment", file=sys.stderr)
            return 1
    if not shutil.which("gpg"):
        print("release bundle needs gpg on the path", file=sys.stderr)
        return 1
    version = read_version(root)
    if version is None:
        print("gradle.properties has no version= line", file=sys.stderr)
        return 1
    env = child_env(base, dry_run)
    status = stage("publish", gradle_command(["publishToStaging"], root), env, root)
    if status != 0:
        return 1
    # The key stays out of the children that only read the staging directory.
    plain = {k: v for k, v in env.items() if not k.startswith(SIGNING_PREFIX)}
    zip_path = root / "build" / "central-bundle" / f"ocx-sdk-{version}-central-bundle.zip"
    home = Path(tempfile.mkdtemp(prefix="release-gpg-"))
    try:
        home.chmod(0o700)
        public_key = import_public_key(home, env)
        if public_key is None:
            print("release dry run FAILED at keyring", flush=True)
            return 1
        print("release dry run: keyring ok", flush=True)
        script = str(SCRIPTS / "central_bundle.py")
        pack = [sys.executable, script, "pack", str(staging_dir(root)), "--version", version, "--out", str(zip_path)]
        validate = [sys.executable, script, "check", str(zip_path), "--version", version, "--public-key", str(public_key)]
        status = stage("pack", pack, plain, root) or stage("check", validate, plain, root)
    finally:
        subprocess.run(["gpgconf", "--homedir", str(home), "--kill", "all"], capture_output=True, check=False)
        shutil.rmtree(home, ignore_errors=True)
    return 0 if status == 0 else 1


def throwaway_key(home: Path) -> tuple[str, str]:
    """Create a key in a temporary GNUPGHOME and return (armored secret key, key id)."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="release_build.py", description="The release build drivers.")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("check", help="publish unsigned to staging and check the bundle")
    commands.add_parser("bundle", help="publish signed to staging and pack the bundle")
    commands.add_parser("dry-run", help="sign with a throwaway key, check and compare a second build")
    return parser


def main(argv: list[str] | None = None, root: Path = ROOT) -> int:
    args = build_parser().parse_args(argv)
    if args.command == "check":
        return check(root)
    if args.command == "bundle":
        return bundle(root)
    print(NOT_IMPLEMENTED, file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
