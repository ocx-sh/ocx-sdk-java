"""Contract tests for scripts/gate_proof.py (C-032), over a throwaway git tree and `python -c` commands."""
import contextlib
import io
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from scripts import gate_proof

CHECK = "import sys; bad = 'BAD' in open('f.txt').read(); print('boom' if bad else 'fine'); sys.exit(1 if bad else 0)"


def case(name, marker):
    return gate_proof.Case(name, [sys.executable, "-c", CHECK], marker, subs=(("f.txt", "good", "BAD"),))


class GateProof(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        (self.root / "f.txt").write_text("good\n")
        subprocess.run(["git", "init", "-q"], cwd=self.root, check=True)
        subprocess.run(["git", "add", "f.txt"], cwd=self.root, check=True)

    def run_cases(self, cases):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = gate_proof.run(cases, self.root)
        return code, out.getvalue()

    def test_a_case_that_fails_with_its_marker_passes(self):
        code, out = self.run_cases([case("planted", "boom")])
        self.assertEqual(code, 0)
        self.assertIn("caught  planted", out)

    def test_a_case_that_passes_or_misses_its_marker_exits_one(self):
        quiet = gate_proof.Case("quiet", [sys.executable, "-c", "pass"], "boom")
        code, out = self.run_cases([quiet, case("wrong marker", "absent")])
        self.assertEqual(code, 1)
        self.assertEqual(out.count("caught nothing it expected"), 2)

    def test_the_tree_is_fresh_for_each_case(self):
        code, _ = self.run_cases([case("one", "boom"), case("two", "boom")])
        self.assertEqual(code, 0)
        self.assertEqual((self.root / "f.txt").read_text(), "good\n")

    def test_a_base_file_is_in_the_tree_before_the_plant(self):
        probe = gate_proof.Case("probe", [sys.executable, "-c", CHECK.replace("f.txt", "p.txt")], "boom", subs=(("p.txt", "good", "BAD"),))
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = gate_proof.run([probe], self.root, base=(("p.txt", "good\n"),))
        self.assertEqual(code, 0)
        self.assertFalse((self.root / "p.txt").exists())

    def test_a_dropped_file_is_gone_from_the_scratch_tree_only(self):
        probe = gate_proof.Case("drop", [sys.executable, "-c", "import sys; sys.exit(0 if open('f.txt') else 1)"], "boom", drops=("f.txt",))
        code, out = self.run_cases([probe])
        self.assertEqual(code, 1)
        self.assertIn("the command exited 1 without", out)
        self.assertTrue((self.root / "f.txt").is_file())

    def test_a_drop_of_a_missing_file_does_not_apply(self):
        code, out = self.run_cases([gate_proof.Case("gone", [sys.executable, "-c", "pass"], "x", drops=("nothing.txt",))])
        self.assertEqual(code, 1)
        self.assertIn("plant did not apply", out)

    def test_a_plant_that_does_not_apply_fails(self):
        bad = gate_proof.Case("stale", [sys.executable, "-c", "pass"], "x", subs=(("f.txt", "nothing", "y"),))
        code, out = self.run_cases([bad])
        self.assertEqual(code, 1)
        self.assertIn("plant did not apply", out)


class RealCases(unittest.TestCase):
    """Every real case plants into the real tree: the failure that left gates:prove dead was a plant on a deleted file."""

    def test_every_plant_applies_to_the_tracked_files(self):
        base = ((gate_proof.SDK, gate_proof.PROBE),)
        for c in gate_proof.CASES:
            with self.subTest(c.name), tempfile.TemporaryDirectory() as tmp:
                tree = Path(tmp)
                for path in ({p for p, *_ in c.subs} | {c.flip} | set(c.drops)) - {"", gate_proof.SDK}:
                    (tree / path).parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(gate_proof.ROOT / path, tree / path)
                gate_proof.plant(gate_proof.Case("base", [], "", adds=base), tree)
                gate_proof.plant(c, tree)


class HandLayerCases(unittest.TestCase):
    """C-259: one case per hand-layer gate, each with the marker of the gate that must catch it."""

    EXPECTED = {
        "hand getMessage": "GateProbeHand.java",
        "hand ProcessBuilder": "handSourcesUseOnlyAllowedCalls() FAILED",
        "hand org.apache import": "handImportsStayInTheAllowlist() FAILED",
        "ignored knob in a provision source": "everyKnobHasAClassThatHolds() FAILED",
        "dropped hand export": "exportsEveryGeneratedAndHandPackage() FAILED",
        "hand MD5 call": "SECMD5: This API MD5",
        "failOnModification off": "removed-method (binary only): the comparison should fail",
    }

    def test_the_seven_cases_carry_their_marker(self):
        markers = {c.name: c.marker for c in gate_proof.CASES}
        for name, marker in self.EXPECTED.items():
            with self.subTest(name):
                self.assertEqual(markers.get(name), marker)

    def test_every_case_has_a_marker_and_a_gradle_case_runs_on_leg_25(self):
        for c in gate_proof.CASES:
            with self.subTest(c.name):
                self.assertTrue(c.marker.strip())
                if "gradle_run.py" in " ".join(c.cmd):
                    self.assertEqual(c.cmd[c.cmd.index("--legs") + 1], "25")

    def test_a_case_whose_marker_is_not_in_the_output_is_missed(self):
        """The red proof of C-259: the err case is caught with its marker and missed with another."""
        c = next(c for c in gate_proof.CASES if c.name == "hand getMessage")
        wrong = gate_proof.Case(c.name, c.cmd, "no such marker", c.subs, c.adds, c.flip)
        files = [p for p in gate_proof.tracked(gate_proof.ROOT) if p.startswith(("scripts/", "ocx-sdk/src/main/java/sh/ocx/sdk/"))]
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual(gate_proof.run_case(c, gate_proof.ROOT, files, Path(tmp), dict(os.environ)), "")
            self.assertIn("without 'no such marker'", gate_proof.run_case(wrong, gate_proof.ROOT, files, Path(tmp), dict(os.environ)))


class DocsCases(unittest.TestCase):
    """C-402 to C-406 and C-413: one case per script-level docs gate, each proved on a copy of the real tree."""

    EXPECTED = {
        "changed fence character": "DOC-EX-07: fence start-library-kotlin differs",
        "orphan example key": "source declares key 'gate-probe-java' and no page cites it",
        "example key no test runs": "example key 'start-library-java' has no DocExample.run",
        "setup-inputs row of a knob removed": "DOC-KNOB-02: knob 'OCX_INSTALL_FORCE' is honoured and is missing from the download table",
        "plugin download property without a row": "DOC-KNOB-06: the Gradle property 'sh.ocx.download.gateProbe' is missing from the download table",
        "page names a download property the source lacks": "DOC-KNOB-06: 'sh.ocx.download.gateBogus' is in the download table, but DownloadSettings.java has no such property",
        "docs:sources removed from ci:docs": "docs:sources",
        "page removed, sidebar entry kept": "INV-01: page 'library/session' is missing",
        "claim twice in the installed theme": "the claim appears 2 times",
        "cast with a home path": "holds the home path",
        "docs:record in ci:docs": "docs:record",
        "key line left in a built page": "the key line and the doc-begin and doc-end markers leave the fences only",
    }
    # Pure Python commands: each runs on the scratch copy with no site install and no browser.
    SCRIPT_CASES = [
        "changed fence character", "orphan example key", "example key no test runs", "page removed, sidebar entry kept",
        "setup-inputs row of a knob removed", "plugin download property without a row", "page names a download property the source lacks", "claim twice in the installed theme", "cast with a home path",
    ]
    NEEDS_TASK = ["docs:sources removed from ci:docs", "docs:record in ci:docs"]

    def case(self, name):
        return next(c for c in gate_proof.CASES if c.name == name)

    def run_named(self, names, control=False):
        cases = [self.case(n) for n in names]
        if control:
            cases = [gate_proof.Case(c.name, c.cmd, c.marker, node=c.node) for c in cases]
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = gate_proof.run(cases, gate_proof.ROOT)
        return code, out.getvalue()

    def test_the_docs_cases_carry_their_marker(self):
        markers = {c.name: c.marker for c in gate_proof.CASES}
        for name, marker in self.EXPECTED.items():
            with self.subTest(name):
                self.assertEqual(markers.get(name), marker)

    def test_the_script_level_cases_are_caught(self):
        code, out = self.run_named(self.SCRIPT_CASES)
        self.assertEqual(code, 0, out)
        self.assertEqual(out.count("caught  "), len(self.SCRIPT_CASES))

    @unittest.skipUnless(shutil.which("task"), "task is not installed")
    def test_the_task_graph_cases_are_caught(self):
        code, out = self.run_named(self.NEEDS_TASK)
        self.assertEqual(code, 0, out)

    def test_the_site_cases_borrow_the_install_and_name_the_assertion_they_plant_against(self):
        for name in ("script element in an API comment", "key line left in a built page"):
            self.assertTrue(self.case(name).node, name)
        self.assertNotIn("failing tests", self.case("key line left in a built page").marker)

    def test_a_site_case_without_an_install_is_reported_not_run(self):
        """A clean runner must not turn a missing install into a catch."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "root"
            root.mkdir()
            reason = gate_proof.run_case(self.case("key line left in a built page"), root, [], Path(tmp) / "scratch", dict(os.environ))
        self.assertIn("task docs:install", reason)

    @unittest.skipUnless(shutil.which("ocx") and (gate_proof.ROOT / "site" / "node_modules").is_dir(), "the docs group is not installed")
    def test_the_key_line_case_is_caught_by_its_assertion_and_passes_unplanted(self):
        c = self.case("key line left in a built page")
        files = gate_proof.tracked(gate_proof.ROOT)
        clean = gate_proof.Case("clean", c.cmd, c.marker, node=True)
        with tempfile.TemporaryDirectory() as tmp:
            env = dict(os.environ)
            self.assertEqual(gate_proof.run_case(c, gate_proof.ROOT, files, Path(tmp), env), "")
            self.assertEqual(gate_proof.run_case(clean, gate_proof.ROOT, files, Path(tmp), env), "the command exited 0")

    def test_the_commands_pass_on_the_unplanted_tree_so_each_case_can_fail(self):
        controls = ["changed fence character", "orphan example key", "example key no test runs", "page removed, sidebar entry kept"]
        code, out = self.run_named(controls, control=True)
        self.assertEqual(code, 1)
        self.assertEqual(out.count("the command exited 0"), len(controls), out)


class ApiCases(unittest.TestCase):
    """The API data: a hand edit is caught by `api:check`, and a script element in a comment fails the site's load."""

    EDIT = "hand-edited API data"
    SCRIPT = "script element in an API comment"

    def case(self, name):
        return next(c for c in gate_proof.CASES if c.name == name)

    def test_both_cases_plant_into_the_committed_data_and_name_their_marker(self):
        self.assertEqual(self.case(self.EDIT).cmd, [sys.executable, "scripts/api_data.py", "check"])
        self.assertEqual(self.case(self.EDIT).marker, "file(s) differ from the sources")
        self.assertEqual(self.case(self.SCRIPT).marker, "element <script> is not allowed")
        for name in (self.EDIT, self.SCRIPT):
            with self.subTest(name), tempfile.TemporaryDirectory() as tmp:
                tree = Path(tmp)
                path = self.case(name).subs[0][0]
                (tree / path).parent.mkdir(parents=True)
                shutil.copy2(gate_proof.ROOT / path, tree / path)
                gate_proof.plant(self.case(name), tree)
                self.assertNotEqual((tree / path).read_bytes(), (gate_proof.ROOT / path).read_bytes())

    @unittest.skipUnless(shutil.which("ocx") and (gate_proof.ROOT / "site" / "node_modules").is_dir(), "the docs group is not installed")
    def test_the_script_case_is_caught_and_its_command_passes_unplanted(self):
        c = self.case(self.SCRIPT)
        files = gate_proof.tracked(gate_proof.ROOT)
        clean = gate_proof.Case("clean", c.cmd, c.marker, node=c.node)
        with tempfile.TemporaryDirectory() as tmp:
            env = dict(os.environ)
            self.assertEqual(gate_proof.run_case(c, gate_proof.ROOT, files, Path(tmp), env), "")
            self.assertEqual(gate_proof.run_case(clean, gate_proof.ROOT, files, Path(tmp), env), "the command exited 0")


class PluginCases(unittest.TestCase):
    """C-360: a second plugin dependency and a matrix row above a JDK maximum, each caught by its gate."""

    DEP = "second plugin dependency"
    ROW = "matrix row above a JDK maximum"

    def case(self, name):
        return next(c for c in gate_proof.CASES if c.name == name)

    def test_the_dependency_case_runs_the_plugin_gate_and_names_the_dependency(self):
        c = self.case(self.DEP)
        self.assertEqual(c.cmd, gate_proof.gradle(":ocx-gradle-plugin:verifyNoRuntimeDependencies"))
        self.assertEqual(c.marker, "implementation:project :ocx-sdk-consumers")
        (path, _, new), = c.subs
        self.assertEqual(path, "ocx-gradle-plugin/build.gradle.kts")
        self.assertIn('implementation(project(":ocx-sdk-consumers"))', new)

    def test_the_dependency_plant_lands_in_the_plugin_dependency_block(self):
        with tempfile.TemporaryDirectory() as tmp:
            tree = Path(tmp)
            path = "ocx-gradle-plugin/build.gradle.kts"
            (tree / path).parent.mkdir(parents=True)
            shutil.copy2(gate_proof.ROOT / path, tree / path)
            gate_proof.plant(self.case(self.DEP), tree)
            lines = (tree / path).read_text().splitlines()
            at = lines.index('    implementation(project(":ocx-sdk-consumers"))')
            self.assertEqual(lines[at - 1], "dependencies {")
            self.assertIn('    api(project(":ocx-sdk"))', lines)

    def test_the_matrix_row_is_caught_and_the_clean_tree_passes(self):
        """The positive control: the same command exits 0 on the unplanted tree, so the case can fail."""
        c = self.case(self.ROW)
        files = [p for p in gate_proof.tracked(gate_proof.ROOT) if p.startswith("scripts/") or p in (
            "ocx-gradle-plugin/gradle-matrix.json", "gradle/wrapper/gradle-wrapper.properties")]
        self.assertIn("ocx-gradle-plugin/gradle-matrix.json", files)
        clean = gate_proof.Case("clean", c.cmd, c.marker)
        with tempfile.TemporaryDirectory() as tmp:
            env = dict(os.environ)
            self.assertEqual(gate_proof.run_case(c, gate_proof.ROOT, files, Path(tmp), env), "")
            self.assertEqual(gate_proof.run_case(clean, gate_proof.ROOT, files, Path(tmp), env), "the command exited 0")
            wrong = gate_proof.Case(c.name, c.cmd, "no such marker", c.subs)
            self.assertIn("without 'no such marker'", gate_proof.run_case(wrong, gate_proof.ROOT, files, Path(tmp), env))


class PinAndGeneratorCases(unittest.TestCase):
    """C-516 and the `generator:` compare: each case is caught on a copy of the tree and passes unplanted."""

    NAMES = ["stale version pin in a page", "drifted generator line"]

    def test_each_case_is_caught_and_its_command_passes_unplanted(self):
        files = gate_proof.tracked(gate_proof.ROOT)
        for name in self.NAMES:
            c = next(c for c in gate_proof.CASES if c.name == name)
            with self.subTest(name), tempfile.TemporaryDirectory() as tmp:
                env = dict(os.environ)
                self.assertEqual(gate_proof.run_case(c, gate_proof.ROOT, files, Path(tmp), env), "")
                clean = gate_proof.Case("clean", c.cmd, c.marker)
                self.assertEqual(gate_proof.run_case(clean, gate_proof.ROOT, files, Path(tmp), env), "the command exited 0")


class ReleaseCases(unittest.TestCase):
    """C-523: a version mismatch and a POM without its project url, each caught by its gate."""

    VERSION = "version mismatch"
    URL = "POM without project url"
    PUBLISHING = "build-logic/src/main/kotlin/ocx.publishing.gradle.kts"

    def case(self, name):
        return next(c for c in gate_proof.CASES if c.name == name)

    def test_the_version_case_runs_validate_and_names_both_versions(self):
        c = self.case(self.VERSION)
        self.assertEqual(c.cmd, [sys.executable, "scripts/version_gate.py", "validate", "--version", "0.1.0"])
        self.assertEqual(c.marker, "gradle.properties: version=0.0.1 differs from the requested version 0.1.0")
        (path, old, new), = c.subs
        self.assertEqual((path, old), ("gradle.properties", "version=0.1.0"))
        self.assertNotEqual(new, old)

    def test_the_url_case_runs_the_release_check_and_names_the_project_scope(self):
        c = self.case(self.URL)
        self.assertEqual(c.cmd, [sys.executable, "scripts/release_build.py", "check"])
        self.assertEqual(c.marker, "project: missing url")
        self.assertNotEqual(c.cmd[:len(gate_proof.GRADLE)], gate_proof.GRADLE)
        (path, old, new), = c.subs
        self.assertEqual((path, old), (self.PUBLISHING, "url.set(projectUrl)"))
        self.assertNotIn("url.set", new)

    def test_the_url_line_is_unique_in_the_publishing_plugin(self):
        text = (gate_proof.ROOT / self.PUBLISHING).read_text(encoding="utf-8")
        self.assertEqual(text.count("url.set(projectUrl)"), 1)

    def test_the_version_case_is_caught_and_the_clean_tree_passes(self):
        """The positive control: the same command exits 0 on the unplanted tree, so the case can fail."""
        c = self.case(self.VERSION)
        files = [p for p in gate_proof.tracked(gate_proof.ROOT) if p.startswith("scripts/") or p in ("gradle.properties", "CHANGELOG.md")]
        self.assertIn("gradle.properties", files)
        clean = gate_proof.Case("clean", [*c.cmd, "--dry-run"], c.marker)
        with tempfile.TemporaryDirectory() as tmp:
            env = dict(os.environ)
            self.assertEqual(gate_proof.run_case(c, gate_proof.ROOT, files, Path(tmp), env), "")
            self.assertEqual(gate_proof.run_case(clean, gate_proof.ROOT, files, Path(tmp), env), "the command exited 0")


class Wiring(unittest.TestCase):
    CASES = [
        gate_proof.Case("a", gate_proof.gradle(":ocx-sdk:checkstyleMain"), "x"),
        gate_proof.Case("b", gate_proof.gradle("compileJava"), "x"),
        gate_proof.Case("c", gate_proof.gradle("test", "jacocoTestCoverageVerification"), "x"),
        gate_proof.Case("d", gate_proof.gradle(":ocx-gradle-plugin:validatePlugins"), "x"),
        gate_proof.Case("f", gate_proof.gradle(":spotlessCheck"), "x"),
        gate_proof.Case("e", [sys.executable, "scripts/version_records.py"], "x"),
    ]
    LINT = {
        ":spotlessCheck",
        *(f"{m}:{t}" for m in (":ocx-sdk", ":ocx-gradle-plugin") for t in ("compileJava", "checkstyleMain", "checkstyleTest", "javadoc")),
        ":ocx-gradle-plugin:validatePlugins",
    }
    CHECK = LINT | {":ocx-sdk:test", ":ocx-sdk:testJdk17", ":ocx-sdk:jacocoTestCoverageVerification",
                    ":ocx-gradle-plugin:test", ":ocx-gradle-plugin:testJdk17"}

    def test_gate_tasks_are_the_gradle_arguments_without_flags(self):
        self.assertEqual(gate_proof.gate_tasks(self.CASES),
                         {":ocx-sdk:checkstyleMain", "compileJava", "test", "jacocoTestCoverageVerification",
                          ":ocx-gradle-plugin:validatePlugins", ":spotlessCheck"})

    def test_the_value_of_tests_is_not_a_task(self):
        cases = [gate_proof.Case("t", gate_proof.gradle(":ocx-sdk:test", "--tests", "a.B"), "x")]
        self.assertEqual(gate_proof.gate_tasks(cases), {":ocx-sdk:test"})

    def test_a_root_only_task_is_not_expanded_per_module(self):
        gaps = gate_proof.wiring_gaps(self.CASES, self.LINT, self.CHECK)
        self.assertEqual([g for g in gaps if "spotlessCheck" in g], [])

    def test_a_fully_wired_graph_has_no_gaps(self):
        self.assertEqual(gate_proof.wiring_gaps(self.CASES, self.LINT, self.CHECK), [])

    def test_a_gate_missing_from_lint_or_check_is_named(self):
        gaps = gate_proof.wiring_gaps(self.CASES, self.LINT - {":ocx-sdk:checkstyleMain"}, self.CHECK - {":ocx-sdk:testJdk17"})
        self.assertEqual(gaps, ["check lacks :ocx-sdk:testJdk17", "lint lacks :ocx-sdk:checkstyleMain"])

    def test_test_legs_are_not_required_in_lint(self):
        self.assertEqual([g for g in gate_proof.wiring_gaps(self.CASES, self.LINT, self.CHECK) if "test" in g.lower()], [])


if __name__ == "__main__":
    unittest.main()
