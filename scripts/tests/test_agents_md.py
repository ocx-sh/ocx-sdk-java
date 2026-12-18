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


# The first segment of every task namespace of taskfile.yml; a backticked `<namespace>:<name>` span names a task.
NAMESPACES = "ci|lock|grim|gradle|scripts|test|docs|gates|sdkgen|api|lint|publish|plugin|release"

# The tasks of the Gradle plugin (C-355).
PLUGIN_TASKS = [
    "plugin:dists", "plugin:warm", "plugin:matrix-check", "plugin:matrix-refresh",
    "plugin:functional", "plugin:functional-deep", "plugin:check-publication",
]

# The tasks of the docs site (C-416) that AGENTS.md must name.
DOCS_TASKS = [
    "docs:check", "docs:install", "docs:build", "docs:links", "docs:lighthouse", "docs:examples", "docs:bridge",
    "docs:inventory", "docs:sources", "docs:serve", "docs:clean", "docs:record", "docs:render", "test:docs",
]


# The tasks of the API data (the doclet of tools/apidoc and site/api-data) that AGENTS.md must name.
API_TASKS = ["api:generate", "api:check", "api:test"]


def listed_tasks():
    out = subprocess.run(["task", "--list-all", "--color=false"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
    return {line.split()[1].rstrip(":") for line in out.splitlines() if line.startswith("* ")}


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

    @unittest.skipUnless(shutil.which("task"), "task is not installed")
    def test_every_backticked_namespaced_span_is_a_task(self):
        # Prose mentions count too: a renamed task leaves its old name in a sentence.
        spans = set(re.findall(rf"`((?:{NAMESPACES}):[\w:-]+)`", TEXT))
        self.assertGreater(len(spans), 20)
        self.assertEqual(sorted(spans - listed_tasks()), [])

    def test_the_ci_lines_list_the_tasks_of_taskfile_yml_in_order(self):
        # A ci:* bullet names the namespaced tasks its taskfile entry runs, in that order; `gradle:run` is written as "Gradle".
        taskfile = (ROOT / "taskfile.yml").read_text(encoding="utf-8")
        checked = 0
        for name, line in re.findall(r"^- `(ci:[\w-]+)`: (.*)$", TEXT, re.M):
            block = re.search(rf"^  {re.escape(name)}:\n(.*?)(?=^  \S|\Z)", taskfile, re.M | re.S)
            self.assertIsNotNone(block, name)
            ran = [t for t in re.findall(r"- task: ([\w:-]+)", block.group(1)) if t != "gradle:run"]
            named = re.findall(rf"`((?:{NAMESPACES}):[\w:-]+)`", re.split(r"\.(?:\s|$)", line)[0])  # the first sentence
            self.assertEqual(named, ran, name)
            checked += 1
        self.assertGreaterEqual(checked, 5)

    @unittest.skipUnless(shutil.which("task"), "task is not installed")
    def test_every_plugin_task_exists(self):
        self.assertEqual([n for n in PLUGIN_TASKS if n not in listed_tasks()], [])

    @unittest.skipUnless(shutil.which("task"), "task is not installed")
    def test_names_every_docs_task_and_the_examples_module(self):
        # C-416: each docs task is a task and AGENTS.md names it; the module and the template rule are stated.
        self.assertEqual([n for n in DOCS_TASKS if n not in listed_tasks()], [])
        self.assertEqual([n for n in DOCS_TASKS if n not in named_tasks()], [])
        self.assertIn("ocx-docs-examples", TEXT)
        self.assertIn("deploy-site.yml", TEXT)

    @unittest.skipUnless(shutil.which("task"), "task is not installed")
    def test_names_the_api_data_tasks_and_the_generated_data_rule(self):
        self.assertEqual([n for n in API_TASKS if n not in listed_tasks()], [])
        self.assertEqual([n for n in API_TASKS if n not in named_tasks()], [])
        for word in ("tools/apidoc", "site/api-data", "api:generate"):
            self.assertIn(word, TEXT)
        self.assertNotIn("docs:javadoc", TEXT)

    def test_names_the_hand_layer_tasks_and_packages(self):
        # C-258: each new root task is a bullet, each Gradle task is named in prose, never as a bullet lead.
        self.assertTrue({"lint:knobs", "lint:err"} <= named_tasks())
        for gradle_task in ("provisionTest", "integrationTest", "consumerTest", "spotbugsMain", "japicmpSelfTest"):
            self.assertIn(f"`{gradle_task}`", TEXT)
            self.assertNotIn(f"- `{gradle_task}`", TEXT)
        for package in ("sh.ocx.sdk.session", "sh.ocx.sdk.retry", "sh.ocx.sdk.provision"):
            self.assertIn(package, TEXT)

    @unittest.skipUnless(shutil.which("task"), "task is not installed")
    def test_every_release_task_is_a_bullet(self):
        # C-524: each release: task is the lead span of a bullet.
        release = {t for t in listed_tasks() if t.startswith("release:")}
        self.assertGreater(len(release), 8)
        self.assertEqual(sorted(release - named_tasks()), [])

    def test_names_the_release_scripts_and_variables(self):
        for script in ("central_upload.py", "release_build.py", "central_bundle.py", "version_gate.py", "repro_check.py"):
            self.assertIn(f"`{script}`", TEXT)
        for name in ("CENTRAL_PORTAL_USERNAME", "SIGNING_KEY", "GRADLE_PUBLISH_KEY", "OCX_RELEASE_DRY_RUN"):
            self.assertIn(f"`{name}", TEXT)
        self.assertIn("`release.yml`", TEXT)

    def test_the_docs_check_line_names_every_root_page_of_the_taskfile(self):
        taskfile = (ROOT / "taskfiles" / "docs.taskfile.yml").read_text(encoding="utf-8")
        line = re.search(r"(?m)^\s+ALL_PAGES:\n\s+sh: (.*)$", taskfile).group(1)
        root_pages = re.findall(r"\b([A-Z]+\.md)\b", line)
        self.assertIn("RELEASING.md", root_pages)
        bullet = re.search(r"(?m)^- `docs:check`: .*$", TEXT).group(0)
        self.assertEqual([page for page in root_pages if f"`{page}`" not in bullet], [])

    def test_codeowners_assigns_the_lock_files(self):
        text = (ROOT / ".github" / "CODEOWNERS").read_text(encoding="utf-8")
        for path in ("gradle.lockfile", "buildscript-gradle.lockfile", "gradle/verification-metadata.xml", "build-logic/"):
            self.assertRegex(text, rf"(?m)^/?{re.escape(path)}\s+@michael-herwig$")


if __name__ == "__main__":
    unittest.main()
