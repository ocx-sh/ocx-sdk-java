"""Contract tests for scripts/plugin_matrix.py, over a fixture matrix and local servers; no network."""
import contextlib
import copy
import hashlib
import http.server
import inspect
import io
import json
import tempfile
import threading
import unittest
import unittest.mock
from pathlib import Path

from scripts import plugin_matrix

FIXTURES = Path(__file__).parent / "fixtures" / "plugin"
MATRIX = json.loads((FIXTURES / "gradle-matrix.json").read_text())
WRAPPER = (FIXTURES / "wrapper.properties").read_text()

# Design section 11, written out by hand so a change of the builder cannot move the expectation with it.
LINUX_BASIC = ["8.14.9 17", "9.3.1 17", "8.14.9 21 tags=configuration-cache", "9.3.1 21 tags=configuration-cache"]
LINUX_DEEP = [
    "8.14.9 17", "8.14.9 21", "9.0.0 17", "9.1.0 17", "9.2.1 17",
    "9.3.1 17", "9.3.1 21", "9.3.1 25", "9.3.1 26", "9.3.1 corretto-21", "8.14.9 17 +11 tags=floor",
]
MACOS_DEEP = ["8.14.9 17", "9.3.1 21"]
WINDOWS_DEEP = ["8.14.9 17", "9.3.1 21", "8.14.9 21 tags=configuration-cache"]


def run(argv, matrix=None, wrapper=None, dists=None):
    """Run main() against temp copies of the fixtures; return (code, stdout, stderr)."""
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        matrix_path = root / "gradle-matrix.json"
        matrix_path.write_text(json.dumps(MATRIX if matrix is None else matrix))
        wrapper_path = root / "wrapper.properties"
        wrapper_path.write_text(WRAPPER if wrapper is None else wrapper)
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = plugin_matrix.main(argv, matrix_path, wrapper_path, dists or root / "dists")
        return code, out.getvalue(), err.getvalue()


class Rows(unittest.TestCase):
    """The rows of each OS and tier (rows_for_linux_deep_match_design_section_11)."""

    def rows(self, os_name, tier):
        code, out, err = run(["rows", "--os", os_name, "--tier", tier])
        self.assertEqual(code, 0, err)
        return out.splitlines()

    def test_rows_for_linux_deep_match_design_section_11(self):
        self.assertEqual(self.rows("linux", "deep"), LINUX_DEEP)

    def test_linux_basic_is_the_four_pull_request_rows(self):
        self.assertEqual(self.rows("linux", "basic"), LINUX_BASIC)

    def test_macos_deep_has_no_configuration_cache_leg(self):
        rows = self.rows("macos", "deep")
        self.assertEqual(rows, MACOS_DEEP)
        self.assertFalse([r for r in rows if "configuration-cache" in r])

    def test_windows_deep_adds_the_configuration_cache_leg(self):
        self.assertEqual(self.rows("windows", "deep"), WINDOWS_DEEP)

    def test_macos_and_windows_have_no_basic_rows(self):
        self.assertEqual(self.rows("macos", "basic"), [])
        self.assertEqual(self.rows("windows", "basic"), [])

    def test_an_unknown_os_or_tier_is_one_line_and_exit_1(self):
        for argv in (["rows", "--os", "plan9", "--tier", "basic"], ["rows", "--os", "linux", "--tier", "weekly"]):
            code, out, err = run(argv)
            self.assertEqual((code, out), (1, ""), argv)
            self.assertEqual(len(err.strip().splitlines()), 1, err)

    def test_the_committed_matrix_matches_the_builder(self):
        """The refresh writes build_rows(); the committed file must hold exactly its rows for its own versions."""
        committed = plugin_matrix.load()
        middle = [e["version"] for e in committed["lines"] if e["version"].startswith("9.") and e["version"] != committed["current"]]
        self.assertEqual(committed["rows"], plugin_matrix.build_rows(committed["floor"], middle, committed["current"]))


class Check(unittest.TestCase):
    def check(self, matrix=None, wrapper=None):
        return run(["check"], matrix, wrapper)

    def test_the_fixture_matrix_is_sound(self):
        code, out, err = self.check()
        self.assertEqual((code, err), (0, ""), err)
        self.assertIn("OK", out)

    def test_the_committed_matrix_is_sound_against_the_committed_wrapper(self):
        problems = plugin_matrix.check(plugin_matrix.load(), plugin_matrix.WRAPPER.read_text())
        self.assertEqual(problems, [])
        self.assertGreaterEqual(len(plugin_matrix.load()["lines"]), 10, "8.14, 9.0 to 9.8 and the current are 11 lines")

    def test_a_row_above_a_jdk_maximum_is_named(self):
        """Red proof: lower one maximum so a row exceeds it."""
        broken = copy.deepcopy(MATRIX)
        next(e for e in broken["lines"] if e["version"] == "9.3.1")["maxJdk"] = 21
        code, _, err = self.check(broken)
        self.assertEqual(code, 1)
        self.assertIn("9.3.1 25", err)
        self.assertIn("highest JDK 21", err)

    def test_a_missing_floor_is_named(self):
        broken = copy.deepcopy(MATRIX)
        broken["lines"] = [e for e in broken["lines"] if e["version"] != "8.14.9"]
        code, _, err = self.check(broken)
        self.assertEqual(code, 1)
        self.assertIn("floor '8.14.9' is not one of the lines", err)

    def test_a_current_that_is_not_the_wrapper_is_named(self):
        code, _, err = self.check(wrapper="distributionUrl=https\\://services.gradle.org/distributions/gradle-9.2.1-bin.zip\n")
        self.assertEqual(code, 1)
        self.assertIn("current 9.3.1 is not the wrapper's 9.2.1", err)

    def test_an_8x_line_above_the_floor_is_named(self):
        broken = copy.deepcopy(MATRIX)
        broken["lines"].append({"version": "8.15.0", "maxJdk": 24, "sha256": "ab" * 32, "url": "u"})
        code, _, err = self.check(broken)
        self.assertEqual(code, 1)
        self.assertIn("8.15.0 is above the floor", err)

    def test_a_missing_minor_is_named(self):
        broken = copy.deepcopy(MATRIX)
        broken["lines"] = [e for e in broken["lines"] if e["version"] != "9.1.0"]
        broken["rows"]["linux"]["deep"] = [r for r in broken["rows"]["linux"]["deep"] if not r.startswith("9.1.0")]
        code, _, err = self.check(broken)
        self.assertEqual(code, 1)
        self.assertIn("missing [1]", err)

    def test_a_line_without_a_linux_deep_row_is_named(self):
        broken = copy.deepcopy(MATRIX)
        broken["rows"]["linux"]["deep"] = [r for r in broken["rows"]["linux"]["deep"] if not r.startswith("9.3.1 ")]
        code, _, err = self.check(broken)
        self.assertEqual(code, 1)
        self.assertIn("gradle 9.3.1 has no row in the linux deep tier", err)
        self.assertEqual(err.count("has no row in the linux deep tier"), 1)

    def test_a_row_naming_an_unknown_line_or_a_bad_shape_is_named(self):
        for bad, needle in (("9.8.8 17", "not a line"), ("9.3.1", "is not '<gradle> <jdk>"), ("9.3.1 17 +12", "unknown marker")):
            broken = copy.deepcopy(MATRIX)
            broken["rows"]["macos"]["deep"].append(bad)
            code, _, err = self.check(broken)
            self.assertEqual(code, 1, bad)
            self.assertIn(needle, err, bad)

    def test_a_bad_sha256_is_named(self):
        broken = copy.deepcopy(MATRIX)
        broken["lines"][0]["sha256"] = "XYZ"
        code, _, err = self.check(broken)
        self.assertEqual(code, 1)
        self.assertIn("gradle 8.14.9 has no sha256", err)

    def test_the_basic_rows_must_run_the_whole_suite_on_the_floor_and_the_current(self):
        broken = copy.deepcopy(MATRIX)
        broken["rows"]["linux"]["basic"] = ["8.14.9 21 tags=configuration-cache", "9.3.1 21 tags=configuration-cache"]
        code, _, err = self.check(broken)
        self.assertEqual(code, 1)
        self.assertIn("no whole-suite row for the floor", err)


class RowParsing(unittest.TestCase):
    def test_a_row_round_trips(self):
        for text in ("8.14.9 17", "9.3.1 corretto-21", "8.14.9 17 +11 tags=floor", "9.3.1 21 tags=configuration-cache"):
            self.assertEqual(str(plugin_matrix.parse_row(text)), text)

    def test_the_jdk_feature_of_a_vendor_leg_is_its_number(self):
        self.assertEqual(plugin_matrix.parse_row("9.3.1 corretto-21").jdk_feature, 21)


class Serve:
    """A local http.server over a directory of bytes; counts requests."""

    def __init__(self, files: dict[str, bytes]):
        outer = self
        self.hits: list[str] = []

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                outer.hits.append(self.path)
                body = files.get(self.path)
                if body is None:
                    self.send_response(404)
                    self.end_headers()
                    return
                self.send_response(200)
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, *args):
                pass

        self.server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.url = f"http://127.0.0.1:{self.server.server_address[1]}"
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def close(self):
        self.server.shutdown()
        self.server.server_close()


class Fetch(unittest.TestCase):
    def setUp(self):
        self.payload = b"PK-not-really-a-zip"
        self.digest = hashlib.sha256(self.payload).hexdigest()
        self.serve = Serve({"/gradle-8.14.9-bin.zip": self.payload, "/gradle-9.3.1-bin.zip": self.payload})
        self.addCleanup(self.serve.close)
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dest = Path(tmp.name) / "dists"
        self.matrix = copy.deepcopy(MATRIX)
        for entry in self.matrix["lines"]:
            entry["url"] = f"{self.serve.url}/gradle-{entry['version']}-bin.zip"
            entry["sha256"] = self.digest

    def fetch(self, versions):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            paths = plugin_matrix.fetch_versions(self.matrix, versions, self.dest)
        return paths, out.getvalue()

    def test_a_fetch_writes_the_zip_and_a_second_fetch_downloads_nothing(self):
        paths, first = self.fetch(["8.14.9"])
        self.assertEqual(paths[0].read_bytes(), self.payload)
        self.assertIn("fetched gradle 8.14.9", first)
        hits = len(self.serve.hits)

        _, second = self.fetch(["8.14.9"])

        self.assertIn("have gradle 8.14.9", second)
        self.assertEqual(len(self.serve.hits), hits, "a verified zip is never downloaded again")

    def test_a_hash_mismatch_keeps_nothing_and_names_both_digests(self):
        self.matrix["lines"][0]["sha256"] = "ab" * 32
        with self.assertRaises(plugin_matrix.MatrixError) as raised:
            self.fetch(["8.14.9"])
        self.assertIn("ab" * 32, str(raised.exception))
        self.assertIn(self.digest, str(raised.exception))
        self.assertEqual(list(self.dest.iterdir()), [], "neither the zip nor a temporary file survives")

    def test_a_zip_with_the_wrong_hash_on_disk_is_replaced(self):
        self.dest.mkdir()
        (self.dest / "gradle-8.14.9-bin.zip").write_bytes(b"damaged")

        paths, out = self.fetch(["8.14.9"])

        self.assertEqual(paths[0].read_bytes(), self.payload)
        self.assertIn("fetched", out)

    def test_a_version_outside_the_matrix_is_one_line(self):
        with self.assertRaises(plugin_matrix.MatrixError) as raised:
            self.fetch(["7.0"])
        self.assertIn("gradle 7.0 is not in the matrix", str(raised.exception))

    def test_a_download_failure_is_a_matrix_error_and_leaves_no_temporary_file(self):
        self.matrix["lines"][0]["url"] = f"{self.serve.url}/missing.zip"
        with self.assertRaises(plugin_matrix.MatrixError):
            self.fetch(["8.14.9"])
        self.assertEqual(list(self.dest.iterdir()), [])

    def test_two_versions_of_a_tier_are_both_fetched_once(self):
        paths, _ = self.fetch(["8.14.9", "9.3.1", "8.14.9"])
        self.assertEqual(sorted(p.name for p in paths), ["gradle-8.14.9-bin.zip", "gradle-9.3.1-bin.zip"])
        self.assertEqual(sorted(self.serve.hits), ["/gradle-8.14.9-bin.zip", "/gradle-9.3.1-bin.zip"])

    def test_verify_accepts_a_zip_with_the_pinned_hash_and_downloads_nothing(self):
        self.fetch(["8.14.9"])
        hits = len(self.serve.hits)
        paths = plugin_matrix.verify_dists(self.matrix, ["8.14.9"], self.dest)
        self.assertEqual([p.name for p in paths], ["gradle-8.14.9-bin.zip"])
        self.assertEqual(len(self.serve.hits), hits)

    def test_verify_refuses_a_zip_with_another_hash(self):
        self.dest.mkdir()
        (self.dest / "gradle-8.14.9-bin.zip").write_bytes(b"damaged")
        with self.assertRaises(plugin_matrix.MatrixError) as raised:
            plugin_matrix.verify_dists(self.matrix, ["8.14.9"], self.dest)
        self.assertIn(self.digest, str(raised.exception))

    def test_verify_refuses_a_missing_zip(self):
        with self.assertRaises(plugin_matrix.MatrixError) as raised:
            plugin_matrix.verify_dists(self.matrix, ["8.14.9"], self.dest)
        self.assertIn("is missing", str(raised.exception))


class Timeout(unittest.TestCase):
    def test_the_default_opener_sets_a_socket_timeout(self):
        with unittest.mock.patch("urllib.request.urlopen") as urlopen:
            plugin_matrix.urlopen_bounded("https://example.invalid/x")
        urlopen.assert_called_once_with("https://example.invalid/x", timeout=plugin_matrix.NETWORK_TIMEOUT)

    def test_both_network_entry_points_default_to_the_bounded_opener(self):
        for function in (plugin_matrix.fetch_versions, plugin_matrix.refresh):
            default = inspect.signature(function).parameters["opener"].default
            self.assertIs(default, plugin_matrix.urlopen_bounded, function.__name__)


class Refresh(unittest.TestCase):
    """`refresh` over the version service and the compatibility pages, served from fixtures; pre-releases never enter."""

    def setUp(self):
        files = {"/versions": (FIXTURES / "versions-all.json").read_bytes()}
        for version in ("8.14.9", "9.0.0", "9.1.0", "9.2.1", "9.3.1"):
            files[f"/compat/{version}"] = (FIXTURES / f"compat-{version}.html").read_bytes()
        self.serve = Serve(files)
        self.addCleanup(self.serve.close)
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.matrix_path = self.root / "gradle-matrix.json"
        self.matrix_path.write_text(json.dumps({**MATRIX, "lines": [], "rows": {}}))
        self.wrapper_path = self.root / "wrapper.properties"
        self.wrapper_path.write_text(WRAPPER)

    def refresh(self):
        return plugin_matrix.refresh(
            self.matrix_path, self.wrapper_path, f"{self.serve.url}/versions", self.serve.url + "/compat/{version}"
        )

    def test_the_refresh_pins_the_newest_patch_of_each_line_and_the_page_maximum(self):
        matrix = self.refresh()
        self.assertEqual([(e["version"], e["maxJdk"]) for e in matrix["lines"]],
                         [("8.14.9", 24), ("9.0.0", 24), ("9.1.0", 25), ("9.2.1", 25), ("9.3.1", 26)])
        self.assertEqual(matrix["current"], "9.3.1")

    def test_the_refresh_keeps_no_pre_release_broken_or_snapshot_entry(self):
        versions = [e["version"] for e in self.refresh()["lines"]]
        self.assertNotIn("8.14.7", versions, "a broken release")
        self.assertFalse([v for v in versions if "-" in v or "+" in v], versions)

    def test_the_refreshed_rows_are_those_of_the_fixture_matrix(self):
        self.assertEqual(self.refresh()["rows"], MATRIX["rows"])

    def test_the_written_file_passes_check(self):
        self.refresh()
        self.assertEqual(plugin_matrix.check(plugin_matrix.load(self.matrix_path), WRAPPER), [])

    def test_a_wrapper_that_is_not_a_final_release_is_one_line(self):
        self.wrapper_path.write_text("distributionUrl=https\\://services.gradle.org/distributions/gradle-9.4.0-bin.zip\n")
        with self.assertRaises(plugin_matrix.MatrixError) as raised:
            self.refresh()
        self.assertIn("not a final release", str(raised.exception))

    def test_a_compatibility_page_without_a_range_is_one_line(self):
        with self.assertRaises(plugin_matrix.MatrixError) as raised:
            plugin_matrix.highest_jdk("<html>nothing here</html>", "9.9.9")
        self.assertIn("9.9.9", str(raised.exception))


if __name__ == "__main__":
    unittest.main()
