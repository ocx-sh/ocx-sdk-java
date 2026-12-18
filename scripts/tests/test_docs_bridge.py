"""Contract tests for scripts/docs_bridge.py (C-402), over site trees built in a temporary directory."""
import contextlib
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import docs_bridge  # noqa: E402

PATCH = """diff --git a/src/nav.json b/src/nav.json
index 1..2 100644
--- a/src/nav.json
+++ b/src/nav.json
@@ -61,6 +61,7 @@
     { "path": "/integrations/rust/", "repo": "ocx-sh/ocx-sdk-rust", "search": true },
+    { "path": "/integrations/java/", "repo": "ocx-sh/ocx-sdk-java", "search": false },
     { "path": "/integrations/cmake/", "repo": "ocx-sh/find_ocx", "search": true },
"""
CLAIM = {"path": "/integrations/java/", "repo": "ocx-sh/ocx-sdk-java", "search": False}
WORK = "patchedDependencies:\n  '@ocx-sh/theme@0.8.0': patches/@ocx-sh__theme.patch\n"
LOCK = "importers:\n  .:\n    dependencies:\n      '@ocx-sh/theme':\n        specifier: 0.8.0\n        version: 0.8.0(patch_hash=ab)(x)\n"


def make(claims=1, patch=PATCH, work=WORK, lock=LOCK, install=True):
    tmp = tempfile.TemporaryDirectory()
    site = Path(tmp.name)
    (site / "patches").mkdir()
    (site / "patches" / "@ocx-sh__theme.patch").write_text(patch, encoding="utf-8")
    (site / "pnpm-workspace.yaml").write_text(work, encoding="utf-8")
    (site / "pnpm-lock.yaml").write_text(lock, encoding="utf-8")
    if install:
        nav = site / "node_modules" / "@ocx-sh" / "theme" / "src" / "nav.json"
        nav.parent.mkdir(parents=True)
        nav.write_text(json.dumps({"claims": [{"path": "/"}] + [CLAIM] * claims}), encoding="utf-8")
    return tmp, site


def run(site, mode="check"):
    out, err = io.StringIO(), io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
        code = docs_bridge.main([mode, "--site", str(site)] if mode == "check" else [mode])
    return code, out.getvalue(), err.getvalue()


class Bridge(unittest.TestCase):
    def test_a_passing_tree_exits_0(self):
        tmp, site = make()
        self.assertEqual(run(site), (0, "", ""))

    def test_a_missing_claim_is_a_finding(self):
        tmp, site = make(claims=0)
        self.assertIn("appears 0 times", run(site)[1])

    def test_a_duplicated_claim_exits_1_with_the_removal_line(self):
        tmp, site = make(claims=2)
        code, out, _ = run(site)
        self.assertEqual(code, 1)
        self.assertEqual(len(out.strip().splitlines()), 1)
        for name in ("@ocx-sh__theme.patch", "patchedDependencies", "version-pin note"):
            self.assertIn(name, out)

    def test_a_version_mismatch_exits_1(self):
        tmp, site = make(lock=LOCK.replace("0.8.0(", "0.9.0(").replace("specifier: 0.8.0", "specifier: 0.9.0"))
        code, out, _ = run(site)
        self.assertEqual(code, 1)
        self.assertIn("0.9.0 differs from the patch key 0.8.0", out)

    def test_a_second_hunk_exits_1(self):
        tmp, site = make(patch=PATCH + "@@ -90,1 +91,1 @@\n-a\n+b\n")
        out = run(site)[1]
        self.assertIn("2 hunks", out)

    def test_a_second_file_exits_1(self):
        tmp, site = make(patch=PATCH + "diff --git a/src/x.css b/src/x.css\n")
        self.assertIn("not only src/nav.json", run(site)[1])

    def test_a_different_added_line_exits_1(self):
        tmp, site = make(patch=PATCH.replace('"search": false', '"search": true'))
        self.assertIn("exactly the claim line", run(site)[1])

    def test_no_install_exits_2_naming_the_task(self):
        tmp, site = make(install=False)
        code, _, err = run(site)
        self.assertEqual(code, 2)
        self.assertIn("docs:install", err)

    def test_explain_prints_the_removal_line(self):
        code, out, _ = run(Path("."), "explain")
        self.assertEqual(code, 0)
        self.assertIn("remove site/patches/@ocx-sh__theme.patch", out)

    def test_the_repository_site_passes_after_install(self):
        if not (docs_bridge.SITE / "node_modules" / "@ocx-sh").is_dir():
            self.skipTest("run `task docs:install` first")
        self.assertEqual(docs_bridge.main(["check"]), 0)


if __name__ == "__main__":
    unittest.main()
