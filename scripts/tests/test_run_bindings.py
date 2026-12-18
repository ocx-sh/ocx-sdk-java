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
names = ("OCX_SDK_TEST_BINARY", "OCX_SDK_TEST_EXPECT", "OCX_SDK_TEST_CORE", "OCX_BINARY_PIN", "OCX_SDK_TEST_REFUSED_BINARY")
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

    def test_each_binding_runs_the_binary_tiers_on_leg_25_with_its_variables(self):
        root = self.root()
        code, _ = self.run_main(root)
        self.assertEqual(code, 0)
        calls = self.calls(root)
        tiers = ["--legs", "25", ":ocx-sdk:realBinaryTest", ":ocx-sdk:integrationTest"]
        provision = ["--legs", "25", ":ocx-sdk:provisionTest", ":ocx-sdk-consumers:consumerTest"]
        self.assertEqual([c["argv"] for c in calls], [tiers, provision, tiers])
        self.assertEqual(
            [(c["env"]["OCX_SDK_TEST_BINARY"], c["env"]["OCX_SDK_TEST_EXPECT"], c["env"]["OCX_SDK_TEST_CORE"]) for c in calls],
            [("/store/ocx/ocx", "accept", "0.7.0"), ("/store/ocx/ocx", "accept", "0.7.0"), ("/store/ocx-previous/ocx", "refuse", "0.7.0")],
        )
        self.assertEqual([c["env"]["OCX_BINARY_PIN"] for c in calls], ["/store/ocx/ocx", "/store/ocx/ocx", None])

    def test_run_bindings_sets_the_refused_binary_for_the_accepted_binding(self):
        root = self.root()
        self.run_main(root)
        refused = [c["env"]["OCX_SDK_TEST_REFUSED_BINARY"] for c in self.calls(root)]
        # ev-t4-env: only the provision and consumer run sees the refused binding's binary.
        self.assertEqual(refused, [None, "/store/ocx-previous/ocx", None])

    def test_the_junit_files_of_each_run_are_collected_flat_and_named_by_binding_and_task(self):
        root = self.root()

        def collect(argv):
            # junit_collect names its files <module>-<task>.xml; the runner must not leave them in a subdirectory.
            for rel in run_bindings.FIRST_RESULTS + run_bindings.SECOND_RESULTS:
                if (Path(argv[0]) / rel).is_dir():
                    (Path(argv[1]) / f"{rel.parent.parent.parent.name}-{rel.name}.xml").write_text("<testsuites/>")
            return 0

        def gradle_writes_the_results(*args, **kwargs):
            own = run_bindings.FIRST_RESULTS if ":ocx-sdk:realBinaryTest" in args[0] else run_bindings.SECOND_RESULTS
            for rel in own:
                (root / rel).mkdir(parents=True, exist_ok=True)
                (root / rel / "TEST-a.xml").write_text("<testsuite/>")
            return subprocess.CompletedProcess([], 0)

        with mock.patch.object(run_bindings.subprocess, "run", gradle_writes_the_results), contextlib.redirect_stdout(io.StringIO()):
            run_bindings.main([], root, binary_for=lambda task, binding: f"/store/{binding}/ocx", collect=collect)
        junit = root / "target" / "reports" / "junit"
        self.assertEqual(
            sorted(p.name for p in junit.iterdir()),
            sorted(
                f"{binding}-{name}.xml"
                for binding, names in {
                    "ocx": ["ocx-sdk-realBinaryTest", "ocx-sdk-integrationTest", "ocx-sdk-provisionTest", "ocx-sdk-consumers-consumerTest"],
                    "ocx-previous": ["ocx-sdk-realBinaryTest", "ocx-sdk-integrationTest"],
                }.items()
                for name in names
            ),
        )
        self.assertTrue(all(p.is_file() for p in junit.iterdir()))

    def test_each_run_is_collected_before_the_next_run_starts_and_from_emptied_results_directories(self):
        root = self.root()
        events = []

        def collect(argv):
            staged = sorted(p.relative_to(argv[0]).as_posix() for p in Path(argv[0]).glob("**/TEST-*.xml"))
            events.append(("collect", staged))
            return 0

        def gradle_writes_the_results(*args, **kwargs):
            argv = args[0]
            own = run_bindings.FIRST_RESULTS if ":ocx-sdk:realBinaryTest" in argv else run_bindings.SECOND_RESULTS
            events.append(("run", [p.relative_to(root).as_posix() for rel in own for p in (root / rel).glob("*")]))
            for rel in own:
                (root / rel).mkdir(parents=True, exist_ok=True)
                (root / rel / f"TEST-{len(events)}.xml").write_text("<testsuite/>")
            (root / "ocx-sdk" / "build" / "test-results" / "test").mkdir(exist_ok=True)
            (root / "ocx-sdk" / "build" / "test-results" / "test" / "TEST-other.xml").write_text("<testsuite/>")
            return subprocess.CompletedProcess([], 0)

        (root / run_bindings.FIRST_RESULTS[0]).mkdir(parents=True)
        (root / run_bindings.FIRST_RESULTS[0] / "TEST-stale.xml").write_text("<testsuite/>")
        with mock.patch.object(run_bindings.subprocess, "run", gradle_writes_the_results), contextlib.redirect_stdout(io.StringIO()):
            run_bindings.main([], root, binary_for=lambda task, binding: f"/store/{binding}/ocx", collect=collect)
        firsts = sorted(f"{rel.as_posix()}/TEST-1.xml" for rel in run_bindings.FIRST_RESULTS)
        self.assertEqual([e[0] for e in events], ["run", "collect", "run", "collect", "run", "collect"])
        self.assertEqual(events[0][1], [])
        self.assertEqual(events[1][1], firsts)
        self.assertEqual(events[2][1], [])
        self.assertEqual(events[3][1], sorted(f"{rel.as_posix()}/TEST-3.xml" for rel in run_bindings.SECOND_RESULTS))
        self.assertEqual(events[4][1], [])
        self.assertEqual(events[5][1], sorted(f"{rel.as_posix()}/TEST-5.xml" for rel in run_bindings.FIRST_RESULTS))

    def test_the_results_directories_are_gone_after_the_collection_so_a_root_wide_collect_finds_nothing(self):
        root = self.root()

        def gradle_writes_the_results(*args, **kwargs):
            own = run_bindings.FIRST_RESULTS if ":ocx-sdk:realBinaryTest" in args[0] else run_bindings.SECOND_RESULTS
            for rel in own:
                (root / rel).mkdir(parents=True, exist_ok=True)
                (root / rel / "TEST-a.xml").write_text("<testsuite/>")
            return subprocess.CompletedProcess([], 1)

        with mock.patch.object(run_bindings.subprocess, "run", gradle_writes_the_results), contextlib.redirect_stdout(io.StringIO()):
            run_bindings.main([], root, binary_for=lambda task, binding: f"/store/{binding}/ocx", collect=lambda argv: 0)
        self.assertEqual(sorted(root.glob("**/build/test-results/*/TEST-*.xml")), [])

    def test_a_failing_run_exits_1_and_still_collects_every_binding(self):
        root, collected = self.root(), []
        code, _ = self.run_main(root, collected, exit_code="3")
        self.assertEqual(code, 1)
        self.assertEqual(len(self.calls(root)), 3)
        self.assertEqual(len(collected), 3)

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
