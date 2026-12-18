"""The release hooks of the baseline (C-516, S-516): `release:bump-files` and `release:validate` over a scratch repository.

The fixture repository holds a copy of the release task file, a minimal taskfile.yml and the gate script. The test never
runs `release:prepare`: it needs `gh` and a green deep tier.
"""
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
PROPS = (
    "# header\nversion=0.1.0\nocx-sdk.api-baseline=\nocx-gradle-plugin.api-baseline=\nother.key=value\n"
)
CHANGELOG = "# Changelog\n\n## [9.9.9] - 2026-01-01\n\n- next\n"
TASKFILE = """version: '3'
vars:
  PYTHON: python3
includes:
  release:
    taskfile: taskfiles/release.taskfile.yml
tasks:
  verify:
    cmds:
      - 'true'
"""
ENV = {"GIT_CONFIG_GLOBAL": "/dev/null", "GIT_CONFIG_SYSTEM": "/dev/null", "PATH": "/usr/bin:/bin:/usr/local/bin"}


def git(root, *args):
    return subprocess.run(["git", "-C", str(root), "-c", "user.name=t", "-c", "user.email=t@t", *args],
                          check=True, capture_output=True, text=True, env=ENV).stdout


@unittest.skipUnless(shutil.which("task"), "task is not installed")
class ReleaseHooks(unittest.TestCase):
    def fixture(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        git(root, "init", "-q")
        (root / "taskfiles").mkdir()
        (root / "scripts").mkdir()
        (root / "gradle.properties").write_text(PROPS)
        (root / "CHANGELOG.md").write_text(CHANGELOG)
        (root / "taskfile.yml").write_text(TASKFILE)
        shutil.copy(REPO / "taskfiles" / "release.taskfile.yml", root / "taskfiles" / "release.taskfile.yml")
        shutil.copy(REPO / "scripts" / "version_gate.py", root / "scripts" / "version_gate.py")
        git(root, "add", ".")
        git(root, "commit", "-q", "-m", "init")
        return root

    def task(self, root, name, version="9.9.9"):
        return subprocess.run(["task", name, f"VERSION={version}"], cwd=root, capture_output=True,
                              text=True, env={**ENV, "NO_COLOR": "1"})

    def test_bump_files_changes_only_the_version_line(self):  # S-516
        root = self.fixture()
        done = self.task(root, "release:bump-files")
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertEqual((root / "gradle.properties").read_text(), PROPS.replace("version=0.1.0", "version=9.9.9"))
        self.assertEqual(git(root, "diff", "--name-only").split(), ["gradle.properties"])
        self.assertEqual(git(root, "diff", "--numstat").split()[:2], ["1", "1"])

    def test_validate_passes_after_bump(self):
        root = self.fixture()
        self.assertEqual(self.task(root, "release:bump-files").returncode, 0)
        done = self.task(root, "release:validate")
        self.assertEqual(done.returncode, 0, done.stderr)

    def test_validate_fails_on_a_stale_version(self):  # S-516
        done = self.task(self.fixture(), "release:validate")
        self.assertNotEqual(done.returncode, 0)
        self.assertIn("version=0.1.0", done.stderr)
        self.assertIn("9.9.9", done.stderr)


if __name__ == "__main__":
    unittest.main()
