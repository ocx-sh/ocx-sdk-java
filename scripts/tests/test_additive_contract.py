"""Contract tests for scripts/additive_contract.py: the mutation builders, the verdict and the exit codes."""
import contextlib
import io
import json
import shutil
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import additive_contract as ac  # noqa: E402
import sdkgen_check  # noqa: E402

CASES = {case.name: case for case in ac.CASES}


def load(directory: Path) -> dict:
    return {name: json.loads((directory / name).read_text()) for name in ac.DOCS}


class Mutations(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tmp = Path(tmp.name)
        self.base = load(ac.BASE)

    def mutated(self, name: str) -> dict:
        ac.mutate(CASES[name], ac.BASE, self.tmp / name)
        return load(self.tmp / name)

    def changed(self, name: str) -> list[str]:
        new = self.mutated(name)
        return [doc for doc in ac.DOCS if new[doc] != self.base[doc]]

    def test_ten_additive_rows_and_three_negative_controls(self):
        kinds = [case.kind for case in ac.CASES]
        self.assertEqual((kinds.count("additive"), kinds.count("negative")), (10, 3))
        self.assertEqual(len(CASES), len(ac.CASES))

    def test_every_case_changes_the_contract_and_leaves_the_base_alone(self):
        before = {n: (ac.BASE / n).read_bytes() for n in ac.DOCS}
        for name in CASES:
            with self.subTest(name):
                self.assertTrue(self.changed(name))
        self.assertEqual(before, {n: (ac.BASE / n).read_bytes() for n in ac.DOCS})

    def test_each_case_touches_only_the_documents_its_row_names(self):
        expected = {
            "optional-field": ["reports.json"],
            "field-made-required": ["reports.json"],
            "new-values": ["errors.json", "reports.json"],
            "union-variant": ["reports.json"],
            "new-command": ["cli.json"],
            "optional-argument": ["cli.json"],
            "choice-value": ["cli.json"],
            "env-name": ["cli.json"],
            "report-root": ["reports.json"],
            "versions-moved": ["cli.json", "errors.json", "reports.json"],
            "required-argument": ["cli.json"],
            "output-mode-h1": ["cli.json"],
            "widened-argument-h2": ["cli.json"],
        }
        self.assertEqual(set(expected), set(CASES))
        for name, docs in expected.items():
            with self.subTest(name):
                self.assertEqual(self.changed(name), docs)

    def test_optional_field_is_not_required_and_a_made_required_field_is(self):
        clean = self.mutated("optional-field")["reports.json"]["$defs"]["Clean"]
        self.assertEqual((sorted(clean["properties"]), clean["required"]), (["items", "note"], ["items"]))
        about = self.mutated("field-made-required")["reports.json"]["$defs"]["About"]
        self.assertIn("channel", about["required"])
        self.assertNotIn("channel", self.base["reports.json"]["$defs"]["About"]["required"])

    def test_new_values_reach_the_enum_exit_code_slug_and_category(self):
        new = self.mutated("new-values")
        names = {n: [v["value"] for v in new["errors.json"]["$defs"][n]["x-ocx-enum"]] for n in ("ExitCode", "ErrorDetail", "ErrorCategory")}
        self.assertEqual((200, "proof_slug", "proof_category"), (names["ExitCode"][-1], names["ErrorDetail"][-1], names["ErrorCategory"][-1]))
        self.assertEqual(new["reports.json"]["$defs"]["WriteStatus"]["x-ocx-enum"][-1]["value"], "proof_state")

    def test_the_new_union_arm_precedes_the_unknown_arm_and_leaves_it_open(self):
        arms = self.mutated("union-variant")["reports.json"]["$defs"]["EntrySource"]["oneOf"]
        self.assertEqual(arms[-2]["properties"]["type"]["const"], "proof")
        self.assertTrue(arms[-1]["x-ocx-unknown-variant"])
        self.assertIn("proof", arms[-1]["properties"]["type"]["not"]["enum"])

    def test_new_command_and_optional_arguments_are_optional(self):
        cli = self.mutated("new-command")["cli.json"]
        self.assertEqual(ac._command(cli, ["tidy"])["args"], ac._command(cli, ["clean"])["args"])
        cli = self.mutated("optional-argument")["cli.json"]
        self.assertEqual([(a["id"], a["required"]) for a in ac._command(cli, ["clean"])["args"][-1:]], [("quiet", False)])
        scope = cli["root"]["args"][-1]
        self.assertEqual((scope["id"], scope["required"], scope["global"]), ("proof_scope", False, True))

    def test_choice_env_and_root_additions(self):
        cli = self.mutated("choice-value")["cli.json"]
        shells = [a["value"]["choices"] for c in ac._walk(cli["root"]) for a in c["args"] if a["id"] == "shell"]
        self.assertGreater(len(shells), 1)
        for choices in shells:
            self.assertEqual(choices, shells[0])
            self.assertEqual([c["value"] for c in choices].count("proof"), 1)
        env = self.mutated("env-name")["cli.json"]["env"][-1]
        self.assertEqual((env["name"], env["visibility"]), ("OCX_PROOF_NAME", "public"))
        reports = self.mutated("report-root")["reports.json"]
        self.assertIn("ProofReport", reports["reports"])
        self.assertIn("ProofReportRoot", reports["$defs"])

    def test_versions_move_up_in_all_three_documents(self):
        new = self.mutated("versions-moved")
        self.assertEqual(new["cli.json"]["schema_version"], self.base["cli.json"]["schema_version"] + 1)
        self.assertEqual(ac._command(new["cli.json"], ["clean"])["version"], ac._command(self.base["cli.json"], ["clean"])["version"] + 1)
        self.assertEqual(new["errors.json"]["properties"]["schema_version"]["const"], self.base["errors.json"]["properties"]["schema_version"]["const"] + 1)

    def test_negative_controls(self):
        cli = self.mutated("required-argument")["cli.json"]
        target = ac._command(cli, ["clean"])["args"][-1]
        self.assertEqual((target["id"], target["required"], target["position"]), ("target", True, 1))
        cli = self.mutated("output-mode-h1")["cli.json"]
        self.assertEqual(ac._command(cli, ["clean"])["output"], [{"type": "report", "root": "Clean"}, {"type": "shell_stream"}])
        cli = self.mutated("widened-argument-h2")["cli.json"]
        self.assertFalse(ac._arg(cli, ["import"], "input")["required"])
        self.assertTrue(ac._arg(self.base["cli.json"], ["import"], "input")["required"])

    def test_the_base_is_the_vendored_contract_directory(self):
        self.assertEqual(ac.BASE, ac.ROOT / "ocx-sdk" / "src" / "test" / "resources" / "contract")


class Verdict(unittest.TestCase):
    def test_table(self):
        additive, negative = CASES["optional-field"], CASES["output-mode-h1"]
        rows = [
            (additive, True, True, True, "japicmp clean"),
            (additive, False, True, False, "flagged by japicmp"),
            (additive, True, False, False, "flagged by callers"),
            (additive, False, False, False, "flagged by japicmp and callers"),
            (negative, True, True, False, "negative control passed"),
            (negative, False, True, True, "flagged by japicmp"),
            (negative, True, False, True, "flagged by callers"),
            (negative, False, False, True, "flagged by japicmp and callers"),
        ]
        for case, japicmp, callers, ok, text in rows:
            with self.subTest(case=case.name, japicmp=japicmp, callers=callers):
                got_ok, line = ac.verdict(case, japicmp, callers)
                self.assertEqual(got_ok, ok)
                self.assertIn(text, line)
                self.assertTrue(line.startswith("ok" if ok else "FAIL"))


class FakeProof:
    """A fake `run`: Gradle fails the proof comparison or the caller compile for the jars named in `flag`."""

    BREAKS = {":ocx-sdk:proofCompare": "API changes (report: x.txt):\n", ":ocx-sdk-consumers:compileCallers": "Caller.java:1: error: cannot find symbol\n"}

    def __init__(self, libs: Path, flag: dict[str, set[str]] | None = None, fail_jar: str | None = None, silent_failure: bool = False):
        self.libs, self.flag, self.fail_jar, self.commands, self.generated = libs, flag or {}, fail_jar, [], []
        self.silent_failure = silent_failure
        self.tree = None

    def generate(self, contract: Path, tree: Path) -> None:
        self.generated.append(contract.parent.name)
        tree.mkdir(parents=True)
        (tree / "Changed.java").write_text(contract.parent.name)

    def __call__(self, cmd: list[str]) -> ac.Done:
        code, output = self.run(cmd)
        return ac.Done(code, output)

    def run(self, cmd: list[str]) -> tuple[int, str]:
        self.commands.append(cmd)
        task = next(a for a in cmd if a.startswith(":"))
        props = [a for a in cmd if a.startswith("-P")]
        if task == ":ocx-sdk:jar":
            self.tree = next((p.split("=", 1)[1] for p in props if p.startswith("-Pocx.generated.dir=")), None)
            if self.fail_jar and self.tree and self.tree.endswith(str(Path(self.fail_jar) / "generated")):
                return 1, ""
            self.libs.mkdir(parents=True, exist_ok=True)
            (self.libs / "ocx-sdk-0.1.0.jar").write_bytes(self.tree.encode() if self.tree else b"base")
            (self.libs / "ocx-sdk-0.1.0-sources.jar").write_bytes(b"sources")
            return 0, ""
        jar = Path(next(p.split("=", 1)[1] for p in props if p.startswith(("-Pocx.proof.new=", "-Pocx.sdk.jar="))))
        case = jar.parent.name
        if case not in self.flag.get(task, set()):
            return 0, "BUILD SUCCESSFUL"
        return 1, "BUILD FAILED" if self.silent_failure else self.BREAKS[task]


class Prove(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tmp = Path(tmp.name)
        self.libs = self.tmp / "libs"

    def prove(self, flag=None, fail_jar=None, cases=ac.CASES, silent_failure=False):
        fake = FakeProof(self.libs, flag, fail_jar, silent_failure)
        out = io.StringIO()
        ok = ac.prove(cases, self.tmp / "work", fake, fake.generate, self.libs, out=out, committed=self.tmp / "committed")
        return ok, out.getvalue(), fake

    def flags_all_negatives(self):
        names = {c.name for c in ac.CASES if c.kind == "negative"}
        return {":ocx-sdk:proofCompare": names, ":ocx-sdk-consumers:compileCallers": set()}

    def test_every_additive_clean_and_every_negative_flagged_holds(self):
        ok, out, fake = self.prove(self.flags_all_negatives())
        self.assertTrue(ok, out)
        self.assertEqual(len(out.splitlines()), len(ac.CASES))
        self.assertEqual(fake.generated, [c.name for c in ac.CASES])

    def test_the_commands_follow_the_plan(self):
        _, _, fake = self.prove(self.flags_all_negatives(), cases=[CASES["optional-field"]])
        jar_cmd = fake.commands[2]
        self.assertEqual(jar_cmd[:2], [sys.executable, str(ac.ROOT / "scripts" / "gradle_run.py")])
        self.assertIn(":ocx-sdk:jar", jar_cmd)
        self.assertTrue(any(a.startswith("-Pocx.generated.dir=") and a.endswith(str(Path("optional-field") / "generated")) for a in jar_cmd))
        compare = fake.commands[3]
        self.assertTrue(any(a.startswith("-Pocx.proof.old=") and a.endswith("base.jar") for a in compare))
        self.assertTrue(any(a.startswith("-Pocx.proof.new=") and a.endswith(str(Path("optional-field") / "ocx-sdk.jar")) for a in compare))
        callers = fake.commands[4]
        self.assertEqual(callers[2:4], ["--legs", "25"])
        self.assertIn(":ocx-sdk-consumers:compileCallers", callers)
        self.assertTrue(any(a.startswith("-Pocx.sdk.jar=") and a.endswith(str(Path("optional-field") / "ocx-sdk.jar")) for a in callers))

    def test_a_negative_control_that_passes_is_a_failure(self):
        flag = self.flags_all_negatives()
        flag[":ocx-sdk:proofCompare"] = flag[":ocx-sdk:proofCompare"] - {"output-mode-h1"}
        ok, out, _ = self.prove(flag)
        self.assertFalse(ok)
        self.assertIn("output-mode-h1: negative control passed", out)

    def test_a_negative_control_flagged_by_the_callers_alone_holds(self):
        flag = {":ocx-sdk:proofCompare": set(), ":ocx-sdk-consumers:compileCallers": {c.name for c in ac.CASES if c.kind == "negative"}}
        ok, out, _ = self.prove(flag)
        self.assertTrue(ok, out)
        self.assertIn("negative  widened-argument-h2: flagged by callers", out)

    def test_an_additive_case_that_breaks_a_caller_is_a_failure(self):
        flag = self.flags_all_negatives()
        flag[":ocx-sdk-consumers:compileCallers"] = {"union-variant"}
        ok, out, _ = self.prove(flag)
        self.assertFalse(ok)
        self.assertIn("FAIL  additive  union-variant: flagged by callers", out)

    def test_a_jar_that_does_not_build_fails_that_case_and_the_rest_run(self):
        ok, out, fake = self.prove(self.flags_all_negatives(), fail_jar="new-command")
        self.assertFalse(ok)
        self.assertIn("new-command: the jar build failed", out)
        self.assertEqual(len(out.splitlines()), len(ac.CASES))

    def test_a_generator_error_fails_that_case(self):
        fake = FakeProof(self.libs)
        def generate(contract, tree):
            raise sdkgen_check.CheckError("generator exploded")
        out = io.StringIO()
        ok = ac.prove([CASES["env-name"]], self.tmp / "work", fake, generate, self.libs, out=out, committed=self.tmp / "committed")
        self.assertFalse(ok)
        self.assertIn("env-name: generator exploded", out.getvalue())

    def test_a_mutation_that_leaves_the_generated_tree_unchanged_is_a_failure(self):
        committed = self.tmp / "committed"
        committed.mkdir()
        (committed / "Changed.java").write_text("same")
        fake = FakeProof(self.libs)

        def generate(contract, tree):
            shutil.copytree(committed, tree)

        out = io.StringIO()
        ok = ac.prove([CASES["env-name"], CASES["required-argument"]], self.tmp / "work", fake, generate, self.libs, out=out, committed=committed)
        self.assertFalse(ok)
        self.assertEqual(out.getvalue().count("the mutation changed nothing in the generated tree"), 2)
        self.assertEqual([c for c in fake.commands if ":ocx-sdk:proofCompare" in c], [])

    def test_a_failure_that_names_no_api_break_is_not_a_flag_and_fails_every_kind_of_case(self):
        for step in (":ocx-sdk:proofCompare", ":ocx-sdk-consumers:compileCallers"):
            for name in ("env-name", "output-mode-h1"):
                with self.subTest(step=step, case=name):
                    shutil.rmtree(self.tmp / "work", ignore_errors=True)
                    ok, out, _ = self.prove({step: {name}}, cases=[CASES[name]], silent_failure=True)
                    self.assertFalse(ok)
                    self.assertIn(f"{name}: {step.rsplit(':', 1)[1]} exited 1 without naming an API break", out)
                    self.assertNotIn("flagged", out)

    def test_the_break_pattern_reads_the_report_and_the_three_compilers(self):
        for text in ("API changes (report: /x/proofCompare.txt):", "A.java:3: error: cannot find symbol", "e: file:///K.kt:3:1 Unresolved", "startup failed:\nG.groovy"):
            with self.subTest(text=text):
                self.assertTrue(ac.BREAK.search("noise\n" + text))
        for text in ("BUILD FAILED", "Could not resolve org.x:y", "Daemon disappeared", "> Task :a:b FAILED"):
            with self.subTest(text=text):
                self.assertFalse(ac.BREAK.search(text))

    def test_callers_that_fail_against_the_committed_jar_stop_the_proof(self):
        fake = FakeProof(self.libs, {":ocx-sdk-consumers:compileCallers": {"work"}})
        with self.assertRaises(ac.ProofError):
            ac.prove(ac.CASES, self.tmp / "work", fake, fake.generate, self.libs, out=io.StringIO())
        self.assertEqual(fake.generated, [])


class CommandLine(unittest.TestCase):
    def main(self, argv, prove_result=True, error=None):
        out, err = io.StringIO(), io.StringIO()
        patches = [
            mock.patch.object(sdkgen_check, "read_inputs", return_value=("", "")),
            mock.patch.object(ac, "prove", side_effect=error, return_value=prove_result),
        ]
        with patches[0], patches[1] as prove, contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = ac.main(argv, run=lambda cmd: ac.Done(0), env={})
        return code, out.getvalue(), err.getvalue(), prove

    def test_exit_0_when_every_case_holds_and_the_time_is_printed(self):
        code, out, _, prove = self.main([])
        self.assertEqual(code, 0)
        self.assertRegex(out, r"13 cases in \d+s: all hold")
        self.assertEqual(len(prove.call_args.args[0]), 13)

    def test_exit_1_when_a_case_fails(self):
        code, out, _, _ = self.main([], prove_result=False)
        self.assertEqual(code, 1)
        self.assertIn("FAILED", out)

    def test_exit_1_when_the_proof_cannot_start(self):
        code, _, err, _ = self.main([], error=ac.ProofError("no jar"))
        self.assertEqual((code, err), (1, "additive-proof: no jar\n"))

    def test_only_selects_cases_and_an_unknown_name_exits_2(self):
        code, _, _, prove = self.main(["--only", "env-name", "--only", "output-mode-h1"])
        self.assertEqual((code, [c.name for c in prove.call_args.args[0]]), (0, ["env-name", "output-mode-h1"]))
        code, _, err, _ = self.main(["--only", "nope"])
        self.assertEqual(code, 2)
        self.assertIn("unknown case nope", err)

    def test_the_generator_gets_the_mutated_contract_directory(self):
        calls = []
        with mock.patch.object(sdkgen_check, "run", side_effect=calls.append):
            with mock.patch.object(ac, "prove", return_value=True) as prove, mock.patch.object(sdkgen_check, "read_inputs", return_value=("", "")):
                with contextlib.redirect_stdout(io.StringIO()):
                    ac.main([], run=lambda cmd: ac.Done(0), env={"SDKGEN_SOURCE": "/bin/gen"})
                prove.call_args.args[3](Path("/c"), Path("/t"))
        self.assertEqual(calls, [["/bin/gen", "--lang", "java", "--out", str(Path("/t")), "--contract", str(Path("/c"))]])


if __name__ == "__main__":
    unittest.main()
