"""Contract tests for scripts/docs_links.py (C-415)."""
import contextlib
import io
import re
import sys
import tempfile
import tomllib
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import docs_links  # noqa: E402


def dist(root: Path) -> Path:
    d = root / "dist"
    (d / "start" / "library").mkdir(parents=True)
    (d / "index.html").write_text("<html></html>", encoding="utf-8")
    (d / "start" / "library" / "index.html").write_text("<a href='/integrations/java/'>x</a>", encoding="utf-8")
    return d


def run(*args):
    out, err = io.StringIO(), io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
        code = docs_links.main(list(args))
    return code, out.getvalue().strip(), err.getvalue()


class Lychee(unittest.TestCase):
    config = tomllib.loads((Path(__file__).resolve().parents[2] / "lychee.toml").read_text(encoding="utf-8"))

    def test_the_api_pages_are_read_as_input(self):
        # Only the noindex fragments are skipped; a path under api/ is a page of the site and its links and anchors are checked.
        self.assertEqual(self.config["exclude_path"], ["/frag/"])

    def test_a_link_into_the_api_pages_is_checked(self):
        # `exclude` drops a link target; no pattern may match a type page or one of its member anchors.
        probe = "file:///x/docs-links/integrations/java/api/library/sh.ocx.sdk/Ocx/#withCancel-CancelToken"
        hits = [p for p in self.config["exclude"] if re.search(p, probe)]
        self.assertEqual(hits, [])


class Stage(unittest.TestCase):
    def test_the_mount_is_a_link_to_dist_and_pages_resolve_under_it(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            code, out, _ = run("stage", "--dist", str(dist(root)), "--out", str(root / "stage"))
            self.assertEqual(code, 0)
            self.assertEqual(Path(out), root / "stage")
            mount = root / "stage" / "integrations" / "java"
            self.assertTrue(mount.is_symlink())
            self.assertTrue((mount / "start" / "library" / "index.html").is_file())

    def test_where_links_fail_the_mount_is_a_copy(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            with mock.patch.object(Path, "symlink_to", side_effect=OSError("no privilege")):
                code, _, _ = run("stage", "--dist", str(dist(root)), "--out", str(root / "stage"))
            mount = root / "stage" / "integrations" / "java"
            self.assertEqual(code, 0)
            self.assertFalse(mount.is_symlink())
            self.assertTrue((mount / "index.html").is_file())

    def test_a_second_run_replaces_the_first(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            args = ("stage", "--dist", str(dist(root)), "--out", str(root / "stage"))
            self.assertEqual(run(*args)[0], 0)
            self.assertEqual(run(*args)[0], 0)

    def test_a_missing_or_empty_dist_exits_2_naming_the_build_task(self):
        with tempfile.TemporaryDirectory() as tmp:
            code, _, err = run("stage", "--dist", str(Path(tmp) / "none"), "--out", str(Path(tmp) / "s"))
            self.assertEqual(code, 2)
            self.assertIn("docs:build", err)
            (Path(tmp) / "empty").mkdir()
            self.assertEqual(run("stage", "--dist", str(Path(tmp) / "empty"), "--out", str(Path(tmp) / "s"))[0], 2)

    def test_usage_errors_exit_2(self):
        self.assertEqual(run()[0], 2)
        self.assertEqual(run("stage", "--bogus")[0], 2)


if __name__ == "__main__":
    unittest.main()
