import os
import shutil
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
WINDIR = r"C:\Users\me\ocx-sdk-java-wintest"


def run(*args: str, **env: str) -> subprocess.CompletedProcess:
    return subprocess.run(["bash", str(SCRIPTS / "wintest.sh"), *args], env={**os.environ, **env}, capture_output=True, text=True)


@unittest.skipUnless(shutil.which("bash"), "bash is required")
class StageGuard(unittest.TestCase):
    def check(self, path: str) -> int:
        return run("--check-stage", path, OCX_WINTEST_DIR="unused").returncode

    def test_a_dedicated_directory_is_accepted(self):
        for path in ("/mnt/c/Users/me/ocx-sdk-java-wintest", "/mnt/d/a/b/wintest/", "/mnt/c/a/b/c/mywintest"):
            self.assertEqual(self.check(path), 0, path)

    def test_a_shallow_or_unnamed_directory_is_refused(self):
        for path in (
            "/mnt/c", "/mnt/c/Users", "/mnt/c/Users/me", "/mnt/c/Users/me/work", "/mnt/c/wintest", "/mnt/c/a/wintest",
            "/mnt/c/a/b/wintest/sub", "/mnt/c/a/../wintest/c", "/home/me/a/b/wintest", "/tmp/a/b/wintest",
        ):
            self.assertEqual(self.check(path), 2, path)


@unittest.skipUnless(shutil.which("bash"), "bash is required")
class Commands(unittest.TestCase):
    def test_the_dry_run_runs_the_scripts_tests_and_gradle_help_through_cmd(self):
        result = run("--dry-run", OCX_WINTEST_DIR=WINDIR)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("python -m unittest discover -s scripts/tests", result.stdout)
        self.assertIn("python scripts/gradle_run.py --legs 25 help", result.stdout)
        self.assertIn("cmd.exe", result.stdout)

    def test_the_stage_is_the_tracked_tree(self):
        self.assertIn("git -C", run("--dry-run", OCX_WINTEST_DIR=WINDIR).stdout)

    def test_a_stray_argument_is_a_usage_error(self):
        self.assertEqual(run("stray", OCX_WINTEST_DIR=WINDIR).returncode, 2)

    def test_an_unset_directory_is_a_usage_error(self):
        env = {k: v for k, v in os.environ.items() if k != "OCX_WINTEST_DIR"}
        result = subprocess.run(["bash", str(SCRIPTS / "wintest.sh")], env=env, capture_output=True, text=True)
        self.assertEqual(result.returncode, 2)


@unittest.skipUnless(shutil.which("bash"), "bash is required")
class Skips(unittest.TestCase):
    def test_a_missing_cmd_exe_is_one_skip_line(self):
        result = run(OCX_WINTEST_DIR=WINDIR, OCX_WINTEST_CMD="/nonexistent/cmd.exe")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.splitlines(), ["skipped: cmd.exe not found"])

    def test_a_windows_host_without_ocx_is_one_skip_line(self):
        with tempfile.TemporaryDirectory() as tmp:
            fake = Path(tmp) / "cmd.exe"
            fake.write_text("#!/bin/sh\nexit 1\n")
            fake.chmod(fake.stat().st_mode | stat.S_IEXEC)
            result = run(OCX_WINTEST_DIR=WINDIR, OCX_WINTEST_CMD=str(fake))
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.splitlines(), ["skipped: ocx not found on the Windows host"])


if __name__ == "__main__":
    unittest.main()
