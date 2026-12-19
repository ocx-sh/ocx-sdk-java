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


KNOB_WWW = """[[knob]]
name = "OCX_INSTALL_VERSION"
class = "honoured"

[[knob]]
name = "with_force"
class = "honoured"

[[knob]]
name = "OCX_INSTALL_QUIET"
class = "ignored"

[[knob]]
name = "OCX_HOME"
class = "session"

[[knob]]
name = "OCX_OFFLINE"
class = "session"
"""
KNOB_JVM = """[[knob]]
name = "https.proxyHost"
class = "honoured"

[[knob]]
name = "user.name"
class = "ignored"

[[knob]]
name = "jdk.http.auth.tunneling.disabledSchemes"
class = "named"
"""
PROPS = ", ".join(f"`sh.ocx.download.{n}`" for n in ("version", "minVersion", "force"))
# The heading of {#options} sits on line 7: the tests name the line.
PROVIDE_GOOD = """{/* doc_type: how-to */}

# Provision

## Download {#download}

### Options {#options}

Text with `OCX_HOME` outside any table.

| Option | Variable | Default | Effect |
| --- | --- | --- | --- |
| `withVersion(String)` | `OCX_INSTALL_VERSION` | none | The version. |
| none | `https.proxyHost` | none | The proxy. |
"""
SETUP_GOOD = f"""<!-- doc_type: reference -->

# Inputs

## Download inputs {{#download}}

| Input | Library | Gradle plugin |
| --- | --- | --- |
| `OCX_INSTALL_VERSION`, `--version`, `https.proxyHost` | `withVersion`, `withForce` | {PROPS} |
| none | a pinned URL | none |

## Setup inputs {{#setup}}

| Input | What setup does | Library route |
| --- | --- | --- |
| `--hook` | Writes the key. | `SelfSetupArgs.withHook` |
| `--managed-config`, `OCX_HOME` | Adopts it. | `SelfSetupArgs.withManagedConfig`, `ConfigSetupArgs.withManagedConfig` |

## Session variables {{#session}}

| Variable | Effect |
| --- | --- |
| `OCX_HOME`, `OCX_OFFLINE` | Set for one client. |

## Inputs with no effect {{#ignored}}

| Variable | Why |
| --- | --- |
| `OCX_INSTALL_QUIET` | Nothing is printed. |
| `user.name`, `jdk.http.auth.tunneling.disabledSchemes` | Never the identity. |
"""
JAVA = {
    doc_facts.PROVISION_OPTIONS: "public final class ProvisionOptions {\n    public ProvisionOptions withVersion(String v) { return this; }\n    public ProvisionOptions withForce(boolean f) { return this; }\n    public static ProvisionOptions defaults() { return null; }\n}\n",
    f"{doc_facts.SETUP_ARGS_DIR}/SelfSetupArgs.java": "public final class SelfSetupArgs {\n    public SelfSetupArgs withHook(boolean value) { return this; }\n    public SelfSetupArgs withManagedConfig(String value) { return this; }\n}\n",
    f"{doc_facts.SETUP_ARGS_DIR}/ConfigSetupArgs.java": "public final class ConfigSetupArgs {\n    public ConfigSetupArgs withManagedConfig(String value) { return this; }\n}\n",
}
DOWNLOAD_SETTINGS_JAVA = """final class DownloadSettings {
    private static final String PREFIX = "sh.ocx.download.";
    private static final String VERSION = PREFIX + "version";
    private static final String MIN_VERSION = PREFIX + "minVersion";
    private static final String FORCE = PREFIX + "force";
}
"""
KNOB_FILES = {
    doc_facts.DOWNLOAD_SETTINGS: DOWNLOAD_SETTINGS_JAVA,
    "ocx-sdk/src/test/resources/knobs/www-setup-knobs.toml": KNOB_WWW,
    "ocx-sdk/src/test/resources/knobs/jvm-knobs.toml": KNOB_JVM,
    **JAVA,
}


def knob_tree(provide=PROVIDE_GOOD, setup=SETUP_GOOD):
    return tree(files={**KNOB_FILES, doc_facts.KNOB_PAGE: provide, doc_facts.SETUP_PAGE: setup})


def knob_run(root):
    return run("knobs", "--root", str(root))


class Knobs(unittest.TestCase):
    def test_pages_whose_tables_equal_the_sources_are_clean(self):
        tmp, root = knob_tree()
        self.assertEqual(knob_run(root), (0, ""))

    def test_a_setter_name_is_no_variable_and_a_session_knob_may_sit_in_the_setup_table(self):
        tmp, root = knob_tree()
        self.assertNotIn("with_force", knob_run(root)[1])
        tmp, root = knob_tree(setup=SETUP_GOOD.replace("`--managed-config`, `OCX_HOME`", "`--managed-config`, `OCX_HOME`, `OCX_INSTALL_QUIET`, `OCX_INSTALL_VERSION`"))
        self.assertEqual(knob_run(root), (0, ""))

    def test_an_honoured_knob_missing_from_the_options_table_names_it(self):
        tmp, root = knob_tree(provide=PROVIDE_GOOD.replace("`OCX_INSTALL_VERSION`", "none"))
        code, out = knob_run(root)
        self.assertEqual(code, 1)
        self.assertIn("provide-ocx.mdx:7: DOC-KNOB-02: knob 'OCX_INSTALL_VERSION' is honoured and is missing from the options table", out)

    def test_every_class_is_held_to_the_table_of_its_section(self):
        for old, new, kind, anchor in (
            ("`OCX_INSTALL_VERSION`, `--version`", "`--version`", "honoured", "download"),
            ("`OCX_HOME`, `OCX_OFFLINE` | Set", "`OCX_OFFLINE` | Set", "session", "session"),
            ("| `OCX_INSTALL_QUIET` | Nothing is printed. |\n", "", "ignored", "ignored"),
            ("`user.name`, `jdk.http.auth.tunneling.disabledSchemes`", "`user.name`", "named", "ignored"),
        ):
            with self.subTest(anchor, kind=kind):
                tmp, root = knob_tree(setup=SETUP_GOOD.replace(old, new, 1))
                self.assertIn(f"is {kind} and is missing from the {anchor} table", knob_run(root)[1])

    def test_a_misspelled_variable_has_no_knob_row(self):
        tmp, root = knob_tree(provide=PROVIDE_GOOD.replace("`OCX_INSTALL_VERSION`", "`OCX_INSTALL_VERSON`"))
        out = knob_run(root)[1]
        self.assertIn("DOC-KNOB-03: 'OCX_INSTALL_VERSON' is in the options table, but no knob row names it", out)
        self.assertIn("knob 'OCX_INSTALL_VERSION' is honoured and is missing", out)

    def test_a_variable_in_the_table_of_the_wrong_class_is_named_with_its_class(self):
        tmp, root = knob_tree(setup=SETUP_GOOD.replace("| `OCX_INSTALL_QUIET` |", "| `OCX_HOME` |").replace("| `OCX_HOME`, `OCX_OFFLINE` |", "| `OCX_INSTALL_VERSION`, `OCX_OFFLINE` |"))
        out = knob_run(root)[1]
        self.assertIn("DOC-KNOB-03: 'OCX_HOME' is in the ignored table, but its knob row has the class session", out)
        self.assertIn("DOC-KNOB-03: 'OCX_INSTALL_VERSION' is in the session table, but its knob row has the class honoured", out)

    def test_a_section_without_a_table_or_a_key_column_is_reported(self):
        tmp, root = knob_tree(provide=PROVIDE_GOOD.replace("| Option | Variable |", "| Option | Name |"))
        self.assertIn("DOC-KNOB-01: no table with a column Variable after the heading {#options}", knob_run(root)[1])
        tmp, root = knob_tree(setup=SETUP_GOOD.replace("## Inputs with no effect {#ignored}", "## Inputs with no effect"))
        self.assertIn("DOC-KNOB-01: no table with a column of names after the heading {#ignored}", knob_run(root)[1])

    def test_a_blank_line_inside_a_table_cuts_it(self):
        tmp, root = knob_tree(provide=PROVIDE_GOOD.replace("| `withVersion(String)`", "\n| `withVersion(String)`"))
        self.assertIn("DOC-KNOB-01", knob_run(root)[1])

    def test_a_fence_between_heading_and_table_hides_nothing_and_a_fenced_pipe_is_no_row(self):
        page = PROVIDE_GOOD.replace("### Options {#options}\n", "### Options {#options}\n\n```text\n| Variable |\n| `X_Y` |\n```\n")
        tmp, root = knob_tree(provide=page)
        self.assertEqual(knob_run(root), (0, ""))

    def test_a_missing_knob_file_or_page_exits_2(self):
        tmp, root = knob_tree()
        (root / "ocx-sdk/src/test/resources/knobs/jvm-knobs.toml").unlink()
        self.assertEqual(knob_run(root)[0], 2)
        tmp, root = knob_tree()
        (root / doc_facts.SETUP_PAGE).unlink()
        self.assertEqual(knob_run(root)[0], 2)

    def test_a_page_with_no_binding_exits_2(self):
        tmp, root = knob_tree()
        (root / "docs/reference/other.md").write_text("# X\n", encoding="utf-8")
        self.assertEqual(run("knobs", "--root", str(root), "docs/reference/other.md")[0], 2)


class Setters(unittest.TestCase):
    """DOC-KNOB-04 to -06: the setters and the Gradle properties are held to their sources."""

    def out(self, setup=SETUP_GOOD, files=None):
        tmp, root = knob_tree(setup=setup)
        for rel, text in (files or {}).items():
            (root / rel).write_text(text, encoding="utf-8")
        self.tmp = tmp
        return knob_run(root)

    def test_a_setter_of_provision_options_missing_from_the_download_table_is_named(self):
        code, out = self.out(SETUP_GOOD.replace("`withVersion`, ", ""))
        self.assertEqual(code, 1)
        self.assertIn("setup-inputs.md:5: DOC-KNOB-04: the ProvisionOptions setter 'withVersion' is missing from the download table", out)

    def test_a_new_setter_in_the_source_must_reach_the_page(self):
        extra = JAVA[doc_facts.PROVISION_OPTIONS].replace("    public static", "    public ProvisionOptions withMirrorUrl(String u) { return this; }\n    public static")
        self.assertIn("'withMirrorUrl' is missing", self.out(files={doc_facts.PROVISION_OPTIONS: extra})[1])

    def test_a_setter_the_source_lacks_is_named(self):
        self.assertIn("DOC-KNOB-04: 'withVerzion' is in the download table, but ProvisionOptions has no such setter", self.out(SETUP_GOOD.replace("`withVersion`", "`withVerzion`"))[1])

    def test_a_setup_setter_must_name_its_class(self):
        out = self.out(SETUP_GOOD.replace(", `ConfigSetupArgs.withManagedConfig`", ""))[1]
        self.assertIn("DOC-KNOB-05: the setter 'ConfigSetupArgs.withManagedConfig' is missing from the setup table", out)
        self.assertNotIn("SelfSetupArgs.withManagedConfig", out)

    def test_a_setup_setter_the_source_lacks_is_named(self):
        self.assertIn("DOC-KNOB-05: 'SelfSetupArgs.withHoook' is in the setup table, but SelfSetupArgs has no such setter", self.out(SETUP_GOOD.replace("withHook", "withHoook"))[1])

    def test_a_gradle_property_missing_from_the_download_table_is_named(self):
        out = self.out(SETUP_GOOD.replace("`sh.ocx.download.minVersion`, ", ""))[1]
        self.assertIn("DOC-KNOB-06: the Gradle property 'sh.ocx.download.minVersion' is missing from the download table", out)

    def test_a_new_constant_in_the_plugin_source_must_reach_the_page(self):
        extra = DOWNLOAD_SETTINGS_JAVA.replace("}\n", '    private static final String CHANNEL = PREFIX + "channel";\n}\n')
        out = self.out(files={doc_facts.DOWNLOAD_SETTINGS: extra})[1]
        self.assertIn("DOC-KNOB-06: the Gradle property 'sh.ocx.download.channel' is missing from the download table", out)

    def test_a_download_property_the_plugin_source_lacks_is_named(self):
        out = self.out(SETUP_GOOD.replace("`sh.ocx.download.minVersion`", "`sh.ocx.download.minVersion`, `sh.ocx.download.bogus`"))[1]
        self.assertIn("DOC-KNOB-06: 'sh.ocx.download.bogus' is in the download table, but DownloadSettings.java has no such property", out)

    def test_a_constant_under_the_prefix_in_another_form_exits_2(self):
        odd = DOWNLOAD_SETTINGS_JAVA.replace("}\n", '    private static final String CHANNEL = PREFIX.concat("channel");\n}\n')
        self.assertEqual(self.out(files={doc_facts.DOWNLOAD_SETTINGS: odd})[0], 2)

    def test_a_missing_plugin_source_or_pattern_exits_2(self):
        self.assertEqual(self.out(files={doc_facts.DOWNLOAD_SETTINGS: "final class DownloadSettings {}\n"})[0], 2)
        tmp, root = knob_tree()
        (root / doc_facts.DOWNLOAD_SETTINGS).unlink()
        self.assertEqual(knob_run(root)[0], 2)


class Repository(unittest.TestCase):
    def test_the_repository_pages_agree_with_their_sources(self):
        self.assertEqual(run("knobs", "--root", str(Path(__file__).resolve().parents[2])), (0, ""))


GROUP = """<Tabs syncKey="lang">
  <TabItem label="Java">a</TabItem>
  <TabItem label="Kotlin">b</TabItem>
  <TabItem label="Groovy">c</TabItem>
</Tabs>
"""


def tabs_run(group):
    tmp, root = tree(files={"docs/library/x.mdx": "# X\n\n" + group})
    return run("tabs", "--root", str(root), "docs/library")


class Tabs(unittest.TestCase):
    def test_a_synced_group_with_ordered_labels_is_clean(self):
        self.assertEqual(tabs_run(GROUP), (0, ""))
        self.assertEqual(tabs_run(GROUP.replace('<TabItem label="Java">a</TabItem>\n  ', "")), (0, ""))

    def test_a_group_without_the_sync_key_or_with_another_is_named(self):
        for bad in (GROUP.replace(' syncKey="lang"', ""), GROUP.replace('"lang"', '"language"')):
            code, out = tabs_run(bad)
            self.assertEqual(code, 1)
            self.assertIn("x.mdx:3: DOC-TABS-01: <Tabs> needs syncKey", out)

    def test_labels_out_of_order_unknown_or_alone_are_named(self):
        for bad in (
            GROUP.replace("Java", "Tmp").replace("Groovy", "Java").replace("Tmp", "Groovy"),
            GROUP.replace('label="Java"', 'label="Scala"'),
            GROUP.replace('label="Kotlin"', 'label="Java"'),
            GROUP.replace('  <TabItem label="Kotlin">b</TabItem>\n  <TabItem label="Groovy">c</TabItem>\n', ""),
        ):
            self.assertIn("DOC-TABS-02", tabs_run(bad)[1])

    def test_a_group_that_never_closes_is_named(self):
        self.assertIn("no closing tag", tabs_run(GROUP.replace("</Tabs>", ""))[1])

    def test_the_pages_of_the_repository_pass(self):
        self.assertEqual(run("tabs"), (0, ""))


HEADINGS = "".join(f"## {h}\n\ntext\n\n" for h in doc_facts.CACHE_HEADINGS)


def cache_run(page):
    tmp, root = tree(files={doc_facts.CACHE_PAGE: page})
    return run("cache", "--root", str(root))


class Cache(unittest.TestCase):
    def test_a_page_with_the_four_headings_is_clean(self):
        self.assertEqual(cache_run("# Cache\n\n" + HEADINGS), (0, ""))
        self.assertEqual(cache_run("# Cache\n\n" + HEADINGS.replace("## How strict the model is", "### How strict the model is {#strict}")), (0, ""))

    def test_a_missing_or_reworded_heading_is_named(self):
        code, out = cache_run("# Cache\n\n" + HEADINGS.replace("What a remote cache carries", "Remote caches"))
        self.assertEqual(code, 1)
        self.assertIn("DOC-CACHE-01: no heading 'What a remote cache carries'", out)

    def test_the_cache_page_of_the_repository_passes(self):
        self.assertEqual(run("cache"), (0, ""))


if __name__ == "__main__":
    unittest.main()
