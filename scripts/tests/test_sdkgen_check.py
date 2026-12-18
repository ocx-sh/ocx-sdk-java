"""Contract tests for scripts/sdkgen_check.py (C-163, C-102, S-102), over fixture trees and a fake generator."""
import json
import os
import shutil
import stat
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import sdkgen_check  # noqa: E402

FIXTURES = Path(__file__).resolve().parent / "fixtures" / "sdkgen"
DIGEST = "sha256:" + "a" * 64
PLATFORM = "sha256:" + "1" * 64
OCI = f"ghcr.io/ocx-sh/ocx/sdkgen:0.7.0-canary_20261215@{DIGEST}"
LOCK = (FIXTURES / "ocx.lock").read_text()


class SdkgenCheck(unittest.TestCase):
    def copy_tree(self, tmp: str) -> Path:
        dest = Path(tmp) / "generated"
        shutil.copytree(FIXTURES / "tree", dest)
        return dest

    def test_sdkgen_check_reds_on_one_byte_edit(self):
        with tempfile.TemporaryDirectory() as tmp:
            committed = self.copy_tree(tmp)
            (committed / "sub" / "B.java").write_text("package sh.ocx.sdk;\n\nfinal class C {}\n")
            self.assertEqual(sdkgen_check.diff_trees(FIXTURES / "tree", committed), ["differs: sub/B.java"])

    def test_sdkgen_check_reds_on_extra_file_and_missing_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            committed = self.copy_tree(tmp)
            (committed / "Hand.java").write_text("")
            self.assertEqual(sdkgen_check.diff_trees(FIXTURES / "tree", committed), ["extra: Hand.java"])
            (committed / "Hand.java").unlink()
            (committed / "A.java").unlink()
            self.assertEqual(sdkgen_check.diff_trees(FIXTURES / "tree", committed), ["missing: A.java"])

    def test_a_clean_tree_has_no_problem(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual(sdkgen_check.diff_trees(FIXTURES / "tree", self.copy_tree(tmp)), [])

    def test_a_missing_committed_tree_lists_every_file_as_missing(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual(
                sdkgen_check.diff_trees(FIXTURES / "tree", Path(tmp) / "absent"), ["missing: A.java", "missing: sub/B.java"]
            )

    def test_the_record_is_read_from_gradle_properties(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "gradle.properties").write_text(f"# note\nocx-sdk.tested-ocx=0.7.0\nocx-sdk.sdkgen={OCI}\n")
            self.assertEqual(sdkgen_check.read_inputs(root), (OCI, ""))
            (root / "ocx.lock").write_text(LOCK)
            self.assertEqual(sdkgen_check.read_inputs(root), (OCI, LOCK))
            (root / "gradle.properties").write_text("ocx-sdk.sdkgen=\n")
            self.assertEqual(sdkgen_check.read_inputs(root)[0], "")
            (root / "gradle.properties").write_text("group=sh.ocx\n")
            with self.assertRaisesRegex(sdkgen_check.CheckError, "ocx-sdk.sdkgen"):
                sdkgen_check.read_inputs(root)

    def test_an_empty_record_without_sdkgen_source_names_both(self):
        with self.assertRaises(sdkgen_check.CheckError) as raised:
            sdkgen_check.generate("", Path("/unused"), {}, lambda cmd, cwd=None: None, LOCK)
        self.assertIn("ocx-sdk.sdkgen", str(raised.exception))
        self.assertIn("SDKGEN_SOURCE", str(raised.exception))
        self.assertEqual(len(str(raised.exception).splitlines()), 1)

    def test_sdkgen_check_refuses_an_index_unequal_to_lock(self):
        record = sdkgen_check.parse_record(OCI)
        sdkgen_check.check_lock(record, LOCK, {PLATFORM})
        for published in (set(), {DIGEST}, {PLATFORM, DIGEST}):
            with self.assertRaisesRegex(sdkgen_check.CheckError, "ocx.lock"):
                sdkgen_check.check_lock(record, LOCK, published)
        absent = sdkgen_check.parse_record(OCI.replace("sdkgen:0.7.0", "sdkgen:0.8.0"))
        with self.assertRaisesRegex(sdkgen_check.CheckError, "no entry"):
            sdkgen_check.check_lock(absent, LOCK, {PLATFORM})

    def test_index_digests_reads_every_platform_of_the_index(self):
        record = sdkgen_check.parse_record(OCI)
        out = json.dumps({"packages": [{"candidates": [{"digest": PLATFORM}, {"digest": DIGEST}]}]})
        with mock.patch.object(sdkgen_check.subprocess, "run", return_value=subprocess.CompletedProcess([], 0, out, "")) as run:
            self.assertEqual(sdkgen_check.index_digests(record), {PLATFORM, DIGEST})
        self.assertEqual(run.call_args.args[0][-1], OCI)
        with mock.patch.object(sdkgen_check.subprocess, "run", return_value=subprocess.CompletedProcess([], 1, "", "boom")):
            with self.assertRaisesRegex(sdkgen_check.CheckError, "boom"):
                sdkgen_check.index_digests(record)

    def test_parses_an_oci_record_and_refuses_the_rest(self):
        self.assertEqual(
            sdkgen_check.parse_record(OCI),
            sdkgen_check.OciRecord("ghcr.io/ocx-sh/ocx/sdkgen:0.7.0-canary_20261215", DIGEST),
        )
        for bad in ("ghcr.io/ocx-sh/ocx/sdkgen:0.7.0", OCI[:-1], OCI.upper(), "git+https://github.com/ocx-sh/ocx@" + "a" * 40, ""):
            with self.assertRaises(sdkgen_check.CheckError, msg=bad):
                sdkgen_check.parse_record(bad)

    def test_sdkgen_source_is_a_binary_path_and_overrides_the_record(self):
        calls = []
        runner = lambda cmd, cwd=None: calls.append(cmd)
        out = Path("/out")
        sdkgen_check.generate("", out, {"SDKGEN_SOURCE": "/bin/ocx-sdkgen"}, runner, LOCK)
        # An override skips the lock check: a record unequal to the lock still generates.
        sdkgen_check.generate(OCI.replace("a" * 64, "2" * 64), out, {"SDKGEN_SOURCE": "/bin/ocx-sdkgen"}, runner, LOCK)
        self.assertEqual(calls, [["/bin/ocx-sdkgen", "--lang", "java", "--out", str(out)]] * 2)

    def test_the_record_execs_the_package_after_the_lock_check(self):
        calls = []
        runner = lambda cmd, cwd=None: calls.append(cmd)
        with mock.patch.object(sdkgen_check, "index_digests", return_value={PLATFORM}):
            sdkgen_check.generate(OCI, Path("/out"), {}, runner, LOCK)
        self.assertEqual(calls[-1][:4], ["ocx", "package", "exec", OCI])
        self.assertEqual(calls[-1][4:], ["--", "ocx-sdkgen", "--lang", "java", "--out", str(Path("/out"))])
        with mock.patch.object(sdkgen_check, "index_digests", return_value={DIGEST}):
            with self.assertRaisesRegex(sdkgen_check.CheckError, "ocx.lock"):
                sdkgen_check.generate(OCI, Path("/out"), {}, runner, LOCK)


@unittest.skipIf(os.name == "nt", "the fake generator is a shebang script")
class FakeGenerator(unittest.TestCase):
    """Run the real runner against a fake binary that writes the fixture tree."""

    def fake_binary(self, tmp: Path) -> Path:
        script = tmp / "ocx-sdkgen"
        script.write_text(
            f"#!{sys.executable}\nimport shutil, sys\n"
            "args = sys.argv[1:]\nassert args[:2] == ['--lang', 'java'] and args[2] == '--out', args\n"
            f"shutil.copytree({str(FIXTURES / 'tree')!r}, args[3])\n"
        )
        script.chmod(script.stat().st_mode | stat.S_IEXEC)
        return script

    def test_generate_runs_the_binary_and_the_diff_is_clean_then_red(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / "generated"
            sdkgen_check.generate("", out, {"SDKGEN_SOURCE": str(self.fake_binary(Path(tmp)))}, sdkgen_check.run, "")
            self.assertEqual(sdkgen_check.diff_trees(FIXTURES / "tree", out), [])
            (out / "A.java").write_bytes(b"x")
            self.assertEqual(sdkgen_check.diff_trees(FIXTURES / "tree", out), ["differs: A.java"])

    def test_a_failing_binary_is_a_check_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(sdkgen_check.CheckError):
                sdkgen_check.generate("", Path(tmp) / "g", {"SDKGEN_SOURCE": str(Path(tmp) / "absent")}, sdkgen_check.run, "")


if __name__ == "__main__":
    unittest.main()
