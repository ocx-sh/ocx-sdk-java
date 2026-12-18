#!/usr/bin/env python3
"""Facts and names of the reference pages (C-412).

Usage: python3 scripts/doc_facts.py facts [--root DIR] [--require] [PAGE ...]
       python3 scripts/doc_facts.py names [--root DIR] PAGE_OR_DIR ...

`facts` compares the statements of the reference pages with their records. A statement is an inline code span that
directly follows the marker `<!-- fact: <name> -->`, for example `<!-- fact: tested-ocx -->` then the span `0.7.0`. The
names and their records are:

  tested-ocx     `ocx-sdk.tested-ocx` of gradle.properties
  java-floor     the `options.release` line of build-logic/.../ocx.java-conventions.gradle.kts
  gradle-floor   `floor` of ocx-gradle-plugin/gradle-matrix.json
  gradle-lines   the `version` of every line of that file, comma separated, in file order
  coordinates    `group` of gradle.properties and the name of the SDK project: `sh.ocx:ocx-sdk`
  plugin-id      the plugin `id` of ocx-gradle-plugin/build.gradle.kts

Without PAGE it reads docs/reference/*.md. `--require` also fails when a fact is stated on no page.

`names` takes pages or directories and fails on a backticked qualified name (`sh.ocx.sdk.Ocx`, `sh.ocx.binary`), constant
(`OCX_BINARY_PIN`) or plugin task name (`ocxLock`) that no source, property file or task registration of the repository
holds.

Prints `path:line: RULE: message`. Exit 0 clean, 1 findings, 2 usage or missing input.
"""
from __future__ import annotations

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
FACT = re.compile(r"<!--\s*fact:\s*([\w-]+)\s*-->\s*`([^`]*)`")
SPAN = re.compile(r"(?<!`)`([^`\n]+)`(?!`)")
NAME = [
    re.compile(r"^sh\.ocx(?:\.[A-Za-z][\w-]*)+$"),
    re.compile(r"^[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+$"),
    re.compile(r"^ocx[A-Z]\w*$"),
]
SKIP_DIRS = {".git", "node_modules", "build", ".gradle", ".kotlin", "docs", ".agents", "site", "target", ".claude", ".opencode", "__pycache__", "tests"}
SUFFIXES = {".java", ".kt", ".kts", ".groovy", ".gradle", ".properties", ".toml", ".py", ".yml", ".yaml", ".json", ".mjs"}


def records(root: Path) -> dict[str, str]:
    """Fact name -> the value its record holds. A record that cannot be read is an error, never a skipped fact."""
    props = (root / "gradle.properties").read_text(encoding="utf-8")
    prop = lambda key: re.search(r"^" + re.escape(key) + r"=(\S+)\s*$", props, re.M).group(1)
    matrix = json.loads((root / "ocx-gradle-plugin/gradle-matrix.json").read_text(encoding="utf-8"))
    conv = (root / "build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts").read_text(encoding="utf-8")
    plugin = (root / "ocx-gradle-plugin/build.gradle.kts").read_text(encoding="utf-8")
    return {
        "tested-ocx": prop("ocx-sdk.tested-ocx"),
        "java-floor": re.search(r"options\.release\s*=\s*(\d+)", conv).group(1),
        "gradle-floor": matrix["floor"],
        "gradle-lines": ", ".join(line["version"] for line in matrix["lines"]),
        "coordinates": f"{prop('group')}:ocx-sdk",
        "plugin-id": re.search(r'\bid\s*=\s*"([\w.]+)"', plugin).group(1),
    }


def facts(root: Path, pages: list[Path], require: bool) -> list[str]:
    rec = records(root)
    out, stated = [], set()
    for page in pages:
        rel = page.relative_to(root).as_posix() if page.is_relative_to(root) else str(page)
        for n, line in enumerate(page.read_text(encoding="utf-8").splitlines(), 1):
            for name, value in FACT.findall(line):
                stated.add(name)
                if name not in rec:
                    out.append(f"{rel}:{n}: DOC-FACT-01: unknown fact '{name}'; known: {', '.join(sorted(rec))}")
                elif re.sub(r"\s+", " ", value).strip() != rec[name]:
                    out.append(f"{rel}:{n}: DOC-FACT-02: fact {name} says '{value}', the record says '{rec[name]}'")
    if require:
        out += [f"docs/reference: DOC-FACT-03: fact '{name}' is stated on no page" for name in sorted(set(rec) - stated)]
    return out


def corpus(root: Path) -> tuple[str, set[str]]:
    """The text of every source, property and build file, and the relative paths without suffix."""
    texts, paths = [], set()
    for p in sorted(root.rglob("*")):
        rel = p.relative_to(root)
        if not p.is_file() or SKIP_DIRS & set(rel.parts[:-1]) or p.suffix not in SUFFIXES:
            continue
        texts.append(p.read_text(encoding="utf-8", errors="replace"))
        paths.add(rel.with_suffix("").as_posix())
    return "\n".join(texts), paths


def names(root: Path, pages: list[Path]) -> list[str]:
    text, paths = corpus(root)
    out = []
    for page in pages:
        rel = page.relative_to(root).as_posix() if page.is_relative_to(root) else str(page)
        fenced = False
        for n, line in enumerate(page.read_text(encoding="utf-8").splitlines(), 1):
            if line.lstrip().startswith(("```", "~~~")):
                fenced = not fenced
            if fenced:
                continue
            for span in SPAN.findall(line):
                if not any(r.match(span) for r in NAME):
                    continue
                as_path = span.replace(".", "/")
                if span in text or any(p.endswith(as_path) for p in paths):
                    continue
                out.append(f"{rel}:{n}: DOC-NAME-01: '{span}' is in no source, property file or task registration of the repository")
    return out


def expand(root: Path, args: list[str]) -> list[Path] | None:
    pages = []
    for a in args:
        p = Path(a) if Path(a).is_absolute() or not (root / a).exists() else root / a
        if p.is_dir():
            pages += sorted(q for q in p.rglob("*") if q.suffix in (".md", ".mdx"))
        elif p.is_file():
            pages.append(p)
        else:
            print(f"missing input: {a}", file=sys.stderr)
            return None
    return [p.resolve() for p in pages]


def main(argv: list[str]) -> int:
    if not argv or argv[0] not in ("facts", "names"):
        print("usage: doc_facts.py facts|names [--root DIR] [--require] PAGE ...", file=sys.stderr)
        return 2
    mode, rest, root, require = argv[0], argv[1:], ROOT, False
    if "--require" in rest:
        rest.remove("--require")
        require = True
    if "--root" in rest:
        i = rest.index("--root")
        if i + 1 >= len(rest):
            print("--root needs a directory", file=sys.stderr)
            return 2
        root = Path(rest[i + 1]).resolve()
        del rest[i : i + 2]
    pages = expand(root, rest or (["docs/reference"] if mode == "facts" else []))
    if pages is None:
        return 2
    if mode == "names" and not pages:
        print("usage: doc_facts.py names PAGE_OR_DIR ...", file=sys.stderr)
        return 2
    try:
        findings = facts(root, pages, require) if mode == "facts" else names(root, pages)
    except (OSError, AttributeError, KeyError, ValueError) as e:
        print(f"missing input: a record could not be read: {e}", file=sys.stderr)
        return 2
    for f in findings:
        print(f)
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
