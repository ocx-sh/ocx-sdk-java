#!/usr/bin/env python3
"""The release build drivers: unsigned check, signed bundle and the dry run (contract C-506).

Usage:
  release_build.py check
  release_build.py bundle
  release_build.py dry-run

`check` publishes unsigned to the staging repository, packs it into a scratch zip and runs `central_bundle.py check --allow-unsigned` on the zip; it needs no key
and no gpg (C-517). `bundle` reads the three signing properties from the environment, publishes signed, packs the bundle and
checks it against the public half of the key; the signed Gradle call runs without the configuration cache. `dry-run` refuses when a signing, Central Portal or Plugin Portal secret is in the
environment. It makes a throwaway key, runs it through `bundle` into `build/central-bundle-dry-run`, checks that no configuration cache holds the key, checks the plugin Portal metadata and compares a second build
with `repro_check.py` (C-517, C-518). It sets `OCX_RELEASE_DRY_RUN=1` for every child, uploads nothing and ends with a PASSED line.
`publishPlugins --validate-only` is not run: it needs `GRADLE_PUBLISH_KEY`, which the dry run refuses to hold.
Exit status: 0 clean, 1 findings, 2 usage.
"""
from __future__ import annotations

import argparse
import os
import re
import secrets
import shutil
import subprocess
import sys
import tempfile
from collections.abc import Mapping
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parent
ROOT = SCRIPTS.parent
DRY_RUN_MARKER = "OCX_RELEASE_DRY_RUN"
SIGNING_PREFIX = "ORG_GRADLE_PROJECT_signing"
# The names Gradle reads for the three signing properties; the key text is never printed.
SIGNING_KEY, SIGNING_KEY_ID, SIGNING_KEY_PASSWORD = (f"{SIGNING_PREFIX}InMemoryKey{part}" for part in ("", "Id", "Password"))
# The variable families a dry run refuses to run beside: a signing key, a Central Portal login and a Plugin Portal key.
SECRET_PREFIXES = (SIGNING_PREFIX, "CENTRAL_PORTAL_", "GRADLE_PUBLISH_")
REPRO_CHECK = SCRIPTS / "repro_check.py"
PORTAL_TASK = ":ocx-gradle-plugin:verifyPortalMetadata"
PASSED = "release dry run PASSED: validated locally, nothing was uploaded, nothing is published"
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
        # Gradle writes maven-metadata.xml into staging and a bundle never holds it, so the check reads the packed zip.
        script = str(SCRIPTS / "central_bundle.py")
        with tempfile.TemporaryDirectory(prefix="release-check-") as scratch:
            zip_path = Path(scratch) / f"ocx-sdk-{version}-central-bundle.zip"
            pack = [sys.executable, script, "pack", str(staging_dir(root)), "--version", version, "--out", str(zip_path)]
            validate = [sys.executable, script, "check", str(zip_path), "--version", version, "--allow-unsigned"]
            status = stage("pack", pack, env, root) or stage("check", validate, env, root)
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
    # The signing key is a configuration-time value: with the cache on, Gradle would write it into the cache entry on disk.
    status = stage("publish", gradle_command(["publishToStaging", "--no-configuration-cache"], root), env, root)
    if status != 0:
        return 1
    # The key stays out of the children that only read the staging directory.
    plain = {k: v for k, v in env.items() if not k.startswith(SIGNING_PREFIX)}
    # A dry run packs beside, never into, the directory `release:publish-central` uploads from.
    zip_path = root / "build" / ("central-bundle-dry-run" if dry_run else "central-bundle") / f"ocx-sdk-{version}-central-bundle.zip"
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


def throwaway_key(home: Path, passphrase: str) -> tuple[str, str] | None:
    """Create an RSA signing key protected by `passphrase` in the GNUPGHOME `home`.

    Returns (armored secret key, short key id), or None after printing `FAILED at key`.
    """
    if not shutil.which("gpg"):
        print("release dry run needs gpg on the path", file=sys.stderr, flush=True)
        print("release dry run FAILED at key", flush=True)
        return None
    base = ["gpg", "--homedir", str(home), "--no-tty", "--batch", "--pinentry-mode", "loopback", "--passphrase", passphrase]
    generate = [*base, "--quick-generate-key", "ocx dry run <dry-run@invalid>", "rsa3072", "sign", "never"]
    if stage("key", generate, child_env(os.environ, dry_run=True)) != 0:
        return None
    secret = subprocess.run([*base, "--armor", "--export-secret-keys"], capture_output=True, check=False)
    listing = subprocess.run([*base, "--list-secret-keys", "--with-colons"], capture_output=True, text=True, check=False)
    fingerprints = [line.split(":")[9] for line in listing.stdout.splitlines() if line.startswith("fpr:")]
    if secret.returncode != 0 or not secret.stdout.strip() or not fingerprints:
        print("gpg exported no secret key", flush=True)
        print("release dry run FAILED at key", flush=True)
        return None
    return secret.stdout.decode(), fingerprints[0][-8:]


def cache_leaks(root: Path, needles: list[str]) -> list[Path]:
    """Return the files of the configuration caches below `root` that hold one of the non-empty `needles`."""
    found = []
    for cache in (*root.glob(".gradle/configuration-cache"), *root.glob("*/.gradle/configuration-cache")):
        for path in cache.rglob("*"):
            if path.is_file() and any(needle.encode() in path.read_bytes() for needle in needles if needle):
                found.append(path)
    return found


def dry_run(root: Path, base: Mapping[str, str] = os.environ) -> int:
    """Run every stage of a release with a throwaway key and upload nothing; the stages stop at the first failure."""
    for name in sorted(base):
        if name.startswith(SECRET_PREFIXES):
            print(f"release dry run refuses to run with {name} in the environment", file=sys.stderr)
            return 1
    # gpg-agent sockets live in the key home; /tmp keeps the path below the socket length limit.
    home = Path(tempfile.mkdtemp(prefix="release-key-", dir="/tmp" if Path("/tmp").is_dir() else None))
    passphrase = secrets.token_hex(16)
    try:
        home.chmod(0o700)
        made = throwaway_key(home, passphrase)
        if made is None:
            return 1
        secret, key_id = made
        status = bundle(root, {**base, SIGNING_KEY: secret, SIGNING_KEY_ID: key_id, SIGNING_KEY_PASSWORD: passphrase}, dry_run=True)
    finally:
        subprocess.run(["gpgconf", "--homedir", str(home), "--kill", "all"], capture_output=True, check=False)
        shutil.rmtree(home, ignore_errors=True)
    if status != 0:
        return 1
    # The key and its passphrase must never reach a configuration cache entry (a signed run uses no cache).
    leaks = cache_leaks(root, [secret.splitlines()[0], passphrase])
    print("release dry run: configuration cache ok" if not leaks else f"release dry run FAILED at configuration cache: {leaks[0]}", flush=True)
    if leaks:
        return 1
    env = {k: v for k, v in child_env(base, dry_run=True).items() if not k.startswith(SIGNING_PREFIX)}
    if stage("plugin portal", gradle_command([PORTAL_TASK], root), env, root) != 0:
        return 1
    if stage("reproducible", [sys.executable, str(REPRO_CHECK), "--against", str(staging_dir(root))], env, root) != 0:
        return 1
    print(PASSED, flush=True)
    return 0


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
    return dry_run(root)


if __name__ == "__main__":
    sys.exit(main())
