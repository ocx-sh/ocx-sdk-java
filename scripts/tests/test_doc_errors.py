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
    static OcxProvisionException notFound() {
        return new OcxProvisionException(Kind.NOT_FOUND, "no acceptable ocx binary was found", null);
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

The message says no acceptable ocx binary was found.

## Network

<!-- error: sdk:NETWORK -->

The message reads the request to https://x
failed: and a reason.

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


def run(root):
    out = io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(io.StringIO()):
        code = doc_errors.main(["check", "--root", str(root)])
    return code, out.getvalue()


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

    def test_a_marker_in_another_module_with_a_wrong_prefix_is_reported(self):
        tmp, root = tree(page=PAGE.replace("sdk:NOT_FOUND", "plugin:NOT_FOUND"))
        self.assertIn("DOC-ERR-01: marker names plugin:NOT_FOUND", run(root)[1])

    def test_a_missing_source_exits_2(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual(run(Path(tmp))[0], 2)

    def test_the_repository_sources_are_readable(self):
        known = doc_errors.maintained(doc_errors.ROOT)
        self.assertGreater(len(known), 20)
        self.assertIn(("sdk", "NOT_FOUND"), known)
        self.assertIn(("plugin", "lock_stale"), known)


if __name__ == "__main__":
    unittest.main()
