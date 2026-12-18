"""Contract tests for scripts/err_check.py (C-254, SDK-ERR-01), over fixture trees."""
import contextlib
import io
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import err_check  # noqa: E402

FIX = Path(__file__).resolve().parent / "fixtures" / "err"


class ErrCheck(unittest.TestCase):
    def run_main(self, argv):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = err_check.main(argv)
        return code, out.getvalue(), err.getvalue()

    def test_fixtures_exist(self):
        for name in ("bad", "clean", "generated_only"):
            self.assertTrue(any((FIX / name).rglob("*.java")), name)

    def test_a_call_exits_1_naming_file_and_line(self):
        code, out, _ = self.run_main(["--root", str(FIX / "bad")])
        self.assertEqual(code, 1)
        self.assertEqual(out.splitlines(), ["sh/Bad.java:6", "sh/Bad.java:11"])

    def test_a_method_reference_is_a_hit_and_a_lookalike_is_not(self):  # SDK-ERR-01
        source = ("class R {\n"
                  "  void a(java.util.List<Throwable> l) {\n"
                  "    l.stream().map(Throwable::getMessage);\n"
                  "    l.stream().map(Throwable :: getLocalizedMessage);\n"
                  "    l.stream().map(R::getMessageId);\n"
                  "    String s = \"Throwable::getMessage\"; // ::getMessage\n"
                  "  }\n"
                  "}\n")
        with tempfile.TemporaryDirectory() as tmp:
            (Path(tmp) / "sh").mkdir()
            (Path(tmp) / "sh" / "R.java").write_text(source)
            code, out, _ = self.run_main(["--root", tmp])
        self.assertEqual((code, out.splitlines()), (1, ["sh/R.java:3", "sh/R.java:4"]))

    def test_comments_strings_text_blocks_and_lookalikes_pass(self):
        # The fixture line `m::getMessage` is a method reference, which the scan now reports; the rest must stay clean.
        with tempfile.TemporaryDirectory() as tmp:
            shutil.copytree(FIX / "clean", tmp, dirs_exist_ok=True)
            clean = Path(tmp) / "sh" / "Clean.java"
            kept = [line for line in clean.read_text().splitlines() if "m::getMessage" not in line]
            clean.write_text("\n".join(kept) + "\n")
            code, out, _ = self.run_main(["--root", tmp])
        self.assertEqual((code, out), (0, ""))

    def test_the_generated_segment_is_skipped(self):
        code, out, _ = self.run_main(["--root", str(FIX / "generated_only")])
        self.assertEqual((code, out), (0, ""))

    def test_a_missing_root_exits_2(self):
        with tempfile.TemporaryDirectory() as tmp:
            code, _, err = self.run_main(["--root", str(Path(tmp) / "nope")])
        self.assertEqual(code, 2)
        self.assertIn("missing", err)

    def test_the_real_tree_is_scanned(self):
        # Floor: the default root exists and holds hand-written files, so a clean run is a real scan.
        self.assertTrue(any(err_check.MAIN.rglob("*.java")))


if __name__ == "__main__":
    unittest.main()
