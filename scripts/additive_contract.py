#!/usr/bin/env python3
"""Prove an additive contract change regenerates to a non-breaking release (C-169; the proof itself is step P5.3).

This file holds the pure helpers: two mutations of the vendored contract documents.
  additive  `ocx clean` gains an optional `--quiet` switch and the `Clean` report gains an optional `note` string
  negative  `ocx clean` gains a required positional `target` (a break by any reading)
The command line is a stub until P5.3: it exits 1 with "not implemented: P5.3".
"""
from __future__ import annotations

import copy
import json
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BASE = ROOT / "ocx-sdk" / "src" / "test" / "resources" / "contract"


def _args(document: dict, command: str) -> list:
    return next(c for c in document["root"]["commands"] if c["path"] == [command])["args"]


def additive(base: Path, dest: Path) -> None:
    """Copy `base` to `dest` with one optional report field and one optional flag added."""
    shutil.copytree(base, dest)
    cli = json.loads((dest / "cli.json").read_text(encoding="utf-8"))
    flag = copy.deepcopy(next(a for a in _args(cli, "clean") if a["id"] == "force"))
    flag.update(id="quiet", long="quiet", help="Print nothing but the report")
    _args(cli, "clean").append(flag)
    (dest / "cli.json").write_text(json.dumps(cli, indent=2) + "\n", encoding="utf-8")
    reports = json.loads((dest / "reports.json").read_text(encoding="utf-8"))
    reports["$defs"]["Clean"]["properties"]["note"] = {"type": "string", "description": "Free text the clean attached."}
    (dest / "reports.json").write_text(json.dumps(reports, indent=2) + "\n", encoding="utf-8")


def negative(base: Path, dest: Path) -> None:
    """Copy `base` to `dest` with one required positional added to `ocx clean`."""
    shutil.copytree(base, dest)
    cli = json.loads((dest / "cli.json").read_text(encoding="utf-8"))
    positional = copy.deepcopy(next(a for a in _args(cli, "remove") if a["id"] == "identifiers"))
    positional.update(id="target", position=1, repeatable=False, value_name="TARGET", help="What to clean")
    positional["num_args"] = {"min": 1, "max": 1}
    _args(cli, "clean").append(positional)
    (dest / "cli.json").write_text(json.dumps(cli, indent=2) + "\n", encoding="utf-8")


def main() -> int:
    print("additive-proof: not implemented: P5.3", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
