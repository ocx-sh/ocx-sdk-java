"""Contract tests for scripts/doc_facts.py (C-412), over trees built in a temporary directory."""
import contextlib
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import doc_facts  # noqa: E402

FILES = {
    "gradle.properties": "group=sh.ocx\nocx-sdk.tested-ocx=0.7.0\n",
    "ocx-gradle-plugin/gradle-matrix.json": json.dumps({"floor": "8.14.9", "lines": [{"version": "8.14.9"}, {"version": "9.0.0"}]}),
    "build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts": "tasks.withType<JavaCompile> {\n    options.release = 17\n}\n",
    "ocx-gradle-plugin/build.gradle.kts": 'gradlePlugin { plugins { register("ocx") { id = "sh.ocx" } } }\n',
    "ocx-sdk/src/main/java/sh/ocx/sdk/Ocx.java": 'class Ocx { static final String PIN = "OCX_BINARY_PIN"; }\n',
    "ocx-gradle-plugin/src/main/java/sh/ocx/gradle/Tasks.java": 'class Tasks { String a = "ocxLock"; String b = "sh.ocx.binary"; }\n',
}
GOOD = """<!-- doc_type: reference -->

# Compat

The SDK is tested against ocx <!-- fact: tested-ocx -->`0.7.0`.
The Java floor is <!-- fact: java-floor -->`17`.
Gradle starts at <!-- fact: gradle-floor -->`8.14.9` and runs on <!-- fact: gradle-lines -->`8.14.9, 9.0.0`.
Use <!-- fact: coordinates -->`sh.ocx:ocx-sdk` and the plugin <!-- fact: plugin-id -->`sh.ocx`.
"""


def tree(page=GOOD, files=None):
    tmp = tempfile.TemporaryDirectory()
    root = Path(tmp.name)
    for rel, text in {**FILES, **(files or {}), "docs/reference/compat.md": page}.items():
        p = root / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text, encoding="utf-8")
    return tmp, root


def run(*args):
    out = io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(io.StringIO()):
        code = doc_facts.main(list(args))
    return code, out.getvalue()


class Facts(unittest.TestCase):
    def test_a_page_that_agrees_with_every_record_is_clean_and_every_fact_is_required(self):
        tmp, root = tree()
        self.assertEqual(run("facts", "--root", str(root), "--require"), (0, ""))

    def test_a_wrong_version_names_page_line_and_both_values(self):
        tmp, root = tree(GOOD.replace("`0.7.0`", "`0.6.8`"))
        code, out = run("facts", "--root", str(root))
        self.assertEqual(code, 1)
        self.assertIn("compat.md:5: DOC-FACT-02: fact tested-ocx says '0.6.8', the record says '0.7.0'", out)

    def test_a_changed_record_is_caught(self):
        tmp, root = tree(files={"build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts": "options.release = 21\n"})
        self.assertIn("fact java-floor says '17', the record says '21'", run("facts", "--root", str(root))[1])

    def test_a_missing_line_of_the_matrix_is_caught(self):
        tmp, root = tree(files={"ocx-gradle-plugin/gradle-matrix.json": json.dumps({"floor": "8.14.9", "lines": [{"version": "8.14.9"}]})})
        self.assertIn("fact gradle-lines", run("facts", "--root", str(root))[1])

    def test_an_unknown_fact_is_reported(self):
        tmp, root = tree(GOOD + "\n<!-- fact: nonsense -->`1`\n")
        self.assertIn("DOC-FACT-01: unknown fact 'nonsense'", run("facts", "--root", str(root))[1])

    def test_require_reports_a_fact_no_page_states(self):
        tmp, root = tree("# T\n")
        self.assertEqual(run("facts", "--root", str(root))[0], 0)
        code, out = run("facts", "--root", str(root), "--require")
        self.assertEqual(code, 1)
        self.assertEqual(out.count("DOC-FACT-03"), 6)

    def test_an_unreadable_record_exits_2(self):
        tmp, root = tree()
        (root / "gradle.properties").unlink()
        self.assertEqual(run("facts", "--root", str(root))[0], 2)

    def test_the_repository_records_are_readable(self):
        rec = doc_facts.records(doc_facts.ROOT)
        self.assertEqual(set(rec), {"tested-ocx", "java-floor", "gradle-floor", "gradle-lines", "coordinates", "plugin-id"})
        self.assertTrue(all(rec.values()))


class Names(unittest.TestCase):
    def test_names_found_in_sources_pass(self):
        tmp, root = tree("# T\n\nSet `OCX_BINARY_PIN`, run `ocxLock`, read `sh.ocx.binary` and call `sh.ocx.sdk.Ocx`.\n")
        self.assertEqual(run("names", "--root", str(root), str(root / "docs")), (0, ""))

    def test_one_misspelled_variable_names_page_and_line(self):
        tmp, root = tree("# T\n\nText.\n\nSet `OCX_BINARY_PN` first.\n")
        code, out = run("names", "--root", str(root), "docs")
        self.assertEqual(code, 1)
        self.assertIn("compat.md:5: DOC-NAME-01: 'OCX_BINARY_PN'", out)

    def test_a_misspelled_task_property_and_class_are_caught(self):
        tmp, root = tree("# T\n\n`ocxLok` and `sh.ocx.binry` and `sh.ocx.sdk.Ocxx`.\n")
        out = run("names", "--root", str(root), "docs")[1]
        self.assertEqual(out.count("DOC-NAME-01"), 3)

    def test_fences_and_ordinary_words_are_not_names(self):
        tmp, root = tree("# T\n\n```text\nOCX_NOPE_NOPE\n```\n\n`PATH` and `exec` and `Foo`.\n")
        self.assertEqual(run("names", "--root", str(root), "docs"), (0, ""))

    def test_a_name_only_in_the_docs_does_not_count_as_a_source(self):
        tmp, root = tree("# T\n\n`OCX_ONLY_HERE`\n", files={"docs/other.md": "`OCX_ONLY_HERE`\n"})
        self.assertEqual(run("names", "--root", str(root), "docs")[0], 1)

    def test_no_page_is_usage_and_a_missing_page_is_2(self):
        tmp, root = tree()
        self.assertEqual(run("names", "--root", str(root))[0], 2)
        self.assertEqual(run("names", "--root", str(root), "docs/none.md")[0], 2)

    def test_the_corpus_of_the_repository_is_not_empty(self):
        text, paths = doc_facts.corpus(doc_facts.ROOT)
        self.assertIn("OCX_BINARY_PIN", text)
        self.assertGreater(len(paths), 50)


if __name__ == "__main__":
    unittest.main()
