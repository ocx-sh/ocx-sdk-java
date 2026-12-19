#!/usr/bin/env python3
"""Prove each gate catches the violation it exists for (C-032, the lore's CORE-02 rule made repeatable).

Usage: python3 scripts/gate_proof.py

Copies the tracked tree (`git ls-files`, not `.git`) to a scratch directory once per case, plants one
violation, runs the one command that should catch it, and passes only when that command exits non-zero
and prints the case's marker. One line per case; exits 1 when any case "caught nothing it expected".
Linux only: `task gates:prove` prints a skip line elsewhere.
"""
from __future__ import annotations

import os
import shutil
import subprocess
import sys
import tempfile
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
# The proof owns its probe: a package-private class of the hand package `provision`. A file in the generated root package
# fails HandLayerPlacementTest, and a public class fails the shape and nullness snapshots, so every test of the clean
# tree still passes. It holds no executable line, so the coverage floor sees only a planted method.
PKG = "package sh.ocx.sdk.provision;\n"
SDK = "ocx-sdk/src/main/java/sh/ocx/sdk/provision/GateProbe.java"
PROBE = f"""{PKG}
/** A class of the gate proof; it holds the lines each case plants. */
final class GateProbe {{
    private GateProbe() {{}}
}}
"""
CTOR = "    private GateProbe() {}\n"
# The floor is a ratio over the hand packages session, retry and provision, so the planted method must outweigh every
# covered line of them: 2000 two-line branches against some 2000 counted lines today.
# shortcut: sized for the current hand layer, raise UNCOVERED_STATEMENTS when its counted lines pass ~15000.
UNCOVERED_STATEMENTS = 2000
PLUGIN_DIR = "ocx-gradle-plugin/src/main/java/sh/ocx/gradle"
GENERATED = "ocx-sdk/src/generated/java/sh/ocx/sdk/Generated.java"
HAND_DIR = "ocx-sdk/src/main/java/sh/ocx/sdk"
HAND_PROBE = f"{HAND_DIR}/provision/GateProbeHand.java"
MODULE_INFO = "ocx-sdk/src/main/java/module-info.java"
API_COMPAT = "build-logic/src/main/kotlin/ocx.api-compat.gradle.kts"
CORPUS_FILE = "ocx-sdk/src/test/resources/conformance/captured_about/expect.json"
# The documentation gates (C-406, C-402, C-404, C-413, C-403): one case plants one violation of each script-level gate.
# The Lighthouse and dead-link gates need the built site and a browser, so `task verify` proves those instead.
DOCS_PAGE = "docs/start/library.mdx"
DOWNLOAD_SETTINGS = "ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/DownloadSettings.java"
SETUP_PAGE = "docs/reference/setup-inputs.md"
DOCS_TEST = "ocx-docs-examples/src/test/java/docs/start/StartLibraryTest.java"
GEN_CONTENT = "site/scripts/gen-content.mjs"
NAV = "site/node_modules/@ocx-sh/theme/src/nav.json"
API_DATA = "site/api-data/library/sh.ocx.sdk.retry.RetryPolicy.json"
CLAIM = '{ "path": "/integrations/java/", "repo": "ocx-sh/ocx-sdk-java", "search": false }'


def uncovered_method() -> str:
    """A package-private method of `UNCOVERED_STATEMENTS` branches that no test calls."""
    body = "        if (flag) {\n            count++;\n        }\n" * UNCOVERED_STATEMENTS
    return f"\n    static int pick(boolean flag) {{\n        int count = 0;\n{body}        return count;\n    }}\n"


def hand_class(body: str, imports: str = "") -> str:
    """A class `GateProbeHand` of the provision package whose one method has `body`; it compiles under -Werror."""
    return f"""package sh.ocx.sdk.provision;
{imports}
/** A class of the gate proof; it plants one violation of a hand-layer gate. */
final class GateProbeHand {{
    private GateProbeHand() {{}}

    /**
     * Plants the violation.
     *
     * @return a value
     * @throws Exception when the planted call fails
     */
    static Object plant() throws Exception {{
{body}
    }}
}}
"""


def name_method(ret: str, javadoc: bool = True) -> str:
    """The constructor line plus a method of the probe whose body returns `ret`."""
    doc = "\n    /**\n     * Returns the probe name.\n     *\n     * @return the name\n     */\n" if javadoc else "\n"
    return f"{CTOR}{doc}    public static String name() {{\n        return {ret};\n    }}\n"


@dataclass(frozen=True)
class Case:
    name: str
    cmd: list[str]
    marker: str
    subs: tuple[tuple[str, str, str], ...] = ()  # (path, old, new) text substitutions
    adds: tuple[tuple[str, str], ...] = ()  # (path, content) added files
    flip: str = ""  # path of a file whose last byte is changed
    drops: tuple[str, ...] = ()  # paths of files removed from the scratch tree
    node: bool = False  # the command imports from the site install, which the scratch tree borrows from the real tree


class PlantError(Exception):
    pass


def tracked(root: Path) -> list[str]:
    out = subprocess.run(["git", "ls-files", "-z"], cwd=root, capture_output=True, text=True, check=True).stdout
    return [p for p in out.split("\0") if p and (root / p).is_file()]


def plant(case: Case, tree: Path) -> None:
    for path, old, new in case.subs:
        text = (tree / path).read_text(encoding="utf-8")
        if old not in text:
            raise PlantError(f"{path} does not contain {old!r}")
        (tree / path).write_text(text.replace(old, new, 1), encoding="utf-8")
    for path, content in case.adds:
        (tree / path).parent.mkdir(parents=True, exist_ok=True)
        (tree / path).write_text(content, encoding="utf-8")
    for path in case.drops:
        if not (tree / path).is_file():
            raise PlantError(f"{path} is not a file of the tree")
        (tree / path).unlink()
    if case.flip:
        data = bytearray((tree / case.flip).read_bytes())
        data[-1] ^= 0xFF
        (tree / case.flip).write_bytes(bytes(data))


def run_case(case: Case, root: Path, files: list[str], scratch: Path, env: dict[str, str], base: tuple[tuple[str, str], ...] = ()) -> str:
    """The empty string when the case is caught, otherwise the reason it is not."""
    tree = scratch / "tree"
    shutil.rmtree(tree, ignore_errors=True)
    for path in files:
        (tree / path).parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(root / path, tree / path)
    if case.node:
        modules = root / "site" / "node_modules"
        if not modules.is_dir():
            return "site/node_modules is missing: run `task docs:install` first"
        (tree / "site" / "node_modules").symlink_to(modules)
    try:
        plant(Case(case.name, case.cmd, case.marker, adds=base), tree)
        plant(case, tree)
    except PlantError as err:
        return f"plant did not apply: {err}"
    proc = subprocess.run(case.cmd, cwd=tree, env=env, capture_output=True, text=True)
    if proc.returncode == 0:
        return "the command exited 0"
    if case.marker not in proc.stdout + proc.stderr:
        return f"the command exited {proc.returncode} without {case.marker!r} in its output"
    return ""


def run(cases: list[Case], root: Path = ROOT, base: tuple[tuple[str, str], ...] = ()) -> int:
    """`base` holds the files every scratch tree gets before the case plants its violation."""
    files = tracked(root)
    failed = 0
    with tempfile.TemporaryDirectory(prefix="gate-proof-", ignore_cleanup_errors=True) as tmp:  # a Gradle daemon may still write
        env = {**os.environ, "GRADLE_USER_HOME": str(Path(tmp) / "gradle-home")}
        for case in cases:
            reason = run_case(case, root, files, Path(tmp), env, base)
            print(f"caught  {case.name}" if not reason else f"MISSED  {case.name}: caught nothing it expected ({reason})", flush=True)
            failed += bool(reason)
    print(f"gate_proof: {len(cases) - failed} of {len(cases)} cases caught")
    return 1 if failed else 0


# Each tree is new, so the configuration cache never hits; skip the cost of storing it.
GRADLE = [sys.executable, "scripts/gradle_run.py", "--legs", "25", "--no-configuration-cache"]
MODULES = (":ocx-sdk", ":ocx-gradle-plugin")
# Only the SDK carries the coverage rule.
SDK_ONLY = {"jacocoTestCoverageVerification"}
# `check` holds the test legs; `lint` is the aggregate of every other gate.
NOT_IN_LINT = {"test", "testJdk17", "jacocoTestCoverageVerification"}
# Wired gates that no case plants a violation for.
UNPLANTED = ("checkstyleTest", "javadoc", "testJdk17")


def gradle(*args: str) -> list[str]:
    return [*GRADLE, *args]


def gate_tasks(cases: list[Case]) -> set[str]:
    """The Gradle task names the cases run, so a new case cannot name a task `lint` and `check` do not reach."""
    tasks: set[str] = set()
    for c in cases:
        if c.cmd[:len(GRADLE)] == GRADLE:
            args = c.cmd[len(GRADLE):]
            tasks |= {a for i, a in enumerate(args) if not a.startswith("-") and (i == 0 or args[i - 1] != "--tests")}
    return tasks


def wiring_gaps(cases: list[Case], lint: set[str], check: set[str]) -> list[str]:
    """What `lint` and `check` leave out of the gates the cases prove; each graph is a set of task paths."""
    paths = {":spotlessCheck"}
    for name in gate_tasks(cases) | set(UNPLANTED):
        paths |= {name} if name.startswith(":") else {f"{m}:{name}" for m in MODULES if name not in SDK_ONLY or m == MODULES[0]}
    return [f"check lacks {p}" for p in sorted(paths - check)] + [
        f"lint lacks {p}" for p in sorted(paths - lint) if p.rsplit(":", 1)[1] not in NOT_IN_LINT
    ]


def task_graph(task: str, root: Path = ROOT) -> set[str]:
    """Task paths a dry run of `task` would execute; both legs so the 17 launcher resolves."""
    cmd = [sys.executable, "scripts/gradle_run.py", "--legs", "25,17", "--no-configuration-cache", "--dry-run", task]
    proc = subprocess.run(cmd, cwd=root, capture_output=True, text=True)
    if proc.returncode:
        raise RuntimeError(f"{task} --dry-run exited {proc.returncode}: {proc.stderr.strip()[-300:]}")
    return {line.split()[0] for line in proc.stdout.splitlines() if line.startswith(":")}


def run_wiring(cases: list[Case], root: Path = ROOT) -> int:
    try:
        gaps = wiring_gaps(cases, task_graph("lint", root), task_graph("check", root))
    except RuntimeError as err:
        gaps = [str(err)]
    print("caught  wiring: lint and check reach every gate" if not gaps
          else "MISSED  wiring: " + "; ".join(gaps), flush=True)
    return 1 if gaps else 0


CASES = [
    Case("unused import", gradle(":ocx-sdk:checkstyleMain"), "Unused import",
         subs=((SDK, PKG, f"{PKG}\nimport java.util.List;\n"),)),
    Case("checkstyle violation", gradle(":ocx-sdk:checkstyleMain"), "AvoidStarImport",
         subs=((SDK, PKG, f"{PKG}\nimport java.util.*;\n"),)),
    Case("null return", gradle("compileJava"), "NullAway", subs=((SDK, CTOR, name_method("null")),)),
    Case("StringCaseLocaleUsage", gradle("compileJava"), "StringCaseLocaleUsage",
         subs=((SDK, CTOR, name_method('"OCX-SDK".toLowerCase()')),)),
    Case("removal-lint call", gradle("compileJava"), "removal",
         subs=((SDK, CTOR, name_method("new Integer(1).toString()")),)),
    Case("runtime dependency", gradle("verifyNoRuntimeDependencies"), "A runtime dependency is forbidden",
         subs=(("ocx-sdk/build.gradle.kts", "dependencies {\n", 'dependencies {\n    implementation(project(":ocx-gradle-plugin"))\n'),)),
    Case("uncovered branch", gradle("test", "jacocoTestCoverageVerification"), "Rule violated",
         subs=((SDK, CTOR, CTOR + uncovered_method()),)),
    Case("edited lock line", gradle("compileJava"), "not part of the dependency lock state",
         subs=(("ocx-sdk/gradle.lockfile", "com.github.kevinstern:software-and-algorithms:1.0=annotationProcessor,testAnnotationProcessor\n", ""),)),
    Case("edited checksum", gradle("compileJava"), "failed verification: com.diffplug.spotless.gradle.plugin-8.12.0.pom",
         subs=(("gradle/verification-metadata.xml", '<sha256 value="9bcefd9e', '<sha256 value="0bcefd9e'),)),
    Case("tampered wrapper jar", [sys.executable, "scripts/wrapper_check.py"], "differs from the expected",
         flip="gradle/wrapper/gradle-wrapper.jar"),
    Case("unannotated plugin task property", gradle(":ocx-gradle-plugin:validatePlugins"), "missing an input or output annotation",
         adds=((f"{PLUGIN_DIR}/BadTask.java", """package sh.ocx.gradle;

import org.gradle.api.DefaultTask;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.TaskAction;

/** A task with an unannotated property. */
public abstract class BadTask extends DefaultTask {
    /**
     * The label.
     *
     * @return the label
     */
    public abstract Property<String> getLabel();

    /** Does nothing. */
    @TaskAction
    public void run() {}
}
"""),)),
    Case("tab character", gradle(":ocx-sdk:checkstyleMain"), "tab character",
         subs=((SDK, "    private GateProbe() {}", "\tprivate GateProbe() {}"),)),
    Case("missing javadoc", gradle(":ocx-sdk:checkstyleMain"), "Missing a Javadoc comment",
         subs=((SDK, "final class GateProbe", "public final class GateProbe"), (SDK, CTOR, name_method('"ocx-sdk"', javadoc=False)))),
    Case("spotless unused import", gradle(":spotlessCheck"), "had format violations",
         subs=((SDK, PKG, f"{PKG}\nimport java.util.List;\n"),)),
    Case("compileOnlyApi dependency", gradle("verifyNoRuntimeDependencies"), "compileOnlyApi:org.example:other:1.0",
         subs=(("ocx-sdk/build.gradle.kts", "dependencies {\n", 'dependencies {\n    compileOnlyApi("org.example:other:1.0")\n'),)),
    Case("dropped export", gradle(":ocx-sdk:test", "--tests", "sh.ocx.sdk.ModuleExportsTest"), "exportsEveryGeneratedPackage() FAILED",
         subs=(("ocx-sdk/src/main/java/module-info.java", "    exports sh.ocx.sdk.json;\n", ""),)),
    Case("hand-edited generated file", [sys.executable, "scripts/sdkgen_check.py", "check"], "differs: ocx-sdk/src/generated/java/sh/ocx/sdk/Generated.java",
         subs=((GENERATED, "package sh.ocx.sdk;\n", "package sh.ocx.sdk;\n\n// edited by hand\n"),)),
    Case("changed corpus byte", [sys.executable, "scripts/corpus_check.py"], "sha256 differs from PROVENANCE", flip=CORPUS_FILE),
    Case("hand getMessage", [sys.executable, "scripts/err_check.py"], "GateProbeHand.java",
         adds=((HAND_PROBE, hand_class("        return new Exception().getMessage();")),)),
    Case("hand ProcessBuilder", gradle(":ocx-sdk:test", "--tests", "sh.ocx.sdk.handshape.HandSourceScanTest"),
         "handSourcesUseOnlyAllowedCalls() FAILED",
         adds=((HAND_PROBE, hand_class('        return new ProcessBuilder("true");')),)),
    # The gate reads text, so the import needs a class that compiles: a stub in the package the import names.
    Case("hand org.apache import", gradle(":ocx-sdk:test", "--tests", "sh.ocx.sdk.handshape.HandSourceScanTest"),
         "handImportsStayInTheAllowlist() FAILED",
         adds=((HAND_PROBE, hand_class("        return new Foo();", "\nimport org.apache.Foo;\n")),
               ("ocx-sdk/src/main/java/org/apache/Foo.java", "package org.apache;\n\n/** A stub that lets the planted import compile. */\npublic final class Foo {}\n"))),
    Case("ignored knob in a provision source", gradle(":ocx-sdk:test", "--tests", "sh.ocx.sdk.provision.ProvisionParityTest"),
         "everyKnobHasAClassThatHolds() FAILED",
         adds=((HAND_PROBE, hand_class('        return "NO_COLOR";')),)),
    Case("dropped hand export", gradle(":ocx-sdk:test", "--tests", "sh.ocx.sdk.ModuleExportsTest"),
         "exportsEveryGeneratedAndHandPackage() FAILED",
         subs=((MODULE_INFO, "    exports sh.ocx.sdk.retry;\n", ""),)),
    Case("hand MD5 call", gradle(":ocx-sdk:spotbugsMain"), "SECMD5: This API MD5",
         adds=((HAND_PROBE, hand_class('        return java.security.MessageDigest.getInstance("MD5");')),)),
    Case("failOnModification off", gradle(":ocx-sdk:japicmpSelfTest"), "removed-method (binary only): the comparison should fail",
         subs=((API_COMPAT, "    failOnModification = true\n", "    failOnModification = false\n"),)),
    Case("changed fence character", [sys.executable, "scripts/doc_examples_jvm.py", "--verbatim"], "DOC-EX-07: fence start-library-kotlin differs",
         subs=((DOCS_PAGE, "```kotlin-run\n// doc: start-library-kotlin\n", "```kotlin-run\n// doc: start-library-kotlin\n//"),)),
    Case("orphan example key", [sys.executable, "scripts/doc_examples_jvm.py", "--keys"], "source declares key 'gate-probe-java' and no page cites it",
         adds=(("ocx-docs-examples/src/docs/java/GateProbe.java", "// doc: gate-probe-java\n// doc-begin\nclass GateProbe {}\n// doc-end\n"),)),
    Case("example key no test runs", [sys.executable, "scripts/doc_examples_jvm.py", "--tests"], "example key 'start-library-java' has no DocExample.run",
         subs=((DOCS_TEST, 'DocExample.run("start-library-java"', 'DocExample.run("renamed-java"'),)),
    Case("setup-inputs row of a knob removed", [sys.executable, "scripts/doc_facts.py", "knobs"],
         "DOC-KNOB-02: knob 'OCX_INSTALL_FORCE' is honoured and is missing from the download table",
         subs=((SETUP_PAGE, "| `OCX_INSTALL_FORCE` |", "| `OCX_INSTALL_FORC` |"),)),
    Case("plugin download property without a row", [sys.executable, "scripts/doc_facts.py", "knobs"],
         "DOC-KNOB-06: the Gradle property 'sh.ocx.download.gateProbe' is missing from the download table",
         subs=((DOWNLOAD_SETTINGS, 'FORCE = PREFIX + "force";', 'FORCE = PREFIX + "force";\n    private static final String GATE_PROBE = PREFIX + "gateProbe";'),)),
    Case("page names a download property the source lacks", [sys.executable, "scripts/doc_facts.py", "knobs"],
         "DOC-KNOB-06: 'sh.ocx.download.gateBogus' is in the download table, but DownloadSettings.java has no such property",
         subs=((SETUP_PAGE, "| `sh.ocx.download.channel` |", "| `sh.ocx.download.channel`, `sh.ocx.download.gateBogus` |"),)),
    Case("docs:sources removed from ci:docs", [sys.executable, "-m", "unittest", "scripts.tests.test_task_surface"], "docs:sources",
         subs=(("taskfile.yml", "      - task: docs:sources\n", ""),)),
    Case("page removed, sidebar entry kept", [sys.executable, "scripts/docs_inventory.py", "check"], "INV-01: page 'library/session' is missing",
         drops=("docs/library/session.mdx",)),
    Case("claim twice in the installed theme", [sys.executable, "scripts/docs_bridge.py", "check"], "the claim appears 2 times",
         adds=((NAV, f'{{"claims": [{CLAIM}, {CLAIM}]}}\n'),)),
    Case("cast with a home path", [sys.executable, "scripts/docs_record.py", "check"], "holds the home path",
         subs=(("site/public/casts/plugin-incremental.cast", '[3.700, "o", "$ gradle pretty', '[3.700, "o", "$ ls /home/gate/probe\\r\\n$ gradle pretty'),)),
    Case("docs:record in ci:docs", [sys.executable, "scripts/docs_record.py", "check"], "docs:record",
         subs=(("taskfile.yml", "      - task: docs:lighthouse\n", "      - task: docs:lighthouse\n      - task: docs:record\n"),)),
    # The API data is a committed generated tree: one changed byte makes the regenerated run differ from it (SDK-GEN-01).
    Case("hand-edited API data", [sys.executable, "scripts/api_data.py", "check"], "file(s) differ from the sources",
         subs=((API_DATA, '"kind": "CLASS"', '"kind": "CLASS "'),)),
    # `docs:build` starts with `pnpm gen`, which loads the data strictly. The scratch tree borrows the site install of the
    # real tree (`node`); the fragment fails the load before Astro runs.
    Case("script element in an API comment", ["sh", "-c", "cd site && ocx exec -g docs -- node scripts/gen-content.mjs"],
         "element <script> is not allowed",
         subs=((API_DATA, '"summary": "How often', '"summary": "<script>x()</script>How often'),), node=True),
    # The generator test runs on the node of the docs group and imports the site install. The marker is the name of the
    # assertion that fails, which a failed import never prints.
    Case("key line left in a built page", ["ocx", "exec", "-g", "docs", "--", "node", "--test", "site/scripts/gen-content.test.mjs"],
         "the key line and the doc-begin and doc-end markers leave the fences only",
         subs=((GEN_CONTENT, "const KEY_LINE = /^\\s*(?:\\/\\/|#) doc: ", "const KEY_LINE = /^\\s*(?:\\/\\/|#) gate: "),), node=True),
    # The plugin module allows `:ocx-sdk` and nothing else; a second project dependency must be named by the gate.
    Case("second plugin dependency", gradle(":ocx-gradle-plugin:verifyNoRuntimeDependencies"), "implementation:project :ocx-sdk-consumers",
         subs=(("ocx-gradle-plugin/build.gradle.kts", "dependencies {\n", 'dependencies {\n    implementation(project(":ocx-sdk-consumers"))\n'),)),
    # Gradle 8.14.9 runs on JDK 24 at most (`maxJdk` of its line); the deep linux row `8.14.9 21` becomes JDK 25.
    Case("matrix row above a JDK maximum", [sys.executable, "scripts/plugin_matrix.py", "check"], "above its highest JDK 24",
         subs=(("ocx-gradle-plugin/gradle-matrix.json", '"8.14.9 21",', '"8.14.9 25",'),)),
    Case("skewed tested-ocx", [sys.executable, "scripts/version_records.py"], "differs from gradle.properties",
         subs=(("gradle.properties", "ocx-sdk.tested-ocx=0.7.0", "ocx-sdk.tested-ocx=0.7.1"),)),
    # The generated contract says 0.8.0 while the record `ocx-sdk.minimum-ocx` says 0.7.0.
    Case("skewed minimum-ocx", [sys.executable, "scripts/version_records.py"], "Contract.MINIMUM_OCX: 0.8.0 differs",
         subs=(("ocx-sdk/src/generated/java/sh/ocx/sdk/Contract.java", 'MINIMUM_OCX = "0.7.0"', 'MINIMUM_OCX = "0.8.0"'),)),
    # The properties file says 0.0.1 while the release asks for 0.1.0.
    Case("version mismatch", [sys.executable, "scripts/version_gate.py", "validate", "--version", "0.1.0"],
         "gradle.properties: version=0.0.1 differs from the requested version 0.1.0",
         subs=(("gradle.properties", "version=0.1.0", "version=0.0.1"),)),
    # The plugin page pins 0.0.9 while gradle.properties says 0.1.0 (C-516). The check lists files through git, and a scratch tree has none.
    Case("stale version pin in a page", ["sh", "-c", f"git init -q && {sys.executable} scripts/structure_check.py"], "C-516 docs/start/plugin.mdx: pin 0.0.9 differs",
         subs=(("docs/start/plugin.mdx", "The version `0.1.0` is the version", "The version `0.0.9` is the version"),)),
    # The vendored contract names another generator than the record `ocx-sdk.sdkgen`.
    Case("drifted generator line", [sys.executable, "scripts/corpus_check.py"], "differs from ocx-sdk.sdkgen",
         subs=(("ocx-sdk/src/test/resources/contract/PROVENANCE", "generator: ghcr.io/ocx-sh/ocx/sdkgen:0.7.0", "generator: ghcr.io/ocx-sh/ocx/sdkgen:0.6.9"),)),
    # One Gradle run through release_build.py; only the project scope of the POM check prints `project: missing url`.
    Case("POM without project url", [sys.executable, "scripts/release_build.py", "check"], "project: missing url",
         subs=(("build-logic/src/main/kotlin/ocx.publishing.gradle.kts", "url.set(projectUrl)", "// the project url is left out"),)),
]


if __name__ == "__main__":
    sys.exit(run_wiring(CASES) | run(CASES, base=((SDK, PROBE),)))
