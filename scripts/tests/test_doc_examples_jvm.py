"""Contract tests for scripts/doc_examples_jvm.py (C-406, C-407), over trees built in a temporary directory."""
import contextlib
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import doc_examples_jvm  # noqa: E402

JAVA = "// doc: ex-java\n// doc-begin\nimport x.Y;\n\nclass A {}\n// doc-end\n"
PAGE = """<!-- doc_type: how-to -->

# T

```java-run
// doc: ex-java
import x.Y;

class A {}
```

```kotlin-run
// doc: apply.kotlin
plugins { id("sh.ocx") }
```
"""
CONFIG = '// c\n{ "MD040": { "allowed_languages": ["text", "java", "java-run", "kotlin-run"], "language_only": true } }\n'
TEST = 'class T { void t() { DocExample.run("ex-java", () -> {}); } }\n'


def tree(page=PAGE, java=JAVA, test=TEST, markers="//@snippet apply\n", reads="", extra_pages=None):
    tmp = tempfile.TemporaryDirectory()
    root = Path(tmp.name)
    files = {
        "docs/start/lib.md": page,
        "ocx-docs-examples/src/docs/java/A.java": java,
        "ocx-docs-examples/src/test/java/docs/T.java": test,
        "ocx-gradle-plugin/src/functionalTest/snippets/kotlin/apply.kts": 'plugins { id("sh.ocx") }\n',
        "ocx-gradle-plugin/src/functionalTest/snippets/index.json": json.dumps({"schema": 1, "snippets": [{"key": "apply", "language": "kotlin", "file": "kotlin/apply.kts"}]}),
        "ocx-gradle-plugin/src/functionalTest/fixtures/f/build.gradle.kts": markers,
        "ocx-gradle-plugin/src/functionalTest/java/R.java": reads,
        "config/markdownlint/docs.jsonc": CONFIG,
        **(extra_pages or {}),
    }
    for rel, text in files.items():
        p = root / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text, encoding="utf-8")
    return tmp, root


def run(root, *args):
    out, err = io.StringIO(), io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
        code = doc_examples_jvm.main(["--root", str(root), *args])
    return code, out.getvalue(), err.getvalue()


class Keys(unittest.TestCase):
    def test_a_matching_tree_is_clean_in_every_mode(self):
        tmp, root = tree()
        for mode in ("--keys", "--verbatim", "--tests", "--tags"):
            self.assertEqual(run(root, mode)[:2], (0, ""), mode)

    def test_a_page_key_with_no_source_is_named_with_page_and_line(self):
        tmp, root = tree(page=PAGE.replace("// doc: ex-java", "// doc: ex-missing"))
        code, out, _ = run(root, "--keys")
        self.assertEqual(code, 1)
        self.assertIn("docs/start/lib.md:5: DOC-EX-02: page cites key 'ex-missing'", out)

    def test_an_orphan_source_key_is_reported_unscoped_and_silent_scoped(self):
        tmp, root = tree(java=JAVA + "")
        (root / "ocx-docs-examples/src/docs/java/B.java").write_text("// doc: orphan\n// doc-begin\nx\n// doc-end\n", encoding="utf-8")
        code, out, _ = run(root, "--keys")
        self.assertEqual(code, 1)
        self.assertIn("B.java:1: DOC-EX-02: source declares key 'orphan'", out)
        self.assertEqual(run(root, "--keys", "docs/start/lib.md")[:2], (0, ""))

    def test_an_index_key_no_page_cites_is_an_orphan(self):
        tmp, root = tree(page=PAGE.split("```kotlin-run")[0])
        code, out, _ = run(root, "--keys")
        self.assertEqual(code, 1)
        self.assertIn("source declares key 'apply.kotlin'", out)

    def test_a_run_fence_without_a_key_is_doc_ex_01(self):
        tmp, root = tree(page=PAGE.replace("// doc: ex-java\n", ""))
        self.assertIn("DOC-EX-01", run(root, "--keys")[1])

    def test_a_no_run_fence_with_the_index_key_reason_counts_as_the_citation(self):
        page = PAGE.split("```kotlin-run")[0] + "<!-- doc-norun: apply.kotlin: no test runs it -->\n```kotlin-no-run\nplugins { id(\"sh.ocx\") }\n```\n<!-- /doc-norun -->\n"
        tmp, root = tree(page=page)
        self.assertEqual(run(root, "--keys")[:2], (0, ""))

    def test_a_no_run_marker_in_the_mdx_form_counts_as_the_citation(self):
        page = PAGE.split("```kotlin-run")[0] + "{/* doc-norun: apply.kotlin: no test runs it */}\n```kotlin-no-run\nplugins { id(\"sh.ocx\") }\n```\n{/* /doc-norun */}\n"
        tmp, root = tree(page=page)
        self.assertEqual(run(root, "--keys")[:2], (0, ""))

    def test_a_key_cited_by_two_fences_is_reported_for_an_index_key(self):
        tmp, root = tree(extra_pages={"docs/start/two.md": "# T\n\n```kotlin-run\n// doc: apply.kotlin\nplugins { id(\"sh.ocx\") }\n```\n"})
        code, out, _ = run(root, "--keys")
        self.assertEqual(code, 1)
        self.assertIn("cited twice", out)

    def test_empty_docs_exit_2(self):
        tmp, root = tree()
        (root / "docs/start/lib.md").unlink()
        self.assertEqual(run(root, "--keys")[0], 2)


class Verbatim(unittest.TestCase):
    def test_one_changed_character_names_page_key_and_the_first_differing_line(self):
        tmp, root = tree(page=PAGE.replace("class A {}", "class B {}"))
        code, out, _ = run(root, "--verbatim")
        self.assertEqual(code, 1)
        self.assertIn("docs/start/lib.md:5: DOC-EX-07: fence ex-java differs from ocx-docs-examples/src/docs/java/A.java at line 3", out)
        self.assertIn("class B {}", out)

    def test_trailing_whitespace_and_a_final_newline_do_not_count(self):
        tmp, root = tree(page=PAGE.replace("class A {}", "class A {}   \n"))
        self.assertEqual(run(root, "--verbatim")[0], 0)

    def test_an_index_key_compares_the_whole_file(self):
        tmp, root = tree(page=PAGE.replace('id("sh.ocx")', 'id("sh.ocx.x")'))
        code, out, _ = run(root, "--verbatim")
        self.assertEqual(code, 1)
        self.assertIn("fence apply.kotlin differs from ocx-gradle-plugin/src/functionalTest/snippets/kotlin/apply.kts", out)

    def test_a_no_run_fence_bound_by_its_marker_reason_is_compared_too(self):
        page = PAGE.split("```kotlin-run")[0] + "<!-- doc-norun: apply.kotlin: no test runs it -->\n```kotlin-no-run\nplugins { id(\"sh.ocx\") }\n```\n<!-- /doc-norun -->\n"
        tmp, root = tree(page=page)
        self.assertEqual(run(root, "--verbatim")[0], 0)
        tmp, root = tree(page=page.replace('"sh.ocx"', '"sh.ocy"'))
        code, out, _ = run(root, "--verbatim")
        self.assertEqual(code, 1)
        self.assertIn("fence apply.kotlin differs from", out)
        self.assertIn("sh.ocy", out)

    def test_a_shorter_fence_is_reported_at_the_end(self):
        tmp, root = tree(page=PAGE.replace("class A {}\n", ""))
        code, out, _ = run(root, "--verbatim")
        self.assertEqual(code, 1)
        self.assertIn("page '<end of fence>' source ''", out)

def indented(body, java_body):
    """A tree whose Java region is `java_body` and whose page fence is `body`."""
    java = f"// doc: ex-java\n// doc-begin\n{java_body}// doc-end\n"
    return tree(page=PAGE.replace("import x.Y;\n\nclass A {}\n", body), java=java)


class Indent(unittest.TestCase):
    def test_a_fence_at_column_0_matches_a_source_that_sits_in_a_method(self):
        tmp, root = indented("try {\n    x();\n}\n", "        try {\n            x();\n        }\n")
        self.assertEqual(run(root, "--verbatim")[:2], (0, ""))

    def test_a_fence_that_keeps_the_source_indent_is_a_finding(self):
        tmp, root = indented("        try {\n            x();\n        }\n", "        try {\n            x();\n        }\n")
        code, out, _ = run(root, "--verbatim")
        self.assertEqual(code, 1)
        self.assertIn("docs/start/lib.md:5: DOC-EX-07: fence ex-java carries a common leading indent of 8; start the fence at column 0", out)

    def test_a_fence_dedented_by_too_little_or_too_much_differs(self):
        tmp, root = indented("  try {\n      x();\n  }\n", "    try {\n        x();\n    }\n")
        self.assertIn("carries a common leading indent of 2", run(root, "--verbatim")[1])
        tmp, root = indented("try {\nx();\n}\n", "    try {\n        x();\n    }\n")
        self.assertIn("differs from", run(root, "--verbatim")[1])

    def test_blank_lines_do_not_set_the_indent_and_a_blank_first_line_stays(self):
        tmp, root = indented("\ntry {\n\n    x();\n}\n", "\n    try {\n\n        x();\n    }\n")
        self.assertEqual(run(root, "--verbatim")[:2], (0, ""))
        tmp, root = indented("\n    try {\n\n        x();\n    }\n", "\n    try {\n\n        x();\n    }\n")
        self.assertIn("carries a common leading indent of 4", run(root, "--verbatim")[1])

    def test_a_whitespace_only_line_is_blank(self):
        tmp, root = indented("try {\n\n    x();\n}\n", "    try {\n  \n        x();\n    }\n")
        self.assertEqual(run(root, "--verbatim")[:2], (0, ""))

    def test_tabs_are_stripped_as_a_prefix_and_never_counted_as_spaces(self):
        tmp, root = indented("try {\n\tx();\n}\n", "\ttry {\n\t\tx();\n\t}\n")
        self.assertEqual(run(root, "--verbatim")[:2], (0, ""))
        # A tab line and a space line share no prefix: nothing is stripped and the fence must equal the source.
        mixed = "\ttry {\n        x();\n"
        tmp, root = indented(mixed, mixed)
        self.assertEqual(run(root, "--verbatim")[:2], (0, ""))
        tmp, root = indented("try {\n    x();\n", mixed)
        self.assertIn("differs from", run(root, "--verbatim")[1])

    def test_a_source_that_mixes_indents_keeps_its_shallowest_line_at_column_0(self):
        src = "    a();\nb();\n    c();\n"
        tmp, root = indented(src, src)
        self.assertEqual(run(root, "--verbatim")[:2], (0, ""))
        tmp, root = indented("a();\nb();\nc();\n", src)
        self.assertIn("differs from", run(root, "--verbatim")[1])

    def test_a_fence_with_one_line_at_column_0_carries_no_common_indent(self):
        tmp, root = indented("    a();\nb();\n", "    a();\nb();\n")
        self.assertEqual(run(root, "--verbatim")[:2], (0, ""))

    def test_an_indented_snippet_file_is_dedented_too(self):
        tmp, root = tree(page=PAGE.replace('plugins { id("sh.ocx") }', 'plugins {\n    id("sh.ocx")\n}'))
        snippet = root / "ocx-gradle-plugin/src/functionalTest/snippets/kotlin/apply.kts"
        snippet.write_text('  plugins {\n      id("sh.ocx")\n  }\n', encoding="utf-8")
        self.assertEqual(run(root, "--verbatim")[:2], (0, ""))


class Tests(unittest.TestCase):
    def test_an_example_with_no_run_literal_is_reported(self):
        tmp, root = tree(test="class T {}\n")
        code, out, _ = run(root, "--tests")
        self.assertEqual(code, 1)
        self.assertIn("example key 'ex-java' has no DocExample.run(\"ex-java\"", out)

    def test_an_index_key_with_no_fixture_and_no_read_says_to_record_a_finding_or_mark_no_run(self):
        tmp, root = tree(markers="")
        code, out, _ = run(root, "--tests")
        self.assertEqual(code, 1)
        self.assertIn("record a finding for T5", out)
        self.assertIn("-no-run", out)

    def test_a_functional_test_that_reads_the_key_counts(self):
        tmp, root = tree(markers="", reads='class R { void r() { SnippetLibrary.load().text("apply", "kotlin"); } }\n')
        self.assertEqual(run(root, "--tests")[0], 0)

    def test_a_literal_in_a_file_that_uses_neither_class_does_not_count(self):
        tmp, root = tree(markers="", reads='class R { String s = "apply"; }\n')
        self.assertEqual(run(root, "--tests")[0], 1)

    def test_the_key_listing_test_is_no_use_of_a_key(self):
        tmp, root = tree(markers="", extra_pages={"ocx-gradle-plugin/src/functionalTest/java/SnippetKeysTest.java": 'class SnippetKeysTest { SnippetLibrary l; String k = "apply"; }\n'})
        self.assertEqual(run(root, "--tests")[0], 1)

    def test_a_no_run_fence_of_an_unused_index_key_is_the_recorded_exception(self):
        # DOC-EX-06: no fixture or test runs the key, and the only fence that cites it is marked `-no-run`.
        page = PAGE.split("```kotlin-run")[0] + "<!-- doc-norun: apply.kotlin: no test runs it -->\n```kotlin-no-run\nplugins { id(\"sh.ocx\") }\n```\n<!-- /doc-norun -->\n"
        tmp, root = tree(page=page, markers="")
        self.assertEqual(run(root, "--tests")[:2], (0, ""))
        self.assertEqual(run(root, "--tests", "docs/start/lib.md")[:2], (0, ""))
        tmp, root = tree(markers="")
        self.assertEqual(run(root, "--tests")[0], 1)

    def test_scoped_mode_checks_only_the_cited_keys(self):
        tmp, root = tree(page=PAGE.split("```kotlin-run")[0], markers="")
        self.assertEqual(run(root, "--tests", "docs/start/lib.md")[0], 0)
        self.assertEqual(run(root, "--tests")[0], 1)


class Tags(unittest.TestCase):
    def test_a_tag_outside_the_list_is_reported(self):
        tmp, root = tree(page=PAGE + "\n```groovy-run\nx\n```\n")
        code, out, _ = run(root, "--tags")
        self.assertEqual(code, 1)
        self.assertIn("fence tag 'groovy-run' is not in allowed_languages", out)

    def test_a_fence_without_a_tag_is_reported_and_an_mdx_page_is_read(self):
        tmp, root = tree(extra_pages={"docs/start/q.mdx": "# Q\n\n```\nx\n```\n"})
        out = run(root, "--tags")[1]
        self.assertIn("docs/start/q.mdx:3: DOC-EX-05: fence carries no language tag", out)


class Wrapper(unittest.TestCase):
    def test_harness_is_refused(self):
        tmp, root = tree()
        self.assertEqual(run(root, "--harness", "x")[0], 2)

    def test_the_jvm_suffixes_join_the_runners_table(self):
        base = doc_examples_jvm.load_base()
        for suffix in (".java", ".kt", ".kts", ".groovy"):
            self.assertIn(suffix, base.RUNNERS)

    def test_without_a_mode_the_installed_script_checks_the_page(self):
        tmp, root = tree()
        self.assertEqual(run(root, str(root / "docs/start/lib.md"))[0], 0)
        bad = root / "docs/start/bad.md"
        bad.write_text("# B\n\n```java-run\nx\n```\n", encoding="utf-8")
        code, out, _ = run(root, str(bad))
        self.assertEqual(code, 1)
        self.assertIn("DOC-EX-01", out)

    def test_a_directory_as_a_page_exits_2(self):
        tmp, root = tree()
        self.assertEqual(run(root, "--keys", str(root / "docs"))[0], 2)


if __name__ == "__main__":
    unittest.main()
