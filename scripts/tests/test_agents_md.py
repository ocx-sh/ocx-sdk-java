import re
import shutil
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
TEXT = (ROOT / "AGENTS.md").read_text(encoding="utf-8")


def named_tasks():
    """Task names AGENTS.md backticks: the lead span of each bullet and every `task <name>` span."""
    names = set(re.findall(r"^- `([a-z][\w:-]*)`", TEXT, re.M))
    names |= set(re.findall(r"`task ([a-z][\w:-]*)", TEXT))
    return names


class AgentsMd(unittest.TestCase):
    def test_has_no_todo(self):
        self.assertNotIn("TODO", TEXT)

    def test_names_some_tasks(self):
        self.assertGreater(len(named_tasks()), 20)

    @unittest.skipUnless(shutil.which("task"), "task is not installed")
    def test_every_backticked_task_exists(self):
        out = subprocess.run(["task", "--list-all", "--color=false"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
        listed = {line.split()[1].rstrip(":") for line in out.splitlines() if line.startswith("* ")}
        self.assertEqual(sorted(named_tasks() - listed), [])

    def test_names_the_hand_layer_tasks_and_packages(self):
        # C-258: each new root task is a bullet, each Gradle task is named in prose, never as a bullet lead.
        self.assertTrue({"lint:knobs", "lint:err"} <= named_tasks())
        for gradle_task in ("provisionTest", "integrationTest", "consumerTest", "spotbugsMain", "japicmpSelfTest"):
            self.assertIn(f"`{gradle_task}`", TEXT)
            self.assertNotIn(f"- `{gradle_task}`", TEXT)
        for package in ("sh.ocx.sdk.session", "sh.ocx.sdk.retry", "sh.ocx.sdk.provision"):
            self.assertIn(package, TEXT)

    def test_codeowners_assigns_the_lock_files(self):
        text = (ROOT / ".github" / "CODEOWNERS").read_text(encoding="utf-8")
        for path in ("gradle.lockfile", "buildscript-gradle.lockfile", "gradle/verification-metadata.xml", "build-logic/"):
            self.assertRegex(text, rf"(?m)^/?{re.escape(path)}\s+@michael-herwig$")


if __name__ == "__main__":
    unittest.main()
