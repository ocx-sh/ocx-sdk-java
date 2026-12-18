"""Contract tests for scripts/wrapper_check.py (C-034, S-008), over a fake jar and properties file."""
import contextlib
import hashlib
import io
import tempfile
import unittest
from pathlib import Path

from scripts import wrapper_check

JAR = b"fake wrapper jar bytes"
JAR_SHA = hashlib.sha256(JAR).hexdigest()
DIST_SHA = "a" * 64
URL = "https\\://services.gradle.org/distributions/gradle-9.9.4-bin.zip"


def props(url=URL, dist=DIST_SHA):
    lines = [f"distributionUrl={url}"]
    if dist:
        lines.append(f"distributionSha256Sum={dist}")
    return "\n".join(lines) + "\n"


class WrapperCheck(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        (self.root / "gradle" / "wrapper").mkdir(parents=True)
        self.table = {"9.9.4": JAR_SHA}

    def write(self, text=None, jar=JAR):
        wrapper = self.root / "gradle" / "wrapper"
        (wrapper / "gradle-wrapper.properties").write_text(text if text is not None else props())
        (wrapper / "gradle-wrapper.jar").write_bytes(jar)

    def run_check(self):
        err = io.StringIO()
        with contextlib.redirect_stderr(err):
            code = wrapper_check.check(self.root, self.table)
        return code, err.getvalue()

    def test_pass(self):
        self.write()
        self.assertEqual(self.run_check(), (0, ""))

    def test_flipped_byte_names_both_hashes(self):
        flipped = bytes([JAR[0] ^ 1]) + JAR[1:]
        self.write(jar=flipped)
        code, err = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn(JAR_SHA, err)
        self.assertIn(hashlib.sha256(flipped).hexdigest(), err)

    def test_missing_sum(self):
        self.write(props(dist=None))
        code, err = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("distributionSha256Sum", err)

    def test_all_url(self):
        self.write(props(url=URL.replace("-bin", "-all")))
        code, err = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("-bin", err)

    def test_unknown_version_prints_refresh_command(self):
        self.write(props(url=URL.replace("9.9.4", "9.9.5")))
        code, err = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("python3 scripts/wrapper_check.py --refresh 9.9.5", err)

    def test_missing_files(self):
        code, err = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("gradle-wrapper.properties", err)

    def test_committed_table_starts_with_9_9_4(self):
        self.assertEqual(
            wrapper_check.WRAPPER_JAR_SHA256["9.9.4"],
            "621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8",
        )

    def test_refresh_line(self):
        versions = [{"version": "9.9.4", "wrapperChecksum": JAR_SHA}, {"version": "1.0", "wrapperChecksum": ""}]
        self.assertEqual(wrapper_check.refresh_line("9.9.4", versions), f'    "9.9.4": "{JAR_SHA}",')
        with self.assertRaises(SystemExit):
            wrapper_check.refresh_line("1.0", versions)


if __name__ == "__main__":
    unittest.main()
