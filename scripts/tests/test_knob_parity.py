"""Contract tests for scripts/knob_parity.py (C-253), over a temp tree built from fixtures."""
import hashlib
import io
import shutil
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

from scripts import knob_parity

FIXTURES = Path(__file__).parent / "fixtures" / "knobs"


class Parity(unittest.TestCase):
    def tree(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        shutil.copytree(FIXTURES / "vendored", root / "vendored")
        shutil.copytree(FIXTURES / "installer", root / "installer")
        self.seal(root)
        return root

    def seal(self, root):
        """Rewrite PROVENANCE so it matches the vendored files as they are now."""
        vendored = root / "vendored"
        lines = [
            f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}"
            for p in sorted(vendored.glob("*.toml"))
        ]
        (vendored / "PROVENANCE").write_text("sha256:\n" + "\n".join(lines) + "\n")

    def problems(self, root):
        return knob_parity.check(root / "vendored", root / "installer" / "src")

    def run_main(self, *argv):
        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            code = knob_parity.main(list(argv))
        return code, out.getvalue(), err.getvalue()

    def test_fixture_tree_is_clean_and_not_empty(self):
        root = self.tree()
        self.assertEqual(self.problems(root), [])
        self.assertGreater(len(knob_parity.installer_names(root / "installer" / "src")), 3)

    def test_test_only_names_and_prefix_are_ignored(self):
        names = knob_parity.installer_names(self.tree() / "installer" / "src")
        self.assertNotIn("OCX_TESTING_INSTALL_BINARY", names)
        self.assertNotIn("OCX_BIN_SUBPATH", names)
        self.assertNotIn("OCX_INSTALL_", names)
        self.assertIn("GITHUB_PATH", names)

    def test_installer_name_without_row_is_named(self):
        root = self.tree()
        toml = root / "vendored" / "www-setup-knobs.toml"
        text = toml.read_text()
        start = text.index('[[knob]]\nname = "OCX_INSTALL_QUIET"')
        toml.write_text(text[:start] + text[text.index("[[knob]]", start + 1):])
        self.seal(root)
        problems = self.problems(root)
        self.assertEqual(len(problems), 1)
        self.assertIn("OCX_INSTALL_QUIET", problems[0])

    def test_row_absent_from_installer_is_named(self):
        root = self.tree()
        toml = root / "vendored" / "www-setup-knobs.toml"
        toml.write_text(toml.read_text() + '\n[[knob]]\nname = "OCX_INSTALL_GHOST"\norigin = "www-setup"\nclass = "ignored"\nnote = "x"\n')
        self.seal(root)
        problems = self.problems(root)
        self.assertEqual(len(problems), 1)
        self.assertIn("OCX_INSTALL_GHOST", problems[0])

    def test_non_installer_origin_row_needs_no_installer_name(self):
        self.assertEqual(self.problems(self.tree()), [])  # OCX_JAVA_ONLY is jvm-property

    def test_hash_mismatch_is_named(self):
        root = self.tree()
        with (root / "vendored" / "jvm-knobs.toml").open("a") as f:
            f.write("# edited\n")
        problems = self.problems(root)
        self.assertEqual(len(problems), 1)
        self.assertIn("jvm-knobs.toml", problems[0])

    def test_unlisted_vendored_file_is_named(self):
        root = self.tree()
        (root / "vendored" / "extra.toml").write_text("")
        problems = self.problems(root)
        self.assertTrue(any("extra.toml" in p for p in problems))

    def test_absent_directory_skips_with_exit_0(self):
        root = self.tree()
        gone = root / "nope"
        code, out, _ = self.run_main("--vendored", str(root / "vendored"), "--installer", str(gone))
        self.assertEqual(code, 0)
        self.assertEqual(out.strip(), f"knob parity SKIPPED: {gone} not found")

    def test_changed_vendored_byte_fails_without_an_installer_checkout(self):
        root = self.tree()
        with (root / "vendored" / "jvm-knobs.toml").open("a") as f:
            f.write("# edited\n")
        gone = root / "nope"
        code, out, err = self.run_main("--vendored", str(root / "vendored"), "--installer", str(gone))
        self.assertEqual(code, 1)
        self.assertIn("jvm-knobs.toml", err)
        self.assertEqual(out.strip(), f"knob parity SKIPPED: {gone} not found")

    def test_require_makes_absence_fail(self):
        root = self.tree()
        gone = root / "nope"
        code, out, err = self.run_main("--require", "--vendored", str(root / "vendored"), "--installer", str(gone))
        self.assertEqual(code, 1)
        self.assertIn(str(gone), out + err)

    def test_main_prints_knob_name_and_exits_1(self):
        root = self.tree()
        (root / "installer" / "src" / "install.sh").write_text('echo "$OCX_MANAGED_CONFIG"\n')
        code, _, err = self.run_main("--vendored", str(root / "vendored"), "--installer", str(root / "installer"))
        self.assertEqual(code, 1)
        self.assertIn("OCX_MANAGED_CONFIG", err)

    def test_main_clean_exits_0(self):
        root = self.tree()
        code, _, _ = self.run_main("--vendored", str(root / "vendored"), "--installer", str(root / "installer"))
        self.assertEqual(code, 0)


if __name__ == "__main__":
    unittest.main()
