"""Contract tests for scripts/binding_plan.py (C-167), over two fixture ocx.toml files."""
import contextlib
import io
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import binding_plan  # noqa: E402

TOML = """\
[tools]
task = "ocx.sh/go-task/task:3.53.1"

[group.test.tools]
ocx = "ocx.sh/ocx/cli:0.7.0-canary_20261217191837"
ocx-previous = "ocx.sh/ocx/cli:0.6.8_20261115222333"
temurin-25 = "ocx.sh/adoptium/temurin:25.0.5"
"""
NO_BINDING = """\
[group.test.tools]
temurin-25 = "ocx.sh/adoptium/temurin:25.0.5"
"""
ONLY_ACCEPT = """\
[group.test.tools]
ocx = "ocx.sh/ocx/cli:0.7.0-canary_20261217191837"
ocx-previous = "ocx.sh/ocx/cli:0.7.0_20261115222333"
"""
ONLY_REFUSE = """\
[group.test.tools]
ocx = "ocx.sh/ocx/cli:0.6.9_20261217191837"
ocx-previous = "ocx.sh/ocx/cli:0.6.8_20261115222333"
"""


class BindingPlan(unittest.TestCase):
    def root_with(self, toml: str, tested: str = "0.7.0") -> Path:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        (root / "ocx.toml").write_text(toml)
        (root / "gradle.properties").write_text(f"group=sh.ocx\nocx-sdk.tested-ocx={tested}\n")
        return root

    def test_a_binding_of_the_tested_core_is_accepted_and_the_other_refused(self):
        self.assertEqual(binding_plan.plan(self.root_with(TOML)), [("ocx", "accept"), ("ocx-previous", "refuse")])

    def test_the_tested_core_comes_from_gradle_properties(self):
        root = self.root_with(TOML, tested="0.6.8")
        self.assertEqual(binding_plan.plan(root), [("ocx", "refuse"), ("ocx-previous", "accept")])
        self.assertEqual(binding_plan.tested_core(root), "0.6.8")

    def test_the_refused_binding_is_the_first_row_the_plan_marks_refuse(self):
        rows = binding_plan.plan(self.root_with(TOML))
        self.assertEqual(binding_plan.refused(rows), "ocx-previous")
        self.assertEqual(binding_plan.refused([("a", "accept"), ("b", "refuse"), ("c", "refuse")]), "b")

    def test_only_ocx_cli_bindings_are_planned(self):
        self.assertNotIn("temurin-25", [name for name, _ in binding_plan.plan(self.root_with(TOML))])

    def test_core_version_reads_x_y_z_of_the_tag(self):
        self.assertEqual(binding_plan.core_version("ocx.sh/ocx/cli:0.7.0-canary_20261217191837"), "0.7.0")
        with self.assertRaises(ValueError):
            binding_plan.core_version("ocx.sh/ocx/cli:latest")

    def test_main_prints_one_line_per_binding(self):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            self.assertEqual(binding_plan.main([], self.root_with(TOML)), 0)
        self.assertEqual(out.getvalue().splitlines(), ["ocx accept", "ocx-previous refuse"])

    def test_tested_prints_the_core_version(self):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            self.assertEqual(binding_plan.main(["--tested"], self.root_with(TOML)), 0)
        self.assertEqual(out.getvalue().strip(), "0.7.0")

    def test_no_ocx_cli_binding_exits_1_with_one_line(self):
        err = io.StringIO()
        with contextlib.redirect_stderr(err):
            self.assertEqual(binding_plan.main([], self.root_with(NO_BINDING)), 1)
        self.assertEqual(len(err.getvalue().splitlines()), 1)
        self.assertIn("ocx.sh/ocx/cli", err.getvalue())

    def test_a_plan_without_a_refuse_row_or_without_an_accept_row_exits_1_naming_it(self):
        for toml, side in ((ONLY_ACCEPT, "refuse"), (ONLY_REFUSE, "accept")):
            with self.subTest(side=side):
                err, out = io.StringIO(), io.StringIO()
                with contextlib.redirect_stderr(err), contextlib.redirect_stdout(out):
                    self.assertEqual(binding_plan.main([], self.root_with(toml)), 1)
                self.assertEqual(len(err.getvalue().splitlines()), 1)
                self.assertIn(f"no {side} row", err.getvalue())
                self.assertEqual(out.getvalue(), "")


if __name__ == "__main__":
    unittest.main()
