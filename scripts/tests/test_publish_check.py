"""Contract tests for scripts/publish_check.py (C-168), over fixture POM and module files."""
import contextlib
import io
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import publish_check  # noqa: E402

JSPECIFY = ("org.jspecify", "jspecify")
GUAVA = ("com.google.guava", "guava")


def pom(deps):
    body = "".join(
        f"<dependency><groupId>{g}</groupId><artifactId>{a}</artifactId><version>1.0.0</version><scope>{s}</scope></dependency>"
        for (g, a), s in deps
    )
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion>'
        f"<groupId>sh.ocx</groupId><artifactId>ocx-sdk</artifactId><version>0.1.0</version>"
        f"<dependencies>{body}</dependencies></project>"
    )


def module(api, runtime):
    def variant(name, deps):
        return {"name": name, "dependencies": [{"group": g, "module": a, "version": {"requires": "1.0.0"}} for g, a in deps]}

    return json.dumps({"formatVersion": "1.1", "variants": [variant("apiElements", api), variant("runtimeElements", runtime)]})


class PublishCheck(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.repo = Path(tmp.name)
        self.dir = self.repo / "sh" / "ocx" / "ocx-sdk" / "0.1.0"
        self.dir.mkdir(parents=True)

    def write(self, pom_text=None, module_text=None):
        (self.dir / "ocx-sdk-0.1.0.pom").write_text(pom_text if pom_text is not None else pom([(JSPECIFY, "compile")]))
        (self.dir / "ocx-sdk-0.1.0.module").write_text(module_text if module_text is not None else module([JSPECIFY], []))

    def run_check(self):
        err = io.StringIO()
        with contextlib.redirect_stderr(err):
            code = publish_check.check(self.repo)
        return code, err.getvalue()

    def test_pass(self):
        self.write()
        self.assertEqual(self.run_check(), (0, ""))

    def test_extra_dependency_is_named(self):
        self.write(pom_text=pom([(JSPECIFY, "compile"), (GUAVA, "runtime")]))
        code, err = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("com.google.guava:guava", err)

    def test_extra_dependency_in_module_is_named(self):
        self.write(module_text=module([JSPECIFY], [GUAVA]))
        code, err = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("com.google.guava:guava", err)

    def test_jspecify_in_runtime_scope(self):
        self.write(pom_text=pom([(JSPECIFY, "runtime")]))
        code, err = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("org.jspecify:jspecify", err)
        self.assertIn("runtime", err)

    def test_jspecify_in_runtime_elements(self):
        self.write(module_text=module([JSPECIFY], [JSPECIFY]))
        code, err = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("runtimeElements", err)

    def test_jspecify_missing_from_api_elements(self):
        self.write(module_text=module([], []))
        code, err = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("apiElements", err)

    def test_missing_module_file(self):
        self.write()
        (self.dir / "ocx-sdk-0.1.0.module").unlink()
        code, err = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn(".module", err)

    def test_missing_pom_file(self):
        self.write()
        (self.dir / "ocx-sdk-0.1.0.pom").unlink()
        code, err = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn(".pom", err)

    def test_nothing_published(self):
        (self.dir).rmdir()
        code, err = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("ocx-sdk", err)


class Main(unittest.TestCase):
    """C-168: the publish goes to a temporary Maven repository, never to ~/.m2, and that repository is removed."""

    def run_main(self, publish, exit_code=0):
        seen = {}

        def fake_run(cmd, **kwargs):
            seen["cmd"] = cmd
            seen["repo"] = Path(next(a for a in cmd if a.startswith("-Dmaven.repo.local=")).split("=", 1)[1])
            if publish:
                publish(seen["repo"])
            return subprocess.CompletedProcess(cmd, exit_code)

        with mock.patch.object(publish_check.subprocess, "run", fake_run), contextlib.redirect_stderr(io.StringIO()):
            seen["code"] = publish_check.main([])
        return seen

    def good_repo(self, repo: Path):
        directory = repo / "sh" / "ocx" / "ocx-sdk" / "0.1.0"
        directory.mkdir(parents=True)
        (directory / "ocx-sdk-0.1.0.pom").write_text(pom([(JSPECIFY, "compile")]))
        (directory / "ocx-sdk-0.1.0.module").write_text(module([JSPECIFY], []))

    def test_the_publish_names_a_temporary_repository_and_removes_it_afterwards(self):
        seen = self.run_main(self.good_repo)
        self.assertEqual(seen["code"], 0)
        self.assertIn(":ocx-sdk:publishToMavenLocal", seen["cmd"])
        self.assertNotEqual(seen["repo"], Path.home() / ".m2" / "repository")
        self.assertFalse(seen["repo"].exists())

    def test_a_failing_publish_fails_and_still_removes_the_repository(self):
        seen = self.run_main(None, exit_code=3)
        self.assertEqual(seen["code"], 1)
        self.assertFalse(seen["repo"].exists())


if __name__ == "__main__":
    unittest.main()
