#!/usr/bin/env python3
"""Facts, names, knobs, tab groups and cache headings of the pages (C-412, SDK-DOC-02, -06, -08).

Usage: python3 scripts/doc_facts.py facts [--root DIR] [--require] [PAGE ...]
       python3 scripts/doc_facts.py names [--root DIR] PAGE_OR_DIR ...
       python3 scripts/doc_facts.py knobs [--root DIR] [PAGE ...]
       python3 scripts/doc_facts.py tabs [--root DIR] [PAGE_OR_DIR ...]
       python3 scripts/doc_facts.py cache [--root DIR] [PAGE ...]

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

`knobs` holds the provision page to the two vendored knob files under ocx-sdk/src/test/resources/knobs. Without PAGE it reads
docs/library/provide-ocx.mdx. The section of the heading `{#options}` holds a table with a column `Variable`, and the section
of the heading `{#ignored}` another one. The first section is the first table after the heading and before the next heading.
The backticked names of the column `Variable` and the knob rows must be one set each:

  options table   every row of class `honoured`, except a setter name that starts with `with_`
  ignored table   every row of class `ignored`

A name in a table whose row has another class, or no row, fails too. A row of class `session` or `named` belongs in neither
table.

`tabs` (SDK-DOC-02) fails on a `<Tabs>` group without `syncKey="lang"`, and on one whose `<TabItem label>` list is not, in
order, a subsequence of Java, Kotlin, Groovy with at least two labels. Without PAGE it reads docs/.

`cache` (SDK-DOC-06) fails unless the page has the four headings `What enters the cache key`, `Where the tool comes from`,
`What a remote cache carries` and `How strict the model is`. Without PAGE it reads docs/concepts/plugin-cache.mdx.

Prints `path:line: RULE: message`. Exit 0 clean, 1 findings, 2 usage or missing input.
"""
from __future__ import annotations

import json
import re
import sys
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
FACT = re.compile(r"<!--\s*fact:\s*([\w-]+)\s*-->\s*`([^`]*)`")
SPAN = re.compile(r"(?<!`)`([^`\n]+)`(?!`)")
NAME = [
    re.compile(r"^sh\.ocx(?:\.[A-Za-z][\w-]*)+$"),
    re.compile(r"^[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+$"),
    re.compile(r"^ocx[A-Z]\w*$"),
]
KNOB_FILES = ("ocx-sdk/src/test/resources/knobs/www-setup-knobs.toml", "ocx-sdk/src/test/resources/knobs/jvm-knobs.toml")
KNOB_PAGE = "docs/library/provide-ocx.mdx"
CACHE_PAGE = "docs/concepts/plugin-cache.mdx"
CACHE_HEADINGS = ("What enters the cache key", "Where the tool comes from", "What a remote cache carries", "How strict the model is")
TAB_LABELS = ("Java", "Kotlin", "Groovy")
TABS = re.compile(r"<Tabs\b([^>]*)>")
TAB_ITEM = re.compile(r"<TabItem\b[^>]*?\blabel\s*=\s*\"([^\"]*)\"")
HEADING = re.compile(r"^(#{1,6})\s+.*?(?:\{#([\w-]+)\})?\s*$")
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


def knob_classes(root: Path) -> dict[str, str]:
    """Knob name -> class over both vendored files. A setter name (`with_force`) is no variable and is left out."""
    out: dict[str, str] = {}
    for rel in KNOB_FILES:
        with (root / rel).open("rb") as handle:
            for row in tomllib.load(handle)["knob"]:
                if not row["name"].startswith("with_"):
                    out[row["name"]] = row["class"]
    return out


def variable_column(lines: list[str], anchor: str) -> tuple[int, dict[str, int]] | None:
    """The line of the heading `{#anchor}` and the backticked names of the column `Variable` of its table, by line."""
    start = next((i for i, line in enumerate(lines) if (m := HEADING.match(line)) and m.group(2) == anchor), None)
    if start is None:
        return None
    column, names, fenced = None, {}, False
    for i in range(start + 1, len(lines)):
        line = lines[i].strip()
        if line.startswith(("```", "~~~")):
            fenced = not fenced
        if fenced:
            continue
        if HEADING.match(lines[i]):
            break
        if not line.startswith("|"):
            if column is not None:
                break
            continue
        cells = [c.strip() for c in line.strip("|").split("|")]
        if column is None:
            if "Variable" not in cells:
                return start, {}
            column = cells.index("Variable")
        elif not set("".join(cells)) <= set("-: "):
            for name in SPAN.findall(cells[column] if column < len(cells) else ""):
                names.setdefault(name, i + 1)
    return (start, names) if column is not None else (start, {})


def knobs(root: Path, pages: list[Path]) -> list[str]:
    classes = knob_classes(root)
    wanted = {"options": "honoured", "ignored": "ignored"}
    out = []
    for page in pages:
        rel = page.relative_to(root).as_posix() if page.is_relative_to(root) else str(page)
        lines = page.read_text(encoding="utf-8").splitlines()
        for anchor, kind in wanted.items():
            found = variable_column(lines, anchor)
            if found is None or not found[1]:
                out.append(f"{rel}:{(found or (0,))[0] + 1}: DOC-KNOB-01: no table with a column Variable after the heading {{#{anchor}}}")
                continue
            line, names = found
            for name in sorted(n for n, c in classes.items() if c == kind and n not in names):
                out.append(f"{rel}:{line + 1}: DOC-KNOB-02: knob '{name}' is {kind} and is missing from the {anchor} table")
            for name, where in names.items():
                if classes.get(name) != kind:
                    why = f"its knob row has the class {classes[name]}" if name in classes else "no knob row names it"
                    out.append(f"{rel}:{where}: DOC-KNOB-03: '{name}' is in the {anchor} table, but {why}")
    return out


def tabs(root: Path, pages: list[Path]) -> list[str]:
    out = []
    for page in pages:
        rel = page.relative_to(root).as_posix() if page.is_relative_to(root) else str(page)
        text = page.read_text(encoding="utf-8")
        for m in TABS.finditer(text):
            where = f"{rel}:{text.count(chr(10), 0, m.start()) + 1}"
            end = text.find("</Tabs>", m.end())
            if end < 0:
                out.append(f"{where}: DOC-TABS-01: <Tabs> has no closing tag")
                continue
            if not re.search(r"""\bsyncKey\s*=\s*["']lang["']""", m.group(1)):
                out.append(f"{where}: DOC-TABS-01: <Tabs> needs syncKey=\"lang\"")
            labels = TAB_ITEM.findall(text[m.end() : end])
            ranks = [TAB_LABELS.index(label) if label in TAB_LABELS else -1 for label in labels]
            if len(labels) < 2 or -1 in ranks or ranks != sorted(set(ranks)):
                out.append(f"{where}: DOC-TABS-02: tab labels {labels} are not, in order, two or more of {', '.join(TAB_LABELS)}")
    return out


def cache(root: Path, pages: list[Path]) -> list[str]:
    out = []
    for page in pages:
        rel = page.relative_to(root).as_posix() if page.is_relative_to(root) else str(page)
        titles = {re.sub(r"\s*\{#[\w-]+\}\s*$", "", m.group(1)).strip() for m in re.finditer(r"^#{1,6}\s+(.+?)\s*$", page.read_text(encoding="utf-8"), re.M)}
        out += [f"{rel}: DOC-CACHE-01: no heading '{h}'" for h in CACHE_HEADINGS if h not in titles]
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
    if not argv or argv[0] not in ("facts", "names", "knobs", "tabs", "cache"):
        print("usage: doc_facts.py facts|names|knobs|tabs|cache [--root DIR] [--require] PAGE ...", file=sys.stderr)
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
    default = {"facts": ["docs/reference"], "knobs": [KNOB_PAGE], "tabs": ["docs"], "cache": [CACHE_PAGE]}.get(mode, [])
    pages = expand(root, rest or default)
    if pages is None:
        return 2
    if mode == "names" and not pages:
        print("usage: doc_facts.py names PAGE_OR_DIR ...", file=sys.stderr)
        return 2
    try:
        findings = {"facts": lambda: facts(root, pages, require), "names": lambda: names(root, pages), "knobs": lambda: knobs(root, pages), "tabs": lambda: tabs(root, pages), "cache": lambda: cache(root, pages)}[mode]()
    except (OSError, AttributeError, KeyError, ValueError) as e:
        print(f"missing input: a record could not be read: {e}", file=sys.stderr)
        return 2
    for f in findings:
        print(f)
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
