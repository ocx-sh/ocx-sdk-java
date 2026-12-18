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
SDK = "ocx-sdk/src/main/java/sh/ocx/sdk/Placeholder.java"
PLUGIN_DIR = "ocx-gradle-plugin/src/main/java/sh/ocx/gradle"
RETURN = '        return "ocx-sdk";'


@dataclass(frozen=True)
class Case:
    name: str
    cmd: list[str]
    marker: str
    subs: tuple[tuple[str, str, str], ...] = ()  # (path, old, new) text substitutions
    adds: tuple[tuple[str, str], ...] = ()  # (path, content) added files
    flip: str = ""  # path of a file whose last byte is changed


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
    if case.flip:
        data = bytearray((tree / case.flip).read_bytes())
        data[-1] ^= 0xFF
        (tree / case.flip).write_bytes(bytes(data))


def run_case(case: Case, root: Path, files: list[str], scratch: Path, env: dict[str, str]) -> str:
    """The empty string when the case is caught, otherwise the reason it is not."""
    tree = scratch / "tree"
    shutil.rmtree(tree, ignore_errors=True)
    for path in files:
        (tree / path).parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(root / path, tree / path)
    try:
        plant(case, tree)
    except PlantError as err:
        return f"plant did not apply: {err}"
    proc = subprocess.run(case.cmd, cwd=tree, env=env, capture_output=True, text=True)
    if proc.returncode == 0:
        return "the command exited 0"
    if case.marker not in proc.stdout + proc.stderr:
        return f"the command exited {proc.returncode} without {case.marker!r} in its output"
    return ""


def run(cases: list[Case], root: Path = ROOT, warmup: list[str] | None = None) -> int:
    files = tracked(root)
    failed = 0
    with tempfile.TemporaryDirectory(prefix="gate-proof-") as tmp:
        env = {**os.environ, "GRADLE_USER_HOME": str(Path(tmp) / "gradle-home")}
        if warmup:
            # A cold home fails the first resolve on two guava-parent poms that the committed verification metadata
            # lacks (a defect of gradle/verification-metadata.xml); one untouched run fills the home. Its result is
            # not read: each case below reads its own.
            for path in files:
                (Path(tmp) / "warmup" / path).parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(root / path, Path(tmp) / "warmup" / path)
            subprocess.run(warmup, cwd=Path(tmp) / "warmup", env=env, capture_output=True)
        for case in cases:
            reason = run_case(case, root, files, Path(tmp), env)
            print(f"caught  {case.name}" if not reason else f"MISSED  {case.name}: caught nothing it expected ({reason})", flush=True)
            failed += bool(reason)
    print(f"gate_proof: {len(cases) - failed} of {len(cases)} cases caught")
    return 1 if failed else 0


def gradle(*args: str) -> list[str]:
    # Each tree is new, so the configuration cache never hits; storing it resolves Spotless's formatter against
    # a cold shared home, where the committed verification metadata lacks two guava-parent poms.
    return [sys.executable, "scripts/gradle_run.py", "--legs", "25", "--no-configuration-cache", *args]


CASES = [
    Case("unused import", gradle(":ocx-sdk:checkstyleMain"), "Unused import",
         subs=((SDK, "package sh.ocx.sdk;\n", "package sh.ocx.sdk;\n\nimport java.util.List;\n"),)),
    Case("checkstyle violation", gradle(":ocx-sdk:checkstyleMain"), "AvoidStarImport",
         subs=((SDK, "package sh.ocx.sdk;\n", "package sh.ocx.sdk;\n\nimport java.util.*;\n"),)),
    Case("null return", gradle("compileJava"), "NullAway", subs=((SDK, RETURN, "        return null;"),)),
    Case("StringCaseLocaleUsage", gradle("compileJava"), "StringCaseLocaleUsage",
         subs=((SDK, RETURN, '        return "OCX-SDK".toLowerCase();'),)),
    Case("removal-lint call", gradle("compileJava"), "removal",
         subs=((SDK, RETURN, '        return new Integer(1).toString();'),)),
    Case("runtime dependency", gradle("verifyNoRuntimeDependencies"), "A runtime dependency is forbidden",
         subs=(("ocx-sdk/build.gradle.kts", "dependencies {\n", 'dependencies {\n    implementation(project(":ocx-gradle-plugin"))\n'),)),
    Case("uncovered branch", gradle("test", "jacocoTestCoverageVerification"), "Rule violated",
         subs=((SDK, "    private Placeholder() {}\n",
                "    private Placeholder() {}\n\n    /**\n     * Picks a number.\n     *\n     * @param flag the switch\n"
                "     * @return one or two\n     */\n    static int pick(boolean flag) {\n        if (flag) {\n"
                "            return 1;\n        }\n        return 2;\n    }\n"),)),
    Case("edited lock line", gradle("compileJava"), "not part of the dependency lock state",
         subs=(("ocx-sdk/gradle.lockfile", "com.github.kevinstern:software-and-algorithms:1.0=annotationProcessor,testAnnotationProcessor\n", ""),)),
    Case("edited checksum", gradle("compileJava"), "Dependency verification failed",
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
    Case("skewed tested-ocx", [sys.executable, "scripts/version_records.py"], "differs from gradle.properties",
         subs=(("gradle.properties", "ocx-sdk.tested-ocx=0.7.0", "ocx-sdk.tested-ocx=0.7.1"),)),
]


if __name__ == "__main__":
    sys.exit(run(CASES, warmup=gradle("compileJava")))
