#!/usr/bin/env python3
"""Fail unless every record of the tested `ocx` version agrees (C-008).

Records, all `X.Y.Z`:
  gradle.properties  ocx-sdk.tested-ocx (the reference), ocx-sdk.minimum-ocx, ocx-sdk.sdkgen
  ocx.toml           the core version of the `ocx` binding in [group.test.tools]
  README.md          "tested against `ocx` X.Y.Z"
  Provision.java     the literal `testedOcx()` returns, read from the method body and never an inlined constant (C-260)
  Contract.java      the generated literal `MINIMUM_OCX`, which must equal gradle.properties ocx-sdk.minimum-ocx
An empty `ocx-sdk.sdkgen` prints a loud line and still exits 0. Exits 1 with one line per
disagreeing or missing record.
"""
from __future__ import annotations

import re
import sys
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
KEYS = ("ocx-sdk.sdkgen", "ocx-sdk.minimum-ocx", "ocx-sdk.tested-ocx")
PROVISION = Path("ocx-sdk/src/main/java/sh/ocx/sdk/provision/Provision.java")
CONTRACT = Path("ocx-sdk/src/generated/java/sh/ocx/sdk/Contract.java")
MINIMUM_OCX = re.compile(r"\bString\s+MINIMUM_OCX\s*=\s*\"(\d+\.\d+\.\d+)\"\s*;")
TESTED_OCX = re.compile(r"\bString\s+testedOcx\s*\(\s*\)\s*\{\s*return\s+\"(\d+\.\d+\.\d+)\"\s*;")
SDKGEN_LOUD = "version_records: sdkgen not pinned yet (ocx-sdk.sdkgen is empty)"


def _properties(text: str) -> dict[str, str]:
    pairs = (line.split("=", 1) for line in text.splitlines() if "=" in line and not line.lstrip().startswith("#"))
    return {k.strip(): v.strip() for k, v in pairs}


def check(root: Path = ROOT) -> tuple[list[str], list[str]]:
    """(problems, notes): problems fail the run, notes are printed and do not."""
    props = _properties((root / "gradle.properties").read_text())
    problems = [f"gradle.properties: missing key {key}" for key in KEYS if key not in props]
    notes = [SDKGEN_LOUD] if props.get("ocx-sdk.sdkgen") == "" else []
    binding = tomllib.loads((root / "ocx.toml").read_text()).get("group", {}).get("test", {}).get("tools", {}).get("ocx", "")
    provision = root / PROVISION
    found = {
        "ocx.toml ocx binding": re.match(r"^ocx\.sh/ocx/cli:(\d+\.\d+\.\d+)", binding),
        "README.md": re.search(r"tested against `ocx` (\d+\.\d+\.\d+)", (root / "README.md").read_text()),
        "Provision.testedOcx()": TESTED_OCX.search(provision.read_text(encoding="utf-8")) if provision.is_file() else None,
    }
    tested = props.get("ocx-sdk.tested-ocx")
    for name, match in found.items():
        if match is None:
            problems.append(f"{name}: no version found")
        elif tested is not None and match.group(1) != tested:
            problems.append(f"{name}: {match.group(1)} differs from gradle.properties ocx-sdk.tested-ocx {tested}")
    contract = root / CONTRACT
    minimum = MINIMUM_OCX.search(contract.read_text(encoding="utf-8")) if contract.is_file() else None
    if minimum is None:
        problems.append("Contract.MINIMUM_OCX: no version found")
    elif "ocx-sdk.minimum-ocx" in props and minimum.group(1) != props["ocx-sdk.minimum-ocx"]:
        problems.append(f"Contract.MINIMUM_OCX: {minimum.group(1)} differs from gradle.properties ocx-sdk.minimum-ocx {props['ocx-sdk.minimum-ocx']}")
    return problems, notes


def main() -> int:
    problems, notes = check()
    for line in notes:
        print(line)
    for line in problems:
        print(f"version_records: {line}", file=sys.stderr)
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
