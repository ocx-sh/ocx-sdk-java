"""Tests of `release_build.py`: the `check` driver and the environment of its children, over a fake Gradle."""
import contextlib
import io
import os
import shutil
import stat
import subprocess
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
LISTING = {listing!r}
import json, os, shutil, sys
from pathlib import Path
with Path(os.environ["FAKE_LOG"]).open("a") as log:
    log.write(json.dumps({{"args": sys.argv[1:], "env": dict(os.environ)}}) + "\\n")
if os.environ.get("FAKE_FAIL") or os.environ.get("FAKE_FAIL_ARG", "-") in sys.argv[1:]:
    sys.exit(3)
if "--dry-run" in sys.argv[1:]:
    alone = [a for a in sys.argv[1:] if a.startswith(":")]  # a sign task listed by itself
    print((alone and os.environ.get("FAKE_LISTING_ALONE")) or os.environ.get("FAKE_LISTING") or LISTING)
    sys.exit(0)
# FAKE_CACHE says how the signed call touches a configuration cache: add, change or print (a Gradle line), in FAKE_CACHE_DIR below the cwd.
action = os.environ.get("FAKE_CACHE", "")
entry = Path.cwd() / os.environ.get("FAKE_CACHE_DIR", ".gradle/configuration-cache") / "entry.bin"
if action == "add":
    entry.parent.mkdir(parents=True, exist_ok=True)
    entry.with_name("added.bin").write_bytes(b"\\x8f" * 32)
elif action == "change":
    entry.write_bytes(b"\\x01" * entry.stat().st_size)  # same size: only the time tells
    os.utime(entry, ns=(entry.stat().st_atime_ns, entry.stat().st_mtime_ns + 10**9))
elif action == "print":
    print("Configuration cache entry stored.")
elif action == "reuse":
    print("Reusing configuration cache.")
shutil.copytree(os.environ["FAKE_FIXTURE"], Path.cwd() / "build" / "central-staging", dirs_exist_ok=True)
"""


# The order of a real `publishToStaging --dry-run` (shortened): each module lists `apiCompat` before its first sign and publish task.
GOOD_LISTING = "\n".join(
    [
        ":cleanCentralStaging SKIPPED",
        ":ocx-gradle-plugin:apiCompat SKIPPED",
        ":ocx-gradle-plugin:generatePomFileForPluginMavenPublication SKIPPED",
        ":ocx-gradle-plugin:signPluginMavenPublication SKIPPED",
        ":ocx-gradle-plugin:publishPluginMavenPublicationToStagingRepository SKIPPED",
        ":ocx-sdk:compileJava SKIPPED",
        ":ocx-sdk:apiCompat SKIPPED",
        ":ocx-sdk:signMavenJavaPublication SKIPPED",
        ":ocx-sdk:publishMavenJavaPublicationToStagingRepository SKIPPED",
        ":publishToStaging SKIPPED",
    ]
)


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
        stub.write_text(STUB.format(python=sys.executable, listing=GOOD_LISTING))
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

    def test_gradle_metadata_files_in_staging_do_not_fail_the_check(self) -> None:
        (self.fixture / "sh" / "ocx" / "ocx-sdk" / "maven-metadata.xml").write_text("<metadata/>")
        code, out = self.run_main("check")
        self.assertEqual(code, 0, out)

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
# The signed call carries the key at configuration time, so it never uses the configuration cache.
SIGNED_PUBLISH = ["publishToStaging", "--no-configuration-cache"]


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
        self.assertEqual([c["args"] for c in self.calls()], [SIGNED_PUBLISH])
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


class SourceScanTest(unittest.TestCase):
    def test_release_build_names_no_network_client_and_no_upload_module(self) -> None:
        text = Path(rb.__file__).read_text()
        self.assertGreater(len(text), 1000)  # a scan of an empty read would pass
        for forbidden in ("central_upload", "urllib.request", "http.client"):
            self.assertNotIn(forbidden, text)


PORTAL = ":ocx-gradle-plugin:verifyPortalMetadata"
PASSED = "release dry run PASSED: validated locally, nothing was uploaded, nothing is published"
LISTING_CALL = ["publishToStaging", "--dry-run", "--no-configuration-cache"]
SIGN_CALLS = [[f":{m}:{t}", "--dry-run", "--no-configuration-cache"] for m, t in (("ocx-gradle-plugin", "signPluginMavenPublication"), ("ocx-sdk", "signMavenJavaPublication"))]


class DryRunRefusalTest(CheckCase):
    def test_each_secret_family_is_refused_by_name_before_anything_runs(self) -> None:
        for name in (KEY, "ORG_GRADLE_PROJECT_signingInMemoryKeyId", "CENTRAL_PORTAL_USERNAME", "CENTRAL_PORTAL_TOKEN", "GRADLE_PUBLISH_KEY", "GRADLE_PUBLISH_SECRET"):
            with self.subTest(name=name):
                code, out = self.run_main("dry-run", env={**self.env, name: ""})  # even an empty value counts as set
                self.assertEqual(code, 1)
                self.assertEqual(len(out.strip().splitlines()), 1, out)
                self.assertIn(name, out)
                self.assertFalse(self.log.exists())


@unittest.skipUnless(cf.gpg_available(), "gpg is not installed")
class DryRunTest(CheckCase):
    """`dry-run` over the fake Gradle; the throwaway key is replaced by the fixture's signer except where the key itself is tested."""

    signer: cf.Signer

    @classmethod
    def setUpClass(cls) -> None:
        cls.signer = cf.Signer("dry-run-test")
        cls.addClassCleanup(cls.signer.close)

    def setUp(self) -> None:
        super().setUp()
        self.fixture = cf.build_repo(self.tmp / "signed", VERSION, self.signer)
        self.env["FAKE_FIXTURE"] = str(self.fixture)
        self.env["PATH"] = os.environ["PATH"]
        patch = mock.patch.object(rb, "throwaway_key", side_effect=self.fake_key)
        patch.start()
        self.addCleanup(patch.stop)
        self.key_homes: list[Path] = []
        self.passphrases: list[str] = []
        # The real repro_check.py would copy this worktree and build it; the stage is tested with a stand-in.
        self.fake_repro = self.tmp / "fake_repro.py"
        self.fake_repro.write_text("import json, os, sys\nopen(os.environ['FAKE_LOG'] + '.repro', 'w').write(json.dumps(sys.argv[1:]))\nsys.exit(int(os.environ.get('FAKE_REPRO_EXIT', '0')))\n")
        repro = mock.patch.object(rb, "REPRO_CHECK", self.fake_repro)
        repro.start()
        self.addCleanup(repro.stop)

    def fake_key(self, home: Path, passphrase: str) -> tuple[str, str] | None:
        self.key_homes.append(home)
        self.passphrases.append(passphrase)
        print("release dry run: key ok", flush=True)
        return self.signer.secret_key(), "dry-run-test"

    def test_stages_run_in_order_and_the_last_line_is_passed(self) -> None:
        code, out = self.run_main("dry-run")
        self.assertEqual(code, 0, out)
        lines = [line for line in out.splitlines() if line.startswith("release dry run")]
        self.assertEqual(
            lines,
            [
                "release dry run: key ok",
                "release dry run: publish ok",
                "release dry run: keyring ok",
                "release dry run: pack ok",
                "release dry run: check ok",
                "release dry run: configuration cache untouched ok",
                "release dry run: task listing ok",
                "release dry run: task listing of :ocx-gradle-plugin:signPluginMavenPublication ok",
                "release dry run: task listing of :ocx-sdk:signMavenJavaPublication ok",
                "release dry run: apiCompat order ok",
                "release dry run: plugin portal ok",
                "release dry run: reproducible ok",
                PASSED,
            ],
        )
        self.assertEqual(out.strip().splitlines()[-1], PASSED)
        self.assertEqual([c["args"] for c in self.calls()], [SIGNED_PUBLISH, LISTING_CALL, *SIGN_CALLS, [PORTAL]])

    def test_every_child_carries_the_marker_and_the_portal_stage_no_signing_variable(self) -> None:
        self.assertEqual(self.run_main("dry-run")[0], 0)
        publish, *_listings, portal = self.calls()
        self.assertEqual(publish["env"]["OCX_RELEASE_DRY_RUN"], "1")
        self.assertEqual(portal["env"]["OCX_RELEASE_DRY_RUN"], "1")
        self.assertTrue(publish["env"][KEY])
        self.assertFalse([k for k in portal["env"] if k.startswith("ORG_GRADLE_PROJECT_signing")])

    def test_the_throwaway_key_has_a_passphrase_and_never_reaches_the_output(self) -> None:
        code, out = self.run_main("dry-run")
        self.assertEqual(code, 0, out)
        self.assertEqual(self.calls()[0]["env"][KEY_PASSWORD], self.passphrases[0])
        self.assertGreaterEqual(len(self.passphrases[0]), 16)
        self.assertNotIn(self.passphrases[0], out)
        self.assertEqual(self.calls()[0]["env"][KEY_ID], "dry-run-test")
        self.assertNotIn("PRIVATE KEY BLOCK", out)

    def test_the_key_home_is_gone_after_success_and_after_failure(self) -> None:
        for fail in ("", "publishToStaging", PORTAL):
            with self.subTest(fail=fail):
                self.key_homes.clear()
                self.run_main("dry-run", env={**self.env, "FAKE_FAIL_ARG": fail} if fail else None)
                self.assertEqual(len(self.key_homes), 1)
                self.assertFalse(self.key_homes[0].exists())

    def test_a_failing_plugin_portal_stage_names_itself_and_stops(self) -> None:
        code, out = self.run_main("dry-run", env={**self.env, "FAKE_FAIL_ARG": PORTAL})
        self.assertEqual(code, 1)
        self.assertIn("release dry run FAILED at plugin portal", out)
        self.assertNotIn("PASSED", out)
        self.assertNotIn("reproducible", out)

    def test_a_failing_bundle_skips_the_later_stages(self) -> None:
        code, out = self.run_main("dry-run", env={**self.env, "FAKE_FAIL_ARG": "publishToStaging"})
        self.assertEqual(code, 1)
        self.assertIn("release dry run FAILED at publish", out)
        self.assertNotIn("plugin portal", out)
        self.assertNotIn("PASSED", out)

    def test_a_failing_key_stage_runs_nothing(self) -> None:
        with mock.patch.object(rb, "throwaway_key", side_effect=lambda home, passphrase: print("release dry run FAILED at key") or None):
            code, out = self.run_main("dry-run")
        self.assertEqual(code, 1)
        self.assertIn("release dry run FAILED at key", out)
        self.assertFalse(self.log.exists())

    def test_the_reproducible_stage_runs_repro_check_against_staging(self) -> None:
        import json

        code, out = self.run_main("dry-run")
        self.assertEqual(code, 0, out)
        self.assertIn("release dry run: reproducible ok", out)
        self.assertEqual(out.strip().splitlines()[-1], PASSED)
        args = json.loads(Path(f"{self.log}.repro").read_text())
        self.assertEqual(args, ["--against", str(rb.staging_dir(self.root))])

    def test_the_bundle_goes_beside_the_directory_the_upload_reads(self) -> None:
        code, out = self.run_main("dry-run")
        self.assertEqual(code, 0, out)
        zip_name = f"ocx-sdk-{VERSION}-central-bundle.zip"
        self.assertTrue((self.root / "build" / "central-bundle-dry-run" / zip_name).is_file())
        self.assertEqual(list((self.root / "build" / "central-bundle").glob("*.zip")) if (self.root / "build" / "central-bundle").exists() else [], [])

    def seed_cache(self, directory: str = ".gradle/configuration-cache") -> Path:
        cache = self.root / directory
        cache.mkdir(parents=True)
        (cache / "entry.bin").write_bytes(b"\xa5" * 16)  # an encrypted-looking entry of an earlier run
        return cache

    def run_with_cache(self, action: str, directory: str = ".gradle/configuration-cache") -> tuple[int, str]:
        return self.run_main("dry-run", env={**self.env, "FAKE_CACHE": action, "FAKE_CACHE_DIR": directory})

    def assert_cache_failure(self, code: int, out: str) -> None:
        self.assertEqual(code, 1, out)
        self.assertIn("release dry run FAILED at configuration cache untouched", out)
        self.assertNotIn("PASSED", out)
        self.assertNotIn("plugin portal", out)

    def test_a_signed_call_that_adds_or_changes_a_cache_file_fails_the_dry_run(self) -> None:
        for action in ("add", "change"):
            for directory in (".gradle/configuration-cache", "ocx-sdk/.gradle/configuration-cache"):
                with self.subTest(action=action, directory=directory):
                    shutil.rmtree(self.root / ".gradle", ignore_errors=True)
                    shutil.rmtree(self.root / "ocx-sdk", ignore_errors=True)
                    self.seed_cache(directory)
                    self.assert_cache_failure(*self.run_with_cache(action, directory))

    def test_a_signed_call_that_adds_a_cache_where_none_existed_fails_the_dry_run(self) -> None:
        self.assert_cache_failure(*self.run_with_cache("add"))

    def test_a_signed_call_that_reports_a_stored_or_reused_entry_fails_the_dry_run(self) -> None:
        self.seed_cache()
        for action, line in (("print", "Configuration cache entry stored."), ("reuse", "Reusing configuration cache.")):
            with self.subTest(action=action):
                code, out = self.run_with_cache(action)
                self.assert_cache_failure(code, out)
                self.assertIn(line, out.split("FAILED at configuration cache untouched")[1])

    def test_a_signed_call_that_touches_no_cache_passes_beside_an_existing_one(self) -> None:
        self.seed_cache()
        self.seed_cache("ocx-sdk/.gradle/configuration-cache")
        code, out = self.run_main("dry-run")
        self.assertEqual(code, 0, out)
        self.assertIn("release dry run: configuration cache untouched ok", out)

    def test_the_cache_comparison_names_each_way_a_file_differs(self) -> None:
        one, two, three = Path("a"), Path("b"), Path("c")
        before = {one: (1, 1), two: (2, 2), three: (3, 3)}
        after = {one: (1, 1), two: (2, 9), Path("d"): (4, 4)}
        found = rb.cache_changes(before, after, ["Calculating task graph", "BUILD SUCCESSFUL"])
        self.assertEqual(found, ["b changed", "c removed", "d added"])
        self.assertEqual(rb.cache_changes(before, before, ["Configuration cache entry reused."]), ["Configuration cache entry reused."])
        self.assertEqual(rb.cache_changes(before, before, ["Calculating task graph as no configuration cache is available"]), [])

    def test_a_listing_with_apicompat_after_a_sign_task_fails_the_dry_run(self) -> None:
        wrong = GOOD_LISTING.replace(":ocx-sdk:apiCompat SKIPPED\n", "").replace(":ocx-sdk:publishMaven", ":ocx-sdk:apiCompat SKIPPED\n:ocx-sdk:publishMaven")
        code, out = self.run_main("dry-run", env={**self.env, "FAKE_LISTING": wrong})
        self.assertEqual(code, 1, out)
        self.assertIn("release dry run FAILED at apiCompat order: :ocx-sdk:apiCompat comes after :ocx-sdk:signMavenJavaPublication", out)
        self.assertNotIn("plugin portal", out)
        self.assertNotIn("PASSED", out)

    def test_a_sign_task_listed_without_apicompat_fails_the_dry_run(self) -> None:
        # The listing of publishToStaging is right; the sign task alone has no edge to apiCompat.
        alone = ":ocx-sdk:compileJava SKIPPED\n:ocx-sdk:signMavenJavaPublication SKIPPED"
        code, out = self.run_main("dry-run", env={**self.env, "FAKE_LISTING_ALONE": alone})
        self.assertEqual(code, 1, out)
        self.assertIn("release dry run FAILED at apiCompat order", out)
        self.assertIn(":ocx-sdk:apiCompat is not listed", out)
        self.assertNotIn("plugin portal", out)

    def test_a_failing_task_listing_names_itself_and_stops(self) -> None:
        code, out = self.run_main("dry-run", env={**self.env, "FAKE_FAIL_ARG": "--dry-run"})
        self.assertEqual(code, 1)
        self.assertIn("release dry run FAILED at task listing", out)
        self.assertNotIn("plugin portal", out)

    def test_a_failing_reproducible_stage_names_itself_and_never_passes(self) -> None:
        code, out = self.run_main("dry-run", env={**self.env, "FAKE_REPRO_EXIT": "1"})
        self.assertEqual(code, 1)
        self.assertIn("release dry run FAILED at reproducible", out)
        self.assertNotIn("PASSED", out)


@unittest.skipUnless(cf.gpg_available(), "gpg is not installed")
class ThrowawayKeyTest(unittest.TestCase):
    def test_the_key_is_made_in_a_short_home_under_the_passphrase(self) -> None:
        home = Path(tempfile.mkdtemp(prefix="release-key-test-", dir="/tmp"))
        self.addCleanup(lambda: subprocess.run(["gpgconf", "--homedir", str(home), "--kill", "all"], capture_output=True, check=False))
        self.addCleanup(shutil.rmtree, home, ignore_errors=True)
        home.chmod(0o700)
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            made = rb.throwaway_key(home, "a-passphrase")
        self.assertIsNotNone(made)
        secret, key_id = made
        self.assertIn("BEGIN PGP PRIVATE KEY BLOCK", secret)
        self.assertRegex(key_id, r"^[0-9A-F]{8}$")
        self.assertIn("release dry run: key ok", out.getvalue())
        self.assertNotIn("PRIVATE KEY BLOCK", out.getvalue())
        listed = subprocess.run(["gpg", "--homedir", str(home), "--no-tty", "--list-keys", "--with-colons"], capture_output=True, text=True, check=True).stdout
        self.assertIn("ocx dry run <dry-run@invalid>", listed)
        self.assertTrue(listed.count(key_id) >= 1)

    def test_a_missing_gpg_fails_the_key_stage(self) -> None:
        out = io.StringIO()
        with mock.patch.dict(os.environ, {"PATH": "/nonexistent"}), contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            self.assertIsNone(rb.throwaway_key(Path(tempfile.gettempdir()), "a-passphrase"))
        self.assertIn("needs gpg", out.getvalue())
        self.assertIn("release dry run FAILED at key", out.getvalue())


class HelpersTest(unittest.TestCase):
    def test_compat_order_gaps_name_each_wrong_listing(self) -> None:
        good = GOOD_LISTING.splitlines()
        self.assertEqual(rb.compat_order_gaps(good), [])
        without = [line for line in good if "apiCompat" not in line]
        self.assertEqual(rb.compat_order_gaps(without), [":ocx-sdk:apiCompat is not listed", ":ocx-gradle-plugin:apiCompat is not listed"])
        late = [line for line in good if "ocx-gradle-plugin:apiCompat" not in line]
        late.insert(late.index(":ocx-gradle-plugin:publishPluginMavenPublicationToStagingRepository SKIPPED") + 1, ":ocx-gradle-plugin:apiCompat SKIPPED")
        self.assertEqual(rb.compat_order_gaps(late), [":ocx-gradle-plugin:apiCompat comes after :ocx-gradle-plugin:signPluginMavenPublication"])
        # Another module's gate does not count: apiCompat of the plugin before the SDK signs proves nothing for the SDK.
        swapped = [line.replace(":ocx-sdk:apiCompat", ":ocx-sdk-consumers:apiCompat") for line in good]
        self.assertEqual(rb.compat_order_gaps(swapped), [":ocx-sdk:apiCompat is not listed"])
        self.assertEqual(len(rb.compat_order_gaps([])), 2)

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
