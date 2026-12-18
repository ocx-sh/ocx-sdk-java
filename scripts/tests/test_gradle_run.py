"""Contract tests for scripts/gradle_run.py (C-009), over a captured report and a fake gradlew."""
import contextlib
import io
import json
import os
import stat
import tempfile
import unittest
from pathlib import Path

from scripts import gradle_run

FIXTURE = json.loads((Path(__file__).parent / "fixtures" / "ocx_env_report.json").read_text())["reports"]
TOML = """[group.test.tools]
ocx = "ocx.sh/ocx/cli:0.7.0"
temurin-11 = "ocx.sh/adoptium/temurin:11.0.33"
temurin-17 = "ocx.sh/adoptium/temurin:17.0.21"
temurin-21 = "ocx.sh/adoptium/temurin:21.0.13"
temurin-25 = "ocx.sh/adoptium/temurin:25.0.5"
temurin-26 = "ocx.sh/adoptium/temurin:26.0.2"
corretto-21 = "ocx.sh/amazon/corretto:21.0.13"
"""
NOT_FOUND = {"exit_code": 79, "error": {"kind": "not_found", "detail": "package_not_found", "message": "gone"}}
NOT_IN_INDEX = {"exit_code": 79, "error": {"kind": "not_found", "detail": "not_in_index", "message": "no such tag"}}
T26 = "ocx.sh/adoptium/temurin:26.0.2"
T11 = "ocx.sh/adoptium/temurin:11.0.33"
# No captured report exists for Temurin 11: derive one from the Temurin 17 report with another JAVA_HOME.
T11_REPORT = {
    **FIXTURE["ocx.sh/adoptium/temurin:17.0.21"],
    "items": [
        {**row, "value": "/store/temurin-11"} if row["key"] == "JAVA_HOME" else row
        for row in FIXTURE["ocx.sh/adoptium/temurin:17.0.21"]["items"]
    ],
}
WITH_11 = {**FIXTURE, T11: T11_REPORT}


def home(ref):
    return next(r["value"] for r in FIXTURE[ref]["items"] if r["key"] == "JAVA_HOME")


class GradleRun(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        (self.root / "ocx.toml").write_text(TOML)
        self.dump = self.root / "dump.json"
        names = "JAVA_HOME JDK_TEMURIN_11 JDK_TEMURIN_17 JDK_TEMURIN_21 JDK_TEMURIN_25 JDK_TEMURIN_26 JDK_CORRETTO_21".split()
        if os.name == "nt":
            body = "@echo off\r\n" + "".join(f"echo {n}=%{n}%>>dump.txt\r\n" for n in names) + "exit /b %1\r\n"
            (self.root / "gradlew.bat").write_text(body)
        else:
            body = "#!/bin/sh\n" + "".join(f'echo "{n}=${n}" >> dump.txt\n' for n in names) + 'exit "$1"\n'
            wrapper = self.root / "gradlew"
            wrapper.write_text(body)
            wrapper.chmod(wrapper.stat().st_mode | stat.S_IEXEC)
        self.pulled = []

    def ocx(self, reports):
        def run(args):
            ref = args[-1]
            self.pulled.append(ref)
            if ref not in reports:
                return 1, ""
            return 0, json.dumps(reports[ref])
        return run

    def run_script(self, argv, reports=WITH_11):
        err = io.StringIO()
        with contextlib.redirect_stderr(err):
            code = gradle_run.main(argv, root=self.root, ocx=self.ocx(reports))
        dumped = {}
        dump = self.root / "dump.txt"
        if dump.exists():
            dumped = dict(line.strip().split("=", 1) for line in dump.read_text().splitlines())
        return code, dumped, err.getvalue()

    def test_default_leg_sets_java_home_and_pulls_only_temurin_25(self):  # C-009
        code, env, _ = self.run_script(["0"])
        self.assertEqual(code, 0)
        self.assertEqual(env["JAVA_HOME"], home("ocx.sh/adoptium/temurin:25.0.5"))
        self.assertEqual(self.pulled, ["ocx.sh/adoptium/temurin:25.0.5"])

    def test_all_legs_set_one_variable_per_jdk_from_the_ocx_key(self):  # C-009
        code, env, _ = self.run_script(["--legs", "all", "0"])
        self.assertEqual(code, 0)
        self.assertEqual(env["JDK_TEMURIN_17"], home("ocx.sh/adoptium/temurin:17.0.21"))
        self.assertEqual(env["JDK_CORRETTO_21"], home("ocx.sh/amazon/corretto:21.0.13"))
        self.assertNotEqual(env["JDK_TEMURIN_21"], env["JDK_CORRETTO_21"])

    def test_comma_list_selects_only_those_legs(self):  # C-009
        _, env, _ = self.run_script(["--legs", "temurin-17,corretto-21", "0"])
        self.assertIn("ocx.sh/adoptium/temurin:17.0.21", self.pulled)
        self.assertNotIn("ocx.sh/adoptium/temurin:26.0.2", self.pulled)
        self.assertEqual(env["JDK_TEMURIN_26"], "")

    def test_gradle_exit_code_passes_through(self):  # C-009
        self.assertEqual(self.run_script(["7"])[0], 7)

    def test_missing_leg_row_fails_naming_the_key(self):  # C-009 red
        reports = {k: v for k, v in FIXTURE.items() if k != T26}
        code, _, err = self.run_script(["--legs", "all", "0"], reports)
        self.assertNotEqual(code, 0)
        self.assertIn("temurin-26", err)

    def test_leg_without_platform_build_is_skipped_loudly(self):  # C-009
        code, env, err = self.run_script(["--legs", "all", "0"], {**FIXTURE, T26: NOT_FOUND})
        self.assertEqual(code, 0)
        self.assertEqual(err.count("SKIPPED"), 1)
        self.assertIn("temurin-26", err)
        self.assertEqual(env["JDK_TEMURIN_26"], "")

    def test_unpublished_pin_fails_instead_of_skipping(self):  # exit 79 is not always "no build"
        code, _, err = self.run_script(["--legs", "all", "0"], {**FIXTURE, T26: NOT_IN_INDEX})
        self.assertNotEqual(code, 0)
        self.assertNotIn("SKIPPED", err)
        self.assertIn("temurin-26", err)

    def test_repeated_leading_legs_last_wins(self):  # the task prepends --legs 25
        code, env, _ = self.run_script(["--legs", "25", "--legs", "all", "0"])
        self.assertEqual(code, 0)
        self.assertEqual(env["JDK_TEMURIN_17"], home("ocx.sh/adoptium/temurin:17.0.21"))

    def test_legs_11_pulls_temurin_11_and_the_host_jdk_only(self):
        code, env, _ = self.run_script(["--legs", "11", "0"])
        self.assertEqual(code, 0)
        self.assertEqual(env["JDK_TEMURIN_11"], "/store/temurin-11")
        self.assertEqual(sorted(self.pulled), sorted([T11, "ocx.sh/adoptium/temurin:25.0.5"]))

    def test_legs_25_and_11_together_set_both_variables(self):
        _, env, _ = self.run_script(["--legs", "25,11", "0"])
        self.assertEqual(env["JDK_TEMURIN_11"], "/store/temurin-11")
        self.assertEqual(env["JDK_TEMURIN_25"], home("ocx.sh/adoptium/temurin:25.0.5"))
        self.assertEqual(env["JDK_TEMURIN_17"], "")

    def test_all_excludes_temurin_11(self):
        code, env, _ = self.run_script(["--legs", "all", "0"])
        self.assertEqual(code, 0)
        self.assertNotIn(T11, self.pulled)
        self.assertEqual(env["JDK_TEMURIN_11"], "")
        self.assertEqual(len(self.pulled), 5, "the five test legs, each once")

    def test_temurin_11_missing_from_ocx_toml_is_named(self):
        (self.root / "ocx.toml").write_text(TOML.replace('temurin-11 = "ocx.sh/adoptium/temurin:11.0.33"\n', ""))
        code, _, err = self.run_script(["--legs", "11", "0"])
        self.assertEqual(code, 1)
        self.assertIn("temurin-11", err)


if __name__ == "__main__":
    unittest.main()
