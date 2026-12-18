#!/usr/bin/env python3
"""The `ocx.sh/ocx/cli` bindings of `[group.test.tools]` and what each is expected to do (C-167).

Prints `<binding> accept|refuse` per line: `accept` when the binding's core version (`X.Y.Z` of
its tag) equals `ocx-sdk.tested-ocx` of gradle.properties, `refuse` otherwise. `--tested` prints `tested-ocx`.
"""
from __future__ import annotations

import re
import sys
import tomllib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from version_records import _properties as properties  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]
CLI = "ocx.sh/ocx/cli"


def tested_core(root: Path = ROOT) -> str:
    try:
        return properties((root / "gradle.properties").read_text(encoding="utf-8"))["ocx-sdk.tested-ocx"]
    except KeyError:
        raise ValueError("gradle.properties has no ocx-sdk.tested-ocx") from None


def core_version(ref: str) -> str:
    """`X.Y.Z` of an `ocx.sh/ocx/cli:<tag>` reference."""
    match = re.match(r"\d+\.\d+\.\d+", ref.partition(":")[2])
    if not match:
        raise ValueError(f"no X.Y.Z core version in {ref!r}")
    return match.group(0)


def plan(root: Path = ROOT) -> list[tuple[str, str]]:
    with open(root / "ocx.toml", "rb") as handle:
        tools = tomllib.load(handle).get("group", {}).get("test", {}).get("tools", {})
    tested = tested_core(root)
    return [
        (name, "accept" if core_version(ref) == tested else "refuse")
        for name, ref in tools.items()
        if ref.partition(":")[0] == CLI
    ]


def missing_side(rows: list[tuple[str, str]], root: Path = ROOT) -> str | None:
    """A line naming the side (`accept` or `refuse`) the plan lacks, or None when it holds both (SDK-VER-01)."""
    for side, what in (("accept", "the SDK accepts"), ("refuse", "the SDK refuses")):
        if side not in {expect for _, expect in rows}:
            return f"no {side} row: no {CLI} binding of [group.test.tools] is one {what} (tested-ocx {tested_core(root)})"
    return None


def refused(rows: list[tuple[str, str]]) -> str:
    """The binding the plan marks `refuse`; the first one when there are several."""
    return next(name for name, expect in rows if expect == "refuse")


def main(argv: list[str], root: Path = ROOT) -> int:
    if argv == ["--tested"]:
        print(tested_core(root))
        return 0
    rows = plan(root)
    if not rows:
        print(f"binding_plan: no {CLI} binding in [group.test.tools] of ocx.toml", file=sys.stderr)
        return 1
    if problem := missing_side(rows, root):
        print(f"binding_plan: {problem}", file=sys.stderr)
        return 1
    for name, expect in rows:
        print(name, expect)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
