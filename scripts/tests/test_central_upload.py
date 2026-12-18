"""Contract tests of `scripts/central_upload.py` against the fake Portal (C-514; S-511, S-512, S-513).

The command runs as a subprocess for the exit status and the output. The poll loop runs in process where a test needs a
timeout or a retry count, with a hand-advanced clock and sleep, so no verdict depends on real time.
Run: `python3 -m unittest scripts.tests.test_central_upload`.
"""
from __future__ import annotations

import base64
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from scripts import central_upload
from scripts.tests.fake_portal import FakePortal

SCRIPT = Path(__file__).resolve().parents[1] / "central_upload.py"
USER = "tok-user-7f3a"
PASSWORD = "tok-pass-91bd"


class ManualClock:
    def __init__(self) -> None:
        self.now = 0.0

    def __call__(self) -> float:
        return self.now

    def sleep(self, seconds: float) -> None:
        self.now += seconds


class CentralUploadTest(unittest.TestCase):
    def setUp(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.bundle = Path(tmp.name) / "bundle.zip"
        self.bundle.write_bytes(b"PK-not-a-real-zip")

    def run_cli(self, base_url: str, *extra: str, env: dict | None = None) -> subprocess.CompletedProcess:
        environ = {k: v for k, v in os.environ.items() if not k.startswith(("CENTRAL_PORTAL_", "OCX_RELEASE_"))}
        environ.update({"CENTRAL_PORTAL_USERNAME": USER, "CENTRAL_PORTAL_PASSWORD": PASSWORD})
        environ.update(env or {})
        return subprocess.run(
            [sys.executable, str(SCRIPT), "upload", "--bundle", str(self.bundle), "--name", "ocx-sdk-1.0.0",
             "--base-url", base_url, "--poll-seconds", "0", "--timeout-seconds", "30", *extra],
            capture_output=True, text=True, env=environ, check=False,
        )

    def assert_no_secret(self, *texts: str) -> None:
        token = base64.b64encode(f"{USER}:{PASSWORD}".encode()).decode()
        for text in texts:
            for secret in (USER, PASSWORD, token):
                self.assertNotIn(secret, text)

    def test_automatic_published_exits_zero_with_one_upload(self) -> None:
        with FakePortal(USER, PASSWORD, [("VALIDATING", None), ("PUBLISHING", None), ("PUBLISHED", None)]) as portal:
            done = self.run_cli(portal.base_url, "--publishing-type", "AUTOMATIC")
            uploads = portal.posts("/upload")
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertEqual(done.stdout.strip().splitlines()[-1], "published")
        self.assertEqual(len(uploads), 1)
        self.assertTrue(uploads[0]["authorized"])
        self.assertTrue(uploads[0]["has_bundle_field"])
        self.assertEqual(uploads[0]["query"]["name"], ["ocx-sdk-1.0.0"])
        self.assertEqual(uploads[0]["query"]["publishingType"], ["AUTOMATIC"])
        self.assert_no_secret(done.stdout, done.stderr)

    def test_failed_prints_errors_one_per_line(self) -> None:
        errors = {"pkg/a.pom": ["missing sources", "bad signature"]}
        with FakePortal(USER, PASSWORD, [("VALIDATING", None), ("FAILED", errors)]) as portal:
            done = self.run_cli(portal.base_url)
        self.assertEqual(done.returncode, 1)
        lines = (done.stdout + done.stderr).splitlines()
        self.assertTrue(any("missing sources" in line for line in lines))
        self.assertTrue(any("bad signature" in line for line in lines))
        self.assertNotEqual(next(l for l in lines if "missing sources" in l), next(l for l in lines if "bad signature" in l))
        self.assert_no_secret(done.stdout, done.stderr)

    def test_user_managed_validated_exits_zero(self) -> None:
        with FakePortal(USER, PASSWORD, [("PENDING", None), ("VALIDATED", None)]) as portal:
            done = self.run_cli(portal.base_url, "--publishing-type", "USER_MANAGED")
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertEqual(done.stdout.strip().splitlines()[-1], "validated, not published")

    def test_401_and_403_exit_one_after_one_request(self) -> None:
        for code in (401, 403):
            with self.subTest(code=code), FakePortal(USER, PASSWORD) as portal:
                portal.upload_status = code
                done = self.run_cli(portal.base_url)
                self.assertEqual(done.returncode, 1)
                self.assertIn("namespace", done.stdout + done.stderr)
                self.assertIn("retrying does not help", done.stdout + done.stderr)
                self.assertEqual(len(portal.requests), 1)
                self.assert_no_secret(done.stdout, done.stderr)

    def test_connection_reset_on_upload_is_not_retried(self) -> None:
        with FakePortal(USER, PASSWORD) as portal:
            portal.reset_upload = True
            done = self.run_cli(portal.base_url)
            count = len(portal.posts("/upload"))
        self.assertEqual(done.returncode, 1)
        self.assertEqual(count, 1)

    def test_status_5xx_is_retried_then_fails_with_the_code(self) -> None:
        with FakePortal(USER, PASSWORD) as portal:
            portal.status_errors = [503, 503, 503, 503, 503]
            clock = ManualClock()
            status, lines = central_upload.poll_status(
                portal.base_url, portal.token, "dep-0001", "USER_MANAGED", 5.0, 600.0, clock, clock.sleep
            )
            polls = len(portal.posts("/status"))
        self.assertEqual(status, 1)
        self.assertEqual(polls, 3)
        self.assertIn("503", "\n".join(lines))

    def test_status_5xx_then_success_recovers(self) -> None:
        with FakePortal(USER, PASSWORD, [("PUBLISHED", None)]) as portal:
            portal.status_errors = [502, 500]
            clock = ManualClock()
            status, lines = central_upload.poll_status(
                portal.base_url, portal.token, "dep-0001", "AUTOMATIC", 5.0, 600.0, clock, clock.sleep
            )
        self.assertEqual(status, 0)
        self.assertEqual(lines[-1], "published")

    def test_timeout_exits_one_naming_the_last_state(self) -> None:
        with FakePortal(USER, PASSWORD, [("VALIDATING", None)]) as portal:
            clock = ManualClock()
            status, lines = central_upload.poll_status(
                portal.base_url, portal.token, "dep-0001", "USER_MANAGED", 10.0, 60.0, clock, clock.sleep
            )
            polls = len(portal.posts("/status"))
        self.assertEqual(status, 1)
        self.assertIn("VALIDATING", "\n".join(lines))
        self.assertGreaterEqual(polls, 2)

    def test_non_https_non_loopback_base_url_exits_two(self) -> None:
        done = self.run_cli("http://portal.example.invalid/api/v1/publisher")
        self.assertEqual(done.returncode, 2)
        self.assertIn("https", done.stdout + done.stderr)

    def test_dry_run_refuses_without_a_request(self) -> None:
        with FakePortal(USER, PASSWORD) as portal:
            done = self.run_cli(portal.base_url, env={"OCX_RELEASE_DRY_RUN": "1"})
            count = len(portal.requests)
        self.assertEqual(done.returncode, 2)
        self.assertIn("dry run: upload refused", done.stdout + done.stderr)
        self.assertEqual(count, 0)

    def test_missing_credential_exits_two_naming_it(self) -> None:
        for name in ("CENTRAL_PORTAL_USERNAME", "CENTRAL_PORTAL_PASSWORD"):
            with self.subTest(name=name), FakePortal(USER, PASSWORD) as portal:
                environ = {k: v for k, v in os.environ.items() if not k.startswith(("CENTRAL_PORTAL_", "OCX_RELEASE_"))}
                environ.update({"CENTRAL_PORTAL_USERNAME": USER, "CENTRAL_PORTAL_PASSWORD": PASSWORD})
                del environ[name]
                done = subprocess.run(
                    [sys.executable, str(SCRIPT), "upload", "--bundle", str(self.bundle), "--name", "n",
                     "--base-url", portal.base_url],
                    capture_output=True, text=True, env=environ, check=False,
                )
                self.assertEqual(done.returncode, 2)
                self.assertIn(name, done.stdout + done.stderr)
                self.assertEqual(len(portal.requests), 0)

    def test_automatic_validated_is_not_final(self) -> None:
        with FakePortal(USER, PASSWORD, [("VALIDATED", None), ("PUBLISHING", None), ("PUBLISHED", None)]) as portal:
            done = self.run_cli(portal.base_url, "--publishing-type", "AUTOMATIC")
            polls = len(portal.posts("/status"))
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertEqual(done.stdout.strip().splitlines()[-1], "published")
        self.assertGreaterEqual(polls, 3)

    def test_automatic_validated_then_failed_exits_one(self) -> None:
        with FakePortal(USER, PASSWORD, [("VALIDATED", None), ("FAILED", {"pkg": ["late failure"]})]) as portal:
            done = self.run_cli(portal.base_url, "--publishing-type", "AUTOMATIC")
        self.assertEqual(done.returncode, 1)
        self.assertNotIn("published", done.stdout.splitlines())
        self.assertIn("late failure", done.stderr)

    def test_automatic_stuck_in_validated_times_out(self) -> None:
        with FakePortal(USER, PASSWORD, [("VALIDATED", None)]) as portal:
            clock = ManualClock()
            status, lines = central_upload.poll_status(
                portal.base_url, portal.token, "dep-0001", "AUTOMATIC", 10.0, 60.0, clock, clock.sleep
            )
        self.assertEqual(status, 1)
        self.assertIn("VALIDATED", "\n".join(lines))
        self.assertNotIn("published", lines)

    def test_redirect_on_upload_is_a_failure_and_the_token_goes_nowhere(self) -> None:
        for code in (301, 302, 303, 307, 308):
            with self.subTest(code=code), FakePortal(USER, PASSWORD) as other, FakePortal(USER, PASSWORD) as portal:
                portal.redirect_code = code
                portal.redirect_upload_to = other.base_url + "/upload"
                with self.assertRaises(RuntimeError) as caught:
                    central_upload.post_bundle(portal.base_url, portal.token, self.bundle, "n", "AUTOMATIC")
                self.assertIn(f"HTTP {code}", str(caught.exception))
                self.assertEqual(other.requests, [])
                self.assertEqual(len(portal.requests), 1)

    def test_redirect_on_status_is_a_failure_and_the_token_goes_nowhere(self) -> None:
        for code in (301, 302, 303, 307, 308):
            with self.subTest(code=code), FakePortal(USER, PASSWORD) as other, FakePortal(USER, PASSWORD) as portal:
                portal.redirect_code = code
                portal.redirect_status_to = other.base_url + "/status"
                status, lines = central_upload.poll_status(
                    portal.base_url, portal.token, "dep-0001", "AUTOMATIC", 0.0, 60.0, ManualClock(), lambda _: None
                )
                self.assertEqual(status, 1)
                self.assertIn(f"HTTP {code}", "\n".join(lines))
                self.assertEqual(other.requests, [])
                self.assertEqual(len(portal.posts("/status")), 1)

    def test_redirect_through_the_command_ends_with_exit_one(self) -> None:
        with FakePortal(USER, PASSWORD) as other, FakePortal(USER, PASSWORD) as portal:
            portal.redirect_upload_to = other.base_url + "/upload"
            done = self.run_cli(portal.base_url)
            self.assertEqual(done.returncode, 1)
            self.assertIn("HTTP 302", done.stdout + done.stderr)
            self.assertNotIn("uploaded", done.stdout)
            self.assertEqual(other.requests, [])
            self.assert_no_secret(done.stdout, done.stderr)

    def test_base_url_is_https_on_the_portal_host_or_loopback_only(self) -> None:
        refused = (
            "https://attacker.example.invalid/api/v1/publisher",
            "https://central.sonatype.com.evil.example.invalid/api/v1/publisher",
            "https://central.sonatype.com@evil.example.invalid/api/v1/publisher",
            "https://evilcentral.sonatype.com/api/v1/publisher",
            "http://central.sonatype.com/api/v1/publisher",
            "https://127.0.0.1.evil.example.invalid/api/v1/publisher",
            # urlsplit reads central.sonatype.com from these two, urllib connects to the whole text before the path.
            "https://evil.example.invalid\\@central.sonatype.com/api/v1/publisher",
            "https://evil.example.invalid\t@central.sonatype.com/api/v1/publisher",
            "https://user@central.sonatype.com/api/v1/publisher",
            "https://central.sonatype.com /api/v1/publisher",
            "https://central.sonatype.com\x01/api/v1/publisher",
            # A trailing dot is another name than the exact host; a loopback host is http only.
            "https://central.sonatype.com./api/v1/publisher",
            "https://[::1]/api/v1/publisher",
        )
        for url in refused:
            with self.subTest(url=url):
                self.assertIsNotNone(central_upload.check_base_url(url))
                done = self.run_cli(url)
                self.assertEqual(done.returncode, 2)
                self.assertIn("central.sonatype.com", done.stdout + done.stderr)
                self.assert_no_secret(done.stdout, done.stderr)
        # An upper-case host and a port name the same host (DNS is case-insensitive), so they pass.
        for url in (
            central_upload.DEFAULT_BASE_URL, "http://127.0.0.1:1/x", "http://localhost/x", "http://[::1]:8/x",
            "https://CENTRAL.Sonatype.com/api/v1/publisher", "https://central.sonatype.com:443/api/v1/publisher",
        ):
            with self.subTest(url=url):
                self.assertIsNone(central_upload.check_base_url(url))

    def test_help_holds_no_secret(self) -> None:
        for args in (["--help"], ["upload", "--help"]):
            done = subprocess.run(
                [sys.executable, str(SCRIPT), *args], capture_output=True, text=True, check=False,
                env={**os.environ, "CENTRAL_PORTAL_USERNAME": USER, "CENTRAL_PORTAL_PASSWORD": PASSWORD},
            )
            self.assertEqual(done.returncode, 0)
            self.assertIn("usage", done.stdout)
            self.assert_no_secret(done.stdout, done.stderr)

    def test_failing_runs_and_exceptions_hold_no_secret(self) -> None:
        token = central_upload.bearer_token(USER, PASSWORD)
        for name, setup in (
            ("reset", lambda p: setattr(p, "reset_upload", True)),
            ("http 500", lambda p: setattr(p, "upload_status", 500)),
            ("http 401", lambda p: setattr(p, "upload_status", 401)),
            ("redirect", lambda p: setattr(p, "redirect_upload_to", "http://127.0.0.1:1/x")),
            ("status 5xx", lambda p: setattr(p, "status_errors", [500] * 5)),
        ):
            with self.subTest(name=name), FakePortal(USER, PASSWORD) as portal:
                setup(portal)
                done = self.run_cli(portal.base_url)
                self.assertEqual(done.returncode, 1)
                self.assertTrue(done.stdout + done.stderr)
                self.assert_no_secret(done.stdout, done.stderr)
                if name != "status 5xx":
                    with self.assertRaises((PermissionError, RuntimeError)) as caught:
                        central_upload.post_bundle(portal.base_url, token, self.bundle, "n", "AUTOMATIC")
                    self.assert_no_secret(str(caught.exception), repr(caught.exception))
        refused = self.run_cli("https://attacker.example.invalid/x")
        self.assertEqual(refused.returncode, 2)
        self.assert_no_secret(refused.stdout, refused.stderr)


if __name__ == "__main__":
    unittest.main()
