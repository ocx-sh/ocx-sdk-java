#!/usr/bin/env python3
"""Inventory parity of the docs site (C-404).

Usage: python3 scripts/docs_inventory.py check [--root DIR] [--docs DIR] [--config FILE] [--res FILE]

Exits 0 only when the pages under `docs/`, the slugs of the sidebar in `site/astro.config.mjs` (read as text, the file
is JavaScript) and the paths of the inventory table of the docs plan are one set after one normalisation (a trailing
`.md` or `.mdx` becomes the slug, `dir/index` becomes `dir`), every page declares `doc_type` (and `doc_tier` where the
type needs one) in its first 12 lines in agreement with the table, and every heading another page links to has an
explicit `{#kebab-id}`. Prints `path:line: RULE: message`. Exit 1 findings, 2 usage.
"""
from __future__ import annotations

import argparse
import posixpath
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
NEEDS_TIER = {"tutorial", "how-to", "landing"}
DECL = re.compile(r"^(?:<!-- doc_(type|tier): ([\w-]+) -->|\{/\* doc_(type|tier): ([\w-]+) \*/\})\s*$")
LINK = re.compile(r"\]\(((?!https?:|mailto:|/)[^)\s#]*)#([^)\s]+)\)")
EXPLICIT = re.compile(r"^#{1,6} .*\{#([\w-]+)\}\s*$")


def slug_of(path: str) -> str:
    """`start/library.mdx` -> `start/library`, `troubleshooting/index.md` -> `troubleshooting`, `index.md` -> `index`."""
    s = re.sub(r"\.mdx?$", "", path)
    return re.sub(r"/index$", "", s)


def sidebar_slugs(text: str) -> set[str]:
    """Slugs of a Starlight sidebar written in JavaScript: the strings of every `items: [...]` array and a `link: '/'`."""
    start = text.find("sidebar:")
    body = text[start:] if start >= 0 else ""
    found = {s for arr in re.findall(r"items:\s*\[(.*?)\]", body, re.S) for s in re.findall(r"""['"]([\w./-]+)['"]""", arr)}
    if re.search(r"""link:\s*['"]/['"]""", body):
        found.add("index")
    return found


def plan_rows(text: str) -> dict[str, tuple[str, str]]:
    """Rows of the inventory table: slug -> (doc_type, doc_tier), `none` for no tier."""
    rows = {}
    for line in text.splitlines():
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if line.startswith("| docs/") and len(cells) >= 5:
            rows[slug_of(cells[0].removeprefix("docs/"))] = (cells[2], cells[4])
    return rows


def declaration(text: str) -> dict[str, tuple[str, int]]:
    out = {}
    for n, line in enumerate(text.splitlines()[:12], 1):
        m = DECL.match(line)
        if m:
            out[m.group(1) or m.group(3)] = (m.group(2) or m.group(4), n)
    return out


def check(docs: Path, config: Path, res: Path, root: Path) -> list[str]:
    findings: list[str] = []
    files = {slug_of(p.relative_to(docs).as_posix()): p for p in sorted(docs.rglob("*")) if p.suffix in (".md", ".mdx")}
    side = sidebar_slugs(config.read_text(encoding="utf-8"))
    plan = plan_rows(res.read_text(encoding="utf-8"))
    if not files or not side or not plan:
        return [f"{docs}: INV-00: no pages, no sidebar slugs or no inventory rows were read (pages {len(files)}, sidebar {len(side)}, plan {len(plan)})"]
    names = {"disk": set(files), "sidebar": side, "plan": set(plan)}
    union = set().union(*names.values())
    for slug in sorted(union):
        absent = [k for k, v in names.items() if slug not in v]
        if absent:
            where = {"disk": f"docs/{slug}", "sidebar": config.name, "plan": res.name}
            findings.append(f"{where[next(k for k in names if k not in absent)]}: INV-01: page '{slug}' is missing from: {', '.join(absent)}")
    for slug, path in sorted(files.items()):
        rel = path.relative_to(root).as_posix() if path.is_relative_to(root) else str(path)
        decl = declaration(path.read_text(encoding="utf-8"))
        if "type" not in decl:
            findings.append(f"{rel}:1: INV-02: no doc_type declaration in the first 12 lines")
            continue
        kind, line = decl["type"]
        if kind in NEEDS_TIER and "tier" not in decl:
            findings.append(f"{rel}:{line}: INV-02: doc_type {kind} needs a doc_tier")
        if slug in plan:
            want_type, want_tier = plan[slug]
            if kind != want_type:
                findings.append(f"{rel}:{line}: INV-03: doc_type {kind} differs from the inventory ({want_type})")
            got_tier = decl.get("tier", ("none", 0))[0]
            if want_tier != "none" and got_tier != want_tier:
                findings.append(f"{rel}:{line}: INV-03: doc_tier {got_tier} differs from the inventory ({want_tier})")
    explicit = {slug: {m.group(1) for line in p.read_text(encoding="utf-8").splitlines() if (m := EXPLICIT.match(line))} for slug, p in files.items()}
    for slug, path in sorted(files.items()):
        rel = path.relative_to(root).as_posix() if path.is_relative_to(root) else str(path)
        in_fence = False
        for n, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if line.lstrip().startswith(("```", "~~~")):
                in_fence = not in_fence
            if in_fence:
                continue
            for target, frag in LINK.findall(line):
                if not re.search(r"\.mdx?$", target):
                    continue
                dest = slug_of(posixpath.normpath(posixpath.join(posixpath.dirname(path.relative_to(docs).as_posix()), target)))
                if dest != slug and frag not in explicit.get(dest, set()):
                    findings.append(f"{rel}:{n}: INV-04: link to {dest}#{frag} needs an explicit {{#{frag}}} on that heading")
    return findings


def main(argv: list[str]) -> int:
    ap = argparse.ArgumentParser(prog="docs_inventory.py", add_help=True)
    ap.add_argument("mode", choices=["check"])
    ap.add_argument("--root", type=Path, default=ROOT)
    ap.add_argument("--docs", type=Path)
    ap.add_argument("--config", type=Path)
    ap.add_argument("--res", type=Path)
    try:
        a = ap.parse_args(argv)
    except SystemExit as e:
        return 2 if e.code else 0
    root = a.root.resolve()
    docs, config = a.docs or root / "docs", a.config or root / "site" / "astro.config.mjs"
    res = a.res or root / ".agents" / "research" / "docs_plan_java_sdk.md"
    for p in (docs, config, res):
        if not p.exists():
            print(f"docs_inventory: {p} is missing", file=sys.stderr)
            return 2
    findings = check(docs, config, res, root)
    for f in findings:
        print(f)
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
