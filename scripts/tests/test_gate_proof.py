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


if __name__ == "__main__":
    unittest.main()
