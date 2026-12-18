#!/usr/bin/env python3
"""Merge Gradle JUnit results into one <testsuites> file per module and test task (C-028).

Usage: python3 scripts/junit_collect.py [root [out_dir]]

Reads `<module>/build/test-results/<task>/TEST-*.xml` under root (default: the repository
root) and writes `<out_dir>/<module>-<task>.xml` (default: target/reports/junit). The module
is the directory that contains `build/`. Exits 1 when no result file was found, so a run
that selected no tests cannot look green.
"""
from __future__ import annotations

import sys
import xml.etree.ElementTree as ET
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def main(argv: list[str]) -> int:
    root = Path(argv[0]) if argv else ROOT
    out = Path(argv[1]) if len(argv) > 1 else ROOT / "target" / "reports" / "junit"
    groups: dict[str, list[Path]] = defaultdict(list)
    for f in sorted(root.glob("**/build/test-results/*/TEST-*.xml")):
        task_dir = f.parent
        module = task_dir.parent.parent.parent.name or root.resolve().name
        groups[f"{module}-{task_dir.name}"].append(f)
    if not groups:
        print(f"junit_collect: no TEST-*.xml under {root}", file=sys.stderr)
        return 1
    out.mkdir(parents=True, exist_ok=True)
    for name, files in groups.items():
        suites = ET.Element("testsuites")
        for f in files:
            suites.append(ET.parse(f).getroot())
        ET.ElementTree(suites).write(out / f"{name}.xml", encoding="utf-8", xml_declaration=True)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
