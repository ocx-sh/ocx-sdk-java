"""Tests of `repro_check.py`: the tree compare, the tracked-file copy and the scratch build over a fake Gradle."""
import contextlib
import io
import json
import os
import stat
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest import mock

from scripts import repro_check as rc

# Stands in for scripts/gradle_run.py (OCX_RELEASE_GRADLE): logs its call and writes the staging tree the test names.
STUB = """#!{python}
import json, os, sys
from pathlib import Path
cwd = Path.cwd()
files = sorted(p.relative_to(cwd).as_posix() for p in cwd.rglob("*") if p.is_file())
mtimes = sorted({{int(p.stat().st_mtime) for p in cwd.rglob("*") if p.is_file()}})
with Path(os.environ["FAKE_LOG"]).open("w") as log:
    log.write(json.dumps({{"args": sys.argv[1:], "cwd": str(cwd), "env": dict(os.environ), "files": files, "mtimes": mtimes}}))
if os.environ.get("FAKE_FAIL"):
    sys.exit(3)
out = cwd / "build" / "central-staging" / "sh" / "ocx"
out.mkdir(parents=True)
(out / "a.pom").write_text("pom")
(out / "maven-metadata.xml").write_text("<lastUpdated>" + os.environ.get("FAKE_STAMP", "1") + "</lastUpdated>")
"""


def write_zip(path: Path, members: dict[str, bytes], stamp: tuple = (2010, 1, 1, 0, 0, 0)) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w") as z:
        for name, data in members.items():
            info = zipfile.ZipInfo(name, stamp)
            z.writestr(info, data)


def git(root: Path, *args: str) -> None:
    subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@invalid", *args], cwd=root, check=True, capture_output=True)


class TmpCase(unittest.TestCase):
    def setUp(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tmp = Path(tmp.name)


class CompareTest(TmpCase):
    def setUp(self) -> None:
        super().setUp()
        self.left, self.right = self.tmp / "left", self.tmp / "right"
        for side in (self.left, self.right):
            write_zip(side / "sh/ocx/a.jar", {"A.class": b"one", "B.class": b"two"})
            (side / "sh/ocx").mkdir(parents=True, exist_ok=True)
            (side / "sh/ocx/a.pom").write_text("pom")

    def test_equal_trees_have_no_finding(self) -> None:
        self.assertEqual(rc.compare_trees(self.left, self.right), [])
        self.assertEqual(len(rc.deployed_files(self.left)), 2)  # the scan sees the files, so an empty result is not a blind scan

    def test_a_differing_jar_is_named_with_its_first_differing_member(self) -> None:
        write_zip(self.right / "sh/ocx/a.jar", {"A.class": b"one", "B.class": b"changed"})
        (finding,) = rc.compare_trees(self.left, self.right)
        self.assertIn("sh/ocx/a.jar", finding)
        self.assertIn("'B.class'", finding)

    def test_a_member_with_another_name_is_named(self) -> None:
        write_zip(self.right / "sh/ocx/a.jar", {"A.class": b"one", "C.class": b"two"})
        (finding,) = rc.compare_trees(self.left, self.right)
        self.assertIn("'B.class' against 'C.class'", finding)

    def test_a_member_with_another_timestamp_is_named(self) -> None:
        write_zip(self.right / "sh/ocx/a.jar", {"A.class": b"one", "B.class": b"two"}, stamp=(2020, 5, 5, 1, 2, 4))
        (finding,) = rc.compare_trees(self.left, self.right)
        self.assertIn("'A.class'", finding)
        self.assertIn("metadata", finding)

    def test_a_plain_file_difference_names_the_file_only(self) -> None:
        (self.right / "sh/ocx/a.pom").write_text("other")
        self.assertEqual(rc.compare_trees(self.left, self.right), ["sh/ocx/a.pom: differs"])

    def test_a_file_on_one_side_is_reported(self) -> None:
        (self.right / "sh/ocx/b.pom").write_text("x")
        (finding,) = rc.compare_trees(self.left, self.right)
        self.assertIn("sh/ocx/b.pom: only in", finding)

    def test_checksums_signatures_and_maven_metadata_are_ignored(self) -> None:
        for name in ("a.pom.asc", "a.pom.md5", "a.pom.sha1", "a.pom.sha256", "a.pom.sha512", "maven-metadata.xml", "maven-metadata.xml.sha1"):
            (self.left / "sh/ocx" / name).write_text("left")
            (self.right / "sh/ocx" / name).write_text("right")
        (self.left / "sh/ocx/only-left.jar.asc").write_text("x")
        self.assertEqual(rc.compare_trees(self.left, self.right), [])


class TrackedFilesTest(TmpCase):
    def setUp(self) -> None:
        super().setUp()
        self.repo = self.tmp / "repo"
        self.repo.mkdir()
        git(self.repo, "init", "-q")
        (self.repo / ".gitignore").write_text("build/\n")
        for rel in ("tracked.txt", "gone.txt", "src/Main.java"):
            (self.repo / rel).parent.mkdir(exist_ok=True)
            (self.repo / rel).write_text(rel)
        git(self.repo, "add", ".")
        git(self.repo, "commit", "-q", "-m", "init")
        (self.repo / "gone.txt").unlink()  # tracked but deleted
        (self.repo / "src/New.java").write_text("untracked source")
        (self.repo / "build").mkdir()
        (self.repo / "build/out.jar").write_text("ignored")

    def test_the_set_holds_untracked_sources_and_no_deleted_or_ignored_file(self) -> None:
        self.assertEqual(sorted(rc.tracked_files(self.repo)), [".gitignore", "src/Main.java", "src/New.java", "tracked.txt"])

    def test_the_copy_keeps_content_and_mode_and_sets_every_mtime(self) -> None:
        script = self.repo / "tracked.txt"
        script.chmod(0o755)
        dest = self.tmp / "scratch"
        dest.mkdir()
        copied = rc.copy_tracked(self.repo, dest, instant=1_234_567_890)
        self.assertIn("src/New.java", copied)
        self.assertEqual((dest / "src/New.java").read_text(), "untracked source")
        self.assertFalse((dest / "gone.txt").exists())
        self.assertFalse((dest / "build").exists())
        self.assertTrue((dest / "tracked.txt").stat().st_mode & stat.S_IXUSR)
        paths = [*dest.rglob("*"), dest]
        self.assertTrue(paths)
        self.assertEqual({int(p.stat().st_mtime) for p in paths}, {1_234_567_890})
        self.assertNotEqual((self.repo / "tracked.txt").stat().st_mtime, 1_234_567_890)  # the source tree keeps its own time


class CheckTest(TmpCase):
    def setUp(self) -> None:
        super().setUp()
        self.repo = self.tmp / "repo"
        self.repo.mkdir()
        git(self.repo, "init", "-q")
        (self.repo / "keep.txt").write_text("k")
        git(self.repo, "add", ".")
        git(self.repo, "commit", "-q", "-m", "init")
        (self.repo / "untracked.java").write_text("u")
        self.log = self.tmp / "gradle.log"
        stub = self.tmp / "fake-gradle"
        stub.write_text(STUB.format(python=sys.executable))
        stub.chmod(stub.stat().st_mode | stat.S_IXUSR)
        self.env = {"OCX_RELEASE_GRADLE": str(stub), "FAKE_LOG": str(self.log), "ORG_GRADLE_PROJECT_signingInMemoryKey": "SECRET", "KEEP": "1"}
        self.staging = self.tmp / "staging"
        out = self.staging / "sh" / "ocx"
        out.mkdir(parents=True)
        (out / "a.pom").write_text("pom")
        (out / "maven-metadata.xml").write_text("<lastUpdated>other</lastUpdated>")

    def run_check(self, extra: dict[str, str] | None = None, against: Path | None = None) -> tuple[int, str]:
        out = io.StringIO()
        env = {**self.env, **(extra or {})}
        with mock.patch.dict(os.environ, env, clear=True), contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            code = rc.main(["--against", str(against or self.staging)], root=self.repo)
        return code, out.getvalue()

    def call(self) -> dict:
        return json.loads(self.log.read_text())

    def test_an_identical_build_passes_and_the_scratch_is_gone(self) -> None:
        code, out = self.run_check()
        self.assertEqual(code, 0, out)
        self.assertIn("repro: 1 files equal", out)
        self.assertFalse(Path(self.call()["cwd"]).exists())

    def test_the_build_runs_in_another_directory_with_the_flags_no_key_and_the_untracked_file(self) -> None:
        self.run_check()
        call = self.call()
        self.assertNotEqual(Path(call["cwd"]).resolve(), self.repo.resolve())
        self.assertEqual(Path(call["cwd"]).name, rc.SCRATCH_NAME)
        self.assertEqual(call["args"], ["publishToStaging", "--no-build-cache", "--no-configuration-cache"])
        self.assertNotIn("ORG_GRADLE_PROJECT_signingInMemoryKey", call["env"])
        self.assertEqual(call["env"]["KEEP"], "1")
        self.assertIn("untracked.java", call["files"])
        self.assertEqual(call["mtimes"], [rc.SCRATCH_INSTANT])

    def test_a_differing_file_fails_and_is_named(self) -> None:
        (self.staging / "sh/ocx/a.pom").write_text("changed")
        code, out = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("repro: sh/ocx/a.pom: differs", out)

    def test_a_failing_scratch_build_reports_the_gradle_exit(self) -> None:
        code, out = self.run_check({"FAKE_FAIL": "1"})
        self.assertEqual(code, 1)
        self.assertIn("scratch build failed, Gradle exit 3", out)

    def test_an_empty_staging_directory_is_a_failure(self) -> None:
        empty = self.tmp / "empty"
        empty.mkdir()
        code, out = self.run_check(against=empty)
        self.assertEqual(code, 1)
        self.assertIn("only in", out)

    def test_a_missing_staging_directory_is_a_failure(self) -> None:
        code, out = self.run_check(against=self.tmp / "nowhere")
        self.assertEqual(code, 1)
        self.assertIn("not a directory", out)

    def test_the_against_option_is_required(self) -> None:
        with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit) as raised:
            rc.main([])
        self.assertEqual(raised.exception.code, 2)


if __name__ == "__main__":
    unittest.main()
