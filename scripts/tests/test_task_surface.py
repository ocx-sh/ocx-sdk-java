import os
import platform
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

# The tasks of the hand layer (C-258): the two gates ci:lint runs after its T3 content.
T4_NAMES = ["lint:knobs", "lint:err"]

# The tasks of the Gradle plugin (C-355): ci:lint, ci:test and ci:deep run them after their T4 content.
T5_NAMES = [
    "plugin:dists", "plugin:warm", "plugin:matrix-check", "plugin:matrix-refresh",
    "plugin:functional", "plugin:functional-deep", "plugin:check-publication",
]

# The release tasks (C-507): ci:lint runs check-bundle last, ci:deep runs dry-run before gates:prove.
T7_NAMES = [
    "release:bump-files", "release:validate", "release:check-tag", "release:check-bundle", "release:dry-run",
    "release:verify", "release:bundle", "release:publish-central", "release:publish-plugin",
]

# The tasks of the docs site (C-416) and the example tests that ci:test runs for them.
T6_NAMES = [
    "docs:check", "docs:install", "docs:build", "docs:links", "docs:lighthouse", "docs:examples", "docs:bridge",
    "docs:inventory", "docs:sources", "docs:serve", "docs:clean", "docs:record", "docs:render", "test:docs",
]

# The tasks of the API data: ci:lint runs api:test and api:check after sdkgen:check.
API_NAMES = ["api:generate", "api:check", "api:test"]

# What ci:docs runs, in order (C-416); a recorder is never part of a gate (C-413).
CI_DOCS = ["docs:check", "docs:sources", "docs:inventory", "docs:bridge", "docs:build", "docs:links", "docs:lighthouse"]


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

    def test_task_list_all_names_every_api_task(self):
        listed = listed_names()
        self.assertEqual([n for n in API_NAMES if n not in listed], [])

    def test_task_list_all_names_every_t4_task(self):
        # ev-t4-tasks
        listed = listed_names()
        self.assertEqual([n for n in T4_NAMES if n not in listed], [])

    def test_task_list_all_names_every_t5_task(self):
        # ev-t5-tasks
        listed = listed_names()
        self.assertEqual([n for n in T5_NAMES if n not in listed], [])

    def test_task_list_all_names_every_release_task(self):
        listed = listed_names()
        self.assertEqual([n for n in T7_NAMES if n not in listed], [])
        self.assertEqual(sorted(n for n in listed if n.startswith("release:") and n not in T7_NAMES + ["release:prepare"]), [])

    def test_ci_lint_ends_with_the_bundle_check_and_ci_deep_runs_the_dry_run_before_the_gate_proof(self):
        lint = self.summary_commands("ci:lint")
        self.assertEqual(lint[-1], "release:check-bundle", f"ci:lint runs {lint}")
        deep = self.summary_commands("ci:deep")
        wanted = ["gradle:test-deep", "plugin:functional-deep", "release:dry-run", "gates:prove"]
        self.assertEqual([c for c in wanted if c not in deep], [], f"ci:deep runs {deep}")
        positions = [deep.index(task) for task in wanted]
        self.assertEqual(positions, sorted(positions), f"ci:deep runs {deep}")
        block = (ROOT / "taskfile.yml").read_text().split("  ci:deep:")[1]
        self.assertIn("defer:", block)
        self.assertIn("junit_collect.py", block)
        self.assertLess(block.index("defer:"), block.index("gradle:test-deep"))

    def test_the_tasks_that_run_the_site_node_code_install_the_site_first(self):
        """A clean clone has no site/node_modules: docs:sources and the gate proof must not rely on an earlier task."""
        out = subprocess.run(["task", "--summary", "docs:sources", "--color=false"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
        self.assertRegex(out, r"dependencies:\s*\n\s*- docs:install")
        gates = (ROOT / "taskfiles/gates.taskfile.yml").read_text(encoding="utf-8")
        head, linux = gates.split("  prove-linux:", 1)
        self.assertIn("task: prove-linux", head)
        self.assertIn("platforms: [linux]", linux)
        self.assertLess(linux.index("task: :docs:install"), linux.index("scripts/gate_proof.py"))

    def test_no_task_call_carries_a_platform_filter(self):
        """Task ignores `platforms` on a `- task:` call and runs the call on every system: the filter belongs on the called task."""
        bad = []
        for path in [ROOT / "taskfile.yml", *sorted((ROOT / "taskfiles").glob("*.yml"))]:
            lines = path.read_text(encoding="utf-8").splitlines()
            for at, line in enumerate(lines):
                if not line.lstrip().startswith("- task:"):
                    continue
                indent = len(line) - len(line.lstrip())
                for more in lines[at + 1:]:
                    if more.strip() and len(more) - len(more.lstrip()) <= indent:
                        break
                    if more.strip().startswith("platforms:"):
                        bad.append(f"{path.name}:{at + 1}")
        self.assertEqual(bad, [])

    def test_release_verify_runs_the_pr_gate_then_the_dry_run(self):
        self.assertEqual(self.summary_commands("release:verify"), ["verify", "release:dry-run"])

    def summary_commands(self, name):
        out = subprocess.run(["task", "--summary", name, "--color=false"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
        return [line.strip().removeprefix("- Task: ") for line in out.splitlines() if line.strip().startswith("- Task: ")]

    def test_ci_lint_runs_the_t4_gates_after_the_t3_content_and_ci_deep_runs_the_integration_tier_after_the_deep_tests(self):
        for name, wanted in (
            ("ci:lint", ["sdkgen:additive-proof", "lint:knobs", "lint:err"]),
            ("ci:deep", ["gradle:test-deep", "test:integration", "gates:prove"]),
        ):
            commands = self.summary_commands(name)
            self.assertEqual([c for c in wanted if c not in commands], [], f"{name} runs {commands}")
            positions = [commands.index(task) for task in wanted]
            self.assertEqual(positions, sorted(positions), f"{name} runs {commands}")

    def test_the_gates_run_the_plugin_tasks_after_their_earlier_content(self):
        for name, wanted in (
            ("ci:lint", ["lint:err", "plugin:matrix-check", "plugin:check-publication"]),
            ("ci:test", ["test:basic", "test:integration", "plugin:functional"]),
            ("ci:deep", ["test:integration", "plugin:functional-deep", "gates:prove"]),
        ):
            commands = self.summary_commands(name)
            self.assertEqual([c for c in wanted if c not in commands], [], f"{name} runs {commands}")
            positions = [commands.index(task) for task in wanted]
            self.assertEqual(positions, sorted(positions), f"{name} runs {commands}")

    def test_ci_lint_and_ci_test_run_the_t3_tasks_in_order(self):
        for name, wanted in (
            ("ci:lint", ["sdkgen:check", "sdkgen:corpus-check", "lint:wrap", "publish:check-metadata", "sdkgen:additive-proof"]),
            ("ci:test", ["test:basic", "test:integration"]),
        ):
            out = subprocess.run(["task", "--summary", name, "--color=false"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
            commands = [line.strip().removeprefix("- Task: ") for line in out.splitlines() if line.strip().startswith("- Task: ")]
            positions = [commands.index(task) for task in wanted]
            self.assertEqual(positions, sorted(positions), f"{name} runs {commands}")

    def test_plugin_dists_takes_the_os_and_tier_from_the_command_line(self):
        def command(*args, env=None):
            return subprocess.run(
                ["task", "--dry", "plugin:dists", *args, "--color=false"], cwd=ROOT, capture_output=True, text=True, check=True,
                env={**os.environ, **(env or {})},
            ).stderr
        self.assertIn("--os macos --tier deep", command("OS=macos", "TIER=deep"))
        host = {"linux": "linux", "darwin": "macos", "windows": "windows"}[platform.system().lower()]
        self.assertIn(f"--os {host} --tier basic", command())
        self.assertIn(f"--os {host} --tier deep", command("TIER=deep"))
        # Windows sets OS=Windows_NT in every shell; it is not a matrix name and must not reach the script.
        self.assertIn(f"--os {host} --tier basic", command(env={"OS": "Windows_NT"}))
        self.assertIn("--os macos --tier basic", command("OS=macos", env={"OS": "Windows_NT"}))

    def test_ci_docs_summary_names_lighthouse(self):
        out = subprocess.run(["task", "--summary", "ci:docs", "--color=false"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
        self.assertIn("lighthouse", out.lower())

    def test_task_list_all_names_every_t6_task(self):
        # C-416
        listed = listed_names()
        self.assertEqual([n for n in T6_NAMES if n not in listed], [])

    def test_ci_docs_runs_the_docs_gates_in_order_and_no_recorder(self):
        commands = self.summary_commands("ci:docs")
        self.assertEqual([c for c in CI_DOCS if c not in commands], [], f"ci:docs runs {commands}")
        positions = [commands.index(task) for task in CI_DOCS]
        self.assertEqual(positions, sorted(positions), f"ci:docs runs {commands}")
        self.assertEqual([c for c in commands if c in ("docs:record", "docs:render")], [], f"ci:docs runs {commands}")

    def test_ci_test_runs_the_example_tests_after_the_plugin_tests(self):
        commands = self.summary_commands("ci:test")
        self.assertIn("test:docs", commands, f"ci:test runs {commands}")
        self.assertGreater(commands.index("test:docs"), commands.index("plugin:functional"))


if __name__ == "__main__":
    unittest.main()
