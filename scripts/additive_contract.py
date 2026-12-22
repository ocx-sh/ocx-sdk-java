#!/usr/bin/env python3
"""Prove that an additive contract change regenerates to a non-breaking release and a breaking one is caught.

Each case mutates a temp copy of the vendored contract documents (`ocx-sdk/src/test/resources/contract`), regenerates
the Java layer from it (`--contract`, through `sdkgen_check.generate`, so SDKGEN_SOURCE or the record applies as it does
there), builds the jar with `-Pocx.generated.dir=<tree>`, compares it with the jar of the committed tree through
`:ocx-sdk:proofCompare` (japicmp) and compiles the caller corpus against it (`:ocx-sdk-consumers:compileCallers`).
  additive  one case per row of design section 10: japicmp reports no incompatible change and the callers compile
  negative  a new required argument, an output mode added to a report command (H1), a required argument widened to
            optional (H2): japicmp or the caller compile must flag it, and the line names which
A negative control that nothing flags is a failure, and so is an additive case that something flags. A step counts as
flagging only when its output names an API break (the japicmp report lines or a compiler error): any other non-zero
exit is a failure of the proof itself. A case whose mutation leaves the regenerated tree equal to the committed one is
a failure too: the generator ignored it. Exit 0 only when every case holds.
"""
from __future__ import annotations

import argparse
import copy
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
from collections.abc import Callable
from dataclasses import dataclass
from typing import NamedTuple
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import sdkgen_check  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]
BASE = ROOT / "ocx-sdk" / "src" / "test" / "resources" / "contract"
LIBS = ROOT / "ocx-sdk" / "build" / "libs"
DOCS = ("cli.json", "errors.json", "reports.json")
# The report the build prints for a failed japicmp comparison, javac's `error:`, kotlinc's `e: ` and Groovy's static check.
BREAK = re.compile(r"API changes \(report:|\berror: |^e: |startup failed:", re.MULTILINE)

Docs = dict[str, dict]


class Done(NamedTuple):
    code: int
    output: str = ""


Run = Callable[[list[str]], Done]
Generate = Callable[[Path, Path], None]


class ProofError(Exception):
    pass


# ---- mutations -------------------------------------------------------------------------------------------------------


def _walk(node: dict):
    yield node
    for child in node["commands"]:
        yield from _walk(child)


def _command(cli: dict, path: list[str]) -> dict:
    return next(c for c in _walk(cli["root"]) if c["path"] == path)


def _arg(cli: dict, path: list[str], arg_id: str) -> dict:
    return next(a for a in _command(cli, path)["args"] if a["id"] == arg_id)


def _extensible(errors: dict, name: str) -> list:
    return errors["$defs"][name]["x-ocx-enum"]


def _optional_field(docs: Docs) -> None:
    docs["reports.json"]["$defs"]["Clean"]["properties"]["note"] = {"type": "string", "description": "Free text the clean attached."}


def _field_made_required(docs: Docs) -> None:
    docs["reports.json"]["$defs"]["About"]["required"].append("channel")


def _new_values(docs: Docs) -> None:
    errors = docs["errors.json"]
    _extensible(errors, "ExitCode").append(
        {"value": 200, "name": "ProofCode", "description": "A code the proof adds", "category": "internal"}
    )
    _extensible(errors, "ErrorDetail").append({"value": "proof_slug", "description": "A slug the proof adds", "exit_code": 1})
    _extensible(errors, "ErrorCategory").append({"value": "proof_category", "name": "ProofCategory", "description": "A category the proof adds"})
    docs["reports.json"]["$defs"]["WriteStatus"]["x-ocx-enum"].append({"value": "proof_state", "description": "A value the proof adds"})


def _union_variant(docs: Docs) -> None:
    arms = docs["reports.json"]["$defs"]["EntrySource"]["oneOf"]
    unknown = arms[-1]
    unknown["properties"]["type"]["not"]["enum"].append("proof")
    arms.insert(
        len(arms) - 1,
        {
            "type": "object",
            "properties": {"type": {"type": "string", "const": "proof", "description": "Names the variant of this object."}},
            "required": ["type"],
            "description": "Contributed by the proof.",
        },
    )


def _new_command(docs: Docs) -> None:
    tidy = copy.deepcopy(_command(docs["cli.json"], ["clean"]))
    tidy.update(path=["tidy"], summary="Tidy what a clean would remove")
    docs["cli.json"]["root"]["commands"].append(tidy)


def _optional_argument(docs: Docs) -> None:
    flag = copy.deepcopy(_arg(docs["cli.json"], ["clean"], "force"))
    flag.update(id="quiet", long="quiet", help="Print nothing but the report")
    _command(docs["cli.json"], ["clean"])["args"].append(flag)
    option = copy.deepcopy(_arg(docs["cli.json"], ["env"], "groups"))
    option.update(id="proof_scope", long="proof-scope", short=None, help="A global option the proof adds", **{"global": True})
    del option["short"]
    docs["cli.json"]["root"]["args"].append(option)


def _choice_value(docs: Docs) -> None:
    # Every `--shell` shares one value set, and the generator refuses a contract where two of them differ.
    for command in _walk(docs["cli.json"]["root"]):
        for arg in command["args"]:
            if arg["id"] == "shell" and "choices" in arg["value"]:
                arg["value"]["choices"].append({"value": "proof", "hidden": False})


def _env_name(docs: Docs) -> None:
    name = copy.deepcopy(next(e for e in docs["cli.json"]["env"] if e["visibility"] == "public"))
    name.update(name="OCX_PROOF_NAME", summary="A name the proof adds")
    docs["cli.json"]["env"].append(name)


def _report_root(docs: Docs) -> None:
    reports = docs["reports.json"]
    reports["reports"]["ProofReport"] = {"$ref": "#/$defs/ProofReportRoot"}
    reports["$defs"]["ProofReport"] = {
        "type": "object",
        "properties": {"label": {"type": "string", "description": "A label."}},
        "required": ["label"],
        "description": "A report the proof adds.",
    }
    reports["$defs"]["ProofReportRoot"] = {
        "type": "object",
        "properties": {
            "schema_version": {"description": "The version of this root's shape; a breaking change increments it.", "type": "integer", "const": 1},
            "items": {"type": "array", "items": {"$ref": "#/$defs/ProofReport"}, "description": "One entry."},
        },
        "required": ["schema_version", "items"],
        "description": "A root the proof adds.",
    }


def _versions_moved(docs: Docs) -> None:
    docs["cli.json"]["schema_version"] += 1
    _command(docs["cli.json"], ["clean"])["version"] += 1
    docs["errors.json"]["properties"]["schema_version"]["const"] += 1
    docs["reports.json"]["$defs"]["CleanRoot"]["properties"]["schema_version"]["const"] += 1


def _required_argument(docs: Docs) -> None:
    positional = copy.deepcopy(_arg(docs["cli.json"], ["remove"], "identifiers"))
    positional.update(id="target", position=1, repeatable=False, value_name="TARGET", help="What to clean")
    positional["num_args"] = {"min": 1, "max": 1}
    _command(docs["cli.json"], ["clean"])["args"].append(positional)


def _output_mode(docs: Docs) -> None:
    _command(docs["cli.json"], ["clean"])["output"].append({"type": "shell_stream"})


def _widened_argument(docs: Docs) -> None:
    arg = _arg(docs["cli.json"], ["import"], "input")
    arg["required"] = False
    arg["num_args"] = {"min": 0, "max": 1}


@dataclass(frozen=True)
class Case:
    name: str
    kind: str  # "additive" or "negative"
    edit: Callable[[Docs], None]


CASES = (
    Case("optional-field", "additive", _optional_field),
    Case("field-made-required", "additive", _field_made_required),
    Case("new-values", "additive", _new_values),
    Case("union-variant", "additive", _union_variant),
    Case("new-command", "additive", _new_command),
    Case("optional-argument", "additive", _optional_argument),
    Case("choice-value", "additive", _choice_value),
    Case("env-name", "additive", _env_name),
    Case("report-root", "additive", _report_root),
    Case("versions-moved", "additive", _versions_moved),
    Case("required-argument", "negative", _required_argument),
    Case("output-mode-h1", "negative", _output_mode),
    Case("widened-argument-h2", "negative", _widened_argument),
)


def mutate(case: Case, base: Path, dest: Path) -> None:
    """Copy `base` to `dest` with the edit of `case` applied; `base` stays as it is."""
    shutil.copytree(base, dest)
    docs = {name: json.loads((dest / name).read_text(encoding="utf-8")) for name in DOCS}
    case.edit(docs)
    for name, document in docs.items():
        (dest / name).write_text(json.dumps(document, indent=2) + "\n", encoding="utf-8")


# ---- verdict ---------------------------------------------------------------------------------------------------------


def verdict(case: Case, japicmp_ok: bool, callers_ok: bool) -> tuple[bool, str]:
    """Whether the case holds, and the line that says so."""
    flagged = [name for name, ok in (("japicmp", japicmp_ok), ("callers", callers_ok)) if not ok]
    if case.kind == "additive":
        if flagged:
            return False, f"FAIL  additive  {case.name}: flagged by {' and '.join(flagged)}"
        return True, f"ok    additive  {case.name}: japicmp clean, callers compile"
    if not flagged:
        return False, f"FAIL  negative  {case.name}: negative control passed (japicmp clean, callers compile)"
    return True, f"ok    negative  {case.name}: flagged by {' and '.join(flagged)}"


# ---- running ---------------------------------------------------------------------------------------------------------


def gradle(*args: str) -> list[str]:
    return [sys.executable, str(ROOT / "scripts" / "gradle_run.py"), "--legs", "25", *args]


def built_jar(libs: Path) -> Path:
    jars = [j for j in libs.glob("*.jar") if not j.stem.endswith(("-sources", "-javadoc"))]
    if len(jars) != 1:
        raise ProofError(f"expected one SDK jar in {libs}, found {len(jars)}")
    return jars[0]


def build_jar(run: Run, libs: Path, out: Path, *properties: str) -> Path:
    """Build `:ocx-sdk:jar` and copy the jar to `out`."""
    for stale in libs.glob("*.jar"):
        stale.unlink()
    if run(gradle(":ocx-sdk:jar", *properties)).code:
        raise ProofError(f"the jar build failed ({' '.join(properties) or 'committed tree'})")
    out.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(built_jar(libs), out)
    return out


def flagged(done: Done, step: str) -> bool:
    """True when `step` failed with an API break in its output, False when it passed; any other failure is an error."""
    if done.code == 0:
        return False
    if not BREAK.search(done.output):
        raise ProofError(f"{step} exited {done.code} without naming an API break")
    return True


def compare(run: Run, old: Path, new: Path) -> bool:
    """True when japicmp reports no incompatible change."""
    done = run(gradle(":ocx-sdk:proofCompare", f"-Pocx.proof.old={old}", f"-Pocx.proof.new={new}"))
    return not flagged(done, "proofCompare")


def compile_callers(run: Run, jar: Path) -> bool:
    """True when every caller source set compiles against `jar`."""
    return not flagged(run(gradle(":ocx-sdk-consumers:compileCallers", f"-Pocx.sdk.jar={jar}")), "compileCallers")


def run_case(
    case: Case,
    work: Path,
    base_jar: Path,
    run: Run,
    generate: Generate,
    libs: Path,
    base: Path = BASE,
    committed: Path = sdkgen_check.OUT,
) -> tuple[bool, str]:
    contract, tree = work / case.name / "contract", work / case.name / "generated"
    mutate(case, base, contract)
    generate(contract, tree)
    if not sdkgen_check.diff_trees(tree, committed):
        raise ProofError("the mutation changed nothing in the generated tree: the generator ignored it")
    jar = build_jar(run, libs, work / case.name / "ocx-sdk.jar", f"-Pocx.generated.dir={tree}")
    return verdict(case, compare(run, base_jar, jar), compile_callers(run, jar))


def prove(
    cases, work: Path, run: Run, generate: Generate, libs: Path = LIBS, base: Path = BASE, out=sys.stdout, committed: Path = sdkgen_check.OUT
) -> bool:
    """Run every case; True when each holds. A case that cannot run counts as failed, and the rest still run."""
    base_jar = build_jar(run, libs, work / "base.jar")
    if not compile_callers(run, base_jar):
        raise ProofError("the caller corpus does not compile against the committed tree: fix that before the proof means anything")
    good = True
    for case in cases:
        try:
            ok, line = run_case(case, work, base_jar, run, generate, libs, base, committed)
        except (ProofError, sdkgen_check.CheckError) as error:
            ok, line = False, f"FAIL  {case.kind:8}  {case.name}: {error}"
        print(line, file=out, flush=True)
        good &= ok
    return good


def run_process(cmd: list[str]) -> Done:
    """Run `cmd`, echo its output as it comes and keep it for the verdict."""
    lines: list[str] = []
    with subprocess.Popen(cmd, cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace") as child:
        for line in child.stdout:
            sys.stdout.write(line)
            lines.append(line)
    return Done(child.returncode, "".join(lines))


def main(argv: list[str], run: Run = run_process, env=os.environ) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--only", action="append", default=[], metavar="CASE", help="run only this case; repeatable")
    names = {case.name for case in CASES}
    options = parser.parse_args(argv)
    if unknown := sorted(set(options.only) - names):
        print(f"additive-proof: unknown case {', '.join(unknown)}; the cases are {', '.join(sorted(names))}", file=sys.stderr)
        return 2
    cases = [case for case in CASES if not options.only or case.name in options.only]
    started = time.monotonic()
    try:
        record, lock_text = sdkgen_check.read_inputs()

        def generate(contract: Path, tree: Path) -> None:
            sdkgen_check.generate(record, tree, env, lambda cmd: sdkgen_check.run([*cmd, "--contract", str(contract)]), lock_text)

        with tempfile.TemporaryDirectory() as tmp:
            good = prove(cases, Path(tmp), run, generate)
    except (ProofError, sdkgen_check.CheckError) as error:
        print(f"additive-proof: {error}", file=sys.stderr)
        return 1
    seconds = time.monotonic() - started
    print(f"additive-proof: {len(cases)} cases in {seconds:.0f}s: {'all hold' if good else 'FAILED'}")
    return 0 if good else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
