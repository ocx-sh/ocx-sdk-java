#!/usr/bin/env python3
"""Upload a bundle to the Central Portal and wait for its state (contracts C-506 and C-514).

Usage:
  central_upload.py upload --bundle FILE --name NAME [--publishing-type AUTOMATIC|USER_MANAGED]
                           [--base-url URL] [--poll-seconds N] [--timeout-seconds N]

Reads `CENTRAL_PORTAL_USERNAME` and `CENTRAL_PORTAL_PASSWORD` from the environment. It posts the bundle once, never
retried, and polls the deployment status (C-514): `PUBLISHED` exits 0 with the last line `published`, `FAILED` and a
timeout exit 1, and `VALIDATED` under `USER_MANAGED` exits 0 with the last line `validated, not published`.
A status call retries on a connection error or a 5xx, three attempts in a row. A 401 or 403 on the upload exits 1.
A base URL is accepted only as `https` on exactly `central.sonatype.com`, or on a loopback host for tests; any other
exits 2 before a connection. No request follows a redirect: a 3xx is a failure and the token never reaches a second URL.
`OCX_RELEASE_DRY_RUN=1` refuses with exit 2.
Exit status: 0 clean, 1 findings, 2 usage.

Publisher API read on 2026-12-18 from https://central.sonatype.org/publish/publish-portal-api/ (the Portal's
`central.sonatype.com/api-doc` page is a script-rendered viewer and was not readable): `POST /api/v1/publisher/upload`
with multipart part `bundle` and query `name`, `publishingType`; `POST /api/v1/publisher/status?id=`; bearer token is
base64 of `username:password`; states PENDING, VALIDATING, VALIDATED, PUBLISHING, PUBLISHED, FAILED; upload answers 201.
"""
from __future__ import annotations

import argparse
import base64
import json
import os
import secrets
import sys
import time
import urllib.error
import urllib.request
from collections.abc import Callable
from pathlib import Path
from urllib.parse import quote, urlsplit

DEFAULT_BASE_URL = "https://central.sonatype.com/api/v1/publisher"
STATUS_ATTEMPTS = 3
REQUEST_TIMEOUT_SECONDS = 120
LOOPBACK_HOSTS = ("127.0.0.1", "localhost", "::1")
PORTAL_HOST = "central.sonatype.com"
NOT_VERIFIED = "the namespace or the token is not verified; retrying does not help"


def bearer_token(username: str, password: str) -> str:
    """Return the bearer token of the Portal: base64 of `username:password`."""
    return base64.b64encode(f"{username}:{password}".encode()).decode()


def _connect_host(base_url: str) -> str | None:
    """Return the host name urllib connects to for `base_url` (lower case, no port, no brackets), or None when it cannot tell."""
    try:
        return urlsplit("//" + urllib.request.Request(base_url).host).hostname
    except ValueError:
        return None


def check_base_url(base_url: str) -> str | None:
    """Return a refusal text for a base URL that is neither https on the Portal host nor a loopback host, else None.

    The URL is also refused when urlsplit and urllib could read two different hosts from it: a backslash, whitespace or a control
    character anywhere, user information (`@`) in the netloc, or a host urllib reads differently than urlsplit does.
    """
    parts = urlsplit(base_url)
    host = parts.hostname
    # urlsplit drops tabs and newlines before it parses, so the raw string is scanned, not the parts.
    odd = any(ch == "\\" or ch.isspace() or ord(ch) < 32 or ord(ch) == 127 for ch in base_url)
    if not odd and "@" not in parts.netloc and host == _connect_host(base_url):
        if parts.scheme == "https" and host == PORTAL_HOST:
            return None
        if parts.scheme == "http" and host in LOOPBACK_HOSTS:
            return None
    return (f"base URL must be https on {PORTAL_HOST} (http only on a loopback host): "
            f"{parts.scheme}://{host or ''}")


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    """Refuse every redirect: urllib then raises the 3xx as an HTTPError and the token stays with the first URL."""

    def redirect_request(self, *args, **kwargs):
        return None


_OPENER = urllib.request.build_opener(_NoRedirect)


def multipart_body(bundle: Path) -> tuple[bytes, str]:
    """Build the multipart body of the `bundle` part by hand; return the body and the content type."""
    boundary = "----ocx" + secrets.token_hex(16)
    head = (
        f"--{boundary}\r\n"
        f'Content-Disposition: form-data; name="bundle"; filename="{bundle.name}"\r\n'
        "Content-Type: application/octet-stream\r\n\r\n"
    ).encode()
    tail = f"\r\n--{boundary}--\r\n".encode()
    return head + bundle.read_bytes() + tail, f"multipart/form-data; boundary={boundary}"


def post_bundle(base_url: str, token: str, bundle: Path, name: str, publishing_type: str) -> str:
    """Post the bundle once and return the deployment id.

    Raises PermissionError on a 401 or 403 and RuntimeError on any other failure; it never retries.
    """
    body, content_type = multipart_body(bundle)
    url = f"{base_url.rstrip('/')}/upload?name={quote(name)}&publishingType={quote(publishing_type)}"
    request = urllib.request.Request(
        url, data=body, method="POST", headers={"Authorization": f"Bearer {token}", "Content-Type": content_type}
    )
    try:
        with _OPENER.open(request, timeout=REQUEST_TIMEOUT_SECONDS) as response:
            return response.read().decode().strip()
    except urllib.error.HTTPError as error:
        error.close()
        if error.code in (401, 403):
            raise PermissionError(NOT_VERIFIED) from None
        raise RuntimeError(f"upload failed with HTTP {error.code}") from None
    except (urllib.error.URLError, OSError) as error:
        raise RuntimeError(f"upload failed: {type(error).__name__}") from None


def _status_once(base_url: str, token: str, deployment_id: str) -> dict:
    url = f"{base_url.rstrip('/')}/status?id={quote(deployment_id)}"
    request = urllib.request.Request(url, data=b"", method="POST", headers={"Authorization": f"Bearer {token}"})
    with _OPENER.open(request, timeout=REQUEST_TIMEOUT_SECONDS) as response:
        return json.loads(response.read().decode())


def _status_with_retry(
    base_url: str, token: str, deployment_id: str, poll_seconds: float, sleep: Callable[[float], None]
) -> tuple[dict | None, str]:
    """Return (document, "") or (None, reason) after STATUS_ATTEMPTS failed attempts in a row."""
    reason = ""
    for attempt in range(STATUS_ATTEMPTS):
        try:
            return _status_once(base_url, token, deployment_id), ""
        except urllib.error.HTTPError as error:
            error.close()
            if error.code < 500:
                return None, f"status call failed with HTTP {error.code}"
            reason = f"status call failed with HTTP {error.code}"
        except (urllib.error.URLError, OSError, ValueError) as error:
            reason = f"status call failed: {type(error).__name__}"
        if attempt + 1 < STATUS_ATTEMPTS:
            sleep(poll_seconds)
    return None, reason


def _error_lines(errors: object) -> list[str]:
    if isinstance(errors, dict):
        return [f"{key}: {message}" for key, value in errors.items()
                for message in (value if isinstance(value, list) else [value])]
    if isinstance(errors, list):
        return [str(message) for message in errors]
    return []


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
    start = clock()
    state = "unknown"
    while True:
        document, reason = _status_with_retry(base_url, token, deployment_id, poll_seconds, sleep)
        if document is None:
            return 1, [reason]
        state = str(document.get("deploymentState", "unknown"))
        if state == "PUBLISHED":
            return 0, ["published"]
        if state == "FAILED":
            return 1, ["deployment failed", *_error_lines(document.get("errors"))]
        if state == "VALIDATED" and publishing_type == "USER_MANAGED":
            return 0, ["validated, not published"]
        if clock() - start >= timeout_seconds:
            return 1, [f"timeout: last state {state}"]
        sleep(poll_seconds)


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
    args = build_parser().parse_args(argv)
    if os.environ.get("OCX_RELEASE_DRY_RUN") == "1":
        print("dry run: upload refused", file=sys.stderr)
        return 2
    refusal = check_base_url(args.base_url)
    if refusal:
        print(refusal, file=sys.stderr)
        return 2
    username = os.environ.get("CENTRAL_PORTAL_USERNAME")
    password = os.environ.get("CENTRAL_PORTAL_PASSWORD")
    for key, value in (("CENTRAL_PORTAL_USERNAME", username), ("CENTRAL_PORTAL_PASSWORD", password)):
        if not value:
            print(f"{key} is not set", file=sys.stderr)
            return 2
    if not args.bundle.is_file():
        print(f"bundle not found: {args.bundle}", file=sys.stderr)
        return 2
    token = bearer_token(username, password)
    try:
        deployment_id = post_bundle(args.base_url, token, args.bundle, args.name, args.publishing_type)
    except (PermissionError, RuntimeError) as error:
        print(str(error), file=sys.stderr)
        return 1
    print(f"uploaded: deployment {deployment_id}")
    status, lines = poll_status(
        args.base_url, token, deployment_id, args.publishing_type,
        args.poll_seconds, args.timeout_seconds, time.monotonic, time.sleep,
    )
    print("\n".join(lines), file=sys.stdout if status == 0 else sys.stderr)
    return status


if __name__ == "__main__":
    sys.exit(main())
