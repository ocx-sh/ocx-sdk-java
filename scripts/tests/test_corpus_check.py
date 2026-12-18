"""Contract tests for scripts/corpus_check.py (C-164), over temp trees."""
import contextlib
import io
import json
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import corpus_check  # noqa: E402

RECORD = "h/r/g:1@sha256:" + "c" * 64
CASES = {"captured_a/instance.json": b'{"a":1}\n', "captured_a/expect.json": b"{}\n", "spawn/cases.json": b"[]\n"}
DOCS = {"cli.json": b"{}\n", "errors.json": b"{}\n", "reports.json": b"{}\n"}
GUARDED = {"data.txt": b"one\n"}


def done(code: int, out: str = "", err: str = "") -> subprocess.CompletedProcess:
    return subprocess.CompletedProcess([], code, out, err)


def write(directory: Path, files: dict[str, bytes]) -> None:
    for name, data in files.items():
        (directory / name).parent.mkdir(parents=True, exist_ok=True)
        (directory / name).write_bytes(data)


class Fixture(unittest.TestCase):
    """A repository root with both vendored directories, built by `vendor`, and a reference corpus."""

    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name) / "root"
        self.reference = Path(tmp.name) / "reference"
        write(self.reference, CASES)
        (self.root).mkdir()
        (self.root / "gradle.properties").write_text("ocx-sdk.sdkgen=\n")
        corpus_check.vendor(self.reference, "abc123", "local build of abc123", self.root)
        header = "".join(f"{key}: x\n" for key in corpus_check.HEADER)
        for name, files in ((corpus_check.CONTRACT, DOCS), *((n, GUARDED) for n in corpus_check.GUARDED)):
            directory = self.root / corpus_check.RESOURCES / name
            write(directory, files)
            lines = [f"{corpus_check.sha256(data)}  {file}" for file, data in sorted(files.items())]
            (directory / "PROVENANCE").write_text(header + "\n".join(lines) + "\n")
        self.env = {"SDKGEN_CORPUS": str(self.reference)}
        self.corpus = self.root / corpus_check.RESOURCES / corpus_check.CORPUS

    def record(self, record: str, **generators: str) -> None:
        """Set `ocx-sdk.sdkgen` and the `generator:` line of both vendored directories; `contract=` or `conformance=` overrides one."""
        (self.root / "gradle.properties").write_text(f"ocx-sdk.sdkgen={record}\n")
        for name in (corpus_check.CONTRACT, corpus_check.CORPUS):
            path = self.root / corpus_check.RESOURCES / name / "PROVENANCE"
            path.write_text(re.sub(r"^generator: .*$", lambda _: f"generator: {generators.get(name, record)}",
                                   path.read_text(), flags=re.M))

    def check(self, env=None) -> int:
        return corpus_check.check(self.root, self.env if env is None else env)


class Vendor(Fixture):
    def test_vendor_copies_every_file_and_writes_the_provenance(self):
        self.assertEqual(sorted(corpus_check.vendored_files(self.corpus)), sorted(CASES))
        header, digests = corpus_check.provenance(self.corpus)
        self.assertEqual(header["commit"], "abc123")
        self.assertEqual(header["generator"], "local build of abc123")
        self.assertEqual(header["repo"], corpus_check.REPO)
        self.assertEqual(header["source"], corpus_check.SOURCE)
        self.assertEqual(digests, {n: corpus_check.sha256(d) for n, d in CASES.items()})

    def test_vendor_replaces_the_old_files(self):
        (self.reference / "captured_a" / "instance.json").write_bytes(b"{}\n")
        (self.reference / "spawn" / "cases.json").unlink()
        corpus_check.vendor(self.reference, "def456", "local build of def456", self.root)
        self.assertEqual(sorted(corpus_check.vendored_files(self.corpus)), ["captured_a/expect.json", "captured_a/instance.json"])
        self.assertEqual(self.check(), 2)

    def test_the_provenance_lines_are_sorted_with_lf_endings(self):
        raw = (self.corpus / "PROVENANCE").read_bytes()
        self.assertNotIn(b"\r", raw)
        paths = [line.split("  ", 1)[1] for line in raw.decode().splitlines() if "  " in line and len(line.split("  ")[0]) == 64]
        self.assertEqual(paths, sorted(paths))

    def test_vendor_through_the_command_line_needs_commit_and_generator(self):
        with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            corpus_check.main(["vendor", str(self.reference), "--commit", "abc"])


class SelfCheck(Fixture):
    def test_a_clean_tree_matches(self):
        self.assertEqual(self.check(), len(CASES))

    def test_corpus_check_names_a_file_with_one_edited_byte(self):
        (self.corpus / "captured_a" / "instance.json").write_bytes(b'{"a":2}\n')
        with self.assertRaisesRegex(corpus_check.CheckError, "captured_a/instance.json: sha256 differs"):
            self.check()

    def test_a_contract_document_edit_is_named_too(self):
        (self.root / corpus_check.RESOURCES / corpus_check.CONTRACT / "cli.json").write_bytes(b"{ }\n")
        with self.assertRaisesRegex(corpus_check.CheckError, "cli.json: sha256 differs"):
            self.check()

    def test_a_file_missing_from_or_unlisted_in_the_provenance_is_named(self):
        (self.corpus / "spawn" / "cases.json").unlink()
        with self.assertRaisesRegex(corpus_check.CheckError, "spawn/cases.json: listed in PROVENANCE, not vendored"):
            self.check()
        write(self.corpus, {"stray.json": b"{}"})
        with self.assertRaisesRegex(corpus_check.CheckError, "stray.json: vendored, not listed in PROVENANCE"):
            self.check()

    def test_the_tables_and_serde_digests_are_guarded_too(self):
        for name in corpus_check.GUARDED:
            with self.subTest(name):
                data = self.root / corpus_check.RESOURCES / name / "data.txt"
                data.write_bytes(b"two\n")
                with self.assertRaisesRegex(corpus_check.CheckError, "data.txt: sha256 differs"):
                    self.check()
                data.write_bytes(b"one\n")
                (data.parent / "stray.txt").write_bytes(b"x")
                with self.assertRaisesRegex(corpus_check.CheckError, "stray.txt: vendored, not listed in PROVENANCE"):
                    self.check()
                (data.parent / "stray.txt").unlink()

    def test_a_provenance_without_one_of_the_four_header_lines_is_named(self):
        for directory in (corpus_check.CORPUS, corpus_check.CONTRACT):
            for key in corpus_check.HEADER:
                with self.subTest(directory=directory, key=key):
                    path = self.root / corpus_check.RESOURCES / directory / "PROVENANCE"
                    original = path.read_text()
                    path.write_text("".join(l + "\n" for l in original.splitlines() if not l.startswith(f"{key}: ")))
                    with self.assertRaisesRegex(corpus_check.CheckError, re.escape(f"{directory}/PROVENANCE: no {key}: line")):
                        self.check()
                    path.write_text(original)

    def test_a_missing_provenance_is_an_error(self):
        (self.corpus / "PROVENANCE").unlink()
        with self.assertRaisesRegex(corpus_check.CheckError, "PROVENANCE: missing"):
            self.check()


class ReferenceCompare(Fixture):
    def test_a_file_only_in_the_reference_says_in_where_not_vendored(self):
        write(self.reference, {"synthetic_new/instance.json": b"{}"})
        with self.assertRaisesRegex(corpus_check.CheckError, f"synthetic_new/instance.json: in {re.escape(str(self.reference))}, not vendored"):
            self.check()

    def test_a_file_only_vendored_and_a_differing_file_are_red(self):
        (self.reference / "spawn" / "cases.json").unlink()
        with self.assertRaisesRegex(corpus_check.CheckError, "spawn/cases.json: vendored, not in"):
            self.check()
        write(self.reference, {"spawn/cases.json": b"[1]\n"})
        with self.assertRaisesRegex(corpus_check.CheckError, "spawn/cases.json: differs from"):
            self.check()

    def test_without_the_variable_and_with_an_empty_record_the_error_names_both(self):
        with self.assertRaisesRegex(corpus_check.CheckError, "SDKGEN_CORPUS.*ocx-sdk.sdkgen"):
            self.check(env={})

    def test_without_the_variable_the_recorded_package_is_the_reference(self):
        self.record(RECORD)
        with mock.patch.object(corpus_check, "package_corpus", return_value=self.reference) as package:
            self.assertEqual(self.check(env={}), len(CASES))
        package.assert_called_once_with(RECORD)

    def test_a_drifted_generator_header_is_named_in_each_directory(self):  # C-164
        for name in (corpus_check.CONTRACT, corpus_check.CORPUS):
            with self.subTest(name):
                self.record(RECORD, **{name: "h/r/g:0@sha256:" + "d" * 64})
                with self.assertRaisesRegex(corpus_check.CheckError, f"{name}/PROVENANCE: generator: h/r/g:0.*differs from ocx-sdk.sdkgen=h/r/g:1"):
                    self.check()

    def test_an_empty_record_leaves_the_generator_header_alone(self):
        self.record("", contract="local build", conformance="local build")
        self.assertEqual(self.check(), len(CASES))

    def test_the_commit_header_is_never_compared(self):
        self.record(RECORD)
        path = self.corpus / "PROVENANCE"
        path.write_text(re.sub(r"^commit: .*$", "commit: other", path.read_text(), flags=re.M))
        self.assertEqual(self.check(), len(CASES))

    def test_the_variable_wins_over_the_recorded_package(self):
        self.record(RECORD)
        with mock.patch.object(corpus_check, "package_corpus", side_effect=AssertionError("read the package")):
            self.assertEqual(self.check(), len(CASES))

    def test_a_reference_that_is_not_a_directory_is_an_error(self):
        with self.assertRaisesRegex(corpus_check.CheckError, "not a directory"):
            self.check(env={"SDKGEN_CORPUS": str(self.root / "absent")})


class PackageCorpus(unittest.TestCase):
    def corpus(self, result: subprocess.CompletedProcess) -> Path:
        with mock.patch.object(corpus_check.subprocess, "run", return_value=result) as run:
            path = corpus_check.package_corpus(RECORD)
        self.assertEqual(run.call_args.args[0][-1], RECORD)
        return path

    def test_reads_sdkgen_corpus_from_the_package_environment(self):
        items = [{"key": "PATH", "value": "/p"}, {"key": "SDKGEN_CORPUS", "value": "/p/share"}]
        self.assertEqual(self.corpus(done(0, json.dumps({"items": items}))), Path("/p/share"))

    def test_a_package_without_the_variable_is_an_error(self):
        with self.assertRaises(corpus_check.CheckError):
            self.corpus(done(0, json.dumps({"items": []})))

    def test_a_failing_ocx_is_an_error(self):
        with self.assertRaises(corpus_check.CheckError):
            self.corpus(done(1, err="boom"))


if __name__ == "__main__":
    unittest.main()
