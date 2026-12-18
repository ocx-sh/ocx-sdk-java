"""Contract tests for scripts/doc_errors.py (C-411), over a source and page tree built in a temporary directory."""
import contextlib
import io
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import doc_errors  # noqa: E402

PROVISION = '''package sh.ocx.sdk.provision;
public class OcxProvisionException extends RuntimeException {
    public enum Kind {
        /** No candidate. */
        NOT_FOUND,
        /** The network failed. */
        NETWORK
    }
    private static String action(Kind kind) {
        return switch (kind) {
            case NOT_FOUND -> "Install ocx or call Provision.download";
            case NETWORK -> "Check the connection, " + "then retry";
        };
    }
    static OcxProvisionException notFound(List<Rejection> rejected) {
        StringBuilder text = new StringBuilder("no acceptable ocx binary was found");
        for (Rejection r : rejected) { text.append("; ").append(r); }
        return new OcxProvisionException(Kind.NOT_FOUND, text.toString(), null);
    }
    static OcxProvisionException network(String url, String reason) {
        return new OcxProvisionException(
                Kind.NETWORK, "the request to " + DisplayUrl.of(url) + " failed: " + reason, null);
    }
}
'''
HINTS = '''package sh.ocx.gradle.internal;
public final class HintTable {
    private static final String LOCK_STALE = "ocx.toml changed since ocx.lock was written. " + "Run ./gradlew ocxLock.";
    private static final String NOT_ON_PATH = "'<cmd>' is not on the PATH of the tool.";
    private static @Nullable String bySlug(@Nullable String slug, boolean offline) {
        return switch (slug) {
            case "lock_stale" -> LOCK_STALE;
            case "command_not_found" -> NOT_ON_PATH;
            default -> null;
        };
    }
    private static String byCategory(String category) {
        return switch (category) {
            case "usage_error" -> "ocx refused the command line.";
            default -> "x";
        };
    }
}
'''
TOOL = 'package sh.ocx.gradle;\npublic class OcxToolException extends RuntimeException {\n  void f() { throw new OcxToolException("Tool " + name + " finished with exit value " + code + "."); }\n}\n'
PAGE = """<!-- doc_type: troubleshooting -->

# Find

## No binary

<!-- error: sdk:NOT_FOUND -->

The message says no acceptable ocx binary was found. Install ocx or call Provision.download

## Network

<!-- error: sdk:NETWORK -->

The message reads the request to https://x
failed: and a reason. Check the connection, then retry

## Lock

<!-- error: plugin:lock_stale -->

Read ocx.toml changed since ocx.lock was written. Run ./gradlew ocxLock.

## Command

<!-- error: plugin:command_not_found -->

The text is '<cmd>' is not on the PATH of the tool. Fix it.

## Tool

<!-- error: plugin:OcxToolException -->

Tool, then finished with exit value, then a dot.

## Provision

<!-- error: sdk:OcxProvisionException -->

Thrown by the provision call.
"""


def tree(page=PAGE, provision=PROVISION, extra=None):
    tmp = tempfile.TemporaryDirectory()
    root = Path(tmp.name)
    files = {
        "ocx-sdk/src/main/java/sh/ocx/sdk/provision/OcxProvisionException.java": provision,
        "ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/HintTable.java": HINTS,
        "ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxToolException.java": TOOL,
        "docs/troubleshooting/find.md": page,
        **(extra or {}),
    }
    for rel, text in files.items():
        p = root / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text, encoding="utf-8")
    return tmp, root


CANCELLED = (
    "ocx-sdk/src/generated/java/sh/ocx/sdk/OcxCancelledException.java",
    'package sh.ocx.sdk;\npublic final class OcxCancelledException extends OcxException {\n'
    '    OcxCancelledException(String command, InterruptedException cause) {\n'
    '        super("the call was cancelled and the process was ended", command, cause);\n    }\n}\n',
)
UNSUPPORTED = (
    "ocx-sdk/src/generated/java/sh/ocx/sdk/OcxUnsupportedException.java",
    'package sh.ocx.sdk;\npublic final class OcxUnsupportedException extends OcxException {\n'
    '    OcxUnsupportedException(String found) { super(describe(found, MIN), null, null); }\n'
    '    private static String describe(String found, String minimum) {\n'
    '        return "ocx reports " + found + ", which predates " + minimum + "; update ocx";\n    }\n}\n',
)
EXITED = (
    "ocx-sdk/src/generated/java/sh/ocx/sdk/OcxExitedException.java",
    'package sh.ocx.sdk;\npublic final class OcxExitedException extends OcxException {\n'
    '    OcxExitedException(Integer status, byte[] stderr, String command) { super(describe(status, stderr, command), command, null); }\n'
    '    private static String describe(Integer status, byte[] stderr, String command) {\n'
    '        StringBuilder text = new StringBuilder("ocx ").append(command);\n'
    '        if (status == null) {\n            text.append(" exited outside the range");\n'
    '        } else {\n            text.append(" exited with status ").append(status);\n        }\n'
    '        return text.toString();\n    }\n}\n',
)
LIB = """<!-- doc_type: troubleshooting -->

# Library

## Cancelled

<!-- error: sdk:OcxCancelledException -->

The message reads the call was cancelled and the process was ended.

## Unsupported

<!-- error: sdk:OcxUnsupportedException -->

The message reads ocx reports <found>, which predates <min>; update ocx

## Exited

<!-- error: sdk:OcxExitedException -->

The text reads ocx <command> exited outside the range, or the other way ocx exited with status <n>.
"""
CLASSES = dict([CANCELLED, UNSUPPORTED, EXITED])


def run(root):
    out = io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(io.StringIO()):
        code = doc_errors.main(["check", "--root", str(root)])
    return code, out.getvalue()


GUARD = (
    "package sh.ocx.gradle.internal;\n"
    "public final class Guard {\n"
    '    void f() { throw new GradleException("sh.ocx is loaded by more than one classloader. "\n'
    '        + "Declare it once in the root project: plugins { id(\\"sh.ocx\\") }"); }\n}\n'
)


def needle_tree(source=GUARD, extra_page=""):
    page = PAGE + '\n## Guard\n\n<!-- error: plugin:Guard "is loaded by more than one" -->\n\n' \
        'The message reads sh.ocx is loaded by more than one classloader. Declare it once in the root project: plugins { id("sh.ocx") }\n' + extra_page
    return tree(page=page, extra={"ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/Guard.java": source})


def lib_tree(**drift):
    """A tree with the three exception classes of the SDK; each drift entry rewrites one source literal."""
    extra = {"docs/troubleshooting/lib.md": LIB}
    for path, text in CLASSES.items():
        for old, new in drift.get(Path(path).stem, []):
            assert old in text, old
            text = text.replace(old, new)
        extra[path] = text
    return tree(extra=extra)


class Errors(unittest.TestCase):
    def test_a_complete_page_is_clean(self):
        tmp, root = tree()
        self.assertEqual(run(root), (0, ""))

    def test_the_maintained_list_holds_kinds_classes_and_slugs_only_from_the_slug_switch(self):
        tmp, root = tree()
        names = {s for (_, s) in doc_errors.maintained(root)}
        self.assertEqual(names, {"NOT_FOUND", "NETWORK", "OcxProvisionException", "OcxToolException", "lock_stale", "command_not_found"})

    def test_a_declaration_the_formatter_broke_after_the_parenthesis_still_limits_the_slugs(self):
        broken = HINTS.replace("bySlug(@Nullable String slug, boolean offline)", "bySlug(\n            @Nullable String slug, boolean offline)")
        tmp, root = tree(extra={"ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/HintTable.java": broken})
        self.assertNotIn("usage_error", {s for (_, s) in doc_errors.maintained(root)})

    def test_a_renamed_kind_constant_names_the_entry(self):
        tmp, root = tree(provision=PROVISION.replace("NETWORK", "NET_DOWN"))
        code, out = run(root)
        self.assertEqual(code, 1)
        self.assertIn("find.md:", out)
        self.assertIn("DOC-ERR-01: marker names sdk:NETWORK", out)
        self.assertIn("DOC-ERR-02: no entry for kind sdk:NET_DOWN", out)

    def test_a_symbol_with_no_entry_is_reported(self):
        tmp, root = tree(page=PAGE.split("## Lock")[0] + "## Tool\n\n<!-- error: plugin:OcxToolException -->\n\nTool finished with exit value .\n\n## P\n\n<!-- error: sdk:OcxProvisionException -->\n\nx\n")
        out = run(root)[1]
        self.assertIn("no entry for hint plugin:lock_stale", out)
        self.assertIn("no entry for hint plugin:command_not_found", out)

    def test_an_entry_that_misquotes_its_message_is_reported_with_the_run(self):
        tmp, root = tree(page=PAGE.replace("no acceptable ocx binary was found", "no usable ocx binary was found"))
        out = run(root)[1]
        self.assertIn("DOC-ERR-03: entry sdk:NOT_FOUND does not quote, in order, 'no acceptable ocx binary was found'", out)

    def test_runs_must_come_in_order(self):
        tmp, root = tree(page=PAGE.replace("the request to https://x\nfailed:", "failed: the request to"))
        self.assertIn("DOC-ERR-03: entry sdk:NETWORK", run(root)[1])

    def test_a_placeholder_only_message_needs_no_quote(self):
        self.assertEqual(doc_errors.runs_of('"{0}" + x + "%s"'), [])
        self.assertEqual(doc_errors.runs_of('"a %s b {0} c <name> d" + v + "e" + "f"'), ["a", "b", "c", "d", "ef"])

    def test_a_concatenation_of_literals_joins_and_a_variable_splits(self):
        self.assertEqual(doc_errors.runs_of('"ab " + "cd" + x + " ef"'), ["ab cd", "ef"])

    def test_a_drifted_next_action_sentence_is_reported(self):
        tmp, root = tree(provision=PROVISION.replace("Install ocx or call Provision.download", "Install it"))
        self.assertIn("DOC-ERR-03: entry sdk:NOT_FOUND does not quote, in order, 'Install it'", run(root)[1])

    def test_a_next_action_sentence_joined_over_plus_is_bound(self):
        tmp, root = tree(provision=PROVISION.replace('"then retry"', '"then give up"'))
        self.assertIn("DOC-ERR-03: entry sdk:NETWORK does not quote, in order, 'Check the connection, then give up'", run(root)[1])

    def test_a_drifted_string_builder_start_is_reported(self):
        tmp, root = tree(provision=PROVISION.replace('new StringBuilder("no acceptable', 'new StringBuilder("nothing acceptable'))
        self.assertIn("DOC-ERR-03: entry sdk:NOT_FOUND does not quote, in order, 'nothing acceptable ocx binary was found'", run(root)[1])

    def test_exception_classes_are_clean_when_the_page_quotes_their_super_literal(self):
        tmp, root = lib_tree()
        self.assertEqual(run(root), (0, ""))

    def test_a_drifted_super_literal_is_reported(self):
        tmp, root = lib_tree(OcxCancelledException=[("the call was cancelled", "the call stopped")])
        self.assertIn("DOC-ERR-03: entry sdk:OcxCancelledException does not quote, in order, 'the call stopped and the process was ended'", run(root)[1])

    def test_a_drifted_describe_return_is_reported(self):
        tmp, root = lib_tree(OcxUnsupportedException=[("which predates", "which is older than")])
        self.assertIn("DOC-ERR-03: entry sdk:OcxUnsupportedException does not quote, in order, ', which is older than'", run(root)[1])

    def test_a_branching_describe_is_bound_part_by_part_in_any_order(self):
        tmp, root = lib_tree()
        self.assertEqual(run(root), (0, ""))  # the page quotes the second branch before the first
        tmp, root = lib_tree(OcxExitedException=[(" exited with status ", " ended with status ")])
        self.assertIn("DOC-ERR-03: entry sdk:OcxExitedException does not quote 'ended with status'", run(root)[1])

    def test_a_prefix_added_to_the_super_literal_is_reported(self):
        tmp, root = lib_tree(OcxCancelledException=[("super(", "super(\"x\" + ")])
        self.assertIn("DOC-ERR-03: entry sdk:OcxCancelledException", run(root)[1])

    def test_a_marker_in_another_module_with_a_wrong_prefix_is_reported(self):
        tmp, root = tree(page=PAGE.replace("sdk:NOT_FOUND", "plugin:NOT_FOUND"))
        self.assertIn("DOC-ERR-01: marker names plugin:NOT_FOUND", run(root)[1])

    def test_a_missing_source_exits_2(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual(run(Path(tmp))[0], 2)

    def test_a_needle_marker_binds_the_string_expression_that_holds_it(self):
        tmp, root = needle_tree()
        self.assertEqual(run(root), (0, ""))
        tmp, root = needle_tree(source=GUARD.replace("Declare it once", "Declare it twice"))
        self.assertIn("does not quote, in order, 'sh.ocx is loaded by more than one classloader. Declare it twice in the root project: plugins { id(\"sh.ocx\") }'", run(root)[1])

    def test_a_reworded_needle_is_reported_as_a_missing_source(self):
        tmp, root = needle_tree(source=GUARD.replace("is loaded by more than one", "is loaded twice"))
        self.assertIn('DOC-ERR-01: marker names plugin:Guard "is loaded by more than one"', run(root)[1])

    def test_a_needle_in_a_comment_is_not_a_literal(self):
        tmp, root = needle_tree(source=GUARD.replace('"sh.ocx is loaded by more than one', '"sh.ocx is loaded twice') + "// is loaded by more than one\n")
        self.assertIn("DOC-ERR-01", run(root)[1])

    def test_a_needle_in_a_ternary_binds_its_branch_only(self):
        tmp, root = needle_tree(source=GUARD + 'class T { String f(boolean b) { return b ? "Offline now. Go online" : "No ocx found. Install"; } }\n',
                                extra_page='\n<!-- error: plugin:Guard "Offline now" -->\n\nThe text is Offline now. Go online\n')
        self.assertEqual(run(root), (0, ""))
        tmp, root = needle_tree(source=GUARD + 'class T { String f(boolean b) { return b ? "Offline now. Go away" : "No ocx found. Install"; } }\n',
                                extra_page='\n<!-- error: plugin:Guard "Offline now" -->\n\nThe text is Offline now. Go online\n')
        self.assertIn("does not quote, in order, 'Offline now. Go away'", run(root)[1])

    def test_a_hint_built_by_a_helper_binds_every_variant_in_any_order(self):
        hints = HINTS.replace('default -> null;\n        };\n    }\n    private static String byCategory', 'case "cold" -> cold(s);\n            default -> null;\n        };\n    }\n'
                              '    private static String cold(Subject s) {\n        return s.adHoc() ? "Cold: run the tool" : "Cold: run ocxPull";\n    }\n    private static String byCategory')
        page = PAGE + '\n## Cold\n\n<!-- error: plugin:cold -->\n\nRun ocxPull gives Cold: run ocxPull. For one package it reads Cold: run the tool\n'
        tmp, root = tree(page=page, extra={"ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/HintTable.java": hints})
        self.assertEqual(run(root), (0, ""))
        tmp, root = tree(page=page.replace("Cold: run the tool", "Run it"), extra={"ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/HintTable.java": hints})
        self.assertIn("DOC-ERR-03: entry plugin:cold does not quote 'Cold: run the tool'", run(root)[1])

    def test_markers_with_only_blank_lines_between_them_share_the_text_after_them(self):
        page = PAGE.replace("<!-- error: plugin:lock_stale -->\n", "<!-- error: plugin:lock_stale -->\n\n<!-- error: plugin:command_not_found -->\n").replace(
            "\n## Command\n\n<!-- error: plugin:command_not_found -->\n\nThe text is '<cmd>' is not on the PATH of the tool. Fix it.\n", "\n")
        page = page.replace("Run ./gradlew ocxLock.\n", "Run ./gradlew ocxLock.\n\nAnd '<cmd>' is not on the PATH of the tool.\n", 1)
        tmp, root = tree(page=page)
        self.assertEqual(run(root), (0, ""))
        tmp, root = tree(page=page.replace("is not on the PATH of the tool", "is gone"))
        self.assertIn("DOC-ERR-03: entry plugin:command_not_found", run(root)[1])

    def test_a_malformed_marker_is_reported_per_form(self):
        forms = [
            '<!-- error: plugin:Guard  "x" -->',
            "<!-- error: plugin:Guard 'x' -->",
            '<!-- error: plugin:Guard "a\\"b" -->',
            "<!-- error: other:Guard -->",
            "<!-- error: plugin:Guard",
        ]
        for form in forms:
            with self.subTest(form=form):
                tmp, root = needle_tree(extra_page="\n" + form + "\n\nx\n")
                self.assertIn("DOC-ERR-01: malformed error marker", run(root)[1])

    def test_a_setup_call_binds_the_shared_prefix_and_every_argument(self):
        src = (
            "package sh.ocx.gradle.internal;\nclass Runner {\n"
            "    static X setup(Throwable c, String d, String what, String hint) {\n"
            '        return new X("Could not run " + d + ": " + what + ".\\n" + hint, c);\n'
            "    }\n"
            "    static X f() {\n"
            '        return setup(null, d, "it is broken", "Check the path " + p + ", then retry.");\n'
            "    }\n}\n")
        page = '\n<!-- error: plugin:Runner "is broken" -->\n\nCould not run <d>: it is broken.\nCheck the path <p>, then retry.\n'
        def build(text):
            return tree(page=PAGE + "\n## Runner" + page, extra={"ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/Runner.java": text})

        tmp, root = build(src)
        self.assertEqual(run(root), (0, ""))
        for old, new in (("Check the path ", "Verify the path "), ("Could not run ", "Did not run ")):
            tmp, root = build(src.replace(old, new))
            self.assertIn("DOC-ERR-03", run(root)[1])

    def test_the_repository_sources_are_readable(self):
        known = doc_errors.maintained(doc_errors.ROOT)
        self.assertGreater(len(known), 20)
        self.assertIn(("sdk", "NOT_FOUND"), known)
        self.assertIn(("plugin", "lock_stale"), known)


if __name__ == "__main__":
    unittest.main()
