"""Tests of `release_build.py`: the `check` driver and the environment of its children, over a fake Gradle."""
import contextlib
import io
import os
import stat
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from scripts import release_build as rb
from scripts.tests import central_fixture as cf

VERSION = "1.2.3"
# The stub stands in for scripts/gradle_run.py (OCX_RELEASE_GRADLE): it logs its arguments and environment and copies
# the fixture repository named by FAKE_FIXTURE into build/central-staging below the working directory.
STUB = """#!{python}
import json, os, shutil, sys
from pathlib import Path
with Path(os.environ["FAKE_LOG"]).open("a") as log:
    log.write(json.dumps({{"args": sys.argv[1:], "env": dict(os.environ)}}) + "\\n")
if os.environ.get("FAKE_FAIL"):
    sys.exit(3)
shutil.copytree(os.environ["FAKE_FIXTURE"], Path.cwd() / "build" / "central-staging", dirs_exist_ok=True)
"""


class CheckCase(unittest.TestCase):
    def setUp(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tmp = Path(tmp.name)
        self.root = self.tmp / "repo"
        self.root.mkdir()
        (self.root / "gradle.properties").write_text(f"org.gradle.daemon=true\nversion={VERSION}\n")
        self.fixture = cf.build_repo(self.tmp / "fixture", VERSION)
        self.log = self.tmp / "gradle.log"
        stub = self.tmp / "fake-gradle"
        stub.write_text(STUB.format(python=sys.executable))
        stub.chmod(stub.stat().st_mode | stat.S_IXUSR)
        self.env = {
            "OCX_RELEASE_GRADLE": str(stub),
            "FAKE_LOG": str(self.log),
            "FAKE_FIXTURE": str(self.fixture),
            "PATH": "/nonexistent",  # no gpg on the path: `check` must not need it
        }

    def run_main(self, *argv: str, env: dict[str, str] | None = None) -> tuple[int, str]:
        out = io.StringIO()
        with mock.patch.dict(os.environ, self.env if env is None else env, clear=True), contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            code = rb.main(list(argv), root=self.root)
        return code, out.getvalue()

    def calls(self) -> list[dict]:
        import json

        return [json.loads(line) for line in self.log.read_text().splitlines()]


class CheckTest(CheckCase):
    def test_clean_fixture_passes_without_gpg(self) -> None:
        code, out = self.run_main("check")
        self.assertEqual(code, 0, out)
        self.assertIn("release dry run: publish ok", out)
        self.assertIn("release dry run: check ok", out)
        self.assertEqual([c["args"] for c in self.calls()], [["publishToStaging"]])

    def test_missing_url_fails_with_the_finding_lines(self) -> None:
        cf.strip_pom_element(cf.file_path(self.fixture, "ocx-sdk", VERSION, ".pom"), "url")
        code, out = self.run_main("check")
        self.assertEqual(code, 1)
        self.assertIn("release dry run FAILED at check", out)
        self.assertIn("url", out.split("release dry run: publish ok")[1])
        self.assertIn("ocx-sdk", out)

    def test_failing_gradle_stops_before_the_check(self) -> None:
        code, out = self.run_main("check", env={**self.env, "FAKE_FAIL": "1"})
        self.assertEqual(code, 1)
        self.assertIn("release dry run FAILED at publish", out)
        self.assertNotIn("check ok", out)

    def test_check_builds_unsigned_and_carries_no_dry_run_marker(self) -> None:
        env = {**self.env, "ORG_GRADLE_PROJECT_signingInMemoryKey": "SECRET", "OCX_RELEASE_DRY_RUN": "1"}
        self.assertEqual(self.run_main("check", env=env)[0], 0)
        child = self.calls()[0]["env"]
        self.assertNotIn("OCX_RELEASE_DRY_RUN", child)
        self.assertFalse([k for k in child if k.startswith("ORG_GRADLE_PROJECT_signing")])

    def test_missing_version_line_fails(self) -> None:
        (self.root / "gradle.properties").write_text("org.gradle.daemon=true\n")
        code, out = self.run_main("check")
        self.assertEqual(code, 1)
        self.assertIn("version", out)
        self.assertFalse(self.log.exists())


KEY = "ORG_GRADLE_PROJECT_signingInMemoryKey"
KEY_ID = "ORG_GRADLE_PROJECT_signingInMemoryKeyId"
KEY_PASSWORD = "ORG_GRADLE_PROJECT_signingInMemoryKeyPassword"


@unittest.skipUnless(cf.gpg_available(), "gpg is not installed")
class BundleTest(CheckCase):
    """`bundle` over the fake Gradle: the fixture it copies is signed with one throwaway key, the environment carries one."""

    signer: cf.Signer
    other: cf.Signer

    @classmethod
    def setUpClass(cls) -> None:
        cls.signer = cf.Signer("bundle-test")
        cls.addClassCleanup(cls.signer.close)
        cls.other = cf.Signer("bundle-other")
        cls.addClassCleanup(cls.other.close)

    def setUp(self) -> None:
        super().setUp()
        self.fixture = cf.build_repo(self.tmp / "signed", VERSION, self.signer)
        self.env["FAKE_FIXTURE"] = str(self.fixture)
        self.env["PATH"] = os.environ["PATH"]
        self.signing = {KEY: self.signer.secret_key(), KEY_ID: "bundle-test", KEY_PASSWORD: ""}

    def run_bundle(self, signing: dict[str, str] | None = None) -> tuple[int, str]:
        return self.run_main("bundle", env={**self.env, **(self.signing if signing is None else signing)})

    def test_bundle_publishes_packs_and_checks_with_the_public_key(self) -> None:
        code, out = self.run_bundle()
        self.assertEqual(code, 0, out)
        for name in ("publish", "pack", "check"):
            self.assertIn(f"release dry run: {name} ok", out)
        self.assertEqual([c["args"] for c in self.calls()], [["publishToStaging"]])
        self.assertTrue((self.root / "build" / "central-bundle" / f"ocx-sdk-{VERSION}-central-bundle.zip").is_file())
        self.assertEqual(self.calls()[0]["env"][KEY], self.signing[KEY])

    def test_empty_passphrase_proceeds(self) -> None:
        self.assertEqual(self.signing[KEY_PASSWORD], "")
        self.assertEqual(self.run_bundle()[0], 0)

    def test_each_missing_variable_is_named_and_nothing_is_built(self) -> None:
        for name in (KEY, KEY_ID, KEY_PASSWORD):
            with self.subTest(name=name):
                code, out = self.run_bundle({k: v for k, v in self.signing.items() if k != name})
                self.assertEqual(code, 1)
                self.assertEqual(len(out.strip().splitlines()), 1, out)
                self.assertIn(name, out)
                self.assertFalse(self.log.exists())

    def test_first_missing_variable_is_the_one_named(self) -> None:
        code, out = self.run_bundle({})
        self.assertEqual(code, 1)
        self.assertIn(KEY, out)
        self.assertNotIn(KEY_ID, out)

    def test_key_text_never_appears_in_the_output(self) -> None:
        for fixture_fail in ("", "1"):
            with self.subTest(gradle_fails=bool(fixture_fail)):
                out = self.run_main("bundle", env={**self.env, **self.signing, "FAKE_FAIL": fixture_fail})[1]
                self.assertNotIn("PRIVATE KEY BLOCK", out)
                self.assertNotIn(self.signing[KEY].splitlines()[3], out)

    def test_failing_gradle_stops_before_the_key_is_imported(self) -> None:
        homes = []
        real = tempfile.mkdtemp
        with mock.patch.object(rb.tempfile, "mkdtemp", side_effect=lambda *a, **k: homes.append(real(*a, **k)) or homes[-1]):
            code, out = self.run_main("bundle", env={**self.env, **self.signing, "FAKE_FAIL": "1"})
        self.assertEqual(code, 1)
        self.assertIn("release dry run FAILED at publish", out)
        self.assertEqual(homes, [])

    def test_temporary_home_is_gone_after_a_failure(self) -> None:
        cf.corrupt(cf.file_path(self.fixture, "ocx-sdk", VERSION, ".jar"))
        homes = []
        real = tempfile.mkdtemp
        with mock.patch.object(rb.tempfile, "mkdtemp", side_effect=lambda *a, **k: homes.append(real(*a, **k)) or homes[-1]):
            code, out = self.run_bundle()
        self.assertEqual(code, 1)
        self.assertIn("release dry run FAILED at check", out)
        self.assertEqual(len(homes), 1)
        self.assertFalse(Path(homes[0]).exists())

    def test_temporary_home_is_gone_after_success(self) -> None:
        homes = []
        real = tempfile.mkdtemp
        with mock.patch.object(rb.tempfile, "mkdtemp", side_effect=lambda *a, **k: homes.append(real(*a, **k)) or homes[-1]):
            self.assertEqual(self.run_bundle()[0], 0)
        self.assertEqual(len(homes), 1)
        self.assertFalse(Path(homes[0]).exists())

    def test_a_bundle_signed_by_another_key_fails_the_check(self) -> None:
        signing = {**self.signing, KEY: self.other.secret_key()}
        code, out = self.run_bundle(signing)
        self.assertEqual(code, 1)
        self.assertIn("release dry run FAILED at check", out)
        self.assertIn("signature does not verify", out)

    def test_an_unusable_key_fails_at_the_keyring_stage(self) -> None:
        code, out = self.run_bundle({**self.signing, KEY: "not a key"})
        self.assertEqual(code, 1)
        self.assertIn("release dry run FAILED at keyring", out)
        self.assertNotIn("pack ok", out)

    def test_no_gpg_refuses_before_gradle(self) -> None:
        self.env["PATH"] = "/nonexistent"
        code, out = self.run_bundle()
        self.assertEqual(code, 1)
        self.assertIn("gpg", out)
        self.assertFalse(self.log.exists())


class HelpersTest(unittest.TestCase):
    def test_child_env_marker_only_in_dry_run(self) -> None:
        base = {"A": "1", "OCX_RELEASE_DRY_RUN": "0"}
        self.assertNotIn("OCX_RELEASE_DRY_RUN", rb.child_env(base, dry_run=False))
        self.assertEqual(rb.child_env(base, dry_run=True)["OCX_RELEASE_DRY_RUN"], "1")
        self.assertEqual(rb.child_env(base, dry_run=True)["A"], "1")

    def test_gradle_command_uses_gradle_run_on_jdk_25(self) -> None:
        root = Path("/repo")
        with mock.patch.dict(os.environ, {}, clear=True):
            cmd = rb.gradle_command(["publishToStaging"], root)
        self.assertEqual(cmd, [sys.executable, str(root / "scripts" / "gradle_run.py"), "--legs", "25", "publishToStaging"])

    def test_stage_prints_ok_and_failed_lines(self) -> None:
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            self.assertEqual(rb.stage("one", [sys.executable, "-c", "pass"]), 0)
            self.assertEqual(rb.stage("two", [sys.executable, "-c", "raise SystemExit(4)"]), 4)
        self.assertEqual(out.getvalue().splitlines(), ["release dry run: one ok", "release dry run FAILED at two"])


if __name__ == "__main__":
    unittest.main()
