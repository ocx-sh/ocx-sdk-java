"""C-416: config/markdownlint/docs.jsonc is the vendored markdownlint.jsonc plus the JVM tier list, and nothing else."""
import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
VENDORED = ROOT / ".claude/skills/docs-quality-reference/checks/markdownlint.jsonc"
OURS = ROOT / "config/markdownlint/docs.jsonc"
JVM_TAGS = {f"{lang}{tier}" for lang in ("java", "kotlin", "groovy", "properties") for tier in ("", "-run", "-no-run")}


def load(path: Path) -> dict:
    """Parses JSONC: drops `//` comments that start outside a string."""
    out = []
    for line in path.read_text(encoding="utf-8").splitlines():
        in_string, cut = False, len(line)
        for i, ch in enumerate(line):
            if ch == '"' and (i == 0 or line[i - 1] != "\\"):
                in_string = not in_string
            elif not in_string and line.startswith("//", i):
                cut = i
                break
        out.append(line[:cut])
    return json.loads(re.sub(r",(\s*[}\]])", r"\1", "\n".join(out)))


def other_rule_diffs(vendored: dict, ours: dict) -> list:
    """Rules whose settings differ, the tag list of MD040 aside."""
    strip = lambda rule, cfg: {k: v for k, v in cfg.items() if not (rule == "MD040" and k == "allowed_languages")} if isinstance(cfg, dict) else cfg
    return sorted(r for r in set(vendored) | set(ours) if strip(r, vendored.get(r)) != strip(r, ours.get(r)))


class MarkdownlintConfig(unittest.TestCase):
    def test_both_files_were_read(self):
        self.assertGreater(len(load(VENDORED)), 3)
        self.assertGreater(len(load(OURS)), 3)

    def test_the_tag_list_is_a_superset_of_the_vendored_list_and_adds_the_jvm_tags(self):
        vendored = set(load(VENDORED)["MD040"]["allowed_languages"])
        ours = set(load(OURS)["MD040"]["allowed_languages"])
        self.assertTrue(vendored <= ours, sorted(vendored - ours))
        self.assertEqual(ours - vendored, JVM_TAGS)

    def test_every_other_rule_equals_the_vendored_one(self):
        self.assertEqual(other_rule_diffs(load(VENDORED), load(OURS)), [])

    def test_a_changed_rule_and_a_missing_rule_are_detected(self):
        ours = load(OURS)
        self.assertEqual(other_rule_diffs(dict(ours, MD001=False), ours), ["MD001"])
        self.assertEqual(other_rule_diffs({k: v for k, v in ours.items() if k != "MD036"}, ours), ["MD036"])


MDX = ROOT / "config/markdownlint/docs-mdx.jsonc"


class MdxConfig(unittest.TestCase):
    def test_it_extends_the_docs_config_and_changes_four_rules_only(self):
        ours = load(MDX)
        self.assertEqual(ours["extends"], "./docs.jsonc")
        self.assertEqual(sorted(set(ours) - {"extends"}), ["MD013", "MD024", "MD033", "MD037"])

    def test_only_the_theme_elements_are_allowed_as_html(self):
        self.assertEqual(load(MDX)["MD033"]["allowed_elements"], ["Tabs", "TabItem", "Terminal"])

    def test_the_rules_that_guard_headings_fences_and_links_stay_on(self):
        for rule in ("MD001", "MD040", "MD054", "MD025", "MD036", "MD045"):
            self.assertIn(rule, load(OURS))
            self.assertNotIn(rule, load(MDX))


if __name__ == "__main__":
    unittest.main()
