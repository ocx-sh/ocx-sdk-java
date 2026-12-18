"""Contract tests for scripts/run_bindings.py (C-167, ev-t3-binding), over fixture ocx.toml files and a fake gradle_run.py."""
import contextlib
import io
import json
import os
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
        self.assertEqual(env["PATH"], os.pathsep.join(["/b", "/usr/bin"]))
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

    def test_the_junit_files_are_collected_once_at_the_end(self):
        collected: list = []
        self.run_main(self.root(), collected)
        self.assertEqual(len(collected), 1)

    def test_a_failing_run_exits_1_and_still_collects(self):
        root, collected = self.root(), []
        code, _ = self.run_main(root, collected, exit_code="3")
        self.assertEqual(code, 1)
        self.assertEqual(len(self.calls(root)), 2)
        self.assertEqual(len(collected), 1)

    def test_no_ocx_cli_binding_exits_1_with_one_line(self):
        root, err = self.root('[group.test.tools]\ntemurin-25 = "ocx.sh/adoptium/temurin:25.0.5"\n'), io.StringIO()
        with contextlib.redirect_stderr(err):
            code = run_bindings.main([], root, binary_for=lambda *_: "/x", collect=lambda argv: 0)
        self.assertEqual(code, 1)
        self.assertEqual(len(err.getvalue().splitlines()), 1)
        self.assertFalse((root / "scripts" / "calls.jsonl").exists())


if __name__ == "__main__":
    unittest.main()
