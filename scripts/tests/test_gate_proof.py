"""Contract tests for scripts/gate_proof.py (C-032), over a throwaway git tree and `python -c` commands."""
import contextlib
import io
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from scripts import gate_proof

CHECK = "import sys; bad = 'BAD' in open('f.txt').read(); print('boom' if bad else 'fine'); sys.exit(1 if bad else 0)"


def case(name, marker):
    return gate_proof.Case(name, [sys.executable, "-c", CHECK], marker, subs=(("f.txt", "good", "BAD"),))


class GateProof(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        (self.root / "f.txt").write_text("good\n")
        subprocess.run(["git", "init", "-q"], cwd=self.root, check=True)
        subprocess.run(["git", "add", "f.txt"], cwd=self.root, check=True)

    def run_cases(self, cases):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = gate_proof.run(cases, self.root)
        return code, out.getvalue()

    def test_a_case_that_fails_with_its_marker_passes(self):
        code, out = self.run_cases([case("planted", "boom")])
        self.assertEqual(code, 0)
        self.assertIn("caught  planted", out)

    def test_a_case_that_passes_or_misses_its_marker_exits_one(self):
        quiet = gate_proof.Case("quiet", [sys.executable, "-c", "pass"], "boom")
        code, out = self.run_cases([quiet, case("wrong marker", "absent")])
        self.assertEqual(code, 1)
        self.assertEqual(out.count("caught nothing it expected"), 2)

    def test_the_tree_is_fresh_for_each_case(self):
        code, _ = self.run_cases([case("one", "boom"), case("two", "boom")])
        self.assertEqual(code, 0)
        self.assertEqual((self.root / "f.txt").read_text(), "good\n")

    def test_a_plant_that_does_not_apply_fails(self):
        bad = gate_proof.Case("stale", [sys.executable, "-c", "pass"], "x", subs=(("f.txt", "nothing", "y"),))
        code, out = self.run_cases([bad])
        self.assertEqual(code, 1)
        self.assertIn("plant did not apply", out)


class Wiring(unittest.TestCase):
    CASES = [
        gate_proof.Case("a", gate_proof.gradle(":ocx-sdk:checkstyleMain"), "x"),
        gate_proof.Case("b", gate_proof.gradle("compileJava"), "x"),
        gate_proof.Case("c", gate_proof.gradle("test", "jacocoTestCoverageVerification"), "x"),
        gate_proof.Case("d", gate_proof.gradle(":ocx-gradle-plugin:validatePlugins"), "x"),
        gate_proof.Case("f", gate_proof.gradle(":spotlessCheck"), "x"),
        gate_proof.Case("e", [sys.executable, "scripts/version_records.py"], "x"),
    ]
    LINT = {
        ":spotlessCheck",
        *(f"{m}:{t}" for m in (":ocx-sdk", ":ocx-gradle-plugin") for t in ("compileJava", "checkstyleMain", "checkstyleTest", "javadoc")),
        ":ocx-gradle-plugin:validatePlugins",
    }
    CHECK = LINT | {":ocx-sdk:test", ":ocx-sdk:testJdk17", ":ocx-sdk:jacocoTestCoverageVerification",
                    ":ocx-gradle-plugin:test", ":ocx-gradle-plugin:testJdk17"}

    def test_gate_tasks_are_the_gradle_arguments_without_flags(self):
        self.assertEqual(gate_proof.gate_tasks(self.CASES),
                         {":ocx-sdk:checkstyleMain", "compileJava", "test", "jacocoTestCoverageVerification",
                          ":ocx-gradle-plugin:validatePlugins", ":spotlessCheck"})

    def test_a_root_only_task_is_not_expanded_per_module(self):
        gaps = gate_proof.wiring_gaps(self.CASES, self.LINT, self.CHECK)
        self.assertEqual([g for g in gaps if "spotlessCheck" in g], [])

    def test_a_fully_wired_graph_has_no_gaps(self):
        self.assertEqual(gate_proof.wiring_gaps(self.CASES, self.LINT, self.CHECK), [])

    def test_a_gate_missing_from_lint_or_check_is_named(self):
        gaps = gate_proof.wiring_gaps(self.CASES, self.LINT - {":ocx-sdk:checkstyleMain"}, self.CHECK - {":ocx-sdk:testJdk17"})
        self.assertEqual(gaps, ["check lacks :ocx-sdk:testJdk17", "lint lacks :ocx-sdk:checkstyleMain"])

    def test_test_legs_are_not_required_in_lint(self):
        self.assertEqual([g for g in gate_proof.wiring_gaps(self.CASES, self.LINT, self.CHECK) if "test" in g.lower()], [])


if __name__ == "__main__":
    unittest.main()
