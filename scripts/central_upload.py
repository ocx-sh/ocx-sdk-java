#!/usr/bin/env python3
"""Upload a bundle to the Central Portal and wait for its state (contract C-506; delivered by pipeline P2).

Usage:
  central_upload.py upload --bundle FILE --name NAME [--publishing-type AUTOMATIC|USER_MANAGED]
                           [--base-url URL] [--poll-seconds N] [--timeout-seconds N]

Reads `CENTRAL_PORTAL_USERNAME` and `CENTRAL_PORTAL_PASSWORD` from the environment. It posts the bundle once, never
retried, and polls the deployment status (C-514): `PUBLISHED` exits 0 with the last line `published`, `FAILED` and a
timeout exit 1, and `VALIDATED` under `USER_MANAGED` exits 0 with the last line `validated, not published`.
Exit status: 0 clean, 1 findings, 2 usage. Until P2 lands every command prints `not implemented: P2` on stderr and
exits 1.

Publisher API read on 2026-12-18 from https://central.sonatype.org/publish/publish-portal-api/ (the Portal's
`central.sonatype.com/api-doc` page is a script-rendered viewer and was not readable): `POST /api/v1/publisher/upload`
with multipart part `bundle` and query `name`, `publishingType`; `POST /api/v1/publisher/status?id=`; bearer token is
base64 of `username:password`; states PENDING, VALIDATING, VALIDATED, PUBLISHING, PUBLISHED, FAILED; upload answers 201.
"""
from __future__ import annotations

import argparse
import sys
from collections.abc import Callable
from pathlib import Path

NOT_IMPLEMENTED = "not implemented: P2"
DEFAULT_BASE_URL = "https://central.sonatype.com/api/v1/publisher"


def bearer_token(username: str, password: str) -> str:
    """Return the bearer token of the Portal: base64 of `username:password`."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def post_bundle(base_url: str, token: str, bundle: Path, name: str, publishing_type: str) -> str:
    """Post the bundle once and return the deployment id."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def poll_status(
    base_url: str,
    token: str,
    deployment_id: str,
    publishing_type: str,
    poll_seconds: float,
    timeout_seconds: float,
    clock: Callable[[], float],
    sleep: Callable[[float], None],
) -> tuple[int, list[str]]:
    """Poll until a final state and return (exit status, output lines); the clock and sleep are parameters."""
    raise NotImplementedError(NOT_IMPLEMENTED)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="central_upload.py", description="Upload a bundle to the Central Portal.")
    commands = parser.add_subparsers(dest="command", required=True)
    upload = commands.add_parser("upload", help="post the bundle and wait for its state")
    upload.add_argument("--bundle", type=Path, required=True)
    upload.add_argument("--name", required=True)
    upload.add_argument("--publishing-type", choices=["AUTOMATIC", "USER_MANAGED"], default="USER_MANAGED")
    upload.add_argument("--base-url", default=DEFAULT_BASE_URL)
    upload.add_argument("--poll-seconds", type=float, default=10.0)
    upload.add_argument("--timeout-seconds", type=float, default=3600.0)
    return parser


def main(argv: list[str] | None = None) -> int:
    build_parser().parse_args(argv)
    print(NOT_IMPLEMENTED, file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
