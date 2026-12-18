import shutil
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

# Names owned by P3.1 and the baseline include. P3.2 and P3.4 add gradle:test-deep, test:windows,
# docs:check and gates:prove to this list when those tasks land.
NAMES = [
    "verify", "ci:lint", "ci:test", "ci:build", "ci:docs", "ci:deep",
    "setup", "hooks:install", "lock:check", "grim:check", "secrets", "baseline:check", "release:prepare", "copier:update",
    "gradle:run", "gradle:format", "gradle:lock", "gradle:wrapper-check", "scripts:test", "scripts:records",
    "gradle:test-deep", "test:windows", "docs:check", "gates:prove",
]


@unittest.skipUnless(shutil.which("task"), "task is not installed")
class TaskSurface(unittest.TestCase):
    def test_task_list_all_names_every_root_task(self):
        out = subprocess.run(["task", "--list-all"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
        listed = {line.split()[1].rstrip(":") for line in out.splitlines() if line.startswith("* ")}
        self.assertEqual([n for n in NAMES if n not in listed], [])

    def test_ci_docs_summary_names_lighthouse(self):
        out = subprocess.run(["task", "--summary", "ci:docs"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
        self.assertIn("lighthouse", out.lower())


if __name__ == "__main__":
    unittest.main()
