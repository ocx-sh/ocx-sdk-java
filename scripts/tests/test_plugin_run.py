"""Contract tests for scripts/plugin_run.py: row selection, command lines, shards, the docker policy and the one-line failures."""
import contextlib
import io
import json
import os
import shutil
import stat
import tempfile
import unittest
from pathlib import Path

from scripts import plugin_matrix, plugin_run

FIXTURES = Path(__file__).parent / "fixtures" / "plugin"
MATRIX = json.loads((FIXTURES / "gradle-matrix.json").read_text())
TOML = """[group.test.tools]
ocx = "ocx.sh/ocx/cli:0.7.0-canary_1"
ocx-previous = "ocx.sh/ocx/cli:0.6.8_1"
"""
PROPERTIES = "ocx-sdk.tested-ocx=0.7.0\n"


def rows(os_name="linux", tier="deep", which="all", jdk=None):
    return plugin_run.select_rows(MATRIX, os_name, tier, which, jdk)


class Selection(unittest.TestCase):
    def test_all_is_every_row_of_the_tier(self):
        self.assertEqual([str(r) for r in rows()], plugin_matrix.rows_for(MATRIX, "linux", "deep"))

    def test_floor_and_current_pick_by_gradle_version(self):
        self.assertEqual({r.gradle for r in rows(which="floor")}, {"8.14.9"})
        self.assertEqual({r.gradle for r in rows(which="current")}, {"9.3.1"})
        self.assertGreaterEqual(len(rows(which="floor")), 3, "17, 21 and the +11 row")

    def test_one_version_picks_its_rows(self):
        self.assertEqual([str(r) for r in rows(which="9.1.0")], ["9.1.0 17"])

    def test_the_jdk_filter_narrows(self):
        self.assertEqual({r.jdk for r in rows(jdk="corretto-21")}, {"corretto-21"})

    def test_a_version_outside_the_matrix_is_one_line(self):
        with self.assertRaises(plugin_run.RunError) as raised:
            rows(which="7.0")
        self.assertEqual(len(str(raised.exception).splitlines()), 1)
        self.assertIn("gradle 7.0 is not in the matrix", str(raised.exception))

    def test_an_empty_selection_is_an_error_and_never_a_green_run(self):
        for kwargs in ({"os_name": "macos", "tier": "basic"}, {"jdk": "26", "which": "floor"}):
            with self.assertRaises(plugin_run.RunError, msg=kwargs):
                rows(**kwargs)


class Shards(unittest.TestCase):
    def test_every_row_lands_in_exactly_one_shard(self):
        everything = rows()
        for count in (1, 2, 3, 5):
            parts = [plugin_run.shard_rows(everything, (i, count)) for i in range(1, count + 1)]
            self.assertEqual(sorted(str(r) for part in parts for r in part), sorted(str(r) for r in everything))
            self.assertTrue(all(parts), f"{count} shards over {len(everything)} rows leave none empty")

    def test_a_malformed_shard_is_one_line(self):
        for bad in ("0/2", "3/2", "1-2", "x", "1/0"):
            with self.assertRaises(plugin_run.RunError, msg=bad):
                plugin_run.parse_shard(bad)
        self.assertEqual(plugin_run.parse_shard("2/3"), (2, 3))


class CommandLines(unittest.TestCase):
    def args(self, row_text, tier="deep", tests=()):
        return plugin_run.gradle_args(plugin_matrix.parse_row(row_text), tier, Path("/d/gradle-8.14.9-bin.zip"), list(tests))

    def test_a_plain_row(self):
        self.assertEqual(
            self.args("8.14.9 17"),
            ["--legs", "17", ":ocx-gradle-plugin:functionalTest", "-Pocx.plugin.gradle=8.14.9",
             "-Pocx.plugin.dist=file:///d/gradle-8.14.9-bin.zip", "-Pocx.plugin.jdk=17", "-Pocx.plugin.tier=deep"],
        )

    def test_the_second_jdk_the_tag_and_the_filters_are_passed(self):
        args = self.args("8.14.9 17 +11 tags=floor", "basic", ["a.B", "c.*"])
        self.assertEqual(args[:2], ["--legs", "17,11"])
        self.assertIn("-Pocx.plugin.tags=floor", args)
        self.assertEqual(args[-4:], ["--tests", "a.B", "--tests", "c.*"])

    def test_a_vendor_leg_is_named_as_is(self):
        args = self.args("9.3.1 corretto-21")
        self.assertEqual(args[1], "corretto-21")
        self.assertIn("-Pocx.plugin.jdk=corretto-21", args)

    def test_no_tag_means_no_tags_property(self):
        self.assertFalse([a for a in self.args("8.14.9 17") if "tags" in a])

    def test_slugs_are_unique_over_the_whole_matrix(self):
        """JUnit files of different rows must not overwrite each other in target/reports/junit."""
        slugs = [plugin_run.row_slug(os_name, tier, plugin_matrix.parse_row(text))
                 for os_name, tiers in MATRIX["rows"].items() for tier, texts in tiers.items() for text in texts]
        self.assertGreaterEqual(len(slugs), 20)
        self.assertEqual(len(slugs), len(set(slugs)), slugs)


class Main(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        (self.root / "ocx.toml").write_text(TOML)
        (self.root / "gradle.properties").write_text(PROPERTIES)
        (self.root / "ocx-gradle-plugin").mkdir()
        shutil.copy(FIXTURES / "gradle-matrix.json", self.root / "ocx-gradle-plugin" / "gradle-matrix.json")
        self.gradle_calls = []
        # A fake interpreter target: plugin_run starts `sys.executable scripts/gradle_run.py`, so the root holds a recorder script.
        scripts = self.root / "scripts"
        scripts.mkdir()
        (scripts / "gradle_run.py").write_text(
            "import json, os, sys\n"
            "with open(os.environ['PLUGIN_RUN_LOG'], 'a') as log:\n"
            "    log.write(json.dumps({'args': sys.argv[1:], 'binary': os.environ.get('OCX_SDK_TEST_BINARY'),\n"
            "                          'previous': os.environ.get('OCX_SDK_TEST_PREVIOUS_BINARY'),\n"
            "                          'registry': os.environ.get('OCX_SDK_TEST_REGISTRY'),\n"
            "                          'home': os.environ.get('OCX_SDK_TEST_OCX_HOME')}) + '\\n')\n"
            "if os.environ.get('PLUGIN_RUN_FAIL') == ' '.join(sys.argv[1:]).split('plugin.gradle=')[1].split()[0]:\n"
            "    sys.exit(3)\n"
        )
        self.log = self.root / "calls.log"
        self.collected = []
        self.extra_env = {"PLUGIN_RUN_LOG": str(self.log)}

    def go(self, argv, docker=True, environ=None, registry_events=None, host="linux", registry_error=None, verify=None):
        events = registry_events if registry_events is not None else []

        @contextlib.contextmanager
        def registry():
            events.append("up")
            if registry_error:
                raise registry_error
            try:
                yield {"OCX_SDK_TEST_REGISTRY": "localhost:5999"}
            finally:
                events.append("down")

        def fetch(matrix, versions, dest):
            return [dest / plugin_matrix.dist_name(v) for v in versions]

        def collect(args):
            self.collected.append(list(args))
            return 0

        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = plugin_run.main(
                argv, root=self.root, environ={"PATH": os.environ["PATH"], **self.extra_env, **(environ or {})},
                binary_for=lambda task, binding: f"/bin/{binding}", collect=collect, docker_up=lambda: docker,
                registry=registry, fetch=fetch, host=lambda: host,
                **({"verify": verify} if verify else {}), warm=lambda root, store: None,
            )
        calls = [json.loads(line) for line in self.log.read_text().splitlines()] if self.log.exists() else []
        return code, calls, err.getvalue()

    def test_one_run_per_row_serially_with_the_accept_binary_and_the_previous_one(self):
        code, calls, _ = self.go(["--tier", "basic"])
        self.assertEqual(code, 0)
        self.assertEqual(len(calls), 4)
        self.assertEqual({c["binary"] for c in calls}, {"/bin/ocx"})
        self.assertEqual({c["previous"] for c in calls}, {"/bin/ocx-previous"})
        self.assertEqual({c["home"] for c in calls}, {str(self.root / "build" / "plugin-ocx-home")})
        self.assertEqual(len(self.collected), 4, "the results of every row are collected right after it")

    def test_the_registry_is_up_for_the_runs_and_down_after_them(self):
        events = []
        _, calls, _ = self.go(["--tier", "basic", "--rows", "floor"], registry_events=events)
        self.assertEqual(events, ["up", "down"])
        self.assertEqual({c["registry"] for c in calls}, {"localhost:5999"})

    def test_no_registry_means_no_container_and_no_variable(self):
        events = []
        _, calls, _ = self.go(["--tier", "basic", "--no-registry"], registry_events=events)
        self.assertEqual(events, [])
        self.assertEqual({c["registry"] for c in calls}, {None})

    def test_without_docker_the_registry_tests_are_skipped_with_one_line(self):
        code, calls, err = self.go(["--tier", "basic"], docker=False)
        self.assertEqual(code, 0)
        self.assertEqual(err.count("registry tests skipped: docker not found"), 1)
        self.assertEqual(len(calls), 4)

    def test_without_docker_under_ci_the_run_fails_before_any_row(self):
        code, calls, err = self.go(["--tier", "basic"], docker=False, environ={"CI": "true"})
        self.assertEqual(code, 1)
        self.assertEqual(calls, [])
        self.assertEqual(len(err.strip().splitlines()), 1)
        self.assertIn("docker", err)

    def test_no_registry_under_ci_needs_no_docker(self):
        code, calls, _ = self.go(["--tier", "basic", "--no-registry"], docker=False, environ={"CI": "true"})
        self.assertEqual((code, len(calls)), (0, 4))

    def test_off_linux_no_registry_starts_and_no_docker_is_needed_even_under_ci(self):
        for host in ("macos", "windows"):
            events = []
            before = len(self.log.read_text().splitlines()) if self.log.exists() else 0
            code, calls, err = self.go(
                ["--tier", "deep", "--rows", "floor"], docker=False, environ={"CI": "true"}, host=host, registry_events=events
            )
            self.assertEqual((code, events), (0, []), host)
            ran = calls[before:]
            self.assertTrue(ran, host)
            self.assertEqual({c["registry"] for c in ran}, {None}, host)
            self.assertEqual(err.count(plugin_run.OS_SKIP), 1, host)
            self.assertNotIn("docker", err, host)

    def test_a_failed_registry_start_is_one_line_and_exit_1(self):
        code, calls, err = self.go(
            ["--tier", "basic"], registry_error=plugin_run.plugin_fixtures.FixtureError("docker run failed")
        )
        self.assertEqual((code, calls), (1, []))
        self.assertEqual(err.strip(), "plugin_run: docker run failed")

    def test_no_fetch_checks_the_zips_and_a_mismatch_fails_before_any_row(self):
        def verify(matrix, versions, dest):
            raise plugin_run.plugin_matrix.MatrixError("sha256 mismatch")

        code, calls, err = self.go(["--tier", "basic", "--no-fetch"], verify=verify)
        self.assertEqual((code, calls), (1, []))
        self.assertIn("sha256 mismatch", err)

    def test_a_failed_row_does_not_stop_the_next_and_the_exit_code_is_1(self):
        self.extra_env["PLUGIN_RUN_FAIL"] = "8.14.9"
        code, calls, _ = self.go(["--tier", "basic"])
        self.assertEqual(code, 1)
        self.assertEqual(len(calls), 4, "the rows after the failing one still ran")
        self.assertEqual(len(self.collected), 4, "a failed row is collected too")

    def test_a_version_outside_the_matrix_exits_1_with_one_line_and_runs_nothing(self):
        code, calls, err = self.go(["--tier", "basic", "--rows", "7.0"])
        self.assertEqual((code, calls), (1, []))
        self.assertEqual(len(err.strip().splitlines()), 1)

    def test_shards_split_the_runs(self):
        _, first, _ = self.go(["--tier", "deep", "--shard", "1/2"])
        self.log.unlink()
        _, second, _ = self.go(["--tier", "deep", "--shard", "2/2"])
        self.assertEqual(len(first) + len(second), 11)
        self.assertTrue(first and second)

    def test_tests_filters_reach_gradle(self):
        _, calls, _ = self.go(["--tier", "basic", "--rows", "current", "--tests", "sh.ocx.gradle.support.*"])
        self.assertTrue(calls)
        for call in calls:
            self.assertEqual(call["args"][-2:], ["--tests", "sh.ocx.gradle.support.*"])

    def test_the_two_environment_builders_keep_the_previous_binary_optional(self):
        env = plugin_run.environment({"A": "1"}, "/b", None, Path("/s"))
        self.assertEqual(env, {"A": "1", "OCX_SDK_TEST_BINARY": "/b", "OCX_SDK_TEST_OCX_HOME": "/s"})


if __name__ == "__main__":
    unittest.main()
