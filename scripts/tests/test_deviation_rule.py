"""Checks agentic/rules/java-library.md (C-005): full rows, and every cited rule ID exists in the installed lore."""
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RULE = ROOT / "agentic" / "rules" / "java-library.md"
ID = re.compile(r"\b[A-Z][A-Z0-9]*(?:-[A-Z0-9]+)*-\d+\b")


def rows():
    out = []
    for line in RULE.read_text().splitlines():
        if line.startswith("|") and not re.match(r"^\|[\s|:-]+$", line):
            out.append([c.strip() for c in line.strip().strip("|").split("|")])
    return out[1:]  # drop header


def lore_text():
    return "\n".join(p.read_text(errors="ignore")
        for d in (".claude/rules", ".claude/skills")
        for p in (ROOT / d).rglob("*.md") if p.name != RULE.name)


class DeviationRule(unittest.TestCase):
    def test_front_matter_has_paths(self):
        text = RULE.read_text()
        self.assertTrue(text.startswith("---\npaths:\n"))
        self.assertIn('  - "**/*.java"', text)

    def test_header_columns(self):
        header = [l for l in RULE.read_text().splitlines() if l.startswith("|")][0]
        self.assertEqual([c.strip() for c in header.strip("|").split("|")], ["Rule", "Deviation", "Reason"])

    def test_rows_complete(self):
        data = rows()
        self.assertGreaterEqual(len(data), 10)
        for r in data:
            self.assertEqual(len(r), 3, r)
            self.assertTrue(all(r), f"empty cell in {r}")
            self.assertTrue(ID.search(r[0]), f"no rule ID in {r[0]}")

    def test_release_rows_exist(self):
        # C-524: the rule IDs the release pipeline deviates from each have a row.
        cited = {rid for r in rows() for rid in ID.findall(r[0])}
        for rid in ("GRADLE-PUB-13", "GRADLE-PUB-14", "GRADLE-PUB-17", "GRADLE-PUB-18", "GRADLE-PLUG-18", "JAVA-API-02"):
            self.assertIn(rid, cited)
        publish = [r for r in rows() if "GRADLE-PUB-14" in r[0]]
        self.assertIn("central_upload.py", publish[0][1])

    def test_cited_ids_exist_in_lore(self):
        lore = lore_text()
        for r in rows():
            for rid in ID.findall(r[0]):
                self.assertIn(rid, lore, f"{rid} not in installed lore")


if __name__ == "__main__":
    unittest.main()
