"""Contract tests for scripts/structure_check.py (C-011, C-015, C-018, C-021, C-033, C-516), over a throwaway git tree."""
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

from scripts import structure_check, version_gate

REPO = Path(__file__).resolve().parents[2]
GOOD = {
    "gradle.properties": "org.gradle.caching=true\nversion=1.2.3\n",
    "build-logic/src/conv.gradle.kts": 'options.compilerArgs.addAll(listOf("-Xlint:removal", "-Werror"))\n',
    "ocx-sdk/build.gradle.kts": "plugins { id(\"conv\") }\n",
    "ocx-sdk/buildscript-gradle.lockfile": "empty=classpath\n",
    "ocx-sdk/src/test/resources/junit-platform.properties": "# comment\njunit.jupiter.execution.parallel.enabled = false\n",
    "taskfile.yml": "vars:\n  # `python3` is absent on Windows.\n  PYTHON: '{{if eq OS \"windows\"}}python{{else}}python3{{end}}'\n",
    "taskfiles/x.taskfile.yml": "tasks:\n  a:\n    cmds:\n      - \"{{.PYTHON}} scripts/a.py\"\n",
}


class Structure(unittest.TestCase):
    def tree(self, **edits):
        """GOOD plus the real pin sites set to 1.2.3, then the edits keyed by path with `/` written as `__`; a None value deletes the file."""
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        for path, text in GOOD.items():
            (root / path).parent.mkdir(parents=True, exist_ok=True)
            (root / path).write_text(text)
        for path, _, _ in version_gate.PIN_SITES:
            (root / path).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy(REPO / path, root / path)
        version_gate.bump(root, "1.2.3")
        for path, text in {k.replace("__", "/"): v for k, v in edits.items()}.items():
            if text is None:
                (root / path).unlink()
            else:
                (root / path).parent.mkdir(parents=True, exist_ok=True)
                (root / path).write_text(text)
        subprocess.run(["git", "init", "-q"], cwd=root, check=True)
        return root

    def problems(self, **edits):
        return structure_check.check(self.tree(**edits))

    def test_a_clean_tree_passes_with_the_python_variable_and_comments(self):
        self.assertEqual(self.problems(), [])

    def test_the_real_repository_passes(self):
        self.assertEqual(structure_check.check(), [])

    def test_org_gradle_key_in_a_module_fails(self):
        out = self.problems(**{"ocx-sdk__gradle.properties": "org.gradle.caching=true\n"})
        self.assertEqual([p[:5] for p in out], ["C-011"])
        self.assertIn("ocx-sdk/gradle.properties:1", out[0])

    def test_subprojects_block_fails_but_a_comment_does_not(self):
        self.assertEqual(len(self.problems(**{"ocx-sdk__build.gradle.kts": "subprojects {\n}\n"})), 1)
        self.assertEqual(self.problems(**{"ocx-sdk__build.gradle.kts": "// no allprojects { } here\n"}), [])

    def test_a_second_werror_file_fails(self):
        out = self.problems(**{"ocx-sdk__build.gradle.kts": '"-Werror"\n'})
        self.assertIn("C-015 -Werror is set in 2 files", out[0])

    def test_no_werror_at_all_fails(self):
        out = self.problems(**{"build-logic__src__conv.gradle.kts": None})
        self.assertIn("C-015 -Werror is set in 0 files", out[0])

    def test_xlint_all_fails(self):
        out = self.problems(**{"build-logic__src__conv.gradle.kts": '"-Xlint:all", "-Werror"\n'})
        self.assertEqual(len(out), 1)
        self.assertIn("-Xlint:all", out[0])

    def test_a_module_without_a_buildscript_lockfile_fails(self):
        out = self.problems(**{"ocx-sdk__buildscript-gradle.lockfile": None})
        self.assertEqual([p[:5] for p in out], ["C-021"])
        self.assertIn("ocx-sdk/buildscript-gradle.lockfile", out[0])

    def test_a_foreign_junit_key_fails(self):
        out = self.problems(**{"ocx-sdk__src__test__resources__junit-platform.properties": "cucumber.x = 1\n"})
        self.assertEqual([p[:5] for p in out], ["C-018"])

    def test_literal_python3_or_gradlew_in_a_task_fails(self):
        out = self.problems(**{"taskfiles__x.taskfile.yml": "tasks:\n  a:\n    cmds:\n      - python3 a.py\n      - ./gradlew check\n"})
        self.assertEqual([p[:5] for p in out], ["C-033", "C-033"])

    def test_a_pin_site_that_differs_from_the_version_fails(self):  # C-516
        out = self.problems(**{"ocx-gradle-plugin__src__functionalTest__snippets__kotlin__apply.kts": 'plugins { id("sh.ocx") version "1.2.2" }\n'})
        self.assertEqual([p[:5] for p in out], ["C-516"])
        self.assertIn("apply.kts: pin 1.2.2 differs from version=1.2.3", out[0])

    def test_a_site_that_lost_its_pin_fails(self):  # C-516
        out = self.problems(**{"docs__start__library.mdx": "The jar is `ocx-sdk-1.2.3.jar`.\n"})
        self.assertEqual([p[:5] for p in out], ["C-516"])
        self.assertIn("docs/start/library.mdx: found 1 version pins, expected 3", out[0])

    def test_a_missing_site_fails(self):  # C-516
        out = self.problems(**{"docs__start__plugin.mdx": None})
        self.assertEqual({p[:5] for p in out}, {"C-516"})
        self.assertIn("docs/start/plugin.mdx: pin site is unreadable", out[0])


if __name__ == "__main__":
    unittest.main()
