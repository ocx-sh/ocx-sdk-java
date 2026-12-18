#!/usr/bin/env python3
"""Run the docs-quality example binding (DOC-EX-01, DOC-EX-02, DOC-EX-06, DOC-EX-07) over JVM sources (C-406).

Without a mode this wraps the installed `doc_examples.py` the way `../ocx-sdk-rust/scripts/doc_examples_rs.py` does: the
rows `.java`, `.kt`, `.kts` and `.groovy` join its RUNNERS table, so `// doc: <key>` in the first ten lines of an example
file counts. It is a wrapper because `grim install` overwrites an edit to the installed script. Compiling and running the
examples is `task test:docs`, so `--harness` is refused.

Modes, each over the pages named on the command line (scoped: page to source only) or over all of `docs/` (both ways):

  --keys      DOC-EX-01 and DOC-EX-02: the keys the fences cite and the keys the example files and the plugin snippet
              index declare are one set. A plugin key is `<index key>.<language>`.
  --verbatim  DOC-EX-07: a run fence, or a `-no-run` fence bound by its marker reason, equals its source (the lines between `// doc-begin` and `// doc-end` of an example
              file, or the whole snippet file), trailing whitespace and a final newline aside. The source loses the leading
              whitespace all its non-blank lines share, and a fence that still shares some is a finding: a fence starts at column 0.
  --tests     every example key is a `DocExample.run("<key>"` literal under the example tests, and every index key is
              spliced by a fixture or read by a functional test.
  --tags      DOC-EX-05: the tag of every fence is in `allowed_languages` of config/markdownlint/docs.jsonc.

Prints `path:line: RULE: message`. Exit 0 clean, 1 findings, 2 usage or missing input.
"""
from __future__ import annotations

import argparse
import importlib.util
import json
import os
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CHECKS = ROOT / ".claude/skills/docs-quality-reference/checks/doc_examples.py"
SOURCE_SUFFIXES = (".java", ".kt", ".kts", ".groovy")
FENCE = re.compile(r"^(\s*)(`{3,}|~{3,})[ \t]*(.*)$")
# An .mdx page cannot hold an HTML comment, so the marker also has the form `{/* doc-norun: reason */}`.
NORUN_REASON = re.compile(r"(?:<!--|\{/\*)\s*doc-norun\s*:\s*(.*?)\s*(?:-->|\*/\})")
NORUN_END = re.compile(r"(?:<!--|\{/\*)\s*/doc-norun\s*(?:-->|\*/\})")
NORUN_KEY = re.compile(r"^([\w-]+\.\w+):")
MARKER = re.compile(r"^\s*//\s*@snippet\s+([\w-]+)\s*$")


def load_base():
    spec = importlib.util.spec_from_file_location("doc_examples", CHECKS)
    if spec is None or spec.loader is None:
        raise SystemExit(f"cannot load {CHECKS}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    for suffix in SOURCE_SUFFIXES:
        # The row is never run as a command; it only admits the suffix to the key scan.
        module.RUNNERS[suffix] = ["gradle", ":ocx-docs-examples:docsTest"]
    return module


@dataclass
class Fence:
    page: Path
    line: int
    info: str
    body: list[str]
    reason: str = ""
    key: str = ""
    key_at: int = -1

    @property
    def tag(self) -> str:
        tokens = re.sub(r"""\w+=(?:"[^"]*"|'[^']*'|\S+)|\[[^\]]*\]|\{[^}]*\}""", " ", self.info).split()
        return tokens[0] if tokens else ""

    @property
    def tier(self) -> str:
        return self.tag.split("-", 1)[1] if "-" in self.tag else ""

    @property
    def runs(self) -> bool:
        return self.tier in ("run", "runnable", "tested")


def fences(page: Path, binding) -> list[Fence]:
    lines = page.read_text(encoding="utf-8").splitlines()
    found, i, reason = [], 0, ""
    while i < len(lines):
        opened = NORUN_REASON.search(lines[i])
        if opened:
            reason = opened.group(1)
        if NORUN_END.search(lines[i]):
            reason = ""
        m = FENCE.match(lines[i])
        if not m:
            i += 1
            continue
        start, marker, body = i + 1, m.group(2), []
        i += 1
        while i < len(lines):
            close = FENCE.match(lines[i])
            if close and close.group(2)[0] == marker[0] and len(close.group(2)) >= len(marker) and not close.group(3).strip():
                break
            body.append(lines[i])
            i += 1
        i += 1
        fence = Fence(page, start, m.group(3).strip(), body, reason)
        for n, b in enumerate(body[:3]):
            if hit := binding.match(b):
                fence.key, fence.key_at = hit.group(1), n
                break
        found.append(fence)
    return found


@dataclass
class Sources:
    """Where each key lives: example files by key, snippet files by `<key>.<language>`."""

    examples: dict[str, Path] = field(default_factory=dict)
    snippets: dict[str, Path] = field(default_factory=dict)
    index: Path | None = None
    problems: list[str] = field(default_factory=list)


def read_sources(ex: Path, ft: Path, base) -> Sources:
    out = Sources()
    if (ex / "src" / "docs").is_dir():
        out.examples = base.test_keys(ex / "src" / "docs")
    index = ft / "snippets" / "index.json"
    if index.is_file():
        out.index = index
        for entry in json.loads(index.read_text(encoding="utf-8")).get("snippets", []):
            file = ft / "snippets" / entry["file"]
            out.snippets[f"{entry['key']}.{entry['language']}"] = file
            if not file.is_file():
                out.problems.append(f"{index}:1: DOC-EX-02: index entry {entry['key']}.{entry['language']} names the missing file {entry['file']}")
    return out


def region(path: Path) -> list[str]:
    """The lines of an example file between `// doc-begin` and `// doc-end`, or the whole snippet file."""
    lines = path.read_text(encoding="utf-8").splitlines()
    if path.suffix in SOURCE_SUFFIXES and any(re.match(r"^\s*//\s*doc-begin\s*$", x) for x in lines):
        begin = next(n for n, x in enumerate(lines) if re.match(r"^\s*//\s*doc-begin\s*$", x))
        end = next((n for n, x in enumerate(lines) if n > begin and re.match(r"^\s*//\s*doc-end\s*$", x)), len(lines))
        return lines[begin + 1 : end]
    return lines


def norm(lines: list[str]) -> list[str]:
    out = [x.rstrip() for x in lines]
    while out and not out[-1]:
        out.pop()
    return out


def common_indent(lines: list[str]) -> str:
    """The leading whitespace every non-blank line starts with; a tab against spaces shares none."""
    return os.path.commonprefix([x[: len(x) - len(x.lstrip())] for x in lines if x.strip()])


def dedent(lines: list[str]) -> list[str]:
    cut = len(common_indent(lines))
    return [x[cut:] if x.strip() else x for x in lines]


def cited(fs: list[Fence]) -> list[tuple[str, Fence]]:
    """(key, fence) for the run fences and for the `-no-run` fences whose marker reason names a plugin key."""
    out = []
    for f in fs:
        if f.key and f.runs:
            out.append((f.key, f))
        elif f.tier == "no-run" and (m := NORUN_KEY.match(f.reason)):
            out.append((m.group(1), f))
    return out


def rel(root: Path, path: Path) -> str:
    return path.relative_to(root).as_posix() if path.is_relative_to(root) else str(path)


def mode_keys(pages, all_fences, src, base, root, scoped) -> list[str]:
    out = list(src.problems)
    for page in pages:
        text = page.read_text(encoding="utf-8")
        for line, rule, message in base.scan_page(text)[0]:
            out.append(f"{rel(root, page)}:{line}: {rule}: {message}")
    declared = set(src.examples) | set(src.snippets)
    seen: dict[str, Fence] = {}
    for key, f in cited(all_fences):
        if key not in declared:
            out.append(f"{rel(root, f.page)}:{f.line}: DOC-EX-02: page cites key '{key}' and no example file or snippet index declares it")
        elif key in src.snippets and key in seen and not scoped:
            out.append(f"{rel(root, f.page)}:{f.line}: DOC-EX-02: key '{key}' is cited twice, first at {rel(root, seen[key].page)}:{seen[key].line}")
        seen.setdefault(key, f)
    if not scoped:
        for key in sorted(declared - seen.keys()):
            path = src.examples.get(key) or src.snippets[key]
            out.append(f"{rel(root, path)}:1: DOC-EX-02: source declares key '{key}' and no page cites it")
    return out


def mode_verbatim(all_fences, src, root) -> list[str]:
    out = []
    for key, f in cited(all_fences):  # a `-no-run` fence bound by its marker reason counts too
        path = src.examples.get(key) or src.snippets.get(key)
        if path is None or not path.is_file():
            continue  # --keys names a key with no source
        shown = norm([b for n, b in enumerate(f.body) if n != f.key_at])
        if indent := common_indent(shown):
            out.append(f"{rel(root, f.page)}:{f.line}: DOC-EX-07: fence {key} carries a common leading indent of {len(indent)}; start the fence at column 0")
            continue
        wanted = dedent(norm(region(path)))
        if shown == wanted:
            continue
        n = next((i for i in range(max(len(shown), len(wanted))) if (shown[i] if i < len(shown) else None) != (wanted[i] if i < len(wanted) else None)), 0)
        got = shown[n] if n < len(shown) else "<end of fence>"
        want = wanted[n] if n < len(wanted) else "<end of source>"
        out.append(f"{rel(root, f.page)}:{f.line}: DOC-EX-07: fence {key} differs from {rel(root, path)} at line {n + 1}: page '{got}' source '{want}'")
    return out


def mode_tests(all_fences, src, ex, ft, root, scoped) -> list[str]:
    tests = "\n".join(p.read_text(encoding="utf-8", errors="replace") for p in sorted((ex / "src" / "test" / "java" / "docs").rglob("*.java"))) if (ex / "src" / "test" / "java" / "docs").is_dir() else ""
    markers = set()
    for p in sorted((ft / "fixtures").rglob("*")) if (ft / "fixtures").is_dir() else []:
        if p.is_file():
            markers |= {m.group(1) for line in p.read_text(encoding="utf-8", errors="replace").splitlines() if (m := MARKER.match(line))}
    # SnippetKeysTest lists every key to check the index itself; it runs no snippet, so its literals are no use of a key.
    reads = "\n".join(t for p in sorted((ft / "java").rglob("*.java")) if p.name != "SnippetKeysTest.java" and (t := p.read_text(encoding="utf-8", errors="replace")) and ("SnippetLibrary" in t or "FixtureProject" in t)) if (ft / "java").is_dir() else ""
    keys = {k for k, _ in cited(all_fences)} if scoped else set(src.examples) | set(src.snippets)
    # A key whose every citing fence is `-no-run` is the recorded exception (DOC-EX-06): no fixture or test runs it yet.
    norun_only = {k for k, _ in cited(all_fences)} - {k for k, f in cited(all_fences) if f.runs}
    out = []
    for key in sorted(keys):
        if key in src.examples:
            if f'DocExample.run("{key}"' not in tests:
                out.append(f"{rel(root, src.examples[key])}:1: DOC-EX-02: example key '{key}' has no DocExample.run(\"{key}\" literal under {rel(root, ex / 'src/test/java/docs')}")
        elif key in src.snippets and key not in norun_only:
            name = key.split(".")[0]
            spliced = any(m == name or m.startswith(name + "-") for m in markers)
            if not spliced and f'"{name}"' not in reads:
                out.append(f"{rel(root, src.index or src.snippets[key])}:1: DOC-EX-02: index key '{name}' is spliced by no fixture and read by no functional test; record a finding for T5, or mark the fence '{key}' -no-run with the reason '{key}: ...' (DOC-EX-06) and never tag it run")
    return out


def jsonc_tags(path: Path) -> set[str]:
    text = "\n".join(re.sub(r"^\s*//.*$", "", line) for line in path.read_text(encoding="utf-8").splitlines())
    return set(json.loads(re.sub(r",(\s*[}\]])", r"\1", text))["MD040"]["allowed_languages"])


def mode_tags(all_fences, allowed, root) -> list[str]:
    out = []
    for f in all_fences:
        if not f.tag:
            out.append(f"{rel(root, f.page)}:{f.line}: DOC-EX-05: fence carries no language tag")
        elif f.tag not in allowed:
            out.append(f"{rel(root, f.page)}:{f.line}: DOC-EX-05: fence tag '{f.tag}' is not in allowed_languages of the markdownlint config")
    return out


def main(argv: list[str]) -> int:
    if any(a == "--harness" or a.startswith("--harness=") for a in argv):
        print("--harness is not supported for JVM files: run `task test:docs`", file=sys.stderr)
        return 2
    base = load_base()
    modes = ("--keys", "--verbatim", "--tests", "--tags")
    if not any(m in argv for m in modes):
        return base.main(argv)
    ap = argparse.ArgumentParser(prog="doc_examples_jvm.py")
    for m in modes:
        ap.add_argument(m, action="store_true")
    ap.add_argument("--root", type=Path, default=ROOT)
    ap.add_argument("pages", nargs="*", type=Path)
    try:
        a = ap.parse_args(argv)
    except SystemExit as e:
        return 2 if e.code else 0
    root = a.root.resolve()
    docs, ex = root / "docs", root / "ocx-docs-examples"
    ft = root / "ocx-gradle-plugin" / "src" / "functionalTest"
    config = root / "config" / "markdownlint" / "docs.jsonc"
    scoped = bool(a.pages)
    pages = [p if p.is_absolute() else (root / p if (root / p).exists() else Path.cwd() / p) for p in a.pages] if scoped else sorted(p for p in docs.rglob("*") if p.suffix in (".md", ".mdx"))
    for p in [p for p in pages if not p.is_file()] + ([docs] if not docs.is_dir() else []):
        print(f"missing input: {p}", file=sys.stderr)
        return 2
    if not pages:
        print(f"missing input: no pages under {docs}", file=sys.stderr)
        return 2
    all_fences = [f for p in pages for f in fences(p, base.BINDING_RE)]
    if a.tags and not config.is_file():
        print(f"missing input: {config}", file=sys.stderr)
        return 2
    src = read_sources(ex, ft, base)
    findings: list[str] = []
    if a.keys:
        findings += mode_keys(pages, all_fences, src, base, root, scoped)
    if a.verbatim:
        findings += mode_verbatim(all_fences, src, root)
    if a.tests:
        findings += mode_tests(all_fences, src, ex, ft, root, scoped)
    if a.tags:
        findings += mode_tags(all_fences, jsonc_tags(config), root)
    for line in findings:
        print(line)
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
