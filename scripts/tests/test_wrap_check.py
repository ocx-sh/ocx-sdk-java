"""Contract tests for scripts/wrap_check.py (C-127, S-136), over temp trees."""
import contextlib
import io
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import wrap_check  # noqa: E402


class WrapCheck(unittest.TestCase):
    def run_main(self, argv: list[str]) -> tuple[int, str, str]:
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = wrap_check.main(argv)
        return code, out.getvalue(), err.getvalue()

    def tree(self, files: dict[str, str]) -> Path:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        for name, text in files.items():
            (Path(tmp.name) / name).parent.mkdir(parents=True, exist_ok=True)
            (Path(tmp.name) / name).write_text(text)
        return Path(tmp.name)

    def test_a_hit_is_reported_and_the_exit_is_0(self):
        root = self.tree({"sh/ocx/sdk/Bad.java": "import java.security.MessageDigest;\nfinal class Bad {}\n", "sh/ocx/sdk/Hex.java": "var h = HexFormat.of();\n"})
        code, out, _ = self.run_main([str(root)])
        self.assertEqual(code, 0)
        self.assertIn("advisory: sh/ocx/sdk/Bad.java:1:", out)
        self.assertIn("advisory: sh/ocx/sdk/Hex.java:1:", out)

    def test_a_clean_tree_reports_no_hit_and_exits_0(self):
        code, out, _ = self.run_main([str(self.tree({"A.java": "final class A {}\n"}))])
        self.assertEqual(code, 0)
        self.assertNotIn("advisory:", out)

    def test_a_missing_directory_exits_1(self):
        code, _, err = self.run_main([str(Path(tempfile.gettempdir()) / "wrap-check-absent")])
        self.assertEqual(code, 1)
        self.assertIn("missing", err)

    def test_the_default_directory_is_the_generated_tree(self):
        self.assertEqual(wrap_check.OUT, wrap_check.ROOT / "ocx-sdk" / "src" / "generated" / "java")


if __name__ == "__main__":
    unittest.main()
