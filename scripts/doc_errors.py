#!/usr/bin/env python3
"""Error pages bound to sources (C-411).

Usage: python3 scripts/doc_errors.py check [--root DIR]

A troubleshooting entry opens with the marker `<!-- error: <module>:<Symbol> -->`, where module is `sdk` or `plugin` and
Symbol is an enum constant of `OcxProvisionException.Kind`, an exception class or a hint key (a detail slug of the hint
table). The entry runs to the next marker or the next `## ` heading. The check fails when

  * a marker names a symbol that its module's sources do not hold (DOC-ERR-01),
  * a symbol of the maintained list has no entry (DOC-ERR-02): every `Kind` constant, every `Ocx*Exception` class of
    `ocx-sdk/src` and `ocx-gradle-plugin/src/main`, every slug of the hint table,
  * an entry does not quote, in order, each fixed run of the message literals of its symbol (DOC-ERR-03).

The literals come from a bounded text scan, not a parser: the string literals of the message expression joined over `+`,
split at `%s`, `%d`, `{}`, `{0}` and `<name>` placeholders and at every operand that is not a literal. A message that is
only placeholders needs no quote. Prints `path:line: RULE: message`; exit 0 clean, 1 findings, 2 usage or missing input.
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MARKER = re.compile(r"<!--\s*error:\s*(sdk|plugin):([\w.]+)\s*-->")
PLACEHOLDER = re.compile(r"%[sd]|\{\d*\}|<[\w-]+>")
STRING = re.compile(r'"((?:\\.|[^"\\\n])*)"')
KIND_FILE = "ocx-sdk/src/main/java/sh/ocx/sdk/provision/OcxProvisionException.java"
HINT_FILE = "ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/HintTable.java"
SOURCES = {"sdk": ["ocx-sdk/src"], "plugin": ["ocx-gradle-plugin/src/main"]}


def java_files(root: Path, module: str) -> list[Path]:
    return sorted(p for d in SOURCES[module] if (root / d).is_dir() for p in (root / d).rglob("*.java"))


def unescape(s: str) -> str:
    return re.sub(r"\\(.)", lambda m: {"n": "\n", "t": "\t"}.get(m.group(1), m.group(1)), s)


def split_args(text: str, start: int) -> str:
    """The text from `start` to the next top-level comma, semicolon or unmatched closing bracket."""
    depth, i = 0, start
    while i < len(text):
        ch = text[i]
        if ch == '"':
            m = STRING.match(text, i)
            i = m.end() if m else i + 1
            continue
        if ch in "([{":
            depth += 1
        elif ch in ")]}":
            if depth == 0:
                break
            depth -= 1
        elif ch in ",;" and depth == 0:
            break
        i += 1
    return text[start:i]


def runs_of(expr: str) -> list[str]:
    """Fixed runs of a `+` concatenation: adjacent literals join, any other operand ends a run, placeholders split."""
    operands, depth, cur, i = [], 0, "", 0
    while i < len(expr):
        ch = expr[i]
        if ch == '"':
            m = STRING.match(expr, i)
            if m:
                cur += m.group(0)
                i = m.end()
                continue
        if ch in "([{":
            depth += 1
        elif ch in ")]}":
            depth -= 1
        if ch == "+" and depth == 0:
            operands.append(cur)
            cur = ""
        else:
            cur += ch
        i += 1
    operands.append(cur)
    runs, text = [], ""
    for op in operands:
        m = STRING.fullmatch(op.strip())
        if m:
            text += unescape(m.group(1))
        else:
            runs.append(text)
            text = ""
    runs.append(text)
    out = []
    for run in runs:
        out += [p.strip() for p in PLACEHOLDER.split(run) if re.search(r"[A-Za-z0-9]", p)]
    return out


def kind_constants(text: str) -> list[str]:
    body = re.search(r"enum\s+Kind\s*\{(.*?)\n    \}", text, re.S)
    return re.findall(r"^\s{8}([A-Z][A-Z0-9_]*)\s*[,;]?\s*$", body.group(1), re.M) if body else []


def kind_runs(text: str, kind: str) -> list[str]:
    runs = []
    for m in re.finditer(r"Kind\." + re.escape(kind) + r"\s*,", text):
        runs += runs_of(split_args(text, m.end()))
    return runs


def class_runs(files: list[Path], name: str) -> list[str]:
    for path in files:
        text = path.read_text(encoding="utf-8", errors="replace")
        m = re.search(r"new\s+" + re.escape(name) + r"\s*\(", text)
        if m:
            return runs_of(split_args(text, m.end()))
    return []


def hint_slugs(text: str) -> dict[str, str]:
    """slug -> the identifier or expression its `case` returns, read from the slug switch only."""
    found = re.search(r"bySlug\(\s*@Nullable", text)  # the formatter may break the line after the parenthesis
    start = found.start() if found else -1
    end = text.find("byCategory(String", start if start >= 0 else 0)
    text = text[start:end] if start >= 0 and end > start else text
    out = {}
    for m in re.finditer(r"case\s+((?:\"[\w]+\"\s*,?\s*)+)->\s*([^;]*?)(?:\s*;)", text):
        for slug in re.findall(r'"([\w]+)"', m.group(1)):
            out[slug] = m.group(2).strip()
    return out


def hint_runs(text: str, slug: str) -> list[str]:
    ref = hint_slugs(text).get(slug, "")
    if re.fullmatch(r"[A-Z][A-Z0-9_]*", ref):
        m = re.search(r"String\s+" + ref + r"\s*=", text)
        return runs_of(split_args(text, m.end())) if m else []
    return runs_of(ref)


def maintained(root: Path) -> dict[tuple[str, str], str]:
    """(module, symbol) -> kind of symbol, for every symbol that needs an entry."""
    out: dict[tuple[str, str], str] = {}
    kind_file = root / KIND_FILE
    if kind_file.is_file():
        for k in kind_constants(kind_file.read_text(encoding="utf-8")):
            out[("sdk", k)] = "kind"
    for module in SOURCES:
        for p in java_files(root, module):
            if re.fullmatch(r"Ocx\w*Exception\.java", p.name):
                out[(module, p.stem)] = "class"
    hint = root / HINT_FILE
    if hint.is_file():
        for slug in hint_slugs(hint.read_text(encoding="utf-8")):
            out[("plugin", slug)] = "hint"
    return out


def runs_for(root: Path, module: str, symbol: str, known: dict) -> list[str] | None:
    """The fixed runs of a symbol, or None when the module's sources do not hold it."""
    kind = known.get((module, symbol))
    if kind == "kind":
        return kind_runs((root / KIND_FILE).read_text(encoding="utf-8"), symbol)
    if kind == "hint":
        return hint_runs((root / HINT_FILE).read_text(encoding="utf-8"), symbol)
    if kind == "class":
        return class_runs(java_files(root, module), symbol)
    return None


def entries(page: Path) -> list[tuple[int, str, str, str]]:
    lines = page.read_text(encoding="utf-8").splitlines()
    marks = [(n, m) for n, line in enumerate(lines) if (m := MARKER.search(line))]
    out = []
    for n, m in marks:
        end = next((k for k in range(n + 1, len(lines)) if lines[k].startswith("## ") or MARKER.search(lines[k])), len(lines))
        out.append((n + 1, m.group(1), m.group(2), re.sub(r"\s+", " ", " ".join(lines[n + 1 : end]))))
    return out


def check(root: Path) -> list[str]:
    known = maintained(root)
    pages = sorted((root / "docs" / "troubleshooting").rglob("*.md")) if (root / "docs" / "troubleshooting").is_dir() else []
    findings, entered = [], set()
    for page in pages:
        rel = page.relative_to(root).as_posix()
        for line, module, symbol, text in entries(page):
            runs = runs_for(root, module, symbol, known)
            if runs is None:
                findings.append(f"{rel}:{line}: DOC-ERR-01: marker names {module}:{symbol}, which the sources of {module} do not hold")
                continue
            entered.add((module, symbol))
            pos = 0
            for run in runs:
                want = re.sub(r"\s+", " ", run)
                at = text.find(want, pos)
                if at < 0:
                    findings.append(f"{rel}:{line}: DOC-ERR-03: entry {module}:{symbol} does not quote, in order, '{want}'")
                    break
                pos = at + len(want)
    for (module, symbol), kind in sorted(known.items()):
        if (module, symbol) not in entered:
            findings.append(f"docs/troubleshooting: DOC-ERR-02: no entry for {kind} {module}:{symbol}; add <!-- error: {module}:{symbol} -->")
    return findings


def main(argv: list[str]) -> int:
    root = ROOT
    if argv[:2] == ["check", "--root"] and len(argv) == 3:
        root = Path(argv[2])
    elif argv != ["check"]:
        print("usage: doc_errors.py check [--root DIR]", file=sys.stderr)
        return 2
    if not (root / KIND_FILE).is_file():
        print(f"missing input: {root / KIND_FILE}", file=sys.stderr)
        return 2
    findings = check(root)
    for f in findings:
        print(f)
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
