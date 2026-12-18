import shutil
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

NAMES = [
    "verify", "ci:lint", "ci:test", "ci:build", "ci:docs", "ci:deep",
    "setup", "hooks:install", "lock:check", "grim:check", "secrets", "baseline:check", "release:prepare", "copier:update",
    "gradle:run", "gradle:format", "gradle:lock", "gradle:wrapper-check", "scripts:test", "scripts:records",
    "gradle:test-deep", "test:windows", "docs:check", "gates:prove",
    "scripts:structure",
]

# The tasks of the generated layer (C-172): the five that ci:lint runs after its T1 content, the two siblings of the
# generator and the binding runner that ci:test runs after test:basic.
T3_NAMES = [
    "sdkgen:generate", "sdkgen:check", "sdkgen:corpus-check", "sdkgen:additive-proof",
    "lint:wrap", "publish:check-metadata", "test:basic", "test:binary", "test:integration",
]


def listed_names():
    out = subprocess.run(["task", "--list-all", "--color=false"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
    return {line.split()[1].rstrip(":") for line in out.splitlines() if line.startswith("* ")}


@unittest.skipUnless(shutil.which("task"), "task is not installed")
class TaskSurface(unittest.TestCase):
    def test_task_list_all_names_every_root_task(self):
        listed = listed_names()
        self.assertEqual([n for n in NAMES if n not in listed], [])

    def test_task_list_all_names_every_t3_task(self):
        listed = listed_names()
        self.assertEqual([n for n in T3_NAMES if n not in listed], [])

    def test_ci_lint_and_ci_test_run_the_t3_tasks_in_order(self):
        for name, wanted in (
            ("ci:lint", ["sdkgen:check", "sdkgen:corpus-check", "lint:wrap", "publish:check-metadata", "sdkgen:additive-proof"]),
            ("ci:test", ["test:basic", "test:integration"]),
        ):
            out = subprocess.run(["task", "--summary", name, "--color=false"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
            commands = [line.strip().removeprefix("- Task: ") for line in out.splitlines() if line.strip().startswith("- Task: ")]
            positions = [commands.index(task) for task in wanted]
            self.assertEqual(positions, sorted(positions), f"{name} runs {commands}")

    def test_ci_docs_summary_names_lighthouse(self):
        out = subprocess.run(["task", "--summary", "ci:docs", "--color=false"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
        self.assertIn("lighthouse", out.lower())


if __name__ == "__main__":
    unittest.main()
