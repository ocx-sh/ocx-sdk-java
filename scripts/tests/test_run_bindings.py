"""Contract tests for scripts/run_bindings.py (C-167, ev-t3-binding), over fixture ocx.toml files and a fake gradle_run.py."""
import contextlib
import io
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import run_bindings  # noqa: E402

TOML = """\
[group.test.tools]
ocx = "ocx.sh/ocx/cli:0.7.0-canary_20261217191837"
ocx-previous = "ocx.sh/ocx/cli:0.6.8_20261115222333"
temurin-25 = "ocx.sh/adoptium/temurin:25.0.5"
"""
FAKE_GRADLE = """\
import json, os, sys
names = ("OCX_SDK_TEST_BINARY", "OCX_SDK_TEST_EXPECT", "OCX_SDK_TEST_CORE", "OCX_BINARY_PIN")
with open(os.path.join(os.path.dirname(__file__), "calls.jsonl"), "a") as log:
    log.write(json.dumps({"argv": sys.argv[1:], "env": {k: os.environ.get(k) for k in names}}) + "\\n")
sys.exit(int(os.environ.get("FAKE_EXIT", "0")))
"""


class Environment(unittest.TestCase):
    def test_run_bindings_sets_the_three_variables(self):
        env = run_bindings.environment({"PATH": "/usr/bin"}, "/b/ocx", "refuse", "0.7.0")
        self.assertEqual(env["OCX_SDK_TEST_BINARY"], "/b/ocx")
        self.assertEqual(env["OCX_SDK_TEST_EXPECT"], "refuse")
        self.assertEqual(env["OCX_SDK_TEST_CORE"], "0.7.0")

    def test_a_refused_binding_changes_neither_path_nor_the_pin(self):
        env = run_bindings.environment({"PATH": "/usr/bin"}, "/b/ocx", "refuse", "0.7.0")
        self.assertEqual(env["PATH"], "/usr/bin")
        self.assertNotIn("OCX_BINARY_PIN", env)

    def test_an_accepted_binding_leads_path_and_pins_the_binary(self):
        env = run_bindings.environment({"PATH": "/usr/bin"}, "/b/ocx", "accept", "0.7.0")
        self.assertEqual(env["PATH"], os.pathsep.join([str(Path("/b/ocx").parent), "/usr/bin"]))
        self.assertEqual(env["OCX_BINARY_PIN"], "/b/ocx")


class Main(unittest.TestCase):
    def root(self, toml: str = TOML) -> Path:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        (root / "scripts").mkdir()
        (root / "scripts" / "gradle_run.py").write_text(FAKE_GRADLE)
        (root / "ocx.toml").write_text(toml)
        (root / "gradle.properties").write_text("ocx-sdk.tested-ocx=0.7.0\n")
        return root

    def run_main(self, root: Path, collected: list | None = None, exit_code: str = "0") -> tuple[int, str]:
        out = io.StringIO()
        collect = lambda argv: (collected if collected is not None else []).append(argv) or 0
        # An outer `ocx exec` leaves its own pin in the environment; the tests start without it.
        env = {k: v for k, v in os.environ.items() if k != "OCX_BINARY_PIN"} | {"FAKE_EXIT": exit_code}
        with mock.patch.dict(os.environ, env, clear=True), contextlib.redirect_stdout(out), contextlib.redirect_stderr(io.StringIO()):
            code = run_bindings.main([], root, binary_for=lambda task, binding: f"/store/{binding}/ocx", collect=collect)
        return code, out.getvalue()

    def calls(self, root: Path) -> list[dict]:
        return [json.loads(line) for line in (root / "scripts" / "calls.jsonl").read_text().splitlines()]

    def test_each_binding_runs_the_real_binary_test_on_leg_25_with_its_variables(self):
        root = self.root()
        code, _ = self.run_main(root)
        self.assertEqual(code, 0)
        calls = self.calls(root)
        self.assertEqual([c["argv"] for c in calls], [["--legs", "25", ":ocx-sdk:realBinaryTest"]] * 2)
        self.assertEqual(
            [(c["env"]["OCX_SDK_TEST_BINARY"], c["env"]["OCX_SDK_TEST_EXPECT"], c["env"]["OCX_SDK_TEST_CORE"]) for c in calls],
            [("/store/ocx/ocx", "accept", "0.7.0"), ("/store/ocx-previous/ocx", "refuse", "0.7.0")],
        )
        self.assertEqual([c["env"]["OCX_BINARY_PIN"] for c in calls], ["/store/ocx/ocx", None])

    def test_the_junit_files_of_each_run_are_collected_flat_under_a_name_of_the_binding(self):
        root, collected = self.root(), []
        (root / run_bindings.RESULTS).mkdir(parents=True)
        (root / "ocx-sdk" / "build" / "test-results" / "test").mkdir()
        with contextlib.redirect_stdout(io.StringIO()):
            run_bindings.main([], root, binary_for=lambda task, binding: f"/store/{binding}/ocx", collect=lambda argv: collected.append(argv[1]) or 0)
        junit = str(root / "target" / "reports" / "junit")
        self.assertEqual(collected, [junit, junit])

    def test_each_run_is_collected_before_the_next_run_starts_and_from_an_emptied_results_directory(self):
        root = self.root()
        results = root / run_bindings.RESULTS
        events = []

        def collect(argv):
            staged = next((Path(argv[0]) / run_bindings.RESULTS.parent).glob("realBinaryTest-*"))
            events.append(("collect", staged.name, sorted(p.name for p in staged.glob("*"))))
            return 0

        def gradle_writes_the_results(*args, **kwargs):
            events.append(("run", sorted(p.name for p in results.glob("*"))))
            results.mkdir(parents=True, exist_ok=True)
            (results / f"TEST-{len(events)}.xml").write_text("<testsuite/>")
            (results.parent / "test").mkdir(exist_ok=True)
            (results.parent / "test" / "TEST-other.xml").write_text("<testsuite/>")
            return subprocess.CompletedProcess([], 0)

        results.mkdir(parents=True)
        (results / "TEST-stale.xml").write_text("<testsuite/>")
        with mock.patch.object(run_bindings.subprocess, "run", gradle_writes_the_results), contextlib.redirect_stdout(io.StringIO()):
            run_bindings.main([], root, binary_for=lambda task, binding: f"/store/{binding}/ocx", collect=collect)
        self.assertEqual(
            events,
            [("run", []), ("collect", "realBinaryTest-ocx", ["TEST-1.xml"]), ("run", []), ("collect", "realBinaryTest-ocx-previous", ["TEST-3.xml"])],
        )

    def test_a_failing_run_exits_1_and_still_collects_every_binding(self):
        root, collected = self.root(), []
        code, _ = self.run_main(root, collected, exit_code="3")
        self.assertEqual(code, 1)
        self.assertEqual(len(self.calls(root)), 2)
        self.assertEqual(len(collected), 2)

    def test_a_run_that_is_interrupted_is_still_collected(self):
        root, collected = self.root(), []
        with mock.patch.object(run_bindings.subprocess, "run", side_effect=KeyboardInterrupt), contextlib.redirect_stdout(io.StringIO()):
            with self.assertRaises(KeyboardInterrupt):
                run_bindings.main([], root, binary_for=lambda *_: "/x", collect=lambda argv: collected.append(argv) or 0)
        self.assertEqual(len(collected), 1)

    def test_a_plan_without_a_refuse_row_or_an_accept_row_runs_nothing_and_exits_1(self):
        for side, tag in (("refuse", "0.7.0_1"), ("accept", "0.6.0_1")):
            with self.subTest(missing=side):
                root = self.root(f'[group.test.tools]\nocx = "ocx.sh/ocx/cli:{tag}"\nocx-previous = "ocx.sh/ocx/cli:{tag}"\n')
                err = io.StringIO()
                with contextlib.redirect_stderr(err):
                    code = run_bindings.main([], root, binary_for=lambda *_: "/x", collect=lambda argv: 0)
                self.assertEqual(code, 1)
                self.assertEqual(len(err.getvalue().splitlines()), 1)
                self.assertIn(f"no {side} row", err.getvalue())
                self.assertFalse((root / "scripts" / "calls.jsonl").exists())

    def test_no_ocx_cli_binding_exits_1_with_one_line(self):
        root, err = self.root('[group.test.tools]\ntemurin-25 = "ocx.sh/adoptium/temurin:25.0.5"\n'), io.StringIO()
        with contextlib.redirect_stderr(err):
            code = run_bindings.main([], root, binary_for=lambda *_: "/x", collect=lambda argv: 0)
        self.assertEqual(code, 1)
        self.assertEqual(len(err.getvalue().splitlines()), 1)
        self.assertFalse((root / "scripts" / "calls.jsonl").exists())


if __name__ == "__main__":
    unittest.main()
