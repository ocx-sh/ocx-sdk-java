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

`knobs` holds two pages to the sources they describe. Without PAGE it reads both. A section is the first table after the
heading `{#anchor}` and before the next heading. The names are the backticked spans of the key column.

  docs/library/provide-ocx.mdx   {#options}   column `Variable`: every knob of class honoured, except a setter name that
                                              starts with `with_`
  docs/reference/setup-inputs.md {#download}  first column: every knob of class honoured, plus the installer flag `--version`
                                 {#session}   first column: every knob of class session
                                 {#ignored}   first column: every knob of class ignored or named
                                 {#setup}     any knob may appear; no class check

A name in a section whose knob row has another class, or no knob row, fails too (DOC-KNOB-03). On the setup-inputs page the
cells of the tables also name the setters: {#download} every public `with*` of ProvisionOptions as `withX`, {#setup} every
public `with*` of SelfSetupArgs and ConfigSetupArgs as `SelfSetupArgs.withX` and `ConfigSetupArgs.withX`, {#download} the seven
Gradle properties that DownloadSettings.java names. A setter name that no source holds fails as well (DOC-KNOB-04 to -06),
and so does a `sh.ocx.download.` name on the page that DownloadSettings.java lacks (DOC-KNOB-06).

`tabs` (SDK-DOC-02) fails on a `<Tabs>` group without `syncKey="lang"`, and on one whose `<TabItem label>` list is not, in
order, a subsequence of Java, Kotlin, Groovy with at least two labels. Without PAGE it reads docs/.

`cache` (SDK-DOC-06) fails unless the page has the four headings `What enters the cache key`, `Where the tool comes from`,
`What a remote cache carries` and `How strict the model is`. Without PAGE it reads docs/concepts/plugin-cache.mdx.

Prints `path:line: RULE: message`. Exit 0 clean, 1 findings, 2 usage or missing input.
"""
from __future__ import annotations

import json
import os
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
SETUP_PAGE = "docs/reference/setup-inputs.md"
# Page -> (anchor, key column, classes the section holds); the class "named" sits with "ignored" because the SDK only names it.
# `None` for the classes of {#setup}: a setup input may be a knob of any class, so only its setters are checked.
BINDINGS = {
    KNOB_PAGE: (("options", "Variable", ("honoured",)),),
    SETUP_PAGE: (
        ("download", None, ("honoured",)),
        ("session", None, ("session",)),
        ("ignored", None, ("ignored", "named")),
        ("setup", None, None),
    ),
}
# Installer flags of {#download} that are no knob rows.
DOWNLOAD_FLAGS = ("--version",)
PROVISION_OPTIONS = "ocx-sdk/src/main/java/sh/ocx/sdk/provision/ProvisionOptions.java"
SETUP_ARGS = ("SelfSetupArgs", "ConfigSetupArgs")
SETUP_ARGS_DIR = "ocx-sdk/src/generated/java/sh/ocx/sdk"
DOWNLOAD_SETTINGS = "ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/DownloadSettings.java"
PREFIX_DECL = re.compile(r'\bPREFIX\s*=\s*"([^"]+)"')
PREFIXED = re.compile(r'\bString\s+[A-Z_]+\s*=\s*PREFIX\s*\+\s*"([^"]+)"')
SETTER = re.compile(r"public\s+[\w.<>]+\s+(with[A-Z]\w*)\(")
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


def table_rows(lines: list[str], anchor: str) -> tuple[int, list[str], list[tuple[int, list[str]]]] | None:
    """The line of the heading `{#anchor}`, the header cells and the (line, cells) rows of the first table below it."""
    start = next((i for i, line in enumerate(lines) if (m := HEADING.match(line)) and m.group(2) == anchor), None)
    if start is None:
        return None
    header, rows, fenced = None, [], False
    for i in range(start + 1, len(lines)):
        line = lines[i].strip()
        if line.startswith(("```", "~~~")):
            fenced = not fenced
        if fenced:
            continue
        if HEADING.match(lines[i]):
            break
        if not line.startswith("|"):
            if header is not None:
                break
            continue
        cells = [c.strip() for c in line.strip("|").split("|")]
        if header is None:
            header = cells
        elif not set("".join(cells)) <= set("-: "):
            rows.append((i + 1, cells))
    return start, header or [], rows


def key_names(lines: list[str], anchor: str, column: str | None) -> tuple[int, dict[str, int]] | None:
    """The line of the heading `{#anchor}` and the backticked names of the key column of its table, by line.

    The key column is the one headed `column`, or the first one. A section without a table, or without that column, has no names.
    """
    found = table_rows(lines, anchor)
    if found is None:
        return None
    start, header, rows = found
    if not header or (column is not None and column not in header):
        return start, {}
    index = header.index(column) if column else 0
    names: dict[str, int] = {}
    for line, cells in rows:
        for name in SPAN.findall(cells[index] if index < len(cells) else ""):
            names.setdefault(name, line)
    return start, names


PREFIX_USE = re.compile(r"\b[A-Z][A-Z_]*\s*=[^;]*\bPREFIX\b")


def gradle_properties(root: Path) -> list[str]:
    """The `PREFIX + "name"` constants of DownloadSettings.

    ValueError (exit 2) when the file or the pattern is missing, or when a one-line constant under PREFIX is written in a
    form the pattern does not read. A constant split over several lines is not seen.
    """
    path = root / DOWNLOAD_SETTINGS
    if not path.is_file():
        raise ValueError(f"{DOWNLOAD_SETTINGS} is missing, so the Gradle properties are unknown")
    text = path.read_text(encoding="utf-8")
    prefix = PREFIX_DECL.search(text)
    names = PREFIXED.findall(text)
    if prefix is None or not names:
        raise ValueError(f'{DOWNLOAD_SETTINGS} has no PREFIX = "..." constant or no String X = PREFIX + "name" constant')
    for line in text.splitlines():
        if PREFIX_USE.search(line) and not PREFIX_DECL.search(line) and not PREFIXED.search(line):
            raise ValueError(f"{DOWNLOAD_SETTINGS}: the constant '{line.strip()}' is written in a form the property pattern does not read")
    return [prefix.group(1) + n for n in names]


def setters(path: Path) -> set[str]:
    return set(SETTER.findall(path.read_text(encoding="utf-8")))


def setter_findings(root: Path, rel: str, lines: list[str]) -> list[str]:
    """DOC-KNOB-04 to -06: the setters and the Gradle properties the cells of the setup-inputs page must name."""
    out = []
    download, setup = table_rows(lines, "download"), table_rows(lines, "setup")
    cells = lambda found: [(n, c) for n, row in (found[2] if found else []) for c in row]
    spans = lambda found: {name: n for n, c in cells(found) for name in SPAN.findall(c)}
    options = setters(root / PROVISION_OPTIONS)
    named = spans(download)
    for name in sorted(options - named.keys()):
        out.append(f"{rel}:{(download or (0,))[0] + 1}: DOC-KNOB-04: the ProvisionOptions setter '{name}' is missing from the download table")
    for name, n in named.items():
        if re.fullmatch(r"with[A-Z]\w*", name) and name not in options:
            out.append(f"{rel}:{n}: DOC-KNOB-04: '{name}' is in the download table, but ProvisionOptions has no such setter")
    props = gradle_properties(root)
    for prop in props:
        if prop not in named:
            out.append(f"{rel}:{(download or (0,))[0] + 1}: DOC-KNOB-06: the Gradle property '{prop}' is missing from the download table")
    prefix = os.path.commonprefix(props) if props else ""
    prefix = prefix[: prefix.rfind(".") + 1]
    for name, n in named.items():
        if prefix and name.startswith(prefix) and name not in props:
            out.append(f"{rel}:{n}: DOC-KNOB-06: '{name}' is in the download table, but DownloadSettings.java has no such property")
    held = {cls: setters(root / SETUP_ARGS_DIR / f"{cls}.java") for cls in SETUP_ARGS}
    named = spans(setup)
    for cls, names in held.items():
        for name in sorted(names):
            if f"{cls}.{name}" not in named:
                out.append(f"{rel}:{(setup or (0,))[0] + 1}: DOC-KNOB-05: the setter '{cls}.{name}' is missing from the setup table")
    for name, n in named.items():
        cls, _, member = name.partition(".")
        if cls in held and member not in held[cls]:
            out.append(f"{rel}:{n}: DOC-KNOB-05: '{name}' is in the setup table, but {cls} has no such setter")
    return out


def knobs(root: Path, pages: list[Path]) -> list[str]:
    classes = knob_classes(root)
    out = []
    for page in pages:
        rel = page.relative_to(root).as_posix() if page.is_relative_to(root) else str(page)
        lines = page.read_text(encoding="utf-8").splitlines()
        if rel not in BINDINGS:
            raise ValueError(f"no knob binding for {rel}; the pages are {', '.join(BINDINGS)}")
        for anchor, column, kinds in BINDINGS[rel]:
            found = key_names(lines, anchor, column)
            if found is None or not found[1]:
                out.append(f"{rel}:{(found or (0,))[0] + 1}: DOC-KNOB-01: no table with a column {column or 'of names'} after the heading {{#{anchor}}}")
                continue
            line, names = found
            if kinds is None:
                continue
            for name in sorted(n for n, c in classes.items() if c in kinds and n not in names):
                out.append(f"{rel}:{line + 1}: DOC-KNOB-02: knob '{name}' is {classes[name]} and is missing from the {anchor} table")
            for name, where in names.items():
                if classes.get(name) not in kinds and not (anchor == "download" and name in DOWNLOAD_FLAGS):
                    why = f"its knob row has the class {classes[name]}" if name in classes else "no knob row names it"
                    out.append(f"{rel}:{where}: DOC-KNOB-03: '{name}' is in the {anchor} table, but {why}")
        if rel == SETUP_PAGE:
            out += setter_findings(root, rel, lines)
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
    default = {"facts": ["docs/reference"], "knobs": [KNOB_PAGE, SETUP_PAGE], "tabs": ["docs"], "cache": [CACHE_PAGE]}.get(mode, [])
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
